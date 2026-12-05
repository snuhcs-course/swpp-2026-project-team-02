"""Replan one generated plan per frozen case through the real HTTP API and score each result.

From backend: python -m scenarios.run_replanning_scenarios --label baseline --output scenarios/results/replanning
Every case starts from the same model-free plan and a fixed clock. Storage is
isolated and no provider is reachable, except with --live-reassessment, which
runs only the two reassessment scenarios with the configured model.
"""
from __future__ import annotations

import argparse
import copy
import hashlib
import importlib.util
import json
import re
import shutil
import statistics
import subprocess
import sys
import tempfile
import threading
import time
from collections import Counter
from datetime import datetime, timedelta
from http.server import ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import api_service  # noqa: E402
from api_server import DEFAULT_API_CONFIG, make_handler  # noqa: E402
from assessment_service import get_reassessment_questions  # noqa: E402
from schedule_adjuster import reassessment_agent as reassessment_module  # noqa: E402
from schedule_adjuster.csv_io import parse_schedule_rows, render_schedule_csv  # noqa: E402
from study_availability import parse_availability_context  # noqa: E402
from test_support.admission import roomy_admission  # noqa: E402
from test_support.device_tokens import bearer, owner_store  # noqa: E402
from test_support.reassessment_agent import ScriptedReassessmentAgent  # noqa: E402
from scenarios import replanning_scoring as scoring  # noqa: E402

INPUTS = ROOT / "scenarios" / "inputs" / "replanning"
PLAN_METRICS = ROOT.parent / "docs" / "iter5-plan-quality" / "plan_metrics.py"
HASHED = (("cases.json", INPUTS / "cases.json"), ("scenario_parameters.json", INPUTS / "scenario_parameters.json"),
          ("thresholds.json", INPUTS / "thresholds.json"), ("replanning_scoring.py", ROOT / "scenarios" / "replanning_scoring.py"),
          ("run_replanning_scenarios.py", Path(__file__).resolve()))
SCENARIOS = ("S1", "S2", "S3", "S4", "S5a", "S5b")
REASSESSMENT = ("S3", "S4")
CERT = "computer_specialist_level_2"
FMT = scoring.FMT
KEYS = ("schedule_id", "start_date", "end_date", "topic")
PROVIDER_ATTEMPTS: list[str] = []
LIVE_USAGE: list[dict] = []


def text(value: datetime) -> str:
    return value.strftime(FMT)


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def forbidden(name):
    def refuse(*args, **kwargs):
        PROVIDER_ATTEMPTS.append(name)
        raise AssertionError(f"{name} must not be called during replanning evaluation")
    return refuse


def load_plan_metrics():
    spec = importlib.util.spec_from_file_location("plan_metrics", PLAN_METRICS)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def store_digest(files):
    """Digest of the stored plan CSV bytes; file names and metadata carry generated identities and are left out."""
    digest = hashlib.sha256()
    for content in sorted(data for name, data in files.items() if name.endswith(".csv")):
        digest.update(content + b"\0")
    return digest.hexdigest()


def wire(rows):
    return [{k: r[k] for k in KEYS} for r in rows]


def study_rows(rows):
    return sorted((r for r in rows if scoring.is_study(r)),
                  key=lambda r: (r["start_date"], r["end_date"], int(r["schedule_id"][6:])))


def duration(row):
    return scoring.minutes(*scoring.span(row))


def highest_suffix(rows):
    return max((int(r["schedule_id"][6:]) for r in rows if scoring.is_study(r)), default=0)


def remaining_minutes(row, status="unreported", percent=0):
    """Remaining study minutes of one row; a partly share rounds down, so the remainder rounds up."""
    scheduled = duration(row)
    if status == "done":
        return 0
    if status == "partly":
        return scheduled - scheduled * percent // 100
    return scheduled


def plan_sources(rows, progress):
    """Every current study row with remaining minutes, in start/end/suffix order."""
    sources = []
    for row in study_rows(rows):
        status, percent = progress.get(row["schedule_id"], ("unreported", 0))
        left = remaining_minutes(row, status, percent)
        if left > 0:
            sources.append({"schedule_id": row["schedule_id"], "remaining_minutes": left})
    return sources


