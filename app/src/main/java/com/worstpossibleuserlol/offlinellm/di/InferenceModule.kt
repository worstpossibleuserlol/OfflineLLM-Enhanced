// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
package com.worstpossibleuserlol.offlinellm.di

import android.content.Context
import com.worstpossibleuserlol.offlinellm.ai.InferenceEngine
import com.worstpossibleuserlol.offlinellm.ai.ModelManager
import com.worstpossibleuserlol.offlinellm.data.repository.ChatRepository
import com.worstpossibleuserlol.offlinellm.data.repository.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object InferenceModule {

    @Provides
    @Singleton
    fun provideInferenceEngine(): InferenceEngine = InferenceEngine()

    @Provides
    @Singleton
    fun provideModelManager(
        @ApplicationContext context: Context,
        chatRepository: ChatRepository,
        settingsRepository: SettingsRepository,
        inferenceEngine: InferenceEngine,
    ): ModelManager = ModelManager(context, chatRepository, settingsRepository, inferenceEngine)
}
