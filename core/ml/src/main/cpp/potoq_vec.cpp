// int8 768차원 벡터 브루트포스 + top-k (ADR-0005). Kotlin: app.potoq.core.ml.vector.NativeVectorKernel
// 점수 = dot(q_i8, v_i8) * q_scale * v_scale  (둘 다 L2 정규화 후 대칭 int8 → 코사인 근사)
#include <jni.h>
#include <arm_neon.h>
#include <algorithm>
#include <cstdint>
#include <vector>

namespace {
constexpr int kDim = 768;

inline int32_t dot768(const int8_t* a, const int8_t* b) {
  int32x4_t acc0 = vdupq_n_s32(0), acc1 = vdupq_n_s32(0), acc2 = vdupq_n_s32(0), acc3 = vdupq_n_s32(0);
  for (int i = 0; i < kDim; i += 64) {
    acc0 = vdotq_s32(acc0, vld1q_s8(a + i), vld1q_s8(b + i));
    acc1 = vdotq_s32(acc1, vld1q_s8(a + i + 16), vld1q_s8(b + i + 16));
    acc2 = vdotq_s32(acc2, vld1q_s8(a + i + 32), vld1q_s8(b + i + 32));
    acc3 = vdotq_s32(acc3, vld1q_s8(a + i + 48), vld1q_s8(b + i + 48));
  }
  return vaddvq_s32(vaddq_s32(vaddq_s32(acc0, acc1), vaddq_s32(acc2, acc3)));
}

struct Hit { float score; int32_t slot; };
}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_app_potoq_core_ml_vector_NativeVectorKernel_nativeTopK(
    JNIEnv* env, jclass, jobject vectors, jobject scales, jint count, jbyteArray query, jfloat queryScale,
    jlongArray allow, jint k, jfloat minScore, jintArray outSlots, jfloatArray outScores) {
  auto* vec = static_cast<const int8_t*>(env->GetDirectBufferAddress(vectors));
  auto* sc = static_cast<const float*>(env->GetDirectBufferAddress(scales));
  if (!vec || !sc || count < 0 || k <= 0) return -1;
  int8_t q[kDim];
  env->GetByteArrayRegion(query, 0, kDim, reinterpret_cast<jbyte*>(q));

  std::vector<int64_t> mask;
  if (allow) {
    mask.resize(env->GetArrayLength(allow));
    env->GetLongArrayRegion(allow, 0, static_cast<jsize>(mask.size()), reinterpret_cast<jlong*>(mask.data()));
  }
  std::vector<Hit> hits;
  hits.reserve(std::min<int>(count, 4096));
  for (int32_t s = 0; s < count; ++s) {
    if (allow) {
      size_t w = static_cast<size_t>(s) >> 6;
      if (w >= mask.size() || !((static_cast<uint64_t>(mask[w]) >> (s & 63)) & 1u)) continue;
    }
    const float vs = sc[s];
    if (vs <= 0.f) continue;  // 빈 slot(scale 0)
    const float score = static_cast<float>(dot768(q, vec + static_cast<size_t>(s) * kDim)) * vs * queryScale;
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
