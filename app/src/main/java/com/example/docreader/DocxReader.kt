package com.example.docreader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

sealed class Block {
    data class Text(val s: String) : Block()
    class Image(val bmp: Bitmap) : Block()
}

/**
 * Đọc .docx bằng cách đọc thẳng XML trong file zip, không dùng thư viện nặng.
 * Lấy được: chữ, bảng (mỗi dòng là một dòng văn bản), hình ảnh PNG/JPG.
 * Không vẽ được: công thức MathType/WMF (hiện thành "[công thức]").
 */
object DocxReader {
    private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun read(input: InputStream, maxWidth: Int): List<Block> {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(input).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                val n = e.name
                if (!e.isDirectory && (n == "word/document.xml" ||
                            n == "word/_rels/document.xml.rels" || n.startsWith("word/media/"))) {
                    files[n] = zin.readBytes()
                }
            }
        }
        val docBytes = files["word/document.xml"]
            ?: throw IllegalArgumentException("Không phải file .docx hợp lệ")
        val rels = parseRels(files["word/_rels/document.xml.rels"])

        val cache = HashMap<String, Bitmap?>()
        fun imageFor(rId: String?): Bitmap? {
            if (rId == null) return null
            if (cache.containsKey(rId)) return cache[rId]
            val path = rels[rId]
            val bmp = if (path == null) null else files[path]?.let { decode(it, maxWidth) }
            cache[rId] = bmp
            return bmp
        }

        val blocks = ArrayList<Block>()
        val para = StringBuilder()
        val cell = StringBuilder()
        val row = ArrayList<String>()
        val pending = ArrayList<Block.Image>()
        var cellDepth = 0
        var inText = false

        fun target(): StringBuilder = if (cellDepth > 0) cell else para

        fun flushPending() {
            blocks.addAll(pending)
            pending.clear()
        }

        fun endParagraph() {
            if (cellDepth > 0) {
                cell.append(' ')
            } else {
                val t = para.toString().trim()
                if (t.isNotEmpty()) blocks.add(Block.Text(t))
                para.setLength(0)
                flushPending()
            }
        }

        fun addImage(rId: String?) {
            if (rId == null) return
            val bmp = imageFor(rId)
            if (bmp != null) pending.add(Block.Image(bmp))
            else target().append(" [công thức] ")
        }

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(docBytes.inputStream(), "utf-8")

        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "t" -> inText = true
                    "tab" -> target().append('\t')
                    "br", "cr" -> target().append('\n')
                    "tc" -> { cellDepth++; cell.setLength(0) }
                    "tr" -> row.clear()
                    "blip" -> addImage(parser.getAttributeValue(NS_R, "embed"))
                    "imagedata" -> addImage(parser.getAttributeValue(NS_R, "id"))
                }
                XmlPullParser.TEXT -> if (inText) target().append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "p" -> endParagraph()
                    "tc" -> {
                        cellDepth--
                        row.add(cell.toString().trim())
                        cell.setLength(0)
                    }
                    "tr" -> {
                        val line = row.filter { it.isNotEmpty() }.joinToString("   |   ")
                        if (line.isNotEmpty()) blocks.add(Block.Text(line))
                        flushPending()
                    }
                }
            }
            ev = parser.next()
        }
        if (para.isNotEmpty()) endParagraph()
        return blocks
    }

    private fun parseRels(bytes: ByteArray?): Map<String, String> {
        val map = HashMap<String, String>()
        if (bytes == null) return map
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(bytes.inputStream(), "utf-8")
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.getAttributeValue(null, "Id")
                val target = p.getAttributeValue(null, "Target")
                if (id != null && target != null) {
                    map[id] = if (target.startsWith("/")) target.substring(1) else "word/$target"
                }
            }
            ev = p.next()
        }
        return map
    }

    private fun decode(bytes: ByteArray, maxWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null   // WMF/EMF không giải mã được
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565   // nhẹ hơn một nửa so với ARGB
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
