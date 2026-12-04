# صيغة ملف العنصر (`.pcbcomp`) / Component file format

ملف JSON واحد يصف العنصر بكامله: الرمز في المخطط، البصمة على اللوحة، المجسم ثلاثي الأبعاد، الفئة ونموذج SPICE.
يُستورد من **الإعدادات ← عناصري ← استيراد ملف عنصر**، فيظهر في المكتبة (في فئة موجودة أو فئة جديدة) ويبقى بعد إغلاق التطبيق.
A single JSON file describes a part completely. Import it from **Settings → My components**.

أمثلة جاهزة: `samples/components/hc-sr04.pcbcomp` (فئة جديدة + مجسم OBJ) و`samples/components/mcp6002.pcbcomp` (بصمة جاهزة).

## الهيكل

```json
{
  "format": "pcbstudio-component",
  "version": 1,
  "components": [ { ...عنصر... }, { ...عنصر... } ]
}
```

يمكن أيضاً وضع حقول عنصر واحد في المستوى الأعلى دون `components`.

## حقول العنصر

| الحقل | مطلوب | الوصف |
|---|---|---|
| `name` | نعم | الاسم (1–60 حرفاً). تُكتب بداية الاسم على الشريحة في المجسم. |
| `id` | لا | معرّف. يُحوَّل إلى `user-<slug>`؛ إعادة استيراد نفس المعرّف تستبدل العنصر. الافتراضي من الاسم. |
| `value` | لا | القيمة الافتراضية (مثل `10k`). |
| `category` | لا | اسم فئة موجودة (`Resistor`, `Capacitor`, `IC`, `Sensor`, `Connector`, `Module` …) أو **أي نص آخر لإنشاء فئة جديدة**. |
| `refPrefix` | لا | بادئة الرمز: 1–4 أحرف (`U`, `R`, `J`…). الافتراضي حسب الفئة. |
| `datasheet` | لا | رابط `http(s)` فقط. |
| `spice` | لا | نص نموذج SPICE. |
| `symbol` | لا | الرمز، انظر أدناه. |
| `footprint` | لا | البصمة: اسم جاهز أو تعريف كامل. |
| `model3d` | لا | المجسم ثلاثي الأبعاد. |

## `symbol`

```json
"symbol": {
  "kind": "box",
  "pins": [
    { "number": "1", "name": "VCC", "side": "left" },
    { "number": "2", "name": "OUT", "side": "right" }
  ]
}
```

* `kind`: `box` (الافتراضي، مستطيل بأرجل على الجوانب) أو رمز ANSI جاهز: `res`, `pot`, `cap`, `cap_polar`, `ind`, `dio`, `zener`, `schottky`, `led`, `npn`, `pnp`, `nmos`, `pmos`, `opamp`, `xtal`, `fuse`, `push`, `spdt`, `xfmr`, `buzzer`, `motor_s`, `ldr`, `opto_s`, `battery`, `header`. عدد الأرجل يجب أن يناسب الرمز.
* `pins[].side`: `left` / `right` / `top` / `bottom` (للـ `box`). إن حُذف `pins` تُشتق الأرجل من وسادات البصمة.
* **أرقام الأرجل يجب أن تطابق أرقام وسادات البصمة** (إن وُجدت وسادات)، وإلا يُرفض الملف مع رسالة توضّح الفرق.

## `footprint`

اسم بصمة جاهزة من المكتبة، مثل `"SOIC-8"` أو `"DIP-16"` أو `"TO-92"`:

```json
"footprint": "SOIC-8"
```

أو تعريف كامل (الأبعاد بالملّيمتر، نقطة الأصل مركز العنصر، y لأسفل كما في اللوحة):

```json
"footprint": {
  "name": "My-Module",
  "pads": [
    { "number": "1", "x": -3.81, "y": 0, "size": 1.7, "drill": 1.0, "shape": "rect" },
    { "number": "2", "x": -1.27, "y": 0, "size": 1.7, "drill": 1.0 }
  ],
  "body": { "w": 45, "d": 20, "h": 14 }
}
```

* `size` قطر/ضلع الوسادة (0.1–20)، `drill` قطر الثقب (0 للـ SMD، ولا يزيد عن `size`)، `shape`: `rect` أو `round`.
* `body` أبعاد الجسم: العرض `w` (على x) والعمق `d` (على y) والارتفاع `h`.
* بصمة بلا `pads` تعني عنصراً رمزياً فقط (لا يظهر على اللوحة).

## `model3d`

```json
"model3d": { "color": "#1E6BB8", "shape": "box", "obj": "v 0 0 0\n..." }
```

* بدون `obj`/`glbBase64`: يُرسم مجسم تقريبي بحسب `shape` (`box` أو `cylinder`) و`color` (`#RRGGBB`).
* `glbBase64`: ملف **GLB** (glTF 2.0 ثنائي) مشفّر Base64، مع المواد والألوان (`baseColorFactor`) وتحويلات العقد. الوحدة الافتراضية متر.
* `obj`: نص ملف **OBJ** (رؤوس `v` ووجوه `f` بأي عدد أضلاع)، لونه من `color`، والوحدة الافتراضية ملّيمتر. `"upAxis": "z"` لملفات CAD التي محورها الرأسي Z.
* `stlBase64`: ملف **STL** (ثنائي أو ASCII) مشفّر Base64، بلا ألوان فيُستعمل `color`. الوحدة الافتراضية ملّيمتر، و`upAxis` افتراضيه `z` (محور CAD) ويُدار إلى Y. **STEP غير مدعوم**: حوّله إلى GLB/STL (FreeCAD أو أي محوّل).
* `unit`: `mm` أو `cm` أو `m` أو `in`، و`scale` معامل إضافي (0.001–1000).
* يُوضَع المجسم تلقائياً في مركز البصمة وقاعدته على اللوحة؛ `"autoCenter": false` لإبقاء إحداثياته كما هي.
* الحد الأقصى 400 ألف مثلث. الخامات (textures) غير مدعومة.

لتضمين GLB في الملف: `base64 -w0 part.glb` ثم ضع الناتج في `glbBase64`.

## الأخطاء

الملف غير الصالح لا يُستورد، وتظهر في الإعدادات رسالة تذكر العنصر والحقل (مثلاً: `HC-3: duplicate pad number 2`).
الملفات التالفة المخزّنة تُتجاهل عند بدء التطبيق ولا توقفه.


## توليد الملف بسكربت / Generating a file

`tools/make_component.py` (بايثون بلا مكتبات خارجية) يبني `.pcbcomp` من وصف قصير ويتحقق من تطابق الأرجل مع الوسادات:

```bash
python3 tools/make_component.py --name "LM393 Comparator" --package SOIC-8 --category IC --prefix U --value LM393 \
  --pins "1:OUT1:right,2:IN1-:left,3:IN1+:left,4:GND:bottom,5:IN2+:left,6:IN2-:left,7:OUT2:right,8:VCC:top" \
  --out lm393.pcbcomp
python3 tools/make_component.py --name "I2C Sensor Board" --package sip:5:2.54 --category "Sensors (mine)" \
  --pins "1:VCC,2:GND,3:SDA,4:SCL,5:INT" --body 14x10x3 --model sensor.glb --out my-sensor.pcbcomp
```

`--model` يقبل `.glb` أو `.stl` أو `.obj` ويُضمَّن في الملف. الأمثلة الناتجة: `samples/components/lm393.pcbcomp` و`i2c-sensor-board.pcbcomp`.
