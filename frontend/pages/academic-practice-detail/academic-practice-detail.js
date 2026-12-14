/**
 * FE-13: Chi tiết đề (cán bộ học vụ) — xem trước như học viên thấy, sửa từng câu, sửa thông tin đề,
 * tải file nghe (thi theo đề phát cả file), đăng / ẩn / xóa đề nháp, nhập lại Excel.
 */
import { mountAcademicLayout } from '/components/academic-layout/academic-layout.js';
import { showToast } from '/js/main.js';
import { api, el, mediaUrl, monthLabel, uploadRaw, furiganaToggle, showProblems, askConfirm, vietnameseValidation, fileError } from '/js/pages/practice-common.js';
import { renderMondai } from '/js/pages/practice-render.js';

mountAcademicLayout('practice', 'Chi tiết đề');
const $ = id => document.getElementById(id);
const examId = new URLSearchParams(location.search).get('id');
let exam = null, editing = null;
/** Thay đổi ảnh đang chờ trong hộp Sửa câu: { question|group: File (ảnh mới) hoặc null (bỏ ảnh) }. Chỉ gửi khi bấm Lưu câu. */
let pendingImages = {}, previewUrls = [];

// Quay lại danh sách với đúng bộ lọc đang xem (trang danh sách lưu lại).
let listUrl = '/academic/practice';
try { listUrl += sessionStorage.getItem('kizuna-practice-filters') || ''; } catch { /* bỏ qua */ }
$('backLink').href = listUrl;

function notice(message) { $('pageNotice').textContent = message; $('pageNotice').hidden = !message; }

async function load() {
  if (!examId) { notice('Thiếu mã đề.'); return; }
  try { exam = await api('/academic/practice/exams/' + encodeURIComponent(examId)); render(); notice(''); }
  catch (error) { notice(error.message); }
}

function render() {
  document.title = exam.title + ' - Ngân hàng đề';
  $('examTitle').textContent = exam.title;
  $('examStatus').textContent = exam.statusLabel; $('examStatus').dataset.status = exam.status;
  const total = exam.mondai.reduce((sum, m) => sum + m.questions.length, 0);
  $('examMeta').textContent = [exam.level, monthLabel(exam.examMonth), total + ' câu', exam.used ? 'đã có học viên làm' : 'chưa có học viên làm'].filter(Boolean).join(' · ');
  $('publishButton').hidden = exam.status === 'PUBLISHED';
  $('publishButton').lastChild.textContent = exam.status === 'HIDDEN' ? 'Đăng lại' : 'Đăng cho học viên';
  $('hideButton').hidden = exam.status !== 'PUBLISHED';
  $('deleteButton').hidden = !!exam.used;   // xóa được khi chưa học viên nào làm (đã có người làm thì chỉ Ẩn)
  $('reimportButton').hidden = !(exam.status === 'DRAFT' && !exam.used);

  const form = $('infoForm').elements;
  form.title.value = exam.title; form.level.value = exam.level; form.examMonth.value = exam.examMonth || '';
  form.level.disabled = !!exam.used;   // máy chủ không cho đổi cấp độ của đề đã có người làm
  form.source.value = exam.source || ''; form.minutesVocab.value = exam.minutesVocab; form.minutesGrammar.value = exam.minutesGrammar; form.minutesListening.value = exam.minutesListening;

  const player = $('audioPlayer');
  if (exam.audio) {
    $('audioInfo').textContent = `${exam.audio.name} · ${(exam.audio.sizeBytes / 1e6).toFixed(1)} MB`;
    const url = mediaUrl(exam.audio.url); if (player.dataset.fileId !== String(exam.audio.fileId)) { player.src = url; player.dataset.fileId = exam.audio.fileId; }
    player.hidden = false;
  } else { $('audioInfo').textContent = 'Chưa có file nghe.'; player.hidden = true; player.removeAttribute('src'); }

  const preview = $('preview');
  preview.replaceChildren(...(exam.mondai.length ? exam.mondai.map(m => renderMondai(m, { showAnswers: true, editable: question => openQuestion(question) })) : [el('p', 'Đề chưa có câu hỏi.', 'pr-empty pr-card')]));
}

