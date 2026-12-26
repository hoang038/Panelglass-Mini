# Kế hoạch chi tiết chỉnh sửa Panelglass (`PLAN.md`)

> **Tài liệu tham chiếu mã nguồn:** `https://github.com/smnexstudio/Panelglass/` (nhánh `main`)  
> **Thư mục làm việc hiện tại:** `e:\Panelglass` *(hiện đang trống, cần clone repo vào trước khi triển khai)*

---

## 1. Mục tiêu tổng thể

Chuyển đổi Panelglass từ ứng dụng dịch truyện trên trình duyệt web + Studio thành ứng dụng tập trung vào **3 tab chính** (`Read`, `Studio`, `Settings`), loại bỏ hoàn toàn phần duyệt web (`Sites`, `History`, `WebView Reader`):

1. **Tinh gọn thanh điều hướng còn 3 tab:** `Read` · `Studio` · `Settings` (gỡ bỏ 2 tab `Sites` và `History` cùng module trình duyệt web `:feature:browser` và `:feature:library`).
2. **Tab `Read` mới (`:feature:read`):**
   - Cho phép thêm (`Import`) và quản lý danh sách file `.pdf`.
   - Xem các trang `.pdf` mượt mà, hỗ trợ zoom và cấu hình hướng lật/cuộn trang **ngang (trái ↔ phải) hoặc dọc**.
   - Có nút cấu hình **ngôn ngữ nguồn / đích** (mặc định lấy từ `Settings`, có thể đổi nhanh cho tài liệu hoặc phiên đọc hiện tại).
   - Có **1 nút dịch offline** cho trang đang hiển thị: nhận dạng vùng văn bản, dịch offline bằng model/gói trên thiết bị, **xóa hoặc làm mờ** phần chữ gốc, sau đó vẽ văn bản đã dịch đè lên đúng vị trí.
3. **Chế độ đọc trong `Studio` (`:feature:studio`):**
   - Bổ sung màn hình đọc thuần túy trên các ảnh thành phẩm cuối cùng (`Final` = `clean.png` + lettering từ `StudioRenderer`), fallback về ảnh gốc nếu trang chưa dịch.
4. **Export sang `.pdf` trong `Studio` (`:feature:studio:export`):**
   - Bổ sung định dạng `.pdf` vào `ExportScreen` và `StudioExporter`, cho phép xuất **từng chapter ra `.pdf`** hoặc **gom toàn bộ ảnh các chapter đã chọn thành 1 file `.pdf` duy nhất**.

---

## 2. Bản đồ thay đổi kiến trúc & Module

### Trước chỉnh sửa (hiện tại)
- Tabs (`MainActivity.kt`): `Sites` (`Routes.SITES`) · `History` (`Routes.HISTORY`) · `Studio` (`Routes.STUDIO`) · `Settings` (`Routes.SETTINGS`)
- Modules: `:app`, `:core:model`, `:core:ui`, `:core:data`, `:core:engine`, `:core:ocr`, `:core:render`, `:core:pipeline`, `:feature:browser`, `:feature:library`, `:feature:settings`, `:feature:studio`

### Sau chỉnh sửa (mục tiêu)
- Tabs (`MainActivity.kt`): `Read` (`Routes.READ`, màn hình mở đầu) · `Studio` (`Routes.STUDIO`) · `Settings` (`Routes.SETTINGS`)
- Modules:
  - **Giữ nguyên & mở rộng nhẹ:** `:core:model`, `:core:ui`, `:core:data`, `:core:engine`, `:core:ocr`, `:core:render`, `:core:pipeline`
  - **Giữ & nâng cấp:** `:feature:studio`, `:feature:settings`
  - **Thêm mới:** `:feature:read`
  - **Gỡ bỏ:** `:feature:browser`, `:feature:library`

> **Lưu ý quan trọng về `:core:pipeline`:** Dù gỡ bỏ `:feature:browser`, **TUYỆT ĐỐI KHÔNG xóa `:core:pipeline`**, vì `:feature:studio` (`PipelineStages`) đang dùng `TranslationPipeline.detectStudioPage`, `translateRegions`, `readStudioRegion`, và tab `Read` mới sẽ tái sử dụng trực tiếp `TranslationPipeline` + `PatchCache` + `RegionRenderer`.

---

## 3. Kế hoạch chi tiết theo từng giai đoạn (Phases)

### Phase 0: Chuẩn bị mã nguồn & Kiểm tra baseline

1. Clone repository vào workspace:
   ```powershell
   git clone https://github.com/smnexstudio/Panelglass.git e:\Panelglass
   ```
   *(Lưu ý: nếu `PLAN.md` đã nằm trong `e:\Panelglass`, clone vào thư mục tạm rồi chuyển `.git` và source vào, hoặc lưu `PLAN.md` ra ngoài rồi đưa lại vào repo).*
2. Chạy bộ test nền tảng hiện tại để xác nhận môi trường build (JDK 17, Android SDK 35) hoạt động trước khi sửa:
   ```powershell
   .\gradlew testDebugUnitTest :core:model:test
   ```

---

### Phase 1: Gỡ bỏ `Sites`, `History`, Web Reader & Cập nhật điều hướng 3 tab

