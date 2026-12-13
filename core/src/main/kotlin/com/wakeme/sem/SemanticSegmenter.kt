package com.wakeme.sem

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** 三维点。和 SDK 的 Vector3 同构，但这里不依赖 Android，好在 JVM 上单测。 */
data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = V3(x * s, y * s, z * s)
    fun cross(o: V3) = V3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )
    fun len() = sqrt(x * x + y * y + z * z)

    companion object {
        val ZERO = V3(0f, 0f, 0f)
    }
}

/**
 * 一个"被认出来的东西"。
 *
 * 名字不是我们起的，是设备给的语义标签（TABLE / CHAIR / PLANT…）。
 * 但我们只拿他当"这里有块什么叫什么的东西"，位置和大小是自己算的：
 * 标签挂在哪、光晕张多大、活过来时从哪儿长出来，全靠这里的包围盒。
 */
data class SemObject(
    val id: Int,
    /** 语义标签原文，例如 "CHAIR" */
    val label: String,
    /** 包围盒中心 */
    val center: V3,
    /** 包围盒尺寸（宽、高、深） */
    val size: V3,
    /** 三角面数，太小的一坨算噪声 */
    val triangles: Int,
    /** 表面积（平方米），用来排序和过滤碎渣 */
    val area: Float,
    /** 底面高度：物体站在地上还是挂在墙上，看这个 */
    val minY: Float,
    val maxY: Float,
) {
    val width: Float get() = size.x
    val height: Float get() = size.y
    val depth: Float get() = size.z

    /** 标签挂点：物体正上方 10 厘米。太矮的（地毯）挂低一点，免得飘到人眼睛高度 */
    val anchor: V3 get() = V3(center.x, maxY + 0.10f, center.z)

    /** 贴地投影的中心，用来画地上的光圈 */
    val groundRing: V3 get() = V3(center.x, minY + 0.004f, center.z)

    /** 长边朝向（度），0 表示长边沿 x 轴 */
    val yawDeg: Float
        get() = if (width >= depth) 0f else 90f

    fun containsXZ(x: Float, z: Float): Boolean =
        abs(x - center.x) <= width / 2f && abs(z - center.z) <= depth / 2f
}

/**
 * 语义网格 → 一堆独立的物体。
 *
 * 设备给我们的是"一整块房间的三角网格 + 每个三角面属于什么类别"，
 * 但不是"椅子 A、椅子 B"。一个房间里有两把椅子，标签都是 CHAIR，
 * 必须自己把他们拆成两个物体，否则你叫一声 chair，两把椅子一起亮 —— 那就没有"你叫的是哪一个"这回事了。
 *
 * 拆法：同一个类别里，共用顶点的三角面连成一团，团与团之间再按包围盒间隙合并
 * （网格常有裂缝，同一条椅子腿可能断成两团）。面积太小、面数太少的当噪声扔掉。
 */
object SemanticSegmenter {

    /** 明确不参与"唤醒"的类别：他们是房间本身，不是能被叫名字的东西 */
    val NOT_CALLABLE = setOf(
        "UNKNOWN", "FLOOR", "CEILING", "WALL", "VIRTUAL_WALL",
        "BEAM", "COLUMN", "OPENING", "HUMAN",
    )

