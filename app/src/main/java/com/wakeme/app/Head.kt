package com.wakeme.app

import android.util.Log
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.wakeme.sem.V3

/** 头显此刻站在哪、朝哪看。第一视角渲染要的就是这两个数 */
data class Eye(val pos: V3, val fwd: V3)

/**
 * 读头显位姿。
 *
 * 为什么必须有这个：0.3.0 在头显里看着像"根本没扫我的房间"，其实扫描一直是通的
 * （真机日志 anchors=35 / 三角面 1510 / 认出 24 件），问题在画面上——
 * 相机被钉在演示房间那个固定机位（站在屋子靠门一侧往下看），
 * 于是你站在自己家里，看到的却是别人家尺寸的一间屋子。
 *
 * 人在屋里，眼睛就得当相机：位置用头显的，朝向用头显的，
 * 物体本来就摆在真实世界坐标上，这样转头看到的东西才对得上你身边的方位。
 */
object Head {

    private const val TAG = "WakeMe"

    private var provider: HMDTrackingProvider? = null
    private var started = false

    /** 上一次失败的原因，面板上要能看见 */
    var lastError: String = ""
        private set

    var state: String = "-"
        private set

    fun start(): Boolean {
        if (started) return true
        return runCatching {
            val p = HMDTrackingProvider()
            val r = p.start()
            provider = p
            started = true
            state = runCatching { p.state.name }.getOrDefault("UNKNOWN")
            Log.i(TAG, "Head.start -> $r, state=$state, support=${runCatching { p.supportState }.getOrNull()}")
            true
        }.getOrElse { e ->
            lastError = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "Head.start 失败：$lastError")
            false
        }
    }

    /**
     * 此刻的眼睛。读不到就返回 null，让调用方退回固定机位——
     * 宁可画面不动，也不要因为一次读不到就把一整帧黑掉。
     */
    fun eye(): Eye? {
        val p = provider ?: return null
        val data = runCatching { p.latestData }.getOrNull() ?: return null
        val pose = runCatching { data.hmdPose }.getOrNull() ?: return null
        val v = runCatching { pose.position }.getOrNull() ?: return null
        val q = runCatching { pose.rotation }.getOrNull() ?: return null

        val pos = V3(v.x, v.y, v.z)
        // 四元数转前向：把 (0,0,-1) 用 q 转过去
        val x = q.x; val y = q.y; val z = q.z; val w = q.w
        val fx = -2f * (x * z + w * y)
        val fy = -2f * (y * z - w * x)
        val fz = 2f * (x * x + y * y) - 1f
        val len = kotlin.math.sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-4f)
        return Eye(pos, V3(fx / len, fy / len, fz / len))
    }

    fun stop() {
        runCatching { provider?.stop() }
        provider = null
        started = false
    }
}