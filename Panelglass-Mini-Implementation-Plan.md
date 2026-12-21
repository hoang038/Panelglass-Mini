# Panelglass-Mini: Kế hoạch chi tiết tối giản và triển khai

Nguồn gốc: https://github.com/smnexstudio/Panelglass/

Tài liệu này là kế hoạch triển khai dựa trên cấu trúc module và tài liệu hiện có của Panelglass. Tên file và class cụ thể cần được đối chiếu lại ngay sau khi clone repo, trước khi sửa code.

## 0. Quyết định đã chốt

| Hạng mục | Quyết định |
| --- | --- |
| Tab chính | Chỉ Read và Settings |
| Xóa tính năng | Sites, Browser, Library, lịch sử web, ad blocker, dịch trang web |
| Studio | Xóa tab Studio, editor, export, dịch nền toàn chương |
| Tái sử dụng | Chuyển import PDF, viewer, zoom, pipeline dịch từng trang sang module Read mới |
| Mức tối giản | Xóa hẳn code, module, dependency, bảng dữ liệu, string và test không còn dùng |
| Tên app | Panelglass-Mini |
| Package ID | Riêng, đề xuất `com.smnexstudio.panelglass.mini`, cài song song với Panelglass gốc |
| PDF | Scan tiếng Anh, không hỗ trợ mật khẩu |
| Thêm PDF | Giữ URI gốc bằng Storage Access Framework, xin quyền đọc bền vững |
| Xóa PDF | Xóa khỏi danh sách, xóa tiến độ và cache dịch liên quan, không xóa file gốc |
| Danh sách | Bìa, tên, số trang, tiến độ đọc, sắp xếp theo lần đọc gần nhất |
| Dịch | Bấm icon mới dịch trang hiện tại, en sang vi khóa cứng, chỉ Google Translate (ML Kit) |
| Hiển thị dịch | Phủ hộp chữ dịch lên trên, nền tự động theo vùng bubble, chữ đen hoặc trắng theo tương phản |
| SFX | Giữ nguyên, không phủ hộp dịch, không dùng LaMa |
| LaMa | Bỏ hoàn toàn |
| Sửa hoặc export bản dịch | Không |
| Chiều đọc | Mặc định LTR, Settings có thể chọn RTL |
| Chuyển trang | Vuốt hoặc chạm mép khi chưa zoom, vuốt để pan khi đã zoom |
| Zoom | Tối đa 2x, chuyển trang tự reset |
| Clean reading mode | Công tắc trong Settings, chạm giữa trang hiện tạm thời thanh điều khiển, icon dịch luôn hiện ở góc dưới phải |
| Giao diện | Mặc định và chỉ giữ tiếng Anh |
| Tải dữ liệu | Không hỏi khi mở app lần đầu, không xin quyền thông báo; chỉ tải pack khi bấm dịch lần đầu hoặc bấm tải trong Settings |
| Cache | Theo từng trang và cặp ngôn ngữ, thực tế khóa en sang vi |
| Icon dịch | Đang tải hoặc đang dịch thì đổi màu và có vòng tiến trình; xong trở về màu cũ |
| Hành vi icon sau dịch | Bấm để ẩn hoặc hiện bản dịch từ cache, nhấn giữ để dịch lại, bấm khi đang chạy để hủy |
| File mất quyền | Giữ mục trong danh sách, báo không tìm thấy, cho chọn lại file |
| Trùng file | Cùng URI thì không tạo mục trùng |
| Thêm nhiều file | Có |
| Mở PDF từ app khác | Không làm trong bản đầu |
| Cỡ chữ dịch | Tự co vừa hộp, Settings có tỉ lệ cỡ chữ |
| Theme | System, Light, Dark |

## 1. Phạm vi

### 1.1. Trong phạm vi

- Danh sách PDF đã thêm.
- Thêm một hoặc nhiều PDF từ bộ chọn file của hệ thống.
- Xóa PDF khỏi danh sách.
- Xem PDF từng trang, chuyển trang LTR hoặc RTL, zoom tối đa 2x, pan khi zoom.
- Dịch trang hiện tại bằng OCR và ML Kit en sang vi.
- Phủ hộp chữ tiếng Việt lên vùng thoại hoặc caption.
- Cache kết quả dịch từng trang.
- Clean reading mode.
- Settings tối thiểu phục vụ Read.
- Tải hoặc xóa language pack ML Kit trong Settings.

### 1.2. Ngoài phạm vi

