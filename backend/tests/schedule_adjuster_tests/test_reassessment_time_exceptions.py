import copy
from datetime import datetime, timedelta
import json
import unittest
from unittest.mock import patch

from schedule_adjuster.models import ScheduleEntry
from schedule_adjuster.reassessment_agent import ReassessmentAgent, build_context, time_adjustment, decode_topic_ids


class HomogeneousTimeExceptionTests(unittest.TestCase):
    def test_wire_ids_decode_without_changing_budgets_or_topic_spelling(self):
        names = ["인터넷 자료 활용", "차트와 분석"]
        proposal = {"topic_minutes": [{"topic": "t1", "minutes": 25}, {"topic": "t2", "minutes": 35}],
                    "weak_topic_allocations": [{"topic": "t1", "minutes": 25}]}
        decoded = decode_topic_ids(proposal, names)
        self.assertEqual(decoded["topic_minutes"], dict(zip(names, [25, 35])))
        self.assertEqual(decoded["weak_topic_allocations"][0]["topic"], names[0])
        self.assertEqual(proposal["topic_minutes"][0]["topic"], "t1")

    def test_wire_duplicate_unknown_or_guessed_alias_is_rejected(self):
        for names in (("t1", "t1"), ("t1", "A"), ("A_", "t2"), ([], "t2")):
            with self.subTest(names=names), self.assertRaises(ValueError):
                decode_topic_ids({"topic_minutes": [{"topic": t, "minutes": 30} for t in names]}, ["A", "B"])

    def test_wire_tool_uses_ascii_ids_instead_of_korean_property_names(self):
        context = self.context((False, False))
        (_, _, _), model = self.run_agent(context, [self.proposal(context, (60, 60))])
        schema = model.call_args.kwargs["tools"][0]["parameters"]["properties"]["topic_minutes"]
        self.assertEqual(schema["type"], "array")
        self.assertEqual(schema["items"]["properties"]["topic"]["enum"], ["t1", "t2"])

    def test_all_high_cannot_pad_unrestricted_topic_to_preserve_total(self):
        context = self.context()
        # A has reported past work, so its 60 remaining minutes are not review-only.
        context["topics"][0]["review_only_reasons"] = []
        p = self.proposal(context, (90, 30))
        with self.assertRaisesRegex(RuntimeError, "cannot absorb released time"):
            self.run_agent(context, [p] * 4)
        (rows, _, _), model = self.run_agent(context, [self.proposal(context, (60, 30))])
        self.assertEqual(time_adjustment(context, rows)["after_minutes"], 90)
        self.assertEqual(model.call_count, 1)

    def context(self, scores=(True, True)):
        now = datetime(2026, 12, 2, 12)
        rows = tuple(ScheduleEntry(f"study-{i+1}", now+timedelta(days=i+1), now+timedelta(days=i+1, minutes=60), t)
                     for i, t in enumerate(("A", "B")))
        return build_context(rows, set(), [(t, 1, correct) for t, correct in zip(("A", "B"), scores)],
                             replan_from=now, now=now, first_new_study_id="study-3", reports={}, passing_score=60)

    def proposal(self, context, amounts=(30, 30)):
        p = {"topic_minutes": dict(zip(("A", "B"), amounts)), "rationale": "총시간 보존과 진단별 분량을 함께 만족할 수 없어 기존 시간대 안에서만 조정"}
        high = [t for t in context["topics"] if t["review_only_reasons"]]
        weak = [t for t in context["topics"] if t["new_score_percent"] < 70]
        if high:
            p["review_sessions"] = [{"topic": t["topic"], "minutes": p["topic_minutes"][t["topic"]], "reason": "고득점 토픽의 1회 복습"} for t in high]
        if weak:
            p["weak_topic_allocations"] = [{"topic": t["topic"], "minutes": p["topic_minutes"][t["topic"]], "review_minutes": 15, "reason": "진단·미보고·원본 잔여량을 고려한 분량"} for t in weak]
        return p

    def run_agent(self, context, proposals, name="propose_topic_budgets"):
        replies = [{"status": "completed", "output": [{"type": "function_call", "call_id": f"proposal-{i}", "name": name,
                   "arguments": json.dumps(p)}]} for i, p in enumerate(proposals)]
        with patch("schedule_adjuster.reassessment_agent.load_api_key", return_value="synthetic"), \
             patch("schedule_adjuster.reassessment_agent.load_model", return_value="test-model"), \
             patch("schedule_adjuster.reassessment_agent.create_response", side_effect=replies) as model:
            return ReassessmentAgent().run(context), model

    def test_all_high_conflict_reduces_inside_original_intervals(self):
        context = self.context()
        before = copy.deepcopy(context)
        (rows, _, trace), model = self.run_agent(context, [self.proposal(context)])
        adjustment = time_adjustment(context, rows)
        self.assertEqual((adjustment["before_minutes"], adjustment["after_minutes"]), (120, 60))
        self.assertEqual(adjustment["score_group"], "all_high")
        self.assertEqual(trace[0]["validation"]["time_adjustment"], adjustment)
        self.assertEqual(json.loads(model.call_args.kwargs["input_items"][0]["content"])["time_preservation_mode"], "allow_reduction")
        self.assertEqual(context, before)

    def test_all_low_valid_total_is_kept_without_exception(self):
        context = self.context((False, False))
        (rows, _, trace), _ = self.run_agent(context, [self.proposal(context, (60, 60))])
        self.assertIsNone(time_adjustment(context, rows))
        self.assertIsNone(trace[0]["validation"]["time_adjustment"])

    def test_all_low_smaller_proposal_uses_exception_after_exact_failure(self):
        context = self.context((False, False))
        (rows, _, trace), model = self.run_agent(context, [self.proposal(context)])
        self.assertEqual(time_adjustment(context, rows)["score_group"], "all_low")
        self.assertEqual(time_adjustment(context, rows)["after_minutes"], 60)
        self.assertEqual(model.call_count, 1)
        self.assertEqual(context["time_preservation_mode"], "exact")

    def test_mixed_scores_cannot_reduce_total_but_can_correct_to_conservation(self):
        context = self.context((True, False))
        (rows, _, trace), model = self.run_agent(context, [self.proposal(context), self.proposal(context, (30, 90))])
        self.assertIsNone(time_adjustment(context, rows))
        self.assertEqual(model.call_count, 2)
        self.assertIsNone(trace[0]["validation"]["time_adjustment"])

    def test_exception_never_allows_more_total_time(self):
        for scores in ((True, True), (False, False)):
            context = self.context(scores)
            with self.subTest(scores=scores), self.assertRaisesRegex(RuntimeError, "exhausted"):
                self.run_agent(context, [self.proposal(context, (75, 75))] * 4)

    def test_exception_still_rejects_oversized_source_interval(self):
        context = self.context((False, False))
        p = self.proposal(context)
        del p["topic_minutes"]
        p["allocations"] = [{"schedule_id": "study-1", "pieces": [{"topic": "A", "minutes": 90}]},
                            {"schedule_id": "study-2", "pieces": []}]
        with self.assertRaisesRegex(RuntimeError, "exhausted"):
            self.run_agent(context, [p] * 4, name="propose_reassessment")

    def test_exception_does_not_remove_weak_topic_coverage(self):
        context = self.context((False, False))
        p = self.proposal(context, (0, 60))
        with self.assertRaisesRegex(RuntimeError, "exhausted"):
            self.run_agent(context, [p] * 4)