def exam_sources(rows, progress, new_exam):
    """Rows ending after the new exam: those with remaining minutes are re-placed, the rest are kept."""
    sources, keep = [], []
    for row in study_rows(rows):
        if scoring.span(row)[1] <= new_exam:
            continue
        status, percent = progress.get(row["schedule_id"], ("unreported", 0))
        left = remaining_minutes(row, status, percent)
        (sources if left > 0 else keep).append({"schedule_id": row["schedule_id"], "remaining_minutes": left}
                                               if left > 0 else row["schedule_id"])
    return sources, keep


def reduced_availability(weekly, overrides, rows, t):
    """Remove the weekday holding the most future study minutes, ties to the earliest weekday."""
    minutes = Counter()
    for row in study_rows(rows):
        a, b = scoring.span(row)
        if a >= t:
            minutes[a.weekday()] += scoring.minutes(a, b)
    if not minutes:
        return None
    day = scoring.DAYS[min(minutes, key=lambda d: (-minutes[d], d))]
    trim = lambda week: {k: v for k, v in week.items() if k != day}
    return day, trim(weekly), {monday: trim(week) for monday, week in overrides.items()}


def unfit_future_sources(rows, t, exam, weekly, overrides):
    effective = scoring.windows(weekly, overrides, t - timedelta(days=1), exam + timedelta(days=1))
    return [{"schedule_id": r["schedule_id"], "remaining_minutes": duration(r)} for r in study_rows(rows)
            if scoring.span(r)[0] >= t
            and not any(x <= scoring.span(r)[0] and scoring.span(r)[1] <= y for x, y in effective)]


def nearest_score(points, target):
    """Correct-answer subset whose score percent is closest to the target; ties go to the lower score."""
    total = sum(points)
    best = None
    for mask in range(1 << len(points)):
        earned = sum(p for i, p in enumerate(points) if mask >> i & 1)
        key = (round(abs(earned / total * 100 - target), 9), earned)
        if best is None or key < best[0]:
            best = (key, mask, earned)
    return best[1], best[2], total


def reassessment_answers(scores, targets, questions):
    """Answer each topic's bank questions to land nearest its target percent; return payload and scores."""
    by_topic: dict[str, list] = {}
    for q in questions:
        by_topic.setdefault(q["topic"], []).append(q)
    correct, achieved = set(), {}
    for topic, items in sorted(by_topic.items()):
        mask, earned, total = nearest_score([q["possible_score"] for q in items], targets[topic])
        correct |= {q["id"] for i, q in enumerate(items) if mask >> i & 1}
        achieved[topic] = [earned, total]
    results = [{"problem_id": q["id"], "question": q["prompt"], "choices": q["choices"] | {"UNKNOWN": "모르겠음"},
                "correct_answer": q["correct_answer"], "possible_score": q["possible_score"],
                "user_answer": q["correct_answer"] if q["id"] in correct else "UNKNOWN", "is_correct": q["id"] in correct}
               for q in questions]
    return {"certification_id": CERT, "results": results}, achieved


class Harness:
    """In-process HTTP server with isolated storage, a movable clock and a scripted or live reassessment agent."""

    def __init__(self, live=False):
        self.live = live
        self.now = datetime(2026, 1, 1)
        self.temp = tempfile.TemporaryDirectory()
        self.pristine = Path(self.temp.name) / "pristine"
        self.pristine.mkdir()
        self.root = self.pristine
        self.patches = [patch.object(api_service, "current_korea_minute", lambda: self.now),
                        patch.object(api_service, "PlanningAgent", forbidden("PlanningAgent")),
                        patch.object(api_service, "AdjustmentAgent", forbidden("AdjustmentAgent")),
                        patch.object(api_service, "load_adjuster_availability", forbidden("load_adjuster_availability")),
                        patch.object(api_service, "load_personal_availability", forbidden("load_personal_availability"))]
        if live:
            real = reassessment_module.create_response

            def recording(*args, **kwargs):
                response = real(*args, **kwargs)
                LIVE_USAGE.append({k: v for k, v in (response.get("usage") or {}).items() if isinstance(v, (int, float))}
                                  | {"model": response.get("model")})
                return response
            self.patches.append(patch.object(reassessment_module, "create_response", recording))
        else:
            self.patches += [patch.object(api_service, "ReassessmentAgent", ScriptedReassessmentAgent),
                             patch.object(reassessment_module, "create_response", forbidden("create_response"))]
        for item in self.patches:
            item.start()
        handler = make_handler(DEFAULT_API_CONFIG, roomy_admission())
        handler.log_message = lambda *args: None
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=3)
        for item in reversed(self.patches):
            item.stop()
        self.temp.cleanup()

    def use(self, root: Path, now: datetime):
        self.root, self.now = root, now
        api_service.STUDY_PLAN_OUTPUT_DIR = root

    def files(self):
        return {str(p.relative_to(self.root)): p.read_bytes() for p in sorted(self.root.rglob("*")) if p.is_file()}

    def call(self, path, payload=None):
        data = json.dumps(payload).encode() if payload is not None else None
        request = Request(f"http://127.0.0.1:{self.server.server_port}/api/v1{path}", data=data,
                          headers={"Content-Type": "application/json", **bearer()})
        started = time.perf_counter()
        try:
            response = urlopen(request, timeout=120)
        except HTTPError as error:
            response = error
        with response:
            body = json.loads(response.read().decode())
            return response.status, body, round((time.perf_counter() - started) * 1000)


