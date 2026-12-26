# Build APK – HALA AI Multilingual

> **Đọc trước.** APK **chưa được build** trong môi trường tạo ra mã nguồn này: không có Android SDK và không có Internet để tải Gradle, Android Gradle Plugin và thư viện. Mã Kotlin mới được kiểm tra tĩnh (mục 8). Bạn cần build một lần theo hướng dẫn dưới đây; nếu có lỗi biên dịch, gửi lại log `./gradlew assembleDebug` để sửa.

## 1. Yêu cầu

| Thành phần | Phiên bản |
|---|---|
| Android Studio | Meerkat Feature Drop (2024.3.2) trở lên |
| JDK | 17 trở lên (Android Studio đã kèm sẵn JDK) |
| Android SDK Platform | **36** (Android 16), cài trong SDK Manager |
| Gradle | 8.13, wrapper tự tải về |
| Thiết bị | Android 8.0 (API 26) trở lên; `targetSdk` 36 nên nhắm tới Android 15/16 |
| Mạng | Lần build đầu cần Internet (Google Maven + Maven Central, vài trăm MB) |

## 2. Cách dễ nhất: Android Studio

1. **File → Open**, chọn thư mục `android/` (không phải thư mục gốc của dự án).
2. Chờ Gradle sync xong. Nếu Studio báo thiếu SDK Platform 36 hoặc giấy phép, bấm Accept / Install.
3. Chọn máy ảo (hình hệ thống có **Google Play** để có giọng đọc và nhận dạng giọng nói của Google) hoặc điện thoại bật USB debugging, bấm **Run**.
4. Bản debug có applicationId `com.hala.multilingual.debug` nên cài song song được với bản release.
5. Build → **Generate Signed App Bundle / APK…** để tạo APK/AAB release có chữ ký (mục 5).

## 3. Dòng lệnh

Cần `ANDROID_HOME` trỏ tới Android SDK, hoặc tạo `android/local.properties` (mẫu: `local.properties.example`).

```bash
cd android
./gradlew testDebugUnitTest   # kiểm thử miền học tập (DomainTest)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew bundleRelease       # app/build/outputs/bundle/release/app-release.aab (cho Google Play)
```

