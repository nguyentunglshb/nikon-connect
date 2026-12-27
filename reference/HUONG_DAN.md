# Bước 1: kết nối Nikon Zf và đọc thông tin máy

## Cài đặt
1. Android Studio: tạo project "Empty Views Activity", Kotlin, package `com.example.nikonremote`, minSdk 24.
2. Chép `NikonPtp.kt` và `MainActivity.kt` vào thư mục mã nguồn (ghi đè MainActivity có sẵn).
3. Kiểm tra `app/build.gradle.kts` có `implementation(libs.androidx.core.ktx)` (project mới thường có sẵn).

## `res/xml/device_filter.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <usb-device vendor-id="1200" /> <!-- Nikon = 0x04B0 -->
</resources>
```

## `AndroidManifest.xml`
Thêm trước thẻ `<application>`:
```xml
<uses-feature android:name="android.hardware.usb.host" />
```
Thay thẻ `<activity>` của MainActivity:
```xml
<activity
    android:name=".MainActivity"
    android:exported="true"
    android:launchMode="singleTop">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
    <intent-filter>
        <action android:name="android.hardware.usb.action.USB_DEVICE_ATTACHED" />
    </intent-filter>
    <meta-data
        android:name="android.hardware.usb.action.USB_DEVICE_ATTACHED"
        android:resource="@xml/device_filter" />
</activity>
```

## Chạy thử
1. Cài app lên điện thoại thật.
2. Trên Zf: Network menu > USB > MTP/PTP.
3. Nối máy với điện thoại bằng cáp USB-C có truyền dữ liệu, bật máy.
4. Cho phép quyền USB. App hiện tên máy và firmware.

Vì cổng USB của điện thoại bận nối máy ảnh, hãy dùng Wireless debugging của Android (11 trở lên) để xem Logcat.
