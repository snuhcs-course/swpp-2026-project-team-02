이 문서의 상대 경로와 명령은 `backend/` 디렉터리 기준입니다. 저장소 최상위의 구조 안내는 `../README.md`를 참고하세요.
# 개발 인계 안내

## HTTP API와 Android 프론트엔드 연결

Android 앱의 `live` flavor가 사용하는 요청·응답 계약과 로컬 연결 안내는
[`FRONTEND_INTEGRATION_GUIDE.md`](FRONTEND_INTEGRATION_GUIDE.md)에 정리되어 있습니다.

HTTP 경로·CORS·입력 오류와 개인 가능 시간 프로필을 적용한 API 일정 조정을
한 번에 확인하려면 `python -m scenarios.run_api_availability_integration_test`를 실행합니다.
임시 localhost 서버와 임시 프로필을 사용하므로 실제 `config/user_availability.json`
은 변경되지 않습니다. 조정은 OpenRouter `openai/gpt-6-luna` 실호출이므로 `OPENROUTER_API_KEY`, 네트워크,
사용 가능한 크레딧이 필요합니다. 입력은 `scenarios/inputs/api/`, 요약·결과 CSV는 `scenarios/results/api/`에
기록됩니다.

현재 HTTP 계층은 외부 서버 없이 개발할 수 있도록 Python 표준 라이브러리로
구현되어 있습니다. `backend/` 디렉터리에서 `python api_server.py`를 실행하면
기본 주소 `http://127.0.0.1:8000`에서 API가 열립니다. Android Emulator에서는
호스트의 API를 `http://10.0.2.2:8000/api/v1`로 호출합니다. 앱 기본값을 바꾸려면
live 빌드에 `-PlicensePlanner.apiBaseUrl=<API 주소>/api/v1`을 전달합니다. USB 연결
기기에서는 `adb reverse tcp:8000 tcp:8000`과 `127.0.0.1` 주소를 사용할 수 있습니다.

### 설정 위치

| 설정 | 파일/환경 변수 | 용도 |
| --- | --- | --- |
| Android live API 주소 | Gradle `licensePlanner.apiBaseUrl` 속성 | live 앱이 요청할 공개 API 주소 |
| 바인딩 주소·포트 | `config/api_server.json`의 `host`, `port` | API 서버가 수신할 주소와 포트 |
| 배포 환경 덮어쓰기 | `APP_API_HOST`, `APP_API_PORT` | 실행 환경에서 서버 주소·포트 변경 |
| 계획 CSV 저장 위치 | `APP_STUDY_PLAN_DIR` (기본값 `license_planner/output/`) | 토큰별 계획 서브디렉터리를 저장할 루트. 테스트용 임시 루트 지정에 사용 |
| CORS 허용 주소 | `config/api_server.json`의 `allowed_origins` | 브라우저 기반 클라이언트 origin 허용 목록 |
| API 비밀 키 | OS 환경 변수 또는 `backend/.env`의 `OPENROUTER_API_KEY` | 서버 전용 OpenRouter 인증 정보. 환경 변수가 우선하며 프론트엔드에 넣지 않음 |

브라우저 기반 클라이언트를 별도로 사용할 때만 해당 개발 origin을
`allowed_origins`에 추가합니다. Android 네이티브 앱은 브라우저 CORS 제한을
적용받지 않습니다. 실제 배포 시에는 HTTPS 주소를 사용합니다. `.env`에는
OpenRouter API 키(`OPENROUTER_API_KEY`)만 둡니다. `GEMINI_API_KEY`는 더 이상 사용하지 않습니다.

### 엔드포인트

