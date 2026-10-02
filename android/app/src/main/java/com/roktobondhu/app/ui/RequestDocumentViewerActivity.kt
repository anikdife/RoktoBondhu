package com.roktobondhu.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.roktobondhu.app.R
import java.io.File

class RequestDocumentViewerActivity : AppCompatActivity() {
    private val renderedPages = mutableListOf<Bitmap>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        val mime = intent.getStringExtra(EXTRA_MIME).orEmpty()
        val file = path?.let(::File)
        if (file == null || !file.isFile || !file.canonicalPath.startsWith(cacheDir.canonicalPath)) {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(17, 26, 23))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.request_form_read_only)
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 22, 24, 22)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

        val pages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(12, 8, 12, 20)
        }
        root.addView(ScrollView(this).apply { addView(pages) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        if (mime == "application/pdf") renderPdf(file, pages) else renderImage(file, pages)
    }

    private fun renderImage(file: File, container: LinearLayout) {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return
        renderedPages += bitmap
        container.addView(ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
        }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun renderPdf(file: File, container: LinearLayout) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val pageCount = minOf(renderer.pageCount, 20)
                repeat(pageCount) { index ->
                    renderer.openPage(index).use { page ->
                        val targetWidth = resources.displayMetrics.widthPixels - 24
                        val targetHeight = (targetWidth.toFloat() / page.width * page.height).toInt()
                        val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        renderedPages += bitmap
                        container.addView(ImageView(this).apply {
                            adjustViewBounds = true
                            setPadding(0, 0, 0, 12)
                            setImageBitmap(bitmap)
                        }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        renderedPages.forEach { if (!it.isRecycled) it.recycle() }
        renderedPages.clear()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PATH = "document_path"
        const val EXTRA_MIME = "document_mime"
    }
}