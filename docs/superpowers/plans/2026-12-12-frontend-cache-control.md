# Frontend Cache-Control Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Đổi `Cache-Control` của `.js`, `.mjs`, `.css` trong `frontend/server.js` về `'no-cache'` để trình duyệt luôn xác thực bằng `ETag`, đồng thời giữ `'public, max-age=604800'` cho ảnh/font.

**Architecture:** Tách logic tính `Cache-Control` thành hàm thuần `getCacheControl(servedExt)` trong `frontend/server.js` (và chỉ gọi `server.listen` khi `require.main === module` để test có thể import trực tiếp hoặc kiểm tra HTTP). Giữ nguyên cơ chế `ETag` (`304 Not Modified`) và `gzipCache`.

**Tech Stack:** Node.js (`http`, `node:test`, `node:assert/strict`)

**Spec:** `docs/superpowers/specs/2026-12-12-frontend-cache-control-design.md`

## Global Constraints

- Không đổi `LONG_CACHE` (`.png`, `.jpg`, `.jpeg`, `.webp`, `.ico`, `.woff`, `.woff2`, `.ttf` vẫn trả `'public, max-age=604800'`).
- Giữ nguyên cơ chế `ETag` (`W/"<size>-<mtimeMs>"`), `304 Not Modified` khi khớp `If-None-Match`, và `gzipCache`.
- Không sửa các file HTML/JS trang con hay thêm bundler.

## Review Focus

- File `.js`, `.mjs`, `.css` phải trả `Cache-Control: no-cache` (kể cả viết hoa phần mở rộng đã được `.toLowerCase()` trước đó).
- File `.html` và các định dạng khác không nằm trong `LONG_CACHE` vẫn trả `Cache-Control: no-cache`.
- Ảnh và font trong `LONG_CACHE` vẫn trả `Cache-Control: public, max-age=604800`.
- Request có `If-None-Match` khớp `ETag` vẫn trả `304` kèm `Cache-Control` đúng và body rỗng.
- Chạy `node server.js` trực tiếp vẫn listen đúng `PORT` như cũ (`require.main === module`).

---

### Task 1: Cập nhật `Cache-Control` cho JS/CSS trong `frontend/server.js`

**Files:**
- Modify: `frontend/server.js:6-8,320-326,360-365`
- Test: `frontend/tests/server-cache.test.js`

**Interfaces:**
- Produces: `getCacheControl(servedExt: string): string` exported from `frontend/server.js`

- [ ] **Step 1: Write the failing test**

Tạo `frontend/tests/server-cache.test.js`:

```js
import test from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { getCacheControl } = require('../server.js');

test('JS, MJS, CSS và HTML trả về no-cache để luôn hỏi lại bằng ETag', () => {
  assert.equal(getCacheControl('.js'), 'no-cache');
  assert.equal(getCacheControl('.mjs'), 'no-cache');
  assert.equal(getCacheControl('.css'), 'no-cache');
  assert.equal(getCacheControl('.html'), 'no-cache');
});

test('Ảnh và font trong LONG_CACHE vẫn giữ cache 1 tuần', () => {
  for (const ext of ['.png', '.jpg', '.jpeg', '.webp', '.ico', '.woff', '.woff2', '.ttf']) {
    assert.equal(getCacheControl(ext), 'public, max-age=604800');
  }
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `node --test tests/server-cache.test.js` (trong `frontend/`)
Expected: FAIL với `getCacheControl is not a function` (và/hoặc `server.listen` chạy khi import nếu chưa bọc `require.main === module`).

- [ ] **Step 3: Implement `getCacheControl(servedExt)` và cập nhật `frontend/server.js`**

- Thêm hàm `getCacheControl(servedExt)`: trả `'public, max-age=604800'` nếu `LONG_CACHE.has(servedExt)`, ngược lại trả `'no-cache'`.
- Thay biểu thức `cacheControl` ở dòng 321–325 bằng `const cacheControl = getCacheControl(servedExt);`.
- Cập nhật comment dòng 6 cho khớp (`ảnh/font cache 1 tuần`).
- Bọc `server.listen(...)` trong `if (require.main === module)` và `module.exports = { getCacheControl };`.

- [ ] **Step 4: Run test to verify it passes**

Run: `node --test tests/server-cache.test.js` (trong `frontend/`)
Expected: PASS (2/2 tests).

- [ ] **Step 5: Commit**

```bash
git add frontend/server.js frontend/tests/server-cache.test.js docs/superpowers/specs/2026-12-12-frontend-cache-control-design.md docs/superpowers/plans/2026-12-12-frontend-cache-control.md
git commit -m "fix(frontend): return no-cache for JS/CSS so browsers revalidate via ETag"
```
