package com.jegly.offlineLLM.ai

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * File-name and destination policy for untrusted document-provider model imports.
 * Keeps imported models directly inside the private models directory and never
 * replaces an existing model file just because its display name is the same.
 */
object ModelImportPolicy {
    private const val DEFAULT_STAGING_MAX_AGE_MILLIS = 24L * 60L * 60L * 1000L
    private val safeStem = Regex("[^A-Za-z0-9._-]+")

    fun sanitizeGgufFileName(displayName: String?): String? {
        val raw = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        if (!leaf.endsWith(".gguf", ignoreCase = true)) return null

        val originalStem = leaf.dropLast(5)
        val stem = originalStem
            .replace(safeStem, "_")
            .trim('.', '_', '-')
            .take(110)
        if (stem.isBlank()) return null
        return "$stem.gguf"
    }

    fun nextAvailableFile(directory: File, safeFileName: String): File {
        require(sanitizeGgufFileName(safeFileName) == safeFileName) {
            "A sanitized GGUF filename is required."
        }
        val base = safeFileName.removeSuffix(".gguf")
        var candidate = File(directory, safeFileName)
        var suffix = 2
        while (candidate.exists()) {
            candidate = File(directory, base + "_" + suffix + ".gguf")
            suffix++
        }
        require(candidate.parentFile?.canonicalFile == directory.canonicalFile) {
            "Model destination escaped the models directory."
        }
        return candidate
    }


    /**
     * Recognizes only this app's temporary model-import files. Network download
     * partials use a different naming scheme and must be retained for resume.
     */
    fun isAbandonedImportStagingFile(
        file: File,
        modelsDirectory: File,
        nowMillis: Long = System.currentTimeMillis(),
        staleAfterMillis: Long = DEFAULT_STAGING_MAX_AGE_MILLIS
    ): Boolean {
        if (staleAfterMillis <= 0L) return false
        val root = runCatching { modelsDirectory.canonicalFile }.getOrNull() ?: return false
        val candidate = runCatching { file.canonicalFile }.getOrNull() ?: return false
        if (candidate.parentFile != root || !candidate.isFile || candidate.extension != "part") return false
        val name = candidate.name
        if (!name.startsWith(".model-import-") && !name.startsWith(".bundled-model-")) return false

        // A second ModelManager can be created while an import is in progress.
        // Preserve recent staging files; only clean files old enough to be from a
        // process that is very unlikely still to be running.
        val modified = candidate.lastModified()
        if (modified <= 0L || modified > nowMillis) return false
        return nowMillis - modified >= staleAfterMillis
    }

    /**
     * Atomically publishes a verified staged file over its destination.
     *
     * Both files must live in the same canonical directory so the filesystem move
     * cannot cross a volume. If the filesystem cannot guarantee an atomic replace,
     * fail without deleting the previous destination.
     */
    @Throws(IOException::class)
    fun atomicReplaceStagedFile(stagedFile: File, destination: File) {
        val staged = stagedFile.canonicalFile
        val target = destination.canonicalFile
        require(staged.isFile && staged.length() > 0L) {
            "Staged model file is missing or empty."
        }
        require(staged.parentFile == target.parentFile && staged != target) {
            "Staged and destination model files must be different files in the same directory."
        }
        try {
            Files.move(
                staged.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (e: AtomicMoveNotSupportedException) {
            throw IOException("The models filesystem does not support atomic model publication.", e)
        }
    }

    /** Fingerprints are SHA-256 hex strings; blank or malformed metadata is never a match. */
    fun hasSameFingerprint(existingSha256: String, candidateSha256: String): Boolean {
        val valid = Regex("(?i)^[0-9a-f]{64}$")
        return valid.matches(existingSha256) &&
            valid.matches(candidateSha256) &&
            existingSha256.equals(candidateSha256, ignoreCase = true)
    }
}
