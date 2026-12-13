/**
 * KizunaTutor - Hàm thuần cho trang "Nhập kho học liệu" của cán bộ học vụ (không đụng DOM, test bằng node --test).
 */

export const MAX_IMPORT_BYTES = 15 * 1024 * 1024;

/** type gửi lên API + tên hiển thị + tệp mẫu đang có trong thư mục /database */
export const CONTENT_TYPES = [
  { type: 'kanji', apiType: 'KANJI', label: 'Kanji', icon: 'translate', sample: 'kanji_vietnamese_full.xlsx', template: 'mau-kanji.xlsx' },
  { type: 'vocabulary', apiType: 'VOCABULARY', label: 'Từ vựng', icon: 'spellcheck', sample: 'Kho_Tu_Vung_OpenJLPT_Full_Tieng_Viet.xlsx', template: 'mau-tu-vung.xlsx' },
  { type: 'grammar', apiType: 'GRAMMAR', label: 'Ngữ pháp', icon: 'menu_book', sample: 'Kho_Ngu_Phap_OpenJLPT_Tieng_Viet.xlsx', template: 'mau-ngu-phap.xlsx' }
];

export function findContentType(type) {
  return CONTENT_TYPES.find((t) => t.type === type) || CONTENT_TYPES[0];
}

/** Lỗi khi chọn tệp, hoặc null nếu hợp lệ. */
export function validateImportFile(file) {
  if (!file) return 'Vui lòng chọn tệp Excel cần nhập.';
  if (!/\.xlsx$/i.test(file.name || '')) return 'Chỉ nhận tệp Excel định dạng .xlsx.';
  if (file.size === 0) return 'Tệp đang trống.';
  if (file.size > MAX_IMPORT_BYTES) return 'Tệp vượt quá 15 MB. Vui lòng tách nhỏ tệp rồi nhập từng phần.';
  return null;
}

export function formatCount(value) {
  return Number(value || 0).toLocaleString('vi-VN');
}

/**
 * Các ô số liệu của báo cáo. Khi chỉ kiểm tra thì ghi "Sẽ thêm mới".
 * Mục đã có luôn giữ nguyên, không có cập nhật.
 * tone: success | muted | warning | error
 */
export function reportStats(report) {
  if (!report) return [];
  return [
    { key: 'totalRows', label: 'Dòng dữ liệu đọc được', value: report.totalRows, tone: 'muted' },
    { key: 'created', label: report.dryRun ? 'Sẽ thêm mới' : 'Đã thêm mới', value: report.created, tone: 'success' },
    { key: 'skippedExisting', label: 'Đã có, giữ nguyên', value: report.skippedExisting, tone: 'muted' },
    { key: 'duplicatesInFile', label: 'Trùng lặp trong tệp', value: report.duplicatesInFile, tone: 'warning' },
    { key: 'invalidRows', label: 'Dòng lỗi bị bỏ qua', value: report.invalidRows, tone: 'error' }
  ];
}

/** Chỉ cho bấm "Nhập vào hệ thống" sau một lần kiểm tra có mục mới cần thêm. */
export function canConfirmImport(report) {
  return Boolean(report && report.dryRun && report.created > 0);
}

export function issueLevelLabel(level) {
  return level === 'ERROR' ? 'Lỗi' : 'Lưu ý';
}

/** Lời nhắc dưới báo cáo kiểm tra. */
export function reportHint(report) {
  if (!report || !report.dryRun) return '';
  if (!canConfirmImport(report)) {
    return report.skippedExisting > 0
      ? 'Mọi mục hợp lệ trong tệp đã có trong hệ thống nên không có gì để thêm.'
      : 'Không có mục hợp lệ nào để nhập.';
  }
  return report.invalidRows > 0
    ? 'Các dòng lỗi sẽ bị bỏ qua, các mục mới hợp lệ vẫn được thêm. Mục đã có giữ nguyên.'
    : 'Tệp hợp lệ, có thể thêm vào hệ thống. Mục đã có giữ nguyên.';
}

// ===== Danh sách học liệu =====

/** Cột của bảng danh sách theo loại; key trùng tên trường API trả về. */
export const LIST_COLUMNS = {
  kanji: [
    { key: 'character', label: 'Kanji', className: 'text-2xl font-semibold' },
    { key: 'hanViet', label: 'Hán Việt' },
    { key: 'onyomi', label: 'Onyomi' },
    { key: 'kunyomi', label: 'Kunyomi' },
    { key: 'meaning', label: 'Nghĩa' },
    { key: 'strokes', label: 'Số nét' },
    { key: 'jlpt', label: 'JLPT' }
  ],
  vocabulary: [
    { key: 'word', label: 'Từ vựng', className: 'text-lg font-semibold' },
    { key: 'reading', label: 'Cách đọc' },
    { key: 'hanViet', label: 'Hán Việt' },
    { key: 'partOfSpeech', label: 'Từ loại' },
    { key: 'meaning', label: 'Nghĩa' },
    { key: 'jlpt', label: 'JLPT' }
  ],
  grammar: [
    { key: 'pattern', label: 'Mẫu ngữ pháp', className: 'text-lg font-semibold' },
    { key: 'code', label: 'Mã' },
    { key: 'romaji', label: 'Romaji' },
    { key: 'meaning', label: 'Ý nghĩa' },
    { key: 'jlpt', label: 'JLPT' }
  ]
};

