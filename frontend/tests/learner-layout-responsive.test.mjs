import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const rootDir = path.resolve(import.meta.dirname, '..');
const readNormalized = (relPath) =>
  fs.readFileSync(path.join(rootDir, relPath), 'utf8').replace(/\r\n/g, '\n');

const learnerLayoutSrc = readNormalized('components/learner-layout/learner-layout.js');
const learnerFrameCss = readNormalized('styles/learner-frame.css');
const globalCss = readNormalized('styles/global.css');
const sidebarRouterSrc = readNormalized('js/sidebarRouter.js');
const learnerFrameUtilitiesCss = readNormalized('styles/learner-frame-utilities.css');

test('learner-layout.js và global.css không dùng transform: translateZ(0) trên #learnerSidebar và dùng mốc 1023px', () => {
  for (const [name, content] of [
    ['learner-layout.js', learnerLayoutSrc],
    ['global.css', globalCss]
  ]) {
    assert.equal(
      content.includes('transform: translateZ(0)'),
      false,
      `${name} không được đặt transform: translateZ(0) vì sẽ ghi đè -translate-x-full`
    );
    assert.ok(
      content.includes('@media (max-width: 1023px)'),
      `${name} phải dùng @media (max-width: 1023px) cho #learnerSidebarContainer`
    );
  }
});

test('learner-layout.js dùng breakpoint lg (1024px), có guard trùng lặp và đóng drawer khi qua 1024px', () => {
  assert.ok(learnerLayoutSrc.includes('lg:static lg:translate-x-0'));
  assert.equal(learnerLayoutSrc.includes('md:static md:translate-x-0'), false);

  assert.ok(learnerLayoutSrc.includes('id="btnCloseSidebarMobile" class="lg:hidden'));
  assert.ok(learnerLayoutSrc.includes('id="btnOpenSidebarMobile" class="lg:hidden'));
  assert.ok(learnerLayoutSrc.includes('id="learnerSidebarBackdrop"\n         class="fixed inset-0 bg-black/40 z-30 hidden lg:hidden'));

  assert.ok(learnerLayoutSrc.includes("'lg:overflow-auto'"));
  assert.equal(learnerLayoutSrc.includes("'md:overflow-auto'"), false);

  assert.ok(learnerLayoutSrc.includes("currentSidebar && !currentSidebar.classList.contains('-translate-x-full')"));
  assert.ok(learnerLayoutSrc.includes("matchMedia('(min-width: 1024px)')"));
});

test('sidebarRouter.js xóa lg:overflow-auto thay vì md:overflow-auto khi đóng sidebar', () => {
  assert.ok(sidebarRouterSrc.includes("document.body.classList.remove('overflow-hidden', 'lg:overflow-auto')"));
  assert.equal(sidebarRouterSrc.includes("'md:overflow-auto'"), false);
});

test('learner-frame.css và learner-frame-utilities.css hỗ trợ đầy đủ mốc 1024px / 1023px', () => {
  assert.ok(learnerFrameCss.includes('@media(min-width:1024px)'));
  assert.ok(learnerFrameCss.includes('@media(max-width:1023px)'));
  assert.equal(learnerFrameCss.includes('768px'), false);
  assert.equal(learnerFrameCss.includes('767px'), false);
  assert.ok(learnerFrameUtilitiesCss.includes('.learner-frame.lg\\:overflow-auto{overflow:auto}'));
});
