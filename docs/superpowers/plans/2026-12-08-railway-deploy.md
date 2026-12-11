# KizunaTutor Railway Deploy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Đóng gói KizunaTutor (Spring Boot backend + Node.js frontend) thành 1 Docker image sẵn sàng deploy lên Railway qua `https://railway.com/new`.

**Architecture:** Multi-stage `Dockerfile` ở root repo: stage `builder` dùng `maven:3.9-eclipse-temurin-17` build `backend` JAR; stage `runtime` dùng `eclipse-temurin:17-jre-jammy` + Node.js 20 LTS chạy Spring Boot (`8085`) và `frontend/server.js` (`$PORT`) thông qua `docker-entrypoint.sh`. Kèm `.dockerignore` và `railway.json` (`DOCKERFILE` builder).

**Tech Stack:** Docker, Maven, Java 17 (Spring Boot 3.3.4), Node.js 20, Railway.

**Spec:** [2026-12-08-railway-deploy-design.md](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/docs/superpowers/specs/2026-12-08-railway-deploy-design.md)

## Global Constraints
- Không sửa logic proxy `127.0.0.1:8085` trong `frontend/server.js`.
- Không tạo PostgreSQL mới trên Railway; dùng `DB_URL` trỏ Supabase từ biến môi trường Railway.
- Không deploy VOICEVOX lên Railway (frontend dùng fallback Web Speech API).
- Không commit `.env` hay secret vào Git hoặc Docker image.
- `frontend/server.js` phải nghe `$PORT` do Railway cấp; `backend` chạy nội bộ ở `8085`.

## Review Focus
- Windows CRLF trong `docker-entrypoint.sh` gây lỗi `no such file or directory` trên Linux container -> chuẩn hóa LF trong `Dockerfile`.
- Backend crash do thiếu env (`DB_URL`, `JWT_SECRET`) nhưng Node.js vẫn chạy và trả 502 -> `docker-entrypoint.sh` phải theo dõi tiến trình backend và thoát lỗi nếu backend chết.
- Hardcode `PORT=3000` trong `Dockerfile` ghi đè `$PORT` của Railway -> không đặt `ENV PORT` cố định.
- Build Maven multi-module thất bại nếu chỉ copy `backend/pom.xml` mà thiếu root `pom.xml` -> copy cả root `pom.xml` và build với `-pl backend -am`.
- `GOOGLE_REDIRECT_URI` / `VNPAY_RETURN_URL` mặc định trỏ `localhost:3000` -> ghi rõ trong hướng dẫn biến môi trường Railway.

---

### Task 1: Tạo `.dockerignore`, `docker-entrypoint.sh` và `Dockerfile`

**Files:**
- Create: `c:\Users\Vuh26\Desktop\dev\KizunaTutor\.dockerignore`
- Create: `c:\Users\Vuh26\Desktop\dev\KizunaTutor\docker-entrypoint.sh`
- Create: `c:\Users\Vuh26\Desktop\dev\KizunaTutor\Dockerfile`

**Interfaces:**
- Consumes: root `pom.xml`, `backend/pom.xml`, `backend/src/**`, `frontend/**`.
- Produces: Docker image với `/app/backend.jar`, `/app/frontend/server.js`, và `/app/docker-entrypoint.sh` khởi động backend (`8085`) + frontend (`$PORT`).

- [ ] **Step 1: Tạo `.dockerignore`**

Loại trừ `.git`, `.env`, `.env.*`, `backend/target`, `frontend/node_modules`, `kizuna-data`, `docs`, `specs`, `.specify`, `.postman`, `postman`, `scratch`, `*.log` để build nhanh và không lộ secret.

- [ ] **Step 2: Tạo `docker-entrypoint.sh`**

Viết script `/bin/sh`:
- Chạy `java ${JAVA_OPTS:--Xmx512m} -jar /app/backend.jar &` và lưu `BACKEND_PID`.
- Trap `TERM` và `INT` để dừng sạch cả backend và frontend.
- Chạy `node /app/frontend/server.js &` và lưu `FRONTEND_PID`.
- Chờ nếu một trong hai tiến trình thoát (`wait -n` hoặc vòng kiểm tra `kill -0`) thì dừng tiến trình còn lại và exit với mã lỗi tương ứng.

- [ ] **Step 3: Tạo multi-stage `Dockerfile`**

- Stage `builder` (`maven:3.9-eclipse-temurin-17`):
  - `WORKDIR /build`
  - Copy `pom.xml` và `backend/pom.xml`, chạy `mvn -B -pl backend -am dependency:go-offline` (cache dependencies).
  - Copy `backend/src` và chạy `mvn -B -pl backend -am package -DskipTests`.
- Stage `runtime` (`eclipse-temurin:17-jre-jammy`):
  - Cài Node.js 20 LTS (`nodejs`) và `curl`.
  - `WORKDIR /app`
  - Copy `/build/backend/target/kizuna-backend-*.jar` thành `/app/backend.jar`.
  - Copy `frontend/` thành `/app/frontend/` (cài `npm ci --omit=dev` nếu có `package-lock.json`, hoặc `npm install --omit=dev`).
  - Copy `docker-entrypoint.sh` thành `/app/docker-entrypoint.sh`, chạy `sed -i 's/\r$//' /app/docker-entrypoint.sh && chmod +x /app/docker-entrypoint.sh`.
  - Không set `ENV PORT`; đặt `ENV BACKEND_PORT=8085`.
  - `EXPOSE 3000`
  - `ENTRYPOINT ["/app/docker-entrypoint.sh"]`

- [ ] **Step 4: Kiểm tra cú pháp / build thử**

Chạy: `docker build -t kizuna-tutor:railway-test .` (nếu máy có Docker daemon đang chạy; nếu không có Docker daemon thì kiểm tra `sh -n docker-entrypoint.sh` / kiểm tra file tồn tại đầy đủ).
Expected: Build thành công không lỗi (hoặc pass syntax check nếu không có Docker).

- [ ] **Step 5: Commit**

```bash
git add .dockerignore docker-entrypoint.sh Dockerfile
git commit -m "chore(deploy): add multi-stage Dockerfile and entrypoint for Railway"
```

---

### Task 2: Tạo `railway.json` và kiểm tra sẵn sàng deploy

**Files:**
- Create: `c:\Users\Vuh26\Desktop\dev\KizunaTutor\railway.json`

**Interfaces:**
- Consumes: `Dockerfile` từ Task 1.
- Produces: Cấu hình `railway.json` cho `https://railway.com/new` và checklist biến môi trường.

- [ ] **Step 1: Tạo `railway.json`**

Nội dung JSON khai báo:
- `$schema`: `"https://railway.com/railway.schema.json"`
- `build.builder`: `"DOCKERFILE"`
- `build.dockerfilePath`: `"Dockerfile"`
- `deploy.restartPolicyType`: `"ON_FAILURE"`
- `deploy.restartPolicyMaxRetries`: `5`

- [ ] **Step 2: Validate JSON**

Chạy PowerShell / Node để parse `railway.json`:
`node -e "JSON.parse(require('fs').readFileSync('railway.json','utf8')); console.log('VALID')"`
Expected: `VALID`

- [ ] **Step 3: Commit**

```bash
git add railway.json
git commit -m "chore(deploy): add railway.json Dockerfile config"
```
