/** Khung quản trị dùng chung cho dashboard và các trang vận hành FE-11. */
import { fetchAPI } from '../../js/api.js';
import { startFormRules } from '../../js/form-rules.js';
/** Trang trong khung quản trị nhưng thuộc phân hệ khác (gói hội viên, thanh toán): không tự thêm dấu sao/kiểm tra. */
const FORM_RULES_EXCLUDED = ['/pages/manager-membership-plans/', '/pages/manager-tutor-memberships/'];
// Sidebar quản trị: mỗi nhóm chức năng là một mục thả xuống; mục con giữ đường dẫn riêng để mở trực tiếp.
// [tên mục, đường dẫn, mô tả ngắn hiện dưới tiêu đề trang, chỉ dành cho Quản lý]
const ADMIN_NAV = [
  {label: 'Tổng quan', icon: 'space_dashboard', href: '/pages/admin-dashboard/', adminOnly: true},
  {label: 'Tổng quan', icon: 'space_dashboard', href: '/pages/manager-dashboard/', managerOnly: true},
  {label: 'Báo cáo tổng hợp', icon: 'monitoring', href: '/pages/manager-reports/', managerOnly: true},
  // Nhóm Doanh thu của Quản lý: doanh thu, giao dịch và gói hội viên gia sư (2026-11-23: chuyển từ Cấu hình hệ thống của Admin).
  {label: 'Doanh thu', icon: 'payments', managerOnly: true, items: [
    ['Báo cáo doanh thu', '/pages/operations-revenue/', 'Doanh thu từ giao dịch gói hội viên gia sư đã thanh toán thành công.', true],
    ['Gói hội viên gia sư', '/pages/manager-membership-plans/', 'Thêm gói, chỉnh giá, quyền lợi và mở bán / ngừng bán gói hội viên của gia sư.', true],
    // FE-09 UC-44/UC-45 (2026-11-23): trang đã có nhưng trước đây không có link trên menu Quản lý.
    ['Hội viên gia sư', '/pages/manager-tutor-memberships/', 'Danh sách gia sư đã đăng ký gói hội viên trả phí, kèm ngày hết hạn.', true]]},
  // FE-14 (Hân): danh sách, chi tiết và trạng thái tài khoản gia sư, học viên.
  // 2026-11-23: đã gỡ trang 'Quản lý người dùng' (FE-11, /pages/manager-users/) vì trùng chức năng với trang này.
  {label: 'Quản lý người dùng', icon: 'manage_accounts', href: '/pages/manager-accounts/', managerOnly: true},
  {label: 'Quản lý nhân viên', icon: 'groups', items: [
    ['Danh sách nhân viên', '/pages/admin-staff/', 'Tạo, sửa thông tin và vai trò, khóa tài khoản nhân viên.']]},
  {label: 'Vận hành hệ thống', icon: 'settings_suggest', items: [
    ['Nhật ký thao tác', '/pages/operations-logs/', 'Ai đã thay đổi gì trong khu quản trị và vào lúc nào.'],
    ['Cấu hình hệ thống', '/pages/operations-config/', 'AI hỗ trợ học tập, email gửi thư cho nhân viên, giới hạn tệp đính kèm và lưu trữ đám mây.']]}
];
const PAGE_ALIASES = {'/pages/notification-broadcasts/': '/pages/notifications/', '/pages/notification-preferences/': '/pages/notifications/', '/pages/support-ticket/': '/pages/support-tickets/'};
const escapeHtml = value => value.replace(/[&<>"]/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;'})[c]);
/** Biểu tượng Material Symbols của sidebar (styles/staff-unified.css). */
const icon = name => name ? '<span class="su-icon" aria-hidden="true">' + name + '</span>' : '';
function adminNavigation() {
  return ADMIN_NAV.map(entry => entry.href
    ? `<a href="${entry.href}"${entry.managerOnly ? ' data-manager-only hidden' : ''}>${icon(entry.icon)}${escapeHtml(entry.label)}</a>`
    : `<details class="nav-group"${entry.managerOnly ? ' data-manager-only hidden' : ''}><summary>${icon(entry.icon)}${escapeHtml(entry.label)}</summary><div class="nav-group-items">${entry.items.map(([label, href, , managerOnly]) => `<a href="${href}"${managerOnly ? ' data-manager-only hidden' : ''}>${escapeHtml(label)}</a>`).join('')}</div></details>`).join('')
    + '<a href="/pages/support-tickets/" data-support-link hidden>' + icon('support_agent') + 'Yêu cầu hỗ trợ</a>';
}
/** Tiêu đề và mô tả trang lấy theo tên mục trong sidebar để hai nơi gọi cùng một tên. */
function decoratePortalPage(path) {
  const heading = document.querySelector('.operations-page-heading');
  const item = ADMIN_NAV.flatMap(entry => entry.items || (entry.lead ? [[entry.label, entry.href, entry.lead]] : [])).find(([, href]) => href === path);
  if (!heading || !item) return;
  heading.querySelector('h1').textContent = item[0];
  const lead = heading.querySelector('p'); if (lead) lead.textContent = item[2];
  document.title = item[0] + ' - KizunaTutor';
}
/** Nhóm yêu cầu hỗ trợ hiện thành mục con dưới "Yêu cầu hỗ trợ" (cùng thứ tự với trang danh sách, tham số ?group=). */
const SUPPORT_GROUPS = {cs: ['Cần xử lý', 'Chờ người dùng xác nhận', 'Đã chuyển Quản lý', 'Đã đóng'], manager: ['Chờ xem xét', 'Đã phản hồi']};
/** Bọc link "Yêu cầu hỗ trợ" cùng danh sách nhóm; đóng sẵn, bấm mới mở, nhớ trạng thái mở khi chuyển trang. */
function attachSupportGroups(link, labels, base) {
  const params = new URLSearchParams(location.search);
  const onList = location.pathname === '/pages/support-tickets/', current = Math.max(0, Number(params.get('group')) || 0);
  attachNavGroup(link, labels.map((label, index) => ({label, href: base + '?group=' + index, current: onList && index === current})), 'supportNavItems', 'kizuna-support-nav-open', onList || location.pathname === '/pages/support-ticket/');
}
/** Các phần của trang Cấu hình hệ thống, mỗi phần là một mục con trên sidebar (tham số ?section=, mặc định phần đầu). */
export const CONFIG_SECTIONS = [['ai', 'AI hỗ trợ học tập'], ['mail', 'Email gửi thư'], ['booking', 'Đặt học thử'], ['storage', 'Lưu trữ đám mây']];
export function currentConfigSection() {
  // Đường dẫn cũ /admin/operations/booking-policy mở thẳng phần Đặt học thử.
  const requested = new URLSearchParams(location.search).get('section') || (location.pathname === '/admin/operations/booking-policy' ? 'booking' : null);
  return CONFIG_SECTIONS.some(([key]) => key === requested) ? requested : CONFIG_SECTIONS[0][0];
}
function attachConfigGroups(link) {
  const onConfig = location.pathname === '/pages/operations-config/', current = currentConfigSection();
  attachNavGroup(link, CONFIG_SECTIONS.map(([key, label]) => ({label, href: '/pages/operations-config/?section=' + key, current: onConfig && key === current})), 'configNavItems', 'kizuna-config-nav-open', onConfig);
}
/** Mục có danh sách con: bấm mục cha để mở/đóng, nhớ trạng thái mở khi chuyển trang. */
function attachNavGroup(link, items, listId, key, forceOpen = false) {
  if (!link || link.closest('.support-nav-group')) return;
  const wrap = document.createElement('div'), list = document.createElement('div');
  wrap.className = 'support-nav-group is-collapsible'; list.className = 'support-nav-items'; list.id = listId;
  items.forEach(({label, href, current}) => {
    const sub = document.createElement('a'); sub.href = href; sub.textContent = label;
    if (current) sub.setAttribute('aria-current', 'page');
    list.append(sub);
  });
  link.replaceWith(wrap); wrap.append(link, list);
  const setOpen = open => { wrap.classList.toggle('is-open', open); link.setAttribute('aria-expanded', String(open)); try { sessionStorage.setItem(key, open ? '1' : '0'); } catch { /* Không lưu được thì chỉ không nhớ trạng thái. */ } };
  let remembered = forceOpen; try { remembered = remembered || sessionStorage.getItem(key) === '1'; } catch { /* Bỏ qua. */ }
  link.setAttribute('aria-controls', list.id); setOpen(remembered);
  link.addEventListener('click', event => { if (event.ctrlKey || event.metaKey || event.shiftKey || event.button) return; event.preventDefault(); setOpen(!wrap.classList.contains('is-open')); });
}
const ROLE_CACHE = 'kizuna-staff-nav-role';
const MANAGER_PATHS = ['/pages/manager-dashboard/', '/pages/manager-reports/', '/pages/operations-revenue/', '/pages/manager-membership-plans/', '/pages/manager-tutor-memberships/', '/pages/manager-accounts/'];
/** Ẩn/hiện mục menu theo vai trò: Admin không thấy mục riêng của Quản lý và ngược lại. */
function applyRoleNavigation(account, csWorkspace) {
  document.querySelectorAll('.sidebar-menu a,.sidebar-menu button').forEach(link => {
    const target = link.getAttribute('href');
    if (account.canAdmin !== false) { link.hidden = link.hasAttribute('data-manager-only') || (link.hasAttribute('data-support-link') && !account.canSupport); return; }
    link.hidden = !((MANAGER_PATHS.includes(target) && account.canReport) || (link.hasAttribute('data-support-link') && account.canSupport) || (csWorkspace && link.hasAttribute('data-cs-navigation') && account.canSupport && !account.canReport));
  });
  if (account.canAdmin === false) {
    document.querySelectorAll('.nav-group').forEach(group => { group.hidden = ![...group.querySelectorAll('a')].some(link => !link.hidden); if (!group.hidden) group.open = [...group.querySelectorAll('a')].some(link => link.getAttribute('href') === location.pathname); });
    document.querySelector('.nav-caption').textContent = csWorkspace ? 'Nhân viên hỗ trợ' : account.canReport ? 'Quản lý' : 'Không gian nội bộ';
  }
}
/** Xóa cookie phiên ở backend và dữ liệu phiên trên trình duyệt rồi về trang đăng nhập. */
export async function logout() {
  try { await fetch('/api/auth/logout', {method: 'POST', credentials: 'include'}); } catch { /* Vẫn xóa phiên phía trình duyệt khi mất kết nối. */ }
  ['kizuna_token', 'kizuna_user'].forEach(key => localStorage.removeItem(key));
  sessionStorage.clear();
  location.assign('/login');
}
/** Mở/đóng menu tài khoản ở góc dưới trái sidebar. */
function bindSidebarAccount() {
  const root = document.getElementById('sidebarAccount'), button = document.getElementById('sidebarAccountButton');
  if (!root || !button) return;
  const setOpen = open => { root.classList.toggle('is-open', open); button.setAttribute('aria-expanded', String(open)); };
  button.addEventListener('click', event => { event.stopPropagation(); setOpen(!root.classList.contains('is-open')); });
  document.addEventListener('click', event => { if (!root.contains(event.target)) setOpen(false); });
  document.addEventListener('keydown', event => { if (event.key === 'Escape') setOpen(false); });
}
export function mountAdminShell() {
  if (!document.body.classList.contains('admin-dashboard') || document.getElementById('adminSidebar')) return;
  // Ô bắt buộc có dấu * đỏ; bấm gửi thì kiểm tra ô trống, định dạng, khoảng ngày của bộ lọc trước khi gọi máy chủ.
  if (!FORM_RULES_EXCLUDED.some(path => location.pathname.startsWith(path))) startFormRules();
  const csWorkspace=document.body.dataset.workspace==='cs';
  // Khung thống nhất cho Quản trị viên / Quản lý / CS: bố cục Cổng học vụ, màu Quản trị viên.
  document.body.classList.add('staff-unified');
  [['staffUnifiedFont', 'https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@400;500;600;700&display=swap'],
   ['staffUnifiedIcons', 'https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined:opsz,wght,FILL,GRAD@20..48,100..700,0..1,-50..200']]
    .forEach(([id, href]) => { if (!document.getElementById(id)) { const link = document.createElement('link'); link.id = id; link.rel = 'stylesheet'; link.href = href; document.head.append(link); } });
  if(csWorkspace){document.body.classList.add('cs-workspace');if(!document.querySelector('link[data-cs-workspace]')){const css=document.createElement('link');css.rel='stylesheet';css.href='/styles/cs-workspace.css';css.dataset.csWorkspace='';document.head.append(css);}}
  // Nạp sau cùng để ghi đè bố cục cũ của admin.css / admin-portal.css / cs-workspace.css
  if (!document.querySelector('link[data-staff-unified]')) { const css = document.createElement('link'); css.rel = 'stylesheet'; css.href = '/styles/staff-unified.css'; css.dataset.staffUnified = ''; document.head.append(css); }
  if (!document.getElementById('staffNavHidden')) { const style = document.createElement('style'); style.id = 'staffNavHidden'; style.textContent = '.staff-unified .sidebar-menu [hidden],.staff-unified .sidebar-menu .nav-group[hidden],.staff-unified .sidebar-bottom [hidden]{display:none!important}'
      // Bỏ tiêu đề trang ở khu Admin/Quản lý/CS (trừ trang Tổng quan, vốn dùng khối chào riêng): sidebar đã cho biết đang ở trang nào.
      // Chỉ ẩn khỏi màn hình, trình đọc màn hình vẫn đọc được tiêu đề.
      + '.staff-unified .operations-page-heading h1,.staff-unified .operations-page-heading>p,.staff-unified .operations-page-heading .role-badge,'
      + '.staff-unified .support-intro h1,.staff-unified .support-intro .support-lead,.staff-unified .support-sheet-head h1,.staff-unified .nt-head h1'
      + '{position:absolute!important;width:1px!important;height:1px!important;margin:-1px!important;padding:0!important;overflow:hidden!important;clip:rect(0 0 0 0)!important;white-space:nowrap!important;border:0!important}'
      + '.staff-unified .operations-page-heading{margin:0!important;padding:0!important;min-height:0!important}.staff-unified .support-intro{margin:0!important}'; document.head.append(style); }
  const shell = document.createElement('template');
  shell.innerHTML = `  <aside class="admin-sidebar" id="adminSidebar" aria-label="Điều hướng quản trị">
    <a class="admin-brand" href="/pages/home/">
      <img src="/assets/logos/kizuna-logo.png" alt="Kizuna Logo" width="40" height="40">
      <span><strong>Kizuna<span class="brand-tutor">Tutor</span></strong><small>Cổng quản trị</small></span>
    </a>
    <!-- FE-12 (2026-11-13): chuông cạnh logo mở khung xem nhanh; mục "Thông báo" cuối sidebar mở trang Thông báo. -->
    <button type="button" class="sidebar-bell" data-notification-bell aria-label="Thông báo">${icon('notifications')}</button>
    <div class="sidebar-menu">
      <p class="nav-caption">Hệ thống quản trị</p>
      <nav>
        <a href="/pages/admin-dashboard/"><img src="/assets/icons/admin-dashboard/nav-overview.svg" alt="">Tổng quan hệ thống</a>
        <a href="/pages/admin-staff/"><img src="/assets/icons/admin-dashboard/nav-users.svg" alt="">Quản lý tài khoản nhân viên</a>
        <a href="/pages/operations-logs/"><img src="/assets/icons/admin-dashboard/nav-logs.svg" alt="">Nhật ký hệ thống</a>
        <a href="/pages/operations-config/"><img src="/assets/icons/admin-dashboard/nav-settings.svg" alt="">Cấu hình hệ thống</a>
        <a href="/pages/operations-statistics/"><img src="/assets/icons/admin-dashboard/nav-statistics.svg" alt="">Thống kê hệ thống</a>
        <a href="/pages/manager-reports/"><img src="/assets/icons/admin-dashboard/nav-statistics.svg" alt="">Báo cáo tổng hợp</a>
        <a href="/pages/support-tickets/" data-support-link hidden><img src="/assets/icons/admin-dashboard/nav-incidents.svg" alt="">Yêu cầu hỗ trợ</a>
        <button type="button" disabled title="Chức năng chưa được tích hợp"><img src="/assets/icons/admin-dashboard/nav-notifications.svg" alt="">Quản lý thông báo</button>
        <button type="button" disabled title="Nội dung chính sách dành cho học viên và gia sư"><img src="/assets/icons/admin-dashboard/nav-policies.svg" alt="">Điều khoản và chính sách</button>
      </nav>
    </div>
    <div class="sidebar-bottom">
      <a href="/pages/notifications/" class="sidebar-notifications">${icon('notifications')}Thông báo</a>
      <!-- Thẻ tài khoản góc dưới trái (giống Cổng học vụ): bấm để mở Hồ sơ cá nhân / Đăng xuất -->
      <div class="sidebar-account" id="sidebarAccount">
        <div class="sidebar-account-panel" id="sidebarAccountPanel" role="menu" aria-label="Tài khoản">
          <a href="/pages/admin-profile/" role="menuitem">${icon('account_circle')}Hồ sơ cá nhân</a>
          <a href="/pages/home/" role="menuitem">${icon('home')}Về trang chủ</a>
          <div class="sidebar-account-divider"></div>
          <button type="button" class="logout-button" role="menuitem">${icon('logout')}Đăng xuất</button>
        </div>
        <button type="button" class="sidebar-account-button" id="sidebarAccountButton" aria-haspopup="menu" aria-expanded="false">
          <span class="admin-avatar" id="sidebarAccountAvatar" aria-hidden="true">KZ</span>
          <span class="sidebar-account-text"><strong id="sidebarAccountName">Đang tải…</strong><small id="sidebarAccountRole"></small></span>
          <span class="su-icon sidebar-account-chevron" aria-hidden="true">expand_less</span>
        </button>
      </div>
    </div>
  </aside>
  <button class="sidebar-backdrop" id="sidebarBackdrop" type="button" aria-label="Đóng điều hướng" hidden></button>
  <header class="admin-topbar">
    <div class="topbar-breadcrumb"><button type="button" id="sidebarToggle" class="menu-toggle" aria-label="Mở điều hướng" aria-controls="adminSidebar" aria-expanded="false">☰</button><span>Quản trị hệ thống</span><span aria-hidden="true">›</span><strong>Cổng quản trị KizunaTutor</strong></div>
    <div class="topbar-actions"><span class="security-status"><span class="status-dot"></span><span id="headerStatus">Không gian quản trị</span></span><button class="notification-button" type="button" disabled aria-label="Thông báo chưa được tích hợp"><img src="/assets/icons/admin-dashboard/bell.svg" alt=""></button><div class="admin-identity"><strong>Không gian quản trị</strong><small>Quản trị viên hệ thống</small></div></div>
  </header>`;
  if(csWorkspace){
    // Logo dùng chung logo trang chủ (không còn ảnh riêng của CSKH); chỉ đổi dòng phụ.
    const root=shell.content,brand=root.querySelector('.admin-brand');brand.querySelector('small').remove();
    root.querySelector('.nav-caption').textContent='Nhân viên hỗ trợ';
    root.querySelector('.sidebar-menu nav').innerHTML=`
      <a href="/cs/dashboard" data-cs-navigation>${icon('space_dashboard')}Tổng quan</a>
      <a href="/cs/support/tickets" data-cs-navigation data-support-link>${icon('support_agent')}Yêu cầu hỗ trợ</a>`;
    // "Thông báo" chỉ còn ở nút chuông cuối sidebar (giống các vai trò khác), không lặp lại trong menu.
    brand.querySelector('span').insertAdjacentHTML('beforeend', '<small>Chăm sóc khách hàng</small>');
    root.querySelector('.topbar-breadcrumb>span').textContent='Không gian làm việc';
    const notifications=root.querySelector('.notification-button');notifications.textContent='Thông báo';
  }
  if(!csWorkspace){
    document.body.classList.add('admin-portal');
    const root=shell.content,topbar=root.querySelector('.admin-topbar'),brand=root.querySelector('.admin-brand'),notifications=root.querySelector('.notification-button');
    root.querySelector('.nav-caption').textContent='Quản trị viên';
    root.querySelector('.sidebar-menu nav').innerHTML=adminNavigation();
    brand.querySelector('small').textContent='Cổng quản trị';
    // Logo giữ ở đầu sidebar như Cổng học vụ (trước đây được chuyển lên thanh trên).
    const bell=document.createElement('span');bell.textContent='Thông báo';notifications.append(bell);
    decoratePortalPage(location.pathname);
  }
  const skipLink = document.querySelector('.skip-link');
  if (skipLink) skipLink.after(shell.content.cloneNode(true));
  else document.body.prepend(shell.content.cloneNode(true));
  const footer = document.createElement('template');
  footer.innerHTML = `    <footer class="admin-footer"><div><img src="/assets/logos/kizuna-logo.png" alt="" width="28" height="28"><strong>Cổng quản trị KizunaTutor</strong><span>•</span><span>Kết nối song ngữ Việt – Nhật</span></div><a href="/pages/home/">Về trang chủ ↗</a></footer>`;
  document.querySelector('main').append(footer.content.cloneNode(true));
  const path = location.pathname;
  const activePath = PAGE_ALIASES[path] || path;
  document.querySelectorAll('.sidebar-menu a,.sidebar-bottom a').forEach(link => {
    const target = new URL(link.href);
    if (target.pathname === activePath && !target.hash) { link.setAttribute('aria-current', 'page'); link.closest('details')?.setAttribute('open', ''); }
  });
  try { const cached = JSON.parse(sessionStorage.getItem(ROLE_CACHE) || 'null'); if (cached) applyRoleNavigation(cached, csWorkspace); } catch { /* Vai trò đã lưu hỏng thì chờ tải lại. */ }
  // Cấu hình hệ thống chỉ dành cho Quản trị viên: chia từng phần ngay trên sidebar.
  if (!csWorkspace) attachConfigGroups(document.querySelector('.sidebar-menu a[href="/pages/operations-config/"]'));
  if(csWorkspace){
    const selected=path.startsWith('/pages/notification')?'/pages/notifications/':path==='/pages/cs-dashboard/'?'/cs/dashboard':'/cs/support/tickets';
    document.querySelectorAll('[data-cs-navigation]').forEach(link=>{const url=new URL(link.href);if(url.pathname+url.search===selected)link.setAttribute('aria-current','page');else link.removeAttribute('aria-current');});
  }
  const title = document.querySelector('h1')?.textContent;
  if (title) document.querySelector('.topbar-breadcrumb strong').textContent = title;
  document.getElementById('headerStatus').textContent = 'Không gian quản trị';
  const identity = document.querySelector('.admin-identity');
  identity.querySelector('strong').textContent = 'Đang xác minh tài khoản…';
  identity.setAttribute('aria-live', 'polite');
  fetchAPI('/admin/operations/me').then(account => {
    identity.querySelector('strong').textContent = account.displayName;
    identity.querySelector('small').textContent = csWorkspace&&account.canSupport&&!account.canReport?'Nhân viên hỗ trợ':account.roleLabel;
    identity.setAttribute('tabindex', '0'); identity.setAttribute('role', 'link'); identity.setAttribute('aria-label', 'Xem hồ sơ cá nhân của ' + account.displayName);
    const openProfile = () => location.assign('/pages/admin-profile/');
    identity.addEventListener('click', openProfile);
    identity.addEventListener('keydown', event => { if (event.key === 'Enter') openProfile(); });
    try { sessionStorage.setItem(ROLE_CACHE, JSON.stringify({canAdmin: account.canAdmin, canReport: account.canReport, canSupport: account.canSupport})); } catch { /* Không lưu được thì lần sau chờ tải vai trò. */ }
    applyRoleNavigation(account, csWorkspace);
    // Trang Thông báo / Yêu cầu hỗ trợ đọc vai trò này để nạp sẵn giao diện khung (js/frame-preload.js).
    try { const frameRole = account.canAdmin ? 'admin' : account.canReport ? 'manager' : account.canSupport ? 'cs' : null; if (frameRole) sessionStorage.setItem('kizuna-frame-role', frameRole); } catch { /* Bỏ qua. */ }
    if (account.canAdmin === false) {
      document.getElementById('headerStatus').textContent = account.roleLabel;
      if (location.pathname === '/pages/admin-dashboard/') location.replace(account.canReport ? '/pages/manager-dashboard/' : account.canSupport?'/cs/dashboard':'/pages/admin-profile/');
    }
    // Admin và Quản lý thấy nút "Gửi thông báo" trong khung chuông.
    if (account.canReport && !csWorkspace) document.querySelector('.notification-button')?.setAttribute('data-can-broadcast', 'true');
    const supportLink = document.querySelector('[data-support-link]');
    supportLink.hidden = !account.canSupport;
    if (account.canSupport) supportLink.href = account.canReport ? '/manager/support/tickets' : '/cs/support/tickets';
    if (account.canSupport && account.canReport) supportLink.lastChild.textContent = 'Yêu cầu chuyển lên';
    if (account.canSupport) attachSupportGroups(supportLink, account.canReport ? SUPPORT_GROUPS.manager : SUPPORT_GROUPS.cs, account.canReport ? '/manager/support/tickets' : '/cs/support/tickets');
    const avatar = document.createElement('span');
    avatar.className = 'admin-avatar';
    avatar.textContent = account.displayName.trim().split(/\s+/).slice(-2).map(word => word[0]).join('').toLocaleUpperCase('vi-VN');
    avatar.setAttribute('aria-hidden', 'true');
    if (account.avatarUrl) {
      try {
        const url = new URL(account.avatarUrl, location.origin);
        if (url.protocol === 'https:' || (url.origin === location.origin && url.pathname.startsWith('/assets/'))) {
          const image = document.createElement('img'); image.src = url.href; image.alt = ''; image.referrerPolicy = 'no-referrer';
          image.addEventListener('error', () => image.remove()); avatar.append(image);
        }
      } catch { /* Dùng chữ viết tắt nếu địa chỉ ảnh không hợp lệ. */ }
    }
    identity.before(avatar);
    // Thẻ tài khoản ở góc dưới trái sidebar
    document.getElementById('sidebarAccountName').textContent = account.displayName;
    // Dòng chữ xám dưới tên hiện email (giống mọi sidebar); /admin/operations/me không trả email nên lấy từ phiên đăng nhập
    let sidebarEmail = '';
    try { sidebarEmail = String(JSON.parse(localStorage.getItem('kizuna_user') || 'null')?.email || '').trim(); } catch { /* phiên hỏng: hiện vai trò */ }
    const sidebarRole = document.getElementById('sidebarAccountRole');
    sidebarRole.textContent = sidebarEmail || identity.querySelector('small').textContent;
    if (sidebarEmail) sidebarRole.title = sidebarEmail;
    const sidebarAvatar = avatar.cloneNode(true); sidebarAvatar.id = 'sidebarAccountAvatar';
    document.getElementById('sidebarAccountAvatar').replaceWith(sidebarAvatar);
  }).catch(error => {
    if (error.status === 401) { location.assign('/login'); return; }
    identity.querySelector('strong').textContent = 'Chưa xác minh tài khoản';
    identity.querySelector('small').textContent = 'Vui lòng kiểm tra kết nối hoặc phiên truy cập';
    document.getElementById('sidebarAccountName').textContent = 'Chưa xác minh tài khoản';
  });
  bindSidebarAccount();
  // Ô ngày trong khu quản trị/CS hiện theo ngày/tháng/năm, không phụ thuộc ngôn ngữ trình duyệt.
  import('/js/pages/date-input-vi.js').then(module => module.watchDateInputs()).catch(() => {});
  // FE-12: chuông mở khung xem nhanh thông báo (dùng chung với các khung khác).
  const bell = document.querySelector('.notification-button');
  if (bell) bell.dataset.notificationBell = '';
  import('/js/pages/notification-badge.js').then(module => module.attachNotificationBadges()).catch(() => {});
  document.querySelector('.logout-button')?.addEventListener('click', logout);
  const sidebar = document.getElementById('adminSidebar');
  const toggle = document.getElementById('sidebarToggle');
  const backdrop = document.getElementById('sidebarBackdrop');
  function setOpen(open) {
    sidebar.inert = !open && matchMedia('(max-width: 760px)').matches;
    sidebar.classList.toggle('is-open', open);
    toggle.setAttribute('aria-expanded', String(open));
    toggle.setAttribute('aria-label', open ? 'Đóng điều hướng' : 'Mở điều hướng');
    backdrop.hidden = !open;
    if (open) (sidebar.querySelector('a[aria-current]') || sidebar.querySelector('a')).focus();
  }
  toggle.addEventListener('click', () => setOpen(!sidebar.classList.contains('is-open')));
  backdrop.addEventListener('click', () => { setOpen(false); toggle.focus(); });
  document.addEventListener('keydown', event => {
    if (!sidebar.classList.contains('is-open')) return;
    if (event.key === 'Escape') { setOpen(false); toggle.focus(); }
    if (event.key === 'Tab') {
      const links = [...sidebar.querySelectorAll('a[href]')];
      const first = links[0], last = links[links.length - 1];
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
    }
  });
  sidebar.querySelectorAll('a').forEach(link => link.addEventListener('click', () => setOpen(false)));
  matchMedia('(max-width: 760px)').addEventListener('change', () => setOpen(false));
  setOpen(false);
}
