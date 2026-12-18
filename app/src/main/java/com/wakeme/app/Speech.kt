package com.wakeme.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 听到一句话。
 *
 * 这一层刻意做薄：上层只关心"听到一段文字"，
 * 底下是系统识别、PICO 原生识别、还是演示时我打进去的字，他不用知道。
 * 后面接真机 ASR 时只要再写一个实现，游戏逻辑一行都不用改。
 */
interface SpeechSource {
    val title: String
    val available: Boolean

    fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit)
    fun stop()
}

/**
 * 系统语音识别。
 *
 * 头显上是离线的、短句、单人说话，条件比手机好，所以直接把系统那套拿来用。
 * 中文/英文都开着——玩家可能先用中文叫一次（那样也算唤醒，只是会被记下来"下次说英文"）。
 */
class AndroidSpeechSource(private val context: Context) : SpeechSource {

    override val title = "系统语音识别"

    override val available: Boolean
        get() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    private var recognizer: SpeechRecognizer? = null

    /** 服务端真的起来了才回调它。用来判断这台机器的 ASR 到底能不能用 */
    var onReady: (() -> Unit)? = null

    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        stop()
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (r == null) {
            onError("这台设备没有语音识别服务")
            return
        }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                onReady?.invoke()
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                // 没听懂是最常见的结果，不算错误，回到"等你说"
                onError(if (error == SpeechRecognizer.ERROR_NO_MATCH) "" else "识别中断（$error）")
            }

            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (text.isNotBlank()) onFinal(text) else onError("")
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (text.isNotBlank()) onPartial(text)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        runCatching { r.startListening(intent) }
            .onFailure { onError("麦克风没打开：${it.message}") }
    }

    override fun stop() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}

/**
 * 演示模式：没人说话也能把整场演完。
 *
 * 录投稿视频的时候屋里可能很吵，或者我就是要一遍不差地把 16 个词都点亮。
 * 他做的事很简单——等一会儿，然后把正确答案说出来。
 */
class ScriptedSource(private val delaySec: Float = 2.4f) : SpeechSource {
    override val title = "演示（自动应答）"
    override val available = true

    private var job: Job? = null
    private var scope: CoroutineScope? = null

    fun bind(scope: CoroutineScope) {
        this.scope = scope
    }

    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        val s = scope ?: return
        job?.cancel()
        job = s.launch {
            delay((delaySec * 1000).toLong())
            val word = Game.roll.asked?.word?.en ?: return@launch
            onFinal(word)
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
    }
}
