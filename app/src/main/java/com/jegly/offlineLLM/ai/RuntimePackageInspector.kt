package com.jegly.offlineLLM.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import java.util.Locale

enum class RuntimePackageFormat {
    GGUF,
    MLC_LLM,
    MNN,
    UNKNOWN
}

enum class RuntimeAvailability {
    AVAILABLE,
    PACKAGE_REQUIRED,
    NATIVE_RUNTIME_REQUIRED
}

data class RuntimePackageInspection(
    val format: RuntimePackageFormat,
    val displayName: String,
    val root: File,
    val modelFiles: List<File>,
    val modelLibrary: String? = null,
    val detail: String
)

data class RuntimeBackendDescriptor(
    val id: String,
    val displayName: String,
    val packageFormat: RuntimePackageFormat,
    val availability: RuntimeAvailability,
    val requirement: String
)

/**
 * Format and capability boundary for distinct Android inference engines.
 *
 * GGUF is handled by the existing llama.cpp runtime. MLC and MNN are deliberately
 * recognized as separate package formats, but are not advertised as runnable until
 * their matching model library/native engine has actually been packaged.
 */
object RuntimePackageInspector {
    private const val MAX_CONFIG_BYTES = 4L * 1024L * 1024L
    private const val MAX_PACKAGE_ENTRIES = 4096
    private const val MAX_SCAN_DEPTH = 4
    private val json = Json { ignoreUnknownKeys = true }

    val backends = listOf(
        RuntimeBackendDescriptor(
            id = "llama.cpp",
            displayName = "llama.cpp",
            packageFormat = RuntimePackageFormat.GGUF,
            availability = RuntimeAvailability.AVAILABLE,
            requirement = "GGUF model; current bundled native runtime."
        ),
        RuntimeBackendDescriptor(
            id = "mlc-llm",
            displayName = "MLC-LLM",
            packageFormat = RuntimePackageFormat.MLC_LLM,
            availability = RuntimeAvailability.NATIVE_RUNTIME_REQUIRED,
            requirement = "Generated mlc4j/TVM Android runtime and a model-specific MLC package/library."
        ),
        RuntimeBackendDescriptor(
            id = "mnn",
            displayName = "MNN",
            packageFormat = RuntimePackageFormat.MNN,
            availability = RuntimeAvailability.NATIVE_RUNTIME_REQUIRED,
            requirement = "MNN Android native runtime, JNI adapter, and an MNN model package."
        )
    )

    fun inspect(input: File): RuntimePackageInspection {
        val candidate = try {
            input.canonicalFile
        } catch (e: IOException) {
            throw IllegalArgumentException("Could not resolve the selected model path.", e)
        }
        require(candidate.exists()) { "Selected runtime package does not exist." }
        return when {
            candidate.isFile && candidate.extension.equals("gguf", ignoreCase = true) -> inspectGguf(candidate)
            candidate.isDirectory -> inspectDirectory(candidate)
            else -> throw IllegalArgumentException(
                "Unsupported model input. Choose a GGUF file, an MLC package folder, or an MNN package folder."
            )
        }
    }

    private fun inspectGguf(file: File): RuntimePackageInspection {
        require(file.length() >= 4L) { "GGUF file is too small." }
        val magic = ByteArray(4)
        file.inputStream().use { input ->
            require(input.read(magic) == 4 &&
                magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                "Selected file does not have a GGUF header."
            }
        }
        return RuntimePackageInspection(
            format = RuntimePackageFormat.GGUF,
            displayName = file.nameWithoutExtension,
            root = file.parentFile ?: file,
            modelFiles = listOf(file),
            detail = "GGUF model. Compatible with the current llama.cpp inference runtime."
        )
    }

