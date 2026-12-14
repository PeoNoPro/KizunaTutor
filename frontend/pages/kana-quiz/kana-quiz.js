/**
 * KizunaTutor - Đấu trường gõ chữ Kana (Hiragana & Katakana)
 * Module Feature-Based đồng bộ giao diện và nghiệp vụ với KizunaTutor gốc.
 */

import { initLearnerShell } from '/components/learner-layout/learner-layout.js';

// Khởi tạo khung giao diện học viên dùng chung
initLearnerShell({
  activeMenu: 'kana',
  pageTitle: 'Đấu trường gõ Kana',
  badge: 'Căn bản Hiragana/Katakana'
});

// =========================================================================
// 1. BẢNG MÃ DỮ LIỆU KANA TOÀN DIỆN (DATA DICTIONARY MAPPING)
// =========================================================================
const KANA_RAW_DEFINITIONS = [
  // --- 1. KANA CHÍNH (MAIN KANA - 46 KÝ TỰ) ---
  { rowKey: 'a', rowLabel: 'Hàng a', cat: 'main', h: 'あ', k: 'ア', r: 'a', aliases: ['a'] },
  { rowKey: 'a', rowLabel: 'Hàng a', cat: 'main', h: 'い', k: 'イ', r: 'i', aliases: ['i'] },
  { rowKey: 'a', rowLabel: 'Hàng a', cat: 'main', h: 'う', k: 'ウ', r: 'u', aliases: ['u'] },
  { rowKey: 'a', rowLabel: 'Hàng a', cat: 'main', h: 'え', k: 'エ', r: 'e', aliases: ['e'] },
  { rowKey: 'a', rowLabel: 'Hàng a', cat: 'main', h: 'お', k: 'オ', r: 'o', aliases: ['o'] },

  { rowKey: 'ka', rowLabel: 'Hàng ka', cat: 'main', h: 'か', k: 'カ', r: 'ka', aliases: ['ka'] },
  { rowKey: 'ka', rowLabel: 'Hàng ka', cat: 'main', h: 'き', k: 'キ', r: 'ki', aliases: ['ki'] },
  { rowKey: 'ka', rowLabel: 'Hàng ka', cat: 'main', h: 'く', k: 'ク', r: 'ku', aliases: ['ku'] },
  { rowKey: 'ka', rowLabel: 'Hàng ka', cat: 'main', h: 'け', k: 'ケ', r: 'ke', aliases: ['ke'] },
  { rowKey: 'ka', rowLabel: 'Hàng ka', cat: 'main', h: 'こ', k: 'コ', r: 'ko', aliases: ['ko'] },

  { rowKey: 'sa', rowLabel: 'Hàng sa', cat: 'main', h: 'さ', k: 'サ', r: 'sa', aliases: ['sa'] },
  { rowKey: 'sa', rowLabel: 'Hàng sa', cat: 'main', h: 'し', k: 'シ', r: 'shi', aliases: ['shi', 'si'] },
  { rowKey: 'sa', rowLabel: 'Hàng sa', cat: 'main', h: 'す', k: 'ス', r: 'su', aliases: ['su'] },
  { rowKey: 'sa', rowLabel: 'Hàng sa', cat: 'main', h: 'せ', k: 'セ', r: 'se', aliases: ['se'] },
  { rowKey: 'sa', rowLabel: 'Hàng sa', cat: 'main', h: 'そ', k: 'ソ', r: 'so', aliases: ['so'] },

  { rowKey: 'ta', rowLabel: 'Hàng ta', cat: 'main', h: 'た', k: 'タ', r: 'ta', aliases: ['ta'] },
  { rowKey: 'ta', rowLabel: 'Hàng ta', cat: 'main', h: 'ち', k: 'チ', r: 'chi', aliases: ['chi', 'ti'] },
  { rowKey: 'ta', rowLabel: 'Hàng ta', cat: 'main', h: 'つ', k: 'ツ', r: 'tsu', aliases: ['tsu', 'tu'] },
  { rowKey: 'ta', rowLabel: 'Hàng ta', cat: 'main', h: 'て', k: 'テ', r: 'te', aliases: ['te'] },
  { rowKey: 'ta', rowLabel: 'Hàng ta', cat: 'main', h: 'と', k: 'ト', r: 'to', aliases: ['to'] },

  { rowKey: 'na', rowLabel: 'Hàng na', cat: 'main', h: 'な', k: 'ナ', r: 'na', aliases: ['na'] },
  { rowKey: 'na', rowLabel: 'Hàng na', cat: 'main', h: 'に', k: 'ニ', r: 'ni', aliases: ['ni'] },
  { rowKey: 'na', rowLabel: 'Hàng na', cat: 'main', h: 'ぬ', k: 'ヌ', r: 'nu', aliases: ['nu'] },
  { rowKey: 'na', rowLabel: 'Hàng na', cat: 'main', h: 'ね', k: 'ネ', r: 'ne', aliases: ['ne'] },
  { rowKey: 'na', rowLabel: 'Hàng na', cat: 'main', h: 'の', k: 'ノ', r: 'no', aliases: ['no'] },

  { rowKey: 'ha', rowLabel: 'Hàng ha', cat: 'main', h: 'は', k: 'ハ', r: 'ha', aliases: ['ha'] },
  { rowKey: 'ha', rowLabel: 'Hàng ha', cat: 'main', h: 'ひ', k: 'ヒ', r: 'hi', aliases: ['hi'] },
  { rowKey: 'ha', rowLabel: 'Hàng ha', cat: 'main', h: 'ふ', k: 'フ', r: 'fu', aliases: ['fu', 'hu'] },
  { rowKey: 'ha', rowLabel: 'Hàng ha', cat: 'main', h: 'へ', k: 'ヘ', r: 'he', aliases: ['he'] },
  { rowKey: 'ha', rowLabel: 'Hàng ha', cat: 'main', h: 'ほ', k: 'ホ', r: 'ho', aliases: ['ho'] },

  { rowKey: 'ma', rowLabel: 'Hàng ma', cat: 'main', h: 'ま', k: 'マ', r: 'ma', aliases: ['ma'] },
  { rowKey: 'ma', rowLabel: 'Hàng ma', cat: 'main', h: 'み', k: 'ミ', r: 'mi', aliases: ['mi'] },
  { rowKey: 'ma', rowLabel: 'Hàng ma', cat: 'main', h: 'む', k: 'ム', r: 'mu', aliases: ['mu'] },
  { rowKey: 'ma', rowLabel: 'Hàng ma', cat: 'main', h: 'め', k: 'メ', r: 'me', aliases: ['me'] },
  { rowKey: 'ma', rowLabel: 'Hàng ma', cat: 'main', h: 'も', k: 'モ', r: 'mo', aliases: ['mo'] },

  { rowKey: 'ya', rowLabel: 'Hàng ya', cat: 'main', h: 'や', k: 'ヤ', r: 'ya', aliases: ['ya'] },
  { rowKey: 'ya', rowLabel: 'Hàng ya', cat: 'main', h: 'ゆ', k: 'ユ', r: 'yu', aliases: ['yu'] },
  { rowKey: 'ya', rowLabel: 'Hàng ya', cat: 'main', h: 'よ', k: 'ヨ', r: 'yo', aliases: ['yo'] },

  { rowKey: 'ra', rowLabel: 'Hàng ra', cat: 'main', h: 'ら', k: 'ラ', r: 'ra', aliases: ['ra'] },
  { rowKey: 'ra', rowLabel: 'Hàng ra', cat: 'main', h: 'り', k: 'リ', r: 'ri', aliases: ['ri'] },
  { rowKey: 'ra', rowLabel: 'Hàng ra', cat: 'main', h: 'る', k: 'ル', r: 'ru', aliases: ['ru'] },
  { rowKey: 'ra', rowLabel: 'Hàng ra', cat: 'main', h: 'れ', k: 'レ', r: 're', aliases: ['re'] },
  { rowKey: 'ra', rowLabel: 'Hàng ra', cat: 'main', h: 'ろ', k: 'ロ', r: 'ro', aliases: ['ro'] },

  { rowKey: 'wa', rowLabel: 'Hàng wa', cat: 'main', h: 'わ', k: 'ワ', r: 'wa', aliases: ['wa'] },
  { rowKey: 'wa', rowLabel: 'Hàng wa', cat: 'main', h: 'を', k: 'ヲ', r: 'wo', aliases: ['wo', 'o'] },
  { rowKey: 'wa', rowLabel: 'Hàng wa', cat: 'main', h: 'ん', k: 'ン', r: 'n', aliases: ['n', 'nn'] },

  // --- 2. BIẾN ÂM DAKUTEN & HANDAKUTEN (25 KÝ TỰ) ---
  { rowKey: 'ga', rowLabel: 'Hàng ga (biến âm)', cat: 'dakuten', h: 'が', k: 'ガ', r: 'ga', aliases: ['ga'] },
  { rowKey: 'ga', rowLabel: 'Hàng ga (biến âm)', cat: 'dakuten', h: 'ぎ', k: 'ギ', r: 'gi', aliases: ['gi'] },
  { rowKey: 'ga', rowLabel: 'Hàng ga (biến âm)', cat: 'dakuten', h: 'ぐ', k: 'グ', r: 'gu', aliases: ['gu'] },
  { rowKey: 'ga', rowLabel: 'Hàng ga (biến âm)', cat: 'dakuten', h: 'げ', k: 'ゲ', r: 'ge', aliases: ['ge'] },
  { rowKey: 'ga', rowLabel: 'Hàng ga (biến âm)', cat: 'dakuten', h: 'ご', k: 'ゴ', r: 'go', aliases: ['go'] },

  { rowKey: 'za', rowLabel: 'Hàng za (biến âm)', cat: 'dakuten', h: 'ざ', k: 'ザ', r: 'za', aliases: ['za'] },
  { rowKey: 'za', rowLabel: 'Hàng za (biến âm)', cat: 'dakuten', h: 'じ', k: 'ジ', r: 'ji', aliases: ['ji', 'zi'] },
  { rowKey: 'za', rowLabel: 'Hàng za (biến âm)', cat: 'dakuten', h: 'ず', k: 'ズ', r: 'zu', aliases: ['zu'] },
  { rowKey: 'za', rowLabel: 'Hàng za (biến âm)', cat: 'dakuten', h: 'ぜ', k: 'ゼ', r: 'ze', aliases: ['ze'] },
  { rowKey: 'za', rowLabel: 'Hàng za (biến âm)', cat: 'dakuten', h: 'ぞ', k: 'ゾ', r: 'zo', aliases: ['zo'] },

  { rowKey: 'da', rowLabel: 'Hàng da (biến âm)', cat: 'dakuten', h: 'だ', k: 'ダ', r: 'da', aliases: ['da'] },
  { rowKey: 'da', rowLabel: 'Hàng da (biến âm)', cat: 'dakuten', h: 'ぢ', k: 'ヂ', r: 'ji', aliases: ['ji', 'di'] },
  { rowKey: 'da', rowLabel: 'Hàng da (biến âm)', cat: 'dakuten', h: 'づ', k: 'ヅ', r: 'zu', aliases: ['zu', 'du'] },
  { rowKey: 'da', rowLabel: 'Hàng da (biến âm)', cat: 'dakuten', h: 'で', k: 'デ', r: 'de', aliases: ['de'] },
  { rowKey: 'da', rowLabel: 'Hàng da (biến âm)', cat: 'dakuten', h: 'ど', k: 'ド', r: 'do', aliases: ['do'] },

  { rowKey: 'ba', rowLabel: 'Hàng ba (biến âm)', cat: 'dakuten', h: 'ば', k: 'バ', r: 'ba', aliases: ['ba'] },
  { rowKey: 'ba', rowLabel: 'Hàng ba (biến âm)', cat: 'dakuten', h: 'び', k: 'ビ', r: 'bi', aliases: ['bi'] },
  { rowKey: 'ba', rowLabel: 'Hàng ba (biến âm)', cat: 'dakuten', h: 'ぶ', k: 'ブ', r: 'bu', aliases: ['bu'] },
  { rowKey: 'ba', rowLabel: 'Hàng ba (biến âm)', cat: 'dakuten', h: 'べ', k: 'ベ', r: 'be', aliases: ['be'] },
  { rowKey: 'ba', rowLabel: 'Hàng ba (biến âm)', cat: 'dakuten', h: 'ぼ', k: 'ボ', r: 'bo', aliases: ['bo'] },

  { rowKey: 'pa', rowLabel: 'Hàng pa (bán biến âm)', cat: 'dakuten', h: 'ぱ', k: 'パ', r: 'pa', aliases: ['pa'] },
  { rowKey: 'pa', rowLabel: 'Hàng pa (bán biến âm)', cat: 'dakuten', h: 'ぴ', k: 'ピ', r: 'pi', aliases: ['pi'] },
  { rowKey: 'pa', rowLabel: 'Hàng pa (bán biến âm)', cat: 'dakuten', h: 'ぷ', k: 'プ', r: 'pu', aliases: ['pu'] },
  { rowKey: 'pa', rowLabel: 'Hàng pa (bán biến âm)', cat: 'dakuten', h: 'ぺ', k: 'ペ', r: 'pe', aliases: ['pe'] },
  { rowKey: 'pa', rowLabel: 'Hàng pa (bán biến âm)', cat: 'dakuten', h: 'ぽ', k: 'ポ', r: 'po', aliases: ['po'] },

  // --- 3. ÂM GHÉP YOUON (33 KÝ TỰ) ---
  { rowKey: 'kya', rowLabel: 'Hàng kya (âm ghép)', cat: 'youon', h: 'きゃ', k: 'キャ', r: 'kya', aliases: ['kya'] },
  { rowKey: 'kya', rowLabel: 'Hàng kya (âm ghép)', cat: 'youon', h: 'きゅ', k: 'キュ', r: 'kyu', aliases: ['kyu'] },
  { rowKey: 'kya', rowLabel: 'Hàng kya (âm ghép)', cat: 'youon', h: 'きょ', k: 'キョ', r: 'kyo', aliases: ['kyo'] },

  { rowKey: 'sha', rowLabel: 'Hàng sha (âm ghép)', cat: 'youon', h: 'しゃ', k: 'シャ', r: 'sha', aliases: ['sha', 'sya'] },
  { rowKey: 'sha', rowLabel: 'Hàng sha (âm ghép)', cat: 'youon', h: 'しゅ', k: 'シュ', r: 'shu', aliases: ['shu', 'syu'] },
  { rowKey: 'sha', rowLabel: 'Hàng sha (âm ghép)', cat: 'youon', h: 'しょ', k: 'ショ', r: 'sho', aliases: ['sho', 'syo'] },

  { rowKey: 'cha', rowLabel: 'Hàng cha (âm ghép)', cat: 'youon', h: 'ちゃ', k: 'チャ', r: 'cha', aliases: ['cha', 'tya'] },
  { rowKey: 'cha', rowLabel: 'Hàng cha (âm ghép)', cat: 'youon', h: 'ちゅ', k: 'チュ', r: 'chu', aliases: ['chu', 'tyu'] },
  { rowKey: 'cha', rowLabel: 'Hàng cha (âm ghép)', cat: 'youon', h: 'ちょ', k: 'チョ', r: 'cho', aliases: ['cho', 'tyo'] },

  { rowKey: 'nya', rowLabel: 'Hàng nya (âm ghép)', cat: 'youon', h: 'にゃ', k: 'ニャ', r: 'nya', aliases: ['nya'] },
  { rowKey: 'nya', rowLabel: 'Hàng nya (âm ghép)', cat: 'youon', h: 'にゅ', k: 'ニュ', r: 'nyu', aliases: ['nyu'] },
  { rowKey: 'nya', rowLabel: 'Hàng nya (âm ghép)', cat: 'youon', h: 'にょ', k: 'ニョ', r: 'nyo', aliases: ['nyo'] },

  { rowKey: 'hya', rowLabel: 'Hàng hya (âm ghép)', cat: 'youon', h: 'ひゃ', k: 'ヒャ', r: 'hya', aliases: ['hya'] },
  { rowKey: 'hya', rowLabel: 'Hàng hya (âm ghép)', cat: 'youon', h: 'ひゅ', k: 'ヒュ', r: 'hyu', aliases: ['hyu'] },
  { rowKey: 'hya', rowLabel: 'Hàng hya (âm ghép)', cat: 'youon', h: 'ひょ', k: 'ヒョ', r: 'hyo', aliases: ['hyo'] },

  { rowKey: 'mya', rowLabel: 'Hàng mya (âm ghép)', cat: 'youon', h: 'みゃ', k: 'ミャ', r: 'mya', aliases: ['mya'] },
  { rowKey: 'mya', rowLabel: 'Hàng mya (âm ghép)', cat: 'youon', h: 'みゅ', k: 'ミュ', r: 'myu', aliases: ['myu'] },
  { rowKey: 'mya', rowLabel: 'Hàng mya (âm ghép)', cat: 'youon', h: 'みょ', k: 'ミョ', r: 'myo', aliases: ['myo'] },

  { rowKey: 'rya', rowLabel: 'Hàng rya (âm ghép)', cat: 'youon', h: 'りゃ', k: 'リャ', r: 'rya', aliases: ['rya'] },
  { rowKey: 'rya', rowLabel: 'Hàng rya (âm ghép)', cat: 'youon', h: 'りゅ', k: 'リュ', r: 'ryu', aliases: ['ryu'] },
  { rowKey: 'rya', rowLabel: 'Hàng rya (âm ghép)', cat: 'youon', h: 'りょ', k: 'リョ', r: 'ryo', aliases: ['ryo'] },

  { rowKey: 'gya', rowLabel: 'Hàng gya (âm ghép)', cat: 'youon', h: 'ぎゃ', k: 'ギャ', r: 'gya', aliases: ['gya'] },
  { rowKey: 'gya', rowLabel: 'Hàng gya (âm ghép)', cat: 'youon', h: 'ぎゅ', k: 'ギュ', r: 'gyu', aliases: ['gyu'] },
  { rowKey: 'gya', rowLabel: 'Hàng gya (âm ghép)', cat: 'youon', h: 'ぎょ', k: 'ギョ', r: 'gyo', aliases: ['gyo'] },

  { rowKey: 'ja', rowLabel: 'Hàng ja (âm ghép)', cat: 'youon', h: 'じゃ', k: 'ジャ', r: 'ja', aliases: ['ja', 'zya', 'jya'] },
  { rowKey: 'ja', rowLabel: 'Hàng ja (âm ghép)', cat: 'youon', h: 'じゅ', k: 'ジュ', r: 'ju', aliases: ['ju', 'zyu', 'jyu'] },
  { rowKey: 'ja', rowLabel: 'Hàng ja (âm ghép)', cat: 'youon', h: 'じょ', k: 'ジョ', r: 'jo', aliases: ['jo', 'zyo', 'jyo'] },

  { rowKey: 'bya', rowLabel: 'Hàng bya (âm ghép)', cat: 'youon', h: 'びゃ', k: 'ビャ', r: 'bya', aliases: ['bya'] },
  { rowKey: 'bya', rowLabel: 'Hàng bya (âm ghép)', cat: 'youon', h: 'びゅ', k: 'ビュ', r: 'byu', aliases: ['byu'] },
  { rowKey: 'bya', rowLabel: 'Hàng bya (âm ghép)', cat: 'youon', h: 'びょ', k: 'ビョ', r: 'byo', aliases: ['byo'] },

  { rowKey: 'pya', rowLabel: 'Hàng pya (âm ghép)', cat: 'youon', h: 'ぴゃ', k: 'ピャ', r: 'pya', aliases: ['pya'] },
  { rowKey: 'pya', rowLabel: 'Hàng pya (âm ghép)', cat: 'youon', h: 'ぴゅ', k: 'ピュ', r: 'pyu', aliases: ['pyu'] },
  { rowKey: 'pya', rowLabel: 'Hàng pya (âm ghép)', cat: 'youon', h: 'ぴょ', k: 'ピョ', r: 'pyo', aliases: ['pyo'] }
];

