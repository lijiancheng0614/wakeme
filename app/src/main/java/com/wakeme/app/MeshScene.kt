package com.wakeme.app

import android.content.Context
import android.util.Log
import com.pico.spatial.core.container.getSelfSpaceState
import com.wakeme.render.DemoRoom
import com.wakeme.render.RoomBox
import com.wakeme.render.SceneItem
import com.wakeme.sem.SemObject
import com.wakeme.sem.SemanticSegmenter
import com.wakeme.sem.V3
import com.wakeme.vocab.Vocabulary
import com.pico.spatial.sense.mesh.MeshTrackingManager
import kotlin.math.abs

/**
 * 一次扫描的体检报告。
 *
 * 为什么要这个：真机上"没识别出来"有一百种原因——
 * 网格还在建、锚点没有语义、语义有了但全标成 UNKNOWN、标签对了但被我的过滤条件扔掉。
 * 不把这些数摆出来，我在头显里只能看到"还是演示房间"，等于瞎。
 */
data class ScanReport(
    val ok: Boolean,
    val note: String,
    /** 应用当前的空间状态（FULL_SPACE / SHARED_SPACE / UNKNOWN）—— 不是 Full Space 系统就不给网格 */
    val space: String = "-",
    /** 网格追踪状态名 */
    val tracking: String = "-",
    /** 拿到几个网格锚点 */
    val anchors: Int = 0,
    /** 一共有多少个三角面 */
    val triangles: Int = 0,
    /** 每个标签有多少个三角面，按面数降序 */
    val labelHistogram: List<Pair<String, Int>> = emptyList(),
    /** 分割之后有几个"东西"（还没过滤） */
    val segmented: Int = 0,
    /** 最终进画面的 */
    val used: Int = 0,
    val millis: Long = 0,
    /** 这次扫到的房间边界（网格顶点的包围盒）。房间那一层拿它画墙和地板 */
    val room: com.wakeme.render.RoomBox? = null,
)

/**
 * 把你家认出来。
 *
 * 设备给的是"一坨带语义标签的三角面"：这块是桌子、那块是地板。
 * 但"桌子"这个标签可能撒在两百个三角面上、还断成三块，
 * 所以真正的活是 [SemanticSegmenter]：按连通性把同样标签的面聚成一个个东西，
 * 补上网格裂缝，扔掉碎渣，最后给我一串"这里有张桌子，高 0.74 米"。
 *
 * 做成 suspend + Result：扫不出来不是异常，是常态（刚进屋、光太暗、还没建图）。
 * 失败也要给出体检报告——"为什么没扫到"比"没扫到"有用得多。
 */
object RoomScan {

    private const val TAG = "WakeMe"

    /**
     * 一个"东西"三边里最长的那条小于这个值（米），就当分割碎片丢掉。
     *
     * 12 厘米：比最小的能叫出名字的物件（水杯、遥控器）还小一点，
     * 但足以把网格里的噪点、家具边角料、"某一面墙上的小块"筛掉。
     */
    private const val MIN_ITEM_SIZE = 0.12f

    /** 某一维薄到这个值（米）以下就抬上来。2 厘米：窗和画看着仍是薄片，但画得出体积 */
    private const val MIN_THICKNESS = 0.02f

