/**
 * KizunaTutor - Trang Học & Tra Cứu Từ Vựng Theo Chủ Đề (Learning Support)
 * Hỗ trợ 3 chế độ xem: 🎯 Chuẩn thi JLPT | 🈸 Trọng tâm Hán tự | 🔤 Trọng tâm Kana
 */
import { initLearnerShell } from '/components/learner-layout/learner-layout.js';
import { showToast } from '/js/main.js';
import { apiClient } from '/js/apiClient.js';
import { voicevoxClient } from '/js/voicevoxClient.js';
import { renderPagination } from '/components/pagination/pagination.js';

let pendingVocabToSave = null;
let lastSelectedVocabDeckId = '';
try {
  lastSelectedVocabDeckId = localStorage.getItem('kizuna_last_selected_deck_id') || '';
} catch (e) {}

const JLPT_TOPIC_LABELS = {
  JLPT_N5: 'JLPT N5',
  JLPT_N4: 'JLPT N4',
  JLPT_N3: 'JLPT N3',
  JLPT_N2: 'JLPT N2',
  JLPT_N1: 'JLPT N1'
};

let currentTopics = [
  { id: 'JLPT_N5', code: 'JLPT_N5', titleVn: 'JLPT N5', count: '650' },
  { id: 'JLPT_N4', code: 'JLPT_N4', titleVn: 'JLPT N4', count: '750' },
  { id: 'JLPT_N3', code: 'JLPT_N3', titleVn: 'JLPT N3', count: '1.200' },
  { id: 'JLPT_N2', code: 'JLPT_N2', titleVn: 'JLPT N2', count: '1.800' },
  { id: 'JLPT_N1', code: 'JLPT_N1', titleVn: 'JLPT N1', count: '2.400' }
];

let activeTopic = '';
let vocabList = [];
let currentFilteredList = [];
let currentPage = 0;
let pageSize = 18;
const VOCAB_PAGE_SIZES = [18, 36, 72];
let currentViewMode = localStorage.getItem('kizuna_vocab_view_mode') || 'jlpt'; // 'jlpt' | 'kanji' | 'kana'
let isStandbyMode = true; // Trạng thái chờ tra cứu khi mới vào trang

// Danh sách các từ vựng ưu tiên hiển thị Hiragana / Katakana ở trình độ sơ cấp (JLPT N5/N4)
// theo đúng quy chuẩn khảo thí JLPT và giáo trình Minna no Nihongo
const KANA_PREFER_SET = new Set([
  // Đại từ, từ chỉ định, nghi vấn từ
  'これ', 'それ', 'あれ', 'どれ', 'ここ', 'そこ', 'あそこ', 'どこ',
  'こちら', 'そちら', 'あちら', 'どちら', 'こっち', 'そっち', 'あっち', 'どっち',
  'だれ', 'どなた', 'いつ', 'いくら', 'いくつ', 'どう', 'どんな', 'どうして', 'なぜ', 'なに', 'なん',
  'あなた', 'あの', 'この', 'その', 'どの', 'ぼく', 'わたし',
  // Lời chào, phó từ, liên từ
  'ありがとう', 'こんにちは', 'こんばんは', 'おはよう', 'さようなら', 'すみません', 'ごめんなさい',
  'どうぞ', 'どうも', 'たくさん', 'あまり', 'とても', 'たいへん', 'すこし', 'ちょっと', 'ちょうど',
  'だんだん', 'そろそろ', 'いつも', 'ときどき', 'たぶん', 'ぜんぜん', 'もっと', 'もう', 'まだ',
  'いっしょに', 'まっすぐ', 'ゆっくり', 'よく', 'すぐ', 'また', 'そして', 'それから', 'でも',
  // Danh từ thường viết bằng Kana ở N5/N4 (Chữ Hán thuộc N2/N1)
  'あめ', 'つくえ', 'いす', 'くつ', 'くつした', 'めがね', 'さいふ', 'かぎ', 'かばん', 'はこ',
  'りんご', 'みかん', 'たまご', 'ごはん', 'おちゃ', 'みず', 'くだもの', 'おかし', 'ねこ', 'いぬ',
  'とり', 'さかな', 'へや', 'にわ', 'うち', 'いえ', 'まち', 'くるま', 'バス', 'タクシー', 'パン',
  'テレビ', 'ラジオ', 'カメラ', 'コーヒー', 'トイレ', 'シャワー', 'ベッド', 'シャツ', 'ネクタイ',
  // Động từ thường viết bằng Kana ở sơ cấp
  'やる', 'くれる', 'もらう', 'あげる', 'いる', 'ある', 'あびる', 'できる',
  // Tính từ thường viết bằng Kana ở sơ cấp
  'いい', 'よい', 'きれい', 'きれいな', 'かわいい', 'おいしい', 'まずい', 'すごい'
]);

