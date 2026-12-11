# External Integrations & Environment Variables Audit Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Verify that all external services and data sources used by KizunaTutor on Railway are properly configured and not overridden by stale rows in PostgreSQL `system_configurations`.

**Architecture:** KizunaTutor runs Spring Boot (`backend/`, port 8085) + Node.js proxy (`frontend/server.js`, port 3000) in one Docker container. External integrations are configured via Railway environment variables, with dynamic overrides (AI keys, Cloud Storage, SMTP, Google OAuth) stored encrypted in PostgreSQL `system_configurations` using `SETTINGS_SECRET_KEY`.

**Tech Stack:** Spring Boot 3.3.4, PostgreSQL (Supabase), Cloudflare R2 (AWS SDK S3), Brevo HTTPS/SMTP, Google OAuth2, VNPay, Gemini/OpenAI-compatible AI APIs.

## Global Constraints

- Never commit real secrets or `.env` files to git.
- `SETTINGS_SECRET_KEY` must match the key used when encrypting rows in `system_configurations`; otherwise encrypted AI/Storage/OAuth/SMTP secrets in DB decrypt to empty strings.
- Database rows in `system_configurations` take precedence over `R2_*`, `MAIL_*`, and `GOOGLE_*` environment variables when present.

## Review Focus

- **DB override conflict (`system_configurations`)**: Old `STORAGE_*` rows in Supabase override the new `R2_*` Railway environment variables (`CloudStorageSettingService.fromDb("").or(this::fromServer)`).
- **AI provider key missing**: AI keys are never read from environment variables; they only come from `system_configurations` (`AI_PROVIDER`, `AI_MODEL`, `AI_API_KEY_*`, `AI_BASE_URL`).
- **VNPay IPN & Sandbox URLs**: `VNPAY_PAY_URL` and `VNPAY_API_URL` default to sandbox; VNPay merchant portal must have IPN URL set to `https://kizunatutor-production.up.railway.app/api/payments/vnpay/ipn`.
- **Google OAuth redirect URI**: Google Cloud Console must allow `https://kizunatutor-production.up.railway.app/login/oauth2/code/google`.
- **Local-only directories on Railway**: `VERIFICATION_STORAGE_DIR`, `AVATAR_STORAGE_DIR`, and `app.practice.storage-dir` are ephemeral on Railway; `R2_ENABLED=true` is required for persistent file storage.

---

### Task 1: Audit `system_configurations` in Supabase PostgreSQL

**Files:**
- Inspect: `backend/src/main/java/com/kizuna/features/admin/service/SystemSettingService.java`
- Inspect: `backend/src/main/java/com/kizuna/features/admin/service/CloudStorageSettingService.java`
- Inspect: `backend/src/main/java/com/kizuna/features/auth/security/GoogleOAuthConfigService.java`

- [ ] **Step 1: Check existing override keys in `system_configurations`**

Query Supabase `system_configurations` (read-only, never print decrypted secrets):

```sql
SELECT config_key, left(config_value, 12) AS value_preview, updated_at
FROM system_configurations
WHERE config_key LIKE 'STORAGE_%'
   OR config_key LIKE 'AI_%'
   OR config_key LIKE 'MAIL_%'
   OR config_key LIKE 'GOOGLE_%'
   OR config_key = 'STAFF_MAIL_SENDER_EMAIL'
ORDER BY config_key;
```

Expected: Identify whether `STORAGE_*` exists (if it points to an old/invalid bucket or key, clear it or update it via Admin UI so the new `R2_*` env vars take effect) and whether `AI_PROVIDER` / `AI_MODEL` / `AI_API_KEY_*` are present.

- [ ] **Step 2: Verify AI configuration in Admin System Settings**

If `AI_API_KEY_*` is missing or was encrypted with a different `SETTINGS_SECRET_KEY`, open `/admin` → System Settings on `https://kizunatutor-production.up.railway.app`, select provider (`GEMINI` / `OPENAI` / `CUSTOM`), model, and API key, then click **Test Connection** and **Save**.

---

### Task 2: Verify Railway Environment Variables & Live Endpoints

**Files:**
- Reference: `backend/src/main/resources/application.properties`
- Reference: `docker-entrypoint.sh`

- [ ] **Step 1: Confirm optional variables**

Decide whether any optional overrides are needed on Railway:
- `VNPAY_PAY_URL` / `VNPAY_API_URL`: keep omitted for VNPay Sandbox; set both when switching to VNPay Production.
- `R2_PRESIGNED_URL_TTL_SECONDS`: keep omitted (defaults to `900` seconds).
- `MAIL_HOST` / `MAIL_PORT`: keep omitted (defaults to `smtp-relay.brevo.com:587`; `BREVO_API_KEY` is already set for HTTPS delivery).

- [ ] **Step 2: Smoke-test external integrations after Railway deploy**

Verify after deploy:
1. **Supabase DB**: App starts cleanly and serves `/`.
2. **Cloudflare R2**: Existing avatars/materials/audio load from `kizunatutor-storage`, and uploading a new file succeeds.
3. **Brevo Email**: Trigger OTP / password reset email and confirm delivery.
4. **Google OAuth2**: Click "Sign in with Google" and confirm redirect to `/login/oauth2/code/google` succeeds.
5. **VNPay**: Initiate a tutor membership payment and confirm redirect to VNPay sandbox.
6. **AI Features**: Run AI Writing or Reading Assistant and confirm response succeeds (proving `system_configurations` AI key is valid).
