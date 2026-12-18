package com.wakeme.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage

const val STAGE_ROOM_ID = "room"

/** 主面板容器的 id，和清单里 pico.spatial.windowcontainer.id 的值一致 */
const val PANEL_CONTAINER_ID = "Default"

/**
 * 两个容器。
 *
 *  DefaultWindowContainer —— 面板：画面 + 控制 + 进度。要看清、要点得着。
 *  Stage                  —— 沉浸空间：只有那间屋子和他回你的话，不放按钮。
 *
 * 分开是有理由的：这是"你的房间"，面板是"说明书"。
 * 说明书该是平的，房间该是把你围起来的。
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                PanelScreen(Modifier.windowConstraints(minWidth = 1024.dp, minHeight = 640.dp))
            }
        }

        Stage(
            id = STAGE_ROOM_ID,
            immersion = Immersion(default = 100, min = 0, max = 100),
        ) {
            PicoTheme { StageScreen() }
        }
    }