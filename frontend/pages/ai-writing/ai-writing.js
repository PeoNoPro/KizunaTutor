/**
 * KizunaTutor - Trợ Lý Luyện Viết & Chữa Câu AI (AI Sakubun & Sentence Doctor)
 * Tích hợp liên thông trực tiếp với Cẩm Nang Ngữ Pháp OpenJLPT (/grammar)
 * Tuân thủ nghiêm ngặt FRONTEND_RULES.md và AGENTS.md
 */

import { showToast } from '/js/main.js';
import { apiClient } from '/js/apiClient.js';
import { KizunaDialog } from '/js/common/dialog.js';
import { AgentMemoryService } from '/js/api/agentMemory.js';
import { initLearnerShell } from '/components/learner-layout/learner-layout.js';
import { syncAiQuotaUi } from '/js/ai-quota-banner.js';

// =========================================================================
// 1. TRẠNG THÁI TOÀN CỤC CỦA TRANG
// =========================================================================
let currentMode = 'free'; // 'free' hoặc 'grammar'
let currentJlpt = 'N5';
let currentFormality = 'POLITE';
let activeGrammarRule = null;
let currentPrompts = [];
let activePromptIndex = 0;
let lastCheckResult = null;
let historyFilter = 'all'; // 'all' hoặc 'current'

const HISTORY_STORAGE_KEY = 'kizuna_ai_writing_history';
const FLASHCARD_STORAGE_KEY = 'kizuna_flashcard_decks';
const GRAMMAR_TRANSFER_KEY = 'kizuna_selected_grammar_for_writing';

// =========================================================================
// 2. KHỞI TẠO GIAO DIỆN & NẠP DỮ LIỆU TỪ /grammar
// =========================================================================
document.addEventListener('DOMContentLoaded', () => {
  if (!document.getElementById('btnSubmitCheck')) return;

  initLearnerShell({
    activeMenu: 'ai-writing',
    pageTitle: 'Luyện viết & Chữa câu AI',
    badge: 'Luyện tập'
  });

  initEventListeners();
  checkForTransferredGrammar();
  renderHistory();
  refreshWritingQuotaBanner();
});

function refreshWritingQuotaBanner() {
  return syncAiQuotaUi({
    bannerEl: document.getElementById('aiQuotaBanner'),
    bubbleEl: document.getElementById('aiQuotaBubble'),
    stickerEl: document.getElementById('aiQuotaSticker'),
    textEl: document.getElementById('aiQuotaText'),
    submitBtn: document.getElementById('btnSubmitCheck'),
  });
}

// =========================================================================
// 3. KIỂM TRA THÔNG TIN NGỮ PHÁP ĐƯỢC CHUYỂN TỪ /grammar SANG
// =========================================================================
function checkForTransferredGrammar() {
  const urlParams = new URLSearchParams(window.location.search);
  const patternFromUrl = urlParams.get('pattern');
  const levelFromUrl = urlParams.get('level');

  if (patternFromUrl) {
    let transferred = null;
    try {
      const raw = sessionStorage.getItem(GRAMMAR_TRANSFER_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && parsed.pattern === patternFromUrl) {
          transferred = parsed;
        }
      }
    } catch (e) {
      console.debug('SessionStorage parse error:', e);
    }

    if (transferred) {
      applySelectedGrammar(transferred);
    } else {
      applySelectedGrammar({
        pattern: patternFromUrl,
        level: levelFromUrl || 'N5',
        romaji: '',
        meaning: `Mẫu ngữ pháp ${patternFromUrl}`,
        formation: `Áp dụng công thức của mẫu ${patternFromUrl}`,
        notes: 'Thực hành đặt câu tiếng Nhật của riêng bạn với mẫu ngữ pháp này.',
        examples: []
      });
    }
  } else {
    // Vào trực tiếp http://localhost:3000/ai-writing mà không qua grammar -> Chế độ Đặt câu tự do
    try {
      sessionStorage.removeItem(GRAMMAR_TRANSFER_KEY);
    } catch (e) {}
    activeGrammarRule = null;
    switchMode('free');
  }
}