function boot() {
  initLearnerShell({
    activeMenu: 'learning-support',
    pageTitle: 'Tra cứu từ vựng',
    badge: 'Học tập & rèn luyện'
  });

  initPage();
  initViewModeToggles();
  initVocabDeckModal();
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', boot);
} else {
  boot();
}

function debounce(fn, delay = 250) {
  let timer = null;
  return function (...args) {
    clearTimeout(timer);
    timer = setTimeout(() => fn.apply(this, args), delay);
  };
}

async function initPage() {
  const params = new URLSearchParams(window.location.search);
  const qSearch = params.get('q') || params.get('keyword') || params.get('search');
  const qTopic = params.get('topic');

  if (qSearch || qTopic) {
    isStandbyMode = false;
    if (qTopic) activeTopic = qTopic;
  } else {
    isStandbyMode = true;
  }

  await loadTopics();
  renderTopicSelect();
  if (activeTopic) {
    const matched = currentTopics.find(t => String(t.code || t.id) === activeTopic);
    const badge = document.getElementById('activeTopicBadge');
    if (badge && matched) {
      badge.textContent = matched.titleVn;
    }
    await loadVocabularies();
  } else {
    renderVocabPage();
  }

  const searchInput = document.getElementById('searchVocabInput');
  const clearBtn = document.getElementById('btnClearVocabSearch');

  if (qSearch && searchInput) {
    searchInput.value = qSearch;
    clearBtn?.classList.remove('hidden');
    filterVocab(qSearch);
  }

  const debouncedFilter = debounce((val) => {
    filterVocab(val);
  }, 250);

  if (searchInput) {
    searchInput.addEventListener('input', (e) => {
      const val = e.target.value;
      if (clearBtn) {
        if (val && val.trim().length > 0) {
          clearBtn.classList.remove('hidden');
        } else {
          clearBtn.classList.add('hidden');
        }
      }
      if (val && val.trim().length > 0) {
        isStandbyMode = false;
      }
      debouncedFilter(val);
    });

    clearBtn?.addEventListener('click', () => {
      searchInput.value = '';
      clearBtn.classList.add('hidden');
      searchInput.focus();
      isStandbyMode = true;
      renderVocabPage();
    });
  }

  // Gắn sự kiện các nút gợi ý nhanh trên màn hình chờ
  document.querySelectorAll('.btn-vocab-quick-chip').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      e.stopPropagation();
      const topic = btn.getAttribute('data-quick-topic');
      const search = btn.getAttribute('data-quick-search');
      isStandbyMode = false;

      if (topic) {
        activeTopic = topic;
        const matched = currentTopics.find(t => String(t.code || t.id) === activeTopic);
        const badge = document.getElementById('activeTopicBadge');
        if (badge && matched) {
          badge.textContent = matched.titleVn;
        }
        if (searchInput) searchInput.value = '';
        clearBtn?.classList.add('hidden');
        renderTopicSelect();
        loadVocabularies();
      } else if (search) {
        if (searchInput) searchInput.value = search;
        clearBtn?.classList.remove('hidden');
        filterVocab(search);
      }
      document.getElementById('vocabGrid')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    });
  });
}

/**
 * Khởi tạo bộ nút chuyển chế độ xem: Chuẩn JLPT / Chữ Hán / Chữ Kana
 */
function initViewModeToggles() {
  updateViewModeButtons();

  document.querySelectorAll('[data-view-mode]').forEach(btn => {
    btn.addEventListener('click', () => {
      const mode = btn.dataset.viewMode;
      if (mode && mode !== currentViewMode) {
        currentViewMode = mode;
        try {
          localStorage.setItem('kizuna_vocab_view_mode', mode);
        } catch (e) {}
        updateViewModeButtons();
        renderVocabPage();

        const modeNames = {
          jlpt: '🎯 Chuẩn thi JLPT (Tự động thích ứng Kana/Kanji)',
          kanji: '🈸 Trọng tâm Hán tự (Ưu tiên mặt chữ Hán)',
          kana: '🔤 Trọng tâm Kana (Ưu tiên Hiragana / Katakana)'
        };
        showToast(`Đã chuyển chế độ: ${modeNames[mode] || mode}`, 'info');
      }
    });
  });
}

