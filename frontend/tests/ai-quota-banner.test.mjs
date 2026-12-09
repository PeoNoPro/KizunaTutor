import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {
  fetchMyAiQuota,
  formatAiQuotaBannerState,
  formatResetHourVn,
  getAiQuotaStickerSrc,
  syncAiQuotaUi,
} from '../js/ai-quota-banner.js';

test('formatResetHourVn formats ISO offset timestamp in Vietnam time', () => {
  assert.equal(formatResetHourVn('2026-12-10T00:00:00+07:00'), '00:00');
  assert.equal(formatResetHourVn('2026-12-09T17:00:00Z'), '00:00');
  assert.equal(formatResetHourVn(null), '00:00');
});

test('formatAiQuotaBannerState handles unlimited accounts', () => {
  assert.deepEqual(formatAiQuotaBannerState({ unlimited: true }), {
    blocked: false,
    tone: 'unlimited',
    text: 'Không giới hạn số lần sử dụng chức năng này.',
  });
});

test('formatAiQuotaBannerState shows remaining count when quota available', () => {
  assert.deepEqual(
    formatAiQuotaBannerState({
      unlimited: false,
      dailyLimit: 20,
      remaining: 7,
      resetAt: '2026-12-10T00:00:00+07:00',
    }),
    {
      blocked: false,
      tone: 'info',
      text: 'Bạn còn 7 lần sử dụng chức năng này.',
    }
  );
});

test('formatAiQuotaBannerState blocks and shows reset time when quota exhausted', () => {
  assert.deepEqual(
    formatAiQuotaBannerState({
      unlimited: false,
      dailyLimit: 20,
      remaining: 0,
      resetAt: '2026-12-10T00:00:00+07:00',
    }),
    {
      blocked: true,
      tone: 'warning',
      text: 'Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc 00:00.',
    }
  );
});

test('formatAiQuotaBannerState blocks with reason when learner has no eligible plan', () => {
  const reason = 'Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI.';
  assert.deepEqual(
    formatAiQuotaBannerState({
      unlimited: false,
      dailyLimit: 0,
      remaining: 0,
      reason,
    }),
    {
      blocked: true,
      tone: 'warning',
      text: reason,
    }
  );
});

test('fetchMyAiQuota unwraps data payload and returns null on non-OK', async () => {
  const origFetch = globalThis.fetch;
  try {
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({ data: { remaining: 5, unlimited: false } }),
    });
    assert.deepEqual(await fetchMyAiQuota(), { remaining: 5, unlimited: false });

    globalThis.fetch = async () => ({ ok: false, status: 401 });
    assert.equal(await fetchMyAiQuota(), null);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test('getAiQuotaStickerSrc returns thumbs-up capybara for info/unlimited and shocked capybara for warning', () => {
  assert.equal(
    getAiQuotaStickerSrc('info'),
    encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png')
  );
  assert.equal(
    getAiQuotaStickerSrc('unlimited'),
    encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png')
  );
  assert.equal(
    getAiQuotaStickerSrc('warning'),
    encodeURI('/assets/stickers/Capybara Samurai Bị Sốc.png')
  );
});

test('syncAiQuotaUi applies tone classes to bubbleEl and updates stickerEl.src when provided', async () => {
  const origFetch = globalThis.fetch;
  const bannerClasses = new Set(['hidden']);
  const bubbleClasses = new Set();
  const makeClassList = (set) => ({
    remove: (...cls) => cls.forEach((c) => set.delete(c)),
    add: (...cls) => cls.forEach((c) => set.add(c)),
  });
  const bannerEl = { classList: makeClassList(bannerClasses) };
  const bubbleEl = { classList: makeClassList(bubbleClasses) };
  const stickerEl = { src: '' };
  const textEl = { textContent: '' };

  try {
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({ data: { unlimited: false, dailyLimit: 10, remaining: 5 } }),
    });
    await syncAiQuotaUi({ bannerEl, bubbleEl, stickerEl, textEl });
    assert.equal(bannerClasses.has('hidden'), false);
    assert.equal(bannerClasses.has('bg-sky-50'), false);
    assert.equal(bubbleClasses.has('bg-sky-50'), true);
    assert.equal(
      stickerEl.src,
      encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png')
    );
  } finally {
    globalThis.fetch = origFetch;
  }
});

