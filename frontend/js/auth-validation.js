/**
 * KizunaTutor - Quy tắc kiểm tra đầu vào dùng chung cho Đăng ký, Quên mật khẩu & Đổi mật khẩu lần đầu.
 * Đồng bộ hoàn toàn với @ValidPassword và RegisterRequest ở backend.
 */

const utf8Encoder = new TextEncoder();

export const PASSWORD_MAX_BYTES = 72;
export const PASSWORD_MIN_LENGTH = 8;

const FULL_NAME_REGEX = /^[\p{L}\s'-]+$/u;

export function validatePassword(password) {
  if (typeof password !== 'string' || password.length === 0) {
    return { valid: false, message: 'Vui lòng nhập mật khẩu.' };
  }

  if (password.length < PASSWORD_MIN_LENGTH || password.length > PASSWORD_MAX_BYTES) {
    return {
      valid: false,
      message: 'Mật khẩu phải có độ dài từ 8 đến 72 ký tự.'
    };
  }

  if (utf8Encoder.encode(password).length > PASSWORD_MAX_BYTES) {
    return {
      valid: false,
      message: 'Mật khẩu vượt quá giới hạn 72 bytes.'
    };
  }

  if (/\s/.test(password)) {
    return {
      valid: false,
      message: 'Mật khẩu không được chứa khoảng trắng.'
    };
  }

  if (!/[A-Z]/.test(password) || !/[a-z]/.test(password) || !/[0-9]/.test(password) || !/[^A-Za-z0-9\s]/.test(password)) {
    return {
      valid: false,
      message: 'Mật khẩu phải gồm chữ hoa, chữ thường, chữ số và ký tự đặc biệt.'
    };
  }

  return { valid: true, message: '' };
}

export function validateFullName(fullName) {
  const trimmed = typeof fullName === 'string' ? fullName.trim() : '';
  if (!trimmed) {
    return { valid: false, message: 'Họ và tên không được để trống.' };
  }

  if (trimmed.length < 2 || trimmed.length > 100) {
    return { valid: false, message: 'Họ và tên phải có độ dài từ 2 đến 100 ký tự.' };
  }

  if (!FULL_NAME_REGEX.test(trimmed)) {
    return {
      valid: false,
      message: "Họ và tên chỉ được chứa chữ cái, khoảng trắng, dấu '-' hoặc \"'\"."
    };
  }

  return { valid: true, message: '' };
}