| Method / 경로 | 목적 | 요청 핵심 필드 |
| --- | --- | --- |
| `GET /api/v1/health` | 연결 상태 확인 | 없음 |
| `GET /api/v1/certifications` | 활성 자격증 목록 | 없음 |
| `GET /api/v1/certifications/{certification_id}/questions` | 더미 진단 질문·선택지·정답 | 없음 |
| `GET /api/v1/availability` | 저장된 반복 가능 시간 조회 | 없음 |
| `PUT /api/v1/availability` | 반복 가능 시간과 주별 교체 시간 저장 | 요일별 `start`+`duration_minutes`(또는 구형 `start`/`end`) 배열, 선택적 `availability_overrides` |
| `POST /api/v1/study-plans` | 학습 계획 생성 | 자기평가, 로컬 채점 `assessment_results`, 준비/시험 시각, 외부 일정, 자격증 ID |
| `GET /api/v1/study-plans` | 저장된 계획의 파일 식별자와 일정 목록 | 선택적 쿼리 `schedule_csv_file`: 해당 계획 파일만 읽어 0~1개 항목 반환 |
| `GET /api/v1/study-plans/{filename}` | 생성된 CSV 다운로드 | 서버가 반환한 파일명 |
| `DELETE /api/v1/study-plans/{filename}` | 토큰 소유자의 계획과 메타데이터 삭제 | 서버가 반환한 파일명. 요청 본문 없음 |
| `POST /api/v1/schedules/adjust` | 일정 조정, 남은 공부 배치, 재진단 | 기존 모드는 전체 `schedules`를 보냅니다. `batch`와 `remaining_preview`는 `schedule_csv_file`과 `base_revision`을 사용합니다. [필드 표와 예시](FRONTEND_INTEGRATION_GUIDE.md#revisioned-saved-plan-edits) |

계획 생성·목록·다운로드·삭제와 일정 조정에는 `Authorization: Bearer <token>` 헤더가 필요합니다. 토큰은 64자리 소문자 16진수이며, 서버는 SHA-256 해시를 소유자 디렉터리명으로 사용합니다. 토큰이 없거나 잘못되면 HTTP 401을 반환합니다. 공개 모드(`APP_SHARED_AVAILABILITY_ENABLED=0`)에서는 공용 가능 시간 프로필 경로가 HTTP 404를 반환합니다.

일정 날짜·시간은 `YYYY/MM/DD/HH/MM`, 반복 시간은 `HH:MM`입니다. 학습 계획
요청 예시:

```json
{
  "self_assessment": "함수에 익숙하지 않습니다.",
  "assessment_results": {
    "certification_id": "computer_specialist_level_2",
    "results": [{"problem_id": 1, "question": "...", "choices": {"A": "...", "B": "..."},
      "correct_answer": "B", "user_answer": "A", "is_correct": false, "possible_score": 1}]
  },
  "preparation_start": "2026/10/05/18/00",
  "exam_date": "2026/11/30/23/00",
  "certification_id": "computer_specialist_level_2",
  "busy_schedules": [
    {"schedule_id": "12", "start_date": "2026/10/07/13/00",
     "end_date": "2026/10/07/15/00", "topic": ""}
  ],
  "weekly_availability": {
    "monday": [{"start": "18:00", "duration_minutes": 180}]
  },
  "availability_overrides": {}
}
```

일정 생성 응답에는 화면 표시에 쓸 `schedules` 배열, `schedule_csv` 문자열,
저장 CSV 다운로드 경로 `schedule_csv_url`, 이 계획이 받아들인 기본 시간과 주별 교체 시간 `availability_snapshot`(각 구간에 응답용 `end` 포함)이 포함됩니다. 새 계획을 저장할 때 소유자별로 자동 생성 CSV 중 최근 100개를 유지하고 더 오래된 파일을 정리합니다. 진단 질문 API는
더미 문항의 정답도 제공하며, FE가 기본 비교 로직으로 `is_correct`를 계산합니다.
Planning API는 재채점하지 않지만 `is_correct`가 `user_answer`와 `correct_answer` 비교 결과(`UNKNOWN`은 항상 오답)와 다르면 모델 호출·저장 전에 HTTP 422로 거절합니다. 제출 문항은 하나씩 따로 대조합니다. ID·지문·일반 선택지·정답·배점이 완전한 `reviewed` 문항 레코드와 같으면(순서·부분 집합 무관, `UNKNOWN` 선택지 허용, 진단 선택에 들어 있지 않아도 됨) 그 레코드의 `topic`을 가중치 1로 쓰고, 나머지 미분류 문항만 Agent가 자격증의 고정 Topic 하나 이상에 가중치로 매핑합니다.
정상 요청은 HTTP 200, 잘못된
입력은 HTTP 422, OpenRouter 키 설정 누락은 HTTP 503, OpenRouter 인증·크레딧·속도 제한·통신·응답 형식 실패는 HTTP 502, 알 수 없는
내부 오류는 HTTP 500의 `{ "error": { "code", "message" } }` 형태입니다.
운영 로그나 응답에 API 키를 기록하지 않습니다.

API를 실행하는 명령은 `python api_server.py`입니다. 기본 서버 설정은
`config/api_server.json`에서 바꾸고, 호스트·포트는 `APP_API_HOST`와
`APP_API_PORT` 환경 변수로 덮어쓸 수 있습니다. 계획 CSV 저장 위치는
`APP_STUDY_PLAN_DIR`로 바꿀 수 있습니다. 현재 저장된 가능 시간은
개인용 단일 JSON 파일이므로 다중 사용자 배포 전에 사용자별 저장소가
필요한지 검토해야 합니다.

이 문서는 별도로 실행할 수 있는 License Planner와 Schedule Adjuster의 구현, 입력/출력, 실행 방법을 정리합니다. 프로그램과 테스트 자료는 서로 다른 디렉터리로 나뉘며, 사용자 주간 가능 시간 파일 `config/user_availability.json`은 두 프로그램이 공유합니다.

## License Planner

License Planner MVP는 자기평가, 문항별 시험 결과, 준비 기간, 기존 일정을 받아 취약 토픽을 먼저 배치한 학습 일정을 CSV로 반환합니다. 날짜·시간 형식은 `YYYY/MM/DD/HH/MM`입니다. OpenRouter Agent는 도구 호출 순서를 진행하고 검토되지 않은 문항의 토픽만 분류하며, 공부량·날짜·분은 정하지 않습니다. 진단 요청에서는 BE가 날짜별 가용 시간에서 학습량을 정하고(학습일이 6일 이상이면 `plan_quality.py`가 회복용 빈 날짜·마지막 날 60분·마감 복습을 남김), P10 v2가 그 날짜별 합계 안에서 진단 점수 기반 토픽 예산을 계산하며, Python 코드가 시간표·기존 일정과 실제 배치 결과의 약점 순서를 검증합니다.

## 현재 구현 범위

- 진단 요청의 학습 분량은 Agent가 아니라 BE가 정합니다. 날짜별 합계는 준비 기간 안의 입력한 공부 시간에서 바쁜 일정을 뺀 가용 시간 전체입니다. 수준을 3단계로 구간화하거나 배수를 적용하지 않습니다.
- 준비 시작 시각과 시험 시각 사이에 P10이 계산한 토픽별 학습 시간을 배치합니다. 날짜별 합계는 가용 시간과 같게 유지합니다.
- P10 v2의 진단 요청에서 내부 `build_study_schedule`은 인자를 받지 않습니다. BE가 날짜별 가용 시간(준비 기간 안의 입력한 공부 시간에서 바쁜 일정을 뺀 시간)을 모두 학습량으로 쓰고, 모델이 보낸 `daily_minutes`나 `daily_topic_minutes`는 검증하지 않고 무시합니다. BE가 토픽 예산을 연속 블록으로 배치하고, 날짜별·토픽별 합계를 보존하는 제한된 교환으로 짧은 잔여 블록을 줄입니다. 15분은 개선 비용의 기준이며 최소 세션 길이가 아닙니다. HTTP 계약은 유지하고 진단 통계가 없는 레거시 `daily_topic_minutes` 내부 호출도 지원합니다.
- 토픽이 10개 이하이면 배치 순서는 15분 미만 블록 수, 전체 블록 수 순으로 최소화하고 비용이 같으면 취약 토픽을 우선합니다. 10개를 넘으면 점수 순서로 배치한 뒤 경계 교환을 적용합니다. 취약 토픽의 총 배정 분은 강한 토픽 이상이며, 첫 세션에는 더 강한 토픽이 올 수 있습니다. 경계 교환 후에는 한 토픽이 여러 블록에 걸칠 수 있습니다.
- 날짜·시간 단위의 기존 일정 CSV와 겹치지 않는 슬롯을 찾고, 기존 일정도 결과에 포함합니다.
- CSV 출력의 일정 ID는 외부 일정 `external-번호`, 공부 일정 `study-번호` 형식입니다.
- OpenRouter Responses API function calling을 통해 자격증 조회, 문항별 토픽 분석, 일정 생성 도구를 호출하고, 도구 호출 기록을 확인할 수 있습니다.

온라인 시험 자료 검색, 공식 시험 범위 자동 갱신, 실제 학습 콘텐츠 추천은 현재 범위에 포함하지 않습니다. 사용자별 반복 주간 공부 가능 시간은 JSON 프로필로 저장하고 일정 생성에 반영합니다.

기획서에는 전체 공부 기간을 2~3주로 고정한다는 기준이 없습니다. 계획은 전달된 준비 시작 시각과 목표 시험 시각 사이에서 수준·주제별 학습량·가능 시간을 반영합니다. 2~3주 제한 또는 권장 기간을 추가하려면 별도 제품 규칙을 먼저 정해야 합니다.

## 디렉터리와 파일

| 경로 | 역할 |
| --- | --- |
| `api_server.py` | 로컬/배포 환경에서 HTTP API를 실행하는 표준 라이브러리 서버 |
| `api_service.py` | API JSON과 두 프로그램의 도메인 객체/Agent 사이 변환 |
| `config/api_server.json` | API bind 주소·포트, 허용 origin, 요청 크기 제한 |
| `../frontend/` | Kotlin/Jetpack Compose Android 앱과 Gradle live API URL 설정 |
| `scenarios/run_api_availability_integration_test.py` | 임시 프로필을 써서 HTTP·CORS·Agent 조정 전체 흐름 확인 |
| `scenarios/inputs/api/`, `scenarios/results/api/` | API 통합 테스트 입력 fixture와 요약/CSV 결과 |
| `scenarios/run_license_planner_test_cases.py` | 여러 실제 OpenRouter Luna Agent 테스트를 실행하고 케이스별 결과/trace를 저장 |
| `scenarios/run_license_planner_availability_test_cases.py` | 개인 가능 시간 저장·갱신·계획 반영을 API 없이 검증하는 테스트 러너 |
| `license_planner/agent.py` | 요청 한도·추론 강도·출력 토큰 한도, ReAct 호출 루프 |
| `openrouter_client.py` | 두 Agent가 공유하는 OpenRouter 모델 ID·endpoint·timeout, 키 읽기, Responses API 요청·응답 검증 |
| `license_planner/tools.py` | Agent의 자격증 조회·가중 점수 분석·일정 생성 도구와 스키마 |
| `config/certifications.json` | 자격증 ID별 표시 이름과 학습 Topic 목록 |
| `license_planner/catalog.py` | JSON 자격증 설정을 읽고 검증하는 카탈로그 |
| `license_planner/scheduler.py` | 토픽별 가중 점수 통계, 가용 시간 계산, 시간 슬롯 배치 규칙 |
| `license_planner/csv_io.py` | 기존 일정 CSV 파싱 및 결과 CSV 생성 |
| `license_planner/models.py` | 사용자 요청, 일정 기간, 공부 블록 등 도메인 객체 |
| `license_planner/settings.py` | CSV/날짜·시간 형식과 OpenRouter API 키 읽기 |
| `config/license_planner.json` | 레거시 설정 파일. 고정 세션 길이·일일 횟수·토픽별 세션 정책은 사용하지 않음 |
| `license_planner/user_availability.py` | 개인용 주간 가능 시간 검증, JSON 저장 및 불러오기 |
| `config/user_availability.json` | 개인 앱의 주간 가능 시간 설정. 로컬 사용자 데이터라 Git에서 제외 |
| `.env` / `.env.example` | OpenRouter API 키 설정 및 설정 예시. 실제 키 파일은 Git에서 제외됩니다. |
| `tests/license_planner_tests/test_license_planner.py` | API를 호출하지 않는 로컬 단위 테스트 |
| `scenarios/inputs/license_planner_availability/` | 개인 가능 시간 저장/갱신/요일·시간 적용/기본값/입력 오류 케이스 JSON |
| `scenarios/results/license_planner_availability/` | 케이스별 계획 CSV와 도구 trace, 통합 요약 JSON |
| `scenarios/inputs/license_planner/` | Planning API 요청 모양의 JSON 통합 테스트 케이스 |
| `scenarios/results/license_planner/` | 케이스별 결과 CSV, 개별 도구 trace JSON, 통합 요약 JSON |

## 실행 흐름

```text
CLI 또는 앱 호출
  → JSON 입력 배열, 날짜, 점수, 주간 가능 시간 검증
  → 제출 문항을 검토된 레코드와 문항별로 대조 (확인된 문항·미분류 문항으로 나눔, 설정 오류면 HTTP 500)
  → 모델 호출 전 최소 가용 시간 확인 (부족하면 NOT_ENOUGH_TIME)
  → OpenRouter Agent에 입력, 날짜별 가용 시간(분), 도구 스키마 전달
  → get_certification_profile
  → analyze_exam_results (미분류 문항만 매핑, 확인된 Topic과의 합집합 수만큼 최소 시간 확인)
  → build_study_schedule (성공하면 즉시 종료)
  → 기존 일정 + 공부 일정을 CSV로 합쳐 반환
```

Agent에는 파일 접근이나 웹 검색 도구를 주지 않습니다. 모델은 미분류 문항을 Topic에 매핑합니다. 진단 요청의 날짜별 공부 시간은 BE가 입력한 가용 시간 전체로 정하고, 진단 통계가 없는 레거시 내부 요청에서만 모델이 날짜별·주제별 공부 시간을 제안합니다. Python 도구는 입력 검증, 충돌 검사, 가용 시간 안에 일정 행 배치를 담당합니다.

모델 입력에는 `busy_schedules` 행(ID·주제·시작·종료)을 넣지 않습니다. 진단 요청은 날짜별 가용 시간도 모델에 보내지 않습니다. 레거시 내부 요청에서만 첫 요청의 입력 메타데이터와 분석 결과의 `build_requirements`에 바쁜 일정을 이미 뺀 날짜별 가용 시간 `usable_minutes_by_date`가 들어가므로, 어느 쪽이든 같은 합집합을 표현하는 일정 행이 많아져도 모델 입력은 같습니다. 날짜별 가용 시간을 계산할 수 없는 내부 요청에서도 바쁜 일정 행은 모델에 보내지 않습니다. 바쁜 일정 전체는 서버의 용량 확인, 일정 배치와 응답 JSON·CSV의 `external-<ID>` 행에 그대로 쓰입니다. 이 변경은 입력 내용을 줄일 뿐이며, 토큰 비용이나 지연 시간 변화는 측정하지 않았습니다.

Agent는 최대 6번 모델을 호출합니다(`AGENT_MAX_STEPS`). `build_study_schedule`이 검증된 일정을 만들면 같은 응답의 남은 도구 호출을 실행하지 않고 즉시 종료하며, `agent_summary`는 모델을 다시 호출하지 않고 수용된 일정의 과목 수·총 분·블록 수로 만듭니다. 마지막 허용 호출에서 성공한 일정도 그대로 반환됩니다. 텍스트로만 완료를 주장하거나 실패한 `build_study_schedule`은 성공으로 처리하지 않습니다.

요청은 OpenRouter Responses API에 비스트리밍으로 보내며, 매 요청에 `reasoning.effort: low`, `max_output_tokens: 16384`(추론 토큰 포함), `store: false`, `parallel_tool_calls: false`, 현재 도구 선언과 지시문을 보냅니다. 이 값은 측정으로 정한 최적값이 아니라 시작 설정입니다. 서버가 대화를 저장하지 않으므로 Agent가 요청 안에서 대화 기록을 유지합니다. 직전 응답의 출력 항목(암호화된 추론 항목 포함)을 그대로 다음 요청에 붙이고, 각 도구 결과는 원래 호출의 `call_id`를 가진 `function_call_output`으로 돌려줍니다. 도구는 응답 안의 순서대로 실행하고, 실행 직전에 `call_id`가 비어 있지 않고 처음 나왔는지, 도구 이름이 제공한 목록에 있는지, `arguments`가 JSON 객체인지 확인합니다. 이 검사 실패, 모델 거절, 미완료(`incomplete`) 응답, 형식이 잘못된 응답은 입력 오류(422)가 아니라 upstream 실패(502)이며 계획을 저장하지 않습니다. 자동 재시도나 다른 모델·데모 데이터로의 전환은 없습니다.

마지막 성공 이후 같은 도구를 같은 JSON 인자(객체 키 순서 무시)로 다시 호출해 같은 오류를 받으면, 다음 모델 요청 없이 실행을 중단하고 upstream 실패(HTTP 502)로 반환합니다. 인자를 고친 재시도는 호출 한도 안에서 계속 허용되고, 다른 도구 호출이 성공하면 이 기록은 초기화됩니다. 이 중단은 입력이 불가능하다는 증거가 아니므로 `NOT_ENOUGH_TIME`으로 바꾸지 않습니다.

## 입력과 검증 규칙

| 입력 | 형식 | 규칙 |
| --- | --- | --- |
| `self_assessment` | 문장 또는 `None` | Agent가 문장 내용을 직접 학습 분량 산정에 참고합니다. 고정된 수준 구간으로 변환하지 않습니다. |
| `problem_results` | 토픽이 정해진 문제 결과 튜플 | HTTP API와 CLI 입력은 문항별 `assessment_results` JSON입니다. `build_plan_request`는 검토된 레코드와 내용이 같은 문항으로 이 튜플(문항당 한 행)을 만들고, 나머지 문항은 `assessment_items`로 남깁니다. 두 파티션은 같은 문제 ID를 공유할 수 없고, 함께 있으면 분석이 미분류 문항의 매핑 결과를 이 행에 더합니다. 구버전 내부 호출도 이 필드를 씁니다. |
| `preparation_start` | datetime 또는 `None` | 형식은 `YYYY/MM/DD/HH/MM`; 날짜 일정 생성 시 필수입니다. |
| `exam_date` | datetime 또는 `None` | 같은 형식이며 시작 시각보다 뒤여야 합니다. |
| `busy_periods` | 기존 일정 객체 튜플 또는 `None` | API JSON의 `busy_schedules` 배열에서 변환됩니다. 시작·종료는 `YYYY/MM/DD/HH/MM`이며 ID는 양의 정수입니다. |
| `certification_id` | 카탈로그 ID | 기본값은 `computer_specialist_level_2`입니다. |
| `study_days_per_week` | 정수 | 구버전 요청 호환 필드이며 실제 공부 요일은 `weekly_availability`로만 결정합니다. |
| `weekly_availability` | 주간 시간표 또는 `None` | 최소 한 개의 요일별 `HH:MM` 시작·종료 구간이 필요합니다. 저장 시간표도 없으면 요청 오류를 반환하며 공통 시간대를 대신 쓰지 않습니다. |

문항별 결과가 있으면 토픽별 획득 점수·배점 비율을 계산해 Agent에 제공합니다. Agent는 이를 자기평가 문장과 함께 연속적인 입력 근거로 사용하며, 초급·중급·고급 분류나 수준별 시간 배수를 적용하지 않습니다. 결과가 없으면 자격증 설정의 기본 토픽을 사용합니다.

## 입력·출력 및 오류 형식

이 절은 License Planner의 입력·출력 필드와 표현 규칙을 정리합니다. HTTP API와 로컬 CLI는 `assessment_results` JSON을 받습니다. 질문 CLI/FE가 정답 여부를 계산하며 API는 다시 채점하지 않습니다. Agent는 문제 내용으로 고정 Topic 복수개와 기여 비중을 판단합니다. HTTP 경로와 응답 형식은 앞의 `HTTP API와 Android 프론트엔드 연결` 절 및 `FRONTEND_INTEGRATION_GUIDE.md`를 기준으로 합니다.

### 입력 데이터

| 필드 | 자료형 | 필수 여부와 규칙 |
| --- | --- | --- |
| `self_assessment` | 문자열 또는 `null` | 선택. 사용자가 스스로의 수준을 설명하는 문장입니다. |
| `assessment_results` | 객체 | HTTP API 필수. `certification_id`와 `results` 배열을 포함합니다. 각 결과는 `problem_id`, `question`, `choices`, `correct_answer`, `user_answer`, `is_correct`, `possible_score`입니다. 지문·선택지 키와 문구는 비어 있으면 안 되고, `UNKNOWN`을 뺀 일반 선택지가 두 개 이상이어야 합니다. `possible_score`는 필수인 양의 유한 수(불리언 제외, 기본값 1 없음)이고 배점 합계도 유한해야 합니다. `UNKNOWN`은 `모르겠음` 표시로만 쓰고 정답 키가 될 수 없습니다. `is_correct`는 `user_answer == correct_answer`(`UNKNOWN`은 항상 오답)와 같아야 하며, 하나라도 어긋나면 고치지 않고 모델 호출·저장 전에 HTTP 422로 거절합니다. |
| `preparation_start` | 날짜·시간 문자열 | 필수. 형식은 `YYYY/MM/DD/HH/MM`입니다. |
| `exam_date` | 날짜·시간 문자열 | 필수이며 준비 시작보다 늦어야 합니다. 형식은 `YYYY/MM/DD/HH/MM`입니다. |
| `busy_schedules` | 일정 객체 배열 또는 `null` | 선택. 각 일정은 숫자형 문자열 ID와 시작·종료 시각을 가집니다. 일정 구간은 시작 포함·종료 제외입니다. |
| `certification_id` | 문자열 | 선택. 기본값은 `computer_specialist_level_2`입니다. |
| `study_days_per_week` | 정수 | 구버전 요청 호환 필드입니다. 실제 계획 요일은 `weekly_availability`에서 고르며 이 값은 세션 수나 일일 공부량을 제한하지 않습니다. |
| `weekly_availability` | 요일별 객체 또는 `null` | 최소 한 개의 시간 구간이 필요합니다. 제공한 시간표를 요청에 적용하며 저장하지 않습니다. 생략하거나 `null`이면 저장 프로필을 사용하고, 저장 프로필도 없으면 HTTP 422 `INVALID_INPUT`을 반환합니다. 지속 저장은 `PUT /api/v1/availability`로 수행합니다. |

예시:

```json
{
  "self_assessment": "엑셀 함수는 처음입니다.",
  "assessment_results": {
    "certification_id": "computer_specialist_level_2",
    "results": [{"problem_id": 1, "question": "...", "choices": {"A": "...", "B": "..."},
      "correct_answer": "B", "user_answer": "A", "is_correct": false, "possible_score": 1}]
  },
  "preparation_start": "2026/10/05/17/00",
  "exam_date": "2026/11/30/23/00",
  "busy_schedules": [
    {
      "schedule_id": "101",
      "start_date": "2026/10/12/18/00",
      "end_date": "2026/10/12/20/00"
    }
  ],
  "certification_id": "computer_specialist_level_2",
  "study_days_per_week": 5,
  "weekly_availability": {
    "monday": [{"start": "23:00", "duration_minutes": 90}],
    "wednesday": [{"start": "09:00", "duration_minutes": 180}],
    "saturday": [{"start": "10:00", "end": "14:00"}]
  },
  "availability_overrides": {"2026/10/19": {}}
}
```

가능 시간 JSON의 요일 키는 `monday`부터 `sunday`까지입니다. 각 구간은 `{"start":"HH:MM","duration_minutes":N}`(N은 1~1439 정수) 형식이 기본이며, 구간은 시작한 요일에 속하고 다음 날로 넘어갈 수 있습니다(월요일 23:00/90분은 화요일 00:30까지). 같은 날 안의 구형 `{"start","end"}`(시작 < 종료)도 받으며, 세 키를 모두 보내면 `end`가 시작+길이와 같아야 합니다. 실제 날짜로 펼친 구간은 다음 날·일요일→월요일·주별 교체 경계까지 포함해 서로 겹칠 수 없고, 맞닿는 구간은 허용합니다. `availability_overrides`는 월요일 날짜(`YYYY/MM/DD`)를 키로 그 주 전체를 교체하며, `{}`는 공부하지 않는 주, 키가 없으면 기본 시간을 씁니다. 요청에 `weekly_availability`를 보내면 저장된 주별 교체 시간은 섞지 않고, 요청의 `availability_overrides`는 이번 요청의 교체 맵 전체를 대신합니다. 일별 가용 분은 날짜 경계에서 나눠 계산합니다(23:00/90분 → 60분+30분). 빠진 요일은 공부 불가로 취급합니다. 모든 요일이 비어 있거나 요청과 저장 프로필 모두에 시간이 없으면 `weekly_availability is required. Enter at least one weekday and available time window.` 오류를 반환합니다.

진단은 HTTP 요청의 `assessment_results` JSON으로 제출합니다. 입력 구조 오류, 중복 문제 ID, 빈 질문/답변, 잘못된 Topic 매핑은 HTTP 422를 반환합니다. Planning Agent는 문제마다 여러 Topic을 지정할 수 있고 각 문제의 비중 합은 1이어야 합니다. 바쁜 일정은 JSON 배열이며 생략하거나 비우면 기존 일정이 없는 것으로 처리합니다. 기존 일정은 출력 CSV에서 `external-` 접두어가 붙습니다.

### 성공 출력 데이터

일정 데이터의 CSV 표현은 UTF-8이며 헤더는 `schedule_id,start_date,end_date,topic`입니다. 시작·종료 시각은 `YYYY/MM/DD/HH/MM`, 공부 ID는 `study-숫자`, 외부 ID는 `external-숫자`입니다. 네 번째 `topic` 열에는 공부 세션 주제를 기록하며 외부 일정은 빈 값일 수 있습니다. 외부 일정은 결과에 포함되며 시작 시각 순으로 정렬됩니다.

```csv
schedule_id,start_date,end_date,topic
study-102,2026/10/05/18/00,2026/10/05/19/00,Charts
external-101,2026/10/12/18/00,2026/10/12/20/00,
```

CLI 성공 응답은 CSV를 stdout에, Agent 요약과 도구 호출명을 stderr에 기록합니다. HTTP `POST /api/v1/study-plans`는 `schedules` 배열, CSV 문자열 `schedule_csv`, 저장 경로 `schedule_csv_file`, 다운로드 API 경로 `schedule_csv_url`, `agent_summary`, `tool_calls`를 반환합니다. CSV 파일은 계획 루트의 토큰 해시 하위 디렉터리에 요청별 고유 이름으로 저장되고, 같은 이름의 `.meta.json` 파일(version 2)에 검증된 `exam_date`, `preparation_start`, 받아들인 `availability_snapshot`(duration 형식)이 함께 저장됩니다. 소유자 디렉터리에 있는 이전 `{"exam_date":...}` 파일은 읽을 수 있습니다. 루트에 직접 저장된 이전 계획은 API에서 접근할 수 없습니다. 기존 응답 필드와 CSV 형식은 바뀌지 않고 `availability_snapshot`만 추가됩니다. 이 API 응답에는 별도 진단 점수 보고 객체는 포함하지 않습니다. 조정 API 응답에는 추가로 `action`과 `target_schedule_id`가 있습니다.

### 오류 데이터

HTTP API 오류는 `error.code`와 `error.message`를 반환합니다. 현재 실제 API 오류 형식은 다음과 같습니다.

```json
{
  "error": {
    "code": "INVALID_INPUT",
    "message": "busy_schedules must be arrays or null"
  }
}
```

| HTTP 상태 | 코드 | 발생 조건 |
| --- | --- | --- |
| 404 | `NOT_FOUND` | API 경로가 존재하지 않음 |
| 404 | `PLAN_NOT_FOUND` | 조정할 저장 계획이 없음 |
| 409 | `PLAN_CONFLICT` | 요청 일정이 저장된 계획과 다르거나 조정 중 파일이 변경됨 |
| 500 | `STORAGE_ERROR` | 저장 계획 읽기·갱신 실패 |
| 422 | `INVALID_INPUT` | 요청 JSON의 필드·형식·날짜·점수가 유효하지 않음 |
| 502 | `UPSTREAM_ERROR` | OpenRouter 인증 거절·크레딧 소진·속도 제한·통신 실패·잘못된 모델 응답 |
| 503 | `UPSTREAM_ERROR` | `OPENROUTER_API_KEY` 등 서버 측 upstream 설정이 누락됨 |
| 500 | `INTERNAL_ERROR` | 예측하지 못한 서버 오류, 또는 문항 은행·진단 선택·자격증 카탈로그 설정 오류(고정 메시지, 경로 없음) |

가용 시간이 필수 Topic마다 최소 5분(배치 단위 하나)을 줄 수 없음이 증명되면 HTTP 422 `INVALID_INPUT`과 `NOT_ENOUGH_TIME`으로 시작하는 `error.message`를 반환합니다. 코드 뒤의 한국어 메시지에는 가용 시간(분), 필수 Topic 근거, 공부 시간 추가·준비 시작 앞당기기·시험일 연기 안내가 들어가며, 일정 필드는 없고 파일도 저장하지 않습니다. 확인은 두 단계입니다. 모든 문항이 검토된 레코드와 일치하면 그 서로 다른 Topic 수(진단 선택 전체는 8개)로 모델 호출 전에 확인합니다. 일부만 일치하면 확인된 Topic 수를 하한으로 씁니다(미분류 문항이 같은 Topic일 수 있으므로 하나를 더하지 않습니다). 일치하는 문항이 없으면 모델이 분류하기 전에는 Topic 수를 알 수 없으므로 가용 시간 0분만 거절합니다(OpenRouter 키가 없어도 같은 422). 제출하지 않은 저장 문항은 점수나 필수 Topic에 들어가지 않습니다. 분석이 성공하면 확인된 Topic과 매핑된 Topic의 합집합 크기로 다시 확인해, 부족하면 일정 생성이나 추가 모델 요청 없이 중단합니다. 내부 `problem_results`는 입력 Topic 수, 결과가 없는 내부 요청은 자격증 기본 Topic 수로 모델 호출 전에 확인합니다. 이 확인은 기계적 최소 조건일 뿐 충분한 학습량을 보장하지 않습니다. 반면 레거시 요청에서 모델의 날짜별 제안이 하루 용량을 넘는 등 잘못된 배분, 호출 한도 초과, 반복 실패, OpenRouter 통신 오류는 입력 불가 증거가 아니므로 HTTP 502/503으로 반환됩니다. CLI는 HTTP 형식과 별도로 stderr에 `ERROR: 메시지`, 종료 코드 2를 사용합니다.

## 점수와 일정 계산

현재는 점수 경계나 자기평가 키워드로 준비 수준을 3단계 분류하지 않습니다. 진단 요청의 총 학습량은 연속 30분 이상 비어 있는 구간의 전체 시간이며 자기평가는 총량을 바꾸지 않습니다. Topic별 점수 통계가 그 시간의 배분을 정합니다.

검토된 레코드와 같은 ID·지문·일반 선택지·정답·배점으로 제출된 문항(원래 5문항, 일부 문항, 진단 선택 밖의 `reviewed` 문항 포함)은 그 레코드의 `topic` 하나에 가중치 1로 반영합니다. 모든 문항이 이렇게 정해지면 Agent에 `problem_topics` 없이 분석하라고 안내합니다. ID는 같지만 내용이 다른 문항, 예전 지문, 사용자 정의 문항 등 미분류 문항만 Agent가 문항 내용을 읽고 선택 자격증의 `config/certifications.json`에 정의된 Topic 하나 이상과 기여 비중을 판단합니다. 모델 입력에는 서로 다른 제출 문항 수(`submitted_question_count`), 검토 Topic이 정해진 수(`reviewed_question_count`), 미분류 수(`unresolved_question_count`)와 미분류 문항만 들어갑니다. 매핑에 검토된 문항 ID를 넣거나 미분류 문항을 빠뜨리면 `INVALID_TOOL_CALL`로 거절되어 남은 요청 한도 안에서 고칠 수 있고, 성공한 분석을 다시 실행해도 점수가 누적되지 않습니다. 각 문항 점수는 이 비중으로 Topic별 통계에 반영됩니다. `problem_results` 경로는 입력 Topic 이름을 그대로 사용합니다. 진단 요청의 날짜별·주제별 학습 시간은 BE가 정합니다.

진단 요청에서는 날짜별 공부 시간(분)이 그 날짜의 가용 시간과 같습니다. `tools.py`의 `usable_date_minutes`가 날짜별 합계를 정해 P10 v2 예산·배치(`rebalance_topic_minutes`)에 넘기고, v2의 순서 선택과 경계 교환은 날짜별 합계를 바꾸지 않으므로 사용 가능한 구간의 정수 분이 모두 계획에 쓰입니다. 짧은 빈 구간만 남으므로 자동 조정과 남은 공부 다시 배치는 대개 옮길 곳을 찾지 못하며, 앱은 '시간 직접 옮기기'로 안내합니다. 하루 블록 수에 제한은 없습니다. 이어지는 주제 블록을 하나의 공부 세션으로 계산하므로 각 주제 블록은 30분보다 짧을 수 있습니다. 진단 통계가 없는 레거시 내부 요청에서는 Agent가 날짜별·주제별 공부 시간을 제안하고, Python 배치기는 제안된 시간을 사용자의 요일별 가능 시간 안에 놓고, 기존 일정과 겹치거나 시험 시각을 넘는 경우 및 하루 가용 시간을 초과하는 제안은 거부합니다. 배치 후 30분 미만 세션이 남는 제안도 거부하고 모델이 수정할 수 있게 합니다. 이 제안 오류만으로 사용자 입력에 `NOT_ENOUGH_TIME`을 반환하지는 않습니다. 가용 시간 계산과 배치는 같은 빈 구간을 사용합니다. 준비 시작일과 시험일은 각 시각으로 잘라 내고, 바쁜 일정은 시작 포함·종료 제외 구간으로 빼며 겹치는 바쁜 일정은 한 번만 뺍니다. 맞닿은 빈 구간은 자정을 넘어도 이어진 구간으로 보고 30분 미만이면 제외합니다. 남은 구간은 날짜별로 나눠 정수 분을 합산합니다. 예를 들어 월요일 18:00–21:00 가능, 준비 시작 18:30, 시험 20:30, 바쁜 일정 18:45–19:05와 19:00–19:15이면 18:30–18:45는 제외하고 19:15–20:30의 75분을 가용 시간으로 사용합니다.

### 5분 배치 단위

BE가 직접 제시하는 공부 일정은 5분 단위 시각(`:00`, `:05`, …)에 놓입니다. 단위는 `schedule_adjuster/study_sessions.py`의 `PLACEMENT_STEP_MINUTES`(5) 하나에서 정합니다.

- 새 계획: 빈 구간을 만들 때 각 조각의 시작을 다음 5분 시각으로 올리고 끝을 이전 5분 시각으로 내립니다. 가용 시간 격자(30분)는 영향이 없고, 5분 단위가 아닌 바쁜 일정 경계나 준비 시작 시각에서만 조각당 최대 4분이 빠집니다. 날짜별 합계는 5의 배수가 되고, P10 예산·배치(`calculate_topic_budget`, `rebalance_topic_minutes`의 `unit`)와 마감 복습·긴 블록 나누기(`plan_quality.py`)는 같은 알고리즘을 5분 묶음 수로 계산합니다. Topic마다 한 단위(5분)를 먼저 주고 나머지를 점수 가중치로 나누므로 각 Topic 예산과 모든 블록 경계가 5의 배수입니다. 배치 순서는 짧은 조각 수를 먼저 줄이고, 그다음 60분 이상 배정된 주제가 하루에만 몰리는 경우(`SPREAD_MINUTES`)를 줄이고, 마지막으로 블록 수를 줄입니다. 5분 단위로 계산하면서 큰 주제가 하루에 몰리는 경우가 늘어 분산 학습 지표(M6)가 떨어졌기 때문에 둘째 기준을 추가했습니다. 고정 46개 시나리오 평가(`docs/iter5-plan-quality/plan_metrics.py`)에서 모든 지표 통과는 5분 단위 전 28/42, 5분 단위만 적용 21/42, 이 기준 추가 후 27/42입니다. 배치 정책 버전은 `contiguous-topic-blocks-v3`입니다.
- 자동 조정(자동 이동, 남은 공부 제안·배치): 시작 후보를 다음 5분 시각으로 올립니다. 기존 공부 일정의 끝에 바로 이어 붙이는 후보는 그 시각 그대로 둡니다. 길이는 원래 일정이나 남은 분을 그대로 쓰므로, 진행률에서 나온 37분 같은 남은 시간은 끝 시각이 5분 단위가 아닐 수 있습니다. 5의 배수인 남은 시간을 여러 조각으로 나눌 때는 조각도 5분 단위입니다.
- 재진단: 다시 나눌 공부 일정이 모두 5분 단위 시각에서 시작하고 끝나면 문맥의 `placement_step_minutes`가 5입니다. 이때 모델의 주제 예산, 복습 시간, 약점 주제 선언, 직접 쓴 조각은 모두 5의 배수여야 하고, 새 조각 경계가 5분 단위가 아니면 수정 가능한 도구 오류로 거절합니다. 예산 배치(`reassessment_placement.place`)도 5분 단위 경계만 탐색합니다. 5분 단위가 아닌 기존 일정이 하나라도 있으면 1분 단위를 그대로 허용합니다.
- 학습자가 직접 고른 시각(직접 이동, 일정 추가, 확인한 남은 공부 시각)과 이미 저장된 계획은 바꾸지 않습니다.

### 결정적 배치기와 캘린더 일정

일정 배치는 외부 스케줄러 패키지 없이 `license_planner/scheduler.py`의 결정적 Python 코드가 담당합니다. 날짜별·주제별 분량은 진단 요청에서는 BE가, 레거시 내부 요청에서는 모델이 정하고, 충돌 검사와 실제 시각 배치는 이 코드가 합니다. `_free_segments`가 가용 시간 계산(`usable_minutes_by_date`, `available_minutes`)과 블록 배치에 함께 쓰이는 유일한 바쁜 일정 차감 구현이므로, 충돌 규칙을 모델 지시문이나 Android 클라이언트에 따로 복제하지 않습니다. 구간은 시작 포함·종료 제외라 바쁜 일정이 시작하는 시각에 끝나는 공부 블록은 허용되고, 양의 길이로 겹치는 블록은 거부됩니다. 서로 겹치거나 포함된 바쁜 일정은 한 번만 차감됩니다.

Android 앱이 기기 캘린더에서 읽은 일정도 이 경로로 들어옵니다. 앱은 각 발생분을 `busy_schedules` 행으로 보내고(`frontend/.../data/CalendarReadRepository.kt`, `RequestMapper.kt`), `api_service.py`가 이를 `PlanRequest.busy_periods`로 바꿉니다. 바쁜 일정 ID는 양의 정수 문자열이어야 하고 요청 안에서 중복될 수 없으므로(`license_planner/csv_io.py`의 `parse_busy_csv`), `calendar:` 같은 접두어는 쓸 수 없습니다. 반복 일정의 각 발생분은 앱이 서로 다른 숫자 ID를 붙여 보냅니다. HTTP 계약은 [`FRONTEND_INTEGRATION_GUIDE.md`](FRONTEND_INTEGRATION_GUIDE.md#busy-schedules)에 있습니다. 남은 빈 구간이 모두 30분보다 짧거나 없으면 모델 호출 전에 `NOT_ENOUGH_TIME` 입력 오류(HTTP 422)가 반환되고 계획 파일은 저장되지 않습니다.

저장 계획의 공부 일정을 옮길 때는 같은 빈 구간 탐색이 계획에 저장된 시험 시각에서 잘립니다. 시험 전에 들어갈 구간이 없으면 조정 Agent를 실행하거나 계획을 바꾸기 전에 `NOT_ENOUGH_TIME`을 반환합니다(아래 Schedule Adjuster 절 참고). 관련 회귀 테스트는 `tests/license_planner_tests/test_planning_capacity.py`, `tests/api_tests/test_plan_generation.py`, `tests/api_tests/test_plan_updates.py`에 있습니다.

## 출력 형식과 일정 ID

결과는 `schedule_id,start_date,end_date,topic` 네 열 CSV입니다. 시작·종료 값은 `YYYY/MM/DD/HH/MM` 형식이고, 입력 외부 일정 ID에는 접두어를 붙입니다. 공부 일정에는 해당 세션의 주제를 넣습니다.

```csv
schedule_id,start_date,end_date,topic
study-104,2026/10/05/18/00,2026/10/05/19/00,Functions
external-101,2026/10/12/18/00,2026/10/12/20/00,
```

외부 입력 CSV의 ID는 숫자로 유지합니다. 새 공부 일정 번호는 기존 숫자 ID 최댓값 다음부터 배정하고, 출력에서 `study-`를 붙입니다. 외부 행은 `external-`를 붙입니다. 결과는 시작 시각 기준으로 정렬됩니다. 공부 일정의 `topic` 열은 진단 선택 문항의 검토된 Topic 또는 assessment 문제를 JSON 자격증 카탈로그에 맞춰 Agent가 분류한 Topic입니다.

삭제는 저장소 잠금 안에서 CSV를 먼저 지우고 메타데이터를 정리합니다. 삭제된 계획은 이후 조정으로 다시 생성할 수 없습니다. 메타데이터 정리에 실패하면 같은 삭제 요청으로 정리를 다시 시도할 수 있습니다.

## 설정과 실행

`.env`에는 `OPENROUTER_API_KEY`를 설정합니다(OS 환경 변수가 우선). 모델 기본값(`openai/gpt-6-luna`), endpoint, 요청 시간 제한은 [openrouter_client.py](openrouter_client.py)에 있습니다. 서버 환경 또는 `.env`의 `OPENROUTER_MODEL`로 모델을 바꿀 수 있습니다(OS 환경 변수 우선, `.env.example`에서는 주석 처리되어 기본값 유지). Agent는 첫 모델 요청 직전에 모델을 한 번 읽어 그 Agent의 이후 요청에 그대로 쓰므로, 설정 변경은 새로 만든 Agent부터 적용됩니다. 또한 Agent 반복 횟수, 추론 강도, 출력 토큰 한도 및 토픽별 학습 시간 산정 지시는 [agent.py](license_planner/agent.py)에 있습니다. 자격증별 표시 이름과 Topic 목록은 [config/certifications.json](config/certifications.json)에 있습니다. 자격증을 추가할 때 이 JSON에 고유 ID, 표시 이름, Topic 배열을 추가하면 프로필과 Agent 분류 스키마가 그 자격증의 Topic 목록을 사용합니다. 개인용 주간 가능 시간은 `config/user_availability.json` (실행 중 생성되는 로컬 파일)에 저장됩니다. 주간 가능 시간이 없는 상태에서 공통 시간대로 계획을 생성하지 않습니다.

Python 3.10 이상을 사용하고, 이 프로젝트는 현재 Python 표준 라이브러리만 사용합니다. 단일 요청 실행 예시:

```powershell
python -m license_planner.cli `
  --request-json assessment_questionnaire/plan_request.example.json `
  --assessment-results-json assessment_questionnaire/output/assessment_results.json `
  1> scenarios/results/license_planner/manual_result.csv `
  2> scenarios/results/license_planner/manual_agent_log.txt
```

`manual_request.json`은 위 API 예시와 같은 JSON 객체입니다. 주간 가능 시간은 `weekly_availability` 객체의 요일별 `start`/`duration_minutes` 구간(구형 `start`/`end`도 허용)과 선택적 `availability_overrides`로 지정합니다. Android는 로컬 채점된 `assessment_results`와 가능 시간 문맥을 생성 요청에 보내고, 조정에는 선택한 계획의 원래 문맥을 보냅니다. Android는 공용 프로필 경로를 사용하지 않습니다. CLI는 `--assessment-results-json` 옵션으로 진단 결과 JSON 파일을 받을 수 있습니다.

계획 CSV 결과는 표준 출력으로도 제공되며, API 서비스의 기본 계획 루트는 `license_planner/output/`입니다. HTTP 응답의 `schedule_csv_url`에서 소유자 토큰으로 GET하면 해당 파일을 내려받고 DELETE하면 지웁니다. CLI에서 stdout 결과를 파일로 저장하려면 PowerShell 리디렉션(`python -m license_planner.cli ... > plan.csv`)을 사용할 수 있습니다. Agent 요약과 도구 호출명은 표준 오류로 나옵니다.

## 테스트와 도구 호출 기록

로컬 단위 테스트는 네트워크 요청 없이 실행합니다.

```powershell
python -m unittest discover -s tests/license_planner_tests -p "test_license_planner.py" -v
python -m scenarios.run_license_planner_availability_test_cases
```

개인 가능 시간 테스트 러너는 모델 API 키 없이 동작하며 각 케이스에서 임시 JSON 파일을 만들어 설정 저장·불러오기·갱신을 검증합니다. 정상 계획은 케이스별 CSV, 첫 시작 시각과 호출한 로컬 도구는 trace JSON에 기록합니다. 입력 정의는 `scenarios/inputs/license_planner_availability/license_planner_availability_test_cases.json`, 출력은 `scenarios/results/license_planner_availability/`에서 확인합니다.

실제 모델과 도구 호출을 확인하려면 `OPENROUTER_API_KEY`가 설정된 상태에서 다음을 실행합니다. OpenRouter 요청이 케이스마다 발생합니다.

```powershell
python -m scenarios.run_license_planner_test_cases --case-id license_planner_case_04_personal_availability_api
```

이 통합 러너는 임시 로컬 HTTP 서버를 띄우고 각 JSON 본문을 실제 `POST /api/v1/study-plans` 경로로 보냅니다. 각 계획 요청은 OpenRouter `openai/gpt-6-luna`에 실제 요청을 하며, API의 HTTP 200 응답, 필수 도구 호출 순서, 첫 주제, 준비 기간 내 일정 여부, 요일별 가능 시간 준수, 바쁜 일정 충돌 여부를 검사합니다. 공부 날짜는 모델이 정하므로 정확한 시작 시각은 검사하지 않습니다. 결과 CSV와 상세 trace는 `scenarios/results/license_planner/`에 기록됩니다. 요약 파일은 마지막 실행 결과로 덮어쓰므로, 이전 통과 기록이 현재 API 쿼터나 네트워크 상태를 보장하지 않습니다. `--case-id`를 생략하면 전체 실호출 케이스를 실행합니다. 제공자의 속도 제한·크레딧 오류는 공개 API에서 HTTP 502 `UPSTREAM_ERROR`로 반환됩니다. OpenRouter 계정의 사용량·크레딧·한도를 확인하고, 원인을 해결한 뒤 별도 실행으로 기록합니다. 자동 재시도는 하지 않습니다.

각 케이스는 `scenarios/inputs/license_planner/license_planner_test_cases.json`에서 `request` 객체에 API 요청 필드 전체를 JSON으로 지정합니다. `assessment_results`, `busy_schedules`, `weekly_availability`를 포함해 HTTP API 계약을 확인합니다. 실제 API 응답과 일정은 통합 테스트에서 검증합니다. 실행 결과는 다음처럼 저장됩니다.

- `<case_id>_result.csv`: 외부 일정과 공부 일정
- `<case_id>_tool_trace.json`: HTTP 상태, 실제 호출 순서/인자, 예상 및 실제 일정, 통과 여부, `inference`(선택 모델, 모델 요청 수, 경과 시간, 응답별 반환 모델과 토큰·비용 사용량. 반환되지 않은 값은 `null`)
- `license_planner_test_summary.json`: 모든 케이스의 요약

통합 테스트 통과 기준은 HTTP 200, 자격증 프로필 조회 → 문항별 토픽 분석 → 일정 생성 도구 순서, 예상 첫 토픽, 준비 기간 내 일정, 요일별 가능 시간 준수, 바쁜 일정과의 충돌 없음, CSV 반환입니다. 모델이 공부 날짜를 정하므로 정확한 시작 시각은 고정하지 않습니다. 자기평가는 학습 분량의 입력이며 별도의 수준 평가 도구는 없습니다. HTTP 문항 매핑은 선택 자격증 카탈로그의 토픽을 사용합니다.

### 일정 제안 오류와 모델 요청 한도

일정이 만들어지면 서버는 모델에 더 묻지 않고 바로 응답합니다. `tests/api_tests/test_plan_generation.py`는 마지막 허용 요청에서 일정이 만들어진 기록된 도구 호출을 재생해 이 경로가 HTTP 200으로 끝나는지 확인합니다. 기록된 5문항 trace는 모든 문항을 모델이 분류한다고 가정하므로, 테스트는 기록 파일을 바꾸지 않고 각 지문을 사용자 정의 문항으로 표시한 요청(`test_support/question_banks.py`의 `custom_question_variant`)으로 재생합니다. 분석 뒤 Topic 수 확인에서 용량이 부족하면 일정 생성 시도 없이 HTTP 422 `NOT_ENOUGH_TIME`으로 멈춥니다.

반복 오류 검사는 같은 인자로 같은 오류가 다시 날 때만 멈추므로, 인자가 매번 다른 잘못된 제안(과목 누락, 오타 과목명, 0분 날짜 배정 등)은 호출 한도까지 이어질 수 있습니다. 이 절의 제안 오류는 진단 통계가 없는 레거시 내부 요청에만 해당합니다. 진단 요청의 `build_study_schedule`은 인자를 받지 않으므로 모델이 잘못 배분할 공부량이 없습니다. 레거시 요청에서는 이를 줄이기 위해 `build_study_schedule` 스키마의 `topic`과 `date`를 enum으로 제한합니다. 분석 전에는 선택 자격증의 과목 목록(내부 호환 `problem_results`는 입력 과목 이름 그대로), 분석 후에는 실제 분석된 과목만 허용하고, 날짜는 날짜별 가용 시간이 있을 때 1분 이상 공부할 수 있는 날짜만 허용합니다. 분석이 성공하면 그 함수 응답에 `build_requirements`를 함께 보냅니다. 레거시 요청에는 필수 과목 목록과 날짜별 가용 시간이, 진단 요청에는 필수 과목 목록과 `topic_allocation_owner: "backend"`만 들어갑니다. 이 안내는 모델에 주는 힌트일 뿐이고, 실제 제안은 서버가 이전과 똑같이 검증합니다. 과목 누락, 오타, 0분 날짜, 하루 용량 초과는 여전히 고칠 수 있는 제안 오류이며, 모델이 6회 안에 고치지 못하면 HTTP 502입니다. 입력 시간이 부족하다는 HTTP 422는 독립적인 최소 용량 확인에서만 나옵니다. `tests/license_planner_tests/test_planning_capacity.py`는 이런 제안 오류를 고정 응답으로 재생해 검증할 뿐이고, 실제 모델에서 실패가 얼마나 줄었는지는 측정하지 않습니다.

모델 요청은 각각 최대 45초까지 걸릴 수 있고 생성은 최대 6회 요청하므로, 서버 처리 시간이 Android 앱의 120초 요청 제한을 넘을 수 있습니다. 이때 앱에는 연결 오류가 뜨지만 서버는 계획을 저장할 수 있습니다. 현재 모델의 지연 시간이나 성공률은 측정된 기준이 없습니다. 과거 Gemini 측정(2026-10-20 전후 비교를 포함)은 [보관된 개발 가이드](https://github.com/snuhcs-course/swpp-2026-project-team-02/blob/6d8af7fe65295f286c881d7d6c059c4844bd633f/backend/DEVELOPER_GUIDE.md)에 보존되어 있으며 현재 모델의 성능 근거가 아닙니다.

## 문항 은행 유지보수

진단 문항은 공식 기출이나 검증된 진단이 아니라 직접 작성한 예시 문항입니다. `assessment_questionnaire/questions.json`은 보관용 문항 모음(collection)이고, 최상위 `onboarding_question_ids`가 진단에 쓰는 문항을 순서대로 지정합니다. 질문 API와 CLI는 이 선택 문항만 내보내며, 선택 밖 문항과 초안은 보관만 됩니다. 문항 모음은 진단 선택 크기와 무관하게 늘릴 수 있고 고정 상한은 없습니다. 현재 모음과 선택은 같은 18문항이며, 대한상공회의소 2024–2026 컴퓨터활용능력 2급 필기 출제기준(Windows 10, Office 2021)의 주요 항목마다 1–4문항씩, 과목별 9문항(4지선다, 문항당 1점)입니다. 최상위 `syllabus_version`(`"2024-2026"`)은 항목 매핑에 쓴 출제기준 주기를 기록하는 내부 값이며 API로 보내지 않습니다.

| 과목 | 출제기준 주요 항목 | 문항 ID | 문항 `topic` |
| --- | --- | --- | --- |
| 컴퓨터 일반 | 컴퓨터 시스템 활용 | 6–8 | 컴퓨터 시스템 활용 |
| 컴퓨터 일반 | 인터넷 자료 활용 | 9–12 | 인터넷 자료 활용 |
| 컴퓨터 일반 | 컴퓨터 시스템 보호 | 13–14 | 컴퓨터 시스템 보호 |
| 스프레드시트 일반 | 응용 프로그램 준비 | 15 | 스프레드시트 기본 |
| 스프레드시트 일반 | 데이터 입력 | 16 | 스프레드시트 기본 |
| 스프레드시트 일반 | 데이터 계산 | 1–3 | 스프레드시트 기본, 함수와 데이터 관리 |
| 스프레드시트 일반 | 데이터 관리 | 5 | 스프레드시트 기본 |
| 스프레드시트 일반 | 차트 활용 | 4 | 차트와 분석 |
| 스프레드시트 일반 | 출력 작업 | 17 | 페이지 설정과 인쇄 |
| 스프레드시트 일반 | 매크로 활용 | 18 | 매크로 활용 |

항목당 문항이 적어 문항 하나의 정오답이 해당 Topic 점수를 크게 바꿉니다. 모음 크기(현재 18), 진단 선택 크기(18)와 실제 검토 근거는 서로 다릅니다. 18문항은 PR 검토를 위해 내부 `review_status`가 `reviewed`로 준비되어 있을 뿐이며, 두 번째(팀원) 내용 검토는 아직 완료되지 않았습니다. 지금까지의 검토 근거는 2024–2026 출제기준 PDF에 대한 에이전트 확인뿐이고, 이는 팀원 검토를 대신하지 않습니다.

대한상공회의소 [2027–2029 출제기준](https://license.korcham.net/co/examguide04Sub.do?cd=0103&mm=21&no=320236&pg=1)과의 공식 비교는 완료되었습니다. 은행은 계속 2024–2026 출제기준에 매핑되어 있으며(`syllabus_version: "2024-2026"`, 진단 선택 ID 1–18 변경 없음), 새 주기에 맞춘 은행 갱신은 2027년에 별도 변경으로 진행합니다. 비교에서 확인되어 그 변경으로 넘긴 차이는 다음과 같습니다.

- ID 6·8: 2024–2026 기준(Windows 10)에 따른 문항입니다. 지문에서는 “Windows 10”을 빼 버전 중립으로 바꿨지만, 새 주기(Windows 11) 기준으로 다시 매핑한 것은 아닙니다.
- ID 9–12: 주요 항목 이름이 인터넷 자료 활용에서 디지털 정보 활용으로 바뀌었습니다.
- ID 10: 별도 멀티미디어 활용 세부항목이 없어져 매핑을 다시 정해야 합니다.
- 인공지능(AI) 기초, AI 윤리, ICT 융합 기술을 다루는 문항은 모음과 선택 어디에도 없습니다.

따라서 2027-01-01부터 후속 변경이 반영될 때까지 이 은행은 현행 출제기준보다 뒤처집니다. 비교를 마쳤다고 해서 새 주기 범위를 다룬다는 뜻은 아닙니다. 더 깊은 문항 세트, 정기 점검(check-in) 문항 제공과 응답 이력, 실기 작업형 문제, 시간 제한 모의고사는 이 은행의 범위 밖입니다.

각 문항 레코드는 공개 필드(`id`, `prompt`, `choices`, `correct_answer`, `possible_score`)와 계획용 `topic` 외에 내부 메타데이터를 가집니다.

| 필드 | 의미 |
| --- | --- |
| `subject` | `컴퓨터 일반` 또는 `스프레드시트 일반` |
| `syllabus_section` | 위 표의 출제기준 주요 항목(계획용 `topic`과 별개) |
| `explanation` | 정답 해설. `reviewed` 문항은 비어 있으면 안 됩니다 |
| `provenance` | `kind`(`authored`/`external`), 작성자·출처를 적는 `reference`, 외부 문항은 재사용 근거 `reuse_basis` |
| `review_status` | `draft` 또는 `reviewed`. 정답·선택지·해설·출제기준 매핑·출처 검토를 마친 문항만 `reviewed`로 바꿉니다 |

초안(`draft`)은 해설·태그·정답이 비어 있어도 보관할 수 있지만, 모든 레코드는 중복되지 않는 양의 정수 ID와 `provenance`가 필요합니다. 쓰지 않는 문항의 ID를 다른 문항에 재사용하지 않습니다. `reviewed` 레코드는 진단 선택에 들어 있지 않아도 완전해야 하고(지문, 일반 선택지 두 개 이상, 정답, 양의 유한 배점, `topic`·`subject`·`syllabus_section`·`explanation`) `topic`이 `config/certifications.json`에 있어야 합니다. 제출 결과 대조에 쓰이기 때문입니다. 은행 레코드는 예약 키 `UNKNOWN`을 선택지로 가질 수 없습니다. API가 제공하는 모든 은행은 `onboarding_question_ids`가 반드시 있어야 하며, 코드에 자격증 ID 목록을 두지 않습니다. 진단 선택은 비어 있지 않고 중복·없는 ID가 없어야 하며, 선택 문항은 모두 `reviewed`이고 배점 합계가 유한해야 합니다.

문항 은행, 진단 선택, `question_banks.json` 매핑, 활성화 카탈로그(`certification_selector/certifications.json`)와 계획 카탈로그(`config/certifications.json`)가 서로 맞지 않으면(활성화된 자격증의 계획 항목·매핑·은행 파일 누락, 다른 자격증 ID의 은행, `assessment_questionnaire` 밖 경로, 잘못된 UTF-8·JSON·내용) `assessment_service.AssessmentConfigurationError`가 납니다. 질문 API와 계획 생성은 모두 일부·전체 문항이나 모델 분류로 대신하지 않고 모델 호출·저장 전에 HTTP 500 `INTERNAL_ERROR`를 반환합니다. 응답 메시지는 경로나 trace가 없는 고정 문구이고, 자격증 ID와 실패한 필드·카탈로그를 적은 진단은 서버 로그(`api_server` logger)에만 남습니다. 활성화되지 않은 ID는 질문 API에서 계속 404입니다.

문항 내용·선택 검증은 표준 라이브러리만 쓰는 `assessment_questionnaire/validation.py`에 있습니다. 서비스와 질문 CLI가 같은 모듈을 쓰며, 이 모듈은 서비스·planner·카탈로그·자격 증명 모듈을 가져오지 않습니다. 그래서 CLI는 `backend/`에서 `python -m assessment_questionnaire.cli`와 `python assessment_questionnaire/cli.py` 두 방식 모두로 실행되고, 진단 선택이 없는 사용자 정의 문서도 계획 카탈로그 없이 검사합니다. 잘못된 문서(UTF-8·JSON 오류, 빈 지문·선택지, 일반 선택지 한 개, 잘못된 정답 키·배점, 넘치는 배점 합계 등)는 문항을 보여 주거나 결과를 쓰기 전에 `오류: ...`와 종료 코드 2로 끝납니다. 은행의 검토·출처 규칙과 제출 결과 규칙은 이 기본 내용 검사를 공유하되 서로 다릅니다. 초안은 ID·상태·출처만 검사합니다.

서버는 검증한 은행 스냅샷(공개 선택 문항과 대조용 `reviewed` 색인)을 프로세스 안에 자격증·경로마다 최신 하나씩, 최대 8개까지 보관합니다. 요청마다 활성화 카탈로그·매핑·은행 파일의 stat 값(장치·inode·크기·mtime_ns·ctime_ns)과 경로 포함 여부를 다시 확인하고, 하나라도 바뀌면 잠금 안에서 다시 읽고 검증합니다. 읽는 동안 파일이 바뀌면 최대 3번 다시 시도한 뒤 설정 오류로 끝냅니다. 다시 만들기에 실패하면 이전 스냅샷을 버리므로 잘못된 파일로 바꾼 뒤에도 이전 문항이 제공되지 않고, 파일을 고치면 다음 요청부터 복구됩니다. 반환 값은 매번 새로 만든 사본이라 호출자가 바꿔도 캐시는 바뀌지 않습니다. 계획 Topic 카탈로그(`config/certifications.json`)는 프로세스 시작 때 한 번 읽어 대조·도구 스키마·배분에 같은 값으로 쓰므로, Topic을 바꾸면 서버를 다시 시작해야 합니다.

문항을 모음에 추가하기만 하면 진단과 앱은 바뀌지 않습니다. 진단 선택을 바꿀 때만 아래 파일을 함께 바꿉니다.

진단 선택 문항이나 그 내용을 바꿀 때는 다음 파일을 함께 검토합니다. 각 파일의 역할이 달라 한 곳만 고치면 서버·앱·데모의 표시와 채점이 어긋날 수 있습니다.

| 파일 | 역할 | 검토할 내용 |
| --- | --- | --- |
| `assessment_questionnaire/questions.json` | 서버 문항 은행 | `correct_answer`가 실제 정답이며 선택지 키에 있는지, `possible_score`, 문항 `topic` |
| `config/certifications.json` | 자격증별 Topic 목록 | 문항 `topic`과 Agent 분류 스키마가 쓰는 Topic 이름이 일치하는지 |
| `../frontend/app/src/main/java/com/swpp/licenseplanner/domain/LocalTopics.kt` | 앱의 문항 ID별 단원 표시 | 문항 ID와 표시 단원 매핑. 서버 메타데이터가 아니라 화면·데모용 가정이며 서버로 보내지 않음 |
| `../frontend/app/src/demo/java/com/swpp/licenseplanner/data/DemoQuestionFixture.kt` | demo 빌드의 내장 진단 선택 사본 | 지문·선택지·정답·배점이 질문 API의 선택 문항과 같은지(선택 밖 문항·메타데이터는 복사하지 않음) |
| `../frontend/app/src/main/java/com/swpp/licenseplanner/domain/Scoring.kt` | 앱의 로컬 채점 | 정답 키와 같으면 맞음, '모르겠음'은 항상 0점이라는 규칙이 새 문항에도 맞는지 |

질문 API(`GET /api/v1/certifications/{id}/questions`)는 `topic`을 빼고 문항을 보냅니다(`assessment_service.py`). 따라서 앱 화면의 단원 표시는 `LocalTopics.kt`의 고정 매핑입니다. 계획 생성 때는 검토된 레코드와 같은 ID·문항 내용으로 제출된 문항마다 그 레코드의 `topic`을 쓰고, 나머지 문항만 Agent가 문항 내용을 읽고 `config/certifications.json`의 Topic에 비중으로 다시 매핑합니다. 문항 내용을 바꾸면 이전 앱이 보내는 그 문항만 Agent 분류 경로로 처리됩니다. 두 매핑이 같다고 가정하지 말고, 문항을 바꾼 뒤 위 파일들을 실제로 대조합니다. 문항 수나 ID가 바뀌면 이를 고정값으로 쓰는 백엔드·프론트엔드 테스트와 시나리오 입력도 함께 확인합니다.

## 자격증 추가와 확장

새 시험을 추가할 때 백엔드에서 함께 바꾸는 파일은 다음과 같습니다. 도구 스키마의 자격증 ID와 Topic enum은 계획 카탈로그에서 자동으로 생성되고, 문항 결과는 Agent가 해당 자격증 목록의 Topic 여러 개에 비중으로 연결합니다.

| 파일 | 추가할 내용 |
| --- | --- |
| `config/certifications.json` | 계획 카탈로그: 고유 `id`, `display_name`, `topics`, `passing_score`. 서버 시작 때 한 번 읽으므로 바꾸면 재시작합니다 |
| `certification_selector/certifications.json` | 앱에 제공하는 목록: 같은 `id`와 `name`, `exam_authority`, `schedule_url`, `enabled: true`. 준비가 끝난 뒤에만 켭니다 |
| `assessment_questionnaire/<bank>.json` | 문항 은행: `certification_id`가 같고 `onboarding_question_ids`가 있으며, `reviewed` 문항의 `topic`이 계획 카탈로그에 있어야 합니다(위 문항 은행 유지보수 참고) |
| `assessment_questionnaire/question_banks.json` | 자격증 ID에서 은행 파일 이름으로 가는 매핑 |
| `tests/license_planner_tests/test_certification_consistency.py` | 위 세 파일이 서로 맞는지 확인하는 테스트(`test_support/catalog_consistency.py`의 `catalog_problems`). 활성화된 ID의 계획 항목·매핑·은행 파일 누락이나 은행 검증 실패를 ID와 함께 보고하며, 새 항목을 추가한 뒤 `backend/`에서 `python -m unittest discover -s tests/license_planner_tests -v`로 실행합니다 |

새 시험의 assessment JSON과 테스트 케이스도 추가합니다. Android 앱 쪽 단계(카탈로그 항목, Topic 매핑, demo 문항 fixture)는 `frontend/README.md`의 "Adding a certification" 절을 따릅니다.

향후 점수 기준을 확정하려면 진단 문제와 문제 난이도 자료가 필요합니다. 공식 시험 범위나 학습 자료를 온라인에서 가져오려면 출처가 검증되는 별도 데이터 도구를 추가해야 하며, 현재 코드는 온라인 검색을 수행하지 않습니다.

## Schedule Adjuster

Schedule Adjuster는 기존 일정 CSV와 변경 대상 `schedule_id`를 받아 실패한 자격증 공부 일정을 옮기거나 취소된 외부 일정을 제거합니다. OpenRouter Agent는 적절한 변경 도구를 선택하고, 일정 검증·이동·삭제·CSV 직렬화는 Python 코드가 수행합니다. 이 앱은 License Planner와 독립적으로 실행할 수 있습니다.

### 기능과 동작 규칙

- `study-번호`를 받으면 공부 일정으로 취급합니다. 기존 기간 길이와 주제를 유지하고 같은 주제의 기존 세션 이후로 이동합니다. 공유 개인 시간표가 있으면 그 요일·시간 안에서 다른 일정과 겹치지 않는 첫 구간을 선택합니다.
- `external-번호`를 받으면 취소된 외부 일정으로 취급하고 해당 행만 결과에서 제거합니다.
- 변경 대상이 아닌 일정 행은 원래 시작 시각과 종료 시각을 유지합니다. 결과 CSV는 시작 시각과 ID 기준으로 정렬됩니다.
- 일정 구간은 시작 포함·종료 제외로 처리합니다. 개인 시간표는 `config/user_availability.json`에서 자동으로 읽으며 `--availability-file`로 다른 파일을 지정할 수 있습니다. 시간표 파일이 없으면 기존 충돌 회피 규칙만 적용하고, 공휴일과 시험일은 현재 반영하지 않습니다. 주별 교체 시간과 자정을 넘는 구간도 License Planner와 같은 `study_availability.py` 해석기로 읽으며, 이동한 세션은 한 구간 안에 통째로 들어가야 합니다.
- 대상 ID가 입력 CSV에 없거나 ID 접두어/번호 형식이 잘못되면 오류를 반환합니다. 일정 ID는 중복될 수 없습니다.
- 자동 이동과 목적지를 지정하지 않은 남은 공부 배치는 이동한 블록이 연속 30분 이상의 공부 세션에 들어가고, 영향을 받는 이후 세션도 최소 길이를 유지할 때만 허용합니다. 학습자가 직접 선택한 이동 시간이나 확인한 남은 공부 배치 시간은 이 제한을 적용하지 않습니다.
- API `mode: "remaining"`은 Agent 없이 `remaining_study.py`로 여러 공부 일정의 남은 분을 한 번에 재배치하고, 전체가 들어갈 때만 저장합니다. 규칙은 `schedule_adjuster/README.md`에 있습니다.
- `batch`는 이동, 추가, 삭제와 변경된 시험일·공부 시간을 최종 일정 전체 기준으로 검증합니다. 오류가 발생한 목적지 행은 `error.schedule_id`로 식별합니다. `remaining_preview`는 모델 없이 남은 공부를 제안하고, 확인한 배치는 `batch`로 저장합니다. 두 모드와 `manual`, `remaining`은 기기·IP·서버 기준 시간당 60/240/600개 요청 한도를 공유합니다.
- 행과 메타데이터를 함께 저장할 때는 잠금 안에서 `base_revision`을 재검사하고, 두 임시 파일을 동기화한 뒤 커밋 의도 파일을 먼저 발행합니다. 다음 접근에서 남은 교체를 복구합니다. 응답을 받지 못한 클라이언트는 같은 계획의 행, 날짜와 `revision`을 조회합니다. 복구할 수 없는 의도 파일은 [운영 복구 안내](FRONTEND_INTEGRATION_GUIDE.md#recover-a-revisioned-edit)를 따릅니다.
- 현재 Agent는 `inspect_schedule`을 먼저 호출합니다. 주제가 있는 공부 일정이면 `inspect_topic_schedule`로 같은 주제의 세션을 확인한 뒤, 일정 유형에 맞는 변경 도구를 호출합니다.

### 입력 및 출력

| 항목 | 형식 | 규칙 |
| --- | --- | --- |
| `schedule_id` | 문자열 | `study-양의정수` 또는 `external-양의정수`; CSV에 있는 대상 ID여야 합니다. |
| `schedule_csv` | 파일 경로 또는 CSV 문자열 | CLI에서는 CSV 경로를 받고, 새 열 순서는 `schedule_id,start_date,end_date,topic`입니다. 기존 3열 CSV도 읽으며 영어 또는 한국어 헤더를 허용합니다. |
| 개인 가능 시간 | `config/user_availability.json` 또는 `--availability-file` JSON | 선택. `weekly_availability` 아래 요일별 `start`/`duration_minutes` 구간(구형 `start`/`end`도 허용)과 선택적 `availability_overrides`를 지정합니다. 세션 길이를 수용할 수 있는 구간이 없으면 조정 오류를 반환합니다. |
| 날짜·시간 | `YYYY/MM/DD/HH/MM` | 시작 시각은 종료 시각보다 빨라야 합니다. 구간은 시작 포함·종료 제외입니다. |
| 출력 CSV | `schedule_id,start_date,end_date,topic` | 공부 주제를 보존한 조정 후 전체 일정을 반환합니다. 외부 일정은 주제가 없으면 빈 값입니다. |

예시 입력:

```csv
schedule_id,start_date,end_date,topic
external-101,2026/10/06/18/00,2026/10/06/20/00,
study-201,2026/10/05/19/00,2026/10/05/20/00,Charts
study-202,2026/10/08/18/00,2026/10/08/20/00,Functions
```

`study-201`을 이동하면 ID·주제·기간 길이는 유지됩니다. 주제가 있는 경우 같은 주제의 다른 세션 중 가장 늦게 끝나는 시각 이후부터 빈 구간을 찾고, 개인 시간표가 있으면 해당 시간표 안으로 제한합니다. HTTP로 저장된 계획(`schedule_csv_file`)의 공부 일정을 이동하면 서버는 계획 생성 때 저장한 시험일을 사용합니다. `exam_date`는 생략할 수 있고, 보내면 저장값과 정확히 같아야 하며 다르면 `422 INVALID_INPUT`(`exam_date: must match the selected plan's stored exam date`)입니다. 시험일 메타데이터가 없는 이전 저장 계획은 날짜를 보내더라도 `422 INVALID_INPUT`(`This saved plan has no stored exam date. Create a new plan before adjusting study sessions.`)로 거절되며 새 계획을 만들어야 합니다. 이런 계획도 목록·다운로드·외부 일정 취소는 그대로 됩니다. 손상되었거나 읽을 수 없는 메타데이터는 `500 STORAGE_ERROR`입니다. 시험일 메타데이터가 있는 계획은 날짜를 보내지 않는 이전 Android 릴리스의 네 필드 요청도 저장된 시험일로 조정됩니다. `schedule_csv_file`이 없는 비저장 요청은 보낸 `exam_date`를 기준으로 하며 저장하지 않습니다. 이때 공부 일정 이동에는 유효한 `exam_date`가 필요하고, 없거나 `null`이거나 형식이 틀리면 모델 호출과 파일 변경 없이 `422 INVALID_INPUT`입니다. 어느 경우든 새 종료 시각이 시험 시각을 넘는 후보는 허용하지 않고, 시험 전 빈 구간이 없으면 `NOT_ENOUGH_TIME`으로 기존 계획을 보존합니다. CLI·도메인 호출의 `exam_date`는 여전히 선택 사항입니다. `external-101`이 취소되면 해당 행만 제거되고 나머지는 보존됩니다. CLI는 결과 CSV를 stdout에, 작업 요약과 도구 호출명을 stderr에 씁니다.

### 입력·출력 및 오류 형식

이 절은 Schedule Adjuster의 논리 입력 및 CSV 형식을 설명합니다. 웹 API 경로, HTTP 상태와 프론트엔드 연동 방식은 이 문서 앞의 `HTTP API와 Android 프론트엔드 연결` 절 및 `FRONTEND_INTEGRATION_GUIDE.md`를 기준으로 합니다. 아래 요청 예시는 도메인 수준 입력 형태입니다. 실제 HTTP 요청에서는 일정 배열 키가 `schedule`이 아니라 `schedules`이며 JSON 응답을 반환합니다. CLI는 `schedule_id`와 CSV 파일 경로를 인자로 받아 CSV 내용을 `AdjustmentRequest`로 변환합니다.

입력은 변경 대상 ID 하나와 원본 일정 전체입니다. 일정 ID는 `study-` 또는 `external-` 접두어 뒤에 양의 정수가 와야 하며, 그 ID가 CSV에 존재해야 합니다. 새 CSV는 네 열(`schedule_id,start_date,end_date,topic`)을 사용하며 기존 세 열 CSV도 입력으로 허용합니다. 시간 값은 `YYYY/MM/DD/HH/MM` 형식입니다. 영어 헤더와 대응하는 한국어 헤더를 허용합니다.

```json
{
  "schedule_id": "study-201",
  "schedule": [
    {
      "schedule_id": "external-101",
      "start_date": "2026/10/06/18/00",
      "end_date": "2026/10/06/20/00",
      "topic": ""
    },
    {
      "schedule_id": "study-201",
      "start_date": "2026/10/05/19/00",
      "end_date": "2026/10/05/20/00",
      "topic": "Charts"
    }
  ]
}
```

성공 출력은 네 열의 CSV입니다. 공부 일정 이동은 ID, 주제, 기존 기간 길이를 유지하면서 날짜를 바꾸고, 취소된 외부 일정은 해당 행만 결과에서 제거합니다. 나머지 행은 그대로 출력합니다.

```csv
schedule_id,start_date,end_date,topic
study-201,2026/10/08/20/00,2026/10/08/21/00,Charts
external-101,2026/10/06/18/00,2026/10/06/20/00,
```

논리 입력 오류에는 ID 오류, 일정 미존재, CSV·날짜 형식 오류, 잘못된 일정 유형, 가능 시간 부족 등이 있습니다. CLI는 이를 `ERROR: 메시지`와 종료 코드 2로 표시하며, 웹 API는 `INVALID_INPUT`, `UPSTREAM_ERROR`, `NOT_FOUND`, `INTERNAL_ERROR` 코드를 가진 JSON 오류로 변환합니다. 프론트엔드에서 사용하는 실제 오류 응답은 아래 예시 형식입니다.

```json
{
  "error": {
    "code": "INVALID_INPUT",
    "message": "start_date: datetime must use exact YYYY/MM/DD/HH/MM format"
  }
}
```

| 오류 코드 | 발생 조건 |
| --- | --- |
| `INVALID_SCHEDULE_ID` | ID 접두어가 `study-`/`external-`가 아니거나 뒤에 양의 정수가 없음 |
| `SCHEDULE_NOT_FOUND` | 대상 ID가 원본 CSV에 없음 |
| `INVALID_CSV` | CSV가 비었거나 행의 열 수가 세 개 또는 네 개가 아님 |
| `DUPLICATE_SCHEDULE_ID` | 입력 CSV에 동일 ID가 두 번 이상 있음 |
| `INVALID_DATE` | 날짜·시간이 `YYYY/MM/DD/HH/MM` 형식이 아니거나 실제 시각이 아님 |
| `INVALID_DATE_RANGE` | 시작 시각이 종료 시각 이상임 |
| `WRONG_SCHEDULE_TYPE` | 공부 일정에 외부 일정 취소 도구를 호출하거나 반대로 호출함 |
| `TOOL_PREREQUISITE_FAILED` | 대상 조회 전에 변경 도구를 호출함 |
| `NO_AVAILABILITY_WINDOW` | 사용자 주간 시간표에 세션 길이를 수용할 수 있는 구간이 없음 |
| `AGENT_ERROR` | OpenRouter 통신 실패, 잘못된 모델 응답, 최대 반복 초과, 변경 도구 미호출 등 Agent 실행 실패 |

CLI는 오류를 stderr에 `ERROR: 메시지` 형식으로 출력하고 종료 코드 2를 반환합니다. 웹 API는 입력 검증 오류를 HTTP 422, OpenRouter 키 설정 누락을 HTTP 503, OpenRouter 인증·통신·응답 오류를 HTTP 502로 반환하며 응답 본문에 `error.code`와 `error.message`를 담습니다. 실제 API 응답 계약은 `FRONTEND_INTEGRATION_GUIDE.md`를 참고합니다.

### 폴더 및 파일

| 경로 | 역할 |
| --- | --- |
| `schedule_adjuster/cli.py` | `--schedule-id`, `--schedule-csv`, 선택적 `--availability-file` 인자를 받는 CLI 진입점 |
| `schedule_adjuster/models.py` | 일정 행, 조정 요청, 결과, 도구 trace 데이터 객체 |
| `schedule_adjuster/csv_io.py` | CSV 파싱/검증 및 출력 CSV 생성 |
| `schedule_adjuster/schedule_logic.py` | ID 판정, 기간 충돌 검사, 사용자 가능 시간 안에서 공부 일정 이동, 외부 일정 제거 규칙 |
| `schedule_adjuster/remaining_study.py` | 여러 공부 일정의 남은 분을 원래 순서대로 가장 이른 빈 가능 구간에 통째로 배치하되, 기간이 충분하면 새 계획과 같은 회복 시간(`plan_quality.replan_reserves`)을 먼저 비워 두는 결정적 일괄 규칙(API `mode: "remaining"`, 모델 없음) |
| `schedule_adjuster/availability.py` | 공유 개인 시간 JSON 로드 및 형식 검증 |
| `schedule_adjuster/tools.py` | Agent 도구 함수, 입력 검증, 도구 스키마 및 호출 이력 |
| `schedule_adjuster/agent.py` | OpenRouter function calling ReAct 루프 |
| `schedule_adjuster/settings.py` | OpenRouter API 키 로딩, Agent 반복·추론·출력 한도, CSV 및 날짜 설정 |
| `schedule_adjuster/README.md` | Schedule Adjuster 단독 실행 및 테스트 설명 |
| `tests/schedule_adjuster_tests/test_schedule_adjuster.py` | API 없이 실행하는 로컬 단위 테스트 |
| `tests/schedule_adjuster_tests/test_remaining_study.py` | 남은 공부 일괄 배치 규칙 단위 테스트 |
| `scenarios/inputs/schedule_adjuster/` | 여러 통합 테스트 설정과 입력 CSV |
| `scenarios/results/schedule_adjuster/` | 테스트 결과 CSV, 케이스별 도구 trace, 마지막 통합 실행 요약 |
| `scenarios/run_schedule_adjuster_test_cases.py` | 설정에 정의된 케이스들을 실제 OpenRouter Luna Agent로 실행하는 통합 테스트 러너 |

### Agent 도구 흐름

1. `inspect_schedule(schedule_id)`는 정확한 ID가 원본 일정에 있는지, 외부/공부 유형, 주제 및 적용 가능한 개인 주간 시간표를 조회합니다.
2. 주제가 있는 공부 일정은 `inspect_topic_schedule(topic)`로 실패 대상 외에 같은 주제의 공부 일정을 가져옵니다.
3. `reschedule_failed_study(schedule_id)`는 같은 주제의 다른 일정 이후 개인 시간표 안의 충돌 없는 구간으로 옮기며, 시간표 파일이 없을 때는 기존 규칙으로 처리합니다.
4. 외부 일정이면 `remove_cancelled_external_schedule(schedule_id)`가 취소 행을 제거합니다.

모델은 CSV를 직접 편집하거나 파일을 읽지 않습니다. 원본 일정은 Python 도구 상태 객체가 보유하며, 도구는 요청에서 지정한 대상 ID만 변경합니다. Agent 모델은 현재 OpenRouter `openai/gpt-6-luna`이며(`openrouter_client.py`), 최대 반복 횟수(5회)·추론 강도(`none`)·출력 토큰 한도(2048)는 `schedule_adjuster/settings.py` 상단에서 변경합니다. 도구 결과 연결 방식은 `schedule_adjuster/README.md`의 "모델 요청과 도구 연결"을 참고합니다.

### 실행 및 테스트

OS 환경 변수 또는 `backend/.env`에 `OPENROUTER_API_KEY`를 설정합니다. 설정 로더는 OS 환경 변수를 먼저 확인하고, 없으면 `schedule_adjuster/.env`, 그다음 `backend/.env`를 확인합니다. CLI 실행 예시:

```powershell
python -m schedule_adjuster.cli --schedule-id study-201 `
  --schedule-csv scenarios/inputs/schedule_adjuster/schedule_adjuster_case_01_study_move.csv `
  --availability-file availability.json `
  1> scenarios/results/schedule_adjuster/manual_adjusted.csv `
  2> scenarios/results/schedule_adjuster/manual_trace.txt
```

실제 모델 API 없이 로직과 CSV 변환 단위 테스트를 실행하려면:

```powershell
python -m unittest discover -s tests/schedule_adjuster_tests -v
```

실제 OpenRouter 호출과 도구 선택 순서를 검사하려면 `backend/`에서 통합 테스트 러너를 실행합니다. API 요청이 케이스마다 발생합니다.

```powershell
python -m scenarios.run_schedule_adjuster_test_cases
python -m scenarios.run_schedule_adjuster_test_cases --case-id schedule_adjuster_case_05_reschedule_with_personal_availability
```

케이스는 `scenarios/inputs/schedule_adjuster/schedule_adjuster_test_cases.json`에 추가합니다. 각 객체는 `case_id`, `schedule_id`, `schedule_csv`, `expected_action`, `expected_change_tool`을 지정하고, 개인 시간표를 별도 파일로 시험할 때 `availability_file`을 지정합니다. 이를 생략하면 기본 공유 프로필을 사용합니다. 다섯 번째 케이스는 수요일 20:00–22:00의 테스트 프로필을 불러와 실제 OpenRouter Agent가 고른 일정을 해당 시간 안에 옮기는지 검사합니다. `--case-id` 옵션으로 지정 케이스 하나만 실행할 수 있고 요약은 `<case_id>_summary.json`에 별도 저장됩니다. 전체 실행 결과는 `schedule_adjuster_test_summary.json`에 기록되므로 단일 케이스 실행이 전체 요약을 덮어쓰지 않습니다. 각 실행은 결과 CSV와 `<case_id>_tool_trace.json`을 생성합니다. trace에는 요청 횟수, 개인 시간표 적용·준수 여부, 대상 일정 충돌 여부, 기대/실제 작업 및 도구 순서, 다른 일정 행 보존 여부가 기록됩니다. 전체 실행은 모든 케이스가 `PASS`이고 종료 코드가 0인지 요약 JSON에서 확인합니다. 저장된 통과 결과는 최신 소스 변경을 자동 검증하지 않으므로 필요 시 러너를 다시 실행합니다.

### 현재 한계와 후속 개발 결정

입력에 실패 사유나 취소 상태 열은 없으므로 호출자가 선택한 ID를 실패/취소 대상으로 간주합니다. 실패 일정은 같은 ID, 주제, 기간 길이로 이동됩니다. `config/user_availability.json`이 있으면 같은 주제의 다른 일정 이후부터 해당 요일·시간표 안에서만 충돌 없는 슬롯을 찾습니다. 이 파일은 License Planner와 공유하며, CLI에서는 `--availability-file`로 대체 경로를 지정할 수 있습니다. 파일이 없으면 기존 동작을 유지합니다. 가능 구간이 없거나 세션 길이를 수용할 수 없으면 `NO_AVAILABILITY_WINDOW` 오류를 반환합니다. 이후 일정의 연쇄 이동, 공휴일, 시험 시각은 아직 지원하지 않습니다.




