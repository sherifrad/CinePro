package com.example.sync

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class DriveFileMetadataRequest(
    @Json(name = "name") val name: String,
    @Json(name = "mimeType") val mimeType: String,
    @Json(name = "parents") val parents: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class DriveFileItem(
    @Json(name = "id") val id: String,
    @Json(name = "name") val name: String? = null
)

@JsonClass(generateAdapter = true)
data class DriveFileListResponse(
    @Json(name = "files") val files: List<DriveFileItem> = emptyList()
)

interface DriveApiService {
    @GET("drive/v3/files")
    suspend fun searchFiles(
        @Header("Authorization") bearerToken: String,
        @Query("q") query: String,
        @Query("fields") fields: String = "files(id, name)",
        @Query("spaces") spaces: String = "drive"
    ): Response<DriveFileListResponse>

    @POST("drive/v3/files")
    suspend fun createFolder(
        @Header("Authorization") bearerToken: String,
        @Body metadata: DriveFileMetadataRequest
    ): Response<DriveFileItem>

    /**
     * Google Drive v3 multipart upload strictly requires Content-Type: multipart/related
     * with unnamed JSON metadata + media parts (NOT Retrofit @Multipart / multipart/form-data).
     */
    @POST("upload/drive/v3/files?uploadType=multipart")
    suspend fun uploadFileMultipartRelated(
        @Header("Authorization") bearerToken: String,
        @Body multipartRelatedBody: RequestBody
    ): Response<DriveFileItem>

    companion object {
        private const val BASE_URL = "https://www.googleapis.com/"

        fun create(): DriveApiService {
            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(180, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

            return Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create())
                .build()
                .create(DriveApiService::class.java)
        }
    }
}
