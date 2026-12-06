# 또박리딩 (ReadingStamp)

초등학생 자녀의 **매일 영어 리딩 숙제를 기록·확인·보관**하는 안드로이드 앱입니다.
(Kotlin 클래스명·패키지 `com.syntaxerror.readingstamp` 등 영문 식별자는 그대로 두고, 스토어 표시 이름만 **또박리딩**으로 바꿨습니다.)
설계서 **v2.1 (v1.0 무료 출시 확정본)** 을 그대로 구현했습니다.

- **100% 무료 · 100% 무광고** (v1.0)
- **서버 없음 · 인프라 비용 0원** — Room DB + 앱 내부 파일 + 온디바이스 OCR/TTS
- 기록·녹음·사진은 **기기 안에만** 저장됩니다.

---

## 1. 빌드 & 실행

### 요구 사항
| 항목 | 버전 |
| --- | --- |
| Android Studio | Ladybug (2024.2.1) 이상 권장 |
| JDK | 17 |
| Gradle | 8.9 (wrapper 포함) |
| Android Gradle Plugin | 8.7.3 |
| Kotlin | 2.0.21 (KSP 2.0.21-1.0.28) |
| compileSdk / targetSdk | 35 |
| minSdk | 26 (Android 8.0) |

### Android Studio
1. `android/` 폴더를 **Open** (이 폴더가 Gradle 루트입니다).
2. SDK Manager에서 **Android 15 (API 35)** 와 **Build-Tools 35.0.0** 설치.
3. `Run ▶` — 첫 실행 시 Gradle이 의존성을 내려받습니다.

### 터미널
```bash
cd android
./gradlew assembleDebug          # debug APK
./gradlew bundleRelease          # release AAB (서명 전)
./gradlew testDebugUnitTest      # OCR 후처리 로직 JVM 테스트
./gradlew installDebug           # 연결된 기기에 설치
```
APK 경로: `app/build/outputs/apk/debug/app-debug.apk`

> 릴리스 서명은 포함되어 있지 않습니다. 스토어 업로드 시 `signingConfigs`를 추가하세요.

### 테스트
`app/src/test/.../media/OcrPostProcessorTest.kt` — ML Kit 없이 돌리는 순수 Kotlin 테스트(15개).
실제 기기에서 엉뚱한 문장이 나왔던 지면 사진의 OCR 결과를 그대로 픽스처로 써서
깨진 단어장 줄·표 셀·세로 캡션이 모두 빠지고 정답 기사 6문장이 순서대로 복원되는지 검증합니다.

### GitHub Actions
`.github/workflows/android.yml` — push/PR마다 `assembleDebug` + `bundleRelease`를 실행하고
`app-debug.apk`를 아티팩트(`ReadingStamp-debug-apk`)로 올립니다.

---

## 2. 화면 구성 (하단 탭 3개)

| 탭 | 화면 | 내용 |
| --- | --- | --- |
| **오늘 리딩** | `HomeScreen` | 요약 배너(연속일·이달 출석·확인 대기), 유형 칩, 제목 입력 + 최근 책 원터치, 사진 첨부, 원어민 먼저 듣기(바텀시트), 상시 보이는 녹음 도크 |
| **캘린더** | `CalendarScreen` | 월간 도장 달력, `확인 대기중 (N)` 필터, 유형 필터, 날짜별 기록, 같은 책 첫 녹음 vs 최근 녹음 비교 |
| **설정** | `SettingsScreen` | 자녀 프로필, 원어민 음성 + **미리듣기**, 매일 리마인더, 부모 잠금, ZIP 백업/복원, 저장 공간 |

**상세 & 부모 확인**(`DetailScreen`)은 하단 탭이 아니라, 캘린더의 기록 카드나 홈의
'확인 대기중' 목록을 탭했을 때 열리는 화면입니다. (확대 가능한 사진 뷰어 · ±5초/배속 플레이어 ·
확인 도장 · 칭찬 스티커 3종 · 한 줄 메모 · 카톡/문자 안전 공유 · 삭제)