function updateViewModeButtons() {
  const modes = ['jlpt', 'kanji', 'kana'];
  modes.forEach(m => {
    const btn = document.querySelector(`[data-view-mode="${m}"]`);
    if (btn) {
      if (m === currentViewMode) {
        btn.className = 'px-2.5 py-1 text-xs font-bold rounded-md transition cursor-pointer bg-white text-[#006194] shadow-xs';
      } else {
        btn.className = 'px-2.5 py-1 text-xs font-medium rounded-md transition cursor-pointer text-[#64748B] hover:text-[#0F172A]';
      }
    }
  });
}

/**
 * Kiểm tra xem từ vựng nên hiển thị to bằng Kana hay Kanji theo chuẩn thi JLPT
 */
function shouldDisplayKana(v) {
  if (currentViewMode === 'kana') return true;
  if (currentViewMode === 'kanji') return false;

  // Chế độ 'jlpt':
  const word = (v.word || '').trim();
  const reading = (v.reading || v.furigana || '').trim();
  const level = (v.level || '').toUpperCase();

  // 1. Nếu từ vốn là thuần Kana (word == reading hoặc không có Hán Việt)
  if (word === reading || !v.hanViet || v.hanViet.trim() === '') return true;

  // 2. Nếu là từ mượn Katakana hoặc từ thuần Hiragana
  if (/^[ぁ-んァ-ヶー・\s]+$/.test(word)) return true;

  // 3. Nếu là N5 hoặc N4 và nằm trong tập từ vựng ưu tiên Kana
  if (level === 'N5' || level === 'N4' || !level || level === 'JLPT') {
    if (KANA_PREFER_SET.has(reading) || KANA_PREFER_SET.has(word)) {
      return true;
    }
  }

  return false;
}

function getAuthHeaders(customHeaders = {}) {
  const headers = { 'Accept': 'application/json', ...customHeaders };
  try {
    const token = localStorage.getItem('kizuna_token') || localStorage.getItem('access_token');
    if (token) headers['Authorization'] = `Bearer ${token}`;
  } catch (e) {}
  return headers;
}

async function loadTopics() {
  try {
    const res = await fetch('/api/learner/topics', {
      headers: getAuthHeaders()
    });
    if (res.ok) {
      const data = await res.json();
      if (Array.isArray(data) && data.length > 0) {
        const filtered = data
          .filter(t => Object.prototype.hasOwnProperty.call(JLPT_TOPIC_LABELS, String(t.code || t.id || '')))
          .map(t => {
            const key = String(t.code || t.id || '');
            return { ...t, titleVn: JLPT_TOPIC_LABELS[key] };
          });
        if (filtered.length > 0) {
          currentTopics = filtered;
        }
      }
    }
  } catch (e) {
    // Sử dụng danh mục mặc định
  }
}

function renderTopicSelect() {
  const select = document.getElementById('topicSelect');
  if (!select) return;

  select.innerHTML = [
    '<option value="">-- Chọn cấp độ JLPT --</option>',
    ...currentTopics.map(t => {
      const topicKey = String(t.code || t.id || '');
      return `<option value="${topicKey}">${t.titleVn}</option>`;
    })
  ].join('');

  select.value = activeTopic || '';

  if (select.dataset.bound !== 'true') {
    select.dataset.bound = 'true';
    select.addEventListener('change', () => {
      activeTopic = select.value;
      const badge = document.getElementById('activeTopicBadge');
      const searchInput = document.getElementById('searchVocabInput');
      if (searchInput) searchInput.value = '';
      document.getElementById('btnClearVocabSearch')?.classList.add('hidden');

      if (!activeTopic) {
        isStandbyMode = true;
        if (badge) badge.textContent = 'Chưa chọn';
        renderVocabPage();
        return;
      }

      isStandbyMode = false;
      const matched = currentTopics.find(t => String(t.code || t.id) === activeTopic);
      if (badge && matched) {
        badge.textContent = matched.titleVn;
      }
      loadVocabularies();
    });
  }
}

function renderVocabSkeleton(grid) {
  if (!grid) return;
  grid.innerHTML = Array(6).fill(0).map(() => `
    <div class="bg-white border border-[#E2E8F0] rounded-xl p-3.5 flex flex-col justify-between h-48 animate-pulse">
      <div class="space-y-2.5">
        <div class="flex items-start justify-between gap-2 pb-2.5 border-b border-slate-100">
          <div class="space-y-1.5 flex-1">
            <div class="h-6 w-28 bg-slate-200 rounded"></div>
            <div class="h-3 w-36 bg-slate-100 rounded"></div>
          </div>
          <div class="h-4 w-12 bg-slate-200 rounded-full"></div>
        </div>
        <div class="h-4 bg-slate-200 rounded w-4/5 mt-2"></div>
        <div class="h-8 bg-slate-50 border border-slate-100 rounded-lg"></div>
      </div>
      <div class="pt-2 border-t border-slate-100 flex gap-2">
        <div class="h-7 bg-slate-100 rounded-lg flex-1"></div>
        <div class="h-7 bg-slate-100 rounded-lg w-8"></div>
        <div class="h-7 bg-slate-100 rounded-lg w-8"></div>
      </div>
    </div>
  `).join('');
}

