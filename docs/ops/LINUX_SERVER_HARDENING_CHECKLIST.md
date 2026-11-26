# قائمة التحقق وتحصين خادم Linux (Linux Server Hardening — `OPS-011`)

## 1. ملخص سطح الهجوم المسموح والمحظور
| المنفذ | البروتوكول | الحالة الخارجية | التبرير والضبط |
|---|---|---|---|
| `80/tcp` | HTTP | مفتوح للعامة (أو نطاقات Cloudflare فقط) | إعادة توجيه فورية `301` إلى `HTTPS` فقط |
| `443/tcp` | HTTPS | مفتوح للعامة (أو نطاقات Cloudflare فقط) | إنهاء TLS 1.2/1.3 عبر Nginx مع شهادة Origin Strict |
| `22/tcp` | SSH | مقيد بـ `ADMIN_SSH_CIDR` فقط | مفاتيح `Ed25519` فقط؛ `PermitRootLogin no`؛ `PasswordAuthentication no`؛ محمي بـ `Fail2ban` |
| `5432/tcp` | PostgreSQL 18 | **مغلق تماماً خارجياً** | معزول داخل شبكة Docker الداخلية `internal_net: true` |
| `6379/tcp` | Redis 7 | **مغلق تماماً خارجياً** | معزول داخل `internal_net` ومحمي بـ `--requirepass` |
| `8080/tcp` | Spring Boot | **مغلق تماماً خارجياً** | لا يُخاطَب إلا من حاوية `nginx` عبر `upstream app` |
| `9090 / 9093 / 3001` | Prometheus / Grafana | **مقيد على `127.0.0.1` فقط** | يُفتح للمناوب حصراً عبر نفق SSH آمن (`ssh -L 3001:127.0.0.1:3001`) |

## 2. خطوات التنفيذ المؤتمتة
يُشغّل السكربت [`ops/scripts/harden-ubuntu-host.sh`](../../ops/scripts/harden-ubuntu-host.sh) عند تهيئة أي خادم `Staging` أو `Production` جديد:
```bash
sudo ADMIN_SSH_CIDR="<YOUR_STATIC_IP>/32" ./ops/scripts/harden-ubuntu-host.sh
```

## 3. قائمة التحقق وفحص المنافذ قبل الإطلاق (Hardening Verification Checklist)
- [x] لا يوجد تسجيل دخول بكلمة مرور أو بحساب `root` عبر SSH (`/etc/ssh/sshd_config.d/99-taleb-saidi-hardening.conf`).
- [x] جدار الحماية `UFW` مفعل بوضع `deny incoming` افتراضياً.
- [x] ملف `.env` بصلاحيات `0600` ومجلد النسخ الاحتياطية `/var/backups/lms` بصلاحيات `0700`.
- [x] حاوية Spring Boot تعمل بالمستخدم غير الجذري `10001:10001` (`appuser`) وحاوية الواجهة بـ `101`.
- [x] التحقق الخارجي بأمر `nmap -Pn -p 1-10000 <SERVER_IP>` يؤكد عدم ظهور `5432`, `6379`, `8080`, `9090`, أو `3001`.
