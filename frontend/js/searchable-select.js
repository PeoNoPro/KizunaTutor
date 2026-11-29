/**
 * KizunaTutor - Ô chọn có ô tìm kiếm bên trong (Tỉnh/Thành phố, Phường/Xã...).
 * Bấm ô → mở bảng gồm ô "Gõ để tìm..." và danh sách; mục đang chọn tô xanh kèm dấu ✓.
 * Tìm không phân biệt dấu / hoa thường ("d" ra "Đà Nẵng"). Dùng được bằng bàn phím: ↑ ↓ Enter Esc.
 *
 * mountSearchableSelect(container, { id, placeholder, label })
 *   container: thẻ bọc (sẽ được gắn class relative); id: id của nút (để <label for> trỏ tới).
 *   Trả về { setOptions(list), setValue(v), getValue(), setDisabled(b), onChange(cb) }.
 *   Giá trị là chính chuỗi tên; '' = chưa chọn.
 */

import { plainText } from './address-helpers.js';

/** Các mục khớp chữ đang tìm (không phân biệt dấu); ô tìm trống → cả danh sách. */
export function filterOptions(options, query) {
  const q = plainText(query);
  return q ? options.filter((name) => plainText(name).includes(q)) : options.slice();
}

export function mountSearchableSelect(container, { id, placeholder, label }) {
  container.classList.add('relative');
  container.insertAdjacentHTML('beforeend', `
    <button type="button" id="${id}" aria-haspopup="listbox" aria-expanded="false"
            class="w-full flex items-center justify-between gap-2 rounded-lg border border-solid border-[#D9DEE5] bg-white px-3 py-2.5 text-sm text-left focus:outline-none focus:border-[#006194] focus:ring-2 focus:ring-[#006194]/15 disabled:bg-[#F1F5F9] disabled:text-[#94A3B8] disabled:cursor-not-allowed">
      <span data-ss-label class="truncate"></span>
      <span class="material-symbols-outlined text-[20px] text-[#3F4850] shrink-0" aria-hidden="true">expand_more</span>
    </button>
    <div data-ss-panel class="hidden absolute z-30 left-0 right-0 mt-1 rounded-lg border border-[#D9DEE5] bg-white shadow-lg">
      <div class="p-2 border-b border-[#EEF1F5]">
        <div class="relative">
          <span class="material-symbols-outlined absolute left-2.5 top-1/2 -translate-y-1/2 text-[18px] text-[#68737D]" aria-hidden="true">search</span>
          <input type="text" data-ss-search autocomplete="off" placeholder="Gõ để tìm..."
                 role="combobox" aria-autocomplete="list" aria-expanded="true" aria-controls="${id}-list" aria-label="Tìm ${label}"
                 class="w-full rounded-md border border-[#006194] pl-8 pr-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-[#006194]/15">
        </div>
      </div>
      <ul id="${id}-list" role="listbox" aria-label="${label}" class="max-h-72 overflow-y-auto py-1 text-sm"></ul>
    </div>`);

  const button = container.querySelector(`#${id}`);
  const labelEl = button.querySelector('[data-ss-label]');
  const panel = container.querySelector('[data-ss-panel]');
  const search = container.querySelector('[data-ss-search]');
  const list = container.querySelector(`#${id}-list`);

  let options = [];
  let value = '';
  let matches = [];
  let active = -1;
  const listeners = [];

  function renderLabel() {
    labelEl.textContent = value || placeholder;
    labelEl.classList.toggle('text-[#68737D]', !value);
  }

  function renderList() {
    // Mục đầu luôn là "chưa chọn" (giống ảnh mẫu); chỉ hiện khi ô tìm trống
    const items = search.value.trim() ? filterOptions(options, search.value) : ['', ...options];
    matches = items;
    active = Math.min(active, items.length - 1);
    if (!items.length) {
      const empty = document.createElement('li');
      empty.className = 'px-3 py-2 text-[#68737D]';
      empty.textContent = 'Không tìm thấy kết quả';
      list.replaceChildren(empty);
      search.removeAttribute('aria-activedescendant');
      return;
    }
    list.replaceChildren(...items.map((name, i) => {
      const li = document.createElement('li');
      const selected = name === value;
      li.id = `${id}-opt-${i}`;
      li.setAttribute('role', 'option');
      li.setAttribute('aria-selected', String(selected));
      li.className = `flex items-center justify-between gap-2 px-3 py-2 cursor-pointer ${
        selected ? 'text-[#006194] font-semibold' : 'text-[#0F2545]'} ${
        i === active ? 'bg-[#006194]/10' : selected ? 'bg-[#EEF4FB]' : 'hover:bg-[#F1F5F9]'}`;
      const text = document.createElement('span');
      text.textContent = name || placeholder;
      li.appendChild(text);
      if (selected) {
        const tick = document.createElement('span');
        tick.className = 'material-symbols-outlined text-[18px]';
        tick.setAttribute('aria-hidden', 'true');
        tick.textContent = 'check';
        li.appendChild(tick);
      }
      // mousedown chạy trước blur nên chọn được trước khi bảng đóng
      li.addEventListener('mousedown', (e) => { e.preventDefault(); choose(name); });
      return li;
    }));
    if (active >= 0) {
      search.setAttribute('aria-activedescendant', `${id}-opt-${active}`);
      list.children[active]?.scrollIntoView({ block: 'nearest' });
    } else {
      search.removeAttribute('aria-activedescendant');
    }
  }

  function open() {
    if (button.disabled) return;
    search.value = '';
    active = -1;
    panel.classList.remove('hidden');
    button.setAttribute('aria-expanded', 'true');
    renderList();
    // Cuộn tới mục đang chọn để thấy ngay (như ảnh mẫu)
    const selectedIndex = matches.indexOf(value);
    if (selectedIndex > 0) list.children[selectedIndex]?.scrollIntoView({ block: 'center' });
    search.focus();
  }

  function close(focusButton) {
    panel.classList.add('hidden');
    button.setAttribute('aria-expanded', 'false');
    if (focusButton) button.focus();
  }

  function choose(name) {
    const changed = name !== value;
    value = name;
    renderLabel();
    close(true);
    if (changed) listeners.forEach((cb) => cb(value));
  }

  button.addEventListener('click', () => (panel.classList.contains('hidden') ? open() : close(false)));
  search.addEventListener('input', () => { active = search.value.trim() ? 0 : -1; renderList(); });
  search.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      if (!matches.length) return;
      active = (active + (e.key === 'ArrowDown' ? 1 : -1) + matches.length) % matches.length;
      renderList();
    } else if (e.key === 'Enter') {
      e.preventDefault(); // không gửi form
      if (active >= 0 && matches[active] !== undefined) choose(matches[active]);
    } else if (e.key === 'Escape') {
      e.preventDefault();
      close(true);
    } else if (e.key === 'Tab') {
      close(false);
    }
  });
  document.addEventListener('mousedown', (e) => {
    if (!container.contains(e.target)) close(false);
  });

  renderLabel();

  return {
    setOptions(list) { options = Array.isArray(list) ? list : []; },
    setValue(v) { value = v || ''; renderLabel(); },
    getValue() { return value; },
    setDisabled(disabled) { button.disabled = disabled; if (disabled) close(false); },
    onChange(cb) { listeners.push(cb); }
  };
}
