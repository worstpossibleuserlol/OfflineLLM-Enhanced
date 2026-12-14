// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
package com.worstpossibleuserlol.offlinellm.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.worstpossibleuserlol.offlinellm.data.local.dao.ConversationDao
import com.worstpossibleuserlol.offlinellm.data.local.dao.MessageDao
import com.worstpossibleuserlol.offlinellm.data.local.dao.ModelDao
import com.worstpossibleuserlol.offlinellm.data.local.entities.Conversation
import com.worstpossibleuserlol.offlinellm.data.local.entities.Message
import com.worstpossibleuserlol.offlinellm.data.local.entities.ModelInfo

@Database(
    entities = [Conversation::class, Message::class, ModelInfo::class],
    version = 1,
    exportSchema = false
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun modelDao(): ModelDao
}