// ---- Kiểm trùng tên đề ngay khi gõ (so giống máy chủ: bỏ khoảng trắng thừa, không phân biệt hoa/thường).
const titleKey = value => String(value || '').trim().replace(/\s+/g, ' ').toLowerCase();
let otherTitles = new Set();
async function loadOtherTitles() {
  try {
    const list = await api('/academic/practice/exams');
    otherTitles = new Set(list.filter(e => String(e.examId) !== examId).map(e => titleKey(e.title)));
  } catch { /* không tải được thì máy chủ vẫn kiểm khi lưu */ }
}
const duplicateTitle = field => field.value.trim() && otherTitles.has(titleKey(field.value))
  ? `Đã có đề "${field.value.trim()}". Vui lòng đặt tên khác.` : '';

$('infoForm').addEventListener('submit', async event => {
  event.preventDefault();
  const f = event.target.elements, save = $('infoSave');
  if (save.disabled) return;
  save.disabled = true; save.textContent = 'Đang lưu…';
  try {
    exam = await api('/academic/practice/exams/' + examId, { method: 'PUT', body: {
      version: exam.version, title: f.title.value, level: f.level.value, examMonth: f.examMonth.value, source: f.source.value,
      minutesVocab: Number(f.minutesVocab.value), minutesGrammar: Number(f.minutesGrammar.value), minutesListening: Number(f.minutesListening.value) } });
    render(); showToast('Đã lưu thông tin đề.', 'success');
  } catch (error) {
    if (String(error.message).startsWith('Đã có đề')) {
      // Có người vừa tạo đề trùng tên: báo ngay tại ô Tên đề và nhớ tên đó.
      otherTitles.add(titleKey(f.title.value));
      f.title.setCustomValidity(error.message); f.title.reportValidity();
    } else showToast(error.status === 409 ? 'Đề vừa được thay đổi ở nơi khác. Hãy tải lại trang.' : error.message, 'error');
  } finally { save.disabled = false; save.textContent = 'Lưu thông tin'; }
});

// Tháng thi: từ 2000-01 đến tháng hiện tại (giờ Việt Nam), giống quy tắc máy chủ.
{
  const month = $('infoForm').elements.examMonth;
  month.min = '2000-01';
  month.max = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 7);
}

// Báo ngay khi chọn file nghe sai định dạng hoặc quá 200 MB, không đợi tới lúc bấm tải lên.
$('audioFile').addEventListener('change', () => {
  const file = $('audioFile').files[0];
  const problem = file && fileError(file, { extensions: ['mp3', 'm4a', 'aac', 'wav', 'ogg', 'webm'], maxMb: 200 });
  if (problem) { showToast(problem, 'error'); $('audioFile').value = ''; }
});

$('audioUpload').addEventListener('click', async () => {
  const file = $('audioFile').files[0], button = $('audioUpload');
  if (!file) { showToast('Hãy chọn file nghe trước.', 'error'); return; }
  const problem = fileError(file, { extensions: ['mp3', 'm4a', 'aac', 'wav', 'ogg', 'webm'], maxMb: 200 });
  if (problem) { showToast(problem, 'error'); return; }
  button.disabled = true; button.textContent = `Đang tải ${(file.size / 1e6).toFixed(1)} MB…`;
  try { exam = await uploadRaw(`/academic/practice/exams/${examId}/audio`, file); render(); $('audioFile').value = ''; showToast('Đã tải file nghe.', 'success'); }
  catch (error) { showToast(error.message, 'error'); }
  finally { button.disabled = false; button.textContent = 'Tải file nghe lên'; }
});

/** Đăng / Ẩn / Xóa: khóa các nút thao tác trong lúc chờ máy chủ để không bấm trùng nhiều lần. */
async function command(path, done, method = 'POST') {
  const buttons = ['publishButton', 'hideButton', 'deleteButton', 'reimportButton'].map($);
  if (buttons.some(b => b.disabled)) return false;
  buttons.forEach(b => { b.disabled = true; });
  try { const result = await api(`/academic/practice/exams/${examId}${path}`, { method }); if (result) { exam = result; render(); } showToast(done, 'success'); return true; }
  catch (error) { showToast(error.message, 'error'); return false; }
  finally { buttons.forEach(b => { b.disabled = false; }); }
}
$('publishButton').addEventListener('click', () => command('/publish', 'Đã đăng đề. Học viên đã có thể luyện.'));
$('hideButton').addEventListener('click', async () => {
  if (await askConfirm({ title: 'Ẩn đề này?', message: 'Học viên sẽ không chọn được đề này nữa, lịch sử điểm vẫn giữ.', ok: 'Ẩn đề', iconName: 'visibility_off' })) command('/hide', 'Đã ẩn đề.');
});
$('deleteButton').addEventListener('click', async () => {
  const live = exam.status === 'PUBLISHED' ? ' Đề đang mở cho học viên sẽ biến mất khỏi danh sách luyện đề.' : '';
  if (!await askConfirm({ title: 'Xóa đề này?', message: 'Đề cùng toàn bộ câu hỏi, ảnh và file nghe sẽ bị xóa, không khôi phục được.' + live, ok: 'Xóa đề', danger: true })) return;
  if (await command('', 'Đã xóa đề.', 'DELETE')) location.assign(listUrl);
});

