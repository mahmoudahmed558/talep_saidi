# QA_PERSONAS_FIXTURES — Synthetic `QA_ONLY` Personas & Safety Guard

- **Run ID:** `QA-20261205-001`
- **Dedicated QA Database:** Docker container `taleb-qa-pg18` (`postgres:18-alpine`) on `127.0.0.1:5544`, database `taleb_qa_20261205`, user `qa_user`.
- **Dedicated QA Redis:** Docker container `taleb-qa-redis` (`redis:7-alpine`) on `127.0.0.1:6379`.
- **Owner DB Isolation Guard:** Ports `5432` (system PG) and `5433` (`.local-dev` PG) are NEVER referenced. `seed_qa_personas.sql` executes a hard `DO $$` assertion verifying `current_database() = 'taleb_qa_20261205'` before inserting a single row.
- **Synthetic Password (QA_ONLY — never production):** supplied at runtime via `QA_TEST_PASSWORD` (see `.env.qa.example`; stored in isolated QA DB as BCrypt hash only).

## Persona Roster (`48` Synthetic `QA_ONLY` Accounts)

| Persona Group | Count | Phone Pattern (`+20...`) | Email Pattern | Role / Tenant / Scope |
|---|---:|---|---|---|
| `SUPER_ADMIN_A` | 1 | `+201099000001` | `qa_20261205_admin_a@qa.local` | `SUPER_ADMIN` (Platform) |
| `TEACHER_OWNER_A` | 1 | `+201099000010` | `qa_20261205_teacher_a@qa.local` | `TEACHER` (Tenant A, slug `qa-20261205-teacher-a`, Physics) |
| `TEACHER_OWNER_B` | 1 | `+201099000020` | `qa_20261205_teacher_b@qa.local` | `TEACHER` (Tenant B, slug `qa-20261205-teacher-b`, Chemistry) |
| `MODERATOR_A_CONTENT_WRITE` | 1 | `+201099000031` | `qa_20261205_mod_a_content@qa.local` | `MODERATOR` (Tenant A, `CONTENT_WRITE` only) |
| `MODERATOR_A_VIDEO_UPLOAD` | 1 | `+201099000032` | `qa_20261205_mod_a_video@qa.local` | `MODERATOR` (Tenant A, `VIDEO_UPLOAD` only) |
| `MODERATOR_A_ESSAY_GRADE` | 1 | `+201099000033` | `qa_20261205_mod_a_essay@qa.local` | `MODERATOR` (Tenant A, `ESSAY_GRADE` only) |
| `MODERATOR_A_REPORTS_VIEW` | 1 | `+201099000034` | `qa_20261205_mod_a_reports@qa.local` | `MODERATOR` (Tenant A, `REPORTS_VIEW` only) |
| `MODERATOR_A_QUESTION_WRITE` | 1 | `+201099000035` | `qa_20261205_mod_a_question@qa.local` | `MODERATOR` (Tenant A, `QUESTION_WRITE` only) |
| `MODERATOR_A_EXAM_DRAFT` | 1 | `+201099000036` | `qa_20261205_mod_a_exam@qa.local` | `MODERATOR` (Tenant A, `EXAM_DRAFT` only) |
| `MODERATOR_A_STUDENTS_VIEW` | 1 | `+201099000037` | `qa_20261205_mod_a_students@qa.local` | `MODERATOR` (Tenant A, `STUDENTS_VIEW` only) |
| `MODERATOR_A_FULL7` | 1 | `+201099000038` | `qa_20261205_mod_a_full7@qa.local` | `MODERATOR` (Tenant A, all 7 permissions) |
| `MODERATOR_B_FULL7` | 1 | `+201099000040` | `qa_20261205_mod_b_full7@qa.local` | `MODERATOR` (Tenant B, all 7 permissions) |
| `SUPPORT_A` | 1 | `+201099000050` | `qa_20261205_support_a@qa.local` | `SUPPORT` (Students-only support) |
| `STUDENT_A01..STUDENT_A25` | 25 | `+201199000101`..`+201199000125` | `qa_20261205_student_a01..a25@qa.local` | `STUDENT` (Tenant A cohort — varied states) |
| `STUDENT_B01..STUDENT_B05` | 5 | `+201199000201`..`+201199000205` | `qa_20261205_student_b01..b05@qa.local` | `STUDENT` (Tenant B cohort — cross-tenant isolation) |
| `STUDENT_NO_ENROLL` | 1 | `+201199000301` | `qa_20261205_student_noenroll@qa.local` | `STUDENT` (Zero enrollments — free preview boundary) |
| `STUDENT_REVOKED` | 1 | `+201199000302` | `qa_20261205_student_revoked@qa.local` | `STUDENT` (For enrollment revocation tests) |
| `STUDENT_LOCKED` | 1 | `+201199000303` | `qa_20261205_student_locked@qa.local` | `STUDENT` (For account lock / Support unlock) |
| `STUDENT_SELF_DELETE` | 1 | `+201199000304` | `qa_20261205_student_delete@qa.local` | `STUDENT` (Dedicated for `D-012` self-deletion flow) |
| `STUDENT_MULTI_ATTEMPT` | 1 | `+201199000305` | `qa_20261205_student_multi@qa.local` | `STUDENT` (Dedicated for multi-attempt + manual grading) |

> **Total:** `48` synthetic `QA_ONLY` accounts covering 100% of Master Prompt §7 & `02_ROLE_JOURNEY_MATRIX.md`.
