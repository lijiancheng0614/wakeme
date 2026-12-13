package com.wakeme.app

import android.content.Context
import android.os.Build
import android.util.Log

/**
 * 这台机器到底能不能走正门。
 *
 * 早先只问了一句"厂商是不是 PICO"，结果在 PICO 模拟器上翻了车：
 * 品牌是 PICO、空间服务也在，可系统根本没有注册 WindowContainer(Default)，
 * 一进 LaunchActivity 就在系统事务里抛 IllegalStateException —— 连 catch 的机会都不给。
 *
 * 所以现在分三层问，任何一层说不行就去侧门：
 *
 *  1. 有没有空间服务（非 PICO 设备 / AOSP 上根本没有）
 *  2. 是不是模拟器（PICO 模拟器拿不到容器，官方也说过空间交互没法可靠自动化）
 *  3. 上次是不是在这儿崩过（崩一次就记住，下次别再撞同一堵墙）
 *
 * 三层都过才走正门。这不是"降级保平安"，是"别在用户面前闪退"——
 * 正门侧门跑的是同一套 core，差的只是房间从哪来、话从哪来。
 */
object SpatialRuntime {

    private const val TAG = "SpatialRuntime"
    private const val PREF = "wakeme.spatial"
    private const val KEY_DOWNGRADED = "downgraded"

    /** 上一次判定为降级，给界面显示用 */
    @Volatile
    var degraded: Boolean = false
        private set

    /** 为什么降级。给侧门顶上那行小字用，说人话 */
    @Volatile
    var reason: String = ""
        private set

    /**
     * @param forceSpatial 调试用：明确要求走正门（真机上验空间能力时用）
     */
    fun available(ctx: Context, forceSpatial: Boolean = false): Boolean {
        if (forceSpatial) {
            Log.i(TAG, "forceSpatial：跳过探测，直接走正门")
            return true
        }

        val app = ctx.applicationContext

        if (!hasPicoSpatial(app)) {
            return degrade("这台设备没有 PICO 空间服务")
        }

        if (isEmulator()) {
            return degrade("模拟器里拿不到空间容器，先用演示房间")
        }

        if (remembered(app)) {
            return degrade("上次在这儿没建起空间容器，这次直接进演示房间")
        }

        reason = ""
        degraded = false
        return true
    }

    fun markDegraded() {
        degraded = true
        if (reason.isEmpty()) reason = "这台设备没有 PICO 空间服务"
    }

    /**
     * 崩过一次就记住，下次启动直接去侧门，不让用户看第二次闪退。
     *
     * 只在"确实是空间容器的问题"时记；别的异常该崩就崩——
     * 把真 bug 也吞掉，等于给自己埋雷。
     */
    fun rememberFailure(ctx: Context, t: Throwable) {
        if (!isContainerFailure(t)) return
        runCatching {
            ctx.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_DOWNGRADED, true)
                .apply()
            Log.w(TAG, "记下了：这台机器建不起空间容器（${t.javaClass.simpleName}: ${t.message}）")
        }
    }

    /** 容器建不起来的几种长相：系统抛的、SDK 抛的，栈里都会带这些词 */
    fun isContainerFailure(t: Throwable): Boolean {
        var e: Throwable? = t
        var hops = 0
        while (e != null && hops < 8) {
            val msg = e.message.orEmpty()
            if (msg.contains("WindowContainer") ||
                msg.contains("SpatialContainer") ||
                e.javaClass.name.contains("SpatialContainerManager")
            ) return true
            e = e.cause
            hops++
        }
        // R8 之后 message 可能被吃掉，那就看栈
        return runCatching { t.stackTraceToString() }.getOrDefault("").let {
            it.contains("SpatialContainerManager") || it.contains("WindowContainer")
        }
    }

    /** 调试用：把"崩过"这件事忘掉，重新试正门 */
    fun forget(ctx: Context) {
        runCatching {
            ctx.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().remove(KEY_DOWNGRADED).apply()
        }
    }

    // ---- 三层探测 ----

    private fun hasPicoSpatial(ctx: Context): Boolean {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".uppercase()
        if (brand.contains("PICO")) return true
        // 改名/山寨的 PICO 设备，或普通设备上另装了空间服务：能解析到这个包也算
        return runCatching {
            ctx.packageManager.getPackageInfo("com.pico.spatial.service", 0)
            true
        }.getOrDefault(false)
    }

    /**
     * 模拟器识别。
     *
     * 为什么单独拎出来：PICO 模拟器的品牌、空间服务、SDK 全是真的，
     * 只有容器是空的。光看包名分不出来，只能看这一层。
     */
    private fun isEmulator(): Boolean {
        val qemu = runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val get = cls.getMethod("get", String::class.java, String::class.java)
            listOf("ro.boot.qemu", "ro.kernel.qemu", "ro.boot.qemu.avd_name")
                .map { (get.invoke(null, it, "") as? String).orEmpty() }
        }.getOrDefault(emptyList())

        if (qemu.any { it == "1" || it.isNotEmpty() }) return true

        val hw = "${Build.HARDWARE} ${Build.PRODUCT} ${Build.DEVICE} ${Build.MODEL}".uppercase()
        return listOf("RANCHU", "GOLDFISH", "EMULATOR", "SDK_GPHONE", "VBOX").any { hw.contains(it) }
    }

    private fun remembered(ctx: Context): Boolean = runCatching {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_DOWNGRADED, false)
    }.getOrDefault(false)

    private fun degrade(why: String): Boolean {
        degraded = true
        reason = why
        Log.i(TAG, "走侧门：$why")
        return false
    }
}