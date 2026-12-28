# PDF Squeeze

A local-first Android PDF optimiser built with Kotlin, Jetpack Compose, WorkManager and MuPDF. PDF processing happens on-device; no upload or cloud service is required.

## Current optimisation pipeline

1. **Image optimisation:** selectively downsamples and re-encodes supported embedded RGB/gray JPEG images. Images with masks, custom decode parameters or unsupported colour spaces are skipped to protect fidelity.
2. **Font optimisation:** invokes MuPDF's native font-subsetting operation on a best-effort basis.
3. **Structural optimisation:** MuPDF removes unused and duplicate objects, compresses streams and embedded fonts/images, cleans content streams, and packs objects into object streams.
4. **Output verification:** reopens the generated PDF, checks its page count, then loads every page and validates its page geometry before accepting the result.
5. **Size-regression guard:** if the generated output is not smaller, the original file is exported instead.
6. **Reliable export:** copies in bounded chunks, checks cancellation, reports export progress, flushes and verifies the exact byte count written.

## Compression profiles

- **Light:** higher JPEG quality and larger image dimensions.
- **Balanced:** recommended default.
- **Strong:** lower JPEG quality and smaller image dimensions.

The image dimension limits are pixel-edge targets, not DPI guarantees. The optimiser intentionally skips image types it cannot safely rewrite. Bitmap allocations are bounded, and individual image allocation failures do not abort the entire document. MuPDF's native writer also performs general stream compression and can use CCITT Fax for suitable bi-level images.

## Build

Open the repository's **Actions** tab and run **Build APK**, then download the `PdfSqueeze-apk` artifact. You can also open the project in Android Studio and run it.

## Current limitations and roadmap

- OCRmyPDF, Tesseract, JBIG2, pngquant and Ghostscript are not bundled in the Android app. Their CLI dependencies and native packaging need a separate Android-compatible integration and testing effort.
- Password-protected PDFs are detected and rejected with an explanatory message; an in-app password flow is not implemented yet.
- Image recompression currently targets supported JPEG streams. Other images still benefit from MuPDF's general save-time optimisation where applicable.
- The configured 2 GB input ceiling is a safety limit, not a tested guarantee. Actual limits depend on available storage and native memory.
- Device-level visual regression tests across scans, vector documents, forms, annotations, transparency and unusual colour spaces are still required.

## Why this stays native on Android

The blueprint's PyMuPDF + Chaquopy option is attractive for Python pipelines, but upstream PyMuPDF's published wheel matrix currently lists Windows, macOS and Linux platforms rather than Android. We therefore keep the proven MuPDF Android Java/JNI engine instead of adding an unverified Python/native-wheel dependency. Revisit a Python bridge only after a reproducible Android arm64 build and runtime test exist.

## Licensing

MuPDF is AGPL-3.0 licensed. Review and comply with the applicable source-distribution and network-use obligations, or obtain a commercial licence from Artifex. See the [MuPDF licence](https://mupdf.com/licensing/) and [MuPDF Java guide](https://mupdf.readthedocs.io/en/latest/guide/using-with-java.html).
