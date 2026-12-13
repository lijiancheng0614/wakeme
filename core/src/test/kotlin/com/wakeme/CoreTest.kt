package com.wakeme

import com.wakeme.game.Phase
import com.wakeme.game.RollCall
import com.wakeme.game.RollTarget
import com.wakeme.sem.SemObject
import com.wakeme.sem.SemanticSegmenter
import com.wakeme.sem.V3
import com.wakeme.vocab.Verdict
import com.wakeme.vocab.Vocabulary
import com.wakeme.vocab.WordMatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 一个盒子 = 8 个顶点、12 个三角面。测试用的房间全是盒子堆的。
 */
private class MeshBuilder {
    val verts = ArrayList<V3>()
    val idx = ArrayList<Int>()
    val labels = ArrayList<String>()

    fun box(label: String, cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
        val base = verts.size
        val hx = sx / 2; val hy = sy / 2; val hz = sz / 2
        for (sx2 in listOf(-1, 1)) for (sy2 in listOf(-1, 1)) for (sz2 in listOf(-1, 1)) {
            verts.add(V3(cx + hx * sx2, cy + hy * sy2, cz + hz * sz2))
        }
        // 顶点顺序：(x,y,z) 二进制
        fun v(a: Int, b: Int, c: Int) = base + a * 4 + b * 2 + c
        val faces = listOf(
            listOf(v(0, 0, 0), v(0, 0, 1), v(0, 1, 1), v(0, 1, 0)), // -x
            listOf(v(1, 0, 0), v(1, 1, 0), v(1, 1, 1), v(1, 0, 1)), // +x
            listOf(v(0, 0, 0), v(1, 0, 0), v(1, 0, 1), v(0, 0, 1)), // -y
            listOf(v(0, 1, 0), v(0, 1, 1), v(1, 1, 1), v(1, 1, 0)), // +y
            listOf(v(0, 0, 0), v(0, 1, 0), v(1, 1, 0), v(1, 0, 0)), // -z
            listOf(v(0, 0, 1), v(1, 0, 1), v(1, 1, 1), v(0, 1, 1)), // +z
        )
        for (f in faces) {
            idx.add(f[0]); idx.add(f[1]); idx.add(f[2]); labels.add(label)
            idx.add(f[0]); idx.add(f[2]); idx.add(f[3]); labels.add(label)
        }
    }
}

class SegmenterTest {

    @Test
    fun `一把椅子一个物体，两把椅子是两个物体`() {
        val m = MeshBuilder()
        m.box("CHAIR", -1f, 0.5f, 0f, 0.45f, 1.0f, 0.45f)
        m.box("CHAIR", 1f, 0.5f, 0f, 0.45f, 1.0f, 0.45f)
        m.box("TABLE", 0f, 0.4f, 1.2f, 1.2f, 0.8f, 0.8f)

        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        assertEquals(3, objs.size)
        assertEquals(2, objs.count { it.label == "CHAIR" })
        assertEquals(1, objs.count { it.label == "TABLE" })

        // 面积最大的排最前
        assertEquals("TABLE", objs[0].label)
        // 每把椅子各自独立，中心不在一起
        val chairs = objs.filter { it.label == "CHAIR" }.sortedBy { it.center.x }
        assertTrue(chairs[0].center.x < -0.9f)
        assertTrue(chairs[1].center.x > 0.9f)
    }

    @Test
    fun `地面和墙不参与唤醒`() {
        val m = MeshBuilder()
        m.box("FLOOR", 0f, -0.05f, 0f, 4f, 0.1f, 4f)
        m.box("WALL", 0f, 1.5f, -2f, 4f, 3f, 0.2f)
        m.box("SOFA", 0f, 0.45f, 0.6f, 2f, 0.9f, 0.9f)

        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        assertEquals(1, objs.size)
        assertEquals("SOFA", objs[0].label)
    }

