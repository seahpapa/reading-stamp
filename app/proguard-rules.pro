# ---------------------------------------------------------------------------
# ReadingStamp ProGuard / R8 rules
#
# 릴리스 빌드는 현재 minify를 끄고 있지만, 켜더라도 아래 규칙만으로 동작하도록
# 서드파티 라이브러리의 리플렉션 지점을 보강해 둔다.
# ---------------------------------------------------------------------------

# 기본 메타데이터 유지
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-dontwarn kotlinx.serialization.**

# ----------------------------- kotlinx.serialization ------------------------
# 백업 JSON(BackupManifest / BackupProfile / BackupSession)은
# @Serializable 컴파일러 플러그인이 만든 $$serializer를 통해 직렬화된다.
-keep,includedescriptorclasses class com.syntaxerror.readingstamp.util.BackupManifest$$serializer { *; }
-keep,includedescriptorclasses class com.syntaxerror.readingstamp.util.BackupProfile$$serializer { *; }
-keep,includedescriptorclasses class com.syntaxerror.readingstamp.util.BackupSession$$serializer { *; }
-keepclassmembers class com.syntaxerror.readingstamp.util.BackupManifest { *** Companion; }
-keepclassmembers class com.syntaxerror.readingstamp.util.BackupProfile { *** Companion; }
-keepclassmembers class com.syntaxerror.readingstamp.util.BackupSession { *** Companion; }
-keepclasseswithmembers class com.syntaxerror.readingstamp.util.BackupManifest {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.syntaxerror.readingstamp.util.BackupProfile {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.syntaxerror.readingstamp.util.BackupSession {
    kotlinx.serialization.KSerializer serializer(...);
}

# kotlinx.serialization 내부 JSON 직렬화기 (리플렉션 조회 경로 보호)
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ----------------------------- ML Kit Text Recognition ---------------------
# 온디바이스 OCR 모델은 내부적으로 클래스 이름 기반 등록/리플렉션을 사용한다.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.internal.mlkit_vision_text**

# ----------------------------- Room -----------------------------------------
# Room이 생성하는 DAO/DB 구현체와 엔티티 접근자는 이름이 유지되어야 한다.
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-dontwarn androidx.room.paging.**

# ----------------------------- Media3 / ExoPlayer ---------------------------
-dontwarn androidx.media3.**

# ----------------------------- WorkManager ----------------------------------
-keep class com.syntaxerror.readingstamp.util.ReadingReminderWorker { *; }