// =========================================================================
// 2. KHỞI TẠO BỘ DỮ LIỆU ĐƯỢC CHUẨN HÓA THEO SCRIPT TYPE
// =========================================================================
function getKanaItems(scriptType) {
  return KANA_RAW_DEFINITIONS.map((it, idx) => ({
    id: `${scriptType}-${it.rowKey}-${idx}`,
    character: scriptType === 'katakana' ? it.k : it.h,
    romaji: it.r,
    validRomaji: it.aliases,
    rowKey: it.rowKey,
    rowLabel: it.rowLabel,
    category: it.cat
  }));
}

// Chuẩn hóa Romaji và loại bỏ dấu tiếng Việt (Telex/Unikey)
function normalizeRomaji(str) {
  if (!str) return '';
  return str
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .replace(/Đ/g, 'd')
    .trim()
    .toLowerCase();
}

// =========================================================================
// 3. TRẠNG THÁI TOÀN CỤC CỦA QUIZ (APPLICATION STATE)
// =========================================================================
let currentScript = 'hiragana';
const selectedGroups = new Set(['main']);
const selectedCharIds = new Set();

let quizDeck = [];
let quizResults = [];
let correctCount = 0;
let hasCompleted = false;

// Theo dõi trạng thái gõ IME (Unikey, Japanese IME)
const composingMap = new Map();

