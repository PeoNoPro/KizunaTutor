import { test } from 'node:test';
import assert from 'node:assert/strict';
import { apiClient, enrichFlashcardItem, extractKanaReadingsFromText, updateFlashcardFrontBack } from '../js/apiClient.js';

test('extractKanaReadingsFromText trích xuất chuẩn xác các cụm Kana', () => {
  assert.deepEqual(extractKanaReadingsFromText('べんきょう, Học tập'), ['べんきょう']);
  assert.deepEqual(extractKanaReadingsFromText('ニチ, ジツ • Mặt trời'), ['ニチ', 'ジツ']);
  assert.deepEqual(extractKanaReadingsFromText('ひ, -び, ほ- (Lửa)'), ['ひ', 'び', 'ほ']);
  assert.deepEqual(extractKanaReadingsFromText('Mặt trời không có kana'), []);
});

test('enrichFlashcardItem tự động gán reading nếu từ vựng mặt trước là Kana thuần', () => {
  const card = enrichFlashcardItem({
    char: 'こんにちは',
    meaning: 'Xin chào'
  });
  assert.equal(card.char, 'こんにちは');
  assert.equal(card.reading, 'こんにちは');
  assert.equal(card.meaning, 'Xin chào');
  assert.ok(card.id, 'Phải tự sinh ID nếu thiếu');
});

test('enrichFlashcardItem trích xuất reading khi nạp thẻ 2 cột chứa kana ở mặt sau', () => {
  const card = enrichFlashcardItem({
    char: '勉強',
    meaning: 'べんきょう, Việc học tập'
  });
  assert.equal(card.char, '勉強');
  assert.equal(card.reading, 'べんきょう');
  assert.equal(card.meaning, 'べんきょう, Việc học tập');
});

test('enrichFlashcardItem giữ nguyên reading rõ ràng khi nạp thẻ 3 cột', () => {
  const card = enrichFlashcardItem({
    char: '猫',
    reading: 'ねこ',
    meaning: 'Con mèo'
  });
  assert.equal(card.char, '猫');
  assert.equal(card.reading, 'ねこ');
  assert.equal(card.meaning, 'Con mèo');
});

test('enrichFlashcardItem bóc tách chuẩn khi nạp thẻ đa cột Kanji đầy đủ', () => {
  const card = enrichFlashcardItem({
    char: '日',
    hanViet: 'NHẬT',
    onyomi: 'ニチ, ジツ',
    kunyomi: 'ひ, -び',
    meaning: 'Mặt trời, ngày',
    jlpt: 'N5'
  });
  assert.equal(card.char, '日');
  assert.equal(card.hanViet, 'NHẬT');
  assert.equal(card.reading, 'ニチ');
  assert.equal(card.jlpt, 'N5');
});

test('enrichFlashcardItem an toàn khi dữ liệu rỗng hoặc thiếu trường', () => {
  const card = enrichFlashcardItem({});
  assert.equal(card.char, '');
  assert.equal(card.reading, '');
  assert.equal(card.meaning, '');
  assert.ok(card.id);
});

test('Tương thích Minigame Bắn chữ: Thẻ từ vựng và chữ Hán sau khi enrich đều có target bắn hợp lệ', () => {
  // 1. Thẻ từ vựng ghép Kanji: 勉強
  const vocabCard = enrichFlashcardItem({
    char: '勉強',
    meaning: 'べんきょう, Việc học tập'
  });
  const vocabKana = extractKanaReadingsFromText(vocabCard.reading);
  assert.ok(vocabKana.length > 0, 'Phải có Kana target để bắn từ vựng');
  assert.equal(vocabKana[0], 'べんきょう');

  // 2. Thẻ thuần Kana: ありがとう
  const kanaCard = enrichFlashcardItem({
    char: 'ありがとう',
    meaning: 'Cảm ơn'
  });
  assert.equal(kanaCard.reading, 'ありがとう');

  // 3. Thẻ Kanji đầy đủ: 水
  const kanjiCard = enrichFlashcardItem({
    char: '水',
    hanViet: 'THỦY',
    onyomi: 'スイ',
    kunyomi: 'みず',
    meaning: 'Nước',
    jlpt: 'N5'
  });
  assert.equal(kanjiCard.reading, 'スイ');
  assert.equal(kanjiCard.hanViet, 'THỦY');
  const kanjiKana = extractKanaReadingsFromText(kanjiCard.reading);
  assert.equal(kanjiKana[0], 'スイ');
});

