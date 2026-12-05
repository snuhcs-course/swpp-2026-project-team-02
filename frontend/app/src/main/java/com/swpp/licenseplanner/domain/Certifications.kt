package com.swpp.licenseplanner.domain

/** Local topic labels for one certification's example questions, with their display order. */
data class CertificationTopics(
    /** Display label by question ID; IDs that are not listed are unclassified. */
    val byQuestionId: Map<Int, String>,
    /** Display order of the labels, ending with [LocalTopics.UNCLASSIFIED]. */
    val order: List<String>,
)

/**
 * One certification's identity, learner-facing copy and local topic data. Everything that differs
 * between certifications lives here, keyed by [id], so a screen never writes it inline.
 */
data class Certification(
    val id: String,
    val name: String,
    /** Small line above the name on the certificate step's card. */
    val cardOverline: String,
    val cardBody: String,
    val cardSymbol: String,
    /** Label of the exam date field and section, for example 「필기 시험일」. */
    val examDateLabel: String,
    /** Scope note under the preparation period, or null when there is none. */
    val scopeNote: String?,
    val examInfoTitle: String,
    /** Label and value rows of the exam information section. */
    val examInfo: List<Pair<String, String>>,
    /** Description of the level step, before the learner picks a level. */
    val levelPrompt: String,
    /** The fixed self-assessment sentence sent in the plan request for each level choice. */
    val selfAssessments: Map<CurrentLevel, String>,
    /** Start of the plan heading's second line, before the preparation and exam dates. */
    val planScopePrefix: String,
    /** End of the exported calendar description's plan line, after the plan number. */
    val exportSuffix: String,
    val topics: CertificationTopics,
)

/** The local certification catalog, in the order the certificate step lists it. */
object Certifications {
    private val computerSpecialistLevel2 = Certification(
        id = "computer_specialist_level_2",
        name = "컴퓨터활용능력 2급",
        cardOverline = "국가기술자격 · 필기",
        cardBody = "컴퓨터 일반, 스프레드시트 일반 · 객관식 40문항, 40분",
        cardSymbol = "▤",
        examDateLabel = "필기 시험일",
        scopeNote = "이 앱은 필기 시험 준비만 다뤄요. 실기 준비는 포함하지 않아요.",
        examInfoTitle = "필기 시험 안내",
        examInfo = listOf(
            "과목" to "컴퓨터 일반, 스프레드시트 일반",
            "형식" to "객관식 40문항, 40분",
            "합격 기준" to "평균 60점 이상, 과목별 40점 이상",
            "시험일" to "상시 (CBT), 원하는 회차 접수",
        ),
        levelPrompt = "엑셀은 어느 정도 다뤄 봤나요? 고른 설명은 자기 평가 문장으로 계획 요청에 함께 보내요.",
        selfAssessments = mapOf(
            CurrentLevel.BEGINNER to "엑셀을 처음 공부하는 초보입니다.",
            CurrentLevel.INTERMEDIATE to "기본 기능은 알지만 함수와 차트는 연습이 필요합니다.",
            CurrentLevel.ADVANCED to "엑셀 기능에 익숙합니다.",
        ),
        planScopePrefix = "필기 시험 준비",
        exportSuffix = " · 컴퓨터활용능력 2급 필기",
        topics = CertificationTopics(
            byQuestionId = mapOf(
                1 to LocalTopics.SPREADSHEET_BASICS,
                2 to LocalTopics.FUNCTIONS_AND_DATA,
                3 to LocalTopics.FUNCTIONS_AND_DATA,
                4 to LocalTopics.CHARTS_AND_ANALYSIS,
                5 to LocalTopics.SPREADSHEET_BASICS,
                6 to LocalTopics.SYSTEM_USE,
                7 to LocalTopics.SYSTEM_USE,
                8 to LocalTopics.SYSTEM_USE,
                9 to LocalTopics.INTERNET_DATA,
                10 to LocalTopics.INTERNET_DATA,
                11 to LocalTopics.INTERNET_DATA,
                12 to LocalTopics.INTERNET_DATA,
                13 to LocalTopics.SYSTEM_PROTECTION,
                14 to LocalTopics.SYSTEM_PROTECTION,
                15 to LocalTopics.SPREADSHEET_BASICS,
                16 to LocalTopics.SPREADSHEET_BASICS,
                17 to LocalTopics.PAGE_SETUP_AND_PRINTING,
                18 to LocalTopics.MACROS,
            ),
            // 컴퓨터 일반 labels, 스프레드시트 일반 labels, then the unclassified label.
            order = listOf(
                LocalTopics.SYSTEM_USE, LocalTopics.INTERNET_DATA, LocalTopics.SYSTEM_PROTECTION,
                LocalTopics.SPREADSHEET_BASICS, LocalTopics.FUNCTIONS_AND_DATA, LocalTopics.CHARTS_AND_ANALYSIS,
                LocalTopics.PAGE_SETUP_AND_PRINTING, LocalTopics.MACROS,
                LocalTopics.UNCLASSIFIED,
            ),
        ),
    )

    val all: List<Certification> = listOf(computerSpecialistLevel2)

    /** Note under the certificate step's list. */
    const val supportNote = "지금은 컴퓨터활용능력 2급 필기만 지원해요. 진단 결과를 바탕으로 학습 순서를 구성해요."

    fun byId(id: String?): Certification? = id?.let { wanted -> all.firstOrNull { it.id == wanted } }

    /** The self-assessment sentence for [level] under [certificationId], or null for an unlisted certification. */
    fun selfAssessment(certificationId: String?, level: CurrentLevel): String? = byId(certificationId)?.selfAssessments?.get(level)

    /** The catalog name for [id]; a stored plan cannot hold an unlisted ID, so this falls back to the raw ID. */
    fun nameFor(id: String?): String = byId(id)?.name ?: id.orEmpty()
}
