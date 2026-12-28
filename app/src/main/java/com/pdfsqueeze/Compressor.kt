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

object Compressor {
    private const val SAVE_OPTIONS =
        "garbage=deduplicate,compress,compress-images,compress-fonts,objstms,compress-effort=100,clean"

    fun compress(input: File, output: File, level: Level, cancelled: () -> Boolean, progress: (Int) -> Unit) {
        require(input.isFile && input.length() > 0L) { "Input PDF is empty or unavailable" }
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()

        val opened = Document.openDocument(input.absolutePath)
        val doc = opened as? PDFDocument ?: run {
            opened.destroy()
            error("The selected file is not a supported PDF")
        }

        try {
            require(!doc.needsPassword()) {
                "This PDF is password-protected. Remove its password first."
            }
            val originalPages = doc.countPages()
            require(originalPages > 0) { "The PDF contains no pages" }

            val objectCount = doc.countObjects().coerceAtLeast(1)
            var lastProgress = -1
            for (objectNumber in 1 until objectCount) {
                check(!cancelled()) { "Compression cancelled" }
                try {
                    recompressJpegImage(doc, objectNumber, level)
                } catch (_: Exception) {
                    // An unsupported image must not prevent optimisation of the rest of the PDF.
                }
                val pct = (objectNumber * 86L / objectCount).toInt()
                if (pct != lastProgress) {
                    lastProgress = pct
                    progress(pct)
                }
            }

            check(!cancelled()) { "Compression cancelled" }
            progress(88)
            try {
                doc.subsetFonts()
            } catch (_: Exception) {
                // Continue with stream and structural optimisation if a font cannot be subset.
            }

            check(!cancelled()) { "Compression cancelled" }
            progress(92)
            doc.save(output.absolutePath, SAVE_OPTIONS)
        } finally {
            doc.destroy()
        }

        check(output.isFile && output.length() > 0L) { "MuPDF did not produce an output PDF" }
        val verification = Document.openDocument(output.absolutePath)
        try {
            check(verification.isPDF) { "The compressed output is not a valid PDF" }
            check(verification.countPages() == originalPages) { "PDF page count changed during compression" }
        } finally {
            verification.destroy()
        }
        progress(100)
    }

    private fun recompressJpegImage(doc: PDFDocument, objectNumber: Int, level: Level) {
        val image = doc.newIndirect(objectNumber, 0)
        if (!image.isStream) return
        val subtype = image.get("Subtype")
        if (!subtype.isName || subtype.asName() != "Image") return
        val filter = image.get("Filter")
        if (!filter.isName || filter.asName() != "DCTDecode") return
        val colorSpace = image.get("ColorSpace")
        if (!colorSpace.isName || colorSpace.asName() !in setOf("DeviceRGB", "DeviceGray")) return

        if (!image.get("Decode").isNull ||
            !image.get("DecodeParms").isNull ||
            !image.get("Mask").isNull ||
            !image.get("SMask").isNull ||
            (!image.get("ImageMask").isNull &&
                image.get("ImageMask").isBoolean && image.get("ImageMask").asBoolean())
        ) return

        val jpeg = image.readRawStream()
        if (jpeg.isEmpty()) return
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > level.maxSide) sample *= 2
        val sampledPixels = bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample)
        if (sampledPixels > 25_000_000L) return

        val bitmap = BitmapFactory.decodeByteArray(
            jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return
        val encoded = ByteArrayOutputStream()
        val width = bitmap.width
        val height = bitmap.height
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, level.quality, encoded)) return
        } finally {
            bitmap.recycle()
        }

        val replacement = encoded.toByteArray()
        if (replacement.isEmpty() || replacement.size >= jpeg.size * 0.90) return
        val buffer = Buffer()
        buffer.writeBytes(replacement)
        image.writeRawStream(buffer)
        image.put("Width", width)
        image.put("Height", height)
        image.put("BitsPerComponent", 8)
        image.put("ColorSpace", doc.newName("DeviceRGB"))
        image.put("Filter", doc.newName("DCTDecode"))
    }
}
