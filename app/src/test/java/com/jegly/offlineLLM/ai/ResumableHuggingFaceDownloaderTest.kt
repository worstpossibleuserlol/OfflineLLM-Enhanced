package com.jegly.offlineLLM.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ResumableHuggingFaceDownloaderTest {
    @Test
    fun interruptedTransferResumesFromSavedOffsetAndEtag() = runBlocking {
        val directory = java.nio.file.Files.createTempDirectory("hf-resume-").toFile()
        try {
            val first = FakeConnection(
                address = "https://huggingface.co/test-org/test-model/resolve/main/model.gguf",
                status = HttpURLConnection.HTTP_OK,
                headers = mapOf("ETag" to "\"stable-etag\""),
                contentLength = 8L,
                body = FailsAfterPrefix("GGUF".toByteArray())
            )
            val suffix = FakeConnection(
                address = "https://huggingface.co/test-org/test-model/resolve/main/model.gguf",
                status = HttpURLConnection.HTTP_PARTIAL,
                headers = mapOf(
                    "ETag" to "\"stable-etag\"",
                    "Content-Range" to "bytes 4-7/8"
                ),
                contentLength = 4L,
                body = ByteArrayInputStream("data".toByteArray())
            )
            val connections = ArrayDeque(listOf(first, suffix))
            val downloader = ResumableHuggingFaceDownloader(directory) {
                connections.removeFirst()
            }
            val payload = "GGUFdata".toByteArray()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(payload)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val modelFile = HubModelFile(
                repositoryId = "test-org/test-model",
                revision = "main",
                filename = "Q4_K_M/model.gguf",
                sizeBytes = payload.size.toLong(),
                sha256 = digest
            )

            val interrupted = runCatching { downloader.download(modelFile) }
            assertTrue("The first connection should preserve its partial bytes.", interrupted.isFailure)
            val partial = directory.listFiles()?.firstOrNull { it.name.endsWith(".part") }
            assertEquals(4L, partial?.length())

            val completed = downloader.download(modelFile)
            assertEquals(payload.toList(), completed.readBytes().toList())
            assertEquals("bytes=4-", suffix.requestedHeader("Range"))
            assertEquals("\"stable-etag\"", suffix.requestedHeader("If-Range"))
            assertTrue(directory.listFiles()?.none { it.name.endsWith(".part") } == true)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun existingFileWithWrongHashIsDownloadedAgain() = runBlocking {
        val directory = java.nio.file.Files.createTempDirectory("hf-integrity-").toFile()
        try {
            directory.mkdirs()
            val payload = "GGUFdata".toByteArray()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(payload)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val identity = "test-org/test-model\nmain\nmodel.gguf"
            val key = MessageDigest.getInstance("SHA-256")
                .digest(identity.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                .take(20)
            val destination = java.io.File(directory, "hf-$key-model.gguf")
            destination.writeBytes("GGUFxxxx".toByteArray())

            val response = FakeConnection(
                address = "https://huggingface.co/test-org/test-model/resolve/main/model.gguf",
                status = HttpURLConnection.HTTP_OK,
                headers = mapOf("ETag" to "\"fresh-etag\""),
                contentLength = payload.size.toLong(),
                body = ByteArrayInputStream(payload)
            )
            var opened = false
            val downloader = ResumableHuggingFaceDownloader(directory) {
                opened = true
                response
            }
            val modelFile = HubModelFile(
                repositoryId = "test-org/test-model",
                revision = "main",
                filename = "model.gguf",
                sizeBytes = payload.size.toLong(),
                sha256 = digest
            )

            val completed = downloader.download(modelFile)
            assertTrue("A corrupt existing destination must not bypass verification.", opened)
            assertEquals(payload.toList(), completed.readBytes().toList())
        } finally {
            directory.deleteRecursively()
        }
    }

    private class FailsAfterPrefix(private val prefix: ByteArray) : InputStream() {
        private var sent = false

        override fun read(): Int {
            if (!sent) {
                sent = true
                return prefix.first().toInt() and 0xff
            }
            throw IOException("Simulated interrupted connection")
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (sent) throw IOException("Simulated interrupted connection")
            sent = true
            prefix.copyInto(buffer, offset)
            return prefix.size
        }
    }

    private class FakeConnection(
        address: String,
        private val status: Int,
        private val headers: Map<String, String>,
        private val contentLength: Long,
        private val body: InputStream
    ) : HttpURLConnection(URL(address)) {
        private val requestHeaders = linkedMapOf<String, String>()

        override fun connect() {
            connected = true
        }

        override fun disconnect() {
            connected = false
        }

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int = status

        override fun getContentLengthLong(): Long = contentLength

        override fun getHeaderField(name: String?): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        override fun getInputStream(): InputStream = body

        override fun setRequestProperty(key: String, value: String) {
            requestHeaders[key.lowercase()] = value
        }

        fun requestedHeader(name: String): String? = requestHeaders[name.lowercase()]
    }
}