function sanitizeGrammarPattern(str) {
  if (!str) return str;
  return str
    .replace(/[（(]frequency[）)]/gi, '（tần suất）')
    .replace(/[（(]time[）)]/gi, '（thời gian）')
    .replace(/[（(]destination[）)]/gi, '（điểm đến）')
    .replace(/[（(]place of existence[）)]/gi, '（vị trí tồn tại）')
    .replace(/[（(]subject[）)]/gi, '（chủ ngữ）')
    .replace(/[（(]means\/method[）)]/gi, '（phương tiện / cách thức）')
    .replace(/[（(]location of action[）)]/gi, '（nơi diễn ra hành động）');
}

function applySelectedGrammar(rule) {
  if (rule) {
    if (rule.pattern) rule.pattern = sanitizeGrammarPattern(rule.pattern);
    if (rule.romaji) rule.romaji = sanitizeGrammarPattern(rule.romaji);
  }
  activeGrammarRule = rule;
  currentMode = 'grammar';
  currentJlpt = rule.level ? rule.level.toUpperCase() : 'N5';

  switchMode('grammar');

  // Hiển thị Banner Cẩm Nang Ngữ Pháp Đồng Hành (Vừa học vừa nhìn ngữ pháp)
  const banner = document.getElementById('activeGrammarCompanionBanner');
  if (banner) {
    banner.classList.remove('hidden');

    document.getElementById('companionLevelBadge').textContent = `JLPT ${currentJlpt}`;
    document.getElementById('companionPatternTitle').textContent = rule.pattern;
    document.getElementById('companionRomajiText').textContent = rule.romaji ? `(${rule.romaji})` : '';
    document.getElementById('companionMeaningText').textContent = rule.meaning || 'Đang cập nhật ý nghĩa';
    document.getElementById('companionFormationText').textContent = rule.formation || 'Đang cập nhật công thức';
    document.getElementById('companionNotesText').textContent = rule.notes || 'Thực hành đặt câu đúng ngữ cảnh và chia thể chính xác.';

    // Render danh sách câu ví dụ mẫu để người học nhìn tham khảo
    const examplesGrid = document.getElementById('companionExamplesGrid');
    if (examplesGrid) {
      if (rule.examples && rule.examples.length > 0) {
        examplesGrid.innerHTML = rule.examples.map(ex => `
          <div class="p-2.5 bg-white border border-[#BAE6FD] rounded-lg space-y-1">
            <div class="text-xs font-bold text-[#0F172A] font-japanese">${escapeHtml(ex.ja)}</div>
            ${ex.reading ? `<div class="text-[10px] text-[#64748B] font-mono">${escapeHtml(ex.reading)}</div>` : ''}
            <div class="text-[11px] text-[#059669] font-medium">${escapeHtml(ex.vi)}</div>
          </div>
        `).join('');
      } else {
        examplesGrid.innerHTML = `
          <div class="col-span-full p-2.5 bg-white/70 border border-dashed border-[#BAE6FD] rounded-lg text-xs text-[#64748B] italic">
            Chưa có câu ví dụ đàm thoại sẵn. Hãy tự đặt câu đầu tiên của bạn ở khung bên dưới!
          </div>
        `;
      }
    }
  }

  // Tùy biến nhãn và gợi ý của ô nhập câu
  const labelEl = document.getElementById('writingInputLabel');
  if (labelEl) {
    labelEl.innerHTML = `Viết câu của bạn sử dụng mẫu <span class="text-[#831843] font-bold">"${escapeHtml(rule.pattern)}"</span>`;
  }

  const inputEl = document.getElementById('writingInput');
  if (inputEl) {
    inputEl.placeholder = `Hãy viết một câu tiếng Nhật của bạn có sử dụng mẫu ${rule.pattern}... Nhấn "Chấm & Sửa Câu Bằng AI" để Sensei kiểm tra nhé!`;
  }

  showToast(`Đã nạp mẫu ngữ pháp "${rule.pattern}". Hãy thử đặt một câu của bạn!`, 'info');
}

