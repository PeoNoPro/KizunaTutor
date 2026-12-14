import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  buildGoogleOAuthUrl,
  isSelectableOAuthRole,
  normalizeSuggestedOAuthRole,
  resolveLoginErrorMessage,
  loadPendingGoogleOAuthSession,
  submitPendingGoogleOAuthRole
} from '../js/auth-oauth-helpers.js';

test('buildGoogleOAuthUrl gắn đúng role ROLE_TUTOR và ROLE_LEARNER', () => {
  assert.equal(buildGoogleOAuthUrl('ROLE_TUTOR'), '/oauth2/authorization/google?role=ROLE_TUTOR');
  assert.equal(buildGoogleOAuthUrl('ROLE_LEARNER'), '/oauth2/authorization/google?role=ROLE_LEARNER');
});

test('buildGoogleOAuthUrl chặn role ngoài whitelist và mặc định ROLE_LEARNER', () => {
  assert.equal(buildGoogleOAuthUrl('ROLE_ADMIN'), '/oauth2/authorization/google?role=ROLE_LEARNER');
  assert.equal(buildGoogleOAuthUrl(''), '/oauth2/authorization/google?role=ROLE_LEARNER');
  assert.equal(buildGoogleOAuthUrl(null), '/oauth2/authorization/google?role=ROLE_LEARNER');
});

test('isSelectableOAuthRole chỉ chấp nhận ROLE_LEARNER và ROLE_TUTOR', () => {
  assert.equal(isSelectableOAuthRole('ROLE_LEARNER'), true);
  assert.equal(isSelectableOAuthRole('ROLE_TUTOR'), true);
  assert.equal(isSelectableOAuthRole('ROLE_ADMIN'), false);
  assert.equal(isSelectableOAuthRole(''), false);
  assert.equal(isSelectableOAuthRole(null), false);
  assert.equal(isSelectableOAuthRole(undefined), false);
});

test('normalizeSuggestedOAuthRole giữ đúng role hợp lệ và trả null cho giá trị khác', () => {
  assert.equal(normalizeSuggestedOAuthRole('ROLE_TUTOR'), 'ROLE_TUTOR');
  assert.equal(normalizeSuggestedOAuthRole('ROLE_LEARNER'), 'ROLE_LEARNER');
  assert.equal(normalizeSuggestedOAuthRole('ROLE_ADMIN'), null);
  assert.equal(normalizeSuggestedOAuthRole(''), null);
  assert.equal(normalizeSuggestedOAuthRole(null), null);
  assert.equal(normalizeSuggestedOAuthRole(undefined), null);
});

test('resolveLoginErrorMessage trả đúng thông báo cho các mã lỗi OAuth2 mới và cũ', () => {
  assert.match(resolveLoginErrorMessage('account_blocked'), /tạm khóa/i);
  assert.match(resolveLoginErrorMessage('oauth2_not_configured'), /Client ID/i);
  assert.match(resolveLoginErrorMessage('email_not_provided'), /email/i);
  assert.match(resolveLoginErrorMessage('oauth2_failure'), /Google/i);
  assert.match(resolveLoginErrorMessage('oauth2_process_error'), /máy chủ/i);
  assert.match(resolveLoginErrorMessage('oauth_pending_expired'), /hết hạn/i);
});

test('loadPendingGoogleOAuthSession: token hết hạn -> xóa phiên cũ, xóa URL, không mở modal và hiện lỗi tiếng Việt', async () => {
  const calls = [];
  const fakeFetch = async () => ({
    ok: false,
    json: async () => ({ message: 'Phiên đăng ký Google đã hết hạn hoặc không hợp lệ.' })
  });

  const ok = await loadPendingGoogleOAuthSession('expired-tok', {
    fetchImpl: fakeFetch,
    clearAuthSession: () => calls.push('clearAuth'),
    clearUrlParams: () => calls.push('clearUrl'),
    openModal: (tok, role) => calls.push(['openModal', tok, role]),
    showLoginAlert: (msg, type) => calls.push(['alert', msg, type])
  });

  assert.equal(ok, false);
  assert.deepEqual(calls, [
    'clearAuth',
    'clearUrl',
    ['alert', 'Phiên đăng ký Google đã hết hạn hoặc không hợp lệ.', 'danger']
  ]);
});

test('loadPendingGoogleOAuthSession: token hợp lệ -> xóa phiên cũ và mở modal với suggestedRole chuẩn hóa', async () => {
  const calls = [];
  const fakeFetch = async () => ({
    ok: true,
    json: async () => ({ valid: true, suggestedRole: 'ROLE_TUTOR' })
  });

  const ok = await loadPendingGoogleOAuthSession('valid-tok', {
    fetchImpl: fakeFetch,
    clearAuthSession: () => calls.push('clearAuth'),
    clearUrlParams: () => calls.push('clearUrl'),
    openModal: (tok, role) => calls.push(['openModal', tok, role]),
    showLoginAlert: (msg, type) => calls.push(['alert', msg, type])
  });

  assert.equal(ok, true);
  assert.deepEqual(calls, [
    'clearAuth',
    ['openModal', 'valid-tok', 'ROLE_TUTOR']
  ]);
});

test('submitPendingGoogleOAuthRole: server trả 400 (token hết hạn/đã dùng) -> đóng modal, xóa URL và hiện lỗi trên trang login', async () => {
  const calls = [];
  const fakeFetch = async () => ({
    ok: false,
    status: 400,
    json: async () => ({ message: 'Phiên đăng ký Google đã hết hạn.' })
  });

  const result = await submitPendingGoogleOAuthRole('dead-tok', 'ROLE_TUTOR', {
    fetchImpl: fakeFetch,
    closeModal: () => calls.push('closeModal'),
    clearUrlParams: () => calls.push('clearUrl'),
    showLoginAlert: (msg, type) => calls.push(['loginAlert', msg, type]),
    showModalAlert: (msg, type) => calls.push(['modalAlert', msg, type]),
    setAuthSession: (t, u) => calls.push(['setAuth', t, u])
  });

  assert.equal(result.ok, false);
  assert.deepEqual(calls, [
    'closeModal',
    'clearUrl',
    ['loginAlert', 'Phiên đăng ký Google đã hết hạn.', 'danger']
  ]);
});

test('submitPendingGoogleOAuthRole: chọn ROLE_TUTOR thành công -> lưu session, xóa URL và trả về /tutor/dashboard', async () => {
  const calls = [];
  const fakeFetch = async () => ({
    ok: true,
    status: 200,
    json: async () => ({
      token: 'jwt-tutor-1',
      redirectUrl: '/tutor/dashboard',
      user: { email: 'tutor@gmail.com', fullName: 'Gia Sư', role: 'ROLE_TUTOR' }
    })
  });

  const result = await submitPendingGoogleOAuthRole('good-tok', 'ROLE_TUTOR', {
    fetchImpl: fakeFetch,
    closeModal: () => calls.push('closeModal'),
    clearUrlParams: () => calls.push('clearUrl'),
    showLoginAlert: (msg, type) => calls.push(['loginAlert', msg, type]),
    showModalAlert: (msg, type) => calls.push(['modalAlert', msg, type]),
    setAuthSession: (t, u) => calls.push(['setAuth', t, u.role])
  });

  assert.equal(result.ok, true);
  assert.equal(result.targetUrl, '/tutor/dashboard');
  assert.deepEqual(calls, [
    ['setAuth', 'jwt-tutor-1', 'ROLE_TUTOR'],
    'clearUrl'
  ]);
});
