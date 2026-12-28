# Kế hoạch triển khai: Tải PDF từ URL & Cloud Storage (Panelglass-Mini v0.9.2)

> **Phạm vi:** Thiết kế và triển khai hoàn chỉnh trong nhánh `feature/read-cleanup`, nâng phiên bản ứng dụng từ `0.9.1` lên `0.9.2`. Mọi bước dùng checkbox (`- [ ]`) để theo dõi khi thực thi.

**Mục tiêu:** Cho phép người dùng dán URL `.pdf` trực tiếp hoặc link chia sẻ công khai từ các dịch vụ lưu trữ đám mây (Google Drive, Dropbox, OneDrive/SharePoint, GitHub/GitLab) ngay trong tab **Read**, tải về bộ nhớ riêng tư của ứng dụng (`filesDir/read/docs/<uuid>/document.pdf`), xác thực tệp PDF hợp lệ, tạo ảnh bìa và mở đọc/dịch ngoại tuyến như tệp PDF nhập từ máy.

**Kiến trúc:**
- **`:core:data`** (`read/`): Tách biệt hoàn toàn tầng mạng và phân giải URL khỏi Android UI (`PdfUrlResolver.kt`, `PdfDownloader.kt`). Tái sử dụng `okhttp`, `HttpsOnly`, `WebUrl.https`, `ReadFiles`. Không thêm dependency mới, không thêm quyền mới trong `AndroidManifest.xml`.
- **`:feature:read`**: Tái cấu trúc `PdfDocumentStore.kt` để dùng chung hàm `finalizePdf(...)` (xác thực `PdfRenderer`, tạo `cover.jpg`, lưu vào `ReadRepository`) cho cả nhập từ thiết bị (`import(uri)`) lẫn tải từ URL (`importFromUrl(...)`). Mở rộng `ReadLibraryViewModel` và `ReadLibraryScreen` với menu `+ ADD PDF` (Chọn từ thiết bị / Tải từ URL) và `AddPdfFromUrlDialog` dùng `StickerDialog` đồng bộ cả 4 giao diện.
- **Database**: Giữ nguyên `PanelglassDb` version `7` (không thay đổi schema, không rủi ro migration/mất dữ liệu cũ, không lưu query token nhạy cảm từ presigned URL). Ghi nhận `sourceUrl` đã làm sạch là hạng mục mở rộng tùy chọn cho bản sau nếu cần chống tải trùng.

**Tech Stack:** Kotlin 2.2, OkHttp 4.12 (`HttpsOnly` + `InMemoryCookieJar` theo phiên tải), Jetpack Compose / Material 3, Hilt, Coroutines, `PdfRenderer`, JUnit 5 + JUnit Vintage + Robolectric + `MockWebServer`.

---

## Ràng buộc toàn cục

- **HTTPS bắt buộc:** Mọi URL đầu vào đi qua `WebUrl.https(input)`; mọi hop redirect và form xác nhận đều kiểm tra `isHttps` (và client production cài đặt `HttpsOnly()` ở cả application interceptor lẫn network interceptor). Không sửa `usesCleartextTraffic` hay `networkSecurityConfig`.
- **Chính sách Manifest & Quyền riêng tư:** Không thêm permission nào ngoài `INTERNET` và `ACCESS_NETWORK_STATE`; giữ nguyên `allowBackup="false"`, `file_paths.xml`, và `MainActivity` duy nhất được exported (`ManifestPolicyTest` phải pass). Không ghi URL đầy đủ (có thể chứa token) ra log.
- **Giới hạn tài nguyên & An toàn bộ nhớ:** Stream trực tiếp ra tệp (không nạp toàn bộ vào RAM); giới hạn tối đa `250 MB` (`MAX_PDF_BYTES`), kiểm tra sớm `Content-Length` và kiểm tra lại số byte thực đọc; dọn thư mục tạm và gọi `repo.files.settle(relDir)` khi lỗi hoặc hủy.
- **Xác thực nội dung:** Không tin `Content-Type: application/pdf` đơn lẻ (Google Drive/Dropbox/GitHub thường gửi `application/octet-stream`); kiểm tra chữ ký `%PDF-` trong 1024 byte đầu của tệp trước khi chuyển qua `PdfRenderer`.
- **Dữ liệu Wi-Fi:** `Settings.downloadWifiOnly` chỉ áp dụng cho mô hình/gói ngôn ngữ nền; tải PDF do người dùng chủ động nhấn sẽ hoạt động trên cả Wi-Fi lẫn dữ liệu di động, kèm thanh tiến độ và nút Hủy tức thì.
- **Phiên bản:** Nâng `app/build.gradle.kts` từ `0.9.1` lên `0.9.2` và cập nhật `CHANGELOG.md`.