// ---- Sửa một câu
function openQuestion(question) {
  editing = question;
  const f = $('questionForm').elements;
  $('questionTitle').textContent = `Sửa câu ${question.number} – ${question.sectionLabel}, mondai ${question.mondaiNumber}`;
  f.stem.value = question.stem || '';
  [1, 2, 3, 4].forEach(i => { f['o' + i].value = question.options[i - 1] || ''; });
  f.correct.value = String(question.correct); f.explanation.value = question.explanation || ''; f.script.value = question.script || '';
  pendingImages = {};
  // Đề đã có học viên làm: chỉ sửa được phần Giải thích (máy chủ cũng chặn).
  const locked = !!exam.used;
  [f.stem, f.o1, f.o2, f.o3, f.o4, f.correct, f.script].forEach(field => { field.disabled = locked; });
  $('lockNotice').hidden = !locked;
  // Câu Nghe hoặc câu đã có lời thoại được để trống phần câu hỏi (giống quy tắc khi nhập Excel).
  const stemRequired = question.section !== 'LISTENING' && !question.script;
  f.stem.required = stemRequired; $('stemRequired').hidden = !stemRequired;
  // Số lựa chọn theo phần thi (giống máy chủ): Từ vựng, Ngữ pháp – Đọc hiểu đủ 4; Nghe 3 hoặc 4.
  const listening = question.section === 'LISTENING';
  f.o3.required = true; f.o4.required = !listening; $('o4Required').hidden = listening;
  [f.o3, f.o4].forEach(field => { field.pattern = field.required ? '.*\\S.*' : ''; });
  $('questionNotice').hidden = true;
  [...$('questionForm').elements].forEach(field => field.setCustomValidity?.(''));   // bỏ lỗi còn lại của câu mở trước
  renderImageEditors(question);
  $('questionDialog').showModal();
}
/** Ảnh trong hộp Sửa câu: ảnh của câu, và ảnh dùng chung của đoạn đọc (nếu câu thuộc một đoạn). Chọn/bỏ ảnh chỉ lưu khi bấm Lưu câu. */
function renderImageEditors(question) {
  const box = $('imageEditors'); box.replaceChildren();
  previewUrls.forEach(URL.revokeObjectURL); previewUrls = [];
  const editors = [['question', 'Ảnh của câu', question.imageUrl]];
  if (question.groupId) editors.push(['group', 'Ảnh dùng chung của đoạn đọc (áp dụng cho mọi câu trong đoạn)', question.groupImageUrl]);
  for (const [target, label, url] of editors) {
    const wrap = el('div', undefined, 'pr-field');
    wrap.append(el('span', label));
    const changed = target in pendingImages, next = pendingImages[target];
    let source = url ? mediaUrl(url) : null;
    if (changed) { source = next ? URL.createObjectURL(next) : null; if (source) previewUrls.push(source); }
    if (source) { const img = el('img', undefined, 'pr-figure'); img.src = source; img.alt = label; img.style.maxHeight = '180px'; img.style.objectFit = 'contain'; wrap.append(img); }
    else if (!changed) wrap.append(el('span', 'Chưa có ảnh.', 'ad-help'));
    if (changed) wrap.append(el('span', next ? `Ảnh mới "${next.name}" sẽ được lưu khi bấm Lưu câu.` : 'Ảnh sẽ được bỏ khi bấm Lưu câu.', 'ap-pending'));
    if (!exam.used) wrap.append(imageActions(question, target, url, changed));
    box.append(wrap);
  }
}
function imageActions(question, target, url, changed) {
  const row = el('div', undefined, 'flex flex-wrap gap-2');
  const button = (text, className, onClick) => { const node = el('button', text, className); node.type = 'button'; node.onclick = onClick; return node; };
  const input = el('input'); input.type = 'file'; input.accept = 'image/png,image/jpeg,image/webp'; input.hidden = true;
  input.onchange = () => {
    const file = input.files[0];
    if (!file) return;
    const problem = fileError(file, { extensions: ['png', 'jpg', 'jpeg', 'webp'], maxMb: 5 });
    $('questionNotice').textContent = problem; $('questionNotice').hidden = !problem;   // thông báo nổi bị hộp thoại che nên hiện trong hộp
    if (problem) { input.value = ''; return; }
    pendingImages[target] = file; renderImageEditors(question);
  };
  const hasImage = changed ? !!pendingImages[target] : !!url;
  row.append(input, button(hasImage ? 'Đổi ảnh' : 'Thêm ảnh', 'pr-btn', () => input.click()));
  if (url && !(changed && pendingImages[target] === null))
    row.append(button('Bỏ ảnh', 'pr-btn pr-btn-danger', () => { pendingImages[target] = null; renderImageEditors(question); }));
  if (changed) row.append(button('Hoàn tác', 'pr-btn', () => { delete pendingImages[target]; renderImageEditors(question); }));
  return row;
}
/** Gửi các thay đổi ảnh đang chờ. Ảnh nào gửi xong thì bỏ khỏi hàng chờ, để bấm Lưu lại không gửi trùng. */
async function savePendingImages(questionId) {
  for (const [target, file] of Object.entries(pendingImages)) {
    const body = new FormData(); if (file) body.append('file', file);
    exam = await api(`/academic/practice/exams/${examId}/questions/${questionId}/image?target=${target}`, { method: 'POST', body });
    delete pendingImages[target];
  }
}

