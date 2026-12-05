# License Planner

This repository is organized into separate application areas:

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

To run the API locally:

```powershell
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

## Frontend (Android)

[`frontend/`](frontend/) contains the Android app for the MVP, covering
preparation for the 컴퓨터활용능력 2급 written exam (필기) with authored example
questions, not an official or validated assessment. The default `demo` build
runs without a backend. The `live` build calls the API: local debug builds
default to this checkout's backend at `http://10.0.2.2:8000/api/v1` from the
Android Emulator, and release builds require an `https://` URL, normally the
public endpoint under [Deployment](#deployment).

The app opens on a calendar with year, month, week and day views and a plan
drawer. Plans are created through an example-question assessment and weekly
study windows painted on a grid, with per-week changes and device-local drafts.
Each plan has a detail page with progress against the expected pace, time per
topic, reassessment history, rename, deletion and exam-date change; a combined
page sums progress across the plans shown. A learner records how much of each
study session they did; a missed or partly done session can be followed up in
free time, its remaining study re-planned, or the session moved by drag or
removed. A learner can [reassess during a plan](frontend/README.md#reassessment-during-a-plan)
and, after a preview and confirmation, change the topics of future unreported
sessions without moving their times. The app reads calendar conflicts and
copies study sessions to a chosen device calendar. Behavior, build and
verification instructions are in [`frontend/README.md`](frontend/README.md#checks),
and its [known limitations](frontend/README.md#known-limitations) list what
remains unsupported or undecided.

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
