# Schedule Adjuster

이 프로그램은 원본 일정 CSV와 변경 대상 `schedule_id`를 받아 실패한 공부 일정을 옮기거나 취소된 외부 일정을 제거합니다. 외부 일정은 취소된 한 행을 제외하고 모두 유지합니다. OpenRouter 모델 `openai/gpt-6-luna`를 쓰는 Agent는 도구를 선택하고, 일정 변경 계산과 CSV 변환은 Python 코드가 수행합니다.

## 입력과 출력

명령줄 입력은 변경 대상 ID와 원본 CSV 경로입니다. 새 CSV 열은 `schedule_id,start_date,end_date,topic`이며 시작·종료 값은 `YYYY/MM/DD/HH/MM`입니다. 기존 세 열 CSV도 읽을 수 있습니다. 일정 구간은 시작 포함·종료 제외입니다. ID는 이전 일정 생성 프로그램의 출력과 같이 `study-번호` 또는 `external-번호` 형식이어야 합니다.

- 실패한 공부 일정(`study-N`): 주제가 있으면 Agent가 같은 주제 세션을 먼저 조회합니다. 기존 기간 길이와 주제를 유지하고, 같은 주제의 다른 세션 중 가장 늦게 끝나는 시각 이후부터 충돌하지 않는 구간을 찾습니다. `config/user_availability.json`이 있으면 실제 날짜의 가능 구간(주별 교체 시간, 자정을 넘는 구간 포함) 하나 안에 세션 전체가 들어가는 곳으로만 이동합니다. 주제가 없는 구형 행도 같은 가능 시간 규칙을 적용합니다. 다른 일정 행은 그대로 둡니다.
- 취소된 외부 일정(`external-N`): 취소 행만 제거하고 나머지 외부 일정과 공부 일정은 보존합니다.
- 출력: `schedule_id,start_date,end_date,topic` CSV. 주제는 이동 후에도 유지되며 외부 일정 주제는 비어 있을 수 있습니다. stdout은 결과 CSV, stderr는 조정 작업과 tool trace입니다.

예시:

```powershell
python -m schedule_adjuster.cli --schedule-id study-104 --schedule-csv schedule.csv `
  1> adjusted_schedule.csv 2> adjustment_trace.txt