    fun segment(
        vertices: List<V3>,
        indices: List<Int>,
        labels: List<String>,
        minArea: Float = 0.006f,
        minTriangles: Int = 4,
        mergeGap: Float = 0.06f,
    ): List<SemObject> {
        val triCount = indices.size / 3
        if (triCount == 0) return emptyList()

        // 标签要么一个三角面一个，要么整个网格一个
        fun labelOf(t: Int): String = when {
            labels.isEmpty() -> "UNKNOWN"
            labels.size == 1 -> labels[0]
            t < labels.size -> labels[t]
            else -> "UNKNOWN"
        }

        val parent = IntArray(triCount) { it }
        fun find(a: Int): Int {
            var x = a
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        // 顶点 → 第一个用到他的三角面（带类别），后面再来一个同类别就并起来
        val owner = HashMap<Int, Int>()
        for (t in 0 until triCount) {
            val lab = labelOf(t)
            for (k in 0 until 3) {
                val vi = indices[t * 3 + k]
                val prev = owner[vi]
                if (prev == null) {
                    owner[vi] = t
                } else if (labelOf(prev) == lab) {
                    union(prev, t)
                }
            }
        }

        // 按根聚团
        val groups = LinkedHashMap<Int, MutableList<Int>>()
        for (t in 0 until triCount) {
            groups.getOrPut(find(t)) { ArrayList() } += t
        }

        var raw = groups.values.mapNotNull { tris ->
            buildObject(vertices, indices, tris, labelOf(tris[0]))
        }

        // 同类别、包围盒挨得近的团合并（补裂缝）
        raw = mergeNearby(raw, mergeGap)

        return raw
            .filter { it.area >= minArea && it.triangles >= minTriangles }
            .filter { it.label !in NOT_CALLABLE }
            .sortedWith(compareByDescending<SemObject> { it.area })
            .mapIndexed { i, o -> o.copy(id = i) }
    }

    private fun buildObject(
        vertices: List<V3>,
        indices: List<Int>,
        tris: List<Int>,
        label: String,
    ): SemObject? {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        var area = 0f
        var counted = 0

        for (t in tris) {
            val a = vertices.getOrNull(indices[t * 3]) ?: continue
            val b = vertices.getOrNull(indices[t * 3 + 1]) ?: continue
            val c = vertices.getOrNull(indices[t * 3 + 2]) ?: continue
            counted++
            for (v in listOf(a, b, c)) {
                minX = min(minX, v.x); maxX = max(maxX, v.x)
                minY = min(minY, v.y); maxY = max(maxY, v.y)
                minZ = min(minZ, v.z); maxZ = max(maxZ, v.z)
            }
            area += (b - a).cross(c - a).len() * 0.5f
        }
        if (counted == 0) return null

        return SemObject(
            id = 0,
            label = label,
            center = V3((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f),
            size = V3(maxX - minX, maxY - minY, maxZ - minZ),
            triangles = counted,
            area = area,
            minY = minY,
            maxY = maxY,
        )
    }

    /** 包围盒之间的间隙小于 gap 就并成一个 */
    private fun mergeNearby(objs: List<SemObject>, gap: Float): List<SemObject> {
        val list = objs.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            outer@ for (i in list.indices) {
                for (j in i + 1 until list.size) {
                    val a = list[i]
                    val b = list[j]
                    if (a.label != b.label) continue
                    if (!near(a, b, gap)) continue
                    list[i] = union(a, b)
                    list.removeAt(j)
                    changed = true
                    break@outer
                }
            }
        }
        return list
    }

    private fun near(a: SemObject, b: SemObject, gap: Float): Boolean {
        fun overlapGap(amin: Float, amax: Float, bmin: Float, bmax: Float): Float =
            max(0f, max(amin, bmin) - min(amax, bmax))
        val dx = overlapGap(a.center.x - a.width / 2, a.center.x + a.width / 2,
            b.center.x - b.width / 2, b.center.x + b.width / 2)
        val dy = overlapGap(a.minY, a.maxY, b.minY, b.maxY)
        val dz = overlapGap(a.center.z - a.depth / 2, a.center.z + a.depth / 2,
            b.center.z - b.depth / 2, b.center.z + b.depth / 2)
        return dx <= gap && dy <= gap && dz <= gap
    }

    private fun union(a: SemObject, b: SemObject): SemObject {
        val minX = min(a.center.x - a.width / 2, b.center.x - b.width / 2)
        val maxX = max(a.center.x + a.width / 2, b.center.x + b.width / 2)
        val minY = min(a.minY, b.minY)
        val maxY = max(a.maxY, b.maxY)
        val minZ = min(a.center.z - a.depth / 2, b.center.z - b.depth / 2)
        val maxZ = max(a.center.z + a.depth / 2, b.center.z + b.depth / 2)
        return a.copy(
            center = V3((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f),
            size = V3(maxX - minX, maxY - minY, maxZ - minZ),
            triangles = a.triangles + b.triangles,
            area = a.area + b.area,
            minY = minY,
            maxY = maxY,
        )
    }

    /** 从人的位置看，这个东西在左还是在右 —— 决定"左边的椅子"这种提示怎么说 */
    fun sideOf(obj: SemObject, eyeX: Float): String =
        if (obj.center.x < eyeX - 0.05f) "left" else if (obj.center.x > eyeX + 0.05f) "right" else "ahead"

    /** 距离，用来决定先点谁：近的先叫，远的不至于让你看不见 */
    fun distanceTo(obj: SemObject, from: V3): Float {
        val dx = obj.center.x - from.x
        val dy = obj.center.y - from.y
        val dz = obj.center.z - from.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** 俯仰角（度），正数是仰视。标签朝向会用到 */
    fun pitchTo(obj: SemObject, from: V3): Float {
        val dy = obj.center.y - from.y
        val dxz = sqrt((obj.center.x - from.x) * (obj.center.x - from.x) + (obj.center.z - from.z) * (obj.center.z - from.z))
        if (dxz < 1e-4f) return 0f
        return Math.toDegrees(atan2(dy.toDouble(), dxz.toDouble())).toFloat()
    }
}