# Kế hoạch triển khai Panelglass-Mini (thay thế bản gốc)

## Mục tiêu
Rút gọn Panelglass thành ứng dụng chỉ có 2 tab **Read** và **Settings**, dịch PDF ngoại lai sang tiếng Việt bằng ML Kit (offline sau khi tải pack), thay thế hoàn toàn bản gốc trên cùng package ID `com.smnexstudio.panelglass`.

## Quyết định đã chốt (không đổi thêm)
- Mini **thay thế** bản gốc, không cài song song → giữ package ID `com.smnexstudio.panelglass`, tên app "Panelglass".
- Database: giữ tên DB cũ, tăng version, **destructive migration** (xóa bảng cũ: sites, studio, glossary, history, backup...; tạo bảng mới `pdf_documents`, `translation_cache`). Dữ liệu bản cũ bị mất.
- Giữ và thích ứng module `:feature:read` hiện có (5 file: `PdfDocumentStore`, `PdfPageRenderer`, `OfflinePageTranslator`, `ReadLibraryScreen`, `ReadViewerScreen`), không viết lại cấu trúc mới.
- Chỉ hỗ trợ **en → vi**, chỉ engine **Google Translate (ML Kit)**, không SFX, không export, không studio, không browser/library.
- Giao diện chỉ tiếng Anh, không hỏi tải dữ liệu khi mở app lần đầu, không quyền thông báo.

## Phạm vi trong & ngoài (theo Mini plan mục 1)
Trong: danh sách PDF, thêm nhiều PDF qua SAF, xóa PDF, xem từng trang LTR/RTL, zoom 2x + pan, dịch trang hiện tại en→vi, overlay hộp chữ, cache dịch, clean reading mode, Settings tối thiểu (pack, hướng đọc, cỡ chữ, theme, xóa cache, About).
Ngoài: studio, export, browser/library, ad blocker, Gemini/Custom AI/Qwen/Gemma, manga-ocr, LaMa, glossary, backup, tự cập nhật, PDF mật khẩu, mở PDF từ intent app khác.

## Danh sách công việc (theo thứ tự)

### Giai đoạn 0: Khung app Mini
1. `settings.gradle.kts`: chỉ giữ `:app`, `:core:model`, `:core:ui`, `:core:data`, `:core:engine`, `:core:ocr`, `:core:render`, `:core:pipeline`, `:feature:read`, `:feature:settings`. Xóa `:feature:studio`, `:feature:browser`, `:feature:library`.
2. `app/build.gradle.kts`: xóa dependency `:feature:studio` (nếu có), giữ `:feature:read` và `:feature:settings`.
3. `AndroidManifest.xml`: xóa `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`; xóa khai báo `StudioRunService`; xóa native library OpenCL; giữ `INTERNET`, `ACCESS_NETWORK_STATE`.
4. `MainActivity.kt`: điều hướng chỉ 2 tab `Read` (`Routes.READ`) và `Settings`; `startDestination = Routes.READ`; xóa route `studio/read/{chapterId}` và mọi thứ liên quan Studio/browser/library.

### Giai đoạn 1: Rút gọn core modules
5. `core:engine`: chỉ giữ Google Translate (ML Kit) + quản lý language pack en và vi; xóa Gemini, Custom AI, Qwen, Gemma, LiteRT-LM, HTTP engine.
6. `core:ocr`: giữ detector bubble/text, phân loại SFX, OCR tiếng Anh; xóa manga-ocr và logic ngôn ngữ không dùng.
7. `core:render`: giữ font tiếng Việt, đo chữ, vẽ overlay, chọn màu nền/chữ tương phản; xóa lettering editor, export renderer, LaMa inpainting, brush cleanup.
8. `core:pipeline`: rút gọn thành pipeline dịch một trang (render/nhận bitmap → detect → classify → OCR → translate → tạo overlay boxes → lưu cache).
9. `core:model`: giữ model ngôn ngữ, vùng chữ, kết quả dịch, trạng thái đọc; xóa model site, engine cloud, Studio, export, glossary.
10. `core:data`: Room + DataStore rút gọn; database mới cho Mini; xóa DAO site, history, Studio, glossary, backup, update, model download.
11. `core:ui`: giữ theme, component dùng chung, string tiếng Anh; xóa string/component của browser, library, studio, engine picker; chỉ giữ tiếng Anh.

### Giai đoạn 2: Database & DataStore Mini
12. Tăng `PanelglassDb` version, destructive migration v cũ → v mới: xóa toàn bộ bảng cũ, tạo `pdf_documents` và `translation_cache` theo Mini plan mục 3.1.
13. Tạo DAO/Repository cho `pdf_documents` và `translation_cache`.
14. DataStore: khóa `clean_reading_mode` (false), `reading_direction` (LTR), `overlay_text_scale` (1.0), `theme_mode` (SYSTEM).

