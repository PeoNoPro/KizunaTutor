# Feature Specification: FE-13 — Luyện đề JLPT (Ngân hàng đề + Luyện đề)

**Thư mục đặc tả**: `specs/013-jlpt-practice` · **Created**: 2026-11-17 · **Cập nhật**: 2026-11-22

**Status**: Đã triển khai — đặc tả này được **viết bổ sung sau khi có mã** (suy ngược từ `plan.md`, `database/seeds/fe13_jlpt_practice.sql`, `database/migrations/032_practice_exam_mode_only.sql` và mã trong `features/practice`). Chưa nghiệm thu chính thức (xem `tasks.md` mục Nghiệm thu).

**Nguồn nghiệp vụ**: Yêu cầu người phụ trách chốt trong hội thoại 2026-11-17 (ghi ở `plan.md`). SRS chưa có use case riêng cho chức năng này; nhóm cần thêm UC tương ứng khi ghép tài liệu (đề xuất ở mục Phạm vi). Không nhầm với `013-academic-content-import` (kho Kanji/từ vựng/ngữ pháp).

## Phạm vi

| UC đề xuất | Tên | Tác nhân |
| --- | --- | --- |
| UC-P1 | Quản lý ngân hàng đề (tạo từ Excel, xem trước, sửa, tải file nghe/ảnh, đăng, ẩn, xóa nháp) | Cán bộ học vụ |
| UC-P2 | Luyện đề (chọn cấp độ/đề/hình thức/phần thi, làm bài, nộp, xem kết quả và đáp án) | Học viên |
| UC-P3 | Xem lịch sử luyện đề | Học viên |

**Ngoài phạm vi**: quy đổi điểm JLPT chính thức (kết quả chỉ là số câu đúng từng phần); chế độ trộn ngẫu nhiên (đã bỏ 2026-11-17, mã DB `RANDOM` cũ chỉ để xem lại); công cụ gắn mốc thời gian cho từng câu nghe (cột `audio_start_ms/audio_end_ms` giữ trong DB, không dùng); OCR/tự đọc PDF đề gốc (đề được chép tay sang Excel); lưu đề trên Cloudflare R2 là tùy chọn cấu hình, không phải yêu cầu.

## Clarifications (đã chốt, nguồn `plan.md`)

- Câu hỏi dạng **chữ** như đề thật (mondai + hướng dẫn, câu có số, 2–4 lựa chọn); furigana `{漢字|かんじ}`, gạch chân `__từ__`; ảnh minh họa giữ dạng ảnh.
- **Một chức năng "Luyện đề"**: chọn cấp độ → đề → hình thức (Làm bài mới / Làm lại câu sai) → phần thi (Tất cả / Từ vựng / Ngữ pháp – Đọc hiểu / Nghe). **[Hiện trạng giao diện 2026-11-22: hộp chọn chỉ có cấp độ, đề, phần thi; không có lựa chọn "Làm lại câu sai". `practice.js` luôn gửi `wrongOnly:false`. Backend vẫn hỗ trợ `wrongOnly:true`; trang kết quả chỉ có bộ lọc "Chỉ xem câu sai" tại chỗ.]**
- Học viên luôn làm theo **một đề** (bỏ trộn ngẫu nhiên, 2026-11-17).
- Kết quả là **số câu đúng từng phần**, không phải điểm quy đổi.
- Phần Nghe chỉ làm theo đề; phát cả file liền mạch, được tua; lời thoại chỉ hiện sau khi nộp.
- File nghe/ảnh lưu trong thư mục máy chủ, DB chỉ giữ khóa; có giao diện lưu trữ chung để đổi sang R2/S3 bằng cấu hình.
- "Nguồn đề" không bắt buộc, chỉ học vụ thấy.
- Đề đã có học viên làm thì không xóa, chỉ ẩn; chỉ đề Nháp chưa từng đăng mới xóa được.

## User Scenarios & Testing

### User Story 1 — Học vụ đưa đề vào ngân hàng từ Excel (P1)

Học vụ tải **tệp mẫu**, điền đề (sheet `De`, `CauHoi`), chọn tệp (kèm ảnh nếu có) và tạo đề. Đề mới ở trạng thái **Nháp**.

**Independent Test**: Tải mẫu, tạo đề từ chính tệp mẫu (đã điền) → đề Nháp xuất hiện trong danh sách với đúng số câu.

