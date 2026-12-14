import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { escapeHtml, getTutorInitials } from '../pages/home/home-helpers.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const frontendDir = path.resolve(__dirname, '..');

test('tiện ích giao diện trang chủ: chữ viết tắt tên và escapeHtml', () => {
  assert.equal(getTutorInitials('Nguyễn Thu Hà'), 'NH');
  assert.equal(getTutorInitials('Kenji'), 'KE');
  assert.equal(getTutorInitials(''), 'GS');
  assert.equal(escapeHtml('<script>alert("x")</script>'), '&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;');
});

test('hợp đồng HTML/JS trang chủ tuân thủ component dùng chung, đầy đủ anchor và không rò rỉ nội bộ', async () => {
  const html = await readFile(path.join(frontendDir, 'pages/home/index.html'), 'utf8');
  const homeJs = await readFile(path.join(frontendDir, 'pages/home/home.js'), 'utf8');

  // Bắt buộc dùng placeholder cho Header & Footer dùng chung
  assert.ok(html.includes('id="header-placeholder"'));
  assert.ok(html.includes('id="footer-placeholder"'));
  assert.ok(!/<header[\s>]/i.test(html), 'Không hardcode thẻ <header> vào pages/home/index.html');
  assert.ok(!/<footer[\s>]/i.test(html), 'Không hardcode thẻ <footer> vào pages/home/index.html');

  // Phải có đủ các anchor mà Header & Footer trỏ tới
  for (const anchor of ['id="kham-pha-gia-su"', 'id="chuyen-de"','id="cach-hoat-dong"', 'id="tro-thanh-gia-su"', 'id="ho-tro"']) {
    assert.ok(html.includes(anchor), `Thiếu anchor ${anchor} trên trang chủ`);
  }

  // Không dùng inline style/onclick, không dùng uppercase, không lộ mã nội bộ hay số liệu bịa 450+
  for (const [label, content] of [['index.html', html], ['home.js', homeJs]]) {
    assert.ok(!/\sonclick\s*=|\sstyle\s*=/i.test(content), `${label} không được dùng thuộc tính nội tuyến onclick/style`);
    assert.ok(!/\buppercase\b/.test(content), `${label} không được dùng class uppercase trên UI tiếng Việt`);
    assert.ok(!/ROLE_|BAD_CREDENTIALS|NullPointerException|450\+/.test(content), `${label} không được chứa mã nội bộ hoặc số liệu tĩnh 450+`);
  }

  assert.ok(!html.includes('Chữ Hán tiêu biểu'), 'Không hiển thị thẻ chữ Hán nổi trên banner trang chủ');
  assert.ok(!html.includes('Thử luyện viết Shodo'), 'Không hiển thị nút Thử luyện viết Shodo trên banner trang chủ');
  assert.ok(!html.includes('Hanko Stamp'), 'Không hiển thị con dấu Hanko 絆 Kizuna trên banner trang chủ');
  assert.ok(!html.includes('Muốn tự ôn luyện?'), 'Không hiển thị thanh gợi ý Kho Kanji & AI miễn phí trong thẻ tìm kiếm nhanh');
  assert.ok(!html.includes('QUICK SEARCH DOCK'), 'Tìm kiếm nhanh nằm trong thẻ bên trái hero thay vì dock tách rời bên dưới');
  // Khối giới thiệu công cụ hỗ trợ học tập (bản thu gọn, chi tiết ở /cong-cu-hoc-tap)
  assert.ok(html.includes('id="cong-cu-hoc-tap"'), 'Thiếu khối Không gian hỗ trợ học tập trên trang chủ');
  assert.ok(html.includes('href="/cong-cu-hoc-tap"'), 'Khối công cụ học tập phải dẫn sang trang giới thiệu /cong-cu-hoc-tap');
});
