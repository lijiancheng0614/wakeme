package com.wakeme.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.wakeme.audio.Utterance
import com.wakeme.audio.VoiceGate
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 自己开麦。
 *
 * 为什么不用系统 SpeechRecognizer：这台 PICO 的 ASR 是 Qualcomm 的离线 DSP 方案，
 * 系统里只有个 3.3MB 的壳，模型没随设备出货（`/vendor/etc/qasr` 不存在），
 * 一 startListening 就在服务端 initSession 抛 INVALID，客户端永远收不到任何词。
 * 也就是说这条路在真机上是死的，不是参数没配对。
 *
 * 所以这里直接吃 AudioRecord 的 PCM，用 [VoiceGate] 判"你有没有开口"。
 * 拿到的是电平，不是词 —— 对这间屋子的玩法来说够用：你对着它喊，它应你。
 */
class MicSource(private val context: Context) {

    companion object {
        private const val TAG = "WakeMe"
        private const val SAMPLE_RATE = 16000
        private const val FRAME = 320              // 20ms
        private const val LEVEL_EVERY = 3         // 每 60ms 回报一次电平，界面不用 50fps 刷新
        private const val ALIVE_EVERY = 50        // 每 1s 打一条存活日志，证明麦在出数
    }

    /** 0..1，给界面画电平条。它同时是"麦克风真的有信号"的唯一肉眼证据 */
    private val levelState = androidx.compose.runtime.mutableStateOf(0f)

    var level: Float
        get() = levelState.value
        private set(v) { levelState.value = v }

    var onSpeech: ((Utterance) -> Unit)? = null
    var onFail: ((String) -> Unit)? = null

    val permissionOk: Boolean
        get() = runCatching {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    @Volatile
    private var running = false
    private var record: AudioRecord? = null
    private var thread: Thread? = null

    fun start() {
        if (running) return
        if (!permissionOk) {
            onFail?.invoke("没有录音权限，点面板「开麦」重新授权")
            return
        }
        val minBuf = runCatching {
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        }.getOrDefault(0)

        // 先 MIC 再 VOICE_RECOGNITION：后者在头显上有时被系统语音通路占着，
        // 打不开就退回最普通的麦克风
        val r = create(MediaRecorder.AudioSource.MIC, minBuf)
            ?: create(MediaRecorder.AudioSource.VOICE_RECOGNITION, minBuf)
        if (r == null) {
            onFail?.invoke("麦克风打不开（AudioRecord 初始化失败）")
            Log.e(TAG, "Mic.start -> AudioRecord 初始化失败 minBuf=$minBuf")
            return
        }
        record = r
        running = true
        Log.i(TAG, "Mic.start -> 采样 ${SAMPLE_RATE}Hz 单声道，minBuf=$minBuf，state=${r.state}")
        thread = Thread({ loop(r) }, "wakeme-mic").apply {
            isDaemon = true
            start()
        }
    }

    private fun create(source: Int, minBuf: Int): AudioRecord? = runCatching {
        val buf = maxOf(minBuf, FRAME * 2 * 16)
        val r = AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buf)
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { r.release() }
            Log.w(TAG, "Mic.create source=$source -> 没初始化成功")
            null
        } else {
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { r.release() }
                Log.w(TAG, "Mic.create source=$source -> startRecording 没生效")
                null
            } else {
                r
            }
        }
    }.getOrElse {
        Log.w(TAG, "Mic.create source=$source -> ${it.javaClass.simpleName}: ${it.message}")
        null
    }

    private fun loop(r: AudioRecord) {
        val gate = VoiceGate()
        val buf = ShortArray(FRAME)
        var frames = 0
        var bad = 0
        while (running) {
            val n = runCatching { r.read(buf, 0, FRAME) }.getOrElse { -1 }
            if (n <= 0) {
                // 读不到就退：继续空转只会刷屏，不如报出来让人知道
                if (++bad >= 25) {
                    Log.e(TAG, "Mic.loop -> 连续读不到数据（最后一次 $n），停麦")
                    onFail?.invoke("麦克风读不到数据（$n），检查是否有别的应用占着麦克风")
                    break
                }
                continue
            }
            bad = 0
            var acc = 0.0
            for (i in 0 until n) {
                val v = buf[i].toDouble()
                acc += v * v
            }
            val rms = sqrt(acc / n)
            val db = if (rms < 1.0) -90f else (20.0 * log10(rms / 32768.0)).toFloat()

            val u = gate.push(db)
            frames++
            if (frames % LEVEL_EVERY == 0) {
                // -60..-10 dBFS 映射成 0..1
                level = ((db + 60f) / 50f).coerceIn(0f, 1f)
            }
            if (frames % ALIVE_EVERY == 0) {
                Log.i(TAG, "Mic alive db=${"%.1f".format(db)} floor=${"%.1f".format(gate.floor)} gate=${"%.1f".format(gate.gate)}")
            }
            if (u != null) {
                Log.i(
                    TAG,
                    "Mic speech dur=${"%.2f".format(u.seconds)}s peak=${"%.1f".format(u.peakDb)}dB rms=${"%.1f".format(u.rmsDb)}dB",
                )
                onSpeech?.invoke(u)
            }
        }
        runCatching { r.stop() }
        runCatching { r.release() }
        Log.i(TAG, "Mic.loop -> 退出")
    }

    fun stop() {
        running = false
        runCatching { record?.stop() }
        thread?.let { runCatching { it.join(400) } }
        thread = null
        record = null
        level = 0f
    }
}