// =========================================================================
// 4. THUẬT TOÁN XÁO TRỘN NGẪU NHIÊN FISHER-YATES SHUFFLE
// =========================================================================
function shuffleArray(array) {
  const arr = [...array];
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [arr[i], arr[j]] = [arr[j], arr[i]];
  }
  return arr;
}

// =========================================================================
// 5. GIAI ĐOẠN 1: BỘ CHỌN NHANH MULTI-SELECT & MA TRẬN KÝ TỰ (SETUP PHASE)
// =========================================================================
function setScriptType(scriptType) {
  currentScript = scriptType;

  const tabHira = document.getElementById('tabHiragana');
  const tabKata = document.getElementById('tabKatakana');

  if (scriptType === 'hiragana') {
    tabHira.className = 'tab-script-hiragana active flex-1 py-1.5 px-3 font-semibold text-xs flex items-center justify-center gap-1.5 border border-[#FBCFE8] rounded-md bg-[#FFE5EC] text-[#831843] transition cursor-pointer';
    tabKata.className = 'tab-script-katakana flex-1 py-1.5 px-3 font-semibold text-xs flex items-center justify-center gap-1.5 border border-transparent rounded-md bg-transparent text-[#64748B] hover:bg-slate-100 hover:text-[#0F172A] transition cursor-pointer';
  } else {
    tabHira.className = 'tab-script-hiragana flex-1 py-1.5 px-3 font-semibold text-xs flex items-center justify-center gap-1.5 border border-transparent rounded-md bg-transparent text-[#64748B] hover:bg-slate-100 hover:text-[#0F172A] transition cursor-pointer';
    tabKata.className = 'tab-script-katakana active flex-1 py-1.5 px-3 font-semibold text-xs flex items-center justify-center gap-1.5 border border-[#FBCFE8] rounded-md bg-[#FFE5EC] text-[#831843] transition cursor-pointer';
  }

  recalculateSelectedKana();
}