- Đọc truyện trên web, quản lý site, lịch sử web, ad blocker.
- Studio, sửa bubble, sửa text dịch, lettering, export ảnh, CBZ, ZIP hoặc PDF đã dịch.
- Dịch nền toàn chương, dịch toàn bộ PDF, hàng đợi dịch nhiều trang do người dùng chọn.
- Gemini, Custom AI, Qwen, Gemma và mọi API key.
- Manga-ocr, LaMa, glossary, pronouns, translation notes.
- Backup và restore.
- Tự cập nhật từ repo Panelglass gốc.
- PDF có mật khẩu.
- Mở PDF bằng intent từ ứng dụng khác trong bản đầu.
- Đồng bộ đám mây, tài khoản, chia sẻ dữ liệu.

## 2. Kiến trúc đích

### 2.1. Module giữ lại và rút gọn

| Module | Hướng xử lý |
| --- | --- |
| `app` | Giữ, đổi tên app, package ID, điều hướng chỉ còn Read và Settings, bỏ startup download prompt, bỏ update, bỏ notification permission |
| `core:model` | Giữ phần model dùng cho ngôn ngữ, vùng chữ, kết quả dịch, trạng thái đọc; xóa model site, engine cloud, Studio, export, glossary |
| `core:data` | Giữ Room và DataStore ở dạng rút gọn; database mới cho Panelglass-Mini; xóa DAO site, history, Studio, glossary, backup, update, model download |
| `core:engine` | Chỉ giữ Google Translate (ML Kit), quản lý language pack en và vi; xóa Gemini, Custom AI, Qwen, Gemma, LiteRT-LM, HTTP engine |
| `core:ocr` | Giữ detector bubble và text, phân loại SFX, OCR tiếng Anh; xóa manga-ocr và logic ngôn ngữ không dùng |
| `core:render` | Giữ font tiếng Việt, đo chữ, vẽ hộp overlay, chọn màu nền và màu chữ; xóa lettering editor, export renderer, LaMa inpainting, brush cleanup |
| `core:pipeline` | Rút gọn thành pipeline dịch một trang: render hoặc nhận bitmap trang, detect, classify, OCR, translate, tạo overlay boxes, lưu cache |
| `core:ui` | Giữ theme, component dùng chung, string tiếng Anh; xóa string và component của browser, library, studio, engine picker |
| `feature:settings` | Viết lại hoặc rút gọn mạnh thành Settings cho Read |
| `feature:read` | Module mới, chứa danh sách PDF và viewer |

### 2.2. Module xóa hẳn

- `feature:browser`
- `feature:library`
- `feature:studio`

Trước khi xóa `feature:studio`, phải tách hoặc sao chép có kiểm soát các phần dùng lại sang `feature:read` hoặc core:

- Đọc metadata PDF.
- Render trang PDF thành bitmap.
- Tạo ảnh bìa.
- Canvas transform cho zoom và pan.
- Gesture chạm, vuốt, pinch, double tap.
- Bitmap cache và tile cache nếu vẫn cần ở mức zoom 2x.
- Gọi pipeline dịch cho một trang.

Không giữ dependency từ `feature:read` tới `feature:studio`.

### 2.3. Cấu trúc đề xuất cho `feature:read`

```text
feature/read/
  src/main/kotlin/.../feature/read/
    ReadRoute.kt
    ReadListScreen.kt
    ReadListViewModel.kt
    PdfViewerScreen.kt
    PdfViewerViewModel.kt
    PdfImportController.kt
    PdfDocumentRepository.kt
    PdfPageRenderer.kt
    PdfCoverStore.kt
    ViewerGestureState.kt
    TranslateIconState.kt
    OverlayBoxLayer.kt
  src/test/kotlin/.../feature/read/
    ReadListViewModelTest.kt
    PdfViewerViewModelTest.kt
    ViewerGestureStateTest.kt
    TranslateIconStateTest.kt
```

Tên package thực tế phải theo quy ước hiện có trong repo.

## 3. Dữ liệu

### 3.1. Database

Vì package ID riêng và cài song song, dùng database mới, không migration dữ liệu từ Panelglass gốc.

Tên đề xuất: `panelglass_mini.db`, version 1.

#### Bảng `pdf_documents`

| Cột | Kiểu | Ý nghĩa |
| --- | --- | --- |
| `id` | String, primary key | UUID nội bộ |
| `uri` | String, unique | URI gốc từ Storage Access Framework |
| `display_name` | String | Tên file hiển thị |
| `size_bytes` | Long | Kích thước khi thêm hoặc kiểm tra gần nhất |
| `last_modified` | Long | Thời gian sửa của file nếu provider cung cấp |
| `page_count` | Int | Tổng số trang |
| `cover_path` | String nullable | Ảnh bìa cache trong bộ nhớ riêng của app |
| `last_page_index` | Int | Trang đọc gần nhất, bắt đầu từ 0 |
| `added_at` | Long | Thời gian thêm |
| `last_read_at` | Long | Thời gian đọc gần nhất, dùng để sắp xếp |
| `status` | String | `AVAILABLE` hoặc `UNAVAILABLE` |
| `fingerprint` | String | Dấu hiệu nhận diện phiên bản file |

