/**
 * KizunaTutor - Gói hội viên gia sư (FE-09: UC-99 cấu hình giá, UC-100 quản lý quyền lợi) cho Quản lý.
 * Nằm trong nhóm "Doanh thu & giao dịch" của sidebar Quản lý (trước đây là một phần của Cấu hình hệ thống của Admin).
 * API: /api/manager/membership-plans (GET / POST / PUT / PATCH active) — chỉ ROLE_MANAGER.
 */
import { byId, text, notice, badge, actionButton, createOperationsPage } from '../../js/pages/operations.js';
import { API } from '../../js/api.js';
import { aiLimitLines, aiLimitSummary, parseAiLimit, parseVndAmount } from '../../js/membership-format.js';

const plansApi = API.managerMembership;
// aiReady: DB đã có thông số lượt AI của gói (FE-18, migration 043) → hiện cột và 2 ô lượt AI
const state = { plans: [], plan: null, savingPlan: false, aiReady: false };
const money = value => new Intl.NumberFormat('vi-VN').format(value) + ' đ';

function renderPlans(plans) {
  state.plans = plans;
  // Chưa có gói nào thì vẫn hiện 2 ô (DB chưa chạy migration thì backend tự bỏ qua) để gói đầu tiên không thành "không giới hạn" ngầm
  state.aiReady = !plans.length || plans.some(plan => plan.aiLimits);
  const rows = byId('planRows'); rows.replaceChildren();
  if (!plans.length) {
    const row = text('tr'), cell = text('td', 'Chưa có gói nào. Bấm "Thêm gói" để tạo gói đầu tiên.', 'table-empty');
    cell.colSpan = 6; row.append(cell); rows.append(row);
    return;
  }
  plans.forEach(plan => {
    const actions = text('td'), box = text('div', '', 'portal-actions');
    box.append(actionButton('Sửa', () => openPlan(plan)), actionButton(plan.active ? 'Ngừng bán' : 'Mở bán', (event) => togglePlan(plan, event.currentTarget), plan.active ? 'danger' : 'primary'));
    actions.append(box);
    const name = text('td'); name.append(text('strong', plan.planName));
    // FE-18: 2 dòng lượt AI tự sinh từ thông số của gói, đứng đầu mô tả
    const ai = aiLimitLines(plan.aiLimits);
    const lines = [...(ai ? [ai.tutor, ai.learner] : []), ...plan.benefits];
    if (lines.length) {
      const list = text('ul', '', 'plan-benefits');
      lines.forEach(line => list.append(text('li', line)));
      name.append(list);
    }
    const status = text('td'); status.append(badge(plan.active ? 'Đang bán' : 'Ngừng bán'));
    const row = text('tr');
    row.append(name, text('td', plan.durationMonths + ' tháng'), text('td', money(plan.price)), text('td', aiLimitSummary(plan.aiLimits)), status, actions);
    rows.append(row);
  });
}

async function load() {
  renderPlans(await plansApi.getPlans());
}