    /**
     * @param context 用来读当前空间状态（Shared Space 下系统不给网格，早点说清楚，别对着空数组猜）
     */
    suspend fun scan(context: Context? = null): Pair<Result<List<SceneItem>>, ScanReport> {
        val t0 = System.currentTimeMillis()
        val hist = HashMap<String, Int>()
        var anchorCount = 0
        var triCount = 0
        // 房间边界不能用包围盒相加算，得把所有顶点拢起来：
        // 家具的盒子不含墙，只有墙面/地面/天花板的顶点才代表这间屋到底多大
        val allPoints = mutableListOf<V3>()
        // 分割出来但因为尺寸退化被丢掉的个数：报告里要说出来，否则"少了几样"像是在乱扔
        var skipped = 0
        var segmentedCount = 0
        var tracking = "-"
        var space = "-"

        if (context != null) {
            space = runCatching { context.getSelfSpaceState().name }.getOrDefault("UNKNOWN")
        }

        // 文档写明空间网格的前置条件：应用的空间状态为 Full Space。
        // 在 Shared Space（桌面多窗口）里系统不提供网格，loadAllAnchors() 只会安静地返回空数组。
        val result: Result<List<SceneItem>> = if (space == "SHARED_SPACE") {
            Result.success(emptyList())
        } else runCatching {
            tracking = runCatching { MeshTrackingManager.state.name }.getOrDefault("UNKNOWN")
            // 这是个 Kotlin object，不是 Java 单例类，所以直接点名用，不要 .INSTANCE
            MeshTrackingManager.start()

            val anchors = MeshTrackingManager.loadAllAnchors()
            anchorCount = anchors.size
            val found = mutableListOf<SemObject>()

            for (a in anchors) {
                val verts = a.vertices
                val idx = a.indices
                if (verts.isEmpty() || idx.size < 12) continue
                triCount += idx.size / 3

                // 顶点是锚点局部的，先搬到世界坐标，不然一堆东西会叠在原点
                val p = a.transform.position
                val world = verts.map { V3(it.x + p.x, it.y + p.y, it.z + p.z) }
                allPoints += world

                // 语义标签可能是"一面一个"，也可能整个网格一个
                val labels = a.semantics.map { it.name }
                labels.forEach { hist[it] = (hist[it] ?: 0) + 1 }

                found += SemanticSegmenter.segment(world, idx, labels)
            }
            segmentedCount = found.size

            var next = 0
            found.filter { Vocabulary.of(it.label) != null }
                .sortedByDescending { it.area }
                .take(24)
                .mapNotNull { o ->
                    val w = Vocabulary.of(o.label) ?: return@mapNotNull null
                    // 真实房间的语义包围盒里，窗、画、门这类贴墙的东西是"一张面"，
                    // 某一维会是 0 甚至更小。这种尺寸画不出体块（渲染器的圆角会算出空区间），
                    // 也太小不像是能叫出名字的家具，直接丢掉。
                    val sx = abs(o.size.x)
                    val sy = abs(o.size.y)
                    val sz = abs(o.size.z)
                    if (maxOf(sx, sy, sz) < MIN_ITEM_SIZE) {
                        skipped++
                        Log.i(TAG, "跳过退化物 label=${o.label} size=($sx,$sy,$sz)")
                        return@mapNotNull null
                    }
                    SceneItem(
                        id = next++,
                        label = o.label,
                        en = w.en,
                        zh = w.zh,
                        center = o.center,
                        // 三个方向都抬到最小值：薄片也要有厚度，否则它只会是一条线
                        size = V3(
                            sx.coerceAtLeast(MIN_THICKNESS),
                            sy.coerceAtLeast(MIN_THICKNESS),
                            sz.coerceAtLeast(MIN_THICKNESS),
                        ),
                        yawDeg = o.yawDeg,
                        color = DemoRoom.colorOf(o.label),
                        behavior = w.behavior,
                        // 底面离地超过 0.9 米：挂在墙上的（画、空调、窗）
                        onWall = o.minY > 0.9f,
                    )
                }
        }

        val items = result.getOrNull().orEmpty()
        val room = com.wakeme.render.RoomBox.of(allPoints)?.takeIf { it.plausible }
        if (room != null) {
            Log.i(
                TAG,
                "RoomBox x[${room.minX}..${room.maxX}] y[${room.minY}..${room.maxY}] " +
                    "z[${room.minZ}..${room.maxZ}] => ${room.w}x${room.d}x${room.h} m",
            )
        }
        val report = ScanReport(
            ok = items.isNotEmpty(),
            note = when {
                result.isFailure -> "扫描抛错：${result.exceptionOrNull()?.message ?: "未知"}"
                space == "SHARED_SPACE" -> "当前在共享空间（Shared Space），系统不提供空间网格。要先进入房间。"
                anchorCount == 0 -> "没有网格锚点。多看看四周让系统建完图再扫，或者网格服务没启动。"
                triCount == 0 -> "有锚点但没有三角面。"
                hist.keys.all { it == "UNKNOWN" } -> "有 $triCount 个三角面，但语义全是 UNKNOWN——这版设备没给语义标签。"
                items.isEmpty() -> if (skipped > 0) {
                    "分割出 $segmentedCount 个东西，其中 $skipped 个尺寸退化被忽略，其余不在词表里。"
                } else {
                    "分割出 $segmentedCount 个东西，但没有一个落在词表里。"
                }
                else -> "认出 ${items.size} 样东西" +
                    if (skipped > 0) "，另有 $skipped 个太小已忽略。" else "。"
            },
            space = space,
            tracking = tracking,
            anchors = anchorCount,
            triangles = triCount,
            labelHistogram = hist.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value },
            segmented = segmentedCount,
            used = items.size,
            millis = System.currentTimeMillis() - t0,
            room = room,
        )
        Log.i(
            TAG,
            "RoomScan space=$space tracking=$tracking anchors=$anchorCount tris=$triCount " +
                "segmented=$segmentedCount used=${items.size} ms=${report.millis} " +
                "labels=${report.labelHistogram} note=${report.note}",
        )
        return result to report
    }
}