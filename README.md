# License Planner

License Planner is an Android app for certification exam preparation. It builds
a study calendar from a diagnostic assessment, an exam date, and weekly
availability. Learners can record progress and revise their plans as they study.

## Install or build the app

**Install the signed Android APK.** On Android 8.0 (API 26) or later, install
`app-live-release.apk` from the team's `Prod APK` workflow artifact. The
workflow requires GitHub access to download its artifacts. See the
[release APK guide](deploy/README.md#release-apk) for download and installation.
The release connects to the deployed API configured when it was built.

**Build from source.** Open `frontend/` in Android Studio and sync Gradle. Use
JDK 25, Android SDK Platform 36, and Build-Tools 36.0.0. Start an Android
emulator or connect an Android device with USB debugging enabled.

- For the offline build, select `demoDebug` and run `app`, or run
  `./gradlew installDemoDebug` from `frontend/`.
- For the backend-connected build, start the [local API](#backend), select
  `liveDebug`, and run `app` on the emulator. The emulator build defaults to
  `http://10.0.2.2:8000/api/v1`. For a phone or a different API, see the
  [live build instructions](frontend/README.md#live-backend).

## Features

The live app in this checkout supports 컴퓨터활용능력 2급 필기, 공인중개사 1차,
and 주택관리사보 1차. The offline build covers 컴퓨터활용능력 2급 필기.
The 컴퓨터활용능력 diagnostic uses authored practice questions.

- **Study planning.** Take a diagnostic assessment, set weekly study windows
  with per-week changes, and generate a plan. Plan setup can be saved as a draft.
- **Calendar and progress.** View schedules by year, month, week, or day. Check
  for conflicts with device calendar events and copy study sessions to a chosen
  calendar. Record how much of a session you completed and see progress by
  plan and topic or across all visible plans.
- **Schedule changes.** Move sessions, find free time for follow-up study,
  replan unfinished work, or change an exam date.
- **Reassessment.** Review past diagnostic attempts and preview how a new
  assessment changes the topics of future unreported sessions while keeping
  their scheduled times.

See the [Android guide](frontend/README.md) for behavior by build flavor and
[known limitations](frontend/README.md#known-limitations).

## Repository layout

```text
project/
├── frontend/             # Android app (Kotlin, Jetpack Compose)
├── backend/              # Python API, agents, planners, tests and guides
├── deploy/               # Production server templates, checks and release guide
├── docs/                 # Testing workflow, plan-quality and reassessment notes
├── scripts/              # Test-evidence validator, unit-tested in CI
├── calendar-prototype/   # Web prototype the Android calendar screens follow
└── README.md             # Repository overview and guide index
```

## Documentation

| Guide | Covers |
| --- | --- |
| This README | Product scope, quick start and guide index |
| [`backend/README.md`](backend/README.md) | Backend setup and configuration, offline checks and coverage, scenario runners, the fixed-response fixture and live model checks |
| [`backend/DEVELOPER_GUIDE.md`](backend/DEVELOPER_GUIDE.md) | Internal architecture, validation, scheduling and storage rules, question-bank maintenance |
| [`backend/FRONTEND_INTEGRATION_GUIDE.md`](backend/FRONTEND_INTEGRATION_GUIDE.md) | HTTP contract used by the Android app: payloads, errors, deadlines and reload recovery |
| [`frontend/README.md`](frontend/README.md) | Android build, flavors and signing, app behavior, calendar permissions, verification procedures, and known limitations and open questions |
| [`docs/agent-comment-rationale.md`](docs/agent-comment-rationale.md) | AI 코멘트의 현재 범위, 주제별 배분 근거 설명의 미구현 요구사항과 리뷰 안내 |
| [`docs/testing-workflow.md`](docs/testing-workflow.md) | Local affected checks, task-specific filters, handoff evidence, review reuse and a bounded daemon comparison |
| [`deploy/README.md`](deploy/README.md) | Server topology, installed-state inspection, updates and backups, release APK and operational checks |

Package READMEs (for example `backend/schedule_adjuster/README.md`) describe
their own command-line tools.

## Backend

The existing backend project is in [`backend/`](backend/). Backend commands and
paths in its documentation are relative to that directory. Start by reading
[`backend/README.md`](backend/README.md) and
[`backend/FRONTEND_INTEGRATION_GUIDE.md`](backend/FRONTEND_INTEGRATION_GUIDE.md).

Run the API from the repository root with Python 3.14, the version used in CI.
Activate the `swpp` Conda environment first if you use it for this project.

```bash
cd backend
python api_server.py
```

The API defaults to `http://127.0.0.1:8000/api/v1`. Study-plan generation and
automatic schedule adjustment call OpenRouter, by default model
`openai/gpt-6-luna`; the server's `OPENROUTER_MODEL` setting can replace it.
Manual moves and the remaining-work batch use deterministic server placement. Configure
`OPENROUTER_API_KEY` in the backend process environment or `backend/.env`. Never
put API keys in frontend files. `.env` files and local
availability profiles are excluded from Git.

## Continuous integration

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on pull requests and
pushes to `main`, on manual dispatch, and daily at 00:00 UTC. It runs the three
offline backend unit suites in `backend/tests/` with coverage (not the scenario
runners in `backend/scenarios/`) plus unit tests for the evidence validator in
`scripts/tests/`, and the Android unit tests, request contract check, coverage,
debug APK builds, and lint. Only after both of those jobs succeed, a third job
starts the fixed-response backend fixture and runs the demo Compose UI suite
and the live API instrumentation suite on one API 35 emulator, using an emulator
action pinned to a full commit SHA. Both suites are attempted and either failure
fails the job; separate reports and UI diagnostics are retained. Commands and
report locations are in
[`backend/README.md`](backend/README.md#checks-and-coverage) and
[`frontend/README.md`](frontend/README.md#checks). CI uses no OpenRouter key or
deployed server. Demo UI tests cover screen interactions with local demo
behavior; live instrumentation covers controlled API integration. Neither
verifies live model planning, production activity wiring or physical devices.

## Deployment

The public API is `https://team2.swpp-2026-b.snu.ac.kr/api/v1` (HTTPS, terminated by the
school gateway), served by the shared CPU server through Nginx. Its systemd and Nginx templates, how to
inspect the installed revision before an update, plan backups, the read-only
public check and the signed release APK are documented in
[`deploy/README.md`](deploy/README.md). This checkout does not establish which
revision or configuration the server is running.

The checked-in production configuration requires a per-installation device token
(`Authorization: Bearer <token>`) on every plan route, stores each token's plans
in its own directory, disables the shared availability profile, and limits
generation and adjustment per token, client IP and server process. Health,
certifications and questions stay public. The token identifies an installation,
not an account; there is no sign-in, token recovery or plan transfer. Current
builds send it over HTTPS to the school gateway, which forwards plain HTTP on the
campus network. APKs built before 2026-11-30 still use the legacy cleartext host,
where anyone on the network path can observe and replay it. The
limits are kept in process memory and reset on restart. A pre-token backend must
never return to public service. The deployment guide gives the coordinated
backend and APK cutover, including the one-time reviewed wipe of legacy demo
plans and the release verification sequence.
