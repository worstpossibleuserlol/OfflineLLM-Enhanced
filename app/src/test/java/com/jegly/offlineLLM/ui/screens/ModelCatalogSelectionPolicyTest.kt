package com.jegly.offlineLLM.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogSelectionPolicyTest {
    @Test
    fun acceptsOnlyTheLatestResponseForTheCurrentlySelectedRepository() {
        assertTrue(
            ModelCatalogSelectionPolicy.shouldApplyFileResponse(
                requestId = 12L,
                activeRequestId = 12L,
                selectedModelId = "owner/new-model",
                responseModelId = "owner/new-model"
            )
        )
    }

    @Test
    fun rejectsLateResponseFromPreviousSelectionEvenWhenRepositoryIdMatchesAgain() {
        assertFalse(
            ModelCatalogSelectionPolicy.shouldApplyFileResponse(
                requestId = 11L,
                activeRequestId = 12L,
                selectedModelId = "owner/model",
                responseModelId = "owner/model"
            )
        )
    }

    @Test
    fun rejectsResponseWhenSelectedRepositoryChanged() {
        assertFalse(
            ModelCatalogSelectionPolicy.shouldApplyFileResponse(
                requestId = 12L,
                activeRequestId = 12L,
                selectedModelId = "owner/second",
                responseModelId = "owner/first"
            )
        )
    }
}