1. **Given** tệp hợp lệ, **When** tạo đề, **Then** đề được lưu ở trạng thái Nháp cùng mondai, nhóm (đoạn văn), câu hỏi, ảnh đã tải.
2. **Given** tệp còn lỗi (phần thi sai, trùng số câu, đáp án ngoài số lựa chọn, thiếu ảnh khai báo...), **When** tạo đề, **Then** hệ thống trả **toàn bộ lỗi theo dòng**, **không lưu gì** (kể cả file ảnh đã chuyển).
3. **Given** tệp lớn hơn 5 MB hoặc không phải `.xlsx`, **Then** bị từ chối với thông báo rõ.
4. **Given** đề Nháp chưa có học viên làm, **When** nhập lại tệp, **Then** nội dung đề được thay; đề đã đăng/đã có người làm thì từ chối (409).

### User Story 2 — Học vụ rà lại, bổ sung file nghe và đăng đề (P1)

Học vụ mở trang chi tiết đề để xem trước toàn bộ đề kèm đáp án, sửa thông tin đề và từng câu, đổi/bỏ ảnh, tải **file nghe**, rồi **Đăng**; có thể **Ẩn** đề đã đăng.

1. **Given** đề có phần Nghe nhưng chưa có file nghe, **When** Đăng, **Then** từ chối (409) với thông báo thiếu file nghe.
2. **Given** đề không có câu nào, **When** Đăng, **Then** từ chối (409).
3. **Given** đề đã có học viên làm, **When** sửa đáp án đúng hoặc số lựa chọn, **Then** từ chối (409) — chỉ sửa được nội dung chữ; **When** đổi cấp độ, **Then** từ chối.
4. **Given** hai học vụ cùng sửa một đề, **When** gửi `version` cũ, **Then** báo xung đột (409), không ghi đè.
5. **Given** file nghe không phải MP3/M4A/WAV/OGG hoặc nội dung không khớp định dạng khai báo, **Then** từ chối (400); tối đa 200 MB; ảnh PNG/JPG/WEBP tối đa 5 MB và kiểm chữ ký tệp.
6. **Given** đề Nháp chưa từng đăng, **When** Xóa, **Then** xóa được; đề đã đăng hoặc đã có người làm thì từ chối, chỉ Ẩn.

### User Story 3 — Học viên luyện đề (P1)

Học viên chọn cấp độ, đề (chỉ đề **Đã đăng**), hình thức và phần thi rồi bắt đầu.

1. **Given** chọn "Làm bài mới" với một hay nhiều phần, **Then** bài gồm mọi câu của các phần đó theo thứ tự trong đề; hạn giờ = tổng số phút các phần đã chọn (0 phút → không tính giờ).
2. **[Chỉ backend, chưa có lối vào ở giao diện]** **Given** chọn "Làm lại câu sai", **Then** bài chỉ gồm câu của đề đó mà **lần trả lời đã nộp gần nhất** bị sai, **không tính giờ**; nếu chưa có câu sai thì báo 409 "hãy làm bài mới trước".
3. **Given** đang làm, **When** chọn đáp án hoặc gắn cờ, **Then** lưu ngay; trước khi nộp **không** trả đáp án, giải thích, lời thoại.
4. **Given** nộp bài hoặc quá hạn (cộng 120 giây trễ mạng) khi lưu đáp án/mở lại bài, **Then** hệ thống chấm và khóa bài; trả số câu đúng **từng phần** kèm đáp án, giải thích, lời thoại.
5. **Given** bài đã nộp, **When** gửi đáp án, **Then** 409 (không sửa được).
6. **Given** học viên khác mở bài của người này, **Then** 404 (không lộ tồn tại).
7. **Given** học viên chưa được gia sư thêm vào lớp, **Then** bị chặn như các công cụ học tập khác (403, mã khóa công cụ).
8. **Given** làm cả đề từ 2 phần trở lên, **Then** màn làm bài như thi thật: mỗi phần có đồng hồ riêng, nộp phần hoặc hết giờ thì khóa phần đó (N1/N2 gộp hai phần đầu); một phần hoặc làm lại câu sai thì chuyển phần tự do với một đồng hồ tổng. *(Phần đồng hồ theo phần do giao diện thực hiện — xem Assumptions.)*

### User Story 4 — Học viên xem lịch sử (P2)

