package com.example.dumb_app.core.model.score

/** POST /api/score/esp_batch */
data class EspBatchReq(
    val action_id: Int? = null,
    val action_name: String? = null,
    val reps: List<Map<String, @JvmSuppressWildcards Any>>,
    val detail: Boolean = false,
    val percent: Boolean = true
)

data class BatchSummaryDto(
    val by_prob: Map<String, Double>,
    val by_label: Map<String, Double>
)

data class EspBatchResp(
    val n: Int,
    val action: String,
    val summary: BatchSummaryDto,
    val per_rep: List<Map<String, @JvmSuppressWildcards Any>>? = null
)
