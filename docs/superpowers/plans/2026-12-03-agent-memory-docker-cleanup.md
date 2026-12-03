# Dọn dẹp Docker cũ & dịch vụ `agent-memory` (8081) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (native execution selected) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Xóa bỏ hoàn toàn cấu hình Docker cũ (`docker-compose.yml`), submodule `backend/services/agent-memory`, và mọi tham chiếu cổng `8081`, đồng thời chuyển luồng `/memory/` ở frontend và dev proxy đi thẳng về Spring Boot Backend (`8085`) lưu vào bảng `learner_agent_memories` trên Supabase.

**Architecture:** Frontend và các dev proxy (`frontend/server.js`, `frontend/start-server.ps1`) chuyển trực tiếp mọi request `/memory/*` và `/agent-memory/*` tới `AgentMemoryController` trên backend `8085`, loại bỏ hoàn toàn bước thử cổng `8081` và JSON fallback giả. Backend gỡ bỏ thuộc tính `app.agent-memory.base-url` không sử dụng; các tài liệu quy tắc sống giữ nguyên khối bất biến đầu file và cập nhật đúng kiến trúc Supabase hiện tại.

**Tech Stack:** Spring Boot (`application.properties`), Node.js (`frontend/server.js`), PowerShell (`frontend/start-server.ps1`), Vanilla ES6+ JS, Git submodule config, Markdown docs.

**Spec:** `docs/superpowers/specs/2026-12-03-agent-memory-docker-cleanup-design.md`

## Global Constraints

- Không xóa hoặc sửa nội dung khối cảnh báo bất biến ở đầu `.specify/memory/constitution.md` và `.agents/AGENTS.md`.
- Không sửa `OperationsDevLoginTest.java`, `scripts/start-admin-dev.ps1`, hoặc các thư mục tài liệu lịch sử dưới `specs/` và `docs/guidelines/`.
- Không để lại JSON giả hoặc phản hồi 200 OK giả ở `frontend/start-server.ps1`; lỗi kết nối phải trả HTTP error thực tế (502/500) giống luồng `/api/`.
- Giữ định dạng UTF-8 không BOM cho mọi file mã nguồn và Markdown.

## Review Focus

- `frontend/start-server.ps1` khi proxy `/memory/append` và `/agent-memory/append` tới `$BackendUrl` phải bỏ tiền tố `/agent-memory` (giữ `/memory/...`), truyền `Authorization` header và cookie xác thực để `AgentMemoryController` không trả `401`.
- `frontend/server.js` khi nhận `/agent-memory/append` phải rewrite thành `/memory/append` trước khi forward về `BACKEND_PORT` (`8085`).
- `frontend/js/api/apiClient.js` (`apiClient.memory.append`) phải gửi kèm `this.getAuthHeaders()` (chứa `Authorization` Bearer nếu có) thay vì chỉ `Content-Type`.
- `.gitmodules` sau khi gỡ `backend/services/agent-memory` vẫn giữ nguyên toàn bộ 5 submodule còn lại (`kanjivg`, `impeccable`, `taste-skill`, `graphify`, `ponytail`) và git index không còn gitlink `backend/services/agent-memory`.
- Không sửa nhầm hoặc chạy `DROP`/`TRUNCATE` DB; chỉ kiểm tra cú pháp và tìm kiếm tĩnh.

---

### Task 1: Xóa `docker-compose.yml`, gỡ submodule `backend/services/agent-memory` và dọn cấu hình Postman / Spring Boot

**Files:**
- Delete: `docker-compose.yml`
- Modify: `.gitmodules:4-6`
- Modify: `.postman/resources.yaml:8-12`
- Modify: `backend/src/main/resources/application.properties:47-49`

**Interfaces:**
- Produces: Git index và `.gitmodules` không còn `backend/services/agent-memory`; `application.properties` không còn `app.agent-memory.base-url`.

- [ ] **Step 1: Gỡ submodule `backend/services/agent-memory` khỏi git index và xóa `docker-compose.yml`**
  Chạy `git rm -f --cached backend/services/agent-memory`, `git rm -f docker-compose.yml` (hoặc xóa file + `git rm`), xóa thư mục rỗng `backend/services` nếu trống.
- [ ] **Step 2: Cập nhật `.gitmodules` và `.postman/resources.yaml`**
  Xóa block `[submodule "services/agent-memory"]` (3 dòng) khỏi `.gitmodules`; xóa 2 dòng OpenAPI dưới `specs:` trong `.postman/resources.yaml` (đặt `specs: []`).
- [ ] **Step 3: Xóa cấu hình `app.agent-memory.base-url` trong `backend/src/main/resources/application.properties`**
  Xóa dòng `# 5. CAU HINH AGENT MEMORY ...` và `app.agent-memory.base-url=http://localhost:8081`.
