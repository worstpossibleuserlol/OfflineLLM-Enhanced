package com.jegly.offlineLLM.utils

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.io.IOException
import java.nio.LongBuffer
import java.util.Locale
import kotlin.math.sqrt

data class TokenizedSentence(
    val tokenIds: LongArray,
    val attentionMask: LongArray
)

/**
 * Minimal, bounded BERT WordPiece tokenizer for common sentence-transformer ONNX exports.
 * It reads the vocab supplied beside the model and never downloads tokenizers or weights.
 */
internal class WordPieceTokenizer(
    vocabFile: File,
    private val maxSequenceLength: Int = 256
) {
    private val vocab: Map<String, Int>
    private val padId: Int
    private val unknownId: Int
    private val clsId: Int
    private val sepId: Int

    init {
        require(maxSequenceLength in 8..256) { "Embedding sequence length must be 8–256." }
        require(vocabFile.isFile && vocabFile.length() in 1L..MAX_VOCAB_BYTES) {
            "A local vocab.txt between 1 byte and 16 MiB is required."
        }
        val tokens = vocabFile.readLines(Charsets.UTF_8)
        require(tokens.size in 4..MAX_VOCAB_TOKENS) { "The WordPiece vocabulary size is outside the supported range." }
        require(tokens.distinct().size == tokens.size) { "The WordPiece vocabulary contains duplicate tokens." }
        vocab = tokens.withIndex().associate { it.value to it.index }
        padId = vocab["[PAD]"] ?: 0
        unknownId = vocab["[UNK]"] ?: throw IllegalArgumentException("vocab.txt must contain [UNK].")
        clsId = vocab["[CLS]"] ?: throw IllegalArgumentException("vocab.txt must contain [CLS].")
        sepId = vocab["[SEP]"] ?: throw IllegalArgumentException("vocab.txt must contain [SEP].")
    }

    fun encode(text: String): TokenizedSentence {
        val bounded = text.lowercase(Locale.ROOT).take(MAX_INPUT_CHARS)
        val basicTokens = BASIC_TOKEN_PATTERN.findAll(bounded).map { it.value }.toList()
        val wordPieces = ArrayList<Int>()
        for (token in basicTokens) {
            if (wordPieces.size >= maxSequenceLength - 2) break
            wordPieces += wordPiece(token, maxSequenceLength - 2 - wordPieces.size)
        }

        val ids = LongArray(maxSequenceLength) { padId.toLong() }
        val mask = LongArray(maxSequenceLength)
        ids[0] = clsId.toLong()
        mask[0] = 1L
        var cursor = 1
        for (id in wordPieces) {
            if (cursor >= maxSequenceLength - 1) break
            ids[cursor] = id.toLong()
            mask[cursor] = 1L
            cursor++
        }
        ids[cursor] = sepId.toLong()
        mask[cursor] = 1L
        return TokenizedSentence(ids, mask)
    }

    private fun wordPiece(token: String, limit: Int): List<Int> {
        if (limit <= 0) return emptyList()
        if (token.length > MAX_WORD_CHARS) return listOf(unknownId)
        val exact = vocab[token]
        if (exact != null) return listOf(exact)

        val pieces = ArrayList<Int>()
        var start = 0
        while (start < token.length && pieces.size < limit) {
            var end = token.length
            var match: Int? = null
            var matchEnd = start
            while (end > start) {
                val candidate = (if (start == 0) "" else "##") + token.substring(start, end)
                val found = vocab[candidate]
                if (found != null) {
                    match = found
                    matchEnd = end
                    break
                }
                end--
            }
            if (match == null) return listOf(unknownId)
            pieces += match
            start = matchEnd
        }
        return pieces
    }

    companion object {
        private const val MAX_VOCAB_BYTES = 16L * 1024L * 1024L
        private const val MAX_VOCAB_TOKENS = 100_000
        private const val MAX_INPUT_CHARS = 16_384
        private const val MAX_WORD_CHARS = 100
        private val BASIC_TOKEN_PATTERN = Regex("[\\p{L}\\p{N}]+|[^\\s\\p{L}\\p{N}]")
    }
}

