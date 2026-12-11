/**
 * Thanh công cụ của danh sách lớp (trang Quản lý lớp học của gia sư và Lớp học của tôi của học viên):
 * ô tìm kiếm, nút lọc trạng thái có số lượng, thanh phân trang và hộp "không có lớp nào khớp".
 * Phần tính toán nằm ở classListView (classroom-helpers.js); file này chỉ vẽ và gắn sự kiện.
 */
import { renderPagination } from '/components/pagination/pagination.js';
import { CLASS_FILTERS, classListView, defaultClassFilter } from './classroom-helpers.js';

/**
 * Vẽ nút lọc + phân trang theo `filter` ({ status, keyword, page }, sửa trực tiếp) rồi trả về trang lớp cần vẽ.
 * - `status` null (vừa mở trang) thì chọn mặc định bằng defaultClassFilter.
 * - `onChange` được gọi sau mỗi lần người dùng đổi lọc / trang / tìm kiếm để trang vẽ lại danh sách.
 */
export function renderClassListControls({ list, filter, nameOf, preferPending = false, els, onChange }) {
  if (!filter.status) filter.status = defaultClassFilter(list, { preferPending });
  let view = classListView(list, { ...filter, nameOf });
  // Mục đang chọn vừa hết lớp (vd học viên vừa xác nhận lớp cuối cùng đang chờ) mà không tìm gì: về mục mặc định
  if (!view.total && !filter.keyword.trim() && filter.status !== 'all') {
    filter.status = defaultClassFilter(list, { preferPending });
    view = classListView(list, { ...filter, nameOf });
  }
  filter.page = view.page;
  els.tools.classList.toggle('hidden', !list.length);

  // Ô tìm kiếm: lọc ngay trong lúc gõ (chờ 250 ms sau phím cuối); Enter / bấm kính lúp thì lọc liền. Về trang đầu.
  if (!els.search.__classListBound) {
    els.search.__classListBound = true;
    let timer = null;
    const apply = () => {
      clearTimeout(timer);
      if (filter.keyword === els.search.value.trim()) return;
      filter.keyword = els.search.value.trim();
      filter.page = 0;
      onChange();
    };
    els.search.form?.addEventListener('submit', (e) => { e.preventDefault(); apply(); });
    els.search.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(apply, 250); });
  }
  // Đưa chữ đang tìm vào ô (vd quay lại từ một lớp); không ghi đè khi người dùng đang gõ dở trong ô
  if (els.search.value !== filter.keyword && document.activeElement !== els.search) els.search.value = filter.keyword;

  // Nút lọc: ẩn nút bằng 0 (trừ "Tất cả" và nút đang chọn); "Chờ xác nhận" có lớp thì tô nổi bật
  els.chips.innerHTML = CLASS_FILTERS
    .filter((f) => f.key === 'all' || f.key === filter.status || view.counts[f.key])
    .map((f) => {
      const pressed = f.key === filter.status;
      const alert = f.key === 'pending' && view.counts.pending && !pressed;
      return `<button type="button" class="kz-chip ${alert ? '!border-amber-300 !bg-amber-50 !text-amber-900' : ''}" data-class-filter="${f.key}" aria-pressed="${pressed}">
        ${alert ? '<span class="material-symbols-outlined text-[16px]" aria-hidden="true">schedule</span>' : ''}${f.label} · ${view.counts[f.key] || 0}</button>`;
    }).join('');
  els.chips.querySelectorAll('[data-class-filter]').forEach((b) => b.addEventListener('click', () => {
    filter.status = b.dataset.classFilter;
    filter.page = 0;
    onChange();
  }));

  // Phân trang: chỉ hiện khi nhiều hơn một trang
  els.pager.classList.toggle('hidden', view.totalPages <= 1);
  if (view.totalPages > 1) {
    renderPagination(els.pager, { page: view.page, size: view.size, totalPages: view.totalPages, total: view.total }, {
      onPage: (p) => { filter.page = p; onChange(); els.tools.scrollIntoView({ behavior: 'smooth', block: 'start' }); }
    });
  }
  return view;
}

/**
 * Hộp hiện trong lưới khi không có lớp nào khớp tìm kiếm / nút lọc, kèm nút đưa về "Tất cả".
 * Gắn sự kiện bằng bindClassListEmpty sau khi đưa vào trang.
 */
export function classListEmptyHtml(filter) {
  const text = filter.keyword.trim()
    ? `Không có lớp nào khớp "${escapeText(filter.keyword.trim())}".`
    : 'Không có lớp nào ở mục này.';
  return `<div class="col-span-full kz-item text-center py-8 space-y-3">
    <p class="text-on-surface-variant">${text}</p>
    <button type="button" class="kz-btn" data-class-filter-reset>Xóa bộ lọc, xem tất cả lớp</button></div>`;
}

export function bindClassListEmpty(container, filter, onChange) {
  container.querySelector('[data-class-filter-reset]')?.addEventListener('click', () => {
    Object.assign(filter, { status: 'all', keyword: '', page: 0 });
    onChange();
  });
}

function escapeText(s) {
  return String(s).replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]));
}
