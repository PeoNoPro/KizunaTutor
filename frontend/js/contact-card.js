/**
 * Khối "Liên hệ" trên thẻ yêu cầu học thử / kết nối.
 * Server chỉ trả partnerPhone / partnerEmail khi người xem được phép thấy:
 *  - gia sư: liên hệ học viên đã gửi kèm yêu cầu (trừ khi đã từ chối / hủy / hết hạn);
 *  - học viên: liên hệ gia sư sau khi gia sư đồng ý.
 */

function esc(text) {
  return String(text == null ? '' : text).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
}

/** "0912345678" → "0912 345 678" để dễ đọc. */
export function formatPhone(phone) {
  const p = String(phone || '');
  return /^\d{10}$/.test(p) ? `${p.slice(0, 4)} ${p.slice(4, 7)} ${p.slice(7)}` : p;
}

/**
 * @param {{ partnerPhone?: string, partnerEmail?: string }} item dữ liệu yêu cầu từ server
 * @param {string} title ví dụ "Liên hệ học viên", "Liên hệ gia sư"
 * @returns {string} HTML, rỗng nếu không có liên hệ để hiện
 */
export function contactHtml(item, title) {
  const phone = item && item.partnerPhone;
  const email = item && item.partnerEmail;
  if (!phone && !email) return '';
  const link = 'inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-white ring-1 ring-inset ring-sky-200 text-[#006194] text-xs font-semibold hover:bg-sky-50 no-underline';
  return `
    <div class="flex flex-wrap items-center gap-2 p-3 rounded-xl bg-sky-50/70">
      <span class="text-xs font-bold text-[#0F2545] mr-1 inline-flex items-center gap-1">
        <span class="material-symbols-outlined text-[16px] text-[#006194]">contact_phone</span>${esc(title)}
      </span>
      ${phone ? `<a href="tel:${esc(phone)}" class="${link}"><span class="material-symbols-outlined text-[15px]">call</span><span class="tabular-nums select-all">${esc(formatPhone(phone))}</span></a>` : ''}
      ${email ? `<a href="mailto:${esc(email)}" class="${link} [overflow-wrap:anywhere]"><span class="material-symbols-outlined text-[15px]">mail</span><span class="select-all">${esc(email)}</span></a>` : ''}
    </div>`;
}

/** Ảnh đại diện thật của người dùng; chưa có ảnh thì hiện chữ cái đầu của tên (không dùng ảnh mẫu). */
export function avatarHtml(url, name) {
  const box = 'w-12 h-12 rounded-2xl shrink-0';
  if (url) return `<img src="${esc(url)}" alt="${esc(name)}" class="${box} object-cover ring-2 ring-slate-100">`;
  const parts = String(name || '').trim().split(/\s+/).filter(Boolean);
  const initials = parts.length ? (parts[0][0] + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase() : '?';
  return `<div class="${box} bg-[#CCE5FF] text-[#006194] font-bold text-base flex items-center justify-center" role="img" aria-label="${esc(name)}">${esc(initials)}</div>`;
}
