package com.jegly.offlineLLM.ui.screens

/** Rejects late catalogue responses from a previously selected repository. */
internal object ModelCatalogSelectionPolicy {
    fun shouldApplyFileResponse(
        requestId: Long,
        activeRequestId: Long,
        selectedModelId: String?,
        responseModelId: String,
    ): Boolean =
        requestId == activeRequestId && selectedModelId == responseModelId
}
