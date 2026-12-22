// SPDX-License-Identifier: GPL-3.0-only
//! Feeds LTE messages captured from a MediaTek modem to EFF Rayhunter's own detectors.

use std::borrow::Cow;
use std::fs::File;
use std::io::{self, BufWriter, Write};
use std::path::Path;
use std::time::Duration;

use pcap_file_tokio::pcapng::blocks::enhanced_packet::EnhancedPacketBlock;
use rayhunter::DeviceMetadata;
use rayhunter::analysis::analyzer::{
    AnalysisRow, AnalyzerConfig, EventType, Harness, get_analyzers_metadata,
};
use rayhunter::gsmtap::{GsmtapType, LteNasSubtype, LteRrcSubtype};
use serde_json::{Value, json};

mod cell;
mod jni_api;

/// Seconds between the Unix epoch and the GPS epoch the harness counts from.
const GPS_EPOCH: u64 = 315_964_800;
const GSMTAP_PORT: u16 = 4729;

/// Channel ids come from the #GLOBAL_ID section of MediaTek's layout file.
fn channel(id: u32) -> Option<(GsmtapType, bool, &'static str)> {
    use LteRrcSubtype as R;
    Some(match id {
        700 => (GsmtapType::LteRrc(R::BcchBch), false, "MIB"),
        701 => (GsmtapType::LteRrc(R::BcchDlSch), false, "SIB"),
        702 => (GsmtapType::LteRrc(R::DlCcch), false, "RRC DL-CCCH"),
        703 => (GsmtapType::LteRrc(R::DlDcch), false, "RRC DL-DCCH"),
        704 => (GsmtapType::LteRrc(R::PCCH), false, "Paging"),
        705 => (GsmtapType::LteRrc(R::UlCcch), true, "RRC UL-CCCH"),
        706 => (GsmtapType::LteRrc(R::UlDcch), true, "RRC UL-DCCH"),
        707 => (GsmtapType::LteRrc(R::MCCH), false, "MCCH"),
        800 | 801 => (GsmtapType::LteNas(LteNasSubtype::Plain), false, "NAS"),
        _ => return None,
    })
}

/// EMM trace ids of messages the phone sends (ATTACH_REQUEST ..= SERVICE_REQUEST).
fn is_uplink_nas(trace: u32) -> bool {
    (742_391_883..=742_391_899).contains(&trace)
}

/// The detectors only read plain NAS. Integrity-protected messages carry the plain one after a
/// 6-byte header; if what follows is not a plain EMM/ESM header it is ciphered and left alone.
fn plain_nas(p: &[u8]) -> &[u8] {
    let protected = p.len() > 7 && p[0] & 0x0f == 7 && (1..=4).contains(&(p[0] >> 4));
    if protected && (p[6] == 0x07 || p[6] & 0x0f == 2) {
        &p[6..]
    } else {
        p
    }
}

/// Wraps a message as IPv4/UDP/GSMTAP, the layout both Wireshark and the harness expect.
fn gsmtap_packet(ty: GsmtapType, uplink: bool, earfcn: i32, payload: &[u8]) -> Vec<u8> {
    let udp = (8 + 16 + payload.len()) as u16;
    let mut p = Vec::with_capacity(20 + udp as usize);
    p.extend([0x45, 0]);
    p.extend((20 + udp).to_be_bytes());
    p.extend([0, 0, 0, 0, 64, 17, 0, 0, 127, 0, 0, 1, 127, 0, 0, 1]);
    let sum: u32 = p.chunks(2).map(|c| u32::from(u16::from_be_bytes([c[0], c[1]]))).sum();
    let sum = (sum & 0xffff) + (sum >> 16);
    let check = !((sum & 0xffff) + (sum >> 16)) as u16;
    p[10..12].copy_from_slice(&check.to_be_bytes());
    p.extend(GSMTAP_PORT.to_be_bytes());
    p.extend(GSMTAP_PORT.to_be_bytes());
    p.extend(udp.to_be_bytes());
    p.extend([0, 0]);
    let arfcn = (earfcn.clamp(0, 0x3fff) as u16) | if uplink { 0x4000 } else { 0 };
    p.extend([2, 4, ty.get_type(), 0]);
    p.extend(arfcn.to_be_bytes());
    p.extend([0, 0, 0, 0, 0, 0, ty.get_subtype(), 0, 0, 0]);
    p.extend(payload);
    p
}

/// Creates the enabled detectors. `analyzers` is Rayhunter's own config map, `{"null_cipher": true}`.
fn harness(home_plmn: &str, analyzers: &str) -> Harness {
    let mut meta = DeviceMetadata::default();
    if !home_plmn.is_empty() {
        meta.home_plmn.insert(home_plmn.to_string());
    }
    let config: AnalyzerConfig = serde_json::from_str(analyzers).unwrap_or_default();
    Harness::new_with_config(&config, &meta)
}

fn invalid(what: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, what)
}