```

실행할 때는 OS 환경 변수 또는 `schedule_adjuster/.env`에 `OPENROUTER_API_KEY`를 설정합니다. OS 환경 변수가 우선하며, 개발 워크스페이스에서는 `schedule_adjuster/.env`에 값이 없을 때 상위 폴더의 `.env`도 확인합니다. `GEMINI_API_KEY`는 더 이상 사용하지 않습니다. 키는 첫 모델 요청 직전에만 읽습니다. 배포 시에는 프로그램 전용 비밀 설정으로 분리하세요. 반복 횟수·추론 강도·출력 토큰 한도는 `settings.py`에서, 모델 ID·endpoint·timeout은 `backend/openrouter_client.py`에서 바꿉니다.

개인 공부 가능 시간은 License Planner와 공유하는 `config/user_availability.json`에서 자동으로 읽습니다. 형식은 다음과 같고, 입력에 포함되지 않은 요일은 공부 불가로 처리합니다.

```json
{
  "weekly_availability": {
    "monday": [{"start": "23:00", "duration_minutes": 90}],
    "saturday": [{"start": "09:00", "end": "12:00"}]
  },
  "availability_overrides": {"2026/11/23": {}}
}
```

구간은 `start`와 1~1439분 `duration_minutes`로 적고 시작한 요일에 속합니다(월요일 23:00/90분은 화요일 00:30까지). 구형 같은 날 `start`/`end`도 읽습니다. `availability_overrides`는 월요일 날짜 키로 그 주 전체를 교체하며 `{}`는 공부하지 않는 주입니다. 파서·겹침 검사·날짜별 해석은 License Planner와 같은 `backend/study_availability.py`를 씁니다. 읽기만으로는 파일을 다시 쓰지 않습니다.

다른 JSON 파일을 지정하려면 `--availability-file availability.json`을 추가합니다. 파일이 없으면 기존처럼 기존 일정과 주제 순서만 고려해 이동합니다. 시험일까지 남은 가능 구간(이후 주별 교체 시간 포함) 어디에도 세션 길이를 수용할 구간이 없으면 조정 오류를 반환합니다. 취소된 외부 일정 제거는 가능 시간 설정과 무관합니다.

## 수동 이동

HTTP `mode: "manual"`은 모델 없이 지정 시각으로 한 공부 일정만 옮깁니다.
`confirm_external_overlap`은 기본 false인 boolean으로, true이면 보존된 외부
일정과의 겹침만 허용하며 외부 행을 지우지 않습니다. `confirm_outside_availability`는
공부 가능 시간 밖 예외를 독립적으로 확인합니다. 두 조건이 있으면 둘 다 필요하고,
과거·준비 시작·시험 종료·다른 공부 일정 겹침·stale/storage 검사는 항상 적용합니다.
null/비boolean 또는 manual 밖에서 전달한 외부 겹침 flag는 모델 호출·변경 전에
거절합니다. 서버는 새 기기 캘린더를 확인하지 않으며 자동 이동은 기존 충돌 회피를 유지합니다.

## 남은 공부 일괄 재배치

`remaining_study.place_remaining_sessions`는 저장된 계획의 여러 공부 일정에 남은 분을 한 번에 다시 배치하는 결정적 규칙입니다. 모델·Agent를 쓰지 않으며 API의 `mode: "remaining"`이 호출합니다(요청 형식은 [FRONTEND_INTEGRATION_GUIDE.md](../FRONTEND_INTEGRATION_GUIDE.md)).

- 지시 하나는 원본 공부 일정 ID, 남은 분(1분 이상, 원래 길이 이하), 결과 ID입니다. 결과 ID가 원본과 같으면 원래 길이 전체여야 하고, 다르면 현재 모든 공부 일정 번호보다 큰 새 `study-N`이어야 합니다.
- 지시된 원본 행을 모두 먼저 제거하고, 나머지 공부·외부 일정은 그대로 둔 채 바쁜 시간으로 봅니다. 이미 서로 겹쳐 있던 보존 행은 그대로 남습니다.
- 원본의 시작 시각, 종료 시각, `study-N` 번호(숫자 비교) 순서로 하나씩 배치합니다. 각 지시는 준비 시작, `replan_from`, 현재 시각 다음 분 중 가장 늦은 시각 이후에서 가장 이른, 가능 구간 하나에 통째로 들어가고 다른 행과 겹치지 않는(시작 포함·종료 제외) 구간에 놓입니다. 앞 순서에서 배치한 행도 다음 지시의 바쁜 시간입니다. 시작 시각은 5분 단위 시각으로 올리며, 기존 공부 일정의 끝에 바로 이어지는 시각만 예외입니다(`study_sessions.placement_start`).
- 남은 기간(재배치 하한부터 시험까지)의 가능한 시간이 있는 날이 6일 이상이면 새 계획과 같은 회복 시간을 먼저 비워 둡니다(`plan_quality.replan_reserves`). 연속으로 쓸 수 있는 마지막 구간의 끝 60분(안 되면 30분)과, 마지막 20% 마무리 구간 앞에서 끝 쪽부터 4번째마다의 날짜입니다. 이 기준으로 전부 들어가지 않으면 끝 구간만 비우고, 그래도 안 되면 비우지 않으므로 예전에 성공하던 요청은 실패하지 않습니다. `validate_remaining_destinations`(확인한 시작 시각)에는 적용하지 않습니다.
- 가능 구간은 공용 해석기를 써서 전날 시작해 자정을 넘는 구간과 주별 교체 시간을 반영하고, 시험 시각에 정확히 끝나는 배치는 허용합니다. 주제는 원본 주제를 그대로 쓰며 같은 주제 순서 규칙은 적용하지 않습니다.
- 한 지시라도 들어갈 곳이 없으면 `NOT_ENOUGH_TIME`으로 전체를 거절하고 아무것도 바꾸지 않습니다. 이 결과는 정해진 순서·통째 배치 규칙에서 실패했다는 뜻이며, 나누거나 순서를 바꿔도 불가능하다는 증명은 아닙니다.

### 확인한 시작 시각으로 일괄 이동

`mode: "remaining"`의 모든 지시에 `new_start_date`를 넣으면
`validate_remaining_destinations`가 지정한 시각만 검증하며 다른 시간을 찾지 않습니다.
일부 지시에만 넣거나 시각 형식이 잘못되면 `INVALID_INPUT`입니다.
이때만 최상위 boolean `confirm_outside_availability`(기본 false)를 받습니다.
기존 지시만 보낼 때는 이 필드를 생략해야 합니다.

원본 순서대로 현재 한국 시각의 다음 분, 준비 시작, `replan_from`, 시험 종료,
보호된 공부 일정과 앞서 배치한 일정, 외부 일정, 공부 시간 창을 검사합니다.
거절 코드는 차례로 `MANUAL_MOVE_IN_PAST`, `BEFORE_PREPARATION_START`,
`INVALID_INPUT`, `EXAM_BOUND_EXCEEDED`, `STUDY_SESSION_OVERLAP`,
`EXTERNAL_EVENT_OVERLAP`, `OUTSIDE_STUDY_WINDOWS`이며 HTTP 422입니다.
맞닿는 구간과 시험 시각에 끝나는 구간은 허용합니다. 시간 밖 확인은 마지막
검사만 면제하며 외부 겹침은 면제할 수 없습니다. 전체 검증 후 한 번만 저장하고,
경합은 409로 거절합니다. 모델 호출과 프로필 변경은 없습니다.

## 저장된 계획 일괄 편집

`mode: "batch"`는 버전 2 메타데이터가 있는 자기 계획 하나에 적용합니다.
`base_revision`이 최신일 때 이동, 추가, 삭제, 시험일 또는 공부 시간 변경을
함께 검증하고 저장합니다. 수정한 행을 최종 일정과 비교하므로 두 세션의
자리를 바꿀 수 있습니다. 같은 한국 날짜의 기존 일정은 해당 날짜의 허용된
과거 시각으로 옮길 수 있습니다. 공부 시간 밖과 외부 일정 겹침은 각 행에서
따로 확인합니다. 목적지 오류에는 `error.schedule_id`가 포함됩니다.

`mode: "remaining_preview"`는 남은 시간을 먼저 통째로 배치하고, 필요할 때만
30분 이상인 조각으로 나눕니다. 회복 시간을 비워 둔 배치에서는 조각이 60분을
넘지 않으며, 그 배치가 들어가지 않으면 같은 방식으로 제한 없이 다시 배치합니다. 미리보기는 계획을 저장하지 않습니다. 확인한
배치는 같은 `base_revision`과 확정한 시간을 담은 `batch`로 보냅니다.
네 결정적 모드(`manual`, `remaining`, `batch`, `remaining_preview`)는
기기/IP/서버별 시간당 60/240/600번 한도를 공유합니다.
[요청 필드, 예시 및 복구 방법](../FRONTEND_INTEGRATION_GUIDE.md#revisioned-saved-plan-edits)을 참고하세요.

## Agent 도구

Agent는 원본 일정을 프롬프트에 통째로 받지 않습니다. `inspect_schedule` 도구가 정확한 ID, 종류, 주제를 조회합니다. 주제가 있는 공부 일정이면 `inspect_topic_schedule`이 같은 주제의 세션을 찾아 주제 학습 순서를 반영하고, 그 다음 재배치 도구를 호출합니다.

1. `inspect_schedule(schedule_id)`: 대상이 CSV에 있는지, 일정 종류와 주제, 적용할 개인 시간표를 확인합니다.
2. `inspect_topic_schedule(topic)`: 주제가 있는 study 일정만 대상으로 같은 주제 일정을 확인합니다.
3. `reschedule_failed_study(schedule_id)`: study ID만 허용하고 같은 주제의 다른 학습 이후 사용자 가능 시간 안의 빈 슬롯으로 이동합니다.
4. `remove_cancelled_external_schedule(schedule_id)`: external ID만 허용하고 취소된 행을 제거합니다.

각 변경 도구는 사용자가 제출한 ID만 수정할 수 있고, 대상 종류가 잘못되거나 ID가 없으면 명확한 도구 오류를 반환합니다. Agent 반복은 제한되어 있고, 실행 기록에는 호출 도구와 인자가 순서대로 남습니다.

변경 도구가 요청한 대상에 맞는 결과를 기록하면 Agent는 그 자리에서 종료합니다. 같은 모델 응답에 남은 도구 호출은 실행하지 않고, 결과 설명을 받기 위한 추가 모델 요청도 보내지 않습니다. 따라서 반환되는 요약(`agent_summary`)은 모델이 쓴 문장이 아니라 도구가 기록한 검증된 결과 메시지입니다. 마지막 허용 응답에서 성공해도 반복 제한 오류가 나지 않으며, 마지막 외부 일정을 취소해 일정이 비어도 성공입니다. 조회만 했거나, 변경 도구가 오류를 반환했거나, 모델이 텍스트로만 완료를 주장한 경우는 성공이 아닙니다. API의 결과 검증, 충돌 확인, 같은 파일 저장 단계는 그대로 적용됩니다.

## 모델 요청과 도구 연결

Agent는 OpenRouter Responses API(`POST https://openrouter.ai/api/v1/responses`)에 비스트리밍 요청을 보냅니다. 요청마다 `reasoning.effort: none`, `max_output_tokens: 2048`, `store: false`, `parallel_tool_calls: false`와 현재 도구 선언(`type: function`, 소문자 JSON Schema 타입, `strict: false`)을 보내며, 요청은 최대 5번이고 자동 재시도나 다른 모델 전환은 없습니다. 서버에 대화를 저장하지 않으므로 Agent가 요청 안에서 대화 기록을 유지합니다. 직전 응답의 출력 항목을 그대로 다음 요청에 붙이고, 각 도구 결과는 원래 호출의 `call_id`를 가진 `function_call_output`으로 돌려줍니다. 응답 항목의 `id`는 `call_id`로 쓰지 않습니다.

