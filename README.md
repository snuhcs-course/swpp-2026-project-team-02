# License Planner

This repository is organized into separate application areas:

```text
project/
├── frontend/   # Android app (Kotlin, Jetpack Compose)
├── backend/    # Existing Python API, agents, planners, tests, and docs
└── README.md   # Repository overview and team setup
```

## Documentation

| Guide | Covers |
| --- | --- |
| This README | Product scope, quick start, guide index and open decisions |
| [`backend/README.md`](backend/README.md) | Backend setup and configuration, offline checks and coverage, scenario runners, the fixed-response fixture and live model checks |
| [`backend/DEVELOPER_GUIDE.md`](backend/DEVELOPER_GUIDE.md) | Internal architecture, validation, scheduling and storage rules, question-bank maintenance |
| [`backend/FRONTEND_INTEGRATION_GUIDE.md`](backend/FRONTEND_INTEGRATION_GUIDE.md) | HTTP contract used by the Android app: payloads, errors, deadlines and reload recovery |
| [`frontend/README.md`](frontend/README.md) | Android build, flavors and signing, app behavior, calendar permissions and verification procedures |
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
automatic schedule adjustment call OpenRouter model `openai/gpt-6-luna`.
Manual moves and the remaining-work batch use deterministic server placement. Configure
`OPENROUTER_API_KEY` in the backend process environment or `backend/.env`. Never
put API keys in frontend files. `.env` files and local
availability profiles are excluded from Git.

## Frontend (Android)

[`frontend/`](frontend/) contains the Android app for the MVP, covering
preparation for the 컴퓨터활용능력 2급 written exam (필기). The default `demo`
build runs without a backend. The `live` build connects to this checkout's
backend at `http://10.0.2.2:8000/api/v1` from the Android Emulator. The backend
provides the question-bank and locally-scored assessment API contract used by
the app.

The app supports multiple daily study windows, per-week changes, device-local
creation drafts and study reports, and viewing or moving saved study sessions.
A learner can [reassess during a plan](frontend/README.md#reassessment-during-a-plan)
with separate example questions and, after a preview and confirmation, change the
topics of future unreported sessions without moving their times. Both demo and
the backend support this flow; live use requires deploying this backend version.
It can read calendar conflicts and copy
study sessions to a chosen device calendar. Build and verification instructions are in
[`frontend/README.md`](frontend/README.md#checks). The
[Iteration 4 source and rollout notes](frontend/README.md#iteration-4-source-status)
record which HE and topic-budget branch work was merged and the remaining-work rollout.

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
not an account. Over the cleartext HTTP endpoint it can be observed and replayed
by anyone on the network path, which is an accepted risk of this release. The
limits are kept in process memory and reset on restart. A pre-token backend must
never return to public service. The deployment guide gives the coordinated
backend and APK cutover, including the one-time reviewed wipe of legacy demo
plans and the release verification sequence.

## Open decisions

- **Practical exam (실기):** whether and how to support it. The app currently
  plans for the written exam only.
- **Question bank:** onboarding presents a configured selection of 18 authored
  example questions, nine each for 컴퓨터 일반 and 스프레드시트 일반, sampling
  every major section of the KCCI 2024–2026 written syllabus with one to four
  items per section. The stored collection may grow beyond that selection
  without changing onboarding; it currently holds exactly those 18 items. They
  are not an official or validated assessment. Their internal `reviewed` flags
  were prepared for PR review; the second (teammate) content review is still
  pending. The official comparison with the 2027–2029 syllabus is done: the bank
  stays mapped to 2024–2026 (`syllabus_version: "2024-2026"`, IDs 1–18
  unchanged), and updating it is planned as a separate change in 2027. Carried
  forward are the Windows 10 basis of IDs 6/8 (their prompts are now
  version-neutral, without newer-cycle remapping), the section rename for IDs
  9–12, the remapping of ID 10, and missing AI basics, AI ethics and ICT
  convergence items. From 2027-01-01 the bank is behind the current syllabus
  until that update lands. Deeper coverage, follow-up assessment questions,
  practical workbook tasks and timed mock exams remain later decisions. See
  [question-bank maintenance](backend/DEVELOPER_GUIDE.md#문항-은행-유지보수).
- **Not enough study time:** proven infeasibility returns HTTP 422 with capacity,
  topic basis and recovery advice in `error.message`; the live app presents it in
  Korean. A richer structured shortfall schema remains an open decision.
- **How much available time a plan uses:** the usable time is the entered
  windows after subtracting calendar conflicts and discarding free stretches
  shorter than 30 continuous minutes. Assessed live plans with at least six study
  dates keep recovery time (P9): every 4th date before the final review and the
  last 60 minutes of the last study date stay free, the last 20% of study time
  is a final review, weakest topic first, and blocks over 60 minutes are split.
  The offline evaluation measured about 74% median use
  ([P9 v2 results](docs/iter5-plan-quality/P9_V2_RESULTS.md)). Shorter live
  plans and demo plans use all usable time. Live remaining-study and changed-date
  re-plans place work at the earliest free time, but with at least 6 usable
  dates left they first keep the same recovery time: the last 60 minutes (else
  30) of the last study interval and every 4th date before the final review
  stay free, and previewed pieces are at most 60 minutes. If the work does not
  fit that way, the tail only is kept free, then no recovery time. Free-time
  follow-ups, manual moves and confirmed times may use it. Automatic
  adjustment and app-suggested times follow the same session minimum. A manual
  move may form a shorter session. User testing still needs to establish whether
  learners mean the entered time as a limit or a target and how they prefer to
  distribute work across weekdays.
- **Summary labeling:** generation summaries are composed by server code from
  accepted schedule counts. The app labels them “계획 요약” in a plain gray box, without the AI tag.
- **Deployment:** plans are isolated per anonymous device token with retention
  per token; account authentication, HTTPS, token recovery, plan transfer and
  durable or global usage limits remain open. The public server and release APK
  use the HTTP endpoint above.
