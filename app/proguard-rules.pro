# ---------------------------------------------------------------------------
# 또박리딩 R8 규칙 (release 빌드: 코드 줄이기·이름 바꾸기)
#
# 앱이 따로 더할 keep 규칙은 지금 없다. R8은 없는 클래스 경고 없이 빌드되고, 리플렉션·JNI로 닿는 곳은 아래처럼
# AGP 기본 규칙(proguard-android-optimize.txt), 매니페스트로 만든 aapt 규칙, 라이브러리가 함께 싣고 오는 규칙이 이미
# 지킨다. 같은 규칙을 여기 겹쳐 적지 않는다. 무엇이 왜 남았는지는 이 파일에 -whyareyoukeeping을 잠깐 넣어 보거나
# app/build/outputs/mapping/release/seeds.txt에서 본다. 라이브러리나 리플렉션을 더하면 assembleRelease의 경고와
# seeds.txt를 다시 보고, 모자란 것만 좁게 더한다.
#
# - kotlinx.serialization (take.json의 Take·TakeDraft·TakePurpose·TakeStatus, 백업 manifest의 Backup* v2·v1과
#   BackupHeader, 찾아본 단어 LookedUpWord): 컴파일러 플러그인이 직렬화기를 직접 부르는 코드를 만든다. JSON 칸 이름은
#   직렬화기 속 글자라서 R8이 클래스·필드 이름을 바꿔도 그대로다. 리플렉션으로 직렬화기를 찾는 길에 쓰는 Companion,
#   serializer(), $$serializer의 descriptor는 kotlinx-serialization의 META-INF/com.android.tools/r8 규칙이 모든
#   @Serializable 클래스에서 지킨다.
# - Room: Room.databaseBuilder는 AppDatabase_Impl을 이름으로 찾아 기본 생성자로 만든다. room-runtime의
#   `-keep class * extends androidx.room.RoomDatabase`가 AppDatabase·AppDatabase_Impl의 이름과 그 생성자를 지킨다.
#   엔티티·DAO는 Room이 만든 코드가 리플렉션 없이 다루고 표·칸 이름은 SQL 글자라서, 클래스 이름이 바뀌어도 된다.
# - WorkManager: ReadingReminderWorker는 매일 도는 일로 등록되어 클래스 이름이 WorkManager DB에 남고, 판을 올린 뒤에도
#   그 이름으로 찾는다. work-runtime 규칙이 ListenableWorker 하위 클래스의 이름과 public 생성자를 지킨다.
# - ML Kit 글자 인식: 네이티브 코드가 부르는 메서드(@UsedByNative), 매니페스트에 적힌 등록기(ComponentRegistrar),
#   이름으로 만드는 Dynamite 클래스(@DynamiteApi)는 ML Kit·Firebase components·play-services-basement 규칙이 지킨다.
# - Activity·Service·Application·FileProvider는 aapt 규칙이, enum의 values()·valueOf()는 AGP 기본 규칙이 지킨다.
# ---------------------------------------------------------------------------
