package com.ecosoft.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface RewardsApi {
    @GET("rewards/summary")
    suspend fun summary(): Response<CitizenActivity>

    @GET("rewards")
    suspend fun wallet(): Response<RewardWallet>

    @POST("rewards/redemptions")
    suspend fun redeem(@Body body: RedeemReward): Response<RedemptionReceipt>

    @GET("municipal/rewards/redemptions")
    suspend fun requests(): Response<List<RewardRedemption>>

    @PATCH("municipal/rewards/redemptions/{id}")
    suspend fun review(@Path("id") id: String, @Body body: ReviewReward): Response<Unit>

    @GET("municipal/rewards/reports/{id}/verify")
    suspend fun verificationStatus(@Path("id") id: String): Response<RewardVerificationStatus>

    @POST("municipal/rewards/reports/{id}/verify")
    suspend fun verify(@Path("id") id: String): Response<RewardVerification>
}

@Serializable
data class CitizenActivity(val balance: Int, val submitted: Int, val resolved: Int, val accredited: Int)

@Serializable
data class RewardVerificationStatus(val verified: Boolean)

@Serializable
data class RewardWallet(
    val balance: Int,
    val minimumBalance: Int,
    val pointsPerReport: Int,
    val products: List<RewardProduct>,
    val redemptions: List<RewardRedemption>,
    val credits: List<RewardCredit>,
)

@Serializable
data class RewardProduct(
    val id: String, val name: String, val category: String, val cost: Int, val stock: Int,
    val imageUrl: String? = null, val remaining: Int = 2,
)

@Serializable
data class RewardRedemption(val id: String, val product: String, val cost: Int, val status: String, val createdAt: String)

@Serializable
data class RewardCredit(val reportId: String, val awardedAt: String)

@Serializable
data class RedeemReward(val productId: String, val requestId: String)

@Serializable
data class RedemptionReceipt(val id: String)

@Serializable
data class ReviewReward(val status: String)

@Serializable
data class RewardVerification(val awarded: Boolean)