## Các kịch bản lỗi trọng tâm cần kiểm thử (Review Focus)

1. **Google Drive tệp lớn hiện trang HTML cảnh báo quét virus** (`<form id="download-form" action="https://drive.usercontent.google.com/download">` + hidden inputs `id`/`confirm`/`uuid`/`at` và cookie phiên) → phải trích form, giữ cookie trong bộ nhớ của phiên tải, gọi xác nhận và tải được PDF thật.
2. **Tệp yêu cầu đăng nhập / chưa bật chia sẻ công khai** (redirect sang `accounts.google.com`, `login.microsoftonline.com`, `dropbox.com/login`, HTTP 401/403, hoặc HTML `"Request access"` / `"You need access"`) → báo lỗi `AccessDenied` rõ ràng kèm hướng dẫn bật chia sẻ công khai.
3. **Link thư mục thay vì tệp đơn** (Google Drive `/drive/folders/...`, Dropbox `/scl/fo/...`) → chặn ngay trước khi gửi HTTP với lỗi `FolderNotSupported`.
4. **URL hợp lệ nhưng trả HTML/ZIP/JSON/vượt 250 MB hoặc bị ngắt giữa chừng** → báo lỗi `NotPdf` hoặc `TooLarge`, không giữ lại tệp rác trong `filesDir/read/docs/`.
5. **Tên tệp tiếng Việt / ký tự đặc biệt / path traversal trong `Content-Disposition`** (`filename*=UTF-8''...`, `../../evil.pdf`) → giải mã UTF-8 chính xác, loại ký tự nguy hiểm và bỏ hậu tố `.pdf`, fallback về tên từ URL hoặc `"Document"`.

---

## Cấu trúc tệp thay đổi

