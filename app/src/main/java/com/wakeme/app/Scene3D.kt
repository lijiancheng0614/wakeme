package com.wakeme.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.wakeme.render.Camera
import com.wakeme.render.Frame
import com.wakeme.render.drawScene
import com.wakeme.sem.V3

/** 一个标签该画在哪：屏幕上哪儿、写什么、现在什么状态 */
data class LabelBox(
    val id: Int,
    val x: Float,
    val y: Float,
    val depth: Float,
    val en: String,
    val zh: String,
    val phase: Int,      // 0 沉睡 1 正在被叫 2 已唤醒
    val hint: String,
)

data class RenderResult(val image: ImageBitmap, val labels: List<LabelBox>)

/**
 * 把一屋子东西画成一帧。
 *
 * 位姿是固定的：站在房间靠门那一侧、略高于视线往下看。
 * 为什么不用头部追踪：这个面板本身就是"一扇开在房间里的窗"，
 * 窗里那间屋子的机位是我的，窗外的世界由系统负责 —— 两者分开，画面才不会抖。
 */
object Scene3D {

    private const val W = 760
    private const val H = 570

    private val cam = Camera(
        pos = V3(0.95f, 2.22f, 2.56f),
        target = V3(-0.62f, 0.52f, -1.35f),
        fovYDeg = 61f,
        width = W, height = H,
    )

    fun render(now: Float): RenderResult {
        val frame = Frame(W, H)
        drawScene(frame, cam, Game.items, Game.renderStates(), now)

        val bmp = Bitmap.createBitmap(frame.px, W, H, Bitmap.Config.ARGB_8888)

        // 标签位置：把物体的挂点投到屏幕上，文字交给 Compose 画（清晰、可选中、能跟着动）
        val labels = Game.roll.all.mapNotNull { s ->
            val item = Game.items.firstOrNull { it.id == s.obj.id } ?: return@mapNotNull null
            val p = cam.project(item.anchor) ?: return@mapNotNull null
            LabelBox(
                id = item.id,
                x = p.x, y = p.y, depth = p.depth,
                en = item.en, zh = item.zh,
                phase = when (s.phase) {
                    com.wakeme.game.Phase.DORMANT -> 0
                    com.wakeme.game.Phase.ASKED -> 1
                    com.wakeme.game.Phase.AWAKE -> 2
                },
                hint = s.hintText,
            )
        }
        return RenderResult(bmp.asImageBitmap(), labels)
    }

    fun width() = W
    fun height() = H
}