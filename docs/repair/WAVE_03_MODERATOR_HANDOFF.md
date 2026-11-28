# WAVE 03 HANDOFF — Complete 7-Permission Moderator Experience (`ISS-09B`)

- **التاريخ:** `2026-11-28`
- **Commit الكود والاختبارات:** `ee8f4ca` (`feat(wave-03): complete 7-permission Moderator workspace, live scope refresh, and RBAC matrix tests (ISS-09B)`)
- **البند المغلق:** `ISS-09B` -> **`VERIFIED`**

---

## 1. ملخص ما تم تنفيذه

1. **مصفوفة المسارات الكاملة لمفاتيح الصلاحيات السبعة في ديوان المعاون (`/moderator/*`):**
   - `CONTENT_WRITE`: `/moderator/content` + `/moderator/content/:courseId/builder` + `/moderator/paths` (مسودات + إرسال للمراجعة فقط؛ بدون اعتماد/نشر/أرشفة).
   - `VIDEO_UPLOAD`: `/moderator/videos` — مكتبة فيديوهات وطلب تذاكر الرفع المباشر مستقلة بالكامل وتعمل **حتى دون صلاحية `CONTENT_WRITE`**.
   - `QUESTION_WRITE`: `/moderator/questions` — مسار مستقل لخزانة الأسئلة.
   - `EXAM_DRAFT`: `/moderator/exams` — مسار مستقل لمسودات اللجان والتكليفات (مع إبقاء `/moderator/assessments` كـ alias متوافق للخلف).
   - `ESSAY_GRADE`: `/moderator/grading` و`/moderator/grading/:attemptId` (تصحيح المقالي فقط؛ مع بقاء `adjustScore` مقصورًا على `TEACHER`).
   - `STUDENTS_VIEW`: `/moderator/students` — **عرض للقراءة فقط** لكشف الطلبة بأرقام مقنّعة، مع إخفاء عمود وأزرار الإيقاف/التفعيل/الإلغاء تمامًا عن المعاون.
   - `REPORTS_VIEW`: `/moderator/reports` — **عرض للقراءة فقط** لميزان الفصل وتحليل الأسئلة ودرجات الطلبة، ويعمل **حتى لو كان المعاون يملك `REPORTS_VIEW` وحدها بدون `EXAM_DRAFT`**.
2. **القائمة الجانبية الديناميكية ولوحة المعاون غير الفارغة:**
   - تحديث `ModeratorLayout` لعرض الروابط المطابقة للصلاحيات الحية فقط.
   - تطوير `ModeratorDashboardPage`: بطاقات الصلاحيات السبعة قابلة للنقر للانتقال المباشر، أزرار وصول سريع لكل قسم ممنوح، رسالة إرشادية واضحة عند وجود `0` صلاحيات، وزر يدوي **«تحديث الصلاحيات»**.
3. **التحديث الحي للصلاحيات بدون Polling سريع:**
   - إضافة `refreshPermissions(force?: boolean)` في `AuthContext.tsx` لاستدعاء `GET /api/v1/teacher/scope` تلقائيًا عند `window focus` و`document visibilitychange (visible)` وعند استلام `403` بكود `TEN-009` أو `SEC-002` من `http.ts`.
4. **تشديد وضبط صلاحيات الباك-إند:**
   - السماح لـ `REPORTS_VIEW` بقراءة قائمة الامتحانات في `TeacherAssessmentController.listAssessments` و`AssessmentManagementService.listAssessments` (قراءة فقط؛ الإنشاء والتعديل مقصوران على `EXAM_DRAFT`).
   - تشديد `TeacherVideoUploadController.listVideos/getVideo` و`MediaUploadService.listTeacherVideos/getTeacherVideo` لاشتراط `VIDEO_UPLOAD` أو `CONTENT_WRITE` بدل الاكتفاء بـ `canAccessCurrentSpace()`.

---

## 2. مصفوفة الصلاحيات الكاملة (`Route -> UI Actions -> API Endpoints -> Backend Authorities`)