Fingerprint tối thiểu gồm URI, kích thước, thời gian sửa và số trang. Nếu provider không cho thời gian sửa đáng tin cậy, dùng kích thước và số trang, đồng thời ghi rõ giới hạn này trong code và test.

#### Bảng `translation_cache`

| Cột | Kiểu | Ý nghĩa |
| --- | --- | --- |
| `id` | String, primary key | UUID hoặc khóa ghép |
| `document_id` | String, foreign key | Liên kết PDF, xóa cascade |
| `fingerprint` | String | Phiên bản file tại thời điểm dịch |
| `page_index` | Int | Trang đã dịch |
| `source_language` | String | Luôn `en` trong bản đầu |
| `target_language` | String | Luôn `vi` trong bản đầu |
| `pipeline_version` | Int | Phiên bản detect, OCR và overlay |
| `boxes_json` | String | Danh sách hộp dịch đã chuẩn hóa tọa độ |
| `created_at` | Long | Thời gian tạo |
| `updated_at` | Long | Thời gian cập nhật |

Khóa duy nhất: `document_id`, `fingerprint`, `page_index`, `source_language`, `target_language`, `pipeline_version`.

Mỗi hộp trong `boxes_json` gồm:

- `x`, `y`, `width`, `height` theo tọa độ chuẩn hóa 0 đến 1 so với trang.
- `source_text`.
- `translated_text`.
- `background_argb`.
- `text_argb`.
- `kind`, ví dụ `DIALOGUE` hoặc `CAPTION`.
- `confidence` nếu pipeline có.

Không lưu SFX vào danh sách hộp dịch. Không lưu bitmap patch đã vẽ sẵn, để đổi tỉ lệ cỡ chữ không cần dịch lại.

### 3.2. Settings bằng DataStore

Các khóa đề xuất:

| Khóa | Mặc định |
| --- | --- |
| `clean_reading_mode` | `false` |
| `reading_direction` | `LTR` |
| `overlay_text_scale` | `1.0` |
| `theme_mode` | `SYSTEM` |

Không lưu API key. Không lưu mật khẩu PDF. Không lưu lịch sử cặp ngôn ngữ.

### 3.3. Cache file

- Ảnh bìa: thư mục cache riêng của app, đặt tên theo `document_id`.
- Bitmap trang: chỉ cache trong bộ nhớ, trang hiện tại và tối đa trang trước, trang sau.
- Cache dịch: Room như trên.
- Xóa PDF khỏi danh sách: xóa bản ghi PDF, cache dịch cascade, ảnh bìa và tiến độ.
- Xóa cache trong Settings: xóa toàn bộ `translation_cache`, không xóa danh sách PDF và không xóa tiến độ đọc.

## 4. Read: danh sách PDF

### 4.1. Giao diện danh sách

- Thanh trên: tiêu đề Read, nút thêm PDF.
- Danh sách hoặc lưới: bìa, tên, số trang, tiến độ đọc dạng trang hiện tại trên tổng số trang và thanh tiến độ mỏng.
- Sắp xếp `last_read_at` giảm dần. File mới thêm dùng `added_at` làm mốc ban đầu để nằm gần đầu danh sách.
- Trạng thái rỗng: thông báo ngắn và nút thêm PDF.
- Mục PDF không còn truy cập được: bìa cũ nếu có, nhãn không tìm thấy, hành động chọn lại file và xóa khỏi danh sách.
- Nhấn giữ hoặc menu của từng mục: xóa khỏi danh sách. Không đổi tên, không tìm kiếm trong bản đầu.

### 4.2. Thêm PDF

Luồng thêm:

1. Mở bộ chọn tài liệu của hệ thống, cho chọn nhiều file, lọc `application/pdf`.
2. Với từng URI, gọi `takePersistableUriPermission` với quyền đọc.
3. Kiểm tra URI đã tồn tại chưa. Nếu đã có, không tạo bản trùng, đưa mục cũ lên đầu hoặc báo đã có trong danh sách.
4. Đọc tên, kích thước và thời gian sửa nếu provider cung cấp.
5. Mở PDF để lấy số trang và render bìa từ trang đầu.
6. Nếu PDF có mật khẩu hoặc không mở được, không thêm file đó và báo lỗi rõ ràng: PDF có mật khẩu không được hỗ trợ, hoặc file không đọc được.
7. Lưu bản ghi với `last_page_index = 0`.
8. Nếu thêm nhiều file và một file lỗi, các file còn lại vẫn được thêm; cuối luồng báo số file thành công và số file lỗi.

