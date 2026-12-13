# Frontend

Android app for the License Planner MVP (Kotlin, Jetpack Compose, single `:app`
module, minSdk 26, target SDK 36).

Live supports 컴퓨터활용능력 2급 필기, 공인중개사 1차 and 주택관리사보 1차.
Demo supports 컴퓨터활용능력 2급 필기.

**Shared visual style.** Information screens use a light gray background and
white 20dp cards without decorative borders (the selected soft-card style).
Selection, validation and conflict outlines retain their semantic roles. Shared
brand/disabled colors and dimensions live in `ui/theme/UiStyle.kt`. Screen toolbars
use 19sp titles, regular page headings 24sp, and regular action labels 14sp;
calendar cells and compact move controls retain their denser sizing. Close actions
use the same vector glyph as other navigation icons. Default Material controls
use the app's green action color instead of black, while study-status colors
remain independently configurable.
Calendar previews share 18sp titles, 11sp supporting text, 13sp action labels,
18dp horizontal insets, 40dp action buttons and 8dp spacing above and below actions.
Outside-period shading rounds the exposed edges in year, month, week and day
views. Drawer cards show D-N, D-DAY or 시험 종료; exact exam dates remain in details.

**Interaction conventions.** Committing actions name their outcome: 이동하기 for
moving a session, 적용하기 for reviewed changes, 저장하기 for reports and names,
and 변경하기 for a direct exam-date change. Acknowledgements can still use 확인.
The today dialog stages reports until 저장하기; detail reporting retains immediate
save. Session creation locks its editable fields as well as its submit/dismiss
actions while saving. Disabled action text inherits the button's disabled color.
Search explicitly covers the full period of visible plans, reports its result
count and phone-calendar read window, supports clearing its query, and dismisses
the keyboard on search or result selection.
Choosing a different calendar view explicitly (drawer or week/day zoom) abandons
an uncommitted drag proposal. Paging within the current view and the guided
month-to-day time-review action preserve their existing move flow.
Expanded move sheets place destination restrictions, overlaps and request errors
in one status slot immediately below the destination date, above the time
comparison. The action footer stays fixed and contains no duplicate warning.

**Plan-change review.** Remaining-study, exam-date and diagnostic revisions show
topic allocation bars (before, after and signed difference) before opening the
calendar preview in week view. The preview scrolls to the first revised session;
only its final Apply action adopts the proposed rows. Demo remaining-study
replanning uses the same review flow with local calculation and storage.
The plan detail's 시험일 수정 action is available in both flavors. Demo changes
save on this device; when unfinished study falls after an earlier exam, a local
preview keeps other visible plans/phone intervals clear before final Apply.
Cancelling that preview preserves the original exam and schedules. An infeasible
placement explains the shortage without changing the plan.

**Calendar home.** The app opens on today's month.
Study chips use white backgrounds with status-colored text and borders. Their
recorded percentage fills from the right in a 24%-opacity tint, animated over
240 ms; done is full, missed/unreported are empty. Past records use darker ink.
Phone-calendar entries retain their diagonal stripes and conflicts retain badges.
Year, month, week and day calendars keep today through the latest visible plan's
exam date in full color, inclusive. Other dates have a gray overlay and reduced
saturation even outside move mode; the treatment does not block interaction.
While a session move is open, all views instead use that session's plan exam
date (including a proposed exam date in a plan-change preview). Confirming or
cancelling the move restores the latest visible plan's exam as the boundary.
Confirming a month-view date move always asks whether to adjust its time in day
view. Overlaps (including the same plan) and outside-window conditions add context
to that same prompt, without changing the flow.
Accepting opens day view without submitting a move; finishing or cancelling
that adjustment keeps the same date in normal day view. The prompt's 날짜만 이동
action instead saves the selected date with the session's original time and stays
in month view; Cancel or dismissing the backdrop keeps the unsaved date preview.
The conflict day editor stages every draggable study session on that date,
including other plans. Each drop updates its local draft and stays in day view;
staged sessions blink in their normal lanes. Only the bottom Confirm applies the
collection, while Cancel (or Back) discards it. Both leave the same date in day view. Same-plan
overlaps must be resolved; outside-window and other-plan/calendar overlaps require
explicit consent. Demo changes use one local write; live changes use one revisioned
batch per affected plan and report any partially applied result on failure.
Calendar bottom modes share one persistent surface, bottom inset and height
transition. Its content is remeasured throughout resizing. Move previews have
bottom-anchored actions and a frame-anchored handle with the same top inset in
month, week and day views. The minimal dropped state shows just the handle and
actions; expanding goes directly to details, with an extra tall stage in month
view. The old intermediate heading-only stage is removed. A collision warning
appears under the date; the old session/original-date subtitle and ordinary
above-button guidance are hidden after dropping. Saving and error notices remain.
The month day's detail sheet starts fully hidden. Tap a date or swipe upward on
the calendar to open it; drag the detail sheet downward or tap empty calendar
space to hide it again.
The sheet has no separate handle. Its list scrolls normally, and pulling down
after reaching the top dismisses the sheet.
The combined overview also has no handle and closes with a downward drag and
a smooth height/fade transition. While either sheet is open, swiping down on
the month calendar closes it too.
When the day sheet or combined overview opens, month entries fade their titles and
shrink into thin colored bars. Each date reserves space for its exam label and
the +N개 더 overflow message, then fits up to five bars (three normal chips) into
the remaining height. Closing the sheet smoothly restores the normal chips.
The bottom-right + rotates into X and expands quick-action icons to its left:
plan creation, session creation, combined study overview and 오늘의 일정 (plus
resume when a draft exists). X, Back or a tap outside the bar folds the menu.
Today's schedule is a dedicated icon rather than a dropdown item.
These actions are shown in month, week and day views; year view hides the whole
action bar. The overview button opens the same animated bottom sheet in all
three views, and dragging down on the calendar can dismiss it.
Once plans finish loading, 오늘의 일정 opens automatically for the app session.
Closing it keeps it closed across rotation and navigation; the + menu can reopen it.
Starting the app again after ending its process opens it again, including on days without sessions.
The plan drawer switches
among year, month, week and day, opens a plan or 저장된 계획, and shows each
plan's exam date with D-N or D-DAY until the exam passes. A plan's switch hides
its sessions from the calendar and search, and its exam date from the calendar.
Visibility is local to the demo flavor or live API URL. New plans are visible by default. If the
setting cannot be read, all plans are visible. A failed write leaves the
current on-screen choice in effect for the process.

Use the toolbar or swipe an empty part of the calendar to page. Weeks run from
Sunday to Saturday, as in the month grid and calendar-prototype.

Opening a plan from the drawer or the saved-plan list shows its detail: preparation
start and exam date with D-N, overall progress against the expected progress
(the share of minutes scheduled up to today; unreported sessions count as 0%),
counts by report status, time per topic, and the collapsible session list. A
status filters the list; a session opens its week outlined, with a button back
to the detail. Topics open their own progress and sessions. 주별 일정 · 계획 관리
is gone; plan management offers 이 계획 다시 만들기 and 입력 바꿔 새 계획 만들기 for every saved plan. The drawer marks a
plan that is behind with a red dot.

Progress counts work rather than rows. A session's workload is its scheduled
minutes less the minutes that follow-up sessions took over, and its credit is its
reported percent of its scheduled minutes, at most its workload; unreported counts
as 0%. When a session leaves the plan because a remaining-study re-plan, a reload,
an adjustment, an exam-date change or a deletion replaced it, the whole minutes it
had credited stay in the plan's, the topic's and the expected progress as carried
minutes, so a 60-minute session at 50% still counts 30 of 60 minutes after its
rest is placed again under a new ID. Credit rounds down to whole minutes only when
a session leaves, and the unfinished rest takes the fraction: a 61-minute session
at 50% shows 50% while it is in the plan and 49% (30 of 61) after it is replaced;
sessions still in the plan are not rounded. A topic whose only work was carried is
listed after the current topics. Deleting a session that has a report keeps its
credited minutes and drops the unfinished rest; deleting an unreported or 못 했어요
session drops its workload, since the learner chose not to study it.

Below the preparation/exam dates, the detail shows 최근 자가 진단 결과 as a
line chart of the seven latest scores, oldest to newest. Each point opens its
original numbered attempt; 자세히 보기 opens 전체 진단 기록, newest first.
Empty histories show an explanation and disable that link. Each plan keeps its
own records. Completing every quiz answer saves a record locally, independently
of whether the learner previews, cancels or applies schedule changes. Saving
blocks further actions; a failure offers a local retry, without adding another
record or sending a schedule update. Applying a later revision retains that same
record rather than adding it again. Every saved attempt opens a
read-only page with the date and score, each topic as 처음 진단 N% → 이번 진단 M%
(기록 없음 where the first diagnostic did not cover the topic), and every question
as it was shown with its options, the chosen and correct answers and the
explanation. Records from a demo plan carry 예시 기록. Viewing a record sends no
request and changes nothing.

전체 학습 현황 in the drawer opens a page that sums progress, the expected line,
assigned and credited time, completed sessions and the status counts of the plans
shown on the calendar (plans hidden by their switch are left out), above a
time-ordered list of their sessions that a status narrows and a session opens in
its week. On month, week and day views a round button opens a sheet in place of the day
agenda with the same combined progress and counts. Dragging the sheet or calendar
down, the button and Back close it, and 전체 학습 현황 열기 opens the page. With no plan
shown both say so.

The detail's ✎ renames the plan (1–40 characters, kept only on this device;
clearing it restores 계획 N) and 🗑 deletes it: the plan disappears from the
calendar with 실행 취소 for 8 s, and only then is it deleted from the server and
this device. A failed deletion shows the plan again with the reason.

수정 next to the exam date changes it (live plans only). A study session that
ends after the new date and has no remaining minutes (done, or taken over by a
linked follow-up) stays where it is, also after the exam. When no other session
ends after the new date the exam date is saved at once; otherwise the server
places those sessions again before the new date (`remaining_preview`), each with
its remaining minutes (partly keeps only its rest, missed and unreported count in
full), and the calendar shows the unsaved proposal, blinking, with the before and
after exam dates. The kept sessions are named by `keep_after_exam_ids` on the
saving `batch`, and while any stay, the preview and the result dialog say 「남은
공부 시간이 없는 일정은 시험일 뒤에 있어도 그대로 둬요.」 적용하기
saves the exam date and the placements together (`batch`). Both requests carry
the plan's current server revision, read first from `GET /study-plans`; when the
stored rows differ from the rows shown, nothing is sent. 적용하기 also checks
that the placed sessions, their minutes and the kept sessions are still the ones
previewed; if a report or follow-up changed meanwhile, nothing is sent and the
date must be previewed again. The preview of 남은 진행도로 일정 다시 짜기 is
checked the same way.

남은 진행도로 일정 다시 짜기 on a live plan's detail uses the same preview: it
places every session's remaining study (unreported counts as not done, partly
keeps only its rest, done stays) again from now until the exam, shows the
proposal on the calendar and saves it with 적용하기. Demo plans keep the
previous remaining-study screen. Each session the server places again takes a new
ID, so the credited minutes of the sessions it replaces stay in progress as carried
minutes.

공부 시간 바꾸기 on a live plan's detail changes the plan's weekly study times
(demo plans do not offer it). The editor opens with the plan's current times in
the half-hour grid, with 분 단위로 직접 입력하기 for exact minutes, and names
weeks that have their own times: those keep them and are sent back unchanged.
Only future sessions that no longer lie inside one effective window and still
have remaining study are placed again, each with its remaining minutes; done,
past, started and still-fitting sessions stay where they are, and added study
time is not filled (use 남은 진행도로 일정 다시 짜기 for that). When none is
affected the new times are saved at once with one `batch`; otherwise
`remaining_preview` carries the new `weekly_availability` and
`availability_overrides`, the calendar shows the unsaved proposal, and 적용하기
saves the times and placements together. Before either request the app compares
the stored rows, exam date and study times with its own copy; a difference
requires 다시 불러오기 and sends nothing. A returned `availability_snapshot` that
is missing or differs from the sent times is an invalid response: the old times
stay until the plan is reloaded. After a successful save the plan's stored times
are the new ones, so later adjustment, remaining-study and reassessment requests
send them. 다시 불러오기 adopts the server's stored exam date and study times
together with its rows, which also closes the gap after a timed-out exam-date
change. A readback without them keeps the local ones only when no exam-date or
study-time change had an uncertain outcome; otherwise the plan must be recreated.
The change adds no evaluator telemetry event.

`+` → 오늘의 일정 lists today's exam dates and entries; a study session's slider
(or 못 했어요 / 일부 / 다 했어요) records its progress on release through the same
local save as 공부 기록하기.

