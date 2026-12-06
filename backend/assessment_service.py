"""Question bank access, submitted-result validation and per-question reviewed matching."""
from __future__ import annotations

import json
import hashlib
import os
import threading
from collections import OrderedDict
from dataclasses import dataclass
from pathlib import Path
from types import MappingProxyType
from typing import Any, Mapping

import certification_selector.catalog as selector_catalog
from assessment_questionnaire.validation import (
    UNKNOWN_CHOICE, QuestionContentError, check_question_content, check_reviewed_record, check_total, is_nonempty_text,
    is_positive_id, parse_json_bytes, retained_records, select_questions, separately_checked_ids,
)
from license_planner.catalog import CERTIFICATIONS
from license_planner.models import AssessmentItem, ProblemResult


QUESTIONNAIRE_DIR = Path(__file__).resolve().parent / "assessment_questionnaire"
QUESTION_BANKS_PATH = QUESTIONNAIRE_DIR / "question_banks.json"
ADAPTIVE_CONFIG_PATH = QUESTIONNAIRE_DIR / "adaptive_professional_exams.json"
PUBLIC_QUESTION_FIELDS = ("id", "prompt", "choices", "correct_answer", "possible_score")
# Latest validated snapshot per configured certification and source location; older
# locations are evicted so temporary or edited sources cannot grow the cache.
SNAPSHOT_CACHE_LIMIT = 8
# Rebuilds retried when a source changes while it is being read and validated.
SNAPSHOT_BUILD_ATTEMPTS = 3


class AssessmentConfigurationError(Exception):
    """Configured certification, bank or selection sources are missing, invalid or disagree.

    The message is an internal diagnostic naming the certification and failed source
    or field; HTTP responses use a fixed public message instead.
    """

    def __init__(self, certification_id: str, detail: str):
        super().__init__(f"assessment configuration for {certification_id!r}: {detail}")


@dataclass(frozen=True)
class _ReviewedQuestion:
    """Immutable copy of one validated reviewed record."""
    id: int
    prompt: str
    choices: tuple[tuple[str, str], ...]
    correct_answer: str
    possible_score: Any
    topic: str
    source: str | None = None

    def public(self) -> dict[str, Any]:
        fields = {"id": self.id, "prompt": self.prompt, "choices": dict(self.choices),
                  "correct_answer": self.correct_answer, "possible_score": self.possible_score}
        if self.source is not None:
            fields["source"] = self.source
        return fields

    def matches(self, item: AssessmentItem) -> bool:
        """Whether a submitted result carries exactly this record's content, allowing UNKNOWN."""
        normal = {key: text for key, text in item.choices.items() if key != UNKNOWN_CHOICE}
        return (item.question == self.prompt and normal == dict(self.choices)
                and item.correct_answer == self.correct_answer
                and item.possible_score == float(self.possible_score))


@dataclass(frozen=True)
class _BankSnapshot:
    certification_name: str
    selected: tuple[_ReviewedQuestion, ...]
    reviewed: Mapping[int, _ReviewedQuestion]
    document_json: str


_SNAPSHOTS: OrderedDict[tuple, tuple[tuple, Path, Path, _BankSnapshot]] = OrderedDict()
_SNAPSHOT_LOCK = threading.Lock()


def _revision(path: Path) -> tuple[int, int, int, int, int]:
    status = os.stat(path)
    return (status.st_dev, status.st_ino, status.st_size, status.st_mtime_ns, status.st_ctime_ns)


def _read_json_source(path: Path, label: str, certification_id: str) -> Any:
    try:
        data = path.read_bytes()
    except OSError as error:
        raise AssessmentConfigurationError(certification_id, f"{label} could not be read: {error}") from error
    try:
        return parse_json_bytes(data, label)
    except QuestionContentError as error:
        raise AssessmentConfigurationError(certification_id, str(error)) from error


def _enabled_ids(path: Path, certification_id: str) -> set[str]:
    try:
        return {item.id for item in selector_catalog.load_certifications(path)}
    except ValueError as error:
        raise AssessmentConfigurationError(certification_id, f"certification selector catalog: {error}") from error


