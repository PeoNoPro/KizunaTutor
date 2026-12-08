import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const rootDir = path.resolve(import.meta.dirname, '..');
const learnerLayoutSrc = fs.readFileSync(
  path.join(rootDir, 'components/learner-layout/learner-layout.js'),
  'utf8'
);
const learnerFrameCss = fs.readFileSync(
  path.join(rootDir, 'styles/learner-frame.css'),
  'utf8'
);

test('learner-layout.js không dùng transform: translateZ(0) trên #learnerSidebar và dùng mốc 1023px cho #learnerSidebarContainer', () => {
  assert.equal(
    learnerLayoutSrc.includes('transform: translateZ(0)'),
    false,
    '#learnerSidebar không được đặt transform: translateZ(0) vì sẽ ghi đè -translate-x-full'
  );
  assert.ok(
    learnerLayoutSrc.includes('@media (max-width: 1023px)'),
    '#learnerSidebarContainer phải dùng @media (max-width: 1023px) khớp với mốc lg'
  );
});

test('learner-layout.js dùng breakpoint lg (1024px) cho sidebar, backdrop, nút mở/đóng và body overflow', () => {
  assert.ok(learnerLayoutSrc.includes('lg:static lg:translate-x-0'));
  assert.equal(learnerLayoutSrc.includes('md:static md:translate-x-0'), false);

  assert.ok(learnerLayoutSrc.includes('id="btnCloseSidebarMobile" class="lg:hidden'));
  assert.ok(learnerLayoutSrc.includes('id="btnOpenSidebarMobile" class="lg:hidden'));
  assert.ok(learnerLayoutSrc.includes('id="learnerSidebarBackdrop"\n         class="fixed inset-0 bg-black/40 z-30 hidden lg:hidden'));

  assert.ok(learnerLayoutSrc.includes("'lg:overflow-auto'"));
  assert.equal(learnerLayoutSrc.includes("'md:overflow-auto'"), false);
});

test('learner-frame.css dùng mốc 1024px / 1023px đồng bộ với khung gia sư', () => {
  assert.ok(learnerFrameCss.includes('@media(min-width:1024px)'));
  assert.ok(learnerFrameCss.includes('@media(max-width:1023px)'));
  assert.equal(learnerFrameCss.includes('768px'), false);
  assert.equal(learnerFrameCss.includes('767px'), false);
});