$('questionForm').addEventListener('submit', async event => {
  event.preventDefault();
  const f = event.target.elements, options = [1, 2, 3, 4].map(i => f['o' + i].value.trim());
  while (options.length && !options[options.length - 1]) options.pop();
  const submit = event.submitter;
  if (submit) submit.disabled = true;
  // Đề bị khóa: gửi lại đúng dữ liệu gốc (ô nhập một dòng có thể làm đổi chuỗi), chỉ Giải thích lấy từ ô.
  const content = exam.used
    ? { stem: editing.stem || '', options: editing.options, correct: editing.correct, script: editing.script || '' }
    : { stem: f.stem.value, options, correct: Number(f.correct.value), script: f.script.value };
  let textSaved = false;
  try {
    exam = await api(`/academic/practice/exams/${examId}/questions/${editing.questionId}`, { method: 'PUT', body: {
      version: exam.version, ...content, explanation: f.explanation.value } });
    textSaved = true;
    await savePendingImages(editing.questionId);
    $('questionDialog').close(); render(); showToast('Đã lưu câu.', 'success');
  } catch (error) {
    if (textSaved) render();
    $('questionNotice').textContent = (textSaved ? 'Đã lưu phần chữ nhưng chưa lưu được ảnh: ' : '') + error.message;
    $('questionNotice').hidden = false;
  } finally { if (submit) submit.disabled = false; }
});

// ---- Nhập lại Excel
$('reimportButton').addEventListener('click', () => { $('reimportForm').reset(); $('reimportNotice').hidden = true; $('reimportDialog').showModal(); });
$('reimportForm').addEventListener('submit', async event => {
  event.preventDefault();
  const form = event.target, submit = $('reimportSubmit'), body = new FormData();
  body.append('file', form.elements.file.files[0]);
  submit.disabled = true; submit.textContent = 'Đang kiểm tra và nhập…'; $('reimportNotice').hidden = true;
  try { exam = await api(`/academic/practice/exams/${examId}/import`, { method: 'POST', body, timeoutMs: 180000 }); $('reimportDialog').close(); render(); showToast('Đã nhập lại đề.', 'success'); }
  catch (error) { showProblems($('reimportNotice'), error); }
  finally { submit.disabled = false; submit.textContent = 'Kiểm tra và nhập lại'; }
});