// =========================================================================
// 4. ĐĂNG KÝ EVENT LISTENERS
// =========================================================================
function initEventListeners() {
  // Mở / đóng Modal hướng dẫn luyện viết
  const guideModal = document.getElementById('writingGuideModal');
  const openWritingGuide = () => {
    if (guideModal) guideModal.classList.remove('hidden');
  };
  const closeWritingGuide = () => {
    if (guideModal) guideModal.classList.add('hidden');
  };

  document.getElementById('btnToggleWritingGuide')?.addEventListener('click', openWritingGuide);
  document.getElementById('btnCloseWritingGuide')?.addEventListener('click', closeWritingGuide);
  document.getElementById('btnAckWritingGuide')?.addEventListener('click', closeWritingGuide);
  guideModal?.addEventListener('click', (e) => {
    if (e.target === guideModal) closeWritingGuide();
  });

  if (!window.__writingGuideEscBound) {
    window.__writingGuideEscBound = true;
    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') {
        const modal = document.getElementById('writingGuideModal');
        if (modal && !modal.classList.contains('hidden')) {
          modal.classList.add('hidden');
        }
      }
    });
  }

  // Nút xem chi tiết / thu gọn cẩm nang ngữ pháp đồng hành
  document.getElementById('btnToggleGrammarDetails')?.addEventListener('click', toggleCompanionGrammarDetails);

  // Bộ đếm ký tự
  const inputEl = document.getElementById('writingInput');
  const counterEl = document.getElementById('charCounter');
  if (inputEl && counterEl) {
    inputEl.addEventListener('input', () => {
      counterEl.textContent = `${inputEl.value.length} / 2000 ký tự`;
    });
  }

  // Xóa trắng
  document.getElementById('btnClearWriting')?.addEventListener('click', () => {
    if (inputEl) {
      inputEl.value = '';
      if (counterEl) counterEl.textContent = '0 / 2000 ký tự';
      inputEl.focus();
    }
  });

  // Thẩm định câu
  document.getElementById('btnSubmitCheck')?.addEventListener('click', handleCheckWriting);

  // Sao chép câu sửa
  document.getElementById('btnCopyCorrected')?.addEventListener('click', () => {
    const text = document.getElementById('aiCorrectedText')?.textContent?.trim();
    if (text) {
      navigator.clipboard.writeText(text);
      showToast('Đã sao chép câu văn sửa chuẩn vào bộ nhớ đệm.', 'success');
    }
  });

  // Lưu vào lịch sử bài viết
  document.getElementById('btnSaveToHistory')?.addEventListener('click', saveCurrentToHistory);

  // Bộ lọc lịch sử (Tất cả vs Theo mẫu này)
  document.getElementById('btnFilterHistoryAll')?.addEventListener('click', () => {
    historyFilter = 'all';
    updateHistoryFilterButtons();
    renderHistory();
  });

  document.getElementById('btnFilterHistoryCurrent')?.addEventListener('click', () => {
    historyFilter = 'current';
    updateHistoryFilterButtons();
    renderHistory();
  });

  // Xóa lịch sử
  document.getElementById('btnClearHistory')?.addEventListener('click', clearHistory);
}

// =========================================================================
// 5. XỬ LÝ CHẾ ĐỘ & BẬT TẮT CHI TIẾT
// =========================================================================
function switchMode(mode) {
  currentMode = mode;
  const banner = document.getElementById('activeGrammarCompanionBanner');
  const labelEl = document.getElementById('writingInputLabel');
  const inputEl = document.getElementById('writingInput');

  if (mode === 'free') {
    banner?.classList.add('hidden');

    if (labelEl) labelEl.textContent = 'Viết câu tiếng Nhật của bạn để nhờ AI đánh giá';
    if (inputEl && !inputEl.value) {
      inputEl.placeholder = 'Nhập câu tiếng Nhật của bạn vào đây để nhờ AI Sensei thẩm định...\nBấm "Chấm & Sửa Câu Bằng AI" để nhận phân tích ngữ pháp, trợ từ và câu chuẩn người bản xứ.';
    }
  } else {
    if (activeGrammarRule) {
      banner?.classList.remove('hidden');

      if (labelEl) {
        labelEl.innerHTML = `Viết câu của bạn sử dụng mẫu <span class="text-[#831843] font-bold">"${escapeHtml(activeGrammarRule.pattern)}"</span>`;
      }
      if (inputEl && !inputEl.value) {
        inputEl.placeholder = `Hãy viết một câu tiếng Nhật của bạn có sử dụng mẫu ${activeGrammarRule.pattern}... Nhấn "AI Thẩm định & Chữa câu" để Sensei kiểm tra nhé!`;
      }
    } else {
      KizunaDialog.confirm({
        title: 'Chưa chọn mẫu ngữ pháp',
        message: 'Bạn hiện chưa chọn mẫu ngữ pháp nào để luyện tập. Bạn có muốn chuyển sang "Cẩm nang ngữ pháp" để chọn mẫu câu không?',
        confirmText: 'Đến Cẩm nang ngữ pháp',
        cancelText: 'Tiếp tục đặt câu tự do',
        onConfirm: () => {
          window.location.href = '/grammar';
        },
        onCancel: () => {
          switchMode('free');
        }
      });
    }
  }
}

