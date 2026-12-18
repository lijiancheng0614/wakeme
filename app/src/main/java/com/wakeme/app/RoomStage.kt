package com.wakeme.app

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.spatial.ui.platform.containers.openStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 进「房间」Stage —— 这是让系统把空间切到 Full Space 的开关。
 *
 * 为什么非做这一步不可（真机日志和文档对上了才敢下结论）：
 *  - PICO 文档写明，读空间网格（MeshTrackingManager）的前提之一是「应用的空间状态为 Full Space」。
 *  - 我们只给启动 Activity 声明了平面 WindowContainer（Default），应用一直跑在 Shared Space 里。
 *    真机 WorldSpace 日志原话：`"space_status":"sharedspace"`；容器日志里也只有一个 Default。
 *  - Shared Space 下系统根本不提供空间网格：loadAllAnchors() 不报错，只是安静地返回空数组，
 *    真机面板上的扫描体检于是写着「状态 PAUSED · 锚点 0 · 三角面 0」。
 *  - 而 DSL 里的 `Stage(id = "room") { ... }` 只是登记 Stage 的内容，并不会自动打开；
 *    必须调 openStage("room", ...) 才会真的进 Full Space。
 */
object RoomStage {

    private const val TAG = "WakeMe"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 自动尝试过一次就别反复来（onResume 会走很多次）；失败时放开，下一次 onResume 还能再试 */
    private var autoTried = false
    private var opening = false

    /** 给面板看的：上一次进房间的结果 */
    var last by mutableStateOf("还没进过房间")
        private set

    /** 权限齐了就自动进一次「房间」Stage */
    fun enterOnce(activity: Activity) {
        if (autoTried || opening) return
        if (!Perms.granted(activity, Perms.SPATIAL_DATA)) return
        autoTried = true
        open(activity)
    }

    /** 面板上的「进房间」按钮：用户手动再进一次 */
    fun enter(context: Context) {
        if (opening) return
        autoTried = true
        open(context)
    }

    private fun open(context: Context) {
        opening = true
        scope.launch {
            // 等面板窗口真的画出来再开 Stage：onResume 紧跟 onCreate，系统容器可能还没就绪
            delay(400)
            val r = runCatching { context.openStage(id = STAGE_ROOM_ID, style = StageStyle.Progressive) }
            opening = false
            val res = r.getOrNull()
            when {
                r.isFailure -> {
                    last = "进房间出错：${r.exceptionOrNull()?.message ?: "未知"}"
                    autoTried = false
                    Game.note = last
                }
                res is OpenStageResult.Allowed -> {
                    last = "已进入房间（Full Space）"
                }
                res is OpenStageResult.NotAllowed -> {
                    last = "系统没让现在进房间（NotAllowed）"
                    autoTried = false
                    Game.note = last
                }
                res is OpenStageResult.Error -> {
                    last = "进房间失败：${res.code} ${res.reason}"
                    autoTried = false
                    Game.note = last
                }
                else -> {
                    last = "进房间结果未知：$res"
                    autoTried = false
                }
            }
            Log.i(TAG, "RoomStage.open -> $last")
        }
    }
}