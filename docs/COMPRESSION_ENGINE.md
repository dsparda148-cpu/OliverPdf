# Compression Engine Architecture

This document adapts the supplied **PDF Compression Master Blueprint** to a native, offline Android application.

## Design decision

Keep the production Android engine on MuPDF's Java/JNI API. The blueprint proposes Chaquopy + PyMuPDF, but PyMuPDF's published wheel matrix does not include Android. Chaquopy can package Android-compatible wheels, but that does not make an upstream Linux ARM wheel Android-compatible. We will only add a Python bridge after a reproducible arm64 Android build and on-device runtime test exist.

References:
- [PyMuPDF installation and wheel platforms](https://pymupdf.readthedocs.io/en/latest/installation.html)
- [Chaquopy package availability FAQ](https://chaquo.com/chaquopy/doc/current/faq.html)
- [MuPDF Java/JNI guide](https://mupdf.readthedocs.io/en/latest/guide/using-with-java.html)

## Integrated Android pipeline

1. **Preflight:** open the PDF, reject password-protected files, record the page count and refuse to rewrite documents with digital signatures (a full rewrite would invalidate them).
2. **Image optimisation:** selectively decode, downsample and re-encode supported DeviceRGB/DeviceGray JPEG image streams according to Light, Balanced or Strong profile settings. Unsupported colour spaces, filters, masks, soft masks and custom decode transforms are left untouched.
3. **Font optimisation:** invoke MuPDF's native `PDFDocument.subsetFonts()` on a best-effort basis.
4. **Native structural optimisation:** MuPDF's writer runs garbage collection/deduplication, stream compression, image/font stream compression, maximum compression effort, content-stream cleanup and object-stream packing. Its generic `compress` mode can encode bi-level images using CCITT Fax, providing a native lossless scan optimisation stage. This is not JBIG2.
5. **Output validation:** reopen the output, verify it is a PDF, confirm its page count matches the input, then load every page and validate finite, positive-area page bounds. Page handles are explicitly destroyed and cancellation is checked during this pass.
6. **Size-regression guard:** if the output is not smaller, export the original bytes instead.
7. **Reporting and cleanup:** return page/image/font optimisation diagnostics and delete per-job cache files in a `finally` block.

## Blueprint mapping

| Blueprint capability | Android implementation |
|---|---|
| PyMuPDF `rewrite_images()` | Native selective JPEG downsampling/re-encoding plus MuPDF's native image compression writer; not a full API-equivalent rewrite |
| Font subsetting | MuPDF `PDFDocument.subsetFonts()`, best effort |
| OCRmyPDF JBIG2 stage | Not bundled; MuPDF's generic compression can use CCITT Fax for bi-level images |
| pngquant palette optimisation | Not yet implemented |
| Ghostscript presets | Not bundled; no external CLI binary dependency |
| pikepdf/QPDF structural stage | MuPDF native garbage collection, deduplication, stream compression and object streams |
| Linearization | Not used; current MuPDF documentation marks linearization unsupported |
| Encrypted PDFs | Detected and rejected; password UI is deferred to avoid persisting secrets in WorkManager input data |
| Signed PDFs | Rejected before rewrite to avoid invalidating signatures |
| Cache hygiene and native memory | Per-job temp files, cleanup in `finally`, MuPDF document destroyed before output verification |
| Output validation | Reopen output and verify PDF type and unchanged page count |

## Fidelity and memory safeguards

The custom JPEG rewrite skips images with masks, soft masks, decode arrays, decode parameters, unsupported colour spaces, or non-DCT filters. Bitmap allocation is capped at 12 million sampled pixels, and an image is only replaced when the encoded result is at least 10% smaller. Bitmap allocation/encoding out-of-memory failures are isolated to that image and leave its original stream intact. It resolves an indirect stream length and rejects non-positive or oversized streams before asking JNI to allocate the raw byte array. It also caps decoded pixel count before allocating a bitmap. An unsupported or malformed image does not prevent the rest of the document from being structurally optimised.

The worker now checks cancellation while staging the input and exporting the final file. Export is copied in bounded chunks, reports progress through the final 5% of the job, flushes the destination, and verifies the exact byte count written. If export fails or is cancelled, it makes a best-effort attempt to truncate the partial destination. The SAF provider controls whether truncation is supported.

The current image dimension limits are pixel-edge heuristics, not true DPI calculations. Correct DPI-aware resampling requires analysing each image's effective placement and transformation across all page content streams. The current pipeline does not claim that equivalence with PyMuPDF's `rewrite_images(dpi_threshold=..., dpi_target=...)`.

## Deferred desktop/server stages

The blueprint's OCRmyPDF/JBIG2, pngquant, Ghostscript and pikepdf/QPDF stages are not part of this Android APK. They require separately packaged Android-compatible native libraries and dedicated licensing, ABI, memory, and device testing. No remote service or cloud fallback is introduced.

## Next engineering milestones

1. Build a representative regression corpus: photo scans, monochrome scans, image-heavy brochures, vector/text PDFs, transparency, forms, annotations, embedded files, signed PDFs and unusual colour spaces.
2. Compare output rendering page-by-page and extract text before/after to detect visual or semantic regressions.
3. Keep relying on MuPDF's native stream/CCITT Fax optimisation for lossless and bi-level content until an Android-native PNG/Flate rewrite can preserve transparency, colour profiles, masks and decode parameters with regression evidence.
4. Evaluate a locally packaged OCR engine only after APK size, ABI, licensing, memory and offline runtime feasibility are proven.
5. Add encrypted-PDF password handling only with an ephemeral, non-persisted secret handoff.

## Licensing note

MuPDF is AGPL-3.0 licensed. Review applicable obligations for distribution and source availability, or obtain an appropriate commercial licence from Artifex.