도구는 호출 순서대로 실행하며, 실행 직전에 `call_id`가 비어 있지 않고 이번 요청에서 처음 나왔는지, 이름이 제공한 도구인지, `arguments`가 JSON 객체인지 확인합니다. 이 검사에 실패하거나 응답이 거절·미완료·오류이거나 형식이 잘못되면 상위 오류(API 502)로 끝나고 일정을 바꾸지 않습니다. 도구가 반환한 오류(예: `PREREQUISITE`, `WRONG_TARGET`)는 관찰 결과로 모델에 돌려줘 같은 요청 한도 안에서 고칠 수 있습니다.

## 폴더 구조

- `schedule_adjuster/`: 모델, CSV 입출력, 조정 로직, Agent tools, OpenRouter Agent 루프, CLI
- `tests/schedule_adjuster_tests/`: API 없이 실행되는 단위 테스트
- `scenarios/inputs/schedule_adjuster/`: 다중 케이스 설정 JSON과 테스트용 원본 CSV
- `scenarios/results/schedule_adjuster/`: 케이스별 결과 CSV, 도구 호출 trace, 통합 요약
- `scenarios/run_schedule_adjuster_test_cases.py`: 케이스 설정을 순회해 실제 OpenRouter Luna Agent를 호출하는 전용 테스트 러너

