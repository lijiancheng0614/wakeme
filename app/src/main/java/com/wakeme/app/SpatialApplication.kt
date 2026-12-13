package com.wakeme.app

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // 空间容器是系统侧的东西，保不准哪天不给。先挂一张网：
        // 真崩了能认出是不是容器的问题，认得出来就记一笔，下次不再撞同一堵墙。
        SpatialGuard.install(this)

        // 语音服务要在进界面前就绪，否则第一次点"开麦"会慢半拍
        SpeechHub.init(this)

        // 只有真能开空间容器的机器才去建 Spatial 界面。
        // 在普通安卓上这一步会抛（空间服务不存在），必须先在门外挡掉，
        // 否则连侧门都进不去 —— 崩在 Application 里是最难查的那种崩。
        if (!SpatialRuntime.available(this)) {
            return
        }
        runCatching { launch(::mainApp) }
            .onFailure {
                SpatialRuntime.markDegraded()
                SpatialRuntime.rememberFailure(this, it)
            }
    }
}