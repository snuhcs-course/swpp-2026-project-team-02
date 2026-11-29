package com.swpp.licenseplanner.diagnostics

import android.os.Build
import com.swpp.licenseplanner.BuildConfig
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * The only details a problem report passes on: the app build and the coarse device. Nothing
 * from plans, calendars, answers, diagnostics or credentials belongs here.
 */
data class ReportMetadata(
    val appVersion: String,
    val versionCode: Long,
    val phoneModel: String,
    val androidVersion: String,
) {
    /** The app version and build, as passed to the form's build field. */
    val buildValue: String get() = "$appVersion ($versionCode)"

    /** The phone model and Android version, as passed to the form's device field. */
    val deviceValue: String get() = "$phoneModel, Android $androidVersion"

    /** Label and value pairs shown before the form opens. */
    val rows: List<Pair<String, String>>
        get() = listOf(
            "앱 버전" to appVersion,
            "빌드" to versionCode.toString(),
            "휴대폰 모델" to phoneModel,
            "Android 버전" to androidVersion,
        )

    /** The same rows as plain text, for copying when the form cannot open. */
    val copyText: String get() = rows.joinToString("\n") { (label, value) -> "$label: $value" }

    companion object {
        /** This installation's build and device. */
        fun current(): ReportMetadata = ReportMetadata(
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            phoneModel = listOf(Build.MANUFACTURER, Build.MODEL)
                .filter { !it.isNullOrBlank() }
                .joinToString(" ")
                .ifBlank { "알 수 없음" },
            androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        )
    }
}

/**
 * The team's problem-report form and the form fields that receive the prefilled build and
 * device details. The tester reviews and submits the form in the browser; the app sends nothing.
 */
data class ProblemReportForm(val url: String, val buildField: String, val deviceField: String) {
    /** [url] with only the build and device values added to its query. */
    fun prefilledUrl(metadata: ReportMetadata): String {
        val fragmentStart = url.indexOf('#').takeIf { it >= 0 } ?: url.length
        val base = url.substring(0, fragmentStart)
        val fragment = url.substring(fragmentStart)
        val separator = when {
            !base.contains('?') -> "?"
            base.endsWith("?") || base.endsWith("&") -> ""
            else -> "&"
        }
        val added = listOf(buildField to metadata.buildValue, deviceField to metadata.deviceValue)
            .joinToString("&") { (field, value) -> "${encode(field)}=${encode(value)}" }
        return base + separator + added + fragment
    }

    private fun encode(text: String) = URLEncoder.encode(text, StandardCharsets.UTF_8.name()).replace("+", "%20")

    companion object {
        /** The configured form, or null when any part is missing. */
        fun of(url: String, buildField: String, deviceField: String): ProblemReportForm? =
            if (url.isBlank() || buildField.isBlank() || deviceField.isBlank()) null
            else ProblemReportForm(url, buildField, deviceField)
    }
}

/** Opens a form in the browser; false when nothing on the device can open it. */
fun interface ReportFormOpener {
    fun open(url: String): Boolean
}