| Permission Key | Moderator Route | UI Actions Allowed | UI Actions Hidden (Owner-Only) | API Endpoints | Backend Authority |
| :--- | :--- | :--- | :--- | :--- | :--- |
| *(None / Base)* | `/moderator/dashboard` | عرض مصفوفة الصلاحيات السبعة، الإرشاد عند `0` صلاحيات، زر «تحديث الصلاحيات» | كل إجراءات الإدارة والنشر | `GET /api/v1/teacher/scope`, `GET /api/v1/teacher/dashboard` | `hasAnyRole('TEACHER','MODERATOR') and @scope.canAccessCurrentSpace()` |
| `CONTENT_WRITE` | `/moderator/content`, `/moderator/content/:courseId/builder`, `/moderator/paths` | إنشاء/تعديل مسودات المقررات والأبواب والحصص والمسارات وإرسالها للمراجعة | Approve / Reject / Publish / Archive / Restore / Delete | `GET/POST/PUT /api/v1/teacher/courses/**`, `.../submit`, `GET/POST/PUT /api/v1/teacher/learning-paths/**` | `@scope.canManageCurrentSpace('CONTENT_WRITE')` (Publish/Approve/Archive -> `hasRole('TEACHER')`) |
| `VIDEO_UPLOAD` | `/moderator/videos` | استعراض مكتبة الفيديوهات وطلب تذكرة رفع مباشر (`MED-003`) حتى بدون `CONTENT_WRITE` | ربط/نشر الدروس أو الحذف | `GET /api/v1/teacher/videos`, `GET /api/v1/teacher/videos/{id}`, `POST /api/v1/teacher/videos/uploads` | `GET`: `VIDEO_UPLOAD` or `CONTENT_WRITE`; `POST /uploads`: `VIDEO_UPLOAD` |
| `QUESTION_WRITE` | `/moderator/questions` | إنشاء/تعديل/أرشفة/استعادة الأسئلة في خزانة الأسئلة | أي إجراءات نشر أو إدارة فريق | `GET/POST/PUT/PATCH /api/v1/teacher/questions/**` | `@scope.canManageCurrentSpace('QUESTION_WRITE')` |
| `EXAM_DRAFT` | `/moderator/exams` (+ alias `/moderator/assessments`) | إنشاء مسودات الامتحانات والواجبات وتجميع الأسئلة وإرسالها للمراجعة | Approve / Reject / Publish / Archive / Release Results | `GET/POST/PUT /api/v1/teacher/assessments/**`, `.../submit-review` | `POST/PUT`: `EXAM_DRAFT`; `GET /assessments`: `EXAM_DRAFT` or `REPORTS_VIEW`; Publish/Release -> `hasRole('TEACHER')` |
| `ESSAY_GRADE` | `/moderator/grading`, `/moderator/grading/:attemptId` | عرض طابور المقالي وتصحيح إجابات المقاليات | `adjustScore` بعد التصحيح، `releaseResults` | `GET /api/v1/teacher/grading/queue`, `GET /api/v1/teacher/grading/attempts/{id}`, `POST .../grade-essays` | `@scope.canManageCurrentSpace('ESSAY_GRADE')` (`adjustScore` -> `hasRole('TEACHER')`) |
| `STUDENTS_VIEW` | `/moderator/students` | البحث وتصفية كشف الطلبة بأرقام مقنّعة (قراءة فقط) | Manual Enroll / Suspend / Reactivate / Revoke / Expiration | `GET /api/v1/teacher/enrollments` | `GET`: `@scope.canManageCurrentSpace('STUDENTS_VIEW')`; Mutations -> `hasRole('TEACHER')` |
| `REPORTS_VIEW` | `/moderator/reports` | اختيار اللجنة وعرض الملخص وتحليل الأسئلة ودرجات الطلبة (قراءة فقط) | تعديل الدرجات أو نشر النتائج أو إنشاء امتحانات | `GET /api/v1/teacher/assessments`, `GET /api/v1/teacher/grading/reports/exams/{id}/(summary\|questions-analytics\|students)` | `EXAM_DRAFT` or `REPORTS_VIEW` for list; `REPORTS_VIEW` for reports |

