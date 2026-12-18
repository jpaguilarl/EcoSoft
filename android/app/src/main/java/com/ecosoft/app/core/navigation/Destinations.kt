package com.ecosoft.app.core.navigation

import com.ecosoft.app.domain.model.UserRole

/** Route constants for the navigation shell (D1 shell + D2 auth). */
object Destinations {
    const val SPLASH = "splash"

    const val WELCOME = "auth/welcome"
    const val LOGIN = "auth/login"
    const val RECOVERY = "auth/recovery"
    const val REGISTER = "auth/register"
    const val PRIVACY = "auth/privacy"

    const val CITIZEN_GRAPH = "citizen"
    const val CITIZEN_HOME = "citizen/home"
    const val CITIZEN_MAP = "citizen/map"
    const val CITIZEN_PROFILE = "citizen/profile"

    const val MUNICIPAL_GRAPH = "municipal"
    const val MUNICIPAL_INBOX = "municipal/inbox"
    const val MUNICIPAL_MAP = "municipal/map"
    const val MUNICIPAL_PROFILE = "municipal/profile"
    const val MUNICIPAL_REPORT_DETAIL = "municipal/reports/{reportId}"
    const val TERRITORY = "municipal/territory"
    const val ZONES = "municipal/zones"
    const val DISTRICT_ZONES = "municipal/zones/{latitude}/{longitude}"
    fun districtZones(latitude: Double, longitude: Double) = "municipal/zones/$latitude/$longitude"

    const val MY_REPORTS = "reports/mine"
    const val REWARDS = "citizen/rewards"
    const val MUNICIPAL_REWARDS = "municipal/rewards"
    const val PENDING = "reports/pending"
    const val CATEGORIES = "categories"
    const val NOTIFICATIONS = "notifications"
    const val INFO = "info?section={section}"
    fun info(section: String? = null): String =
        if (section.isNullOrBlank()) "info" else "info?section=$section"

    const val REPORT_DETAIL = "reports/{reportId}"
    fun reportDetail(reportId: String): String = "reports/$reportId"

    fun municipalReport(reportId: String): String = "municipal/reports/$reportId"

    fun notificationReport(reportId: String, role: UserRole): String = when (role) {
        UserRole.CITIZEN -> reportDetail(reportId)
        UserRole.MUNICIPAL, UserRole.ADMIN -> municipalReport(reportId)
    }

    const val CAMERA = "capture/camera"
    const val CONFIRM = "capture/confirm/{draftId}"
    fun confirm(draftId: String): String = "capture/confirm/$draftId"

    const val SUCCESS =
        "capture/success/{reportId}?priority={priority}&score={score}&category={category}&queued={queued}"
    fun success(
        reportId: String,
        priority: String,
        score: String,
        category: String,
        queued: Boolean,
    ): String = "capture/success/$reportId?priority=$priority&score=$score" +
        "&category=${java.net.URLEncoder.encode(category, "UTF-8")}&queued=$queued"

    const val GALLERY = "debug/gallery"

    val AUTH_ROUTES = setOf(WELCOME, LOGIN, RECOVERY, REGISTER, PRIVACY)
    val OFFLINE_ROUTES = setOf(CAMERA, CONFIRM, PENDING)
}