class CaseRun:
    """One case's initial plan; each scenario runs against a fresh copy of the same stored bytes."""

    def __init__(self, harness, plan_metrics, subject_of, case, req, stats, rows, params, thresholds, high_threshold):
        self.h, self.pm, self.subject_of, self.case = harness, plan_metrics, subject_of, case
        self.params, self.thresholds, self.high_threshold = params, thresholds, high_threshold
        self.req, self.stats, self.rows = req, stats, wire(rows)
        raw = case["request"]
        self.weekly, self.overrides = raw["weekly_availability"], raw.get("availability_overrides") or {}
        self.prep, self.exam = req.preparation_start, req.exam_date
        mid = self.prep + (self.exam - self.prep) / 2
        self.future_start = next((scoring.span(r)[0] for r in study_rows(self.rows) if scoring.span(r)[0] >= mid), None)
        self.t = self.future_start
        self.traces: list[dict] = []
        if self.t is None:
            return
        self.pristine = harness.pristine / case["case_id"]
        store = owner_store(self.pristine)
        context = parse_availability_context({"weekly_availability": self.weekly, "availability_overrides": self.overrides})
        csv_text = render_schedule_csv(parse_schedule_rows(self.rows))
        self.plan = store.create(csv_text, self.exam, preparation_start=self.prep, availability=context, certification_id=CERT)
        self.past = [r for r in study_rows(self.rows) if scoring.span(r)[1] <= self.t]
        self.initial_scores = {k: [v[0], v[1]] for k, v in stats.items()}

    # request plumbing
    def start(self, name):
        root = self.h.root.parent / f"{self.case['case_id']}-{name}"
        if root.exists():
            shutil.rmtree(root)
        shutil.copytree(self.pristine, root)
        self.h.use(root, self.t)
        self.before_files = self.h.files()
        self.start_digest = store_digest(self.before_files)
        self.requests = []

    def send(self, label, payload, path="/schedules/adjust"):
        status, body, ms = self.h.call(path, payload)
        error = body.get("error", {}) if status >= 400 else {}
        self.requests.append({"label": label, "mode": payload.get("mode"), "http_status": status, "code": error.get("code"),
                              "detail": error.get("message"), "schedule_id": error.get("schedule_id")})
        self.traces.append({"case_id": self.case["case_id"], "label": label, "http_status": status, "latency_ms": ms})
        return status, body

    def current(self):
        status, body, _ = self.h.call("/study-plans?" + urlencode({"schedule_csv_file": self.plan}))
        if "plans" not in body:
            raise RuntimeError(f"plan read failed: {status} {body}")
        plan = body["plans"][0]
        return plan["revision"], wire(plan["schedules"])

    def context(self, mode, **changes):
        base = {"mode": mode, "T": text(self.t), "preparation_start": text(self.prep), "exam_date": text(self.exam),
                "weekly_availability": self.weekly, "availability_overrides": self.overrides, "busy": [],
                "initial": {"exam_date": text(self.exam), "weekly_availability": self.weekly,
                            "availability_overrides": self.overrides},
                "sources": [], "scores": self.initial_scores,
                "min_session_minutes": self.thresholds["remaining_session_minutes"],
                "min_piece_minutes": self.thresholds["reassessment_piece_minutes"]}
        return base | changes

    def finish(self, name, scenario_input, extra=None):
        """Score the stored result after the requests, or the failed request with the store comparison."""
        last = self.requests[-1]
        if last["http_status"] >= 400:
            unchanged = self.h.files() == self.before_files
            outcome = {"status": last["http_status"], "store_unchanged": unchanged}
            status = "refused" if last["http_status"] == 422 else "error"
            result = scoring.score(self.rows, scenario_input, outcome)
        else:
            _, final = self.current()
            status, result = "replanned", scoring.score(self.rows, scenario_input, {"rows": final})
            result["context"] = self.context_metrics(scenario_input, final)
            extra = (extra or {}) | {"final_rows": final}
        return self.record(name, status, scenario_input, result, extra)

    def record(self, name, status, scenario_input=None, result=None, extra=None, reason=None):
        failed = self.requests[-1] if getattr(self, "requests", None) and status in ("refused", "error") else None
        return {"case_id": self.case["case_id"], "scenario": name, "status": status, "reason": reason,
                "start_store_sha256": getattr(self, "start_digest", None),
                "failure": {k: failed[k] for k in ("label", "http_status", "code", "detail", "schedule_id")} if failed else None,
                "requests": [{k: v for k, v in r.items() if k in ("label", "http_status", "code")} for r in self.requests]
                if getattr(self, "requests", None) else [],
                "input": scenario_input, "result": result, **(extra or {})}

    def excluded(self, name, reason):
        self.requests = []
        return self.record(name, "excluded", reason=reason)

    def context_metrics(self, scenario_input, rows):
        """Plan-wide quality metrics from the production-backed generator tooling; backend-dependent by design."""
        try:
            raw = copy.deepcopy(self.case["request"])
            raw["exam_date"] = scenario_input["exam_date"]
            raw["weekly_availability"] = scenario_input["weekly_availability"]
            raw["availability_overrides"] = scenario_input["availability_overrides"]
            try:
                req = self.pm.build_plan_request(raw, require_assessment=True, shared_availability=False)
            except TypeError:
                req = self.pm.build_plan_request(raw, require_assessment=True)
            stats = {k: tuple(v) for k, v in scenario_input["scores"].items()}
            value = self.pm.metrics(req, stats, rows, self.subject_of)
            return {k: v for k, v in value.items() if k != "pass"} | {"pass": value["pass"]}
        except Exception as error:  # a metric failure must not hide the correctness result
            return {"error": f"{type(error).__name__}: {error}"[:200]}

    def capacity(self, scenario_input, sources):
        """Minutes the sources need against the free time left for them: a necessary condition for any fit."""
        ids = {s["schedule_id"] for s in sources}
        busy = [scoring.span(r) for r in self.rows if scoring.is_external(r)]
        busy += [scoring.span(r) for r in self.rows if scoring.is_study(r) and r["schedule_id"] not in ids]
        free = scoring.free_time(scenario_input["weekly_availability"], scenario_input["availability_overrides"],
                                 self.t + timedelta(minutes=1), scoring.date(scenario_input["exam_date"]), busy)
        return {"needed_minutes": sum(s["remaining_minutes"] for s in sources),
                "free_minutes": sum(scoring.minutes(a, b) for a, b in free)}

    # scenarios
    def remaining_flow(self, name, scenario_input, sources, extra_fields=None, keep=None, metadata_only=None):
        extra_fields = extra_fields or {}
        revision, _ = self.current()
        base = {"schedule_csv_file": self.plan, "base_revision": revision}
        extra = {"sources": sources, "capacity": self.capacity(scenario_input, sources)}
        if not sources:
            if metadata_only is None:
                return self.excluded(name, "no rows to re-place")
            self.send("batch", {"mode": "batch", **base, **metadata_only})
            return self.finish(name, scenario_input, extra | {"metadata_only": True})
        highest = highest_suffix(self.rows)
        status, preview = self.send("preview", {"mode": "remaining_preview", **base, "sources": sources, "replan_from": text(self.t),
                                                "first_new_study_id": f"study-{highest + 1}", **extra_fields})
        if status >= 400:
            return self.finish(name, scenario_input, extra)
        shortened = preview["shortened_sessions"]
        placements = [{k: p[k] for k in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                      for p in preview["placements"]]
        batch = {"mode": "batch", **base, "remaining": {"replan_from": text(self.t), "sources": sources, "placements": placements},
                 **extra_fields, **(keep or {})}
        if shortened:
            batch["confirm_shortened_sessions"] = shortened
        self.send("batch", batch)
        return self.finish(name, scenario_input, extra | {"shortened_sessions": shortened, "placements": len(placements)})

    def s1(self):
        if len(self.past) < 4:
            return self.excluded("S1", "fewer than four past study rows")
        params = self.params["missed_sessions"]
        progress = {r["schedule_id"]: ("done", 100) for r in self.past}
        missed = params["last_past_rows_missed"]
        for r in self.past[-missed:]:
            progress[r["schedule_id"]] = ("missed", 0)
        partly = self.past[-(missed + 1)]
        progress[partly["schedule_id"]] = ("partly", round(params["fourth_last_past_row_completion_fraction"] * 100))
        self.start("S1")
        sources = plan_sources(self.rows, progress)
        return self.remaining_flow("S1", self.context("S1", sources=sources), sources)

    def s2(self):
        reduced = reduced_availability(self.weekly, self.overrides, self.rows, self.t)
        if reduced is None:
            return self.excluded("S2", "no future study row")
        day, weekly, overrides = reduced
        try:
            valid = parse_availability_context({"weekly_availability": weekly, "availability_overrides": overrides})
            valid = valid is not None and valid.has_windows()
        except ValueError:
            valid = False
        if not valid:
            return self.excluded("S2", f"removing {day} leaves invalid or empty availability")
        self.start("S2")
        sources = unfit_future_sources(self.rows, self.t, self.exam, weekly, overrides)
        data = self.context("S2", weekly_availability=weekly, availability_overrides=overrides, sources=sources)
        fields = {"weekly_availability": weekly, "availability_overrides": overrides}
        return self.remaining_flow("S2", data, sources, fields, metadata_only=fields) | {"removed_weekday": day}

    def s5a(self, progress=None):
        new_exam = self.exam + timedelta(days=self.params["earlier_exam_days"])
        if new_exam <= self.t:
            return self.excluded("S5a", "the earlier exam is at or before the clock")
        progress = progress if progress is not None else {r["schedule_id"]: ("done", 100) for r in self.past}
        sources, keep = exam_sources(self.rows, progress, new_exam)
        self.start("S5a")
        data = self.context("S5a", exam_date=text(new_exam), sources=sources)
        fields = {"exam_date": text(new_exam)}
        result = self.remaining_flow("S5a", data, sources, fields, {"keep_after_exam_ids": keep},
                                     metadata_only=fields | {"keep_after_exam_ids": keep})
        return result | {"keep_after_exam_ids": keep}

    def s5b(self):
        new_exam = self.exam + timedelta(days=self.params["later_exam_days"])
        self.start("S5b")
        revision, _ = self.current()
        self.send("batch", {"mode": "batch", "schedule_csv_file": self.plan, "base_revision": revision, "exam_date": text(new_exam)})
        return self.finish("S5b", self.context("S5b", exam_date=text(new_exam)))

    def reassessment(self, name):
        questions = get_reassessment_questions(CERT)["questions"]
        percents = {k: v[0] / v[1] * 100 for k, v in self.initial_scores.items()}
        topics = {q["topic"] for q in questions}
        lowered = []
        if name == "S3":
            targets = {topic: percents.get(topic, 100.0) for topic in topics}
            lowered = sorted(percents, key=lambda k: (-percents[k], k))[:self.params["poor_reassessment_topic_count"]]
            targets.update({k: 0.0 for k in lowered})
        else:
            targets = {topic: 100.0 for topic in topics}
        assessment, achieved = reassessment_answers(self.initial_scores, targets, questions)
        self.start(name)
        revision, current = self.current()
        reports = {r["schedule_id"]: {"status": "done", "actual_minutes": duration(r)} for r in self.past}
        payload = {"mode": "reassessment", "commit": False, "schedule_csv_file": self.plan, "schedules": current,
                   "weekly_availability": self.weekly, "availability_overrides": self.overrides,
                   "preparation_start": text(self.prep), "exam_date": text(self.exam), "replan_from": text(self.t),
                   "keep_schedule_ids": [], "first_new_study_id": f"study-{highest_suffix(self.rows) + 1}",
                   "assessment_results": assessment, "study_reports": reports}
        revisable = [r["schedule_id"] for r in study_rows(self.rows) if scoring.span(r)[0] >= self.t]
        threshold = self.high_threshold
        data = self.context(name, scores=achieved, lowered_topics=lowered, revisable_ids=revisable,
                            high_score_threshold=threshold)
        extra = {"achieved_scores": {k: round(v[0] / v[1] * 100, 1) for k, v in achieved.items()}, "lowered_topics": lowered}
        status, preview = self.send("preview", payload)
        if status >= 400:
            return self.finish(name, data, extra)
        self.send("commit", payload | {"commit": True, "previewed_schedules": preview["schedules"],
                                       "preview_token": preview["preview_token"]})
        return self.finish(name, data, extra | {"preview_tool_calls": len(preview.get("tool_calls", []))})


def make_run(harness, plan_metrics, subject_of, case):
    """Generate one case's initial plan and wrap it for scenario runs; generation errors propagate."""
    from license_planner.catalog import get_certification
    params = json.loads((INPUTS / "scenario_parameters.json").read_text())
    thresholds = json.loads((INPUTS / "thresholds.json").read_text())
    high_threshold = min(get_certification(CERT).passing_score + 10, 100)
    req, stats, rows = plan_metrics.generate(case)
    return CaseRun(harness, plan_metrics, subject_of, case, req, stats, rows, params, thresholds, high_threshold)


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True).stdout.strip()


