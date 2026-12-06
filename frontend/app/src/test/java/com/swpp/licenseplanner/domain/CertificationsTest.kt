package com.swpp.licenseplanner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CertificationsTest {
    private val level2 = "computer_specialist_level_2"

    @Test fun theCatalogListsTheSupportedCertificationFirstAndLooksItUpById() {
        assertEquals(listOf(level2, "real_estate_agent_first_exam", "housing_manager_assistant_first_exam"), Certifications.all.map { it.id })
        assertEquals(listOf(level2), Certifications.available(demo = true).map { it.id })
        assertSame(Certifications.all.first(), Certifications.byId(level2))
        assertNull(Certifications.byId("unknown_cert"))
        assertNull(Certifications.byId(null))
        assertEquals("컴퓨터활용능력 2급", Certifications.nameFor(level2))
        assertEquals("unknown_cert", Certifications.nameFor("unknown_cert"))
    }

    @Test fun professionalExamAdaptiveAnchorHasCivilLawTopic() {
        assertEquals("민법 및 민사특별법 중 부동산중개에 관련되는 규정",
            LocalTopics.labelFor("real_estate_agent_first_exam", 20251062))
    }

    @Test fun levelTwoLabelsAndOrderAreUnchanged() {
        assertEquals("차트와 분석", LocalTopics.labelFor(level2, 4))
        assertEquals("매크로 활용", LocalTopics.labelFor(level2, 18))
        assertEquals("미분류 예시 문항", LocalTopics.labelFor(level2, 19))
        assertEquals(
            listOf(
                "컴퓨터 시스템 활용", "인터넷 자료 활용", "컴퓨터 시스템 보호",
                "스프레드시트 기본", "함수와 데이터 관리", "차트와 분석", "페이지 설정과 인쇄", "매크로 활용",
                "미분류 예시 문항",
            ),
            LocalTopics.catalogOrder(level2),
        )
    }

    @Test fun anUnknownCertificationHasOnlyTheUnclassifiedLabel() {
        assertEquals("미분류 예시 문항", LocalTopics.labelFor("unknown_cert", 4))
        assertEquals("미분류 예시 문항", LocalTopics.labelFor(null, 4))
        assertEquals(listOf("미분류 예시 문항"), LocalTopics.catalogOrder("unknown_cert"))
        assertEquals(listOf("미분류 예시 문항"), LocalTopics.catalogOrder(null))
    }

    @Test fun aDraftOfAnUnknownCertificationIsRejectedButACatalogOneIsKept() {
        val fresh = PlanFormState(preparationStart = LocalDate.of(2026, 11, 18))
        assertTrue(CreationDraft(fresh, CreationStep.CERTIFICATION).isValid)
        assertTrue(CreationDraft(fresh.copy(certificationId = level2), CreationStep.LEVEL).isValid)
        assertFalse(CreationDraft(fresh.copy(certificationId = "unknown_cert"), CreationStep.LEVEL).isValid)
    }

    @Test fun levelTwoSelfAssessmentSentencesAndPromptAreUnchangedAndRoundTrip() {
        val sentences = mapOf(
            CurrentLevel.BEGINNER to "엑셀을 처음 공부하는 초보입니다.",
            CurrentLevel.INTERMEDIATE to "기본 기능은 알지만 함수와 차트는 연습이 필요합니다.",
            CurrentLevel.ADVANCED to "엑셀 기능에 익숙합니다.",
        )
        assertEquals(CurrentLevel.entries.toSet(), sentences.keys)
        for ((level, sentence) in sentences) {
            assertEquals(sentence, Certifications.selfAssessment(level2, level))
            assertEquals(level, CurrentLevel.fromSelfAssessment(level2, sentence))
        }
        assertEquals("엑셀은 어느 정도 다뤄 봤나요? 고른 설명은 자기 평가 문장으로 계획 요청에 함께 보내요.", Certifications.byId(level2)?.levelPrompt)
        assertEquals(listOf("처음 공부해요", "기본 기능은 알아요", "익숙해요"), CurrentLevel.entries.map { it.label })
    }

    @Test fun anUnknownCertificationOrSentenceHasNoLevel() {
        assertNull(CurrentLevel.fromSelfAssessment("unknown_cert", "엑셀 기능에 익숙합니다."))
        assertNull(CurrentLevel.fromSelfAssessment(null, "엑셀 기능에 익숙합니다."))
        assertNull(CurrentLevel.fromSelfAssessment(level2, "알 수 없는 문장"))
        assertNull(CurrentLevel.fromSelfAssessment(level2, null))
        assertNull(Certifications.selfAssessment("unknown_cert", CurrentLevel.BEGINNER))
    }
}
