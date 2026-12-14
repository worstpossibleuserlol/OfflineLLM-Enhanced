package com.jegly.offlineLLM.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile

@Serializable
data class StoredAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val relativePath: String,
    val kind: String,
    val details: String,
    val isTextIndexed: Boolean = false
)

/**
 * Conservative bounds for local image OCR. The recognizer sees only a sampled,
 * downscaled bitmap; the source image itself remains in app-private storage.
 */
internal object ImageOcrPolicy {
    const val MAX_FILE_BYTES = 20L * 1024L * 1024L
    const val MAX_EDGE = 1440
    const val MAX_SOURCE_PIXELS = 100_000_000L
    const val MAX_TEXT_CHARS = 20_000

    fun shouldProcess(fileBytes: Long, width: Int, height: Int): Boolean =
        fileBytes in 1L..MAX_FILE_BYTES &&
            width > 0 && height > 0 &&
            width.toLong() * height.toLong() <= MAX_SOURCE_PIXELS

    fun sampleSize(width: Int, height: Int): Int {
        require(width > 0 && height > 0) { "Image dimensions must be positive." }
        var sample = 1
        while (maxOf(width / sample, height / sample) > MAX_EDGE) {
            sample = sample shl 1
        }
        return sample
    }
}

/**
 * Keeps ML Kit's recognizer alive while any task still reads a bitmap. A timeout
 * stops waiting on the caller, but does not imply that the native task stopped.
 */
private class OcrRecognizerLease(private val recognizer: TextRecognizer) {
    private val activeTasks = AtomicInteger(0)
    private val closeRequested = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    fun track(bitmap: Bitmap): () -> Unit {
        activeTasks.incrementAndGet()
        return {
            if (!bitmap.isRecycled) bitmap.recycle()
            if (activeTasks.decrementAndGet() == 0) closeIfReady()
        }
    }

    fun close() {
        closeRequested.set(true)
        closeIfReady()
    }

    private fun closeIfReady() {
        if (closeRequested.get() && activeTasks.get() == 0 && closed.compareAndSet(false, true)) {
            recognizer.close()
        }
    }
}

private object PdfBoxRuntime {
    private val initialized = AtomicBoolean(false)

    fun initialize(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            try {
                PDFBoxResourceLoader.init(context.applicationContext)
            } catch (e: Exception) {
                initialized.set(false)
                throw e
            }
        }
    }
}

class LocalAttachmentStore(private val context: Context) {
    companion object {
        private const val MAX_ATTACHMENT_BYTES = 200L * 1024L * 1024L
        private val UUID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val FILE_NAME_PATTERN = Regex("^[A-Za-z0-9._-]{1,120}$")
        private val attachmentJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        /** Decode metadata defensively; invalid/legacy JSON must never become a filesystem path. */
        fun decodeAttachments(rawJson: String): List<StoredAttachment> =
            runCatching { attachmentJson.decodeFromString<List<StoredAttachment>>(rawJson) }
                .getOrDefault(emptyList())

        /**
         * Chat JSON exports carry metadata, not attachment bytes. Preserve the
         * descriptive fields on restore, but never trust a path supplied by an
         * archive or reuse an ID that could match a file already on this device.
         */
        fun unavailableAttachmentsForRestore(rawJson: String): String {
            val unavailable = decodeAttachments(rawJson).map { attachment ->
                attachment.copy(
                    id = UUID.randomUUID().toString(),
                    relativePath = "",
                    details = "Referenced by a chat backup; the original file was not included. Reattach it to use it.",
                    isTextIndexed = false
                )
            }
            return attachmentJson.encodeToString(unavailable)
        }

        /**
         * Resolve only files in attachments/<attachment-id>/<safe-name>.
         * The exact ID-to-folder binding prevents a restored chat backup from
         * pointing at and deleting another attachment by supplying a path.
         */
        fun fileFor(context: Context, attachment: StoredAttachment): File =
            resolveAttachmentFile(context.filesDir, attachment)

        internal fun resolveAttachmentFile(filesDir: File, attachment: StoredAttachment): File {
            require(UUID_PATTERN.matches(attachment.id)) { "Invalid attachment ID." }
            val prefix = "attachments/${attachment.id}/"
            val normalized = attachment.relativePath.replace('\\', '/')
            require(normalized.startsWith(prefix)) { "Attachment path does not match its ID." }
            val name = normalized.removePrefix(prefix)
            require(FILE_NAME_PATTERN.matches(name) && '/' !in name && '\\' !in name) {
                "Invalid attachment filename."
            }

            val appFiles = filesDir.canonicalFile
            val root = File(appFiles, "attachments").canonicalFile
            require(root.name == "attachments" && root.parentFile == appFiles) {
                "Attachment root is outside app storage."
            }
            val idDirectory = File(root, attachment.id).canonicalFile
            require(idDirectory.name == attachment.id && idDirectory.parentFile == root) {
                "Attachment directory is outside app storage."
            }
            val resolved = File(idDirectory, name).canonicalFile
            require(resolved.parentFile == idDirectory) { "Attachment path escapes its directory." }
            return resolved
        }

        /**
         * Removes only old, unreferenced UUID attachment folders. This pure
         * filesystem helper is companion-scoped so it can be exercised by JVM tests
         * without constructing Android Context or initializing PDFBox.
         */
        internal fun cleanupUnreferencedDirectories(
            root: File,
            referencedIds: Set<String>,
            cutoffTimeMillis: Long
        ): Int {
            if (!root.isDirectory) return 0
            val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return 0
            var removed = 0

            for (candidate in canonicalRoot.listFiles().orEmpty()) {
                if (!UUID_PATTERN.matches(candidate.name) ||
                    !candidate.isDirectory ||
                    candidate.name in referencedIds ||
                    candidate.lastModified() > cutoffTimeMillis
                ) continue

                val directory = runCatching { candidate.canonicalFile }.getOrNull() ?: continue
                if (directory.parentFile != canonicalRoot || directory.name != candidate.name) continue

                val children = directory.listFiles() ?: continue
                val safeChildren = children.all { child ->
                    runCatching {
                        child.canonicalFile.parentFile == directory && !child.isDirectory
                    }.getOrDefault(false)
                }
                if (!safeChildren) continue

                var allDeleted = true
                for (child in children) {
                    if (child.exists() && !child.delete()) allDeleted = false
                }
                if (allDeleted && directory.delete()) removed++
            }
            return removed
        }
    }

