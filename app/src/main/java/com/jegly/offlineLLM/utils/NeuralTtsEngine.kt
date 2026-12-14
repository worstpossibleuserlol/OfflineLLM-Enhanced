package com.jegly.offlineLLM.utils

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

object NeuralTtsModelPolicy {
    data class ModelFiles(
        val directory: File,
        val model: File,
        val tokens: File,
        val lexicon: File?
    )

    fun inspect(directory: File): ModelFiles {
        val root = directory.canonicalFile
        require(root.isDirectory) { "Neural TTS model folder is missing." }
        val model = File(root, "model.onnx").canonicalFile
        val tokens = File(root, "tokens.txt").canonicalFile
        val lexicon = File(root, "lexicon.txt").takeIf { it.isFile }?.canonicalFile
        require(model.parentFile == root && model.isFile && model.length() in 1024L..1024L * 1024L * 1024L) {
            "Neural TTS needs a model.onnx between 1 KiB and 1 GiB."
        }
        require(tokens.parentFile == root && tokens.isFile && tokens.length() in 1L..16L * 1024L * 1024L) {
            "Neural TTS needs a non-empty tokens.txt file."
        }
        if (lexicon != null) {
            require(lexicon.parentFile == root && lexicon.length() <= 32L * 1024L * 1024L) {
                "Neural TTS lexicon exceeds its safe size limit."
            }
        }
        return ModelFiles(root, model, tokens, lexicon)
    }

    fun validateText(text: String) {
        require(text.isNotBlank()) { "There is no text to synthesize." }
        require(text.length <= 4_000) { "Neural TTS is limited to 4,000 characters per request." }
    }

    /** Settings and UI state helper: a missing or malformed model is simply unavailable. */
    fun runCatchingInspect(directoryPath: String): Boolean =
        directoryPath.isNotBlank() && runCatching { inspect(File(directoryPath)) }.isSuccess

}

/** Local Sherpa-ONNX VITS speech synthesis. Model weights are imported by the user. */
object NeuralTtsEngine {
    fun synthesize(
        modelDirectory: File,
        text: String,
        outputFile: File,
        speed: Float = 1.0f,
        threads: Int = 2
    ): File {
        NeuralTtsModelPolicy.validateText(text)
        require(speed.isFinite() && speed in 0.5f..2.0f) { "Speech speed must be 0.5×–2.0×." }
        require(threads in 1..4) { "Neural TTS supports 1–4 CPU threads." }

        val modelFiles = NeuralTtsModelPolicy.inspect(modelDirectory)
        val outputRoot = outputFile.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("TTS output must have a parent directory.")
        require(outputFile.canonicalFile.parentFile == outputRoot) {
            "TTS output path must not contain a directory traversal."
        }
        outputRoot.mkdirs()

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = modelFiles.model.absolutePath,
                    tokens = modelFiles.tokens.absolutePath,
                    lexicon = modelFiles.lexicon?.absolutePath.orEmpty()
                ),
                numThreads = threads,
                provider = "cpu"
            )
        )
        val engine = OfflineTts(config = config)
        try {
            val audio = engine.generate(text = text, speed = speed)
            require(audio.samples.isNotEmpty()) { "Neural TTS returned no audio samples." }
            require(audio.sampleRate in 8_000..96_000) { "Neural TTS returned an unsupported sample rate." }
            if (outputFile.exists() && !outputFile.delete()) {
                throw IllegalStateException("Could not replace the previous synthesized audio.")
            }
            require(audio.save(outputFile.absolutePath) && outputFile.isFile && outputFile.length() > 44L) {
                "Neural TTS could not write a valid WAV output."
            }
            return outputFile
        } finally {
            engine.release()
        }
    }
}
