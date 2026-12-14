import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { showFloatingAuthAlert, hideFloatingAuthAlert } from '../js/auth-alert.js';

function createMockDom() {
  const elements = new Map();
  function makeEl(tag, id = '') {
    const classSet = new Set();
    const listeners = {};
    const el = {
      tagName: tag.toUpperCase(),
      id,
      _text: '',
      children: [],
      className: '',
      attributes: {},
      classList: {
        add: (...c) => c.forEach((x) => classSet.add(x)),
        remove: (...c) => c.forEach((x) => classSet.delete(x)),
        contains: (c) => classSet.has(c)
      },
      setAttribute: (k, v) => { el.attributes[k] = String(v); },
      getAttribute: (k) => el.attributes[k] ?? null,
      addEventListener: (ev, fn) => { listeners[ev] = fn; },
      click: () => { if (listeners.click) listeners.click(); },
      appendChild: (child) => { el.children.push(child); return child; },
      querySelector: (sel) => {
        if (sel.startsWith('#')) return elements.get(sel.slice(1)) || null;
        return null;
      },
      set textContent(v) { el._text = String(v); },
      get textContent() { return el._text; },
      set innerHTML(v) { el._html = String(v); },
      get innerHTML() { return el._html || ''; }
    };
    return el;
  }

  const body = makeEl('body');
  const doc = {
    body,
    getElementById: (id) => elements.get(id) || null,
    createElement: (tag) => {
      const el = makeEl(tag);
      return new Proxy(el, {
        set(target, prop, val) {
          target[prop] = val;
          if (prop === 'id' && val) elements.set(val, target);
          return true;
        }
      });
    }
  };
  return { doc, elements };
}

test('showFloatingAuthAlert hiển thị textContent an toàn, có nút tắt nhanh và tự ẩn sau 5 giây', async () => {
  const origDoc = globalThis.document;
  const { doc, elements } = createMockDom();
  globalThis.document = doc;

  try {
    showFloatingAuthAlert('<script>alert(1)</script> Sai mật khẩu', 'danger', { durationMs: 40 });
    const box = elements.get('authFloatingAlert');
    assert.ok(box, 'Phải tạo #authFloatingAlert trong body');
    assert.equal(box.classList.contains('hidden'), false);
    assert.ok(box.className.includes('fixed') && box.className.includes('-translate-x-1/2'));

    const msgEl = elements.get('authFloatingAlertMessage');
    assert.equal(msgEl.textContent, '<script>alert(1)</script> Sai mật khẩu');

    const closeBtn = elements.get('authFloatingAlertClose');
    assert.ok(closeBtn, 'Phải có nút tắt nhanh');
    closeBtn.click();
    assert.equal(box.classList.contains('hidden'), true);

    showFloatingAuthAlert('Đăng nhập thành công!', 'success', { durationMs: 30 });
    assert.equal(box.classList.contains('hidden'), false);
    await new Promise((r) => setTimeout(r, 60));
    assert.equal(box.classList.contains('hidden'), true);
  } finally {
    hideFloatingAuthAlert();
    globalThis.document = origDoc;
  }
});

test('login.js và register.js đều dùng showFloatingAuthAlert cho cả trang chính và modal', () => {
  const rootDir = path.resolve(import.meta.dirname, '..');
  const loginSrc = fs.readFileSync(path.join(rootDir, 'pages/login/login.js'), 'utf8');
  const registerSrc = fs.readFileSync(path.join(rootDir, 'pages/register/register.js'), 'utf8');
  assert.ok(loginSrc.includes("from '/js/auth-alert.js'"));
  assert.ok(registerSrc.includes("from '/js/auth-alert.js'"));
  assert.equal(loginSrc.includes('firstTimeModalAlert'), false);
});
