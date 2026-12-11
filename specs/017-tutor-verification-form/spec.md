# Feature Specification: FE-17 — Biểu mẫu xác minh gia sư: chọn địa chỉ, đánh dấu trường bắt buộc, mục giấy tờ cố định

**Feature Branch**: `han` (thư mục đặc tả `specs/017-tutor-verification-form`)

**Created**: 2026-11-30

**Status**: Draft — làm theo yêu cầu người phụ trách (phiên 2026-11-30)

**Input**: Yêu cầu người phụ trách (Hân), 2026-11-30:
1. "Trong ô địa chỉ ở hồ sơ gia sư, cho gia sư chọn địa chỉ, không để tự nhập nữa. Chỉ có 1 field: đầu tiên chọn địa chỉ, ví dụ Hà Nội, sau khi chọn Hà Nội sẽ ra danh sách phường để chọn."
2. "Tất cả các field bắt buộc điền thì thêm một dấu sao đỏ."
3. "Phần giấy tờ xác minh: lúc nộp giấy tờ sẽ là các mục bắt buộc phải làm, không cần phải để chọn (loại giấy tờ) nữa."

**Nguồn nghiệp vụ**:

| Nguồn | Nội dung dùng |
| --- | --- |
| SRS UC 3.2, 3.3 (Tutor Verification: cập nhật thông tin, nộp hồ sơ) | Các trường thông tin xác minh, điều kiện nộp hồ sơ. |
| SRS GBR-38, GBR-45 | Nộp hồ sơ cần đủ thông tin bắt buộc, ít nhất một giấy tờ tùy thân và một chứng chỉ năng lực tiếng Nhật. |
| `specs/003-tutor-verification`, `specs/016-rejection-resubmit-cooldown` | Luồng xác minh, quy tắc giấy tờ, chế độ chỉ xem / chỉnh sửa, thời gian chờ nộp lại. |
| `frontend/js/vn-address-data.js` (có sẵn) | Danh mục 34 tỉnh / thành phố và 3.321 phường / xã sau sắp xếp 01/07/2025. |

## Phạm vi

**Trong phạm vi** (chỉ trang "Xác minh hồ sơ gia sư" `/tutor/verification` của gia sư):
- Ô **Địa chỉ** là **một ô duy nhất**: bấm ô → chọn tỉnh / thành phố → cùng ô chuyển sang danh sách phường / xã của tỉnh đó. Không còn ô gõ địa chỉ tự do.
- Dấu **\*** màu đỏ ở nhãn mọi trường bắt buộc khi nộp hồ sơ (không có dòng mô tả dưới tiêu đề "Thông tin xác minh").
- **Thông tin xác minh** nhập một lượt từ đầu tới cuối, không có nút "Lưu thay đổi"; thông tin được lưu cùng lúc bấm "Nộp hồ sơ".
- Mục **Giấy tờ xác minh**: mục bắt buộc cố định — "Căn cước công dân - mặt trước", "Căn cước công dân - mặt sau", "Chứng chỉ năng lực tiếng Nhật" (đều có dấu \*); giấy tờ không bắt buộc có ô chọn loại rồi tải lên.
- Bỏ khung "Hồ sơ còn thiếu" ở mục Nộp hồ sơ.
- Nộp hồ sơ bắt buộc có cả mặt trước và mặt sau CCCD (máy chủ kiểm tra ít nhất 2 giấy tờ tùy thân dùng được).

**Ngoài phạm vi**:
- Phía cán bộ học vụ (danh sách, chi tiết hồ sơ, sửa hồ sơ hộ): không đổi; địa chỉ vẫn hiển thị dạng chữ.
- Hồ sơ học viên, địa chỉ lớp học (FE-06): không đổi.
- Địa chỉ chi tiết (số nhà, tên đường): không thu thập (người phụ trách yêu cầu chỉ một trường chọn).
- Đổi định dạng tệp được nhận, dung lượng tối đa, quy tắc gỡ / thay giấy tờ khi đã phê duyệt (vẫn chỉ cần còn ít nhất một giấy tờ tùy thân).
  - Cập nhật 2026-12-10: nếu đề nghị gỡ có giấy tờ tùy thân thì sau khi gỡ phải còn đủ CCCD mặt trước + mặt sau (ít nhất 2 giấy tờ tùy thân, như điều kiện nộp hồ sơ); không gỡ giấy tờ tùy thân thì vẫn chỉ cần còn ít nhất một (hồ sơ duyệt trước FE-17 có thể chỉ có một tệp CCCD). MSG-108 đổi thành "Hồ sơ cần giữ đủ căn cước công dân (mặt trước và mặt sau) và ít nhất một chứng chỉ năng lực tiếng Nhật. Hãy tải lên giấy tờ thay thế trước khi gỡ."
