package com.wakeme.app

import com.wakeme.render.DemoRoom
import com.wakeme.render.SceneItem
import com.wakeme.sem.SemObject
import com.wakeme.sem.SemanticSegmenter
import com.wakeme.sem.V3
import com.wakeme.vocab.Vocabulary
import com.pico.spatial.sense.mesh.MeshTrackingManager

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

    suspend fun scan(): Pair<Result<List<SceneItem>>, ScanReport> {
        val t0 = System.currentTimeMillis()
        val hist = HashMap<String, Int>()
        var anchorCount = 0
        var triCount = 0
        var segmentedCount = 0
        var tracking = "-"

        val result = runCatching {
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
                    SceneItem(
                        id = next++,
                        label = o.label,
                        en = w.en,
                        zh = w.zh,
                        center = o.center,
                        size = o.size,
                        yawDeg = o.yawDeg,
                        color = DemoRoom.colorOf(o.label),
                        behavior = w.behavior,
                        // 底面离地超过 0.9 米：挂在墙上的（画、空调、窗）
                        onWall = o.minY > 0.9f,
                    )
                }
        }

        val items = result.getOrNull().orEmpty()
        val report = ScanReport(
            ok = items.isNotEmpty(),
            note = when {
                result.isFailure -> "扫描抛错：${result.exceptionOrNull()?.message ?: "未知"}"
                anchorCount == 0 -> "没有网格锚点。房间还没建完图，或者网格服务没启动。"
                triCount == 0 -> "有锚点但没有三角面。"
                hist.keys.all { it == "UNKNOWN" } -> "有 $triCount 个三角面，但语义全是 UNKNOWN——这版设备没给语义标签。"
                items.isEmpty() -> "分割出 $segmentedCount 个东西，但没有一个落在词表里。"
                else -> "认出 ${items.size} 样东西。"
            },
            tracking = tracking,
            anchors = anchorCount,
            triangles = triCount,
            labelHistogram = hist.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value },
            segmented = segmentedCount,
            used = items.size,
            millis = System.currentTimeMillis() - t0,
        )
        return result to report
    }
}