**Mục tiêu:** Loại bỏ `:feature:browser` và `:feature:library` sạch sẽ, không làm gãy Hilt DI graph, Room DB migration hay `Settings`.

#### 1.1. Cấu hình Gradle & Module
- **Sửa** `settings.gradle.kts`:
  - Xóa `include(":feature:browser")` và `include(":feature:library")`.
  - Thêm `include(":feature:read")`.
- **Sửa** `app/build.gradle.kts`:
  - Xóa `implementation(project(":feature:browser"))` và `implementation(project(":feature:library"))`.
  - Thêm `implementation(project(":feature:read"))`.
- **Xóa thư mục module:** `feature/browser/` và `feature/library/`.

#### 1.2. Cập nhật `MainActivity.kt` & `PanelglassApp.kt`
- **Sửa** `app/src/main/kotlin/com/smnexstudio/panelglass/MainActivity.kt`:
  - Xóa inject `ReaderWarmup` và các lời gọi `readerWarmup.schedule(this)` / `readerWarmup.release(this)` (tránh khởi tạo Chromium WebView ngầm khi mở app).
  - Xóa `Routes.SITES`, `Routes.HISTORY`, `Routes.READER`, `startUrl`, `startEngine`, `LaunchExtras`, các composable `LibraryScreen`, `HistoryScreen`, `ReaderScreen`.
  - Thêm `Routes.READ` (`"read"`), `Routes.READ_VIEWER` (`"read/viewer/{docId}"`), `Routes.STUDIO_READER` (`"studio/read/{chapterId}?page={page}"`).
  - Cập nhật `tabs` còn **3 tab**:
    ```kotlin
    val tabs = listOf(
        NavTab(Routes.READ, stringResource(UiR.string.nav_read), Icons.AutoMirrored.Filled.MenuBook),
        NavTab(Routes.STUDIO, stringResource(UiR.string.nav_studio), Icons.Filled.AutoStories),
        NavTab("settings", stringResource(UiR.string.nav_settings), Icons.Filled.Settings),
    )
    ```
  - Đặt `startDestination = Routes.READ` (hoặc cho phép người dùng chọn tab mở đầu, mặc định `Routes.READ`).
  - Cập nhật điều kiện `showBar`: ẩn `PillNavBar`/`NavRail` khi đang ở màn hình toàn màn hình:
    `!route.startsWith("read/viewer") && !route.startsWith("studio/import") && !route.startsWith("studio/review") && !route.startsWith("studio/export") && !route.startsWith("studio/read")`
  - Cập nhật `selectedTab`: giữ highlight tab `Routes.READ` cho các route con `"read/..."` và tab `Routes.STUDIO` cho `"studio/..."`.
  - Hỗ trợ `Intent.ACTION_VIEW` với MIME `application/pdf` (nếu mở file PDF từ app ngoài -> nhập/mở vào tab `Read`).
- **Kiểm tra** `app/src/main/AndroidManifest.xml`: giữ `INTERNET` và `ACCESS_NETWORK_STATE` (cần cho tải model/ML Kit/GitHub updates/cloud engines trong Studio), kiểm tra `ManifestPolicyTest`.

#### 1.3. Gỡ bỏ phụ thuộc chéo từ `:feature:browser` trong `:core:data` & `:feature:settings`
> **Điểm nghẽn DI bắt buộc xử lý:** Hiện tại `core/data/block/BlockListUpdater.kt` được bind bởi `BlockListModule` nằm trong `:feature:browser`. Nếu xóa `:feature:browser` mà quên gỡ `BlockListUpdater` khỏi `SettingsViewModel`, Hilt sẽ báo lỗi compile.

- **Xóa / Dọn dẹp:**
  - Xóa `core/data/src/main/kotlin/com/smnexstudio/panelglass/core/data/block/BlockListUpdater.kt`.
  - Sửa `feature/settings/.../SettingsViewModel.kt`: xóa inject `HistoryRepository` (nếu bỏ bảng `history`), `BlockListUpdater`, xóa `blockListUpdate`, `updateBlockLists()`, `clearHistory()`, `pageTarget`, `setPageTarget()`, `setAdBlock()`.
  - Sửa `feature/settings/.../SettingsHub.kt` & `SettingsPages.kt`:
    - Xóa `SettingsPage.READER` khỏi `SettingsHub`, `SettingsPages`, `SettingsSearch`.
    - Di chuyển mục chọn **Font chữ (Lettering font)** (trước đây nằm trong `ReaderPage`) sang `Studio` / `Read` settings nếu cần dùng cho dịch overlay của tab `Read`.
    - Đổi nội dung `set_wait_reader` trong `StudioPage` (`SettingsPages.kt`) từ *"the reader is using the on-device model"* thành *"tab Read đang dùng model trên thiết bị"*.
  - Sửa `core/data/backup/AppBackup.kt`: giữ `ignoreUnknownKeys = true` khi đọc file JSON backup cũ có trường `sites` (không crash khi restore backup từ phiên bản cũ), bỏ phần xuất danh sách `sites` mới nếu không còn dùng `SiteDao` (hoặc giữ nguyên bảng `sites`/`history` ở DB và bỏ UI để tương thích hoàn toàn — khuyến nghị giữ bảng cũ hoặc migration sạch ở Phase 2).
