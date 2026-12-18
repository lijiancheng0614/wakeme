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

    /** 房间那一层分辨率更高：它是全屏的，760 宽拉满会糊成一片 */
    private const val ROOM_W = 1280
    private const val ROOM_H = 800

    private val cam = Camera(
        pos = V3(0.95f, 2.22f, 2.56f),
        target = V3(-0.62f, 0.52f, -1.35f),
        fovYDeg = 61f,
        width = W, height = H,
    )

    fun render(now: Float): RenderResult = render(now, eye = null)

    /**
     * 画一帧。
     *
     * @param eye 传了就用头显当下的位姿当相机（第一视角，人在屋里）；
     *            不传就用下面那个固定机位（面板里那扇"开在墙上的窗"）。
     *
     * 两种画面用同一套 core：材质、圆角、雾、光都是同一份代码，
     * 第一视角只是换了个相机，所以东西的样子不会因为换视角而变。
     */
    fun render(now: Float, eye: Eye?): RenderResult {
        // 房间是全屏的，而且头显的视野比面板那块小窗宽得多：
        // 用 16:10 的画幅 + 大 FOV，画面撑满之后比例才不会把人家的门拉成一扇窗
        val w = if (eye != null) ROOM_W else W
        val h = if (eye != null) ROOM_H else H
        val frame = Frame(w, h)
        val cam = if (eye != null) {
            Camera(
                pos = eye.pos,
                target = eye.pos + eye.fwd,
                fovYDeg = 88f,
                width = w, height = h,
            )
        } else {
            cam
        }
        // 真实房间只在第一视角里用：面板那扇"窗"里还是演示房间，因为它本来就不是你的屋子
        drawScene(frame, cam, Game.items, Game.renderStates(), now, room = if (eye != null) Game.roomBox else null)

        val bmp = Bitmap.createBitmap(frame.px, w, h, Bitmap.Config.ARGB_8888)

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