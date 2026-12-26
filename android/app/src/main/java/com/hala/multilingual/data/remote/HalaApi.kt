package com.hala.multilingual.data.remote

import com.hala.multilingual.data.content.ContentFileDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path

interface HalaApi {
    @GET("v1/status")
    suspend fun status(): StatusDto

    @POST("v1/auth/register")
    suspend fun register(@Body body: RegisterReq): AuthResponse

    @POST("v1/auth/login")
    suspend fun login(@Body body: LoginReq): AuthResponse

    @POST("v1/auth/forgot")
    suspend fun forgot(@Body body: ForgotReq): OkResp

    @POST("v1/auth/reset")
    suspend fun reset(@Body body: ResetReq): OkResp

    @POST("v1/auth/delete")
    suspend fun deleteAccount(@Body body: DeleteReq): OkResp

    @POST("v1/report")
    suspend fun report(@Body body: ReportReq): OkResp

    @GET("v1/me")
    suspend fun me(): MeResponse

    @POST("v1/chat")
    suspend fun chat(@Body body: ChatReq): ChatResponse

    @POST("v1/translate")
    suspend fun translate(@Body body: TranslateReq): TranslateResp

    @POST("v1/lessons/generate")
    suspend fun generateLesson(@Body body: GenerateReq): GenerateResp

    /** Trả về byte âm thanh (audio/mpeg). */
    @POST("v1/tts")
    suspend fun tts(@Body body: TtsReq): ResponseBody

    @Multipart
    @POST("v1/stt")
    suspend fun stt(@Part audio: MultipartBody.Part, @Part("lang") lang: RequestBody): SttResp

    @Multipart
    @POST("v1/pronunciation")
    suspend fun pronunciation(
        @Part audio: MultipartBody.Part,
        @Part("lang") lang: RequestBody,
        @Part("reference_text") referenceText: RequestBody,
    ): PronResp

    @GET("v1/content/manifest")
    suspend fun manifest(): ManifestDto

    @GET("v1/content/{lang}")
    suspend fun content(@Path("lang") lang: String): ContentFileDto

    @POST("v1/sync/push")
    suspend fun syncPush(@Body body: SyncPushReq): SyncPushResp
}
