package com.wakeme.render

import com.wakeme.sem.V3

/**
 * 家具的一个零件。
 *
 * 为什么要有零件：一个包围盒画出来永远是一块板，桌子不像桌子、椅子不像椅子。
 * 拆成"桌面 + 四条腿"之后，同样的盒子语言立刻就认得出是什么东西。
 * 语义网格给的是包围盒——那正好是我画外壳用的；零件只负责让他像。
 *
 * 坐标是局部的：原点在物体底面中心，y 向上，单位米。
 */
data class Part(
    val size: V3,
    val cx: Float = 0f,
    /** 零件底面离物体底面的高度（PLATE 时是圆心高度） */
    val cy: Float = 0f,
    val cz: Float = 0f,
    /** 明度偏移，用来区分同一件家具的不同零件（腿比桌面暗一点） */
    val light: Float = 1f,
    val shape: Shape = Shape.BOX,
    /** CONE 专用：顶面半径 / 底面半径 */
    val taper: Float = 1f,
)

enum class Shape { BOX, CONE, PLATE }

/**
 * 家具的零件表。
 *
 * 分三轮调过：
 *   1. 先求"认得出"——桌面加四条腿，椅子有椅背；
 *   2. 再求"立得住"——加裙板（apron）、加底座、腿做成上粗下细，
 *      因为真实家具的板面下面都有东西撑着，光一块板会飘；
 *   3. 最后求"经看"——接缝留缝、边沿包一圈、坐垫微微高出来。
 *      这几处细节在 1240 宽的图里只占几个像素，但少了整件东西就显得廉价。
 */
object Parts {

    /**
     * 按语义标签给出一套零件。
     * 没有专门画法的就返回空列表，由调用方退化成单盒。
     */
    fun of(label: String, size: V3): List<Part> {
        val w = size.x
        val h = size.y
        val d = size.z
        return when (label) {
            // ── 餐桌：桌面 + 包边 + 四面裙板 + 四条上粗下细的腿 ──
            "TABLE" -> {
                val topT = 0.095f
                val rimT = 0.014f
                val apronT = 0.085f
                val legTop = h - topT - rimT
                val lx = w / 2f - 0.075f
                val lz = d / 2f - 0.075f
                // 腿分三段收到桌底：上粗下细，是木家具的做法
                val fracs = listOf(0.30f, 0.42f, 0.28f)
                val widths = listOf(0.082f, 0.070f, 0.060f)
                mutableListOf(
                    Part(V3(w, topT, d), 0f, h - topT, light = 1.02f),
                    // 裙板：前后 + 左右，藏在桌面下方，让桌面"坐"在结构上
                    Part(V3(w - 0.12f, apronT, 0.035f), 0f, legTop - apronT, d / 2f - 0.06f, 0.90f),
                    Part(V3(w - 0.12f, apronT, 0.035f), 0f, legTop - apronT, -d / 2f + 0.06f, 0.84f),
                    Part(V3(0.035f, apronT, d - 0.12f), w / 2f - 0.06f, legTop - apronT, 0f, 0.88f),
                    Part(V3(0.035f, apronT, d - 0.12f), -w / 2f + 0.06f, legTop - apronT, 0f, 0.82f),
                ).apply {
                    for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
                        // 一整条腿。分成三段会显出"竹节"，玩具感要的是一口气下来的圆腿
                        add(Part(V3(0.076f, legTop, 0.076f), sx * lx, 0f, sz * lz, 0.78f))
                    }
                }
            }

            // ── 椅子：坐垫 + 裙板 + 四条腿 + 两根立柱 + 三根横档 ──
            "CHAIR" -> {
                val seatY = 0.44f
                val seatT = 0.055f
                val lx = w / 2f - 0.055f
                val lz = d / 2f - 0.055f
                val backZ = -d / 2f + 0.045f
                mutableListOf(
                    Part(V3(w, seatT, d), 0f, seatY, light = 1.15f),
                    // 坐垫高出一线，看着是软的
                    Part(V3(w - 0.03f, 0.018f, d - 0.03f), 0f, seatY + seatT, light = 1.24f),
                    Part(V3(w - 0.08f, 0.05f, 0.03f), 0f, seatY - 0.05f, d / 2f - 0.02f, 0.94f),
                    Part(V3(w - 0.08f, 0.05f, 0.03f), 0f, seatY - 0.05f, -d / 2f + 0.02f, 0.90f),
                    // 两根立柱扛住椅背
                    Part(V3(0.052f, h - seatY, 0.052f), w / 2f - 0.048f, seatY, backZ, 0.82f),
                    Part(V3(0.052f, h - seatY, 0.052f), -w / 2f + 0.048f, seatY, backZ, 0.78f),
                    Part(V3(w - 0.12f, 0.085f, 0.028f), 0f, seatY + 0.085f, backZ, 1.10f),
                    Part(V3(w - 0.12f, 0.085f, 0.028f), 0f, seatY + 0.185f, backZ, 1.12f),
                    Part(V3(w - 0.12f, 0.085f, 0.028f), 0f, seatY + 0.285f, backZ, 1.10f),
                    Part(V3(w - 0.07f, 0.05f, 0.032f), 0f, h - 0.052f, backZ, 1.16f),
                ).apply {
                    for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
                        add(Part(V3(0.056f, seatY, 0.056f), sx * lx, 0f, sz * lz, 0.74f))
                    }
                }
            }