- [ ] **Step 4: Kiểm tra trạng thái git & tìm kiếm tham chiếu**
  Chạy `git status --short` và `git submodule status` để xác nhận không còn submodule `backend/services/agent-memory` và `docker-compose.yml` ở trạng thái deleted.

---

### Task 2: Chuyển proxy dev server & client frontend đi thẳng tới Backend `8085`

**Files:**
- Modify: `frontend/server.js:5-10, 192-234`
- Modify: `frontend/start-server.ps1:308-344`
- Modify: `frontend/js/api/agentMemory.js:1-15, 45-52`
- Modify: `frontend/js/api/apiClient.js:10-18, 155-189`
- Modify: `frontend/pages/ai-writing/ai-writing.js:374`

**Interfaces:**
- Consumes: Spring Boot endpoint `POST /memory/append` tại `localhost:8085` (`AgentMemoryController.java`).
- Produces: `/memory/*` và `/agent-memory/*` trên cả Node server (`server.js`) và PowerShell server (`start-server.ps1`) chuyển tiếp thẳng về `localhost:8085` kèm headers xác thực, không trả fake 200 OK.

- [ ] **Step 1: Cập nhật `frontend/server.js`**
  Xóa hằng số `AGENT_MEMORY_PORT`; gộp nhánh `/memory/` và `/agent-memory/` để chuẩn hóa path (bỏ `/agent-memory` nếu có) và forward thẳng tới `BACKEND_PORT` (`8085`), trả `502` nếu backend `8085` không phản hồi.
- [ ] **Step 2: Cập nhật `frontend/start-server.ps1`**
  Xóa block `1c. Proxy Agent Memory Service (Port 8081)` kèm `$jsonFallback` fake `200 OK`; xử lý `$pathPart.StartsWith("/memory/") -or $pathPart.StartsWith("/agent-memory/")` bằng cách chuẩn hóa `$upstreamUrl` (bỏ `/agent-memory` nếu có) và đi chung qua nhánh proxy `$BackendUrl` (`8085`) có copy toàn bộ headers & cookies.
- [ ] **Step 3: Cập nhật `frontend/js/api/agentMemory.js`, `frontend/js/api/apiClient.js` và `frontend/pages/ai-writing/ai-writing.js`**
  Đổi `AGENT_MEMORY_PORT = 8081` -> fallback trực tiếp sang `http://localhost:8085/memory`; thêm `this.getAuthHeaders()` cho `apiClient.memory.append`; sửa comment/log còn nhắc `8081` hoặc `TencentDB Agent Memory`.
- [ ] **Step 4: Kiểm tra cú pháp JS/PowerShell**
  Chạy PowerShell Parser (`[System.Management.Automation.Language.Parser]::ParseFile`) kiểm tra `frontend/start-server.ps1` không lỗi cú pháp, và kiểm tra cân bằng dấu ngoặc + không còn chuỗi `8081` trong `frontend/`.

---

### Task 3: Cập nhật tài liệu quy tắc sống & kiểm chứng tổng thể

**Files:**
- Modify: `backend/BACKEND_RULES.md:209`
- Modify: `.specify/memory/constitution.md:74`
- Modify: `.agents/AGENTS.md:95-97`

**Interfaces:**
- Produces: Các tài liệu quy tắc phản ánh đúng kiến trúc `AgentMemoryController` (`/memory/append`, bảng `learner_agent_memories` trên PostgreSQL/Supabase) và không còn nhắc cổng `8081` hay submodule đã xóa.

- [ ] **Step 1: Cập nhật 3 tài liệu quy tắc**
  Cập nhật `backend/BACKEND_RULES.md:209`, `.specify/memory/constitution.md:74` (giữ nguyên vẹn phần comment & nguyên tắc đầu file), và `.agents/AGENTS.md:95-97` (gỡ `docker-compose.yml` và `backend/services/agent-memory`).
- [ ] **Step 2: Quét toàn bộ repo kiểm tra dư âm `8081` / `MemoryCore` / `agent-memory` / `docker-compose.yml`**
  Chạy `Select-String` xác nhận không còn tham chiếu chạy thật nào (trừ `specs/`, `docs/guidelines/`, `vocabularies_seed.sql` chứa mã kanji `1380810`, và các file `docs/superpowers/*` vừa tạo).
- [ ] **Step 3: Kiểm thử backend (nếu JDK/Maven chạy được) hoặc kiểm tra git diff**
  Thử chạy `.\mvnw.cmd test -Dtest=OperationsDevLoginTest,Pr20SecurityRegressionTest`; báo rõ kết quả thực tế.
