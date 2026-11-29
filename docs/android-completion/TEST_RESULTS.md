# 검증 결과 · 2026-11-29

| 검증 | 결과 |
|---|---|
| 원본 프로젝트 gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue | 종료 1. Windows 한글 경로에서 Gradle 테스트 실행기가 테스트 클래스를 실행하지 못함. APK 및 lint 개별 작업 성공 |
| 최종 영문 임시 경로 gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --continue | 종료 0. JVM 테스트 157 개, 실패·오류 0 개. lint 0 errors, 69 warnings, 1 hint |
| 실제 Android 무선 ADB install -r 및 am instrument -w | 최종 APK 및 테스트 APK 설치 성공. 3개 통과. 앱 패키지 확인, 큐 재개방·계정 격리, 역순·중복·360개 제한 검사 |
| 실제 서버 인수 | 인증 계정 2개·실제 모델·워치를 함께 사용한 시험 미수행. 네트워크 단위 테스트는 테스트용 HTTP 서버 사용 |
| APK | app/build/outputs/apk/debug/app-debug.apk · SHA-256 9CAB4ED404E6A15746D9653C3798110F67EB21F0AF503A10115A2EF061E64C0D |

영문 검증 경로에 원본 프로젝트의 동일 소스와 로컬 설정을 복사한 뒤 Gradle 명령을 실행했다. 그 결과 APK를 원본 프로젝트의 위 경로에 복사하고 연결 기기에서 시험했다. 빌드 시 운영 Spring 주소를 지정하지 않아 debug 기본값은 에뮬레이터용 10.0.2.2:8080이다. 실제 기기의 서버 인수 시험에는 접근 가능한 주소로 재빌드가 필요하다.
