package com.wakeme.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/**
 * 正门：PICO 空间容器里的主面板。
 *
 * 他同时也是桌面入口（MAIN/LAUNCHER）。这一点是被 SDK 逼出来的：
 * Spatial SDK 在 Application 初始化时按桌面入口 Activity 读取窗口容器元数据，
 * 入口和空间主面板必须是同一个类，否则容器注册不上，后面开窗口直接崩。
 *
 * 调试用的开关：
 *   adb shell am start -n com.wakeme.app/.LaunchActivity --ez force_spatial true   ← 强行试正门
 *   adb shell am start -n com.wakeme.app/.LaunchActivity -d "wakeme://reset"       ← 忘掉"崩过"这件事
 */
@SuppressLint("CustomSplashScreen")
class LaunchActivity : SpatialLaunchActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val data = intent?.data
        if (data?.host == "reset") {
            // 调过 bug 想重新试正门时用：清掉"上次崩过"的记录
            SpatialRuntime.forget(this)
        }

        val forceSpatial = intent?.getBooleanExtra("force_spatial", false) == true ||
            data?.host == "spatial"

        // 拿不到空间容器的设备（普通安卓 / 模拟器）不碰空间服务，直接进侧门。
        // 这一步必须在 super.onCreate() 之前：免得在 Activity 层撞上空间服务。
        if (!SpatialRuntime.available(this, forceSpatial)) {
            startActivity(
                Intent(this, FallbackActivity::class.java)
                    .putExtra(FallbackActivity.EXTRA_REASON, SpatialRuntime.reason),
            )
            finish()
            return
        }

        super.onCreate(savedInstanceState)

        /**
         * 一进来就要权限。
         *
         * 顺序很重要：先要 SPATIAL_DATA，网格才会开始建图；
         * 等到玩家点了"扫房间"才要，那时候房间可能还没建完，扫出来是空的。
         */
        Perms.request(this)
    }

    override fun onResume() {
        super.onResume()
        // 权限齐了就自动进「房间」Stage：系统切到 Full Space 才会把空间网格给我们。
        // 放 onResume 而不是 onCreate：首次启动会弹权限框，等用户点完回来这里会再走一次。
        RoomStage.enterOnce(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val spatialOk = Perms.granted(this, Perms.SPATIAL_DATA)
        val micOk = Perms.granted(this, android.Manifest.permission.RECORD_AUDIO)
        Game.note = when {
            !spatialOk && !micOk -> "没给空间和麦克风权限：只能玩演示房间，也用不了语音。"
            !spatialOk -> "没给空间网格权限：只能玩演示房间。想认你家，去设置里打开。"
            !micOk -> "没给麦克风权限：可以用打字，但说不了话。"
            else -> "权限齐了。叫离你最近的那个。"
        }
    }
}