def _bank_path(bank_map: Any, certification_id: str) -> tuple[Path, Path]:
    """Return the mapped bank's configured path and its contained resolved path."""
    if not isinstance(bank_map, dict):
        raise AssessmentConfigurationError(certification_id, "question bank map must be a JSON object")
    relative_path = bank_map.get(certification_id)
    if not is_nonempty_text(relative_path):
        raise AssessmentConfigurationError(certification_id, "question bank map has no entry")
    candidate = QUESTIONNAIRE_DIR / relative_path
    resolved = candidate.resolve()
    if not resolved.is_relative_to(QUESTIONNAIRE_DIR.resolve()):
        raise AssessmentConfigurationError(certification_id, "question bank path leaves assessment_questionnaire")
    return candidate, resolved


def _validated_snapshot(document: Any, certification_id: str, topics: tuple[str, ...]) -> _BankSnapshot:
    """Validate a parsed bank against its certification and permitted planning topics."""
    if not isinstance(document, dict) or document.get("certification_id") != certification_id:
        raise AssessmentConfigurationError(certification_id, "question bank is mapped to the wrong certification")
    name = document.get("certification_name", certification_id)
    if not is_nonempty_text(name):
        raise AssessmentConfigurationError(certification_id, "question bank certification_name must be text")
    try:
        by_id = retained_records(document)
        separate = separately_checked_ids(document)
        reviewed = {question_id: record for question_id, record in by_id.items()
                    if record["review_status"] == "reviewed" and question_id not in separate}
        for record in reviewed.values():
            if record["topic"] not in topics:
                raise QuestionContentError(f"reviewed question {record['id']} has an unsupported topic")
        selected = select_questions(document, by_id)
    except QuestionContentError as error:
        raise AssessmentConfigurationError(certification_id, f"question bank: {error}") from error
    frozen = {question_id: _ReviewedQuestion(question_id, record["prompt"], tuple(record["choices"].items()),
                                             record["correct_answer"], record["possible_score"], record["topic"],
                                             _external_source(record))
              for question_id, record in reviewed.items()}
    return _BankSnapshot(name, tuple(frozen[record["id"]] for record in selected), MappingProxyType(frozen),
                         json.dumps(document, ensure_ascii=False))


def _external_source(question: dict[str, Any]) -> str | None:
    """Attribution an external record must carry when served, e.g. its KOGL Type 1 credit."""
    provenance = question["provenance"]
    if provenance["kind"] == "external":
        return f"{provenance['reference']} ({provenance['reuse_basis']})"
    return None


def _build_snapshot(certification_id: str, selector_path: Path, topics: tuple[str, ...] | None,
                    ) -> tuple[tuple, Path, Path, _BankSnapshot]:
    """Read and validate all sources, returning the snapshot with its source revisions."""
    try:
        before = (_revision(selector_path), _revision(QUESTION_BANKS_PATH))
    except OSError as error:
        raise AssessmentConfigurationError(certification_id, f"configuration file is unavailable: {error}") from error
    if certification_id not in _enabled_ids(selector_path, certification_id):
        raise KeyError(f"Unsupported certification_id: {certification_id}")
    if topics is None:
        raise AssessmentConfigurationError(certification_id, "enabled certification has no planning catalog entry")
    bank_map = _read_json_source(QUESTION_BANKS_PATH, "question bank map", certification_id)
    candidate, resolved = _bank_path(bank_map, certification_id)
    try:
        bank_revision = _revision(candidate)
    except OSError as error:
        raise AssessmentConfigurationError(certification_id, f"question bank is unavailable: {error}") from error
    snapshot = _validated_snapshot(_read_json_source(candidate, "question bank", certification_id),
                                   certification_id, topics)
    return (*before, bank_revision, topics), candidate, resolved, snapshot


def _current_revision(selector_path: Path, candidate: Path, topics: tuple[str, ...] | None) -> tuple | None:
    try:
        return (_revision(selector_path), _revision(QUESTION_BANKS_PATH), _revision(candidate), topics)
    except OSError:
        return None


