# Replanning evaluation results

Offline baseline of whole-plan replanning on the local backend, plus a small separate live reassessment sample. All numbers come from `backend/scenarios/results/replanning/baseline/summary.json` and `runs.jsonl` (ignored output; regenerate with the command below) unless the live section says otherwise.

## Scope and what was measured

- **Covered:** the local Python backend at the revision below, driven over real HTTP with isolated storage, a fixed clock and no provider call. The 46 frozen cases (`p10-flexible-availability-v3`, tag `iter4-uat-20261115`, all 3-week 컴퓨터활용능력 2급 plans) each start from a model-free generated plan. Six scenarios are applied independently to the same stored plan.
- **Not covered:** Android, production or device behavior; live model quality beyond the five-case sample below; learning outcomes; usefulness to learners; whether a refused replan could have fitted.
- **Reassessment proposals (S3, S4) offline** come from the existing scripted proposal source, which exercises the deterministic validator, preservation and conservation around the model, not a model's own allocation.
- **S2 reach:** learners cannot yet change a saved plan's study times in the app. At the evaluated revision (`db93ada`) the Android edit requests (`PlanEditRepository.kt`) do not send availability. The working tree held uncommitted Android edits for a study-times flow from another change; they are not part of this evaluation. S2 therefore measures a backend capability. It re-places only the unreported subset of future rows that no longer fit one effective window of the new availability; partly reported rows and metadata-only saves of a possible app flow are not measured.
- **Interpretations used** (the plan's text conflicted with the existing contracts; recorded in the change's Implementation notes): rows replaced as sources are exempt from exact-row preservation (their remaining minutes must be placed again); the "start after T + 1 minute" floor applies to remaining placement only, and reassessment may re-split the row starting at T; reassessment is checked per revisable interval, with the short-interval exception and the all-high reduction allowance.

## Setup

| Item | Value |
|---|---|
| Backend revision | `db93adaeaebd0460fa0e6e3e9fd2cb5d67606ca9`, working tree dirty (uncommitted changes unrelated to the backend code under test, plus the new evaluation files) |
| Command | `python -m scenarios.run_replanning_scenarios --label baseline --output scenarios/results/replanning --expect-hashes scenarios/results/replanning/freeze.json` (from `backend/`, `swpp` environment) |
| Frozen baseline | yes: all five hashes matched the recorded freeze; provider attempts 0 |
| `cases.json` | `048d2ea903faaca7a35b96284eb414ba34d1a2185dceb9f682c5a38a01bb5fc9` |
| `scenario_parameters.json` | `4713180a99d8c63547543d54eef8cd2f7567c6a1f368b816a2110dfdb6784430` |
| `thresholds.json` | `35f0d5542b38360bc3c54b9ae71b029dfc50d7a5fc2c2cc401aba1ef5efbde27` |
| `replanning_scoring.py` | `cd721ffac68f0f6e866120fdf4ad0aa4388f8e5ed8ac187ec0a1fd38d39d150d` |
| `run_replanning_scenarios.py` | `20e4f392753c172a8dfc864c4d329f27ddf88151731d34ec658080c35ee41c87` |
| Plan generation | 42 of 46 cases generate; D01, D02, D03 and D06 (frozen expectation includes a 422) do not and are excluded from every scenario |
| Wall time | about 5 seconds for the full offline run |

Scenarios: S1 missed and partly done sessions (last three past study rows missed, fourth from last partly done at 50%; sources are every study row with remaining minutes, as the app computes them); S2 reduced study times (remove the weekday with the most future study minutes); S3 poor reassessment (two highest-scoring topics answered at the lowest score the bank allows, others near their initial score); S4 strong reassessment (every topic fully correct); S5a earlier exam (5 days); S5b later exam (7 days, report-only). The clock T is the start of the first study row at or after the midpoint of the plan; all rows ending by T are reported done unless S1 says otherwise.

## Correctness results

Rates are cases with at least one violation over cases scored. C1 preserved rows, C2 placement validity, C3 workload conservation, C4 session length, C5 atomic failure (counted over refused requests).