            // ── 沙发：底座 + 两只坐垫 + 两只靠垫 + 两侧扶手（扶手做三级收口） ──
            "SOFA" -> {
                val backT = w * 0.24f
                val armT = d * 0.09f
                val seatY = 0.34f
                mutableListOf(
                    Part(V3(w - 0.08f, 0.10f, d - 0.08f), 0f, 0f, light = 0.76f),
                    Part(V3(w - 0.02f, 0.24f, d), 0f, 0.10f, light = 0.92f),
                    Part(V3(backT, h - 0.34f, d), w / 2f - backT / 2f, 0.34f, light = 1.00f),
                    // 靠垫
                    Part(V3(0.15f, 0.34f, d / 2f - 0.14f), w / 2f - backT - 0.075f, 0.50f, -(d / 4f), 1.08f),
                    Part(V3(0.15f, 0.34f, d / 2f - 0.14f), w / 2f - backT - 0.075f, 0.50f, d / 4f, 1.08f),
                    // 坐垫，中间留一道缝，才看得出是两只
                    Part(V3(w - backT - 0.16f, 0.16f, d / 2f - 0.15f), -0.02f, seatY, -(d / 4f), 1.18f),
                    Part(V3(w - backT - 0.16f, 0.16f, d / 2f - 0.15f), -0.02f, seatY, d / 4f, 1.18f),
                ).apply {
                    for (sz in listOf(-1f, 1f)) {
                        val cz = sz * (d / 2f - armT / 2f)
                        add(Part(V3(w - backT, 0.26f, armT), -backT / 2f, 0.34f, cz, 1.06f))
                        add(Part(V3(w - backT - 0.02f, 0.05f, armT - 0.01f), -backT / 2f, 0.60f, cz, 1.16f))
                    }
                }
            }

            // ── 床：床架 + 床垫 + 被子（带翻边）+ 两只枕头 + 竖条床头板 ──
            "BED" -> {
                val matY = 0.22f
                val matT = 0.20f
                val headZ = -d / 2f + 0.035f
                mutableListOf(
                    Part(V3(w - 0.10f, 0.06f, d - 0.10f), 0f, 0f, light = 0.70f),
                    Part(V3(w, 0.16f, d), 0f, 0.06f, light = 0.86f),
                    Part(V3(w - 0.05f, matT, d - 0.10f), 0f, matY, 0.02f, 1.06f),
                    // 被子盖住大半张床，前端再翻一道边
                    Part(V3(w - 0.01f, 0.075f, d * 0.60f), 0f, matY + matT, d * 0.16f, 1.10f),
                    Part(V3(w - 0.01f, 0.055f, 0.08f), 0f, matY + matT, d * 0.16f - d * 0.30f - 0.02f, 1.16f),
                    Part(V3(w + 0.04f, h * 1.72f, 0.07f), 0f, 0f, headZ, 0.96f),
                ).apply {
                    for (sx in listOf(-1f, 1f)) {
                        add(Part(V3(w * 0.36f, 0.13f, 0.32f), sx * w * 0.22f, matY + matT, -d / 2f + 0.24f, 1.16f))
                        add(Part(V3(w * 0.28f, 0.09f, 0.24f), sx * w * 0.22f, matY + matT + 0.12f, -d / 2f + 0.26f, 1.24f))
                    }
                    // 床头板上三根竖条，不然就是一块光板
                    for (k in -1..1) {
                        add(Part(V3(0.05f, h * 1.60f, 0.012f), k * w * 0.26f, h * 0.04f, headZ + 0.04f, 1.10f))
                    }
                }
            }

