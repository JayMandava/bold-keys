#include <jni.h>
#include <string>
#include <cstring>
#include "c-api.h"
extern "C" JNIEXPORT jlong JNICALL Java_ai_boldkeys_ParakeetNative_load(JNIEnv* env,jobject,jstring dir) {
    const char* raw=env->GetStringUTFChars(dir,nullptr);
    if(!raw) return 0;
    std::string path(raw);
    env->ReleaseStringUTFChars(dir,raw);
    auto encoder=path+"/encoder.int8.onnx", decoder=path+"/decoder.int8.onnx",
         joiner=path+"/joiner.int8.onnx", tokens=path+"/tokens.txt";
    SherpaOnnxOfflineRecognizerConfig c{};
    c.feat_config.sample_rate=16000; c.feat_config.feature_dim=80;
    c.model_config.transducer.encoder=encoder.c_str();
    c.model_config.transducer.decoder=decoder.c_str();
    c.model_config.transducer.joiner=joiner.c_str();
    c.model_config.tokens=tokens.c_str();
    c.model_config.num_threads=2; c.model_config.provider="cpu"; c.model_config.model_type="nemo_transducer";
    c.decoding_method="greedy_search"; c.max_active_paths=4;
    return reinterpret_cast<jlong>(SherpaOnnxCreateOfflineRecognizer(&c));
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_ai_boldkeys_ParakeetNative_decode(JNIEnv* env,jobject,jlong handle,jfloatArray audio) {
    if (!handle || !audio) return nullptr;
    const auto n=env->GetArrayLength(audio);
    if(n<4000 || n>480000) return nullptr;
    auto* r=reinterpret_cast<const SherpaOnnxOfflineRecognizer*>(handle);
    auto* s=SherpaOnnxCreateOfflineStream(r);
    if(!s) return nullptr;
    auto* pcm=env->GetFloatArrayElements(audio,nullptr);
    if(!pcm) { SherpaOnnxDestroyOfflineStream(s); return nullptr; }
    SherpaOnnxAcceptWaveformOffline(s,16000,pcm,n);
    env->ReleaseFloatArrayElements(audio,pcm,JNI_ABORT);
    SherpaOnnxDecodeOfflineStream(r,s);
    auto* out=SherpaOnnxGetOfflineStreamResult(s);
    jbyteArray bytes=nullptr;
    if(out && out->text) {
        const auto size=std::strlen(out->text);
        bytes=env->NewByteArray(size);
        if(bytes) env->SetByteArrayRegion(bytes,0,size,reinterpret_cast<const jbyte*>(out->text));
    }
    if(out) SherpaOnnxDestroyOfflineRecognizerResult(out);
    SherpaOnnxDestroyOfflineStream(s);
    return bytes;
}
extern "C" JNIEXPORT void JNICALL Java_ai_boldkeys_ParakeetNative_close(JNIEnv*,jobject,jlong h) {
    if(h) SherpaOnnxDestroyOfflineRecognizer(reinterpret_cast<const SherpaOnnxOfflineRecognizer*>(h));
}
