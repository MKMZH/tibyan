# تِبيان | TIBYAN

**ذكاء يفهم أموالك.** — مدير مالي شخصي لنظام Android، يعمل محليًا بالكامل.

> الحالة: إصدار مبكر `0.1.0` للاستخدام الشخصي. راجع [القيود المعروفة](docs/KNOWN_LIMITATIONS.md).

## بالعربية

تِبيان يقرأ رسائل البنوك والمحافظ (عند منح الصلاحية)، يستخرج العمليات بمحرك حتمي مختبر، ويسجلها في دفتر مالي مشفر على جهازك، ثم يحسب لك كم تستطيع أن تصرف اليوم حتى نزول الراتب.

**ما يعمل الآن**

- تحليل رسائل البنوك السعودية بالعربية والإنجليزية والأرقام العربية، دون قائمة بنوك مغلقة (يكتشف الجهات الجديدة تلقائيًا).
- تجاهل رموز التحقق (تُمسح نصوصها فورًا) والإعلانات والرسائل غير المالية.
- منع التكرار (SMS + مشاركة، إعادة الاستيراد)، ربط العمليات المعلقة بالمكتملة، ربط الاستردادات والإلغاءات بالمشتريات.
- عدم احتساب التحويل بين حساباتك أو سداد البطاقة الائتمانية أو السحب النقدي كمصروف.
- نظام ثقة: ما هو غير واضح يذهب إلى «تحتاج إلى مراجعة» ولا يُحتسب حتى تؤكده.
- التعلم من تصحيحاتك (قواعد محلية قابلة للحذف).
- دورة الراتب (مع تقديم الموعد إذا وافق الجمعة/السبت)، الميزانية اليومية، الالتزامات، الأهداف، كشف الاشتراكات، محاكي الشراء، توقع بثلاثة سيناريوهات.
- مساعد مالي يجيب من بياناتك فقط ويذكر الفترة ومصدر الأرقام.
- قاعدة بيانات مشفرة (SQLCipher) بمفتاح في Android Keystore، قفل بالبصمة/رمز الجهاز، منع لقطات الشاشة، إخفاء المبالغ، حذف كامل للبيانات.

**البناء**

```bash
# يتطلب JDK 17+ و Android SDK 35
echo "sdk.dir=/path/to/android/sdk" > local.properties
./gradlew test                 # اختبارات المحركات والتكامل
./gradlew :app:assembleRelease # يتطلب keystore.properties للتوقيع
```

التثبيت والصلاحيات: راجع [دليل المستخدم](docs/USER_GUIDE.md).

## English

TIBYAN is an offline-first personal finance manager for Android. It parses bank SMS on-device with a tested deterministic engine, books transactions into an encrypted ledger, and computes a daily spending budget until the next salary.

- **Privacy:** no servers, no cloud AI, no analytics, no ads. Internet permission exists only for a future model download.
- **Accuracy:** all money math is integer halalas in a deterministic engine; AI (planned) may interpret text but never computes figures.
- **Build:** `./gradlew test` and `./gradlew :app:assembleRelease` (JDK 17+, Android SDK 35).
- **Docs:** [Architecture](docs/ARCHITECTURE.md) · [Test report](docs/TEST_REPORT.md) · [Known limitations](docs/KNOWN_LIMITATIONS.md) · [AI models plan](docs/AI_MODELS.md) · [Privacy](docs/PRIVACY.md) · [Security](SECURITY.md)

**License:** not yet chosen by the project owner. All rights reserved until a license is added.


## الإصدارات والتحديث الإجباري

- كل إصدار يُنشر في صفحة **Releases** ومعه ملفان: `TIBYAN-<version>.apk` و`update.json` (رقم الإصدار، رابط الملف، بصمة SHA-256).
- التطبيق يفحص `releases/latest/download/update.json` عند كل فتح. إذا كان الإصدار أحدث تظهر شاشة «حدّث التطبيق الآن» ولا يمكن استخدام التطبيق قبل التحديث (حتى بدون إنترنت، بعد أن يكون قد رأى الإصدار مرة).
- النشر: `tools/release.sh owner/repo "ملاحظات"` بعد رفع رقم `versionCode`. مفتاح التوقيع لا يُرفع أبدًا ويبقى عند صاحب المشروع؛ أي إصدار بمفتاح مختلف يرفضه أندرويد.
- البناء بدون `-Ptibyan.updateRepo=...` يعطّل الفحص (للتطوير).