- Thay đổi API, cơ sở dữ liệu.

## Clarifications

### Session 2026-11-30 (lần 2) — người phụ trách điều chỉnh, thay các quyết định tương ứng ở lần 1

Yêu cầu: "Thông tin xác minh không bấm lưu thay đổi nữa, cho nhập từ đầu đến cuối; bỏ phần mô tả dưới thông tin xác minh; căn cước công dân bắt buộc nộp cả mặt trước và mặt sau; giấy tờ không bắt buộc thì để ô field để chọn; phần nộp hồ sơ hiển thị các hồ sơ còn thiếu thì bỏ đi; địa chỉ chỉ ở chung 1 ô field."

- Q: Bỏ nút lưu thì lưu lúc nào? → A: Lưu khi bấm "Nộp hồ sơ" (đã có: lưu thông tin rồi mới nộp). Dữ liệu đang nhập không bị ghi đè khi trang tải lại sau thao tác giấy tờ; rời trang khi chưa nộp thì trình duyệt hỏi lại. Hồ sơ **đã phê duyệt** vẫn giữ nút "Lưu thay đổi" khi bấm "Chỉnh sửa hồ sơ xác minh" (không có bước nộp nên không có cách lưu khác).
- Q: Phân biệt mặt trước / mặt sau? → A: Hai mục riêng, mỗi mục một tệp, tên cố định "Căn cước công dân - mặt trước" / "- mặt sau" (loại `IDENTITY_DOCUMENT`). Máy chủ kiểm tra số lượng (≥ 2 giấy tờ tùy thân không bị từ chối, còn tệp), không dựa vào tên. Nhãn còn thiếu đổi thành "Căn cước công dân (mặt trước và mặt sau)".
- Q: Giấy tờ tùy thân tải trước FE-17 (tên khác)? → A: Hiện ở khung "Giấy tờ tùy thân đã tải trước đây", vẫn xem / gỡ được.
- Q: Không còn khung "Hồ sơ còn thiếu" thì báo thiếu thế nào? → A: Lỗi hiện dưới từng trường, mục giấy tờ hiện "Chưa tải lên", thông báo nổi nêu phần còn thiếu khi bấm nộp.

### Session 2026-11-30

### Session 2026-11-30

Người phụ trách yêu cầu không dừng lại hỏi; các điểm chưa nói rõ được quyết định theo nguyên tắc giữ chức năng hiện có:

- Q: "Chỉ có 1 field" nghĩa là gì? → A: Một trường "Địa chỉ" duy nhất trên biểu mẫu, bên trong có ô chọn tỉnh / thành phố; chọn xong tỉnh mới hiện ô chọn phường / xã. Không có ô gõ số nhà.
- Q: Lưu địa chỉ thế nào? → A: Ghép thành chuỗi "Phường / Xã, Tỉnh / Thành phố" (ví dụ "Phường Hai Bà Trưng, Thành phố Hà Nội") vào cột `address` hiện có. Không đổi API, không migration.
- Q: Hồ sơ cũ có địa chỉ gõ tự do? → A: Nhận ra được tỉnh và phường thì chọn sẵn; không nhận ra thì để trống ô chọn và hiện nhắc "Địa chỉ cũ: … Hãy chọn lại", không tự xóa địa chỉ cũ cho tới khi gia sư lưu.
- Q: "Các mục bắt buộc phải làm" gồm những gì? → A: Hai mục bắt buộc theo GBR-45: "Giấy tờ tùy thân" và "Chứng chỉ năng lực tiếng Nhật". Các loại không bắt buộc (bằng cấp, chứng chỉ sư phạm, giấy tờ khác) vẫn giữ, hiện thành mục cố định "không bắt buộc" để không mất chức năng tải thêm giấy tờ.
- Q: "Mục ảnh" có nghĩa chỉ nhận ảnh? → A: Giữ định dạng hiện tại (ảnh PNG / JPG hoặc PDF, tối đa 10MB) để không làm hỏng giấy tờ đã nộp và không đổi kiểm tra phía máy chủ.
- Q: Tên giấy tờ lấy từ đâu khi bỏ ô "Tên giấy tờ"? → A: Tự đặt theo tên mục (thêm số thứ tự nếu tải nhiều tệp cùng mục, ví dụ "Giấy tờ tùy thân (2)" cho mặt sau CCCD).
- Q: Chứng chỉ tiếng Nhật khác JLPT? → A: Tải trong mục "Chứng chỉ năng lực tiếng Nhật" (lưu loại JLPT); giấy tờ cũ thuộc loại "Chứng chỉ tiếng Nhật khác" hiện trong cùng mục và vẫn được tính đủ điều kiện như trước.