    init {
        PdfBoxRuntime.initialize(context)
    }

    suspend fun import(uri: Uri): StoredAttachment = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = queryDisplayName(uri) ?: "attachment-${UUID.randomUUID()}"
        val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val kind = classify(mime, safeName)
        val attachmentId = UUID.randomUUID().toString()
        val directory = File(context.filesDir, "attachments/$attachmentId").apply { mkdirs() }
        val destination = File(directory, safeName.ifBlank { "file" })
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("The selected file could not be opened.")
            input.use { source ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_ATTACHMENT_BYTES) throw IOException("Attachment exceeds the 200 MB import limit.")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
        } catch (e: Exception) {
            destination.delete()
            directory.delete()
            throw e
        }

        val extractedText = when (kind) {
            "image" -> DocumentTextExtractor.extractImage(destination)
            "document" -> DocumentTextExtractor.extract(destination)
            else -> null
        }
        val textIndexed = !extractedText.isNullOrBlank()
        val details = when {
            kind == "image" && textIndexed ->
                "Stored locally. Visible Latin-script text was extracted on-device for local search; general scene understanding still requires a compatible vision model and matching .mmproj projector."
            kind == "image" ->
                "Stored locally. No readable text was extracted; general scene understanding requires a compatible vision model and matching .mmproj projector."
            kind == "video" -> "Stored locally. Video can be sampled into keyframes for a compatible vision projector; its audio track is not extracted."
            kind == "audio" -> "Stored locally. WAV, MP3 and FLAC may be passed to a compatible audio-capable projector; other formats are not sent to the model."
            kind == "document" && textIndexed -> "Stored locally and text extracted for the local knowledge index."
            kind == "document" -> "Stored locally; this document may be encrypted, malformed, scanned-only, too large or a legacy format."
            else -> "Stored locally; no content parser is registered for this file type."
        }
        StoredAttachment(
            id = attachmentId,
            displayName = safeName,
            mimeType = mime,
            sizeBytes = total,
            sha256 = digest.digest().joinToString("") { "%02x".format(it) },
            relativePath = "attachments/$attachmentId/${destination.name}",
            kind = kind,
            details = details,
            isTextIndexed = textIndexed
        )
    }

    /**
     * Removes only old, unreferenced UUID attachment folders. A 24-hour grace
     * period protects recently-created drafts and gives partially completed
     * saves time to finish after transient process interruptions.
     */
    suspend fun cleanupUnreferenced(
        referencedIds: Set<String>,
        minimumAgeMillis: Long = 24L * 60L * 60L * 1000L
    ): Int = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, "attachments")
        cleanupUnreferencedDirectories(
            root = root,
            referencedIds = referencedIds,
            cutoffTimeMillis = System.currentTimeMillis() - minimumAgeMillis.coerceAtLeast(0L)
        )
    }

    fun fileFor(attachment: StoredAttachment): File = fileFor(context, attachment)

    suspend fun delete(attachment: StoredAttachment): Boolean = withContext(Dispatchers.IO) {
        val file = runCatching { fileFor(attachment) }.getOrNull() ?: return@withContext false
        val deleted = !file.exists() || file.delete()
        val parent = file.parentFile
        if (parent != null && parent.name == attachment.id && parent.list()?.isEmpty() == true) {
            parent.delete()
        }
        deleted
    }

    private fun queryDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        }

    private fun classify(mime: String, name: String): String {
        val lower = name.lowercase()
        return when {
            mime.startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".gif") -> "image"
            mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov") -> "video"
            mime.startsWith("audio/") || lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".m4a") || lower.endsWith(".ogg") -> "audio"
            mime.startsWith("text/") || DocumentTextExtractor.supports(name) ||
                lower.endsWith(".json") || lower.endsWith(".xml") || lower.endsWith(".doc") ||
                lower.endsWith(".xls") || lower.endsWith(".ppt") -> "document"
            else -> "file"
        }
    }
}