async function loadVocabularies() {
  const grid = document.getElementById('vocabGrid');
  const emptyState = document.getElementById('vocabEmptyState');
  if (!grid) return;

  renderVocabSkeleton(grid);

  try {
    const res = await fetch(`/api/learner/vocabularies?topic=${encodeURIComponent(activeTopic)}&limit=3500`, {
      headers: getAuthHeaders()
    });
    if (res.ok) {
      const data = await res.json();
      vocabList = Array.isArray(data) ? data : (data.content || data.items || []);
    } else if (res.status === 401) {
      const pager = document.getElementById('vocabPagination');
      if (pager) pager.innerHTML = '';
      grid.innerHTML = `
        <div class="col-span-full p-8 text-center bg-white rounded-2xl border border-slate-200 space-y-3">
          <div class="w-12 h-12 mx-auto rounded-full bg-[#eaedff] text-[#006194] flex items-center justify-center">
            <span class="material-symbols-outlined text-[24px]">lock</span>
          </div>
          <h3 class="text-base font-bold text-[#0F2545]">Vui lòng đăng nhập</h3>
          <p class="text-xs text-[#64748B]">Đăng nhập để xem danh mục từ vựng học tập của bạn.</p>
          <a href="/pages/login/" class="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#006194] text-white text-xs font-semibold hover:bg-[#007bb9] no-underline">
            <span>Đăng nhập ngay</span>
          </a>
        </div>
      `;
      return;
    } else if (res.status === 403) {
      const pager = document.getElementById('vocabPagination');
      if (pager) pager.innerHTML = '';
      grid.innerHTML = `
        <div class="col-span-full p-8 text-center bg-white rounded-2xl border border-slate-200 space-y-3">
          <div class="w-12 h-12 mx-auto rounded-full bg-[#eaedff] text-[#006194] flex items-center justify-center">
            <span class="material-symbols-outlined text-[24px]">school</span>
          </div>
          <h3 class="text-base font-bold text-[#0F2545]">Chưa vào lớp học</h3>
          <p class="text-xs text-[#64748B]">Bạn cần được gia sư thêm vào ít nhất một lớp học để mở khóa toàn bộ kho từ vựng.</p>
          <a href="/pages/tutor-discovery/" class="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#006194] text-white text-xs font-semibold hover:bg-[#007bb9] no-underline">
            <span>Tìm gia sư</span>
          </a>
        </div>
      `;
      return;
    } else {
      vocabList = [];
    }
  } catch (e) {
    vocabList = [];
  }

  if (!vocabList || vocabList.length === 0) {
    vocabList = getSampleVocab(activeTopic);
  }

  currentFilteredList = [...vocabList];
  currentPage = 0;
  renderVocabPage();
}

/**
 * Hiển thị trang dữ liệu hiện tại kết hợp cùng thanh phân trang dùng chung
 */
function renderVocabPage() {
  const grid = document.getElementById('vocabGrid');
  const emptyState = document.getElementById('vocabEmptyState');
  const standbyState = document.getElementById('vocabStandbyState');
  const paginationContainer = document.getElementById('vocabPagination');
  if (!grid) return;

  // 0. Nếu đang ở trạng thái chờ tra cứu (Standby State)
  if (isStandbyMode) {
    if (standbyState) standbyState.classList.remove('hidden');
    grid.innerHTML = '';
    grid.classList.add('hidden');
    emptyState?.classList.add('hidden');
    if (paginationContainer) paginationContainer.innerHTML = '';
    return;
  }

  // Khi đã vào trạng thái duyệt kết quả, ẩn màn hình chờ
  if (standbyState) standbyState.classList.add('hidden');
  grid.classList.remove('hidden');

  const total = currentFilteredList.length;
  if (total === 0) {
    grid.innerHTML = '';
    emptyState?.classList.remove('hidden');
    if (paginationContainer) paginationContainer.innerHTML = '';
    return;
  }

  emptyState?.classList.add('hidden');

  const totalPages = Math.ceil(total / pageSize) || 1;
  if (currentPage >= totalPages) {
    currentPage = totalPages - 1;
  }
  if (currentPage < 0) {
    currentPage = 0;
  }

  const startIdx = currentPage * pageSize;
  const pageItems = currentFilteredList.slice(startIdx, startIdx + pageSize);

  renderVocabGrid(pageItems);

  if (paginationContainer) {
    renderPagination(
      paginationContainer,
      {
        page: currentPage,
        size: pageSize,
        totalElements: total
      },
      {
        sizes: VOCAB_PAGE_SIZES,
        onPage: (p) => {
          currentPage = p;
          renderVocabPage();
          const topAnchor = document.getElementById('topicSelect') || grid;
          topAnchor?.scrollIntoView({ behavior: 'smooth', block: 'start' });
        },
        onSize: (s) => {
          pageSize = s;
          currentPage = 0;
          renderVocabPage();
        }
      }
    );
  }
}