Không copy PDF vào bộ nhớ app. Chỉ lưu URI, metadata, bìa cache, tiến độ và cache dịch.

### 4.3. File bị di chuyển hoặc mất quyền

- Khi mở danh sách hoặc mở PDF, nếu không mở được URI, đặt `status = UNAVAILABLE`.
- Không tự xóa mục.
- Người dùng chọn lại file: mở bộ chọn một PDF, xin quyền bền vững, kiểm tra số trang, cập nhật URI và fingerprint.
- Nếu fingerprint thay đổi, xóa cache dịch cũ của tài liệu và đặt lại tiến độ về trang đầu, trừ khi số trang và metadata cho thấy cùng một file. Quy tắc đơn giản cho bản đầu: chọn lại file khác fingerprint thì xóa cache và reset tiến độ.
- Nếu file gốc bị thay nội dung tại cùng URI, khi phát hiện kích thước, thời gian sửa hoặc số trang thay đổi thì cập nhật fingerprint, xóa cache dịch cũ và giữ tiến độ nếu trang hiện tại vẫn hợp lệ.

### 4.4. Xóa PDF

- Hỏi xác nhận ngắn.
- Xóa bản ghi, cache dịch, ảnh bìa và tiến độ.
- Giải phóng quyền URI bền vững nếu không còn mục nào dùng URI đó.
- Không xóa file gốc.
- Thêm lại cùng file sau khi xóa sẽ là mục mới, không khôi phục tiến độ và cache.

## 5. Read: viewer

### 5.1. Hiển thị trang

- Một trang tại một thời điểm, vừa khung theo chiều rộng hoặc chiều cao tùy tỉ lệ trang và màn hình.
- Nền viewer trung tính, không làm thay đổi màu trang.
- Render trang ở độ phân giải đủ cho màn hình và zoom 2x, nhưng có giới hạn bộ nhớ. Mức khởi điểm: chiều rộng bitmap mục tiêu khoảng 1600 đến 2048 px tùy chiều rộng màn hình, không vượt quá giới hạn an toàn của thiết bị.
- Chuẩn bị trước trang kế tiếp ở mức nhẹ nếu bộ nhớ cho phép.
- Khi đổi hướng màn hình, giữ nguyên trang hiện tại và trạng thái hiện hoặc ẩn bản dịch.

### 5.2. Cử chỉ

| Trạng thái | Cử chỉ | Hành vi |
| --- | --- | --- |
| Chưa zoom | Vuốt ngang | Chuyển trang theo chiều đọc |
| Chưa zoom | Chạm mép trái hoặc phải ở phần giữa chiều cao | Trang trước hoặc trang sau theo LTR hoặc RTL |
| Chưa zoom | Chạm giữa | Hiện hoặc ẩn thanh điều khiển |
| Chưa zoom | Pinch hoặc chạm hai lần | Zoom tới tối đa 2x |
| Đã zoom | Vuốt | Pan ảnh |
| Đã zoom | Pinch | Zoom trong khoảng 1x đến 2x |
| Đã zoom | Chạm hai lần | Về 1x |
| Bất kỳ | Chuyển trang | Reset zoom về 1x và pan về giữa |

Vùng chạm mép không bao phủ góc dưới phải nơi đặt icon dịch và không bao phủ thanh điều khiển khi đang hiện.

### 5.3. Thanh điều khiển

Thanh điều khiển gồm:

- Nút quay lại danh sách.
- Tên file rút gọn.
- Số trang hiện tại trên tổng số trang.
- Thanh kéo chọn trang.
- Không có nút sửa, export, chia sẻ hoặc dịch toàn bộ.

Ngoài Clean reading mode, thanh điều khiển hiện mặc định và chạm giữa để ẩn hoặc hiện.
Trong Clean reading mode, thanh điều khiển ẩn mặc định; chạm giữa để hiện tạm thời, tự ẩn sau vài giây hoặc chạm giữa lần nữa để ẩn. Icon dịch vẫn luôn hiện.

Nút Back của Android thoát viewer về danh sách. Khi quay lại danh sách, cập nhật `last_page_index` và `last_read_at`.

### 5.4. Tiến độ đọc

- Lưu trang hiện tại mỗi khi chuyển trang, kéo thanh chọn trang xong, hoặc rời viewer.
- Mở lại PDF thì vào đúng trang đã lưu.
- Nếu trang đã lưu vượt quá số trang hiện tại do file thay đổi, kẹp về trang cuối.

