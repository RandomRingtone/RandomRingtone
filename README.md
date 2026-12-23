# 랜덤 밸소리 (RandomRingtone)

Android 17용 벨소리 및 기본 알림음 랜덤 변경 앱입니다.

## 현재 구현 상태

- [x] Android 17(API 37) 프로젝트 및 GitHub Actions 빌드 구성
- [x] 상단 메뉴 / 벨소리·알림 탭 / 우측 추가 버튼 UI
- [x] 폴더 및 개별 음악 선택
- [x] SAF 읽기 권한 영구 보존 시도 및 접근 상태 검사
- [x] SQLite 기반 음악 목록 및 선택 상태 저장
- [x] 폴더 접기/펼치기, 검색, 랜덤 후보 체크
- [x] MediaStore 시스템용 음악 사본 준비
- [x] 수신 통화 RINGING → IDLE 이벤트 후 기본 벨소리 변경 연결
- [x] 알림 게시 감지 후 시스템 기본 알림음 변경 연결
- [x] 좌측 메뉴의 권한 상태 확인 및 시스템 설정 이동
- [x] 앱 전면에서 동작하는 미리듣기 / 탐색 / 이전·다음 재생
- [ ] 최초 실행 안내 및 폴더 재연결 전용 화면
- [ ] 적용 기록 화면 및 설정 화면
- [ ] 음악 사본 정리, 백업 / 복원
- [ ] 실제 Android 17 기기 및 제조사별 전화/알림 테스트

완료된 코드가 있다는 것은 실제 기기에서 모든 제조사의 동작이 검증되었다는 뜻은 아닙니다. 특히 NotificationListenerService는 알림 게시를 감지할 뿐 실제로 알림음이 재생되었는지 알 수 없으며, 다른 앱의 자체 알림 채널 소리를 강제로 바꿀 수 없습니다.

상세 범위와 테스트 조건은 [plan.md](plan.md)를 참고하세요.

## 개발 환경

- Android 17 / API 37 (compileSdk, targetSdk)
- Kotlin (AGP 내장 Kotlin 지원)
- Android Gradle Plugin 9.5.3
- Gradle Wrapper 9.6.0
- JDK 17
- XML 레이아웃 + RecyclerView
- SQLiteOpenHelper 기반 로컬 카탈로그 (현재 초기 구현)
- SAF / MediaStore

## 빌드

Windows: .\\gradlew.bat assembleDebug

macOS / Linux: ./gradlew assembleDebug

APK 출력 위치: app/build/outputs/apk/debug/app-debug.apk

GitHub Actions는 Android 17 SDK에서 단위 테스트와 Debug APK 빌드를 실행하고 APK를 아티팩트로 업로드합니다.

## 데이터 및 권한 원칙

- SAF로 사용자가 선택한 폴더/파일만 접근합니다.
- 저장된 음악 목록은 폴더 스캔 실패만으로 삭제하지 않습니다.
- URI 접근 권한이 사라지면 기존 목록을 유지하고 권한 복구 상태를 표시합니다.
- 선택된 음악은 기본 벨소리/알림음에 사용할 수 있도록 MediaStore 사본을 준비합니다.
- 앱은 타 앱의 알림 채널이 가진 사용자 지정 사운드를 강제로 변경하지 않습니다.
- 미리듣기는 앱이 전면에 있을 때만 재생하고 백그라운드로 전환되면 정지합니다.