/** Trường hiển thị trong hộp thoại chi tiết một mục. */
export const DETAIL_FIELDS = {
  kanji: [
    ['character', 'Kanji'], ['hanViet', 'Hán Việt'], ['onyomi', 'Onyomi'], ['kunyomi', 'Kunyomi'],
    ['meaning', 'Nghĩa tiếng Việt'], ['strokes', 'Số nét'], ['jlpt', 'Cấp độ JLPT'], ['createdAt', 'Ngày thêm']
  ],
  vocabulary: [
    ['word', 'Từ vựng'], ['reading', 'Cách đọc'], ['romaji', 'Romaji'], ['hanViet', 'Âm Hán Việt'],
    ['partOfSpeech', 'Từ loại'], ['meaning', 'Nghĩa tiếng Việt'], ['exampleSentence', 'Câu ví dụ'],
    ['exampleFurigana', 'Câu ví dụ Furigana'], ['exampleMeaning', 'Dịch nghĩa câu ví dụ'],
    ['jmdictId', 'Mã JMdict'], ['jlpt', 'Cấp độ JLPT'], ['createdAt', 'Ngày thêm']
  ],
  grammar: [
    ['pattern', 'Mẫu ngữ pháp'], ['code', 'Mã định danh'], ['romaji', 'Romaji'], ['meaning', 'Ý nghĩa'],
    ['formation', 'Công thức kết hợp'], ['notes', 'Giải thích & ghi chú'], ['exampleSentence', 'Câu ví dụ'],
    ['exampleFurigana', 'Câu ví dụ Furigana'], ['exampleMeaning', 'Dịch nghĩa câu ví dụ'],
    ['extendedExamples', 'Ví dụ mở rộng'], ['tags', 'Thẻ phân loại'], ['jlpt', 'Cấp độ JLPT'], ['createdAt', 'Ngày thêm']
  ]
};

export const JLPT_FILTERS = ['', 'N5', 'N4', 'N3', 'N2', 'N1'];

/** dd/MM/yyyy HH:mm theo giờ máy người dùng; trống → "—". */
export function formatDateTime(value) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '—';
  const pad = (n) => String(n).padStart(2, '0');
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Giá trị một ô: ngày thì định dạng, trống thì "—". */
export function displayValue(key, value) {
  if (key === 'createdAt') return formatDateTime(value);
  if (value === null || value === undefined || String(value).trim() === '') return '—';
  return String(value);
}

/** FE-19: ghi chú dưới số mục còn trong kho của một lần nhập (trống nếu chưa xóa mục nào). */
export function remainingNote(created, remaining) {
  const removed = (created || 0) - (remaining ?? created ?? 0);
  return removed > 0 ? `Lúc nhập ${formatCount(created)} · đã xóa ${formatCount(removed)}` : '';
}

/** Tóm tắt một lần nhập trong lịch sử. FE-19: có mục đã bị xóa thì ghi thêm số còn trong kho. */
export function historySummary(item) {
  if (!item) return '';
  const removed = item.remaining === undefined || item.remaining === null ? 0 : item.created - item.remaining;
  const parts = [removed > 0
    ? `Thêm ${formatCount(item.created)} mục mới (đã xóa ${formatCount(removed)}, còn ${formatCount(item.remaining)})`
    : `Thêm ${formatCount(item.created)} mục mới`];
  if (item.skippedExisting) parts.push(`${formatCount(item.skippedExisting)} mục đã có`);
  if (item.invalidRows) parts.push(`${formatCount(item.invalidRows)} dòng lỗi`);
  return parts.join(' · ');
}

// ===== FE-19: sửa / xóa từng mục (specs/019-learning-content-edit) =====

/**
 * Trường của biểu mẫu sửa theo loại; nhãn, bắt buộc, độ dài giống cột nhập Excel (backend ContentType).
 * multiline: ô nhiều dòng; readOnly: chỉ xem (chữ Kanji không đổi được); kind: 'jlpt' | 'strokes'.
 */