## 6. Dịch từng trang

### 6.1. Pipeline một trang

1. Lấy bitmap trang hiện tại ở độ phân giải phục vụ OCR. Nếu bitmap hiển thị chưa đủ nét, render riêng bản OCR có giới hạn kích thước.
2. Detector tìm vùng bubble và vùng chữ.
3. Phân loại vùng: thoại, caption, chữ trong cảnh, SFX.
4. Loại vùng SFX khỏi danh sách dịch.
5. OCR tiếng Anh cho từng vùng còn lại.
6. Chuẩn hóa text OCR: bỏ khoảng trắng thừa, nối dòng, loại vùng rỗng hoặc chỉ gồm ký tự rác.
7. Gửi các đoạn text cho ML Kit dịch en sang vi.
8. Tạo hộp overlay theo vùng bubble hoặc vùng chữ đã mở rộng nhẹ.
9. Lấy màu nền chủ đạo trong hộp, chọn màu chữ đen hoặc trắng theo tương phản.
10. Lưu hộp dịch vào cache.
11. Vẽ overlay lên trang.

Nếu detector không tìm thấy vùng chữ, báo ngắn không tìm thấy chữ để dịch và không lưu cache rỗng như một bản dịch thành công.
Nếu OCR có text nhưng ML Kit lỗi, giữ nguyên trang, báo lỗi và cho bấm lại.

### 6.2. Hộp chữ dịch

- Hộp bo góc, nền gần như đục hoàn toàn để che chữ gốc bên dưới.
- Màu nền lấy từ vùng bubble. Nếu màu nền quá phức tạp, dùng màu chủ đạo hoặc màu trung vị của các pixel sáng trong bubble.
- Màu chữ tự chọn đen hoặc trắng để tương phản cao.
- Có đệm trong hộp, căn giữa theo chiều ngang và dọc.
- Font duy nhất hỗ trợ đầy đủ dấu tiếng Việt.
- Cỡ chữ bắt đầu từ kích thước hộp và tỉ lệ cỡ chữ trong Settings, tự giảm tới mức tối thiểu đọc được để vừa hộp.
- Nếu text vẫn quá dài, cho hộp mở rộng nhẹ trong giới hạn bubble hoặc vùng trống gần đó trước khi giảm chữ quá nhỏ. Không che SFX kề bên nếu tránh được.
- Overlay phải bám đúng vị trí khi zoom và pan, vì tọa độ lưu theo tỉ lệ trang.

### 6.3. Trạng thái icon dịch

Icon đặt cố định ở góc dưới phải, luôn hiện kể cả trong Clean reading mode.

| Trạng thái | Hiển thị | Bấm icon | Nhấn giữ |
| --- | --- | --- | --- |
| Chưa dịch | Màu cũ | Dịch trang hiện tại | Không làm gì hoặc dịch ngay |
| Đang tải pack | Đổi màu, vòng tiến trình | Hủy tải hoặc hủy chờ dịch | Không |
| Đang dịch | Đổi màu, vòng tiến trình | Hủy dịch trang đó | Không |
| Đã dịch và đang hiện overlay | Trở về màu cũ | Ẩn overlay | Dịch lại và ghi đè cache |
| Đã dịch nhưng đang ẩn overlay | Màu cũ | Hiện overlay từ cache | Dịch lại |
| Lỗi | Báo lỗi ngắn, icon trở về màu cũ sau thông báo | Thử lại | Dịch lại nếu đã có cache cũ |

Quy tắc bổ sung:

- Quay lại trang đã có cache thì tự hiện overlay.
- Đang dịch trang cũ mà chuyển sang trang mới: tác vụ trang cũ tiếp tục nền và lưu cache; icon phản ánh trang mới.
- Chỉ chạy một tác vụ dịch tại một thời điểm. Nếu người dùng bấm dịch trang mới khi trang cũ đang dịch, hủy tác vụ cũ hoặc xếp hàng một tác vụ duy nhất. Quy tắc đơn giản cho bản đầu: tác vụ mới thay thế tác vụ cũ chưa xong.
- Hủy dịch không xóa cache cũ nếu trang đã từng dịch thành công.

### 6.4. Language pack ML Kit

