"""Offline scripted proposal source for HTTP contract tests; never production fallback."""
from datetime import datetime

from schedule_adjuster.csv_io import parse_schedule_rows
from schedule_adjuster.reassessment import resplit_study
from schedule_adjuster.reassessment_agent import duration, validate_proposal, materialize_budgets, reduction_context


class ScriptedReassessmentAgent:
    contexts = []

    def run(self, context):
        self.contexts.append(context)
        if context.get("score_group") == "all_high":
            active = reduction_context(context)
            budgets = {t["topic"]: max(15, t["revisable_minutes"]//2) if t["review_only_reasons"] else t["revisable_minutes"]
                       for t in context["topics"]}
            proposal = {"topic_minutes": budgets, "rationale": "오프라인 고득점 계약 테스트: 남는 시간을 채우지 않는 고정 제안"}
            reviews = [{"topic": t["topic"], "minutes": budgets[t["topic"]], "reason": "오프라인 복습량"}
                       for t in context["topics"] if t["review_only_reasons"]]
            if reviews:
                proposal["review_sessions"] = reviews
            allocation = materialize_budgets(active, proposal)
            return validate_proposal(active, allocation), proposal["rationale"], [{"tool": "propose_topic_budgets", "arguments": proposal}]
        source = parse_schedule_rows(context["schedules"])
        results = [(t["topic"], points, correct) for t in context["topics"]
                   for points, correct in ((t["new_score_percent"], True), (100-t["new_score_percent"], False))]
        cutoff = datetime.strptime(context["replan_from"], "%Y/%m/%d/%H/%M")
        rows = resplit_study(source, set(context["protected_schedule_ids"]) & {r.schedule_id for r in source if r.start_datetime >= cutoff and r.schedule_type == "study"},
                            results, replan_from=cutoff, now=cutoff, first_new_study_id=context["first_new_study_id"])
        allocations = []
        for row in source:
            if row.schedule_id in context["revisable_schedule_ids"]:
                inside = [r for r in rows if r.schedule_type == "study" and row.start_datetime <= r.start_datetime and r.end_datetime <= row.end_datetime]
                allocations.append({"schedule_id": row.schedule_id, "pieces": [{"topic": r.topic, "minutes": duration(r)} for r in inside]})
        proposal = {"allocations": allocations, "rationale": "오프라인 계약 테스트의 고정 제안입니다."}
        weak = [t for t in context["topics"] if t["new_score_percent"] < context["high_score_threshold_percent"]]
        if weak:
            proposal["weak_topic_allocations"] = [{"topic": t["topic"], "minutes": sum(duration(r) for r in rows if r.topic == t["topic"] and r.schedule_id not in context["protected_schedule_ids"]),
                                                   "review_minutes": 15, "reason": "오프라인 계약 테스트에서 원본·진단에 따른 분량 검증"} for t in weak]
        return validate_proposal(context, proposal), proposal["rationale"], [{"tool": "propose_reassessment", "arguments": proposal}]