def numbers(records, path):
    values = []
    for record in records:
        node = record["result"]["quality"] if record["result"] and record["result"]["quality"] else None
        for key in path:
            node = node.get(key) if isinstance(node, dict) else None
        if isinstance(node, (int, float)) and not isinstance(node, bool):
            values.append(node)
    return values


def spread(values):
    return {"n": len(values), "median": round(statistics.median(values), 3), "min": round(min(values), 3),
            "max": round(max(values), 3)} if values else {"n": 0}


QUALITY_FIELDS = (("Q1", "M1a"), ("Q1", "M1b"), ("Q2", "sessions"), ("Q2", "under_30_share"), ("Q2", "median_minutes"),
                  ("Q3", "future_minutes"), ("Q3", "utilization"), ("Q3", "minutes_after_scenario_exam"),
                  ("Q4", "unchanged_share"), ("Q4", "added"), ("Q4", "removed"), ("Q5", "M5a"))
CONTEXT_FIELDS = ("M1a", "M1b", "M2", "M3_15", "M3_30", "M4", "M5a", "M5b", "M6", "M7", "M8")


def summarize(records, total_cases):
    summary = {}
    for name in SCENARIOS:
        group = [r for r in records if r["scenario"] == name]
        if not group:
            continue
        done = [r for r in group if r["status"] == "replanned"]
        refused = [r for r in group if r["status"] == "refused"]
        errors = [r for r in group if r["status"] == "error"]
        checks = {}
        for check in scoring.CHECKS:
            hit = [r for r in done + refused + errors if r["result"]["checks"][check]["count"]]
            checks[check] = {"cases_with_violation": len(hit), "scored": len(done) if check != "C5" else len(refused),
                             "violations": sum(r["result"]["checks"][check]["count"] for r in hit),
                             "case_ids": [r["case_id"] for r in hit]}
        context = {}
        for field in CONTEXT_FIELDS:
            context[field] = spread([r["result"]["context"][field] for r in done
                                     if isinstance(r["result"].get("context", {}).get(field), (int, float))])
        summary[name] = {
            "attempted": total_cases, "excluded": dict(Counter(r["reason"] for r in group if r["status"] == "excluded")),
            "excluded_total": sum(r["status"] == "excluded" for r in group), "replanned": len(done),
            "refused": dict(Counter(f"{r['failure']['code']}: {re.sub(r'study-[0-9]+|[0-9]+', 'N', r['failure']['detail'] or '')}"
                                    for r in refused)),
            "refused_by_code": dict(Counter(r["failure"]["code"] for r in refused)),
            "refused_needing_more_than_free_time": sum(r["capacity"]["needed_minutes"] > r["capacity"]["free_minutes"]
                                                       for r in refused if "capacity" in r),
            "other_errors": [{"case_id": r["case_id"], **r["failure"]} for r in errors],
            "shortened_confirmed": sum(bool(r.get("shortened_sessions")) for r in done),
            "metadata_only": sum(bool(r.get("metadata_only")) for r in done),
            "checks": checks,
            "quality": {f"{side}.{'.'.join(path)}": spread(numbers(done, (side, *path)))
                        for path in QUALITY_FIELDS for side in ("before", "after")},
            "context_metrics_after": context}
    return summary


