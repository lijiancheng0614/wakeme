package com.wakeme.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build

/**
 * 运行时权限。
 *
 * 空间网格不是"随便读"的东西：他描述的是用户家里的形状，
 * 所以 PICO 把他放在 `com.picovr.permission.SPATIAL_DATA` 这个运行时权限后面，
 * 用户点了同意，应用才看得到网格。没有这一步，`loadAllAnchors()` 会一直返回空数组 ——
 * 而且不报错，只是"什么都没有"，这是最容易白查一整天的坑。
 *
 * 另外还有一个前提是文档里写明、但代码里看不出来的：应用要处在 **Full Space** 空间状态。
 */
object Perms {

    const val SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"
    private const val CODE = 1001

    val needed: Array<String> = arrayOf(SPATIAL_DATA, Manifest.permission.RECORD_AUDIO)

    fun missing(activity: Activity): List<String> {
        if (Build.VERSION.SDK_INT < 23) return emptyList()
        return needed.filter {
            activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
    }

    /** 进界面就要，晚一步网格就建不起来 */
    fun request(activity: Activity) {
        val lack = missing(activity)
        if (lack.isEmpty()) return
        runCatching { activity.requestPermissions(lack.toTypedArray(), CODE) }
    }

    fun granted(activity: Activity, permission: String): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}