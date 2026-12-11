"""Exercise the deployed swpp-a API with real models and disposable device-owned plans.

No agents, clock or HTTP responses are patched. POSTs are never automatically retried.
Run on swpp-a with --cleanup-plan-root to remove only this run's fresh owner data.
Reports contain counts, timing and allocation facts, never credentials or preview tokens.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timedelta
import hashlib
import json
from pathlib import Path
import secrets
import shutil
import time
from urllib.error import HTTPError
from urllib.parse import quote, urlparse
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

CERTIFICATIONS = ["computer_specialist_level_2", "real_estate_agent_first_exam",
                  "housing_manager_assistant_first_exam"]
WIRE = "%Y/%m/%d/%H/%M"


def stamp(value):
    return value.strftime(WIRE)


def moment(value):
    return datetime.strptime(value, WIRE)


def duration(row):
    return int((moment(row["end_date"]) - moment(row["start_date"])).total_seconds() // 60)


def study(row):
    return row["schedule_id"].startswith("study-")


def totals(rows):
    result = Counter()
    for row in rows:
        if study(row):
            result[row["topic"]] += duration(row)
    return dict(result)


def require(condition, label):
    if not condition:
        raise AssertionError(label)


def selection(document, correct):
    questions = {q["id"]: q for q in document["questions"]}
    groups = document.get("attempt", {}).get("groups", [])
    if groups:
        selected = []
        for group in groups:
            anchor = questions[group["anchor_id"]]
            selected.extend([anchor, questions[group["harder_id"] if correct(anchor) else group["easier_id"]]])
    else:
        selected = list(questions.values())
    return [{"problem_id": q["id"], "question": q["prompt"], "choices": q["choices"] | {"UNKNOWN": "모르겠음"},
             "correct_answer": q["correct_answer"], "possible_score": q["possible_score"],
             "user_answer": q["correct_answer"] if correct(q) else "UNKNOWN", "is_correct": bool(correct(q))}
            for q in selected]


def validate_rows(rows, preparation, exam):
    require(len({r["schedule_id"] for r in rows}) == len(rows), "unique schedule IDs")
    for row in rows:
        require(duration(row) > 0, "positive duration")
        if not study(row):
            continue
        start, end = moment(row["start_date"]), moment(row["end_date"])
        require(preparation <= start < end <= exam, "preparation/exam bounds")
        require(start.date() == end.date() and start.hour >= 18 and end.hour <= 20 and
                (end.hour != 20 or end.minute == 0), "preferred windows")
        require(all(other is row or not (start < moment(other["end_date"]) and moment(other["start_date"]) < end)
                    for other in rows), "no overlapping schedules")


def validate_explanation(response, before=None):
    evidence = response.get("allocation_explanation") or {}
    require(evidence.get("version") == 1 and evidence.get("reason_source") == "verified_rules", "versioned allocation evidence")
    actual = totals(response["schedules"])
    require(evidence.get("after_total_minutes") == sum(actual.values()), "explanation after total")
    old = totals(before) if before is not None else None
    require(evidence.get("before_total_minutes") == (sum(old.values()) if old is not None else None), "explanation before total")
    by_topic = {row["topic"]: row for row in evidence["topics"]}
    require(set(by_topic) >= set(actual) | set(old or {}), "all topics explained")
    for topic, row in by_topic.items():
        require(row["after_minutes"] == actual.get(topic, 0), "topic after minutes")
        require(row["before_minutes"] == (old.get(topic, 0) if old is not None else None), "topic before minutes")
        require(row["delta_minutes"] == (actual.get(topic, 0) - old.get(topic, 0) if old is not None else None), "topic delta")
        require(bool(row["reasons"]) and all(isinstance(reason, str) and reason.strip() for reason in row["reasons"]), "nonempty topic reasons")


def coverage(rows):
    return {moment(row["start_date"]) + timedelta(minutes=minute) for row in rows for minute in range(duration(row))}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="https://team2.swpp-2026-a.snu.ac.kr/api/v1")
    parser.add_argument("--certification", action="append", choices=CERTIFICATIONS)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--cleanup-plan-root", type=Path)
    options = parser.parse_args()
    target = urlparse(options.base_url)
    require(target.scheme == "https" and target.hostname == "team2.swpp-2026-a.snu.ac.kr", "this paid-model runner targets swpp-a only")
    token = secrets.token_hex(32)
    owner = None
    if options.cleanup_plan_root:
        parent = options.cleanup_plan_root.resolve()
        owner = parent / hashlib.sha256(token.encode()).hexdigest()
        require(parent.is_dir() and not owner.exists() and not owner.is_symlink(), "fresh test-only owner directory")
    report = {"api": options.base_url, "model_mocked": False, "clock_mocked": False,
              "configured_model": "openai/gpt-6-luna", "cases": [], "result": "RUNNING"}
    options.output.parent.mkdir(parents=True, exist_ok=True)

    def save():
        options.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    def call(path, payload=None):
        request = Request(options.base_url.rstrip("/") + path, headers={"Content-Type": "application/json", "Authorization": "Bearer " + token},
                          data=None if payload is None else json.dumps(payload).encode())
        started = time.monotonic()
        try:
            response = urlopen(request, timeout=330)
        except HTTPError as error:
            response = error
        with response:
            body = json.load(response)
            if response.status != 200:
                error = body.get("error", {})
                raise RuntimeError(f"{path}: HTTP {response.status} {error.get('code')}: {error.get('message')}")
        return body, round(time.monotonic() - started, 2)

    def read(identifier):
        data, _ = call("/study-plans?schedule_csv_file=" + quote(identifier, safe=""))
        require(len(data["plans"]) == 1, "owner readback")
        return data["plans"][0]

    def next_id(rows):
        return "study-" + str(max(int(row["schedule_id"].split("-")[1]) for row in rows if study(row)) + 1)

    save()
    try:
        health, _ = call("/health")
        require(health == {"status": "ok"}, "service health")
        today = datetime.now(ZoneInfo("Asia/Seoul")).replace(tzinfo=None, hour=0, minute=0, second=0, microsecond=0)
        preparation, exam, cutoff = today - timedelta(days=3), today + timedelta(days=11), today + timedelta(days=1)
        weekly = {day: [{"start": "18:00", "duration_minutes": 120}] for day in
                  ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")}
        for cert in options.certification or CERTIFICATIONS:
            result = {"certification": cert, "stages": {}}
            report["cases"].append(result)
            print("START real-model generation: " + cert, flush=True)
            bank, _ = call(f"/certifications/{cert}/questions?attempt=1")
            correctness = {q["id"]: index % 2 == 0 for index, q in enumerate(bank["questions"])}
            creation = {"certification_id": cert, "preparation_start": stamp(preparation), "exam_date": stamp(exam),
                        "self_assessment": "beginner", "study_days_per_week": 7, "weekly_availability": weekly,
                        "availability_overrides": {}, "busy_schedules": [{"schedule_id": "1", "topic": "테스트 외부 일정",
                        "start_date": stamp((today + timedelta(days=2)).replace(hour=18, minute=30)),
                        "end_date": stamp((today + timedelta(days=2)).replace(hour=19))}],
                        "assessment_results": {"certification_id": cert, "results": selection(bank, lambda q: correctness[q["id"]])}}
            generated, seconds = call("/study-plans", creation)
            rows, identifier = generated["schedules"], generated["schedule_csv_file"]
            validate_rows(rows, preparation, exam)
            validate_explanation(generated)
            require(bool(generated["tool_calls"]), "real planner trace")
            base = read(identifier)
            require(base["schedules"] == rows and base["revision"] == generated["revision"], "generated plan persisted")
            result["stages"]["generation"] = {"seconds": seconds, "study_rows": sum(map(study, rows)), "topic_minutes": totals(rows), "explanation_valid": True}
            save()
            print("PASS generation; START real-model reassessment: " + cert, flush=True)
            quiz, _ = call(f"/certifications/{cert}/reassessment-questions?attempt=1")
            topics = sorted({q["topic"] for q in quiz["questions"]})
            weak = set(topics[::2])
            require(weak and weak != set(topics), "mixed diagnostic strengths")
            assessment = {"certification_id": cert, "results": selection(quiz, lambda q: q["topic"] not in weak)}
            if quiz.get("attempt", {}).get("attempt_token"):
                assessment["attempt_token"] = quiz["attempt"]["attempt_token"]
            # New plans correctly omit elapsed windows. Use a later replan boundary
            # to exercise protected records without freezing the service clock.
            ordered = sorted((moment(r["start_date"]) for r in rows if study(r)))
            cutoff = ordered[len(ordered) // 2].replace(hour=0, minute=0)
            result["replan_from"] = stamp(cutoff)
            past = [r for r in rows if study(r) and moment(r["start_date"]) < cutoff]
            future = [r for r in rows if study(r) and moment(r["start_date"]) >= cutoff]
            require(len(past) >= 2 and len(future) >= 2, "past records and future work available")
            keep = [future[0]["schedule_id"]]
            reports = {past[0]["schedule_id"]: {"status": "missed", "actual_minutes": 0},
                       past[1]["schedule_id"]: {"status": "partly", "actual_minutes": max(1, duration(past[1]) // 2)},
                       future[0]["schedule_id"]: {"status": "done", "actual_minutes": duration(future[0])}}
            request = {"mode": "reassessment", "commit": False, "schedule_csv_file": identifier, "schedules": rows,
                       "weekly_availability": weekly, "availability_overrides": {}, "preparation_start": stamp(preparation),
                       "exam_date": stamp(exam), "replan_from": stamp(cutoff), "keep_schedule_ids": keep,
                       "first_new_study_id": next_id(rows), "study_reports": reports, "assessment_results": assessment}
            preview, seconds = call("/schedules/adjust", request)
            require(preview["action"] == "reassessment_preview" and bool(preview.get("preview_token")), "signed model preview")
            require(bool(preview["tool_calls"]), "real reassessment proposal trace")
            untouched = read(identifier)
            require(untouched["revision"] == base["revision"] and untouched["schedules"] == rows, "preview must not write")
            protected = [r for r in rows if not study(r) or moment(r["start_date"]) < cutoff or r["schedule_id"] in keep]
            require(all(row in preview["schedules"] for row in protected), "past, external and completed rows preserved")
            validate_rows(preview["schedules"], preparation, exam)
            validate_explanation(preview, rows)
            protected_ids = {r["schedule_id"] for r in protected}
            original_future = [r for r in rows if study(r) and r["schedule_id"] not in protected_ids]
            revised_future = [r for r in preview["schedules"] if study(r) and r["schedule_id"] not in protected_ids]
            require(coverage(original_future) == coverage(revised_future), "mixed-score reassessment preserves future time coverage")
            require(weak <= set(totals(revised_future)), "weak topics covered")
            result["stages"]["reassessment_preview"] = {"seconds": seconds, "read_only": True, "protected_rows": len(protected),
                "weak_topics": sorted(weak), "future_coverage_preserved": True, "before_topic_minutes": totals(rows),
                "after_topic_minutes": totals(preview["schedules"]), "explanation_valid": True}
            save()
            applied, seconds = call("/schedules/adjust", request | {"commit": True, "previewed_schedules": preview["schedules"], "preview_token": preview["preview_token"]})
            stored = read(identifier)
            require(applied["schedules"] == preview["schedules"] == stored["schedules"] and applied["revision"] == stored["revision"], "commit exactly matches approved preview")
            require(applied["tool_calls"] == [], "commit must not call model again")
            validate_explanation(applied, rows)
            result["stages"]["reassessment_commit"] = {"seconds": seconds, "matches_preview_and_readback": True}
            print("PASS model reassessment; START remaining-work replacement: " + cert, flush=True)
            source = next(r for r in stored["schedules"] if study(r) and moment(r["start_date"]) >= cutoff and r["schedule_id"] not in keep)
            sources = [{"schedule_id": source["schedule_id"], "remaining_minutes": max(1, duration(source) // 2)}]
            proposal, seconds = call("/schedules/adjust", {"mode": "remaining_preview", "schedule_csv_file": identifier,
                "base_revision": stored["revision"], "sources": sources, "replan_from": stamp(cutoff),
                "first_new_study_id": next_id(stored["schedules"]), "busy_intervals": []})
            require(read(identifier)["revision"] == stored["revision"], "remaining preview must not write")
            validate_explanation(proposal, stored["schedules"])
            placements = [{key: row[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")} for row in proposal["placements"]]
            final, _ = call("/schedules/adjust", {"mode": "batch", "schedule_csv_file": identifier, "base_revision": stored["revision"],
                "remaining": {"sources": sources, "replan_from": stamp(cutoff), "placements": placements}, "busy_intervals": []})
            require(final["schedules"] == proposal["schedules"] == read(identifier)["schedules"], "remaining commit matches preview")
            require(all(row in final["schedules"] for row in protected), "remaining edit preserves records")
            validate_explanation(final, stored["schedules"])
            result["stages"]["remaining_work"] = {"preview_seconds": seconds, "remaining_minutes": sources[0]["remaining_minutes"],
                "placements": len(placements), "preview_read_only": True, "commit_matches_preview": True}
            result["result"] = "PASS"
            save()
            print("PASS all stages: " + cert, flush=True)
        report["result"] = "PASS"
    except Exception as error:
        report["result"] = "FAIL"
        report["error"] = str(error)
        print("FAIL: " + str(error), flush=True)
    finally:
        if owner is not None:
            require(not owner.is_symlink() and owner.resolve().parent == options.cleanup_plan_root.resolve(), "cleanup confined to fresh owner")
            if owner.exists():
                shutil.rmtree(owner)
            report["test_owner_data_removed"] = True
        save()
    print(json.dumps(report, ensure_ascii=False), flush=True)
    return 0 if report["result"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
