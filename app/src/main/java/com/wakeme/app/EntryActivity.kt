package com.wakeme.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * 唯一的入口。
 *
 * 他本身什么都不画，只做一件事：问清楚这台机器能不能开空间容器，然后把门指对。
 * 能 → LaunchActivity（PICO 的 Spatial 容器，正门）
 * 不能 → FallbackActivity（普通全屏，侧门，任何安卓设备/模拟器上都能跑）
 *
 * 调试用的三个开关：
 *   adb shell am start -n com.wakeme.app/.EntryActivity --ez force_spatial true   ← 强行试正门
 *   adb shell am start -a android.intent.action.VIEW -d "wakeme://spatial"        ← 同上
 *   adb shell am start -a android.intent.action.VIEW -d "wakeme://reset"          ← 忘掉"崩过"这件事
 */
class EntryActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val data = intent?.data
        if (data?.host == "reset") {
            // 调过 bug 想重新试正门时用：清掉"上次崩过"的记录
            SpatialRuntime.forget(this)
        }

        val forceSpatial = intent?.getBooleanExtra("force_spatial", false) == true ||
            data?.host == "spatial"

        val spatial = SpatialRuntime.available(this, forceSpatial)
        if (spatial) {
            startActivity(Intent(this, LaunchActivity::class.java))
        } else {
            startActivity(
                Intent(this, FallbackActivity::class.java)
                    .putExtra(FallbackActivity.EXTRA_REASON, SpatialRuntime.reason),
            )
        }
        finish()
    }
}