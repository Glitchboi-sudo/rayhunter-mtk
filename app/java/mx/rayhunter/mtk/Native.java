// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

/** Rayhunter's detectors, compiled from the EFF's Rust library. See native/src/jni_api.rs. */
final class Native {
    static { System.loadLibrary("rhmtk"); }
    static native String catalog();
    static native long open(String homePlmn, String analyzers, String base);
    static native String process(long handle, long ms, int channel, int trace, int earfcn, byte[] payload);
    static native void close(long handle);
    static native String reanalyze(String homePlmn, String analyzers, String pcap, String report);
    private Native() { }
}