function toggleKanaGroup(groupKey) {
  if (selectedGroups.has(groupKey)) {
    selectedGroups.delete(groupKey);
  } else {
    selectedGroups.add(groupKey);
  }
  recalculateSelectedKana();
}

function selectAllGroups() {
  selectedGroups.add('main');
  selectedGroups.add('dakuten');
  selectedGroups.add('combination');
  recalculateSelectedKana();
}

function clearAllGroups() {
  selectedGroups.clear();
  selectedCharIds.clear();
  renderButtonStates();
  renderSelectionMatrix();
  updateSelectionCounter();
}

function recalculateSelectedKana() {
  selectedCharIds.clear();
  const items = getKanaItems(currentScript);

  items.forEach(it => {
    let match = false;
    if (it.category === 'main' && selectedGroups.has('main')) match = true;
    if (it.category === 'dakuten' && selectedGroups.has('dakuten')) match = true;
    if (it.category === 'youon' && selectedGroups.has('combination')) match = true;

    if (match) {
      selectedCharIds.add(it.id);
    }
  });

  renderButtonStates();
  renderSelectionMatrix();
  updateSelectionCounter();
}

function renderButtonStates() {
  const activeClass = 'px-2.5 py-1 text-xs font-semibold text-[#831843] bg-[#FFE5EC] hover:bg-[#FCE7F3] border border-[#FBCFE8] rounded-lg transition-all flex items-center gap-1 cursor-pointer';
  const inactiveClass = 'px-2.5 py-1 text-xs font-semibold text-[#1E293B] bg-white border border-[#CBD5E1] rounded-lg hover:bg-slate-50 transition-all flex items-center gap-1 cursor-pointer';

  const btnMain = document.getElementById('btnGroupMain');
  const btnDakuten = document.getElementById('btnGroupDakuten');
  const btnCombination = document.getElementById('btnGroupCombination');

  const checkIcon = '<span class="material-symbols-outlined text-[14px]" aria-hidden="true">check</span>';
  if (btnMain) {
    btnMain.className = selectedGroups.has('main') ? activeClass : inactiveClass;
    btnMain.innerHTML = (selectedGroups.has('main') ? checkIcon : '') + '<span>Kana Chính (46 chữ)</span>';
  }
  if (btnDakuten) {
    btnDakuten.className = selectedGroups.has('dakuten') ? activeClass : inactiveClass;
    btnDakuten.innerHTML = (selectedGroups.has('dakuten') ? checkIcon : '') + '<span>Biến Âm (25 chữ)</span>';
  }
  if (btnCombination) {
    btnCombination.className = selectedGroups.has('combination') ? activeClass : inactiveClass;
    btnCombination.innerHTML = (selectedGroups.has('combination') ? checkIcon : '') + '<span>Âm Ghép (33 chữ)</span>';
  }
}

