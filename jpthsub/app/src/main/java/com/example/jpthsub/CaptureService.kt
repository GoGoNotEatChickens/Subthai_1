package com.example.jpthsub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.Executors

/**
 * ท่อประมวลผล: เสียงที่เล่นในเครื่อง -> Vosk (ญี่ปุ่น) -> ML Kit (ญี่ปุ่น->ไทย) -> ซับลอย
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.example.jpthsub.STOP"
        private const val CHANNEL_ID = "capture"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 16000
        private const val TAG = "JpThSub"
    }

    @Volatile private var running = false
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var worker: Thread? = null
    private var overlay: SubtitleOverlay? = null
    private var translator: Translator? = null
    private val translateExec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY

        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        // ต้องเรียก startForeground (type mediaProjection) ก่อนขอ MediaProjection
        startForeground(
            NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(code, data)
        // Android 14+ ต้อง register callback ก่อนเริ่มจับเสียง
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSelf() } }
        }, main)
        projection = mp

        overlay = SubtitleOverlay(this).also { it.show() }
        running = true
        worker = Thread({ pipeline(mp) }, "jpthsub-pipeline").also { it.start() }
        return START_NOT_STICKY
    }

    private fun pipeline(mp: MediaProjection) {
        val ov = overlay ?: return
        var model: Model? = null
        var recognizer: Recognizer? = null
        try {
            // 1) โมเดลถอดเสียง
            ov.setThai("กำลังเตรียมโมเดลเสียง...")
            val dir = ModelManager.ensureVosk(this) { pct ->
                ov.setThai("กำลังดาวน์โหลดโมเดลเสียงญี่ปุ่น $pct%")
            }
            model = Model(dir.absolutePath)
            recognizer = Recognizer(model, SAMPLE_RATE.toFloat())

            // 2) โมเดลแปลภาษา
            ov.setThai("กำลังเตรียมโมเดลแปลภาษา...")
            val tr = Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.JAPANESE)
                    .setTargetLanguage(TranslateLanguage.THAI)
                    .build()
            )
            translator = tr
            Tasks.await(tr.downloadModelIfNeeded(DownloadConditions.Builder().build()))

            // 3) เริ่มจับเสียงที่เล่นในเครื่อง
            val captureCfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val rec = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuf, SAMPLE_RATE * 2))
                .setAudioPlaybackCaptureConfig(captureCfg)
                .build()
            record = rec
            rec.startRecording()
            ov.setJapanese("")
            ov.setThai("พร้อมแล้ว — เล่นวิดีโอได้เลย")

            val buf = ShortArray(SAMPLE_RATE / 5) // 200 มิลลิวินาที
            var lastPartial = ""
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (recognizer.acceptWaveForm(buf, n)) {
                    val text = clean(JSONObject(recognizer.result).optString("text"))
                    lastPartial = ""
                    if (text.isNotEmpty()) {
                        ov.setJapanese(text)
                        translateAsync(tr, text, ov)
                    }
                } else {
                    val partial = clean(JSONObject(recognizer.partialResult).optString("partial"))
                    if (partial.isNotEmpty() && partial != lastPartial) {
                        lastPartial = partial
                        ov.setJapanese(partial)
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "pipeline failed", e)
            ov.setThai("เกิดข้อผิดพลาด: ${e.message}")
        } finally {
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }
    }

    /** Vosk ใส่ช่องว่างระหว่างคำภาษาญี่ปุ่น ต้องเอาออกก่อนแปล */
    private fun clean(s: String) = s.replace(" ", "").trim()

    private fun translateAsync(tr: Translator, text: String, ov: SubtitleOverlay) {
        translateExec.execute {
            try {
                val th = Tasks.await(tr.translate(text))
                if (running) ov.setThai(th)
            } catch (e: Exception) {
                Log.w(TAG, "translate failed", e)
            }
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "ซับไทย", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("กำลังแปลซับไทย")
            .setContentText("จับเสียงจากวิดีโอที่เล่นอยู่")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "หยุด", stop).build())
            .build()
    }

    override fun onDestroy() {
        running = false
        runCatching { worker?.join(1500) }
        runCatching { record?.stop() }
        runCatching { record?.release() }
        runCatching { projection?.stop() }
        runCatching { translator?.close() }
        translateExec.shutdownNow()
        overlay?.hide()
        super.onDestroy()
    }
}
