package com.wakeme.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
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
 *
 * 真机还踩到第二个坑：AudioRecord 明明 state=INITIALIZED、每秒都在出帧，
 * 但每一帧都是 0（`Mic alive db=-90.0` 一条不落）—— 系统把录音路由到了
 * 一个没连上的音频设备（aptxalsAudioMonitor 里 mAudioDeviceConnected: false）。
 * 所以这里不能"打开就假设有声音"：要挑设备、要试参数、要真看见非零样本才算通。
 */
class MicSource(private val context: Context) {

    companion object {
        private const val TAG = "WakeMe"
        private const val LEVEL_EVERY = 3
        private const val ALIVE_EVERY = 50
        /** 探测一个参数组合读多久：0.6 秒足够判断"是不是全静音" */
        private const val PROBE_FRAMES = 30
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

    /** 20ms 对应多少样本，采样率变了要跟着变 */
    private var step = 320

    private data class Cfg(val source: Int, val rate: Int)

    fun start() {
        if (running) return
        if (!permissionOk) {
            onFail?.invoke("没有录音权限，点面板「开麦」重新授权")
            return
        }
        running = true
        thread = Thread({ runLoop() }, "wakeme-mic").apply {
            isDaemon = true
            start()
        }
    }

    private fun builtinMic(): AudioDeviceInfo? = runCatching {
        val am = context.getSystemService(AudioManager::class.java)
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        Log.i(TAG, "Mic devices -> " + inputs.joinToString { "${it.type}:${it.productName}" })
        inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            ?: inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
    }.getOrNull()

    /**
     * 按可能性从高到低试参数，第一个真能读到非零样本的就用它。
     * 安静房间的底噪也在 -60dB 上下（rms 几十），读到全 0 只可能是路由或参数问题，
     * 不可能是"屋里太安静"。
     */
    private fun openWorking(): AudioRecord? {
        val device = builtinMic()
        val cfgs = listOf(
            Cfg(MediaRecorder.AudioSource.MIC, 48000),
            Cfg(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000),
            Cfg(MediaRecorder.AudioSource.MIC, 16000),
            Cfg(MediaRecorder.AudioSource.DEFAULT, 48000),
            Cfg(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 48000),
            Cfg(MediaRecorder.AudioSource.UNPROCESSED, 48000),
            // 头显上语音通路走的是 VOICE_RECOGNITION，48k 再兜一次：
            // 有的固件只在 48k 下才把内置麦接进来
            Cfg(MediaRecorder.AudioSource.VOICE_RECOGNITION, 48000),
        )
        for (c in cfgs) {
            val r = open(c, device) ?: continue
            val peak = probeLevel(r, c.rate)
            if (peak > 1.0) {
                step = (c.rate / 50).coerceAtLeast(160)
                Log.i(TAG, "Mic.start -> src=${c.source} rate=${c.rate} dev=${device?.type} peakRms=${"%.1f".format(peak)}")
                return r
            }
            Log.w(TAG, "Mic.probe src=${c.source} rate=${c.rate} -> 全静音 peakRms=${"%.1f".format(peak)}，换下一个")
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun open(c: Cfg, device: AudioDeviceInfo?): AudioRecord? = runCatching {
        val minBuf = AudioRecord.getMinBufferSize(
            c.rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bytes = maxOf(minBuf, c.rate / 50 * 2 * 8)
        val b = AudioRecord.Builder()
            // setContext 才让系统按本应用的隐私策略分配输入设备
            .setContext(context)
            .setAudioSource(c.source)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(c.rate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bytes)
        runCatching { b.setPrivacySensitive(false) }
        val r = b.build()
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { r.release() }
            Log.w(TAG, "Mic.open src=${c.source} rate=${c.rate} -> 没初始化成功")
            return null
        }
        if (device != null) {
            val ok = runCatching { r.setPreferredDevice(device) }.getOrDefault(false)
            if (!ok) Log.w(TAG, "Mic.open -> setPreferredDevice 失败，用系统默认输入")
        }
        r.startRecording()
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            runCatching { r.release() }
            Log.w(TAG, "Mic.open src=${c.source} rate=${c.rate} -> startRecording 没生效")
            return null
        }
        r
    }.getOrElse {
        Log.w(TAG, "Mic.open src=${c.source} rate=${c.rate} -> ${it.javaClass.simpleName}: ${it.message}")
        null
    }

    /** 读 PROBE_FRAMES 帧，返回这段时间最大的 rms（>1 说明真有声音进来） */
    private fun probeLevel(r: AudioRecord, rate: Int): Double {
        val n = (rate / 50).coerceAtLeast(160)
        val buf = ShortArray(n)
        var peak = 0.0
        repeat(PROBE_FRAMES) {
            val got = runCatching { r.read(buf, 0, n) }.getOrElse { -1 }
            if (got <= 0) return@repeat
            var acc = 0.0
            for (i in 0 until got) {
                val v = buf[i].toDouble()
                acc += v * v
            }
            val rms = sqrt(acc / got)
            if (rms > peak) peak = rms
            val db = if (rms < 1.0) -90f else (20.0 * log10(rms / 32768.0)).toFloat()
            level = ((db + 60f) / 50f).coerceIn(0f, 1f)
        }
        return peak
    }

    private fun runLoop() {
        // 外层循环：一套参数失效（被抢占、设备切换）就重挑，但不要递归，
        // 一晚上静音会递归到栈溢出
        while (running) {
            if (session()) return
            if (running) Thread.sleep(1500)
        }
    }

    /** 跑一段录音会话，返回 true 表示"已经没必要再试了" */
    private fun session(): Boolean {
        val r = openWorking()
        if (r == null) {
            Log.e(TAG, "Mic.loop -> 所有参数组合都读不到声音")
            onFail?.invoke("麦克风连不上：所有输入参数都只返回静音，检查头显麦克风是否被别的应用占着")
            running = false
            return true
        }
        record = r
        val buf = ShortArray(step)
        val gate = VoiceGate(frameSec = 0.02f)
        var frames = 0
        var zeros = 0
        var bad = 0
        while (running) {
            val n = runCatching { r.read(buf, 0, step) }.getOrElse { -1 }
            if (n <= 0) {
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

            // 运行中再次变成全静音（设备切换、被抢占）：重挑一遍参数，别一直空转
            if (rms < 1.0) {
                if (++zeros >= 150) {
                    Log.w(TAG, "Mic.loop -> 连续 3 秒全是静音，重新挑输入参数")
                    break
                }
            } else {
                zeros = 0
            }

            val db = if (rms < 1.0) -90f else (20.0 * log10(rms / 32768.0)).toFloat()
            val u = gate.push(db)
            frames++
            if (frames % LEVEL_EVERY == 0) level = ((db + 60f) / 50f).coerceIn(0f, 1f)
            if (frames % ALIVE_EVERY == 0) {
                Log.i(TAG, "Mic alive db=${"%.1f".format(db)} floor=${"%.1f".format(gate.floor)} gate=${"%.1f".format(gate.gate)}")
            }
            if (u != null) {
                Log.i(TAG, "Mic speech dur=${"%.2f".format(u.seconds)}s peak=${"%.1f".format(u.peakDb)}dB rms=${"%.1f".format(u.rmsDb)}dB")
                onSpeech?.invoke(u)
            }
        }
        runCatching { r.stop() }
        runCatching { r.release() }
        record = null
        Log.i(TAG, "Mic.loop -> 退出（running=$running）")
        return false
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