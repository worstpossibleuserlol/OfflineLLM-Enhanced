package com.jegly.offlineLLM.data.repository

import com.jegly.offlineLLM.data.local.dao.ConversationDao
import com.jegly.offlineLLM.data.local.dao.MessageDao
import com.jegly.offlineLLM.data.local.dao.ModelDao
import com.jegly.offlineLLM.data.local.entities.Conversation
import com.jegly.offlineLLM.data.local.entities.Message
import com.jegly.offlineLLM.data.local.entities.ModelInfo
import com.jegly.offlineLLM.data.local.ChatDatabase
import androidx.room.withTransaction
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.jegly.offlineLLM.utils.LocalAttachmentStore
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class ExportedChat(
    val title: String,
    val systemPromptKey: String,
    val createdAt: Long,
    val messages: List<ExportedMessage>
)

@Serializable
data class ExportedMessage(
    val role: String,
    val content: String,
    val timestamp: Long,
    val attachmentsJson: String = "[]"
)

@Serializable
data class ExportData(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val chats: List<ExportedChat>
)

@Singleton
class ChatRepository @Inject constructor(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val modelDao: ModelDao,
    private val database: ChatDatabase,
) {
    companion object {
        const val MAX_CHAT_BACKUP_BYTES = 20L * 1024L * 1024L
        private const val MAX_IMPORTED_CHATS = 500
        private const val MAX_IMPORTED_MESSAGES = 10_000
        private const val MAX_MESSAGES_PER_CHAT = 5_000
        private const val MAX_TITLE_CHARS = 120
        private const val MAX_SYSTEM_PROMPT_KEY_CHARS = 128
        private const val MAX_MESSAGE_CHARS = 250_000
        private const val MAX_ATTACHMENT_METADATA_CHARS = 256_000
        private val ALLOWED_MESSAGE_ROLES = setOf("user", "assistant", "system")
    }
    // Conversations
    fun getAllConversations(): Flow<List<Conversation>> = conversationDao.getAllConversations()

    suspend fun getAllConversationsSync(): List<Conversation> = conversationDao.getAllConversationsSync()

    suspend fun getConversation(id: String): Conversation? = conversationDao.getConversation(id)

    suspend fun getMostRecentConversation(): Conversation? = conversationDao.getMostRecent()

    suspend fun createConversation(title: String = "New Chat", systemPromptKey: String = "default"): Conversation {
        val conversation = Conversation(title = title, systemPromptKey = systemPromptKey)
        conversationDao.insert(conversation)
        return conversation
    }

    suspend fun updateConversation(conversation: Conversation) = conversationDao.update(conversation)

    suspend fun deleteConversation(id: String) = conversationDao.delete(id)

    suspend fun deleteAllConversations() {
        messageDao.deleteAll()
        conversationDao.deleteAll()
    }

    suspend fun getConversationCount(): Int = conversationDao.getCount()

    fun searchConversations(query: String): Flow<List<Conversation>> = conversationDao.search(query)

    // Messages
    fun getMessagesForConversation(conversationId: String): Flow<List<Message>> =
        messageDao.getMessagesForConversation(conversationId)

    suspend fun getMessagesSync(conversationId: String): List<Message> =
        messageDao.getMessagesForConversationSync(conversationId)

    suspend fun getMessage(id: String): Message? = messageDao.getMessageById(id)

    suspend fun addMessage(conversationId: String, role: String, content: String, tokenCount: Int = 0, attachmentsJson: String = "[]"): Message {
        val message = Message(
            conversationId = conversationId,
            role = role,
            content = content,
            tokenCount = tokenCount,
            attachmentsJson = attachmentsJson
        )
        messageDao.insert(message)
        conversationDao.incrementMessageCount(conversationId)
        return message
    }

    suspend fun deleteMessage(id: String) = messageDao.delete(id)

    /**
     * Removes a user message and all later turns, returning the removed rows so the
     * caller can retain the edited message's attachments and clean up later files.
     */
    suspend fun removeMessagesFromUserTurn(messageId: String): List<Message>? =
        database.withTransaction {
            val target = messageDao.getMessageById(messageId) ?: return@withTransaction null
            if (target.role != "user") return@withTransaction null
            val messages = messageDao.getMessagesForConversationSync(target.conversationId)
            val index = messages.indexOfFirst { it.id == messageId }
            if (index < 0) return@withTransaction null

            val removed = messages.drop(index)
            removed.forEach { messageDao.delete(it.id) }
            val conversation = conversationDao.getConversation(target.conversationId)
            if (conversation != null) {
                conversationDao.update(
                    conversation.copy(
                        messageCount = index,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            removed
        }

    /**
     * Creates a separate conversation containing the selected message and its history.
     * Attachment bytes are deliberately not shared between chats; copied messages carry
     * a visible note where the original message referenced files.
     */
    suspend fun branchConversationAtMessage(conversationId: String, messageId: String): Conversation? =
        database.withTransaction {
            val source = conversationDao.getConversation(conversationId) ?: return@withTransaction null
            val messages = messageDao.getMessagesForConversationSync(conversationId)
            val endIndex = messages.indexOfFirst { it.id == messageId }
            if (endIndex < 0) return@withTransaction null

            val copiedMessages = messages.take(endIndex + 1)
            val now = System.currentTimeMillis()
            val branchId = java.util.UUID.randomUUID().toString()
            val branch = source.copy(
                id = branchId,
                title = (source.title + " · Branch").take(MAX_TITLE_CHARS),
                createdAt = now,
                updatedAt = now,
                messageCount = copiedMessages.size
            )
            conversationDao.insert(branch)

            copiedMessages.forEach { message ->
                val hasAttachments = message.attachmentsJson.isNotBlank() && message.attachmentsJson != "[]"
                val content = if (hasAttachments) {
                    message.content + "\n\n[Attachments from the original chat were not copied into this branch. Reattach them before asking about their contents.]"
                } else message.content
                messageDao.insert(
                    message.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        conversationId = branchId,
                        content = content,
                        attachmentsJson = "[]"
                    )
                )
            }
            branch
        }

    suspend fun deleteAllMessagesForConversation(conversationId: String) =
        messageDao.deleteAllForConversation(conversationId)

    fun searchMessages(query: String): Flow<List<Message>> = messageDao.search(query)

    // Models Meow
    fun getAllModels(): Flow<List<ModelInfo>> = modelDao.getAllModels()

    suspend fun getAllModelsSync(): List<ModelInfo> = modelDao.getAllModelsSync()

    suspend fun getModel(id: Long): ModelInfo? = modelDao.getModel(id)

    suspend fun getModelByPath(path: String): ModelInfo? = modelDao.getModelByPath(path)

    suspend fun addModel(model: ModelInfo): Long {
        return if (model.id > 0L) {
            modelDao.update(model)
            model.id
        } else {
            modelDao.insert(model)
        }
    }

    suspend fun deleteModel(id: Long) = modelDao.delete(id)

    // Export / Import Meow
    suspend fun exportChatsToJson(): String {
        val exportedChats = conversationDao.getAllConversationsSync().map { conversation ->
            val messages = messageDao.getMessagesForConversationSync(conversation.id)
            ExportedChat(
                title = conversation.title,
                systemPromptKey = conversation.systemPromptKey,
                createdAt = conversation.createdAt,
                messages = messages.map { message ->
                    ExportedMessage(
                        role = message.role,
                        content = message.content,
                        timestamp = message.timestamp,
                        attachmentsJson = message.attachmentsJson
                    )
                }
            )
        }
        return Json { prettyPrint = true }.encodeToString(ExportData(chats = exportedChats))
    }

    suspend fun exportAllChats(): String = exportChatsToJson()

    suspend fun importChatsFromJson(jsonString: String): Result<Int> {
        return try {
            require(jsonString.toByteArray(StandardCharsets.UTF_8).size <= MAX_CHAT_BACKUP_BYTES) {
                "Chat backup exceeds the 20 MiB import limit."
            }
            val json = Json { ignoreUnknownKeys = true }
            val data = json.decodeFromString<ExportData>(jsonString)
            require(data.version == 1) { "Unsupported chat backup version: ${data.version}." }
            require(data.chats.size <= MAX_IMPORTED_CHATS) {
                "Chat backup contains more than $MAX_IMPORTED_CHATS conversations."
            }

            var totalMessages = 0
            for (chat in data.chats) {
                require(chat.title.isNotBlank() && chat.title.length <= MAX_TITLE_CHARS) {
                    "Every conversation needs a title of 1 to $MAX_TITLE_CHARS characters."
                }
                require(chat.systemPromptKey.isNotBlank() && chat.systemPromptKey.length <= MAX_SYSTEM_PROMPT_KEY_CHARS) {
                    "A conversation contains an invalid system prompt key."
                }
                require(chat.messages.size <= MAX_MESSAGES_PER_CHAT) {
                    "A conversation exceeds the $MAX_MESSAGES_PER_CHAT message limit."
                }
                totalMessages += chat.messages.size
                require(totalMessages <= MAX_IMPORTED_MESSAGES) {
                    "Chat backup contains more than $MAX_IMPORTED_MESSAGES messages."
                }
                for (message in chat.messages) {
                    require(message.role in ALLOWED_MESSAGE_ROLES) { "Unsupported message role in chat backup." }
                    require(message.content.length <= MAX_MESSAGE_CHARS) {
                        "A message exceeds the $MAX_MESSAGE_CHARS character limit."
                    }
                    require(message.attachmentsJson.length <= MAX_ATTACHMENT_METADATA_CHARS) {
                        "Attachment metadata exceeds the import limit."
                    }
                }
            }

            database.withTransaction {
                for (chat in data.chats) {
                    val conversation = Conversation(
                        title = chat.title.trim(),
                        systemPromptKey = chat.systemPromptKey,
                        createdAt = chat.createdAt,
                        updatedAt = System.currentTimeMillis(),
                        messageCount = chat.messages.size
                    )
                    conversationDao.insert(conversation)
                    for (msg in chat.messages) {
                        messageDao.insert(
                            Message(
                                conversationId = conversation.id,
                                role = msg.role,
                                content = msg.content,
                                timestamp = msg.timestamp,
                                attachmentsJson = LocalAttachmentStore.unavailableAttachmentsForRestore(msg.attachmentsJson)
                            )
                        )
                    }
                }
            }
            Result.success(data.chats.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
