package com.wakeme.app

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 这一台机器上，声音是怎么进来的 */
enum class InputMode {
    /** 还没试过 */
    PROBING,
    /** 系统语音识别可用：听得懂词，能判对错 */
    ASR,
    /** 系统识别起不来：自己开麦，听到你开口就算叫它 */
    VOICE,
    /** 麦克风都没开 */
    OFF,
}

/**
 * 语音和扫描这两件事，都只有"一个当前实现"。
 *
 * 放在一个门房类里，是因为他们都有生命周期（麦克风不能一直开着、扫描不能并发跑两遍），
 * 而这些东西写进 Compose 里会变成一堆 remember + LaunchedEffect 互相踩。
 */
object SpeechHub {

    private const val TAG = "WakeMe"

    /** 自动扫描：每 2 秒试一次，最多 30 次（约 60 秒） */
    private const val AUTO_ATTEMPTS = 30
    private const val AUTO_INTERVAL_MS = 2000L

    private var ctx: Context? = null
    private var android: AndroidSpeechSource? = null
    private var mic: MicSource? = null

    var sourceName by mutableStateOf("未初始化")
        private set

    /** 现在声音是怎么进来的。真机上是 VOICE —— 那台机器的系统 ASR 没有模型 */
    var inputMode by mutableStateOf(InputMode.PROBING)
        private set

    /** 麦克风电平 0..1，界面画成一条跳动的横条 */
    val micLevel: Float get() = mic?.level ?: 0f

    /** 正在收音 */
    var listening by mutableStateOf(false)
        private set

    /** 上一次的错误，界面上要让人看见，不能吞 */
    var error by mutableStateOf("")
        private set

    fun init(context: Context) {
        ctx = context.applicationContext
        val a = AndroidSpeechSource(context.applicationContext)
        android = a
        val m = MicSource(context.applicationContext)
        m.onSpeech = { u ->
            // 麦克风线程回调，切回主线程再动 UI 状态
            appScope.launch {
                Log.i(TAG, "Voice heard ${"%.2f".format(u.seconds)}s -> 唤醒正在被叫的那个")
                Game.shout(u.peakDb)
            }
        }
        m.onFail = { msg -> appScope.launch { error = msg; inputMode = InputMode.OFF } }
        mic = m
        sourceName = if (a.available) "系统语音识别（en-US）" else "没有语音识别服务，改成自己听声音"
    }

    /**
     * 这台机器到底能不能用系统语音识别。
     *
     * 不能靠 `SpeechRecognizer.isRecognitionAvailable` —— 它只看有没有绑上服务，
     * PICO 上是绑上了（QualcommSpeechService），可那个服务里没有模型，
     * 一 startListening 就在服务端 initSession 抛 INVALID。所以要真发一次请求，
     * 看它回 onReadyForSpeech 还是 onError。
     */
    private suspend fun probeAsr(): Boolean {
        val a = android ?: return false
        if (!a.available) return false
        val done = CompletableDeferred<Boolean>()
        a.onReady = { if (!done.isCompleted) done.complete(true) }
        a.start(
            onPartial = { if (!done.isCompleted) done.complete(true) },
            onFinal = { if (!done.isCompleted) done.complete(true) },
            onError = { if (!done.isCompleted) done.complete(false) },
        )
        val ok = withTimeoutOrNull(2500) { done.await() } ?: false
        a.onReady = null
        a.stop()
        Log.i(TAG, "Speech probe -> ${if (ok) "系统识别可用" else "系统识别不可用，改自己听"}")
        return ok
    }

    /**
     * 开一次麦（系统识别）。
     * 只收一句：说完就关 —— 常开麦克风在头显上很耗电，而且会一直听到你在跟别人说话。
     */
    fun listenOnce() {
        val a = android ?: return
        if (listening) return
        if (!a.available) {
            error = "这台设备没有语音识别，请打字"
            return
        }
        error = ""
        listening = true
        a.start(
            onPartial = { /* 中间结果先不用，等一句说完再判，避免半截词误伤 */ },
            onFinal = {
                listening = false
                a.stop()
                fails = 0
                Game.say(it)
                next()
            },
            onError = { msg ->
                listening = false
                a.stop()
                if (msg.isNotEmpty()) {
                    error = msg
                    fails++
                }
                if (fails >= 3) {
                    autoListening = false
                    if (error.isEmpty()) error = "连着三次没听清，自动收音先停了，点一下「开麦说」重来"
                } else {
                    next()
                }
            },
        )
    }

    /** 自动收音：说完一句就接着听下一句。这就是这个作品的主循环——喊名字，不用点按钮 */
    var autoListening by mutableStateOf(false)
        private set

    private var listenJob: Job? = null
    private var inputJob: Job? = null
    private var fails = 0

    fun startAutoListen() {
        if (autoListening) return
        autoListening = true
        fails = 0
        ensureInput()
    }

    fun stopAutoListen() {
        autoListening = false
        listenJob?.cancel()
        listenJob = null
        inputJob?.cancel()
        inputJob = null
        mic?.stop()
        stop()
    }