def _snapshot(certification_id: str) -> _BankSnapshot:
    """Return the validated snapshot for an enabled certification, rebuilding it on any source change.

    Raises ``KeyError`` for a certification that is not enabled and
    ``AssessmentConfigurationError`` for invalid or inconsistent sources; a failed
    rebuild discards the earlier snapshot rather than serving it.
    """
    selector_path = Path(selector_catalog.CATALOG_PATH)
    certification = CERTIFICATIONS.get(certification_id)
    topics = certification.topics if certification is not None else None
    key = (certification_id, str(QUESTIONNAIRE_DIR), str(QUESTION_BANKS_PATH), str(selector_path))
    with _SNAPSHOT_LOCK:
        cached = _SNAPSHOTS.pop(key, None)
        if cached is not None:
            revision, candidate, resolved, snapshot = cached
            if (_current_revision(selector_path, candidate, topics) == revision
                    and candidate.resolve() == resolved):
                _SNAPSHOTS[key] = cached
                return snapshot
        for _ in range(SNAPSHOT_BUILD_ATTEMPTS):
            revision, candidate, resolved, snapshot = _build_snapshot(certification_id, selector_path, topics)
            if _current_revision(selector_path, candidate, topics) == revision:
                _SNAPSHOTS[key] = (revision, candidate, resolved, snapshot)
                while len(_SNAPSHOTS) > SNAPSHOT_CACHE_LIMIT:
                    _SNAPSHOTS.popitem(last=False)
                return snapshot
        raise AssessmentConfigurationError(certification_id, "sources kept changing while being validated")


def get_public_certifications() -> dict[str, Any]:
    """Return the enabled certification choices without assessment answers."""
    selector_path = Path(selector_catalog.CATALOG_PATH)
    try:
        certifications = selector_catalog.load_certifications(selector_path)
    except ValueError as error:
        raise AssessmentConfigurationError("catalog", f"certification selector catalog: {error}") from error
    return {"certifications": [
        {"id": item.id, "name": item.name, "exam_authority": item.exam_authority,
         "schedule_url": item.schedule_url}
        for item in certifications
    ]}


def _load_question_bank(certification_id: str) -> dict[str, Any]:
    """Return a fresh copy of an enabled certification's validated bank document."""
    return json.loads(_snapshot(certification_id).document_json)


def _onboarding_selection(certification_id: str) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    """Return a fresh bank document and its configured onboarding records, in order."""
    snapshot = _snapshot(certification_id)
    document = json.loads(snapshot.document_json)
    by_id = {question["id"]: question for question in document["questions"]}
    return document, [by_id[question.id] for question in snapshot.selected]


def _adaptive_selection(certification_id: str, snapshot: _BankSnapshot, mode: str):
    """Validate the optional overlay without changing the fixed-bank snapshot."""
    try:
        config = json.loads(ADAPTIVE_CONFIG_PATH.read_text(encoding="utf-8"))["exams"][certification_id]["modes"]
        document = json.loads(snapshot.document_json)
        selected = config[mode]
        fixed = document[mode + "_question_ids"]
        if selected["fixed_ids"] != fixed:
            raise ValueError("fixed selection changed")
        opposite = "reassessment" if mode == "onboarding" else "onboarding"
        replacements = {int(key): value for key, value in selected["replacements"].items()}
        ids = [replacements.get(key, key) for key in fixed]
        other = config[opposite]
        other_replacements = {int(key): value for key, value in other["replacements"].items()}
        other_ids = [other_replacements.get(key, key) for key in document[opposite + "_question_ids"]]
        if (len(ids) != 18 or len(set(ids)) != 18 or set(ids) & (set(other_ids) | set(document[opposite + "_question_ids"]))
                or set(fixed) & set(other_ids)
                or not set(replacements).issubset(fixed)):
            raise ValueError("invalid adaptive selection")
        records = {record["id"]: record for record in document["questions"]}
        rates = {item["question_id"]: item for item in selected["items"]}
        if len(selected["items"]) != 18 or len(rates) != 18 or set(rates) != set(ids):
            raise ValueError("invalid adaptive rates")
        subjects = {}
        assembled = []
        for key in ids:
            record = dict(records[key])
            rate = rates[key]
            if key in replacements.values():
                review = selected["reviews"][str(key)]
                if record["review_status"] != "draft" or review["mode"] != mode:
                    raise ValueError("invalid adaptive review")
                record.update(syllabus_section=review["syllabus_section"], explanation=review["explanation"])
            elif record["review_status"] != "reviewed":
                raise ValueError("unreviewed adaptive item")
            check_reviewed_record(record)
            content = [record["prompt"], record["choices"], record["correct_answer"],
                       float(record["possible_score"]), record["topic"]]
            fingerprint = hashlib.sha256(json.dumps(content, ensure_ascii=False, sort_keys=True,
                                                    separators=(",", ":")).encode()).hexdigest()
            if key in replacements.values() and review["bank_content_sha256"] != fingerprint:
                raise ValueError("invalid adaptive review fingerprint")
            percent = rate["correct_rate_percent"]
            if (fingerprint != rate["bank_content_sha256"] or rate["mode"] != mode
                    or rate["subject"] != record["topic"] or record["topic"] not in CERTIFICATIONS[certification_id].topics
                    or type(percent) not in (int, float) or not 0 <= percent <= 100):
                raise ValueError("invalid adaptive rate")
            subjects.setdefault(record["topic"], []).append((percent, key))
            assembled.append(record)
        groups = []
        for items in subjects.values():
            items.sort()
            if len(items) % 3:
                raise ValueError("invalid subject size")
            third = len(items) // 3
            for i in range(third):
                harder, anchor, easier = items[i], items[i + third], items[i + 2 * third]
                if not harder[0] < anchor[0] < easier[0]:
                    raise ValueError("adaptive rate tie")
                groups.append({"anchor_id": anchor[1], "easier_id": easier[1], "harder_id": harder[1]})
        if len(groups) != 6:
            raise ValueError("invalid group count")
        return assembled, groups
    except (OSError, ValueError, TypeError, KeyError, AttributeError, OverflowError):
        return None


