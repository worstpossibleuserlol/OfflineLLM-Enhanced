#include <jni.h>
#include <whisper.h>

#include <algorithm>
#include <cstdint>
#include <fstream>
#include <limits>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

constexpr uint64_t kMaximumWavBytes = 128ULL * 1024ULL * 1024ULL;
constexpr uint32_t kTargetSampleRate = 16000;
constexpr uint32_t kMaximumDurationSeconds = 15 * 60;

uint16_t readU16(const std::vector<uint8_t>& data, size_t offset) {
    if (offset + 2 > data.size()) throw std::runtime_error("Truncated WAV header.");
    return static_cast<uint16_t>(data[offset]) |
           static_cast<uint16_t>(data[offset + 1] << 8);
}

uint32_t readU32(const std::vector<uint8_t>& data, size_t offset) {
    if (offset + 4 > data.size()) throw std::runtime_error("Truncated WAV header.");
    return static_cast<uint32_t>(data[offset]) |
           (static_cast<uint32_t>(data[offset + 1]) << 8) |
           (static_cast<uint32_t>(data[offset + 2]) << 16) |
           (static_cast<uint32_t>(data[offset + 3]) << 24);
}

bool isFourCC(const std::vector<uint8_t>& data, size_t offset, const char* value) {
    return offset + 4 <= data.size() &&
           data[offset] == static_cast<uint8_t>(value[0]) &&
           data[offset + 1] == static_cast<uint8_t>(value[1]) &&
           data[offset + 2] == static_cast<uint8_t>(value[2]) &&
           data[offset + 3] == static_cast<uint8_t>(value[3]);
}

std::vector<float> readPcm16WavAsMono16k(const std::string& path) {
    std::ifstream stream(path, std::ios::binary | std::ios::ate);
    if (!stream) throw std::runtime_error("Could not open audio file.");
    const std::streamoff end = stream.tellg();
    if (end < 44 || static_cast<uint64_t>(end) > kMaximumWavBytes) {
        throw std::runtime_error("WAV must be between 44 bytes and 128 MiB.");
    }
    std::vector<uint8_t> bytes(static_cast<size_t>(end));
    stream.seekg(0, std::ios::beg);
    if (!stream.read(reinterpret_cast<char*>(bytes.data()), end)) {
        throw std::runtime_error("Could not read the complete WAV file.");
    }
    if (!isFourCC(bytes, 0, "RIFF") || !isFourCC(bytes, 8, "WAVE")) {
        throw std::runtime_error("Only RIFF/WAVE audio is supported by the bundled Whisper path.");
    }

    uint16_t format = 0;
    uint16_t channels = 0;
    uint16_t bitsPerSample = 0;
    uint32_t sampleRate = 0;
    size_t audioOffset = 0;
    size_t audioBytes = 0;
    bool foundFormat = false;
    bool foundData = false;

    size_t offset = 12;
    while (offset + 8 <= bytes.size()) {
        const uint32_t chunkSize = readU32(bytes, offset + 4);
        const size_t chunkStart = offset + 8;
        if (chunkSize > bytes.size() - chunkStart) {
            throw std::runtime_error("WAV chunk exceeds the file boundary.");
        }

        if (isFourCC(bytes, offset, "fmt ")) {
            if (chunkSize < 16) throw std::runtime_error("WAV format chunk is incomplete.");
            format = readU16(bytes, chunkStart);
            channels = readU16(bytes, chunkStart + 2);
            sampleRate = readU32(bytes, chunkStart + 4);
            bitsPerSample = readU16(bytes, chunkStart + 14);
            foundFormat = true;
        } else if (isFourCC(bytes, offset, "data") && !foundData) {
            audioOffset = chunkStart;
            audioBytes = chunkSize;
            foundData = true;
        }

        const uint64_t next = static_cast<uint64_t>(chunkStart) + chunkSize + (chunkSize & 1U);
        if (next > bytes.size()) break;
        offset = static_cast<size_t>(next);
    }

    if (!foundFormat || !foundData) throw std::runtime_error("WAV is missing a format or data chunk.");
    if (format != 1 || bitsPerSample != 16) {
        throw std::runtime_error("Whisper currently accepts PCM 16-bit WAV files only.");
    }
    if (channels < 1 || channels > 2) {
        throw std::runtime_error("Whisper currently accepts mono or stereo WAV files only.");
    }
    if (sampleRate < 8000 || sampleRate > 96000) {
        throw std::runtime_error("WAV sample rate must be between 8 kHz and 96 kHz.");
    }

    const size_t bytesPerFrame = static_cast<size_t>(channels) * sizeof(int16_t);
    if (audioBytes == 0 || audioBytes % bytesPerFrame != 0) {
        throw std::runtime_error("WAV audio data is empty or misaligned.");
    }
    const size_t frameCount = audioBytes / bytesPerFrame;
    if (frameCount > static_cast<size_t>(sampleRate) * kMaximumDurationSeconds) {
        throw std::runtime_error("Audio exceeds the 15-minute transcription limit.");
    }

    std::vector<float> mono;
    mono.reserve(frameCount);
    for (size_t frame = 0; frame < frameCount; ++frame) {
        const size_t frameOffset = audioOffset + frame * bytesPerFrame;
        const int16_t left = static_cast<int16_t>(readU16(bytes, frameOffset));
        float sample = static_cast<float>(left) / 32768.0f;
        if (channels == 2) {
            const int16_t right = static_cast<int16_t>(readU16(bytes, frameOffset + 2));
            sample = (sample + static_cast<float>(right) / 32768.0f) * 0.5f;
        }
        mono.push_back(sample);
    }

    if (sampleRate == kTargetSampleRate) return mono;

    const double scale = static_cast<double>(sampleRate) / kTargetSampleRate;
    const size_t outputCount = static_cast<size_t>(
        static_cast<double>(mono.size()) / scale
    );
    if (outputCount == 0 || outputCount > static_cast<size_t>(kTargetSampleRate) * kMaximumDurationSeconds) {
        throw std::runtime_error("Resampled audio length is outside the supported range.");
    }

    std::vector<float> resampled(outputCount);
    for (size_t index = 0; index < outputCount; ++index) {
        const double position = static_cast<double>(index) * scale;
        const size_t left = std::min(static_cast<size_t>(position), mono.size() - 1);
        const size_t right = std::min(left + 1, mono.size() - 1);
        const float fraction = static_cast<float>(position - static_cast<double>(left));
        resampled[index] = mono[left] + (mono[right] - mono[left]) * fraction;
    }
    return resampled;
}

