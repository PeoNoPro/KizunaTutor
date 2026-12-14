import test from 'node:test';
import assert from 'node:assert/strict';
import { handleBlockedAccountResponse } from '../js/api/apiClient.js';

test('401 ACCOUNT_BLOCKED xóa toàn bộ token và điều hướng về /login?error=account_blocked', () => {
  const removed = [];
  const storage = { removeItem: (k) => removed.push(k) };
  const doc = { cookie: '' };
  const win = { location: { pathname: '/kanji-dictionary', href: '' } };

  const handled = handleBlockedAccountResponse(401, { code: 'ACCOUNT_BLOCKED' }, { storage, document: doc, window: win });

  assert.equal(handled, true);
  assert.deepEqual(removed, ['kizuna_token', 'kizuna_user', 'access_token', 'refresh_token', 'token']);
  assert.equal(doc.cookie, 'access_token=; Max-Age=0; path=/');
  assert.equal(win.location.href, '/login?error=account_blocked');
});

test('401 không phải ACCOUNT_BLOCKED thì không xóa phiên hay chuyển trang', () => {
  const removed = [];
  const storage = { removeItem: (k) => removed.push(k) };
  const win = { location: { pathname: '/kanji-dictionary', href: '' } };

  const handled = handleBlockedAccountResponse(401, { code: 'UNAUTHENTICATED' }, { storage, window: win });

  assert.equal(handled, false);
  assert.deepEqual(removed, []);
  assert.equal(win.location.href, '');
});
