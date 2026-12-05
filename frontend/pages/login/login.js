/**
 * KizunaTutor - Quản lý đăng nhập & Điều hướng phiên làm việc
 * Module Feature-Based độc lập tuân thủ nghiêm ngặt FRONTEND_RULES.md
 */

import { showToast } from '/js/main.js';
import { initPasswordVisibilityToggles, initForgotPasswordModal } from '/js/auth-features.js';
import {
  isSelectableOAuthRole,
  normalizeSuggestedOAuthRole,
  resolveLoginErrorMessage,
  loadPendingGoogleOAuthSession,
  submitPendingGoogleOAuthRole
} from '/js/auth-oauth-helpers.js';
import { validatePassword } from '/js/auth-validation.js';

// =========================================================================
// 1. CẤU HÌNH & KHÓA LƯU TRỮ PHIÊN
// =========================================================================
const STORAGE_KEYS = {
  TOKEN: 'kizuna_token',
  USER: 'kizuna_user'
};

const DASHBOARD_ROUTES = {
  ROLE_ADMIN: '/admin/dashboard',
  ROLE_MANAGER: '/manager/dashboard',
  ROLE_CS_STAFF: '/cs/dashboard',
  ROLE_ACADEMIC_OFFICER: '/academic/dashboard',
  ROLE_TUTOR: '/tutor/dashboard',
  ROLE_LEARNER: '/pages/home/',
  ROLE_STUDENT: '/pages/home/'
};

let firstTimeAuthData = {
  token: null,
  user: null
};

let pendingGoogleOAuthState = {
  token: null,
  isSubmitting: false
};

// =========================================================================
// 2. CÁC HÀM TIỆN ÍCH QUẢN LÝ PHIÊN
// =========================================================================
export function setAuthSession(token, user) {
  if (token) localStorage.setItem(STORAGE_KEYS.TOKEN, token);
  if (user) localStorage.setItem(STORAGE_KEYS.USER, JSON.stringify(user));
}

export function getAuthToken() {
  return localStorage.getItem(STORAGE_KEYS.TOKEN);
}

export function getAuthUser() {
  const raw = localStorage.getItem(STORAGE_KEYS.USER);
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch (e) {
    return null;
  }
}

export function clearAuthSession() {
  [STORAGE_KEYS.TOKEN, STORAGE_KEYS.USER, 'access_token', 'refresh_token'].forEach(k => {
    try { localStorage.removeItem(k); } catch (e) {}
  });
  try { sessionStorage.clear(); } catch (e) {}
}

function showLoginAlert(message, type = 'danger') {
  const alertBox = document.getElementById('loginAlertBox');
  if (!alertBox) return;

  alertBox.classList.remove('hidden', 'bg-rose-50', 'text-rose-800', 'border-rose-200', 'bg-emerald-50', 'text-emerald-800', 'border-emerald-200');

  if (type === 'success') {
    alertBox.className = 'mb-4 p-3.5 rounded-xl text-xs sm:text-sm font-medium border bg-emerald-50 text-emerald-800 border-emerald-200 flex items-center gap-2';
    alertBox.innerHTML = `<span class="material-symbols-outlined text-[18px] shrink-0" aria-hidden="true">check_circle</span><span class="min-w-0"></span>`;
  } else {
    alertBox.className = 'mb-4 p-3.5 rounded-xl text-xs sm:text-sm font-medium border bg-rose-50 text-rose-800 border-rose-200 flex items-center gap-2';
    alertBox.innerHTML = `<span class="material-symbols-outlined text-[18px] shrink-0" aria-hidden="true">warning</span><span class="min-w-0"></span>`;
  }
  alertBox.lastElementChild.textContent = message;
}

function hideLoginAlert() {
  const alertBox = document.getElementById('loginAlertBox');
  if (alertBox) {
    alertBox.classList.add('hidden');
    alertBox.innerHTML = '';
  }
}

