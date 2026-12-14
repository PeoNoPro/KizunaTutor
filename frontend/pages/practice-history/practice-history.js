/**
 * FE-13: trang Lịch sử thi của học viên (tách khỏi trang Luyện đề, 2026-11-18).
 * Mỗi trang 10 lần làm, mới nhất trước; số trang nằm trên địa chỉ (?page=2) để tải lại / quay lại vẫn đúng trang.
 */
import { api, el, dateTime } from '/js/pages/practice-common.js';
import { renderPagination } from '/components/pagination/pagination.js';

const PAGE_SIZES = [10, 20, 50];
let PAGE_SIZE = 10;
// Khung học viên chỉ chép nội dung <main> khi chuyển trang, nên dấu nhận diện nằm ở thẻ bọc bên trong.
const root = document.querySelector('[data-practice-page="history"]');
if (root) init(root);

function init(root) {
  const $ = id => root.querySelector('#' + id);
  // from=history (kèm số trang, số dòng mỗi trang) để nút quay lại ở trang bài làm trở về đúng chỗ này.
  const attemptUrl = id => '/learner/practice/attempt?' + new URLSearchParams({ id, from: 'history', page, size: PAGE_SIZE });
  // Trên địa chỉ đánh số từ 1 cho dễ đọc; API đánh số từ 0.
  let page = Math.max(1, parseInt(new URLSearchParams(location.search).get('page'), 10) || 1);
  const sizeInUrl = Number(new URLSearchParams(location.search).get('size'));
  PAGE_SIZE = PAGE_SIZES.includes(sizeInUrl) ? sizeInUrl : 10;

  function row(item) {
    const link = el('a', undefined, 'pl-attempt'); link.href = attemptUrl(item.attemptId);
    const info = el('div');
    const title = el('strong', `${item.level} · ${item.examTitle || item.modeLabel}${item.wrongOnly ? ' · Làm lại câu sai' : ''}`);
    // Đề đã bị học vụ ẩn: không làm tiếp được nữa, mở ra chỉ để xem lại (bài đang làm sẽ được tự nộp).
    const closed = item.examOpen === false;
    if (closed) title.append(el('span', 'Đề đã ẩn', 'pl-tag'));
    info.append(title, el('small', `${item.sectionLabels.join(', ')} · ${dateTime(item.startedAt)}`));
    const score = el('div', undefined, 'pl-score');
    if (item.submitted) { score.append(document.createTextNode(`${item.correctCount}/${item.questionCount}`), el('small', 'câu đúng')); }
    else score.append(el('span', closed ? 'Chưa nộp' : 'Đang làm', 'pr-badge'));
    link.append(info, score, el('span', item.submitted || closed ? 'Xem lại ›' : 'Làm tiếp ›', 'pr-btn pl-go'));
    return link;
  }

  function go(target) {
    page = target;
    const url = new URL(location.href);
    if (page > 1) url.searchParams.set('page', page); else url.searchParams.delete('page');
    if (PAGE_SIZE !== 10) url.searchParams.set('size', PAGE_SIZE); else url.searchParams.delete('size');
    history.pushState(null, '', url);
    load();
  }

  async function load() {
    const box = $('historyList');
    const pagerContainer = $('historyPaginationContainer');
    box.replaceChildren(el('p', 'Đang tải…', 'pr-empty'));
    try {
      const data = await api(`/learner/practice/attempts?page=${page - 1}&size=${PAGE_SIZE}`);
      const total = Math.max(1, Math.ceil(data.totalElements / PAGE_SIZE));
      if (page > total && data.totalElements) { go(total); return; }   // trang trên địa chỉ vượt quá số trang thật
      box.replaceChildren(...(data.items.length ? data.items.map(row)
        : [el('p', 'Bạn chưa làm bài nào. Vào Luyện đề và bấm "Bắt đầu luyện ngay" để làm bài đầu tiên.', 'pr-empty')]));
      $('historyCount').textContent = data.totalElements ? `${data.totalElements} lần làm · trang ${page}/${total}` : '';
      
      if (pagerContainer) {
        if (data.totalElements > 0) {
          renderPagination(pagerContainer, {
            page: page - 1,
            number: page - 1,
            size: PAGE_SIZE,
            totalElements: data.totalElements,
            totalPages: total
          }, {
            onPage: (p) => go(p + 1),
            onSize: (s) => {
              PAGE_SIZE = s;
              go(1);
            },
            sizes: PAGE_SIZES
          });
        } else {
          pagerContainer.innerHTML = '';
        }
      }
      root.closest('main')?.scrollTo({ top: 0 });
    } catch (error) { box.replaceChildren(el('p', error.message, 'pr-notice')); }
  }

  window.addEventListener('popstate', () => {
    if (!root.isConnected) return;
    page = Math.max(1, parseInt(new URLSearchParams(location.search).get('page'), 10) || 1);
    load();
  });
  load();
}
