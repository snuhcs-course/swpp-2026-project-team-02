# P9 v2: Buffer time in generated plans

Iteration 5 · 남경민 · 2026-11-29. Metrics: [P7](https://github.com/snuhcs-course/swpp-2026-project-team-02/blob/docs/p7-plan-quality-metrics/docs/iter5-plan-quality/P7_PLAN_QUALITY_METRICS.md). Base: `main` `c9d10d1`.

**Result:** diagnosed plans no longer fill 100% of the usable time. On the 42 generated cases of the frozen 46-case set, the share of missed sessions the app's own adjuster can move rose from a median 0% to 100%, with 0 conflicts and 0 weak-order violations before and after. Plans passing every metric: 0 → 27 of 42.

## Change (`backend/license_planner/plan_quality.py`)

Applies to diagnosed plans with at least 6 study dates; shorter plans keep using all usable time.

1. **Buffer time:** the last date before the final window and every 4th date counting back from it stay empty, and the last 60 minutes of the last study date stay free. The adjuster moves a missed session only after the last session of the same topic, so the free time at the very end is what makes moves possible after the final review.
2. **Final review:** the dates with the last 20% of study minutes are split into ~45-minute sessions, filled from the exam backwards with the weakest topic first; earlier dates are re-packed by P10's own placement for the remaining budget. Topic totals and the weak-topic order are unchanged.
3. **Session cap:** study blocks longer than 60 minutes are split into equal sessions so a missed one fits the free time.

## Before and after (42 generated plans; D01, D02, D03, D06 rejected with 422 as expected)

| Measure | Before (`main`) | After | 
| --- | --- | --- |
| Movable by the app's adjuster (`move_study_entry`), median share | 0% | 100% |
| Plans with ≥ 90% movable | 0 / 42 | 36 / 42 |
| Conflicts (busy events, overlaps, outside windows or dates) | 0 | 0 |
| Weak-order violations (weaker topic gets fewer minutes) | 0 | 0 |
| Utilization, median | 100% | 74% |
| Final review covers ≥ 50% of topics incl. the weakest | 0 / 42 | 30 / 42 |
| All P7 metrics passed | 0 / 42 | 27 / 42 |

Movability is computed with the adjuster's own deterministic function (the adjustment agent must return exactly this move), so no model call or API key is needed.

## Failure cases (15 plans still fail at least one metric)

| Case | Fails | Cause |
| --- | --- | --- |
| D04 | most | 180 usable minutes for 8 topics: too little time for any buffer (by design) |
| B02, E05 | M3, M5b | 30-minute windows: topic boundaries inside a window leave pieces under 15 minutes, and a missed piece has no later slot of the same length |
| B03, B04, B06 | M5b (B04 also M2, M6) | Daily windows of uneven length; the free end of the last day is shorter than some sessions |
| B01, B05, C02, C03, C05, G01–G04 | M7 (some M6) | The final window holds too few sessions to review half the topics; G01–G04 use windows past midnight, where the day split also leaves short pieces |

## Tests

All backend suites pass on this branch: `license_planner_tests`, `schedule_adjuster_tests` and `api_tests` (1 skipped, as on `main`). Tests that asserted "a diagnosed plan uses all usable time" now expect the buffer (four planner tests, two HTTP generation tests); the stored-exam-date adjustment test generates its plans without buffer time, since it checks deadlines, not buffers. `test_plan_quality.py` adds 7 tests (buffer, final review, block split, short plans unchanged, a missed session moving after the final review).

## Not done

Checking generated plans with real user input in the app (needs the deployed APK).