function toggleRow(rowKey, isChecked) {
  const items = getKanaItems(currentScript).filter(it => it.rowKey === rowKey);
  items.forEach(it => {
    if (isChecked) {
      selectedCharIds.add(it.id);
    } else {
      selectedCharIds.delete(it.id);
    }
  });

  syncGroupsFromIndividualSelections();
  renderSelectionMatrix();
  updateSelectionCounter();
}

function toggleChar(id) {
  if (selectedCharIds.has(id)) {
    selectedCharIds.delete(id);
  } else {
    selectedCharIds.add(id);
  }

  syncGroupsFromIndividualSelections();
  renderSelectionMatrix();
  updateSelectionCounter();
}

function syncGroupsFromIndividualSelections() {
  const items = getKanaItems(currentScript);
  const categories = [
    { cat: 'main', group: 'main' },
    { cat: 'dakuten', group: 'dakuten' },
    { cat: 'youon', group: 'combination' }
  ];

  categories.forEach(({ cat, group }) => {
    const catItems = items.filter(it => it.category === cat);
    const anyChecked = catItems.some(it => selectedCharIds.has(it.id));
    if (anyChecked) {
      selectedGroups.add(group);
    } else {
      selectedGroups.delete(group);
    }
  });
  renderButtonStates();
}

function updateSelectionCounter() {
  const count = selectedCharIds.size;
  const countEl = document.getElementById('selectedKanaCount');
  const btnStart = document.getElementById('btnStartQuiz');
  const warnEl = document.getElementById('selectionWarning');

  if (countEl) countEl.textContent = count;

  if (btnStart) {
    if (count > 0) {
      btnStart.disabled = false;
      btnStart.classList.remove('opacity-50', 'cursor-not-allowed');
      if (warnEl) warnEl.classList.add('hidden');
    } else {
      btnStart.disabled = true;
      btnStart.classList.add('opacity-50', 'cursor-not-allowed');
      if (warnEl) warnEl.classList.remove('hidden');
    }
  }
}

function renderSelectionMatrix() {
  const container = document.getElementById('kanaSelectionContainer');
  if (!container) return;

  const items = getKanaItems(currentScript);
  const categories = [
    { key: 'main', title: '1. Kana Chính (46 chữ căn bản)', desc: 'Nền tảng quan trọng nhất của tiếng Nhật' },
    { key: 'dakuten', title: '2. Biến Âm Dakuten & Handakuten (25 chữ)', desc: 'Thêm dấu hai phẩy (tenten) hoặc dấu tròn (maru)' },
    { key: 'youon', title: '3. Âm Ghép Youon (33 chữ)', desc: 'Ghép với các âm nhỏ ya, yu, yo' }
  ];

  let html = '';

  categories.forEach(cat => {
    const catItems = items.filter(it => it.category === cat.key);
    const rowMap = new Map();
    catItems.forEach(it => {
      if (!rowMap.has(it.rowKey)) {
        rowMap.set(it.rowKey, { label: it.rowLabel, items: [] });
      }
      rowMap.get(it.rowKey).items.push(it);
    });

    html += `
      <div class="bg-white rounded-xl border border-[#E2E8F0] p-3.5 space-y-2">
        <div class="flex items-center justify-between border-b border-[#F1F5F9] pb-2">
          <div>
            <h3 class="font-bold text-sm sm:text-base text-[#0F172A] flex items-center gap-1.5">
              <span class="material-symbols-outlined text-[17px] text-[#006194]" aria-hidden="true">grid_view</span>
              <span>${cat.title}</span>
            </h3>
            <p class="text-[11px] text-[#64748B] mt-0.5">${cat.desc}</p>
          </div>
        </div>
        <div class="grid grid-cols-1 md:grid-cols-2 gap-2.5 pt-1">
    `;

    rowMap.forEach((rowData, rKey) => {
      const allSelected = rowData.items.every(it => selectedCharIds.has(it.id));

      html += `
        <div class="p-2.5 rounded-lg border border-[#CBD5E1] bg-[#F8FAFC] flex flex-col justify-between space-y-2">
          <div class="flex items-center justify-between">
            <label class="flex items-center gap-2 cursor-pointer select-none">
              <input type="checkbox" 
                     class="rounded accent-[#831843]" 
                     ${allSelected ? 'checked' : ''} 
                     data-row="${rKey}">
              <span class="font-semibold text-xs sm:text-sm text-[#0F172A]">${rowData.label}</span>
            </label>
            <span class="text-[11px] text-[#64748B]">${rowData.items.length} chữ</span>
          </div>
          <div class="flex flex-wrap gap-1">
      `;

      rowData.items.forEach(it => {
        const isChecked = selectedCharIds.has(it.id);
        html += `
          <button type="button" 
                  data-char-id="${it.id}"
                  class="px-2 py-0.5 text-xs font-semibold rounded-md border transition-all cursor-pointer ${
                    isChecked 
                      ? 'bg-[#FFE5EC] text-[#831843] border-[#FBCFE8]' 
                      : 'bg-white text-[#1E293B] border-[#CBD5E1] hover:bg-slate-50'
                  }"
                  title="Romaji: ${it.romaji}">
            <span class="text-xs sm:text-sm font-bold font-japanese ${isChecked ? 'text-[#831843]' : 'text-[#0F172A]'}">${it.character}</span>
            <span class="text-[10px] font-mono ml-0.5 ${isChecked ? 'text-[#831843]' : 'text-slate-500'}">${it.romaji}</span>
          </button>
        `;
      });

      html += `
          </div>
        </div>
      `;
    });

    html += `
        </div>
      </div>
    `;
  });

  container.innerHTML = html;

  // Gắn sự kiện checkbox hàng & nút chữ
  container.querySelectorAll('input[type="checkbox"][data-row]').forEach(cb => {
    cb.addEventListener('change', () => toggleRow(cb.dataset.row, cb.checked));
  });

  container.querySelectorAll('button[data-char-id]').forEach(btn => {
    btn.addEventListener('click', () => toggleChar(btn.dataset.charId));
  });
}

