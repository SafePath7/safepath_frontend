# Android 연동 계약

백엔드 origin/develop 647b987 기준. HTTP는 Firebase ID 토큰 Bearer, STOMP는 CONNECT Authorization 헤더를 사용한다.

| 담당 Controller | Android 요청 및 결과 |
|---|---|
| Auth / User | POST /api/auth/login → REGISTERED 또는 SIGNUP_REQUIRED. POST /api/users/me/registration에 name, GET/PATCH/DELETE /api/users/me. PATCH /phone과 미디어 계정 삭제 503 처리 필요 |
| GuardianRegistration | /api/guardian-registrations에서 GET 목록·POST guardianId 요청, PATCH /{id}/accept, reject, revoke, permissions. 수락 및 canViewLocation 확인 후 관계 ID 대신 guardianId를 세션에 전달 |
| SafeReturnSession | POST /api/safe-return/sessions에 guardianIds, selectedRoute. 201 id, startedAt, channelId. GET /{id}/status에 id, startedAt, selectedRoute. PATCH /{id}/end는 인증된 소유자, 요청 본문 없이 204 |
| LocationUpdate | /ws, /app/connections/{channelId}/locations 전송, /topic/connections/{channelId}/locations 수신. 필드는 latitude, longitude, accuracyMeters, capturedAt(Instant). 응답에 서버 시각 및 safetyStatus 포함. 전송 후 같은 좌표 방송이 있더라도 유실·재연결 경계에서 서버 exactly-once는 보장되지 않음 |
| GuardianMonitoring | GET /api/guardian/monitoring/sessions/users/{userId}/active → id, startedAt 또는 204. /{id}/channel → channelId, /{id}/route → 경로 또는 204 |
| Notification | PUT /api/notifications/fcm-token에 비어 있지 않은 fcmToken. POST /api/notifications/sos → 202 successCount, failureCount. 수신 시각은 반환하지 않음 |
| Route / RouteDeviationResponse | POST /api/routes에 origin, destination. 경로별 coordinates, safetyScore, observedFraction, sameAsTypes 사용. /topic/connections/{channelId}/route-deviation은 소유자만 구독. sessionId, questionId, detectedAt, distanceMeters 수신. POST /api/safe-return/sessions/{sessionId}/route-deviation-responses에 questionId, answer(YES/NO/TIMEOUT), 성공 204. YES 후 상태 재조회 |
| Risk | /api/risk-events 목록·상세 및 PATCH /{id}/status. 이벤트 전송 주체는 AI. Android에서 AI 생성 이벤트 재생성 금지 |
| VoiceProfile | GET /api/voice-profiles/me → registered 및 시각. DELETE /api/voice-profiles/me. 서버 내부 특징 요청은 모바일 호출 대상에서 제외 |

AI main 96c9691의 POST /api/ai/analyze는 multipart file, session_id, seq, captured_at, motion, lat, lng, accuracy_m, location_at을 받는다. 시각은 epoch ms, motion은 rate_hz, source, samples 배열([t_ms,ax,ay,az,gx,gy,gz])이다. Authorization은 백엔드로 전달하며 API_KEY가 설정된 배포는 X-API-Key도 검사한다. 응답 mode(model/dummy), risk_score, risk_type, event_id, event_status(created/grouped/failed 등)를 구분한다. POST /api/ai/voice-profiles는 file과 선택적 urgent_file을 받는다. 배포 인증 정책과 모델 접근은 확인되지 않았다.