def _public_record(question: dict[str, Any], reassessment: bool) -> dict[str, Any]:
    fields = (*PUBLIC_QUESTION_FIELDS, "topic", "explanation") if reassessment else PUBLIC_QUESTION_FIELDS
    result = {field: question[field] for field in fields}
    if (source := _external_source(question)) is not None:
        result["source"] = source
    return result


def get_public_questions(certification_id: str, attempt: bool = False) -> dict[str, Any]:
    """Return the configured onboarding selection's public fields, in configured order.

    Internal review metadata, the syllabus version and unselected retained items stay
    server-side. Every served bank needs an explicit valid selection.
    """
    snapshot = _snapshot(certification_id)
    adaptive = _adaptive_selection(certification_id, snapshot, "onboarding") if attempt else None
    if adaptive:
        questions, groups = adaptive
        return {"certification_id": certification_id, "certification_name": snapshot.certification_name,
                "questions": [_public_record(question, False) for question in questions],
                "attempt": {"mode": "adaptive", "groups": groups}}
    return {"certification_id": certification_id,
            "certification_name": snapshot.certification_name,
            "questions": [question.public() for question in snapshot.selected],
            **({"attempt": {"mode": "fixed", "groups": []}} if attempt else {})}


def parse_assessment_results(certification_id: str, assessment: Any) -> tuple[AssessmentItem, ...]:
    """Validate locally-scored JSON results, including their correctness flags.

    Each result needs explicit question content and a positive finite possible score;
    ``is_correct`` must equal the normal answer/key comparison, with ``UNKNOWN``
    always incorrect. Inconsistent results are rejected, never rewritten.
    """
    if not isinstance(assessment, dict):
        raise ValueError("assessment_results must be an object")
    if assessment.get("certification_id") != certification_id:
        raise ValueError("assessment_results certification_id does not match the request")
    results = assessment.get("results")
    if not isinstance(results, list):
        raise ValueError("assessment_results.results must be an array")
    if not results:
        raise ValueError("assessment_results.results must contain at least one item")
    submitted: list[AssessmentItem] = []
    seen_ids: set[int] = set()
    for item in results:
        if not isinstance(item, dict):
            raise ValueError("each assessment_results item must be an object")
        question_id = item.get("problem_id")
        if not isinstance(question_id, int) or isinstance(question_id, bool):
            raise ValueError("assessment result problem_id must be an integer")
        if not is_positive_id(question_id):
            raise ValueError("assessment result problem_id must be positive")
        if question_id in seen_ids:
            raise ValueError(f"Duplicate assessment result for problem_id: {question_id}")
        if "possible_score" not in item:
            raise ValueError(f"possible_score is required for problem_id: {question_id}")
        choices, correct_answer = item.get("choices"), item.get("correct_answer")
        _, possible_score = check_question_content(
            question_id, item.get("question"), choices, correct_answer, item["possible_score"],
            allow_unknown_choice=True)
        answer, is_correct = item.get("user_answer"), item.get("is_correct")
        if not isinstance(answer, str) or answer not in choices:
            raise ValueError(f"user_answer must be a choice key for problem_id: {question_id}")
        if not isinstance(is_correct, bool):
            raise ValueError(f"is_correct must be a boolean for problem_id: {question_id}")
        if is_correct != (answer != UNKNOWN_CHOICE and answer == correct_answer):
            raise ValueError(f"is_correct does not match user_answer and correct_answer for problem_id: {question_id}")
        submitted.append(AssessmentItem(question_id, item["question"], dict(choices), correct_answer, answer,
                                        is_correct, possible_score))
        seen_ids.add(question_id)
    check_total([item.possible_score for item in submitted], "assessment_results")
    return tuple(submitted)


