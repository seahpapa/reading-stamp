# 또박리딩 (Ttobak Reading) 설계서 · v3.0

> 영어 리딩 학습 녹음·확인 앱
> 문서 버전: **v3.0** (2026-12-06) · 이전 버전(v1.0 초안, v2.1 무료 출시 확정본) 내용은 **부록**에 그대로 보존
> 패키지: `com.syntaxerror.readingstamp` · 앱 이름: **또박리딩** · 개발자: 신텍스에러

---

## 0. 문서 이력

| 문서 버전 | 날짜 | 내용 |
| --- | --- | --- |
| v1.0 | 2026-12-06 | 최초 설계. 단일 기기 로컬 앱, 4개 화면, Room + 로컬 파일, 100% 무광고 |
| v2.0 | 2026-12-06 | 외부 검토 반영. 무료 v1.0 확정, 유료 UI 제거, 원어민 먼저 듣기(OCR+TTS) 추가 |
| v2.1 | 2026-12-06 | OCR 한글 겸용 인식기·노이즈 필터, 사진 저작권 안전 공유 원칙 확정 |
| **v3.0** | **2026-12-06** | **부모-자녀 기기 분리형으로 전환.** Firebase 클라우드 동기화, 즉시 푸시, 녹음·사진 공유(C안), 구독 수익화 |

### 확정된 결정 사항
1. 앱은 **하나**, 첫 실행 시 **역할 선택**(부모 / 아이) — 스토어에 두 앱을 올리지 않는다.
2. **녹음 파일과 페이지 사진 모두 부모가 확인할 수 있다(C안).** 사진 원본은 기기 로컬, 공유용 축소본만 업로드.
3. 알림은 **즉시 푸시**(FCM + Cloud Functions). 15분 주기 폴링은 보조 수단으로만.
4. Firebase는 **Blaze(종량제) 요금제** 사용. 무료 한도 내에서 월 청구 0원, 예산 알림 설정.
5. 패키지명 `com.syntaxerror.readingstamp` 유지. 앱 표시 이름은 **또박리딩**.
6. 외부 공유(카톡·문자)에는 **사진을 포함하지 않는다** — 가족 간 확인과 외부 배포를 분리.

---

## 1. 제품 개요

- **타깃**: 초등학생 자녀(아이 폰) + 학부모(부모 폰)
- **핵심 가치**: 아이가 매일 영어 리딩을 녹음하면, 부모가 **듣고·보고·확인**해 주고, 그 칭찬이 아이에게 **바로** 돌아온다.
- **포지셔닝**: "부모가 자녀의 영어 리딩 숙제를 기록·확인·보관하는 학습 관리 도구" — 13세 미만 전용 앱으로 신고하지 않고 보호자용 관리 도구로 포지셔닝
- **정책**: **100% 무광고** (아이·부모 화면 모두). 광고 SDK 미탑재.
- **비용 원칙**: 사진 원본은 기기 로컬, 클라우드에는 확인용 축소본과 음성만. 30일 보관 후 자동 삭제.

---

## 2. 단계별 로드맵

| 버전 | 목표 | 핵심 내용 | 상태 |
| --- | --- | --- | --- |
| **v1.0.0** | 로컬 MVP | 단일 기기 녹음·캘린더·부모 확인·원어민 OCR/TTS·ZIP 백업 | 구현 완료 |
| **v1.1.0** | UI 리뉴얼 | 목업 스타일 파란 톤·히어로 카드·발음 성장 비교 박스 | 구현 완료 |
| **v1.2.0** | 역할 분리 | 역할 선택, 아이 2탭 / 부모 3탭, 확인 루프(로컬), Room v2 마이그레이션 | 구현 완료, 실기기 테스트 대기 |
| **v2.0.0** | 클라우드 연결 | Firebase Auth/Firestore/Storage/FCM/Functions, 초대코드, 즉시 푸시, 녹음·사진 공유 | 예정 |
| **v2.1.0** | 안정화 | 오프라인 업로드 큐, 재시도, 30일 자동 삭제, 다자녀 | 예정 |
| **v3.0.0** | 수익화 | Play Billing 구독, 발음 성장 비교 무제한, 리포트 카드 | 예정 |

