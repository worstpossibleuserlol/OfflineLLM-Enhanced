#include "gguf.h"
#include <jni.h>

#include <cstdint>
#include <cstring>
#include <limits>
#include <string>

namespace {

constexpr size_t MAX_ARCHITECTURE_LENGTH = 128;
constexpr size_t MAX_CHAT_TEMPLATE_LENGTH = 65536;
constexpr uint32_t MIN_SUPPORTED_GGUF_VERSION = 2;

std::string validateContext(const gguf_context* context) {
    if (context == nullptr) {
        return "Could not parse GGUF metadata.";
    }

    const uint32_t version = gguf_get_version(context);
    if (version < MIN_SUPPORTED_GGUF_VERSION || version > GGUF_VERSION) {
        return "Unsupported GGUF version.";
    }

    if (gguf_get_n_tensors(context) <= 0) {
        return "The GGUF file contains no tensors.";
    }

    const int64_t architectureKey = gguf_find_key(context, "general.architecture");
    if (architectureKey < 0) {
        return "The GGUF model is missing general.architecture metadata.";
    }
    if (gguf_get_kv_type(context, architectureKey) != GGUF_TYPE_STRING) {
        return "The GGUF general.architecture field has an invalid type.";
    }

    const char* architecture = gguf_get_val_str(context, architectureKey);
    if (architecture == nullptr || architecture[0] == '\\0') {
        return "The GGUF model architecture is empty.";
    }
    const size_t architectureLength = std::strlen(architecture);
    if (architectureLength > MAX_ARCHITECTURE_LENGTH) {
        return "The GGUF model architecture metadata is too long.";
    }

    // A usable inference model must include a valid positive context length.
    const std::string contextKey = std::string(architecture) + ".context_length";
    const int64_t contextKeyId = gguf_find_key(context, contextKey.c_str());
    if (contextKeyId < 0) {
        return "The GGUF model is missing architecture context_length metadata.";
    }

    uint64_t contextLength = 0;
    switch (gguf_get_kv_type(context, contextKeyId)) {
        case GGUF_TYPE_UINT32:
            contextLength = gguf_get_val_u32(context, contextKeyId);
            break;
        case GGUF_TYPE_UINT64:
            contextLength = gguf_get_val_u64(context, contextKeyId);
            break;
        default:
            return "The GGUF context_length field has an invalid type.";
    }

    if (contextLength == 0 || contextLength > 131072) {
        return "The GGUF context_length value is outside the supported safety bounds.";
    }

    return {};
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getGGUFContextNativeHandle(
        JNIEnv* env, jobject /*thiz*/, jstring modelPath) {
    if (modelPath == nullptr) {
        return 0;
    }

    const char* modelPathCStr = env->GetStringUTFChars(modelPath, nullptr);
    if (modelPathCStr == nullptr) {
        return 0;
    }

    gguf_init_params initParams = { .no_alloc = true, .ctx = nullptr };
    gguf_context* context = gguf_init_from_file(modelPathCStr, initParams);
    env->ReleaseStringUTFChars(modelPath, modelPathCStr);
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getValidationErrorNative(
        JNIEnv* env, jobject /*thiz*/, jlong nativeHandle) {
    const auto* context = reinterpret_cast<const gguf_context*>(nativeHandle);
    const std::string error = validateContext(context);
    return env->NewStringUTF(error.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getContextSize(
        JNIEnv* /*env*/, jobject /*thiz*/, jlong nativeHandle) {
    const auto* context = reinterpret_cast<const gguf_context*>(nativeHandle);
    if (context == nullptr) {
        return -1;
    }

    const int64_t architectureKey = gguf_find_key(context, "general.architecture");
    if (architectureKey < 0 || gguf_get_kv_type(context, architectureKey) != GGUF_TYPE_STRING) {
        return -1;
    }

    const char* architecture = gguf_get_val_str(context, architectureKey);
    if (architecture == nullptr || architecture[0] == '\\0' ||
        std::strlen(architecture) > MAX_ARCHITECTURE_LENGTH) {
        return -1;
    }

    const std::string contextKey = std::string(architecture) + ".context_length";
    const int64_t keyId = gguf_find_key(context, contextKey.c_str());
    if (keyId < 0) {
        return -1;
    }

    switch (gguf_get_kv_type(context, keyId)) {
        case GGUF_TYPE_UINT32:
            return static_cast<jlong>(gguf_get_val_u32(context, keyId));
        case GGUF_TYPE_UINT64: {
            const uint64_t value = gguf_get_val_u64(context, keyId);
            return value <= static_cast<uint64_t>(std::numeric_limits<jlong>::max())
                ? static_cast<jlong>(value)
                : -1;
        }
        default:
            return -1;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getChatTemplate(
        JNIEnv* env, jobject /*thiz*/, jlong nativeHandle) {
    const auto* context = reinterpret_cast<const gguf_context*>(nativeHandle);
    if (context == nullptr) {
        return env->NewStringUTF("");
    }

    const int64_t keyId = gguf_find_key(context, "tokenizer.chat_template");
    if (keyId < 0 || gguf_get_kv_type(context, keyId) != GGUF_TYPE_STRING) {
        return env->NewStringUTF("");
    }

    const char* value = gguf_get_val_str(context, keyId);
    if (value == nullptr || std::strlen(value) > MAX_CHAT_TEMPLATE_LENGTH) {
        return env->NewStringUTF("");
    }
    return env->NewStringUTF(value);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getArchitecture(
        JNIEnv* env, jobject /*thiz*/, jlong nativeHandle) {
    const auto* context = reinterpret_cast<const gguf_context*>(nativeHandle);
    if (context == nullptr) {
        return env->NewStringUTF("");
    }

    const int64_t keyId = gguf_find_key(context, "general.architecture");
    if (keyId < 0 || gguf_get_kv_type(context, keyId) != GGUF_TYPE_STRING) {
        return env->NewStringUTF("");
    }

    const char* value = gguf_get_val_str(context, keyId);
    if (value == nullptr || value[0] == '\\0' ||
        std::strlen(value) > MAX_ARCHITECTURE_LENGTH) {
        return env->NewStringUTF("");
    }
    return env->NewStringUTF(value);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getTensorCount(
        JNIEnv* /*env*/, jobject /*thiz*/, jlong nativeHandle) {
    const auto* context = reinterpret_cast<const gguf_context*>(nativeHandle);
    if (context == nullptr) {
        return 0;
    }
    const int64_t count = gguf_get_n_tensors(context);
    return count > 0 ? static_cast<jlong>(count) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_freeGGUFContextNative(
        JNIEnv* /*env*/, jobject /*thiz*/, jlong nativeHandle) {
    gguf_context* context = reinterpret_cast<gguf_context*>(nativeHandle);
    if (context != nullptr) {
        gguf_free(context);
    }
}