`+` → 학습 일정 추가 adds one study session to a plan: plan, topic (one of
the plan's or typed), date, start and length. A time outside the study windows or
over another calendar entry asks first (그래도 추가). 이 학습 일정 삭제 on a
session's detail hides it at once with 실행 취소 for 8 s; only after that is the
deletion sent, so undo needs no request and keeps the session's ID and report.
Both use the revisioned `batch` mode (`additions`, `deletions`).
For UI review, demo plans also offer 학습 일정 추가. Demo additions are validated
and saved on this device only, without calling the server or the live batch endpoint.
Demo sessions can also be deleted locally, with the same 8-second 실행 취소 window
that restores the unchanged session and its report. Demo follow-up creation remains unavailable.

Long-press a study session of an adjustable plan and drag it to move it; an
unreported session can be picked up on today's date or later, even after its
start time, and a reported one (done, partly or missed) at any time. Month view proposes the date under the finger and keeps the time; week and day
views move it in 15-minute steps from its own time, also across days. Resting
in a side zone for 0.8 s pages the calendar. The session blinks at its proposed
place while the bottom sheet shows the target date, the before and after times,
the date's entries in month view and cancel/confirm. Confirm is unavailable for
a date before today (except moving a reported historical session within its own date), before the preparation start,
ending after the exam date or overlapping another study session of the plan. A
reported historical session moves only within its own date: other dates are dimmed in month
view and refused with 「지난 날짜에 기록한 일정은 같은 날 안에서만 옮길 수 있어요.」, and on its
own date it may go to an earlier time that has already passed. Confirming sends
the move through the same chosen-time flow as 시간 직접 옮기기, including the
calendar overlap review and the one-time outside-window question; the sheet shows
its progress. The destination and the source are checked again at the moment of
sending: a permitted destination earlier than the current minute is sent as one
`batch` `moves` entry instead of the manual request. An unreported source that
has become yesterday's session while reviewing must be recorded first.
When a confirmed move changes a recorded session's date to tomorrow or later,
that session becomes unreported (미확인), rather than an explicit 0% report.
Same-date time changes and other sessions keep their reports. Previews,
cancellation and rejected moves do not clear records; verified reload after an
uncertain move uses the same rule. This applies to both Demo and Live and is
persisted with the accepted rows, without a server API change.
Before confirming a move that would clear reports, a dialog explains that future
sessions cannot be reported and moving resets the recorded progress to 미확인.
취소 (including Back/outside dismissal) keeps the proposal and reports; only
초기화하고 이동하기 proceeds to the existing move/overlap flow. Single calendar
moves, date-only moves, day-edit batches, conflict-batch confirmation and the
chosen-time editor use the same notice. Consent is tied to the source records,
destinations and current date, and is cleared when the move is cancelled.
If that move would cut a longer study block so that a future block falls under
30 minutes, 「30분보다 짧아지는 일정이 생겨요.」 lists each interval before anything
is saved or sent; 옮기기 sends one `batch` with exactly that list as
`confirm_shortened_sessions`, 취소 sends and saves nothing. 자동 수정하기 on the
calendar suggests a time for a reported historical session only on its own date, including a
time that has passed, and reads phone events from the day before so an event
crossing midnight is respected. In month view,
tap a date or swipe up on the calendar to see its sessions below the grid.
Drag the sheet or calendar down to close it, and swipe across the sheet to page by day. Study entries show report
status, with `!` on sessions with a current calendar conflict notice. 시험일
marks an exam date. Use `?` for the legend and gestures. Back from a detail
keeps the calendar view, date, sheet and scroll position. A new app process
starts on today's month.

With calendar read permission already granted, phone events appear in gray
stripes and open read-only. Search matches topics across all dates for visible
plans and phone titles within the range shown under the search box. The app
reads the displayed year in year view and the displayed and neighboring
periods in other views. The drawer explains when phone events are unavailable.
Phone titles are held in memory for display, kept out of saved data, logs and
requests, and cleared on permission loss or a failed read. Busy-time reads
continue to use timing data only.

**Creation.** Use `+` or the drawer's 학습 계획 생성. The `+` menu adds
이어서 만들기 for an explicitly saved draft. The screens follow calendar-prototype's
three stages (자격증 선택, 진단 평가, 시간·날짜 설정), with back and × in the
toolbar: select 컴퓨터활용능력 2급 → choose current level and answer example
questions → see the result → enter preparation start and exam dates → paint the
weekly study time on the half-hour grid (a stroke from an empty cell paints, from
a painted cell erases; a stroke changes only the windows it touches, so minute-exact
windows elsewhere in the day stay as entered; drag the hour rail to scroll; 실행 취소
restores the exact earlier windows for 6 s and disappears when the week, its
source or the edited week changes or the day is edited another way;
분 단위로 직접 입력하기 opens the exact window editor) with optional
per-week changes (see [Study availability](#study-availability)) → generate a
plan. After the generated plan is saved, 학습 계획 요약 shows the total study
time and the breakdown by topic. Tap 일정 미리보기 to open the calendar week of
the first study session. The new plan's sessions blink on the calendar above
the 새 학습 계획 미리보기 panel. 확정 keeps the plan and returns to the calendar.
이전 단계 or Android Back returns to the summary.

From 학습 계획 요약, tap 이전 단계 and then 삭제하고 돌아가기 to delete the
generated plan (from the server and device in live mode, or from the device in
demo mode) and return to 선호 시간 설정. The certification, assessment results,
dates, and availability are preserved in the editing form without writing a
draft. The dialog's 취소 keeps the plan and returns to the summary. If deletion
fails or cannot be confirmed, the dialog shows the error. The drawer and 저장된
계획 open the plan detail.
Adjustment starts there:
일정 조정하기 → 일정 조정 → mark one missed study session → see the updated
plan, or move that session to a time you choose (시간 직접 옮기기); Back returns
to the plan view. See [Plan adjustment](#plan-adjustment).
Calendar reviews can also lead to a single-session move, opened in 일정 조정
above the current screen (Back returns there), or a confirmed
replacement of the selected plan. See [Calendar conflict review](#calendar-conflict-review).
A study session's page follows calendar-prototype: plan and topic with its
status, a card with the date and time (날짜·시간 수정 and 자동으로 옮기기 open
a timed move in week view, scrolled to the selected or proposed time, while the session can still move), the progress bar and 얼마나
학습했나요? choices, which save the report at once, and 🗑 in the toolbar.
After 일부 했어요 or 못 했어요 on a live plan, 남은 N분 이어서 공부하기 opens
학습 일정 추가 prefilled with the topic, the remaining minutes and the first free
time; the original session and its report stay, and the minutes added (at most
the remaining ones) count as taken over from that session, and any minutes beyond
that are new work. The
offer after saving a report (see [Remaining study re-planning](#remaining-study-re-planning))
is a different flow that replaces the session.
Open a study session from the calendar or search to see its plan, topic, time,
duration, and report. 공부 기록하기 uses the same editor as the plan view.
Future unreported sessions show their record-from date. After an eligible
report is saved, 나중에 or cancelling the follow-up returns to session detail.
Finishing a follow-up also shows the added session's date and time there. Back
to search restores the query and list position. See [Study reports](#study-reports).

**Plan view (내 계획).** Below the heading, any demo disclosure, calendar notices
and save alert, the week picker is followed by that week's totals
(「공부 일정 N개 · D」: its study sessions and their summed durations, not counting
existing schedules), the 일별 공부 시간 chart when shown, and all seven dates.
A date without sessions is a single muted 「일정 없음」 row. The full 계획 요약
follows Sunday (or the no-rows message) and precedes the unchanged footer
actions, including calendar export of the whole plan.

The plan view can expand 「주제별 공부 시간」 to show total minutes per topic
across all weeks. Example-question results list each answer as correct, wrong
or 모르겠음, with the chosen and correct answers for each missed question.

Cancelling generation stops the app from waiting; the live server may still finish and store that plan in shared storage, where it is not shown in the app.

**Exam-date change (demo):** when the demo planner shows the insufficient-time
warning, “시험 일정 바꾸기” opens an editor with only the exam date. Confirming a
changed date recalculates straight away and shows a fresh warning or the plan; the
assessment answers and study windows are kept, so there is no need to retake the
example questions or re-enter availability. The original setup screen is unchanged.
Back (or an unchanged date) returns to the warning and discards the unconfirmed
date.

**Scope:** written exam (필기) only; practical exam (실기) is not included. The
assessment shows the backend's configured onboarding selection: 18 questions
sampling both written subjects (컴퓨터 일반 and 스프레드시트 일반, nine each).
They are authored examples, not official exam questions or a validated
diagnostic. Questions the backend stores outside that selection are never
shown, so adding them needs no app change or new APK while the selection stays
the same. The live app rejects a question response (error with retry, inputs
kept) when an item has fewer than two normal choices besides 모르겠음, a reserved
`UNKNOWN` key is misused, or the total possible score is not finite, matching
the backend's checks. Routine study check-ins using further questions are not
implemented.

## Iteration 4 source status

- `feat/iteration-4-week-1` has per-day multi-window editing, weekly overrides,
  local drafts and study reports, accepted move and save feedback, and calendar
  conflict review, notices and per-occurrence keep decisions.
- The HE fixes from `fix/iter4-p8-he-issues` are merged into it: contextual
  help, error details, generation Back confirmation, day-by-day
  available/assigned time, and a link from an adjustment's original position to
  its destination. The HE branch's review rounds were not merged.
- The topic budgets from `feat/p10-topic-budget` are merged. Diagnosed live
  plans use free time in continuous stretches of at least 30 minutes; with six
  or more study dates the backend keeps recovery time and a final review (P9,
  see [P9 v2 results](../docs/iter5-plan-quality/P9_V2_RESULTS.md)). The backend sets each date's total and splits it across
  topics by score. The demo planner fills every such free minute locally. Android displays the
  returned study rows through the existing plan screen.
- **Remaining study re-plan.** The [backend batch endpoint](../backend/FRONTEND_INTEGRATION_GUIDE.md#remaining-work-re-planning)
  is implemented on this branch. The Android flow is available for new and
  reopened plans. Its review shows scheduled minutes, progress and remaining
  minutes before confirmation. Done rows contribute zero. Missed and unreported
  rows contribute their scheduled duration. A partly completed 60-minute row
  reported at 40% contributes 36 minutes. A reported positive remainder
  gets a fresh row ID, with its prior report kept locally under the original
  ID. Placement uses the plan's saved calendar intervals and preserves all
  existing phone events. The UI distinguishes local save retry from
  reloading an uncertain live outcome.

[Iteration 4 Figma screens](https://www.figma.com/design/bBGUci8yPyPwFP6dHnUszW/License-Planner?node-id=2318-3690)
cover drafts, availability, study reports and HE behavior. See also
[calendar review states](https://www.figma.com/design/bBGUci8yPyPwFP6dHnUszW/License-Planner?node-id=2318-3850)
and the [remaining-work states](https://www.figma.com/design/bBGUci8yPyPwFP6dHnUszW/License-Planner?node-id=2318-3984).

## Build and run

Open this `frontend/` directory (not the repository root) in Android Studio and
let Gradle sync. Pick a build variant: `demoDebug` (default) or `liveDebug`.

The checked-in Gradle daemon requests Java 25
(`gradle/gradle-daemon-jvm.properties`).
This also makes Windows JVM tests use Java 25: the earlier Java 17 runtime
failed to replace existing files in the AndroidX `AtomicFile` persistence tests.
From the command line, using Android Studio's bundled Java runtime:

```bash
cd frontend
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew assembleDemoDebug assembleLiveDebug           # APKs in app/build/outputs/apk/
./gradlew testDemoDebugUnitTest testLiveDebugUnitTest   # unit tests
./gradlew installDemoDebug                              # install on a running emulator
```

## Checks

For local editing, use the [local testing workflow](../docs/testing-workflow.md)
for task-specific JVM filters, incremental/fresh execution, focused Compose
methods and evidence reuse. Its [bounded local comparison](../docs/testing-workflow.md#bounded-local-daemon-comparison)
supports `--daemon` for local recipes on the measured toolchain (five JVM tests;
later medians 1.279 s reused versus 4.655 s fresh). This is one class on one
host with a warmed daemon, not a full-build, Compose or CI speed claim. Keep
`--no-daemon` as the fallback and preserve existing named-change commands and
all required full gates/device recipes.

The commands below reproduce CI; the local recipes do not replace them.
CI runs these in order (Android SDK platform 36 and build-tools 36.0.0,
Python 3.14). Both `ci.yml` and the signed-release workflow provision Java 25,
matching the checked-in Gradle daemon criteria:

```bash
# from frontend/
bash ./gradlew --no-daemon testDemoDebugUnitTest testLiveDebugUnitTest

# from the repository root; uses the request exported by the unit tests above
python frontend/contract_checks/verify_request.py --backend-ref HEAD \
    --request frontend/app/build/contract-check/study-plan-request.json
# offline tests of the check itself (counts, extraction allowlist, failures)
python -m unittest discover -s frontend/contract_checks -p 'test_*.py'

# from frontend/
bash ./gradlew --no-daemon createDemoDebugUnitTestCoverageReport createLiveDebugUnitTestCoverageReport
bash ./gradlew --no-daemon assembleDemoDebug assembleLiveDebug lintDemoDebug lintLiveDebug
```

Debug builds enable JVM unit-test coverage. JaCoCo HTML and `report.xml` are
written to `app/build/reports/coverage/test/demo/debug/` and
`app/build/reports/coverage/test/live/debug/`. Each covers `main` plus that
flavor's and `debug` source sets, including Compose UI code that JVM tests do
not run; AGP leaves generated `R` and `BuildConfig` classes out. Coverage
measures JVM tests only, not on-device or instrumentation tests.

CI uploads the unit-test results, lint reports, and both coverage reports as the
`android-reports` artifact, and the two debug APKs as `android-debug-apks` when
the job succeeds; both are kept 7 days. No minimum coverage is enforced.

Gradle may report test tasks as `UP-TO-DATE` and skip them when nothing
changed; CI starts from a fresh checkout, so its tests always run.

### Demo Compose UI tests

`app/src/androidTestDemo/.../ui/SmokeFlowUiTest.kt` mounts the real navigation,
screens and ViewModel in a standard Compose test activity, using production demo
repositories, a test-owned AtomicFile store, and injected calendar readers and
writers. The smoke tests exercise three user outcomes through test tags,
accessibility descriptions and action labels.

- Launching shows the empty calendar home.
- Leaving creation saves a draft that the home menu offers to resume.
- Hiding a plan in the plan list removes its sessions from the calendar, and the
  choice survives a relaunch.

JVM tests cover draft state and evaluator diagnostics behavior. The live fixture
tests below cover plan generation, adjustment and persistence through the API.

Before installing or running connected tests, use `adb devices -l` and confirm
exactly one attached, disposable API 35 AVD (the CI baseline). The current
Espresso dependency fails input-injection initialization on the local API 37 image.
Extra, offline, unauthorized or physical devices block this procedure. Connected tasks may replace/uninstall packages;
never use a device containing a user's app installation. Then run from `frontend/`:

```bash
export ANDROID_SERIAL=<disposable-emulator-serial>
bash ./gradlew --no-daemon :app:connectedDemoDebugAndroidTest --console=plain \
  -Pandroid.testInstrumentationRunnerArguments.class=com.swpp.licenseplanner.ui.SmokeFlowUiTest \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

The host grants calendar permission on the disposable emulator and supplies
synthetic read and write outcomes; it needs no backend, model, calendar account
or real events. Fixed dates, clocks, locale and timezone make cases repeatable. It
bypasses `MainActivity.Factory`, so it does not verify production activity wiring,
process death or physical-device behavior.

The leave-installed option retains only these disposable test packages so private
diagnostics can be pulled after Gradle finishes; stop/delete the throwaway AVD after
collecting evidence. Do not enable it on a user device.

For one case, append `#<methodName>` to the class filter. In Android Studio select
`demoDebug` and run this class under `app/src/androidTestDemo` as instrumented tests
on the disposable AVD. The class is absent from live instrumentation. The shared
`CalendarProviderIntegrationTest` remains separate; the class filter above excludes
it and avoids its real provider operations.

Demo XML results are under `app/build/outputs/androidTest-results/connected/debug/flavors/demo/`
and HTML reports under `app/build/reports/androidTests/connected/debug/flavors/demo/`.
On assertion failure, the test writes a semantics tree and screenshot to the demo
app's private `files/compose-ui-diagnostics/<method>/failure.{txt,png}`. Pull
only this test-owned directory before any uninstall, from `frontend/`:

```bash
mkdir -p app/build/compose-ui-diagnostics
adb -s "$ANDROID_SERIAL" exec-out run-as com.swpp.licenseplanner.demo \
  tar -C files/compose-ui-diagnostics -cf - . | tar -xf - -C app/build/compose-ui-diagnostics
```

The existing gated `android-live-e2e` job runs this filtered demo suite and the live
suite on the same API 35 emulator, attempts both despite assertion failures, and
fails if either fails. Its always-run evidence upload preserves separate reports,
explicitly pulled UI diagnostics and fixture logs for seven days. A local pass
does not establish a hosted run; hosted execution remains unverified until observed.

The live HTTP cancellation contract has its own JVM tests.

### Live instrumentation test

`app/src/androidTestLive/.../data/LiveBackendE2eTest.kt` sits in the live flavor's
source set, so only `connectedLiveDebugAndroidTest` discovers this API test;
demo instrumentation contacts no server. It loads the 18 onboarding questions, submits all of them
(some answered 모르겠음), checks that the plan covers the topics of both written
subjects, verifies that a no-fit automatic move leaves the saved plan intact,
and confirms a one-time manual move outside the study windows. It checks the
chosen start, exam deadline and other rows, then reads the plan back by its
exact identity with the saved device credential. A separate credential cannot
read it. A second case generates a plan, deletes it through the app's ViewModel
and verifies its local and server copies are gone. The backend is
`backend/test_support/fixed_live_e2e_server.py`: the real API handler,
scheduler, adjustment loop and plan store with fixed model replies and no
OpenRouter access (see `backend/README.md`). Its default case,
`selected_onboarding_reviewed_topics`, is the synthetic complete-selection
trace this test needs. The synthetic `original_five_reviewed_topics` and
`mixed_reviewed_and_custom_questions` cases (selected with `--case-id`) cover
the original five questions and a reviewed-plus-custom request for backend
tests; this instrumentation test does not use them. Without that server the test
fails rather than skipping. Use a disposable emulator:

```bash
# from backend/
python test_support/fixed_live_e2e_server.py --host 127.0.0.1 --port 8000 --now 2026/10/19/00/00
# in another terminal
adb -s <test-device> reverse tcp:8000 tcp:8000
# from frontend/: live API test (shared provider tests require their own device setup)
bash ./gradlew --no-daemon connectedLiveDebugAndroidTest -PlicensePlanner.apiBaseUrl=http://127.0.0.1:8000/api/v1
```

For manual controlled-live checks on a disposable emulator (current dates,
study-time editing, manual moves), start the same fixture with
`--planning scripted` and the isolation options described in
`backend/README.md` (Fixed-response API fixture): `--storage-dir`,
`--profile-seed`, `--now`, `--request-log` and `--test-control`. It never
touches `backend/config/user_availability.json` or the real plan output, and
calls no model:

```bash
# from backend/
python test_support/fixed_live_e2e_server.py --host 127.0.0.1 --port 8000 --planning scripted \
  --storage-dir "$RUN/storage" --profile-seed "$RUN/seed.json" --now 2026/11/18/12/00 \
  --request-log "$RUN/requests.jsonl" --test-control "$RUN/control.json"
# in another terminal
adb -s <test-device> reverse tcp:8000 tcp:8000
# from frontend/
bash ./gradlew --no-daemon assembleLiveDebug -PlicensePlanner.apiBaseUrl=http://127.0.0.1:8000/api/v1
```

CI's `android-live-e2e` job preserves the `connectedLiveDebugAndroidTest` command above alongside the filtered demo
UI suite on an API 35 emulator. The live suite exercises repositories/API rather
than Compose screens. It supplies controlled integration evidence, not evidence
about the model or the deployed server.

## Flavors

| Flavor | Needs backend | Questions | Plans | Adjustment |
| --- | --- | --- | --- | --- |
| `demo` (default) | No | Bundled copy of the 18-question onboarding selection (both written subjects) | Local deterministic planner, labeled "demo" on every screen | Local rule, no network |
| `live` | Yes | `GET /certifications/computer_specialist_level_2/questions` | `POST /study-plans` (OpenRouter `openai/gpt-6-luna`, server-side) | `POST /schedules/adjust`; `GET /study-plans` only to reload the selected plan |

**Use `demo` for evaluation without a backend.** Its plans are a demonstration
calculation, not backend or AI output. Demo workload: it
fills free stretches of at least 30 continuous minutes inside the entered
windows and preparation period, outside imported busy rows. Adjacent topic
blocks form one session and can each be shorter than 30 minutes. It splits
those minutes across the topics on the
score screen in the backend's proportions: one reserved minute per topic, the
rest by weight `2 - score/100` with largest-remainder rounding. It then places
the weakest topic first in time order, splitting a topic only where a free
segment or its budget ends. It does not copy the backend's topic-order search or
boundary smoothing, so its rows can differ from a live plan's. The chosen level
does not change the amount. A perfect score keeps every topic and does not mean
mastery. When there are fewer free minutes than topics, the demo shows the topic
count and the free minutes and no partial plan. The live flavor never falls back to demo
data: on failure it shows an error with retry and keeps all inputs.

## Live backend

The live flavor connects to this repository's backend. Start it from `backend/`
with the project's Python environment and `OPENROUTER_API_KEY` configured in
the backend process environment or `backend/.env`:

```bash
conda activate swpp
cd backend
python api_server.py    # http://127.0.0.1:8000/api/v1; OPENROUTER_API_KEY on the backend
```

The app's default API URL is `http://10.0.2.2:8000/api/v1`, which reaches the
host machine from the Android Emulator. To use a different backend URL, build
the live variant with:

```bash
./gradlew assembleLiveDebug -PlicensePlanner.apiBaseUrl=http://127.0.0.1:8000/api/v1
```

For a USB-connected device, run `adb reverse tcp:8000 tcp:8000` and set the
build property to `http://127.0.0.1:8000/api/v1`. Debug builds allow cleartext
HTTP to `10.0.2.2`, `127.0.0.1`, `localhost`, and the legacy deployment host
`swpp26t02.147-46-242-174.sslip.io`. Release builds allow no cleartext HTTP;
the public API is `https://team2.swpp-2026-b.snu.ac.kr/api/v1`. API keys stay in the backend; the app never calls the
model provider directly. The live API contract is unchanged by the model choice.

The signed release APK for the public endpoint is built by the `Prod APK`
workflow; its artifact, signature check and installation are described in the
[deployment guide](../deploy/README.md#release-apk). Record the workflow run and
source commit with any result, since a local debug build is a different APK.

### Physical device against the public server

A live debug build can target the public server directly:

```bash
./gradlew :app:assembleLiveDebug -PlicensePlanner.apiBaseUrl=https://team2.swpp-2026-b.snu.ac.kr/api/v1 --no-daemon
adb install -r app/build/outputs/apk/live/debug/app-live-debug.apk
```

Never install a default live build (pointing at `10.0.2.2`) on a physical
device; it cannot reach a backend. A debug build is signed with the local debug
certificate, not the release certificate, so installing it over a release build
(or the reverse) fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Use a separate
test device or profile, or uninstall the old app only after accepting the loss of
its device-local plans. A server without device scoping is shared: plans created
there are visible to anyone who lists them. Check [the deployment
guide](../deploy/README.md) for whether the public server enforces device tokens
(see [Device credential](#device-credential)).

### Live release builds

Before packaging, `assembleLiveRelease` and `bundleLiveRelease` check
`licensePlanner.apiBaseUrl`. It must be an absolute `https://` URL with a host;
HTTP would be accepted only for a host that
`app/src/release/res/xml/network_security_config.xml` permits for cleartext,
and it currently permits none. Host case, port, and a trailing
slash do not matter. Any HTTPS host is accepted; the build does not contact it,
so passing does not prove that the server is reachable or its certificate valid.
The default emulator URL, `localhost`, the raw server IP, and every other HTTP URL
fail the build. Debug and demo builds are not checked.

```bash
./gradlew assembleLiveRelease -PlicensePlanner.apiBaseUrl=https://team2.swpp-2026-b.snu.ac.kr/api/v1
```

Release signing uses four properties: `licensePlanner.releaseStoreFile`,
`licensePlanner.releaseStorePassword`, `licensePlanner.releaseKeyAlias`, and
`licensePlanner.releaseKeyPassword`. With none of them set, the release is
unsigned: `app/build/outputs/apk/live/release/app-live-release-unsigned.apk`,
which cannot be installed as is and is not the evaluator APK. If any of them is
set, all four must be nonblank. Otherwise Gradle stops during configuration, for
every task, and names the missing or blank properties without printing their
values. Pass signing values only from a protected source such as CI secrets. The
`Prod APK` workflow requires all four secrets and verifies the APK signature.

**Version code.** `licensePlanner.versionCode` sets the packaged version code:
a whole number from 1 to 2100000000, defaulting to 1 when unset. `0`, `abc` and
other values stop the build before packaging and name the property. Android
installs an update in place only with the same application ID and signing
certificate and a higher code, so check the highest code already distributed
before building a candidate, and confirm the result with
`aapt2 dump badging <apk>`:

```bash
./gradlew assembleLiveRelease -PlicensePlanner.apiBaseUrl=https://team2.swpp-2026-b.snu.ac.kr/api/v1 -PlicensePlanner.versionCode=7
```

The `Prod APK` workflow passes `GITHUB_RUN_NUMBER` plus the repository variable
`LIVE_VERSION_CODE_FLOOR` (1 when unset); for example run 40 gives 41, or 110
with a floor of 70. A rerun keeps its run number and so its code, so start a new
run for a fix build. Before going back to workflow builds after distributing a
locally built APK, raise the floor to at least that APK's code. Keep the floor
unchanged while rerunning a workflow.

### Evaluator builds

`assembleLiveEvaluator` builds the only variant with opt-in Firebase
diagnostics, for Alpha/Beta testers. The variant uses the live application ID,
release signing, the release network policy and the same API URL check as
`assembleLiveRelease`. There is no demo evaluator. Its inputs are Gradle
properties:

- `licensePlanner.evaluatorFirebaseConfig`: path to the project's
  `google-services.json`, which must stay outside the checkout. The build reads
  it from that path and never copies it into the tree. `google-services.json`
  is ignored in Git.
- `licensePlanner.evaluatorPhase`: `alpha`, `beta` or `verify`, where `verify`
  goes with the separate verification project.
- `licensePlanner.evaluatorFeedbackUrl`: the HTTPS problem-report form. Required
  for `beta`; Alpha and verification builds may omit it. Include any parameter
  the form needs for prefilling (for a Google Form, the `viewform?usp=pp_url`
  link).
- `licensePlanner.evaluatorFeedbackBuildField` and
  `licensePlanner.evaluatorFeedbackDeviceField`: the form's field IDs (for a
  Google Form, `entry.<number>`) that receive the app version and build, and the
  phone model and Android version. Required for `beta`; letters, digits, `.`,
  `_` and `-` only.
- `licensePlanner.evaluatorQa`: optional, `true` or `false` (default). `true`
  adds `app/src/evaluatorQa/`, which puts QA crash and ANR triggers in the
  participation dialog for stability-report checks on a test phone. Omitted or
  `false`, the no-op `app/src/evaluatorDistribution/` is used instead. Builds
  distributed to testers must omit it. A QA build needs its own reserved version
  code, which must never be used for a distributed APK.

A missing, unreadable or in-checkout config, an unknown phase, a non-HTTPS form
URL, a Beta build without the form URL or either field ID, a field ID with other
characters, or an `evaluatorQa` value other than `true` or
`false` stops the build before packaging. The message
names the property and never prints the config's contents. Pass the
version-code and signing properties as for a live release:

```bash
./gradlew assembleLiveEvaluator \
  -PlicensePlanner.apiBaseUrl=https://team2.swpp-2026-b.snu.ac.kr/api/v1 \
  -PlicensePlanner.evaluatorFirebaseConfig=/path/outside/repo/google-services.json \
  -PlicensePlanner.evaluatorPhase=alpha -PlicensePlanner.versionCode=<allocated code>
```

Without the release key, `-PlicensePlanner.evaluatorDebugSigning=true` signs the evaluator
with the building machine's debug key instead (ignored when release signing is set). Such an APK
installs only as a fresh install: it cannot update a release-signed app, nor a debug APK signed
on another machine. Keep building later evaluator updates on the same machine so that its debug
key stays the same.

The Firebase Gradle plugins are applied only when an evaluator config is
supplied, and the SDKs are evaluator-only dependencies. Demo, live debug and
live release APKs therefore contain no Firebase classes, providers or collection
metadata. Build them without the evaluator properties. The evaluator manifest
starts with Analytics, advertising ID, SSAID, ad personalization and
Crashlytics collection off. It removes `AD_ID`, `ACCESS_ADSERVICES_AD_ID` and
`ACCESS_ADSERVICES_ATTRIBUTION` from the packaged manifest.

Evaluator builds add a `테스트 참여 및 피드백` button at the end of the calendar's side panel. Its
dialog holds the opt-in usage-diagnostics choice and any crash or ANR reports
waiting for `보내기` or `삭제`. Beta builds also offer `문제 신고`: the dialog
first shows the app version, build, phone model and Android version, which are
the only details passed on. `신고 양식 열기` then opens the form in the browser
with those values in the two configured fields. The tester reviews and submits
the form there; the app submits and records nothing. If no app can open the
form, the same details are shown as selectable text with `정보 복사`. Alpha and
verification builds have no `문제 신고`; Alpha problems go on the observer
sheet. The events, report query and export checks, including the automatic-move
and remaining-study measurements, are described in
[`docs/evaluator-telemetry-runbook.md`](../docs/evaluator-telemetry-runbook.md).
A Beta build looks like this:

```bash
./gradlew assembleLiveEvaluator \
  -PlicensePlanner.apiBaseUrl=https://team2.swpp-2026-b.snu.ac.kr/api/v1 \
  -PlicensePlanner.evaluatorFirebaseConfig=/path/outside/repo/google-services.json \
  -PlicensePlanner.evaluatorPhase=beta -PlicensePlanner.versionCode=<allocated code> \
  -PlicensePlanner.evaluatorFeedbackUrl='<form prefill URL>' \
  -PlicensePlanner.evaluatorFeedbackBuildField=entry.<build field> \
  -PlicensePlanner.evaluatorFeedbackDeviceField=entry.<device field>
```

Planning calls the model synchronously and can take tens of seconds (request timeout
120 s). The matching routes and JSON contract are documented in
[`backend/FRONTEND_INTEGRATION_GUIDE.md`](../backend/FRONTEND_INTEGRATION_GUIDE.md).

**Connections.** Every API request is sent with `Connection: close`, so each
exchange opens its own TCP connection. The backend (Python's default HTTP/1.0
request handler) closes the socket after every response without a `Connection`
header; reusing that socket shortly afterwards made an adjustment sent right
after another response fail before reaching the server, which the app then
had to treat as an unknown result. The extra connection per request is
acceptable for local use. Nothing else changed: there is still no automatic
retry, and a lost or timed-out adjustment still needs 최신 계획 불러오기 (see
[Plan adjustment](#plan-adjustment)).

### Device credential

The live build sends one installation credential with every API request:
`Authorization: Bearer <token>`, where the token is 32 random bytes from
`SecureRandom` written as 64 lowercase hexadecimal characters. It is created on
the first live API request after a fresh install, saved atomically (`AtomicFile`)
as its own file in the app's private no-backup directory, separate from the plan
snapshots, and reused for questions, generation, adjustment, remaining-work
re-planning and plan reload. It never appears in a URL, a JSON body, the error
details or logs. The token is read once per process under a lock, so concurrent
first requests share one durably saved value; a value that is not saved is never
sent. If the file cannot be read or saved, or holds anything but a valid token,
the request is not sent, the screen shows 이 기기의 서버 요청 정보를 준비하지
못했어요 …, and the saved plans stay viewable. The file is never overwritten in
that case.

The credential goes only to the configured API origin. A redirect to the same
origin keeps it; a redirect to a different scheme, host or port is stopped
before anything is sent there, so neither the token nor the request body
leaves the API origin. That failure uses the existing unknown-failure handling
(an adjustment then needs 최신 계획 불러오기), and nothing is retried automatically.

A device-scoped backend keeps each token's plans apart, so the server lists,
reads and adjusts only the plans created with this installation's token.

- **In-place update** (a newer APK installed over the old one with the same
  signature) keeps the token file and the local plan list. Plans saved before
  the server required a token stay viewable from the local copy; when reload or
  adjustment finds no matching server plan, the existing missing-plan handling
  applies.
- **Clearing app data or reinstalling** removes the token and the local plan
  list. The next launch creates a new token, which cannot reach the old token's
  server plans. No sign-in or recovery screen is offered.
- **Demo** reads no token and sends no request.
- **Testers** using scripts or `curl` against a device-scoped backend create
  their own random 64-character lowercase hex token per disposable client, keep
  it in memory, and send it only as the `Authorization` header. Do not copy an
  installation's token or record it in evidence. Cleartext HTTP lets a party on
  the network path observe and replay the token.

HTTP 429 `RATE_LIMITED` shows 요청이 너무 많아요. 잠시 후 다시 시도해 주세요.
and HTTP 401 `INVALID_DEVICE_TOKEN` shows 이 기기의 서버 요청을 확인할 수 없어요.
앱이 최신 버전인지 확인해 주세요. on question loading, generation, adjustment,
remaining-work re-planning and reload. Only those exact status/code pairs are
recognized; any other 401 or 429 keeps the generic wording. Inputs, rows and
selection are kept, nothing is retried automatically, a confirmed rejection adds
no reload requirement, and a rejected reload keeps the plan's existing reload
requirement without marking it missing. `Retry-After` is not used for a
scheduled retry.

### Validation errors

An HTTP 422 is shown in Korean, never as the backend's English text. The
backend's `error.message` stays in the error value for debugging but is not
displayed. Generation, question loading, adjustment and reload share one mapping
that recognizes only exact backend messages or tightly anchored patterns:

| Backend cause | Shown explanation |
| --- | --- |
| Invalid or missing `exam_date` / `preparation_start` | 시험일 (or 준비 시작일) 을 확인할 수 없어요 |
| `preparation_start must be before exam_date` | 준비 시작일은 시험일보다 빨라야 해요 |
| No study windows | 공부할 수 있는 시간이 등록되지 않았어요 |
| A weekday window with a bad time, reversed order, or overlap | The weekday in Korean (for example 수요일) and the problem |
| `NOT_ENOUGH_TIME:` with a current backend capacity sentence | 시험일 전까지 공부할 시간이 부족해요, plus the usable minutes and topic count. A zero-minute early check gives no topic count. |
| `NOT_ENOUGH_TIME:` with any other text | The same headline without numbers |
| Exactly `This saved plan has no stored exam date. Create a new plan before adjusting study sessions.` | 이 계획에는 시험일 정보가 저장되어 있지 않아요. / 홈의 '계획 생성'에서 새 계획을 만든 뒤 그 계획에서 조정해 주세요. |
| Assessment-results payload checks | 답안 정보를 서버에서 처리하지 못했어요, with a note that it does not mean a wrong answer |
| Anything else, including blank, technical, or path/trace text | 요청 정보를 확인하지 못했어요 |

The next step depends on the screen. On the generation error it points to
“입력 수정하기”. An adjustment or reload uses the selected plan's own saved
windows, so editing the form cannot change them; there the message says to go
back with 목록으로 and create a new plan with corrected input. Capacity numbers
are shown only when they agree with the backend sentence. No count is inferred
from the number of questions. Retry, reload and retained inputs, rows and
selection behave as before. 다시 시도 is always explicit, and none of these
messages claims that an unchanged retry fixes the input.

## Plan adjustment

Saved plans open in their plan view. Its **일정 조정하기** opens **일정 조정** for
the same plan, and Back returns to that plan view at the same week; 목록으로 in a
recovery state opens 저장된 계획. Select a study session to reveal its automatic
adjustment and manual-move actions. Remaining-study replanning, calendar export
and regeneration stay on the plan view; 일정 조정 offers only its 조정 안내 help.
Calendar conflicts are checked automatically when the app opens or returns to the
foreground with permission. Successful results show the conflict status and check
time. **캘린더 권한 허용** appears when access is missing, and **다시 확인** appears
when the calendar could not be read. Explicit recovery reports its outcome.


When automatic adjustment returns `NOT_ENOUGH_TIME`, live and demo show
「옮길 수 있는 시간이 없어요」 and direct the learner to 「시간 직접 옮기기」.
With entered windows, the no-fit footer also offers 「캘린더에서 빈 시간 찾기」.
This explicit action requests read permission if needed and lists up to three free
times on different dates. Starts are on whole 10-minute marks or directly after
a study row. Automatic moves and suggestions must form a continuous study
session of at least 30 minutes and must preserve the minimum for affected
future sessions. A manual move may form a shorter session. The usual band runs from the
earliest entered start to the latest entered end across the base and override
weeks, on any date. Times avoid other study rows, retained external rows and
eligible device-calendar occurrences, stay after preparation/current time and end
by the exam. With no entered windows, the search is hidden.

Each result says whether it lies outside the entered windows. Selecting a result
and tapping 「이번 한 번만 옮기기」 confirms that one-time exception when needed;
the entered windows and saved availability stay unchanged. The existing manual
move path re-reads the calendar and reviews new overlaps before sending one move.
「직접 시간 고르기」 opens ordinary manual selection, whose outside-window
confirmation still applies. Back returns to the no-fit card. Permission denial,
unreadable calendars and no free time have distinct messages and keep manual
movement available; no unchecked time is suggested. Search results are transient.
Remaining-study no-fit also offers calendar-free placement as described below.

Home offers 계획 생성 (the existing creation flow, with earlier inputs kept)
and 내 계획 (저장된 계획: a list of the plans generated and saved on this device,
each opening its plan view). The first
creation step (자격증) has a top-bar back arrow that, like system back, returns
home without sending a request or clearing the inputs. Each
successful generation adds one entry, numbered 계획 1, 계획 2, … even when dates
match. Editing the form or a failed generation never removes an entry. The app
never imports plans from the server; it reads the server's plan list only to
reload one plan it already has (see below).

**Saved-plan cards.** Each card in 저장된 계획 shows its number, the preparation
and exam dates, a summary of the inputs that produced it, and its study-session
count. The summary comes only from the plan's stored creation request, never its
adjusted rows: base study days and weekly time (주 4일 · 주 6시간 30분), then
캘린더 일정 N개 반영 when calendar events were applied and 주별 변경 N주 when weeks
were replaced. A base week without windows reads 기본 시간 없음 instead of 주 0일.
Older saved collections show the same summary, and listing them rewrites nothing.
The summary wraps at large text sizes, and the whole card remains one tap target.

**Making a new plan from a plan's inputs.** Every saved plan offers
입력 바꿔 새 계획 만들기, including after process death, another generation, or
creation-form edits. This reads that plan's stored request rather than the
current form or its adjusted schedule rows: certification, self-assessment,
submitted diagnostic questions/answers, preparation/exam dates, minute-precise
base windows and whole-week replacements (including explicit rest weeks).
The adaptive request stores its submitted baseline only; follow-up answers and
expired attempt tokens are not reconstructed. Unknown legacy level descriptions
or missing answers reopen the necessary input step for correction; an elapsed
exam reopens dates. Other complete plans reopen 공부 선호 시간.

The generate button reads 새 계획 만들기 and the fixed footer says
계획 N은 그대로 두고 새 계획을 만들어요. New generation appends a separate
numbered plan and server identity, with no inherited check-ins, while the source
plan, schedules, records and other plans remain unchanged. Back/cancel or a
failed generation does not replace or delete the source. Copying itself performs
no network request or plan-store write. Busy or unsaved operations disable the
visible button until they finish; they do not hide it. A saved draft remains on
disk until the learner explicitly saves or discards creation inputs.

**Local storage.** The list is saved on the device, so it survives rotation,
navigation, closing the app and process death. Each entry keeps its number,
original creation request (dates, assessment, windows), current rows, CSV text
and summary, demo/live identity, and reload/missing state with its retained
session. The whole list is one versioned JSON snapshot, replaced atomically
(`AtomicFile`) in the app's private no-backup directory; backup stays disabled.
The demo build and each live API base URL (`licensePlanner.apiBaseUrl`,
trailing slash ignored) keep separate lists, so switching backends never shows
another server's plans, and switching back restores the earlier list.
Uninstalling or clearing app data removes the list; plans lost that way, or
created before this storage existed, cannot be recovered from the server,
whose list lacks the original creation inputs. Form input that was not
explicitly saved as a draft, navigation and the moved-session tag are not saved.

**Snapshot versions.** Saving writes snapshot version 8, which retains the next
plan number even when the newest plan is deleted. Version 8 adds three per-plan
fields: the follow-up links (for each follow-up session, the source session, the
minutes it took over and, while an add or delete request has no known outcome, a
pending marker), the minutes carried from sessions that left the plan (by their
old ID, with their topic) and the reassessment records, oldest first. Version 5 added plan-scoped
timing-only conflict digests. Each entry keeps that plan's study-session reports (status and progress percent) by study-row ID;
identical IDs in two plans never share a report, and a report whose row is no
longer in the plan is kept but not shown as a current session's. Next to the
entries, version 4 has an optional slot for one unfinished plan creation: the
entered inputs (incomplete or not yet valid ones included), the loaded example
questions with their answers, the input screen to reopen, the question position
and the selected availability week. Keeping it in the same file lets a generated
plan and the removal of its draft be saved in one atomic replacement. A stored
draft is checked only for values the input screens could hold; a missing exam
date, dates in the wrong order or no study day stay editable input, while a
damaged or unknown draft value makes the whole file fail to load like any other
corruption.

**Creation draft position and scope.** The resume position is the furthest
input screen reached, or the screen of the latest actual edit: changing a level,
date or answer after reaching availability moves it back to that screen (and
question), while merely going back through earlier screens or questions to leave
does not. A generation failure or demo shortfall counts as availability, and the
selected availability week is kept with it. Only an explicit save is kept: there
is no autosave, edits after the last save are lost if the process ends, and a
save, discard or retry finishes writing before creation is left or reset. A
failed write keeps the earlier saved file and the current inputs; 다시 시도
writes the same draft again without any request, and staying drops that write.
Resuming restores the saved inputs, loaded questions and answers without
fetching them again, keeps dates that have since passed for correction, and opens
the first study week if the saved week is no longer one. Imported calendar busy
rows are restored as the saved snapshot and are not read again.
Draft device acceptance uses the demo flavor on a disposable API 35 emulator,
including normal-launcher force-stop checks for quiz and replaced-week drafts.
Installed write failure/interruption remains unverified; those paths use controlled
JVM and injected-host stores. Live provider, production, physical-device and calendar
behavior are not established by these checks.
Home offers 이어서 만들기 only when an explicitly saved draft exists; it does not
count as a saved plan. 계획 생성 (also 새 계획 만들기 from saved plans) asks whether
to resume, discard the saved inputs and start fresh, or cancel. Only Back from
certification to Home asks 임시 저장하고 나가기 / 입력 버리고 나가기 / 계속 작성하기;
ordinary step/question Back is unchanged. Visible and system Back agree, and
Back on the decision means stay. Saving/discarding holds navigation until the
local write succeeds; failure offers 다시 저장하기 or stay with the prior bytes intact.

A successful generated plan and clearing its consumed draft are committed together.
Generation failure or demo shortfall leaves the last saved draft available. If the
outcome write fails, the result stays unsaved in memory and local retry writes the
same plan plus draft removal without another generation. Ending the process before
that succeeds restores the earlier saved draft, not the unsaved result or request.

Versions 1 through 7 still load. Versions 1 and 2 load without reports, v3
retains reports, v4 also retains drafts, v5 retains conflict decisions, and v6
retains the next plan number. Older snapshots without that number use the
highest saved plan number plus one; plan numbers, the saved draft and kept
conflict decisions of a version 6 file load unchanged. Versions 1 to 7 load
with no follow-up links, no carried minutes and no reassessment records, so
their progress figures are unchanged. The next save writes version 8.
Version 3 to 6 reports saved actual minutes, so they convert when
loaded: 다 했어요 becomes 100% and 못 했어요 0%, and 일부 했어요 becomes its
actual minutes ÷ the row's scheduled minutes as a percent, rounded to the
nearest whole percent and kept between 1% and 99%. For example, 20 minutes on
a 60-minute row shows 33%, and 75 minutes shows 99%. These percents are
estimates of the earlier effort as progress. A 일부 했어요 report whose row is
no longer in the plan keeps its minutes, is neither shown nor counted, and
converts the same way if a validated reload or adjustment restores that row.
Loading does not rewrite the file. Downgrading is not supported: an older build
cannot open plans saved as version 8, and using one requires clearing the
app's data, which deletes its saved plans and draft. A version 8 file whose
three fields are missing or invalid, and a version before 8 that has them, fails
to load like any other corruption.

To delete a plan, scroll to 「계획 삭제」 in its plan view and confirm. Live
mode removes the server copy before saving the removal on this device. Demo
plans and live plans with no server file are deleted locally. The plan stays
visible if the server outcome is uncertain or the local save fails. 「다시 시도」
can finish the removal when the server already reports the plan gone. Events
previously exported to the phone calendar stay there.

At start the app reads the saved list before anything can change it. While it
reads, home and the list show 저장된 계획을 불러오는 중이에요 instead of a count or
an empty list. If the saved data cannot be read (damaged, or written by a newer
version), they show 저장된 계획을 불러오지 못했어요 with 다시 불러오기, which reads
the file again and sends nothing. The file is never deleted, reset or
overwritten, and generating, adjusting and reloading stay unavailable until it
loads. Once loaded, home shows 저장된 계획 N개가 있어요.

The whole list is saved after every generation, adjustment (live or demo),
reload, and change to a reload-required or missing state. Until that save
finishes, generating, adjusting and reloading wait. If it fails, the new result
stays on screen but may not survive closing the app: the screen shows
기기에 계획을 저장하지 못했어요 with 다시 저장하기, home compares the shown and
saved counts, and changed entries in the list carry 저장 안 됨. 다시 저장하기 only
writes the local file; it never repeats the generation, adjustment or reload.
A new plan whose save failed stays on the generation screen, which also offers
저장하지 않은 계획 보기. Plans keep their numbers, and the next generation gets the
next number after the highest saved one.

**Saving a study report.** A report is written only by an explicit save of the
report editor, which replaces that plan's report for that one study row and
saves the whole list the same way; cancelling before saving writes nothing.
Opening or saving a report never sends a generation, adjustment, reload or
calendar request, and does not change the plan's rows, adjustment selection or
reload/missing state, so a plan awaiting reload or missing can still be
reported. A report cannot be saved while a generation, adjustment, reload,
calendar export or another save is running, and a second tap while saving does
nothing. If the save fails, the edited report stays shown but is not saved: the
list is in the save-failure state above, other plan changes wait, and 다시 저장하기
writes only the local file. Reports stay on this device in the same per-build
list; they are not sent to the server, shared between devices or kept after
uninstalling.

**Closing the app during a request.** A live adjustment, including 다시 시도,
is sent only after the plan has been saved as needing a reload, together with
the chosen session; if that save fails, nothing is sent and the selection waits
for a new tap. If the app is closed or killed before the result is saved,
reopening the plan shows its earlier rows, the chosen session selected but
disabled, and 최신 계획 불러오기, whether or not the server applied the change.
The app never resends it or reloads by itself. A reload interrupted the same way
stays required. A confirmed failure (422, 503, …) is saved as it is, so after a
restart the plan can be adjusted again with a new selection; the old retry is
not kept. A generation that had not returned is neither added nor repeated,
even if the server created a plan file. Demo work only changes the device and
restarts from the last saved list.

On a plan, choose exactly one missed study session (`study-N`); existing
schedules (`external-N`) are shown but cannot be chosen. A live plan whose
generation response had no `schedule_csv_file` can be viewed but not adjusted.
A plan with no study sessions explains that and offers a way back. After a
successful adjustment the same entry is updated in place, the view jumps to the
moved session's week, and another session can be adjusted from the new rows.
The moved session carries a “옮긴 일정” tag on this screen only. The tag stays
through rotation and clears when another session is chosen, the plan is opened
again from the list, or another plan is opened. Nothing about it is stored, and
the generated-plan screen never shows it.
Other plans never change, even when they share schedule IDs.

**Accepted versus saved.** An accepted move (automatic or chosen time) and
saving it on this device are separate steps. With the result, the app keeps the
moved session's row as it was sent (so a session moved earlier starts from its
latest time, not its generated one) and as it was accepted, with the returned
topic, full dates and start/end times; it never reads them from the server's
summary. That pair has the same lifetime as the tag above, and a restart, a
reload or a failure never recreates it. The result also tracks its own local
save: saving while the automatic save of the changed list runs, saved only once
that save has written this result, and not saved when it failed. A failed save
keeps the moved rows on screen, holds other plan changes, and 다시 저장하기
writes only the local file, without another adjustment or generation; a later
save of something else (for example a study report) never changes what is
known about this move. Lost or invalid live responses, failed pre-request saves
and missing plans never produce a move result: they follow the recovery rules
below. If the app ends before the result is saved, the plan restarts behind
최신 계획 불러오기 with its pre-request rows, as described above, without
claiming either rows are on the server and without resending. These rules are
checked by JVM tests that start a fresh view model over the same stored bytes;
they do not kill a real process.

On screen, the adjustment result card under 계획이 조정됐어요 shows the returned
topic, 원래 시간 and 바뀐 시간 as full dates with weekday and start–end times (an
end on another day names its own date), and the save line 기기에 저장하는 중이에요,
이 기기에 저장했어요 or 아직 이 기기에 저장하지 못했어요. The server summary stays a
separate 계획 요약 box. There is no save button on the card: a failure is explained
by the storage alert above it, whose 다시 저장하기 is the only retry. The demo UI
tests delay and refuse saves only in their own injected store; they do not show
a real disk failure, process death or the live flavor.

While an adjustment request runs, the screen shows progress; system back,
the top-bar back, and every other action are held, and rotation keeps the same
request. A second tap sends nothing. On failure the plan and the chosen session
stay as they were. There is no automatic retry and no demo fallback in the live
build. What follows depends on the failure:

| Live failure | Message | Next step |
| --- | --- | --- |
| 422, 500, 502, 503, other statuses | 422: Korean explanation of a recognized cause (see [Validation errors](#validation-errors)), or 요청 정보를 확인하지 못했어요; other errors use app-defined wording | 다시 시도 resends the identical request; choosing another session builds a new one |
| 429 `RATE_LIMITED` | 요청이 너무 많아요. 잠시 후 다시 시도해 주세요. | 다시 시도 when the learner chooses; no reload requirement is added and nothing is sent automatically |
| 401 `INVALID_DEVICE_TOKEN`, or the device credential cannot be read or saved | 이 기기의 서버 요청을 확인할 수 없어요. 앱이 최신 버전인지 확인해 주세요. (for the local storage failure: 이 기기의 서버 요청 정보를 준비하지 못했어요 …) | As for 429; nothing was processed |
| 404 without `PLAN_NOT_FOUND` (wrong URL or old server) | API 경로를 찾을 수 없어요 … (HTTP 404) | 다시 시도, as above; the plan is not treated as deleted |
| 404 `PLAN_NOT_FOUND` | 서버에서 이 계획을 찾을 수 없어요 … | The plan stays viewable but cannot be adjusted, also after a restart; 목록으로 or 새 계획 만들기 |
| 409 `PLAN_CONFLICT` | 서버의 계획이 변경되었어요 … | 최신 계획 불러오기 |
| Any other 409, lost connection or timeout, unreadable or mismatched 200 | 조정 결과를 확인할 수 없어요. 서버에 반영되었을 수 있으니 … | 최신 계획 불러오기 |

The last two rows mean the server's copy is unknown (a timed-out request may
already have been saved), so the app never resends that request. The plan
keeps showing its earlier rows and selection as an unconfirmed copy, and the
plan cannot be adjusted (neither 다시 시도 nor a new selection) until a reload
succeeds. This requirement stays on the plan when the user picks another row,
rotates, goes back to the list or home, or adjusts another plan and returns.
The session whose request is uncertain stays with the plan too: reopening it,
even after visiting another plan with the same schedule IDs, opens that
session's week with the session selected but disabled, without the earlier
error or a retry; the other weeks can still be browsed. Another
plan's selection or outcome is never carried over, and switching between plans
that need no reload still starts with no selection.
Screen entry and rotation send nothing; only the explicit button does.
Whenever study sessions are shown as choices but cannot be chosen (for
example while a request runs or a reload is required), their cards turn grey
and read 선택 변경 불가;
the chosen session keeps its marker, and existing schedules stay plain rows.

**Reload.** 최신 계획 불러오기 sends one
`GET /api/v1/study-plans?schedule_csv_file=<identity>` (the plan's identity,
URL-encoded once) and nothing else; there is no fallback request. The app
takes the single item whose `schedule_csv_file` equals the plan's
own identity exactly (no filename, suffix, order or schedule-ID matching; other
plans are never imported) and checks its rows the same way as an adjustment
response (nonblank unique IDs, `YYYY/MM/DD/HH/MM` timestamps, end after start).
Unknown fields and the CSV URL are ignored. While it runs, back and every other
action are held, a second tap does nothing, and rotation keeps the same request.

- Success replaces only that plan's rows in place (shown with 최신 저장 계획을
  불러왔어요), keeps its number, identity and original creation inputs
  (windows, dates), drops the old CSV text and AI summary that no longer
  describe the rows, clears the old selection and request, and shows the first
  week. A new adjustment needs a fresh selection and an explicit tap, even for
  the same row. An empty or external-only saved plan is valid and shows the
  no-study state. This is not an adjustment success and does not show which
  request changed the plan.
- A valid list without that identity (including an empty list) marks the plan
  unavailable, as for `PLAN_NOT_FOUND`; similarly named plans are never used.
- Any other failure (route 404, other statuses, connection or timeout,
  malformed JSON, missing `plans`/`schedules`, two matching items, invalid
  rows) keeps the earlier rows and the reload requirement; 최신 계획 다시
  불러오기 tries the GET again and return navigation is available.

**Demo:** a local demonstration rule, not the backend's policy and not AI
output. The session moves to the first free interval inside the plan's
original weekday windows that starts after both its own end and the latest
other session with the same topic, and ends before the original exam date. If
nothing fits, the app reports it and keeps the plan and the selected session.
Submitting the same session again is disabled (다른 일정을 선택해 주세요),
because it would give the same result. Choosing a different study session
allows a new attempt, and 목록으로 and 새 계획 만들기 are offered. The plan's
own windows do not change in an adjustment; a demo plan keeps them, and a live plan
changes them only through 공부 시간 바꾸기. Nothing is sent to a server; the moved
rows are saved on the device like any other change.

**Chosen time (시간 직접 옮기기).** Next to 선택한 일정 조정하기, the
adjustment screen offers a separate 시간 직접 옮기기 for the selected study
session. It is enabled only when that plan could also be adjusted
automatically: a study session (never an external row) is selected, the plan
is ready (not awaiting reload, not missing, with a live identity), the
device list is saved, and no request is running. It opens 시간 직접 옮기기
(top bar 일정 조정) with the session's topic, a 날짜 field and a 시작 시간 field
that open the existing date and time pickers, the original duration as
read-only text (기존 공부 시간 · 60분 (그대로 유지)), and a preview of 기존 일정 and
옮길 일정 as complete intervals (`11월 29일(일) 23:30–다음 날 00:30`). Fields start
at the session's current time; 이 시간으로 옮기기 stays disabled
(날짜나 시작 시간을 바꿔 주세요) until another time is chosen. Back or the top-bar
arrow discards the draft without a request and returns to the same plan,
week and selection. While the request runs, every action is held
(옮기는 중…), and rotation keeps the draft and the request without sending it
again, because the draft lives in the ViewModel.

**Leaving a sending move.** Once a live move has been sent (its
unresolved-request snapshot is saved), system Back and the top-bar arrow stay
available and ask 기다리지 않고 나갈까요? (이미 서버에 반영됐을 수 있어요. 나가면 최신
계획을 불러온 뒤에 다시 조정할 수 있어요.). 계속 기다리기, or dismissing the dialog,
keeps the editor sending; the response is then handled as below. The dialog
survives rotation, and nothing is sent again. 기다리지 않고 나가기 stops waiting
without cancelling anything on the server: the editor closes to 일정 조정 in
the reload-required state, with the moved session as its target, exactly as
for a lost response. No success, rollback or new time is shown, the plan is
saved on the device in that state, and other saved plans are unchanged. A
response that arrives later, success or failure, is ignored: it changes no
rows and saves nothing. 최신 계획 불러오기 then shows the server's saved rows, and
a session and time must be chosen again. Before the snapshot is saved, Back is
still held. Demo moves finish locally and never show the dialog.

The app first sends the chosen time without the exception. If the time is
otherwise valid but outside the plan's study windows, the screen asks
설정한 공부 시간 밖이에요. with the exact interval (… 이번 일정만 옮길까요? 설정한 공부
시간은 그대로예요.) and scrolls the question into view. 이번 한 번만 옮기기 resends that same time once with the
exception, and 시간 다시 고르기 returns to the fields with the time kept and
nothing sent (sending the same time again is checked from the start). Any
change to the date or time clears an earlier question or exception. Other
refusals are shown under the field they concern, keep the chosen time and
disable 이 시간으로 옮기기 until the time changes. External overlap alone offers a fresh review and explicit consent:

| Server code | Shown under | Message |
| --- | --- | --- |
| `MANUAL_MOVE_IN_PAST` | 날짜 | 이미 지난 시간이에요. 앞으로의 시간을 골라 주세요. |
| `BEFORE_PREPARATION_START` | 날짜 | 준비 시작일 전이에요. 준비 기간 안에서 날짜를 골라 주세요. |
| `EXAM_BOUND_EXCEEDED` | 시작 시간 | 공부가 시험일을 넘겨요. 더 이른 시간을 골라 주세요. |
| `STUDY_SESSION_OVERLAP` | 시작 시간 | 다른 공부 일정과 겹쳐요. 다른 시간을 골라 주세요. |
| `EXTERNAL_EVENT_OVERLAP` | 시작 시간 | 캘린더에서 가져온 일정과 겹쳐요. 다른 시간을 골라 주세요. |
| `OUTSIDE_STUDY_WINDOWS` | (question above) | one-time confirmation only |

Every other outcome follows the automatic rules above: a definite failure
(for example HTTP 500 or 503) keeps the chosen time and offers 다시 시도, which
rechecks the same destination and asks again if the timing observation changed; 404 `PLAN_NOT_FOUND`, any 409, a lost
response or timeout, and a 200 that does not show exactly the target at the
chosen time with the same topic and duration (and every other row unchanged)
close the editor and require 최신 계획 불러오기, after which a session and time
must be chosen again; nothing is replayed. The unresolved-request snapshot is
saved before a live request as for automatic moves, and a failed save sends
nothing and clears any exception. Success returns to the adjustment screen
with 계획이 조정됐어요 and the moved session's week. The demo applies the same
checks locally against the plan's original windows and the device clock and
labels the editor 로컬 시연 계산. Neither flavor writes the device calendar or the
shared availability profile. Live requests add `"mode": "manual"`,
`new_start_date`, `confirm_outside_availability`, `confirm_external_overlap` and the plan's
`preparation_start` to the fields below.

**Live contract.** The app always sends five fields to
`POST /api/v1/schedules/adjust`: the plan's exact `schedule_csv_file` from
generation, the chosen `schedule_id`, every current row (external rows
included), and the `weekly_availability` and `exam_date` from that plan's
original creation request (not the current form or another plan):

```json
{
  "schedule_csv_file": "license_planner/output/study_plan_20261016T180000000000+0900_abcdef12.csv",
  "schedule_id": "study-1",
  "schedules": [
    {"schedule_id": "study-1", "start_date": "2026/10/19/18/00", "end_date": "2026/10/19/19/00", "topic": "함수와 데이터 관리"},
    {"schedule_id": "external-1", "start_date": "2026/10/22/18/00", "end_date": "2026/10/22/19/00", "topic": ""}
  ],
  "weekly_availability": {"monday": [{"start": "18:00", "end": "20:00"}]},
  "exam_date": "2026/11/16/00/00"
}
```

The backend in this checkout stores each new plan's exam timestamp when it
generates the plan and always uses that stored value for study adjustment. The
`exam_date` the app sends must equal it; a different value returns 422. Other
API clients may omit `exam_date` for such plans, so earlier app releases that
send only the first four fields can still adjust newly generated plans. The
backend's non-persistent mode (no `schedule_csv_file`, which the app never uses)
requires a valid `exam_date` for a study move and answers 422 `INVALID_INPUT`
when it is missing, null or malformed. Whether the deployed server and earlier
released APKs behave this way has not been verified from this checkout. A plan
saved before the server stored exam dates cannot have its study sessions
moved, even though the app sends a date: the server answers 422 with the fixed
message in [Validation errors](#validation-errors). The current app then shows
이 계획에는 시험일 정보가 저장되어 있지 않아요. 홈의 '계획 생성'에서 새 계획을
만든 뒤 그 계획에서 조정해 주세요. in the existing error panel. Every plan, its rows,
the selection and the original inputs stay as they were, and nothing is sent
automatically. 다시 시도 gets the same answer. Back returns through the plan
view to the screen it was opened from. To start a new plan, use 학습 계획 생성
from the calendar's `+` menu or drawer. Old plans stay viewable.
Earlier app releases do not know this message and show the general
요청 정보를 확인하지 못했어요 instead; only an app update changes that.

The app accepts a 200 response only if `action` is `rescheduled_study`,
`target_schedule_id` matches, rows parse with end after start, IDs are
nonblank and unique, the target row is present, and any returned
`schedule_csv_file` equals the one sent. Anything else leaves the plan as it was.
Adjustment never reads or writes the shared availability profile; only the
explicit study-time actions in [Study availability](#study-availability) do.

**Backend dependency** The backend in this checkout (merged from `main` at
`11c822e`, plus the stored exam deadline described above) updates the selected
plan file before it returns success and keeps the plan's stored exam date. It uses
supplied valid availability instead of the saved profile; omission keeps the
saved-profile fallback. Explicit null, invalid or all-empty windows return 422
without changing the plan or profile. Android always sends the selected plan's
original non-null windows. It returns 404 `PLAN_NOT_FOUND` for a pruned plan
and 409 `PLAN_CONFLICT` when the sent rows no longer match the stored file,
and lists stored plans (up to about 100, newest first) at
`GET /api/v1/study-plans` as
`{"plans":[{"schedule_csv_file":"…","schedule_csv_url":"…","schedules":[…]}]}`.
With the `schedule_csv_file` filter it reads only that plan: the list holds that
one item, is empty when the plan no longer exists, and fails (500
`STORAGE_ERROR`) only when that plan itself is unreadable, so a damaged
unrelated plan no longer blocks reload. An older server that ignores the filter
returns the full list, which the app matches the same way, but there an
unreadable unrelated plan still makes the whole list fail (500). An older server
without the list route answers the reload with a route 404, which the app
reports as such and keeps the plan blocked. The client recovery flow above is
covered by MockWebServer and scripted-server checks. Later deployment and
physical-device records cover real OpenRouter generation, viewing, adjustment,
restart retention, and reload after a lost adjustment response. They do not
attach the full two-plan same-file/CSV/original-window isolation procedure;
that detailed gate remains unverified. See [Verification](#verification).

## Study availability

Availability requests and saved data retain the existing weekday arrays of start and duration, Monday-keyed whole-week replacements and explicit empty weeks. Editing a list uses the same primary-plus-extras representation as saved creation drafts and plan contexts. The snapshot writes v5 and explicitly reads v1–v5 without read-time migration.

The recurring study-time heading is 「매주 기본 시간」. Its note
says the plan uses all entered time except calendar conflicts. Detailed instructions
open from the small 안내 action at the top right. Home, saved plans, plan views
and 일정 조정 use the same corner action.

The study-time screen (공부 시간) uses compact weekday rows with outlined
＋ 시간대 추가 buttons beside the day labels. Each saved window shows its start,
end and duration together, with a delete action beside it. Tapping the window
opens its editor. 시간대 추가 opens an unconfirmed 18:00–19:00 window.
The editor provides start and end time pickers. An earlier end belongs to the
following day and is labeled 다음 날; equal times disable 확인. 확인 applies
both times together, while 취소 or Back keeps the entered list. 삭제 removes
only its identified window, promoting the next one when necessary. Removing
the final window leaves that weekday empty.

**Several weekdays at once.** When 시간대 추가 opens a new window, the dialog
also shows a row of weekday chips (같은 시간에 공부할 요일). The opened weekday
is always on and cannot be turned off; the other days start off. The duration
note names the chosen days, for example 공부 시간 1시간 30분 · 월·수·금 3일에
추가. 확인 adds the same window to every chosen weekday in the opened scope:
the base week, or only the replacement week being edited. If any new window
would overlap another effective window (including an overnight spill into the
next day, the Sunday/Monday spill and a replaced week's neighbours), nothing
is added. The dialog stays open with its times and chosen days, marks the
overlapping chips and names them (for example 수요일과 겹쳐요). Changing a
time or a chip clears that message. With only the opened day chosen, it adds
that one window as before, and the screen's usual overlap message applies.
Editing an existing window shows no chips and changes only that window.

Every base and replacement-week window participates in totals, validation,
requests and creation drafts. Dialog targets retain their weekday, week and
captured list. Changing week cannot apply a pending edit to another window.

**Weeks.** With valid dates, a Monday-based week picker (`N / M주`) covers the
weeks from the preparation start to the day before the exam; other weeks cannot be
shown or changed. The picker sits in an outlined group directly under the
heading, ahead of any carried-in time and the weekday list. The group also holds
a line saying which hours the selected week uses (이번 주는 기본 시간을 사용해요,
이번 주는 이 주에만 정한 시간을 사용해요 or 이번 주는 공부하지 않도록 정했어요)
and that week's two actions, stacked. Each week is one of:

- 기본 시간 (no change for that week): 매주 기본 시간 changes the recurring
  base for every such week.
  이번 주 시간 바꾸기 gives the week its own copy of the base, with every
  window of each day; 이번 주 공부 안 함 makes it an empty week.
- Replaced (이번 주 공부 시간): the editor changes only that week. 이번 주 공부 안 함
  empties it; 기본 시간으로 되돌리기 removes the change so the week follows the
  base again.
- Empty (이번 주 공부 안 함): no window starts in that week. A window that starts
  on the previous Sunday and runs into Monday is
  still used. 이번 주 시간 바꾸기 and
  기본 시간으로 되돌리기 are offered.

Every week shows 지난주에서 이어지는 시간 when the previous Sunday's window
continues into it, including replaced weeks and the first preparation week. The
notice shows only the part inside the preparation/exam period, such as 월요일
00:00–00:30, using the previous week's settings even when the new week is empty.

An empty week is sent as an explicit empty `availability_overrides` entry, while a
reset week has no entry, so the two are never confused. Changing the dates keeps
week changes; those outside the new period are kept but not shown. The summary
box (공부하는 요일, 공부 시간) counts every window of the shown week.

**Conflicts.** Windows that overlap, including a window spilling past midnight
into the next day's window, a Sunday spill into Monday, or a replaced week's
boundary with its neighbours, switch the heading to 공부 시간을 확인해 주세요 and
show which days and times overlap (for example 월요일과 화요일 공부 시간이 겹쳐요 /
화요일 00:15–00:30이 겹쳐요). Both windows stay as entered, and 계획 만들기
stays disabled until it is fixed. Ending exactly when the next window starts
is allowed.

The study-time screen edits availability for the current plan. Generation uses
the entered hours, and each saved plan retains its original availability for
adjustments. Saved creation drafts retain the entered hours on the device.

## Calendar import

On the study-time screen (공부 시간), 캘린더 일정 불러오기 reads the device
calendar's occurrences between the preparation start and the exam date once,
only after that tap. Generation and export also read after their explicit actions. Each occurrence is sent as a `busy_schedules` row with a
numeric ID, Korean wire times and the generic topic 외부 일정; titles and other
event details never leave the device. Changing either date clears the imported
rows. Generation also checks fresh occurrences after its explicit action, as described below.

**Permission.** Import and the explicit single-session/remaining-study free-time
search ask only for `READ_CALENDAR`, and only after their tap;
export needs `READ_CALENDAR` and `WRITE_CALENDAR` (see
[Calendar export](#calendar-export)). With only read access granted, import
works without a further prompt while export still asks for write access. The
prompts and the provider checks share one definition of these permissions. If
access is withdrawn after the prompt, the import reports the permission
message and the plan can still be generated. Generation never asks for calendar
permission: without read access it uses retained imported rows, or none if empty,
without a calendar dialog. Regeneration uses the selected plan's original busy rows.

**Which events count.** Android returns occurrences of visible calendars only,
with recurrences expanded. Of those, busy and tentative occurrences block time;
canceled or deleted events, events marked free, and invitations you declined do
not. A missing status value does not exclude an event. Study sessions this app
exported earlier (live or demo) are also left out, recognized on the device by
the exact description the export writes; the description is read only for that
check and is never stored or sent. An exported event whose description was
edited or removed can no longer be recognized and is imported like any other
busy event; the app does not guess from titles or times and never changes or
deletes calendar events.

**Demo planner.** The demo planner subtracts imported busy intervals from the
effective study windows and fills each free stretch of at least 30 continuous
minutes. Touching windows can form one stretch across midnight. An event ending
at 18:00 allows study to start at 18:00. Shorter stretches stay empty and are
excluded from the shortfall's usable-minute count. Imported rows appear in the plan as
`external-<ID>` rows (기존 일정) in the same order in its JSON and CSV, and they
are not counted or exported as study sessions.

## Calendar conflict review

계획 만들기 and 이 계획 다시 만들기 never request calendar permission. Without read
access, generation sends one request without a provider query or calendar dialog,
using the current import's busy rows for a new plan or the selected plan's original
busy rows for a replacement (none if empty). With read access, generation checks the
device calendar before sending a plan request. The check compares every effective dated study window, including overnight
carry-in and week replacements. A conflict offers 겹치지 않게 계획 만들기,
하나씩 확인 and 공부 시간 수정. Reviewing or editing sends no planning request.
The avoiding choice sends all freshly read generic busy rows with the original
assessment, dates and complete study context. For a new plan, conflicts already
covered by imported rows with the same outward-rounded start and end minutes skip
review and proceed with the complete fresh snapshot. A new conflict still opens
review, and replacement conflicts always require review. A repeated-weekday suggestion needs
at least two distinct occurrences of the same recurring series.

The reader keeps timing-only local occurrence identities built from the event ID,
original millisecond endpoints and all-day flag. Recurrence series correspondence
stays local too. A sub-minute edit invalidates consent even when rounded wire times
are unchanged. Neither identity enters HTTP requests, saved plans or diagnostics.
Titles, accounts and attendees are never queried for conflict comparison.
Descriptions are used only for the existing app-copy exclusion and then dropped.

Permission lost during a granted generation check, denied export permission or
failed/null queries show 캘린더 확인 안 됨. 다시 확인 requests
another explicit check; a generation retry without read access stays unchecked
without a permission prompt or planning request. 취소 sends nothing, and 확인 없이 계속 is explicit unchecked
consent. Generation retains earlier imported busy rows, labeled potentially stale,
or uses an empty list when none exists. Network retry also checks afresh. The app
re-reads immediately before dispatch and returns to review when any occurrence
identity/timing or captured input changed. It describes a snapshot that another app
can change afterward. Rotation retains one operation. Process restart restores
saved plans and the explicit draft, with no request or export replay.

이 계획 다시 만들기 uses only that selected plan's accepted original inputs plus
newly reviewed busy rows. It first asks 바꾸고 다시 만들기, explaining that successful
device saving replaces the selected entry at its existing number and clears only
its old study reports. A live replacement has the newly returned server file
identity. No old server-file deletion/overwrite is requested. Other plans, an
independent saved creation draft and existing calendar copies remain intact.
Unusable original assessment/context data shows a reason and requires a new plan.

Regeneration waits until every accepted local save is resolved, including a failed
report, movement, draft or keep save on another plan or in a closed editor. The disabled
action explains 먼저 이 기기에 저장해 주세요 and uses the existing 다시 저장하기
recovery. Local retry writes its captured complete snapshot and settles only that
write's matching feedback. A replacement candidate stays unpublished until the
atomic save succeeds. Failure keeps the earlier plan/reports visible and on disk,
and local retry writes the same candidate with zero planning/calendar calls.
After any earlier save retry succeeds, regeneration requires explicit re-entry.
A failed adjustment preflight sends no adjustment. Its local retry writes the
previously committed snapshot and leaves the plan ready for a new explicit
submission.

Export checks all selected-plan current study sessions across every week after
calendar selection. Conflicts offer 겹치지 않게 다시 만들기, 하나씩 확인 and
겹쳐도 내보내기. Regeneration leaves export, asks separate replacement consent,
and never resumes copying automatically. Per-session review can open the existing
eligible manual editor in 일정 조정 above the plan view and sends nothing on opening. Export anyway proceeds to
the full destination/count/timezone/duplicate confirmation. Its final tap checks
afresh before the first insert. Changed data clears override/unchecked consent and
requires new review. An unavailable query permits explicit unchecked continuation
and the ordinary final confirmation. Missing calendar permission requires settings
or retry and cannot grant write access.

## Calendar notices and keeping a conflict

After saved plans load and on each real foreground entry, an existing read grant
allows a timing-only check of upcoming and still-running study intervals. Identical
plan ranges share one query; active operations defer it. Rotation keeps the same
check. Foreground entry never requests permission, calls the backend or saves.
Home and the saved-plan list show plan-scoped counts; plan screens show generic
external intervals. Missing permission offers **캘린더 권한 허용** with instructions.
A failed read offers **다시 확인**. Both states label older results as stale.
There is no background monitoring.

시간 옮기기 opens the existing editor in 일정 조정, on top of the screen the notice
was on, without sending; leaving 일정 조정 returns to that screen. 그대로 두기 saves a local
acknowledgment for the displayed current study interval and exact occurrences;
it does not move the study or edit a calendar. The persisted values are SHA-256
digests scoped to plan ordinal, study ID, exact study interval and the existing
occurrence key. Changed event timing (even within a minute), another occurrence,
or a changed study interval warns again. Keeps never waive export checks.

A proposed manual destination is freshly checked against device occurrences and
retained external plan rows, without removing either. 다른 시간 선택 cancels this
review. 겹쳐도 이 시간으로 옮기기 explicitly applies the proposed time and sends the
manual-only boolean `confirm_external_overlap`. Outside-window permission remains
an independent `confirm_outside_availability` decision. Before every dispatch the
same interval is re-read; changed inputs or keys require fresh consent. Failed
reads require explicit unchecked continuation; retained conflicts still require
external consent. Study overlaps, time bounds, stale rows and recovery cannot be
waived. The matching backend is required; deployed compatibility is unverified.

Current keeps use no POST. Accepted manual moves save fresh-occurrence keeps only
with the validated move outcome, preserving reports, other plans and the saved
draft. Saving or save failure is shown truthfully; the existing 다시 저장하기 writes the
exact captured whole collection with no read, POST or calendar write. A pure keep
retry settles only its matching keep feedback; a move-plus-keep write settles both
matching results, leaving unrelated already saved report/move wording unchanged.
Any unresolved local write blocks further keeps, manual dispatch and every
regeneration entry, including after the originating card closes. Retry never
resumes a blocked action automatically. Regeneration clears only the selected
plan's keeps and reports when its replacement commits.

The v5 collection keeps only digests and owning study IDs, alongside v3 reports,
v4 drafts and recovery markers. v1–v4 load with empty keeps without rewriting;
malformed digests or unsupported versions fail without resetting the file.
Earlier binaries cannot read v5: use a compatible backup when testing downgrades.

## Calendar export

A plan's study sessions can be copied once into a calendar that already exists
on the device, through Android's calendar provider. It is a one-way copy: the
app never reads, updates or deletes calendar events afterwards, and it never
creates a calendar or account.

- **Permissions.** The app declares `READ_CALENDAR` and `WRITE_CALENDAR` and
  asks for them only after 캘린더에 N개 일정 추가 is tapped, never at start or
  while viewing a plan. Reading lists the calendars the app may write to
  (contributor access or higher); writing adds the events. If access is denied,
  nothing is written and the app explains how to allow it under 설정 › 앱 ›
  권한; it does not ask again by itself.
- **Device calendar setup.** At least one writable calendar must exist, for
  example a Google account added in the device's Settings or a local calendar
  created in a calendar app. Without one the app reports that no calendar can
  receive events. An emulator image without a calendar app or account cannot
  complete an export.
- **What is copied.** Each `study-N` row of the selected plan, across all weeks
  and including past dates, becomes one timed event with the exact topic as its
  title. Existing schedules (`external-N`) are not copied, and no reminders,
  repetition, exam milestones or attendees are added. If any study row has a bad
  timestamp, an end not after its start, or a repeated ID, nothing is copied.
- **Korean time.** The plan's timestamps have no time zone; export reads them
  as Korean time (`Asia/Seoul`) and the confirmation says so. A calendar set to
  another zone shows the same instant in its own zone (18:00 KST is 09:00 UTC).
- **Demo builds write real events.** The demo planner is a local simulation,
  but its export adds real events to the chosen calendar. The confirmation says
  so, and every demo event's description carries “로컬 시연 계산”. Export never
  contacts the backend or the model provider, in either flavor.
- **Success means the device accepted the events.** The result counts only
  events the calendar provider confirmed on this device. Whether and when they
  appear on other devices or in Google Calendar on the web depends on that
  calendar account's sync, which the app does not check.

**Steps.** On the plan view (내 계획) of a new or reopened plan, the action sits
below the weeks. It counts the
plan's current study sessions across all weeks. Tap 캘린더에 N개 일정 추가 →
allow calendar access if asked → choose a calendar (equal names show the
account) → 다음 → check the plan number, calendar, count and 한국 시간
(Asia/Seoul) → tap N개 일정 추가. Back or 취소 before that last tap adds
nothing. While events are being added, the dialog cannot be closed and every
other plan action waits; rotation keeps the same export. The action is
unavailable for a plan with no study sessions, a plan that needs 최신 계획
불러오기 or can no longer be found on the server, while plans are being saved
or could not be saved, and while generation, adjustment, reload or a calendar
import (asking for permission, waiting for the answer or reading) runs. Both plan
screens show the same availability the app checks when export starts, and it
updates as soon as the blocking work ends. A live plan without a server file
identity can still be exported.

**Results.** Full success names the calendar and the number added. If adding
stops part way, the result shows how many were confirmed and, when the last
attempt's outcome is unknown, that more may have been added; check the
calendar before exporting again. There is no retry button and no automatic
retry; nothing already added is deleted.

**Limits.** Every export adds new copies: exporting the same plan again
duplicates its events, also after a restart, and the confirmation warns about
this each time. Adjusting a plan afterwards does not move or delete exported
events; export again to copy the new times, then remove the old events in the
calendar app. Export state is not saved, so closing the app never resumes or
repeats an export, and the saved plans are unchanged by it.

**Manual check (Android Studio).** JVM tests cover the mapping, the flow and
the insert counting with fakes, not the real calendar provider. To check a
device: open `frontend/` in Android Studio, run `demoDebug` on an emulator or
device that has a disposable writable calendar (add one in the calendar app or
device settings; an emulator without one shows only the no-calendar message).
Do not clear app data. Generate a demo plan and note its study-session count;
confirm no calendar prompt appeared before tapping export. Deny once and check
the settings guidance and that nothing was added; export again, allow, cancel at
choice and at confirmation (nothing added), then export once and compare the
new events' topics, times and durations with the plan and the “로컬 시연 계산”
description. Rotate during choice and confirmation. Export the same plan again
to see the duplicate warning and N more copies. For a non-Korean display zone,
check one event's instant against its plan time in Asia/Seoul. For live saved
plans, use the [controlled adjustment server](#controlled-adjustment-server)
with `--scenario normal` (and `conflict` / `plan-not-found` for the unavailable
states); export sends no request, which `requests.jsonl` can show. Record the
variant, device and API level, calendar type, expected and observed counts and
times, without account names. These checks have not been run for this change.

## Verification

This section describes what each kind of check covers. It is not a record of a
fresh run of this checkout; record each run's revision, APK and environment with
its result. Earlier dated device, deployment and emulator runs are kept in the
[archived frontend verification records](https://github.com/snuhcs-course/swpp-2026-project-team-02/blob/6d8af7fe65295f286c881d7d6c059c4844bd633f/frontend/README.md#verification).

- JVM checks cover both flavors, with MockWebServer for HTTP.
- `contract_checks/verify_request.py` checks the request the app serializes
  against a backend revision's source, offline (no server or model). CI uses
  `--backend-ref HEAD`, the backend in the same checkout. It also reports how
  the backend adapted the questions: distinct submitted questions, how many
  matched reviewed bank records, how many remain for model classification,
  the raw `assessment_items` and converted `problem_results` row counts, and the
  reviewed/model/mixed path. Reviewed plus unresolved must equal submitted; the
  app's full 18-question request reports 18/18/0 on the reviewed path.
  `contract_checks/test_verify_request.py` tests the counts, mixed reporting,
  malformed input and the extraction allowlist offline.
- Demo and live flows were run end to end on an emulator and compared with the
  Figma design.
- Plan adjustment: JVM tests cover the request body, response checks, the demo
  rule and the session/adjustment state. The demo flow and the live screens
  (against a scripted local test server, not the backend or model) were run on
  an emulator. Later live adjustment evidence is listed below; it does not
  replace the full isolation procedure described above.
- Adjustment error recovery: JVM tests (MockWebServer) cover the 404/409
  mapping, the reload GET and its identity matching and validation, and
  request sequences such as conflict → failed reload → reload → fresh
  adjustment with no repeated POST. Emulator checks use the controlled server
  in [Controlled adjustment server](#controlled-adjustment-server). Neither is
  evidence about the real backend or model.
- Successive requests: JVM tests (`ApiHttpTest`) send requests back to back on
  one shared client to a local server that answers HTTP/1.0 and closes the
  connection after every response without saying so: an immediate identical
  retry after a route 404, a fresh adjustment right after a reload, and
  adjustments right after loading questions and generating a plan. Each
  request must reach the server once, and the adjustment is still never
  resent automatically. The emulator retest at normal speed is described
  under [Controlled adjustment server](#controlled-adjustment-server). A manual
  device journey is not a repetition of this exact request-count matrix.
- Physical device and deployed backend: only the
  [manual live check](#manual-live-check) below exercises these. Earlier runs
  recorded adjustment as conditional because of an intermittent HTTP 307 that
  needed several explicit retries; its cause is unresolved, and later
  non-reproduction does not establish a fix.

### Manual live check

Use this procedure on a device or emulator connected to a real backend (a local
`python api_server.py` or the public server). It makes real model requests and
writes plans to that server; use the public server only when its owner agrees.
It checks rules the app and backend enforce, not a particular schedule. The
backend sets the workload, but response times vary between runs, and a changed
calendar, date or server revision changes the rows, so do not compare against a
schedule or timing from an earlier run.

1. **Generate.** Choose 컴퓨터활용능력 2급, a preparation start and exam date,
   a level, answers to the example questions (including 모르겠음 at least once),
   and a few weekday windows. Check the answer summary and per-topic scores
   against the answers given, that progress is shown while the plan is made, and
   that the app stays open. In the plan, every study session must lie inside a
   chosen weekday window, after the preparation start and before the exam, and
   must not overlap another session or an imported calendar event.
2. **Reopen.** Force-stop and relaunch the app, open 내 계획, and confirm the
   plan is listed under its number with the same rows.
3. **Adjust.** Open the plan, tap 일정 조정하기, choose one study session and
   adjust it. On success the view
   jumps to the moved session's week; the moved session keeps its topic and
   duration, lies inside the plan's original windows, ends by the exam date and
   overlaps nothing, and every other row is unchanged. Relaunch the app and
   confirm the adjusted rows remain. If no slot fits before the exam, the app
   explains the shortage and the plan stays unchanged.
4. **Generation failure.** Turn on airplane mode during generation. The app
   shows that the plan could not be made, keeps every input, and offers 다시
   시도 and 입력 수정하기. After restoring the network, 다시 시도 generates
   without re-entering anything.
5. **Uncertain adjustment.** Turn on airplane mode during an adjustment. The
   app reports that the result cannot be confirmed, keeps the earlier rows, and
   blocks further adjustment of that plan. After restoring the network, 최신
   계획 불러오기 must succeed before a new selection can be submitted; the app
   never resends the earlier request by itself.
6. **Input checks.** Confirm the form blocks: no study weekday, a window ending
   after midnight, and an exam date before the preparation start. A period whose
   windows give no usable time returns the insufficient-time explanation with
   입력 수정하기.

Record the APK's workflow run or build command, source commit and signature
check; the device model, Android version and network type; the API base URL and,
when known, the backend revision; timestamps of generation and adjustment; and
every failure, delay or retry as it happened. Record each HTTP 307 on
adjustment with its time and the number of retries; a successful retry does not
show that it is fixed. To check server-side persistence across a restart, see
the [deployment guide](../deploy/README.md#verification).

### Controlled adjustment server

`test_support/adjustment_server.py` is a test-only stand-in for the API, for
repeating adjustment error and recovery cases on an emulator. It uses the
Python standard library only, calls no AI service, reads no backend settings,
profile or `.env`, and keeps plans in memory: every start begins from the same
state, so restarting it is the reset. It serves the example questions (the
unit-test fixture), plan generation, adjustment and the plan list.

Generation returns plan A first and plan B second (then A, B again). Both use
generated-plan identities, B has the same study IDs as A, A has a long quoted
topic and external rows, and a third stored plan C is never generated, so it
must never appear in the app. Generation records the `exam_date` the app sent
for the returned plan. An unscripted adjustment answers 404 `PLAN_NOT_FOUND`
for an unknown file, 422 unless the body has exactly the current app's five
fields (`schedule_csv_file`, `schedule_id`, `schedules`, `weekly_availability`,
`exam_date`), 409 `PLAN_CONFLICT` when the sent rows differ from the stored
ones, and 422 when `exam_date` is missing, null, malformed, or differs from the
recorded one. Otherwise the chosen study row moves 7 days later and is saved,
unless the moved session would end after the recorded exam date: then it
answers 422 `NOT_ENOUGH_TIME` and saves nothing. A plan this server process
did not generate has no recorded exam date and gets the backend's fixed
recreation message, so generate plans again after restarting the server.

This is a simulation for app serialization and error handling. The fixed 7-day
move is not the backend's scheduler, and the strict five-field check is
stricter than the backend, which accepts an omitted `exam_date` for plans with
a stored deadline. Neither its successes nor its rejections are evidence about
production scheduling; the backend's deadline rules are tested against the
real handler with `backend/test_support/fixed_live_e2e_server.py`.

| `--scenario` | Scripted behavior |
| --- | --- |
| `normal` | No scripted failures |
| `plan-not-found` | A is pruned before its first adjustment: 404 `PLAN_NOT_FOUND` |
| `route-not-found` | Adjustment and plan list answer 404 `NOT_FOUND` (old server or wrong URL) |
| `conflict` | First adjustment: another client changes A, then 409 `PLAN_CONFLICT`; first list read 500; later reads list the changed A |
| `unknown-conflict` | First adjustment 409 with an unknown code, second 409 with an HTML body; nothing changes |
| `timeout-after-save` | First adjustment saves A, then withholds the response for 125 s (past the app's 120 s deadline) |
| `timeout-without-save` | First adjustment saves nothing, withholds for 125 s, then closes without a response |
| `invalid-readback` | First adjustment 409; list reads 1–4 are malformed JSON, no `plans`, duplicate row IDs, A listed twice; then valid |
| `readback-missing` | First adjustment 409 and A disappears; the list holds B, C and a similarly named plan |
| `legacy-plan` | Generated plans count as saved before exam dates were stored: every study adjustment gets 422 with the fixed recreation message, and nothing is saved |

```bash
# from frontend/: build a live APK for the server, start it, install
bash ./gradlew assembleLiveDebug -PlicensePlanner.apiBaseUrl=http://10.0.2.2:8765/api/v1
python3 -I test_support/adjustment_server.py --scenario conflict --port 8765 --output-dir "$(mktemp -d)"
adb install -r app/build/outputs/apk/live/debug/app-live-debug.apk
```

In the app, create two plans (A, then B with different windows), open A from
내 계획, tap 일정 조정하기, choose a study session and adjust it. Every request, response
status and scripted event (for example `saved`, `not-saved`,
`changed-elsewhere`) is appended to `requests.jsonl` in the output directory;
count POSTs and GETs there, since a screenshot cannot show that nothing was
resent. Stop the server with Ctrl+C and start it again for the next case.

The server closes the connection after every response, like the backend, so
it also exercises quick successive requests. Run these without waiting
between actions (each tap within about 5 s of the previous result):

- `route-not-found`: after the route error, tap 다시 시도 twice. Each tap adds
  one `POST /api/v1/schedules/adjust` with status 404 and the same body to
  `requests.jsonl`, and the route message stays; the plan never asks for a
  reload.
- `conflict`: after the 409, reload (500), reload again (200), then choose a
  session and adjust straight away. The log shows POST 409, GET 500, GET 200,
  POST 200, and the last POST carries the reloaded rows and A's original
  windows.
- `normal`: generate a plan, adjust a session, then adjust another one right
  away; both POSTs return 200. Choose an exam date at least a week after the
  chosen session, or the simulated move is refused with `NOT_ENOUGH_TIME`.
- `legacy-plan`: create A and B, open A and adjust a study session. The error
  panel shows 이 계획에는 시험일 정보가 저장되어 있지 않아요. 홈의 '계획 생성'에서
  새 계획을 만든 뒤 그 계획에서 조정해 주세요.; A and B keep their rows, the session
  stays selected, and `requests.jsonl` shows a single POST with no automatic GET or
  generation. The failure footer offers 다시 시도 and 시간 직접 옮기기 only; Back
  returns to A's plan view, which shows no recovery alert, and then to the list.

These checks show how the app handles the scripted responses. They are not
evidence about the real backend or model.

Passing CI's unit tests, contract check, coverage, build, and lint is offline
evidence only. CI's separate gated emulator job runs the backend-free
[demo Compose UI tests](#demo-compose-ui-tests) and the
[live instrumentation test](#live-instrumentation-test) against the fixed-response
backend fixture. Live model planning, the deployed server and live UI/device
behavior still need the manual live and emulator checks above.

## Evaluation inputs

Fixed inputs for repeatable plan-quality and performance checks. Use the APKs
from `assembleDemoDebug`/`assembleLiveDebug` (or CI's `android-debug-apks`
artifact), and record the APK SHA-256 and the backend commit with each result.
Both cases choose 기본 내용은 알아요 and answer every example question
correctly, with preparation starting 2026-10-19. The demo results below were
observed on 2026-10-17 with the earlier five-question build (answers B, B, A, A,
C) and the earlier demo workload rule; the 18-question bank has more topics and
the demo now fills every free minute, so re-observe them before comparing. With
every window filled, case A's recorded moves no longer apply: adjusting a session
is expected to report 옮길 수 있는 시간이 없어요, as in case B, and the session can
still be moved with 시간 직접 옮기기. This expectation has not been re-observed.

| Case | Exam date and study windows | Demo result (five-question build, 2026-10-17) |
| --- | --- | --- |
| A: adjustment | 2026-12-14; Mon 18:00 for 2 h, Tue 18:00 for 1 h, Wed 18:00 for 2 h | Six sessions. Adjusting `study-1` moves it to 10/26 19:00–20:00; adjusting it again moves it to 10/28 19:00–20:00. |
| B: no free slot | 2026-11-02; Mon, Wed, Fri 18:00 for 1 h | Six sessions fill every slot; adjusting one reports 옮길 수 있는 시간이 없어요. |

In the live build, the backend sets each date's total and the topic split, and
the 18 reviewed questions need no model classification, so repeated runs should
return the same rows unless the model call fails. Run each case several times
to check that and the response time. Check
the returned `schedules` against the inputs: sessions inside the chosen windows,
no overlaps, everything before the exam date, topic coverage, and response
time. Live adjustment results mean nothing until the backend dependency in
[Plan adjustment](#plan-adjustment) is met.

## Study reports

Every study session in the plan view (내 계획) of a new or reopened plan, and
in 일정 조정, shows its report, or 아직 기록하지 않았어요, with a separate
공부 기록하기 / 기록 수정하기 action under the row. Existing calendar rows have no
action. The action does not select the session for adjustment, and closing the
editor returns to the same week with any selection unchanged. It waits while a
request or save runs (it is disabled during a save or an adjustment).

A new report starts on the session's scheduled day, by the device's local date
(a 19:00 session can be reported earlier that day). An unreported session on a
later date shows 일정 당일부터 기록할 수 있어요 instead of the action, and the
editor does not open for it. The date is read again whenever the rows are shown
and when the editor opens, so after midnight the session offers 공부 기록하기
once its week is shown again (for example after changing weeks or reopening the
plan). A session that already has a report keeps it and stays editable, even
after an adjustment or move places it on a later date.

The editor shows the plan, topic, scheduled time and planned duration, then a
진행률 bar with a typed percent field beside it (whole numbers 0 to 100), then
the status (다 했어요 / 일부 했어요 / 못 했어요). A new report opens at 0% with no
status selected. 다 했어요 sets 100% and 못 했어요 sets 0%; 일부 했어요 keeps a
value from 1% to 99% and sets 50% from 0% or 100%. Any bar or field input
selects the status for its value, even when the value does not change: 100% is
다 했어요, 0% is 못 했어요 and anything between is 일부 했어요. So tapping the bar
at 0%, typing 0, or a TalkBack decrease at 0% records 못 했어요, while only
focusing the field selects nothing. The app does not ask for actual minutes.
Invalid entries (blank, above 100, negative, decimal or text) show an error
beside the field, a missing status shows an error beside the status choices,
and either keeps the saved report. 기록 저장하기 / 기록 수정하기 saves explicitly
and returns to the plan or session detail unless the saved report offers a follow-up. 취소 or back
writes nothing before saving. Rows show the saved status and percent (for
example 일부 · 40%) apart from the scheduled duration.

If the save fails, the editor says 공부 기록을 저장하지 못했어요 and offers
다시 저장하기; after closing it, the row shows the edit with 저장 안 됨 and the plan
screen offers the same local retry. See **Saving a study report** above for
blocking and device-local limits. Reports do not change the schedule, are not
sent to the server or the calendar, and do not estimate mastery; there is no
skip (이미 아는 내용이에요) action and no history of earlier reports.

## Remaining study re-planning

Saving **못 했어요** or **일부 했어요** on a ready plan with entered study windows
offers **빈 시간에 이어서 공부하기** when that session has minutes left: its
scheduled minutes less the reported percent of them, less any minutes that a
follow-up session already took over. Saving the
report reads no calendar and sends no request. **나중에** returns to the plan
view or session detail where the editor was opened, with the report saved and
the schedule unchanged.

This offer replaces the session with a fresh row for the remainder. It is not the
session page's 남은 N분 이어서 공부하기 (live plans only), which keeps the session
and adds one session for its rest through the add request.

Opening the offer checks calendar read access and lists up to three times on
different dates in the usual study band before the exam. Each suggestion shows
the topic, remaining duration and whether it is outside the entered windows.
Remainders under 30 minutes need adjacent study that brings the continuous
session to at least 30 minutes. Confirmation re-reads the calendar. A new
overlap clears the selection and refreshes the suggestions. Denied access, an
unreadable calendar and no suitable time each offer a return to the plan.

Live sends a remaining-mode request with one session, its chosen
`new_start_date`, and `confirm_outside_availability: true` only for a confirmed
outside-window time. Demo saves locally. The new row starts without a report
and the original report remains associated with its original ID. The follow-up
uses the save and reload behavior below. Calendar export stays separate.

The plan view of a generated or reopened plan offers **남은 공부 다시 계획하기**
(일정 조정 does not) independently
of single-session movement and reporting. Its scrollable review identifies the
selected plan, each current study row's status and planned minutes, progress and
remaining minutes, and the total. Cancel writes nothing. A zero total shows
다시 배치할 남은 공부가 없어요 with no request or save. Explicit confirmation
(**남은 공부 다시 배치하기**) submits exactly one batch. The result lists the
accepted session count/minutes and complete dated times; 계획 보기 returns to
the plan view it started from, at the first affected week. Back, 취소 and
계획으로 돌아가기 return to that plan view too. A first-fit failure preserves the original plan and says the
current placement rules could not fit the whole batch.

The live request uses `POST /schedules/adjust` with `mode: remaining`,
`schedule_csv_file`, the complete `schedules`, original `weekly_availability`,
`availability_overrides`, `preparation_start`, `exam_date`, captured `replan_from`,
and derived `remaining_sessions` only. Instructions contain `schedule_id`,
`remaining_minutes` and `replacement_schedule_id`. Ordinary window-search requests
omit all manual fields. After a confirmed calendar-free preview, every item also
carries its `new_start_date` and the top level carries boolean
`confirm_outside_availability`, true when any destination is outside the entered
windows. Top-level `schedule_id`, `new_start_date` and `confirm_external_overlap`
remain absent. Reports, keep digests,
calendar occurrence keys and local ordinals remain local. The batch is deterministic
and makes zero provider requests. An unsupported server shows update guidance
without falling back to generation or another adjustment mode.

Review, dispatch and saving hold the selected source against competing mutations,
calendar/manual reviews, exports, report/draft edits and plan switching. Existing
unsaved work anywhere in the collection must be resolved first, including a closed
report or keep card. Foreground calendar notice reads wait until review/request
releases its source. The ordinary remaining-work operation reads no calendar and
writes no phone events; it uses retained external rows. Existing foreground notice
checks and a later explicit calendar export remain separate operations.

After a no-fit, 「캘린더에서 빈 시간 찾기」 requests read permission on that
explicit tap and previews a complete batch in the same usual band as single-session
search. It excludes kept rows, calendar occurrences and earlier placements, and
starts no earlier than preparation, `replan_from` and the next current minute,
rounded up to 10 minutes. Each placement must form a continuous session of at
least 30 minutes and may join an existing study row or an earlier placement.
The batch must preserve the minimum for affected future sessions. A missing
fit proposes no partial batch. The preview
shows every topic/date/time/minutes and one-time outside-window labels.

「이번 한 번만 이 시간으로 다시 계획하기」 re-reads the calendar and recomputes
the batch. Changed times require a new confirmation; identical times enter the
same durable lifecycle below. Live validates exact returned starts; demo applies
the same destination rules locally. The server validates the supplied times and
does not search. A server that rejects the optional item fields shows
「서버 업데이트가 필요해요」 without retry. Movement-code rejections offer
「다시 찾기」; uncertain outcomes still require reload. Denied/unavailable/no-time
states preserve the plan and reports and offer returning to the plan view to move
rows individually with 일정 조정하기 and 시간 직접 옮기기.
Calendar timing and identities stay on the device; only confirmed starts are sent.

Before a live POST the complete v5 collection, all reports/keeps and the independent
saved creation draft are saved with a generic reload-required marker. A failed
pre-save sends nothing; local recovery restores the previous committed snapshot
and requires a fresh review. Lost/malformed responses, conflicts and server/storage
failures require explicit selected-plan reload, with no mutation replay after
restart. Accepted rows show saving, saved, or unsaved accurately; **다시 저장하기**
retries only that captured local snapshot and settles only its matching result.
Existing v1–v7 collections still load without rewriting; explicit saves use v8.
Replaced partly/missed source reports remain stored under their old IDs and leave
the current schedule, and the minutes they had credited stay in progress as
carried minutes. The fresh remainder starts unreported. Calendar copies need
the existing separate export flow and are never synchronized by this action.

## Remaining study calculation

Remaining work uses each current study row's scheduled whole minutes: done → 0,
missed or unreported → the full duration, partly → planned × (100 − percent) ÷ 100
rounded up to whole minutes, in every case less the minutes that follow-up
sessions took over and never below zero. A done (100%), partly 25%, missed (0%) and unreported
set of four 60-minute rows contributes 0 + 45 + 60 + 60 = 165 minutes, and a
45-minute row at 33% contributes 31. A partly report never leaves zero: at 99% a
60-minute row leaves 1 minute and a 120-minute row leaves 2. This includes older
reports that were converted from actual minutes at or above the planned time,
which used to leave nothing and now leave that remainder. The remainder is
placed only under the existing short-remainder rules. Overdue, in-progress and future
unreported rows all contribute their full duration; external rows and reports for
absent rows contribute nothing.

In this calculation (the demo screen and the offer after a report) unreported rows
retain their IDs; the live plan-view re-plan gives every placement a fresh ID.
Positive reported remainders receive fresh IDs above current study rows, all
historical report and calendar acknowledgment keys, and the IDs of follow-up
links and carried minutes. Reports and acknowledgment maps stay under their original IDs; new rows
start unreported. Re-planning an unreported remainder uses its current duration,
so previous progress is not subtracted again. Unsupported durations or
exhausted numeric IDs are refused visibly.

The local demo batch places complete sessions in source start/end/numeric-ID
order from the next minute, within the original preparation/exam bounds and
effective study windows, including overnight carry-in and whole-week overrides.
It avoids retained study/external rows and preserves existing protected overlaps.
A failure to fit any whole session rejects the complete batch. This deterministic
operation has no network, model or calendar dependency.

## Reassessment during a plan

The plan view offers **다시 진단하기** right after **남은 공부 다시 계획하기**.
It is disabled under the same shared rule as remaining-study re-planning: another
plan operation or an unresolved reload blocks it, and a plan without its
preparation start, exam date or study windows shows the existing recreation
guidance. When the exam has passed or no unreported study row starts from the
current minute on, it shows **바꿀 수 있는 남은 공부가 없어요**. Nothing is read
or sent until it is tapped.

The quiz uses a separate set of 18 authored example questions with the same
topic coverage as the first diagnostic. It is labeled as differing from the
first diagnostic and as neither an official nor a validated assessment, and
each question offers 모르겠음. **결과 보기** needs every answer. The results
show each question's answer, correct answer and explanation, and each topic as
**처음 진단 N%** → **이번 진단 M%**, with no pass or mastery prediction. Results
are discarded on leaving unless the update is confirmed; a confirmed update is
kept as a record in the plan's 재진단 기록 (see the plan detail above).

**남은 공부에 반영해 보기** previews the change without saving it. Only future
unreported study rows change, and only their topics: dates, times and total
minutes stay fixed, and a row may split into back-to-back pieces where one topic
ends and the next begins. Past rows, a row in progress, reported rows, external
rows, the exam date, the preparation start and the study windows stay unchanged.
Live sends the selected plan's study reports (status and actual minutes) for an
agent to consider alongside the existing topic workload and new scores. The agent
chooses the allocation; the backend checks weak-topic coverage, minimum 15-minute
pieces and every original interval. Live review-only rules apply ONLY to scores
at least `min(certification passing_score + 10, 100)`, when at least 95% of a
topic's original total is still revisable, or existing reports sum to at most 10
actual minutes. Missing reports are unknown. The agent chooses
one topic-specific continuous review and explains its duration; the backend
checks `max(chosen duration, 15 minutes)` and a reduction from an original
remainder over 15 minutes. Low-scoring topics are excluded from both rules.
High-scoring topics satisfying neither condition have no per-topic reduction
limit or minimum review allocation and may receive zero even below 100%.
Only topics below the high-score threshold require low-score coverage.
For net increases in weak-topic time, the Live agent declares each topic's review
duration and proposed gain over its original remainder. Each gain covers at
least one review (minimum 15); only proven physical infeasibility permits a
15-minute minimum alternative. A concentration cap prevents a few topics from
taking all extra time. Unknown/missing study is passed as null, not zero.
The agent chooses budgets; the backend places exact budgets and verifies them.
The original total time is preserved,
so freed time is allocated elsewhere rather than removed from the plan.
Already shorter intervals remain indivisible.
Unreported past study is not treated as completed. Demo retains its labeled local
score-based simulation. The preview lists each topic's minutes before → after
with the same total, and every changed session with its date, time and old → new
topic. **바뀌는 남은 공부가 없어요** and too little remaining time to re-split
both leave the plan unchanged.

**이대로 바꾸기** applies the previewed result once; **바꾸지 않기** sends
nothing. The update uses the remaining-study lock, the durable reload gate,
uncertain-outcome reload and local-only **다시 저장하기** described above. A
result that differs from the preview is treated as uncertain. If a revisable
session starts before confirmation, the preview is out of date and
**다시 미리 보기** asks again with the same answers. **계획 보기** returns to the
plan view at the week of the first changed session. Reports, calendar
acknowledgments and kept conflicts stay under their original IDs, and new pieces
get fresh study IDs. Calendar copies exported earlier keep their old topics;
export stays the separate existing action.

Demo uses bundled copies of the 18 questions, computes a local score-based
simulation with the same preservation/minimum-length guards, and saves on the device.
Its allocation can differ from the live agent's proposal and keeps the local-demo label.
It makes no network or calendar request. Live loads
`GET /certifications/{id}/reassessment-questions` and sends
`POST /schedules/adjust` with `mode: "reassessment"`, first with `commit: false`
for the agent preview and then with `commit: true`, the approved rows and their
signed `preview_token` after confirmation. Confirmation does not ask the model
again. The preview shows a factual summary of the progress supplied to the agent;
unverified model prose is not rendered as a mastery assessment. The backend in
this checkout implements both endpoints. Live requires deploying that version;
older servers show **서버 업데이트가 필요해요** and never substitute demo questions.

## Adding a certification

The certificate step, copy, topic labels and demo data all come from one local
catalog, so a new exam needs these steps (no screen edits):

1. **Catalog entry.** Add a `Certification` to `Certifications.all` in
   `domain/Certifications.kt`: `id` (the backend's certification ID), `name`,
   card copy (`cardOverline`, `cardBody`, `cardSymbol`), exam copy
   (`examDateLabel`, `scopeNote`, `examInfoTitle`, `examInfo`, `planScopePrefix`),
   the level step (`levelPrompt` and one `selfAssessments` sentence per
   `CurrentLevel`; the sentence is sent in the plan request), and `exportSuffix`
   (end of the calendar description's plan line; the export-line regex reads
   every catalog suffix, so keep it distinct).
2. **Topic map.** Fill `topics` (`CertificationTopics`): `byQuestionId` maps the
   bank's onboarding question IDs to local topic labels (add label constants to
   `LocalTopics` if needed) and `order` lists the labels, ending with
   `LocalTopics.UNCLASSIFIED`. Question IDs that are not listed show as
   unclassified. The labels are display assumptions, never sent to the server.
3. **Demo fixtures** (demo flavor). Add the onboarding questions to
   `DemoQuestionFixture.byCertification` and the reassessment questions to
   `DemoReassessmentFixture.byCertification`, both keyed by the same ID. An ID
   without an entry fails to load with a configuration error; demo never falls
   back to another certification's questions.
4. **Support note.** Update `Certifications.supportNote`, the line under the
   certificate step's list.
5. **Backend.** Add the plan catalog entry, selector entry, question bank and
   bank mapping, and run the catalog consistency test, following "자격증 추가와
   확장" in [`backend/DEVELOPER_GUIDE.md`](../backend/DEVELOPER_GUIDE.md).
   Enable the selector entry only when the backend is ready.

IDs outside the catalog are rejected: a stored draft or plan with one is not
restored, and a plan request for one is not built (the form stays incomplete).
Selecting a different certification clears the loaded questions and answers but
keeps dates, level and study windows. Add JVM tests for the new topic map and
fixtures, and run both flavors' unit tests, builds and lints (see Checks).

## Known limitations

- Written exam only; practical-exam support is an open decision.
- Physical-device evidence is limited to a few recorded single-device runs
  (see [2026-10-30–31 device report](https://github.com/snuhcs-course/swpp-2026-project-team-02/blob/6d8af7fe65295f286c881d7d6c059c4844bd633f/docs/iter3-HE/03_device_verification.md)); it is not broad
  device or reliability coverage. TalkBack support is incomplete.
- Deployed adjustment can intermittently fail with HTTP 307; the cause and fix
  remain unverified.
- The 18 selected questions sample each major section of the written syllabus
  with one to four items, so a single answer can move a topic score a long way.
  Their teammate content review is still pending. They are mapped to the
  2024–2026 syllabus; the official 2027–2029 comparison is done, but its
  findings (IDs 6/8 Windows basis, IDs 9–12 section rename, ID 10 remap, no AI
  basics, AI ethics or ICT convergence items) are left to a separate 2027
  update, so from 2027-01-01 the questions are behind the current syllabus. See
  the [question-bank notes](../backend/DEVELOPER_GUIDE.md#문항-은행-유지보수).
- Live reassessment needs this backend version deployed with the reassessment
  question route and adjustment mode; deployment is not verified by offline tests.
  The 18 reassessment questions are drafts awaiting a teammate's review, and
  their one to four items per topic make topic scores noisy.
- Calendar checks are foreground snapshots and explicit action reviews. Background
  monitoring, synchronization and system notifications remain outside the flow.
- A 500 `STORAGE_ERROR` from adjustment or reload is shown as a generic server
  failure with retry, not as a storage problem. Retrying cannot succeed until the
  saved plan file on the server is repaired; the plan stays viewable and unchanged.
- Unsaved form edits are held in memory. An explicitly saved creation draft and
  the generated-plan list can be reopened on the same device.
- Live plans pass through the OpenRouter Luna model, but with the 18 reviewed
  questions it decides neither the amount nor the dates: the backend sets each
  date's minutes from the usable entered time, keeping P9 recovery time on plans
  with six or more study dates, and splits them by score. A model failure or timeout still
  fails generation, and unreviewed questions still need model classification.
- Demo plans follow the local rule in [Flavors](#flavors). They fill every free
  minute and are not an estimate of the preparation the exam needs. The
  2026-10-17 demo evaluation results predate this rule.
- Proven live insufficient capacity arrives as HTTP 422 and is shown as described
  in [Validation errors](#validation-errors), with retry and “입력 수정하기”. It
  does not open the demo shortfall screen; the warning-origin exam-date editor
  remains demo-only.
- Open question: whether learners mean the entered study time as a limit or a
  target, and how they prefer work spread across weekdays. Plans currently
  use the usable entered time, less P9 recovery time where it applies; user
  testing has not settled this.
- Proven insufficient time is explained only in the free-text 422
  `error.message`; whether to add structured shortfall fields to the API is
  undecided.
- Validation wording depends on the backend's free-text `error.message`. If that
  text changes, the app shows the neutral fallback until the mapping is updated.
- The app shows them under “계획 요약” in a plain gray box, without the AI tag, so the label does not claim model authorship.

## Storage tests on Windows

JVM storage tests use `hostAtomicFile` on Windows: AndroidX assumes POSIX replacement
semantics for `File.renameTo`, whereas Windows refuses an existing destination. The
test-only adapter uses `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`, real files and fsync,
and propagates failures without a delete-first or non-atomic fallback. Other hosts
and all application variants retain unmodified AndroidX `AtomicFile`.
`AtomicFilePlanStoreIntegrationTest` additionally verifies replacement, interrupted
writes, legacy backup recovery and failed-write retry with real AndroidX on Android.

## 연결 오류 복구 재현 (Demo debug 전용)

Calendar success feedback is shared through `CalendarHomeState.complete`: completed creation,
session edits, reports, plan/exam changes, reassignment, assessment, calendar synchronization/export
and committed deletion use the load indicator's position, check and 1.8-second hold/fade.
Events wait while another route, preview, today's popup, drawer or undo state covers the calendar,
and are consumed once shown. Browsing/cancellation and unsuccessful saves do not produce success
events. Save retries publish feedback only after persistence succeeds; deletion keeps its undo UI.

에뮬레이터에 Demo debug APK를 설치한 뒤 다음 화면을 직접 열 수 있습니다.

```powershell
adb shell am start -n com.swpp.licenseplanner.demo/com.swpp.licenseplanner.ui.screens.NetworkRecoveryDemoActivity
```

화면은 별도 메모리 계획과 기기 내부 `127.0.0.1` 서버를 사용합니다. 실제 저장된 계획,
기기 토큰, 휴대폰 일정, 외부 API를 사용하지 않습니다. Live 및 release에는 포함되지 않습니다.

- **① 재시도 성공**: 전송 전 연결 오류 후 한 번 자동 재시도합니다. 실제 POST는 한 번이고 잠금은 없습니다.
- **② 전송 전 실패**: 자동 재시도까지 실패합니다. 실제 POST와 잠금은 모두 0개이며,
  ‘연결 정상화’ 후 다시 적용할 수 있습니다.
- **③ 전송 후 끊김**: 서버 반영 후 응답을 끊습니다. 해당 계획만 잠기며 자동 재전송하지 않습니다.
  주 버튼이 ‘최신 계획 불러오기’로 바뀝니다. 복구하면 서버에 반영된 변경은 제외하고
  남은 이동 예정 내용을 그대로 이어서 적용할 수 있습니다. 전부 반영됐더라도 ‘적용하기’로
  완료합니다. 이때 이동 요청은 재전송하지 않으며, 기존 로딩 표시 위치에 완료 문구와 체크가 표시됩니다.

각 시나리오를 선택한 뒤 미리보기의 ‘적용하기’를 누르세요. ‘처음부터’는 테스트 데이터만 초기화합니다.
`RequestTransmissionTest`는 별도로 실제 TLS 핸드셰이크 실패와 전송 후 연결 종료를 검증합니다.
테스트 리소스 `localhost-retry.p12`는 localhost 전용 공개 테스트 인증서이며 앱에 포함되지 않습니다.

### 공휴일 캘린더와 바쁜 시간

공휴일 전용 캘린더의 종일 일정은 달력에 표시하되, 충돌 검사 및 계획 생성·조정의
`busy_schedules`에서는 제외합니다. Google의 `#holiday@group.v.calendar.google.com`으로
끝나는 캘린더 식별자 또는 읽기 전용 캘린더의 정확한 공휴일 이름을 사용합니다
(`CalendarHolidayPolicy.kt`의 허용 목록). 캘린더 이름은 기기 안에서만 판별하며 서버로 보내지 않습니다.
일정 제목으로 공휴일을 추측하지 않고, 일반 종일 약속과 출처를 식별할 수 없는 일정은
기존처럼 바쁜 시간으로 유지합니다. OEM별 임의 이름의 공휴일 피드는 추가 식별 정보가 필요할 수 있습니다.
`CalendarHolidayPolicyTest`, `CalendarMoveTest`, 실제 Calendar Provider를 사용하는
`CalendarProviderIntegrationTest`에서 표시·충돌·배정 경로와 일반 종일 약속 보존을 검증합니다.

공부 선호 시간 구성 화면은 기본 달력과 같은 일요일–토요일 순서로 표시합니다.
표시 주는 일요일부터 시작하지만 서버의 주별 예외 키는 기존 월요일 기준을 유지합니다.
`AvailabilityWeekDisplay.kt`에서 각 열의 실제 날짜를 저장 주로 변환하므로, 일요일·월요일을
함께 칠해도 각 날짜의 추가·휴식 설정과 한 번의 실행 취소가 보존됩니다.