std::string transcribe(
    const std::string& modelPath,
    const std::string& wavPath,
    const std::string& language,
    int threads
) {
    if (modelPath.empty() || wavPath.empty()) {
        throw std::runtime_error("Whisper model path and audio path are required.");
    }
    std::vector<float> samples = readPcm16WavAsMono16k(wavPath);
    if (samples.empty() || samples.size() > static_cast<size_t>(std::numeric_limits<int>::max())) {
        throw std::runtime_error("Audio contains no usable samples.");
    }

    whisper_context_params contextParams = whisper_context_default_params();
    contextParams.use_gpu = false;
    contextParams.flash_attn = false;

    whisper_context* rawContext = whisper_init_from_file_with_params(modelPath.c_str(), contextParams);
    if (rawContext == nullptr) throw std::runtime_error("Whisper could not load the selected model file.");
    std::unique_ptr<whisper_context, decltype(&whisper_free)> context(rawContext, &whisper_free);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::clamp(threads, 1, 4);
    params.no_context = true;
    params.no_timestamps = true;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.translate = false;
    const std::string safeLanguage = language.empty() ? "auto" : language;
    params.language = safeLanguage.c_str();
    params.detect_language = (safeLanguage == "auto");

    if (whisper_full(
            context.get(),
            params,
            samples.data(),
            static_cast<int>(samples.size())
        ) != 0) {
        throw std::runtime_error("Whisper transcription failed. Check the model/audio format and available memory.");
    }

    std::string output;
    const int segmentCount = whisper_full_n_segments(context.get());
    for (int index = 0; index < segmentCount; ++index) {
        const char* segment = whisper_full_get_segment_text(context.get(), index);
        if (segment == nullptr || segment[0] == '\0') continue;
        if (!output.empty()) output.push_back(' ');
        output.append(segment);
        if (output.size() > 32 * 1024) {
            output.resize(32 * 1024);
            break;
        }
    }
    if (output.empty()) throw std::runtime_error("Whisper did not recognize any speech.");
    return output;
}

jstring throwJava(JNIEnv* env, const char* className, const std::string& message) {
    jclass exceptionClass = env->FindClass(className);
    if (exceptionClass != nullptr) {
        env->ThrowNew(exceptionClass, message.c_str());
        env->DeleteLocalRef(exceptionClass);
    }
    return nullptr;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_WhisperRuntime_transcribeNative(
    JNIEnv* env,
    jobject,
    jstring modelPath,
    jstring wavPath,
    jstring language,
    jint threads
) {
    if (modelPath == nullptr || wavPath == nullptr || language == nullptr) {
        return throwJava(env, "java/lang/IllegalArgumentException", "Whisper arguments cannot be null.");
    }

    const char* modelChars = env->GetStringUTFChars(modelPath, nullptr);
    const char* wavChars = env->GetStringUTFChars(wavPath, nullptr);
    const char* languageChars = env->GetStringUTFChars(language, nullptr);
    if (modelChars == nullptr || wavChars == nullptr || languageChars == nullptr) {
        if (modelChars) env->ReleaseStringUTFChars(modelPath, modelChars);
        if (wavChars) env->ReleaseStringUTFChars(wavPath, wavChars);
        if (languageChars) env->ReleaseStringUTFChars(language, languageChars);
        return nullptr;
    }

    std::string model(modelChars);
    std::string wav(wavChars);
    std::string languageValue(languageChars);
    env->ReleaseStringUTFChars(modelPath, modelChars);
    env->ReleaseStringUTFChars(wavPath, wavChars);
    env->ReleaseStringUTFChars(language, languageChars);

    try {
        const std::string result = transcribe(model, wav, languageValue, threads);
        return env->NewStringUTF(result.c_str());
    } catch (const std::invalid_argument& error) {
        return throwJava(env, "java/lang/IllegalArgumentException", error.what());
    } catch (const std::exception& error) {
        return throwJava(env, "java/lang/IllegalStateException", error.what());
    } catch (...) {
        return throwJava(env, "java/lang/IllegalStateException", "Unknown Whisper native error.");
    }
}