## User Scenarios & Testing

### User Story 1 — Chọn địa chỉ thay vì gõ (Priority: P1)

Gia sư mở biểu mẫu thông tin xác minh, bấm ô Địa chỉ, chọn "Hà Nội", sau đó chọn "Phường Hai Bà Trưng" trong danh sách phường của Hà Nội rồi lưu.

**Acceptance Scenarios**:
1. **Given** gia sư chưa có địa chỉ, **When** mở trang, **Then** trường Địa chỉ chỉ có ô chọn tỉnh / thành phố, chưa hiện ô phường / xã, không có ô gõ chữ.
2. **Given** đã chọn tỉnh, **When** mở ô phường / xã, **Then** chỉ hiện phường / xã của tỉnh đó và gõ được để tìm (không phân biệt dấu).
3. **Given** đã chọn tỉnh và phường, **When** bấm "Lưu thay đổi", **Then** địa chỉ lưu là "Phường Hai Bà Trưng, Thành phố Hà Nội"; tải lại trang vẫn chọn đúng tỉnh và phường.
4. **Given** đã chọn tỉnh nhưng chưa chọn phường, **When** lưu, **Then** báo "Vui lòng chọn phường / xã." dưới trường Địa chỉ và không gửi.
5. **Given** đổi sang tỉnh khác, **Then** phường đã chọn bị bỏ, danh sách phường đổi theo tỉnh mới.
6. **Given** hồ sơ cũ có địa chỉ gõ tự do không khớp danh mục, **When** mở trang, **Then** hiện nhắc địa chỉ cũ và yêu cầu chọn lại.
7. **Given** hồ sơ đang chờ thẩm định / chỉ xem, **Then** hai ô chọn bị khóa, vẫn thấy địa chỉ đã lưu.

### User Story 2 — Dấu sao đỏ ở trường bắt buộc (Priority: P1)

**Acceptance Scenarios**:
1. **Given** trang xác minh, **Then** nhãn Họ và tên, Số điện thoại, Ngày sinh, Địa chỉ, Trình độ JLPT cao nhất, Giới thiệu ngắn, hai mục giấy tờ bắt buộc và ô cam kết khi nộp có dấu \* đỏ; Số năm kinh nghiệm và các mục giấy tờ không bắt buộc không có.
2. Trang có dòng giải thích "Trường có dấu \* là bắt buộc khi nộp hồ sơ."

### User Story 3 — Mục giấy tờ cố định (Priority: P1)

**Acceptance Scenarios**:
1. **Given** trang xác minh đang sửa được, **Then** mục Giấy tờ xác minh hiện lần lượt: "Giấy tờ tùy thân \*", "Chứng chỉ năng lực tiếng Nhật \*", rồi nhóm "Không bắt buộc": "Bằng cấp", "Chứng chỉ sư phạm", "Giấy tờ khác"; không còn ô chọn loại giấy tờ và ô gõ tên giấy tờ.
2. **Given** mục chưa có tệp, **When** bấm "Tải lên" của mục và chọn tệp hợp lệ, **Then** giấy tờ được lưu đúng loại của mục, tên là tên mục, hiện ngay trong mục đó với trạng thái "Chờ thẩm định".
3. **Given** mục bắt buộc chưa có giấy tờ hợp lệ, **Then** mục hiện "Chưa tải lên"; có rồi thì hiện dấu đã đủ.
4. **Given** mục đã có tệp, **When** tải thêm, **Then** tên tự đánh số "(2)", "(3)".
5. Các thao tác hiện có trên từng giấy tờ (Xem, Thay tệp, Gỡ, đề nghị gỡ khi đã phê duyệt) giữ nguyên; bỏ ô đổi loại giấy tờ.
6. **Given** bấm "Tải lên ngay" ở danh sách "Hồ sơ còn thiếu", **Then** mở chọn tệp của đúng mục còn thiếu.
7. Tệp sai định dạng hoặc quá 10MB bị chặn với lời nhắn như hiện tại.

