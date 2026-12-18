package com.wakeme.app

import android.util.Log
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider

/**
 * 手柄。
 *
 * 只有一个用处：兜底唤醒。
 *
 * 这个作品成立要靠"你喊它它应你"，而真机上的声音链路比想象的脆 ——
 * 系统 ASR 没有模型、麦克风还会被路由到没连上的设备。要是这两条同时不通，
 * 人站在屋里喊十遍什么都没发生，那就不是作品了。
 * 所以留一条一定能走通的路：拿手柄按 A，等同于喊了一声。
 */
object Pad {

    private const val TAG = "WakeMe"

    private val provider = ControllerTrackingProvider()
    private var started = false

    fun start() {
        if (started) return
        started = true
        runCatching {
            val r = provider.start()
            provider.addControllerActionListener { data: ControllerActionData ->
                val pressed = data.left?.aButtonPressed == true ||
                    data.right?.aButtonPressed == true ||
                    data.left?.triggerPressed == true ||
                    data.right?.triggerPressed == true
                if (pressed) Game.shout(0f)
            }
            Log.i(TAG, "Pad.start -> $r")
        }.onFailure { Log.w(TAG, "Pad.start 失败：${it.message}") }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { provider.stop() }
    }
}