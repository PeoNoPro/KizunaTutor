# KizunaTutor Design System — Master Source of Truth

Generated & aligned with `ui-ux-pro-max` (`html-tailwind`, EdTech / Japanese Language Learning) and [FRONTEND_RULES.md](../../frontend/FRONTEND_RULES.md).

## 1. Visual Direction (Option A — Editorial Warm Paper + Sensei Blue + Shodo Berry)

- **Canvas / Page Background:** Warm Paper `#FAF8F2` (`--color-bg-page`) — reduces eye strain during long Kanji/reading study sessions while keeping cards crisp. Auth pages (`login`, `register`) use `#FCFBF7` / `#FAF8F2`.
- **Card / Interactive Surface:** Pure White `#FFFFFF` (`--color-bg-surface`) with `#E2E8F0` subtle border or `#0F172A` 2px Neo-Brutalist Shodo frame for practice canvases & primary cards.
- **Primary Brand & Navigation:** Sensei Blue `#006194` (`--color-primary`), hover `#004B73`, container `#007BB9`, deep navy `#0F2545`. Used for navigation active state, links, focus rings, and learning structure.
- **Secondary / Shodo CTA & JLPT Accent:** Shodo Crimson `#9F1239` (`--color-btn-primary`, hover `#BE185D`), Berry Text `#831843` (`--color-app-berry`), Soft Sakura Tint `#FFE5EC` (`--color-bg-pink-tint`), border `#FBCFE8`.
- **High-Contrast Text Scale (WCAG AA/AAA):**
  - Primary Ink: `#0F172A` / `#0F2545` (> 14:1 contrast)
  - Body Copy: `#334155` (> 9:1 contrast)
  - Secondary / Muted Metadata: `#526071` (>= 5.8:1 on `#FFFFFF`, >= 5.5:1 on `#FAF8F2`)

## 2. Typography

- **UI & Vietnamese Copy:** `'Inter', 'Plus Jakarta Sans', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif`
- **Kanji / Reading Calligraphy:** `'Noto Serif JP', serif` (`.font-japanese`)
- **Modern Kana / Furigana / Input:** `'Noto Sans JP', sans-serif` (`.font-japanese-sans`)
- **Code / Romaji / On-Kun tags:** `ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace`

## 3. Iconography & Vector Standard (`ui-ux-pro-max`)

- **No Emoji as Structural Icons:** Never place Unicode emojis (`🔊`, `📁`, `✍️`, `🔍`, `🔥`, `🎯`, `🌸`, `⚠️`, `✓`, `⏳`, etc.) inside buttons, section headings, tabs, modal titles, `<title>`, or footers.
- **Standard Icon Set:** `Material Symbols Outlined` (`font-variation-settings: 'FILL' 0, 'wght' 400, 'GRAD' 0, 'opsz' 24`) or inline crisp `<svg width="..." height="..." aria-hidden="true">`.
- **Accessibility Semantics:**
  - Decorative icon next to visible text: `aria-hidden="true"`.
  - Icon-only buttons (speak, close modal, clear input, edit, delete): must include descriptive `aria-label` (Vietnamese).

## 4. Interaction, Accessibility & Responsive Rules

- **Keyboard Focus (`:focus-visible`):** Visible `2px solid #006194` outline with `2px` offset on all interactive controls (`button`, `a`, `input`, `select`, `textarea`, `[role="button"]`).
- **Async / Loading Buttons:** Disable during async submission (`disabled`, `aria-busy="true"`), replace emoji spinners with animated `Material Symbols` (`progress_activity` with `animate-spin motion-reduce:animate-none`).
- **Reduced Motion:** `@media (prefers-reduced-motion: reduce)` suppresses continuous animations and transitions.
- **Touch Targets & Overflow:** Minimum `44x44px` hit area on `<768px` mobile icon controls (`.ls-touch-target`), `min-w-0` + `flex-wrap` on chip/filter bars and card rows.

## 5. Page Inventory Covered (16 Screens)

1. Auth: `login`, `register`
2. Learning Hub & Kanji/Shodo: `learning-support`, `kanji-dictionary`, `handwriting-search`, `shodo-practice`, `kana-quiz`
3. AI & Grammar: `ai-writing`, `ai-reading`, `grammar`
4. Flashcards, Game & History: `flashcards`, `flashcards-detail`, `flashcards-study`, `flashcards-match`, `kanji-game`, `practice-history`
