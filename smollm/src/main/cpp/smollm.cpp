#include "LLMInference.h"
#include "ggml-backend.h"
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

constexpr const char* kTag = "smollm-jni";
constexpr const char* kIllegalState = "java/lang/IllegalStateException";
constexpr const char* kIllegalArgument = "java/lang/IllegalArgumentException";

void throwJava(JNIEnv* env, const char* className, const char* message) noexcept {
    if (env == nullptr || env->ExceptionCheck()) return;
    jclass exceptionClass = env->FindClass(className);
    if (exceptionClass == nullptr) return; // FindClass already leaves a Java exception pending.
    env->ThrowNew(exceptionClass, message != nullptr ? message : "Unknown native inference error.");
    env->DeleteLocalRef(exceptionClass);
}

void throwUnknownJava(JNIEnv* env, const char* operation) noexcept {
    std::string message;
    try {
        message = std::string(operation) + " failed with an unknown native error.";
    } catch (...) {
        throwJava(env, kIllegalState, "Native inference failed with an unknown error.");
        return;
    }
    throwJava(env, kIllegalState, message.c_str());
}

class ScopedUtfChars {
public:
    ScopedUtfChars(JNIEnv* env, jstring value) noexcept
        : env_(env), value_(value), chars_(value != nullptr ? env->GetStringUTFChars(value, nullptr) : nullptr) {}

    ~ScopedUtfChars() {
        if (env_ != nullptr && value_ != nullptr && chars_ != nullptr) {
            env_->ReleaseStringUTFChars(value_, chars_);
        }
    }

    ScopedUtfChars(const ScopedUtfChars&) = delete;
    ScopedUtfChars& operator=(const ScopedUtfChars&) = delete;

    const char* get() const noexcept { return chars_; }
    bool valid() const noexcept { return value_ != nullptr && chars_ != nullptr; }

private:
    JNIEnv* env_;
    jstring value_;
    const char* chars_;
};

class ScopedLocalRef {
public:
    ScopedLocalRef(JNIEnv* env, jobject value) noexcept : env_(env), value_(value) {}
    ~ScopedLocalRef() {
        if (env_ != nullptr && value_ != nullptr) env_->DeleteLocalRef(value_);
    }
    ScopedLocalRef(const ScopedLocalRef&) = delete;
    ScopedLocalRef& operator=(const ScopedLocalRef&) = delete;
    jobject get() const noexcept { return value_; }
private:
    JNIEnv* env_;
    jobject value_;
};

LLMInference* checkedHandle(JNIEnv* env, jlong modelPtr) noexcept {
    if (modelPtr == 0) {
        throwJava(env, kIllegalState, "Native model handle is null or already closed.");
        return nullptr;
    }
    return reinterpret_cast<LLMInference*>(modelPtr);
}

} // namespace

