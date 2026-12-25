// int8 768차원 벡터 브루트포스 + top-k (ADR-0005). Kotlin: app.potoq.core.ml.vector.NativeVectorKernel
// 점수 = dot(q_i8, v_i8) * q_scale * v_scale  (둘 다 L2 정규화 후 대칭 int8 → 코사인 근사)
//
// 기본 빌드는 armv8-a(모든 arm64). armv8.2 dotprod(vdotq_s32)는 그 함수만 target 속성으로 켜고,
// 실행할 때 getauxval(AT_HWCAP) & HWCAP_ASIMDDP 로 고른다. 없는 기기(Cortex-A53/A73 등)는 vmull/vpadal NEON 경로.
#include <jni.h>
#include <arm_neon.h>
#include <sys/auxv.h>
#include <algorithm>
#include <cstdint>
#include <vector>

#ifndef HWCAP_ASIMDDP
#define HWCAP_ASIMDDP (1 << 20)
#endif

namespace {
constexpr int kDim = 768;

__attribute__((target("dotprod")))
int32_t dot768Dp(const int8_t* a, const int8_t* b) {
  int32x4_t acc0 = vdupq_n_s32(0), acc1 = vdupq_n_s32(0), acc2 = vdupq_n_s32(0), acc3 = vdupq_n_s32(0);
  for (int i = 0; i < kDim; i += 64) {
    acc0 = vdotq_s32(acc0, vld1q_s8(a + i), vld1q_s8(b + i));
    acc1 = vdotq_s32(acc1, vld1q_s8(a + i + 16), vld1q_s8(b + i + 16));
    acc2 = vdotq_s32(acc2, vld1q_s8(a + i + 32), vld1q_s8(b + i + 32));
    acc3 = vdotq_s32(acc3, vld1q_s8(a + i + 48), vld1q_s8(b + i + 48));
  }
  return vaddvq_s32(vaddq_s32(vaddq_s32(acc0, acc1), vaddq_s32(acc2, acc3)));
}

// int8×int8 → int16(최대 |-128·-128| = 16384, 넘치지 않음) → 짝 더해 int32 누적.
int32_t dot768Neon(const int8_t* a, const int8_t* b) {
  int32x4_t acc0 = vdupq_n_s32(0), acc1 = vdupq_n_s32(0);
  for (int i = 0; i < kDim; i += 16) {
    const int8x16_t va = vld1q_s8(a + i);
    const int8x16_t vb = vld1q_s8(b + i);
    acc0 = vpadalq_s16(acc0, vmull_s8(vget_low_s8(va), vget_low_s8(vb)));
    acc1 = vpadalq_s16(acc1, vmull_high_s8(va, vb));
  }
  return vaddvq_s32(vaddq_s32(acc0, acc1));
}

using DotFn = int32_t (*)(const int8_t*, const int8_t*);

DotFn pickDot() {
  return (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) ? dot768Dp : dot768Neon;
}

DotFn dotFn() {
  static const DotFn fn = pickDot();
  return fn;
}

struct Hit { float score; int32_t slot; };
}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_app_potoq_core_ml_vector_NativeVectorKernel_nativeHasDotProd(JNIEnv*, jclass) {
  return dotFn() == dot768Dp ? JNI_TRUE : JNI_FALSE;
}

/** 시험용: 강제로 [dotprod] 경로를 골라 두 벡터 내적. dotprod 가 없는 기기에서 dotprod=true 면 -1 없이 NEON 으로. */
extern "C" JNIEXPORT jint JNICALL
Java_app_potoq_core_ml_vector_NativeVectorKernel_nativeDot(JNIEnv* env, jclass, jbyteArray a, jbyteArray b, jboolean dotprod) {
  if (env->GetArrayLength(a) != kDim || env->GetArrayLength(b) != kDim) return 0;
  int8_t x[kDim], y[kDim];
  env->GetByteArrayRegion(a, 0, kDim, reinterpret_cast<jbyte*>(x));
  env->GetByteArrayRegion(b, 0, kDim, reinterpret_cast<jbyte*>(y));
  const bool dp = dotprod && dotFn() == dot768Dp;
  return dp ? dot768Dp(x, y) : dot768Neon(x, y);
}

extern "C" JNIEXPORT jint JNICALL
Java_app_potoq_core_ml_vector_NativeVectorKernel_nativeTopK(
    JNIEnv* env, jclass, jobject vectors, jobject scales, jint count, jbyteArray query, jfloat queryScale,
    jlongArray allow, jint k, jfloat minScore, jintArray outSlots, jfloatArray outScores) {
  auto* vec = static_cast<const int8_t*>(env->GetDirectBufferAddress(vectors));
  auto* sc = static_cast<const float*>(env->GetDirectBufferAddress(scales));
  if (!vec || !sc || count < 0 || k <= 0) return -1;
  // 경계 확인(리뷰 m11): 버퍼 용량·질의 길이·출력 길이.
  if (env->GetDirectBufferCapacity(vectors) < static_cast<jlong>(count) * kDim) return -1;
  if (env->GetDirectBufferCapacity(scales) < count) return -1;  // FloatBuffer 용량은 원소 수
  if (env->GetArrayLength(query) != kDim) return -1;
  if (env->GetArrayLength(outSlots) < k || env->GetArrayLength(outScores) < k) return -1;
  int8_t q[kDim];
  env->GetByteArrayRegion(query, 0, kDim, reinterpret_cast<jbyte*>(q));

  std::vector<int64_t> mask;
  if (allow) {
    mask.resize(env->GetArrayLength(allow));
    env->GetLongArrayRegion(allow, 0, static_cast<jsize>(mask.size()), reinterpret_cast<jlong*>(mask.data()));
  }
  const DotFn dot = dotFn();
  std::vector<Hit> hits;
  hits.reserve(std::min<int>(count, 4096));
  for (int32_t s = 0; s < count; ++s) {
    if (allow) {
      size_t w = static_cast<size_t>(s) >> 6;
      if (w >= mask.size() || !((static_cast<uint64_t>(mask[w]) >> (s & 63)) & 1u)) continue;
    }
    const float vs = sc[s];
    if (vs <= 0.f) continue;  // 빈 slot(scale 0)
    const float score = static_cast<float>(dot(q, vec + static_cast<size_t>(s) * kDim)) * vs * queryScale;
    if (score >= minScore) hits.push_back({score, s});
  }
  const size_t n = std::min<size_t>(hits.size(), static_cast<size_t>(k));
  auto cmp = [](const Hit& a, const Hit& b) { return a.score > b.score || (a.score == b.score && a.slot < b.slot); };
  if (hits.size() > n) std::nth_element(hits.begin(), hits.begin() + n, hits.end(), cmp);
  std::sort(hits.begin(), hits.begin() + n, cmp);
  std::vector<jint> slots(n);
  std::vector<jfloat> scores(n);
  for (size_t i = 0; i < n; ++i) { slots[i] = hits[i].slot; scores[i] = hits[i].score; }
  env->SetIntArrayRegion(outSlots, 0, static_cast<jsize>(n), slots.data());
  env->SetFloatArrayRegion(outScores, 0, static_cast<jsize>(n), scores.data());
  return static_cast<jint>(n);
}