- **Cập nhật unit test bị ảnh hưởng:**
  - `feature/settings/src/test/.../SettingsScreenTest.kt` (xóa test `clearingHistoryEmptiesIt`, cập nhật test mở mục Settings mới).
  - `feature/settings/src/test/.../SettingsSearchTest.kt`, `SettingsRig.kt`, `SettingsViewModelTest.kt`.

---

### Phase 2: Xây dựng Tab `Read` (`:feature:read`) — Đọc PDF & Dịch Offline tại chỗ

**Mục tiêu:** Cho phép người dùng import file `.pdf`, đọc với cấu hình vuốt ngang/dọc, cấu hình ngôn ngữ nhanh (hoặc lấy mặc định từ Settings), và nhấn 1 nút để dịch offline trang đang hiển thị.

#### 2.1. Mô hình dữ liệu & Lưu trữ (`:core:model`, `:core:data`)
1. **Enum & Settings mới trong `core/model/Settings.kt` & `core/data/prefs/SettingsRepository.kt`:**
   - `enum class ReadScrollMode { VERTICAL_CONTINUOUS, HORIZONTAL_LTR, HORIZONTAL_RTL }`
   - `enum class ReadEraseMode { ERASE, BLUR }` *(xóa nền thông minh hoặc làm mờ vùng chữ gốc)*
   - Bổ sung vào `Settings`:
     - `val readScrollMode: ReadScrollMode = ReadScrollMode.VERTICAL_CONTINUOUS`
     - `val readEraseMode: ReadEraseMode = ReadEraseMode.ERASE`
     - `val readOfflineEngineId: EngineId = EngineId.GOOGLE` *(chỉ nhận `GOOGLE`, `QWEN15_LOCAL`, `GEMMA4_LOCAL`; dùng khi engine chính của Studio đang đặt là cloud như Gemini/Custom AI)*
   - Bổ sung keys tương ứng vào `SettingsRepository`.
2. **Entity & DAO mới cho tài liệu PDF (`core/model/ReadDocument.kt`, `core/data/db/ReadDao.kt`):**
   - `@Entity(tableName = "read_document")` `data class ReadDocument(...)`:
     - `@PrimaryKey(autoGenerate = true) val id: Long = 0`
     - `val title: String`
     - `val fileRelPath: String` *(lưu tương đối dưới `filesDir/read/<uuid>/document.pdf` để không mất quyền SAF sau khi reboot)*
     - `val coverRelPath: String?` *(thumbnail trang đầu `cover.jpg`)*
     - `val pageCount: Int`
     - `val lastPage: Int = 0`
     - `val scrollMode: ReadScrollMode? = null` *(null = dùng mặc định Settings)*
     - `val srcLang: Lang? = null` *(null = dùng `Settings.defaultSourceLang`)*
     - `val tgtLang: Lang? = null` *(null = dùng `Settings.defaultTargetLang`)*
     - `val createdAt: Long`
     - `val lastOpenedAt: Long`
   - Tạo `ReadFiles(root = File(ctx.filesDir, "read"))` trong `DataModule` (tương tự `StudioFiles`, có kiểm tra canonical path chống path traversal, `sweepOrphans`, đo dung lượng cho `Settings › Storage`).
   - Cập nhật `PanelglassDb` từ `version = 5` lên `version = 6` với `MIGRATION_5_6` tạo bảng `read_document`.
   - Bổ sung test `Migration5To6Test.kt` và cập nhật `CURRENT = 6` trong `UnmigratedVersionsTest.kt`.

#### 2.2. Module `:feature:read` — Kiến trúc thành phần
Tạo module `:feature:read` (`feature/read/build.gradle.kts` phụ thuộc `:core:model`, `:core:ui`, `:core:data`, `:core:engine`, `:core:ocr`, `:core:render`, `:core:pipeline`).

1. **Quản lý & Render PDF (`PdfDocumentStore.kt` & `PdfPageRenderer.kt`):**
   - Import PDF từ `ActivityResultContracts.OpenDocument(arrayOf("application/pdf"))`:
     - Kiểm tra dung lượng trống (`StorageSpace`), copy stream vào `filesDir/read/<uuid>/document.pdf`.
     - Mở kiểm tra bằng `android.graphics.pdf.PdfRenderer` trên `Dispatchers.IO`: từ chối PDF hỏng hoặc có mật khẩu (`SecurityException` -> báo lỗi thân thiện giống `StudioImporter`).
     - Render trang 0 làm `cover.jpg` thu nhỏ, lưu `ReadDocument` vào Room.
   - `PdfPageRenderer` (quản lý lifecycle + cache):
     - **Bắt buộc thread-safe:** `PdfRenderer` của Android chỉ cho phép mở **1 `PdfRenderer.Page` tại một thời điểm** trên cùng một file; bọc toàn bộ thao tác `openPage` -> `render` -> `close` bằng `kotlinx.coroutines.sync.Mutex`.
     - Render nền trắng (`Color.WHITE`) trước khi gọi `page.render(..., RENDER_MODE_FOR_DISPLAY)`.
     - Tính kích thước theo `PdfSizing` (tối đa ~2000 px chiều rộng hoặc vừa với mật độ màn hình để nét mà không tràn RAM).
     - Lưu bitmap đã render vào `LruCache<PageKey, Bitmap>` giới hạn theo byte (~64–96 MB); giải phóng khi đổi file hoặc `onCleared()`.