| Thao tác | Tệp | Trách nhiệm |
|---|---|---|
| Tạo mới | `core/data/src/main/kotlin/com/smnexstudio/panelglass/core/data/read/PdfUrlResolver.kt` | Chuẩn hóa URL HTTPS, nhận diện nguồn (`DIRECT`, `GOOGLE_DRIVE`, `GOOGLE_DOCS`, `DROPBOX`, `ONEDRIVE`, `GITHUB`, `GITLAB`), chặn link thư mục, bóc tách form xác nhận Google Drive, phát hiện HTML auth/quota, trích & làm sạch tiêu đề từ `Content-Disposition` / URL. |
| Tạo mới | `core/data/src/main/kotlin/com/smnexstudio/panelglass/core/data/read/PdfDownloader.kt` | Tải stream qua OkHttp (`HttpsOnly`, manual redirect ≤ 10 hop, `InMemoryCookieJar` theo lượt tải), hỗ trợ hủy coroutine tức thì, xử lý form xác nhận Google Drive & `download=1` cho OneDrive/SharePoint, giới hạn 250 MB, kiểm tra chữ ký `%PDF-`. |
| Sửa | `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/PdfDocumentStore.kt` | Tách `finalizePdf(...)` dùng chung cho `import(uri)` và thêm `importFromUrl(rawUrl, customTitle, onProgress)`. |
| Sửa | `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/ReadLibraryScreen.kt` | Thêm `UrlImportUiState` & action trong `ReadLibraryViewModel`; chuyển `+ ADD PDF` thành menu 2 lựa chọn (Thiết bị / URL); thêm nút phụ tải từ URL ở empty state; tích hợp `AddPdfFromUrlDialog`. |
| Tạo mới | `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/AddPdfFromUrlDialog.kt` | Hộp thoại `StickerDialog` nhập URL (có nút Dán, chip nhận diện nguồn, trường tên tùy chọn, thanh tiến độ determinate/indeterminate, nút Hủy/Thử lại, thông báo lỗi chi tiết). |
| Sửa | `core/ui/src/main/res/values/strings.xml` | Thêm chuỗi tiếng Anh cho menu nhập, dialog URL, tiến độ, nhãn nguồn và tất cả mã lỗi tải. |
| Sửa | `core/ui/src/main/res/values-vi/strings.xml` | Thêm bản dịch tiếng Việt tương ứng (kèm các chuỗi `read_*` cơ bản để màn Read đồng bộ tiếng Việt). |
| Sửa | `app/build.gradle.kts`, `CHANGELOG.md` | Nâng version mặc định lên `0.9.2`, ghi nhận thay đổi trong `CHANGELOG.md`. |
| Tạo mới | `core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/read/PdfUrlResolverTest.kt` | Kiểm thử đơn vị toàn bộ quy tắc chuyển đổi URL, Drive confirm form, phát hiện HTML lỗi, tiêu đề. |
| Tạo mới | `core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/read/PdfDownloaderTest.kt` | Kiểm thử tích hợp với `MockWebServer`: stream PDF, redirect, cookie + form Drive, OneDrive retry, giới hạn dung lượng, hủy, HTTPS guard, tệp giả. |
| Tạo mới | `feature/read/src/test/kotlin/com/smnexstudio/panelglass/feature/read/ReadLibraryUrlImportTest.kt` | Kiểm thử `ReadLibraryViewModel`: mở/đóng dialog, nhận diện nguồn, chặn URL sai không gọi mạng, tiến độ, thành công mở tài liệu, lỗi giữ dialog mở, hủy tải. |

---

## Chi tiết từng Task

### Task 1: `PdfUrlResolver` (Chuẩn hóa & phân giải URL Cloud Storage)

**Files:**
- Create: `core/data/src/main/kotlin/com/smnexstudio/panelglass/core/data/read/PdfUrlResolver.kt`
- Test: `core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/read/PdfUrlResolverTest.kt`

**Interfaces:**
- Consumes: `com.smnexstudio.panelglass.core.model.WebUrl`, `okhttp3.HttpUrl`
- Produces:
  - `enum class PdfSource { DIRECT, GOOGLE_DRIVE, GOOGLE_DOCS, DROPBOX, ONEDRIVE, GITHUB, GITLAB }`
  - `sealed class PdfDownloadError : Exception()` với các kiểu: `InvalidUrl`, `FolderNotSupported`, `AccessDenied`, `NotFound`, `QuotaExceeded`, `TooLarge(val maxBytes: Long)`, `NotPdf`, `StorageFull`, `InsecureRedirect`, `HttpError(val code: Int)`, `Network`
  - `data class ResolvedPdfUrl(val url: String, val source: PdfSource, val originalUrl: String)`
  - `object PdfUrlResolver`:
    - `fun resolve(rawInput: String): Result<ResolvedPdfUrl>`
    - `fun detectSource(rawInput: String): PdfSource?`
    - `fun appendOneDriveDownload(url: HttpUrl): HttpUrl?`
    - `fun isLoginRedirectUrl(url: HttpUrl): Boolean`
    - `fun isGoogleDriveHost(host: String): Boolean`
    - `fun isOneDriveHost(host: String): Boolean`
    - `fun parseGoogleDriveConfirmUrl(html: String, baseUrl: HttpUrl): HttpUrl?`
    - `fun isQuotaExceededHtml(html: String): Boolean`
    - `fun isAccessDeniedHtml(html: String): Boolean`
    - `fun titleFromHeader(contentDisposition: String?): String?`
    - `fun titleFromUrl(url: HttpUrl): String?`
    - `fun sanitizeTitle(raw: String): String`