각 단계는 **앞 단계가 실기기에서 검증된 뒤** 다음 단계로 넘어간다.

---

## 3. v1.0 — 로컬 MVP (구현 완료)

### 3.1 화면 (하단 3탭)
1. **오늘 리딩** — 히어로 요약(연속 일수·이달 출석), 유형 칩, 제목 입력, 페이지 사진 최대 3장, 원어민 먼저 듣기, 녹음 스튜디오(파형·일시정지·미리듣기), 저장 후 아이 별점 1~3
2. **캘린더** — 월간 도장, `확인 대기중 N` 필터, **발음 성장 비교**(첫 녹음 vs 최근 녹음), 날짜별 기록 목록
3. **설정** — 자녀 프로필·목표, 원어민 목소리(US/UK)·속도, 매일 알림, 부모 잠금(곱셈 퀴즈), ZIP 백업 내보내기/불러오기, 저장 공간

### 3.2 원어민 먼저 듣기 (OCR + TTS)
- **자르기 없음**: 아이가 페이지를 찍으면 그대로 동작.
- 인식기: **ML Kit `KoreanTextRecognizerOptions`**(한글+라틴 겸용). 한글을 라틴 문자로 오인식하던 문제 해결.
- 후처리 `OcrPostProcessor`(순수 Kotlin, 유닛 테스트 15건):
  1. 라인 단위 수집 + `boundingBox`
  2. 세로 캡션·한글 포함 줄·허용 문자 비율 3% 초과 줄 제거
  3. 노이즈 토큰 제거(`2\C`, `7|`, `40OA`, `9oct`, `LHHLHCH` 등), `U.S.`·`air-filled`·`3,000`은 허용
  4. 문단 묶기(세로 간격 ≤ 줄높이×0.7 + 가로 겹침)
  5. 산문 판별(8단어 이상, 모음 있는 단어 80%, 기능어 2종 이상)
  6. 실패 시 "영어 본문을 찾지 못했어요" 안내 + 다시 읽기
- 재생: Android TTS `en-US` / `en-GB`, 속도 0.7x / 0.85x / 1.0x, 문장 탭 재청취, X로 제외.

### 3.3 데이터 모델 (Room)
- `ReadingSession`: `id`, `profileId`, `date`, `category(NEWS/BOOK/TEXTBOOK/ETC)`, `title`, `audioPath`, `durationSec`, `photoPaths`, `extractedText`, `parentChecked`, `stickerType(NONE/THUMBS_UP/CLAP/STAR)`, `parentNote`, `selfRating`, `createdAt`, `updatedAt`
- 복합 인덱스 `(profileId, date)`
- `ChildProfile`: `id`, `name`, `dailyGoalMin`, `weeklyGoalDays`, `avatarColor`
- 파일 정리: 세션 삭제 시 `.m4a`·`.jpg` 동시 삭제(삭제 실패 Boolean 반환 → UI 토스트)
- 용량: AAC 64kbps 모노 3분 ≈ 1.4MB, 사진 1장 ≈ 0.25MB

### 3.4 v1.0에서 고친 결함 (이력)
- `allowBackup="false"` — 자체 ZIP 백업과 OS 자동 백업 충돌 방지
- ProGuard/R8 규칙(kotlinx.serialization·ML Kit·Room·Media3) 준비, `bundleRelease` 통과
- TTS 초기화 실패 시 영구 먹통 → 콜백에서 `initializing` 복구·세대 번호·동기화
- 녹음 시작 실패 시 마이크 누수 → `recorder` 선대입 + catch에서 release
- 재생 오류 무시 → `onPlayerError`로 상태·타이머 초기화, UI 안내
- ZIP 복원 시 검증 전 파일 복사 → 임시폴더 검증 후 이동, `../` 경로 차단, 2GB 상한
- 홈 안내문 중복 노출 제거

### 3.5 권한·크기
- 권한: `RECORD_AUDIO`, `POST_NOTIFICATIONS` (+ 라이브러리 병합: INTERNET, ACCESS_NETWORK_STATE, WAKE_LOCK, RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE)
- **CAMERA 권한 없음** — 시스템 사진 선택기 사용
- debug APK 약 64MB (ML Kit 번들 모델 포함)

