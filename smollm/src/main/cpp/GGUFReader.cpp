// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
#include "gguf.h"
#include <jni.h>

#include <cstdint>
#include <limits>
#include <string>

extern "C" JNIEXPORT jlong JNICALL
Java_com_worstpossibleuserlol_offlinellm_smollm_GGUFReader_getGGUFContextNativeHandle(
        JNIEnv* env, jobject /*thiz*/, jstring modelPath) {
    if (modelPath == nullptr) return 0;

    const char* modelPathCStr = env->GetStringUTFChars(modelPath, nullptr);
    if (modelPathCStr == nullptr) return 0;

    gguf_init_params initParams = { .no_alloc = true, .ctx = nullptr };
    gguf_context* context = gguf_init_from_file(modelPathCStr, initParams);
    env->ReleaseStringUTFChars(modelPath, modelPathCStr);
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_worstpossibleuserlol_offlinellm_smollm_GGUFReader_getContextSize(
        JNIEnv* /*env*/, jobject /*thiz*/, jlong nativeHandle) {
    auto* context = reinterpret_cast<gguf_context*>(nativeHandle);
    if (context == nullptr) return -1;

    const int64_t architectureKeyId = gguf_find_key(context, "general.architecture");
    if (architectureKeyId < 0 ||
        gguf_get_kv_type(context, architectureKeyId) != GGUF_TYPE_STRING) {
        return -1;
    }

    const char* architectureValue = gguf_get_val_str(context, architectureKeyId);
    if (architectureValue == nullptr || architectureValue[0] == '\0' ||
        std::char_traits<char>::length(architectureValue) > 128) {
        return -1;
    }

    const std::string contextLengthKey = std::string(architectureValue) + ".context_length";
    const int64_t contextLengthKeyId = gguf_find_key(context, contextLengthKey.c_str());
    if (contextLengthKeyId < 0) return -1;

    switch (gguf_get_kv_type(context, contextLengthKeyId)) {
        case GGUF_TYPE_UINT32: {
            const uint32_t value = gguf_get_val_u32(context, contextLengthKeyId);
            return value > 0 ? static_cast<jlong>(value) : -1;
        }
        case GGUF_TYPE_UINT64: {
            const uint64_t value = gguf_get_val_u64(context, contextLengthKeyId);
            return value > 0 && value <= static_cast<uint64_t>(std::numeric_limits<jlong>::max())
                ? static_cast<jlong>(value)
                : -1;
        }
        default:
            return -1;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_worstpossibleuserlol_offlinellm_smollm_GGUFReader_getChatTemplate(
        JNIEnv* env, jobject /*thiz*/, jlong nativeHandle) {
    auto* context = reinterpret_cast<gguf_context*>(nativeHandle);
    if (context == nullptr) return env->NewStringUTF("");

    const int64_t keyId = gguf_find_key(context, "tokenizer.chat_template");
    if (keyId < 0 || gguf_get_kv_type(context, keyId) != GGUF_TYPE_STRING) {
        return env->NewStringUTF("");
    }

    const char* value = gguf_get_val_str(context, keyId);
    if (value == nullptr || std::char_traits<char>::length(value) > 65536) {
        return env->NewStringUTF("");
    }
    return env->NewStringUTF(value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_worstpossibleuserlol_offlinellm_smollm_GGUFReader_freeNativeHandle(
        JNIEnv* /*env*/, jobject /*thiz*/, jlong nativeHandle) {
    auto* context = reinterpret_cast<gguf_context*>(nativeHandle);
    if (context != nullptr) gguf_free(context);
}
