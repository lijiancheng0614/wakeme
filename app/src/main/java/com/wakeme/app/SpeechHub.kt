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
    private var fails = 0

    fun startAutoListen() {
        if (autoListening) return
        autoListening = true
        fails = 0
        if (!listening) listenOnce()
    }

    fun stopAutoListen() {
        autoListening = false
        listenJob?.cancel()
        listenJob = null
        stop()
    }

    fun toggleAutoListen() {
        if (autoListening) stopAutoListen() else startAutoListen()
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
