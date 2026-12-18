package com.wakeme.render

import com.wakeme.sem.V3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 真实房间的边界。
 *
 * 房间那一层照着这个盒子画墙和地板，所以它的每一维都必须来自真实网格，
 * 而且要能挡住"只扫到一个角落"这种半成品——那种盒子画出来的墙会把整个房间套成一口箱子。
 */
class RoomBoxTest {

    @Test
    fun `包围盒取的是所有顶点的极值`() {
        val pts = listOf(
            V3(0f, 0f, 0f), V3(3f, 0f, 0f), V3(0f, 2.6f, 0f), V3(0f, 0f, 4f),
            V3(3f, 2.6f, 4f), V3(1f, 1f, 1f), V3(2f, 2f, 2f), V3(0.5f, 0.5f, 0.5f),
        )
        val box = assertNotNull(RoomBox.of(pts))
        assertEquals(0f, box.minX)
        assertEquals(3f, box.maxX)
        assertEquals(0f, box.minY)
        assertEquals(2.6f, box.maxY)
        assertEquals(4f, box.maxZ)
        assertEquals(3f, box.w)
        assertEquals(4f, box.d)
        assertEquals(2.6f, box.h)
    }

    @Test
    fun `点太少就不当房间`() {
        assertNull(RoomBox.of(listOf(V3(0f, 0f, 0f), V3(1f, 1f, 1f))))
    }

    @Test
    fun `一个正常客厅是可信的`() {
        assertTrue(RoomBox(0f, 4.2f, 0f, 2.7f, 0f, 5.0f).plausible)
    }

    @Test
    fun `桌面一角或整层楼都不算房间`() {
        // 只扫到一张桌子那么大
        assertFalse(RoomBox(0f, 0.8f, 0f, 0.75f, 0f, 0.8f).plausible)
        // 把整层走廊都圈进来了
        assertFalse(RoomBox(0f, 30f, 0f, 2.7f, 0f, 30f).plausible)
        // 高度不对：只有 0.5 米，或者高过 5 米
        assertFalse(RoomBox(0f, 4f, 0f, 0.5f, 0f, 4f).plausible)
        assertFalse(RoomBox(0f, 4f, 0f, 9f, 0f, 4f).plausible)
    }

    @Test
    fun `真实房间外壳下渲染不崩`() {
        val frame = Frame(64, 48)
        val cam = Camera(V3(0f, 1.6f, 0f), V3(0f, 1.6f, -1f), 88f, 64, 48)
        val items = listOf(
            SceneItem(
                id = 0, label = "table", en = "table", zh = "桌子",
                center = V3(0f, 0.37f, -2f), size = V3(1.2f, 0.74f, 0.8f),
            ),
        )
        drawScene(
            frame, cam, items, mapOf(0 to ItemState()), now = 1f,
            room = RoomBox(-2f, 2f, 0f, 2.7f, -4f, 1f),
        )
        assertTrue(frame.px.any { it != 0 })
    }
}