def parse_cases(argument, cases):
    if not argument:
        return cases
    wanted = argument.split(",")
    return [c for c in cases if c["case_id"] in wanted]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--label", required=True)
    parser.add_argument("--cases", help="comma-separated case IDs; default all")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--live-reassessment", action="store_true",
                        help="run only S3/S4 with the configured reassessment model (at most five cases)")
    parser.add_argument("--expect-hashes", type=Path, help="JSON of expected input hashes recorded at the freeze")
    args = parser.parse_args(argv)
    started = time.perf_counter()
    hashes = {name: sha256(path) for name, path in HASHED}
    expected = json.loads(args.expect_hashes.read_text()) if args.expect_hashes else None
    mismatch = sorted(k for k in (expected or {}) if expected[k] != hashes.get(k))
    cases = parse_cases(args.cases, json.loads((INPUTS / "cases.json").read_text())["cases"])
    if args.live_reassessment and len(cases) > 5:
        parser.error("--live-reassessment allows at most five cases")
    plan_metrics = load_plan_metrics()
    subject_of = plan_metrics.setup(str(ROOT))
    harness = Harness(live=args.live_reassessment)
    scenarios = REASSESSMENT if args.live_reassessment else SCENARIOS
    records, traces, generation = [], [], []
    try:
        for case in cases:
            try:
                run = make_run(harness, plan_metrics, subject_of, case)
            except Exception as error:
                reason = f"plan generation failed: {type(error).__name__}: {str(error)[:120]}"
                generation.append({"case_id": case["case_id"], "status": "not generated", "reason": reason})
                records += [{"case_id": case["case_id"], "scenario": s, "status": "excluded", "reason": "no initial plan",
                             "failure": None, "requests": [], "input": None, "result": None} for s in scenarios]
                continue
            generation.append({"case_id": case["case_id"], "status": "generated", "study_rows": len(study_rows(run.rows)),
                               "clock": text(run.t) if run.t else None})
            if run.t is None:
                records += [run.excluded(s, "no study row after the midpoint") for s in scenarios]
                continue
            drivers = {"S1": run.s1, "S2": run.s2, "S3": lambda: run.reassessment("S3"), "S4": lambda: run.reassessment("S4"),
                       "S5a": run.s5a, "S5b": run.s5b}
            for name in scenarios:
                records.append(drivers[name]())
            traces += run.traces
    finally:
        harness.close()
    if PROVIDER_ATTEMPTS and not args.live_reassessment:
        raise SystemExit(f"provider access attempted: {PROVIDER_ATTEMPTS}")
    out = args.output / args.label
    out.mkdir(parents=True, exist_ok=True)
    summary = {"cases_requested": len(cases), "generation": dict(Counter(g["status"] for g in generation)),
               "scenarios": summarize(records, len(cases))}
    if args.live_reassessment:
        summary["live"] = {"calls": len(LIVE_USAGE), "usage": LIVE_USAGE,
                           "model": next((u["model"] for u in LIVE_USAGE if u.get("model")), None)}
    (out / "runs.jsonl").write_text("".join(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n" for r in records), encoding="utf-8")
    (out / "generation.json").write_text(json.dumps(generation, ensure_ascii=False, indent=1), encoding="utf-8")
    (out / "summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1, sort_keys=True), encoding="utf-8")
    (out / "traces.jsonl").write_text("".join(json.dumps(t) + "\n" for t in traces), encoding="utf-8")
    manifest = {"label": args.label, "hashes": hashes, "expected_hashes_given": expected is not None,
                "frozen_baseline": expected is not None and not mismatch, "hash_mismatches": mismatch,
                "revision": git("rev-parse", "HEAD"), "dirty": bool(git("status", "--porcelain")),
                "command": "python -m scenarios.run_replanning_scenarios " + " ".join(argv if argv is not None else sys.argv[1:]),
                "provider_attempts": len(PROVIDER_ATTEMPTS), "wall_seconds": round(time.perf_counter() - started, 1),
                "request_latency_ms_total": sum(t["latency_ms"] for t in traces)}
    (out / "manifest.json").write_text(json.dumps(manifest, indent=1, sort_keys=True), encoding="utf-8")
    print(out.resolve())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