function renderVocabGrid(items) {
  const grid = document.getElementById('vocabGrid');
  const emptyState = document.getElementById('vocabEmptyState');
  if (!grid) return;

  if (!items || items.length === 0) {
    grid.innerHTML = '';
    emptyState?.classList.remove('hidden');
    return;
  }

  emptyState?.classList.add('hidden');

  grid.innerHTML = items.map(v => {
    const isKanaMain = shouldDisplayKana(v);
    const mainText = isKanaMain ? (v.reading || v.furigana || v.word) : (v.word || v.kanji);
    const hasKanji = Boolean(v.word && v.reading && v.word !== v.reading && v.hanViet && v.hanViet.trim() !== '');

    let subLineHtml = '';
    if (isKanaMain) {
      if (hasKanji) {
        subLineHtml = `
          <div class="flex items-center gap-1.5 mt-0.5 text-xs text-[#64748B] font-mono truncate" title="Chữ Hán tham khảo">
            <span class="text-slate-400">Hán tự:</span>
            <span class="font-bold text-[#0F172A] font-japanese">${escapeHtml(v.word)}</span>
            <span class="text-slate-300">•</span>
            <span class="text-[#0369A1] font-bold uppercase">${escapeHtml(v.hanViet)}</span>
          </div>
        `;
      } else {
        subLineHtml = `
          <div class="flex items-center gap-1.5 mt-0.5 text-xs text-[#64748B] font-mono truncate">
            <span>${v.romaji ? escapeHtml(v.romaji) : 'Từ thuần Kana'}</span>
          </div>
        `;
      }
    } else {
      subLineHtml = `
        <div class="flex items-center gap-1.5 mt-0.5 text-xs text-[#64748B] font-mono truncate">
          <span>${escapeHtml(v.furigana || v.reading || '')}</span>
          ${v.hanViet ? `<span class="text-slate-300">•</span><span class="text-[#0369A1] font-bold uppercase">${escapeHtml(v.hanViet)}</span>` : ''}
        </div>
      `;
    }

    return `
      <div class="bg-white border border-[#E2E8F0] rounded-xl p-3.5 hover:border-[#CBD5E1] transition-all flex flex-col justify-between h-full min-w-0 group shadow-xs">
        <div class="space-y-2.5 flex-1 min-w-0">
          <div class="flex items-start justify-between gap-2 pb-2.5 border-b border-[#E2E8F0]">
            <div class="min-w-0">
              <div class="text-xl md:text-2xl font-bold font-japanese text-[#0F172A] leading-snug truncate" title="${escapeHtml(mainText)}">
                ${escapeHtml(mainText)}
              </div>
              ${subLineHtml}
            </div>
            <span class="px-2.5 py-0.5 text-[11px] font-bold rounded-full bg-[#E0F2FE] text-[#0369A1] border border-[#BAE6FD] shrink-0">
              ${escapeHtml(v.level || 'JLPT')}
            </span>
          </div>

          <div class="text-xs md:text-sm font-semibold text-[#0F172A] leading-relaxed break-words">
            ${escapeHtml(v.meaning || v.meaningVn || 'Đang cập nhật')}
          </div>

          ${v.example ? `
            <div class="p-2.5 bg-[#F8FAFC] border border-[#E2E8F0] rounded-xl text-xs space-y-1 break-words">
              <div class="font-japanese font-medium text-[#0F172A]">${escapeHtml(v.example)}</div>
              <div class="text-[#64748B] italic">${escapeHtml(v.exampleMeaning || '')}</div>
            </div>
          ` : ''}
        </div>

        <!-- Cụm nút hành động bám sát đáy (mt-auto) -->
        <div class="pt-3 mt-auto border-t border-[#E2E8F0] flex items-center justify-between gap-2">
          <button type="button"
                  data-action="speak-vocab"
                  data-word="${escapeHtml(v.word || v.kanji || v.reading)}"
                  class="flex-1 py-1.5 px-3 rounded-lg border border-[#CBD5E1] bg-white hover:bg-[#E0F2FE] hover:border-[#BAE6FD] text-[#0F172A] hover:text-[#006194] text-xs font-semibold flex items-center justify-center gap-1.5 transition cursor-pointer"
                  title="Nghe phát âm từ vựng">
            <span class="material-symbols-outlined text-[16px] text-[#006194]">volume_up</span>
            <span>Phát âm</span>
          </button>
          <button type="button"
                  data-action="save-vocab"
                  data-word="${escapeHtml(isKanaMain ? (v.reading || v.word) : (v.word || v.reading))}"
                  data-reading="${escapeHtml(v.furigana || v.reading || '')}"
                  data-meaning="${escapeHtml(v.meaning || v.meaningVn || '')}"
                  data-level="${escapeHtml(v.level || 'JLPT')}"
                  class="p-1.5 rounded-lg border border-[#CBD5E1] bg-white hover:bg-[#E0F2FE] text-[#64748B] hover:text-[#006194] transition cursor-pointer"
                  title="Cất vào bộ thẻ Flashcards">
            <span class="material-symbols-outlined text-[18px]">bookmark_add</span>
          </button>
          <button type="button"
                  onclick="navigator.clipboard?.writeText('${escapeHtml(v.word || v.kanji)}'); showToast('Đã sao chép từ vựng.', 'info');"
                  class="p-1.5 rounded-lg border border-[#CBD5E1] bg-white hover:bg-slate-50 text-[#64748B] hover:text-[#0F172A] transition cursor-pointer"
                  title="Sao chép từ vựng">
            <span class="material-symbols-outlined text-[18px]">content_copy</span>
          </button>
        </div>
      </div>
    `;
  }).join('');

  // Gắn sự kiện cho các nút hành động
  grid.querySelectorAll('[data-action="speak-vocab"]').forEach(btn => {
    btn.addEventListener('click', async (e) => {
      e.preventDefault();
      await voicevoxClient.speakWithButton(btn.dataset.word, btn);
    });
  });

  grid.querySelectorAll('[data-action="save-vocab"]').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      openVocabSaveDeckModal(btn.dataset.word, btn.dataset.reading, btn.dataset.meaning, btn.dataset.level);
    });
  });
}

