package com.pdfsqueeze

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import java.io.ByteArrayOutputStream
import java.io.File

enum class Level(val quality: Int, val maxSide: Int) {
    LIGHT(85, 3000), BALANCED(65, 2000), STRONG(40, 1400)
}

object Compressor {
    private const val SAVE = "garbage=deduplicate,compress,compress-images,compress-fonts,objstms"

    fun compress(input: File, output: File, level: Level,
                 cancelled: () -> Boolean, progress: (Int) -> Unit) {
        val opened = Document.openDocument(input.path)
        val doc = opened as? PDFDocument ?: run {
            opened.destroy()
            error("The selected file is not a supported PDF")
        }
        try {
            require(!doc.needsPassword()) { "Password-protected PDF: remove the password first" }
            val count = doc.countObjects()
            var last = -1
            for (i in 1 until count) {
                check(!cancelled()) { "Cancelled" }
                runCatching { recompress(doc, i, level) }
                val pct = (i * 90L / count).toInt()
                if (pct != last) { last = pct; progress(pct) }
            }
            doc.save(output.path, SAVE)
            progress(100)
        } finally {
            doc.destroy()
        }
    }

    private fun recompress(doc: PDFDocument, num: Int, level: Level) {
        val ref = doc.newIndirect(num, 0)
        if (!ref.isStream) return
        val subtype = ref.get("Subtype")
        if (!subtype.isName || subtype.asName() != "Image") return
        val filter = ref.get("Filter")
        if (!filter.isName || filter.asName() != "DCTDecode") return
        val cs = ref.get("ColorSpace")
        if (!cs.isName || cs.asName() !in listOf("DeviceRGB", "DeviceGray")) return
        if (!ref.get("Decode").isNull || !ref.get("Mask").isNull) return

        val jpeg = ref.readRawStream()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0) return
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > level.maxSide) sample *= 2
        if (bounds.outWidth.toLong() * bounds.outHeight / (sample * sample) > 25_000_000) return

        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size,
            BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        val out = ByteArrayOutputStream()
        val w = bmp.width
        val h = bmp.height
        bmp.compress(Bitmap.CompressFormat.JPEG, level.quality, out)
        bmp.recycle()
        if (out.size() >= jpeg.size * 0.9) return

        val buf = Buffer()
        buf.writeBytes(out.toByteArray())
        ref.writeRawStream(buf)
        ref.put("Width", w)
        ref.put("Height", h)
        ref.put("BitsPerComponent", 8)
        ref.put("ColorSpace", doc.newName("DeviceRGB"))
        ref.put("Filter", doc.newName("DCTDecode"))
        ref.delete("DecodeParms")
    }
}
