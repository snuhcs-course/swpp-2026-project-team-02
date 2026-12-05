"""Import the HRDK public CSV (data.go.kr dataset 15166208) into two question banks.

Usage, from ``backend/``:

    python -m assessment_questionnaire.import_professional_exams <csv_path>
    python -m assessment_questionnaire.import_professional_exams --reselect

The first form rebuilds both banks from the CSV. ``--reselect`` keeps the stored
questions and only reformats prompts and recomputes the onboarding and
reassessment selections, so the selection can change without the CSV.
"""

import argparse
import csv
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SOURCE = "https://www.data.go.kr/data/15166208/fileData.do"
TARGETS = {
    "공인중개사": "real_estate_agent_first_exam",
    "주택관리사보": "housing_manager_assistant_first_exam",
}
# Questions per selection (onboarding and reassessment each), split evenly across topics,
# the same size as the Level 2 bank.
SELECTION_SIZE = 18
SELECTION_YEAR = 2025
# Reviewed 2025 items, keyed by certification, session and original question number:
# (0 onboarding / 1 reassessment, syllabus section, expected answer, explanation).
REVIEWED = {
    ("공인중개사", 1, 5): (0, "부동산 마케팅", "D", "STP의 P는 동반자관계가 아니라 표적시장에서 상품의 위치를 정하는 Positioning이다."),
    ("공인중개사", 1, 12): (1, "부동산 수요와 공급", "E", "가격탄력성의 절댓값 1.6에 가격 하락률 5%를 곱하면 수요량은 8% 증가한다."),
    ("공인중개사", 1, 41): (0, "민법총칙", "B", "민법 제103조에 따라 무효인 반사회질서의 법률행위는 선의의 제3자에게도 그 무효를 주장할 수 있다."),
    ("공인중개사", 1, 44): (1, "민법총칙", "E", "민법 제122조에 따르면 법정대리인이 부득이한 사유로 복대리인을 선임한 경우에는 선임과 감독에 관해서만 책임을 진다."),
    ("주택관리사보", 1, 9): (0, "부채", "D", "유동·비유동을 구분해 표시하는 재무상태표에서 이연법인세부채는 유동부채로 분류하지 않는다."),
    ("주택관리사보", 1, 16): (1, "유형자산", "A", "정액법은 감가상각 대상 금액을 내용연수에 걸쳐 균등하게 배분한다."),
    ("주택관리사보", 1, 43): (0, "건축 구조", "D", "허용지내력은 단위 면적당 지반이 지지할 수 있는 힘이므로 kN/m²로 표시한다."),
    ("주택관리사보", 1, 45): (1, "철근콘크리트", "E", "피복두께는 철근 중심이 아니라 철근의 바깥 표면에서 콘크리트 표면까지의 최단 거리다."),
    ("주택관리사보", 2, 5): (0, "자연인", "B", "민법 제117조에 따라 대리인은 행위능력자일 필요가 없으므로 미성년자도 대리행위를 할 수 있다."),
    ("주택관리사보", 2, 7): (1, "법인", "E", "민법 제40조는 자산에 관한 규정을 사단법인 정관의 필수 기재사항으로 정한다."),
}
SELECTION_KEYS = ("onboarding_question_ids", "reassessment_question_ids")
REVIEW_FIELDS = ("syllabus_section", "explanation")
# A list item such as "ㄱ. ..." that the CSV joined to the previous sentence.
INLINE_ITEM = re.compile(r"(?<=\S)[ \t]*(?=[ㄱ-ㅎ]\.\s)")


def format_prompt(prompt):
    """Put each ㄱ./ㄴ./ㄷ. item on its own line; already separated items are unchanged."""
    return INLINE_ITEM.sub("\n", prompt)


def question_key(question):
    """(year, session, number) from the ID scheme year*10000 + session*1000 + number."""
    identifier = question["id"]
    return identifier // 10000, identifier // 1000 % 10, identifier % 1000