            // ── 冰箱：箱体 + 上下两扇门 + 门缝 + 两根把手 ──
            "REFRIGERATOR" -> listOf(
                Part(V3(w - 0.02f, h - 0.08f, d - 0.07f), 0f, 0.07f, -0.035f, 0.92f),
                Part(V3(w - 0.08f, 0.07f, d - 0.12f), 0f, 0f, 0f, 0.72f),
                Part(V3(w, h * 0.36f, 0.07f), 0f, h * 0.60f, d / 2f - 0.035f, 1.08f),
                Part(V3(w, h * 0.55f, 0.07f), 0f, 0.075f, d / 2f - 0.035f, 1.02f),
                Part(V3(w * 0.98f, 0.012f, 0.075f), 0f, h * 0.585f, d / 2f - 0.035f, 0.55f),
                Part(V3(0.030f, 0.34f, 0.035f), w / 2f - 0.10f, h * 0.62f, d / 2f + 0.02f, 1.34f),
                Part(V3(0.030f, 0.26f, 0.035f), w / 2f - 0.10f, h * 0.44f, d / 2f + 0.02f, 1.30f),
            )

            // ── 洗衣机：箱体 + 顶板 + 圆门（真圆）+ 内圈玻璃 + 控制条 ──
            "WASHING_MACHINE" -> listOf(
                Part(V3(w, h - 0.07f, d), 0f, 0.07f, light = 0.98f),
                Part(V3(w - 0.06f, 0.07f, d - 0.08f), 0f, 0f, light = 0.74f),
                Part(V3(w + 0.01f, 0.07f, d + 0.01f), 0f, h - 0.07f, light = 1.12f),
                Part(V3(w * 0.86f, 0.05f, 0.02f), 0f, h - 0.15f, d / 2f, 1.24f),
                Part(V3(0.05f, 0.05f, 0.03f), -w * 0.30f, h - 0.175f, d / 2f, 1.32f),
                Part(V3(w * 0.74f, w * 0.74f, 0.01f), 0f, h * 0.46f, d / 2f, 1.18f, Shape.PLATE),
                Part(V3(w * 0.55f, w * 0.55f, 0.01f), 0f, h * 0.46f, d / 2f + 0.014f, 0.60f, Shape.PLATE),
            )

            // ── 落地灯：圆底座 + 细杆 + 圆锥灯罩 ──
            "LAMP" -> {
                val shadeH = h * 0.26f
                listOf(
                    Part(V3(0.30f, 0.035f, 0.30f), 0f, 0f, light = 0.82f, shape = Shape.CONE, taper = 0.94f),
                    Part(V3(0.046f, h - shadeH - 0.03f, 0.046f), 0f, 0.032f, light = 0.94f, shape = Shape.CONE, taper = 0.86f),
                    Part(V3(0.20f, shadeH, 0.20f), 0f, h - shadeH, light = 1.0f, shape = Shape.CONE, taper = 1.85f),
                )
            }

            // ── 绿植：上宽下窄的花盆 + 一堆圆锥堆出的一丛叶子 ──
            "PLANT" -> {
                val potH = 0.30f
                mutableListOf(
                    Part(V3(0.34f, potH, 0.34f), 0f, 0f, light = 0.86f, shape = Shape.CONE, taper = 1.28f),
                    Part(V3(0.40f, 0.012f, 0.40f), 0f, potH - 0.02f, light = 0.55f, shape = Shape.CONE),
                    Part(V3(0.42f, 0.42f, 0.42f), 0f, potH * 0.75f, light = 1.08f, shape = Shape.CONE, taper = 0.80f),
                ).apply {
                    val leaves = listOf(
                        Triple(0.00f, 0.30f, 0.44f),
                        Triple(-0.09f, 0.28f, 0.38f),
                        Triple(0.10f, 0.30f, 0.36f),
                        Triple(0.02f, 0.44f, 0.30f),
                        Triple(-0.05f, 0.52f, 0.24f),
                    )
                    for ((i, l) in leaves.withIndex()) {
                        val (dx, y, r) = l
                        add(
                            Part(
                                V3(r * 2f, (h - y) * if (i < 3) 0.82f else 0.68f, r * 2f),
                                dx, y, if (i % 2 == 0) 0.02f else -0.03f,
                                1.04f + (i % 3) * 0.05f,
                                Shape.CONE, taper = 0.10f,
                            )
                        )
                    }
                }
            }