function toggleCompanionGrammarDetails() {
  const expanded = document.getElementById('companionExpandedSection');
  const icon = document.getElementById('toggleGrammarIcon');
  const text = document.getElementById('toggleGrammarText');

  if (expanded) {
    const isHidden = expanded.classList.contains('hidden');
    if (isHidden) {
      expanded.classList.remove('hidden');
      if (icon) icon.textContent = 'unfold_less';
      if (text) text.textContent = 'Thu gọn';
    } else {
      expanded.classList.add('hidden');
      if (icon) icon.textContent = 'unfold_more';
      if (text) text.textContent = 'Xem chi tiết';
    }
  }
}

// =========================================================================
// 6. GỬI BÀI VIẾT ĐẾN AI SERVICE ĐỂ THẨM ĐỊNH & SỬA LỖI
// =========================================================================
async function handleCheckWriting() {
  const submitBtn = document.getElementById('btnSubmitCheck');
  if (submitBtn?.dataset.quotaBlocked === 'true' || submitBtn?.disabled) {
    return;
  }

  const inputEl = document.getElementById('writingInput');
  const text = inputEl ? inputEl.value.trim() : '';

  if (!text) {
    showToast('Vui lòng nhập câu tiếng Nhật của bạn trước khi nhờ AI thẩm định.', 'error');
    inputEl?.focus();
    return;
  }

  if (submitBtn) {
    submitBtn.disabled = true;
    submitBtn.classList.add('opacity-60', 'cursor-not-allowed');
  }

  const emptyState = document.getElementById('aiEmptyState');
  const loadingState = document.getElementById('aiLoadingState');
  const resultCard = document.getElementById('aiResultCard');

  emptyState?.classList.add('hidden');
  resultCard?.classList.add('hidden');
  loadingState?.classList.remove('hidden');

  const targetGrammar = activeGrammarRule ? activeGrammarRule.pattern : null;
  const targetLevel = activeGrammarRule?.level ? activeGrammarRule.level.toUpperCase() : 'N5';

  const fetchHeaders = {
    'Content-Type': 'application/json'
  };
  try {
    const token = localStorage.getItem('kizuna_token') || localStorage.getItem('access_token') || localStorage.getItem('token');
    if (token) fetchHeaders['Authorization'] = `Bearer ${token}`;
  } catch (e) {}

  let data = null;
  try {
    const res = await fetch('/api/learner/ai-writing/check', {
      method: 'POST',
      headers: fetchHeaders,
      body: JSON.stringify({
        text: text,
        jlptLevel: targetLevel,
        formality: 'POLITE',
        grammarPattern: targetGrammar
      })
    });

    if (!res.ok) {
      const errBody = await res.json().catch(() => ({}));
      const err = new Error(errBody.message || `Mã lỗi máy chủ: ${res.status}`);
      err.isServerMessage = Boolean(errBody.message);
      throw err;
    }

    data = await res.json();
  } catch (err) {
    console.error('[AI Writing] Lỗi thẩm định câu:', err);
    showToast(
      err.isServerMessage ? err.message : 'Không thể kết nối tới dịch vụ AI để chữa câu. Vui lòng thử lại sau.',
      err.isServerMessage ? 'warning' : 'error'
    );
    emptyState?.classList.remove('hidden');
    loadingState?.classList.add('hidden');
    const quotaState = await refreshWritingQuotaBanner();
    if (submitBtn && !quotaState) {
      const keepBlocked = submitBtn.dataset.quotaBlocked === 'true';
      submitBtn.disabled = keepBlocked;
      submitBtn.classList.toggle('opacity-60', keepBlocked);
      submitBtn.classList.toggle('cursor-not-allowed', keepBlocked);
    }
    return;
  }

  if (data) {
    lastCheckResult = data;
    renderEvaluationResult(data);

    // Ghi nhận ngữ cảnh học tập vào Agent Memory (/memory/append -> Supabase)
    AgentMemoryService.recordLearningProgress({
      feature: 'ai-writing',
      score: data.score || 80,
      feedback: data.overallComment || '',
      mistakes: (data.errors || []).map(e => `${e.errorType || 'Lỗi'}: ${e.originalFragment || ''} -> ${e.correctedFragment || ''}`),
      context: {
        originalText: text,
        correctedText: data.correctedText,
        jlptLevel: targetLevel,
        formality: 'POLITE',
        grammarPattern: targetGrammar
      }
    });
    showToast('AI Sensei đã thẩm định xong câu văn của bạn.', 'success');
  } else {
    showToast('Không thể thẩm định câu văn. Vui lòng thử lại.', 'error');
    emptyState?.classList.remove('hidden');
  }
  loadingState?.classList.add('hidden');
  const quotaState = await refreshWritingQuotaBanner();
  if (submitBtn && !quotaState) {
    const keepBlocked = submitBtn.dataset.quotaBlocked === 'true';
    submitBtn.disabled = keepBlocked;
    submitBtn.classList.toggle('opacity-60', keepBlocked);
    submitBtn.classList.toggle('cursor-not-allowed', keepBlocked);
  }
}

