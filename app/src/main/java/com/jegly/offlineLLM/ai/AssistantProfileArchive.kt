package com.jegly.offlineLLM.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

@Serializable
data class AssistantProfileArchive(
    val format: String = AssistantProfileArchiveCodec.FORMAT,
    val version: Int = AssistantProfileArchiveCodec.VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val profiles: List<AssistantProfile>
)

/**
 * Portable, user-controlled backup format for assistant profiles.
 *
 * Imported entries always receive fresh IDs so an archive cannot overwrite an
 * existing profile or alter the identity referenced by an existing conversation.
 */
object AssistantProfileArchiveCodec {
    const val FORMAT = "offlinellm-assistant-profiles"
    const val VERSION = 1

    const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024
    const val MAX_PROFILES = 100
    const val MAX_NAME_CHARS = 60
    const val MAX_PROMPT_CHARS = 12_000

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(profiles: List<AssistantProfile>): String {
        require(profiles.size <= MAX_PROFILES) {
            "A profile archive can contain at most $MAX_PROFILES profiles."
        }
        profiles.forEach(::validateProfile)
        val encoded = json.encodeToString(AssistantProfileArchive(profiles = profiles))
        require(encoded.toByteArray(StandardCharsets.UTF_8).size <= MAX_ARCHIVE_BYTES) {
            "The assistant profile archive exceeds the 2 MiB limit."
        }
        return encoded
    }

    fun merge(
        serialized: String,
        existing: List<AssistantProfile>,
        now: Long = System.currentTimeMillis()
    ): List<AssistantProfile> {
        require(serialized.toByteArray(StandardCharsets.UTF_8).size <= MAX_ARCHIVE_BYTES) {
            "The selected profile archive exceeds the 2 MiB limit."
        }

        val archive = json.decodeFromString<AssistantProfileArchive>(serialized)
        require(archive.format == FORMAT) { "This is not an OfflineLLM assistant profile archive." }
        require(archive.version == VERSION) { "Unsupported assistant profile archive version: " + archive.version + "." }
        require(archive.profiles.isNotEmpty()) { "The selected archive contains no profiles." }
        require(archive.profiles.size <= MAX_PROFILES) {
            "The archive contains more than $MAX_PROFILES profiles."
        }
        require(existing.size <= MAX_PROFILES) {
            "The current profile library is already at its $MAX_PROFILES profile limit."
        }

        val keys = existing.mapTo(mutableSetOf(), ::profileKey)
        val imported = mutableListOf<AssistantProfile>()

        for (profile in archive.profiles) {
            validateProfile(profile)
            val normalized = profile.copy(
                name = profile.name.trim(),
                systemPrompt = profile.systemPrompt.trim()
            )
            if (!keys.add(profileKey(normalized))) continue

            imported += normalized.copy(
                id = UUID.randomUUID().toString(),
                createdAt = now,
                updatedAt = now
            )
        }

        require(existing.size + imported.size <= MAX_PROFILES) {
            "Importing these profiles would exceed the $MAX_PROFILES profile limit."
        }
        return existing + imported
    }

    private fun validateProfile(profile: AssistantProfile) {
        require(profile.name.isNotBlank() && profile.name.trim().length <= MAX_NAME_CHARS) {
            "Every profile needs a name of 1 to $MAX_NAME_CHARS characters."
        }
        require(profile.systemPrompt.isNotBlank() && profile.systemPrompt.trim().length <= MAX_PROMPT_CHARS) {
            "Every profile needs a system prompt of 1 to $MAX_PROMPT_CHARS characters."
        }
    }

    private fun profileKey(profile: AssistantProfile): String =
        profile.name.trim().lowercase(Locale.ROOT) + "\u0000" + profile.systemPrompt.trim()
}
