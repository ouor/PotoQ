//! SigLIP2 토크나이저 JNI (ADR-0003). Kotlin 쪽: app.potoq.core.ml.tokenizer.SiglipTokenizer
//!
//! 규칙(코드 고정): 소문자화(Rust to_lowercase = Python str.lower 결과, 골든으로 확인) →
//! encode(add_special_tokens=true, 끝에 <eos>=1, BOS 없음) → 64 고정. 초과 시 63개 + <eos>, 패딩 <pad>=0 오른쪽.
use jni::objects::{JClass, JIntArray, JString};
use jni::sys::{jint, jlong};
use jni::JNIEnv;
use tokenizers::{PaddingParams, PaddingStrategy, Tokenizer, TruncationParams};

pub const MAX_TOKENS: usize = 64;

fn load(path: &str) -> Result<Tokenizer, String> {
    let mut tok = Tokenizer::from_file(path).map_err(|e| e.to_string())?;
    tok.with_padding(Some(PaddingParams {
        strategy: PaddingStrategy::Fixed(MAX_TOKENS),
        pad_id: 0,
        pad_token: "<pad>".into(),
        ..Default::default()
    }));
    tok.with_truncation(Some(TruncationParams { max_length: MAX_TOKENS, ..Default::default() }))
        .map_err(|e| e.to_string())?;
    Ok(tok)
}

/// 소문자화 후 id 64개. 반환: 패딩 아닌 토큰 수(attention 길이).
pub fn encode(tok: &Tokenizer, text: &str, out: &mut [u32; MAX_TOKENS]) -> Result<usize, String> {
    let e = tok.encode(text.to_lowercase(), true).map_err(|e| e.to_string())?;
    let ids = e.get_ids();
    if ids.len() != MAX_TOKENS {
        return Err(format!("unexpected length {}", ids.len()));
    }
    out.copy_from_slice(ids);
    Ok(e.get_attention_mask().iter().filter(|&&m| m != 0).count())
}

fn throw(env: &mut JNIEnv, msg: &str) {
    let _ = env.throw_new("java/lang/IllegalStateException", msg);
}

#[no_mangle]
pub extern "system" fn Java_app_potoq_core_ml_tokenizer_NativeTokenizer_nativeLoad(
    mut env: JNIEnv, _c: JClass, path: JString,
) -> jlong {
    let path: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => { throw(&mut env, &e.to_string()); return 0; }
    };
    match load(&path) {
        Ok(t) => Box::into_raw(Box::new(t)) as jlong,
        Err(e) => { throw(&mut env, &format!("tokenizer load failed: {e}")); 0 }
    }
}

#[no_mangle]
pub extern "system" fn Java_app_potoq_core_ml_tokenizer_NativeTokenizer_nativeEncode(
    mut env: JNIEnv, _c: JClass, handle: jlong, text: JString, out: JIntArray,
) -> jint {
    if handle == 0 { throw(&mut env, "closed"); return -1; }
    // SAFETY: handle 은 nativeLoad 가 만든 Box 이고 nativeFree 전까지 유효(Kotlin 쪽이 보장).
    let tok = unsafe { &*(handle as *const Tokenizer) };
    let text: String = match env.get_string(&text) {
        Ok(s) => s.into(),
        Err(e) => { throw(&mut env, &e.to_string()); return -1; }
    };
    let mut ids = [0u32; MAX_TOKENS];
    match encode(tok, &text, &mut ids) {
        Ok(n) => {
            let buf: Vec<jint> = ids.iter().map(|&x| x as jint).collect();
            if let Err(e) = env.set_int_array_region(&out, 0, &buf) { throw(&mut env, &e.to_string()); return -1; }
            n as jint
        }
        Err(e) => { throw(&mut env, &e); -1 }
    }
}

#[no_mangle]
pub extern "system" fn Java_app_potoq_core_ml_tokenizer_NativeTokenizer_nativeFree(
    _env: JNIEnv, _c: JClass, handle: jlong,
) {
    if handle != 0 {
        // SAFETY: nativeLoad 의 Box 를 한 번만 해제(Kotlin 쪽이 0 으로 바꿔 이중 해제 방지).
        unsafe { drop(Box::from_raw(handle as *mut Tokenizer)) };
    }
}