2. **Màn hình danh sách PDF (`ReadLibraryScreen.kt`, `ReadLibraryViewModel.kt`):**
   - Giao diện đồng bộ 4 theme hiện có (`Tokens`, `PanelCard`, `SearchField`, `PrimaryPill`, hỗ trợ `WidthClass.wide`).
   - Nút **"+ Add PDF"** (`FloatingActionButton` / `PrimaryPill` trên header) mở picker chọn 1 hoặc nhiều file `.pdf` (`OpenMultipleDocuments` với `"application/pdf"`).
   - Hiển thị danh sách/lưới PDF: ảnh bìa trang 1, tên file, tiến độ đọc (`Trang 5 / 42`), thanh progress, menu 3 chấm (`Đổi tên`, `Xóa`).
   - Chạm vào tài liệu mở `ReadViewerScreen(docId)`.

3. **Màn hình đọc PDF (`ReadViewerScreen.kt`, `ReadViewerViewModel.kt`):**
   - **Chế độ hiển thị & vuốt trang cấu hình được (`ReadScrollMode`):**
     - `VERTICAL_CONTINUOUS`: `LazyColumn` cuộn dọc liên tục các trang nối tiếp nhau (hỗ trợ pinch-to-zoom toàn khung hoặc per-page).
     - `HORIZONTAL_LTR`: `HorizontalPager` vuốt ngang từ trái sang phải (mỗi trang hỗ trợ zoom/pan độc lập bằng `CanvasTransform` hoặc `Transformable` thông minh không xung đột với `HorizontalPager` khi zoom = 1x).
     - `HORIZONTAL_RTL`: `HorizontalPager(reverseLayout = true)` hoặc `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl)` cho manga Nhật/Trung đọc từ phải sang trái.
   - **Thanh điều khiển (ẩn/hiện khi chạm giữa màn hình):**
     - Top bar: Nút Back, Tên tài liệu, Số trang (`Trang i / N`), nút **Ngôn ngữ (`JA → VI`)**, nút **Cài đặt đọc** (chọn Nhánh vuốt Ngang LTR / Ngang RTL / Dọc, chế độ Xóa vs Làm mờ chữ cũ).
     - Bottom bar: Thanh trượt nhảy nhanh đến trang bất kỳ + **Nút nổi / Pill chính: `"Dịch trang này (Offline)"`** (khi trang hiện tại đã có kết quả dịch, đổi trạng thái thành **Hiện bản gốc / Hiện bản dịch** + menu phụ `Dịch lại`, `Xóa bản dịch trang này`).