### Giai đoạn 3: Thích ứng `:feature:read`
15. `ReadLibraryScreen`/`ReadLibraryViewModel`: danh sách PDF (bìa, tên, số trang, tiến độ, sắp xếp `last_read_at`), thêm 1+ nhiều PDF qua SAF, URI bền vững, chống trùng URI, từ chối PDF mật khẩu/không đọc được, xóa khỏi danh sách (xóa cache + tiến độ, không xóa file gốc), trạng thái UNAVAILABLE và chọn lại file.
16. `PdfViewerScreen`/`PdfViewerViewModel`: xem 1 trang, chuyển trang LTR/RTL (vuốt/chạm mép), zoom 2x + pan (double tap về 1x), chuyển trang reset zoom, thanh điều khiển + thanh kéo chọn trang, clean reading mode (chạm giữa hiện tạm), icon dịch góc dưới phải luôn hiện, lưu/khôi phục tiến độ, xoay màn hình giữ trạng thái.
17. `PdfPageRenderer`: giữ `Mutex` bảo vệ `PdfRenderer`, render bìa trang 0, cache bitmap trang (trang hiện tại + trước/sau).
18. `OfflinePageTranslator`: pipeline 1 trang en→vi ML Kit, loại SFX, OCR tiếng Anh, tạo overlay boxes (màu nền bubble, màu chữ đen/trắng theo tương phản, font tiếng Việt, tự co chữ), lưu cache `translation_cache`, trạng thái icon (chưa dịch/đang tải/đang dịch/đã dịch/ẩn overlay/lỗi/hủy), tải pack khi bấm dịch lần đầu, lỗi offline.

### Giai đoạn 4: Settings Mini
19. Màn hình Settings gọn (không hub nhiều trang): Translation (en→vi khóa cứng, trạng thái pack, tải/xóa pack), Reading (clean reading mode, hướng đọc), Overlay (tỉ lệ cỡ chữ), Appearance (System/Light/Dark), Storage (dung lượng cache dịch, nút xóa cache), About (tên, phiên bản, Privacy, Licences).

### Giai đoạn 5: Xóa phần thừa & dọn dẹp
20. Xóa thư mục `feature/studio`, `feature/browser`, `feature/library` (nếu còn).
21. Xóa dependency, asset, font, string, test, tài liệu không còn dùng.
22. Rà soát manifest: activity/service/receiver/provider/quyền/intent filter thừa.
23. Cập nhật README, Privacy, Licences, NOTICE, CHANGELOG cho bản Mini.

### Giai đoạn 6: Build & kiểm thử
24. `.\gradlew.bat assembleDebug --no-configuration-cache`, sửa lỗi compile.
25. `.\gradlew.bat testDebugUnitTest :core:model:test --continue --no-configuration-cache`, sửa lỗi test.
26. Kiểm thử thủ công theo ma trận Mini plan mục 10 (thêm PDF, trùng, mật khẩu, đóng/mở lại, dịch en→vi, tải pack, máy bay, SFX, cache, zoom/pan, RTL, xoay màn hình).

## Rủi ro & biện pháp
- **Destructive migration mất dữ liệu cũ**: đã được người dùng đồng ý. Cần comment rõ trong code migration.
- **ML Kit pack tiếng Anh có thể cần tải lần đầu**: kế hoạch xử lý trong `OfflinePageTranslator` (bấm dịch lần đầu mới tải, báo cần mạng nếu offline).
- **URI từ app đám mây có thể chậm/mất quyền**: xử lý trạng thái UNAVAILABLE + chọn lại file.
- **Hilt DI compile fail** sau khi xóa module: cần kiểm tra tất cả inject chưa tham chiếu class đã xóa.

## Tiêu chí nghiệm thu
- Cài đặt thành công, mở app vào tab Read, chỉ có 2 tab Read + Settings.
- Thêm nhiều PDF qua URI gốc, danh sách có bìa/tên/số trang/tiến độ, sắp xếp đúng.
- Xóa khỏi danh sách không xóa file gốc, xóa tiến độ và cache.
- Đọc PDF, chuyển trang LTR mặc định, zoom 2x, pan, reset zoom, clean reading mode, icon dịch góc dưới phải.
- Bấm icon dịch trang hiện tại en→vi, icon đổi màu khi tải/dịch, về màu cũ khi xong.
- Hộp dịch dễ đọc trên nền sáng/tối/màu, SFX giữ nguyên, cache hit khi quay lại trang.
- Sau lần tải pack đầu, dịch offline được (máy bay).
- Không còn Studio/Browser/Library/engine khác/manga-ocr/LaMa/export/tự cập nhật trong giao diện, code và dependency.

## File plan
`.kilo\plans\1797852397079-panelglass-congviec-chua-xu-ly.md`
