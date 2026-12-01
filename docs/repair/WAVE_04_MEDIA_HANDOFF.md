# WAVE 04 HANDOFF — منظومة الفيديو والملفات والصور ودروس القراءة والنشر المباشر (`ISS-05B`, `ISS-08`, `ISS-11.3`, `ISS-11.2`)

- **التاريخ:** `2026-12-01`
- **Commit الكود والاختبارات:** `33ae629` (`feat(wave-04): real local video upload/HTTP 206 Range streaming, multipart PDF, avatars/covers/restricted images, reading lessons & owner direct publish (ISS-05B, ISS-08, ISS-11.2, ISS-11.3)`)
- **البنود المغلقة:** `ISS-05B`, `ISS-08`, `ISS-11.3`, `ISS-11.2` -> **`VERIFIED`** (`14 / 18` بندًا مُغلقًا إجمالًا)
- **الهجرة المضافة:** `src/main/resources/db/migration/V018__media_images_and_lesson_delivery.sql` (مُتحقق منها على PostgreSQL 18.6 حقيقي)

---

## 1. ملخص ما تم تنفيذه

### A. منظومة الفيديو الفعلية محليًا وإنتاجيًا (`ISS-05B` / `#5B` & `#11.1`)
1. **مزوّد الفيديو المحلي الحقيقي (`LocalVideoProvider` + `VideoContainerInspector` + `LocalVideoStreamingService` + `PublicMediaController`):**
   - تخزين الملفات الثنائية خارج `public web root` (`app.video.local-storage-path=./data/videos`) بأسماء UUID مع حماية كاملة من `path traversal`.
   - فحص ثنائي فعلي بدون اعتماد على امتداد الاسم: التحقق من حاويات **MP4** (`ftyp` + `moov/mvhd` v0/v1 لاستخراج المدة + `stsd` لاستخراج `codec`) و**WebM** (`0x1A45DFA3` EBML + `webm` DocType).
   - إزالة `mock-cdn.local` و`mock-video.local` نهائيًا من روابط البث واستبدالها برابط Backend حقيقي قابل للتهيئة (`app.video.local-base-url`) وموقّع بـ HMAC-SHA256 قصير الصلاحية مع دعم إبطال الجلسات.
   - تنفيذ بث **RFC 9110 `HTTP 206 Partial Content`** (`Accept-Ranges: bytes`, `Content-Range`, `416 Range Not Satisfiable`) عبر `RandomAccessFile` لتمكين التقديم والتأخير السلس في المتصفح.
   - إدارة دورة الحياة الصريحة (`UPLOADING`, `PROCESSING`, `READY`, `FAILED`, `CANCELED`, `ARCHIVED`):
     - الرفع التالف أو المزيف يُسجَّل فورًا `FAILED` في معاملة مستقلة (`REQUIRES_NEW`) ولا يصبح `READY` أبدًا.
     - إعادة المحاولة (`POST /api/v1/teacher/videos/{assetId}/retry-upload`) تُعيد استخدام نفس سجل `video_assets` دون مضاعفة السجلات.
     - إلغاء الرفع (`POST /api/v1/teacher/videos/{assetId}/cancel-upload`) ينقل الأصل إلى `CANCELED` وينظّف الملف المؤقت.
     - معاينة الأستاذ/المعاون (`POST /api/v1/teacher/videos/{assetId}/preview-playback`) لملفات `READY`.
   - استمرار دعم **Bunny Stream** (رفع مباشر عبر `TUS` ببيانات مؤقتة دون كشف المفتاح الرئيسي، والتحقق من توقيع Webhook ومعالجة التكرار Idempotently عبر `VideoWebhookApiIntegrationTest`).
2. **مكتبة الفيديو المستقلة (`/teacher/videos` و`/moderator/videos`):**
   - إنشاء المكوّن المشترك `VideoLibraryWorkspace.tsx` (السحب والإفلات + اختيار الملف + فحص الصيغة + مدة تقريبية من المتصفح للعرض فقط مع توضيح أن الخادم هو المرجع + شريط تقدم فعلي للبايتات عبر `XMLHttpRequest.upload.onprogress` + إلغاء + إعادة محاولة لنفس الأصل + معاينة فيديو داخل نافذة منبثقة).
   - المعاون الحامل لصلاحية `VIDEO_UPLOAD` وحدها يرفع ويعاين الفيديوهات دون الحاجة لـ `CONTENT_WRITE`، ويبقى محجوبًا خادميًا عن ربط الدروس أو النشر (`403`).