// =========================================================================
// 6. GIAI ĐOẠN 2: ĐẤU TRƯỜNG GÕ KANA TRỰC QUAN (LIVE QUIZ ARENA)
// =========================================================================
function startQuiz(customDeck = null) {
  if (customDeck && Array.isArray(customDeck) && customDeck.length > 0) {
    quizDeck = shuffleArray(customDeck);
  } else {
    const allItems = getKanaItems(currentScript);
    const chosen = allItems.filter(it => selectedCharIds.has(it.id));
    if (chosen.length === 0) {
      alert('Vui lòng chọn ít nhất một ký tự Kana để bắt đầu thử tài!');
      return;
    }
    quizDeck = shuffleArray(chosen);
  }

  quizResults = quizDeck.map((it, idx) => ({
    quizIndex: idx,
    item: it,
    isCorrect: false,
    userRomaji: '',
    attempts: 0
  }));

  correctCount = 0;
  hasCompleted = false;

  document.getElementById('viewSetup').classList.add('hidden');
  document.getElementById('viewScorecard').classList.add('hidden');
  document.getElementById('viewArena').classList.remove('hidden');

  updateArenaProgressBar();
  renderQuizArena();

  window.scrollTo({ top: 0, behavior: 'smooth' });

  setTimeout(() => {
    const firstInput = document.getElementById('card-input-0');
    if (firstInput) {
      firstInput.value = '';
      firstInput.focus();
      handleCardFocus(0);
    }
  }, 120);
}

function renderQuizArena() {
  const grid = document.getElementById('kanaQuizGrid');
  if (!grid) return;

  let html = '';

  quizDeck.forEach((it, idx) => {
    html += `
      <div id="card-box-${idx}" 
           data-card-idx="${idx}"
           class="card-quiz-item p-1.5 sm:p-2 rounded-lg border border-[#E2E8F0] bg-white flex flex-col items-center justify-between text-center transition-all duration-200 cursor-pointer min-h-[80px] sm:min-h-[88px] select-none hover:border-slate-300">
        <div class="card-char-display text-2xl sm:text-3xl font-bold font-japanese text-[#0F172A] transition-colors">
          ${it.character}
        </div>
        <div class="w-full mt-1 flex flex-col items-center">
          <input type="text" 
                 id="card-input-${idx}" 
                 data-idx="${idx}"
                 autocomplete="off" 
                 autocapitalize="off" 
                 spellcheck="false"
                 class="card-input-field w-full max-w-[58px] sm:max-w-[64px] text-center font-mono font-bold text-xs sm:text-sm py-0.5 border-b-2 border-[#CBD5E1] outline-none bg-transparent transition-all text-[#0F172A] focus:border-[#831843]"
                 placeholder="...">
          <div id="card-romaji-label-${idx}" class="hidden text-[10px] sm:text-xs font-mono font-bold text-emerald-600 mt-0.5">
            ${it.romaji}
          </div>
        </div>
      </div>
    `;
  });

  grid.innerHTML = html;

  // Gắn sự kiện bàn phím & chuột với cơ chế kiểm soát IME và auto-clear
  quizDeck.forEach((_, idx) => {
    const cardBox = document.getElementById(`card-box-${idx}`);
    const input = document.getElementById(`card-input-${idx}`);

    if (cardBox) {
      cardBox.addEventListener('click', () => focusCardInput(idx));
    }

    if (input) {
      input.addEventListener('focus', () => handleCardFocus(idx));
      input.addEventListener('blur', () => handleCardBlur(idx));

      input.addEventListener('compositionstart', () => {
        composingMap.set(idx, true);
      });

      input.addEventListener('compositionend', (e) => {
        composingMap.set(idx, false);
        handleCardInput(e, idx);
      });

      input.addEventListener('input', (e) => {
        if (composingMap.get(idx) || e.isComposing) return;
        handleCardInput(e, idx);
      });

      input.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') {
          if (composingMap.get(idx) || e.isComposing || e.keyCode === 229) return;
          e.preventDefault();
          handleCardKeydown(e, idx);
        }
      });
    }
  });
}

function handleCardFocus(idx) {
  const res = quizResults[idx];
  if (res && res.isCorrect) return;
  const cardBox = document.getElementById(`card-box-${idx}`);
  if (cardBox) {
    cardBox.classList.remove('bg-white', 'border-[#E2E8F0]');
    cardBox.classList.add('bg-[#FFE5EC]', 'border-[#FBCFE8]');
  }
}

function handleCardBlur(idx) {
  const res = quizResults[idx];
  if (res && res.isCorrect) return;
  const cardBox = document.getElementById(`card-box-${idx}`);
  if (cardBox) {
    cardBox.classList.remove('bg-[#FFE5EC]', 'border-[#FBCFE8]');
    cardBox.classList.add('bg-white', 'border-[#E2E8F0]');
  }
}

function focusCardInput(idx) {
  const input = document.getElementById(`card-input-${idx}`);
  if (input && !input.disabled) {
    input.value = '';
    input.focus();
    input.select();
    handleCardFocus(idx);
    requestAnimationFrame(() => {
      if (!input.disabled && input.value !== '') {
        input.value = '';
      }
    });
  }
}

function handleCardKeydown(e, idx) {
  if (e.key === 'Enter') {
    const input = document.getElementById(`card-input-${idx}`);
    if (input) {
      verifyCardAnswer(idx, input.value);
    }
  }
}

