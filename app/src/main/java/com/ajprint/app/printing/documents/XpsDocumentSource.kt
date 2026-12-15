package com.ajprint.app.printing.documents

import android.graphics.Bitmap
import com.ajprint.app.printing.core.PrintDocumentMetadata
import com.ajprint.app.printing.core.PrintDocumentSource
import com.ajprint.app.printing.core.RenderTarget
import com.ajprint.app.printing.core.UnsupportedPrintFormatException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Validates an OpenXPS/XPS package and exposes its original bytes for native
 * pass-through to a printer that explicitly advertises XPS. It deliberately
 * does not claim to rasterize arbitrary XPS vector pages on Android.
 */
class XpsDocumentSource private constructor(
    private val packageBytes: ByteArray,
    override val pageCount: Int
) : PrintDocumentSource {
    override val metadata = PrintDocumentMetadata(sourceMimeType = "application/vnd.ms-xpsdocument")
    override fun renderPage(pageIndex: Int, target: RenderTarget): Bitmap {
        throw UnsupportedPrintFormatException(
            "This XPS file can be sent unchanged only to a printer that advertises native XPS support"
        )
    }
    override fun openOriginalDocumentStream(): InputStream = ByteArrayInputStream(packageBytes)
    override fun close() { /* ByteArrayInputStream owns no external resource. */ }

    companion object {
        private const val MAX_PACKAGE_BYTES = 64 * 1024 * 1024
        private const val MAX_ENTRIES = 10000

        fun open(input: InputStream): XpsDocumentSource {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > MAX_PACKAGE_BYTES) {
                    throw UnsupportedPrintFormatException("XPS package exceeds the 64 MB safety limit")
                }
                out.write(buffer, 0, n)
            }
            val bytes = out.toByteArray()
            var fixedPages = 0
            var hasContentTypes = false
            var entries = 0
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    if (entries > MAX_ENTRIES) throw UnsupportedPrintFormatException("XPS package contains too many entries")
                    if (entry.name == "[Content_Types].xml") hasContentTypes = true
                    if (entry.name.endsWith(".fpage", ignoreCase = true)) fixedPages++
                    zip.closeEntry()
                }
            }
            if (!hasContentTypes || fixedPages == 0) {
                throw UnsupportedPrintFormatException("File is not a valid XPS/OpenXPS package")
            }
            return XpsDocumentSource(bytes, fixedPages)
        }
    }
}
