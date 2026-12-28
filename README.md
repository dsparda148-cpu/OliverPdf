# PDF Squeeze

A native Android PDF compression app built with Kotlin, Jetpack Compose, WorkManager and MuPDF. Processing is performed locally on-device.

## Build
Open the repository's **Actions** tab and run **Build APK**, then download the `PdfSqueeze-apk` artifact. You can also open the project in Android Studio and run it.

## Current limitations
- Initial source import; compilation and device testing are still required.
- The 2 GB input limit is a configured ceiling, not a tested guarantee. Large files require a 64-bit device, sufficient RAM and storage.
- Only supported RGB/gray JPEG images are recompressed; other content receives lossless PDF cleanup only.
- MuPDF is AGPL-licensed. Comply with its source-distribution terms or obtain a commercial licence from Artifex.
