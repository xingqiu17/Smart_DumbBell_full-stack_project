package com.example.dumb_app.core.model.score

/** /api/last 的 result 部分 */
data class LastResultDto(
    val score: Double? = null,
    val label: String? = null,
    val prob: Map<String, Double>? = null,
    val prob_canon: Map<String, Double>? = null,
    val penalties: Map<String, Double>? = null,
    val error: String? = null,
    val error_code: Int? = null
)

/** /api/last 的整体响应 */
data class LastWrapDto(
    val ts: String? = null,
    val action: String? = null,
    // payload 只是透传，Android 端一般用不到；用 Any 以便 Gson 接收任意 JSON
    val payload: Map<String, @JvmSuppressWildcards Any>? = null,
    val result: LastResultDto? = null
)
