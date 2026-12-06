# Evaluator adjustment telemetry: events, checks and report

Applies to `assembleLiveEvaluator` builds with diagnostics opted in. Ordinary builds and opted-out
evaluators emit nothing. Build inputs are in [`frontend/README.md`](../frontend/README.md).

## What is recorded

| Event | Fields (fixed labels, bounded numbers) |
| --- | --- |
| `lp_task_start`, `lp_task_result` | `phase`, `task`, `variant`, optional `context`; `source` when the task has an origin; the result adds `result`, `reason`, `elapsed_ms` (at most one day) |
| `lp_adjustment_stage` | `phase`, `task`, `variant`, `source`, `stage`, `outcome`, optional `elapsed_ms` |
| `lp_request_result` | `phase`, `operation`, `outcome`, `elapsed_ms`, and `source` only for calls made inside an attributed flow |

`source` is one of `calendar_auto` (자동으로 옮기기 on the calendar), `user_chosen`, `check_in_follow_up`,
`whole_plan_replan` or `legacy_auto` (the older server-selected adjustment). Stage and outcome pairs:
`presentation/eligible`, `search/suggested`, `search/no_capacity`, `search/unavailable`, `search/cancelled`,
`review/accepted`, `review/edited`, `review/dismissed`.

- `calendar_auto` attempts are `task=adjust_auto`; they start at the tap and end once, after the moved session
  is saved on the device. A learner who edits the suggested time is `review/edited`; closing the editor without
  applying is `review/dismissed` and a cancelled result. A retry after a failure is a new attempt with the same
  source and no second review stage.
- An eligibility exposure is counted each time the enabled action is first shown on a newly opened session
  detail. Returning to a detail counts again; recomposition does not.
- Remaining-study flows record `search` and `review` stages without an attempt when they end before any
  request (no free time, calendar unavailable, closed review).
- No identifiers, schedule contents, times of day or free text are sent. Individual attempts cannot be joined;
  report event counts with their own denominators.

## Local check of what the app emits

On an emulator or phone running an evaluator build, after opting in through `테스트 참여 및 피드백`:

```bash
adb shell setprop log.tag.FA VERBOSE
adb shell setprop log.tag.FA-SVC VERBOSE
adb logcat -s FA-SVC | grep -E '"Logging event"|lp_'      # events as logged by the SDK
adb shell setprop debug.firebase.analytics.app com.swpp.licenseplanner   # also shows them in DebugView
```

Evaluator builds use the release network policy, so they need an `https://` backend. Use a controlled
backend, never production, for scripted cases. Record the target, version code, Android stream and the QA
app instances.

## Counting from the BigQuery export

[`evaluator-telemetry-report.sql`](evaluator-telemetry-report.sql) reads `PROJECT.DATASET.events_*`. Replace
the placeholder, then run it with query parameters:

```bash
export PATH=/Applications/google-cloud-sdk/bin:$PATH
sed 's#PROJECT.DATASET#<project>.<analytics_dataset>#g' docs/evaluator-telemetry-report.sql |
  bq query --use_legacy_sql=false --format=pretty \
    --parameter=start_date::20261204 --parameter=end_date::20261210 \
    --parameter='qa_instances:ARRAY<STRING>:["<qa app instance id>"]'
```

It returns one row per metric and label for each version name, stream, phase, QA flag and source, with event
and instance counts and, for results and requests, median and 90th-percentile `elapsed_ms`.

- **Denominators.** Attempt rate = `adjust_auto` starts with source `calendar_auto` ÷ `adjust_auto
  presentation/eligible` stages. Suggestion rate = `search/suggested` ÷ starts. Apply rate =
  (`review/accepted` + `review/edited`) ÷ `search/suggested`. Saved moves = `adjust_auto` results of `success`.
  A request's sample count is its row's `events`; a local-only retry adds no request sample.
- **Daily versus intraday.** A date present in both `events_YYYYMMDD` and `events_intraday_YYYYMMDD` is counted
  from the daily table only. A dataset with only daily tables works unchanged.
- **QA traffic.** Pass the QA app instance IDs in `qa_instances`; they are flagged `is_qa` whatever the event
  date. Report QA rows apart from field totals.
- **Build identity.** The export has the version name but not the version code. Separate builds that share a
  version name by the install window or instance list in the candidate register. Rows with `source` `NULL` are
  from builds before source labels and stay unattributed; count new source-labelled events only from the first
  instrumented build.
- **Missing versus zero.** A missing dataset, table or permission is an unverified export, not a zero. Report
  which of the property, Cloud project, dataset (with its location), stream and export mode (daily, streaming)
  was read, using read-only access. Do not change link, billing, access or filter settings.
- **Event parameters.** Custom dimensions in the GA4 interface apply only to events received after
  registration and are not needed for BigQuery. Register `source` and `stage` as event-scoped dimensions only if
  the console reports will use them.
- **Debug traffic.** If DebugView traffic is filtered out of the export, use an isolated run with debug mode
  disabled (`adb shell setprop debug.firebase.analytics.app .none.`) for the export check.