// =========================================================================
// 3. XỬ LÝ ĐĂNG NHẬP (HANDLE LOGIN)
// =========================================================================
async function handleLoginSubmit(event) {
  if (event) event.preventDefault();

  const emailInput = document.getElementById('loginEmail');
  const passwordInput = document.getElementById('loginPassword');
  const submitBtn = document.getElementById('btnLoginSubmit');

  if (!emailInput || !passwordInput) return;

  const email = emailInput.value.trim();
  const password = passwordInput.value;

  if (!email || !password) {
    showLoginAlert('Vui lòng nhập đầy đủ địa chỉ email và mật khẩu.', 'danger');
    return;
  }

  // Cập nhật trạng thái loading
  if (submitBtn) {
    submitBtn.disabled = true;
    submitBtn.setAttribute('aria-busy', 'true');
    submitBtn.innerHTML = `
      <span class="material-symbols-outlined text-[18px] animate-spin motion-reduce:animate-none" aria-hidden="true">progress_activity</span>
      <span>Đang xác thực thông tin...</span>
    `;
  }
  hideLoginAlert();

  let response = null;
  let data = {};
  let networkFailed = false;

  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), 20000);

  try {
    response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Accept': 'application/json'
      },
      body: JSON.stringify({ email, password }),
      signal: controller.signal
    });
    clearTimeout(timeoutId);
    data = await response.json().catch(() => ({}));
  } catch (err) {
    clearTimeout(timeoutId);
    networkFailed = true;
  }

  // Nếu Backend chưa khởi động (502 hoặc ngắt kết nối mạng)
  if (networkFailed || (response && response.status === 502)) {
    showLoginAlert('Chưa kết nối được máy chủ đăng nhập. Vui lòng thử lại sau.', 'danger');
    if (submitBtn) {
      submitBtn.disabled = false;
      submitBtn.removeAttribute('aria-busy');
      submitBtn.innerHTML = `<span>Đăng nhập</span><span class="material-symbols-outlined text-[18px]" aria-hidden="true">arrow_forward</span>`;
    }
    return;
  }

  if (!response.ok) {
    const errorMsg = data.message || data.error || 'Đăng nhập không thành công. Vui lòng kiểm tra lại email hoặc mật khẩu.';
    showLoginAlert(errorMsg, 'danger');
    if (submitBtn) {
      submitBtn.disabled = false;
      submitBtn.removeAttribute('aria-busy');
      submitBtn.innerHTML = `<span>Đăng nhập</span><span class="material-symbols-outlined text-[18px]" aria-hidden="true">arrow_forward</span>`;
    }
    return;
  }

  if (!data.token) {
    showLoginAlert('Chưa kết nối được máy chủ đăng nhập. Vui lòng thử lại sau.', 'danger');
    if (submitBtn) {
      submitBtn.disabled = false;
      submitBtn.removeAttribute('aria-busy');
      submitBtn.innerHTML = '<span>Đăng nhập</span>';
    }
    return;
  }

  // 1. Lưu phiên đăng nhập từ máy chủ thật
  setAuthSession(data.token, data.user);

  // 2. Kiểm tra nếu có cờ bắt buộc đổi mật khẩu lần đầu
  if (data.mustChangePassword || (data.user && data.user.mustChangePassword)) {
    showFirstTimeChangePasswordModal(data.token, data.user, password);
    if (submitBtn) {
      submitBtn.disabled = false;
      submitBtn.removeAttribute('aria-busy');
      submitBtn.innerHTML = `<span>Đăng nhập</span><span class="material-symbols-outlined text-[18px]" aria-hidden="true">arrow_forward</span>`;
    }
    return;
  }

  showLoginAlert('Đăng nhập thành công! Hệ thống đang chuyển hướng...', 'success');

  // 3. Điều hướng theo vai trò người dùng
  const userRole = (data.user && data.user.role) ? data.user.role : 'ROLE_LEARNER';
  const isLearner = userRole === 'ROLE_LEARNER' || userRole === 'ROLE_STUDENT';
  const targetUrl = isLearner ? '/pages/home/' : (data.redirectUrl || DASHBOARD_ROUTES[userRole] || '/pages/home/');

  setTimeout(() => {
    window.location.href = targetUrl;
  }, 400);
}