- Không tải khi mở app lần đầu.
- Không hiện dialog yêu cầu tải dữ liệu khi mở app.
- Không xin quyền thông báo.
- Khi bấm dịch lần đầu, kiểm tra pack cần cho en sang vi. Nếu thiếu, tải bằng mạng hiện tại vì người dùng đã chủ động bấm dịch.
- Trong lúc tải, icon đổi màu, có vòng tiến trình và thông báo ngắn lần đầu, ví dụ đang tải gói tiếng Việt.
- Nếu offline và chưa có pack, báo cần kết nối mạng cho lần tải đầu, giữ nguyên trang.
- Sau khi pack đã tải, dịch hoạt động offline.
- Settings hiển thị trạng thái pack, nút tải và nút xóa pack.
- Xóa pack không xóa cache dịch đã lưu.
- Cần kiểm tra trong code hiện tại xem tiếng Anh có phải baseline có sẵn hay vẫn cần tải. Kế hoạch giao diện chỉ hiển thị trạng thái tổng thể sẵn sàng hoặc chưa sẵn sàng cho en sang vi, tránh hứa sai về từng pack.

## 7. Settings

Settings là một màn hình gọn, không cần hub nhiều trang và không cần tìm kiếm cài đặt.

### 7.1. Translation

- Dòng hiển thị English to Vietnamese, khóa cứng, không mở danh sách chọn ngôn ngữ.
- Trạng thái language pack: sẵn sàng, chưa tải, đang tải, lỗi.
- Nút Download pack khi chưa sẵn sàng.
- Nút Delete pack khi đã tải.
- Ghi chú ngắn: cần mạng cho lần tải đầu, sau đó dịch offline.

### 7.2. Reading

- Clean reading mode: bật hoặc tắt.
- Reading direction: Left to right hoặc Right to left, mặc định Left to right.

### 7.3. Overlay

- Text size: tỉ lệ 85%, 100%, 115%, 130%, mặc định 100%.
- Chữ vẫn tự co để vừa hộp.

### 7.4. Appearance

- Theme: System, Light, Dark.
- Không có chọn ngôn ngữ giao diện, chỉ tiếng Anh.

### 7.5. Storage

- Dung lượng cache dịch.
- Số trang đã cache.
- Nút Clear translation cache, có xác nhận.
- Không hiển thị dung lượng PDF gốc vì app không copy file.

### 7.6. About

- Tên Panelglass-Mini và phiên bản.
- Privacy.
- Licences.
- Không có kiểm tra cập nhật từ repo gốc.

## 8. App identity, quyền và riêng tư

- Tên hiển thị: Panelglass-Mini.
- Package ID đề xuất: `com.smnexstudio.panelglass.mini`.
- Debug build có thể dùng hậu tố `.debug` nếu repo hiện tại đang theo quy ước đó.
- Database và DataStore riêng do package ID riêng.
- Không migration dữ liệu từ Panelglass gốc.
- Quyền mạng chỉ giữ nếu ML Kit cần để tải language pack.
- Không xin quyền thông báo.
- Không xin quyền lưu trữ rộng; chỉ dùng bộ chọn tài liệu và URI được người dùng cấp.
- Không foreground service.
- Không gửi ảnh trang, text OCR hoặc bản dịch lên máy chủ của app. Việc tải language pack do ML Kit thực hiện.
- Log không chứa URI đầy đủ, tên file, text OCR hoặc bản dịch.
- Privacy và Licences phải cập nhật theo thành phần còn lại, bỏ nội dung về API key, cloud engine, block list, model tải từ Hugging Face và tự cập nhật.

## 9. Thứ tự triển khai

### Giai đoạn 0: Baseline

- Clone repo, tạo nhánh riêng cho Panelglass-Mini.
- Ghi lại commit gốc.
- Build và chạy test hiện tại để có mốc so sánh.
- Lập danh sách file và class thực tế của Studio, browser, library, settings, engine, OCR, render, pipeline.
- Xác nhận cách Studio render PDF, detector phân loại SFX, OCR tiếng Anh, font hỗ trợ tiếng Việt và trạng thái pack tiếng Anh.

Tiêu chí xong: build gốc chạy được, có bản đồ file cần giữ, chuyển và xóa.

### Giai đoạn 1: Khung app Mini

- Đổi tên app và package ID.
- Điều hướng chỉ còn Read và Settings, Read là màn hình đầu tiên.
- Bỏ màn hình hoặc dialog tải dữ liệu lần đầu.
- Bỏ xin quyền thông báo.
- Tạo `feature:read` rỗng với danh sách trống và Settings tối thiểu.

Tiêu chí xong: cài song song với bản gốc, mở app vào Read, không hiện yêu cầu tải dữ liệu.

### Giai đoạn 2: Tách phần dùng lại từ Studio

- Chuyển logic render PDF, bìa, zoom, pan, gesture và gọi pipeline một trang sang Read hoặc core.
- Đảm bảo Read không phụ thuộc `feature:studio`.
- Viết test cho transform zoom tối đa 2x và reset khi chuyển trang.