Danh sách các lượt làm (mới nhất trước, phân trang): cấp độ, đề, phần thi, hình thức, số câu đúng/tổng, trạng thái nộp; mở lại bài đã nộp để xem đáp án. Trang hiển thị 10 lượt mỗi trang, số trang nằm trên địa chỉ (`?page=`). Bài chưa nộp hiện "Đang làm" kèm nút "Làm tiếp"; bài đã nộp hiện điểm và nút "Xem lại" (đã đối chiếu `practice-history.js`, 2026-11-22). Lượt `RANDOM` cũ (nếu có) vẫn xem lại được.

### Edge Cases

- Đề được Ẩn khi học viên đang làm dở: bài đang làm vẫn tiếp tục/nộp được; đề không còn hiện trong hộp chọn.
- Bắt đầu với đề không tồn tại, đã ẩn hoặc sai cấp độ → 404 "Đề không còn mở cho học viên".
- Không chọn phần thi / không chọn đề / cấp độ sai → 400.
- Đường dẫn file nghe/ảnh đã ký hết hạn → 403 "hãy tải lại trang"; ký bằng khóa cấu hình nên vẫn hợp lệ sau khi khởi động lại nếu có khóa.
- Tải file lên bị lỗi giữa chừng → không để lại tệp mồ côi (dọn file đã lưu khi giao dịch hủy).
- N1/N2: số phút Ngữ pháp – Đọc hiểu = 0 (đã gộp vào Từ vựng).

- **Đăng/Ẩn không kiểm phiên bản** (ghi 2026-11-22 từ mã): `POST /exams/{id}/publish` và `/hide` không nhận `version`, khác với sửa thông tin và sửa câu. Hai học vụ cùng thao tác thì không báo xung đột; kết quả là trạng thái của lệnh cuối cùng.
- **API cho phép Ẩn đề Nháp** (đề chưa đăng chuyển thẳng sang Ẩn); giao diện chỉ hiện nút Ẩn cho đề đã đăng.

## Requirements

### Functional Requirements

**Ngân hàng đề (Học vụ)**
- **FR-001**: Chỉ `ROLE_ACADEMIC_OFFICER` dùng được `/api/academic/practice/**`.
- **FR-002**: Cung cấp **tệp mẫu Excel** (`mau-de-luyen-thi.xlsx`) gồm sheet `De` (Tên đề, Cấp độ, Tháng thi `YYYY-MM`, Nguồn, Phút Từ vựng, Phút Ngữ pháp – Đọc hiểu, Phút Nghe) và `CauHoi` (16 cột: Phần thi, Mondai, Hướng dẫn mondai, Mã nhóm, Đoạn văn nhóm, Ảnh nhóm, Câu số, Câu hỏi, Lựa chọn 1–4, Đáp án, Giải thích, Lời thoại, Ảnh câu).
- **FR-003**: Kiểm tra toàn bộ tệp trước khi lưu và trả **mọi lỗi theo dòng**; còn lỗi thì không lưu gì. Quy tắc: tên đề bắt buộc ≤ 200 ký tự; cấp độ ∈ N1–N5; nguồn ≤ 300; tháng thi `YYYY-MM`; số phút 0–300 (trống → mặc định JLPT); phần thi ∈ {Từ vựng, Ngữ pháp – Đọc hiểu, Nghe}; Mondai 1–20; Câu số 1–200 và không trùng trong cùng mondai; 2–4 lựa chọn điền liền từ Lựa chọn 1; Đáp án là số thứ tự một lựa chọn; hướng dẫn mondai/đoạn văn nhóm nhất quán trong cùng mondai/nhóm; có đoạn văn/ảnh nhóm thì phải có Mã nhóm; cú pháp furigana/gạch chân hợp lệ; ảnh khai báo phải được tải lên.
- **FR-004**: Tệp Excel ≤ 5 MB; ảnh PNG/JPG/WEBP ≤ 5 MB kiểm chữ ký; file nghe MP3/M4A/WAV/OGG ≤ 200 MB, kiểm chữ ký, tải theo luồng (không multipart).
- **FR-005**: Đề có vòng đời **Nháp → Đã đăng ⇄ Ẩn**. Đăng cần ≥ 1 câu và (nếu có câu Nghe) đã có file nghe. Ẩn không xóa dữ liệu.
- **FR-006**: Xem danh sách (lọc theo cấp độ, trạng thái) và chi tiết/xem trước đầy đủ có đáp án.
- **FR-007**: Sửa thông tin đề (tên, cấp độ, tháng thi, nguồn, số phút) với kiểm **phiên bản** chống ghi đè; sửa từng câu (nội dung, lựa chọn, đáp án, giải thích, lời thoại) và đổi/bỏ ảnh câu hoặc ảnh đoạn đọc.
- **FR-008**: Đề đã có học viên làm: không đổi cấp độ, không đổi đáp án đúng/số lựa chọn, không nhập lại, không xóa.
- **FR-009**: Ghi người tạo (`created_by`) và thời điểm tạo/sửa/đăng. *(Chưa có nhật ký kiểm toán riêng.)*