// =========================================================================
// 4. MODAL ĐỔI MẬT KHẨU LẦN ĐẦU (FIRST-TIME PASSWORD CHANGE)
// =========================================================================
function showFirstTimeChangePasswordModal(token, user, currentPassword) {
  firstTimeAuthData.token = token;
  firstTimeAuthData.user = user;

  const modal = document.getElementById('firstTimeChangePasswordModal');
  if (!modal) return;

  modal.classList.remove('hidden');
  modal.classList.add('flex');

  const currPassInput = document.getElementById('firstTimeCurrentPassword');
  if (currPassInput && currentPassword) {
    currPassInput.value = currentPassword;
  }
}

async function handleFirstTimeChangePassword(e) {
  e.preventDefault();
  const currPass = document.getElementById('firstTimeCurrentPassword')?.value;
  const newPass = document.getElementById('firstTimeNewPassword')?.value;
  const confirmPass = document.getElementById('firstTimeConfirmPassword')?.value;
  const alertEl = document.getElementById('firstTimeModalAlert');
  const submitBtn = document.getElementById('btnSubmitFirstTimePassword');

  if (!currPass || !newPass || !confirmPass) {
    if (alertEl) {
      alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200';
      alertEl.textContent = 'Vui lòng điền đầy đủ tất cả các trường mật khẩu.';
      alertEl.classList.remove('hidden');
    }
    return;
  }

  const passwordCheck = validatePassword(newPass);
  if (!passwordCheck.valid) {
    if (alertEl) {
      alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200';
      alertEl.textContent = passwordCheck.message;
      alertEl.classList.remove('hidden');
    }
    return;
  }

  if (newPass !== confirmPass) {
    if (alertEl) {
      alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200';
      alertEl.textContent = 'Mật khẩu mới và mật khẩu xác nhận không trùng khớp.';
      alertEl.classList.remove('hidden');
    }
    return;
  }

  if (submitBtn) {
    submitBtn.disabled = true;
    submitBtn.innerHTML = '<span>Đang cập nhật mật khẩu...</span>';
  }

  try {
    const res = await fetch('/api/auth/change-password-first-time', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Authorization': `Bearer ${firstTimeAuthData.token || getAuthToken()}`
      },
      body: JSON.stringify({
        currentPassword: currPass,
        newPassword: newPass,
        confirmPassword: confirmPass
      })
    });

    const data = await res.json().catch(() => ({}));

    if (!res.ok) {
      if (alertEl) {
        alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200';
        alertEl.textContent = data.message || 'Cập nhật mật khẩu thất bại. Vui lòng kiểm tra lại.';
        alertEl.classList.remove('hidden');
      }
      if (submitBtn) {
        submitBtn.disabled = false;
        submitBtn.innerHTML = '<span>Cập nhật mật khẩu &amp; Vào hệ thống</span>';
      }
      return;
    }

    if (alertEl) {
      alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-emerald-50 text-emerald-800 border border-emerald-200';
      alertEl.textContent = 'Đổi mật khẩu thành công! Đang điều hướng...';
      alertEl.classList.remove('hidden');
    }

    const userRole = firstTimeAuthData.user?.role || 'ROLE_LEARNER';
    const targetUrl = DASHBOARD_ROUTES[userRole] || '/pages/home/';
    setTimeout(() => {
      window.location.href = targetUrl;
    }, 600);

  } catch (err) {
    if (alertEl) {
      alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200';
      alertEl.textContent = 'Lỗi kết nối máy chủ. Vui lòng thử lại sau.';
      alertEl.classList.remove('hidden');
    }
    if (submitBtn) {
      submitBtn.disabled = false;
      submitBtn.innerHTML = '<span>Cập nhật mật khẩu &amp; Vào hệ thống</span>';
    }
  }
}