Tiêu chí xong: viewer thử nghiệm mở được một PDF mẫu và zoom, pan đúng.

### Giai đoạn 3: Danh sách PDF và SAF

- Tạo database mới và DAO.
- Thêm một và nhiều PDF.
- Xin quyền URI bền vững.
- Chống trùng URI.
- Lấy bìa, tên, số trang.
- Từ chối PDF có mật khẩu hoặc không đọc được.
- Sắp xếp theo lần đọc gần nhất.
- Xóa khỏi danh sách kèm cache và tiến độ.
- Trạng thái không tìm thấy và chọn lại file.

Tiêu chí xong: thêm, đóng app, mở lại vẫn thấy danh sách; xóa không làm mất file gốc.

### Giai đoạn 4: Viewer hoàn chỉnh

- Chuyển trang vuốt và chạm mép.
- LTR và RTL.
- Zoom 2x, pan, double tap, reset zoom.
- Thanh điều khiển, thanh kéo chọn trang, số trang.
- Clean reading mode và chạm giữa hiện tạm thời.
- Lưu và khôi phục tiến độ.
- Icon dịch cố định góc dưới phải, chưa cần nối pipeline thật ở đầu giai đoạn này.

Tiêu chí xong: đọc PDF dài mượt, không xung đột cử chỉ giữa chuyển trang, pan và icon dịch.

### Giai đoạn 5: Pipeline dịch và overlay

- Rút gọn pipeline thành dịch một trang.
- Loại SFX.
- OCR tiếng Anh.
- ML Kit en sang vi.
- Hộp overlay tự lấy màu nền và màu chữ tương phản.
- Font tiếng Việt và tự co chữ.
- Cache hộp dịch theo trang.
- Trạng thái icon, hủy, ẩn hoặc hiện overlay, nhấn giữ dịch lại.
- Chuyển trang khi đang dịch.
- Tải pack khi bấm dịch lần đầu, lỗi offline, trạng thái trong Settings.

Tiêu chí xong: bấm icon dịch được trang hiện tại, quay lại trang thấy cache, SFX giữ nguyên, tắt mạng sau khi có pack vẫn dịch được.

### Giai đoạn 6: Settings hoàn chỉnh

- Translation pack.
- Clean reading mode.
- Reading direction.
- Overlay text size.
- Theme.
- Storage và xóa cache.
- About, Privacy, Licences.

Tiêu chí xong: mọi cấu hình có tác dụng thật và được lưu sau khi đóng app.

### Giai đoạn 7: Xóa phần thừa

- Xóa `feature:browser`, `feature:library`, `feature:studio`.
- Xóa engine Gemini, Custom AI, Qwen, Gemma, LiteRT-LM.
- Xóa manga-ocr và LaMa.
- Xóa ad blocker, block list, update client, backup, glossary, notes, API key store nếu không còn dùng.
- Xóa dependency, asset, font, string, test và tài liệu không còn dùng.
- Chỉ giữ string tiếng Anh.
- Rà soát manifest: activity, service, receiver, provider, quyền và intent filter thừa.
- Cập nhật README, Privacy, Licences, NOTICE và CHANGELOG cho bản Mini.

Tiêu chí xong: tìm trong code không còn tham chiếu tới tính năng đã xóa, APK không chứa model và thư viện thừa.

### Giai đoạn 8: Kiểm thử và đóng gói

- Chạy unit test còn lại và test mới.
- Build debug, cài trên máy thật.
- Kiểm thử thủ công theo ma trận ở mục 10.
- Build release APK có ký.
- Ghi lại dung lượng APK, phiên bản, commit và checksum SHA-256.

Tiêu chí xong: APK release cài song song với Panelglass gốc và đạt tiêu chí nghiệm thu ở mục 12.

## 10. Kiểm thử

### 10.1. Unit test

- Sắp xếp danh sách theo lần đọc gần nhất.
- Chống trùng URI.
- Xóa PDF xóa cache và tiến độ liên quan.
- Fingerprint thay đổi thì cache cũ bị loại.
- Zoom bị kẹp ở 2x, chuyển trang reset zoom.
- LTR và RTL đổi hướng chạm mép và vuốt.
- Trạng thái icon: chưa dịch, đang tải, đang dịch, đã dịch, ẩn overlay, lỗi, hủy.
- Cache hit không gọi OCR và ML Kit lại.
- Nhấn giữ dịch lại ghi đè cache.
- SFX không tạo hộp overlay.
- Chọn màu chữ theo tương phản nền.
- Tự co chữ vừa hộp.
- Settings lưu và đọc lại đúng.

### 10.2. Kiểm thử trên máy thật

