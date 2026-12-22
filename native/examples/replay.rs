// SPDX-License-Identifier: GPL-3.0-only
//! replay FRAMES [BASE]: runs a saved bridge stream through the detectors on a PC.
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let d = std::fs::read(&a[1]).unwrap();
    let mut s = rhmtk::Session::new("001-01", "{}", a.get(2).map_or("", |s| s)).unwrap();
    println!("detectores: {:?}", s.detectors());
    let mut o = 0;
    while o + 5 <= d.len() {
        let n = u32::from_be_bytes(d[o..o + 4].try_into().unwrap()) as usize;
        let f = &d[o + 4..o + 4 + n];
        o += 4 + n;
        if f[0] != 1 {
            println!("-- {}", String::from_utf8_lossy(&f[1..]));
            continue;
        }
        let u = |i: usize| u32::from_be_bytes(f[i..i + 4].try_into().unwrap());
        let ms = u64::from_be_bytes(f[1..9].try_into().unwrap());
        println!(
            "{} pci={} {}",
            u(17) as i32,
            u(21) as i32,
            s.process(ms, u(9), u(13), u(17) as i32, &f[25..])
        );
    }
}
