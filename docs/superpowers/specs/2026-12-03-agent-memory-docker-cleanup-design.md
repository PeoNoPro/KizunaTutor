# Thiết kế: Dọn dẹp triệt để cấu hình Docker cũ và dịch vụ `agent-memory` (cổng `8081`)

**Ngày**: 2026-12-03  
**Trạng thái**: Chờ phê duyệt

---

## 1. Mục tiêu & Lý do
- Loại bỏ hoàn toàn dấu vết kiến trúc cũ (22/10) dùng Docker (`kizuna-postgres`, microservice `agent-memory` ở cổng `8081` và submodule `backend/services/agent-memory`) khi dự án đã chuyển hẳn sang **PostgreSQL trên Supabase** và endpoint `AgentMemoryController` (`/memory/append` trên backend `8085`).
- Sửa lỗi đường truyền ở frontend/proxy để yêu cầu `/memory/append` không bị chờ timeout ở cổng chết `8081` hay bị trả phản hồi giả từ `start-server.ps1`, mà đi thẳng về `AgentMemoryController` (`8085`) để lưu vào bảng `learner_agent_memories` trên Supabase.

## 2. Phương án đã cân nhắc & lựa chọn
1. **Phương án 1 (Đã chọn — Khuyến nghị)**: Xóa `docker-compose.yml`, gỡ submodule `backend/services/agent-memory` (và tham chiếu trong `.postman/resources.yaml`), xóa cấu hình `8081` ở `application.properties`, sửa proxy `frontend/server.js`, `frontend/start-server.ps1` và client JS (`agentMemory.js`, `apiClient.js`) gọi thẳng backend `8085`, đồng thời cập nhật các tài liệu quy tắc sống (`BACKEND_RULES.md`, `.specify/memory/constitution.md`, `.agents/AGENTS.md`). *Đánh đổi*: Không còn file compose mẫu nếu ai muốn dựng lại Postgres bằng Docker sau này, nhưng đồng bộ sạch 100% theo Supabase.
2. **Phương án 2 (Không chọn)**: Chỉ xóa phần `agent-memory` (`8081` + submodule) nhưng giữ lại service `kizuna-postgres` trong `docker-compose.yml` để chạy DB test cục bộ. *Lý do không chọn*: Người dùng yêu cầu dọn dẹp triệt để phần Docker thừa của nhóm cũ.

## 3. Phạm vi thay đổi chi tiết

### Xóa / Gỡ bỏ
- Xóa [docker-compose.yml](../../../docker-compose.yml).
- Gỡ submodule `backend/services/agent-memory` khỏi [.gitmodules](../../../.gitmodules) và git index (`git rm --cached`), bỏ hai đường dẫn OpenAPI của submodule trong [.postman/resources.yaml](../../../.postman/resources.yaml).
- Xóa khối `# 5. CAU HINH AGENT MEMORY` (`app.agent-memory.base-url=http://localhost:8081`) trong [backend/src/main/resources/application.properties](../../../backend/src/main/resources/application.properties).

### Sửa luồng Frontend & Proxy về `8085`
- [frontend/server.js](../../../frontend/server.js): Gỡ `AGENT_MEMORY_PORT` (`8081`); chuyển `/memory/` và `/agent-memory/` đi thẳng tới `BACKEND_PORT` (`8085`), bỏ bước thử cổng `8081` trước.
- [frontend/start-server.ps1](../../../frontend/start-server.ps1): Gỡ phần proxy tới `http://localhost:8081` kèm JSON fallback giả `200 OK`; gộp `/memory/` và `/agent-memory/` (chuẩn hóa bỏ tiền tố `/agent-memory`) đi qua luồng proxy chung tới `$BackendUrl` (`8085`) có truyền đầy đủ header/cookie xác thực.
- [frontend/js/api/agentMemory.js](../../../frontend/js/api/agentMemory.js) & [frontend/js/api/apiClient.js](../../../frontend/js/api/apiClient.js) & comment ở [frontend/pages/ai-writing/ai-writing.js](../../../frontend/pages/ai-writing/ai-writing.js): Đổi endpoint fallback trực tiếp từ `http://localhost:8081/memory` sang `http://localhost:8085/memory` (khi chạy port `3000` vẫn đi qua `/memory`), bỏ các ghi chú/log cũ về cổng `8081`.

### Cập nhật Tài liệu Quy tắc Sống
- [backend/BACKEND_RULES.md](../../../backend/BACKEND_RULES.md) (mục `8.5`): Ghi nhận bộ nhớ AI lưu qua `AgentMemoryController` (`/memory/**`) vào bảng `learner_agent_memories` trên PostgreSQL chính (Supabase), bỏ nhắc cổng `8081`.
- [.specify/memory/constitution.md](../../../.specify/memory/constitution.md) (mục `Kiến trúc và ràng buộc kỹ thuật`): Giữ nguyên vẹn khối quy tắc bất biến ở đầu file; sửa dòng 74 phản ánh `AgentMemoryController` lưu trực tiếp trên `learner_agent_memories` (Supabase).
- [.agents/AGENTS.md](../../../.agents/AGENTS.md): Giữ nguyên khối bất biến đầu file; gỡ `docker-compose.yml` và `backend/services/agent-memory` khỏi hai gạch đầu dòng ràng buộc tương ứng.

## 4. Ngoài phạm vi (Giữ nguyên có chủ đích)
- Giữ [OperationsDevLoginTest.java](../../../backend/src/test/java/com/kizuna/features/admin/OperationsDevLoginTest.java) (chuỗi `jdbc:postgresql://127.0.0.1/kizuna_db` là unit test kiểm tra bảo mật DB, không kết nối mạng).
- Giữ [scripts/start-admin-dev.ps1](../../../scripts/start-admin-dev.ps1) (dùng PostgreSQL cục bộ ở cổng `5433`, không dùng Docker).
- Không sửa các tài liệu lịch sử dưới `specs/` hoặc `docs/guidelines/`.

## 5. Kiểm chứng sau thực hiện
- Tìm kiếm toàn repo không còn tham chiếu chạy thật tới `8081`, `MemoryCore`, hay `docker-compose.yml` (ngoại trừ `specs/`/`docs/guidelines/` lịch sử).
- Biên dịch backend (`.\mvnw.cmd test-compile`) và chạy `OperationsDevLoginTest` / `Pr20SecurityRegressionTest` (nếu Maven + JDK sẵn sàng) + kiểm tra cú pháp PowerShell/JS và test git submodule state.
