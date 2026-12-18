package com.wakeme.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 语音和扫描这两件事，都只有"一个当前实现"。
 *
 * 放在一个门房类里，是因为他们都有生命周期（麦克风不能一直开着、扫描不能并发跑两遍），
 * 而这些东西写进 Compose 里会变成一堆 remember + LaunchedEffect 互相踩。
 */
object SpeechHub {

    /** 自动扫描：每 2 秒试一次，最多 30 次（约 60 秒） */
    private const val AUTO_ATTEMPTS = 30
    private const val AUTO_INTERVAL_MS = 2000L

    private var ctx: Context? = null
    private var android: AndroidSpeechSource? = null

    var sourceName by mutableStateOf("未初始化")
        private set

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
        sourceName = if (a.available) "系统语音识别（en-US）" else "没有语音识别服务，用打字"
    }

    /**
     * 开一次麦。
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
                Game.say(it)
            },
            onError = { msg ->
                listening = false
                a.stop()
                if (msg.isNotEmpty()) error = msg
            },
        )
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
                    val items = r.getOrNull().orEmpty()
                    if (items.isNotEmpty()) {
                        Game.replaceRoom(items, "你家的房间（语义网格 ${items.size} 件）")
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
            }
        }
    }
}
