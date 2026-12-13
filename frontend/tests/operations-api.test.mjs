import {test, afterEach, mock} from 'node:test';
import assert from 'node:assert/strict';
import {fetchAPI} from '../js/api.js';
import {API_CONFIG} from '../js/config/api.config.js';
afterEach(() => mock.restoreAll());
test('read uses central configuration and cookie credentials', async () => {
    mock.method(globalThis, 'fetch', async (url, options) => {
        assert.equal(url, API_CONFIG.BASE_URL + '/policies'); assert.equal(options.credentials, 'include');
        return Response.json({success: true, data: []});
    });
    assert.deepEqual(await fetchAPI('/policies'), []);
});
test('writes obtain a server token then send it with the session', async () => {
    let calls = 0;
    mock.method(globalThis, 'fetch', async (url, options) => {
        calls++;
        if (calls === 1) {assert.equal(url, API_CONFIG.BASE_URL + '/admin/operations/csrf');return Response.json({success: true, data: {token: 'test-only-token', headerName: 'X-CSRF-TOKEN'}});}
        assert.equal(options.headers['X-CSRF-TOKEN'], 'test-only-token'); assert.equal(options.method, 'PUT');
        assert.equal(options.credentials, 'include'); return Response.json({success: true, data: {version: 1}});
    });
    assert.deepEqual(await fetchAPI('/admin/operations/booking-policy', {method: 'PUT', body: {}}), {version: 1});
    assert.equal(calls, 2);
});
test('network and provider failures never become success or fabricated zero data', async () => {
    mock.method(globalThis, 'fetch', async () => {throw new TypeError('network test fixture');});
    await assert.rejects(fetchAPI('/policies'), /Chưa kết nối/);
});
test('unauthorized response and field errors remain human readable', async () => {
    mock.method(globalThis, 'fetch', async () => Response.json({success: false, message: 'Vui lòng đăng nhập.'}, {status: 401}));
    await assert.rejects(fetchAPI('/policies'), error => error.status === 401 && error.message === 'Vui lòng đăng nhập.');
});
test('blocked account clears the session and returns to login with the reason', async () => {
    const store = () => { const m = new Map([['kizuna_token', 't'], ['kizuna_user', '{}']]); return {getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, v), removeItem: k => m.delete(k), clear: () => m.clear(), size: () => m.size}; };
    const local = store(), session = store();
    globalThis.localStorage = local; globalThis.sessionStorage = session;
    let target = null; globalThis.window = {location: {replace: url => { target = url; }}};
    const calls = [];
    mock.method(globalThis, 'fetch', async (url) => {
        calls.push(url);
        if (url === '/api/auth/logout') return new Response(null, {status: 204});
        return Response.json({success: false, code: 'ACCOUNT_BLOCKED', message: 'Tài khoản bị khóa.'}, {status: 401});
    });
    let settled = false;
    fetchAPI('/v1/tickets').then(() => { settled = true; }, () => { settled = true; });
    await new Promise(resolve => setTimeout(resolve, 20));
    assert.equal(settled, false, 'trang không nhận lỗi để tự xử lý');
    assert.equal(local.getItem('kizuna_token'), null); assert.equal(local.getItem('kizuna_user'), null);
    assert.equal(session.size(), 0);
    assert.ok(calls.includes('/api/auth/logout'));
    assert.equal(target, '/login?error=account_blocked');
    delete globalThis.window; delete globalThis.localStorage; delete globalThis.sessionStorage;
});
test('every operations, ticket and policy request carries the login token header like the rest of the system', async () => {
    const store = {kizuna_token: 'test-login-token'};
    globalThis.localStorage = {getItem: key => store[key] ?? null, removeItem: key => { delete store[key]; }};
    const seen = [];
    mock.method(globalThis, 'fetch', async (url, options) => {
        seen.push(options.headers.Authorization);
        return url.endsWith('/csrf') ? Response.json({success: true, data: {token: 't', headerName: 'X-CSRF-TOKEN'}}) : Response.json({success: true, data: {}});
    });
    await fetchAPI('/policies');
    await fetchAPI('/v1/tickets/me');
    await fetchAPI('/admin/operations/booking-policy', {method: 'PUT', body: {}});
    delete globalThis.localStorage;
    assert.deepEqual(seen, Array(4).fill('Bearer test-login-token'));
});