function escapeHtml(text) {
  if (text === null || text === undefined) return '';
  return String(text)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;');
}

async function speakWord(text, btn = null) {
  if (!text) return;
  if (btn) {
    return voicevoxClient.speakWithButton(text, btn);
  }
  try {
    await voicevoxClient.speak(text);
  } catch (e) {
    console.debug('Lỗi phát âm từ vựng:', e);
  }
}

function initVocabDeckModal() {
  const modal = document.getElementById('vocabSaveToDeckModal');
  const closeBtn = document.getElementById('btnCloseVocabDeckModal');
  const cancelBtn = document.getElementById('btnCancelVocabDeckModal');
  const form = document.getElementById('formSaveVocabToDeck');
  const selectEl = document.getElementById('modalVocabDeckSelect');
  const newWrapper = document.getElementById('newVocabDeckInputWrapper');
  const newNameInput = document.getElementById('modalNewVocabDeckNameInput');

  if (!modal || !form || !selectEl) return;

  closeBtn?.addEventListener('click', closeVocabDeckModal);
  cancelBtn?.addEventListener('click', closeVocabDeckModal);
  modal.addEventListener('click', (e) => {
    if (e.target === modal) closeVocabDeckModal();
  });
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !modal.classList.contains('hidden')) {
      closeVocabDeckModal();
    }
  });

  selectEl.addEventListener('change', () => {
    if (selectEl.value === '__NEW__') {
      newWrapper?.classList.remove('hidden');
      newNameInput?.focus();
    } else {
      newWrapper?.classList.add('hidden');
    }
  });

  form.addEventListener('submit', submitSaveVocabToDeck);
}

async function openVocabSaveDeckModal(word, reading, meaning, level = 'N5') {
  if (!word) return;
  pendingVocabToSave = { word, reading: reading || '', meaning: meaning || '', level: level || 'N5' };

  const wordEl = document.getElementById('modalVocabWord');
  const readingEl = document.getElementById('modalVocabReading');
  const meaningEl = document.getElementById('modalVocabMeaning');
  const levelEl = document.getElementById('modalVocabLevel');

  if (wordEl) wordEl.textContent = word;
  if (readingEl) readingEl.textContent = (reading && reading !== word) ? `(${reading})` : '';
  if (meaningEl) meaningEl.textContent = meaning || 'Chưa cập nhật nghĩa';
  if (levelEl) levelEl.textContent = level || 'N5';

  const modal = document.getElementById('vocabSaveToDeckModal');
  if (modal) {
    modal.classList.remove('hidden');
    modal.classList.add('flex');
  }

  await loadVocabDeckOptions();
}