**Luyện đề (Học viên)**
- **FR-010**: Chỉ `ROLE_LEARNER` dùng `/api/learner/practice/**` và phải qua quy tắc mở khóa công cụ học (đã có gia sư/lớp).
- **FR-011**: Hộp chọn chỉ liệt kê đề **Đã đăng**, theo cấp độ N5→N1, kèm số câu và số phút từng phần.
- **FR-012**: Bắt đầu bài: chỉ chế độ `EXAM`; sắp phần thi theo thứ tự cố định Từ vựng → Ngữ pháp – Đọc hiểu → Nghe; hạn giờ theo User Story 3.1; "làm lại câu sai" không tính giờ. *("Làm lại câu sai" chỉ có ở API, giao diện không gọi.)*
- **FR-013**: Lưu đáp án (1–4 hoặc bỏ trống) và cờ đánh dấu từng câu; chỉ chủ bài, chỉ khi chưa nộp/quá hạn.
- **FR-014**: Chấm điểm phía máy chủ khi nộp hoặc quá hạn; kết quả: tổng số câu đúng và số câu đúng/tổng **từng phần**.
- **FR-015**: Trước khi nộp không trả đáp án đúng, giải thích, lời thoại.
- **FR-016**: Lịch sử phân trang (`size` ≤ 50), chỉ của chính học viên.
- **FR-017**: Phát file nghe/ảnh qua đường dẫn **ký có thời hạn (6 giờ, `PracticeMediaTokens.TTL_SECONDS`)**; có kho đám mây thì chuyển hướng 302 tới liên kết ký của kho; chưa có thì phát từ máy chủ, hỗ trợ tua (HTTP Range).
- **FR-018**: Học viên bật/tắt furigana, hiển thị gạch chân theo cú pháp đánh dấu *(giao diện)*. Nội dung được **thoát HTML trước** rồi mới đổi `{漢字|かんじ}` thành thẻ `<ruby>` và `__từ__` thành `<u>`, nên chữ nhập từ Excel không chạy được mã (`richHtml` trong `practice-common.js`). Lựa chọn bật/tắt furigana nhớ ở trình duyệt. Dùng chung một bộ vẽ (`practice-render.js`) cho trang xem trước của học vụ và bài làm/kết quả của học viên.

### Key Entities

`practice_exams` (đề), `practice_files` (khóa file nghe/ảnh), `practice_mondai`, `practice_groups` (đoạn văn/ảnh dùng chung nhiều câu), `practice_questions`, `practice_attempts` (lượt làm), `practice_attempt_answers`. Chi tiết ở `data-model.md`.

## Success Criteria

- **SC-001**: Học vụ tạo được một đề N5 đầy đủ từ tệp mẫu rồi đăng trong ≤ 15 phút (không tính thời gian chép đề).
- **SC-002**: 100% tệp lỗi bị từ chối với danh sách lỗi theo dòng và không để lại dữ liệu/tệp mồ côi.
- **SC-003**: Không có đường nào trả đáp án/giải thích/lời thoại của bài chưa nộp.
- **SC-004**: Bài quá hạn được chấm đúng một lần và kết quả được giữ (không mất do lỗi giao dịch).
- **SC-005**: Học viên chỉ đọc/ghi được bài của chính mình (100% truy cập chéo trả 404).
- **SC-006**: Phần Nghe phát liền mạch và tua được trên trình duyệt phổ biến.

## Assumptions

- Dữ liệu đề do nhóm chép tay từ đề JLPT công khai; nhóm ghi nguồn trong báo cáo đồ án.
- Đồng hồ theo phần "như thi thật" (US3.8) do giao diện `practice-attempt` thực hiện và lưu trạng thái phần ở trình duyệt; máy chủ chỉ giữ **một** hạn giờ tổng cho cả bài (đã đối chiếu code, xem `tasks.md` T019).
- Chức năng nằm ngoài nhánh hỗ trợ học tập FE-08 nhưng dùng chung cổng mở khóa công cụ học. **Đã chốt 2026-11-22**: học viên chưa có lớp bị khóa Luyện đề (403), giữ như các công cụ học khác.