function handleCardInput(e, idx) {
  const val = normalizeRomaji(e.target.value);
  const it = quizDeck[idx];
  if (it && it.validRomaji.includes(val)) {
    verifyCardAnswer(idx, val);
  }
}

function verifyCardAnswer(idx, rawInput) {
  const it = quizDeck[idx];
  const res = quizResults[idx];
  if (!it || !res || res.isCorrect) return;

  const val = normalizeRomaji(rawInput);
  const cardBox = document.getElementById(`card-box-${idx}`);
  const input = document.getElementById(`card-input-${idx}`);
  const romajiLabel = document.getElementById(`card-romaji-label-${idx}`);

  res.attempts++;
  res.userRomaji = val;

  if (it.validRomaji.includes(val)) {
    // === ĐÁP ÁN ĐÚNG ===
    res.isCorrect = true;
    correctCount++;

    if (cardBox) {
      cardBox.classList.remove('bg-white', 'bg-[#FFE5EC]', 'border-[#E2E8F0]', 'border-[#FBCFE8]');
      cardBox.classList.add('bg-emerald-50', 'text-emerald-800', 'border-emerald-200');
      const charEl = cardBox.querySelector('.card-char-display');
      if (charEl) {
        charEl.classList.remove('text-[#0F172A]', 'text-slate-900');
        charEl.classList.add('text-emerald-800');
      }
    }

    if (input) {
      input.value = '';
      input.disabled = true;
      input.classList.add('hidden');
    }

    if (romajiLabel) {
      romajiLabel.textContent = it.romaji;
      romajiLabel.classList.remove('hidden');
    }

    updateArenaProgressBar();

    const nextUnsolvedIndex = findNextUnsolvedCardIndex(idx);
    if (nextUnsolvedIndex !== -1) {
      // Tự động làm sạch input và lập tức chuyển tiêu điểm focus sang ô tiếp theo
      const nextInput = document.getElementById(`card-input-${nextUnsolvedIndex}`);
      if (nextInput) {
        nextInput.value = '';
        nextInput.focus();
        nextInput.select();
        nextInput.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
        handleCardFocus(nextUnsolvedIndex);
        requestAnimationFrame(() => {
          if (!nextInput.disabled) {
            nextInput.value = '';
            nextInput.focus();
          }
        });
      }
    } else {
      hasCompleted = true;
      setTimeout(() => {
        finishQuiz();
      }, 400);
    }
  } else {
    // === ĐÁP ÁN SAI (Rung đỏ và dọn sạch ô nhập) ===
    if (cardBox) {
      cardBox.classList.remove('bg-[#FEF3C7]', 'bg-white', 'bg-[#FFE5EC]');
      cardBox.classList.add('shake-card', 'bg-[#FEE2E2]', 'border-[#DC2626]');
      const charEl = cardBox.querySelector('.card-char-display');
      if (charEl) {
        charEl.classList.add('text-[#991B1B]');
      }
      setTimeout(() => {
        cardBox.classList.remove('shake-card', 'bg-[#FEE2E2]', 'border-[#DC2626]');
        cardBox.classList.add('border-[#0F172A]');
        if (charEl) {
          charEl.classList.remove('text-[#991B1B]');
        }
        if (input) {
          input.value = '';
          input.focus();
        }
        handleCardFocus(idx);
      }, 400);
    }
  }
}

function findNextUnsolvedCardIndex(startIndex) {
  for (let i = startIndex + 1; i < quizDeck.length; i++) {
    if (!quizResults[i].isCorrect) return i;
  }
  for (let i = 0; i <= startIndex; i++) {
    if (!quizResults[i].isCorrect) return i;
  }
  return -1;
}

function updateArenaProgressBar() {
  const total = quizDeck.length;
  const percent = total > 0 ? Math.round((correctCount / total) * 100) : 0;

  const countEl = document.getElementById('arenaProgressCount');
  const barEl = document.getElementById('arenaProgressBar');
  const percentEl = document.getElementById('arenaProgressPercent');

  if (countEl) countEl.textContent = `${correctCount} / ${total} chữ`;
  if (percentEl) percentEl.textContent = `${percent}%`;
  if (barEl) barEl.style.width = `${percent}%`;
}

// =========================================================================
// 7. GIAI ĐOẠN 3: BẢNG TỔNG KẾT & PHÂN TÍCH CHI TIẾT (SCORECARD PHASE)
// =========================================================================
function finishQuiz() {
  const total = quizDeck.length;
  const accuracy = total > 0 ? ((correctCount / total) * 100).toFixed(1) : '0.0';

  document.getElementById('viewSetup').classList.add('hidden');
  document.getElementById('viewArena').classList.add('hidden');
  document.getElementById('viewScorecard').classList.remove('hidden');

  window.scrollTo({ top: 0, behavior: 'smooth' });

  const scoreAccEl = document.getElementById('scoreAccuracyText');
  const scoreCountEl = document.getElementById('scoreCountText');
  const senseiCommentEl = document.getElementById('scoreSenseiComment');
  const scoreBadgeEl = document.getElementById('scoreBadgePill');

  if (scoreAccEl) scoreAccEl.textContent = `${accuracy}%`;
  if (scoreCountEl) scoreCountEl.textContent = `${correctCount} / ${total} chữ`;

  const numAcc = parseFloat(accuracy);
  if (numAcc >= 90) {
    if (senseiCommentEl) senseiCommentEl.textContent = 'Quá đỉnh! Gõ chuẩn như người bản xứ, tốc độ phản xạ của bạn rất ấn tượng!';
    if (scoreBadgeEl) {
      scoreBadgeEl.textContent = 'Xuất Sắc';
      scoreBadgeEl.className = 'inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold bg-emerald-50 text-emerald-700 border border-emerald-200';
    }
  } else if (numAcc >= 70) {
    if (senseiCommentEl) senseiCommentEl.textContent = 'Phong độ rất tốt! Bạn đã nắm chắc hầu hết các âm, chỉ vấp vài chữ biến âm nhẹ — ôn lại chút là thành thạo ngay.';
    if (scoreBadgeEl) {
      scoreBadgeEl.textContent = 'Đạt Yêu Cầu';
      scoreBadgeEl.className = 'inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold bg-amber-50 text-amber-700 border border-amber-200';
    }
  } else {
    if (senseiCommentEl) senseiCommentEl.textContent = 'Đừng nản chí nhé! Bảng chữ cái lúc đầu dễ nhầm, hãy bấm [Ôn Lại Hàng Này] để tiếp tục luyện tập.';
    if (scoreBadgeEl) {
      scoreBadgeEl.textContent = 'Cần Cố Gắng';
      scoreBadgeEl.className = 'inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold bg-rose-50 text-rose-700 border border-rose-200';
    }
  }

  // Lưu lịch sử điểm số vào LocalStorage để bảo toàn kết quả qua F5 và đồng bộ Dashboard
  try {
    const history = JSON.parse(localStorage.getItem('kizuna_kana_stats') || '[]');
    history.unshift({
      timestamp: new Date().toISOString(),
      script: currentScript,
      total: total,
      correct: correctCount,
      accuracy: parseFloat(accuracy),
      timeSpent: timeElapsed
    });
    localStorage.setItem('kizuna_kana_stats', JSON.stringify(history.slice(0, 30)));
    localStorage.setItem('kizuna_kana_last_result', JSON.stringify({
      accuracy: parseFloat(accuracy),
      correct: correctCount,
      total: total,
      timestamp: new Date().toISOString()
    }));
  } catch (e) {
    console.debug('Lỗi lưu thống kê kana:', e);
  }

  renderRowBreakdown();
}

