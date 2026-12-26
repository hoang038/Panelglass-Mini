# Panelglass Modification Checklist

## Environment Setup
- [x] Clone `smnexstudio/Panelglass` (`main`) into `e:\Panelglass`
- [x] Install Eclipse Temurin JDK 21 at `C:\jdk-21`
- [x] Install Android SDK (`platform-tools`, `platforms;android-35`, `build-tools;35.0.0`) at `C:\Android\Sdk`
- [x] Configure `e:\Panelglass\local.properties`
- [x] Update `:core:model` `build.gradle.kts` to use `compilerOptions.jvmTarget = JVM_17` (avoid missing JDK 17 toolchain error)

## Implementation (per `PLAN.md`)
- [x] Remove `:feature:browser`, `:feature:library`, and `BlockListUpdater`
- [x] Update `settings.gradle.kts` and `app/build.gradle.kts` to include `:feature:read`
- [x] Update `MainActivity.kt` to 3 tabs (`Read`, `Studio`, `Settings`) + routes `read/viewer/{docId}` and `studio/read/{chapterId}?page={page}`
- [x] Clean `BlockListUpdater` from `SettingsViewModel.kt` and `SettingsRig.kt`
- [x] Add `ReadDocument`, `ReadScrollMode`, `ReadEraseMode` in `:core:model`
- [x] Add `ReadDao`, `ReadFiles`, `ReadRepository`, and `PanelglassDb` v5 → v6 migration (`MIGRATION_5_6`)
- [x] Add `readScrollMode`, `readEraseMode`, `readOfflineEngineId`, `studioExportMergePdf` in `SettingsRepository`
- [x] Add `BlurEraser` and integrate `ReadEraseMode.BLUR` in `RegionRenderer`
- [x] Add `eraseMode` to `PatchCache.key(...)` and `dropEdgeCut` to `TranslationPipeline` (`PIPELINE_VERSION = 16`)
- [x] Create `:feature:read` (`PdfDocumentStore`, `PdfPageRenderer`, `OfflinePageTranslator`, `ReadLibraryScreen`, `ReadViewerScreen`)
- [x] Add Studio Reading Mode (`StudioReaderViewModel`, `StudioReaderScreen`) and link from `ChapterScreen` & `ReviewScreen`
- [x] Add streaming PDF export (`PdfImageWriter`, `ExportFormat.PDF`, `mergePdf` option in `ExportScreen`, `StudioExporter`, `ExportNames`)
- [x] Add new UI strings in `core/ui/src/main/res/values/strings.xml`

## Verification & Build
- [x] Run `.\gradlew.bat assembleDebug --no-configuration-cache` and fix any compilation errors
- [x] Run `.\gradlew.bat testDebugUnitTest :core:model:test --continue --no-configuration-cache` and fix any test failures
- [x] Verify generated APK exists at `app\build\outputs\apk\debug\*.apk`