Windows dùng `gradlew.bat`. Trên Linux/macOS nếu thiếu quyền chạy: `chmod +x gradlew`. Wrapper đã kèm sẵn (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`); jar được sinh bằng Gradle 8.14.3, còn bản Gradle thực sự dùng để build được ghim là 8.13 trong `gradle/wrapper/gradle-wrapper.properties`. Có thể kiểm tra jar là bản chính thức bằng action `gradle/actions/wrapper-validation` (đã có trong CI).

## 4. Địa chỉ máy chủ

Ứng dụng học offline được mà không cần máy chủ. Muốn trò chuyện AI, giọng đọc từ máy chủ, chấm phát âm hay đồng bộ thì cần máy chủ HALA (xem [BACKEND_SETUP.md](BACKEND_SETUP.md)).

- **Đóng sẵn vào APK:** thuộc tính `hala.apiBaseUrl` trong `android/gradle.properties` (mặc định `https://api.example.com/`, giá trị giữ chỗ này nghĩa là «chưa có máy chủ»). Ghi đè khi build: `./gradlew assembleRelease -Phala.apiBaseUrl=https://api.ten-mien-cua-ban.com/`.
- **Nhập trong ứng dụng, không cần build lại:** màn Đăng nhập (ô «Máy chủ AI») hoặc Cài đặt. Giá trị nhập trong ứng dụng được ưu tiên hơn giá trị đóng sẵn.
- **Bản release chỉ cho HTTPS.** Bản debug cho phép HTTP để thử cục bộ: máy ảo Android truy cập máy tính của bạn qua `http://10.0.2.2:8000`; điện thoại thật dùng IP LAN của máy tính (`http://192.168.x.x:8000`).

## 5. Ký bản release

1. Tạo khoá (một lần, **giữ kỹ tệp `.jks` và mật khẩu**; mất khoá thì không cập nhật được ứng dụng đã phát hành):

   ```bash
   keytool -genkeypair -v -keystore android/hala-release.jks -alias hala -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Sao chép `android/keystore.properties.example` thành `android/keystore.properties` và điền `storePassword`, `keyPassword` (tệp này đã nằm trong `.gitignore`).
3. `./gradlew assembleRelease` (hoặc `bundleRelease`).

Không có `keystore.properties` thì bản release được ký bằng **khoá debug**: cài thử được nhưng **không đưa lên Google Play**. Nâng `versionCode` / `versionName` trong `app/build.gradle.kts` (hiện 1 / 1.0.0) cho mỗi lần phát hành.

Bản release bật R8 (`isMinifyEnabled`, `isShrinkResources`) với quy tắc trong `app/proguard-rules.pro` (kotlinx.serialization, Retrofit, OkHttp). Nếu bản release hỏng mà bản debug chạy tốt, nghi ngờ trước hết là quy tắc R8; thử tạm tắt `isMinifyEnabled` để khoanh vùng.

## 6. Cài lên điện thoại Android 15/16

```bash
adb install -r android/app/build/outputs/apk/release/app-release.apk
```

Hoặc chép tệp APK vào điện thoại, mở bằng trình quản lý tệp và cho phép «Cài ứng dụng không rõ nguồn». Play Protect có thể cảnh báo với APK ký bằng khoá debug.

Kiểm tra nhanh sau khi cài:

1. Mở ứng dụng, chọn ngôn ngữ đang học và vào một bài: có từ vựng, phiên âm, nghĩa tiếng Việt.
2. Bấm nút loa: nghe giọng đọc. Nếu thiếu giọng của ngôn ngữ đó, ứng dụng báo và mở màn hình cài gói giọng (Cài đặt hệ thống → Chuyển văn bản thành giọng nói).
3. Bấm nút micro lần đầu: hệ thống hỏi quyền micro. Từ chối thì tính năng nói báo rõ lý do, phần còn lại vẫn dùng được.
4. Cài đặt → Máy chủ: nhập địa chỉ máy chủ; ứng dụng báo từng khả năng AI đã cấu hình hay chưa («chưa cấu hình» là đúng khi máy chủ chưa có khoá).

## 7. GitHub Actions

`.github/workflows/android.yml` build debug + release và đưa APK vào mục Artifacts của lần chạy:

- Chạy khi có thay đổi trong `android/`, hoặc thủ công ở tab Actions → *Android APK* → *Run workflow* (có ô nhập địa chỉ máy chủ).
- Địa chỉ máy chủ mặc định: đặt Variables → `HALA_API_BASE_URL` của repo.
- Ký release: thêm secrets `ANDROID_KEYSTORE_BASE64` (`base64 -w0 hala-release.jks`), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`. Không có secrets thì APK release ký bằng khoá debug.
- Workflow này **chưa được chạy** ở môi trường tạo mã; lần chạy đầu có thể cần chỉnh nhỏ.

## 8. Đã / chưa kiểm chứng

| Việc | Trạng thái |
|---|---|
| Cú pháp Kotlin, import nội bộ của dự án | Đã kiểm tra tĩnh bằng `tools/kotlin_static_check` (trình biên dịch Kotlin nhúng trong Gradle + stub tối thiểu): 0 lỗi cú pháp, 0 import dự án thiếu. Phần lỗi còn lại đều do thiếu thư viện Android/Compose trong môi trường đó |
| Logic miền học tập (`domain/`: sinh quiz, so khớp phát âm, chấm điểm) | Đã biên dịch và chạy test thuần Kotlin |
| Tài nguyên, manifest, assets | `python3 tools/lint_android_res.py`: 0 lỗi |
| API Compose / Room / Retrofit / Media3 | **Chưa biên dịch với thư viện thật** |
| Chạy trên thiết bị, giọng đọc, micro, Android 15/16 | **Chưa** |
| R8 / bản release | **Chưa** |

## 9. Sự cố thường gặp

| Triệu chứng | Cách xử lý |
|---|---|
| `SDK location not found` | Tạo `android/local.properties` với `sdk.dir=…` hoặc đặt `ANDROID_HOME` |
| `Failed to find target with hash string 'android-36'` | Cài «Android 16 (API 36)» trong SDK Manager |
| `Could not resolve com.android.tools.build:gradle…` hoặc không tải được thư viện | Cần Internet tới `dl.google.com` và `repo.maven.apache.org`; kiểm tra proxy/tường lửa |
| `Unsupported class file major version` | Gradle đang chạy bằng JDK quá cũ/quá lạ; dùng JDK 17–21 |
| Lỗi biên dịch Kotlin/KSP ở một tệp cụ thể | Đây là phần chưa thể kiểm chứng; gửi nguyên log (`./gradlew assembleDebug --stacktrace`) để sửa |
| Ứng dụng báo «chưa có máy chủ» / «chưa cấu hình» | Đúng thiết kế: nhập địa chỉ máy chủ và cấu hình khoá AI ở máy chủ (xem BACKEND_SETUP.md) |
| Bản release không kết nối được `http://…` | Đúng thiết kế: release chỉ cho HTTPS |