| Scenario | Attempted | Excluded | Replanned | HTTP 422 | C1 | C2 | C3 | C4 | C5 |
|---|---|---|---|---|---|---|---|---|---|
| S1 missed/partly | 46 | 5 | 1 | 40 | 0/1 | 0/1 | 0/1 | 0/1 | 0/40 |
| S2 reduced times (unreported subset) | 46 | 7 | 4 | 35 | 0/4 | 0/4 | 0/4 | 0/4 | 0/35 |
| S3 poor reassessment | 46 | 4 | 1 | 41 | 0/1 | 0/1 | 0/1 | 0/1 | 0/41 |
| S4 strong reassessment | 46 | 4 | 14 | 28 | 0/14 | 0/14 | 0/14 | 0/14 | 0/28 |
| S5a earlier exam | 46 | 8 | 3 | 35 | 0/3 | 0/3 | 0/3 | 0/3 | 0/35 |
| S5b later exam | 46 | 4 | 42 | 0 | 0/42 | 0/42 | 0/42 | 0/42 | not applicable |

Exclusions: four cases have no initial plan (all scenarios); S1 also excludes G02 (fewer than four past study rows); S2 excludes B04, G01 and G04 (removing the busiest weekday leaves no valid availability); S5a excludes B04, C05, D04 and G03 (the earlier exam is at or before the clock). Every 422 was `INVALID_INPUT`; no non-422 failure occurred. All refused requests left the stored plan byte-identical. The only check applied to refused requests is C5.

**No correctness violation was found** in the 65 replanned results (1 + 4 + 1 + 14 + 3 + 42), so there are no backend findings. This is also limited by how few scenarios produced a result, as the next section shows.

### Why most replans were refused (reported as observed, not judged)

- **S1 (40 refused):** all `NOT_ENOUGH_TIME`. In 12 cases the sources need more minutes than the free time left; in the other 28 they do not, so a fit was not ruled out by capacity alone. Whether a valid placement existed is not checked.
- **S2 (35 refused):** all `NOT_ENOUGH_TIME`; 12 provably need more than the free time, 23 do not.
- **S5a (35 refused):** all `NOT_ENOUGH_TIME`; all 35 need more minutes than the free time before the exam five days earlier, so a refusal is expected. Two of the three replanned cases (G01, G04) had no affected rows and used a metadata-only batch.
- **S3 (41 refused):** 37 because the scripted proposal source returns no `review_sessions` when review topics apply, 3 `NOT_ENOUGH_TIME` (intervals cannot cover required reviews without short sessions), 1 on a 5-minute mark rule. These refusals show the limits of the scripted source more than of the backend validator.
- **S4 (28 refused):** 27 because the scripted source's topic budgets are not multiples of 5 minutes, 1 because exact budgets cannot be placed with 15-minute pieces.
- No shortened-session confirmation was needed in any replanned result.

## Quality results

Before/after medians over replanned results (range in brackets), over the future part of the plan from T to the exam. Q1 uses raw earned/possible scores in force after the scenario; Q2 groups touching study rows into continuous sessions; Q3 utilization is future study minutes over usable free minutes (windows minus busy time); Q4 matches rows by ID, topic and interval; Q5 is the share of rows before the final window (last 20% of usable minutes) that could move to a later free gap. For S5a the "before" side keeps rows that end after the new exam (median 0, maximum 240 minutes in the cases with such rows); for S2 the "before" side uses the original availability.

| Scenario (n) | Future minutes before to after | Utilization | Sessions | Share under 30 min | Unchanged rows | M1b gap | M5a |
|---|---|---|---|---|---|---|---|
| S1 (1) | 5940 to 6150 | 0.798 to 0.827 | 9 to 10 | 0 to 0 | 100% to 0% | 0.291 to 0.296 | 1.0 to 1.0 |
| S2 (4) | 420 to 420 [300 to 5940] | 0.707 to 1.0 | 5 to 4.5 | 0 to 0 | 100% to 58% [50%, 75%] | 0.289 to 0.289 | 1.0 to 0.0 [0.0, 1.0] |
| S4 (14) | 420 to 285 [30 to 420] | 0.700 to 0.508 | 5 to 4 | 0 to 25% [0, 50%] | 100% to 4% [0, 25%] | 0.282 to 0.248 | 1.0 to 1.0 |
| S5a (3) | 90 to 90 [60 to 1260] | 0.808 to 1.0 | 1 to 1 [1, 14] | 0 to 0 | 100% to 100% [83%, 100%] | 0.644 to 0.644 | 1.0 to 0.0 [0.0, 1.0] |
| S5b (42) | 420 to 420 | 0.700 to 0.424 | 5 to 5 | 0 to 0 | 100% to 100% | 0.266 to 0.266 | 1.0 to 1.0 |