### B. رفع PDF حقيقي للملازم (`ISS-05B` — القسم B)
- استبدال حقل `fileKey` النصي اليدوي في `CourseBuilderPage` برافع **Multipart PDF** فعلي (`POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/attachments/upload`).
- التحقق خادميًا من: عدم فراغ الملف، حد الحجم (`app.attachment.max-size-bytes`)، توقيع `%PDF-`، وجود `%%EOF` في الذيل، رفض أسماء `path traversal` (`400 GEN-002`)، وتوليد `fileKey` خاص (`attachments/{teacherId}/{courseId}/{lessonId}/{uuid}.pdf`) في `PrivateAttachmentStorage` مع تنزيل حصري عبر تذاكر موقّعة قصيرة الصلاحية (`POST .../attachments/{attachmentId}/ticket`).

### C. الصور الشخصية والأغلفة والصور المصغرة وصور الأسئلة المقيّدة (`ISS-08` & `#11.7`)
1. **خدمة الصور الآمنة (`MediaImageStorageService` + `FileSystemMediaImageStorageService`):**
   - فحص `magic bytes` لـ `JPEG` و`PNG` و`WebP` فقط؛ **رفض صريح لـ `SVG`** (`400 MED-010`) سواء بنوع MIME `image/svg+xml` أو مقنّعًا كـ `image/png`.
   - حد الحجم (`5MB`) والأبعاد (`4096×4096`)، وإعادة ترميز `JPEG`/`PNG` عبر `ImageIO` لإزالة **100% من بيانات EXIF/GPS/XMP** (مع تجريد مقاطع EXIF/XMP من WebP).
   - فصل كامل بين المسار العام (`GET /api/v1/public/media/images/{avatars|course-covers|lesson-thumbnails}/{ownerId}/{file}`) والمسار المقيّد لصور الأسئلة (`GET /api/v1/public/media/restricted/questions/{teacherId}/{file}?expires=...&sig=...`).
2. **الصور الشخصية (`POST/DELETE /api/v1/account/avatar`):**
   - مسموحة حصريًا للأدوار الأربع: `STUDENT`, `TEACHER`, `MODERATOR`, `SUPPORT`.
   - **محظورة على `SUPER_ADMIN` في الـ Backend (`403`) والواجهة (`ProfilePage`)**.
   - إتاحة رفع صورة الأستاذ مباشرة داخل «إعدادات الديوان» (`/teacher/settings`) وكذلك `/profile`، وعرضها في «أهل العلم» وبطاقة الأستاذ.
3. **صور المقررات والدروس والأسئلة + موحّد الروابط (`frontend/src/lib/media.ts`):**
   - `POST /api/v1/teacher/courses/{courseId}/cover` و`POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/thumbnail` و`POST /api/v1/teacher/questions/images`.
   - منع ربط `private/questions/{otherTeacherId}/...` عبر مستأجر آخر في `QuestionBankService` (`403 SEC-003`).
   - موحّد `resolveMediaUrl` واحد في الواجهة يبني الروابط من `API_BASE_URL` (يعمل على نفس الـ origin أو origins مختلفة)، ويمنع تسريب مفاتيح `private/` غير الموقّعة للـ DOM، ويوفر `fallback` تراثي عند الغياب أو الخطأ.

### D. ADR مختصر — نمط تقديم الدرس `LessonDeliveryType` (`ISS-11.3`)
- **السياق:** كان `CatalogLessonService.requireReadyVideoAsset` يشترط وجود `videoAssetId` بحالة `READY` لكل درس، ما منع نشر «دروس القراءة والملازم» رغم وجود شاشة طالب مخصّصة لها.
- **القرار:** إضافة العمود `lessons.delivery_type VARCHAR(20) NOT NULL DEFAULT 'VIDEO'` (`CHECK IN ('VIDEO','READING','MIXED')`) والعمود `lessons.content_text TEXT` في هجرة `V018`:
  - `VIDEO`: يشترط فيديو مرتبطًا بحالة `READY`؛ ويخضع إتمامه لشرط مشاهدة **60%** في `LessonProgress`.
  - `READING`: يشترط `contentText` غير فارغ أو مرفقًا صالحًا واحدًا على الأقل؛ لا يشترط فيديو، وتُمرّر `durationSec = null` إلى `LessonProgress` فيكتمل الدرس فور تأكيد القراءة (`markCompleted=true` -> `100% COMPLETED`) دون شرط 60%.
  - `MIXED`: يشترط توفر متطلبات `VIDEO` و`READING` معًا.
  - **ضابط الأمان الموحّد:** أي فيديو مرفق حالته غير `READY` (`UPLOADING`/`PROCESSING`/`FAILED`/`CANCELED`) يمنع اعتماد أو نشر الدرس في **جميع** الأنماط (`409 CAT-012`) حتى يكتمل أو يُفك ارتباطه.
