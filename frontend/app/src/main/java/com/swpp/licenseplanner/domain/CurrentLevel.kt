package com.swpp.licenseplanner.domain

/**
 * The three level choices and their short labels. The self-assessment sentence for each choice
 * depends on the certification and lives in its [Certification] entry.
 */
enum class CurrentLevel(val label: String) {
    BEGINNER("처음 공부해요"),
    INTERMEDIATE("기본 기능은 알아요"),
    ADVANCED("익숙해요"),
    ;

    companion object {
        /** The level whose sentence for [certificationId] equals [sentence], or null for an unknown certification or sentence. */
        fun fromSelfAssessment(certificationId: String?, sentence: String?): CurrentLevel? =
            Certifications.byId(certificationId)?.selfAssessments?.entries?.firstOrNull { it.value == sentence }?.key
    }
}