- Thêm một PDF, thêm nhiều PDF, thêm trùng, thêm file không phải PDF.
- PDF có mật khẩu bị từ chối rõ ràng.
- Đóng và mở lại app, danh sách và tiến độ còn nguyên.
- Di chuyển hoặc xóa file gốc, app báo không tìm thấy và chọn lại được.
- Xóa khỏi danh sách, kiểm tra file gốc còn nguyên.
- Vuốt, chạm mép, kéo thanh chọn trang, LTR, RTL.
- Pinch zoom tới 2x, pan, double tap, chuyển trang reset zoom.
- Clean reading mode bật và tắt.
- Bấm dịch khi chưa có pack và có mạng.
- Bấm dịch khi chưa có pack và không có mạng.
- Sau khi có pack, bật chế độ máy bay và dịch trang mới.
- Trang nhiều thoại, caption nền đen, bubble màu, SFX lớn, chữ nhỏ, trang ít chữ, trang không có chữ.
- Chuyển trang khi đang dịch.
- Hủy dịch, dịch lại bằng nhấn giữ, ẩn và hiện overlay.
- Xóa cache trong Settings, trang cũ phải dịch lại.
- Xóa language pack, bấm dịch phải tải lại.
- Xoay màn hình khi đang xem và khi đang dịch.
- PDF dài, trang kích thước lớn, bộ nhớ không tăng không kiểm soát.

## 11. Build APK

Yêu cầu build theo repo hiện tại cần được xác nhận lại khi clone, gồm JDK và Android SDK phù hợp.

Lệnh dự kiến:

```bash
./gradlew testDebugUnitTest :core:model:test
./gradlew assembleDebug
./gradlew assembleRelease
```

APK debug dự kiến nằm trong thư mục output của module `app`. APK release cần cấu hình ký bằng keystore riêng của Panelglass-Mini, không dùng khóa của bản gốc nếu không có quyền và chủ đích phát hành thay thế.

Tên file phát hành đề xuất:

```text
panelglass-mini-<version>.apk
panelglass-mini-<version>.apk.sha256
```

Phiên bản đầu đề xuất: `0.1.0`.

## 12. Tiêu chí nghiệm thu

- Cài song song với Panelglass gốc.
- Mở app lần đầu không hiện yêu cầu tải dữ liệu và không xin quyền thông báo.
- Chỉ có Read và Settings.
- Thêm được nhiều PDF scan tiếng Anh bằng URI gốc.
- Danh sách có bìa, tên, số trang, tiến độ và sắp xếp đúng.
- Xóa khỏi danh sách không xóa file gốc, nhưng xóa tiến độ và cache.
- Đọc được PDF, chuyển trang LTR mặc định, zoom tối đa 2x, pan và reset zoom đúng.
- Clean reading mode hoạt động, icon dịch luôn ở góc dưới phải.
- Bấm icon mới dịch trang hiện tại en sang vi.
- Đang tải hoặc đang dịch icon đổi màu, xong trở về màu cũ.
- Hộp dịch dễ đọc trên nền sáng, tối và màu.
- SFX giữ nguyên.
- Cache hoạt động khi quay lại trang.
- Sau lần tải pack đầu tiên, dịch offline được.
- Không còn Browser, Library, Studio, engine khác, manga-ocr, LaMa, export, editor và tự cập nhật từ repo gốc trong giao diện, code và dependency.

## 13. Rủi ro và điểm phải xác minh trong code

- Tên file và class thực tế có thể khác cấu trúc đề xuất.
- Cách Studio render PDF hiện tại có thể giả định file đã copy vào bộ nhớ app; chuyển sang URI gốc cần kiểm tra file descriptor có seek được với mọi provider hay không.
- Detector có thể phân loại nhầm SFX thành thoại hoặc ngược lại.
- OCR tiếng Anh trên scan mờ, chữ nghệ thuật hoặc chữ nghiêng có thể sai.
- Bản dịch tiếng Việt thường dài hơn tiếng Anh, hộp overlay cần thuật toán co chữ và mở rộng hộp tốt.
- Màu nền bubble có họa tiết có thể làm hộp tự động chọn màu kém đẹp; cần test bằng trang thật.
- ML Kit pack tiếng Anh có thể là baseline hoặc vẫn cần tải tùy cách tích hợp hiện tại.
- URI từ một số ứng dụng đám mây có thể chậm, mất quyền hoặc không hỗ trợ đọc ngẫu nhiên tốt như file cục bộ.
- Xóa dependency lớn có thể làm lộ các phụ thuộc ẩn trong core; nên xóa theo giai đoạn và build sau mỗi nhóm xóa.
