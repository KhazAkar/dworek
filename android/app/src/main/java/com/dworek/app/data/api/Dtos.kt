package com.dworek.app.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// DTOs matching the server API contract (ADR-2026-12-20-001).

@Serializable
data class AuthRequest(
    @SerialName("invite_code") val inviteCode: String
)

@Serializable
data class AuthResponse(
    val token: String,
    @SerialName("user_id") val userId: String,
    @SerialName("household_id") val householdId: String
)

@Serializable
data class PullResponse(
    val entities: List<SyncEntityDto>,
    @SerialName("high_water_seq") val highWaterSeq: Long
)

@Serializable
data class SyncEntityDto(
    val seq: Long,
    @SerialName("entity_id") val entityId: String,
    @SerialName("user_id") val userId: String,
    val data: String,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
data class PushRequest(
    val entities: List<PushEntityDto>
)

@Serializable
data class PushEntityDto(
    @SerialName("entity_id") val entityId: String,
    val data: String
)

@Serializable
data class PushResponse(
    val assigned: List<AssignedDto>,
    @SerialName("high_water_seq") val highWaterSeq: Long
)

@Serializable
data class AssignedDto(
    @SerialName("entity_id") val entityId: String,
    val seq: Long
)

@Serializable
data class HomeResponse(
    @SerialName("household_id") val householdId: String,
    val name: String,
    val members: List<MemberDto>,
    val settings: List<HomeSettingDto>
)

@Serializable
data class MemberDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String
)

@Serializable
data class HomeSettingDto(
    val key: String,
    val value: String,
    @SerialName("updated_by") val updatedBy: String,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
data class HomeApplyRequest(
    val key: String,
    val value: String
)

@Serializable
data class ErrorResponse(
    val error: String
)
