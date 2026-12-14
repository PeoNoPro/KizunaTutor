import {test, mock} from 'node:test';
import assert from 'node:assert/strict';

/** Lớp học (Linh): tài khoản bị khóa giữa chừng cũng được đăng xuất kèm lý do, như các trang khác. */
test('classroom pages also log out a blocked account with the reason instead of a bare /login', async () => {
    const {API} = await import('../js/api.js');
    const store = {kizuna_token: 'test-login-token'};
    globalThis.localStorage = {getItem: key => store[key] ?? null, removeItem: key => { delete store[key]; }};
    globalThis.sessionStorage = {clear() {}};
    let redirected = null;
    globalThis.window = {location: {replace: url => { redirected = url; }, set href(url) { redirected = 'bare:' + url; }}};
    mock.method(globalThis, 'fetch', async url => String(url).includes('/auth/logout')
        ? Response.json({success: true})
        : Response.json({success: false, code: 'ACCOUNT_BLOCKED', message: 'blocked'}, {status: 401}));
    API.classrooms.list();
    await new Promise(resolve => setTimeout(resolve, 20));
    delete globalThis.window; delete globalThis.localStorage; delete globalThis.sessionStorage;
    assert.equal(redirected, '/login?error=account_blocked');
    assert.equal(store.kizuna_token, undefined);
});