4. **Pipeline Dịch Offline trang đang hiển thị (`OfflinePageTranslator.kt` + cập nhật `:core:pipeline`, `:core:render`):**
   - **Bước 1 — Đảm bảo chạy 100% Offline:**
     - Kiểm tra `settings.engineId`:
       - Nếu `settings.engineId` là offline (`GOOGLE`, `QWEN15_LOCAL`, `GEMMA4_LOCAL`) -> dùng engine đó.
       - Nếu đang đặt cloud (`GEMINI`, `CUSTOM`) -> tự động chuyển sang `settings.readOfflineEngineId` (mặc định `EngineId.GOOGLE` — ML Kit on-device) cho riêng thao tác dịch offline trong tab `Read` và hiển thị rõ tên engine đang dùng trên HUD.
     - Kiểm tra sẵn sàng offline:
       - Nếu thiếu gói ML Kit (`EngineFailure.PackMissing`) -> hiện banner/dialog 1 chạm **"Tải gói ngôn ngữ (~30 MB)"** qua `LanguagePackStore.downloadNow(tags)` rồi tự chạy tiếp.
       - Nếu thiếu model LLM (`EngineFailure.ModelMissing`) -> hiện nút chuyển sang ML Kit hoặc mở `Settings › Models`.
     - Khi dùng `isLocalLlm` (`QWEN15_LOCAL` / `GEMMA4_LOCAL`), bật `localModelUse.reader.value = true` trong khối `try/finally` để `StudioRunGate` tạm nhường tài nguyên GPU/RAM nếu Studio đang chạy ngầm.
   - **Bước 2 — Chuẩn bị ảnh & Nhận dạng vùng (`TranslationPipeline`):**
     - Mở rộng `TranslationPipeline.translate(...)` thêm tham số `dropEdgeCut: Boolean = true` (và đưa `eraseMode` vào `TranslateConfig`).
     - Tab `Read` gọi với `dropEdgeCut = false` (vì trang PDF là toàn bộ trang, không phải viewport bị cắt bởi cạnh trình duyệt) để không bỏ sót chữ ở sát mép trang PDF.
     - Chạy nhận dạng (`ComicTextDetector`, `PP-OCRv6`, `manga-ocr` / ML Kit OCR) ở độ phân giải chuẩn (~1600–2000 px) -> gom cụm vùng text (`TextRegion`).
   - **Bước 3 — Dịch sang ngôn ngữ đích:**
     - Dùng ngôn ngữ hiệu lực của tài liệu (`doc.srcLang ?: settings.defaultSourceLang` -> `doc.tgtLang ?: settings.defaultTargetLang`) để dịch qua `BatchingTranslator`.
   - **Bước 4 — Xóa hoặc làm mờ phần chữ gốc + Gán chữ dịch lên trên (`:core:render`):**
     - Mở rộng `TranslateConfig` với `val eraseMode: ReadEraseMode = ReadEraseMode.ERASE`.
     - Trong `RegionRenderer.render(...)`:
       - Khi `eraseMode == ReadEraseMode.ERASE`: giữ nguyên cơ chế xóa sạch thông minh hiện tại của `TextEraser` (`CONTAINER_FILL` trong khung thoại, `HALO_FILL` / `RayInpainter` trên chữ tự do, hoặc `drawMask` nền đồng nhất nếu nền quá rối).
       - Khi `eraseMode == ReadEraseMode.BLUR`: thêm helper `BlurEraser` (áp dụng làm mờ Gauss/StackBlur bán kính tỷ lệ với `region.fontSizePx` trên vùng `bbox`/`mask` đã mở rộng nhẹ `MASK_PAD`, kèm lớp phủ bán trong suốt 35–50% cùng tông `bgColor` để chữ dịch mới luôn tương phản rõ ràng trên ảnh scan/PDF màu hoặc tài liệu phức tạp).
     - Vẽ văn bản mới bằng `TextFit` + `StudioFonts` (tự động căn kích thước, màu chữ tương phản `panelInk`, thêm viền outline nếu cần) -> xuất thành danh sách `Patch` (`xPct`, `yPct`, `wPct`, `hPct`, bitmap/webp).
   - **Bước 5 — Hiển thị & Cache kết quả:**
     - Các `Patch` được vẽ chồng chính xác theo tỷ lệ phần trăm lên trên trang PDF (tự động co giãn theo zoom của người đọc).
     - Kết quả tự động lưu vào `PatchCache` (cần tăng `TranslationPipeline.PIPELINE_VERSION` và thêm `eraseMode` vào cache key của `PatchCache.key(...)` để đổi giữa Xóa/Làm mờ không bị dính cache cũ).

---

### Phase 3: Studio Reading Mode — Chế độ đọc trên ảnh cuối cùng (`Final`)

**Mục tiêu:** Cho phép đọc liền mạch các trang thành phẩm (`Final`) đã dịch và căn chữ trong `Studio` mà không bị vướng khung viền bubble, số thứ tự hay thanh công cụ chỉnh sửa của `ReviewScreen`.

#### 3.1. Xử lý dữ liệu & Render ảnh `Final` (`StudioReaderViewModel.kt`)
- Nằm trong `feature/studio/src/main/kotlin/com/smnexstudio/panelglass/feature/studio/read/StudioReaderViewModel.kt`.
- Nhận `chapterId` và `page` ban đầu qua `SavedStateHandle`.
- Quan sát `chapter`, `manga`, `pages` từ `StudioRepository`, và `chapters` của cùng `mangaId` (để hỗ trợ nút **Chapter trước / Chapter sau**).
- **Cơ chế tạo ảnh `Final` tiết kiệm RAM:**
  - Studio lưu `original.*` và `clean.png` trên đĩa, chưa lưu sẵn ảnh `Final` phẳng.
  - Với mỗi trang `p`:
    - Nếu `StudioStage.CLEANED in p.stages` và `clean.png` tồn tại -> decode bằng `BitmapPageLoader` (hoặc ở tỷ lệ phù hợp màn hình) -> lấy danh sách `repo.bubbleList(p.id)` -> gọi `StudioRenderer.render(cleanBmp, bubbles, tgt, scale)` -> giải phóng `cleanBmp` trung gian.
    - Nếu chưa có `clean.png` nhưng có `StudioStage.DETECTED` -> gọi `translator.cleanPage(p.id)` nền hoặc nếu chưa dịch (`TRANSLATED !in p.stages`) -> load ảnh gốc `original.*` để người đọc không bị trống trang (hiển thị tag nhỏ *"Chưa dịch"* trên overlay nếu cần).
  - Giữ cache LRU (`LruCache<Long, Bitmap>` theo byte, tối đa ~64–96 MB), **prefetch trang kế tiếp (`page + 1`, `page - 1`)** trên `Dispatchers.IO`/`Default`, và tự recycle bitmap khi ra khỏi LRU hoặc `onCleared()`.

