package com.example.docreader

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class MainActivity : Activity() {

    private companion object {
        const val REQ_OPEN = 1
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    }

    private lateinit var container: FrameLayout
    private var pdfRenderer: PdfRenderer? = null
    private var pdfFd: ParcelFileDescriptor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val button = Button(this).apply {
            text = "Mở file (docx, pdf, txt, md, html)"
            setOnClickListener { pickFile() }
        }
        container = FrameLayout(this)
        root.addView(button, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(container, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        showMessage("Bấm \"Mở file\" để chọn tài liệu.")
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("text/plain", "text/markdown", "text/html", "application/pdf", DOCX_MIME)
            )
        }
        startActivityForResult(intent, REQ_OPEN)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK) {
            data?.data?.let { openFile(it) }
        }
    }

    private fun openFile(uri: Uri) {
        val name = displayName(uri).lowercase()
        // gỡ view cũ trước, rồi mới đóng PDF để adapter không đọc renderer đã đóng
        container.removeAllViews()
        closePdf()
        try {
            when {
                name.endsWith(".docx") || contentResolver.getType(uri) == DOCX_MIME ->
                    showDocx(uri)
                name.endsWith(".pdf") || contentResolver.getType(uri) == "application/pdf" ->
                    showPdf(uri)
                else -> showText(uri, name)
            }
        } catch (e: Exception) {
            showMessage("Không mở được file: ${e.message}")
        }
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx) ?: ""
        }
        return uri.lastPathSegment ?: ""
    }

    // ---------- DOCX ----------
    private fun showDocx(uri: Uri) {
        showMessage("Đang mở tài liệu...")
        Thread {
            val result: Any = try {
                contentResolver.openInputStream(uri)?.use { DocxReader.read(it, 900) }
                    ?: throw IllegalStateException("không đọc được file")
            } catch (e: Exception) {
                "Không mở được .docx: ${e.message}"
            }
            runOnUiThread {
                if (result is String) showMessage(result)
                else showBlocks(result as List<Block>)
            }
        }.start()
    }

    private fun showBlocks(blocks: List<Block>) {
        container.removeAllViews()
        if (blocks.isEmpty()) {
            showMessage("File không có nội dung hiển thị được.")
            return
        }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = BlockAdapter(blocks)
            setBackgroundColor(Color.WHITE)
        }
        container.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private inner class BlockAdapter(private val items: List<Block>) :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private inner class Holder(v: View) : RecyclerView.ViewHolder(v)

        override fun getItemCount(): Int = items.size
        override fun getItemViewType(position: Int): Int =
            if (items[position] is Block.Text) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view: View = if (viewType == 0) {
                TextView(parent.context).apply {
                    textSize = 16f
                    setTextColor(Color.BLACK)
                    setPadding(32, 12, 32, 12)
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                }
            } else {
                ImageView(parent.context).apply {
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_START
                    setPadding(32, 12, 32, 12)
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                }
            }
            return Holder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val b = items[position]) {
                is Block.Text -> (holder.itemView as TextView).text = b.s
                is Block.Image -> (holder.itemView as ImageView).setImageBitmap(b.bmp)
            }
        }
    }

    // ---------- TXT / MD / HTML ----------
    private fun showText(uri: Uri, name: String) {
        val text = contentResolver.openInputStream(uri)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() } ?: ""
        val isHtml = name.endsWith(".html") || name.endsWith(".htm")
        val html = if (isHtml) text else
            "<html><head><meta charset='utf-8'>" +
            "<meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
            "<body style='font-family:sans-serif;font-size:16px;line-height:1.5;padding:12px;" +
            "white-space:pre-wrap;word-wrap:break-word'>" + escape(text) + "</body></html>"

        val web = WebView(this).apply {
            settings.javaScriptEnabled = false   // tắt JS: nhẹ và an toàn hơn
            settings.blockNetworkLoads = true    // không tải tài nguyên mạng
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            setBackgroundColor(Color.WHITE)
            loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }
        container.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    // ---------- PDF ----------
    private fun showPdf(uri: Uri) {
        val fd = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("không đọc được file")
        pdfFd = fd
        val renderer = PdfRenderer(fd)
        pdfRenderer = renderer
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = PdfAdapter(renderer)
            setHasFixedSize(true)
            setBackgroundColor(Color.LTGRAY)
        }
        container.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private inner class PdfAdapter(private val renderer: PdfRenderer) :
        RecyclerView.Adapter<PdfAdapter.Holder>() {

        inner class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

        override fun getItemCount(): Int = renderer.pageCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val img = ImageView(parent.context).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_START
                setBackgroundColor(Color.WHITE)
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply {
                    setMargins(0, 0, 0, 16)
                }
            }
            return Holder(img)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val width = container.width.coerceAtLeast(480)
            val page = renderer.openPage(position)
            try {
                val height = width * page.height / page.width
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                holder.image.setImageBitmap(bmp)
            } finally {
                page.close()
            }
        }

        override fun onViewRecycled(holder: Holder) {
            // giải phóng bitmap ngay khi cuộn qua, giúp app nhẹ RAM
            (holder.image.drawable as? BitmapDrawable)?.bitmap?.recycle()
            holder.image.setImageDrawable(null)
        }
    }

    private fun showMessage(msg: String) {
        container.removeAllViews()
        container.addView(
            TextView(this).apply {
                text = msg
                gravity = Gravity.CENTER
                textSize = 16f
                setPadding(48, 48, 48, 48)
            },
            FrameLayout.LayoutParams(MATCH, MATCH)
        )
    }

    private fun closePdf() {
        pdfRenderer?.close()
        pdfFd?.close()
        pdfRenderer = null
        pdfFd = null
    }

    override fun onDestroy() {
        closePdf()
        super.onDestroy()
    }
}
