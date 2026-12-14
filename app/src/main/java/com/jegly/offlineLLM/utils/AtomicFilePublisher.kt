package com.jegly.offlineLLM.utils

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Publishes a completed file without deleting the previous destination first.
 *
 * The staging file must be a direct child of the destination directory so the
 * move stays on one filesystem. Atomic replacement is preferred; filesystems
 * that do not support it use the provider's replace operation as a fallback.
 */
internal object AtomicFilePublisher {
    fun publish(stagedFile: File, destinationFile: File): File {
        val destinationParent = destinationFile.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Destination must have a parent directory.")
        require(destinationParent.isDirectory) { "Destination directory does not exist." }
        require(destinationFile.name.isNotBlank() && destinationFile.name != "." && destinationFile.name != "..") {
            "Destination filename is invalid."
        }

        val staged = stagedFile.canonicalFile
        require(staged.parentFile == destinationParent) {
            "Staging file must be in the destination directory."
        }
        require(staged.isFile && staged.length() > 0L) {
            "Staging file is missing or empty."
        }

        // Build the destination from the canonical parent and a single path
        // segment; never follow a caller-controlled parent path during publish.
        val destination = File(destinationParent, destinationFile.name)
        try {
            Files.move(
                staged.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                staged.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
        return destination
    }
}
