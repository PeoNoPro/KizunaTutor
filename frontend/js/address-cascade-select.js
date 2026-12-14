/**
 * KizunaTutor - FE-17 Ô địa chỉ một trường: bấm ô → chọn tỉnh / thành phố → bảng giữ mở, hiện ngay danh sách
 * phường / xã của tỉnh đó → chọn xong thì đóng, ô hiện "Phường Hai Bà Trưng, Hà Nội".
 * Nút "‹ Tên tỉnh" phía trên danh sách phường để chọn tỉnh khác.
 * Có ô tìm không phân biệt dấu; dùng bàn phím được (↑ ↓ Enter Esc).
 *
 * mountAddressCascade(container, { id, placeholder })
 *   Trả về { setData(provinceNames, wardsOf), setValue({province, ward}), getValue(), setDisabled(b), onChange(cb) }.
 *   wardsOf(provinceName) → danh sách tên phường / xã.
 */

import { filterOptions } from './searchable-select.js';
import { addressLabel } from './verification-document-slots.js';

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

export function mountAddressCascade(container, { id, placeholder }) {
  container.classList.add('relative');
  container.insertAdjacentHTML('beforeend', `
    <button type="button" id="${id}" aria-haspopup="listbox" aria-expanded="false"
            class="tv-input flex items-center justify-between gap-2 text-left disabled:cursor-not-allowed">
      <span data-ac-label class="truncate"></span>
      <span class="material-symbols-outlined text-[20px] shrink-0" aria-hidden="true">expand_more</span>
    </button>
    <div data-ac-panel class="hidden absolute z-30 left-0 right-0 mt-1 rounded-[10px] border border-black bg-white shadow-lg">
      <div class="p-2 border-b border-[#EEF1F5] space-y-2">
        <button type="button" data-ac-back class="hidden items-center gap-1 text-sm font-semibold text-[#006194]">
          <span class="material-symbols-outlined text-[18px]" aria-hidden="true">chevron_left</span>
          <span data-ac-back-text></span>
        </button>
        <input type="text" data-ac-search autocomplete="off" placeholder="Tìm kiếm"
               role="combobox" aria-autocomplete="list" aria-expanded="true" aria-controls="${id}-list"
               class="w-full rounded-md border border-[#006194] px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-[#006194]/15">
      </div>
      <ul id="${id}-list" role="listbox" class="max-h-72 overflow-y-auto py-1 text-sm"></ul>
    </div>`);

  const button = container.querySelector(`#${id}`);
  const labelEl = button.querySelector('[data-ac-label]');
  const panel = container.querySelector('[data-ac-panel]');
  const back = container.querySelector('[data-ac-back]');
  const backText = container.querySelector('[data-ac-back-text]');
  const search = container.querySelector('[data-ac-search]');
  const list = container.querySelector(`#${id}-list`);

  let provinces = [];
  let wardsOf = () => [];
  let province = '';
  let ward = '';
  let step = 'province';
  let matches = [];
  let active = -1;
  const listeners = [];

  function renderLabel() {
    const text = addressLabel(province, ward);
    labelEl.textContent = text ? (ward ? text : `${text} — chưa chọn phường / xã`) : placeholder;
    labelEl.classList.toggle('text-[#68737D]', !ward);
  }

  function renderList() {
    const options = step === 'province' ? provinces : wardsOf(province);
    const current = step === 'province' ? province : ward;
    matches = filterOptions(options, search.value);
    active = Math.min(active, matches.length - 1);
    back.classList.toggle('hidden', step === 'province');
    back.classList.toggle('flex', step === 'ward');
    backText.textContent = province;
    search.setAttribute('aria-label', step === 'province' ? 'Tìm tỉnh / thành phố' : 'Tìm phường / xã');
    if (!matches.length) {
      list.innerHTML = '<li class="px-3 py-2 text-[#68737D]">Không tìm thấy kết quả</li>';
      return;
    }
    list.innerHTML = matches.map((name, i) => `
      <li id="${id}-opt-${i}" role="option" aria-selected="${name === current}" data-index="${i}"
          class="px-3 py-2 cursor-pointer ${name === current ? 'text-[#006194] font-semibold' : ''} ${i === active ? 'bg-[#006194]/10' : 'hover:bg-[#F1F5F9]'}">${esc(name)}</li>`).join('');
    if (active >= 0) list.children[active]?.scrollIntoView({ block: 'nearest' });
  }

  function open(atStep) {
    if (button.disabled) return;
    step = atStep || (province ? 'ward' : 'province');
    search.value = '';
    active = -1;
    panel.classList.remove('hidden');
    button.setAttribute('aria-expanded', 'true');
    renderList();
    // Cuộn tới mục đang chọn để thấy ngay
    const current = step === 'province' ? province : ward;
    const selectedIndex = matches.indexOf(current);
    const el = selectedIndex > 0 ? list.children[selectedIndex] : null;
    // Chỉ cuộn trong danh sách, không kéo cả trang
    if (el) list.scrollTop = el.offsetTop - list.offsetTop - (list.clientHeight - el.offsetHeight) / 2;
    search.focus();
  }

  function close(focusButton) {
    panel.classList.add('hidden');
    button.setAttribute('aria-expanded', 'false');
    if (focusButton) button.focus();
  }

  function emit() {
    renderLabel();
    listeners.forEach((cb) => cb({ province, ward }));
  }

  function choose(name) {
    if (step === 'province') {
      if (name !== province) { province = name; ward = ''; emit(); }
      open('ward');
    } else {
      ward = name;
      emit();
      close(true);
    }
  }

  button.addEventListener('click', () => (panel.classList.contains('hidden') ? open() : close(false)));
  // stopPropagation: danh sách được vẽ lại ngay khi chọn tỉnh, mục vừa bấm bị gỡ khỏi trang
  // nên trình nghe "bấm ra ngoài" ở document sẽ tưởng bấm ngoài ô và đóng bảng
  back.addEventListener('mousedown', (e) => { e.preventDefault(); e.stopPropagation(); open('province'); });
  list.addEventListener('mousedown', (e) => {
    const li = e.target.closest('li[data-index]');
    if (!li) return;
    e.preventDefault();
    e.stopPropagation();
    choose(matches[Number(li.dataset.index)]);
  });
  search.addEventListener('input', () => { active = search.value.trim() ? 0 : -1; renderList(); });
  search.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      if (!matches.length) return;
      active = (active + (e.key === 'ArrowDown' ? 1 : -1) + matches.length) % matches.length;
      renderList();
    } else if (e.key === 'Enter') {
      e.preventDefault();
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
    setData(provinceNames, wardsOfProvince) {
      provinces = Array.isArray(provinceNames) ? provinceNames : [];
      wardsOf = typeof wardsOfProvince === 'function' ? wardsOfProvince : () => [];
    },
    setValue(value = {}) { province = value.province || ''; ward = value.ward || ''; renderLabel(); },
    getValue() { return { province, ward }; },
    setDisabled(disabled) { button.disabled = disabled; if (disabled) close(false); },
    onChange(cb) { listeners.push(cb); }
  };
}
