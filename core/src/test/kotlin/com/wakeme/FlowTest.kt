package com.wakeme

import com.wakeme.game.Phase
import com.wakeme.game.RollCall
import com.wakeme.game.RollTarget
import com.wakeme.sem.SemanticSegmenter
import com.wakeme.sem.V3
import com.wakeme.vocab.Vocabulary
import com.wakeme.vocab.Word
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 端到端自检：把一台头显里会跑的那条链路，在纯 JVM 上从头走一遍。
 *
 * 覆盖范围（也是这台机器上能验的全部）：
 *   1. 造一份"扫描到的房间网格"（三角面 + 逐面语义标签，带裂缝、带噪声、带不能叫的墙面）
 *   2. 语义分割 → 独立物体
 *   3. 物体挂到词表 → 一场唤醒
 *   4. 沉默推进提示三级（6/13/20 秒）
 *   5. 叫错、叫得含糊、说中文、拼写打错、终于叫对
 *   6. 全屋唤醒 → 结算
 *
 * 不覆盖（必须在真机上验）：MeshTrackingManager 真能拿到带标签的网格、系统 ASR 真能识音。
 */
class FlowTest {

    /** 用一堆盒子三角面拼一个房间：和真实扫描的输入结构一致（顶点 + 索引 + 逐面标签） */
    private class MeshBuilder {
        val verts = mutableListOf<V3>()
        val idx = mutableListOf<Int>()
        val labels = mutableListOf<String>()

        fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, label: String) {
            val x0 = cx - sx / 2; val x1 = cx + sx / 2
            val y0 = cy - sy / 2; val y1 = cy + sy / 2
            val z0 = cz - sz / 2; val z1 = cz + sz / 2
            val base = verts.size
            listOf(
                V3(x0, y0, z0), V3(x1, y0, z0), V3(x1, y0, z1), V3(x0, y0, z1),
                V3(x0, y1, z0), V3(x1, y1, z0), V3(x1, y1, z1), V3(x0, y1, z1),
            ).forEach { verts.add(it) }
            // 12 个三角面，每个面单独一个标签（真机的语义就是逐面的）
            val quads = listOf(
                intArrayOf(4, 5, 6, 7), intArrayOf(0, 3, 2, 1),
                intArrayOf(0, 4, 7, 3), intArrayOf(1, 2, 6, 5),
                intArrayOf(3, 7, 6, 2), intArrayOf(0, 1, 5, 4),
            )
            for (q in quads) {
                idx.add(base + q[0]); idx.add(base + q[1]); idx.add(base + q[2])
                idx.add(base + q[0]); idx.add(base + q[2]); idx.add(base + q[3])
                labels.add(label); labels.add(label)
            }
        }
    }

    @Test
    fun 整条链路跑通() {
        val log = StringBuilder()
        fun say(s: String) {
            log.append(s).append('\n')
            println(s)
        }

        // ── 1. 一份"扫描结果"：地面墙面 + 15 件家具，其中椅子被网格裂缝断成两半 ──
        val m = MeshBuilder()
        m.box(0f, -0.02f, 0f, 6.2f, 0.04f, 5.2f, "FLOOR")
        m.box(0f, 2.75f, -2.6f, 6.2f, 2.75f, 0.06f, "WALL")
        m.box(-3.1f, 1.4f, 0f, 0.06f, 2.75f, 5.2f, "WALL")
        // 桌子
        m.box(-0.35f, 0.70f, -0.55f, 1.40f, 0.09f, 0.85f, "TABLE")
        m.box(-0.90f, 0.34f, -0.85f, 0.08f, 0.62f, 0.08f, "TABLE")
        m.box(0.20f, 0.34f, -0.25f, 0.08f, 0.62f, 0.08f, "TABLE")
        // 椅子：故意拆成两半，中间留 4cm 缝（真机网格常这样裂）
        m.box(-0.62f, 0.48f, 0.36f, 0.48f, 0.90f, 0.24f, "CHAIR")
        m.box(-0.62f, 0.48f, 0.62f, 0.48f, 0.90f, 0.20f, "CHAIR")
        m.box(-2.05f, 0.30f, -1.80f, 1.34f, 0.56f, 1.92f, "BED")
        m.box(2.02f, 0.42f, -0.55f, 0.94f, 0.84f, 1.58f, "SOFA")
        m.box(1.05f, 0.78f, -1.62f, 0.36f, 1.55f, 0.36f, "LAMP")
        m.box(2.58f, 0.58f, -2.02f, 0.52f, 1.16f, 0.52f, "PLANT")
        m.box(-2.72f, 0.89f, 0.55f, 0.66f, 1.78f, 0.70f, "REFRIGERATOR")
        m.box(-2.80f, 0.43f, 1.62f, 0.62f, 0.86f, 0.62f, "WASHING_MACHINE")
        m.box(2.90f, 2.30f, -1.55f, 0.30f, 0.34f, 1.02f, "AIR_CONDITIONER")
        m.box(3.04f, 1.02f, 1.55f, 0.08f, 2.04f, 0.94f, "DOOR")
        m.box(-0.45f, 1.60f, -2.55f, 1.52f, 1.32f, 0.07f, "WINDOW")
        m.box(0.86f, 1.66f, -2.47f, 0.54f, 2.02f, 0.06f, "CURTAIN")
        m.box(-2.05f, 1.62f, -2.55f, 0.80f, 0.62f, 0.06f, "WALL_ART")
        m.box(-3.04f, 1.38f, -0.75f, 0.07f, 0.76f, 1.30f, "SCREEN")
        m.box(-2.62f, 0.47f, 1.95f, 0.50f, 0.94f, 0.98f, "CABINET")
        // 噪声：墙上一个 2cm 的碎块，应该被面积阈值滤掉
        m.box(1.90f, 1.90f, -2.56f, 0.02f, 0.02f, 0.02f, "UNKNOWN")

        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        say("【1】扫描 ${
            m.verts.size
        } 个顶点 / ${m.idx.size / 3} 个三角面 → 分割出 ${objs.size} 个物体")
        objs.sortedByDescending { it.area }.take(6).forEach {
            say("    · ${it.label.padEnd(15)} 面数=${it.triangles} 面积=${"%.2f".format(it.area)}㎡ 离地=${"%.2f".format(it.minY)}m")
        }
        // 墙面地板天花不该被当成可叫的东西
        assertTrue(objs.none { it.label in SemanticSegmenter.NOT_CALLABLE }, "房间本身不该进候选")
        assertEquals(15, objs.size, "应该是 15 件：椅子被裂缝分开的两半要合并回一件")

        // ── 2. 接词表 ──
        val byLabel = Vocabulary.all.associateBy { it.label }
        val targets = objs.mapNotNull { o -> byLabel[o.label]?.let { RollTarget(o, it) } }
        say("【2】词表接住 ${targets.size} 件，漏掉 ${
            objs.map { it.label }.filter { it !in byLabel.keys }
        }")
        assertEquals(15, targets.size)

        // ── 3. 开始唤醒：站在房间中央 ──
        val eye = V3(0.95f, 1.65f, 2.56f)
        val game = RollCall(targets)
        var t = 0f
        val first = game.askNearest(eye, t)!!
        say("【3】最近的是 ${first.word.en}（${first.word.zh}），距你 ${"%.2f".format(SemanticSegmenter.distanceTo(first.obj, eye))} 米")

        // ── 4. 沉默三级提示 ──
        t = 6.5f; game.tick(t)
        say("【4】6 秒 → 提示「${game.asked!!.hintText}」")
        t = 13.5f; game.tick(t)
        say("    13 秒 → 提示「${game.asked!!.hintText}」")
        t = 20.5f; game.tick(t)
        say("    20 秒 → 提示「${game.asked!!.hintText}」")
        assertEquals(3, game.asked!!.hintLevel)

        // ── 5. 说错的四种 ──
        val w = first.word.en
        for (bad in listOf("sofa", "lamp lamp lamp", "嗯…", w.dropLast(2) + "xx")) {
            val o = game.say(bad, t)
            say("    听到「$bad」→ ${o.result!!.verdict}：${o.note}")
            assertTrue(o.state!!.phase == Phase.ASKED, "说错不该唤醒")
        }
        // 打错一个字母（前两个字母换位）应该被当成对
        val typo = if (w.length > 3) w[1] + w[0].toString() + w.drop(2) else w
        val ok = game.say(typo, t)
        say("    听到「$typo」（拼错/换位）→ ${ok.result!!.verdict}：${ok.note}")
        assertEquals(Phase.AWAKE, ok.state!!.phase, "口音/换位要能唤醒：说对了不理人最伤人")

        // ── 6. 把剩下 14 件全叫醒，按"先中文再英文"混着来 ──
        var guard = 0
        while (!game.finished && guard++ < 200) {
            val cur = game.askNearest(eye, t) ?: break
            if (cur.phase == Phase.AWAKE) break
            val useChinese = cur.word.en.length > 7
            val heard = if (useChinese) cur.word.zh else cur.word.en
            val r = game.say(heard, t)
            if (r.result?.verdict == com.wakeme.vocab.Verdict.MISS && !useChinese) {
                // 确保 EXACT 路径真的触发过冷门词也没问题：退化成中文
                game.say(cur.word.zh, t)
            }
            t += 2.5f
            game.tick(t)
        }
        say("【6】全部唤醒：${game.awakenedCount}/${game.total}，finished=${game.finished}")
        assertEquals(15, game.awakenedCount)
        assertTrue(game.finished)

        // ── 7. 会了哪些词 ──
        say("【7】今天学会 ${game.learned.size} 个词：${game.learned.joinToString(" ") { it.en }}")
        assertEquals(15, game.learned.size)

        // 留档，方便人工看
        java.io.File("build").mkdirs()
        java.io.File("build/flow-transcript.txt").writeText(log.toString())
    }

    @Test
    fun 说中文也能唤醒但会提醒用英文() {
        val m = MeshBuilder()
        m.box(0f, 0.40f, 0f, 0.5f, 0.8f, 0.5f, "LAMP")
        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        val lamp = objs.first { it.label == "LAMP" }
        val word = Vocabulary.all.first { it.label == "LAMP" }
        val g = RollCall(listOf(RollTarget(lamp, word)))
        g.askNearest(V3(0f, 1.6f, 1f), 0f)
        val r = g.say("灯", 1f)
        assertEquals(Phase.AWAKE, r.state!!.phase)
        assertTrue(r.state.spokeChinese)
        assertEquals("他听懂了。下次用英文叫他。", r.note)
    }

    @Test
    fun 一次只点一个() {
        val m = MeshBuilder()
        m.box(-1f, 0.4f, 0f, 0.4f, 0.8f, 0.4f, "CHAIR")
        m.box(1f, 0.4f, 0f, 0.4f, 0.8f, 0.4f, "CHAIR")
        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        assertEquals(2, objs.size, "两把椅子要被拆成两件")
        val w: Word = Vocabulary.all.first { it.label == "CHAIR" }
        val g = RollCall(objs.map { RollTarget(it, w) })
        val a = g.askNearest(V3(-0.6f, 1.6f, 0f), 0f)!!
        val b = g.askNearest(V3(0.6f, 1.6f, 0f), 0f)!!
        assertEquals(a.obj.id, b.obj.id, "已经有东西在等你叫时，不许换人")
        assertEquals(1, g.all.count { it.phase == Phase.ASKED })
    }
}