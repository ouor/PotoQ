// ORT 세션 JNI (ADR-0001). Kotlin: app.potoq.core.ml.runtime.OrtNative
//
// ORT Java API 는 UINT16 텐서를 만들 수 없다(OnnxJavaType 에 UINT16 없음). SigLIP2 w8a16 은 입출력이 uint16 이라
// 스파이크(ortbench)와 같은 C++ API 로 세션을 직접 다룬다. libonnxruntime.so 는 onnxruntime-android-qnn AAR 의 것을 쓴다.
// 입력은 Kotlin 의 direct ByteBuffer 를 복사 없이 텐서로 감싼다. 출력은 0번 하나만, 호출자 버퍼에 복사한다.
#include <jni.h>
#include <onnxruntime_cxx_api.h>

#include <cstring>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

namespace {

Ort::Env& env() {
  static Ort::Env* e = [] {
    auto* x = new Ort::Env(ORT_LOGGING_LEVEL_WARNING, "potoq");
    x->DisableTelemetryEvents();  // 네트워크 격리(ADR-0007): 텔레메트리 이벤트를 만들지 않는다
    return x;
  }();
  return *e;
}

struct Session {
  Ort::Session session{nullptr};
  std::vector<std::string> inputNames;
  std::string outputName;
};

std::vector<std::string> strings(JNIEnv* jenv, jobjectArray arr) {
  std::vector<std::string> out;
  if (!arr) return out;
  jsize n = jenv->GetArrayLength(arr);
  for (jsize i = 0; i < n; ++i) {
    auto s = static_cast<jstring>(jenv->GetObjectArrayElement(arr, i));
    const char* c = jenv->GetStringUTFChars(s, nullptr);
    out.emplace_back(c);
    jenv->ReleaseStringUTFChars(s, c);
    jenv->DeleteLocalRef(s);
  }
  return out;
}

void throwJava(JNIEnv* jenv, const char* cls, const std::string& msg) {
  jclass c = jenv->FindClass(cls);
  if (c) jenv->ThrowNew(c, msg.c_str());
}

// ORT 오류 → OrtNativeException(code, message)
void throwOrt(JNIEnv* jenv, const Ort::Exception& e) {
  jclass c = jenv->FindClass("app/potoq/core/ml/runtime/OrtNativeException");
  if (!c) return;
  jmethodID ctor = jenv->GetMethodID(c, "<init>", "(ILjava/lang/String;)V");
  jstring m = jenv->NewStringUTF(e.what());
  auto ex = static_cast<jthrowable>(jenv->NewObject(c, ctor, static_cast<jint>(e.GetOrtErrorCode()), m));
  jenv->Throw(ex);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_app_potoq_core_ml_runtime_OrtNative_nativeCreate(
    JNIEnv* jenv, jclass, jstring jpath, jstring jep, jobjectArray epKeys, jobjectArray epValues,
    jobjectArray cfgKeys, jobjectArray cfgValues, jobjectArray dimNames, jlongArray dimValues, jint threads) {
  const char* cpath = jenv->GetStringUTFChars(jpath, nullptr);
  std::string path(cpath);
  jenv->ReleaseStringUTFChars(jpath, cpath);
  const char* cep = jenv->GetStringUTFChars(jep, nullptr);
  std::string ep(cep);
  jenv->ReleaseStringUTFChars(jep, cep);
  auto ek = strings(jenv, epKeys), ev = strings(jenv, epValues);
  auto ck = strings(jenv, cfgKeys), cv = strings(jenv, cfgValues);
  auto dn = strings(jenv, dimNames);
  std::vector<jlong> dv(dn.size());
  if (!dn.empty()) jenv->GetLongArrayRegion(dimValues, 0, static_cast<jsize>(dn.size()), dv.data());
  try {
    Ort::SessionOptions so;
    so.SetIntraOpNumThreads(threads);
    so.SetGraphOptimizationLevel(GraphOptimizationLevel::ORT_ENABLE_ALL);
    for (size_t i = 0; i < dn.size(); ++i) so.AddFreeDimensionOverrideByName(dn[i].c_str(), dv[i]);
    for (size_t i = 0; i < ck.size(); ++i) so.AddConfigEntry(ck[i].c_str(), cv[i].c_str());
    if (ep != "CPU") {
      std::unordered_map<std::string, std::string> opts;
      for (size_t i = 0; i < ek.size(); ++i) opts[ek[i]] = ev[i];
      so.AppendExecutionProvider(ep, opts);
    }
    auto s = std::make_unique<Session>();
    s->session = Ort::Session(env(), path.c_str(), so);
    Ort::AllocatorWithDefaultOptions alloc;
    for (size_t i = 0; i < s->session.GetInputCount(); ++i) {
      s->inputNames.emplace_back(s->session.GetInputNameAllocated(i, alloc).get());
    }
    s->outputName = s->session.GetOutputNameAllocated(0, alloc).get();
    return reinterpret_cast<jlong>(s.release());
  } catch (const Ort::Exception& e) {
    throwOrt(jenv, e);
  } catch (const std::exception& e) {
    throwJava(jenv, "java/lang/IllegalStateException", e.what());
  }
  return 0;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_app_potoq_core_ml_runtime_OrtNative_nativeInputNames(JNIEnv* jenv, jclass, jlong h) {
  auto* s = reinterpret_cast<Session*>(h);
  jobjectArray arr = jenv->NewObjectArray(static_cast<jsize>(s->inputNames.size()), jenv->FindClass("java/lang/String"), nullptr);
  for (size_t i = 0; i < s->inputNames.size(); ++i) {
    jstring js = jenv->NewStringUTF(s->inputNames[i].c_str());
    jenv->SetObjectArrayElement(arr, static_cast<jsize>(i), js);
    jenv->DeleteLocalRef(js);
  }
  return arr;
}

// 반환: 출력 바이트 수(출력 버퍼가 작으면 -필요 바이트 수).
extern "C" JNIEXPORT jlong JNICALL
Java_app_potoq_core_ml_runtime_OrtNative_nativeRun(
    JNIEnv* jenv, jclass, jlong h, jobjectArray inputs, jintArray types, jobjectArray shapes,
    jobject out, jobjectArray runKeys, jobjectArray runValues) {
  auto* s = reinterpret_cast<Session*>(h);
  try {
    const jsize n = jenv->GetArrayLength(inputs);
    if (n != static_cast<jsize>(s->inputNames.size())) {
      throwJava(jenv, "java/lang/IllegalArgumentException", "input count mismatch");
      return 0;
    }
    std::vector<jint> ty(n);
    jenv->GetIntArrayRegion(types, 0, n, ty.data());
    Ort::MemoryInfo mi = Ort::MemoryInfo::CreateCpu(OrtDeviceAllocator, OrtMemTypeCPU);
    std::vector<Ort::Value> values;
    std::vector<const char*> names;
    for (jsize i = 0; i < n; ++i) {
      jobject buf = jenv->GetObjectArrayElement(inputs, i);
      auto shapeArr = static_cast<jlongArray>(jenv->GetObjectArrayElement(shapes, i));
      std::vector<int64_t> shape(jenv->GetArrayLength(shapeArr));
      jenv->GetLongArrayRegion(shapeArr, 0, static_cast<jsize>(shape.size()), reinterpret_cast<jlong*>(shape.data()));
      void* data = jenv->GetDirectBufferAddress(buf);
      const size_t bytes = static_cast<size_t>(jenv->GetDirectBufferCapacity(buf));
      if (!data) {
        throwJava(jenv, "java/lang/IllegalArgumentException", "input must be a direct ByteBuffer");
        return 0;
      }
      values.push_back(Ort::Value::CreateTensor(mi, data, bytes, shape.data(), shape.size(),
                                                static_cast<ONNXTensorElementDataType>(ty[i])));
      names.push_back(s->inputNames[i].c_str());
      jenv->DeleteLocalRef(buf);
      jenv->DeleteLocalRef(shapeArr);
    }
    Ort::RunOptions ro;
    auto rk = strings(jenv, runKeys), rv = strings(jenv, runValues);
    for (size_t i = 0; i < rk.size(); ++i) ro.AddConfigEntry(rk[i].c_str(), rv[i].c_str());
    const char* outName = s->outputName.c_str();
    auto outs = s->session.Run(ro, names.data(), values.data(), names.size(), &outName, 1);
    auto info = outs[0].GetTensorTypeAndShapeInfo();
    size_t elem = 1;
    switch (info.GetElementType()) {
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT: case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32: elem = 4; break;
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_UINT16: case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT16:
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT16: elem = 2; break;
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64: elem = 8; break;
      default: elem = 1;
    }
    const size_t bytes = info.GetElementCount() * elem;
    void* dst = jenv->GetDirectBufferAddress(out);
    const size_t cap = static_cast<size_t>(jenv->GetDirectBufferCapacity(out));
    if (!dst || cap < bytes) return -static_cast<jlong>(bytes);
    std::memcpy(dst, outs[0].GetTensorRawData(), bytes);
    return static_cast<jlong>(bytes);
  } catch (const Ort::Exception& e) {
    throwOrt(jenv, e);
  } catch (const std::exception& e) {
    throwJava(jenv, "java/lang/IllegalStateException", e.what());
  }
  return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_app_potoq_core_ml_runtime_OrtNative_nativeClose(JNIEnv*, jclass, jlong h) {
  delete reinterpret_cast<Session*>(h);
}