### Edge Cases

- Không tải được danh mục địa chỉ: ô chọn hiện "Không tải được danh sách, vui lòng tải lại trang", không gửi địa chỉ rỗng đè địa chỉ cũ.
- Hồ sơ đã phê duyệt đang chỉnh sửa: trường Địa chỉ mở được (thuộc thông tin liên hệ), lưu ngay như hiện tại.
- Giấy tờ bị "Không được chấp nhận" (FE-16) không tính đủ cho mục bắt buộc.
- Giấy tờ mất tệp không tính đủ.

## Requirements

### Functional Requirements

- **FR-001**: Trường Địa chỉ chỉ cho chọn từ danh mục tỉnh / thành phố rồi phường / xã; không có ô nhập chữ tự do.
- **FR-002**: Ô phường / xã chỉ hiện sau khi đã chọn tỉnh và chỉ liệt kê phường / xã của tỉnh đó; có ô tìm không phân biệt dấu.
- **FR-003**: Địa chỉ gửi lên API là chuỗi "Phường / Xã, Tỉnh / Thành phố" theo tên đầy đủ trong danh mục; bỏ trống cả hai thì gửi chuỗi rỗng (lưu nháp được như trước).
- **FR-004**: Chọn tỉnh mà chưa chọn phường thì chặn lưu / nộp với lỗi ở trường Địa chỉ.
- **FR-005**: Địa chỉ đã lưu được tách ngược để chọn sẵn; không khớp danh mục thì nhắc chọn lại.
- **FR-006**: Nhãn mọi trường bắt buộc khi nộp có dấu \* đỏ; có dòng chú thích ý nghĩa dấu \*.
- **FR-007**: Mục giấy tờ hiện danh sách mục cố định theo loại; hai mục bắt buộc đứng đầu có dấu \* và trạng thái đủ / chưa đủ.
- **FR-008**: Mỗi mục có nút tải lên riêng gửi đúng loại giấy tờ; tên giấy tờ tự đặt theo tên mục.
- **FR-009**: Bỏ ô chọn loại giấy tờ (cả khi tải lên và trên từng giấy tờ) và ô gõ tên giấy tờ.
- **FR-010**: Giữ nguyên các quy tắc hiện có: định dạng / dung lượng tệp, chế độ chỉ xem, quy tắc giấy tờ khi đã phê duyệt, yêu cầu cập nhật, thời gian chờ FE-16.
- **FR-011**: Lời nhắn thiếu địa chỉ khi nộp đổi thành "Vui lòng chọn địa chỉ." cho khớp cách nhập mới.

Điều chỉnh lần 2 (thay FR-002, FR-007, FR-008 ở các điểm mâu thuẫn):

- **FR-012**: Địa chỉ là một ô duy nhất; chọn tỉnh xong thì cùng ô chuyển sang danh sách phường / xã, có nút quay lại đổi tỉnh.
- **FR-013**: Hồ sơ chưa nộp / cần bổ sung / được nộp lại không có nút "Lưu thay đổi"; thông tin lưu khi nộp; dữ liệu đang nhập không bị ghi đè khi tải lại sau thao tác giấy tờ; rời trang khi còn thay đổi chưa nộp thì hỏi lại. Hồ sơ đã phê duyệt đang chỉnh sửa giữ nút lưu.
- **FR-014**: Mục bắt buộc: CCCD mặt trước, CCCD mặt sau (mỗi mục một tệp), chứng chỉ năng lực tiếng Nhật; giấy tờ không bắt buộc chọn loại (Bằng cấp, Chứng chỉ sư phạm, Giấy tờ khác) trong ô rồi tải lên.
- **FR-015**: Không hiển thị khung "Hồ sơ còn thiếu"; thiếu thì báo dưới trường, ở mục giấy tờ và bằng thông báo nổi.
- **FR-016**: Máy chủ chỉ cho nộp khi có ít nhất 2 giấy tờ tùy thân không bị từ chối và còn tệp; nhãn còn thiếu "Căn cước công dân (mặt trước và mặt sau)".
- **FR-017**: Bỏ dòng mô tả dưới tiêu đề "Thông tin xác minh".