/**
 * User-supplied local ONNX sentence-embedding runtime.
 *
 * Supported model inputs: input_ids, attention_mask and optional token_type_ids.
 * Supported output: FLOAT/FLOAT16 [batch, hidden] or [batch, sequence, hidden].
 * Rank-3 outputs use attention-mask mean pooling, then L2 normalization and int8-like
 * quantization for compact JSON index storage. No model or vocabulary is downloaded.
 */
class OnnxSentenceEmbeddingEngine(
    modelDirectory: File,
    private val maxSequenceLength: Int = 256,
    threads: Int = 2
) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val tokenizer = WordPieceTokenizer(File(modelDirectory, "vocab.txt"), maxSequenceLength)
    private val session: OrtSession
    private val inputNames: Set<String>
    private val outputName: String

    init {
        val modelFile = File(modelDirectory, "model.onnx")
        require(modelFile.isFile && modelFile.length() in 1L..MAX_MODEL_BYTES) {
            "Embedding model must be a local ONNX file no larger than 700 MiB."
        }
        require(threads in 1..4) { "Embedding runtime threads must be between 1 and 4." }

        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(threads)
            options.setInterOpNumThreads(1)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            session = environment.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }

        inputNames = session.inputNames
        require("input_ids" in inputNames && "attention_mask" in inputNames) {
            "ONNX model must expose input_ids and attention_mask inputs."
        }
        require(inputNames.all { it in SUPPORTED_INPUTS }) {
            "ONNX model has unsupported required inputs: " + (inputNames - SUPPORTED_INPUTS).joinToString()
        }
        outputName = listOf("sentence_embedding", "sentence_embeddings", "last_hidden_state")
            .firstOrNull { it in session.outputNames }
            ?: session.outputNames.firstOrNull()
            ?: throw IllegalArgumentException("ONNX model does not expose an output tensor.")
    }

    fun embed(text: String): List<Int> = embedBatch(listOf(text)).single()

    fun embedBatch(texts: List<String>): List<List<Int>> {
        require(texts.isNotEmpty() && texts.size <= MAX_BATCH_SIZE) {
            "Embedding batches must contain 1–" + MAX_BATCH_SIZE + " texts."
        }
        val encoded = texts.map(tokenizer::encode)
        val sequenceLength = encoded.first().tokenIds.size
        require(encoded.all { it.tokenIds.size == sequenceLength }) {
            "Tokenizer returned inconsistent sequence lengths."
        }

        val tokenCount = texts.size * sequenceLength
        val ids = LongArray(tokenCount)
        val mask = LongArray(tokenCount)
        val tokenTypes = LongArray(tokenCount)
        encoded.forEachIndexed { row, item ->
            System.arraycopy(item.tokenIds, 0, ids, row * sequenceLength, sequenceLength)
            System.arraycopy(item.attentionMask, 0, mask, row * sequenceLength, sequenceLength)
        }

        val shape = longArrayOf(texts.size.toLong(), sequenceLength.toLong())
        val tensors = linkedMapOf<String, OnnxTensor>()
        try {
            tensors["input_ids"] = OnnxTensor.createTensor(environment, LongBuffer.wrap(ids), shape)
            tensors["attention_mask"] = OnnxTensor.createTensor(environment, LongBuffer.wrap(mask), shape)
            if ("token_type_ids" in inputNames) {
                tensors["token_type_ids"] = OnnxTensor.createTensor(environment, LongBuffer.wrap(tokenTypes), shape)
            }

            session.run(tensors).use { result ->
                val output = result.get(outputName).orElseThrow {
                    IllegalStateException("ONNX embedding output '" + outputName + "' was not returned.")
                } as? OnnxTensor ?: throw IllegalStateException("ONNX embedding output is not a tensor.")
                val tensorInfo = output.info as? TensorInfo
                    ?: throw IllegalStateException("ONNX embedding output has no tensor metadata.")
                val outputShape = tensorInfo.shape
                val data = output.floatBuffer
                    ?: throw IllegalStateException("ONNX embedding output must be FLOAT or FLOAT16.")
                return poolAndQuantize(outputShape, data, encoded)
            }
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    override fun close() {
        session.close()
    }

    private fun poolAndQuantize(
        shape: LongArray,
        values: java.nio.FloatBuffer,
        encoded: List<TokenizedSentence>
    ): List<List<Int>> {
        require(shape.isNotEmpty() && shape[0] == encoded.size.toLong()) {
            "ONNX output batch dimension does not match the input batch."
        }

        val vectors = when (shape.size) {
            2 -> {
                val dimension = shape[1].toIntOrNullPositive()
                require(dimension in 1..MAX_EMBEDDING_DIMENSION) {
                    "ONNX pooled embedding dimension is outside the supported range."
                }
                require(values.limit() >= encoded.size * dimension) { "ONNX embedding output buffer is truncated." }
                List(encoded.size) { row ->
                    FloatArray(dimension) { column -> values.get(row * dimension + column) }
                }
            }
            3 -> {
                val outputSequenceLength = shape[1].toIntOrNullPositive()
                val dimension = shape[2].toIntOrNullPositive()
                require(outputSequenceLength in 1..maxSequenceLength) {
                    "ONNX output sequence length exceeds the configured tokenizer limit."
                }
                require(dimension in 1..MAX_EMBEDDING_DIMENSION) {
                    "ONNX token embedding dimension is outside the supported range."
                }
                val required = encoded.size * outputSequenceLength * dimension
                require(values.limit() >= required) { "ONNX token embedding output buffer is truncated." }
                List(encoded.size) { row ->
                    val vector = FloatArray(dimension)
                    var visibleTokens = 0
                    for (token in 0 until outputSequenceLength) {
                        if (token >= encoded[row].attentionMask.size || encoded[row].attentionMask[token] == 0L) continue
                        val base = (row * outputSequenceLength + token) * dimension
                        for (column in 0 until dimension) {
                            vector[column] += values.get(base + column)
                        }
                        visibleTokens++
                    }
                    require(visibleTokens > 0) { "Tokenizer returned an empty attention mask." }
                    for (column in vector.indices) vector[column] /= visibleTokens.toFloat()
                    vector
                }
            }
            else -> throw IllegalArgumentException("ONNX embedding output must have rank 2 or 3.")
        }
        return vectors.map(::quantizeNormalized)
    }

    companion object {
        private const val MAX_MODEL_BYTES = 700L * 1024L * 1024L
        private const val MAX_BATCH_SIZE = 8
        private const val MAX_EMBEDDING_DIMENSION = 4096
        private val SUPPORTED_INPUTS = setOf("input_ids", "attention_mask", "token_type_ids")

        internal fun quantizeNormalized(vector: FloatArray): List<Int> {
            require(vector.isNotEmpty() && vector.size <= MAX_EMBEDDING_DIMENSION) {
                "Embedding vector has an unsupported dimension."
            }
            require(vector.all { it.isFinite() }) { "Embedding vector contains a non-finite value." }
            val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
            if (norm <= 0f) return List(vector.size) { 0 }
            return vector.map { ((it / norm) * 127f).toInt().coerceIn(-127, 127) }
        }

        private fun Long.toIntOrNullPositive(): Int? =
            if (this in 1L..MAX_EMBEDDING_DIMENSION.toLong() * MAX_SEQUENCE_LENGTH_FACTOR) toInt() else null

        private const val MAX_SEQUENCE_LENGTH_FACTOR = 256
    }
}
