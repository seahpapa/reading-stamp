import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/*
 * 릴리스 서명 키 설정 파일. 저장소가 공개라서 키 파일의 자리·비밀번호·별칭은 저장소 안 어디에도 적지 않는다.
 * 개발자 PC의 ~/.gradle/gradle.properties에 Gradle 속성 ttobakKeystoreProperties로 이 파일의 경로를 두고,
 * 파일에는 storeFile·storePassword·keyAlias·keyPassword를 적는다. storeFile이 상대 경로면 이 파일이 있는 폴더 기준이다.
 * 경로는 /로 쓴다(properties 파일에서 \는 이스케이프 문자다). 파일은 UTF-8로 읽는다.
 * 속성이 없거나 파일이 없으면 null이고, 릴리스를 서명하지 않고 만든다(CI·다른 PC에서도 빌드는 된다).
 */
val releaseKeystorePropertiesFile: File? = providers.gradleProperty("ttobakKeystoreProperties").orNull?.let { path ->
    file(path).takeIf { it.isFile }.also {
        if (it == null) logger.warn("ttobakKeystoreProperties가 가리키는 파일이 없어 릴리스를 서명하지 않는다.")
    }
}

/*
 * 릴리스 APK에 실을 CPU 종류(ABI). 번역·글자 인식의 네이티브 라이브러리는 ABI마다 따로 들어가고 압축 없이 담겨서, 실제 기기가 쓰지 않는
 * x86 둘을 싣는 것만으로 APK가 수십 MB 늘어난다. 그래서 릴리스는 실제 기기가 쓰는 arm64-v8a, armeabi-v7a만 싣는다(디버그는 모든
 * ABI를 그대로 두어 x86_64 에뮬레이터에서도 돈다). 에뮬레이터에서 릴리스(R8) 빌드를 확인할 때만 `-PallAbis=true`로 모든 ABI를 싣는다.
 * 사용자에게 주는 APK는 이 속성 없이 만든다.
 */
val keepAllAbis: Boolean = providers.gradleProperty("allAbis").orNull.toBoolean()

android {
    namespace = "com.syntaxerror.readingstamp"
    // 안드로이드 16 QPR2(API 36.1)로 컴파일한다. 36.1은 AGP 8.13 이상과 Gradle 8.13이 필요하다.
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.syntaxerror.readingstamp"
        minSdk = 26
        // 구글 플레이는 새 앱과 업데이트에 타깃 API 36 이상을 요구한다(2026-08-31부터).
        targetSdk = 36
        versionCode = 8
        versionName = "1.3.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        releaseKeystorePropertiesFile?.let { propertiesFile ->
            val keystore = Properties().apply { propertiesFile.reader(Charsets.UTF_8).use { load(it) } }
            fun value(key: String): String = keystore.getProperty(key)?.takeIf { it.isNotBlank() }
                ?: throw GradleException("서명 키 설정 파일(ttobakKeystoreProperties)에 $key 값이 없다.")
            create("release") {
                storeFile = propertiesFile.parentFile.resolve(value("storeFile"))
                storePassword = value("storePassword")
                keyAlias = value("keyAlias")
                keyPassword = value("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // R8로 코드를 줄이고 이름을 바꾸며, 쓰지 않는 리소스를 뺀다. 리플렉션으로 닿는 것을 무엇이 지키는지는 proguard-rules.pro에 적었다.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 서명 키 설정 파일이 없으면 null: 서명하지 않은 APK가 나온다.
            signingConfig = signingConfigs.findByName("release")
            // 릴리스에는 실제 기기가 쓰는 ABI만 싣는다(위 keepAllAbis 설명). abiFilters는 bundleRelease에도 적용된다(번들에도 두 ABI만 들어간다). splits {}는 쓰지 않고 번들 설정은 기본값이다.
            if (!keepAllAbis) {
                ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        // Keep only the languages the app actually ships.
        localeFilters += listOf("ko", "en")
        generateLocaleConfig = false
    }

    testOptions {
        unitTests {
            // Robolectric이 앱의 리소스·매니페스트를 읽을 수 있게 한다.
            isIncludeAndroidResources = true
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.exifinterface)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)

    // 한글+라틴 문자를 함께 읽는 번들 모델. 라틴 전용 모델은 한글을 `0l`, `94öCH` 처럼
    // 깨진 알파벳으로 바꿔 버려서, 단어장의 한글 뜻이 본문으로 새어 들어왔다.
    implementation(libs.google.mlkit.text.recognition.korean)

    // 단어·문장 번역(영어 → 한국어)은 기기 안에서 한다. 한국어 번역 데이터(약 40MB)는 ML Kit가 처음 한 번 구글 서버에서 받는다.
    implementation(libs.google.mlkit.translate)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    // 화면이 재생기·내비게이션 상태를 지켜보는지를 Robolectric에서 Compose로 시험한다.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}