이 두 폴더가 이전 프로그램의 `license_planner/`와 기존 테스트 폴더와 구분되는 새 프로그램입니다.

## 로컬 테스트

```powershell
python -m unittest discover -s tests/schedule_adjuster_tests -v
```

이 테스트는 실제 모델 API를 호출하지 않고(모델 응답은 스크립트로 대체) ID 종류 판정, 외부 일정 보존/취소, 공부 일정 이동, 기간 충돌 회피, CSV 형식을 검사합니다.

## OpenRouter Agent 통합 테스트

`OPENROUTER_API_KEY`를 설정한 뒤 `backend/` 디렉터리에서 테스트 러너만 실행합니다. 이 테스트는 케이스마다 OpenRouter `openai/gpt-6-luna`를 호출하므로 네트워크 연결과 사용 가능한 크레딧이 필요합니다.

```powershell
python -m scenarios.run_schedule_adjuster_test_cases
python -m scenarios.run_schedule_adjuster_test_cases --case-id schedule_adjuster_case_05_reschedule_with_personal_availability
```

케이스 추가는 `scenarios/inputs/schedule_adjuster/schedule_adjuster_test_cases.json`에 `case_id`, 대상 `schedule_id`, 입력 CSV, 기대 작업, 기대 변경 도구를 추가하면 됩니다. 개인 가능 시간 파일을 쓸 때는 `availability_file`도 지정합니다. CSV/JSON 입력은 같은 입력 폴더에 둡니다. 다섯 번째 케이스는 수요일 20:00–22:00 프로필에 공부 일정을 이동하는 실호출 테스트입니다. `--case-id` 옵션은 해당 케이스만 실행해 모델 요청 횟수를 줄이고, 결과 요약을 `<case_id>_summary.json`에 별도로 기록하여 전체 실행 요약을 덮어쓰지 않습니다. 러너는 `scenarios/results/schedule_adjuster/`에 결과 CSV와 도구 호출 이력을 기록합니다.

