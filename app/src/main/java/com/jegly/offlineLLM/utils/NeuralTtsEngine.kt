package com.jegly.offlineLLM.utils

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.UUID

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
        require(outputFile.name.isNotBlank()) { "TTS output filename is missing." }
        require(outputFile.canonicalFile.parentFile == outputRoot) {
            "TTS output path must not contain a directory traversal."
        }
        if (!outputRoot.isDirectory && !outputRoot.mkdirs()) {
            throw IllegalStateException("Could not create the TTS output directory.")
        }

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
        var stagedFile: File? = null
        try {
            val audio = engine.generate(text = text, speed = speed)
            require(audio.samples.isNotEmpty()) { "Neural TTS returned no audio samples." }
            require(audio.sampleRate in 8_000..96_000) { "Neural TTS returned an unsupported sample rate." }

            // Keep the old output intact until the new WAV is complete and validated.
            // A unique sibling file also makes replacement safe when synthesis fails
            // or two calls happen to target the same filename.
            val temporary = File(outputRoot, ".${outputFile.name}.${UUID.randomUUID()}.pending")
            stagedFile = temporary
            check(audio.save(temporary.absolutePath) && temporary.isFile && temporary.length() > 44L) {
                "Neural TTS could not write a valid WAV output."
            }
            return AtomicFilePublisher.publish(temporary, outputFile)
        } finally {
            stagedFile?.let { runCatching { it.delete() } }
            engine.release()
        }
    }
}
