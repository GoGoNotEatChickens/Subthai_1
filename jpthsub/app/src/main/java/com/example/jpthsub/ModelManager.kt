package com.example.jpthsub

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** ดาวน์โหลดโมเดลถอดเสียงญี่ปุ่นของ Vosk ครั้งแรกครั้งเดียว แล้วเก็บไว้ในเครื่อง */
object ModelManager {

    private const val MODEL_NAME = "vosk-model-small-ja-0.22"
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"

    /** คืนโฟลเดอร์โมเดลที่พร้อมใช้ (เรียกจากเธรดพื้นหลังเท่านั้น) */
    fun ensureVosk(ctx: Context, onProgress: (Int) -> Unit): File {
        val base = File(ctx.filesDir, "vosk")
        val modelDir = File(base, MODEL_NAME)
        val marker = File(modelDir, ".complete")
        if (marker.exists()) return modelDir

        base.mkdirs()
        modelDir.deleteRecursively()

        val zip = File(ctx.cacheDir, "$MODEL_NAME.zip")
        val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.connect()
        require(conn.responseCode == 200) { "ดาวน์โหลดโมเดลไม่สำเร็จ (HTTP ${conn.responseCode})" }
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            FileOutputStream(zip).use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var last = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != last) { last = pct; onProgress(pct) }
                    }
                }
            }
        }

        val baseCanonical = base.canonicalPath
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val target = File(base, entry.name)
                // กัน zip-slip
                require(target.canonicalPath.startsWith(baseCanonical + File.separator)) {
                    "ไฟล์โมเดลไม่ปลอดภัย"
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { zin.copyTo(it) }
                }
            }
        }
        zip.delete()
        require(modelDir.isDirectory) { "โครงสร้างโมเดลไม่ถูกต้อง" }
        marker.writeText("ok")
        return modelDir
    }
}