    @Test
    fun `网格裂开的同一个物体要并回来`() {
        val m = MeshBuilder()
        // 同一张桌子断成两坨，中间留 4 厘米缝
        m.box("TABLE", -0.32f, 0.4f, 0f, 0.6f, 0.8f, 0.8f)
        m.box("TABLE", 0.32f, 0.4f, 0f, 0.6f, 0.8f, 0.8f)

        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        assertEquals(1, objs.size)
        assertTrue(objs[0].width > 1.1f, "并起来以后应该有一米二宽，实际 ${objs[0].width}")
    }

    @Test
    fun `碎片当噪声扔掉`() {
        val m = MeshBuilder()
        m.box("PLANT", 0f, 0.3f, 0f, 0.3f, 0.6f, 0.3f)
        // 一个 3 厘米的小方块，面积远小于阈值
        m.box("LAMP", 0.8f, 0.3f, 0f, 0.03f, 0.03f, 0.03f)

        val objs = SemanticSegmenter.segment(m.verts, m.idx, m.labels)
        assertEquals(1, objs.size)
        assertEquals("PLANT", objs[0].label)
    }

    @Test
    fun `标签挂在物体顶上十厘米`() {
        val m = MeshBuilder()
        m.box("LAMP", 0f, 0.9f, 0f, 0.3f, 0.6f, 0.3f)
        val o = SemanticSegmenter.segment(m.verts, m.idx, m.labels).first()
        assertEquals(1.2f, o.maxY, 0.001f)
        assertEquals(1.3f, o.anchor.y, 0.001f)
    }
}

class MatcherTest {

    private val chair = Vocabulary.of("CHAIR")!!

    @Test
    fun `整句里挑出目标词`() {
        val r = WordMatcher.match("There's a chair over there.", chair)
        assertEquals(Verdict.EXACT, r.verdict)
        assertEquals("chair", r.heard)
    }

    @Test
    fun `口音把一个字母听错也算过`() {
        val r = WordMatcher.match("chare", chair)
        assertEquals(Verdict.CLOSE, r.verdict)
        assertTrue(r.distance <= 2, "chare 与 chair 差两个字母，实际 ${r.distance}")
    }

    @Test
    fun `复数算对`() {
        assertEquals(Verdict.EXACT, WordMatcher.match("chairs", chair).verdict)
    }

    @Test
    fun `三个字母的词不许含糊`() {
        val bed = Vocabulary.of("BED")!!
        assertEquals(Verdict.EXACT, WordMatcher.match("bed", bed).verdict)
        assertEquals(Verdict.MISS, WordMatcher.match("bad", bed).verdict)
    }

    @Test
    fun `说中文也让你过，但标记出来`() {
        val r = WordMatcher.match("椅子", chair)
        assertEquals(Verdict.CHINESE, r.verdict)
    }

    @Test
    fun `多词词条按包含判`() {
        val wm = Vocabulary.of("WASHING_MACHINE")!!
        assertEquals(Verdict.EXACT, WordMatcher.match("the washing machine is running", wm).verdict)
        assertEquals(Verdict.MISS, WordMatcher.match("washing", wm).verdict)
    }

    @Test
    fun `完全无关的话不认`() {
        assertEquals(Verdict.MISS, WordMatcher.match("turn on the light", chair).verdict)
        assertEquals(Verdict.MISS, WordMatcher.match("", chair).verdict)
    }

    @Test
    fun `相邻字母调个个儿只算一步`() {
        assertEquals(1, WordMatcher.levenshtein("chair", "chiar"))
    }

    @Test
    fun `编辑距离本身对`() {
        assertEquals(3, WordMatcher.levenshtein("kitten", "sitting"))
        assertEquals(0, WordMatcher.levenshtein("chair", "chair"))
        assertEquals(1, WordMatcher.levenshtein("chair", "chai"))
    }
}

class RollCallTest {

