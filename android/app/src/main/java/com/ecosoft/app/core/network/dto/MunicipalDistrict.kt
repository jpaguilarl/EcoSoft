package com.ecosoft.app.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class MunicipalDistrict(
    val code: String,
    val district: String,
    val municipality: String,
    val province: String,
    val latitude: Double,
    val longitude: Double,
)
