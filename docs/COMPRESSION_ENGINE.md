# Compression Engine Architecture

This document adapts the supplied **PDF Compression Master Blueprint** to a native, offline Android application.

## Design decision

Keep the production Android engine on MuPDF's Java/JNI API. Do not add Chaquopy + PyMuPDF just because the desktop Python pipeline is feature-rich: PyMuPDF's upstream installation documentation currently lists Windows, macOS and Linux wheels, not Android wheels. Chaquopy also requires Android-compatible wheels for native extensions. A Python bridge can be reconsidered after a reproducible arm64 Android wheel/build and on-device runtime test are available.

References:
- [PyMuPDF installation and wheel platforms](https://pymupdf.readthedocs.io/en/latest/installation.html)
- [Chaquopy package availability FAQ](https://chaquo.com/chaquopy/doc/current/faq.html)
- [MuPDF Java/JNI guide](https://mupdf.readthedocs.io/en/latest/guide/using-with-java.html)

## Implemented on Android

| Blueprint capability | Android implementation |
|---|---|
| Image downsampling and lossy rewrite | Selective JPEG decode, downsample and re-encode for supported DeviceRGB/DeviceGray image streams |
| Font subsetting | MuPDF `PDFDocument.subsetFonts()`, best effort |
| Garbage collection and deduplication | MuPDF save option `garbage=deduplicate` |
| Stream and image compression | MuPDF save options `compress`, `compress-images`, `compress-fonts` |
| Object stream packing | MuPDF `objstms` save option |
| Content stream cleanup | MuPDF `clean` save option |
| Aggressive optimisation effort | MuPDF `compress-effort=100` |
| Size regression guard | Keep/export the original when output is not smaller |
| Native memory safety | Destroy the MuPDF document before reopening/verifying the output |
| Cache hygiene | Per-job temporary files with cleanup in a `finally` block |
| Output validation | Reopen output and verify PDF type and unchanged page count |

## Fidelity safeguards

The custom JPEG rewrite intentionally skips images with masks, soft masks, decode arrays, decode parameters, unsupported colour spaces, or non-DCT filters. Re-encoding these without understanding their colour and transparency semantics can damage a PDF. If a single image cannot be safely processed, the rest of the document continues through MuPDF's structural optimiser.

The image edge limits are pixel-based heuristics, not true DPI calculations. Correct DPI-aware resampling requires analysing each image's effective placement and transformation across all page content streams; that is a future engine milestone.

## Deferred desktop/server stages

The blueprint's OCRmyPDF stage (JBIG2 for monochrome scans and pngquant for flat graphics), Ghostscript presets, and pikepdf/QPDF post-processing are not part of the current Android APK. They depend on additional native executables/libraries and need an independently packaged, licensed, and tested Android implementation. No remote service or cloud fallback is introduced.

## Next engineering milestones

1. Add secure encrypted-PDF password handling without persisting passwords in WorkManager input data or logs.
2. Build a representative regression corpus: photo scans, monochrome scans, image-heavy brochures, vector/text PDFs, transparency, forms, annotations, embedded files, signed PDFs and unusual colour spaces.
3. Compare output rendering page-by-page and extract text before/after to detect visual or semantic regressions.
4. Explore Android-native monochrome scan optimisation and lossless PNG/Flate image rewriting with explicit transparency and colour-profile preservation.
5. Evaluate a locally packaged OCR engine only after APK size, ABI, licensing, memory and offline runtime feasibility are proven.

## Licensing note

MuPDF is AGPL-3.0 licensed. Review applicable obligations for distribution and source availability, or obtain an appropriate commercial licence from Artifex.
