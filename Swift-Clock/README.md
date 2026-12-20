# Swift Clock Created by A Brothers — Android / Kotlin

سادہ اور ہلکی پھلکی ٹاکنگ کلاک اور الارم ایپ (Android 7 سے Android 17 تک، 32 بٹ اور 64 بٹ دونوں پر)۔

## APK بنانے کا طریقہ
1. زپ کھولیں اور اس کے اندر کی تمام چیزیں (چھپے ہوئے `.github` فولڈر سمیت) اپنی ریپوزٹری کی روٹ میں اپلوڈ کریں۔
2. ریپوزٹری میں پہلے سے موجود پرانی workflow فائل حذف کریں اور اس کی جگہ اس کی `.github/workflows/build-apk.yml` رکھیں۔
3. Actions ٹیب میں **Build Swift Clock APK → Run workflow** دبائیں۔
4. مکمل ہونے پر رن کے نیچے **Artifacts → Swift-Clock-APK** سے `Swift-Clock.apk` ڈاؤن لوڈ کریں۔

## نوٹ
- workflow جان بوجھ کر Gradle 8.9 استعمال کرتا ہے۔ GitHub کا ڈیفالٹ Gradle 9.x اس Android پلگ اِن کے ساتھ ایرر دیتا ہے۔
- APK پر ہمیشہ `signing/` فولڈر کی ایک ہی کلید (`talking-clock-signing.p12`، alias: `talkingclock`، پاس ورڈ `keystore-password.txt` میں) سے دستخط ہوتے ہیں۔
- `signing/` فولڈر کو ریپوزٹری میں ضرور رکھیں اور ریپوزٹری پرائیویٹ رکھیں۔
- آڈیو فائلیں (آوازیں اور گھنٹیاں) بلڈ کے دوران خود بخود انکرپٹ ہو کر `vault` میں جاتی ہیں۔
- minSdk 24 (Android 7.0)، targetSdk 37۔ ایپ میں کوئی native لائبریری نہیں، اس لیے ایک ہی APK 32 بٹ اور 64 بٹ دونوں پر چلتی ہے۔