            // ── 鞋柜：柜体 + 台面 + 三层抽屉（留缝）+ 把手 + 四只小脚 ──
            "CABINET" -> {
                val drawer = h / 3f
                mutableListOf(
                    Part(V3(w - 0.04f, h - 0.10f, d - 0.04f), 0f, 0.04f, light = 0.94f),
                    Part(V3(w + 0.02f, 0.045f, d + 0.02f), 0f, h - 0.045f, light = 1.14f),
                ).apply {
                    for (k in 0..2) {
                        val y = 0.10f + k * drawer
                        add(Part(V3(w * 0.90f, drawer - 0.02f, 0.028f), 0f, y, d / 2f, 1.05f + (k % 2) * 0.02f))
                        add(Part(V3(0.16f, 0.022f, 0.03f), 0f, y + drawer * 0.55f, d / 2f + 0.016f, 1.32f))
                    }
                    for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
                        add(Part(V3(0.035f, 0.04f, 0.035f), sx * (w / 2f - 0.05f), 0f, sz * (d / 2f - 0.05f), 0.70f))
                    }
                }
            }

            // ── 窗帘：五道褶，深浅交替才有布的垂感 ──
            "CURTAIN" -> (0..4).map { i ->
                val t = (i - 2) / 2f
                Part(
                    V3(size.x * 0.185f, h, 0.05f + 0.03f * (1f - kotlin.math.abs(t))),
                    cx = t * size.x * 0.245f,
                    cz = if (i % 2 == 0) 0.012f else -0.012f,
                    light = 1.10f - kotlin.math.abs(t) * 0.16f,
                )
            }

            // ── 挂在墙上的：窗、画、门、空调、电视，也得有框有面 ──
            "WINDOW" -> listOf(
                Part(V3(w + 0.10f, h + 0.10f, 0.05f), 0f, 0f, light = 1.04f),
                Part(V3(w - 0.02f, h - 0.02f, 0.03f), 0f, 0.01f, 0.02f, 0.88f),
                Part(V3(0.035f, h - 0.02f, 0.05f), 0f, 0.01f, 0.015f, 1.22f),
                Part(V3(w - 0.02f, 0.035f, 0.05f), 0f, 0.01f, 0.015f, 1.22f),
                Part(V3(w + 0.14f, 0.045f, 0.10f), 0f, 0f, light = 1.18f),
            )

            "WALL_ART" -> listOf(
                Part(V3(w, h, 0.035f), 0f, 0f, light = 1.18f),
                Part(V3(w - 0.07f, h - 0.07f, 0.04f), 0f, 0.035f, 0.004f, 0.98f),
                Part(V3(w * 0.42f, h * 0.42f, 0.045f), 0f, h * 0.29f, 0.006f, 1.08f),
            )

            "DOOR" -> listOf(
                Part(V3(w, h, d), 0f, 0f, light = 1.0f),
                Part(V3(w + 0.012f, h * 0.015f, d + 0.012f), 0f, h - 0.02f, light = 1.10f),
                Part(V3(w + 0.008f, h * 0.34f, d * 0.72f), 0f, h * 0.54f, 0f, 0.90f),
                Part(V3(w + 0.008f, h * 0.30f, d * 0.72f), 0f, h * 0.11f, 0f, 0.90f),
                Part(V3(0.11f, 0.032f, 0.12f), 0f, h * 0.47f, d * 0.33f, 1.36f),
            )

            "AIR_CONDITIONER" -> listOf(
                Part(V3(w, h, d), 0f, 0f, light = 1.06f),
                Part(V3(w + 0.012f, 0.10f, d - 0.10f), 0f, 0.03f, light = 0.88f),
                Part(V3(w + 0.008f, 0.012f, d * 0.34f), 0f, h * 0.62f, light = 0.62f),
            )

            "SCREEN" -> listOf(
                Part(V3(w, h, d), 0f, 0f, light = 1.04f),
                Part(V3(w + 0.006f, h - 0.07f, d - 0.07f), 0f, 0.035f, light = 0.55f),
                Part(V3(0.05f, 0.14f, d * 0.36f), -0.045f, h * 0.43f, light = 0.78f),
            )

            else -> emptyList()
        }
    }
}