// =========================================================================
// 5. MODAL CHỌN VAI TRÒ GOOGLE OAUTH2 (TÀI KHOẢN GMAIL MỚI)
// =========================================================================
function clearLoginUrlParams() {
  try {
    window.history.replaceState({}, document.title, window.location.pathname);
  } catch (e) {}
}

function showGoogleRoleAlert(message, type = 'danger') {
  const alertEl = document.getElementById('googleRoleModalAlert');
  if (!alertEl) return;
  if (type === 'success') {
    alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-emerald-50 text-emerald-800 border border-emerald-200';
  } else {
    alertEl.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200';
  }
  alertEl.textContent = message;
  alertEl.classList.remove('hidden');
}

function hideGoogleRoleAlert() {
  const alertEl = document.getElementById('googleRoleModalAlert');
  if (alertEl) {
    alertEl.classList.add('hidden');
    alertEl.textContent = '';
  }
}

function syncGoogleRoleConfirmState() {
  const confirmBtn = document.getElementById('btnConfirmGoogleRole');
  if (!confirmBtn) return;
  const selected = document.querySelector('input[name="googleOAuthRole"]:checked')?.value || '';
  confirmBtn.disabled = pendingGoogleOAuthState.isSubmitting || !isSelectableOAuthRole(selected);
}

function openGoogleRoleModal(pendingToken, suggestedRole) {
  const modal = document.getElementById('googleRoleSelectionModal');
  if (!modal) return;

  pendingGoogleOAuthState.token = pendingToken;
  pendingGoogleOAuthState.isSubmitting = false;
  hideGoogleRoleAlert();

  const normalizedSuggested = normalizeSuggestedOAuthRole(suggestedRole);
  document.querySelectorAll('input[name="googleOAuthRole"]').forEach(radio => {
    radio.checked = normalizedSuggested !== null && radio.value === normalizedSuggested;
  });
  syncGoogleRoleConfirmState();

  modal.classList.remove('hidden');
  modal.classList.add('flex');
}

function closeGoogleRoleModal(force = false) {
  if (!force && pendingGoogleOAuthState.isSubmitting) return;
  const modal = document.getElementById('googleRoleSelectionModal');
  if (modal) {
    modal.classList.add('hidden');
    modal.classList.remove('flex');
  }
  pendingGoogleOAuthState.token = null;
  pendingGoogleOAuthState.isSubmitting = false;
  clearLoginUrlParams();
}

async function initGoogleRoleSelectionFlow(pendingToken) {
  await loadPendingGoogleOAuthSession(pendingToken, {
    clearAuthSession: () => {
      clearAuthSession();
      if (typeof window.syncAuthState === 'function') {
        window.syncAuthState();
      }
    },
    clearUrlParams: clearLoginUrlParams,
    openModal: openGoogleRoleModal,
    showLoginAlert
  });
}