function renderRowBreakdown() {
  const container = document.getElementById('rowBreakdownContainer');
  if (!container) return;

  const rowGroups = new Map();

  quizResults.forEach(res => {
    const it = res.item;
    if (!rowGroups.has(it.rowKey)) {
      rowGroups.set(it.rowKey, {
        rowKey: it.rowKey,
        rowLabel: it.rowLabel,
        category: it.category,
        results: []
      });
    }
    rowGroups.get(it.rowKey).results.push(res);
  });

  let html = '';

  rowGroups.forEach((group, rKey) => {
    const totalInRow = group.results.length;
    const correctInRow = group.results.filter(r => r.isCorrect).length;
    const isFullRow = correctInRow === totalInRow;

    html += `
      <div class="p-3 bg-white flex flex-col md:flex-row md:items-center justify-between gap-2 border border-[#E2E8F0] rounded-xl">
        <div class="space-y-1 flex-1">
          <div class="flex items-center gap-1.5">
            <span class="font-bold text-xs sm:text-sm text-[#0F172A]">${group.rowLabel}</span>
            <span class="inline-flex items-center px-1.5 py-0.5 rounded-full text-[10px] font-semibold ${isFullRow ? 'bg-emerald-50 text-emerald-700 border border-emerald-200' : 'bg-rose-50 text-rose-700 border border-rose-200'}">
              ${correctInRow}/${totalInRow} chữ (${Math.round((correctInRow / totalInRow) * 100)}%)
            </span>
          </div>
          <div class="flex flex-wrap gap-1.5 pt-0.5">
    `;

    group.results.forEach(r => {
      const it = r.item;
      const isPassed = r.isCorrect;
      html += `
        <div class="flex items-center gap-1 px-2 py-0.5 rounded-md border ${
          isPassed 
            ? 'bg-emerald-50 border-emerald-200 text-emerald-700' 
            : 'bg-rose-50 border-rose-200 text-rose-700'
        } text-xs font-semibold">
          <span class="material-symbols-outlined text-[13px]" aria-hidden="true">${isPassed ? 'check_circle' : 'cancel'}</span>
          <span class="font-bold text-xs sm:text-sm">${it.character}</span>
          <span class="font-mono text-[10px] opacity-80">(${it.romaji})</span>
        </div>
      `;
    });

    html += `
          </div>
        </div>
        <div class="shrink-0 flex items-center">
          <button type="button" 
                  data-retry-row="${rKey}"
                  class="text-xs py-1.5 px-3 font-semibold flex items-center gap-1 border border-[#CBD5E1] rounded-lg bg-white hover:bg-slate-50 text-[#1E293B] transition cursor-pointer">
            <span>↪️</span>
            <span>Ôn Lại Hàng Này</span>
          </button>
        </div>
      </div>
    `;
  });

  container.innerHTML = html;

  container.querySelectorAll('button[data-retry-row]').forEach(btn => {
    btn.addEventListener('click', () => retrySingleRow(btn.dataset.retryRow));
  });
}

function retrySingleRow(rowKey) {
  const items = getKanaItems(currentScript).filter(it => it.rowKey === rowKey);
  if (items.length > 0) {
    startQuiz(items);
  }
}

function retryCurrentQuiz() {
  startQuiz();
}

function backToSetup() {
  document.getElementById('viewArena').classList.add('hidden');
  document.getElementById('viewScorecard').classList.add('hidden');
  document.getElementById('viewSetup').classList.remove('hidden');
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

// =========================================================================
// 8. KHỞI TẠO DOM & GẮN SỰ KIỆN TOÀN CỤC (EVENT LISTENERS)
// =========================================================================
document.addEventListener('DOMContentLoaded', () => {
  // Tabs Hiragana / Katakana
  document.getElementById('tabHiragana')?.addEventListener('click', () => setScriptType('hiragana'));
  document.getElementById('tabKatakana')?.addEventListener('click', () => setScriptType('katakana'));

  // Quick groups
  document.getElementById('btnGroupMain')?.addEventListener('click', () => toggleKanaGroup('main'));
  document.getElementById('btnGroupDakuten')?.addEventListener('click', () => toggleKanaGroup('dakuten'));
  document.getElementById('btnGroupCombination')?.addEventListener('click', () => toggleKanaGroup('combination'));
  document.getElementById('btnGroupAll')?.addEventListener('click', selectAllGroups);
  document.getElementById('btnGroupClear')?.addEventListener('click', clearAllGroups);

  // Actions
  document.getElementById('btnStartQuiz')?.addEventListener('click', () => startQuiz());
  document.getElementById('btnBackToSetup')?.addEventListener('click', backToSetup);
  document.getElementById('btnFinishQuiz')?.addEventListener('click', finishQuiz);
  document.getElementById('btnRetryCurrentQuiz')?.addEventListener('click', retryCurrentQuiz);
  document.getElementById('btnScorecardNewSetup')?.addEventListener('click', backToSetup);

  // Khởi tạo ban đầu
  selectedGroups.clear();
  selectedGroups.add('main');
  recalculateSelectedKana();
});