- **العواقب:** توافق 100% للخلف مع جميع الدروس القائمة (`DEFAULT 'VIDEO'`) دون كسر أي اختبار أو بيانات سابقة.

### E. النشر المباشر للأستاذ المالك مع الحفاظ على مسار المراجعة والتدقيق (`ISS-11.2`)
- إضافة نقاط `@TeacherOnly`:
  - `POST /api/v1/teacher/courses/{courseId}/direct-publish`
  - `POST /api/v1/teacher/courses/{courseId}/lessons/{lessonId}/direct-publish`
  - `POST /api/v1/teacher/learning-paths/{id}/direct-publish`
- تنفّذ الانتقالات القانونية (`SUBMIT -> APPROVE -> PUBLISH`) ذريًا للأستاذ المالك بعد استيفاء كافة شروط المحتوى والوسائط، مع تسجيل كافة أحداث `content_reviews` و`audit_log` كاملة دون حذف أو تجاوز أي تاريخ مراجعة.
- بقاء نقاط `/publish` الأصلية متوافقة تمامًا مع فصل `CAT-006`، وبقاء `MODERATOR` مقيّدًا بـ `DRAFT` + `submit` -> `PENDING_REVIEW` فقط (`403` على أي `direct-publish`/`approve`/`publish`/`archive`).

---

## 2. توثيق المزودين والإعدادات (`Provider & Config Docs`)

| المفتاح في `application.yml` | متغير البيئة | القيمة الافتراضية | الوصف |
| :--- | :--- | :--- | :--- |
| `app.video.provider` | `VIDEO_PROVIDER` | `local` *(وفي الاختبارات `mock` عبر `src/test/resources/config/application.yml`)* | اختيار مزوّد الفيديو: `local` للتشغيل المحلي الفعلي، `bunny` للإنتاج، `mock` للاختبارات المعزولة. |
| `app.video.local-base-url` | `VIDEO_LOCAL_BASE_URL` | `http://localhost:8080` | عنوان الـ Backend المرجعي لبناء روابط الرفع المباشر (`PUT`) والبث (`HTTP 206 Range`). |
| `app.video.local-storage-path` | `VIDEO_LOCAL_STORAGE_PATH` | `./data/videos` | مجلد تخزين ملفات الفيديو خارج `public web root`. |
| `app.video.local-max-size-bytes` | `VIDEO_LOCAL_MAX_SIZE_BYTES` | `1073741824` (1 GB) | الحد الأقصى لحجم ملف الفيديو المرفوع محليًا. |
| `app.video.local-hmac-secret` | `VIDEO_LOCAL_HMAC_SECRET` | `local-dev-video-hmac-secret-change-me-in-production-32bytes` | مفتاح توقيع تذاكر الرفع والبث المحلي. |
| `app.media.storage-path` | `MEDIA_STORAGE_PATH` | `./data/media` | مجلد تخزين الصور المعزول (`public/` و`private/questions/`). |
| `app.media.max-image-size-bytes` | `MEDIA_MAX_IMAGE_SIZE_BYTES` | `5242880` (5 MB) | الحد الأقصى لحجم الصورة الواحدة. |
| `app.media.max-image-dimension` | `MEDIA_MAX_IMAGE_DIMENSION` | `4096` | الحد الأقصى لأبعاد الصورة بالبكسل لمنع هجمات `image bomb`. |
| `app.media.restricted-image-ttl-minutes` | `MEDIA_RESTRICTED_IMAGE_TTL_MINUTES` | `60` | مدة صلاحية التوقيع المؤقت لصور الأسئلة المقيّدة. |
| `spring.servlet.multipart.max-file-size` | — | `1024MB` | السماح باستقبال طلبات الرفع الكبيرة المتدفقة. |

