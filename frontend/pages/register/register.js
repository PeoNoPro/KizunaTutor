/**
 * KizunaTutor - Quản lý đăng ký tài khoản & Xác thực mã OTP 6 số
 * Module Feature-Based độc lập tuân thủ nghiêm ngặt FRONTEND_RULES.md
 */

import { showToast } from '/js/main.js';
import { setAuthSession } from '/pages/login/login.js';
import { initPasswordVisibilityToggles } from '/js/auth-features.js';
import { buildGoogleOAuthUrl } from '/js/auth-oauth-helpers.js';
import { validatePassword, validateFullName } from '/js/auth-validation.js';

// =========================================================================
// 1. TRẠNG THÁI QUẢN LÝ LUỒNG OTP
// =========================================================================
const otpState = {
  email: '',
  fullName: '',
  role: 'ROLE_LEARNER',
  targetJlpt: 'N3',
  password: '',
  countdownInterval: null,
  totalSecondsLeft: 300, // 5 phút (300 giây)
  resendInterval: null,
  resendSecondsLeft: 60, // 60 giây Cooldown
  isVerifying: false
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

// =========================================================================
// 2. KHỞI TẠO FORM ĐĂNG KÝ (BƯỚC 1: GỬI OTP)
// =========================================================================
function initRegistrationForm() {
  const regForm = document.getElementById('registrationForm');
  if (!regForm) return;

  regForm.addEventListener('submit', async function (e) {
    e.preventDefault();

    const fullNameInput = document.getElementById('regFullName');
    const emailInput = document.getElementById('regEmail');
    const passwordInput = document.getElementById('regPassword');
    const confirmPasswordInput = document.getElementById('regConfirmPassword');
    const roleInput = document.querySelector('input[name="userRole"]:checked');
    const submitBtn = document.getElementById('btnSubmitRegistration');

    const fullName = fullNameInput ? fullNameInput.value.trim() : '';
    const email = emailInput ? emailInput.value.trim().toLowerCase() : '';
    const password = passwordInput ? passwordInput.value : '';
    const confirmPassword = confirmPasswordInput ? confirmPasswordInput.value : '';
    const role = roleInput ? roleInput.value : 'ROLE_LEARNER';

    if (!fullName || !email || !password || !confirmPassword) {
      showRegisterAlert('Vui lòng điền đầy đủ tất cả các trường thông tin.', 'danger');
      return;
    }

    const fullNameCheck = validateFullName(fullName);
    if (!fullNameCheck.valid) {
      showRegisterAlert(fullNameCheck.message, 'danger');
      fullNameInput?.focus();
      return;
    }

    const passwordCheck = validatePassword(password);
    if (!passwordCheck.valid) {
      showRegisterAlert(passwordCheck.message, 'danger');
      passwordInput?.focus();
      return;
    }

    if (password !== confirmPassword) {
      showRegisterAlert('Mật khẩu xác nhận không trùng khớp.', 'danger');
      confirmPasswordInput?.focus();
      return;
    }

    // Lưu state tạm
    otpState.fullName = fullName;
    otpState.email = email;
    otpState.password = password;
    otpState.role = role;

    // Hiển thị trạng thái đang xử lý
    if (submitBtn) {
      submitBtn.disabled = true;
      submitBtn.setAttribute('aria-busy', 'true');
      submitBtn.innerHTML = `
        <span class="material-symbols-outlined text-[18px] animate-spin motion-reduce:animate-none" aria-hidden="true">progress_activity</span>
        <span>Đang gửi mã xác thực...</span>
      `;
    }
    hideRegisterAlert();

    try {
      const response = await fetch('/api/auth/register/send-otp', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Accept': 'application/json'
        },
        body: JSON.stringify({
          fullName: fullName,
          email: email,
          password: password,
          confirmPassword: confirmPassword,
          role: role,
          targetJlpt: otpState.targetJlpt
        })
      });

      const data = await response.json().catch(() => ({}));

      if (!response.ok) {
        const errorMsg = data.message || data.error || 'Không thể gửi mã xác thực. Vui lòng kiểm tra lại thông tin.';
        showRegisterAlert(errorMsg, 'danger');
        return;
      }

      showToast(data.message || 'Mã xác thực OTP đã được gửi đến Gmail của bạn!', 'success');
      openOtpModal(email);

    } catch (err) {
      console.debug('Lỗi kết nối khi gửi OTP:', err);
      showRegisterAlert('Không thể kết nối đến máy chủ. Vui lòng kiểm tra lại kết nối mạng.', 'danger');
    } finally {
      if (submitBtn) {
        submitBtn.disabled = false;
        submitBtn.removeAttribute('aria-busy');
        submitBtn.innerHTML = `
          <span>Đăng ký</span>
          <span class="material-symbols-outlined text-[18px]" aria-hidden="true">send</span>
        `;
      }
    }
  });
}

