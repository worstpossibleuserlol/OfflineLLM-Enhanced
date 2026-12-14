package com.jegly.offlineLLM.utils

import android.content.Context
import android.os.Build
import com.jegly.offlineLLM.BuildConfig
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

data class CrashReportInput(
    val timestampMillis: Long,
    val threadName: String,
    val androidRelease: String,
    val apiLevel: Int,
    val manufacturer: String,
    val device: String,
    val supportedAbis: List<String>,
    val exceptionChain: List<Pair<String, String>>,
    val stackFrames: List<String>,
    val appVersionName: String = "unknown",
    val appVersionCode: Int = 0
)

/**
 * A small, local-only last-crash record. It captures exception metadata only,
 * not conversations, prompts, model outputs, attachment names or file contents.
 */
object CrashReportFormatter {
    const val MAX_REPORT_CHARS = 32_000

    private val appPrivatePath = Regex("""/data/(?:user|user_de)/\d+/[^\s)]+""")
    private val legacyPrivatePath = Regex("""/data/data/[^\s)]+""")
    private val sharedStoragePath = Regex("""/storage/emulated/\d+/[^\s)]+""")
    private val fileUri = Regex("""file://[^\s)]+""")

    fun format(input: CrashReportInput): String = buildString {
        appendLine("OfflineLLM Enhanced — last crash")
        appendLine("App: ${safe(input.appVersionName)} (${input.appVersionCode})")
        appendLine("Time (epoch ms): ${input.timestampMillis}")
        appendLine("Thread: ${safe(input.threadName)}")
        appendLine("Android: ${safe(input.androidRelease)} (API ${input.apiLevel})")
        appendLine("Device: ${safe(input.manufacturer)} ${safe(input.device)}")
        appendLine("ABIs: ${input.supportedAbis.take(8).joinToString().ifBlank { "unknown" }}")
        appendLine()
        appendLine("Exception chain:")
        if (input.exceptionChain.isEmpty()) appendLine("- unknown")
        input.exceptionChain.take(8).forEachIndexed { index, entry ->
            appendLine("${index + 1}. ${safe(entry.first)}: ${safe(entry.second)}")
        }
        appendLine()
        appendLine("Stack frames:")
        input.stackFrames.take(100).forEach { frame ->
            appendLine("  at ${safe(frame)}")
        }
        appendLine()
        appendLine("Privacy: this report contains exception metadata only. Chat text, prompts, model outputs, attachment contents and private file paths are not intentionally recorded.")
        appendLine("This file is stored locally and is never uploaded automatically.")
    }.take(MAX_REPORT_CHARS)

    fun sanitize(value: String): String =
        value
            .replace(appPrivatePath, "<app-private-path>")
            .replace(legacyPrivatePath, "<app-private-path>")
            .replace(sharedStoragePath, "<shared-storage-path>")
            .replace(fileUri, "<file-uri>")
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .take(2_000)

    private fun safe(value: String): String = sanitize(value).ifBlank { "unknown" }
}

object CrashReportStore {
    private const val FILE_NAME = "last-crash.txt"

    fun record(context: Context, thread: Thread, throwable: Throwable) {
        val report = runCatching { buildReport(thread, throwable) }.getOrNull() ?: return
        val directory = File(context.filesDir, "diagnostics")
        if (!directory.isDirectory && !directory.mkdirs()) return

        val destination = File(directory, FILE_NAME)
        val temporary = File(directory, "$FILE_NAME.tmp")
        runCatching {
            temporary.writeText(report, Charsets.UTF_8)
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
        }.onFailure {
            runCatching { temporary.delete() }
        }
    }

    fun readLatest(context: Context): String? {
        val file = File(File(context.filesDir, "diagnostics"), FILE_NAME)
        if (!file.isFile || file.length() !in 1..(CrashReportFormatter.MAX_REPORT_CHARS * 4L)) return null
        return runCatching { file.readText(Charsets.UTF_8).take(CrashReportFormatter.MAX_REPORT_CHARS) }
            .getOrNull()
    }

    private fun buildReport(thread: Thread, throwable: Throwable): String {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val chain = mutableListOf<Pair<String, String>>()
        val frames = mutableListOf<String>()
        var current: Throwable? = throwable
        var depth = 0

        while (current != null && depth < 8 && visited.add(current)) {
            chain += current.javaClass.name to (current.message ?: "")
            current.stackTrace.take(100 - frames.size).forEach { frames += it.toString() }
            current = current.cause
            depth++
        }

        return CrashReportFormatter.format(
            CrashReportInput(
                timestampMillis = System.currentTimeMillis(),
                threadName = thread.name ?: "unknown",
                androidRelease = Build.VERSION.RELEASE ?: "unknown",
                apiLevel = Build.VERSION.SDK_INT,
                manufacturer = Build.MANUFACTURER ?: "unknown",
                device = Build.DEVICE ?: "unknown",
                supportedAbis = Build.SUPPORTED_ABIS.toList(),
                exceptionChain = chain,
                stackFrames = frames,
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE
            )
        )
    }
}
