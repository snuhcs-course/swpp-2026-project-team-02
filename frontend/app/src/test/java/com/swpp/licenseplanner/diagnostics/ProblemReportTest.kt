package com.swpp.licenseplanner.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Modifier
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** The build and device details a problem report passes to the team's form, and nothing else. */
class ProblemReportTest {
    private val metadata = ReportMetadata(
        appVersion = "0.1.0",
        versionCode = 12,
        phoneModel = "samsung SM-S918N",
        androidVersion = "14 (API 34)",
    )

    private fun queryOf(url: String): Map<String, String> = URI(url).rawQuery.split('&').associate { pair ->
        val (key, value) = pair.split('=', limit = 2)
        decode(key) to decode(value)
    }

    private fun decode(text: String) = URLDecoder.decode(text, StandardCharsets.UTF_8.name())

    @Test
    fun metadataHoldsExactlyTheBuildAndCoarseDeviceFields() {
        val fields = ReportMetadata::class.java.declaredFields
            .filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
            .map { it.name }
            .toSet()

        assertEquals(setOf("appVersion", "versionCode", "phoneModel", "androidVersion"), fields)
        assertEquals(
            listOf(
                "앱 버전" to "0.1.0",
                "빌드" to "12",
                "휴대폰 모델" to "samsung SM-S918N",
                "Android 버전" to "14 (API 34)",
            ),
            metadata.rows,
        )
        assertEquals(
            "앱 버전: 0.1.0\n빌드: 12\n휴대폰 모델: samsung SM-S918N\nAndroid 버전: 14 (API 34)",
            metadata.copyText,
        )
    }

    @Test
    fun prefilledUrlAddsOnlyTheBuildAndDeviceFieldsToTheFormQuery() {
        val form = ProblemReportForm("https://example.invalid/form/viewform?usp=pp_url", "entry.111", "entry.222")

        val url = form.prefilledUrl(metadata)

        assertEquals("https", URI(url).scheme)
        assertEquals("example.invalid", URI(url).host)
        assertEquals("/form/viewform", URI(url).path)
        assertEquals(
            mapOf(
                "usp" to "pp_url",
                "entry.111" to "0.1.0 (12)",
                "entry.222" to "samsung SM-S918N, Android 14 (API 34)",
            ),
            queryOf(url),
        )
        assertFalse(url.contains(' '))
        assertFalse(url.contains('+'))
    }

    @Test
    fun prefilledUrlStartsAQueryAndKeepsAFragment() {
        val form = ProblemReportForm("https://example.invalid/form#start", "build", "device")

        val url = form.prefilledUrl(metadata)

        assertEquals(
            "https://example.invalid/form?build=0.1.0%20%2812%29&device=samsung%20SM-S918N%2C%20Android%2014%20%28API%2034%29#start",
            url,
        )
    }

    @Test
    fun aFormNeedsItsUrlAndBothFields() {
        assertNull(ProblemReportForm.of("", "entry.1", "entry.2"))
        assertNull(ProblemReportForm.of("https://example.invalid/form", "", "entry.2"))
        assertNull(ProblemReportForm.of("https://example.invalid/form", "entry.1", " "))
        assertEquals(
            ProblemReportForm("https://example.invalid/form", "entry.1", "entry.2"),
            ProblemReportForm.of("https://example.invalid/form", "entry.1", "entry.2"),
        )
    }
}