성공 여부는 세 가지로 확인합니다. 터미널에 모든 케이스가 `PASS`로 표시되고 프로세스 종료 코드가 0이어야 합니다. 각 `*_tool_trace.json`에서 `inference.model_request_count`가 1 이상이고 `called_tools`가 `inspect_schedule` 다음에 기대한 변경 도구 순서로 기록되어야 합니다. 마지막으로 결과 CSV에서 공부 일정 이동 또는 취소 외부 일정 제거가 반영되고 다른 일정 행이 유지됐는지 확인합니다. `schedule_adjuster_test_summary.json`에는 전체 케이스의 판정이 모입니다.

`inference`에는 Agent가 실제로 요청에 쓴 선택 모델(`selected_model`), 모델 요청 수, 경과 시간(초), 응답별 반환 모델과 토큰·비용 사용량이 기록되며, 제공자가 반환하지 않은 값은 0이 아니라 `null`입니다. 응답 없이 실패한 요청도 선택 모델을 기록하고, 해당 케이스에서 모델 요청이 없었으면 `selected_model`은 `null`입니다. 러너는 한 Agent를 모든 케이스에 재사용하므로 Agent가 첫 요청 직전에 고른 모델이 실행 전체에 유지되고, 실행 중 바꾼 `OPENROUTER_MODEL`은 다음 실행부터 적용됩니다. 이 trace는 요청이 실제 OpenRouter 호출 경로를 거쳐 Agent의 도구 응답까지 돌아왔다는 점을 보여줍니다. 이전 결과 파일의 `gemini_api_request_count`는 Gemini 시절 기록입니다. API 키 자체나 원시 HTTP 응답 본문은 저장하지 않습니다. 인증, 네트워크, 모델 응답 오류가 발생하면 해당 케이스는 `FAIL`이며 요약에 오류가 기록됩니다.

## 현재 동작 가정과 필요한 제품 결정

공휴일과 휴일 예외 목록은 아직 지원하지 않습니다. 시험일이 주어지면 옮긴 공부 일정은 시험 시각까지 끝나야 하며, 그런 구간이 없으면 `NOT_ENOUGH_TIME`입니다. CLI·도메인 호출에서 `exam_date`는 선택 사항입니다. HTTP `POST /api/v1/schedules/adjust`에서는 저장된 계획(`schedule_csv_file`)이 생성 때 저장한 시험일을 쓰고(생략 가능, 보내면 같아야 함), 시험일 메타데이터가 없는 이전 저장 계획은 새로 만들어야 하며, 비저장 공부 이동은 유효한 `exam_date`가 없으면 `422 INVALID_INPUT`입니다. 자세한 규칙은 [DEVELOPER_GUIDE.md](../DEVELOPER_GUIDE.md)와 [FRONTEND_INTEGRATION_GUIDE.md](../FRONTEND_INTEGRATION_GUIDE.md)에 있습니다. 개인 반복 시간표가 설정되면 공부 일정은 그 요일·시간 구간으로 제한되고, 미설정이면 원래 종료 시각부터 기존 충돌이 없는 동일 길이 구간을 찾습니다. 외부 일정 취소는 그 행을 출력에서 제거합니다.

현재 남은 제품 결정은 실패 일정 이동 후 뒤따르는 공부 일정을 연쇄 이동할지, 취소된 외부 행을 삭제할지 취소 상태로 보존할지, 공휴일을 조정 가능 시간에 반영할지입니다. 개인 반복 주간 가능 시간은 `config/user_availability.json`에서 이미 반영합니다. 일정 CSV에 상태 열이 없으므로 외부 취소 여부는 사용자가 대상 ID를 선택했다는 사실로 판단합니다.


