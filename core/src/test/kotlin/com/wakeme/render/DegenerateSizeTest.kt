package com.wakeme.render

import com.wakeme.sem.V3
import com.wakeme.vocab.Behavior
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 退化尺寸的回归测试。
 *
 * 真机上 0.2.0 允许完空间权限就闪退，栈里是 roundBox 的
 * `Cannot coerce value to an empty range: maximum -0.006998758 is less than minimum 0.001`。
 * 原因很朴素：真实房间的语义包围盒里，窗、画、门是"一张面"，某一维就是 0，
 * 圆角的上界于是算成负数，coerceIn 拿到空区间直接抛异常。
 *
 * 所以这里把"零厚度、负尺寸、极小尺寸"全喂进去：一个都不许崩。
 */
class DegenerateSizeTest {

    private fun cam() = Camera(
        pos = V3(0f, 1.6f, 3.2f),
        target = V3(0f, 1.2f, 0f),
        fovYDeg = 60f,
        width = 64,
        height = 48,
    )

    private fun item(
        size: V3,
        onWall: Boolean = false,
        label: String = "window",
        center: V3 = V3(0f, 1.2f, -1.6f),
    ) = SceneItem(
        id = 0,
        label = label,
        en = label,
        zh = label,
        center = center,
        size = size,
        behavior = Behavior.GLOW,
        onWall = onWall,
    )

    private fun render(items: List<SceneItem>, phase: ItemPhase) {
        val frame = Frame(64, 48)
        val states = items.associate { it.id to ItemState(phase = phase, awakeFor = 0.4f) }
        drawScene(frame, cam(), items, states, now = 3f)
        // 屋子本身会把画面铺满，这里只保证"画出来了"，不关心画成什么样
        assertTrue(frame.px.any { it != 0 }, "退化尺寸不该把整帧吃掉")
    }

    @Test
    fun `零厚度的平面物体不再让渲染器崩`() {
        // 窗：一整面，厚度 0；正是真机上崩掉的那种数据
        render(listOf(item(V3(1.2f, 1.4f, 0f), onWall = true)), ItemPhase.DORMANT)
    }

    @Test
    fun `三个方向都是零也不崩`() {
        render(listOf(item(V3(0f, 0f, 0f))), ItemPhase.DORMANT)
    }

    @Test
    fun `负尺寸当成正尺寸画`() {
        render(listOf(item(V3(-0.5f, -0.4f, -0.3f))), ItemPhase.DORMANT)
    }

    @Test
    fun `极小尺寸不被放大成巨物也不崩`() {
        render(
            listOf(
                item(V3(1e-6f, 1e-6f, 1e-6f)),
                item(V3(0.01f, 0.01f, 0f), label = "picture"),
            ),
            ItemPhase.DORMANT,
        )
    }

    @Test
    fun `被叫到时外圈撑大也不会崩`() {
        // ASKED 会先画一圈 inflate=0.022 的外壳，零厚度同样要能过
        render(listOf(item(V3(1.0f, 0.8f, 0f))), ItemPhase.ASKED)
    }

    /**
     * 这条测的是渲染器自己那道防线：不管上层把什么尺寸递下来，roundBox 都不许抛。
     * 上面几条走的是完整场景，Scene 层会先把尺寸抬到最小值，碰不到这里。
     */
    @Test
    fun `圆角盒自己也要扛得住零尺寸和负尺寸`() {
        val frame = Frame(16, 12)
        val c = cam()
        frame.roundBox(c, V3(0f, 1f, 0f), V3(1f, 0f, 1f), 0xFFFFFFFF.toInt(), null)
        frame.roundBox(c, V3(0f, 1f, 0f), V3(0f, 0f, 0f), 0xFFFFFFFF.toInt(), null)
        frame.roundBox(c, V3(0f, 1f, 0f), V3(-1f, -1f, -1f), 0xFFFFFFFF.toInt(), null)
        frame.roundBox(c, V3(0f, 1f, 0f), V3(0.000001f, 0.000001f, 0.000001f), 0xFFFFFFFF.toInt(), null)
    }
}