export const EDIT_FIELDS = {
  kanji: [
    { key: 'character', label: 'Kanji', readOnly: true },
    { key: 'hanViet', label: 'Hán Việt', max: 50 },
    { key: 'onyomi', label: 'Onyomi', max: 150 },
    { key: 'kunyomi', label: 'Kunyomi', max: 300 },
    { key: 'meaning', label: 'Nghĩa tiếng Việt', required: true, max: 200 },
    { key: 'strokes', label: 'Số nét', required: true, kind: 'strokes' },
    { key: 'jlpt', label: 'Cấp độ JLPT', kind: 'jlpt' }
  ],
  vocabulary: [
    { key: 'word', label: 'Từ vựng', required: true, max: 255 },
    { key: 'reading', label: 'Cách đọc', max: 255, hint: 'Để trống nếu cách đọc giống từ vựng.' },
    { key: 'romaji', label: 'Phiên âm Romaji', max: 255 },
    { key: 'hanViet', label: 'Âm Hán Việt', max: 255 },
    { key: 'partOfSpeech', label: 'Từ loại', max: 100 },
    { key: 'meaning', label: 'Nghĩa tiếng Việt', required: true, multiline: true },
    { key: 'exampleSentence', label: 'Câu ví dụ', multiline: true },
    { key: 'exampleFurigana', label: 'Câu ví dụ Furigana', multiline: true },
    { key: 'exampleMeaning', label: 'Dịch nghĩa câu ví dụ', multiline: true },
    { key: 'jmdictId', label: 'Mã JMdict ID', max: 50 },
    { key: 'jlpt', label: 'Cấp độ JLPT', kind: 'jlpt' }
  ],
  grammar: [
    { key: 'code', label: 'Mã định danh', required: true, max: 50 },
    { key: 'pattern', label: 'Mẫu cấu trúc ngữ pháp', required: true, max: 255 },
    { key: 'romaji', label: 'Phiên âm Romaji', max: 255 },
    { key: 'meaning', label: 'Ý nghĩa tiếng Việt', required: true, multiline: true },
    { key: 'formation', label: 'Công thức kết hợp', multiline: true },
    { key: 'notes', label: 'Giải thích & ghi chú', multiline: true },
    { key: 'exampleSentence', label: 'Câu ví dụ tiêu biểu', multiline: true },
    { key: 'exampleFurigana', label: 'Câu ví dụ Furigana', multiline: true },
    { key: 'exampleMeaning', label: 'Dịch nghĩa câu ví dụ', multiline: true },
    { key: 'extendedExamples', label: 'Các câu ví dụ mở rộng', multiline: true },
    { key: 'tags', label: 'Thẻ phân loại', max: 255 },
    { key: 'jlpt', label: 'Cấp độ JLPT', kind: 'jlpt' }
  ]
};

/**
 * Câu hỏi xác nhận trước khi xóa. Kanji có dữ liệu nét viết (KanjiVG) vẫn xóa được (người phụ trách chốt 2026-12-12)
 * nhưng phải cảnh báo rõ: mất phần luyện viết của chữ đó và chỉ khôi phục được từ bản sao lưu.
 */
export function deleteConfirmText(type, item) {
  const label = itemLabel(type, item);
  const base = `Xóa ${label} khỏi kho học liệu? Học viên sẽ không tra cứu được mục này nữa và không thể hoàn tác.`;
  if (type === 'kanji' && item?.hasStrokeData) {
    return `Cảnh báo: chữ ${label} có dữ liệu nét viết dùng cho phần luyện viết và minigame của học viên. `
      + 'Xóa chữ này sẽ mất luôn dữ liệu nét viết, chỉ khôi phục được từ bản sao lưu cơ sở dữ liệu.\n\n' + base;
  }
  return base;
}

/** Tên hiển thị của một mục: chữ Kanji; "từ (cách đọc)"; "mã · mẫu". */
export function itemLabel(type, item) {
  if (!item) return '';
  if (type === 'kanji') return item.character || '';
  if (type === 'vocabulary') return item.reading && item.reading !== item.word ? `${item.word} (${item.reading})` : (item.word || '');
  return `${item.code || ''} · ${item.pattern || ''}`;
}

/**
 * Kiểm tra biểu mẫu sửa trước khi gửi. values: { key: chuỗi đã nhập }. item: mục đang sửa.
 * Trả { key: thông báo lỗi } (rỗng = hợp lệ). Máy chủ kiểm tra lại toàn bộ.
 */
export function validateEditForm(type, values, item = {}) {
  const errors = {};
  for (const field of EDIT_FIELDS[type] || []) {
    if (field.readOnly) continue;
    const value = String(values[field.key] ?? '').trim();
    if (!value) {
      if (field.required) errors[field.key] = `Vui lòng nhập ${field.label.charAt(0).toLowerCase()}${field.label.slice(1)}.`;
      continue;
    }
    if (field.max && [...value].length > field.max) {
      errors[field.key] = `${field.label} tối đa ${field.max} ký tự.`;
    } else if (field.kind === 'jlpt' && !/^N[1-5]$/.test(value)) {
      errors[field.key] = 'Cấp độ JLPT chỉ nhận N1 – N5.';
    } else if (field.kind === 'strokes') {
      const n = Number(value);
      if (!/^\d+$/.test(value) || n < 1 || n > 84) errors[field.key] = 'Số nét là số nguyên từ 1 đến 84.';
      else if (item.hasStrokeData && String(item.strokes) !== String(n)) errors[field.key] = 'Chữ có dữ liệu nét viết nên không đổi được số nét.';
    }
  }
  return errors;
}

/** Dữ liệu gửi lên máy chủ: bỏ trường chỉ xem, ô trống gửi null. */
export function editPayload(type, values) {
  const fields = {};
  for (const field of EDIT_FIELDS[type] || []) {
    if (field.readOnly) continue;
    const value = String(values[field.key] ?? '').trim();
    fields[field.key] = value === '' ? null : value;
  }
  return fields;
}
