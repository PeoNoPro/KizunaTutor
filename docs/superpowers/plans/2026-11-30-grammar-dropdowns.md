# Grammar Page Dropdown Filters Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Convert all three filter button strips on `/grammar` into compact `<select>` dropdowns.

**Architecture:** Update `frontend/pages/grammar/index.html` markup and `frontend/pages/grammar/grammar.js` event handlers/DOM sync.

**Tech Stack:** HTML5, Tailwind CSS, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-grammar-dropdowns-design.md`

---

### Task 1: Replace Grammar Filter Button Strips with Dropdowns

**Files:**
- Modify: `frontend/pages/grammar/index.html:73-160`
- Modify: `frontend/pages/grammar/grammar.js:310-330, 742-752, 860-878, 935-1001, 1055-1085`

- [ ] **Step 1: Replace `#jlptLevelTabs`, `#domainTabs`, `#domainJlptTabs` buttons in `grammar/index.html` with `#grammarJlptSelect`, `#grammarDomainSelect`, `#grammarDomainLevelSelect`**
- [ ] **Step 2: Update `grammar.js` to bind `change` events, sync select values, and update option counts in `updateDomainSubLevelCounts()`**
- [ ] **Step 3: Verify with `Select-String`**

Run: `Select-String -Path "frontend/pages/grammar/index.html","frontend/pages/grammar/grammar.js" -Pattern "grammarJlptSelect|grammarDomainSelect|grammarDomainLevelSelect"`
Expected: Matches in both files.
