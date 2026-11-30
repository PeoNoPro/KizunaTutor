import { test } from 'node:test';
import assert from 'node:assert/strict';
import { validatePassword, validateFullName } from '../js/auth-validation.js';

test('validatePassword chấp nhận mật khẩu mạnh hợp lệ', () => {
  assert.equal(validatePassword('Strong@123').valid, true);
  assert.equal(validatePassword('Kizuna!2026').valid, true);
});

test('validatePassword từ chối mật khẩu yếu, có khoảng trắng hoặc vượt 72 bytes', () => {
  assert.equal(validatePassword('Ab1@xyz').valid, false);
  assert.equal(validatePassword('A'.repeat(70) + 'a1@').valid, false);
  assert.equal(validatePassword('Á'.repeat(36) + 'a1@').valid, false);
  assert.equal(validatePassword('Strong @123').valid, false);
  assert.equal(validatePassword('strong@123').valid, false);
  assert.equal(validatePassword('STRONG@123').valid, false);
  assert.equal(validatePassword('Strong@abc').valid, false);
  assert.equal(validatePassword('Strong1234').valid, false);
});

test('validateFullName chấp nhận tên tiếng Việt/Nhật hợp lệ và chặn ký tự nguy hiểm', () => {
  assert.equal(validateFullName('Nguyễn Văn Ánh').valid, true);
  assert.equal(validateFullName('田中 太郎').valid, true);
  assert.equal(validateFullName("O'Connor-Lee").valid, true);

  assert.equal(validateFullName('A').valid, false);
  assert.equal(validateFullName('A'.repeat(101)).valid, false);
  assert.equal(validateFullName('<script>alert(1)</script>').valid, false);
  assert.equal(validateFullName('Nguyen Van 123').valid, false);
});
