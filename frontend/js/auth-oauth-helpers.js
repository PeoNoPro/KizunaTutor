/**
 * Pure helpers dùng chung cho Google OAuth2 trên trang đăng ký & đăng nhập.
 */

const ALLOWED_OAUTH_ROLES = new Set(['ROLE_LEARNER', 'ROLE_TUTOR']);

const DEFAULT_DASHBOARD_ROUTES = {
  ROLE_ADMIN: '/admin/dashboard',
  ROLE_MANAGER: '/manager/dashboard',
  ROLE_CS_STAFF: '/cs/dashboard',
  ROLE_ACADEMIC_OFFICER: '/academic/dashboard',
  ROLE_TUTOR: '/tutor/dashboard',
  ROLE_LEARNER: '/pages/home/',
  ROLE_STUDENT: '/pages/home/'
};

export function isSelectableOAuthRole(role) {
  return typeof role === 'string' && ALLOWED_OAUTH_ROLES.has(role);
}

export function normalizeSuggestedOAuthRole(role) {
  return isSelectableOAuthRole(role) ? role : null;
}

export function buildGoogleOAuthUrl(role) {
  const safeRole = isSelectableOAuthRole(role) ? role : 'ROLE_LEARNER';
  return `/oauth2/authorization/google?role=${encodeURIComponent(safeRole)}`;
}

const LOGIN_ERROR_MESSAGES = {
  email_not_provided: 'Dịch vụ xác thực không cung cấp thông tin email của bạn.',
  oauth2_failure: 'Đăng nhập bằng tài khoản Google thất bại hoặc bạn đã hủy ủy quyền.',
  oauth2_process_error: 'Lỗi xử lý tài khoản Google phía máy chủ.',
  oauth2_not_configured: 'Đăng nhập bằng Google chưa được cấu hình Client ID trên máy chủ.',
  account_blocked: 'Tài khoản của bạn hiện đang bị tạm khóa/cấm. Vui lòng liên hệ bộ phận hỗ trợ.',
  oauth_pending_expired: 'Phiên chọn vai trò Google đã hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại bằng Google.'
};

export function resolveLoginErrorMessage(errorCode) {
  return LOGIN_ERROR_MESSAGES[errorCode] || 'Đăng nhập không thành công. Vui lòng kiểm tra lại.';
}

export async function loadPendingGoogleOAuthSession(pendingToken, deps = {}) {
  const {
    fetchImpl = fetch,
    clearAuthSession = () => {},
    clearUrlParams = () => {},
    openModal = () => {},
    showLoginAlert = () => {}
  } = deps;

  clearAuthSession();

  try {
    const res = await fetchImpl(`/api/auth/oauth2/pending?token=${encodeURIComponent(pendingToken)}`, {
      headers: { 'Accept': 'application/json' }
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || !data.valid) {
      clearUrlParams();
      showLoginAlert(data.message || resolveLoginErrorMessage('oauth_pending_expired'), 'danger');
      return false;
    }
    openModal(pendingToken, normalizeSuggestedOAuthRole(data.suggestedRole));
    return true;
  } catch (err) {
    clearUrlParams();
    showLoginAlert('Không thể kết nối đến máy chủ. Vui lòng thử lại sau.', 'danger');
    return false;
  }
}

export async function submitPendingGoogleOAuthRole(pendingToken, selectedRole, deps = {}) {
  const {
    fetchImpl = fetch,
    dashboardRoutes = DEFAULT_DASHBOARD_ROUTES,
    closeModal = () => {},
    clearUrlParams = () => {},
    showLoginAlert = () => {},
    showModalAlert = () => {},
    setAuthSession = () => {}
  } = deps;

  if (!isSelectableOAuthRole(selectedRole)) {
    showModalAlert('Vui lòng chọn Học viên hoặc Gia sư để tiếp tục.', 'danger');
    return { ok: false, fatal: false };
  }

  try {
    const res = await fetchImpl('/api/auth/oauth2/complete', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Accept': 'application/json'
      },
      body: JSON.stringify({ pendingToken, role: selectedRole })
    });
    const data = await res.json().catch(() => ({}));

    if (!res.ok || !data.token) {
      const msg = data.message || resolveLoginErrorMessage('oauth_pending_expired');
      if (res.status === 400 || res.status === 404 || res.status === 409) {
        closeModal();
        clearUrlParams();
        showLoginAlert(msg, 'danger');
        return { ok: false, fatal: true };
      }
      showModalAlert(msg, 'danger');
      return { ok: false, fatal: false };
    }

    setAuthSession(data.token, data.user);
    clearUrlParams();

    const userRole = data.user?.role || selectedRole;
    const isLearner = userRole === 'ROLE_LEARNER' || userRole === 'ROLE_STUDENT';
    const targetUrl = isLearner
      ? '/pages/home/'
      : (data.redirectUrl || dashboardRoutes[userRole] || '/pages/home/');
    return { ok: true, targetUrl, data };
  } catch (err) {
    showModalAlert('Lỗi kết nối máy chủ. Vui lòng thử lại sau.', 'danger');
    return { ok: false, fatal: false };
  }
}