function closeVocabDeckModal() {
  const modal = document.getElementById('vocabSaveToDeckModal');
  if (modal) {
    modal.classList.add('hidden');
    modal.classList.remove('flex');
  }
}

async function loadVocabDeckOptions() {
  const selectEl = document.getElementById('modalVocabDeckSelect');
  const newWrapper = document.getElementById('newVocabDeckInputWrapper');
  const newNameInput = document.getElementById('modalNewVocabDeckNameInput');
  if (!selectEl) return;

  selectEl.innerHTML = '<option value="">Đang tải danh sách bộ thẻ...</option>';
  if (newWrapper) newWrapper.classList.add('hidden');
  if (newNameInput) newNameInput.value = '';

  let decks = [];
  try {
    decks = await apiClient.getDecks();
  } catch (err) {
    console.error('Lỗi tải danh sách bộ thẻ:', err);
  }

  if (!Array.isArray(decks) || decks.length === 0) {
    selectEl.innerHTML = `
      <option value="__DEFAULT_VOCAB__">Từ Vựng Sổ Tay (Tạo mặc định • 0 thẻ)</option>
      <option value="__NEW__">➕ Tạo bộ thẻ mới...</option>
    `;
    return;
  }

  const optionsHtml = decks.map(d => {
    const count = Array.isArray(d.cards) ? d.cards.length : 0;
    return `<option value="${escapeHtml(d.id)}">${escapeHtml(d.title || 'Bộ thẻ')} (${count} thẻ)</option>`;
  }).join('');

  selectEl.innerHTML = optionsHtml + '<option value="__NEW__">➕ Tạo bộ thẻ mới...</option>';

  if (lastSelectedVocabDeckId && decks.some(d => String(d.id) === String(lastSelectedVocabDeckId))) {
    selectEl.value = lastSelectedVocabDeckId;
  }
}

async function submitSaveVocabToDeck(e) {
  e.preventDefault();
  if (!pendingVocabToSave) return;

  const selectEl = document.getElementById('modalVocabDeckSelect');
  const newNameInput = document.getElementById('modalNewVocabDeckNameInput');
  const submitBtn = document.getElementById('btnConfirmSaveVocabDeck');
  if (!selectEl) return;

  const selectedValue = selectEl.value;
  const { word, reading, meaning, level } = pendingVocabToSave;

  if (selectedValue === '__NEW__' && (!newNameInput || !newNameInput.value.trim())) {
    showToast('Vui lòng nhập tên bộ thẻ mới.', 'error');
    newNameInput?.focus();
    return;
  }

  const defaultBtnHtml = submitBtn ? submitBtn.innerHTML : '';
  if (submitBtn) {
    submitBtn.disabled = true;
    submitBtn.innerHTML = '<span>Đang lưu...</span>';
  }

  try {
    const decks = await apiClient.getDecks();
    const backText = reading ? `${reading} • ${meaning}` : meaning;
    const newCard = {
      id: 'card_' + Date.now(),
      char: word,
      front: word,
      meaning: backText,
      back: backText,
      reading: reading || '',
      level: level || 'N5',
      createdAt: new Date().toISOString()
    };

    if (selectedValue === '__NEW__' || selectedValue === '__DEFAULT_VOCAB__') {
      const title = selectedValue === '__NEW__' ? newNameInput.value.trim() : 'Từ Vựng Sổ Tay';
      const created = await apiClient.createDeck({
        id: 'deck_vocab_' + Date.now(),
        title,
        description: 'Bộ thẻ từ vựng lưu từ chuyên mục Tra Cứu Từ Vựng',
        color: 'emerald',
        cards: [newCard]
      });
      lastSelectedVocabDeckId = created.id;
      try { localStorage.setItem('kizuna_last_selected_deck_id', String(created.id)); } catch (e) {}
      showToast(`Đã lưu "${word}" vào bộ thẻ mới "${created.title}"!`, 'success');
    } else {
      const targetDeck = decks.find(d => String(d.id) === String(selectedValue));
      if (!targetDeck) {
        showToast('Không tìm thấy bộ thẻ đã chọn.', 'error');
        return;
      }

      const cards = Array.isArray(targetDeck.cards) ? [...targetDeck.cards] : [];
      const exists = cards.some(c => (c.char || c.front || c.word) === word);
      if (exists) {
        showToast(`Từ "${word}" đã có sẵn trong bộ thẻ "${targetDeck.title}".`, 'info');
        closeVocabDeckModal();
        return;
      }

      cards.push(newCard);
      await apiClient.updateDeck(targetDeck.id, {
        title: targetDeck.title,
        description: targetDeck.description || '',
        color: targetDeck.color || 'blue',
        cards
      });
      lastSelectedVocabDeckId = targetDeck.id;
      try { localStorage.setItem('kizuna_last_selected_deck_id', String(targetDeck.id)); } catch (e) {}
      showToast(`Đã lưu "${word}" vào bộ thẻ "${targetDeck.title}" thành công!`, 'success');
    }

    closeVocabDeckModal();
  } catch (err) {
    console.error('Lỗi lưu từ vựng vào bộ thẻ:', err);
    showToast('Không thể lưu từ vựng vào bộ thẻ lúc này.', 'error');
  } finally {
    if (submitBtn) {
      submitBtn.disabled = false;
      submitBtn.innerHTML = defaultBtnHtml;
    }
  }
}