    private fun target(id: Int, label: String, x: Float): RollTarget {
        val o = SemObject(
            id = id, label = label,
            center = V3(x, 0.5f, 0f), size = V3(0.5f, 1f, 0.5f),
            triangles = 12, area = 2.5f, minY = 0f, maxY = 1f,
        )
        return RollTarget(o, Vocabulary.of(label)!!)
    }

    @Test
    fun `先点最近的那个`() {
        val rc = RollCall(listOf(target(0, "CHAIR", 3f), target(1, "LAMP", 0.6f)))
        val s = rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        assertNotNull(s)
        assertEquals("LAMP", s.word.label)
        assertEquals(Phase.ASKED, s.phase)
    }

    @Test
    fun `一次只点一个`() {
        val rc = RollCall(listOf(target(0, "CHAIR", 3f), target(1, "LAMP", 0.6f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        val again = rc.askNearest(V3(0f, 1.2f, 0f), 1f)
        assertEquals(1, rc.all.count { it.phase == Phase.ASKED })
        assertEquals("LAMP", again!!.word.label)
    }

    @Test
    fun `叫对了他就醒，并且回你一句`() {
        val rc = RollCall(listOf(target(1, "LAMP", 0.6f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        val out = rc.say("lamp", 2f)
        assertEquals(Phase.AWAKE, out.state!!.phase)
        assertTrue(out.note.contains("lit"), "应该回一句属于灯的话，实际：${out.note}")
        assertTrue(out.finished)
        assertEquals(1, rc.learned.size)
    }

    @Test
    fun `叫错了他还等着，不扣分也不锁死`() {
        val rc = RollCall(listOf(target(1, "LAMP", 0.6f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        val out = rc.say("table", 2f)
        assertEquals(Phase.ASKED, out.state!!.phase)
        assertEquals(1, out.state!!.attempts)
        // 再叫一次对的，还能醒
        assertEquals(Phase.AWAKE, rc.say("lamp", 3f).state!!.phase)
    }

    @Test
    fun `沉默六秒露首字母，十三秒给中文，二十秒给整词`() {
        val rc = RollCall(listOf(target(1, "LAMP", 0.6f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        rc.tick(5f)
        assertEquals(0, rc.asked!!.hintLevel)
        rc.tick(7f)
        assertEquals(1, rc.asked!!.hintLevel)
        assertEquals("l···", rc.asked!!.hintText)
        rc.tick(14f)
        assertEquals(2, rc.asked!!.hintLevel)
        assertTrue(rc.asked!!.hintText.contains("灯"))
        rc.tick(21f)
        assertEquals(3, rc.asked!!.hintLevel)
        assertEquals("lamp", rc.asked!!.hintText)
    }

    @Test
    fun `说中文过，但记下来下次该说英文`() {
        val rc = RollCall(listOf(target(1, "LAMP", 0.6f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        val out = rc.say("灯", 2f)
        assertEquals(Phase.AWAKE, out.state!!.phase)
        assertTrue(out.state!!.spokeChinese)
    }

    @Test
    fun `换一个：跳过以后点下一个`() {
        val rc = RollCall(listOf(target(0, "CHAIR", 3f), target(1, "LAMP", 0.6f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        val next = rc.skip(5f)
        assertEquals("CHAIR", next!!.word.label)
        assertEquals(1, rc.all.count { it.phase == Phase.ASKED })
    }

    @Test
    fun `全部唤醒才算完`() {
        val rc = RollCall(listOf(target(0, "CHAIR", 0.6f), target(1, "LAMP", 0.9f)))
        rc.askNearest(V3(0f, 1.2f, 0f), 0f)
        rc.say("chair", 1f)
        assertTrue(!rc.finished)
        rc.askNearest(V3(0f, 1.2f, 0f), 1.2f)
        rc.say("lamp", 2f)
        assertTrue(rc.finished)
        assertEquals(2, rc.learned.size)
    }
}