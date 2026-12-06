# Plan mutation failure recovery

Reproduced in controlled tests on December 5, 2026, on `feat/multi-certification-foundation` at `db93adaeaebd0460fa0e6e3e9fd2cb5d67606ca9`.

## User impact

A plan adjustment can be saved on the server even when the request returns HTTP 500. Ordinary Android adjustment keeps the old local rows, persists the plan as `Ready`, and offers Retry. The learner can submit another edit, but the server rejects the stale rows with `409 PLAN_CONFLICT`. Only then does the app enable Reload. The reproduction showed an extra failed edit before the learner could reconcile the plan. The stale request did not overwrite the saved change.

## Backend behavior

| Fault injected during `POST /api/v1/schedules/adjust` | Response | Stored result |
| --- | --- | --- |
| Provider failure or missing provider configuration before `StudyPlanStore.update` | `502` or `503 UPSTREAM_ERROR` | The update was never called. Rows, metadata, and revision stayed the same. |
| Failure before CSV replacement in `update` | `500 STORAGE_ERROR` | The original plan stayed intact. |
| CSV replacement followed by an injected exception in `update` | `500 STORAGE_ERROR` | The new rows were already visible. This fault was simulated by calling the real replacement and then throwing. |
| Failure while building the ordinary manual-move response after `update` returned | `500 INTERNAL_ERROR` | The changed revision was already saved. |
| Exam-date batch failure in `update_with_context` | `500 STORAGE_ERROR` | Before the commit record was published, the original plan survived. After publication, the next access completed or confirmed the write. Readback returned the new rows and exam date together. |

A `500 STORAGE_ERROR` can therefore describe either an unchanged plan or a change that has committed or will complete on the next access. The observed `502` and `503 UPSTREAM_ERROR` responses came from faults with a verified prewrite origin. An HTTP status alone does not establish the write outcome.

## Android behavior

| Mutation workflow | Tested `500 STORAGE_ERROR` / `500 INTERNAL_ERROR` | Tested prewrite `502` / `503 UPSTREAM_ERROR` |
| --- | --- | --- |
| Ordinary adjustment and calendar moves sent through a batch request | `Ready`. Retry and edits remain available. Reload is unavailable. | Same |
| Reassessment commit, remaining-study adjustment, whole-plan replan, exam-date change, and batch session deletion | `ReloadRequired`. The app blocks edits until explicit reload. | Same |

Existing ordinary-adjustment tests explicitly expect retry on generic server failures. The gap is that those failures include cases where publication already took place. The calendar move also shows why the backend endpoint or batch request format is insufficient to predict the client recovery behavior.

## Reproduction and evidence

1. Use a disposable backend plan store and seed a saved plan with at least two study rows. Submit a valid manual move. For the ordinary postwrite case, let `update` finish and inject an exception in `_manual_summary`. For the context case, submit a batch that changes the exam date and moves a row, then fail a file replacement after the commit record is published. Assert HTTP 500, followed by HTTP 409 for an edit using the original rows or revision. Read back the plan and verify the first change is present.
2. In Android LiveDebug JVM tests, load an equivalent saved plan and run an ordinary adjustment through `LiveAdjustmentRepository` against a localhost mock server. Return `500 STORAGE_ERROR` for the first POST, `409 PLAN_CONFLICT` for the stale POST, and the updated rows for the filtered GET. Assert that the first response leaves the old rows editable and that the second POST actually sends them. After the conflict, assert that the app requires reload and the GET adopts the updated rows.
3. Pass the same error envelopes through the production decoder into reassessment, remaining-study, exam-date, and batch session-edit test doubles. Assert that the old rows are retained, the persisted state is `ReloadRequired`, and edits are blocked before a reload. Keep `502` and `503 UPSTREAM_ERROR` as prewrite controls.

| Check | Result |
| --- | --- |
| Python `unittest` with the store, plan-update, remaining-study, reassessment, and upstream-error suites | 176 passed, including 5 temporary characterization tests |
| Gradle `:app:testLiveDebugUnitTest` with the related ViewModel, persistence, error-mapping, and adjustment-screen-mode suites | 224 passed, including 6 temporary characterization tests |

The characterization tests ran from an isolated export of the recorded revision. They used temporary plan storage, mocks, and loopback HTTP. There was no emulator, beta, or production run. The temporary tests were outside the repository.

## Proposed correction

Use one recovery rule for saved-plan mutations. When the write outcome is unknown, persist `ReloadRequired`, offer Reload immediately, and require a fresh edit after reconciliation. Preserve retry for API responses that explicitly identify a prewrite rejection. Retain the API error code in the Android decoder so the rule can distinguish a known rejection from an ambiguous server response. Keep the existing revision checks and scheduling behavior.