---

## 4. v1.1 ~ v1.2 — UI 리뉴얼과 역할 분리

### 4.0 UI 리뉴얼 (v1.1.0, 완료)
- 크림/코랄 → **흰 배경 + 파랑(#2F6FED)** 테마, 카드 20dp·옅은 테두리
- 홈 **히어로 카드**(`연속 N일째 읽고 있어요!` + `이달 N회`), 최근 읽은 책 칩
- 캘린더 **발음 성장 비교 박스**(노란 박스, 첫 녹음 vs 최근 실제 재생)
- 상세: 사진 확대 · 플레이어 카드(±5초·배속) · 칭찬 스티커 · 파란 공유 버튼
- 설정: 프로필 카드 + 상태값이 붙은 리스트 행
- 색·타이포·간격은 `ui/theme` 토큰으로만 정의, 컴포넌트는 `ui/components`로 분리

### 4.1 역할 선택
- 첫 실행: **부모로 시작하기** / **아이로 시작하기**
- 선택은 로컬 설정(DataStore)에 저장. 설정에서 부모 잠금 퀴즈 통과 후 역할 전환(로컬 테스트용).
- 같은 Room DB를 공유하므로 **한 폰에서 역할을 바꿔 전체 흐름을 체험**할 수 있다.

### 4.2 아이 모드 (2탭: 오늘 리딩 · 내 달력)
- 오늘 리딩: 히어로(🔥 N일 연속), 유형 칩, 제목, 사진 3장, 원어민 듣기, 녹음, 자기 별점 → **부모 확인 대기**
- **내 녹음 다시 듣기**: 부모 확인 여부와 무관하게 아이도 자기 녹음을 재생 가능
- 내 달력: 완료 도장, 날짜별 기록, **부모님이 보낸 확인 도장·스티커·메모** 표시

### 4.3 부모 모드 (3탭: 확인하기 · 캘린더 · 설정)
- 확인하기: `확인 대기` 목록 최상단, 항목별 유형·제목·날짜·길이·사진 유무
- 상세: 사진 확대 + 녹음 재생 + 확인 도장·스티커·메모
- 캘린더: 자녀별 도장, 유형 필터, 책 제목별 모아보기, 발음 성장 비교
- 설정: 프로필, 초대코드(2단계), 목소리·속도, 알림, 부모 잠금, 백업, 저장 공간

### 4.4 확인 루프
1. 부모가 저장 → 세션에 `parentChecked=true`, `stickerType`, `parentNote`, `checkedAt` 기록
2. 아이 화면: 달력 초록 도장 + 오늘 리딩에 "엄마/아빠가 확인했어요 ⭐" 카드
3. 아이 알림: "엄마가 오늘 리딩을 확인했어요!" (로컬은 인앱 배너, 2단계는 FCM)
4. 부모가 확인 취소 → 아이 도장·카드도 사라짐
5. 아이가 녹음 재업로드·수정 → `parentChecked=false`로 리셋
6. 아이가 확인 전 삭제 → 부모 목록에서도 제거

### 4.5 v1.2.0 구현 메모
- 역할 저장: 기존 `SettingsRepository`(SharedPreferences)에 `user_role = PARENT | CHILD`. 역할이 바뀌면 `key(role)`로 내비게이션 전체를 새로 구성.
- 아이 모드: 설정 탭 숨김. `부모 모드` 전환은 아이 홈 상단 칩 → 곱셈 퀴즈 통과.
- 아이 상세: 부모 확인 편집 대신 읽기 전용 확인 카드 + **녹음 다시 올리기**(재녹음 시 확인 상태 리셋).
- 내 달력 셀: `완료`(확인 전, 파랑) / `확인`(부모 확인, 초록).
- 부모 모드: `확인하기` 탭 신설(대기 목록 최상단, 탭 라벨에 대기 건수 배지 9+), 녹음 라우트 미등록.
- 확인 로직은 순수 Kotlin `ReviewLoop`로 분리해 10건 테스트.
- Room **version 2 마이그레이션**(`checkedAt`, `remoteId`, `syncState` 3컬럼 ALTER). `fallbackToDestructiveMigration` 제거, `2.json` 스키마 저장. 기존 행 보존 확인.
- ZIP 백업에 `checkedAt` 포함(예전 백업은 null 허용).
- 문구는 성별 가정 없이 `부모님`으로 통일.
- 테스트: 35건 통과(OCR 15 + ReviewLoop 10 + Migration 5 + NavigationPlan 5).

---

## 5. v2.0 — 클라우드 연결

### 5.1 아키텍처
```
[아이 폰]                                   [부모 폰]
 녹음(.m4a) ─┐                            ┌─ 확인 도장·스티커·메모
 사진 축소본 ─┼→ Firebase Storage ────────┘
 메타데이터 ──┼→ Cloud Firestore ←──────── 실시간 리스너
              └→ Cloud Functions ──FCM──→ 즉시 푸시 (양방향)
```

### 5.2 인증·연결
- **부모**: Google 로그인 (이메일·비밀번호 입력 없음)
- **아이**: Firebase **Anonymous Auth** + **초대코드**만으로 연결 (이메일 수집 없음)
- **초대코드**: **8자 영숫자**, 유효 10분, 1회 사용, 실패 5회 시 자동 재발급 (6자리는 무차별 대입에 취약)
- **복구**: 기기 변경·앱 삭제로 익명 UID를 잃으면 부모가 코드를 재발급 → 재연결 시 기존 `familyId` 기록 유지

### 5.3 Firestore 스키마
- `families/{familyId}`: `ownerUid`, `planType(FREE/PRO)`, `createdAt`
- `families/{familyId}/children/{childId}`: `name`, `dailyGoalMin`, `weeklyGoalDays`, `deviceUid`, `connectedAt`
- `families/{familyId}/sessions/{sessionId}`: `childId`, `date`, `category`, `title`, `audioStoragePath`, `photoStoragePaths[]`, `durationSec`, `selfRating`, `parentChecked`, `stickerType`, `parentNote`, `checkedAt`, `createdAt`, `updatedAt`
- `inviteCodes/{code}`: `familyId`, `childId`, `expiresAt` (사용 즉시 삭제)

### 5.4 Storage
- `families/{familyId}/audio/{sessionId}.m4a`
- `families/{familyId}/photos/{sessionId}/{n}.jpg` — **1600px·JPEG 축소본**(장당 300~500KB)
- 원본 사진은 아이 기기 로컬에만 보관
- **공개 URL 미발급**, 인증된 SDK 경유 다운로드
- **30일 수명주기(GCS lifecycle)** 로 자동 삭제 (무료 플랜 정책)
- 세션 삭제 시 오디오·사진 동시 삭제

### 5.5 즉시 푸시 (FCM)
- Cloud Functions 트리거:
  - 아이가 세션 저장 → `families/{familyId}/children`의 부모 토큰으로 `"지우가 오늘 리딩을 올렸어요!"`
  - 부모가 확인 저장 → 아이 기기 토큰으로 `"엄마가 오늘 리딩을 확인했어요!"`
- 앱이 켜져 있을 때는 Firestore 실시간 리스너로 즉시 반영(푸시 없이도 UI 갱신)
- **15분 주기 WorkManager 확인은 보조 수단**(푸시 실패·토큰 만료 대비)

### 5.6 오프라인 우선
- 네트워크가 없어도 녹음·저장 가능 → 로컬 DB에 `syncState=PENDING`
- WorkManager가 재연결 시 자동 업로드, 실패 시 재시도(지수 백오프)
- 부모 폰은 한 번 받은 오디오를 로컬 캐시

### 5.7 보안 규칙 (초안)
```
match /families/{familyId} {
  allow read, write: if request.auth.uid == resource.data.ownerUid
                      || request.auth.uid in get(/databases/$(database)/documents/families/$(familyId)).data.memberUids;
  match /sessions/{sessionId} { allow read, write: if <family member> }
}
match /inviteCodes/{code} {
  allow get: if request.auth != null;      // 1회 사용 후 삭제
  allow list: if false;                    // 목록 조회 금지
}
```

### 5.8 비용 (Blaze)
| 항목 | 무료 한도 | 예상 사용 |
| --- | --- | --- |
| Firestore 읽기 | 5만 회/일 | 수백 회/일 |
| Firestore 쓰기 | 2만 회/일 | 수십 회/일 |
| Storage 저장 | 5GB (us-central1/us-west1/us-east1) | 월 40~80MB |
| Storage 다운로드 | 100GB/월 | 수백 MB |
| Cloud Functions | 월 200만 회 호출 | 수천 회 |
→ **월 청구 0원 예상.** 예산 알림 1,000원 설정 필수.

---

## 6. v3.0 — 수익화

- **무료**: 자녀 1명, 매일 녹음, 원어민 듣기, 부모 확인·칭찬, 푸시, **클라우드 30일 보관**
- **프로** (월 1,900~2,900원 / 연 19,000원):
  - 클라우드 **무제한 보관**
  - **1달 전·1년 전 발음 성장 비교** 무제한
  - 다자녀 프로필·기기 무제한
  - 카톡 제출용 **리딩 리포트 카드** 이미지, 기간별 일괄 내보내기
- Play Billing + Cloud Functions 영수증 검증
- 광고는 유료 전환 후에도 **도입하지 않는다**

---

## 7. 보안·개인정보·정책

### 7.1 아동 데이터
- 수집: 아이 이름(또는 별칭), 음성 녹음, 페이지 사진(축소본), 리딩 기록
- 목적: 부모의 학습 확인·칭찬. **제3자 제공·광고 활용 없음**
- 보관: 무료 30일 후 자동 삭제, 계정 해지 시 즉시 삭제
- 동의: 보호자가 초대코드로 기기를 연결하는 행위를 보호자 동의로 갈음, 개인정보처리방침에 명시

### 7.2 저작권
- 교재·신문 사진은 **그 가족만 접근 가능한 비공개 저장소**에만 보관, 공개 URL 없음, 30일 후 삭제 → 사적 이용 범위
- **외부 공유(카톡·문자·이메일)에는 사진을 포함하지 않는다** — 녹음 파일과 요약 텍스트만
- 스토어 스크린샷에 실제 출판물 사진을 쓰지 않는다

### 7.3 구글 플레이
- Data safety: 수집 항목(오디오·사진·이름), 암호화 전송, 삭제 요청 방법 신고
- Families 정책: 광고 없음, 아동 대상 앱 아님(보호자용 관리 도구)으로 신고
- 개인 개발자 계정: **12명 × 14일 비공개 테스트** 후 프로덕션 신청
- 개인정보처리방침 URL 필요

---

## 8. 기술 스택

| 영역 | v1.x | v2.x 추가 |
| --- | --- | --- |
| 언어/UI | Kotlin + Jetpack Compose (Material 3) | — |
| 로컬 DB | Room (복합 인덱스, 스키마 export) | 오프라인 큐 |
| 미디어 | MediaRecorder(.m4a AAC 64kbps 모노), Media3 ExoPlayer | 스트리밍 캐시 |
| OCR/TTS | ML Kit Text Recognition Korean + Android TTS | — |
| 이미지 | 시스템 포토 피커(권한 최소) | 1600px 축소 업로드 |
| 백그라운드 | WorkManager(리마인더) | 업로드 재시도·동기화 |
| 클라우드 | — | Firebase Auth / Firestore / Storage / FCM / Cloud Functions |
| 결제 | — | Google Play Billing |

---

## 9. 출시 체크리스트

- [ ] 실기기 테스트: 녹음·OCR·TTS·백업·알림
- [ ] `isMinifyEnabled=true` 릴리즈 빌드에서 R8 크래시 테스트
- [ ] 릴리스 서명 키스토어 생성·보관 (분실 시 업데이트 불가)
- [ ] Play 콘솔: 신원 확인·판매자 선언·전화번호 인증
- [ ] 스토어 등록정보(아이콘·스크린샷·설명), 개인정보처리방침 URL
- [ ] Data safety 신고, 콘텐츠 등급
- [ ] 12명 × 14일 비공개 테스트 → 프로덕션 신청
- [ ] Firebase 프로젝트 생성 + Blaze 전환 + 예산 알림
- [ ] Firebase 보안 규칙·Storage 수명주기 배포

---

# 부록

## 부록 A. v1.0 최초 설계 원문 (2026-12-06 오전)

- **포지셔닝**: 부모가 자녀의 영어 리딩 숙제를 기록·확인하는 학습 도구, 완전 무광고, 인프라 비용 0원
- **화면 4개**: ① 오늘의 리딩 ② 리딩 캘린더 ③ 상세 & 부모 확인 ④ 설정 & 관리
- **핵심 기능**: 유형 칩·제목·사진 1~3장, 녹음 스튜디오(KeepScreenOn·일시정지·미리듣기), 월간 도장, 첫 녹음 vs 최근 비교, 부모 확인 스티커 3종 + 메모, 카톡 공유, 부모 잠금 곱셈 퀴즈, 로컬 ZIP 백업
- **데이터**: Room `ReadingSession` + `ChildProfile`, 파일 동시 삭제 원칙
- **기술**: Kotlin + Compose M3, Room, MediaRecorder, Media3, ActivityResultContracts(카메라 권한 불필요), WorkManager
- **수익화(당시)**: 프로 일회성 5,900~7,900원(런칭 3,300원) — 다자녀·리포트 카드·ZIP 백업

## 부록 B. v2.1 무료 출시 확정본 요약

- v1.0은 **결제·프로 배너 없는 100% 무료·무광고**로 출시 (비공개 테스트 거부감·심사 리스크 차단)
- **원어민 먼저 듣기** 추가: 사진 찍으면 크롭 없이 본문 자동 추출 → TTS 전체 듣기·문장 재청취
- 자동 본문 필터링 3단계(한글 블록 제외 → 세로 텍스트·메타 제외 → 문장부호 포함 영어 문단만)
- **사진 저작권 안전 공유**: 외부 공유 시 사진 제외, 녹음 + 요약 텍스트만
- 이후 개선: 한글 겸용 인식기(`KoreanTextRecognizerOptions`)로 교체, `OcrPostProcessor` 기하학·산문 품질 필터, 노이즈 토큰 제거 (실기기 테스트에서 단어장 오인식 확인 후)

## 부록 C. UI 원칙 (v1.1 적용)

| 항목 | 값 |
| --- | --- |
| 배경 / 카드 | `#F6F7F9` / `#FFFFFF` (테두리 `#ECEFF4`) |
| 기본 파랑 / 연한 파랑 | `#2F6FED` / `#EAF1FE` |
| 텍스트 | `#171B22` / 보조 `#6B7280` |
| 완료 도장 | 글자 `#16964B`, 배경 `#E9F8EF` |
| 성장 비교 박스 | 배경 `#FFF9E6`, 테두리 `#FFD964` |
| 코랄(녹음 전용) | `#FF6B5B` |
| 모서리 | 카드 20dp, 칩 999dp, 버튼 16dp |

- 접근성: 터치 타깃 48dp 이상, 대비 4.5:1 이상
- 하단 탭: 아이 2개(오늘 리딩·내 달력) / 부모 3개(확인하기·캘린더·설정)

## 부록 D. 변경 이력 (커밋)

| 커밋 | 내용 |
| --- | --- |
| 초기 구현 | ReadingStamp v1.0 로컬 앱 전체 구현 (Kotlin 35파일, 6,943줄) |
| `c8ba6f5` | 코드 리뷰 버그 5건 수정 + 앱 이름 또박리딩 |
| `72446fe` | 재생 재시도 시 이전 오류 문구 초기화 |
| `ddc8446` | OCR 본문 추출 파이프라인 재설계(한글 겸용 인식기) |
| `eff6297` | 홈 사진 안내문 1회 노출 |
| `18a2d33` | 목업 스타일 전체 화면 리뉴얼 (v1.1.0) |
| `2ac63d5` | 첫 반복 리딩 전 성장 비교 티저 |
| `3bf0406` | 설계서 v3.0 (`docs/DESIGN.md`) |
| `e3e1d56` | 부모/아이 역할 분리 (v1.2.0, Room v2 마이그레이션) |

---

*이 문서는 `projects/reading-log/DESIGN_v3.md` 이며, 저장소 `seahpapa/reading-stamp` 의 `docs/DESIGN.md` 와 동일합니다.*
