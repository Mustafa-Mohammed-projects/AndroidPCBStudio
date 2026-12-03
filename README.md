# AndroidPCBStudio

![Build](https://github.com/USERNAME/AndroidPCBStudio/actions/workflows/build.yml/badge.svg)
![License](https://img.shields.io/badge/license-MIT-green)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF)

تطبيق أندرويد مفتوح المصدر لرسم المخططات وتصميم لوحات PCB.

> **الحالة: 0.2.0، pre-alpha.** المحركات في `:core` مغطاة باختبارات. طبقة أندرويد تحتاج
> إلى أول بناء وتجربة على جهاز؛ **واجهة Compose الجديدة (0.2.0) لم تُترجم ولم تُجرَّب في بيئة التطوير التي كتبتها** (لا يوجد Android SDK هناك)، فتوقّع أخطاء ترجمة صغيرة في `:app`. وحدة `:core` (الرسم والمكتبة والتوجيه) مُترجمة ومُختبرة (47 اختباراً). **لا تُصنّع لوحة** قبل فحص ملفات Gerber في عارض مستقل، ومراجعة
> كل بصمة وتوزيع أرجل مقابل النشرة الفنية.

استبدل `USERNAME` باسم حسابك. اللقطات في `docs/screenshots/` مولَّدة من محرك الرسم في `:core` (نفس المشاهد التي يرسمها التطبيق)، وليست من جهاز حقيقي.

| المخطط (رموز ANSI) | لوحة واقعية | وضع التصميم |
|---|---|---|
| ![](docs/screenshots/schematic.png) | ![](docs/screenshots/pcb_green.png) | ![](docs/screenshots/pcb_layout.png) |


## حالة الميزات

✅ منفَّذ  🟡 جزئي  ⬜ غير منفَّذ

| الميزة | الحالة | ملاحظات |
|---|---|---|
| المخطط: رموز ANSI حقيقية (مقاومة متعرجة، ملف، ثنائي، ترانزستور، Op-Amp...)، سلك بالسحب مع التقاط الأرجل وزاوية قائمة، تحريك المكوّن مع أسلاكه، تدوير، حذف، شبكة، Undo/Redo، Zoom/Pan | ✅ | منافذ الطاقة (+5V، GND...) تعمل كأسماء شبكات ضمنية |
| محرر PCB واقعي | 🟡 | لون القناع من الإعدادات (أخضر افتراضياً، 7 ألوان)، ذهبي/فضي، سيلك سكرين ومراجع، أجسام المكونات، Ratsnest، علامات DRC، وضع Layout. تحريك وتدوير البصمات (يمسح التوجيه). لا رسم يدوي للمسارات |
| الطبقات المتعددة وBlind/Buried | 🟡 | مدعومة في النموذج وDRC والتصدير؛ الواجهة بطبقتين، والموجّه ينشئ vias نافذة فقط |
| Autorouter (A* وRip-up & Reroute) | ✅ | إعادة ترتيب الشبكات الفاشلة وإعادة التوجيه؛ للوحات الصغيرة |
| DRC فوري | 🟡 | Short، Clearance، العرض، الثقب، الحلقة، الحافة، الاتصال. الوسادات تُعامل كدوائر |
| Copper Pour وSilkscreen | ⬜ | |
| المكتبة | 🟡 | ~413 مدخلاً برموز حقيقية (قيم × أغلفة). البصمات تقريبية؛ راجعها مقابل النشرة الفنية |
| مجسمات 3D | 🟡 | إجرائية (صندوق أو أسطوانة مع أطراف) لكل مكون؛ 10 ملفات GLB في `samples/` |
| نماذج SPICE | 🟡 | لـ117 مكوناً سلبياً ودايوداً كنص وصفي؛ لا يقرأها المحاكي بعد |
| رابط النشرة الفنية | 🟡 | رابط بحث، لا رابط ملف مباشر |
| عارض 3D | 🟡 | OpenGL ES 3.0: تدوير وتكبير. لا تحريك جانبي ولا PBR ولا ظلال ولا AR |
| المحاكي | 🟡 | MNA: R,C,L,V,I,Diode، ومنطق رقمي. الواجهة مثال RC فقط. لا ترانزستورات ولا Logic Analyzer |
| التصدير | 🟡 | Gerber (R للوسادات المربعة)، Excellon، BOM، PnP، `.pcbproj`، GLB، STL، SVG للمخطط وللوحة. لا PDF/PNG |
| المشاريع | 🟡 | تسمية عند الإنشاء، إعادة تسمية، نسخ، حذف، استيراد، حفظ تلقائي. الاسم يُطبع على اللوحة. لا مزامنة GitHub |
| الخط والواجهة | 🟡 | خط Cairo اختياري: ضع `cairo_regular.ttf` و`cairo_bold.ttf` في `app/src/main/res/font/` (لم يُرفقا لتعذر التنزيل)؛ بدونهما يُستخدم خط النظام. أيقونات مخصصة، عربي/إنجليزي، RTL، وضع ليلي |

## البنية

```
core/   Kotlin صرف: domain/ و engine/ (autorouter, drc, gerber, spice, schematic, pcb, render3d, library) و utils/
app/    أندرويد: data/ و di/ و domain/repository و presentation/ و utils/
```

فصلنا `:core` عن `app/` لتُختبر المحركات دون Android SDK. ولا توجد طبقة `remote/` بعد.
رسم المحررات بـ Compose Canvas دون ViewBinding، والعرض ثلاثي الأبعاد بـ OpenGL ES مباشرة دون Filament أو SceneView.

## المتطلبات والتشغيل

- Android Studio حديث يدعم AGP 8.13، وJDK 17، وAndroid SDK 35
- جهاز Android 7.0 (API 24) أو أحدث

```bash
git clone https://github.com/USERNAME/AndroidPCBStudio.git
```

افتح المجلد في Android Studio، وانتظر المزامنة، ثم اضغط Run. من الطرفية:

```bash
./gradlew :core:test :core:koverVerify   # اختبارات المحركات وحد التغطية 60%
./gradlew :app:assembleDebug
```

## الاستخدام السريع

1. **New Project** وأدخل اسم المشروع، ثم من تبويب المخطط اختر **Component** ومكوناً، وانقر لوضعه.
2. **Wire**: اسحب من رِجل إلى أخرى؛ يُرسم سلك بزاوية قائمة ويلتقط الأرجل.
3. في تبويب **PCB** اسحب البصمات ثم اضغط **Autoroute**.
4. من **Export** اختر `fabrication.zip`.

اللوحة مقاسها الافتراضي 100×80 مم. إبعاد إصبعين للتكبير، وسحبهما للتحريك.

## خارطة الطريق

راجع [المراحل](docs/MILESTONES.md) و[تصور الإصدار 1.0.0](docs/RELEASE_1.0.0.md).

## المساهمة والترخيص

راجع [CONTRIBUTING](CONTRIBUTING.md) و[CODE_OF_CONDUCT](CODE_OF_CONDUCT.md). الترخيص [MIT](LICENSE).