/// All detectors with their EFF name, description and default, plus the Rayhunter version.
pub fn catalog() -> Value {
    let runtime = Harness::new().get_metadata().rayhunter;
    json!({ "analyzers": get_analyzers_metadata(), "rayhunter": runtime })
}

/// Rayhunter's report format: a metadata line, then one line per message worth keeping.
struct Report(BufWriter<File>);

impl Report {
    fn create(path: &Path, harness: &Harness) -> io::Result<Self> {
        let mut r = Report(BufWriter::new(File::create(path)?));
        r.line(&serde_json::to_string(&harness.get_metadata())?)?;
        Ok(r)
    }

    fn line(&mut self, s: &str) -> io::Result<()> {
        writeln!(self.0, "{s}")?;
        self.0.flush()
    }

    /// Unlike the EFF daemon, also keeps rows that only carry informational events.
    fn row(&mut self, row: &AnalysisRow) -> io::Result<()> {
        if row.skipped_message_reason.is_some() || row.events.iter().any(Option::is_some) {
            self.line(&serde_json::to_string(row)?)?;
        }
        Ok(())
    }
}

fn analyze(harness: &mut Harness, ms: u64, packet: &[u8]) -> AnalysisRow {
    harness.analyze_pcap_packet(EnhancedPacketBlock {
        interface_id: 0,
        timestamp: Duration::from_millis(ms).saturating_sub(Duration::from_secs(GPS_EPOCH)),
        original_len: packet.len() as u32,
        data: Cow::Borrowed(packet),
        options: vec![],
    })
}

/// Runs a saved capture through the detectors again and replaces its report.
pub fn reanalyze(home_plmn: &str, analyzers: &str, pcap: &Path, report: &Path) -> io::Result<Value> {
    let data = std::fs::read(pcap)?;
    if data.len() < 24 || data[..4] != 0xa1b2_c3d4u32.to_le_bytes() {
        return Err(invalid("no es una captura de esta app"));
    }
    let mut harness = harness(home_plmn, analyzers);
    let temp = report.with_extension("tmp");
    let mut out = Report::create(&temp, &harness)?;
    let (mut max, mut alerts, mut messages, mut at) = (EventType::Informational, 0, 0, 24);
    // A recording cut short can end in half a packet; stop there.
    while let Some(head) = data.get(at..at + 16) {
        let u = |i: usize| u32::from_le_bytes([head[i], head[i + 1], head[i + 2], head[i + 3]]);
        let Some(packet) = data.get(at + 16..at + 16 + u(8) as usize) else { break };
        if packet.len() < 44 {
            return Err(invalid("paquete incompleto en la captura"));
        }
        let row = analyze(&mut harness, u64::from(u(0)) * 1000 + u64::from(u(4)) / 1000, packet);
        out.row(&row)?;
        messages += 1;
        alerts += row.events.iter().flatten().filter(|e| e.event_type > EventType::Informational).count();
        max = max.max(row.get_max_event_type());
        at += 16 + packet.len();
    }
    drop(out);
    std::fs::rename(&temp, report)?;
    Ok(json!({ "messages": messages, "alerts": alerts, "max": format!("{max:?}") }))
}

pub struct Session {
    harness: Harness,
    names: Vec<(String, String)>,
    files: Option<(BufWriter<File>, Report)>,
}

impl Session {
    /// `home_plmn` is "MCC-MNC", or empty when the SIM is unknown. Writes `<base>.pcap` and
    /// `<base>.ndjson` unless `base` is empty.
    pub fn new(home_plmn: &str, analyzers: &str, base: &str) -> io::Result<Self> {
        let harness = harness(home_plmn, analyzers);
        let names = harness
            .get_metadata()
            .analyzers
            .iter()
            .map(|a| (a.key.to_string(), a.name.to_string()))
            .collect();
        let files = if base.is_empty() {
            None
        } else {
            let mut f = BufWriter::new(File::create(format!("{base}.pcap"))?);
            // Classic pcap, microseconds, LINKTYPE_IPV4.
            for v in [0xa1b2_c3d4u32, 0x0004_0002, 0, 0, 65535, 228] {
                f.write_all(&v.to_le_bytes())?;
            }
            f.flush()?;
            Some((f, Report::create(Path::new(&format!("{base}.ndjson")), &harness)?))
        };
        Ok(Session { harness, names, files })
    }

    pub fn detectors(&self) -> &[(String, String)] {
        &self.names
    }