---

## 3. الملفات المعدّلة والمضافة

### Backend
- `src/main/java/com/elsaidi/TalebSaidi/assessment/api/TeacherAssessmentController.java`
- `src/main/java/com/elsaidi/TalebSaidi/assessment/application/AssessmentManagementService.java`
- `src/main/java/com/elsaidi/TalebSaidi/media/api/TeacherVideoUploadController.java`
- `src/main/java/com/elsaidi/TalebSaidi/media/application/MediaUploadService.java`
- `src/test/java/com/elsaidi/TalebSaidi/quality/Wave03ModeratorPermissionMatrixIntegrationTest.java` *(جديد)*

### Frontend
- `frontend/src/api/http.ts`
- `frontend/src/auth/AuthContext.tsx`
- `frontend/src/constants/saidi-dictionary.ts`
- `frontend/src/layouts/Layouts.tsx`
- `frontend/src/App.tsx`
- `frontend/src/pages/moderator/ModeratorPages.tsx`
- `frontend/src/pages/teacher/TeacherContentPages.tsx`
- `frontend/src/pages/teacher/TeacherOpsPages.tsx`
- `frontend/src/pages/teacher/TeacherReviewAndExamsPages.tsx`
- `frontend/src/test/wave3-moderator-matrix.test.tsx` *(جديد)*

---

## 4. نتائج بوابات التحقق (Verification Gates)

| البوابة | الأمر | النتيجة |
| :--- | :--- | :---: |
| **Frontend Typecheck** | `npm run typecheck` (`tsc --noEmit`) | **PASS (Exit 0)** |
| **Frontend Unit & UI Matrix** | `npm test` (`vitest run`) | **60 / 60 PASS** (11 ملف اختبار — تشمل `wave3-moderator-matrix.test.tsx` + جميع الموجات السابقة) |
| **Frontend Production Build** | `npm run build` (`vite build`) | **PASS (Exit 0)** |
| **Backend 7-Permission Matrix** | `.\mvnw.cmd test "-Dtest=Wave03ModeratorPermissionMatrixIntegrationTest"` | **1 / 1 PASS** (PostgreSQL 18.6 حقيقي: 7 معاونين بصلاحية منفردة + معاون بالسبع كاملة + حجب إجراءات المالك + عزل المستأجرين + سحب وإعادة منح الصلاحيات حيًا) |
| **Backend Security & ArchUnit** | `ArchitectureRulesTest`, `CrossTenantMatrixIntegrationTest`, `VideoUploadApiIntegrationTest`, `TeacherEnrollmentManagementApiIntegrationTest` | **121 / 121 PASS** |
| **إجمالي بوابة الباك-إند** | المجموع | **122 / 122 PASS (0 failures, 0 errors)** |

---

## 5. حدود الأمان والملفات المحمية
- لم يُمس `run-local.ps1` أو `src/main/resources/application-local.yml`.
- لم تُعدّل أي هجرة قديمة (`V001..V017`) ولم تُصفّر قاعدة البيانات المحلية.
- لم تُمنح أي صلاحية مالك (`publish`, `approve`, `archive`, `release-results`, `adjustScore`, `activation-batches`, `team`, `enrollment mutations`) لـ `MODERATOR`.

---

## 6. جاهزية الموجة التالية (`Wave 04`)
- **البنود المستهدفة في `Wave 04` (`PROMPT_04_MEDIA_UPLOAD_STORAGE_AND_IMAGES.md`):** `ISS-05B` (الرفع الفعلي للفيديو والملازم وبث `HTTP 206 Range` محليًا)، `ISS-08` (صور الحسابات والأغلفة)، `ISS-11.3` (دروس القراءة والملازم بلا فيديو)، `ISS-11.2` (النشر المباشر للأستاذ المالك).
