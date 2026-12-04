# Thiết kế: Đồng bộ giao diện phẳng sạch & rút gọn phần giới thiệu cho `/ai-writing` và `/reading`

- **Ngày:** 2026-12-03
- **Phạm vi / Quy mô:** Thay đổi nhỏ (Small change) — chỉ cập nhật FE của 2 trang `ai-writing` và `ai-reading` theo Phương án 1, không thay đổi logic API/Backend và không đụng các trang khác (`/shodo`, `kanji-dictionary`, `grammar`, `flashcards`, ...).

## 1. Bối cảnh & Mục tiêu (Intent & Why)

Dù đã chuẩn hóa token dùng chung, `/ai-writing` và `/reading` (`ai-reading`) vẫn mang dáng dấp Neo-Brutalist (viền đen dày `#0F172A`/`#000000`, `box-shadow: 2px/3px/4px #0F172A`), chia khối rời rạc và có banner giới thiệu lớn chiếm chỗ ở đầu trang:
1. Hai trang này vẫn nạp `/js/shodo-tailwind-theme.js` (biến `shadow-sm/md/lg/xl` thành bóng cứng `#0F172A`) và dùng `.ls-card` / `.ls-btn` (bị `learning-support-common.css` ép `border: 2px solid #0F172A !important; box-shadow: 3px 3px 0px 0px #0F172A !important;`), cộng thêm các class `shadow-[...]`/`border-black` hardcoded trong HTML & JS.
2. Banner giới thiệu ở đầu `/ai-writing` (`psychology / Trợ lý AI sửa lỗi diễn đạt / Luyện viết & Chữa câu AI...`) và `/reading` (`auto_stories / Luyện Đọc Hiểu Tiếng Nhật / Luyện tập đọc hiểu Dokkai...` + ảnh lớn) lặp lại tiêu đề header và chiếm chỗ nội dung chính.

**Mục tiêu (Goals):**
- Đưa toàn bộ card, nút bấm, badge và modal của `/ai-writing` và `/reading` về chuẩn phẳng sạch `bg-white border border-[#E2E8F0] rounded-xl` (không box-shadow cứng `#0F172A`/`#000000`) đồng bộ với `kanji-dictionary`, `grammar`, `flashcards`.
- Bỏ banner giới thiệu thừa ở đầu cả 2 trang.
- Đặt nút **`i`** gọn ngay cạnh tiêu đề trong card nhập liệu trên cả `/reading` (cạnh `"Văn bản tiếng Nhật"`) và `/ai-writing` (cạnh `"Soạn thảo văn bản"`) để người dùng bấm vào mở modal xem phần giới thiệu & các bước hướng dẫn sử dụng.

**Ngoài phạm vi (Non-goals):**
- Không sửa `learning-support-common.css`, `components.css`, `shodo-tailwind-theme.js`, hay giao diện `/shodo` và các trang khác.
- Không thay đổi cấu trúc payload API, logic chấm AI, Furigana, Dokkai, hay `localStorage` keys.

## 2. Phương án đã cân nhắc (Approaches)

- **Phương án 1 (Đã chọn):** Gỡ `/js/shodo-tailwind-theme.js`, thay `.ls-card` / `.ls-btn` và toàn bộ shadow/viền đen cứng trực tiếp trên `ai-writing` & `ai-reading` sang style phẳng đồng bộ; gộp 2 cột của `/ai-writing` vào 1 khung thống nhất ngăn cách bằng đường chia mảnh; đặt nút `(i)` cạnh tiêu đề card nhập liệu để mở modal hướng dẫn trên cả 2 trang. *An toàn tuyệt đối, không ảnh hưởng trang nào khác.*
- **Phương án 2:** Sửa toàn cục `.ls-card` / `.ls-btn` và `shodo-tailwind-theme.js` — không chọn vì làm đổi kiểu viền/bóng trên các trang khác như `/shodo`.

## 3. Thiết kế chi tiết