#### 3.2. Giao diện đọc (`StudioReaderScreen.kt`)
- **Chế độ đọc:** Hỗ trợ chuyển đổi **Cuộn dọc (Webtoon)** (`LazyColumn`) và **Lật trang ngang** (`HorizontalPager` tự động lấy hướng RTL nếu `manga.srcLang.rtlReading == true`, có thể đảo thủ công).
- **Thao tác người dùng:**
  - Zoom 2 ngón / double-tap thu phóng trên trang.
  - Chạm 1 lần để ẩn/hiện HUD (tên Manga, tên Chapter, trang `x / N`, thanh slider chuyển trang, nút đổi Cuộn dọc / Vuốt ngang, nút **"Chuyển chap trước / sau"**).
  - Nút **"Sửa trang này" (`Edit`)** trên top bar: nhảy thẳng tới `ReviewScreen(chapterId, currentPage)` để chỉnh sửa ngay khi phát hiện lỗi dịch/vỡ chữ, và khi Back quay lại, ảnh `Final` tự động render lại theo dữ liệu vừa sửa!

#### 3.3. Điểm vào trong luồng Studio
- **`ChapterScreen.kt`:** Thêm nút **"Đọc" (`Icons.AutoMirrored.Outlined.MenuBook`)** trên `StudioTopBar` (khi `pages.isNotEmpty()`) và nút thứ cấp trên `TranslationCard` khi có ít nhất 1 trang đã dịch.
- **`MangaScreen.kt`:** Thêm hành động **"Đọc"** (trên dòng `ChapterRow` menu hoặc nút nhanh ở chapter đầu tiên đã dịch).
- **`ReviewScreen.kt`:** Thêm mục **"Chế độ đọc" (`Reading mode`)** trong `DropdownMenu` của `TopBar` để chuyển nhanh sang `StudioReaderScreen` tại trang hiện tại.
- **`MainActivity.kt`:** Đăng ký route `Routes.STUDIO_READER` (`studio/read/{chapterId}?page={page}`).

---

### Phase 4: Studio Export — Gom các ảnh đã chuyển sang định dạng `.pdf`

**Mục tiêu:** Cho phép xuất chapter đã dịch (hoặc bản `Clean` không chữ) thành file `.pdf`, hỗ trợ cả **xuất từng chapter riêng lẻ** lẫn **gộp nhiều chapter đã chọn vào 1 file `.pdf` duy nhất**.

#### 4.1. Mở rộng Model & Đặt tên (`StudioExporter.kt`, `ExportNames.kt`)
- **Sửa** `ExportFormat` (`StudioExporter.kt`):
  ```kotlin
  enum class ExportFormat(val extension: String, val mime: String) {
      IMAGES("", ""),
      CBZ("cbz", "application/vnd.comicbook+zip"),
      ZIP("zip", "application/zip"),
      PDF("pdf", "application/pdf"),
  }
  ```
- **Thêm** tùy chọn gộp PDF:
  - Lưu tùy chọn trong `SettingsRepository` (`studioExportMergePdf: Boolean`, mặc định `false` hoặc cho chọn trực tiếp ở bước 3).
  - Thêm `mergePdf: Boolean = false` vào `ExportRun`, `ExportViewModel`, `StudioExporter.plan(...)`, `StudioExporter.start(...)`.
- **Sửa** `ExportNames.kt`:
  - Tái sử dụng `archiveFile(c, pos, ExportFormat.PDF, clean)` cho từng chapter -> `Ch 001 - Title.pdf` (hoặc `Ch 001 - Title (Clean).pdf`).
  - Thêm `mergedPdfFile(m: Manga, clean: Boolean = false): String` -> `<Sanitized Manga Title>.pdf` (hoặc `<Sanitized Manga Title> (Clean).pdf`).

#### 4.2. Bộ ghi PDF streaming chống tràn RAM (`PdfImageWriter.kt`)
> **Quyết định kỹ thuật quan trọng:** Không dùng `android.graphics.pdf.PdfDocument` giữ toàn bộ trang trong native Skia memory cho tới khi kết thúc vì một bộ truyện gộp 100–200 trang sẽ dễ gây `OutOfMemoryError` và phình dung lượng file.

- Tạo `feature/studio/.../export/PdfImageWriter.kt` (thuần Kotlin/JVM, không cần thêm thư viện ngoài):
  - Ghi trực tiếp cấu trúc **PDF 1.4** tuần tự vào `OutputStream` (`CountingOutputStream`):
    1. Ghi header `%PDF-1.4`.
    2. Với **từng trang một** (trong vòng lặp):
       - Dùng `PageComposer` render `Final` (hoặc `Clean`) ra `ByteArrayOutputStream`:
         - Nếu `PageQuality.JPEG`: ghi trực tiếp stream JPEG làm PDF Image XObject với `/Filter /DCTDecode`, `/ColorSpace /DeviceRGB` (không cần giải nén/nén lại -> cực nhanh, file nhỏ).
         - Nếu `PageQuality.PNG`: ghi ảnh RGB thô nén `Deflater` (`/Filter /FlateDecode`) vào Image XObject (hoặc cấu hình PDF page dimensions khớp đúng `width × height` theo tỷ lệ 72 pt/inch, ví dụ chuẩn hóa chiều rộng 595 pt hoặc giữ kích thước điểm tỷ lệ 1:1 theo pixel tối đa 14400 pt giới hạn của PDF spec).
       - Ghi Page object + Content stream (`q <w> 0 0 <h> 0 0 cm /Im<idx> Do Q`) xuống `OutputStream` ngay lập tức và **xóa `ByteArray` khỏi RAM** trước khi sang trang kế tiếp.
    3. Kết thúc: ghi `Pages` tree object, `Catalog` object (kèm `/ViewerPreferences` `/Direction /R2L` nếu `manga.srcLang.rtlReading == true` để app đọc PDF mở đúng chiều!), bảng `xref` với offset byte chính xác, `trailer`, `%%EOF`.
