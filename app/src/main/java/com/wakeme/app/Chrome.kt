package com.wakeme.app

import android.graphics.drawable.GradientDrawable

/**
 * 全工程唯一的色板。
 *
 * 之前面板是深炭灰、屋子和侧门是奶油色，一屏里两种气质 —— 面板像控制台，屋子像玩具。
 * 这个作品的情绪全在"屋子里有东西在等你"，所以界面也得是暖的：
 * 奶油纸面、琥珀色只用来指"就是他"，薄荷绿只用来表示"通"。
 *
 * 场景里的家具色（`DemoRoom.colorOf`）是另一套，那些是"东西本身的颜色"，
 * 这里是"界面"的颜色，两套不混，但明度是一档。
 */
object Chrome {

    // 纸面与卡片
    val BG: Int = 0xFFF3EADB.toInt()
    val PANEL: Int = 0xFFFAF3E7.toInt()
    val CARD: Int = 0xFFFFFDF8.toInt()
    val HOLLOW: Int = 0xFFF0E4D2.toInt()

    // 线与字
    val LINE: Int = 0xFFE5D4BA.toInt()
    val INK: Int = 0xFF3A322A.toInt()
    val DIM: Int = 0xFF8B7C68.toInt()
    val FAINT: Int = 0xFFB0A18B.toInt()

    // 强调：琥珀 = 正在等他；薄荷 = 通了；珊瑚 = 出错
    val AMBER: Int = 0xFFD9853F.toInt()
    val AMBER_LIGHT: Int = 0xFFFFB74D.toInt()
    val AMBER_WASH: Int = 0xFFFFF3DE.toInt()
    val MINT: Int = 0xFF5E9C8D.toInt()
    val CORAL: Int = 0xFFC9614A.toInt()

    // 标签（和成图里那套深色小牌一致：屋子是亮的，牌必须反过来才看得清）
    val CHIP: Int = 0xF21A150F.toInt()
    val CHIP_DORMANT: Int = 0x59131009.toInt()
    val CHIP_EDGE: Int = 0x33FFE9C8.toInt()

    /** 圆角实心块，给纯 View 那侧用（Compose 侧直接用 Modifier.background） */
    fun block(fill: Int, radiusDp: Float, stroke: Int = 0, strokeDp: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp
            setColor(fill)
            if (stroke != 0) setStroke(strokeDp.toInt().coerceAtLeast(1), stroke)
        }

    fun pill(fill: Int, stroke: Int = 0): GradientDrawable = block(fill, 999f, stroke, 1f)
}