> **ملاحظة بيئة التطوير:** عند تشغيل `LocalVideoProvider` محليًا لا يوجد محرك `transcoding/HLS` خارجي؛ يتم التحقق من حاوية MP4/WebM الأصلية وتخزينها وبثها مباشرةً بـ `HTTP 206 Partial Content`، بينما يعتمد الإنتاج على `VIDEO_PROVIDER=bunny` عبر TUS وWebhooks.

---

## 3. أخطاء وثغرات تم اكتشافها وإصلاحها أثناء التحقق
1. **`LocalVideoProvider.storeUploadedBinary`:** كان يستدعي `deleteStoredBinary(providerVideoId)` الذي يحذف `.uploading.tmp` قبل `Files.move(tempFile, finalPath)` مما تسبب في `502` عند الرفع الفعلي؛ تم إصلاحه بحذف ملفات `.mp4`/`.webm` السابقة فقط دون لمس الملف المؤقت.
2. **ثغرة `Cross-Tenant IDOR` في `QuestionBankService`:** اكتشف اختبار القبول إمكانية إرسال `private/questions/{teacherA_id}/...` في طلب إنشاء/تعديل سؤال من قِبل `Teacher B`؛ تم إغلاقها خادميًا عبر `validateQuestionImageKeyOwnership` (`403 SEC-003`).
3. **عزل صور الأسئلة في التصحيح المقالي (`ManualGradingService`):** تم حقن `MediaImageStorageService` لتحويل `questionImageKey` إلى الرابط الموقّع في شاشة التصحيح المقالي بدل إرجاع المفتاح الخام.

---

## 4. نتائج بوابات التحقق (Verification Gates)

| البوابة | الأمر المُنفَّذ فعليًا | النتيجة |
| :--- | :--- | :---: |
| **Frontend Typecheck** | `npm run typecheck` (`tsc --noEmit`) | **PASS (Exit 0)** |
| **Frontend Vitest Suite** | `npm test` (`vitest run`) | **65 / 65 PASS** (12 ملف اختبار — تشمل `wave4-media-and-uploads.test.tsx` وجميع الموجات السابقة) |
| **Frontend Production Build** | `npm run build` (`vite build`) | **PASS (Exit 0)** (`index` bundle `497.89 kB`) |
| **Backend Wave 04 E2E + Regression + Security + ArchUnit** | `.\mvnw.cmd test "-Dtest=Wave04MediaStorageAndWorkflowIntegrationTest,ArchitectureRulesTest,DatabaseDesignSpecTest,CrossTenantMatrixIntegrationTest,CatalogLessonAndWorkflowApiIntegrationTest,CatalogLearningPathApiIntegrationTest,MediaVideoPhaseSevenIntegrationTest,VideoUploadApiIntegrationTest,VideoWebhookApiIntegrationTest,VideoProviderContractTest,VideoProviderConfigTest,SignedPlaybackAuthorizationApiIntegrationTest"` | **168 / 168 PASS** (`0 failures, 0 errors, 0 skipped`) على PostgreSQL 18.6 حقيقي |

---

## 5. حدود الأمان والملفات المحمية
- لم يُمس `run-local.ps1` أو `src/main/resources/application-local.yml`.
- لم تُعدّل أي هجرة سابقة (`V001..V017`) ولم تُصفّر قاعدة البيانات المحلية.
- لم تُكشف أي مفاتيح سرية أو PII غير مقنّع في الـ Logs أو الاستجابات.

---

## 6. جاهزية الموجة التالية (`Wave 05`)
- **البند المستهدف في `Wave 05` (`PROMPT_05_ASSESSMENTS_EXAMS_HOMEWORK_AND_GRADING.md`):** `ISS-07A-2` (إعادة هندسة بندر الامتحانات والواجبات: فصل `ResultTimingPolicy` / `AnswerRevealPolicy` / `ScoreAggregationPolicy`، معالج الإنشاء من 3 خطوات، اختيار متعدد مفلتر للأسئلة، ربط الواجب من بطاقة الحصة، تعديل المسودات، وتجميع محاولات الطالب في التقارير وكشف الدرجات).