- [ ] **Step 1: Viết `PdfUrlResolverTest.kt`** kiểm thử đầy đủ: Google Drive file/open/uc/usercontent/resourcekey, Docs/Slides/Sheets export, Drive folder rejected, Dropbox `/s/` & `/scl/fi/` & `dl=1` & `/scl/fo/` rejected, OneDrive/SharePoint/1drv.ms, GitHub blob → raw, GitLab blob → raw, direct HTTPS & extensionless, `http://` upgraded, `file://`/`content://`/`javascript:` rejected, Google Drive `<form id="download-form">` + anchor fallback, quota/auth HTML detection, `Content-Disposition` UTF-8 & traversal sanitization, URL title fallback.
- [ ] **Step 2: Triển khai `PdfUrlResolver.kt`** với các biểu thức regex chặt chẽ, `HTML` unescape an toàn (không kéo thư viện HTML parser ngoài).
- [ ] **Step 3: Chạy unit test `:core:data:testDebugUnitTest`** cho `PdfUrlResolverTest`.

---

### Task 2: `PdfDownloader` (Tải stream an toàn với OkHttp & HTTPSOnly)

**Files:**
- Create: `core/data/src/main/kotlin/com/smnexstudio/panelglass/core/data/read/PdfDownloader.kt`
- Test: `core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/read/PdfDownloaderTest.kt`

**Interfaces:**
- Consumes: `PdfUrlResolver`, `PdfSource`, `PdfDownloadError`, `ResolvedPdfUrl`, `HttpsOnly`, `OkHttpClient`
- Produces:
  - `data class PdfDownloadProgress(val bytesRead: Long, val totalBytes: Long, val phase: Phase)` với `enum class Phase { CONNECTING, DOWNLOADING, VALIDATING }`
  - `data class DownloadedPdf(val file: File, val suggestedTitle: String, val source: PdfSource, val bytes: Long)`
  - `@Singleton class PdfDownloader`:
    - `@Inject constructor(sharedOkHttp: OkHttpClient)` (`enforceHttps = true`, `maxBytes = DEFAULT_MAX_BYTES` = 250 MB)
    - `internal constructor(okHttp: OkHttpClient, enforceHttps: Boolean, maxBytes: Long)` (cho unit test `MockWebServer`)
    - `suspend fun download(rawUrl: String, destFile: File, onProgress: (PdfDownloadProgress) -> Unit = {}): DownloadedPdf`

- [ ] **Step 1: Viết `PdfDownloaderTest.kt`** với `MockWebServer` kiểm thử: tải trực tiếp + tiến độ, `application/octet-stream`, redirect nhiều hop & giới hạn >10 hop, form xác nhận Google Drive kèm cookie, quota exceeded, redirect sang trang login, OneDrive HTML → retry `download=1`, HTTP 401/403/404/500, nội dung HTML/ZIP giả PDF, body rỗng, `Content-Length` > maxBytes, stream chunked vượt maxBytes, chặn cleartext redirect khi `enforceHttps = true`, hủy coroutine dọn tệp tạm, trích tên UTF-8 từ `Content-Disposition`.
- [ ] **Step 2: Triển khai `PdfDownloader.kt`** với `InMemoryCookieJar` theo lượt tải, `suspendCancellableCoroutine` (hoặc `invokeOnCancellation { call.cancel() }`), đọc HTML giới hạn tối đa `256 KB`, kiểm tra `%PDF-` trong `1024` byte đầu, dọn `destFile` khi lỗi/hủy, không ghi URL ra log.
- [ ] **Step 3: Chạy unit test `PdfDownloaderTest`**.

---

### Task 3: Tích hợp `PdfDocumentStore` & `ReadLibraryViewModel`

**Files:**
- Modify: `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/PdfDocumentStore.kt`
- Modify: `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/ReadLibraryScreen.kt` (phần `ReadLibraryViewModel`)
- Test: `feature/read/src/test/kotlin/com/smnexstudio/panelglass/feature/read/ReadLibraryUrlImportTest.kt`