### UI/UX 실무 개선 4가지 (반영 완료)
1. **하단 내비게이션 3탭** (`오늘 리딩 · 캘린더 · 설정`) — 상세는 캘린더/대기 목록에서 진입.
2. **홈의 '원어민 먼저 듣기'를 `ModalBottomSheet`로 분리** — 작은 화면에서도 빨간 녹음 버튼이 항상 보입니다.
3. **아이 스스로 별점(1~3)** — 저장 직후 "오늘 출석 도장 완료!" 팝업에서 선택, `selfRating`으로 저장·백업·상세 표시.
4. **설정에 원어민 목소리 `미리듣기` 버튼** — en-US / en-GB, 기본 속도로 샘플 문장 즉시 재생.

---

## 3. 핵심 기능

### 녹음 · 재생
- `MediaRecorder` → **AAC `.m4a`, 64 kbps, 44.1 kHz, 모노**
- **일시정지 / 이어녹음**, 실시간 **진폭 파형**, 녹음 중 **화면 꺼짐 방지**(`KeepScreenOn`)
- 저장 전 **미리듣기 + 다시 녹음**
- `Media3 ExoPlayer` — 재생/일시정지, **±5초**, 배속 **0.8x / 1.0x / 1.2x**, 진행률 시크

### 원어민 먼저 듣기 (자르기 없음)
- **ML Kit Text Recognition (Korean, `text-recognition-korean:16.0.1`)** 로 사진에서 본문 자동 추출
  - 한국어 모델은 한글 + 라틴 문자를 함께 읽습니다. 라틴 전용 모델이 한글을 `0l`, `94öCH` 같은
    깨진 문자열로 바꿔 단어장이 본문에 섞이던 문제를 없앴습니다.
  - 줄(Line) 단위 + 위치(boundingBox)로 수집 → `OcrPostProcessor`(순수 Kotlin)가 판별
    1. 쓰레기 줄 제거 — 한글/한자, 세로 캡션, 허용 문자가 3% 넘는 줄, 잡음 토큰(`2\C`, `9oct`, `LHHLHCH`)
    2. 위치로 문단 묶기 — 세로 간격 ≤ 중앙값 줄 높이 × 0.7 + 가로 겹침
    3. 산문 품질 점수 — 8단어 이상, 모음 있는 단어 80% 이상, 기능어 2종 이상, 평균 단어 길이 2~12자
  - 통과한 문단이 없으면 깨진 문장 대신 "영어 본문을 찾지 못했어요" 안내 + 다시 읽기/닫기
- 추출 문장을 **전체 연속 재생**(0.7x/0.85x/1.0x) · **문장 탭 재청취** · 원치 않는 줄 `X` 제외
- **Android TextToSpeech** — `en-US` / `en-GB`, 속도 조절

### 기록 · 캘린더
- Room `reading_sessions` (+ `@Index(profileId, date)`), `child_profiles`
- 연속 달성일(streak), 이달 출석일, 오늘 완료 여부, 확인 대기 건수
- 책 제목별 **첫 녹음 vs 최근 녹음** 비교 재생

### 부모 확인
- 확인 도장 + `👍 잘했어` / `👏 또박또박` / `⭐ 최고야` + 한 줄 메모
- **부모 잠금(곱셈 퀴즈)** — 설정 진입·기록 삭제 시

### 안전한 공유
- `FileProvider`로 **오디오(.m4a) + 책 제목/시간 요약 텍스트만** 공유
- **교재·신문 사진은 절대 공유하지 않음** (저작권 보호)

### 백업 · 알림
- `ZipBackupManager` — `manifest.json` + `audio/` + `photos/` 를 **ZIP 하나**로 내보내기/불러오기
  (`selfRating` 포함, 같은 이름 프로필은 재사용, 없는 파일은 건너뜀)
- **OS 자동 백업은 끔** (`android:allowBackup="false"`) — 자체 ZIP 백업과의 이중 복원,
  DB 행과 파일의 불일치를 막기 위해서입니다. 백업은 설정의 `내보내기`만 사용합니다.
- `WorkManager` 매일 리마인더 — Android 13+ `POST_NOTIFICATIONS` 요청, 오늘 이미 읽었으면 알림 생략
- 세션 삭제 시 연결된 `.m4a`·`.jpg` **즉시 함께 삭제**, 앱 시작 시 고아 파일 정리