Observed directions:

- **S4:** with every topic strong, the scripted source removes future time (median 420 to 285 minutes) and rewrites almost every future row (median 4% unchanged). Some pieces fall under 30 minutes (25% of sessions at the median), which the reassessment rules allow down to 15 minutes. M1b moves toward the target in the median (0.282 to 0.248).
- **S2:** removing a weekday raises utilization to about 1.0 and lowers recovery room (median M5a 0.0 after, 1.0 before). Median 42% of future rows change.
- **S5b:** a later exam changes no row, so the added time stays unused: utilization falls from a median 0.700 to 0.424. No current replanning path uses extra time from a later exam (a product decision).
- **S1:** the one replanned case had every future row re-placed (0% unchanged), so compaction shows as full disruption even when all checks pass.
- **Q1 M1a on a future-only slice** counts inversions that the full-plan metric does not, because early rows already served the weakest topics; compare before and after, not against zero.

Plan-wide context metrics M1 to M8 (from `docs/iter5-plan-quality/plan_metrics.py`, unchanged, which uses backend tooling) are in `summary.json` under `context_metrics_after`. M4 can count rows on a weekday that S2 removed even when those rows are already in the past, so M4 is not a replanning correctness signal here.

## A06 worked example

A06 (3-week plan, exam 2026-11-30 09:00, clock T = 2026-11-20 19:00, capacity 599 free minutes after T):

| Scenario | Outcome |
|---|---|
| S1 | refused `NOT_ENOUGH_TIME` (sources need 573 minutes of 599 free) |
| S2 | refused `NOT_ENOUGH_TIME` (sources need 180 minutes of 180 free) |
| S3 | refused: scripted source returned no `review_sessions`; scores recorded: four topics at 0%, four at 100% |
| S4 | replanned; all topics 100%; future minutes 420 to 285 |
| S5a | refused `NOT_ENOUGH_TIME` (240 minutes needed of 120 free) |
| S5b | replanned; exam 7 days later; no row changed |

S4 future weeks, before (initial plan) and after (committed):

```text
BEFORE                                   AFTER
11/20 Fri 19:00-19:45  45 페이지 설정과 인쇄   11/20 Fri 19:00-19:45  45 매크로 활용
11/20 Fri 19:45-20:30  45 매크로 활용        11/20 Fri 19:45-20:30  45 스프레드시트 기본
11/23 Mon 19:00-19:45  45 스프레드시트 기본    11/23 Mon 19:00-19:45  45 인터넷 자료 활용
11/23 Mon 19:45-20:30  45 인터넷 자료 활용    11/23 Mon 19:45-20:30  45 차트와 분석
11/25 Wed 19:00-19:45  45 인터넷 자료 활용    11/25 Wed 19:00-19:45  45 페이지 설정과 인쇄
11/25 Wed 19:45-20:30  45 스프레드시트 기본    11/25 Wed 19:45-20:30  45 함수와 데이터 관리
11/27 Fri 19:00-19:45  45 매크로 활용        11/27 Fri 19:00-19:15  15 차트와 분석
11/27 Fri 19:45-20:30  45 함수와 데이터 관리
11/28 Sat 10:00-11:00  60 차트와 분석
```

All five correctness checks pass; 285 minutes remain (utilization 0.700 to 0.475), and M1b changes from 0.287 to 0.244.

## Live reassessment sample (separate from the baseline)

