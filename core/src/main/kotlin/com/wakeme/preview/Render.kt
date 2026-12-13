package com.wakeme.preview

import com.wakeme.render.Camera
import com.wakeme.render.DemoRoom
import com.wakeme.render.Frame
import com.wakeme.render.ItemPhase
import com.wakeme.render.ItemState
import com.wakeme.render.Png
import com.wakeme.render.drawScene
import com.wakeme.sem.V3
import java.io.File

/**
 * 离线预览：不戴头显，也把"房间被唤醒"这件事拍出来。
 *
 * 三个镜头对应三幕：
 *   1. 灰的屋子，一圈问号 —— 你进来，他不认识你
 *   2. 叫你最近的那个 —— 问号亮起来，等你出声
 *   3. 叫对了 —— 灯亮着，植物抽高了新叶，他回了你一句
 *
 * 三维部分在这里画完；文字（问号、单词、回复）交给 overlay.py 叠，
 * 因为 KVM 上没字体引擎，而文字排版用 PIL 顺手得多。
 */
fun main() {
    val out = File(System.getenv("PREVIEW_OUT") ?: "preview")
    out.mkdirs()

    val items = DemoRoom.items()
    val w = System.getenv("PREVIEW_W")?.toIntOrNull() ?: 1240
    val h = System.getenv("PREVIEW_H")?.toIntOrNull() ?: 930

    // 站在门口往里看：稍微俯一点，能同时看到地面和墙上的东西
    val cam = Camera(
        pos = V3(0.95f, 2.22f, 2.56f),
        target = V3(-0.62f, 0.52f, -1.35f),
        fovYDeg = System.getenv("PREVIEW_FOV")?.toFloatOrNull() ?: 61f,
        width = w, height = h,
    )

    // 第一幕：全灰
    run {
        val states = items.associate { it.id to ItemState(ItemPhase.DORMANT, 0f, it.id * 0.7f) }
        val f = Frame(w, h)
        drawScene(f, cam, items, states, now = 0.6f)
        grade(f.px, w, h)
        Png.write(File(out, "shot1-dormant.png"), w, h, f.px)
        writeAnchors(File(out, "shot1-anchors.json"), cam, items, emptyList())
    }

    // 第二幕：点了灯（最近的那个），灯在等你出声
    run {
        val lamp = items.first { it.label == "LAMP" }
        val states = items.associate {
            it.id to when (it.id) {
                lamp.id -> ItemState(ItemPhase.ASKED, 0f, 1.2f)
                else -> ItemState(ItemPhase.DORMANT, 0f, it.id * 0.7f)
            }
        }
        val f = Frame(w, h)
        drawScene(f, cam, items, states, now = 1.1f)
        grade(f.px, w, h)
        Png.write(File(out, "shot2-asking.png"), w, h, f.px)
        writeAnchors(File(out, "shot2-anchors.json"), cam, items, listOf(lamp.id))
    }

    // 第三幕：叫对了。灯亮、植物抽高、桌子泛光，一圈东西陆续醒过来
    run {
        val awakeIds = listOf("LAMP", "PLANT", "TABLE", "CHAIR", "SOFA").map { l ->
            items.first { it.label == l }.id
        }
        // 第三幕不再留空位：空位的故事在第二幕已经讲过了，这一幕要让一屋子东西亮起来
        val asked = -1
        val states = items.associate {
            it.id to when {
                it.id in awakeIds -> ItemState(ItemPhase.AWAKE, 3.2f + it.id * 0.05f, it.id * 0.7f)
                it.id == asked -> ItemState(ItemPhase.ASKED, 0f, 0.4f)
                else -> ItemState(ItemPhase.DORMANT, 0f, it.id * 0.7f)
            }
        }
        val f = Frame(w, h)
        drawScene(f, cam, items, states, now = 4.0f)
        grade(f.px, w, h)
        Png.write(File(out, "shot3-awake.png"), w, h, f.px)
        writeAnchors(File(out, "shot3-anchors.json"), cam, items, listOf(asked).filter { it >= 0 })
    }

    println("ok -> ${out.absolutePath}")
}

private fun writeAnchors(file: File, cam: Camera, items: List<com.wakeme.render.SceneItem>, asked: List<Int>) {
    val sb = StringBuilder("[\n")
    items.forEachIndexed { i, it ->
        val p = cam.project(it.anchor)
        if (p != null) {
            sb.append(
                """  {"id":${it.id},"label":"${it.label}","en":"${it.en}","zh":"${it.zh}",""" +
                    """"x":${p.x},"y":${p.y},"z":${p.depth},"asked":${asked.contains(it.id)}}""",
            )
            if (i != items.lastIndex) sb.append(",")
            sb.append("\n")
        }
    }
    sb.append("]\n")
    file.writeText(sb.toString())
}
/**
 * 后期：暗角 + 轻微提对比 + 暖冷分离。
 * 光栅器出来的图是"正确"的但不"好看"；这一层是让他像被调过色。
 */
private fun grade(px: IntArray, w: Int, h: Int) {
    val cx = w / 2f
    val cy = h / 2f
    val maxR = Math.sqrt((cx * cx + cy * cy).toDouble()).toFloat()
    for (y in 0 until h) {
        for (x in 0 until w) {
            val i = y * w + x
            val c = px[i]
            var r = (c shr 16) and 0xFF
            var g = (c shr 8) and 0xFF
            var b = c and 0xFF

            // 提亮：先 gamma 抬中间调（把闷掉的马卡龙还回来），再轻微加对比
            fun lift(v: Int): Int {
                val g = 255f * Math.pow((v / 255f).toDouble(), 0.88).toFloat()
                return ((g - 128) * 1.02f + 129f).toInt().coerceIn(0, 255)
            }
            r = lift(r); g = lift(g); b = lift(b)

            // 暖冷分离：暗部偏蓝，亮部偏暖
            val lum = (r * 0.3f + g * 0.59f + b * 0.11f) / 255f
            val warm = (lum - 0.42f).coerceIn(-0.2f, 0.35f)
            r = (r + warm * 14f).toInt().coerceIn(0, 255)
            b = (b - warm * 12f).toInt().coerceIn(0, 255)

            // 暗角
            val dx = x - cx
            val dy = (y - cy) * 1.12f
            val d = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat() / maxR
            val v = 1f - 0.26f * (d * d) * (d * d) * 1.6f
            r = (r * v).toInt().coerceIn(0, 255)
            g = (g * v).toInt().coerceIn(0, 255)
            b = (b * v).toInt().coerceIn(0, 255)

            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