def build_banks(rows):
    banks = {
        name: {"certification_id": key, "certification_name": f"{name} 1차",
               "onboarding_question_ids": [], "reassessment_question_ids": [], "questions": []}
        for name, key in TARGETS.items()
    }
    seen = {name: set() for name in banks}
    for row in rows:
        name = row["자격명"].strip()
        if name not in banks or row["시험구분"].strip() != "1차" or row["유형"].strip() != "A형":
            continue
        answer = row["정답"].strip()
        prompt = "\n\n".join(part for part in (row["문제내용"].strip(), row["제시문"].strip()) if part)
        choices = {key: row[f"선택지{i}"].strip() for i, key in enumerate("ABCDE", 1)}
        if (answer not in {"1", "2", "3", "4", "5"} or not prompt or not all(choices.values())
                or any("[원문참조]" in text for text in (prompt, *choices.values()))):
            continue
        year = int(row["시행연도"])
        session = int(row["교시"].removesuffix("교시"))
        number = int(row["문항번호"])
        identifier = year * 10000 + session * 1000 + number
        if identifier in seen[name]:
            raise ValueError(f"{name}: duplicate question ID {identifier}")
        seen[name].add(identifier)
        subject = row["과목명"].strip()
        banks[name]["questions"].append({
            "id": identifier, "topic": subject, "subject": subject, "prompt": prompt,
            "choices": choices, "correct_answer": "ABCDE"[int(answer) - 1], "possible_score": 1,
            "provenance": {
                "kind": "external",
                "reference": f"한국산업인력공단, 국가전문자격 시험지 및 최종정답, {name} {year}년 "
                             f"{row['회차']} 1차 {row['교시']} {row['유형']} {number}번. {SOURCE}",
                "reuse_basis": "공공누리 제1유형 (출처표시)",
            },
            "review_status": "draft",
        })
    for name, bank in banks.items():
        bank["questions"].sort(key=lambda question: question["id"])
        select(bank, name)
    return banks


def spread(items, count):
    """``count`` items evenly spaced through ``items``, keeping their order."""
    if count >= len(items):
        return list(items)
    return [items[(2 * index + 1) * len(items) // (2 * count)] for index in range(count)]


def answer_explanation(question):
    return f"최종정답은 '{question['choices'][question['correct_answer']]}'입니다. (한국산업인력공단 최종정답)"


def select(bank, name):
    """Recompute both selections: the hand-reviewed items first, then evenly spread 2025 items.

    Each topic gets SELECTION_SIZE / topics questions in each selection. Automatically
    selected questions use their subject as the syllabus section and the final answer as
    the explanation; every other question is a draft.
    """
    for question in bank["questions"]:
        question["prompt"] = format_prompt(question["prompt"])
        question["review_status"] = "draft"
        for field in REVIEW_FIELDS:
            question.pop(field, None)
    selections = ([], [])
    manual = 0
    for question in bank["questions"]:
        year, session, number = question_key(question)
        reviewed = REVIEWED.get((name, session, number)) if year == SELECTION_YEAR else None
        if reviewed:
            group, section, expected_answer, explanation = reviewed
            if question["correct_answer"] != expected_answer:
                raise ValueError(f"{name}: reviewed answer changed for {question['id']}")
            question.update(review_status="reviewed", syllabus_section=section, explanation=explanation)
            selections[group].append(question)
            manual += 1
    if manual != sum(1 for key in REVIEWED if key[0] == name):
        raise ValueError(f"{name}: some reviewed source rows are missing")
    topics = list(dict.fromkeys(question["topic"] for question in bank["questions"]))
    if SELECTION_SIZE % len(topics):
        raise ValueError(f"{name}: {SELECTION_SIZE} questions do not split evenly over {len(topics)} topics")
    per_topic = SELECTION_SIZE // len(topics)
    for topic in topics:
        need = [per_topic - sum(1 for question in selection if question["topic"] == topic) for selection in selections]
        candidates = [question for question in bank["questions"]
                      if question["topic"] == topic and question["review_status"] == "draft"
                      and question_key(question)[0] == SELECTION_YEAR]
        picked = spread(candidates, sum(need))
        if len(picked) < sum(need):
            raise ValueError(f"{name}: not enough {SELECTION_YEAR} questions for {topic}")
        # Alternate between the selections so both cover the whole exam.
        for index, question in enumerate(picked):
            group = index % 2 if need[0] and need[1] else (0 if need[0] else 1)
            need[group] -= 1
            question.update(review_status="reviewed", syllabus_section=topic,
                            explanation=answer_explanation(question))
            selections[group].append(question)
    for key, selection in zip(SELECTION_KEYS, selections):
        bank[key] = [question["id"] for question in sorted(selection, key=lambda question: question["id"])]


def write(bank):
    target = ROOT / (bank["certification_id"] + ".json")
    target.write_text(json.dumps(bank, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    reviewed = sum(question["review_status"] == "reviewed" for question in bank["questions"])
    print(f"{target.name}: {len(bank['questions'])} retained, {reviewed} reviewed")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("csv_path", type=Path, nargs="?")
    source.add_argument("--reselect", action="store_true", help="reselect from the stored banks")
    args = parser.parse_args()
    if args.reselect:
        for name, key in TARGETS.items():
            bank = json.loads((ROOT / f"{key}.json").read_text(encoding="utf-8"))
            select(bank, name)
            write(bank)
        return
    with args.csv_path.open(encoding="utf-8-sig", newline="") as source_file:
        banks = build_banks(csv.DictReader(source_file))
    for bank in banks.values():
        write(bank)


if __name__ == "__main__":
    main()