- **What ran:** S3 and S4 on A06, B01, C01, E01 and F01 with the configured reassessment model through the same harness, using `--live-reassessment` (label `live-reassessment`, output `backend/scenarios/results/replanning-live/`). The run used the frozen inputs (`frozen_baseline` true, same five hashes). The offline rates above are unaffected.
- **Model and settings:** `openai/gpt-6-luna`, backend defaults for the reassessment agent (no overrides). The user authorized credential use and cost on 2026-12-05.
- **Calls and cost:** 16 model calls (some previews take more than one), 68,125 tokens (56,066 input, 12,059 output), reported cost 0.01077 USD.
- **Outcomes (10 attempted):** 9 replanned, 1 failed. B01 S3 returned HTTP 502 `UPSTREAM_ERROR` after the agent did not propose an allocation; it stays in the denominator and the stored plan was unchanged. Correctness checks C1 to C4 had 0 violations in all 9 replanned results.
- **S3 (4 replanned of 5):** M1a fell from a median 7 to 0 and the lowered topics' share of future minutes rose in all four (A06 0.429 to 0.571, C01 0.143 to 0.357, E01 0.214 to 0.429, F01 0.214 to 0.357). Future minutes were unchanged (420), as the exact-conservation rule requires. M1b did not improve in every case (A06 0.252 to 0.381, E01 0.225 to 0.295; C01 0.317 to 0.147, F01 0.252 to 0.154).
- **S4 (5 of 5 replanned):** future minutes fell sharply (A06 420 to 60, B01 480 to 45, C01 420 to 90, E01 420 to 45, F01 420 to 145), and M1b rose in four of five cases. This shows large reductions are accepted when every topic is strong; the evaluation does not judge whether they are appropriate for learners.
- **Limits:** five cases only; one model; no learning outcome.

## Findings

No backend correctness violations were found by C1 to C5, so the change's `## Findings for follow-up` is empty. Observations for follow-up planning, not violations:

- S1, S2 and S5a refuse most scenarios as `NOT_ENOUGH_TIME`, because generated plans use about 70% of the available time. In 51 of the 75 S1 and S2 refusals (28 and 23) the sources did not exceed the free minutes, so whether a fit existed is unknown; an independent fit search is needed before calling any of them wrong.
- The scripted reassessment proposal source cannot produce review sessions or 5-minute-aligned reduction budgets, so S3 and S4 offline cover little. A scripted source that handles these, or more live samples, would give a meaningful S3 and S4 rate.
- A later exam leaves extra time unused; whether it should be used is a product question.

## Refusals that cannot fit even with arbitrary splitting

These 59 baseline refusals have more work than time before the exam. Keep them as expected-refusal checks. Each case ID applies to the scenario named in its row.

| Scenario | Why no placement can work | Case IDs |
|---|---|---|
| S1 missed or partly done | Total free minutes are below the required remaining work | B02, B03, B04, B05, B07, C03, C05, D04, E05, G01, G03, G04 |
| S2 reduced study times | Total free minutes are below the required remaining work | B01, B02, B03, B05, B07, C03, C05, D04, D05, E05, G02, G03 |
| S5a earlier exam | Total free minutes are below the required remaining work | All 35 refusals: A01–A15, B01, B02, B03, B05, B06, B07, B08, C01, C02, C03, C04, C06, E01–E05, F01, F02, G02 |

The capacity check subtracts external busy time from the learner's available windows before the exam. It counts the remaining work plus the retained study time that already uses those windows. The shortfall persists even if retained work can move, every source can be split and reordered freely, and the minimum session length, placement grid and recovery buffer are removed. S2 A06 has 180 free minutes for 180 minutes of work and is outside this list. Its refusal depends on keeping the four 45-minute sources whole.

### Offline replay after the placement fix

The same 46 fixtures ran through the local HTTP harness (276 scenario records). S1 successes rose from 1 to 16. The 15 recovered cases were A03, A04, A05, A11, A12, A13, A14, A15, B01, B06, C02, C06, D05, F01 and F02. S2 stayed at four successes and S5a at three. All 59 capacity failures still refused, all previously successful S1, S2 and S5a requests still succeeded, and the scorer recorded zero C1–C5 violations for those three scenarios.

## Reproduce

```bash
conda activate swpp
cd backend
python -m scenarios.run_replanning_scenarios --label baseline --output scenarios/results/replanning
python -m unittest tests.schedule_adjuster_tests.test_replanning_scoring tests.schedule_adjuster_tests.test_replanning_scenarios
```

Add `--expect-hashes <json of the five hashes above>` to mark a run as the frozen baseline. A repeat run gives identical `runs.jsonl`, `summary.json` and `generation.json`; only request latency (kept in `traces.jsonl`) varies.