### Key Entities

Không thêm thực thể. Dùng lại: hồ sơ gia sư (`tutors.address`), giấy tờ (`tutor_credentials`).

## Success Criteria

- **SC-001**: Gia sư hoàn tất trường Địa chỉ chỉ bằng thao tác chọn, không phải gõ.
- **SC-002**: 100% trường bắt buộc khi nộp có dấu \* đỏ.
- **SC-003**: Tải giấy tờ bắt buộc chỉ cần bấm "Tải lên" ở mục và chọn tệp (không còn bước chọn loại, gõ tên).
- **SC-004**: Toàn bộ test xác minh hiện có vẫn xanh.

## Assumptions

- Danh mục địa chỉ là `frontend/js/vn-address-data.js` của nhóm (đã dùng ở hồ sơ học viên); không thêm dữ liệu.
- Máy chủ không kiểm tra địa chỉ có thuộc danh mục hay không (danh mục chỉ có ở frontend); máy chủ giữ kiểm tra độ dài như cũ.

## Điều chỉnh lần 4 (2026-11-30) — Phương án A: chia bước + chế độ xem

Người phụ trách duyệt bản mẫu phương án A và yêu cầu: "Hồ sơ gia sư thì chỉ cho phép chỉnh sửa chuyên môn và giấy tờ xác minh thôi, làm theo phương án đó."

- **FR-018**: Hồ sơ sửa được (chưa nộp / cần bổ sung / bị từ chối đã hết thời gian chờ) hiện 3 bước: (1) Thông tin cá nhân + Chuyên môn, (2) Giấy tờ xác minh, (3) Xác nhận và nộp. "Tiếp tục" ở bước 1 kiểm tra trường bắt buộc rồi lưu thông tin; ở bước 2 kiểm tra đủ 3 mục bắt buộc; bước 3 hiện tóm tắt có nút "Sửa" về từng bước, ô cam kết, nút nộp.
- **FR-019**: Hồ sơ đang chờ thẩm định / đã phê duyệt / bị từ chối còn thời gian chờ hiện chế độ xem: khung trạng thái, Thông tin cá nhân, Chuyên môn, Giấy tờ dạng thẻ có ảnh thu nhỏ và nút "Xem".
- **FR-020**: Hồ sơ đã phê duyệt **chỉ sửa được Chuyên môn và Giấy tờ**: "Sửa" ở Chuyên môn sửa số năm kinh nghiệm, giới thiệu (lưu ngay); "Cập nhật giấy tờ" mở yêu cầu cập nhật (thêm / thay / đề nghị gỡ giấy tờ, đổi JLPT, ghi chú, gửi). Thông tin cá nhân (họ tên, ngày sinh, số điện thoại, địa chỉ) không sửa được.
- **FR-021**: Máy chủ: `PUT /api/tutor/verification` với hồ sơ đã phê duyệt chỉ lưu giới thiệu và số năm kinh nghiệm; bỏ qua họ tên, ngày sinh, số điện thoại, địa chỉ, JLPT gửi kèm.
- Phản hồi "cần bổ sung": giữ cách đơn giản — chỉ hiện nội dung phản hồi bằng chữ, không đánh dấu từng giấy tờ (bản mẫu A8 có đánh dấu, chưa có chức năng ở phía cán bộ học vụ).

## Điều chỉnh lần 5 (2026-11-30) — sau khi người phụ trách thử trên giao diện

Yêu cầu người phụ trách (theo thứ tự): trang cán bộ học vụ mở "Tất cả" khi không có đơn chờ, tab "Tất cả" lên đầu, danh sách mới nhất trước, đổi tên lựa chọn sắp xếp, thêm bộ lọc cho Duyệt bài đăng; trang dùng hết bề ngang; bỏ ô JLPT và ghi chú khỏi "Cập nhật giấy tờ", đổi JLPT ở khối Chuyên môn; giữ tiến trình các bước; tự lấy thông tin đã nhập ở Hồ sơ cá nhân.

