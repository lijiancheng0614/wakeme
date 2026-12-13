package com.wakeme.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 语音和扫描这两件事，都只有"一个当前实现"。
 *
 * 放在一个门房类里，是因为他们都有生命周期（麦克风不能一直开着、扫描不能并发跑两遍），
 * 而这些东西写进 Compose 里会变成一堆 remember + LaunchedEffect 互相踩。
 */
object SpeechHub {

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

    /** 扫一遍房间，扫到就换掉场景，扫不到就留着演示房间 */
    fun scanRoom(scope: CoroutineScope) {
        if (Game.scanning) return
        Game.scanning = true
        scope.launch {
            val (r, report) = RoomScan.scan()
            Game.scanning = false
            Game.report = report
            r.onSuccess { items ->
                if (items.isEmpty()) {
                    Game.replaceRoom(com.wakeme.render.DemoRoom.items(), "没扫到语义网格，先用演示房间")
                } else {
                    Game.replaceRoom(items, "你家的房间（语义网格 ${items.size} 件）")
                }
            }.onFailure {
                Game.scanning = false
                Game.replaceRoom(com.wakeme.render.DemoRoom.items(), "扫描失败：${it.message ?: "未知"}")
            }
        }
    }
}