test('updateFlashcardFrontBack cập nhật mặt trước/sau và giữ nguyên Hán-Việt, On, Kun, JLPT cũ', () => {
  const existing = {
    id: 'card-1',
    char: '水',
    front: '水',
    hanViet: 'THỦY',
    onyomi: 'スイ',
    kunyomi: 'みず',
    meaning: 'Nước',
    jlpt: 'N5'
  };
  const updated = updateFlashcardFrontBack(existing, '  火  ', '  Lửa  ');
  assert.equal(updated.id, 'card-1');
  assert.equal(updated.char, '火');
  assert.equal(updated.front, '火');
  assert.equal(updated.meaning, 'Lửa');
  assert.equal(updated.hanViet, 'THỦY');
  assert.equal(updated.onyomi, 'スイ');
  assert.equal(updated.kunyomi, 'みず');
  assert.equal(updated.jlpt, 'N5');
});

test('updateFlashcardFrontBack trả null nếu mặt trước rỗng và đặt "—" nếu mặt sau rỗng', () => {
  assert.equal(updateFlashcardFrontBack({ char: '水' }, '   ', 'Nước'), null);
  const updated = updateFlashcardFrontBack({ char: '水', jlpt: 'N5' }, '山', '   ');
  assert.equal(updated.char, '山');
  assert.equal(updated.meaning, '—');
  assert.equal(updated.jlpt, 'N5');
});

test('updateFlashcardFrontBack đồng bộ lại reading cho thẻ Kana thuần hoặc 2 cột và không mutate object gốc', () => {
  const kanaCard = { id: 'k1', char: 'こんにちは', front: 'こんにちは', reading: 'こんにちは', meaning: 'Xin chào', jlpt: 'N5' };
  const updatedKana = updateFlashcardFrontBack(kanaCard, 'おはよう', 'Chào buổi sáng');
  assert.equal(updatedKana.reading, 'おはよう');
  assert.equal(kanaCard.char, 'こんにちは');

  const vocabCard = { id: 'v1', char: '勉強', front: '勉強', reading: 'べんきょう', meaning: 'べんきょう, Học tập', jlpt: 'N4' };
  const updatedVocab = updateFlashcardFrontBack(vocabCard, '練習', 'れんしゅう, Luyện tập');
  assert.equal(updatedVocab.reading, 'れんしゅう');
  assert.equal(updatedVocab.jlpt, 'N4');
});

test('apiClient.mergeDecks gửi header xác thực và ném lỗi khi server trả HTTP lỗi', async () => {
  const origFetch = globalThis.fetch;
  const origStorage = globalThis.localStorage;
  globalThis.localStorage = {
    getItem: (k) => (k === 'kizuna_token' ? 'jwt-test-123' : null),
    setItem: () => {}
  };
  let capturedHeaders = null;
  try {
    globalThis.fetch = async (_url, opts) => {
      capturedHeaders = opts.headers;
      return {
        ok: false,
        status: 405,
        json: async () => ({ message: 'Method Not Allowed' })
      };
    };
    await assert.rejects(() => apiClient.mergeDecks('a', 'b', true), /Method Not Allowed|405/);
    assert.equal(capturedHeaders.Authorization, 'Bearer jwt-test-123');
  } finally {
    globalThis.fetch = origFetch;
    globalThis.localStorage = origStorage;
  }
});
