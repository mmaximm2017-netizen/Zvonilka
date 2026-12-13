package ru.zvonilka.prototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.roundToInt

internal object VkShots {
    private val serial = AtomicLong(0)
    data class Row(val center: Int, val top: Int, val bottom: Int, val dark: Boolean)
    private fun gray(pixel: Int) = ((pixel shr 16 and 255)*30 + (pixel shr 8 and 255)*59 + (pixel and 255)*11)/100

    // Normalize only the detection grid. Avatar bytes come from the original image.
    fun locate(pixels: IntArray, h: Int): List<Row> {
        val rows = mutableListOf<Row>()
        fun at(x: Int,y: Int) = gray(pixels[y*712+x])
        fun runs(start: Int, end: Int, test: (Int)->Boolean): List<IntRange> {
            val result = mutableListOf<IntRange>()
            var first = -1
            for (y in start..end) {
                if (y < end && test(y)) {
                    if (first < 0) first = y
                } else if (first >= 0) {
                    result.add(first until y)
                    first = -1
                }
            }
            return result
        }
        // A complete message icon anchors each row, even when there is no subtitle.
        val icons = runs(0,h) { y ->
            val bg = at(610,y)
            var hits = 0
            for (x in 622..680) if (abs(at(x,y)-bg)>150) hits++
            hits >= 3
        }
        for (icon in icons) {
            if (icon.last-icon.first !in 35..50) continue
            val y = (icon.first+icon.last)/2
            if (y<57 || y+57>=h) continue
            val bg = at(610,y)
            val dark = bg<128
            val lines = runs(y-43,y+24) { line ->
                var hits = 0
                for (x in 165..522) if (abs(at(x,line)-bg)>158) hits++
                hits>=6
            }
            val name = lines.firstOrNull { it.last-it.first in 14..38 && it.first<=y-5 } ?: continue
            rows.add(Row(y,name.first-4,name.last+5,dark))
        }
        return rows
    }

    @Synchronized private fun prepare(context: Context): File {
        val root = File(context.filesDir,"vk-ocr-1")
        val dir = File(root,"tessdata")
        dir.mkdirs()
        val model = File(dir,"rus.traineddata")
        if (!model.exists()) {
            val tmp = File(dir,"rus.tmp")
            context.assets.open("rus.traineddata").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            check(tmp.renameTo(model))
        }
        return root
    }

    private fun readName(tess: TessBaseAPI, p: IntArray, row: Row): String {
        val w = 366
        val h = row.bottom-row.top
        val bw = IntArray(w*h) { i ->
            val v = gray(p[(row.top+i/w)*712+161+i%w])
            if (if(row.dark) v>146 else v<144) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        val raw = Bitmap.createBitmap(bw,w,h,Bitmap.Config.ARGB_8888)
        val large = Bitmap.createScaledBitmap(raw,w*3,h*3,true)
        return try {
            tess.setImage(large)
            tess.getUTF8Text().orEmpty().replace(Regex("[^А-Яа-яЁёA-Za-z ’'-]")," ")
                .trim().replace(Regex("\\s+")," ").take(64)
        } finally { tess.clear(); large.recycle(); raw.recycle() }
    }

    private fun scan(context: Context, uri: Uri, tess: TessBaseAPI?): List<VkFriend> {
        val original = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_ ->
            val width = info.size.width
            val height = info.size.height
            require(width>=320 && height.toLong()<=width*12L)
            val scale = minOf(1.0,1440.0/width,6500.0/height)
            decoder.setTargetSize((width*scale).roundToInt(),(height*scale).roundToInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        try {
            val h = (original.height*712.0/original.width).roundToInt().coerceAtLeast(1)
            val grid = Bitmap.createScaledBitmap(original,712,h,true)
            val p = IntArray(712*h)
            grid.getPixels(p,0,712,0,0,712,h)
            if (grid !== original) grid.recycle()
            val k = original.width/712.0
            return locate(p,h).map { row ->
                val name = tess?.let { runCatching { readName(it,p,row) }.getOrNull() }.orEmpty()
                val side = (110*k).roundToInt()
                val face = Bitmap.createBitmap(original,(32*k).roundToInt(),((row.center-55)*k).roundToInt(),side,side)
                val bytes = try { ByteArrayOutputStream().use { out ->
                    check(face.compress(Bitmap.CompressFormat.JPEG,96,out));out.toByteArray()
                } } finally { face.recycle() }
                val id = serial.decrementAndGet()
                VkFriend(id,name.ifBlank { "Аватар ${-id}" },null,bytes)
            }
        } finally { original.recycle() }
    }

    suspend fun load(context: Context, uris: List<Uri>, progress: suspend (Int)->Unit): List<VkFriend> {
        val tess = try {
            val folder = prepare(context)
            val engine = TessBaseAPI()
            if (engine.init(folder.absolutePath,"rus")) {
                engine.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_LINE)
                engine
            } else { engine.recycle(); null }
        } catch (_: LinkageError) { null } catch (_: Exception) { null }
        val result = mutableListOf<VkFriend>()
        try {
            for ((index,uri) in uris.withIndex()) {
                currentCoroutineContext().ensureActive()
                progress(index+1)
                try { result.addAll(scan(context,uri,tess)) } catch (_: Exception) { continue }
                if (result.size>=500) break
            }
        } finally { tess?.recycle() }
        return result.distinctBy { it.localPhoto.contentHashCode() }.take(500)
    }
}
