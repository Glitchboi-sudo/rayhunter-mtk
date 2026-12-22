// SPDX-License-Identifier: GPL-3.0-only
//! What an antenna says about itself, for display. Detection stays in Rayhunter's analyzers.

use rayhunter::analysis::information_element::{InformationElement, LteInformationElement as Lte};
use rayhunter::gsmtap::{GsmtapHeader, GsmtapMessage, GsmtapType};
use rayhunter::telcom_parser::lte_rrc::*;
use serde_json::{Map, Value, json};

/// Returns `facts` to merge into the antenna, `bump` naming a counter to increase, and
/// `neighbors` the phone measured. Empty when the message says nothing of interest.
pub fn describe(ty: GsmtapType, payload: &[u8]) -> Value {
    let message = GsmtapMessage {
        header: GsmtapHeader::new(ty),
        payload: payload.to_vec(),
    };
    let Ok(InformationElement::LTE(lte)) = InformationElement::try_from(&message) else {
        return json!({});
    };
    match *lte {
        Lte::BcchBch(mib) => match mib.message.dl_bandwidth.0 {
            n @ 0..=5 => {
                let mhz = [1.4, 3.0, 5.0, 10.0, 15.0, 20.0][usize::from(n)];
                json!({ "facts": { "bandwidth": mhz } })
            }
            _ => json!({}),
        },
        Lte::BcchDlSch(m) => match m.message {
            BCCH_DL_SCH_MessageType::C1(
                BCCH_DL_SCH_MessageType_c1::SystemInformationBlockType1(s),
            ) => {
                json!({ "facts": sib1(&s) })
            }
            _ => json!({}),
        },
        Lte::UlCcch(m) => match m.message {
            UL_CCCH_MessageType::C1(UL_CCCH_MessageType_c1::RrcConnectionRequest(_)) => {
                json!({ "bump": "connections" })
            }
            _ => json!({}),
        },
        Lte::DlCcch(m) => match m.message {
            DL_CCCH_MessageType::C1(DL_CCCH_MessageType_c1::RrcConnectionReject(_)) => {
                json!({ "bump": "rejects" })
            }
            _ => json!({}),
        },
        Lte::DlDcch(m) => match m.message {
            DL_DCCH_MessageType::C1(DL_DCCH_MessageType_c1::SecurityModeCommand(c)) => security(&c),
            _ => json!({}),
        },
        Lte::UlDcch(m) => match m.message {
            UL_DCCH_MessageType::C1(UL_DCCH_MessageType_c1::MeasurementReport(r)) => {
                measurements(&r)
            }
            _ => json!({}),
        },
        _ => json!({}),
    }
}

fn number(bits: impl IntoIterator<Item = bool>) -> u32 {
    bits.into_iter().fold(0, |n, b| n << 1 | u32::from(b))
}

fn sib1(s: &SystemInformationBlockType1) -> Value {
    let access = &s.cell_access_related_info;
    let mut mcc = String::new(); // left out when it repeats the previous network's
    let digits = |d: &[MCC_MNC_Digit]| d.iter().map(|d| d.0.to_string()).collect::<String>();
    let plmns: Vec<String> = access
        .plmn_identity_list
        .0
        .iter()
        .map(|p| {
            if let Some(m) = &p.plmn_identity.mcc {
                mcc = digits(&m.0);
            }
            format!("{mcc}-{}", digits(&p.plmn_identity.mnc.0))
        })
        .collect();
    // SIB2 is implied by the first entry; SIB3 is value 0.
    let mut sibs: Vec<u8> = s
        .scheduling_info_list
        .0
        .iter()
        .flat_map(|i| &i.sib_mapping_info.0)
        .map(|t| t.0 + 3)
        .collect();
    sibs.push(2);
    sibs.sort_unstable();
    let mut o = Map::new();
    let mut put = |k: &str, v: Value| o.insert(k.to_string(), v);
    put(
        "cid",
        json!(number(access.cell_identity.0.iter().map(|b| *b))),
    );
    put(
        "tac",
        json!(number(access.tracking_area_code.0.iter().map(|b| *b))),
    );
    put("plmn", json!(plmns.first()));
    put("plmns", json!(plmns));
    put(
        "barred",
        json!(
            access.cell_barred.0
                == SystemInformationBlockType1CellAccessRelatedInfoCellBarred::BARRED
        ),
    );
    put("closed", json!(access.csg_indication.0));
    put("band", json!(s.freq_band_indicator.0));
    put(
        "minimum",
        json!(i32::from(s.cell_selection_info.q_rx_lev_min.0) * 2),
    );
    put("power", json!(s.p_max.as_ref().map(|p| p.0)));
    put("tdd", json!(s.tdd_config.is_some()));
    put("sibs", json!(sibs));
    Value::Object(o)
}