// Loads the ggml backend plugins once. A failed attempt can be retried instead of
// permanently marking backend discovery complete.
extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_initBackends(JNIEnv* env, jobject /*thiz*/, jstring nativeLibDir) {
    static std::atomic_bool initialized{false};
    bool expected = false;
    if (!initialized.compare_exchange_strong(expected, true)) return;

    try {
        ScopedUtfChars directory(env, nativeLibDir);
        if (!directory.valid()) {
            initialized.store(false);
            if (!env->ExceptionCheck()) throwJava(env, kIllegalArgument, "Native library directory is missing.");
            return;
        }

        if (directory.get()[0] != '\0') {
            __android_log_print(ANDROID_LOG_INFO, "smollm-backends",
                                "loading backend plugins from %s", directory.get());
            ggml_backend_load_all_from_path(directory.get());
        } else {
            __android_log_print(ANDROID_LOG_WARN, "smollm-backends",
                                "nativeLibraryDir is empty; using default ggml backend discovery");
            ggml_backend_load_all();
        }

        const size_t count = ggml_backend_dev_count();
        __android_log_print(ANDROID_LOG_INFO, "smollm-backends",
                            "registry after load: %zu device(s)", count);
        for (size_t i = 0; i < count; ++i) {
            ggml_backend_dev_t device = ggml_backend_dev_get(i);
            const char* name = ggml_backend_dev_name(device);
            const char* description = ggml_backend_dev_description(device);
            const char* type = "OTHER";
            switch (ggml_backend_dev_type(device)) {
                case GGML_BACKEND_DEVICE_TYPE_CPU: type = "CPU"; break;
                case GGML_BACKEND_DEVICE_TYPE_GPU: type = "GPU"; break;
                case GGML_BACKEND_DEVICE_TYPE_IGPU: type = "IGPU"; break;
                case GGML_BACKEND_DEVICE_TYPE_ACCEL: type = "ACCEL"; break;
                default: break;
            }
            __android_log_print(ANDROID_LOG_INFO, "smollm-backends",
                                "device %zu: [%s] name=%s description=%s",
                                i, type, name != nullptr ? name : "?", description != nullptr ? description : "?");
        }
    } catch (const std::exception& error) {
        initialized.store(false);
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        initialized.store(false);
        throwUnknownJava(env, "Backend initialization");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_getGpuDeviceName(JNIEnv* env, jobject /*thiz*/) {
    std::string result;
    try {
        for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
            ggml_backend_dev_t device = ggml_backend_dev_get(i);
            const auto type = ggml_backend_dev_type(device);
            if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) {
                const char* description = ggml_backend_dev_description(device);
                if (description != nullptr) result = description;
                break;
            }
        }
    } catch (...) {
        result.clear();
    }
    return env->NewStringUTF(result.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_getBackendReport(JNIEnv* env, jobject /*thiz*/) {
    std::string output;
    try {
        for (size_t i = 0; i < ggml_backend_reg_count(); ++i) {
            ggml_backend_reg_t registration = ggml_backend_reg_get(i);
            const char* name = ggml_backend_reg_name(registration);
            output += name != nullptr ? name : "(unnamed)";

            auto getFeatures = reinterpret_cast<ggml_backend_get_features_t>(
                ggml_backend_reg_get_proc_address(registration, "ggml_backend_get_features"));
            if (getFeatures != nullptr) {
                output += " [";
                bool first = true;
                for (ggml_backend_feature* feature = getFeatures(registration);
                     feature != nullptr && feature->name != nullptr; feature++) {
                    if (!first) output += ' ';
                    output += feature->name;
                    if (feature->value != nullptr && std::strcmp(feature->value, "1") != 0) {
                        output += '=';
                        output += feature->value;
                    }
                    first = false;
                }
                output += ']';
            }
            output += '\n';
        }

        for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
            ggml_backend_dev_t device = ggml_backend_dev_get(i);
            const char* name = ggml_backend_dev_name(device);
            const char* description = ggml_backend_dev_description(device);
            const char* type = "?";
            switch (ggml_backend_dev_type(device)) {
                case GGML_BACKEND_DEVICE_TYPE_CPU: type = "CPU"; break;
                case GGML_BACKEND_DEVICE_TYPE_GPU: type = "GPU"; break;
                case GGML_BACKEND_DEVICE_TYPE_IGPU: type = "iGPU"; break;
                case GGML_BACKEND_DEVICE_TYPE_ACCEL: type = "ACCEL"; break;
                default: break;
            }
            output += "device ";
            output += name != nullptr ? name : "(unnamed)";
            output += " (";
            output += type;
            output += "): ";
            output += description != nullptr ? description : "";
            output += '\n';
        }
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
        return nullptr;
    } catch (...) {
        throwUnknownJava(env, "Backend report");
        return nullptr;
    }
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_loadModel(
    JNIEnv* env, jobject /*thiz*/, jstring modelPath, jfloat minP, jfloat temperature,
    jfloat topP, jint topK, jfloat repeatPenalty, jboolean storeChats, jlong contextSize,
    jstring chatTemplate, jint nThreads, jboolean useMmap, jboolean useMlock,
    jint nGpuLayers, jint nThreadsBatch, jboolean kvCacheQ8, jstring mmprojPath) {
    try {
        ScopedUtfChars model(env, modelPath);
        ScopedUtfChars chatTemplateValue(env, chatTemplate);
        ScopedUtfChars projector(env, mmprojPath);
        if (!model.valid() || !chatTemplateValue.valid() || !projector.valid()) {
            if (!env->ExceptionCheck()) {
                throwJava(env, kIllegalArgument, "Model path, chat template, or projector path is unavailable.");
            }
            return 0;
        }

        // Allocation is inside the guarded region: bad_alloc must never cross JNI.
        auto inference = std::make_unique<LLMInference>();
        inference->loadModel(
            model.get(), minP, temperature, topP, topK, repeatPenalty, storeChats,
            contextSize, chatTemplateValue.get(), nThreads, useMmap, useMlock,
            nGpuLayers, nThreadsBatch, kvCacheQ8, projector.get()
        );
        return reinterpret_cast<jlong>(inference.release());
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
        return 0;
    } catch (...) {
        throwUnknownJava(env, "Model load");
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_setGrammar(JNIEnv* env, jobject /*thiz*/, jlong modelPtr, jstring grammarString) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference == nullptr) return;
        ScopedUtfChars grammar(env, grammarString);
        if (!grammar.valid()) {
            if (!env->ExceptionCheck()) throwJava(env, kIllegalArgument, "Grammar string is unavailable.");
            return;
        }
        inference->setGrammar(grammar.get());
    } catch (const std::exception& error) {
        throwJava(env, kIllegalArgument, error.what());
    } catch (...) {
        throwUnknownJava(env, "Set grammar");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_addChatMessage(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr, jstring message, jstring role) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference == nullptr) return;
        ScopedUtfChars messageValue(env, message);
        ScopedUtfChars roleValue(env, role);
        if (!messageValue.valid() || !roleValue.valid()) {
            if (!env->ExceptionCheck()) throwJava(env, kIllegalArgument, "Message text or role is unavailable.");
            return;
        }
        inference->addChatMessage(messageValue.get(), roleValue.get());
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        throwUnknownJava(env, "Append chat message");
    }
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_getResponseGenerationSpeed(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        return inference != nullptr ? inference->getResponseGenerationTime() : 0.0f;
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
        return 0.0f;
    } catch (...) {
        throwUnknownJava(env, "Read generation speed");
        return 0.0f;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_getContextSizeUsed(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        return inference != nullptr ? inference->getContextSizeUsed() : 0;
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
        return 0;
    } catch (...) {
        throwUnknownJava(env, "Read context usage");
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_close(JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        if (modelPtr == 0) return; // close is intentionally idempotent.
        delete reinterpret_cast<LLMInference*>(modelPtr);
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        throwUnknownJava(env, "Close model");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_startCompletion(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr, jstring prompt) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference == nullptr) return;
        ScopedUtfChars promptValue(env, prompt);
        if (!promptValue.valid()) {
            if (!env->ExceptionCheck()) throwJava(env, kIllegalArgument, "Prompt is unavailable.");
            return;
        }
        inference->startCompletion(promptValue.get());
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        throwUnknownJava(env, "Start completion");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_startCompletionWithMedia(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr, jstring prompt,
    jobjectArray mediaPaths, jobjectArray mediaLabels) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference == nullptr) return;
        if (mediaPaths == nullptr || mediaLabels == nullptr) {
            throwJava(env, kIllegalArgument, "Media paths and labels are required.");
            return;
        }
        ScopedUtfChars promptValue(env, prompt);
        if (!promptValue.valid()) {
            if (!env->ExceptionCheck()) throwJava(env, kIllegalArgument, "Prompt is unavailable.");
            return;
        }

        const jsize pathCount = env->GetArrayLength(mediaPaths);
        const jsize labelCount = env->GetArrayLength(mediaLabels);
        if (env->ExceptionCheck()) return;
        if (pathCount != labelCount || pathCount < 1 || pathCount > 16) {
            throwJava(env, kIllegalArgument, "Media paths and labels must match (1 to 16 items).");
            return;
        }

        std::vector<std::string> paths;
        std::vector<std::string> labels;
        paths.reserve(static_cast<size_t>(pathCount));
        labels.reserve(static_cast<size_t>(labelCount));
        for (jsize index = 0; index < pathCount; ++index) {
            ScopedLocalRef pathObject(env, env->GetObjectArrayElement(mediaPaths, index));
            ScopedLocalRef labelObject(env, env->GetObjectArrayElement(mediaLabels, index));
            if (env->ExceptionCheck() || pathObject.get() == nullptr || labelObject.get() == nullptr) {
                if (!env->ExceptionCheck()) {
                    throwJava(env, kIllegalArgument, "Media path or label entry is null.");
                }
                return;
            }

            auto pathString = static_cast<jstring>(pathObject.get());
            auto labelString = static_cast<jstring>(labelObject.get());
            ScopedUtfChars pathValue(env, pathString);
            ScopedUtfChars labelValue(env, labelString);
            if (!pathValue.valid() || !labelValue.valid()) {
                if (!env->ExceptionCheck()) throwJava(env, kIllegalArgument, "Media path or label is unavailable.");
                return;
            }
            paths.emplace_back(pathValue.get());
            labels.emplace_back(labelValue.get());
        }
        inference->startCompletionWithMedia(promptValue.get(), paths, labels);
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        throwUnknownJava(env, "Start multimodal completion");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_completionLoop(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference == nullptr) return nullptr;
        const std::string response = inference->completionLoop();
        return env->NewStringUTF(response.c_str());
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
        return nullptr;
    } catch (...) {
        throwUnknownJava(env, "Completion loop");
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_requestStop(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference != nullptr) inference->requestStop();
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        throwUnknownJava(env, "Request completion stop");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_stopCompletion(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference != nullptr) inference->stopCompletion();
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
    } catch (...) {
        throwUnknownJava(env, "Finalize completion");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_requestBenchmarkStop(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference != nullptr) inference->requestBenchmarkStop();
    } catch (...) {
        // Cancellation is best-effort and must never mask the benchmark result.
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_prepareBenchmark(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference != nullptr) inference->prepareBenchmark();
    } catch (...) {
        // Preparation is a best-effort atomic flag reset.
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_resetBenchmark(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference != nullptr) inference->resetBenchmark();
    } catch (...) {
        // Reset is best-effort; the next benchmark starts a fresh session.
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_benchModel(
    JNIEnv* env, jobject /*thiz*/, jlong modelPtr, jint pp, jint tg, jint pl, jint nr) {
    try {
        auto* inference = checkedHandle(env, modelPtr);
        if (inference == nullptr) return nullptr;
        const std::string result = inference->benchModel(pp, tg, pl, nr);
        return env->NewStringUTF(result.c_str());
    } catch (const std::exception& error) {
        throwJava(env, kIllegalState, error.what());
        return nullptr;
    } catch (...) {
        throwUnknownJava(env, "Native benchmark");
        return nullptr;
    }
}