object DocumentTextExtractor {
    private const val MAX_TEXT_BYTES = 2L * 1024L * 1024L
    private const val MAX_TEXT_CHARS = 1_000_000
    private const val MAX_ZIP_ENTRIES = 4096
    private const val MAX_XML_ENTRY_BYTES = 4 * 1024 * 1024
    private const val MAX_TOTAL_XML_BYTES = 16 * 1024 * 1024
    private const val MAX_OFFICE_SHEETS = 24
    private const val MAX_PDF_BYTES = 40L * 1024L * 1024L
    private const val MAX_PDF_PAGES = 80
    private const val MIN_SELECTABLE_PDF_CHARS = 40
    private const val MAX_OCR_PAGES = 12
    private const val MAX_OCR_EDGE = 1440
    private const val OCR_TIMEOUT_SECONDS = 30L
    private const val MAX_ARCHIVE_BYTES = 100L * 1024L * 1024L

    private val plainTextExtensions = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm",
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "c", "h", "cpp",
        "hpp", "rs", "go", "yaml", "yml", "toml", "ini", "properties", "gradle",
        "sql", "sh", "bat", "log"
    )
    private val officeExtensions = setOf("docx", "xlsx", "pptx")

    fun supports(name: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in plainTextExtensions || extension in officeExtensions ||
            extension == "pdf" || extension in setOf("png", "jpg", "jpeg", "webp", "gif")
    }

    fun extract(file: File): String? {
        if (!file.isFile) return null
        val extension = file.extension.lowercase()
        return runCatching {
            when {
                extension in plainTextExtensions -> extractPlainText(file)
                extension == "pdf" -> extractPdf(file)
                extension in setOf("png", "jpg", "jpeg", "webp", "gif") -> extractImage(file)
                extension == "docx" -> extractDocx(file)
                extension == "xlsx" -> extractXlsx(file)
                extension == "pptx" -> extractPptx(file)
                else -> null
            }?.take(MAX_TEXT_CHARS)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun extractPlainText(file: File): String? {
        if (file.length() > MAX_TEXT_BYTES) return null
        val raw = file.readText(Charsets.UTF_8)
        return if (file.extension.lowercase() in setOf("html", "htm")) {
            raw.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?s)<[^>]+>"), " ")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        } else raw
    }

    /**
     * OCRs a single raster image locally with strict input and bitmap-size bounds.
     * This extracts readable text only; it does not describe objects or scenes.
     */
    internal fun extractImage(file: File): String? {
        if (file.length() > ImageOcrPolicy.MAX_FILE_BYTES) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (!ImageOcrPolicy.shouldProcess(file.length(), bounds.outWidth, bounds.outHeight)) return null

        val sample = ImageOcrPolicy.sampleSize(bounds.outWidth, bounds.outHeight)
        val bitmap = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return null
        var lease: OcrRecognizerLease? = null
        var handedToRecognizer = false
        try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val activeLease = OcrRecognizerLease(recognizer)
            lease = activeLease
            val task = recognizer.process(InputImage.fromBitmap(bitmap, 0))
            val releaseImage = activeLease.track(bitmap)
            handedToRecognizer = true
            val result = awaitOcrTask(task, releaseImage)
            return result.text.take(ImageOcrPolicy.MAX_TEXT_CHARS)
                .takeIf { it.isNotBlank() }
                ?.let { "Image OCR (Latin-script on-device recognizer):\n$it" }
        } finally {
            if (!handedToRecognizer && !bitmap.isRecycled) bitmap.recycle()
            // On timeout, this defers close until the in-flight ML Kit task
            // invokes its completion callback and releases the bitmap.
            lease?.close()
        }

    }

    private fun <T> awaitOcrTask(task: Task<T>, releaseImage: () -> Unit): T {
        try {
            return Tasks.await(task, OCR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } finally {
            if (task.isComplete) {
                releaseImage()
            } else {
                task.addOnCompleteListener { releaseImage() }
            }
        }
    }

    private fun extractPdf(file: File): String? {
        if (file.length() > MAX_PDF_BYTES) return null
        val selectableText = PDDocument.load(file).use { document ->
            val pageCount = minOf(document.numberOfPages, MAX_PDF_PAGES)
            if (pageCount == 0) return null
            val stripper = PDFTextStripper()
            val output = StringBuilder()
            for (page in 1..pageCount) {
                stripper.startPage = page
                stripper.endPage = page
                val pageText = stripper.getText(document)
                if (pageText.isNotBlank()) {
                    output.append(pageText).append('\n')
                    if (output.length >= MAX_TEXT_CHARS) break
                }
            }
            output.toString().take(MAX_TEXT_CHARS)
        }

        // Text-layer PDFs remain on the fast PDFBox path. Scanned PDFs get a bounded
        // local OCR pass using the bundled Latin recognizer; there is no cloud fallback.
        val readableCharacters = selectableText.count { it.isLetterOrDigit() }
        if (readableCharacters >= MIN_SELECTABLE_PDF_CHARS) return selectableText
        val recognized = runCatching { extractScannedPdf(file) }.getOrNull().orEmpty()
        return when {
            recognized.isBlank() -> selectableText.takeIf { it.isNotBlank() }
            selectableText.isBlank() -> recognized.take(MAX_TEXT_CHARS)
            else -> (selectableText + "\n" + recognized).take(MAX_TEXT_CHARS)
        }
    }

    private fun extractScannedPdf(file: File): String {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(descriptor)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val lease = OcrRecognizerLease(recognizer)
        try {
            val output = StringBuilder()
            val pages = minOf(renderer.pageCount, MAX_OCR_PAGES)
            for (index in 0 until pages) {
                val page = renderer.openPage(index)
                try {
                    val longestEdge = maxOf(page.width, page.height).coerceAtLeast(1)
                    val scale = minOf(1.0, MAX_OCR_EDGE.toDouble() / longestEdge.toDouble())
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    var handedToRecognizer = false
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val task = recognizer.process(InputImage.fromBitmap(bitmap, 0))
                        val releaseImage = lease.track(bitmap)
                        handedToRecognizer = true
                        val result = awaitOcrTask(task, releaseImage)
                        if (result.text.isNotBlank()) {
                            output.append("Page ").append(index + 1).append('\n')
                                .append(result.text).append('\n')
                        }
                    } finally {
                        // If rendering or recognizer initialization failed before a
                        // task took ownership, release synchronously. Once handed
                        // off, awaitOcrTask owns cleanup, including timeout cases.
                        if (!handedToRecognizer && !bitmap.isRecycled) bitmap.recycle()
                    }
                } finally {
                    page.close()
                }
                if (output.length >= MAX_TEXT_CHARS) break
            }
            return output.toString().take(MAX_TEXT_CHARS)
        } finally {
            lease.close()
            renderer.close()
            descriptor.close()
        }
    }

    private fun extractDocx(file: File): String? = withZip(file) { zip ->
        val xml = readZipEntry(zip, "word/document.xml", MAX_XML_ENTRY_BYTES) ?: return@withZip null
        collectXmlText(xml, setOf("t"), setOf("p"))
    }

    private fun extractPptx(file: File): String? = withZip(file) { zip ->
        val slideNames = zip.entries().asSequence()
            .map { it.name }
            .filter { it.matches(Regex("ppt/slides/slide[0-9]+\\.xml")) }
            .sortedBy { it.substringAfter("slide").substringBefore(".").toIntOrNull() ?: Int.MAX_VALUE }
            .take(MAX_OFFICE_SHEETS)
            .toList()
        if (slideNames.isEmpty()) return@withZip null

        val output = StringBuilder()
        var consumedXmlBytes = 0
        for (name in slideNames) {
            val xml = readZipEntry(zip, name, MAX_XML_ENTRY_BYTES) ?: continue
            consumedXmlBytes += xml.length
            if (consumedXmlBytes > MAX_TOTAL_XML_BYTES) break
            output.append(collectXmlText(xml, setOf("t"), setOf("p"))).append('\n')
            if (output.length >= MAX_TEXT_CHARS) break
        }
        output.toString().take(MAX_TEXT_CHARS)
    }

    private fun extractXlsx(file: File): String? = withZip(file) { zip ->
        var consumedXmlBytes = 0
        val sharedStringsXml = readZipEntry(zip, "xl/sharedStrings.xml", MAX_XML_ENTRY_BYTES)
        consumedXmlBytes += sharedStringsXml?.length ?: 0
        val sharedStrings = sharedStringsXml?.let(::parseSharedStrings).orEmpty()
        val sheetNames = zip.entries().asSequence()
            .map { it.name }
            .filter { it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) }
            .sortedBy { it.substringAfter("sheet").substringBefore(".").toIntOrNull() ?: Int.MAX_VALUE }
            .take(MAX_OFFICE_SHEETS)
            .toList()
        if (sheetNames.isEmpty()) return@withZip null

        val output = StringBuilder()
        for (name in sheetNames) {
            val xml = readZipEntry(zip, name, MAX_XML_ENTRY_BYTES) ?: continue
            consumedXmlBytes += xml.length
            if (consumedXmlBytes > MAX_TOTAL_XML_BYTES) break
            output.append(parseWorksheet(xml, sharedStrings)).append('\n')
            if (output.length >= MAX_TEXT_CHARS) break
        }
        output.toString().take(MAX_TEXT_CHARS)
    }

    private inline fun <T> withZip(file: File, block: (ZipFile) -> T): T? {
        if (file.length() > MAX_ARCHIVE_BYTES) return null
        ZipFile(file).use { zip ->
            val entries = zip.entries().asSequence().take(MAX_ZIP_ENTRIES + 1).toList()
            if (entries.size > MAX_ZIP_ENTRIES) return null
            return block(zip)
        }
    }

    private fun readZipEntry(zip: ZipFile, name: String, maxBytes: Int): String? {
        val entry = zip.getEntry(name) ?: return null
        if (entry.isDirectory || entry.size > maxBytes) return null
        zip.getInputStream(entry).use { input ->
            val bytes = readBounded(input, maxBytes) ?: return null
            return bytes.toString(Charsets.UTF_8)
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) return null
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun newXmlParser(xml: String): XmlPullParser =
        Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            runCatching {
                setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false)
            }
            setInput(StringReader(xml))
        }

    private fun localName(parser: XmlPullParser): String = parser.name.substringAfter(':')

    private fun collectXmlText(xml: String, textTags: Set<String>, paragraphTags: Set<String>): String {
        val parser = newXmlParser(xml)
        val output = StringBuilder()
        while (parser.next() != XmlPullParser.END_DOCUMENT && output.length < MAX_TEXT_CHARS) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> if (localName(parser) in textTags) output.append(parser.nextText())
                XmlPullParser.END_TAG -> if (localName(parser) in paragraphTags) output.append('\n')
            }
        }
        return output.toString().take(MAX_TEXT_CHARS)
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val parser = newXmlParser(xml)
        val result = mutableListOf<String>()
        var inString = false
        var current = StringBuilder()
        while (parser.next() != XmlPullParser.END_DOCUMENT && result.size < 100_000) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (localName(parser)) {
                    "si" -> { inString = true; current = StringBuilder() }
                    "t" -> if (inString) current.append(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (localName(parser) == "si" && inString) {
                    result += current.toString()
                    inString = false
                }
            }
        }
        return result
    }

    private fun parseWorksheet(xml: String, sharedStrings: List<String>): String {
        val parser = newXmlParser(xml)
        val output = StringBuilder()
        var inCell = false
        var cellReference = ""
        var cellType = ""
        var cellValue = StringBuilder()

        while (parser.next() != XmlPullParser.END_DOCUMENT && output.length < MAX_TEXT_CHARS) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (localName(parser)) {
                    "c" -> {
                        inCell = true
                        cellReference = parser.getAttributeValue(null, "r") ?: ""
                        cellType = parser.getAttributeValue(null, "t") ?: ""
                        cellValue = StringBuilder()
                    }
                    "v", "t" -> if (inCell) cellValue.append(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (localName(parser) == "c" && inCell) {
                    val rawValue = cellValue.toString()
                    val value = if (cellType == "s") {
                        rawValue.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                    } else rawValue
                    if (value.isNotBlank()) {
                        if (cellReference.isNotBlank()) output.append(cellReference).append(": ")
                        output.append(value).append('\t')
                    }
                    inCell = false
                } else if (localName(parser) == "row") output.append('\n')
            }
        }
        return output.toString()
    }
}