    pub fn process(&mut self, ms: u64, id: u32, trace: u32, earfcn: i32, raw: &[u8]) -> Value {
        let Some((ty, mut uplink, name)) = channel(id) else {
            return json!({ "skipped": format!("canal {id}") });
        };
        let nas = matches!(ty, GsmtapType::LteNas(_));
        if nas {
            uplink = is_uplink_nas(trace);
        }
        let payload = if nas { plain_nas(raw) } else { raw };
        let packet = gsmtap_packet(ty, uplink, earfcn, payload);
        let row = analyze(&mut self.harness, ms, &packet);
        let mut write_error = None;
        if let Some((pcap, report)) = &mut self.files {
            let len = packet.len() as u32;
            let head = [(ms / 1000) as u32, (ms % 1000 * 1000) as u32, len, len];
            write_error = head
                .iter()
                .try_for_each(|v| pcap.write_all(&v.to_le_bytes()))
                .and_then(|_| pcap.write_all(&packet))
                .and_then(|_| pcap.flush())
                .and_then(|_| report.row(&row))
                .err();
        }
        let cell = if nas { json!({}) } else { cell::describe(ty, payload) };
        let events: Vec<Value> = row
            .events
            .iter()
            .zip(&self.names)
            .filter_map(|(e, (key, name))| {
                let e = e.as_ref()?;
                Some(json!({
                    "key": key, "detector": name, "level": format!("{:?}", e.event_type), "message": e.message,
                }))
            })
            .collect();
        json!({
            "channel": name,
            "uplink": uplink,
            "skipped": row.skipped_message_reason,
            "events": events,
            "cell": cell,
            "write_error": write_error.map(|e| e.to_string()),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const EMM_REQUEST: u32 = 742_391_908;

    fn warnings(s: &mut Session, id: u32, trace: u32, raw: &[u8]) -> Vec<String> {
        let r = s.process(1_790_000_000_000, id, trace, 3350, raw);
        assert!(r["skipped"].is_null(), "{r}");
        let ev = r["events"].as_array().unwrap();
        ev.iter()
            .filter(|e| e["level"] != "Informational")
            .map(|e| format!("{}: {}", e["detector"].as_str().unwrap(), e["level"].as_str().unwrap()))
            .collect()
    }

    /// DL-DCCH SecurityModeCommand with the given EEA number and EIA2.
    fn rrc_smc(eea: u8) -> [u8; 3] {
        // c1=0, message=6 (4 bits), transaction=0 (2), c1=0 | r8=0 (2), no ext (1), smc ext (1),
        // alg ciphering ext (1) + 3 bits, integrity ext (1) + 3 bits, padding
        let bits: u32 = (0b0_0110_00_0 << 16) | (u32::from(eea) << 9) | (2 << 5);
        [(bits >> 16) as u8, (bits >> 8) as u8, bits as u8]
    }

    #[test]
    fn rrc_null_cipher_alerts_and_aes_does_not() {
        let mut s = Session::new("001-01", "{}", "").unwrap();
        assert_eq!(warnings(&mut s, 703, 0, &rrc_smc(2)), Vec::<String>::new());
        assert_eq!(warnings(&mut s, 703, 0, &rrc_smc(0)), ["Null Cipher: High"]);
    }

    #[test]
    fn nas_null_cipher_alerts_inside_integrity_header() {
        let mut s = Session::new("001-01", "{}", "").unwrap();
        // header type 3, MAC, sequence, then plain SECURITY MODE COMMAND (EEA2/EIA2, then EEA0/EIA2)
        let good = [0x37, 1, 2, 3, 4, 0, 0x07, 0x5d, 0x22, 0, 2, 0xe0, 0xe0];
        let mut bad = good;
        bad[8] = 0x02;
        assert_eq!(warnings(&mut s, 801, 742_391_900, &good), Vec::<String>::new());
        assert_eq!(warnings(&mut s, 801, 742_391_900, &bad), ["NAS Null Cipher: High"]);
    }

    #[test]
    fn imsi_request_then_reject_alerts() {
        let mut s = Session::new("001-01", "{}", "").unwrap();
        // IDENTITY REQUEST (IMSI), then TRACKING AREA UPDATE REJECT (cause 15)
        assert_eq!(warnings(&mut s, 801, EMM_REQUEST, &[0x07, 0x55, 0x01]), Vec::<String>::new());
        assert_eq!(warnings(&mut s, 801, 742_391_904, &[0x07, 0x4b, 0x0f]).len(), 1);
    }

    #[test]
    fn disabled_detector_stays_silent() {
        let mut s = Session::new("", r#"{"null_cipher": false}"#, "").unwrap();
        assert_eq!(warnings(&mut s, 703, 0, &rrc_smc(0)), Vec::<String>::new());
        assert!(!s.detectors().iter().any(|(k, _)| k == "null_cipher"));
    }

    #[test]
    fn reanalysis_uses_the_new_detector_choice() {
        let dir = std::env::temp_dir().join(format!("rhmtk-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let base = dir.join("cap");
        let mut s = Session::new("", r#"{"null_cipher": false}"#, base.to_str().unwrap()).unwrap();
        warnings(&mut s, 703, 0, &rrc_smc(0));
        drop(s);
        let (pcap, report) = (base.with_extension("pcap"), base.with_extension("ndjson"));
        let count = || std::fs::read_to_string(&report).unwrap().lines().count();
        assert_eq!(count(), 1);
        let r = reanalyze("", "{}", &pcap, &report).unwrap();
        assert_eq!(r, json!({ "messages": 1, "alerts": 1, "max": "High" }));
        assert_eq!(count(), 2);
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
