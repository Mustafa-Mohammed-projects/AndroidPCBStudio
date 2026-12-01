# AndroidPCBStudio

![Build](https://github.com/USERNAME/AndroidPCBStudio/actions/workflows/build.yml/badge.svg)
![License](https://img.shields.io/badge/license-MIT-green)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF)

تطبيق أندرويد مفتوح المصدر لرسم المخططات وتصميم لوحات PCB.

> **الحالة: 0.1.0، هيكل أولي (pre-alpha).** المحركات في `:core` مغطاة باختبارات. طبقة أندرويد تحتاج
> إلى أول بناء وتجربة على جهاز. **لا تُصنّع لوحة** قبل فحص ملفات Gerber في عارض مستقل، ومراجعة
> كل بصمة وتوزيع أرجل مقابل النشرة الفنية.

استبدل `USERNAME` باسم حسابك. لقطات الشاشة تُضاف في `docs/screenshots/` بعد تشغيل التطبيق.

## حالة الميزات

✅ منفَّذ  🟡 جزئي  ⬜ غير منفَّذ

| الميزة | الحالة | ملاحظات |
|---|---|---|
| المخطط: إضافة، أسلاك، تسميات، Grid، Undo/Redo (50)، Zoom/Pan | 🟡 | الرموز مستطيلات بأرجل؛ السحب والتدوير للمكونات فقط؛ الحذف عند رفع الإصبع بعد ضغط مطوّل |
| محرر PCB | 🟡 | تحريك البصمات (يمسح التوجيه)، توجيه تلقائي، إظهار Top/Bottom. لا يوجد رسم يدوي للمسارات |
| الطبقات المتعددة وBlind/Buried | 🟡 | مدعومة في النموذج وDRC والتصدير؛ الواجهة بطبقتين، والموجّه ينشئ vias نافذة فقط |
| Autorouter (A* وRip-up & Reroute) | ✅ | إعادة ترتيب الشبكات الفاشلة وإعادة التوجيه؛ للوحات الصغيرة |
| DRC فوري | 🟡 | Short، Clearance، العرض، الثقب، الحلقة، الحافة، الاتصال. الوسادات تُعامل كدوائر |
| Copper Pour وSilkscreen | ⬜ | |
| المكتبة | 🟡 | 246 مدخلاً (تشمل القيم × الأغلفة). أسماء الأرجل متوفرة لـ188؛ البقية مرقّمة فقط. البصمات تقريبية |
| مجسمات 3D | 🟡 | إجرائية (صندوق أو أسطوانة مع أطراف) لكل مكون؛ 10 ملفات GLB في `samples/` |
| نماذج SPICE | 🟡 | لـ117 مكوناً سلبياً ودايوداً كنص وصفي؛ لا يقرأها المحاكي بعد |
| رابط النشرة الفنية | 🟡 | رابط بحث، لا رابط ملف مباشر |
| عارض 3D | 🟡 | OpenGL ES 3.0: تدوير وتكبير. لا تحريك جانبي ولا PBR ولا ظلال ولا AR |
| المحاكي | 🟡 | MNA: R,C,L,V,I,Diode، ومنطق رقمي. الواجهة مثال RC فقط. لا ترانزستورات ولا Logic Analyzer |
| التصدير | 🟡 | Gerber (نحاس، قناع، حدود)، Excellon، BOM CSV، PnP، `.pcbproj`، GLB، STL. محرك OBJ بلا زر. لا PDF/SVG/PNG |
| المشاريع | 🟡 | إنشاء، حفظ تلقائي، فتح، نسخ، حذف، استيراد SAF. لا مزامنة GitHub ولا سجل إصدارات |
| العربية وRTL والوضع الليلي وتخطيط الأجهزة اللوحية | 🟡 | أسماء الفئات وبعض النصوص بالإنجليزية |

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

1. **New Project**، ثم من تبويب المخطط اختر **Component** ومكوناً، وانقر لوضعه.
2. **Wire**: انقر نقطة البداية (طرف رِجل) ثم النهاية.
3. في تبويب **PCB** اسحب البصمات ثم اضغط **Autoroute**.
4. من **Export** اختر `fabrication.zip`.

اللوحة مقاسها الافتراضي 100×80 مم. إبعاد إصبعين للتكبير، وسحبهما للتحريك.

## خارطة الطريق

راجع [المراحل](docs/MILESTONES.md) و[تصور الإصدار 1.0.0](docs/RELEASE_1.0.0.md).

## المساهمة والترخيص

راجع [CONTRIBUTING](CONTRIBUTING.md) و[CODE_OF_CONDUCT](CODE_OF_CONDUCT.md). الترخيص [MIT](LICENSE).
