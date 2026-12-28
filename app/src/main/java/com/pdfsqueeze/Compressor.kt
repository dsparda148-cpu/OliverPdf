package com.pdfsqueeze

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import java.io.ByteArrayOutputStream
import java.io.File

enum class Level(val quality: Int, val maxSide: Int) {
    LIGHT(85, 3000),
    BALANCED(72, 2200),
    STRONG(50, 1600)
}

data class CompressionReport(
    val pageCount: Int,
    val objectsVisited: Int,
    val jpegImagesRewritten: Int,
    val imageRewriteFailures: Int,
    val fontsSubset: Boolean
)

object Compressor {
    // MuPDF's native writer handles generic stream compression, CCITT Fax for
    // bi-level images, image/font stream compression, deduplication and object streams.
    private const val SAVE_OPTIONS =
        "garbage=deduplicate,compress,compress-images,compress-fonts,objstms,compress-effort=100,clean"
    private const val MAX_COMPRESSED_IMAGE_BYTES = 64 * 1024 * 1024

    fun compress(
        input: File,
        output: File,
        level: Level,
        cancelled: () -> Boolean,
        progress: (Int) -> Unit
    ): CompressionReport {
        require(input.isFile && input.length() > 0L) { "Input PDF is empty or unavailable" }
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()

        val opened = Document.openDocument(input.absolutePath)
        val doc = opened as? PDFDocument ?: run {
            opened.destroy()
            error("The selected file is not a supported PDF")
        }

        var originalPages = 0
        var objectsVisited = 0
        var rewritten = 0
        var rewriteFailures = 0
        var fontsSubset = false
        try {
            require(!doc.needsPassword()) {
                "This PDF is password-protected. Remove its password before compression."
            }
            // A full rewrite invalidates existing digital signatures. Never silently strip them.
            require(doc.countSignatures() == 0) {
                "This PDF contains digital signatures. Compression would invalidate them, so the original was left untouched."
            }

            originalPages = doc.countPages()
            require(originalPages > 0) { "The PDF contains no pages" }

            val objectCount = doc.countObjects().coerceAtLeast(1)
            var lastProgress = -1
            for (objectNumber in 1 until objectCount) {
                check(!cancelled()) { "Compression cancelled" }
                objectsVisited++
                try {
                    when (rewriteJpegImage(doc, objectNumber, level)) {
                        RewriteResult.REWRITTEN -> rewritten++
                        RewriteResult.FAILED -> rewriteFailures++
                        RewriteResult.SKIPPED -> Unit
                    }
                } catch (_: Exception) {
                    // Keep the original stream if one image is malformed or unsupported.
                    rewriteFailures++
                }

                val pct = (objectNumber * 78L / objectCount).toInt()
                if (pct != lastProgress) {
                    lastProgress = pct
                    progress(pct)
                }
            }

            check(!cancelled()) { "Compression cancelled" }
            progress(82)
            fontsSubset = runCatching {
                doc.subsetFonts()
                true
            }.getOrDefault(false)

            check(!cancelled()) { "Compression cancelled" }
            progress(88)
            doc.save(output.absolutePath, SAVE_OPTIONS)
        } finally {
            // Release native MuPDF allocations before reopening the output.
            doc.destroy()
        }

        check(output.isFile && output.length() > 0L) { "MuPDF did not produce an output PDF" }
        check(!cancelled()) { "Compression cancelled" }
        progress(94)

        val verification = Document.openDocument(output.absolutePath)
        try {
            check(verification.isPDF) { "The compressed output is not a valid PDF" }
            check(verification.countPages() == originalPages) {
                "PDF page count changed during compression; the output was rejected"
            }

            // Reopen every page, not just the document catalog. This catches broken
            // page trees/content references that a page-count-only check can miss.
            for (pageIndex in 0 until originalPages) {
                check(!cancelled()) { "Compression cancelled during output verification" }
                val page = verification.loadPage(pageIndex)
                try {
                    val bounds = page.getBounds()
                    check(
                        CompressionPolicy.isValidPageBounds(
                            bounds.x0, bounds.y0, bounds.x1, bounds.y1
                        )
                    ) {
                        "Compressed PDF contains an invalid page at index $pageIndex"
                    }
                } finally {
                    page.destroy()
                }
                progress(94 + ((pageIndex + 1) * 5 / originalPages))
            }
        } finally {
            verification.destroy()
        }
        progress(100)

        return CompressionReport(
            pageCount = originalPages,
            objectsVisited = objectsVisited,
            jpegImagesRewritten = rewritten,
            imageRewriteFailures = rewriteFailures,
            fontsSubset = fontsSubset
        )
    }