document.querySelectorAll('dialog [data-close]').forEach(button => button.addEventListener('click', () => button.closest('dialog').close()));
const optionGap = (index, fields) => !fields['o' + index].value.trim() && [3, 4].some(i => i > index && fields['o' + i].value.trim())
  ? 'Hãy điền các lựa chọn liền nhau, không bỏ trống ở giữa.' : '';
/** Cú pháp furigana {chữ|cách đọc} và gạch chân __...__ — cùng quy tắc với máy chủ (PracticeExcel.markup). */
function markupError(value) {
  if (!value) return '';
  let depth = 0, bar = false;
  for (const ch of value) {
    if (ch === '{') { if (depth) return 'Sai cú pháp: furigana không được lồng nhau.'; depth = 1; bar = false; }
    else if (ch === '|' && depth === 1) bar = true;
    else if (ch === '}') { if (!depth) return 'Sai cú pháp: thừa dấu }.'; if (!bar) return 'Sai cú pháp: furigana phải có dạng {chữ|cách đọc}.'; depth = 0; }
  }
  if (depth) return 'Sai cú pháp: thiếu dấu } của furigana.';
  return (value.split('__').length - 1) % 2 ? 'Sai cú pháp: thiếu một cặp __ của phần gạch chân.' : '';
}
/** Lựa chọn trùng một lựa chọn đứng trước (không phân biệt hoa/thường, bỏ khoảng trắng thừa) — giống máy chủ. */
const duplicateOption = (index, fields) => {
  const key = titleKey(fields['o' + index].value);
  if (!key) return '';
  for (let i = 1; i < index; i++) if (titleKey(fields['o' + i].value) === key) return `Lựa chọn ${index} trùng với Lựa chọn ${i}.`;
  return '';
};
const firstError = (...checks) => (field, fields) => checks.map(check => check(field, fields)).find(Boolean) || '';
const markup = field => markupError(field.value);
/** Từ vựng, Ngữ pháp – Đọc hiểu: phải có chữ Nhật (hiragana, katakana, kanji) – giống PracticeExcel.hasJapanese ở máy chủ. */
const JAPANESE = /[぀-ヿ㐀-䶿一-鿿ｦ-ﾟ々]/;
/** Câu điền vào đoạn văn chỉ ghi số chỗ trống, ví dụ "（ 41 ）" – được phép (giống máy chủ). */
const BLANK_NUMBER = /^[（(]\s*[0-9０-９]{1,3}\s*[）)]$/;   // nhận cả chữ số toàn khổ "（１８）"
/** Dạng Tìm thông tin (情報検索): lựa chọn là số khoanh tròn ①–⑳ – được phép (giống máy chủ). */
const CIRCLED_NUMBERS = /^[①-⑳]+$/;
const japanese = (label, allowBlankNumber = false) => field => {
  const value = field.value.trim();
  if (!editing || editing.section === 'LISTENING' || !value || JAPANESE.test(value)) return '';
  if (allowBlankNumber ? BLANK_NUMBER.test(value) : CIRCLED_NUMBERS.test(value)) return '';
  return `${label} phải viết bằng tiếng Nhật (có hiragana, katakana hoặc kanji).`;
};

vietnameseValidation($('infoForm'), { title: duplicateTitle });
vietnameseValidation($('questionForm'), {
  stem: firstError(field => field.required && field.value && !field.value.trim() ? 'Vui lòng điền thông tin này.' : '', markup, japanese('Câu hỏi', true)),
  o1: firstError(markup, japanese('Lựa chọn 1')),
  o2: firstError(markup, (_, fields) => duplicateOption(2, fields), japanese('Lựa chọn 2')),
  o3: firstError((_, fields) => optionGap(3, fields), markup, (_, fields) => duplicateOption(3, fields), japanese('Lựa chọn 3')),
  o4: firstError(markup, (_, fields) => duplicateOption(4, fields), japanese('Lựa chọn 4')),
  explanation: markup,
  script: markup,
  correct: (field, fields) => fields['o' + field.value]?.value.trim() ? '' : 'Đáp án đúng phải là một lựa chọn đã điền.'
});
loadOtherTitles();
vietnameseValidation($('reimportForm'), { file: input => fileError(input.files[0], { extensions: ['xlsx'], maxMb: 25 }) });
furiganaToggle($('preview'), $('furiganaToggle'));
load();