**Interfaces:**
- Consumes: `PdfDownloader`, `PdfUrlResolver`, `PdfDownloadProgress`, `PdfDownloadError`, `PdfSource`, `ReadRepository`
- Produces:
  - `PdfDocumentStore.importFromUrl(rawUrl: String, customTitle: String? = null, onProgress: (PdfDownloadProgress) -> Unit = {}): PdfDocument`
  - `data class UrlImportState(...)` trên `ReadLibraryViewModel` (cờ `open`, `url`, `title`, `detectedSource`, `downloading`, `progress`, `error: Exception?`)
  - Hàm `openUrlDialog()`, `dismissUrlDialog()`, `updateUrlInput(String)`, `updateUrlTitle(String)`, `submitUrlDownload(onOpenDocument: (Long) -> Unit)`, `cancelUrlDownload()`

- [ ] **Step 1: Tách `finalizePdf(...)` dùng chung trong `PdfDocumentStore`** và thêm `importFromUrl(...)`. (Dùng `PdfUrlResolver.sanitizeTitle` cho cả tên tùy chọn lẫn fallback.)
- [ ] **Step 2: Mở rộng `ReadLibraryViewModel`** quản lý `UrlImportState` và `urlJob: Job?` (giữ dialog mở khi lỗi, đóng và mở viewer khi thành công, hủy sạch khi bấm Hủy). Để dễ kiểm thử JVM, dùng `interface PdfImporter` hoặc constructor phụ `internal` cho `ReadLibraryViewModel`.
- [ ] **Step 3: Viết & chạy `ReadLibraryUrlImportTest.kt`**.

---

### Task 4: Giao diện người dùng & Chuỗi đa ngôn ngữ (EN + VI)

**Files:**
- Create: `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/AddPdfFromUrlDialog.kt`
- Modify: `feature/read/src/main/kotlin/com/smnexstudio/panelglass/feature/read/ReadLibraryScreen.kt`
- Modify: `core/ui/src/main/res/values/strings.xml`
- Modify: `core/ui/src/main/res/values-vi/strings.xml`

- [ ] **Step 1: Thêm chuỗi tiếng Anh & tiếng Việt** cho menu `+ ADD PDF`, hộp thoại tải URL, nhãn nguồn (`Google Drive`, `Google Docs`, `Dropbox`, `OneDrive`, `GitHub`, `GitLab`, `HTTPS`), trạng thái tiến độ và từng mã lỗi tải.
- [ ] **Step 2: Xây dựng `AddPdfFromUrlDialog.kt`** dùng `StickerDialog` (`core:ui`) với: ô nhập URL + nút Dán từ clipboard, badge nhận diện nguồn trực tiếp, ô nhập tên tài liệu (tùy chọn), thanh tiến độ (determinate khi biết tổng dung lượng / indeterminate khi chưa rõ), nút Hủy / Thử lại / Tải xuống.
- [ ] **Step 3: Cập nhật `ReadLibraryScreen.kt`**: nút `+ ADD PDF` mở `DropdownMenu` gồm 2 mục (Chọn từ thiết bị / Tải từ URL); màn hình trống có thêm `TextAction` tải từ URL; chặn bấm đúp khi đang nhập hoặc tải.

---

### Task 5: Nâng phiên bản `0.9.2`, cập nhật `CHANGELOG.md` & kiểm tra toàn diện

**Files:**
- Modify: `app/build.gradle.kts` (`"0.9.1"` → `"0.9.2"`)
- Modify: `CHANGELOG.md`

- [ ] **Step 1: Bump version** trong `app/build.gradle.kts` lên `"0.9.2"` và ghi mục `## [0.9.2] - 2026-12-26` trong `CHANGELOG.md`.
- [ ] **Step 2: Chạy test & kiểm tra chính sách Manifest**:
  - `.\gradlew.bat :core:model:test :core:data:testDebugUnitTest :feature:read:testDebugUnitTest :app:testDebugUnitTest --no-configuration-cache`
- [ ] **Step 3: Build APK Debug**:
  - `.\gradlew.bat assembleDebug --no-configuration-cache`
  - Xác nhận tồn tại `app\build\outputs\apk\debug\panelglass-0.9.2-debug.apk`.
- [ ] **Step 4: Rà soát `git status` & `git diff`** đảm bảo không có tệp rác, không có log lộ URL, không vi phạm chính sách bảo mật.