fn security(c: &SecurityModeCommand) -> Value {
    let SecurityModeCommandCriticalExtensions::C1(
        SecurityModeCommandCriticalExtensions_c1::SecurityModeCommand_r8(r),
    ) = &c.critical_extensions
    else {
        return json!({});
    };
    let a = &r.security_config_smc.security_algorithm_config;
    json!({ "facts": { "cipher": a.ciphering_algorithm.0, "integrity": a.integrity_prot_algorithm.0 } })
}

fn measurements(r: &MeasurementReport) -> Value {
    let MeasurementReportCriticalExtensions::C1(
        MeasurementReportCriticalExtensions_c1::MeasurementReport_r8(r),
    ) = &r.critical_extensions
    else {
        return json!({});
    };
    // Reported as steps: 1 dB above -141 dBm, and half a dB above -20 dB.
    let rsrp = |v: u8| i32::from(v) - 141;
    let rsrq = |v: u8| f64::from(v) / 2.0 - 20.0;
    let Some(MeasResultsMeasResultNeighCells::MeasResultListEUTRA(list)) =
        &r.meas_results.meas_result_neigh_cells
    else {
        return json!({});
    };
    let cells: Vec<Value> = list
        .0
        .iter()
        .map(|c| {
            json!({
                "pci": c.phys_cell_id.0,
                "signal": c.meas_result.rsrp_result.as_ref().map(|v| rsrp(v.0)),
                "rsrq": c.meas_result.rsrq_result.as_ref().map(|v| rsrq(v.0)),
            })
        })
        .collect();
    json!({ "neighbors": cells })
}

#[cfg(test)]
mod tests {
    use super::*;
    use rayhunter::gsmtap::LteRrcSubtype as R;

    /// Packs "value:bits" fields the way unaligned PER does.
    fn pack(fields: &[(u32, u32)]) -> Vec<u8> {
        let bits: Vec<u8> = fields
            .iter()
            .flat_map(|(v, n)| (0..*n).rev().map(move |i| (v >> i & 1) as u8))
            .collect();
        bits.chunks(8)
            .map(|c| c.iter().enumerate().fold(0, |b, (i, x)| b | x << (7 - i)))
            .collect()
    }

    #[test]
    fn reads_bandwidth() {
        let d = describe(GsmtapType::LteRrc(R::BcchBch), &pack(&[(5, 3), (0, 21)]));
        assert_eq!(d["facts"]["bandwidth"], 20.0);
    }

    #[test]
    fn reads_every_sib1_field() {
        let sib1 = pack(&[
            (0, 1),
            (1, 1), // c1, SIB1
            (0, 3),
            (0, 1), // no p-Max, TDD, extension; no CSG identity
            (1, 3), // two networks
            (1, 1),
            (0, 4),
            (0, 4),
            (1, 4),
            (0, 1),
            (0, 4),
            (1, 4),
            (1, 1), // 001-01
            (0, 1),
            (1, 1),
            (0, 4),
            (0, 4),
            (2, 4),
            (1, 1), // same country, 002
            (1234, 16),
            (26114, 28),
            (0, 1),
            (0, 1),
            (0, 1), // TAC, cell, barred, reselection, CSG
            (0, 1),
            (6, 6), // -64 * 2 dBm
            (6, 6), // band 7
            (0, 5),
            (0, 3),
            (2, 5),
            (0, 1),
            (0, 4),
            (0, 1),
            (2, 4), // one entry: SIB3 and SIB5
            (0, 3),
            (0, 5), // window, tag
            (0, 8),
        ]);
        let d = describe(GsmtapType::LteRrc(R::BcchDlSch), &sib1);
        assert_eq!(
            d["facts"],
            json!({
                "cid": 26114, "tac": 1234, "plmn": "001-01", "plmns": ["001-01", "001-002"], "barred": true,
                "closed": false, "band": 7, "minimum": -128, "power": null, "tdd": false, "sibs": [2, 3, 5],
            })
        );
    }

    #[test]
    fn garbage_says_nothing() {
        assert_eq!(
            describe(GsmtapType::LteRrc(R::BcchDlSch), &[0xff]),
            json!({})
        );
    }
}
