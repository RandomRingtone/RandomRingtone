# 랜덤 밸소리 (RandomRingtone)

전화 벨소리와 앱 알림의 기본 알림음을 각각 등록한 음악에서 무작위로 변경하는 Android 앱입니다.

## 개발 상태

현재는 설계 확정 및 프로젝트 기반 초기화 단계입니다. 화면 골격과 GitHub Actions 빌드 구성을 먼저 추가했으며, 음악 등록·권한 영구 유지·데이터베이스·자동 변경 기능은 순서대로 구현합니다.

상세 설계와 완료 조건은 [plan.md](plan.md)를 참고하세요.

## 개발 환경

- Android 17 (API 37) 대상
- Kotlin (AGP 내장 Kotlin 지원)
- Android Gradle Plugin 9.6.0
- Gradle Wrapper 9.9.3
- JDK 17
- XML 레이아웃 및 RecyclerView

## 빌드

Windows: .\gradlew.bat assembleDebug

macOS / Linux: ./gradlew assembleDebug

APK 출력 위치: app/build/outputs/apk/debug/app-debug.apk

## 주요 설계 원칙

- SAF로 사용자가 선택한 폴더/파일만 접근합니다.
- 저장된 음악 목록은 폴더 스캔 실패만으로 삭제하지 않습니다.
- URI 접근 권한을 확인하고, 권한이 사라지면 기존 목록을 유지한 채 재연결을 안내합니다.
- 랜덤 후보 음악은 시스템에서 사용할 수 있는 MediaStore 사본을 검증한 후 자동 적용 후보로 사용합니다.
- Android 알림 채널의 자체 소리를 앱이 강제로 변경할 수 있다고 가정하지 않습니다.