- **FR-022** (thay một phần FR-020): Ở hồ sơ đã phê duyệt, khối **Chuyên môn → "Sửa"** gồm trình độ JLPT, số năm kinh nghiệm, giới thiệu. Kinh nghiệm / giới thiệu lưu ngay; đổi JLPT thì gửi yêu cầu cập nhật cho cán bộ học vụ thẩm định (khóa khi đang có yêu cầu chờ; trong lúc chờ hiện "đang chờ duyệt lên Nx"). Khung **"Cập nhật giấy tờ"** chỉ còn giấy tờ (thêm / thay / đề nghị gỡ) và tóm tắt — **không có ô JLPT và ghi chú**.
- **FR-023**: Vào lại trang khi hồ sơ đang làm dở thì mở đúng bước: bước 1 nếu thông tin chưa đủ, bước 2 nếu thiếu giấy tờ bắt buộc, bước 3 nếu đủ. *Sửa 2026-11-30*: ưu tiên bước gia sư đang đứng lúc rời trang (nhớ trên trình duyệt), chỉ lùi về bước thấp hơn khi dữ liệu không cho phép; chưa nhớ bước nào thì theo dữ liệu như trên.
- **FR-024**: Thông tin đã nhập ở trang Hồ sơ cá nhân (FE-02) được dùng sẵn ở bước 1 (cùng cột dữ liệu): địa chỉ lưu dạng "Tỉnh - Khu vực" được đọc và chọn sẵn tỉnh / phường; hồ sơ gia sư chưa có số điện thoại thì hiện số của tài khoản. Ngày sinh vẫn nhập ở trang xác minh.
- **FR-025**: Trang cán bộ học vụ "Hồ sơ xác thực gia sư" và "Duyệt bài đăng": tab "Tất cả" đứng đầu; khi mở trang mà không còn đơn chờ thì chọn "Tất cả" (còn đơn chờ thì giữ tab chờ duyệt; mở kèm `?status=` thì theo đường dẫn); danh sách mặc định mới nhất trước, lựa chọn "Mới nhất / Cũ nhất"; Duyệt bài đăng có thêm bộ lọc trình độ JLPT của gia sư và khoảng "Ngày gửi".
- **FR-026**: Trang Hồ sơ gia sư dùng hết bề ngang như các trang khác của khu gia sư.
- **FR-027** (*2026-12-01*): Kiểm tra trùng ở hồ sơ xác minh. (a) **Số điện thoại**: máy chủ kiểm tra định dạng (10 chữ số, bắt đầu bằng 0 — API đã chặn từ trước bằng @Pattern; tầng dịch vụ kiểm tra thêm khi được gọi trực tiếp; sai → "Số điện thoại không hợp lệ (ví dụ 0912345678).") và chặn số đã là SĐT tài khoản khác (`users.phone`, quy tắc chung `PhoneNumbers`) hoặc đã nằm trong hồ sơ xác minh của gia sư khác (`tutors.phone`), so theo số đã chuẩn hóa ("+84 905 123 456" = "0905123456"); trùng → "Số điện thoại này đã được liên kết với một tài khoản khác trong hệ thống." dưới ô, không lưu. Kiểm tra cả khi lưu bước 1 và khi nộp (nộp bị chặn thì quay về bước 1). Họ tên, ngày sinh, địa chỉ, JLPT, kinh nghiệm, giới thiệu không kiểm tra trùng. (b) **Tệp giấy tờ trùng nhau** trong cùng hồ sơ: trình duyệt so mã SHA-256 nội dung tệp vừa chọn với các giấy tờ đang có (khi tải lên và khi thay tệp, không so với chính giấy tờ được thay); CCCD mặt sau trùng mặt trước → "Ảnh mặt sau trùng với ảnh mặt trước…", trùng giấy tờ khác → "Tệp này trùng với giấy tờ "<tên>" đã tải lên…". Không đổi DB.
- **FR-028** (*2026-12-01*): Kiểm tra hợp lý thông tin bước 1 (máy chủ khi lưu và khi nộp; trình duyệt khi bấm "Tiếp tục" và khi lưu Chuyên môn của hồ sơ đã phê duyệt). (a) **Họ tên** chỉ gồm chữ cái (có dấu) và khoảng trắng → sai báo "Họ tên chỉ gồm chữ cái và khoảng trắng." (b) **Ngày sinh** tối đa 80 tuổi → sai báo "Ngày sinh không hợp lệ. Gia sư tối đa 80 tuổi." (c) **Số năm kinh nghiệm** không vượt quá tuổi − 18 (vd 25 tuổi tối đa 7 năm) → sai báo "Số năm kinh nghiệm không được vượt quá số năm kể từ khi đủ 18 tuổi (tối đa N năm)." dưới ô; chưa có ngày sinh thì chưa kiểm tra.
