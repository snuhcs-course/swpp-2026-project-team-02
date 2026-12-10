import unittest
from datetime import datetime, timedelta
from allocation_explanation import allocation_explanation, topic_minutes
from schedule_adjuster.models import ScheduleEntry


def row(key, topic, minutes):
    stamp = datetime(2026, 12, 12, 18)
    return {"schedule_id": key, "topic": topic, "start_date": stamp.strftime("%Y/%m/%d/%H/%M"),
            "end_date": (stamp + timedelta(minutes=minutes)).strftime("%Y/%m/%d/%H/%M")}


class AllocationExplanationTests(unittest.TestCase):
    def test_creation_uses_actual_weighted_totals_and_excludes_external_events(self):
        result = allocation_explanation([], [row("study-1", "weak", 90), row("study-2", "strong", 45), row("external-1", "busy", 600)],
            "generation", scores={"weak": 0, "strong": 100}, weighted=True)
        self.assertIsNone(result["before_total_minutes"])
        self.assertEqual(result["after_total_minutes"], 135)
        topics = {t["topic"]: t for t in result["topics"]}
        self.assertEqual(set(topics), {"weak", "strong"})
        self.assertIsNone(topics["weak"]["before_minutes"])
        self.assertIsNone(topics["weak"]["delta_minutes"])
        self.assertIn("가중치 2", topics["weak"]["reasons"][0])
        self.assertIn("가중치 1", topics["strong"]["reasons"][0])

    def test_removed_and_added_topics_keep_exact_deltas(self):
        result = allocation_explanation([row("study-1", "removed", 60)], [row("study-2", "new", 30)], "batch_edit")
        self.assertEqual({t["topic"]: (t["before_minutes"], t["after_minutes"], t["delta_minutes"]) for t in result["topics"]},
                         {"removed": (60, 0, -60), "new": (0, 30, 30)})

    def test_partial_remaining_work_does_not_invent_a_report_or_score(self):
        source = ScheduleEntry("study-1", datetime(2026, 12, 12, 18), datetime(2026, 12, 12, 19), "topic")
        result = allocation_explanation([row("study-1", "topic", 60)], [row("study-2", "topic", 25)],
            "remaining_replan", sources=[(source, 25)])
        topic = result["topics"][0]
        self.assertEqual((topic["before_minutes"], topic["after_minutes"], topic["delta_minutes"]), (60, 25, -35))
        self.assertEqual(topic["remaining_minutes"], 25)
        self.assertIsNone(topic["completed_minutes"])
        self.assertIsNone(topic["diagnostic_percent"])
        self.assertIn("35분 줄었어요", topic["reasons"][-1])

    def test_reassessment_includes_protected_history_and_zero_scores(self):
        before = [row("study-1", "weak", 30), row("study-2", "weak", 30), row("study-3", "strong", 60)]
        context = {"protected_schedule_ids": ["study-1"], "high_score_threshold_percent": 80,
            "topics": [{"topic": "weak", "new_score_percent": 0, "has_study_reports": True,
                        "actual_study_minutes": 10, "completed_planned_minutes": 10, "unmet_planned_minutes": 50},
                       {"topic": "strong", "new_score_percent": 100, "has_study_reports": False, "unmet_planned_minutes": 60}]}
        result = allocation_explanation(before, [before[0], row("study-4", "weak", 75), row("study-5", "strong", 15)],
            "reassessment", context=context)
        topics = {t["topic"]: t for t in result["topics"]}
        self.assertEqual((result["before_total_minutes"], result["after_total_minutes"]), (120, 120))
        self.assertEqual(topics["weak"]["diagnostic_percent"], 0)
        self.assertEqual(topics["weak"]["delta_minutes"], 45)
        self.assertEqual(topics["strong"]["delta_minutes"], -45)
        self.assertEqual(topics["weak"]["completed_minutes"], 10)
        self.assertIsNone(topics["strong"]["completed_minutes"])
        self.assertTrue(any("보호되는 일정 30분" in r for r in topics["weak"]["reasons"]))

    def test_splitting_or_moving_a_topic_does_not_invent_a_change(self):
        result = allocation_explanation([row("study-1", "topic", 60)],
            [row("study-2", "topic", 30), row("study-3", "topic", 30)], "exam_change")
        self.assertEqual(result["topics"][0]["delta_minutes"], 0)

    def test_missing_diagnostic_is_not_described_as_zero(self):
        result = allocation_explanation([], [row("study-1", "topic", 40)], "generation")
        self.assertIsNone(result["topics"][0]["diagnostic_percent"])
        self.assertNotIn("가중치", " ".join(result["topics"][0]["reasons"]))

    def test_invalid_duration_cannot_be_described(self):
        with self.assertRaises(ValueError): topic_minutes([row("study-1", "topic", 0)])