---

## 4. 프로젝트 구조

```
app/src/main/java/com/syntaxerror/readingstamp/
├── ReadingStampApp.kt            # Application (DB·Repo·Settings·Backup 조립)
├── MainActivity.kt
├── data/
│   ├── local/                    # Room
│   │   ├── AppDatabase.kt
│   │   ├── ReadingSessionEntity.kt
│   │   ├── ChildProfileEntity.kt
│   │   ├── ReadingDao.kt
│   │   └── Converters.kt
│   ├── model/ReadingModels.kt    # 카테고리·스티커·통계·성장 비교·포맷터
│   └── repository/
│       ├── ReadingRepository.kt
│       └── SettingsRepository.kt
├── media/
│   ├── AudioRecorderManager.kt
│   ├── AudioPlayerManager.kt
│   ├── OcrTtsHelper.kt           # OcrTextExtractor(ML Kit 호출) + TtsNarrator
│   └── OcrPostProcessor.kt       # OCR 후처리(줄 거르기·문단 묶기·산문 판별, 순수 Kotlin)
├── util/
│   ├── FileStore.kt
│   ├── ZipBackupManager.kt
│   ├── ShareHelper.kt
│   ├── ReminderScheduler.kt
│   ├── ReadingReminderWorker.kt
│   └── NotificationHelper.kt
└── ui/
    ├── theme/                    # Color · Type · Theme
    ├── components/               # 카드·칩·별점·파형·플레이어·부모 퀴즈
    ├── navigation/ReadingStampRoot.kt
    └── screens/{home,calendar,detail,settings}/
```

```
app/src/test/java/com/syntaxerror/readingstamp/media/
└── OcrPostProcessorTest.kt       # 지면 OCR 픽스처 기반 JVM 테스트 15개
```

### 데이터 모델
```kotlin
ReadingSessionEntity(
  id, profileId, date(YYYY-MM-DD), category(NEWS/BOOK/TEXTBOOK/ETC), title,
  audioPath?, durationSec, photoPaths: List<String>, extractedText?,
  parentChecked, stickerType(NONE/THUMBS_UP/CLAP/STAR), parentNote?,
  selfRating(0~3), createdAt, updatedAt
)
ChildProfileEntity(id, name, dailyGoalMin, weeklyGoalDays, createdAt)
```

---

## 5. 권한

| 권한 | 용도 | 비고 |
| --- | --- | --- |
| `RECORD_AUDIO` | 리딩 녹음 | 녹음 버튼을 처음 누를 때 요청 |
| `POST_NOTIFICATIONS` | 매일 리딩 알림 | Android 13+, 리마인더를 켤 때 요청 |
| `CAMERA` | **선언하지 않음** | `ActivityResultContracts.TakePicture` + `FileProvider` 임시 파일 |
| 사진 | 권한 불필요 | `PickMultipleVisualMedia` (포토 피커) |

`FileProvider` authority: `${applicationId}.fileprovider`
경로: `files/audio/`, `files/photos/`, `cache/camera/`

---

## 6. 개인정보 · 저작권 원칙
- 모든 데이터는 **로컬**(Room + 앱 내부 저장소)에만 존재하며 전송되지 않습니다.
- OS 자동 백업(`allowBackup`)은 꺼져 있고, 사용자가 직접 실행하는 ZIP 백업만 있습니다.
- 녹음기·플레이어·TTS·OCR은 ViewModel이 소유하고 `onCleared()`에서 해제하며,
  화면을 벗어나면 진행 중인 녹음·재생을 즉시 멈춥니다.
- 촬영 사진은 개인 학습 확인용이며, **공유 대상에서 제외**됩니다.
- 앱에는 광고 SDK·분석 SDK·결제 모듈이 포함되어 있지 않습니다.
- v1.1+에서 Google Drive 자동 백업 등 **선택형** 확장을 검토할 수 있습니다.

---

© 2026 또박리딩 (ReadingStamp). 개인 학습용으로 제작되었습니다.
