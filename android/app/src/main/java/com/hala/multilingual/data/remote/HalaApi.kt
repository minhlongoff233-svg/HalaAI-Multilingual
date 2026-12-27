package com.hala.multilingual.data.remote

import com.hala.multilingual.data.content.ContentFileDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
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

    @GET("v1/content/manifest")
    suspend fun manifest(): ManifestDto

    @GET("v1/content/{lang}")
    suspend fun content(@Path("lang") lang: String): ContentFileDto

    @POST("v1/sync/push")
    suspend fun syncPush(@Body body: SyncPushReq): SyncPushResp
}
