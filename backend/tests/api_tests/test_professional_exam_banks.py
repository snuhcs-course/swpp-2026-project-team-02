"""The two HRDK national professional exam banks (공인중개사·주택관리사보 1차) are served like Level 2."""
import copy
from dataclasses import replace
import json
import threading
import tempfile
import unittest
from collections import Counter
from http.server import ThreadingHTTPServer
from urllib.request import urlopen
from urllib.request import Request
from pathlib import Path
from unittest.mock import patch
from datetime import datetime

from api_server import DEFAULT_API_CONFIG, make_handler
from assessment_questionnaire import import_professional_exams as importer
import assessment_service
from license_planner.catalog import get_certification
from license_planner.models import AssessmentItem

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
    def test_invalid_overlay_keeps_fixed_planning_available(self):
        from scenarios.run_device_pass_fixture import device_pass_server
        from test_support.device_tokens import bearer
        cert = BANKS["공인중개사"]
        with tempfile.TemporaryDirectory() as tmp, device_pass_server("professional-exam", datetime(2026, 12, 6, 12), certification_id=cert) as server:
            path = Path(tmp) / "overlay.json"
            for contents in (None, "not json"):
                if contents is not None: path.write_text(contents)
                with patch.object(assessment_service, "ADAPTIVE_CONFIG_PATH", path):
                    fixed = assessment_service.get_public_questions(cert)["questions"]
                    self.assertEqual(assessment_service.get_public_questions(cert, True)["questions"], fixed)
                    self.assertEqual(assessment_service.get_reassessment_questions(cert, True)["questions"],
                                     assessment_service.get_reassessment_questions(cert)["questions"])
                    results = [{"problem_id": q["id"], "question": q["prompt"], "choices": q["choices"],
                                "correct_answer": q["correct_answer"], "user_answer": q["correct_answer"],
                                "is_correct": True, "possible_score": q["possible_score"]} for q in fixed]
                    weekly = {day: [{"start": "19:00", "duration_minutes": 90}] for day in
                              ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")}
                    payload = {"certification_id": cert, "self_assessment": "처음 공부합니다", "preparation_start": "2026/12/07/00/00",
                               "exam_date": "2026/12/21/00/00", "weekly_availability": weekly,
                               "assessment_results": {"certification_id": cert, "results": results}}
                    request = Request(server.api_base_url + "/study-plans", data=json.dumps(payload).encode(),
                                      headers={"Content-Type": "application/json", **bearer()})
                    with urlopen(request, timeout=10) as response:
                        self.assertEqual(response.status, 200)
    def test_edited_candidate_falls_back_but_issued_answers_stay_valid(self):
        cert = BANKS["공인중개사"]
        issued = assessment_service.get_reassessment_questions(cert, True)
        snapshot = assessment_service._snapshot(cert)
        original = json.loads(snapshot.document_json)
        group = issued["attempt"]["groups"][0]
        for field in ("prompt", "choices"):
            document = copy.deepcopy(original)
            q = next(q for q in document["questions"] if q["id"] == group["anchor_id"])
            if field == "prompt": q["prompt"] += " 수정"
            else: q["choices"][next(iter(q["choices"]))] += " 수정"
            changed = replace(snapshot, document_json=json.dumps(document, ensure_ascii=False))
            with patch.object(assessment_service, "_snapshot", return_value=changed):
                self.assertEqual(assessment_service.get_reassessment_questions(cert, True)["attempt"]["mode"], "fixed")
                required = {g["anchor_id"] for g in issued["attempt"]["groups"]} | {g["easier_id"] for g in issued["attempt"]["groups"]}
                results = [{"problem_id": q["id"], "question": q["prompt"], "choices": q["choices"] | {"UNKNOWN": "모르겠음"},
                            "correct_answer": q["correct_answer"], "possible_score": q["possible_score"],
                            "user_answer": "UNKNOWN", "is_correct": False}
                           for q in issued["questions"] if q["id"] in required]
                self.assertEqual(len(assessment_service.reassessment_topic_results(cert, {"certification_id": cert,
                    "results": results, "attempt_token": issued["attempt"]["attempt_token"]})), 6)

    def test_overlay_matching_is_limited_to_onboarding_replacements(self):
        cert = BANKS["공인중개사"]
        bank = stored_bank(cert)
        by_id = {item["id"]: item for item in bank["questions"]}
        for key in (20251008, 20251062, 20251057):
            q = by_id[key]
            item = AssessmentItem(key, q["prompt"], q["choices"], q["correct_answer"],
                                  q["correct_answer"], True, float(q["possible_score"]))
            matched, unresolved = assessment_service.partition_assessment(cert, (item,))
            self.assertEqual(bool(matched), key != 20251057)
            self.assertEqual(bool(unresolved), key == 20251057)
            if key == 20251062:
                self.assertEqual(matched[0].topic, q["topic"])

    def test_missing_or_malformed_overlay_keeps_fixed_routes_and_matching(self):
        cert = BANKS["공인중개사"]
        fixed = [assessment_service.get_public_questions(cert), assessment_service.get_reassessment_questions(cert)]
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "overlay.json"
            for contents in (None, "not json"):
                if contents is not None:
                    path.write_text(contents)
                with patch.object(assessment_service, "ADAPTIVE_CONFIG_PATH", path):
                    self.assertEqual(assessment_service.get_public_questions(cert, True)["questions"], fixed[0]["questions"])
                    self.assertEqual(assessment_service.get_reassessment_questions(cert, True)["questions"], fixed[1]["questions"])
                    q = fixed[0]["questions"][0]
                    item = AssessmentItem(q["id"], q["prompt"], q["choices"], q["correct_answer"],
                                          q["correct_answer"], True, float(q["possible_score"]))
                    self.assertEqual(len(assessment_service.partition_assessment(cert, (item,))[0]), 1)

    def test_adaptive_selections_and_fallback(self):
        config = json.loads(assessment_service.ADAPTIVE_CONFIG_PATH.read_text(encoding="utf-8"))
        for certification_id in BANKS.values():
            selections = []
            for mode, load in (("onboarding", assessment_service.get_public_questions),
                               ("reassessment", assessment_service.get_reassessment_questions)):
                fixed = load(certification_id)
                adaptive = load(certification_id, True)
                self.assertEqual(adaptive["attempt"]["mode"], "adaptive")
                self.assertEqual(len(adaptive["attempt"]["groups"]), 6)
                selections.append({q["id"] for q in adaptive["questions"]})
                rates = {i["question_id"]: i["correct_rate_percent"] for i in config["exams"][certification_id]["modes"][mode]["items"]}
                for group in adaptive["attempt"]["groups"]:
                    self.assertLess(rates[group["harder_id"]], rates[group["anchor_id"]])
                    self.assertLess(rates[group["anchor_id"]], rates[group["easier_id"]])
                self.assertTrue(all(q.get("source") for q in adaptive["questions"]))
                for mutation in ("missing_rate", "missing_fingerprint", "tie"):
                    modified = copy.deepcopy(config)
                    items = modified["exams"][certification_id]["modes"][mode]["items"]
                    if mutation == "missing_rate": del items[0]["correct_rate_percent"]
                    elif mutation == "missing_fingerprint": del items[0]["bank_content_sha256"]
                    else:
                        group = adaptive["attempt"]["groups"][0]
                        by_id = {item["question_id"]: item for item in items}
                        subject = by_id[group["anchor_id"]]["subject"]
                        for item in items:
                            if item["subject"] == subject:
                                item["correct_rate_percent"] = 50
                    with tempfile.TemporaryDirectory() as tmp:
                        path = Path(tmp) / "overlay.json"
                        path.write_text(json.dumps(modified), encoding="utf-8")
                        with patch.object(assessment_service, "ADAPTIVE_CONFIG_PATH", path):
                            fallback = load(certification_id, True)
                            self.assertEqual(fallback["attempt"]["mode"], "fixed", mutation)
                            self.assertEqual(fallback["questions"], fixed["questions"])
            self.assertFalse(selections[0] & selections[1])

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
                snapshot = assessment_service._snapshot(certification_id)
                before = [assessment_service.get_public_questions(certification_id),
                          assessment_service.get_reassessment_questions(certification_id)]
                groups = [assessment_service.get_public_questions(certification_id, True)["attempt"]["groups"],
                          assessment_service.get_reassessment_questions(certification_id, True)["attempt"]["groups"]]
                with patch.object(assessment_service, "_snapshot", return_value=replace(snapshot, document_json=json.dumps(reselected))):
                    self.assertEqual(before, [assessment_service.get_public_questions(certification_id),
                                              assessment_service.get_reassessment_questions(certification_id)])
                    self.assertEqual(groups, [assessment_service.get_public_questions(certification_id, True)["attempt"]["groups"],
                                              assessment_service.get_reassessment_questions(certification_id, True)["attempt"]["groups"]])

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
