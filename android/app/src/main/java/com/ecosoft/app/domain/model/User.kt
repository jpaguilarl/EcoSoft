package com.ecosoft.app.domain.model

/** Authenticated user, mirroring the API's `user` object. */
data class User(
    val id: String,
    val email: String,
    val displayName: String,
    val role: UserRole,
) {
    val initial: String get() = displayName.trim().take(1).uppercase().ifEmpty { "?" }
}

/** Wire values are the API's lowercase role strings. */
enum class UserRole(val label: String, val wire: String) {
    CITIZEN(label = "Ciudadano", wire = "citizen"),
    MUNICIPAL(label = "Entidad municipal", wire = "municipal"),
    ADMIN(label = "Administrador", wire = "admin");

    companion object {
        fun fromWire(value: String): UserRole =
            entries.firstOrNull { it.wire == value.lowercase() } ?: CITIZEN
    }
}