function showRegisterAlert(message, type = 'danger') {
  const alertBox = document.getElementById('registerAlertBox');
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

function hideRegisterAlert() {
  const alertBox = document.getElementById('registerAlertBox');
  if (alertBox) {
    alertBox.classList.add('hidden');
    alertBox.innerHTML = '';
  }
}

// =========================================================================
// 3. KHỞI TẠO 6 Ô NHẬP MÃ OTP (1 INPUT THẬT + 6 Ô HIỂN THỊ)
// =========================================================================
function renderOtpBoxes(digits, isFocused) {
  const boxes = document.querySelectorAll('.otp-digit-box');
  if (!boxes || boxes.length === 0) return;

  const activeIndex = Math.min(digits.length, boxes.length - 1);

  boxes.forEach((box, idx) => {
    const char = digits[idx] || '';
    box.textContent = char;

    box.classList.remove(
      'border-[#ECE8DE]', 'border-[#006194]', 'border-[#CBD5E1]',
      'bg-[#FAF8F2]', 'bg-white', 'ring-2', 'ring-[#006194]/15'
    );

    if (isFocused && idx === activeIndex) {
      box.classList.add('border-[#006194]', 'bg-white', 'ring-2', 'ring-[#006194]/15');
    } else if (char) {
      box.classList.add('border-[#CBD5E1]', 'bg-white');
    } else {
      box.classList.add('border-[#ECE8DE]', 'bg-[#FAF8F2]');
    }
  });
}

function initOtpInputs() {
  const singleInput = document.getElementById('otpSingleInput');
  if (!singleInput) return;
  if (singleInput.dataset.otpBound === 'true') return;
  singleInput.dataset.otpBound = 'true';

  const syncValue = (raw) => {
    const digits = String(raw || '').replace(/[^0-9]/g, '').slice(0, 6);
    if (singleInput.value !== digits) {
      singleInput.value = digits;
    }
    const isFocused = document.activeElement === singleInput;
    renderOtpBoxes(digits, isFocused);
    if (digits.length === 6) {
      checkAutoSubmitOtp();
    }
  };

  singleInput.addEventListener('input', function () {
    syncValue(this.value);
  });

  const keepCaretAtEnd = () => {
    const len = singleInput.value.length;
    try {
      singleInput.setSelectionRange(len, len);
    } catch (e) {}
    renderOtpBoxes(singleInput.value, true);
  };

  singleInput.addEventListener('focus', keepCaretAtEnd);
  singleInput.addEventListener('click', keepCaretAtEnd);
  singleInput.addEventListener('blur', function () {
    renderOtpBoxes(this.value, false);
  });
}

function getEnteredOtp() {
  const singleInput = document.getElementById('otpSingleInput');
  if (!singleInput) return '';
  return String(singleInput.value || '').replace(/[^0-9]/g, '').slice(0, 6);
}

function clearOtpInputs() {
  const singleInput = document.getElementById('otpSingleInput');
  if (!singleInput) return;
  singleInput.value = '';
  renderOtpBoxes('', true);
  singleInput.focus();
}

function checkAutoSubmitOtp() {
  const otp = getEnteredOtp();
  if (otp.length === 6) {
    handleVerifyOtp();
  }
}

// =========================================================================
// 4. QUẢN LÝ MODAL OTP & ĐỒNG HỒ ĐẾM NGƯỢC
// =========================================================================
function openOtpModal(email) {
  const modal = document.getElementById('otpModal');
  const targetEmailEl = document.getElementById('otpTargetEmailDisplay');

  if (!modal) return;

  if (targetEmailEl) {
    targetEmailEl.textContent = email;
  }

  hideOtpAlert();
  clearOtpInputs();

  modal.classList.remove('hidden');
  modal.classList.add('flex');

  startCountdownTimer();
  startResendCooldownTimer();

  const singleInput = document.getElementById('otpSingleInput');
  if (singleInput) {
    setTimeout(() => {
      singleInput.focus();
      renderOtpBoxes(singleInput.value, true);
    }, 150);
  }
}

function closeOtpModal() {
  const modal = document.getElementById('otpModal');
  if (!modal) return;

  modal.classList.add('hidden');
  modal.classList.remove('flex');

  if (otpState.countdownInterval) {
    clearInterval(otpState.countdownInterval);
    otpState.countdownInterval = null;
  }
  if (otpState.resendInterval) {
    clearInterval(otpState.resendInterval);
    otpState.resendInterval = null;
  }
}

function startCountdownTimer() {
  if (otpState.countdownInterval) clearInterval(otpState.countdownInterval);

  otpState.totalSecondsLeft = 300; // 5 phút
  updateCountdownDisplay(otpState.totalSecondsLeft);

  otpState.countdownInterval = setInterval(() => {
    otpState.totalSecondsLeft--;

    if (otpState.totalSecondsLeft <= 0) {
      clearInterval(otpState.countdownInterval);
      otpState.countdownInterval = null;
      updateCountdownDisplay(0);
      showOtpAlert('Mã xác thực đã hết hạn. Vui lòng nhấn nút "Gửi lại mã OTP".', 'danger');
      disableOtpInputs(true);
      return;
    }

    updateCountdownDisplay(otpState.totalSecondsLeft);
  }, 1000);
}

function updateCountdownDisplay(seconds) {
  const timerEl = document.getElementById('otpCountdownTimer');
  if (!timerEl) return;

  const minutes = Math.floor(seconds / 60);
  const secs = seconds % 60;
  timerEl.textContent = `${String(minutes).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;

  if (seconds <= 60) {
    timerEl.className = 'font-mono font-bold text-sm text-rose-600 animate-pulse';
  } else {
    timerEl.className = 'font-mono font-bold text-sm text-[#0F2545]';
  }
}

function startResendCooldownTimer() {
  const resendBtn = document.getElementById('btnResendOtp');
  if (!resendBtn) return;

  if (otpState.resendInterval) clearInterval(otpState.resendInterval);

  otpState.resendSecondsLeft = 60;
  resendBtn.disabled = true;
  resendBtn.innerHTML = `<span>Gửi lại mã (${otpState.resendSecondsLeft}s)</span>`;

  otpState.resendInterval = setInterval(() => {
    otpState.resendSecondsLeft--;

    if (otpState.resendSecondsLeft <= 0) {
      clearInterval(otpState.resendInterval);
      otpState.resendInterval = null;
      resendBtn.disabled = false;
      resendBtn.innerHTML = `
        <span class="material-symbols-outlined text-[15px]">refresh</span>
        <span>Gửi lại mã OTP</span>
      `;
      return;
    }

    resendBtn.innerHTML = `<span>Gửi lại mã (${otpState.resendSecondsLeft}s)</span>`;
  }, 1000);
}

function disableOtpInputs(disabled) {
  const singleInput = document.getElementById('otpSingleInput');
  if (singleInput) singleInput.disabled = disabled;
  const btn = document.getElementById('btnConfirmOtp');
  if (btn) btn.disabled = disabled;
}

function showOtpAlert(message, type = 'danger') {
  const alertBox = document.getElementById('otpModalAlertBox');
  if (!alertBox) return;

  alertBox.classList.remove('hidden', 'bg-rose-50', 'text-rose-800', 'border-rose-200', 'bg-emerald-50', 'text-emerald-800', 'border-emerald-200');

  if (type === 'success') {
    alertBox.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-emerald-50 text-emerald-800 border border-emerald-200 flex items-center gap-2';
    alertBox.innerHTML = `<span class="material-symbols-outlined text-[18px] shrink-0" aria-hidden="true">check_circle</span><span class="min-w-0"></span>`;
  } else {
    alertBox.className = 'mb-4 p-3 rounded-xl text-xs font-semibold bg-rose-50 text-rose-800 border border-rose-200 flex items-center gap-2';
    alertBox.innerHTML = `<span class="material-symbols-outlined text-[18px] shrink-0" aria-hidden="true">warning</span><span class="min-w-0"></span>`;
  }
  alertBox.lastElementChild.textContent = message;
}

function hideOtpAlert() {
  const alertBox = document.getElementById('otpModalAlertBox');
  if (alertBox) {
    alertBox.classList.add('hidden');
    alertBox.innerHTML = '';
  }
}

// =========================================================================
// 5. XÁC THỰC MÃ OTP (BƯỚC 2: VERIFY OTP)
// =========================================================================
async function handleVerifyOtp() {
  if (otpState.isVerifying) return;

  const otpCode = getEnteredOtp();
  const confirmBtn = document.getElementById('btnConfirmOtp');

  if (otpCode.length < 6) {
    showOtpAlert('Vui lòng nhập đủ 6 chữ số mã xác thực.', 'danger');
    return;
  }

  otpState.isVerifying = true;
  if (confirmBtn) {
    confirmBtn.disabled = true;
    confirmBtn.setAttribute('aria-busy', 'true');
    confirmBtn.innerHTML = `
      <span class="material-symbols-outlined text-[18px] animate-spin motion-reduce:animate-none" aria-hidden="true">progress_activity</span>
      <span>Đang xác thực bảo mật...</span>
    `;
  }
  hideOtpAlert();

  try {
    const response = await fetch('/api/auth/register/verify-otp', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Accept': 'application/json'
      },
      body: JSON.stringify({
        email: otpState.email,
        otp: otpCode
      })
    });

    const data = await response.json().catch(() => ({}));

    if (!response.ok) {
      const errorMsg = data.message || data.error || 'Mã xác thực không chính xác hoặc đã hết hiệu lực.';
      showOtpAlert(errorMsg, 'danger');
      clearOtpInputs();
      return;
    }

    showOtpAlert('Xác thực tài khoản thành công! Đang đăng nhập...', 'success');

    // Lưu phiên đăng nhập
    setAuthSession(data.token, data.user);

    // Chuyển hướng
    const userRole = (data.user && data.user.role) ? data.user.role : otpState.role;
    const targetUrl = data.redirectUrl || DASHBOARD_ROUTES[userRole] || '/pages/home/';

    setTimeout(() => {
      window.location.href = targetUrl;
    }, 500);

  } catch (err) {
    console.debug('Lỗi kết nối khi xác thực OTP:', err);
    showOtpAlert('Không thể kết nối đến máy chủ. Vui lòng kiểm tra lại kết nối mạng.', 'danger');
  } finally {
    otpState.isVerifying = false;
    if (confirmBtn) {
      confirmBtn.disabled = false;
      confirmBtn.removeAttribute('aria-busy');
      confirmBtn.innerHTML = `
        <span>Xác nhận &amp; Đăng nhập</span>
        <span class="material-symbols-outlined text-[18px]" aria-hidden="true">arrow_forward</span>
      `;
    }
  }
}

// =========================================================================
// 6. GỬI LẠI MÃ OTP (RESEND OTP)
// =========================================================================
async function handleResendOtp() {
  const resendBtn = document.getElementById('btnResendOtp');
  if (!resendBtn || resendBtn.disabled) return;

  hideOtpAlert();
  clearOtpInputs();
  disableOtpInputs(false);

  try {
    const response = await fetch('/api/auth/register/resend-otp', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Accept': 'application/json'
      },
      body: JSON.stringify({ email: otpState.email })
    });

    const data = await response.json().catch(() => ({}));

    if (!response.ok) {
      const errorMsg = data.message || data.error || 'Không thể gửi lại mã xác thực. Vui lòng thử lại sau.';
      showOtpAlert(errorMsg, 'danger');
      return;
    }

    showToast('Mã xác thực mới đã được gửi vào Gmail của bạn.', 'success');
    showOtpAlert('Mã xác thực mới đã được gửi lại vào Gmail của bạn.', 'success');

    startCountdownTimer();
    startResendCooldownTimer();

  } catch (err) {
    console.debug('Lỗi khi gửi lại OTP:', err);
    showOtpAlert('Lỗi kết nối đến máy chủ. Vui lòng thử lại sau.', 'danger');
  }
}

// =========================================================================
// 7. KHỞI TẠO DOM & LẮNG NGHE SỰ KIỆN (DOM READY)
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

  // Khởi tạo form và các ô số OTP
  // Nút "Trở thành gia sư" mở /register?role=tutor: chọn sẵn vai trò Gia sư
  if (new URLSearchParams(location.search).get('role') === 'tutor') {
    const tutorRole = document.querySelector('input[name="userRole"][value="ROLE_TUTOR"]');
    if (tutorRole) tutorRole.checked = true;
  }
  const googleRegisterBtn = document.getElementById('btnGoogleRegister');
  const syncGoogleRegisterHref = () => {
    if (!googleRegisterBtn) return;
    const selectedRole = document.querySelector('input[name="userRole"]:checked')?.value || 'ROLE_LEARNER';
    googleRegisterBtn.setAttribute('href', buildGoogleOAuthUrl(selectedRole));
  };
  syncGoogleRegisterHref();
  document.querySelectorAll('input[name="userRole"]').forEach(radio => {
    radio.addEventListener('change', syncGoogleRegisterHref);
  });
  googleRegisterBtn?.addEventListener('click', syncGoogleRegisterHref);
  initRegistrationForm();
  initPasswordVisibilityToggles();
  initOtpInputs();

  // Nút xác nhận OTP
  document.getElementById('btnConfirmOtp')?.addEventListener('click', handleVerifyOtp);

  // Nút gửi lại OTP
  document.getElementById('btnResendOtp')?.addEventListener('click', handleResendOtp);

  // Nút đổi email / đóng modal
  document.getElementById('btnChangeEmail')?.addEventListener('click', closeOtpModal);
  document.getElementById('btnCloseOtpModal')?.addEventListener('click', closeOtpModal);
});