async function handleGoogleRoleSubmit(event) {
  event.preventDefault();
  if (pendingGoogleOAuthState.isSubmitting || !pendingGoogleOAuthState.token) return;

  const selectedRole = document.querySelector('input[name="googleOAuthRole"]:checked')?.value || '';
  if (!isSelectableOAuthRole(selectedRole)) {
    showGoogleRoleAlert('Vui lòng chọn Học viên hoặc Gia sư để tiếp tục.', 'danger');
    return;
  }

  const confirmBtn = document.getElementById('btnConfirmGoogleRole');
  pendingGoogleOAuthState.isSubmitting = true;
  hideGoogleRoleAlert();
  if (confirmBtn) {
    confirmBtn.disabled = true;
    confirmBtn.setAttribute('aria-busy', 'true');
    confirmBtn.innerHTML = `
      <span class="material-symbols-outlined text-[18px] animate-spin motion-reduce:animate-none" aria-hidden="true">progress_activity</span>
      <span>Đang hoàn tất đăng ký...</span>
    `;
  }

  const result = await submitPendingGoogleOAuthRole(pendingGoogleOAuthState.token, selectedRole, {
    dashboardRoutes: DASHBOARD_ROUTES,
    closeModal: () => closeGoogleRoleModal(true),
    clearUrlParams: clearLoginUrlParams,
    showLoginAlert,
    showModalAlert: showGoogleRoleAlert,
    setAuthSession
  });

  if (!result.ok) {
    pendingGoogleOAuthState.isSubmitting = false;
    if (confirmBtn) {
      confirmBtn.removeAttribute('aria-busy');
      confirmBtn.innerHTML = `<span>Hoàn tất đăng ký</span><span class="material-symbols-outlined text-[18px]" aria-hidden="true">arrow_forward</span>`;
    }
    syncGoogleRoleConfirmState();
    return;
  }

  showGoogleRoleAlert('Đăng ký thành công! Đang chuyển hướng...', 'success');
  setTimeout(() => {
    window.location.href = result.targetUrl;
  }, 350);
}

// =========================================================================
// 6. KHỞI TẠO DOM & LẮNG NGHE SỰ KIỆN (DOM READY)
// =========================================================================
document.addEventListener('DOMContentLoaded', () => {
  // Mobile menu toggle
  const mobileMenuBtn = document.getElementById('mobileMenuBtn');
  const mobileMenu = document.getElementById('mobileMenu');
  if (mobileMenuBtn && mobileMenu) {
    mobileMenuBtn.addEventListener('click', () => {
      mobileMenu.classList.toggle('hidden');
    });
  }

  // Form submit
  document.getElementById('loginForm')?.addEventListener('submit', handleLoginSubmit);

  // First time password form
  // Tính năng Ẩn/Hiện mật khẩu & Modal Quên mật khẩu (Zero-Reload)
  initPasswordVisibilityToggles();
  initForgotPasswordModal();
  document.getElementById('firstTimeChangePasswordForm')?.addEventListener('submit', handleFirstTimeChangePassword);

  // Modal chọn vai trò Google OAuth2
  document.querySelectorAll('input[name="googleOAuthRole"]').forEach(radio => {
    radio.addEventListener('change', syncGoogleRoleConfirmState);
  });
  document.getElementById('googleRoleSelectionForm')?.addEventListener('submit', handleGoogleRoleSubmit);
  document.getElementById('btnCloseGoogleRoleModal')?.addEventListener('click', () => closeGoogleRoleModal(false));
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && pendingGoogleOAuthState.token && !pendingGoogleOAuthState.isSubmitting) {
      closeGoogleRoleModal();
    }
  });

  // Xử lý query parameters trên URL
  const params = new URLSearchParams(window.location.search);
  const error = params.get('error');
  const registered = params.get('registered');
  const oauthToken = params.get('token');
  const oauthPending = params.get('oauthPending');

  if (oauthPending) {
    initGoogleRoleSelectionFlow(oauthPending);
    return;
  }

  if (oauthToken) {
    const role = params.get('role') || 'ROLE_LEARNER';
    const email = params.get('email') || '';
    const fullName = params.get('name') || 'Học Viên Kizuna';
    setAuthSession(oauthToken, { email, fullName, role });
    showLoginAlert('Đăng nhập bằng Google thành công! Đang chuyển hướng...', 'success');
    const isLearner = role === 'ROLE_LEARNER' || role === 'ROLE_STUDENT';
    const targetUrl = isLearner ? '/pages/home/' : (DASHBOARD_ROUTES[role] || '/pages/home/');
    setTimeout(() => {
      window.location.href = targetUrl;
    }, 350);
    return;
  }

  if (registered === 'true') {
    showLoginAlert('Tài khoản đã tạo thành công! Hãy đăng nhập để bắt đầu.', 'success');
  } else if (error) {
    showLoginAlert(resolveLoginErrorMessage(error), 'danger');
  }
});
