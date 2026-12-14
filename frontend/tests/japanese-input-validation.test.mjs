import { test } from 'node:test';
import assert from 'node:assert/strict';
import { normalizeJapaneseInput, validateJapaneseInput } from '../js/japanese-input-validation.js';

test('normalizeJapaneseInput chuẩn hóa xuống dòng và khoảng trắng thừa', () => {
  const input = '  今日はいい天気ですね。  \r\n\r\n\r\n  明日も晴れるといいです。  ';
  assert.equal(normalizeJapaneseInput(input), '今日はいい天気ですね。\n\n  明日も晴れるといいです。');
});

test('validateJapaneseInput chấp nhận đoạn văn tiếng Nhật hợp lệ', () => {
  const res = validateJapaneseInput('毎日日本語を勉強しています。図書館で本を読みます。', { maxLength: 3000 });
  assert.equal(res.valid, true);
});

test('validateJapaneseInput chặn nội dung rỗng, quá dài, vô nghĩa và không phải tiếng Nhật', () => {
  assert.equal(validateJapaneseInput('   ').valid, false);
  assert.equal(validateJapaneseInput('あ'.repeat(3001), { maxLength: 3000 }).valid, false);
  assert.equal(validateJapaneseInput('123456789').valid, false);
  assert.equal(validateJapaneseInput('asdfghjkl').valid, false);
  assert.equal(validateJapaneseInput('あいうえお').valid, false);
  assert.equal(validateJapaneseInput('Hom nay troi dep qua').valid, false);
});