- **Lợi ích:**
  - Bộ nhớ RAM giữ ở mức **ổn định ~15–25 MB** dù gộp 5 trang hay 300 trang.
  - Ước lượng dung lượng (`ExportPlan.bytes`) khớp sát thực tế với `StorageSpace.enough(...)`.
  - Unit test dễ dàng trên JVM (và có thể mở kiểm tra hợp lệ bằng `PdfRenderer` trong Robolectric/AndroidTest).

#### 4.3. Cập nhật `StudioExporter.kt` & `ExportScreen.kt`
- **`StudioExporter.kt`:**
  - Cập nhật `fileName(...)`, `existingIds(...)`, `plan(...)` để nhận biết file `.pdf` đơn hoặc file `.pdf` gộp (`mergedPdfFile`).
  - Trong `export(...)`:
    - Khi `format == ExportFormat.PDF && mergePdf`: mở **1 lần** `target.write(mangaDir, ExportNames.mergedPdfFile(manga, clean), format.mime)`, lặp qua tất cả chapter đã chọn và mọi trang của chúng để ghi nối tiếp vào cùng một `PdfImageWriter`, cập nhật tiến độ `written / total`, rồi tạo `ExportedFile` tổng hợp.
    - Khi `format == ExportFormat.PDF && !mergePdf`: mỗi chapter ghi 1 file `Ch XXX.pdf` (tương tự nhánh `CBZ`/`ZIP`).
    - Giữ ghi `writeSeriesFiles` (`ComicInfo.xml`, `cover.jpg`) như hiện tại.
- **`ExportScreen.kt` & `ExportViewModel.kt`:**
  - Trong `FormatDialog` (Step 3): thêm `FormatOption(ExportFormat.PDF, Icons.Outlined.PictureAsPdf, stringResource(UiR.string.studio_export_pdf_note), format, vm::setFormat)`.
  - Khi `format == ExportFormat.PDF` và số chapter đã chọn `> 1`: hiện switch/checkbox **"Gộp các chapter thành 1 file PDF"** (`mergePdf`) ngay trong `FormatDialog`.
  - Trong `ConfirmStep` (Step 4): `SummaryRow` hiển thị thêm trạng thái *(Gộp 1 file PDF)* hoặc *(Tách theo chapter)*, cây thư mục `tree(p)` hiển thị đúng tên file `.pdf` sắp tạo, cảnh báo ghi đè nếu file `.pdf` đã tồn tại.
  - Trong `Progress` & `Finished`: xử lý trường hợp `mergePdf` (`run.files` chỉ có 1 phần tử tổng hợp) không làm gãy hiển thị danh sách `run.chapterIds` khi đang chạy.

---

### Phase 5: Cập nhật Settings, Chuỗi ngôn ngữ (Strings) & Kiểm thử

#### 5.1. Cập nhật `Settings` (`:feature:settings`)
- **Sửa** `SettingsHub.kt` & `SettingsPages.kt`:
  - Gộp/cập nhật nhóm **Reading & Studio**:
    - Thay trang `Reader` (`SettingsPage.READER`) bằng trang **`Read (PDF)`** (`SettingsPage.READ_PDF`) gồm:
      - Chế độ vuốt mặc định (`Dọc liên tục` / `Ngang trái→phải` / `Ngang phải→trái`).
      - Chế độ xử lý chữ gốc mặc định khi dịch trang PDF (`Xóa nền` / `Làm mờ`).
      - Engine offline mặc định cho tab `Read` (`Google Translate (ML Kit)` / `Qwen 2.5 1.5B` / `Gemma 4 E2B`).
      - Font chữ mặc định (`readerFontId` -> đổi nhãn thành Font chữ overlay cho trang dịch).
      - Nút xóa bộ nhớ đệm bản dịch trang (`PatchCache`).
    - Giữ nguyên trang `Studio` (`studioOnlyWhileCharging`, `studioExportFolder`, `My fonts`).
    - Cập nhật `StoragePage` (`StorageSummary`): đo thêm dung lượng thư mục `filesDir/read` (hiển thị mục **PDF Library (`Read`)** bên cạnh Models, Studio, Cache) và hỗ trợ xóa cache.
  - Cập nhật `settingsIndex` trong `SettingsHub.kt` để thanh tìm kiếm trong Settings tìm đúng các mục mới.

#### 5.2. Chuỗi giao diện (`core/ui/src/main/res/values/strings.xml`)
- Thêm chuỗi mới:
  - `nav_read` ("Read"), `read_subtitle`, `read_add_pdf`, `read_empty`, `read_translate_offline`, `read_show_original`, `read_show_translated`, `read_retranslate`, `read_scroll_vertical`, `read_scroll_horizontal_ltr`, `read_scroll_horizontal_rtl`, `read_erase_mode_erase`, `read_erase_mode_blur`, `read_use_default_langs`, `read_error_encrypted_pdf`, `read_error_invalid_pdf`.
  - `studio_read`, `studio_reading_mode`, `studio_prev_chapter`, `studio_next_chapter`, `studio_edit_page`.
  - `studio_export_format_pdf` ("PDF"), `studio_export_pdf_note`, `studio_export_merge_pdf` ("Merge selected chapters into one PDF").