    private enum class RewriteResult { REWRITTEN, SKIPPED, FAILED }

    private fun rewriteJpegImage(
        doc: PDFDocument,
        objectNumber: Int,
        level: Level
    ): RewriteResult {
        val image = doc.newIndirect(objectNumber, 0)
        if (!image.isStream) return RewriteResult.SKIPPED

        val subtype = image.get("Subtype")
        if (!subtype.isName || subtype.asName() != "Image") return RewriteResult.SKIPPED
        val filter = image.get("Filter")
        if (!filter.isName || filter.asName() != "DCTDecode") return RewriteResult.SKIPPED
        val colorSpace = image.get("ColorSpace")
        if (!colorSpace.isName || colorSpace.asName() !in setOf("DeviceRGB", "DeviceGray")) {
            return RewriteResult.SKIPPED
        }

        // Preserve masks, custom decode transforms and image semantics we cannot safely rewrite.
        if (!image.get("Decode").isNull ||
            !image.get("DecodeParms").isNull ||
            !image.get("Mask").isNull ||
            !image.get("SMask").isNull ||
            (!image.get("ImageMask").isNull &&
                image.get("ImageMask").isBoolean && image.get("ImageMask").asBoolean())
        ) return RewriteResult.SKIPPED

        // /Length may itself be an indirect reference. Resolve it before reading
        // the stream so an oversized image cannot force a huge JNI byte-array allocation.
        val declaredLength = runCatching { image.get("Length").resolve() }.getOrNull()
            ?: return RewriteResult.SKIPPED
        if (!declaredLength.isInteger) return RewriteResult.SKIPPED
        val rawLength = declaredLength.asInteger()
        if (rawLength <= 0 || rawLength > MAX_COMPRESSED_IMAGE_BYTES) {
            return RewriteResult.SKIPPED
        }

        val jpeg = image.readRawStream()
        if (jpeg.isEmpty() || jpeg.size > MAX_COMPRESSED_IMAGE_BYTES) return RewriteResult.SKIPPED

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return RewriteResult.SKIPPED

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > level.maxSide) {
            sample *= 2
        }
        if (!CompressionPolicy.isDecodedImageWithinLimit(bounds.outWidth, bounds.outHeight, sample)) {
            return RewriteResult.SKIPPED
        }

        // Native bitmap allocation can still fail under memory pressure even after
        // dimension checks. Treat that image as unsupported instead of failing the job.
        val bitmap = try {
            BitmapFactory.decodeByteArray(
                jpeg,
                0,
                jpeg.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (_: OutOfMemoryError) {
            null
        } ?: return RewriteResult.SKIPPED

        val encoded = ByteArrayOutputStream()
        val width = bitmap.width
        val height = bitmap.height
        val encodedSuccessfully = try {
            bitmap.compress(Bitmap.CompressFormat.JPEG, level.quality, encoded)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            bitmap.recycle()
        }
        if (!encodedSuccessfully) return RewriteResult.SKIPPED
        if (!CompressionPolicy.isWorthwhileImageRewrite(jpeg.size, encoded.size())) {
            return RewriteResult.SKIPPED
        }
        val replacement = encoded.toByteArray()

        val buffer = Buffer()
        buffer.writeBytes(replacement)
        image.writeRawStream(buffer)
        image.put("Width", width)
        image.put("Height", height)
        image.put("BitsPerComponent", 8)
        image.put("ColorSpace", doc.newName("DeviceRGB"))
        image.put("Filter", doc.newName("DCTDecode"))
        return RewriteResult.REWRITTEN
    }
}
