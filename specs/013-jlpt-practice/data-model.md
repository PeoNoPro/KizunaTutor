# Data Model: FE-13 — Luyện đề JLPT

Nguồn: `database/seeds/fe13_jlpt_practice.sql` (tạo bảng, chạy lại an toàn, không xóa dữ liệu) + `database/migrations/032_practice_exam_mode_only.sql`.

```
practice_exams 1─* practice_mondai 1─* practice_questions
practice_mondai 1─* practice_groups 1─* practice_questions
practice_exams 1─* practice_files (AUDIO | IMAGE);  practice_exams.audio_file_id ─> practice_files
practice_attempts 1─* practice_attempt_answers *─1 practice_questions
```

| Bảng | Cột chính | Ràng buộc |
|---|---|---|
| `practice_exams` | `exam_id` PK, `title`≤200, `level` N1–N5, `exam_month` DATE, `source`≤300, `minutes_vocab/grammar/listening` 0–300, `status` DRAFT/PUBLISHED/HIDDEN, `audio_file_id`, `created_by`→users, `created_at/updated_at/published_at`, `version` | CHECK level/status/phút; chỉ mục `(level,status)` |
| `practice_files` | `file_id` PK, `exam_id`, `kind` AUDIO/IMAGE, `storage_key` UNIQUE, `original_name`, `content_type`, `size_bytes`>0, `created_by` | DB **không** chứa nhị phân, chỉ khóa file |
| `practice_mondai` | `mondai_id`, `exam_id`, `section` VOCAB/GRAMMAR_READING/LISTENING, `number` 1–20, `instruction`, `sort_order` | UNIQUE `(exam_id,section,number)` |
| `practice_groups` | `group_id`, `mondai_id`, `code`, `passage`, `image_file_id`, `sort_order` | UNIQUE `(mondai_id,code)` |
| `practice_questions` | `question_id`, `exam_id`, `mondai_id`, `group_id?`, `number` 1–200, `stem`, `options` JSONB (2–4 chuỗi), `correct` 1–4, `explanation`, `script`, `image_file_id?`, `audio_start_ms/end_ms` (**không dùng**), `sort_order` | UNIQUE `(mondai_id,number)`; chỉ mục `(exam_id,sort_order)` |
| `practice_attempts` | `attempt_id`, `learner_id`→users, `level`, `mode`, `exam_id?`, `sections` (CSV mã phần), `wrong_only`, `question_count`>0, `started_at`, `deadline_at?`, `submitted_at?`, `correct_count?` | `mode='EXAM'` (NOT VALID: dòng `RANDOM` cũ được giữ); chỉ mục `(learner_id,started_at DESC)` |
| `practice_attempt_answers` | PK `(attempt_id,question_id)`, `position`, `chosen` 1–4?, `flagged`, `is_correct?`, `answered_at?` | chỉ mục theo `question_id` |

## Quy tắc trạng thái

- Đề: `DRAFT → PUBLISHED ⇄ HIDDEN`. `published_at` giữ lần đăng đầu tiên. Xóa chỉ khi `DRAFT`, `published_at IS NULL`, chưa có lượt làm.
- Lượt làm: đang làm (`submitted_at` rỗng) → đã nộp (`is_correct`, `correct_count` ghi một lần trong cùng giao dịch, điều kiện `submitted_at IS NULL`).
- "Đã có học viên làm" = tồn tại `practice_attempts` của đề đó.

## Thời gian mặc định (phút) — Từ vựng / Ngữ pháp–Đọc hiểu / Nghe

N5 20/40/30 · N4 25/55/35 · N3 30/70/40 · N2 105/0/50 · N1 110/0/55 (N1/N2 gộp hai phần đầu vào Từ vựng).

## Cấu hình lưu trữ

- `app.practice.storage-dir` (mặc định `~/kizuna-data/practice-files`).
- `app.practice.media-secret` (mặc định lấy `app.jwt.secret`) để ký đường dẫn media.
- Lưu trữ qua giao diện `PracticeFileStorage` (`LocalPracticeFileStorage`, `R2PracticeFileStorage`).
