package com.jegly.offlineLLM.ai

import java.io.File

internal enum class DownloadDuplicateResolution {
    REUSE_EXISTING,
    DISCARD_NEW_DOWNLOAD,
    STALE_EXISTING_RECORD
}

/** Makes a resumed queue registration idempotent without trusting an arbitrary file path. */
internal object ModelDownloadRegistrationPolicy {
    fun resolve(existingPath: String, downloadedFile: File): DownloadDuplicateResolution {
        val existing = runCatching { File(existingPath).canonicalFile }.getOrNull()
            ?: return DownloadDuplicateResolution.STALE_EXISTING_RECORD
        val candidate = runCatching { downloadedFile.canonicalFile }.getOrNull()
            ?: return DownloadDuplicateResolution.STALE_EXISTING_RECORD

        return when {
            existing == candidate && candidate.isFile ->
                DownloadDuplicateResolution.REUSE_EXISTING
            existing.isFile && candidate.isFile ->
                DownloadDuplicateResolution.DISCARD_NEW_DOWNLOAD
            else -> DownloadDuplicateResolution.STALE_EXISTING_RECORD
        }
    }
}
