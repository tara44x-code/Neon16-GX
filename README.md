# Neon16 GX

محاكي ألعاب كلاسيكية لأندرويد بواجهة نيون — **SNES • NES • SEGA**.

- تشغيل فعلي للألعاب عبر محركات libretro: Snes9x و FCEUmm و Genesis Plus GX
- مكتبة ألعاب مع بحث وفلترة حسب الجهاز، مفضلة، سجل، استيراد ملفات و ZIP
- أزرار لمس متعددة اللمس + دعم يد تحكم بلوتوث ولوحة مفاتيح
- حفظ واستئناف تلقائي، 3 خانات حفظ، أكواد غش، تسريع x3، فلاتر CRT/LCD
- **ربط سيرفرك الخاص**: كتالوج ألعاب للتنزيل + حفظ سحابي (راجع `docs/SERVER_API.md`)
- لاعب ثانٍ عبر Wi-Fi: هاتف ثانٍ يصبح يد تحكم

## البناء
كل دفع (push) يبني APK تلقائياً عبر GitHub Actions — حمّله من تبويب **Actions ← Neon16-GX-debug-apk**.
محلياً: `./scripts/fetch-cores.sh && gradle :app:assembleDebug`

## السيرفر
```bash
cd server && TOKEN=secret node server.js
```
ثم في التطبيق: الإعدادات ← رابط السيرفر.

راجع `docs/ARCHITECTURE.md` للتفاصيل.