- Đánh dấu/dọn chuỗi `nav_sites`, `nav_history`, `reader_adblock_*`, `library_*` không còn dùng; cập nhật các file `values-vi/strings.xml` (và 15 ngôn ngữ còn lại hoặc fallback tiếng Anh trước).

#### 5.3. Kế hoạch kiểm thử & Xác minh (Verification Plan)
| Tầng kiểm thử | Tên test mới / cập nhật | Phạm vi xác minh |
|---|---|---|
| **Core Model & Data** | `Migration5To6Test`, `UnmigratedVersionsTest`, `SettingsRepositoryTest`, `PatchCacheTest` | Migration DB v5→v6 giữ nguyên Studio/Glossary; lưu `ReadDocument`, `ReadScrollMode`, `ReadEraseMode`, `studioExportMergePdf`; cache key phân biệt `eraseMode`. |
| **Core Pipeline & Render** | `TranslationPipelineTest`, `BlurEraserTest` | `dropEdgeCut = false` giữ text sát mép trang PDF; `ReadEraseMode.BLUR` làm mờ vùng gốc không crash với kích thước nhỏ/lẻ. |
| **Feature Read** | `PdfPageRendererTest`, `ReadLibraryViewModelTest`, `ReadViewerViewModelTest` | Import PDF, từ chối PDF có mật khẩu, thread-safety `Mutex` của `PdfRenderer`, cấu hình vuốt ngang/dọc, fallback ngôn ngữ mặc định từ Settings, nút dịch offline chỉ chọn engine offline. |
| **Feature Studio (Read & Export)** | `StudioReaderViewModelTest`, `PdfImageWriterTest`, `StudioExporterTest`, `ExportNamesTest`, `ExportScreenTest`, `ExportViewModelTest` | Render `Final` theo LRU budget; tạo PDF hợp lệ 1 chap và gộp nhiều chap; kiểm tra `StorageSpace.enough`, cảnh báo ghi đè `.pdf`, UI `FormatDialog` + `ConfirmStep`. |
| **App & Settings** | `SettingsScreenTest`, `SettingsSearchTest`, `ManifestPolicyTest` | Chỉ còn 3 tab `Read`/`Studio`/`Settings`; `SettingsHub` không còn `Sites`/`BlockList`; Hilt DI graph compile thành công. |

**Lệnh chạy kiểm thử sau mỗi phase và khi hoàn tất:**
```powershell
.\gradlew testDebugUnitTest :core:model:test
.\gradlew assembleDebug
```
*(Khuyến nghị test thủ công trên thiết bị thật Android 12+: nhập file PDF dài >30 trang, bật chế độ dịch offline với ML Kit/Qwen ở cả 2 chế độ Xóa & Làm mờ, đổi hướng vuốt ngang/dọc, vào Studio đọc chương đã dịch, và Export PDF gộp nhiều chapter kiểm tra bằng trình xem PDF ngoài).*

---

## 4. Rủi ro kỹ thuật & Biện pháp phòng tránh

| Rủi ro | Mức độ | Biện pháp xử lý trong thiết kế |
|---|---|---|
| **Hilt DI compile fail** khi xóa `:feature:browser` vì `BlockListUpdater` được bind ở đó nhưng inject vào `SettingsViewModel` | Cao | Xóa `BlockListUpdater` khỏi `:core:data` và `SettingsViewModel` ngay trong Phase 1. |
| **`PdfRenderer` crash đa luồng** (`IllegalStateException: Current page not closed`) | Cao | Đóng gói `PdfRenderer` trong `PdfPageRenderer` với `Mutex` duy nhất bảo vệ chu kỳ `openPage` → `render` → `close`. |
| **OOM khi Export PDF gộp nhiều chapter** hoặc đọc `Final` liên tục | Cao | Dùng `PdfImageWriter` ghi streaming từng trang rồi `recycle()` bitmap ngay; đọc Studio dùng LRU cache giới hạn ~64–96 MB + downsample phù hợp màn hình. |
| **Mất chữ ở mép trang PDF** khi dịch offline trong tab `Read` | Trung bình | Thêm `dropEdgeCut: Boolean = true` vào `TranslationPipeline`, truyền `false` cho toàn trang PDF. |
| **Vỡ giao diện/chồng chéo gesture** khi zoom trang trong `HorizontalPager` | Trung bình | Chỉ chuyển gesture pan cho `HorizontalPager` khi đã chạm biên ảnh hoặc `zoom <= 1.02f` (giống logic `PageCanvas`). |
| **Sai cache giữa chế độ Xóa và Làm mờ** | Thấp | Tăng `TranslationPipeline.PIPELINE_VERSION` và đưa `eraseMode` vào cache key của `PatchCache`. |