    private fun inspectDirectory(root: File): RuntimePackageInspection {
        val files = scanFiles(root)
        val byName = files.associateBy { it.relativeTo(root).invariantSeparatorsPath }
        val mlcConfig = byName["mlc-chat-config.json"]
        val mlcCache = byName["tensor-cache.json"]
        if (mlcConfig != null || mlcCache != null) {
            require(mlcConfig != null && mlcCache != null) {
                "Incomplete MLC package. It needs both mlc-chat-config.json and tensor-cache.json."
            }
            val config = readJsonObject(mlcConfig)
            readJsonObject(mlcCache)
            val modelLibrary = config["model_lib"]?.jsonPrimitive?.contentOrNull
                ?: config["model_lib_name"]?.jsonPrimitive?.contentOrNull
            require(!modelLibrary.isNullOrBlank() &&
                modelLibrary.matches(Regex("^[A-Za-z0-9_]{1,128}$"))) {
                "MLC model library must be a plain 1–128 character identifier."
            }
            val weightFiles = files.filter { file ->
                val name = file.name.lowercase(Locale.ROOT)
                (name.endsWith(".bin") || name.endsWith(".safetensors") ||
                    name.endsWith(".params") || name.startsWith("params_shard_")) &&
                    file.length() > 0L
            }
            require(weightFiles.isNotEmpty()) {
                "MLC package config is present, but no packaged model weights were found."
            }
            return RuntimePackageInspection(
                format = RuntimePackageFormat.MLC_LLM,
                displayName = root.name,
                root = root,
                modelFiles = weightFiles,
                modelLibrary = modelLibrary,
                detail = "Valid MLC package layout. Runtime unavailable until the matching generated mlc4j/TVM library and model .so are installed."
            )
        }

        val mnnConfig = byName["config.json"]
        val mnnWeights = files.filter {
            it.extension.equals("mnn", ignoreCase = true) && it.length() > 0L
        }
        if (mnnConfig != null || mnnWeights.isNotEmpty()) {
            require(mnnConfig != null) { "MNN package is missing config.json." }
            require(mnnWeights.isNotEmpty()) {
                "MNN package config is present, but no non-empty .mnn model weights were found."
            }
            val config = readJsonObject(mnnConfig)
            require(config.isNotEmpty()) { "MNN config.json must contain model configuration." }
            return RuntimePackageInspection(
                format = RuntimePackageFormat.MNN,
                displayName = root.name,
                root = root,
                modelFiles = mnnWeights,
                detail = "Valid MNN package layout. Runtime unavailable until libMNN and the app JNI adapter are installed."
            )
        }

        throw IllegalArgumentException(
            "Folder is not a recognized MLC-LLM or MNN package. Existing GGUF imports must select the .gguf file itself."
        )
    }

    private fun scanFiles(root: File): List<File> {
        val rootCanonical = root.canonicalFile
        val result = ArrayList<File>()
        val pending = ArrayDeque<Pair<File, Int>>()
        pending.add(rootCanonical to 0)
        while (pending.isNotEmpty()) {
            val (directory, depth) = pending.removeFirst()
            val children = directory.listFiles() ?: throw IOException("Could not read model package directory.")
            for (child in children) {
                val canonical = child.canonicalFile
                require(canonical.path == child.absoluteFile.normalizePath()) {
                    "Model package contains a symbolic link or path outside its folder."
                }
                require(canonical == rootCanonical || canonical.path.startsWith(rootCanonical.path + File.separator)) {
                    "Model package path escapes its folder."
                }
                if (canonical.isDirectory) {
                    require(depth < MAX_SCAN_DEPTH) { "Model package directory nesting is too deep." }
                    pending.add(canonical to depth + 1)
                } else if (canonical.isFile) {
                    result.add(canonical)
                    require(result.size <= MAX_PACKAGE_ENTRIES) {
                        "Model package contains too many files."
                    }
                }
            }
        }
        return result
    }

    private fun readJsonObject(file: File): JsonObject {
        require(file.isFile && file.length() in 2L..MAX_CONFIG_BYTES) {
            "Model package configuration is missing, empty, or too large: " + file.name
        }
        return runCatching { json.parseToJsonElement(file.readText()).jsonObject }
            .getOrElse { throw IllegalArgumentException("Invalid JSON in " + file.name + ".", it) }
    }

    private fun File.normalizePath(): String = absoluteFile.toPath().normalize().toFile().path
}
