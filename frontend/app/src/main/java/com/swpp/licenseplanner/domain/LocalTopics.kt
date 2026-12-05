package com.swpp.licenseplanner.domain

/**
 * Local example labels keyed by certification and the onboarding selection's question IDs.
 * The per-certification mapping is catalog data in [Certifications].
 * These are display/demo assumptions, not server metadata, and are never submitted.
 * Review this mapping if the selected questions change.
 */
object LocalTopics {
    const val SYSTEM_USE = "컴퓨터 시스템 활용"
    const val INTERNET_DATA = "인터넷 자료 활용"
    const val SYSTEM_PROTECTION = "컴퓨터 시스템 보호"
    const val SPREADSHEET_BASICS = "스프레드시트 기본"
    const val FUNCTIONS_AND_DATA = "함수와 데이터 관리"
    const val CHARTS_AND_ANALYSIS = "차트와 분석"
    const val PAGE_SETUP_AND_PRINTING = "페이지 설정과 인쇄"
    const val MACROS = "매크로 활용"
    const val UNCLASSIFIED = "미분류 예시 문항"

    /** The label of [questionId] for [certificationId]; unlisted questions and unknown certifications are [UNCLASSIFIED]. */
    fun labelFor(certificationId: String?, questionId: Int): String =
        Certifications.byId(certificationId)?.topics?.byQuestionId?.get(questionId) ?: UNCLASSIFIED

    /** Display order of [certificationId]'s labels, ending with [UNCLASSIFIED]; only [UNCLASSIFIED] for an unknown one. */
    fun catalogOrder(certificationId: String?): List<String> =
        Certifications.byId(certificationId)?.topics?.order ?: listOf(UNCLASSIFIED)
}
