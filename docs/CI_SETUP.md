# CI 활성화 안내 (GitHub Actions)

현재 Pickle GitHub App에 **Workflows 권한**이 없어 `.github/workflows/android.yml` 푸시가
GitHub에서 거부됩니다(`refusing to allow a GitHub App to create or update workflow ... without workflows permission`).
아래 두 방법 중 하나로 워크플로를 추가하면, push마다 APK가 자동으로 빌드됩니다.

## 방법 A — GitHub 웹에서 파일 추가 (가장 빠름)

1. https://github.com/seahpapa/reading-stamp 접속
2. **Add file → Create new file**
3. 파일 이름: `.github/workflows/android.yml`
4. 아래 내용을 그대로 붙여넣고 **Commit changes**

```yaml
name: Android CI

on:
  push:
    branches: [ main, master ]
  pull_request:
    branches: [ main, master ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  build:
    name: Assemble debug APK & release bundle
    runs-on: ubuntu-latest

    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
          cache: gradle

      - name: Set up Android SDK
        uses: android-actions/setup-android@v3

      - name: Install Android SDK packages
        run: |
          sdkmanager --install "platform-tools" "platforms;android-36.1" "build-tools;35.0.0"

      - name: Make gradlew executable
        run: chmod +x ./gradlew

      - name: Build
        run: ./gradlew --no-daemon --stacktrace assembleDebug bundleRelease

      - name: Upload debug APK
        uses: actions/upload-artifact@v4
        with:
          name: ReadingStamp-debug-apk
          path: app/build/outputs/apk/debug/*.apk
          if-no-files-found: error
          retention-days: 30

      - name: Upload build reports on failure
        if: failure()
        uses: actions/upload-artifact@v4
        with:
          name: build-reports
          path: |
            app/build/reports/**
            build/reports/**
          if-no-files-found: ignore
```

## 방법 B — Pickle GitHub App 권한 추가

1. https://github.com/apps/pickle/installations/new 접속
2. `seahpapa` 계정 → **Configure**
3. Repository permissions에서 **Workflows: Read and write** 허용 후 저장
4. 알려주시면 `.github/workflows/android.yml`을 바로 푸시하고 CI 결과를 확인합니다.

## 빌드 결과물

- Actions 실행 → **Artifacts** → `ReadingStamp-debug-apk` → `app-debug.apk`
- 로컬 빌드: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`