def get_reassessment_questions(certification_id: str, attempt: bool = False) -> dict[str, Any]:
    """Serve the bank's separate reviewed reassessment selection with topics and explanations.

    A bank without a selection has no reassessment set (KeyError, served as 404).
    """
    result = _reassessment_questions(certification_id, _snapshot(certification_id))
    if attempt:
        from schedule_adjuster.reassessment_preview import issue_attempt
        adaptive = _adaptive_selection(certification_id, _snapshot(certification_id), "reassessment")
        groups = adaptive[1] if adaptive else []
        if adaptive:
            result["questions"] = [_public_record(question, True) for question in adaptive[0]]
        result["attempt"] = {"mode": "adaptive" if adaptive else "fixed", "groups": groups,
                             "attempt_token": issue_attempt(certification_id, result["questions"], groups)}
    return result


def _reassessment_questions(certification_id: str, snapshot: _BankSnapshot) -> dict[str, Any]:
    document = json.loads(snapshot.document_json)
    if "reassessment_question_ids" not in document:
        raise KeyError(f"No reassessment questions are configured for certification_id: {certification_id}")
    ids = document["reassessment_question_ids"]
    try:
        if (not isinstance(ids, list) or not ids or not all(is_positive_id(key) for key in ids)
                or len(ids) != len(set(ids))):
            raise QuestionContentError("reassessment_question_ids must contain distinct positive IDs")
        if set(ids) & {question.id for question in snapshot.selected}:
            raise QuestionContentError("reassessment questions must differ from onboarding questions")
        onboarding_prompts = {question.prompt for question in snapshot.selected}
        by_id = {question["id"]: question for question in document["questions"]}
        selected = []
        for key in ids:
            if key not in by_id:
                raise QuestionContentError("reassessment selection references an unknown question")
            question = by_id[key]
            if question.get("review_status") != "reviewed":
                raise QuestionContentError(f"reassessment question {key} is not reviewed")
            check_reviewed_record(question)
            if question["prompt"] in onboarding_prompts:
                raise QuestionContentError(f"reassessment question {key} repeats an onboarding prompt")
            if question["topic"] not in CERTIFICATIONS[certification_id].topics:
                raise QuestionContentError("reassessment question has an unsupported topic")
            public_question = {field: question[field] for field in (*PUBLIC_QUESTION_FIELDS, "topic", "explanation")}
            if (source := _external_source(question)) is not None:
                public_question["source"] = source
            selected.append(public_question)
        check_total([float(question["possible_score"]) for question in selected], "reassessment questions")
        if {question["topic"] for question in selected} != {question.topic for question in snapshot.selected}:
            raise QuestionContentError("reassessment and onboarding topic coverage must match")
    except (QuestionContentError, KeyError) as error:
        raise AssessmentConfigurationError(certification_id, str(error)) from error
    return {"certification_id": certification_id, "certification_name": snapshot.certification_name,
            "questions": selected}


