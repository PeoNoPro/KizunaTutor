# AI Security Guard & Prompt Injection Defense Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Protect `/ai-writing` and `/reading` against prompt injection, security-probing (EN/VI/JA), and HTML/XSS output injection using a 3-layer backend guard.

**Architecture:** Introduce `AiInputSecurityGuard` in `learning_support/security`, wire it into `AiWritingServiceImpl` and `ReadingAssistantServiceImpl` (with `systemInstruction` separation, `<learner_text>` delimiter wrapping, and `rubyHtml` tag allowlisting), and surface 400 error messages in `ai-reading.js`.

**Tech Stack:** Java 17, Spring Boot, JUnit 5, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-ai-security-guard-design.md`

---

### Task 1: Create `AiInputSecurityGuard` & Unit Tests (TDD)

**Files:**
- Create: `backend/src/main/java/com/kizuna/features/learning_support/security/AiInputSecurityGuard.java`
- Test: `backend/src/test/java/com/kizuna/features/learning_support/security/AiInputSecurityGuardTest.java`

- [ ] **Step 1: Write failing tests in `AiInputSecurityGuardTest.java`**
- [ ] **Step 2: Run `.\mvnw.cmd test -Dtest=AiInputSecurityGuardTest` (RED)**
- [ ] **Step 3: Implement `AiInputSecurityGuard.java`**
- [ ] **Step 4: Run `.\mvnw.cmd test -Dtest=AiInputSecurityGuardTest` (GREEN)**

---

### Task 2: Integrate Guard, `systemInstruction`, and `rubyHtml` Sanitization into AI Services

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/AiWritingServiceImpl.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java`
- Modify: `frontend/pages/ai-reading/ai-reading.js:401-420`

- [ ] **Step 1: Wire `AiInputSecurityGuard`, `systemInstruction`, and `<learner_text>` into `AiWritingServiceImpl.java`**
- [ ] **Step 2: Wire `AiInputSecurityGuard`, `systemInstruction`, `<learner_text>`, and `sanitizeRubyHtml` into `ReadingAssistantServiceImpl.java`**
- [ ] **Step 3: Surface backend 400 `message` in `frontend/pages/ai-reading/ai-reading.js`**
- [ ] **Step 4: Run `.\mvnw.cmd test -Dtest=AiInputSecurityGuardTest` and compile check**
