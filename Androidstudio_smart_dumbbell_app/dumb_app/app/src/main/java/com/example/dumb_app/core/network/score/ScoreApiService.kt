package com.example.dumb_app.core.network.score
import com.example.dumb_app.core.model.score.*
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/**
 * 注意：本接口走“评分服务”的 BASE_URL（不是你主业务后端）
 * 这里的相对路径前面不要斜杠，最终会拼成 {BASE_URL}/api/xxx
 */
interface ScoreApiService {
    @GET("api/last")
    suspend fun getLast(): LastWrapDto

    @POST("api/score/esp_batch")
    suspend fun scoreBatch(@Body body: EspBatchReq): EspBatchResp
}