// ----- Hộp thoại gói hội viên: chọn nhanh thời hạn/giá, giá có dấu chấm ngăn cách, quyền lợi thêm từng dòng. -----
const planMoney = value => new Intl.NumberFormat('vi-VN').format(value);
function planMonths() { return Number(byId('planMonths').value) || 0; }
function setMonths(value) {
  const preset = ['1', '3', '6', '12'].includes(String(value));
  byId('planMonths').value = value === 'other' ? '' : value;
  byId('planMonthsOther').hidden = preset || !value;
  document.querySelectorAll('#planMonthChips button').forEach(chip => chip.setAttribute('aria-pressed', String(chip.dataset.months === (preset ? String(value) : value ? 'other' : ''))));
  if (value === 'other') byId('planMonths').focus();
  updatePerMonth();
}
function setPrice(value) { byId('planPrice').value = value ? planMoney(value) : ''; updatePerMonth(); }
function updatePerMonth() {
  const price = parseVndAmount(byId('planPrice').value) || 0, months = planMonths();
  byId('planPerMonth').textContent = price && months > 1 ? 'Khoảng ' + planMoney(Math.round(price / months)) + ' đ mỗi tháng' : '';
  document.querySelectorAll('[data-price]').forEach(chip => chip.setAttribute('aria-pressed', String(Number(chip.dataset.price) === price)));
}
function planError(field, message) { const node = document.querySelector('[data-error="' + field + '"]'); if (node) node.textContent = message; }
function addBenefitRow(value = '') {
  const list = byId('planBenefitList');
  if (list.children.length >= 20) { planError('benefits', 'Mỗi gói có tối đa 20 quyền lợi.'); return; }
  const row = text('li'), input = text('input'), remove = text('button', '×', 'plan-remove');
  input.maxLength = 200; input.value = value; input.placeholder = 'Ví dụ: Hiển thị nổi bật trong tìm kiếm gia sư';
  input.setAttribute('aria-label', 'Quyền lợi ' + (list.children.length + 1));
  remove.type = 'button'; remove.setAttribute('aria-label', 'Bỏ quyền lợi này');
  remove.addEventListener('click', () => { row.remove(); if (!list.children.length) addBenefitRow(); });
  input.addEventListener('keydown', event => { if (event.key === 'Enter') { event.preventDefault(); addBenefitRow(); list.lastElementChild.querySelector('input').focus(); } });
  row.append(input, remove); list.append(row);
}

// FE-18: ô lượt AI; chọn "Không giới hạn" thì làm mờ ô số.
// Mở biểu mẫu không bao giờ tick sẵn "Không giới hạn": gói đang không giới hạn thì ô để trống và gợi ý giá trị hiện tại,
// Quản lý phải nhập số hoặc tự tick lại khi lưu.
function setAiLimit(inputId, value, placeholder) {
  byId(inputId).value = value === undefined || value === null ? '' : planMoney(value);
  byId(inputId).placeholder = value === null ? 'Hiện tại: không giới hạn' : placeholder;
  byId(inputId + 'Unlimited').checked = false;
  byId(inputId).disabled = false;
}
function readAiLimit(inputId, field) {
  const result = parseAiLimit(byId(inputId).value, byId(inputId + 'Unlimited').checked);
  if (result.error) planError(field, result.error);
  return result;
}

function openPlan(plan = null) {
  state.plan = plan; byId('planForm').reset(); byId('planNotice').textContent = '';
  document.querySelectorAll('.plan-error').forEach(node => { node.textContent = ''; });
  byId('planDialogTitle').textContent = plan ? 'Sửa gói hội viên' : 'Thêm gói hội viên';
  byId('planName').value = plan?.planName || '';
  setMonths(plan ? String(plan.durationMonths) : '1');
  // Thời hạn không đổi sau khi tạo để không ảnh hưởng gia sư đã mua gói.
  document.querySelectorAll('#planMonthChips button').forEach(chip => { chip.disabled = Boolean(plan); });
  byId('planMonths').disabled = Boolean(plan); byId('planMonthsLocked').hidden = !plan;
  setPrice(plan?.price || '');
  byId('planBenefitList').replaceChildren();
  (plan?.benefits.length ? plan.benefits : ['']).forEach(value => addBenefitRow(value));
  byId('planAiField').hidden = !state.aiReady;
  setAiLimit('planTutorAi', plan?.aiLimits ? plan.aiLimits.tutorDailyLimit : undefined, 'Ví dụ: 50');
  setAiLimit('planLearnerAi', plan?.aiLimits ? plan.aiLimits.learnerDailyLimit : undefined, 'Ví dụ: 20');
  byId('planDialog').showModal(); byId('planName').focus();
}

