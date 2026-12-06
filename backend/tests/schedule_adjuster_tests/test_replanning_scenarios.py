"""Scenario runner behavior on frozen cases, over real HTTP with isolated storage and no provider."""
import json
import unittest
from datetime import timedelta

from scenarios import replanning_scoring as scoring
from scenarios import run_replanning_scenarios as runner

CASES = {c["case_id"]: c for c in json.loads((runner.INPUTS / "cases.json").read_text())["cases"]}


class ScenarioRunnerTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.metrics = runner.load_plan_metrics()
        cls.subjects = cls.metrics.setup(str(runner.ROOT))
        cls.harness = runner.Harness()
        cls.runs = {}

    @classmethod
    def tearDownClass(cls):
        cls.harness.close()

    @classmethod
    def run_for(cls, case_id):
        if case_id not in cls.runs:
            cls.runs[case_id] = runner.make_run(cls.harness, cls.metrics, cls.subjects, CASES[case_id])
        return cls.runs[case_id]

    def test_every_scenario_starts_from_identical_store_bytes(self):
        run = self.run_for("A06")
        records = [run.s1(), run.s2(), run.reassessment("S3"), run.reassessment("S4"), run.s5a(), run.s5b()]
        digests = {r["start_store_sha256"] for r in records}
        self.assertEqual(len(digests), 1)
        self.assertEqual(digests, {runner.store_digest(
            {str(p.relative_to(run.pristine)): p.read_bytes() for p in sorted(run.pristine.rglob("*")) if p.is_file()})})
        self.assertEqual({r["input"]["T"] for r in records if r["input"]}, {runner.text(run.t)})
        self.assertEqual(runner.PROVIDER_ATTEMPTS, [])

    def test_missed_session_sources_follow_the_app_rule(self):
        run = self.run_for("A06")
        record = run.s1()
        rows = runner.study_rows(run.rows)
        past = [r for r in rows if scoring.span(r)[1] <= run.t]
        future = [r for r in rows if scoring.span(r)[0] >= run.t]
        partly = past[-4]
        expected = [(partly["schedule_id"], runner.duration(partly) - runner.duration(partly) * 50 // 100)]
        expected += [(r["schedule_id"], runner.duration(r)) for r in past[-3:] + future]
        self.assertEqual([(s["schedule_id"], s["remaining_minutes"]) for s in record["sources"]], expected)
        self.assertEqual(record["input"]["sources"], record["sources"])

    def test_reduced_availability_sources_are_only_the_removed_weekday(self):
        run = self.run_for("A06")
        record = run.s2()
        removed = record["removed_weekday"]
        future = [r for r in runner.study_rows(run.rows) if scoring.span(r)[0] >= run.t]
        by_day = [r["schedule_id"] for r in future if scoring.DAYS[scoring.span(r)[0].weekday()] == removed]
        self.assertEqual([s["schedule_id"] for s in record["sources"]], by_day)
        self.assertNotIn(removed, record["input"]["weekly_availability"])

    def test_earlier_exam_keeps_reported_rows_and_replaces_the_rest(self):
        run = self.run_for("A06")
        new_exam = run.exam + timedelta(days=run.params["earlier_exam_days"])
        rows = runner.study_rows(run.rows)
        beyond = [r for r in rows if scoring.span(r)[1] > new_exam]
        self.assertGreaterEqual(len(beyond), 2)
        progress = {beyond[0]["schedule_id"]: ("done", 100), beyond[1]["schedule_id"]: ("partly", 25)}
        sources, keep = runner.exam_sources(run.rows, progress, new_exam)
        self.assertEqual(keep, [beyond[0]["schedule_id"]])
        self.assertEqual(sources[0], {"schedule_id": beyond[1]["schedule_id"],
                                      "remaining_minutes": runner.duration(beyond[1]) - runner.duration(beyond[1]) // 4})
        self.assertEqual([s["schedule_id"] for s in sources[1:]], [r["schedule_id"] for r in beyond[2:]])
        self.assertEqual(run.s5a()["keep_after_exam_ids"], [])

    def test_earlier_exam_at_or_before_the_clock_is_excluded_without_a_request(self):
        record = self.run_for("B04").s5a()
        self.assertEqual((record["status"], record["reason"]), ("excluded", "the earlier exam is at or before the clock"))
        self.assertEqual(record["requests"], [])

    def test_earlier_exam_with_no_affected_rows_is_a_metadata_only_batch(self):
        record = self.run_for("G01").s5a()
        self.assertEqual((record["status"], record["metadata_only"], record["keep_after_exam_ids"]), ("replanned", True, []))
        self.assertEqual([r["label"] for r in record["requests"]], ["batch"])
        self.assertEqual(record["result"]["checks"]["C3"]["count"], 0)

    def test_invalid_reduced_availability_is_excluded_and_a_valid_empty_set_is_metadata_only(self):
        record = self.run_for("G01").s2()
        self.assertEqual(record["status"], "excluded")
        self.assertIn("invalid or empty availability", record["reason"])
        run = self.run_for("A06")
        run.start("S2")
        data = run.context("S2")
        fields = {"weekly_availability": run.weekly, "availability_overrides": run.overrides}
        record = run.remaining_flow("S2", data, [], fields, metadata_only=fields)
        self.assertEqual((record["status"], record["metadata_only"], [r["label"] for r in record["requests"]]),
                         ("replanned", True, ["batch"]))

    def test_shortened_previews_are_confirmed_and_recorded(self):
        run = self.run_for("A06")
        run.start("S1")
        shortened = [{"start_date": "2026/11/21/19/00", "end_date": "2026/11/21/19/20", "duration_minutes": 20}]
        placement = {"schedule_id": "study-90", "source_schedule_id": "study-20", "topic": "x",
                     "start_date": "2026/11/21/19/00", "end_date": "2026/11/21/19/20"}
        sent = []

        def send(label, payload, path="/schedules/adjust"):
            sent.append((label, payload))
            run.requests.append({"label": label, "mode": payload["mode"], "http_status": 200, "code": None, "detail": None,
                                 "schedule_id": None})
            return 200, {"placements": [placement], "shortened_sessions": shortened}

        run.send = send
        run.finish = lambda name, data, extra=None: extra
        try:
            extra = run.remaining_flow("S1", run.context("S1"), [{"schedule_id": "study-20", "remaining_minutes": 20}])
        finally:
            del run.send, run.finish
        batch = sent[1][1]
        self.assertEqual(batch["confirm_shortened_sessions"], shortened)
        self.assertNotIn("topic", batch["remaining"]["placements"][0])
        self.assertEqual(extra["shortened_sessions"], shortened)

    def test_later_exam_changes_no_row_and_scores_clean(self):
        record = self.run_for("A06").s5b()
        self.assertEqual(record["status"], "replanned")
        self.assertEqual({k: v["count"] for k, v in record["result"]["checks"].items()}, dict.fromkeys(scoring.CHECKS, 0))

    def test_refused_request_leaves_the_store_unchanged_and_is_scored_as_atomic(self):
        record = self.run_for("A06").s1()
        self.assertEqual(record["status"], "refused")
        self.assertIn("NOT_ENOUGH_TIME", record["failure"]["detail"])
        self.assertEqual(record["result"]["checks"]["C5"]["count"], 0)

    def test_reassessment_records_the_scores_the_bank_allows(self):
        run = self.run_for("A06")
        poor, strong = run.reassessment("S3"), run.reassessment("S4")
        self.assertEqual(len(poor["lowered_topics"]), 2)
        self.assertTrue(all(poor["achieved_scores"][t] <= 50 for t in poor["lowered_topics"]))
        self.assertEqual(set(strong["achieved_scores"].values()), {100.0})

    def test_no_provider_was_called(self):
        self.assertEqual(runner.PROVIDER_ATTEMPTS, [])


class AnswerSelectionTests(unittest.TestCase):
    def test_nearest_achievable_score_ties_go_lower(self):
        mask, earned, total = runner.nearest_score([1, 1, 1], 50.0)
        self.assertEqual((bin(mask).count("1"), earned, total), (1, 1, 3))
        mask, earned, total = runner.nearest_score([1, 1], 50.0)
        self.assertEqual(earned, 1)
        self.assertEqual(runner.nearest_score([1, 1, 1], 0.0)[1], 0)


if __name__ == "__main__":
    unittest.main()
