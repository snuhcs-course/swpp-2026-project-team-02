import json
import tempfile
import unittest
from pathlib import Path

from test_support.catalog_consistency import catalog_problems
from test_support.question_banks import CERT_ID, level_2_bank


class CheckedInCatalogTests(unittest.TestCase):
    def test_checked_in_catalogs_and_banks_agree(self):
        self.assertEqual(catalog_problems(), [])


class TemporaryCatalogTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp(prefix="catalog-consistency-"))
        self.addCleanup(self._remove)
        self.questionnaire = self.root / "assessment_questionnaire"
        self.questionnaire.mkdir()
        self.write_selector([CERT_ID])
        self.write_planner([CERT_ID])
        self.write_map({CERT_ID: "questions.json"})
        self.write_bank("questions.json", level_2_bank())

    def _remove(self):
        import shutil
        shutil.rmtree(self.root, ignore_errors=True)

    def write_selector(self, ids):
        rows = [{"id": item, "name": item, "enabled": True, "exam_authority": "기관",
                 "schedule_url": "https://example.invalid/schedule"} for item in ids]
        (self.root / "selector.json").write_text(json.dumps({"certifications": rows}), encoding="utf-8")

    def write_planner(self, ids):
        topics = sorted({row["topic"] for row in level_2_bank()["questions"] if "topic" in row})
        rows = [{"id": item, "display_name": item, "topics": topics} for item in ids]
        (self.root / "planner.json").write_text(json.dumps({"certifications": rows}, ensure_ascii=False),
                                                encoding="utf-8")

    def write_map(self, mapping):
        (self.questionnaire / "question_banks.json").write_text(json.dumps(mapping), encoding="utf-8")

    def write_bank(self, name, document):
        (self.questionnaire / name).write_text(json.dumps(document, ensure_ascii=False), encoding="utf-8")

    def problems(self):
        return catalog_problems(self.root / "selector.json", self.root / "planner.json", self.questionnaire)

    def test_consistent_temporary_files_pass(self):
        self.assertEqual(self.problems(), [])

    def test_enabled_id_missing_from_planner_catalog_is_named(self):
        self.write_selector([CERT_ID, "new_certification"])
        problems = self.problems()
        self.assertEqual(len(problems), 1)
        self.assertIn("new_certification", problems[0])
        self.assertIn("planner catalog", problems[0])

    def test_missing_bank_mapping_is_named(self):
        self.write_selector([CERT_ID, "new_certification"])
        self.write_planner([CERT_ID, "new_certification"])
        problems = self.problems()
        self.assertEqual(len(problems), 1)
        self.assertIn("new_certification", problems[0])
        self.assertIn("no entry", problems[0])

    def test_mapped_bank_file_that_does_not_exist_is_named(self):
        self.write_map({CERT_ID: "absent.json"})
        problems = self.problems()
        self.assertEqual(len(problems), 1)
        self.assertIn(CERT_ID, problems[0])
        self.assertIn("could not be read", problems[0])

    def test_mapped_bank_that_fails_validation_is_named(self):
        document = level_2_bank()
        document["questions"][0]["topic"] = "계획 카탈로그에 없는 주제"
        self.write_bank("questions.json", document)
        problems = self.problems()
        self.assertEqual(len(problems), 1)
        self.assertIn(CERT_ID, problems[0])
        self.assertIn("unsupported topic", problems[0])


if __name__ == "__main__":
    unittest.main()