let latestVocabSearchSeq = 0;

async function filterVocab(kw) {
  const query = (kw || '').trim();
  const lowerQuery = query.toLowerCase();
  currentPage = 0;
  const searchSeq = ++latestVocabSearchSeq;

  const badge = document.getElementById('activeTopicBadge');
  if (!lowerQuery) {
    const matched = currentTopics.find(t => String(t.code || t.id) === activeTopic);
    if (badge && matched) badge.textContent = matched.titleVn;
    currentFilteredList = [...vocabList];
    renderVocabPage();
    return;
  }

  isStandbyMode = false;
  if (badge) badge.textContent = 'Tìm kiếm toàn kho';

  const grid = document.getElementById('vocabGrid');
  renderVocabSkeleton(grid);

  let results = null;
  try {
    const res = await fetch(`/api/learner/vocabularies/search?topic=ALL&search=${encodeURIComponent(query)}&limit=300`, {
      headers: getAuthHeaders()
    });
    if (searchSeq !== latestVocabSearchSeq) return;
    if (res.ok) {
      const data = await res.json();
      results = Array.isArray(data) ? data : (data.content || data.items || []);
    }
  } catch (e) {
    if (searchSeq !== latestVocabSearchSeq) return;
  }

  if (results === null) {
    results = vocabList.filter(v => {
      return (v.word && v.word.toLowerCase().includes(lowerQuery)) ||
             (v.kanji && v.kanji.toLowerCase().includes(lowerQuery)) ||
             (v.furigana && v.furigana.toLowerCase().includes(lowerQuery)) ||
             (v.reading && v.reading.toLowerCase().includes(lowerQuery)) ||
             (v.romaji && v.romaji.toLowerCase().includes(lowerQuery)) ||
             (v.level && v.level.toLowerCase().includes(lowerQuery)) ||
             (v.meaning && v.meaning.toLowerCase().includes(lowerQuery)) ||
             (v.meaningVn && v.meaningVn.toLowerCase().includes(lowerQuery)) ||
             (v.hanViet && v.hanViet.toLowerCase().includes(lowerQuery));
    });
  }

  currentFilteredList = results;
  renderVocabPage();
}

function getSampleVocab(topic) {
  return [
    { word: '勉強', kanji: '勉強', furigana: 'べんきょう', hanViet: 'MIỄN CƯỠNG', level: 'N5', meaning: 'Học tập, học hành', example: '毎日日本語を勉強します。', exampleMeaning: 'Mỗi ngày tôi đều học tiếng Nhật.' },
    { word: '友達', kanji: '友達', furigana: 'ともだち', hanViet: 'HỮU ĐẠT', level: 'N5', meaning: 'Bạn bè, người bạn', example: '友達と遊びに行きます。', exampleMeaning: 'Tôi đi chơi cùng với bạn bè.' },
    { word: '時間', kanji: '時間', furigana: 'じかん', hanViet: 'THỜI GIAN', level: 'N5', meaning: 'Thời gian, giờ giấc', example: '時間がありません。', exampleMeaning: 'Tôi không có thời gian.' },
    { word: '仕事', kanji: '仕事', furigana: 'しごと', hanViet: 'SĨ SỰ', level: 'N5', meaning: 'Công việc, nghề nghiệp', example: '明日は仕事があります。', exampleMeaning: 'Ngày mai tôi có công việc.' },
    { word: '家族', kanji: '家族', furigana: 'かぞく', hanViet: 'GIA TỘC', level: 'N5', meaning: 'Gia đình', example: '私の家族は4人です。', exampleMeaning: 'Gia đình tôi gồm có 4 người.' },
    { word: '約束', kanji: '約束', furigana: 'やくそく', hanViet: 'ƯỚC THÚC', level: 'N4', meaning: 'Lời hứa, cuộc hẹn', example: '友達と約束があります。', exampleMeaning: 'Tôi có cuộc hẹn với bạn bè.' }
  ];
}
