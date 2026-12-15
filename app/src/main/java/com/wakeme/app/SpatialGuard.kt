package com.wakeme.app

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.util.Log

/**
 * 万一还是崩了，至少崩得体面。
 *
 * 前置探测已经把"模拟器上一定崩"这条路堵住了，但空间容器是系统侧的东西，
 * 换台机器、换个系统版本，谁也不敢保证它一定给。所以再挂一张网：
 *
 *   崩 → 认出是容器的问题 → 记一笔 → 让系统过一次再把我拉起来
 *
 * 再起来时 [SpatialRuntime] 会读到那一笔，直接去侧门。
 * 于是同一个坑只会掉一次，第二次用户看到的是能玩的画面，而不是"应用已停止"。
 */
object SpatialGuard {

    private const val TAG = "SpatialGuard"
    private const val REQ = 71

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (SpatialRuntime.isContainerFailure(error)) {
                Log.w(TAG, "空间容器崩了，记一笔，下次走侧门", error)
                SpatialRuntime.rememberFailure(app, error)
                relaunch(app)
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                // 系统原本没装处理器时，走完我们的逻辑必须自己把进程收掉，
                // 否则主线程带着异常活着，界面会卡成一张死图 —— 比崩了更难懂。
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    /** 600ms 后由系统拉起一个新的进程；那时 flag 已经落盘，进门就是侧门 */
    private fun relaunch(app: Application) {
        runCatching {
            val intent = Intent(app, LaunchActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val pending = PendingIntent.getActivity(
                app, REQ, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            am.set(AlarmManager.RTC, System.currentTimeMillis() + 600, pending)
        }.onFailure { Log.w(TAG, "没能安排重启：${it.javaClass.simpleName}") }
    }
}