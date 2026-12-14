#include "gguf.h"
#include <jni.h>
#include <string>

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getGGUFContextNativeHandle(JNIEnv* env, jobject thiz, jstring modelPath) {
    if (modelPath == nullptr) {
        return 0;
    }
    const char* modelPathCStr = env->GetStringUTFChars(modelPath, nullptr);
    if (modelPathCStr == nullptr) {
        return 0;
    }

    gguf_init_params initParams = { .no_alloc = true, .ctx = nullptr };
    gguf_context* ggufContext = gguf_init_from_file(modelPathCStr, initParams);
    env->ReleaseStringUTFChars(modelPath, modelPathCStr);
    return reinterpret_cast<jlong>(ggufContext);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getContextSize(JNIEnv* env, jobject thiz, jlong nativeHandle) {
    gguf_context* ggufContext = reinterpret_cast<gguf_context*>(nativeHandle);
    if (ggufContext == nullptr) {
        return -1;
    }
    int64_t architectureKeyId = gguf_find_key(ggufContext, "general.architecture");
    if (architectureKeyId == -1) {
        return -1;
    }
    std::string architecture = gguf_get_val_str(ggufContext, architectureKeyId);
    std::string contextLengthKey = architecture + ".context_length";
    int64_t contextLengthKeyId = gguf_find_key(ggufContext, contextLengthKey.c_str());
    if (contextLengthKeyId == -1) {
        return -1;
    }
    return static_cast<jlong>(gguf_get_val_u32(ggufContext, contextLengthKeyId));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getChatTemplate(JNIEnv* env, jobject thiz, jlong nativeHandle) {
    gguf_context* ggufContext = reinterpret_cast<gguf_context*>(nativeHandle);
    if (ggufContext == nullptr) {
        return env->NewStringUTF("");
    }
    int64_t chatTemplateKeyId = gguf_find_key(ggufContext, "tokenizer.chat_template");
    std::string chatTemplate;
    if (chatTemplateKeyId != -1) {
        chatTemplate = gguf_get_val_str(ggufContext, chatTemplateKeyId);
    }
    return env->NewStringUTF(chatTemplate.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getArchitecture(JNIEnv* env, jobject thiz, jlong nativeHandle) {
    gguf_context* ggufContext = reinterpret_cast<gguf_context*>(nativeHandle);
    if (ggufContext == nullptr) {
        return env->NewStringUTF("");
    }
    const int64_t architectureKeyId = gguf_find_key(ggufContext, "general.architecture");
    if (architectureKeyId == -1) {
        return env->NewStringUTF("");
    }
    const char* architecture = gguf_get_val_str(ggufContext, architectureKeyId);
    return env->NewStringUTF(architecture == nullptr ? "" : architecture);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_getTensorCount(JNIEnv* env, jobject thiz, jlong nativeHandle) {
    gguf_context* ggufContext = reinterpret_cast<gguf_context*>(nativeHandle);
    if (ggufContext == nullptr) {
        return 0;
    }
    return static_cast<jlong>(gguf_get_n_tensors(ggufContext));
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_GGUFReader_freeGGUFContextNative(JNIEnv* env, jobject thiz, jlong nativeHandle) {
    gguf_context* ggufContext = reinterpret_cast<gguf_context*>(nativeHandle);
    if (ggufContext != nullptr) {
        gguf_free(ggufContext);
    }
}
