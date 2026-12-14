// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
package com.worstpossibleuserlol.offlinellm.di

import com.worstpossibleuserlol.offlinellm.data.local.dao.ConversationDao
import com.worstpossibleuserlol.offlinellm.data.local.dao.MessageDao
import com.worstpossibleuserlol.offlinellm.data.local.dao.ModelDao
import com.worstpossibleuserlol.offlinellm.data.repository.ChatRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {

    @Provides
    @Singleton
    fun provideChatRepository(
        conversationDao: ConversationDao,
        messageDao: MessageDao,
        modelDao: ModelDao,
    ): ChatRepository = ChatRepository(conversationDao, messageDao, modelDao)
}
