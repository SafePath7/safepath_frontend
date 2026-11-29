# Android 잔여 작업 보고 · 2026-11-29

Android main 0468b8b는 fetch 후 origin/main과 양방향 차이 0, 시작 시 변경 파일 0개였다. 백엔드는 로컬 develop 8c4f682보다 38커밋 앞선 origin/develop 647b987을 git show로 조사했다. 기존 compose.local.override.yaml은 사용자 파일이다. AI main 96c9691의 app/main.py와 events.py를 조사했다.

| 작업 | 이번 변경 또는 기존 구현 | 판정과 남은 검증 |
|---|---|---|
| P0-00 | 세 저장소 및 Android 앱·웨어 공통 계약 비교 | 소스 기준 계약은 API_CONTRACT 참조 |
| T01 | Firebase UID 확인, 401에서 새 토큰으로 한 번 재요청, 반복 401 로그아웃. 전송 실패 자동 재시도·리다이렉트 해제. 세션 오류 코드와 5xx 안내 | 단위 검증. 실제 Firebase 만료 검증 필요 |
| T02–03 | 기존 회원 등록·프로필 및 보호자 관계 화면, 위치 권한 재검사 재사용 | 두 계정 가입·전환·해제 미검증 |
| T04 | 복구 불가능한 세션 404 안내. 기존 시작·상태·종료 유지 | 서버 종료 인증 차단 |
| T05 | 계정·채널별 최근 360개 좌표, 측정 시각 기준 중복 제거·정렬. 서버 위치 방송의 시각과 대기 요청 일치 시 삭제. 채널 변경 시 전송 루프 취소. 재접속 간격 1~60초 | 기기 DB 계측 검증. 실제 STOMP·화면 꺼짐 이동 미검증 |
| T06 | 보호자 목록 갱신 실패 시 이전 목록 정리. 채널 조회 403/404/410 시 해당 행과 선택 해제 | 연결 유지 중 권한 철회 전파 지연 미검증 |
| T07–08 | 기존 FCM 수신·대상 확인·길게 누르는 SOS 사용 | 2기기 수신, 5초 지연 및 인증 해제 미검증 |
| T09–10 | 기존 워치 3초 WAV·모션 수신 유지. 음성 처리 대기열 3개로 제한 | 실시간 AI 업로드 및 실제 폰 위험 질문 미완료 |
| T11 | 설정에서 음성 등록 상태 조회·삭제 확인·삭제 후 재조회. 위치 공유 안내 정정 | 음성 등록·서버 감지 정책 반영 미완료 |
| T12 | 소유자 이탈 질문 구독, 현재 UID·세션으로 제한, 질문 ID로 YES/NO 전송. 재탐색 응답 후 세션 경로 재조회, 지도·워치 표시 | 화면 밖 질문·TIMEOUT·실제 재탐색 미검증. 서버 점수와 로컬 점수 동등성 미확정 |
| T13–14 | 기존 로컬 인증과 위험 기록 조회 재사용 | 서버 서명 검증·공유 링크·후기 계약 차단 |
| T15–16 | 단위 테스트, lint, APK, 실기기 DB 테스트 | TEST_RESULTS 및 BLOCKERS 참조 |

### 변경 파일
- app/src/androidTest/java/com/example/safepath_test1/OfflineJourneyTest.kt
- app/src/main/java/com/example/safepath_test1/SafePathMain.kt
- app/src/main/java/com/example/safepath_test1/backend/AccountApi.kt
- app/src/main/java/com/example/safepath_test1/backend/AuthenticatedBackend.kt
- app/src/main/java/com/example/safepath_test1/backend/BackendApi.kt
- app/src/main/java/com/example/safepath_test1/session/JourneyLocationService.kt
- app/src/main/java/com/example/safepath_test1/session/LocationQueue.kt
- app/src/main/java/com/example/safepath_test1/ui/guardian/ActiveGuardianScreen.kt
- app/src/main/java/com/example/safepath_test1/ui/home/HomeScreen.kt
- app/src/main/java/com/example/safepath_test1/ui/settings/SettingsScreen.kt
- app/src/main/java/com/example/safepath_test1/wear/WearVoiceRelayService.kt
- app/src/test/java/com/example/safepath_test1/backend/SessionContractTest.kt
- app/src/test/java/com/example/safepath_test1/ui/login/BackendApiContractTest.kt