test('ai-reading and ai-writing place Capybara quota bubble inline before Clear and Submit buttons', () => {
  const rootDir = path.resolve(import.meta.dirname, '..');
  for (const [relPath, clearId, submitId] of [
    ['pages/ai-reading/index.html', 'id="btnClearInput"', 'id="btnAnalyzeReading"'],
    ['pages/ai-writing/index.html', 'id="btnClearWriting"', 'id="btnSubmitCheck"'],
  ]) {
    const html = fs.readFileSync(path.join(rootDir, relPath), 'utf8').replace(/\r\n/g, '\n');
    const bannerIdx = html.indexOf('id="aiQuotaBanner"');
    const stickerIdx = html.indexOf('id="aiQuotaSticker"');
    const bubbleIdx = html.indexOf('id="aiQuotaBubble"');
    const clearIdx = html.indexOf(clearId);
    const submitIdx = html.indexOf(submitId);
    assert.ok(bannerIdx > -1 && stickerIdx > bannerIdx && bubbleIdx > stickerIdx, `${relPath} missing Capybara bubble`);
    assert.ok(clearIdx > bubbleIdx && submitIdx > clearIdx, `${relPath} order must be Capybara -> Clear -> Submit`);
  }
});

test('syncAiQuotaUi updates DOM text, banner classes, and disables button when exhausted', async () => {
  const origFetch = globalThis.fetch;
  const classSet = new Set(['hidden']);
  const bannerEl = {
    classList: {
      remove: (...cls) => cls.forEach((c) => classSet.delete(c)),
      add: (...cls) => cls.forEach((c) => classSet.add(c)),
    },
  };
  const textEl = { textContent: '' };
  const btnClasses = new Set();
  const submitBtn = {
    disabled: false,
    dataset: {},
    classList: {
      toggle: (c, on) => (on ? btnClasses.add(c) : btnClasses.delete(c)),
    },
  };

  try {
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({
        data: { unlimited: false, dailyLimit: 10, remaining: 0, resetAt: '2026-12-10T00:00:00+07:00' },
      }),
    });
    const state = await syncAiQuotaUi({ bannerEl, textEl, submitBtn });
    assert.equal(state.blocked, true);
    assert.equal(textEl.textContent, 'Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc 00:00.');
    assert.equal(submitBtn.disabled, true);
    assert.equal(submitBtn.dataset.quotaBlocked, 'true');
    assert.equal(classSet.has('hidden'), false);
    assert.equal(btnClasses.has('cursor-not-allowed'), true);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test('getAiQuotaStickerSrc returns thumbs-up capybara for info/unlimited and shocked capybara for warning', () => {
  assert.equal(
    getAiQuotaStickerSrc('info'),
    encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png')
  );
  assert.equal(
    getAiQuotaStickerSrc('unlimited'),
    encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png')
  );
  assert.equal(
    getAiQuotaStickerSrc('warning'),
    encodeURI('/assets/stickers/Capybara Samurai Bị Sốc.png')
  );
});

test('syncAiQuotaUi applies tone classes to bubbleEl and updates stickerEl.src when provided', async () => {
  const origFetch = globalThis.fetch;
  const bannerClasses = new Set(['hidden']);
  const bubbleClasses = new Set();
  const makeClassList = (set) => ({
    remove: (...cls) => cls.forEach((c) => set.delete(c)),
    add: (...cls) => cls.forEach((c) => set.add(c)),
  });
  const bannerEl = { classList: makeClassList(bannerClasses) };
  const bubbleEl = { classList: makeClassList(bubbleClasses) };
  const stickerEl = { src: '' };
  const textEl = { textContent: '' };

  try {
    globalThis.fetch = async () => ({
      ok: true,
      json: async () => ({ data: { unlimited: false, dailyLimit: 10, remaining: 5 } }),
    });
    await syncAiQuotaUi({ bannerEl, bubbleEl, stickerEl, textEl });
    assert.equal(bannerClasses.has('hidden'), false);
    assert.equal(bannerClasses.has('bg-sky-50'), false);
    assert.equal(bubbleClasses.has('bg-sky-50'), true);
    assert.equal(
      stickerEl.src,
      encodeURI('/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png')
    );
  } finally {
    globalThis.fetch = origFetch;
  }
});

test('ai-reading and ai-writing place Capybara quota bubble inline before Clear and Submit buttons', () => {
  const rootDir = path.resolve(import.meta.dirname, '..');
  for (const [relPath, clearId, submitId] of [
    ['pages/ai-reading/index.html', 'id="btnClearInput"', 'id="btnAnalyzeReading"'],
    ['pages/ai-writing/index.html', 'id="btnClearWriting"', 'id="btnSubmitCheck"'],
  ]) {
    const html = fs.readFileSync(path.join(rootDir, relPath), 'utf8').replace(/\r\n/g, '\n');
    const bannerIdx = html.indexOf('id="aiQuotaBanner"');
    const stickerIdx = html.indexOf('id="aiQuotaSticker"');
    const bubbleIdx = html.indexOf('id="aiQuotaBubble"');
    const clearIdx = html.indexOf(clearId);
    const submitIdx = html.indexOf(submitId);
    assert.ok(bannerIdx > -1 && stickerIdx > bannerIdx && bubbleIdx > stickerIdx, `${relPath} missing Capybara bubble`);
    assert.ok(clearIdx > bubbleIdx && submitIdx > clearIdx, `${relPath} order must be Capybara -> Clear -> Submit`);
  }
});
