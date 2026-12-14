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