// =========================================================================
// 7. HIỂN THỊ KẾT QUẢ THẨM ĐỊNH TỪ SENSEI AI
// =========================================================================
function renderEvaluationResult(data) {
  const resultCard = document.getElementById('aiResultCard');
  if (!resultCard) return;

  const correctedCard = document.getElementById('aiCorrectedCard');
  const errorsCard = document.getElementById('aiErrorsCard');
  const btnSave = document.getElementById('btnSaveToHistory');

  const correctedText = (data.correctedText || '').trim();
  const isInvalid = 
    !correctedText ||
    correctedText.includes('意味が分かりません') ||
    (data.score || 0) <= 20 ||
    (data.ratingBadge && (
      data.ratingBadge.toLowerCase().includes('vô nghĩa') ||
      data.ratingBadge.toLowerCase().includes('chưa đúng ngôn ngữ') ||
      data.ratingBadge.toLowerCase().includes('không phải tiếng nhật')
    ));

  // 1. Điểm số & Huy hiệu
  const scoreNum = document.getElementById('aiScoreNumber');
  const scoreBadge = document.getElementById('aiScoreBadge');
  const overallComment = document.getElementById('aiOverallComment');

  if (scoreNum) scoreNum.textContent = data.score ?? 85;
  if (scoreBadge) {
    scoreBadge.textContent = data.ratingBadge || 'Tự nhiên xuất sắc';
    if ((data.score || 0) >= 85) {
      scoreBadge.className = 'inline-block text-xs font-bold px-2.5 py-0.5 rounded-full bg-emerald-50 text-emerald-700 border border-emerald-200';
    } else if ((data.score || 0) >= 70) {
      scoreBadge.className = 'inline-block text-xs font-bold px-2.5 py-0.5 rounded-full bg-amber-50 text-amber-700 border border-amber-200';
    } else {
      scoreBadge.className = 'inline-block text-xs font-bold px-2.5 py-0.5 rounded-full bg-rose-50 text-rose-700 border border-rose-200';
    }
  }
  if (overallComment) {
    overallComment.textContent = data.overallComment || 'Câu viết tốt, hãy tiếp tục phát huy!';
  }

  // Ẩn/Hiện nút Lưu lại vào sổ tay (nếu nhập vô nghĩa thì không hiển thị)
  if (btnSave) {
    if (isInvalid) {
      btnSave.classList.add('hidden');
    } else {
      btnSave.classList.remove('hidden');
    }
  }

  // 2. Câu sửa hoàn chỉnh (Card 2) - Ẩn hoàn toàn nếu nhập linh tinh hoặc không có thông tin đề đối chiếu
  const correctedEl = document.getElementById('aiCorrectedText');
  if (correctedCard) {
    if (isInvalid) {
      correctedCard.classList.add('hidden');
    } else {
      correctedCard.classList.remove('hidden');
      if (correctedEl) {
        correctedEl.textContent = correctedText || data.originalText;
      }
    }
  }

  // 3. Bóc tách danh sách lỗi chi tiết (Card 3) - Ẩn nếu nhập linh tinh để chỉ giữ duy nhất 1 nhận xét sư phạm ở Card 1
  const errorContainer = document.getElementById('errorListContainer');
  const errorCountBadge = document.getElementById('errorCountBadge');
  const errors = data.errors || [];

  if (errorsCard) {
    if (isInvalid) {
      errorsCard.classList.add('hidden');
    } else {
      errorsCard.classList.remove('hidden');
      if (errorCountBadge) {
        errorCountBadge.textContent = errors.length > 0 
          ? `${errors.length} điểm cần lưu ý`
          : 'Hoàn hảo - Không có lỗi';
        errorCountBadge.className = errors.length > 0
          ? 'text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-rose-50 text-rose-700 border border-rose-200'
          : 'text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-emerald-50 text-emerald-700 border border-emerald-200';
      }

      if (errorContainer) {
        if (errors.length === 0) {
          errorContainer.innerHTML = `
            <div class="p-3 bg-emerald-50/70 border border-emerald-200 rounded-xl text-xs text-emerald-800 flex items-center gap-2 font-medium">
              <span class="material-symbols-outlined text-[18px]">verified</span>
              <span>Tuyệt vời! Không phát hiện lỗi sai ngữ pháp nào. Diễn đạt của bạn rất tự nhiên và chính xác.</span>
            </div>
          `;
        } else {
          errorContainer.innerHTML = errors.map(err => `
            <div class="p-3 bg-rose-50/50 border border-rose-200 rounded-xl space-y-1.5">
              <div class="flex items-center justify-between">
                <span class="text-xs font-bold text-rose-700 uppercase tracking-wider flex items-center gap-1">
                  <span class="material-symbols-outlined text-[14px]">warning</span>
                  ${escapeHtml(err.errorType || 'Lỗi ngữ pháp')}
                </span>
              </div>
              <div class="flex items-center gap-2 text-xs font-japanese">
                <span class="line-through text-[#94A3B8] bg-white px-1.5 py-0.5 rounded border border-[#E2E8F0]">${escapeHtml(err.originalFragment || '')}</span>
                <span class="material-symbols-outlined text-[14px] text-[#64748B]">arrow_forward</span>
                <span class="font-bold text-[#16A34A] bg-[#DCFCE7] px-1.5 py-0.5 rounded border border-[#BBF7D0]">${escapeHtml(err.correctedFragment || '')}</span>
              </div>
              <p class="text-xs text-[#334155] leading-relaxed pt-1 border-t border-[#FEE2E2]">
                ${escapeHtml(err.explanation || '')}
              </p>
            </div>
          `).join('');
        }
      }
    }
  }

  resultCard.classList.remove('hidden');
  resultCard.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

// =========================================================================
// 8. LƯU TỪ VỰNG VÀO BỘ THẺ FLASHCARD SRS
// =========================================================================
async function addWordToFlashcard(word, reading, meaning) {
  try {
    let decks = await apiClient.getDecks().catch(() => null);
    if (!Array.isArray(decks)) {
      decks = JSON.parse(localStorage.getItem(FLASHCARD_STORAGE_KEY) || '[]');
    }
    let targetDeck = decks.find(d => d.title === 'Từ vựng từ Luyện viết AI' || d.title === 'Mặc định');

    const newCard = {
      id: 'card_' + Date.now(),
      char: word,
      front: word,
      reading: reading || '',
      meaning: meaning || '',
      back: `${reading}\n${meaning}`,
      hint: 'Học từ bài tập chữa câu AI',
      jlpt: currentJlpt,
      level: currentJlpt,
      createdAt: new Date().toISOString()
    };

    if (!targetDeck) {
      targetDeck = await apiClient.createDeck({
        title: 'Từ vựng từ Luyện viết AI',
        description: 'Tập hợp từ vựng và collocations hay được AI Sensei gợi ý khi sửa bài viết',
        color: 'blue',
        cards: [newCard]
      });
      showToast(`Đã lưu "${word}" vào bộ Flashcards thành công!`, 'success');
      return;
    }

    if (!Array.isArray(targetDeck.cards)) {
      targetDeck.cards = [];
    }

    const exists = targetDeck.cards.some(c => (c.front || c.char) === word);
    if (exists) {
      showToast(`Từ "${word}" đã có trong bộ Flashcards của bạn.`, 'info');
      return;
    }

    await apiClient.addCards(targetDeck.id, [newCard]);
    showToast(`Đã lưu "${word}" vào bộ Flashcards thành công!`, 'success');

  } catch (err) {
    console.error('Lỗi lưu Flashcard:', err);
    showToast('Không thể lưu thẻ flashcard. Vui lòng thử lại.', 'error');
  }
}

// =========================================================================
// 9. LƯU & XEM LỊCH SỬ CÁC CÂU TRƯỚC ĐÓ CỦA HỌC VIÊN
// =========================================================================
function saveCurrentToHistory() {
  if (!lastCheckResult) {
    showToast('Chưa có câu văn nào được thẩm định để lưu.', 'error');
    return;
  }

  try {
    let history = JSON.parse(localStorage.getItem(HISTORY_STORAGE_KEY) || '[]');
    const grammarPatternName = activeGrammarRule ? activeGrammarRule.pattern : 'Tự do';

    const newItem = {
      id: 'history_' + Date.now(),
      timestamp: new Date().toLocaleString('vi-VN'),
      originalText: lastCheckResult.originalText,
      correctedText: lastCheckResult.correctedText,
      score: lastCheckResult.score,
      ratingBadge: lastCheckResult.ratingBadge,
      jlptLevel: currentJlpt,
      grammarPattern: grammarPatternName,
      errorsCount: (lastCheckResult.errors || []).length
    };

    history.unshift(newItem);
    if (history.length > 50) {
      history = history.slice(0, 50); // Giữ tối đa 50 câu gần nhất
    }

    localStorage.setItem(HISTORY_STORAGE_KEY, JSON.stringify(history));
    renderHistory();
    showToast('Đã lưu bài viết vào Lịch sử học tập thành công.', 'success');

  } catch (err) {
    console.error('Lỗi lưu lịch sử:', err);
    showToast('Không thể lưu lịch sử bài viết.', 'error');
  }
}

function updateHistoryFilterButtons() {
  const btnAll = document.getElementById('btnFilterHistoryAll');
  const btnCurrent = document.getElementById('btnFilterHistoryCurrent');

  if (historyFilter === 'all') {
    btnAll.className = 'px-2.5 py-1 rounded-md bg-[#FFE5EC] text-[#831843] border border-[#FBCFE8] font-semibold transition';
    btnCurrent.className = 'px-2.5 py-1 rounded-md text-slate-500 hover:text-[#0F172A] font-semibold transition';
  } else {
    btnCurrent.className = 'px-2.5 py-1 rounded-md bg-[#FFE5EC] text-[#831843] border border-[#FBCFE8] font-semibold transition';
    btnAll.className = 'px-2.5 py-1 rounded-md text-slate-500 hover:text-[#0F172A] font-semibold transition';
  }
}

function renderHistory() {
  const container = document.getElementById('savedHistoryContainer');
  if (!container) return;

  const history = JSON.parse(localStorage.getItem(HISTORY_STORAGE_KEY) || '[]');
  const currentPattern = activeGrammarRule ? activeGrammarRule.pattern : null;

  // Cập nhật số lượng đếm trên 2 nút lọc
  const countAllEl = document.getElementById('historyCountAll');
  const countCurrentEl = document.getElementById('historyCountCurrent');

  if (countAllEl) countAllEl.textContent = history.length;
  if (countCurrentEl) {
    const currentCount = currentPattern 
      ? history.filter(item => item.grammarPattern === currentPattern).length
      : 0;
    countCurrentEl.textContent = currentCount;
  }

  // Lọc danh sách theo chế độ đã chọn
  let displayList = history;
  if (historyFilter === 'current' && currentPattern) {
    displayList = history.filter(item => item.grammarPattern === currentPattern);
  }

  if (displayList.length === 0) {
    container.innerHTML = `
      <div class="text-center py-6 text-xs text-[#64748B] italic">
        ${historyFilter === 'current' 
          ? `Bạn chưa có câu nào được lưu với mẫu "${currentPattern}". Hãy viết một câu và bấm "Lưu bài viết" nhé!`
          : 'Chưa có câu nào được lưu. Hãy thử thẩm định một câu văn và bấm "Lưu bài viết" nhé!'}
      </div>
    `;
    return;
  }

  container.innerHTML = displayList.map(item => `
    <div class="p-3.5 bg-[#FAF8F2]/70 border border-[#E2E8F0] rounded-xl flex flex-col md:flex-row md:items-center justify-between gap-3">
      <div class="space-y-1.5 min-w-0">
        <div class="flex items-center gap-2 flex-wrap">
          <span class="text-[10px] font-bold px-2 py-0.5 rounded-full bg-[#FFE5EC] text-[#831843] border border-[#FBCFE8]">${item.jlptLevel || 'N5'}</span>
          ${item.grammarPattern && item.grammarPattern !== 'Tự do' ? `
            <span class="text-[10px] font-bold px-2 py-0.5 rounded-full bg-[#EFF6FF] text-[#1E40AF] border border-[#BFDBFE]">
              Mẫu: ${escapeHtml(item.grammarPattern)}
            </span>
          ` : ''}
          <span class="text-[11px] font-bold text-emerald-700">${item.score}/100 điểm • ${escapeHtml(item.ratingBadge || '')}</span>
          <span class="text-[11px] text-slate-500">• ${item.timestamp}</span>
        </div>

        <div class="text-xs text-slate-500 line-through font-japanese">
          ${escapeHtml(item.originalText)}
        </div>
        <div class="text-xs font-bold text-[#0F172A] font-japanese">
          ${escapeHtml(item.correctedText)}
        </div>
      </div>

      <div class="flex items-center gap-2 shrink-0 self-end md:self-auto">
        <button type="button" class="btn-reuse-history px-3 py-1.5 bg-white hover:bg-slate-50 border border-[#CBD5E1] rounded-lg text-[11px] font-semibold text-[#1E293B] flex items-center gap-1 cursor-pointer transition"
                data-text="${escapeHtml(item.originalText)}">
          <span class="material-symbols-outlined text-[13px]">replay</span>
          <span>Viết lại câu này</span>
        </button>
        <button type="button" class="btn-copy-history px-3 py-1.5 bg-white hover:bg-slate-50 border border-[#CBD5E1] rounded-lg text-[11px] font-semibold text-[#1E293B] flex items-center gap-1 cursor-pointer transition"
                data-text="${escapeHtml(item.correctedText)}">
          <span class="material-symbols-outlined text-[13px]">content_copy</span>
          <span>Sao chép</span>
        </button>
      </div>
    </div>
  `).join('');

  container.querySelectorAll('.btn-copy-history').forEach(btn => {
    btn.addEventListener('click', (e) => {
      const text = e.currentTarget.dataset.text;
      if (text) {
        navigator.clipboard.writeText(text);
        showToast('Đã sao chép câu văn vào bộ nhớ đệm.', 'success');
      }
    });
  });

  container.querySelectorAll('.btn-reuse-history').forEach(btn => {
    btn.addEventListener('click', (e) => {
      const text = e.currentTarget.dataset.text;
      const inputEl = document.getElementById('writingInput');
      const counterEl = document.getElementById('charCounter');
      if (inputEl && text) {
        inputEl.value = text;
        if (counterEl) counterEl.textContent = `${text.length} / 2000 ký tự`;
        inputEl.focus();
        inputEl.scrollIntoView({ behavior: 'smooth', block: 'center' });
        showToast('Đã nạp lại câu văn vào ô soạn thảo để bạn chỉnh sửa.', 'info');
      }
    });
  });
}

function clearHistory() {
  if (confirm('Bạn có chắc chắn muốn xóa toàn bộ lịch sử các câu đã lưu không?')) {
    localStorage.removeItem(HISTORY_STORAGE_KEY);
    renderHistory();
    showToast('Đã xóa sạch lịch sử bài viết.', 'info');
  }
}

// =========================================================================
// 10. TIỆN ÍCH HELPER
// =========================================================================
function escapeHtml(str) {
  if (!str) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;');
}
