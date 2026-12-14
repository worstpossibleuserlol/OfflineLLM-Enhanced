// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
package com.worstpossibleuserlol.offlinellm.di

import android.content.Context
import androidx.room.Room
import com.worstpossibleuserlol.offlinellm.data.local.ChatDatabase
import com.worstpossibleuserlol.offlinellm.data.local.dao.ConversationDao
import com.worstpossibleuserlol.offlinellm.data.local.dao.MessageDao
import com.worstpossibleuserlol.offlinellm.data.local.dao.ModelDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideChatDatabase(@ApplicationContext context: Context): ChatDatabase {
        return Room.databaseBuilder(
            context,
            ChatDatabase::class.java,
            "offlinellm_database"
        ).build()
    }

    @Provides
    fun provideConversationDao(db: ChatDatabase): ConversationDao = db.conversationDao()

    @Provides
    fun provideMessageDao(db: ChatDatabase): MessageDao = db.messageDao()

    @Provides
    fun provideModelDao(db: ChatDatabase): ModelDao = db.modelDao()
}