### 3.1. Trang `/ai-writing` (`frontend/pages/ai-writing/index.html` & `ai-writing.js`)
- **Bỏ `/js/shodo-tailwind-theme.js`**, giữ `/assets/css/learning-support-common.css`, `/styles/variables.css`, `/styles/global.css`, `/styles/components.css`, `/styles/utilities.css` và đảm bảo không phần tử nào dùng `.ls-card` hoặc `.ls-btn` hoặc `shadow-[...#0F172A/#000000]` hay `border-black`.
- **Xóa banner giới thiệu đầu trang** (cũ ở dòng 41–52).
- **Gộp khung làm việc 2 cột vào 1 card phẳng duy nhất** (`bg-white border border-[#E2E8F0] rounded-xl shadow-xs overflow-hidden`):
  - Dùng lưới `grid-cols-1 lg:grid-cols-12 divide-y lg:divide-y-0 lg:divide-x divide-[#E2E8F0]`.
  - **Cột trái (`lg:col-span-7 p-4 sm:p-5 space-y-3`):** Header có `"Soạn thảo văn bản"` + nút tròn **`i`** (`#btnToggleWritingGuide`, `aria-label="Xem hướng dẫn luyện viết AI"`), bên phải là nhãn `"Tiếng Nhật (Kanji/Kana)"`. Bên dưới giữ nguyên `#writingInputLabel`, `#charCounter`, `#writingInput`, `#btnClearWriting`, `#btnSubmitCheck` (dùng nút chuẩn `bg-[#9F1239] hover:bg-[#BE185D] text-white rounded-lg` không viền đen/bóng cứng).
  - **Cột phải (`lg:col-span-5 p-4 sm:p-5 bg-[#FAF8F2]/40`):** Chứa `#aiEmptyState`, `#aiLoadingState`, `#aiResultCard` dưới dạng các khối phẳng sạch (`border-[#E2E8F0] rounded-xl`), không tạo cảm giác chia hộp nặng nề.
- **Khối `#activeGrammarCompanionBanner` & Khối Lịch sử:** Đều dùng card phẳng `bg-white border border-[#E2E8F0] rounded-xl p-4 sm:p-5 shadow-xs`. Trong `ai-writing.js` (`renderHistory` và `renderEvaluationResult`), thay `border-black rounded-[5px] shadow-[2px_2px_0px_0px_#000000]` và `rounded-[4px]` bằng `border-[#E2E8F0] rounded-xl` và nút viền mềm `border-[#CBD5E1] rounded-lg`.
- **Modal hướng dẫn `#writingGuideModal`:** Mở khi bấm nút `i` (`#btnToggleWritingGuide`), đóng bằng nút `✕`, `"Đã hiểu"`, click nền mờ hoặc phím `Esc`. Nội dung trình bày phần giới thiệu *"Tập đặt câu và viết đoạn văn tiếng Nhật. AI Sensei thẩm định ngữ pháp theo thời gian thực..."* cùng 3 bước ngắn gọn.

### 3.2. Trang `/reading` (`frontend/pages/ai-reading/index.html` & `ai-reading.js`)
- **Bỏ `/js/shodo-tailwind-theme.js`**, thay toàn bộ `.ls-card`, `.ls-badge`, `border-2 border-[#0F172A] shadow-[3px/4px...#0F172A]` trong cả `index.html` và `ai-reading.js` (`#readingInputScreen` card, `#readingLoadingState`, sticky top bar, passage card, `#dokkaiScoreSummary`, `.dokkai-question-card`, `#btnAnalyzeReading`, `#btnSubmitDokkai`, `#readingGuideDialog`, `#btnAckGuide`) bằng style phẳng chuẩn `bg-white border border-[#E2E8F0] rounded-xl` và nút `bg-[#9F1239] hover:bg-[#BE185D] text-white rounded-lg`.
- **Xóa banner giới thiệu Capybara ở đầu `readingInputScreen`** (cũ ở dòng 101–126).
- **Đặt nút `i` (`#btnToggleGuide`)** gọn ngay cạnh tiêu đề `"Văn bản tiếng Nhật"` trong header của thẻ nhập liệu (`flex items-center gap-2`), bấm vào mở `#readingGuideModal` (chứa phần mô tả *"Luyện tập đọc hiểu Dokkai chuẩn JLPT cùng trợ lý AI và phát âm chuẩn Tokyo VOICEVOX."* + 3 bước học nhanh đã có sẵn).
- Giữ nguyên toàn bộ luồng `switchScreen`, `refreshReadingDomReferences`, binding `#btnToggleGuide` trong `ai-reading.js` (có hỗ trợ đóng bằng nút đóng, nút xác nhận, click backdrop và phím `Esc`).

## 4. Kiểm thử & Xác minh
- Kiểm tra không còn `.ls-card`, `.ls-btn`, `shodo-tailwind-theme.js`, `border-black`, `shadow-[...#0F172A/#000000]` trên `ai-writing` và `ai-reading`.
- Khớp đầy đủ mọi `id` giữa `index.html` và `.js` của cả 2 trang để không gãy event listener hoặc SPA navigation.
- Kiểm tra trên trình duyệt thực tế (nếu server đang chạy ở `localhost:3000` qua `browser` subagent hoặc hướng dẫn kiểm tra lại nếu server tắt).
