"""The two HRDK national professional exam banks (공인중개사·주택관리사보 1차) are served like Level 2."""
import copy
import json
import threading
import unittest
from collections import Counter
from http.server import ThreadingHTTPServer
from urllib.request import urlopen

from api_server import DEFAULT_API_CONFIG, make_handler
from assessment_questionnaire import import_professional_exams as importer
from license_planner.catalog import get_certification

BANKS = {
    "공인중개사": "real_estate_agent_first_exam",
    "주택관리사보": "housing_manager_assistant_first_exam",
}
LEVEL_2 = "computer_specialist_level_2"


def stored_bank(certification_id):
    return json.loads((importer.ROOT / f"{certification_id}.json").read_text(encoding="utf-8"))


class ProfessionalExamRouteTests(unittest.TestCase):
    def setUp(self):
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(DEFAULT_API_CONFIG))
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        self.base = f"http://127.0.0.1:{self.server.server_port}/api/v1"

    def get(self, path):
        with urlopen(self.base + path, timeout=10) as response:
            return response.status, json.loads(response.read())

    def test_catalog_lists_both_exams(self):
        status, body = self.get("/certifications")
        self.assertEqual(status, 200)
        ids = [item["id"] for item in body["certifications"]]
        self.assertEqual(ids[0], LEVEL_2, "Level 2 stays first for older clients")
        self.assertLessEqual(set(BANKS.values()), set(ids))

    def test_each_exam_serves_balanced_attributed_selections(self):
        for certification_id in BANKS.values():
            topics = get_certification(certification_id).topics
            onboarding = self.get(f"/certifications/{certification_id}/questions")[1]["questions"]
            reassessment = self.get(f"/certifications/{certification_id}/reassessment-questions")[1]["questions"]
            with self.subTest(certification_id):
                self.assertEqual(len(onboarding), importer.SELECTION_SIZE)
                self.assertEqual(len(reassessment), importer.SELECTION_SIZE)
                self.assertFalse({q["id"] for q in onboarding} & {q["id"] for q in reassessment})
                topic_of = {q["id"]: q["topic"] for q in stored_bank(certification_id)["questions"]}
                per_topic = importer.SELECTION_SIZE // len(topics)
                for selection in (onboarding, reassessment):
                    self.assertEqual(Counter(topic_of[q["id"]] for q in selection),
                                     {topic: per_topic for topic in topics})
                    for question in selection:
                        self.assertIn("한국산업인력공단", question["source"])
                        self.assertIn("공공누리 제1유형", question["source"])
                        self.assertEqual(len(question["choices"]), 5)

    def test_authored_level_2_questions_carry_no_source(self):
        onboarding = self.get(f"/certifications/{LEVEL_2}/questions")[1]["questions"]
        reassessment = self.get(f"/certifications/{LEVEL_2}/reassessment-questions")[1]["questions"]
        self.assertTrue(all("source" not in question for question in onboarding + reassessment))


class ProfessionalExamImporterTests(unittest.TestCase):
    def test_prompt_items_move_to_their_own_lines_once(self):
        joined = "옳은 것은?\n\nㄱ. 첫째 설명이다.ㄴ. 둘째 설명이다. ㄷ. 셋째"
        formatted = importer.format_prompt(joined)
        self.assertEqual(formatted, "옳은 것은?\n\nㄱ. 첫째 설명이다.\nㄴ. 둘째 설명이다.\nㄷ. 셋째")
        self.assertEqual(importer.format_prompt(formatted), formatted)
        self.assertEqual(importer.format_prompt("ㄱ, ㄴ"), "ㄱ, ㄴ")

    def test_reselect_reproduces_the_stored_banks(self):
        for name, certification_id in BANKS.items():
            stored = stored_bank(certification_id)
            reselected = copy.deepcopy(stored)
            importer.select(reselected, name)
            with self.subTest(certification_id):
                self.assertEqual(reselected, stored)

    def test_only_selected_questions_are_reviewed(self):
        for certification_id in BANKS.values():
            bank = stored_bank(certification_id)
            selected = set(bank["onboarding_question_ids"]) | set(bank["reassessment_question_ids"])
            with self.subTest(certification_id):
                for question in bank["questions"]:
                    reviewed = question["review_status"] == "reviewed"
                    self.assertEqual(reviewed, question["id"] in selected)
                    if reviewed:
                        self.assertEqual(question["id"] // 10000, importer.SELECTION_YEAR)
                        self.assertTrue(question["syllabus_section"].strip())
                        self.assertTrue(question["explanation"].strip())

    def test_hand_reviewed_items_keep_their_explanations(self):
        bank = stored_bank(BANKS["공인중개사"])
        question = next(q for q in bank["questions"] if q["id"] == 20251005)
        self.assertEqual(question["syllabus_section"], "부동산 마케팅")
        self.assertIn("Positioning", question["explanation"])
        self.assertIn(20251005, bank["onboarding_question_ids"])

    def test_uneven_topic_split_is_rejected(self):
        bank = {"questions": [
            {"id": 20251001 + index, "topic": topic, "prompt": f"q{index}", "choices": {"A": "a", "B": "b"},
             "correct_answer": "A", "review_status": "draft"}
            for index, topic in enumerate(["가", "나", "다", "라", "마"] * 8)]}
        with self.assertRaisesRegex(ValueError, "split evenly"):
            importer.select(bank, "테스트")


if __name__ == "__main__":
    unittest.main()
