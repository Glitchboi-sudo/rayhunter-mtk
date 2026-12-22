// SPDX-License-Identifier: GPL-3.0-only
use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jint, jlong, jstring};
use std::panic::{AssertUnwindSafe, catch_unwind};

use crate::Session;

fn text(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn read(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(Into::into).unwrap_or_default()
}

/// Returns 0 when the recording's files cannot be created.
#[unsafe(no_mangle)]
pub extern "system" fn Java_mx_rayhunter_mtk_Native_open(
    mut env: JNIEnv,
    _: JClass,
    home: JString,
    analyzers: JString,
    base: JString,
) -> jlong {
    let (home, analyzers, base) = (
        read(&mut env, &home),
        read(&mut env, &analyzers),
        read(&mut env, &base),
    );
    match Session::new(&home, &analyzers, &base) {
        Ok(s) => Box::into_raw(Box::new(s)) as jlong,
        Err(_) => 0,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_mx_rayhunter_mtk_Native_catalog(mut env: JNIEnv, _: JClass) -> jstring {
    text(&mut env, &crate::catalog().to_string())
}

/// Returns `{"messages", "alerts", "max"}` or `{"error"}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_mx_rayhunter_mtk_Native_reanalyze(
    mut env: JNIEnv,
    _: JClass,
    home: JString,
    analyzers: JString,
    pcap: JString,
    report: JString,
) -> jstring {
    let (home, analyzers) = (read(&mut env, &home), read(&mut env, &analyzers));
    let (pcap, report) = (read(&mut env, &pcap), read(&mut env, &report));
    let result =
        catch_unwind(|| crate::reanalyze(&home, &analyzers, pcap.as_ref(), report.as_ref()));
    let out = match result {
        Ok(Ok(v)) => v,
        Ok(Err(e)) => serde_json::json!({ "error": e.to_string() }),
        Err(_) => serde_json::json!({ "error": "error interno del analizador" }),
    };
    text(&mut env, &out.to_string())
}

/// # Safety
/// `handle` must come from `open` and must not be used by two threads at once.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_mx_rayhunter_mtk_Native_process(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    ms: jlong,
    channel: jint,
    trace: jint,
    earfcn: jint,
    payload: JByteArray,
) -> jstring {
    let raw = env.convert_byte_array(&payload).unwrap_or_default();
    let session = unsafe { &mut *(handle as *mut Session) };
    let result = catch_unwind(AssertUnwindSafe(|| {
        session.process(ms as u64, channel as u32, trace as u32, earfcn, &raw)
    }));
    let out =
        result.unwrap_or_else(|_| serde_json::json!({ "skipped": "error interno del analizador" }));
    text(&mut env, &out.to_string())
}

/// # Safety
/// `handle` must come from `open` and must not be used afterwards.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_mx_rayhunter_mtk_Native_close(
    _: JNIEnv,
    _: JClass,
    handle: jlong,
) {
    drop(unsafe { Box::from_raw(handle as *mut Session) });
}