def reassessment_topic_results(certification_id: str, assessment: Any) -> list[tuple[str, float, bool]]:
    """Validate the whole selected quiz against server records, never client-supplied topics or keys."""
    submitted = parse_assessment_results(certification_id, assessment)
    if "attempt_token" in assessment:
        from schedule_adjuster.reassessment_preview import read_attempt
        issued = read_attempt(assessment["attempt_token"], certification_id)
        questions = issued["questions"]
        groups = issued["groups"]
        by_id = {question["id"]: question for question in questions}
        answers = {item.problem_id: item for item in submitted}
        if groups:
            required = set()
            for group in groups:
                anchor = group["anchor_id"]
                if anchor not in answers:
                    raise ValueError("Missing reassessment anchor")
                required.update((anchor, group["harder_id"] if answers[anchor].is_correct else group["easier_id"]))
            baseline = {group["anchor_id"] for group in groups}
        else:
            required = baseline = set(by_id)
        if set(answers) != required:
            raise ValueError("assessment_results do not match the issued selection")
        results = []
        for item in submitted:
            question = by_id[item.problem_id]
            normal = {key: text for key, text in item.choices.items() if key != UNKNOWN_CHOICE}
            if (item.question != question["prompt"] or normal != question["choices"]
                    or item.correct_answer != question["correct_answer"]
                    or item.possible_score != float(question["possible_score"])):
                raise ValueError("assessment_results do not match issued question content")
            if item.problem_id in baseline:
                results.append((question["topic"], item.possible_score, item.is_correct))
        return results
    try:
        snapshot = _snapshot(certification_id)
    except KeyError:
        raise ValueError("Unsupported assessment_results.certification_id") from None
    try:
        questions = _reassessment_questions(certification_id, snapshot)["questions"]
    except KeyError:
        raise ValueError("No reassessment questions are configured for this certification") from None
    by_id = {question["id"]: question for question in questions}
    if {item.problem_id for item in submitted} != set(by_id):
        raise ValueError("assessment_results must contain every selected reassessment question exactly once")
    results = []
    for item in submitted:
        question = by_id[item.problem_id]
        normal = {key: text for key, text in item.choices.items() if key != UNKNOWN_CHOICE}
        if (item.question != question["prompt"] or normal != question["choices"]
                or item.correct_answer != question["correct_answer"]
                or item.possible_score != float(question["possible_score"])):
            raise ValueError("assessment_results must match the current reassessment question content")
        results.append((question["topic"], item.possible_score, item.is_correct))
    return results


def partition_assessment(certification_id: str, items: tuple[AssessmentItem, ...],
                         ) -> tuple[tuple[ProblemResult, ...], tuple[AssessmentItem, ...]]:
    """Split submitted results into reviewed-topic results and unresolved questions.

    A result is resolved when it has the same ID, prompt, normal choices, key and
    possible score as a complete reviewed record of the certification, whether or not
    that record is in the onboarding selection; it then counts once toward the stored
    topic with its validated local correctness. Other results, including reused IDs
    with changed content, stay unresolved for classification. Invalid configuration
    raises ``AssessmentConfigurationError`` rather than leaving every result unresolved.
    """
    try:
        snapshot = _snapshot(certification_id)
        reviewed = dict(snapshot.reviewed)
        adaptive = _adaptive_selection(certification_id, snapshot, "onboarding")
        if adaptive:
            for record in adaptive[0]:
                if record["id"] not in reviewed:
                    reviewed[record["id"]] = _ReviewedQuestion(record["id"], record["prompt"], tuple(record["choices"].items()),
                        record["correct_answer"], record["possible_score"], record["topic"], _external_source(record))
    except KeyError:
        raise ValueError(f"Unsupported certification_id: {certification_id}") from None
    fixed: list[ProblemResult] = []
    unresolved: list[AssessmentItem] = []
    for item in items:
        record = reviewed.get(item.problem_id)
        if record is not None and record.matches(item):
            fixed.append(ProblemResult(item.problem_id, record.topic, item.possible_score,
                                       item.possible_score if item.is_correct else 0.0))
        else:
            unresolved.append(item)
    return tuple(fixed), tuple(unresolved)