async function savePlan(event) {
  event.preventDefault(); if (state.savingPlan) return;
  document.querySelectorAll('.plan-error').forEach(node => { node.textContent = ''; });
  const name = byId('planName').value.trim(), months = planMonths(), price = parseVndAmount(byId('planPrice').value);
  const benefits = [...byId('planBenefitList').querySelectorAll('input')].map(input => input.value.trim()).filter(Boolean);
  let ok = true;
  if (!name) { planError('planName', 'Vui lòng nhập tên gói.'); ok = false; }
  if (!state.plan && (!Number.isInteger(months) || months < 1 || months > 36)) { planError('durationMonths', 'Chọn thời hạn từ 1 đến 36 tháng.'); ok = false; }
  if (!Number.isInteger(price)) { planError('price', 'Giá gói là số nguyên (đồng), ví dụ 199.000.'); ok = false; }
  else if (price < 10000 || price > 100000000) { planError('price', 'Giá từ 10.000 đ đến 100.000.000 đ.'); ok = false; }
  if (benefits.some(line => line.length > 200)) { planError('benefits', 'Mỗi quyền lợi tối đa 200 ký tự.'); ok = false; }
  const payload = { planName: name, price, benefits };
  if (state.aiReady) {
    const tutorAi = readAiLimit('planTutorAi', 'tutorDailyAiLimit'), learnerAi = readAiLimit('planLearnerAi', 'learnerDailyAiLimit');
    if (tutorAi.error || learnerAi.error) ok = false;
    payload.tutorDailyAiLimit = tutorAi.value; payload.learnerDailyAiLimit = learnerAi.value;
  }
  if (!ok) return;
  const editing = state.plan;
  state.savingPlan = true; byId('savePlan').disabled = true; byId('savePlan').classList.add('is-busy'); byId('planNotice').textContent = '';
  try {
    if (editing) await plansApi.updatePlan(editing.planId, payload);
    else await plansApi.createPlan({ ...payload, durationMonths: months });
    byId('planDialog').close();
    await page.run(async () => { await load(); notice(editing ? 'Đã lưu thay đổi gói hội viên.' : 'Đã tạo gói hội viên.'); });
  } catch (error) {
    byId('planNotice').textContent = error.message || 'Chưa lưu được gói. Vui lòng thử lại.';
  } finally { state.savingPlan = false; byId('savePlan').disabled = false; byId('savePlan').classList.remove('is-busy'); }
}

async function togglePlan(plan, button) {
  if (plan.active && !confirm('Ngừng bán "' + plan.planName + '"? Gia sư đã mua vẫn dùng được đến hết hạn.')) return;
  if (button) { button.disabled = true; button.classList.add('is-busy'); }
  try {
    await page.run(async () => {
      await plansApi.setActive(plan.planId, !plan.active);
      await load(); notice(plan.active ? 'Đã ngừng bán gói ' + plan.planName + '.' : 'Đã mở bán gói ' + plan.planName + '.');
    });
  } finally {
    if (button) { button.disabled = false; button.classList.remove('is-busy'); }
  }
}

const page = createOperationsPage(load);
byId('createPlan').addEventListener('click', () => openPlan());
byId('planForm').addEventListener('submit', savePlan);
document.querySelectorAll('#planMonthChips button').forEach(chip => chip.addEventListener('click', () => setMonths(chip.dataset.months)));
byId('planMonths').addEventListener('input', updatePerMonth);
document.querySelectorAll('[data-price]').forEach(chip => chip.addEventListener('click', () => setPrice(Number(chip.dataset.price))));
// Đang gõ thì để số thường; rời ô mới thêm dấu chấm, ví dụ 229900 → 229.900.
byId('planPrice').addEventListener('input', () => { const field = byId('planPrice'), clean = field.value.replace(/[^\d.]/g, ''); if (clean !== field.value) field.value = clean; updatePerMonth(); });
byId('planPrice').addEventListener('focus', () => { const value = parseVndAmount(byId('planPrice').value); if (Number.isInteger(value)) byId('planPrice').value = value ? String(value) : ''; });
byId('planPrice').addEventListener('blur', () => { const value = parseVndAmount(byId('planPrice').value); if (Number.isInteger(value)) byId('planPrice').value = value ? planMoney(value) : ''; });
byId('addBenefit').addEventListener('click', () => { addBenefitRow(); byId('planBenefitList').lastElementChild.querySelector('input').focus(); });
['cancelPlan', 'closePlan'].forEach(id => byId(id).addEventListener('click', () => { if (!state.savingPlan) byId('planDialog').close(); }));
['planTutorAi', 'planLearnerAi'].forEach(id => byId(id + 'Unlimited').addEventListener('change', event => {
  byId(id).disabled = event.currentTarget.checked;
  if (event.currentTarget.checked) byId(id).value = ''; else byId(id).focus();
}));
page.start();
