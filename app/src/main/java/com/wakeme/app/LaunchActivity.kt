package com.wakeme.app

import android.annotation.SuppressLint
import android.os.Bundle
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

@SuppressLint("CustomSplashScreen")
class LaunchActivity : SpatialLaunchActivity() {

    /**
     * 一进来就要权限。
     *
     * 顺序很重要：先要 SPATIAL_DATA，网格才会开始建图；
     * 等到玩家点了"扫房间"才要，那时候房间可能还没建完，扫出来是空的。
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Perms.request(this)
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
