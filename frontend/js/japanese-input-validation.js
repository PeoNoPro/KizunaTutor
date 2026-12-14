/**
 * KizunaTutor - Chuẩn hóa và kiểm tra đầu vào tiếng Nhật dùng chung cho AI Reading & AI Writing.
 */

const JAPANESE_CHAR_REGEX = /[\u3040-\u309F\u30A0-\u30FF\u4E00-\u9FAF]/;

export function normalizeJapaneseInput(text) {
  if (typeof text !== 'string') return '';
  return text
    .replace(/\r\n?/g, '\n')
    .replace(/[ \t]+$/gm, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

export function validateJapaneseInput(rawText, { maxLength = 3000 } = {}) {
  const normalizedText = normalizeJapaneseInput(rawText);

  if (!normalizedText) {
    return {
      valid: false,
      normalizedText: '',
      message: 'Vui lòng nhập đoạn văn bản tiếng Nhật cần phân tích.'
    };
  }

  if (normalizedText.length > maxLength) {
    return {
      valid: false,
      normalizedText,
      message: `Đoạn văn tối đa ${maxLength} ký tự (hiện có ${normalizedText.length} ký tự).`
    };
  }

  const asciiNormalized = normalizedText.normalize('NFD').replace(/[\u0300-\u036f]/g, '');

  const isGibberish =
    /^[\d\s.,!?_\-+/*=~@#$%^&()[\]{}|<>:;'"`~・…！？。、]+$/.test(normalizedText) ||
    /^(.)\1{3,}$/.test(normalizedText) ||
    /^(.{2,4})\1{2,}$/.test(normalizedText) ||
    /^(.{2,4})\1{2,}$/.test(asciiNormalized) ||
    /^[b-df-hj-np-tv-z]{5,}$/i.test(asciiNormalized) ||
    /(asdfgh|qwerty|zxcvbn|qazwsx|123456|poiuyt|lkjhgf)/i.test(asciiNormalized) ||
    /^(あいうえお|かきくけこ|さしすせそ|たちつてと|なにぬねの|はひふへほ|まみむめも|らりるれろ|アイウエオ)+$/.test(normalizedText);

  if (isGibberish) {
    return {
      valid: false,
      normalizedText,
      message: 'Nội dung bạn nhập là ký tự ngẫu nhiên hoặc vô nghĩa. Vui lòng nhập đoạn văn tiếng Nhật có nghĩa.'
    };
  }

  if (!JAPANESE_CHAR_REGEX.test(normalizedText)) {
    return {
      valid: false,
      normalizedText,
      message: 'Vui lòng nhập văn bản bằng tiếng Nhật (Hiragana, Katakana hoặc Kanji) để AI phân tích.'
    };
  }

  return {
    valid: true,
    normalizedText,
    message: ''
  };
}
