# 달력 UI 후속 개선 검증 캡처

Android 에뮬레이터에서 실제 앱의 화면 컴포넌트를 테스트 일정으로 재현한 캡처입니다.
실제 사용자 계획·기록이나 서버 데이터는 사용하지 않았습니다.

| 검증 항목 | 캡처 |
| --- | --- |
| 오늘의 일정 목록 스크롤 및 하단 버튼 고정 | [화면](today-fixed-footer-scrolled-list.png) |
| 일요일부터 시작하는 공부 선호 시간 구성 | [화면](sunday-first-availability.png) |
| 안내 전 접힌 이동 창 | [화면](outside-notice-calendar-before.png) |
| 선호 시간 밖 안내 시 자동 펼침, 시간 카드 전체 표시 | [화면](outside-notice-calendar-after.png) |
| 주 보기의 일정 높이에 맞춘 제목 줄바꿈 | [화면](week-title-wraps-to-slot-height.png) |
| 일 보기의 일정 높이에 맞춘 제목 줄바꿈 | [화면](day-title-wraps-to-slot-height.png) |

`LoadingScreensCaptureTest`의 해당 재현 테스트에서 생성했습니다.
긴 제목 캡처는 `TimedCalendar` 컴포넌트 검증 화면이고, 이동 안내 캡처는 홈 달력 위에서
접힌 창에 선호 시간 밖 응답을 발생시켜 자동으로 펼쳐지는 흐름을 검증한 화면입니다.