    fun toggleAutoListen() {
        if (autoListening) stopAutoListen() else startAutoListen()
    }

    /**
     * 保证"现在有人在听"。
     * 第一次进来要先探一次系统识别：能起来就走词匹配，起不来就直接吃麦克风电平。
     * 这个选择在整场里只做一次，之后不再反复试 —— 每次失败都要花两秒，
     * 玩家喊三遍没反应就走了。
     */
    private fun ensureInput() {
        if (!autoListening) return
        if (inputMode == InputMode.VOICE) {
            mic?.start()
            listening = true
            return
        }
        if (inputMode == InputMode.ASR) {
            if (!listening) listenOnce()
            return
        }
        if (inputJob?.isActive == true) return
        inputJob = appScope.launch {
            val ok = probeAsr()
            if (!autoListening) return@launch
            if (ok) {
                inputMode = InputMode.ASR
                sourceName = "系统语音识别（en-US）"
                listenOnce()
            } else {
                inputMode = InputMode.VOICE
                sourceName = "自己听声音（这台机器没有可用的语音识别）"
                error = ""
                // 系统识别器刚失败，麦克风还在它手里，等一下再抢
                delay(500)
                mic?.start()
                listening = true
                Log.i(TAG, "输入切到 VOICE，麦克风已开")
            }
        }
    }

    /** 一句结束到下一句之间留一点空，否则系统识别器会被连着创建销毁、直接报错 */
    private fun next() {
        if (!autoListening) return
        listenJob?.cancel()
        listenJob = appScope.launch {
            delay(700)
            if (autoListening && !listening) listenOnce()
        }
    }

    fun stop() {
        listening = false
        android?.stop()
    }

    /** 自动演示开关：录视频时用，每隔两秒半自己把正确答案说出来 */
    var auto by mutableStateOf(false)
        private set

    private var autoJob: kotlinx.coroutines.Job? = null

    fun toggleAuto(scope: CoroutineScope) {
        auto = !auto
        if (!auto) {
            autoJob?.cancel()
            autoJob = null
            return
        }
        autoJob = scope.launch {
            while (auto) {
                kotlinx.coroutines.delay(2500)
                val asked = Game.roll.asked
                if (asked == null) {
                    Game.askNearest(1f, 1.6f, 1.9f)
                } else {
                    Game.say(asked.word.en)
                }
            }
        }
    }

    /** 扫描进行中：正在试第几次（0 = 没在扫）。顶部的状态条靠它显示进度 */
    var scanAttempt by mutableStateOf(0)
        private set

    // 扫描不挂在 Compose 的 rememberCoroutineScope 上：进 Stage 后面板会被系统收起/重组，
    // 挂在界面上会把正在进行的扫描一起取消
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var scanJob: Job? = null

    /** 面板上的手动按钮：扫一遍，只试一次 */
    fun scanRoom() = startScan(attempts = 1)

    /**
     * 扫到房间之后要不要自动开麦。
     * 面板里那扇"窗"是给人看进度的，不该突然开始录；房间那一层才是要说话的地方。
     */
    var autoScanShouldListen = true

    /**
     * 进「房间」Stage（Full Space）之后自动调用。
     * 系统是"边看边建图"的：刚切到 Full Space 那几秒锚点/语义经常还是空的，
     * 所以每 2 秒重试，最多 60 秒；认出来就停。
     */
    fun autoScanRoom() = startScan(attempts = AUTO_ATTEMPTS)

    private fun startScan(attempts: Int) {
        if (scanJob?.isActive == true) return
        val c = ctx ?: return
        scanJob = appScope.launch {
            Game.scanning = true
            var ok = false
            try {
                for (i in 1..attempts) {
                    scanAttempt = i
                    val (r, report) = RoomScan.scan(c)
                    Game.report = report
                    // 房间边界跟着这次扫描走：第一视角要照着它画墙和地板
                    if (report.room != null) Game.roomBox = report.room
                    val items = r.getOrNull().orEmpty()
                    if (items.isNotEmpty()) {
                        Game.replaceRoom(items, "你家的房间（语义网格 ${items.size} 件）")
                        // 从"离你最近的那件"开始：你人在屋里，最近的就是抬头能看见的
                        Head.eye()?.let { Game.askNearest(it.pos.x, it.pos.y, it.pos.z) }
                        ok = true
                        break
                    }
                    // 在 Shared Space 里再等也不会变：等系统切到 Full Space 再来
                    if (report.space == "SHARED_SPACE") break
                    if (i < attempts) delay(AUTO_INTERVAL_MS)
                }
            } finally {
                scanAttempt = 0
                Game.scanning = false
                if (!ok) Game.markDemo("演示房间（没扫到你家）")
                // 认出来就自动开麦：这个作品的全部玩法就是"喊它的名字"，
                // 还要玩家先找按钮，等于把门锁了再把钥匙放在门里
                if (ok && autoScanShouldListen) startAutoListen()
            }
        }
    }
}
