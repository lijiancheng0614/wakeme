package com.wakeme.render

import com.wakeme.sem.V3
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 一台相机。
 *
 * 站在哪、看哪、多大视角。头显里每帧由设备位姿填进来；
 * 离线预览时我按分镜摆好，只为把"东西在房间里"这件事拍出来。
 */
class Camera(
    val pos: V3,
    val target: V3,
    val fovYDeg: Float,
    val width: Int,
    val height: Int,
) {
    val fwd: V3
    val right: V3
    val up: V3
    private val focal: Float

    init {
        val f = (target - pos).let { V3(it.x, it.y, it.z) }
        val fl = f.len().coerceAtLeast(1e-4f)
        fwd = V3(f.x / fl, f.y / fl, f.z / fl)
        // 世界 up 取 +y；相机正俯视时退化，换成 -z 兜底
        var u = V3(0f, 1f, 0f)
        if (abs(fwd.y) > 0.999f) u = V3(0f, 0f, -1f)
        val r = fwd.cross(u)
        val rl = r.len().coerceAtLeast(1e-4f)
        right = V3(r.x / rl, r.y / rl, r.z / rl)
        up = right.cross(fwd)
        focal = (height / 2f) / tan(Math.toRadians(fovYDeg.toDouble() / 2).toFloat())
    }

    /** 世界点 → 屏幕点。返回 null 表示在相机背后。 */
    fun project(p: V3): Screen? {
        val d = p - pos
        val zc = dot(d, fwd)
        if (zc < 0.05f) return null
        val xc = dot(d, right)
        val yc = dot(d, up)
        return Screen(
            x = width / 2f + xc * focal / zc,
            y = height / 2f - yc * focal / zc,
            depth = zc,
        )
    }

    /** 一个点在该深度下，屏幕上多少像素等于一米（用来把三维东西画成合适的二维大小） */
    fun pixelsPerMeter(depth: Float): Float = focal / depth.coerceAtLeast(0.05f)

    companion object {
        fun dot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z
    }
}

data class Screen(val x: Float, val y: Float, val depth: Float)

/**
 * 一帧画面：一个像素数组 + 一个深度缓冲。
 *
 * 为什么自己写光栅器而不是用 OpenGL：这台机器上没有 GPU，也没有模拟器，
 * 我要在纯 JVM 上把"戴上头显会看到什么"真的画出来给人看。
 * 而且同一份代码在头显里也能跑（不吃 GPU 就吃 CPU），所以预览图和真机画面是一套东西。
 */
class Frame(val width: Int, val height: Int) {
    val px = IntArray(width * height)
    private val depth = FloatArray(width * height)

    fun clear(top: Int, bottom: Int) {
        for (y in 0 until height) {
            val t = y.toFloat() / (height - 1).coerceAtLeast(1)
            val c = mix(top, bottom, t * t) // 上亮下暗，像个有天花板的屋子
            val row = y * width
            for (x in 0 until width) px[row + x] = c
            java.util.Arrays.fill(depth, row, row + width, Float.MAX_VALUE)
        }
    }

    /** 画一个三角面。argb 里带 alpha 时按 source-over 混，且可选是否写深度。 */
    fun tri(
        a: Screen, b: Screen, c: Screen,
        argb: Int, writeDepth: Boolean = true, fog: Fog? = null,
    ) {
        val minX = maxOf(0, min(a.x, min(b.x, c.x)).toInt())
        val maxX = minOf(width - 1, maxOf(a.x, maxOf(b.x, c.x)).toInt() + 1)
        val minY = maxOf(0, min(a.y, min(b.y, c.y)).toInt())
        val maxY = minOf(height - 1, maxOf(a.y, maxOf(b.y, c.y)).toInt() + 1)
        if (minX > maxX || minY > maxY) return

        val area = (b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y)
        if (abs(area) < 1e-6f) return
        val inv = 1f / area

        val alpha = (argb ushr 24) and 0xFF
        val sr = (argb shr 16) and 0xFF
        val sg = (argb shr 8) and 0xFF
        val sb = argb and 0xFF

        for (y in minY..maxY) {
            val py = y + 0.5f
            for (x in minX..maxX) {
                val pxx = x + 0.5f
                var w0 = ((b.x - pxx) * (c.y - py) - (c.x - pxx) * (b.y - py)) * inv
                var w1 = ((c.x - pxx) * (a.y - py) - (a.x - pxx) * (c.y - py)) * inv
                var w2 = 1f - w0 - w1
                if (w0 < -1e-4f || w1 < -1e-4f || w2 < -1e-4f) continue
                val z = w0 * a.depth + w1 * b.depth + w2 * c.depth
                val idx = y * width + x
                if (z >= depth[idx]) continue

                var r = sr
                var g = sg
                var bl = sb
                if (fog != null) {
                    val f = fog.amount(z)
                    if (f > 0f) {
                        r = (r + (fog.r - r) * f).toInt()
                        g = (g + (fog.g - g) * f).toInt()
                        bl = (bl + (fog.b - bl) * f).toInt()
                    }
                }
                if (alpha >= 255) {
                    px[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                } else {
                    val dst = px[idx]
                    val k = alpha / 255f
                    val dr = (dst shr 16) and 0xFF
                    val dg = (dst shr 8) and 0xFF
                    val db = dst and 0xFF
                    px[idx] = (0xFF shl 24) or
                        ((r * k + dr * (1 - k)).toInt() shl 16) or
                        ((g * k + dg * (1 - k)).toInt() shl 8) or
                        (bl * k + db * (1 - k)).toInt()
                }
                if (writeDepth) depth[idx] = z
            }
        }
    }

    /** 一个四边形（按 a-b-c-d 顺序的凸四边形，拆两个三角画） */
    fun quad(a: Screen, b: Screen, c: Screen, d: Screen, argb: Int, fog: Fog? = null, writeDepth: Boolean = true) {
        tri(a, b, c, argb, writeDepth, fog)
        tri(a, c, d, argb, writeDepth, fog)
    }

    companion object {
        fun mix(a: Int, b: Int, t: Float): Int {
            val ar = (a shr 16) and 0xFF
            val ag = (a shr 8) and 0xFF
            val ab = a and 0xFF
            val br = (b shr 16) and 0xFF
            val bg = (b shr 8) and 0xFF
            val bb = b and 0xFF
            return (0xFF shl 24) or
                ((ar + (br - ar) * t).toInt().coerceIn(0, 255) shl 16) or
                ((ag + (bg - ag) * t).toInt().coerceIn(0, 255) shl 8) or
                (ab + (bb - ab) * t).toInt().coerceIn(0, 255)
        }
    }
}

/** 雾：远处的墙淡进背景色，房间才有纵深，不然四面墙像贴纸 */
class Fog(private val start: Float, private val end: Float, color: Int) {
    val r = (color shr 16) and 0xFF
    val g = (color shr 8) and 0xFF
    val b = color and 0xFF

    fun amount(depth: Float): Float {
        if (depth <= start) return 0f
        return ((depth - start) / (end - start)).coerceIn(0f, 1f) * 0.34f
    }
}

/**
 * 画一个盒子。语义网格给我的是包围盒，所以整个世界就是一堆盒子——
 * 这反倒成了风格：一个由方块组成、等你叫名字的房间。
 */
fun Frame.box(
    cam: Camera,
    center: V3,
    size: V3,
    color: Int,
    fog: Fog?,
    yawDeg: Float = 0f,
    shadeBoost: Float = 1f,
    skipBottom: Boolean = true,
) {
    val hx = size.x / 2f
    val hy = size.y / 2f
    val hz = size.z / 2f
    val rad = Math.toRadians(yawDeg.toDouble()).toFloat()
    val cs = kotlin.math.cos(rad)
    val sn = kotlin.math.sin(rad)

    fun corner(sx: Float, sy: Float, sz: Float): V3 {
        val x = sx * hx
        val z = sz * hz
        return V3(
            center.x + x * cs - z * sn,
            center.y + sy * hy,
            center.z + x * sn + z * cs,
        )
    }

    // 六个面：四个角点 + 外法线 + 该面的基础明度
    val faces = listOf(
        // 顶面最亮，像天花板灯打下来
        Face(listOf(corner(-1f, 1f, -1f), corner(1f, 1f, -1f), corner(1f, 1f, 1f), corner(-1f, 1f, 1f)), 1.16f),
        Face(listOf(corner(-1f, -1f, 1f), corner(1f, -1f, 1f), corner(1f, 1f, 1f), corner(-1f, 1f, 1f)), 1.06f),
        Face(listOf(corner(-1f, -1f, -1f), corner(-1f, -1f, 1f), corner(-1f, 1f, 1f), corner(-1f, 1f, -1f)), 0.92f),
        Face(listOf(corner(1f, -1f, 1f), corner(1f, -1f, -1f), corner(1f, 1f, -1f), corner(1f, 1f, 1f)), 0.86f),
        Face(listOf(corner(1f, -1f, -1f), corner(-1f, -1f, -1f), corner(-1f, 1f, -1f), corner(1f, 1f, -1f)), 0.96f),
        Face(listOf(corner(-1f, -1f, 1f), corner(1f, -1f, 1f), corner(1f, -1f, -1f), corner(-1f, -1f, -1f)), 0.45f),
    )

    for ((i, f) in faces.withIndex()) {
        if (i == 5 && skipBottom) continue // 底面永远看不到，省一半像素
        val pts = f.corners.map { cam.project(it) ?: return@map null }
        if (pts.any { it == null }) continue
        val pp = pts.filterNotNull()

        // 背面剔除。
        // 别用顶点绕序算法线——六个面是我手写的，绕序并不统一，
        // 拿"面心减盒心"才是稳妥的朝外方向。
        val faceCenter = V3(
            f.corners.sumOf { it.x.toDouble() }.toFloat() / 4f,
            f.corners.sumOf { it.y.toDouble() }.toFloat() / 4f,
            f.corners.sumOf { it.z.toDouble() }.toFloat() / 4f,
        )
        val n = faceCenter - center
        if (Camera.dot(n, cam.pos - faceCenter) <= 0f) continue

        val c = shade(color, f.light * shadeBoost)
        quad(pp[0], pp[1], pp[2], pp[3], c, fog)
    }
}

private class Face(val corners: List<V3>, val light: Float)

/** 按亮度缩放颜色，保留 alpha */
fun shade(argb: Int, k: Float): Int {
    val a = (argb ushr 24) and 0xFF
    fun ch(v: Int) = (v * k).toInt().coerceIn(0, 255)
    return (a shl 24) or
        (ch((argb shr 16) and 0xFF) shl 16) or
        (ch((argb shr 8) and 0xFF) shl 8) or
        ch(argb and 0xFF)
}

/** 地面上的一枚光圈/影子。扁圆盘，用四边形近似。 */
fun Frame.disc(
    cam: Camera,
    at: V3,
    radius: Float,
    argb: Int,
    segments: Int = 20,
    heightScale: Float = 1f,
) {
    val center = cam.project(at) ?: return
    for (i in 0 until segments) {
        val a0 = (i.toFloat() / segments) * 6.2831853f
        val a1 = ((i + 1).toFloat() / segments) * 6.2831853f
        val p0 = cam.project(V3(at.x + kotlin.math.cos(a0) * radius, at.y, at.z + kotlin.math.sin(a0) * radius)) ?: return
        val p1 = cam.project(V3(at.x + kotlin.math.cos(a1) * radius, at.y, at.z + kotlin.math.sin(a1) * radius)) ?: return
        tri(center, p0, p1, argb, writeDepth = false)
        if (heightScale != 1f) { /* 预留：椭圆影子 */ }
    }
}

/** 一束固定的光（左上偏前），旋转体的侧面明暗由他算 */
private val CONE_LIGHT = run {
    val v = V3(-0.45f, 0f, 0.38f)
    val l = sqrt(v.x * v.x + v.z * v.z)
    V3(v.x / l, 0f, v.z / l)
}

/** 六面体的光：比盒子那套写死的六面明度更连续，圆角和平面接得上 */
private val LIGHT_DIR = run {
    val v = V3(-0.40f, 0.90f, 0.28f)
    val l = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
    V3(v.x / l, v.y / l, v.z / l)
}

/**
 * 一根圆柱／圆台。顶上可选封口。
 *
 * 盒子的世界画不出灯罩：他是个上宽下窄的圆锥，用方块怎么堆都假，所以补一个旋转体。
 * 侧面不做背面剔除，靠 z-buffer 决定前后；看到内壁也是对的（灯罩确实内壁朝你）。
 */
fun Frame.cone(
    cam: Camera,
    center: V3,
    rBottom: Float,
    rTop: Float,
    height: Float,
    color: Int,
    fog: Fog?,
    segments: Int = 20,
    capTop: Boolean = true,
    capBottom: Boolean = false,
    shadeBoost: Float = 1f,
    writeDepth: Boolean = true,
) {
    val y0 = center.y
    val y1 = center.y + height
    fun ring(r: Float, y: Float) = (0 until segments).map { i ->
        val a = (i.toFloat() / segments) * 6.2831853f
        V3(center.x + kotlin.math.cos(a) * r, y, center.z + kotlin.math.sin(a) * r)
    }
    val b = ring(rBottom, y0)
    val t = ring(rTop, y1)

    for (i in 0 until segments) {
        val j = (i + 1) % segments
        val pb0 = cam.project(b[i]) ?: continue
        val pb1 = cam.project(b[j]) ?: continue
        val pt1 = cam.project(t[j]) ?: continue
        val pt0 = cam.project(t[i]) ?: continue
        val mx = (b[i].x + b[j].x) / 2f - center.x
        val mz = (b[i].z + b[j].z) / 2f - center.z
        val ml = sqrt(mx * mx + mz * mz).coerceAtLeast(1e-5f)
        val lit = 0.86f + 0.28f * ((mx / ml) * CONE_LIGHT.x + (mz / ml) * CONE_LIGHT.z)
        quad(pb0, pb1, pt1, pt0, shade(color, lit * shadeBoost), fog, writeDepth)
    }
    if (capTop) {
        val c = cam.project(V3(center.x, y1, center.z)) ?: return
        for (i in 0 until segments) {
            val j = (i + 1) % segments
            val p0 = cam.project(t[i]) ?: continue
            val p1 = cam.project(t[j]) ?: continue
            tri(c, p0, p1, shade(color, 1.22f * shadeBoost), writeDepth, fog)
        }
    }
    if (capBottom) {
        val c = cam.project(V3(center.x, y0, center.z)) ?: return
        for (i in 0 until segments) {
            val j = (i + 1) % segments
            val p0 = cam.project(b[i]) ?: continue
            val p1 = cam.project(b[j]) ?: continue
            tri(c, p1, p0, shade(color, 0.86f * shadeBoost), writeDepth, fog)
        }
    }
}

/** 竖直圆片（法线朝 ±z）。洗衣机的圆门靠他，盒子拼圆永远带棱角。 */
fun Frame.plate(
    cam: Camera,
    center: V3,
    radius: Float,
    color: Int,
    fog: Fog?,
    segments: Int = 28,
    shadeBoost: Float = 1f,
    writeDepth: Boolean = true,
) {
    val c = cam.project(center) ?: return
    for (i in 0 until segments) {
        val a0 = (i.toFloat() / segments) * 6.2831853f
        val a1 = ((i + 1).toFloat() / segments) * 6.2831853f
        val p0 = cam.project(V3(center.x + kotlin.math.cos(a0) * radius, center.y + kotlin.math.sin(a0) * radius, center.z)) ?: return
        val p1 = cam.project(V3(center.x + kotlin.math.cos(a1) * radius, center.y + kotlin.math.sin(a1) * radius, center.z)) ?: return
        tri(c, p0, p1, shade(color, (0.92f + 0.06f * kotlin.math.sin(a0)) * shadeBoost), writeDepth, fog)
    }
}

/**
 * 一个盒子要能画出来，最薄那一维的半轴至少要有这么长（米）。
 *
 * 1.5 毫米：比任何真实零件都薄，又高于浮点误差，
 * 于是"厚度为 0 的平面物体"会被判成退化，而不是喂给圆角算出一个空区间。
 */
private const val MIN_HALF_EXTENT = 0.0015f

/**
 * 圆角盒子（连续曲面）。
 *
 * 早先的版本是把盒子切成薄片、每片缩一点，结果在收窄处每片的顶面露出一条亮边，
 * 冰箱和床侧面全是一道道横杠——那是台阶，不是圆角。
 *
 * 这一版沿高度取若干圈截面（两端密、中间疏），相邻两圈连成四块梯形面，明暗按各自法线算。
 * 平面和圆角之间没有接缝，光顺着过去是连续的——玩具的那种"肉"感就出来了。
 */
fun Frame.roundBox(
    cam: Camera,
    center: V3,
    size: V3,
    color: Int,
    fog: Fog?,
    yawDeg: Float = 0f,
    shadeBoost: Float = 1f,
    round: Float = 0.04f,
    bands: Int = 6,
    writeDepth: Boolean = true,
) {
    val hx = abs(size.x) / 2f
    val hy = abs(size.y) / 2f
    val hz = abs(size.z) / 2f
    val h = hy * 2f
    // 真实房间的语义包围盒里，窗、画、门这类贴墙的平面物体有一维厚度是 0。
    // 半轴为 0 时下面圆角的上界会算成 0 甚至负数，coerceIn 的空区间会直接抛
    // IllegalArgumentException 把人踢出应用（0.2.0 在真机上就是这么闪退的）。
    // 这种退化物没有任何体积可画，跳过它，同一物体的其它零件照常出现。
    if (minOf(hx, hy, hz) < MIN_HALF_EXTENT) return
    val r = round.coerceIn(0.001f, minOf(hx, hz, hy) * 0.98f)
    val rad = Math.toRadians(yawDeg.toDouble()).toFloat()
    val cs = kotlin.math.cos(rad)
    val sn = kotlin.math.sin(rad)

    fun insetAt(y: Float): Float {
        val d = maxOf(r - y, y - (h - r), 0f)
        return r - sqrt(maxOf(0f, r * r - d * d))
    }

    val ys = (0..bands).map { i ->
        val t = i.toFloat() / bands
        h * (1f - kotlin.math.cos(t * 3.1415927f)) / 2f
    }

    fun ring(y: Float): List<V3> {
        val ins = insetAt(y)
        val ax = (hx - ins).coerceAtLeast(0.002f)
        val az = (hz - ins).coerceAtLeast(0.002f)
        val wy = center.y - hy + y
        return listOf(-ax to -az, ax to -az, ax to az, -ax to az).map { (x, z) ->
            V3(center.x + x * cs - z * sn, wy, center.z + x * sn + z * cs)
        }
    }

    val rings = ys.map { ring(it) }

    fun paint(v: List<V3>) {
        val n = (v[1] - v[0]).cross(v[2] - v[0])
        val nl = n.len().coerceAtLeast(1e-6f)
        val nn = V3(n.x / nl, n.y / nl, n.z / nl)
        val fc = V3(
            (v[0].x + v[1].x + v[2].x + v[3].x) / 4f,
            (v[0].y + v[1].y + v[2].y + v[3].y) / 4f,
            (v[0].z + v[1].z + v[2].z + v[3].z) / 4f,
        )
        val outward = Camera.dot(nn, fc - center)
        val normal = if (outward < 0f) V3(-nn.x, -nn.y, -nn.z) else nn
        if (Camera.dot(normal, cam.pos - fc) <= 0f) return
        val nd = Camera.dot(normal, LIGHT_DIR)
        // 朝上的面再补一道很淡的高光：糖霜那种"顶面亮、侧面柔"的层次，
        // 只抬环境光会糊成一片，得让顶面比别人亮一点点。
        val sheen = if (normal.y > 0.65f) (normal.y - 0.65f) / 0.35f * 0.07f else 0f
        // 掠射面（侧边、圆角转过去的地方）提一点点亮：蜡质、糖霜那种边缘发白的软感。
        // 不这么做，圆角只是"切得圆"，看着还是硬的。
        val view = cam.pos - fc
        val vl = view.len().coerceAtLeast(1e-5f)
        val vd = kotlin.math.abs(Camera.dot(normal, V3(view.x / vl, view.y / vl, view.z / vl)))
        val rim = 0.11f * (1f - vd)
        val lit = 0.97f + 0.22f * nd + sheen + rim
        val p = v.map { cam.project(it) ?: return }
        quad(p[0], p[1], p[2], p[3], shade(color, lit * shadeBoost), fog, writeDepth)
    }

    for (i in 0 until bands) {
        val lo = rings[i]
        val hi = rings[i + 1]
        for (k in 0 until 4) {
            val k2 = (k + 1) % 4
            paint(listOf(lo[k], lo[k2], hi[k2], hi[k]))
        }
    }
    paint(rings.last())
    paint(rings.first().reversed())
}

/**
 * 地面上的一圈环（不是实心盘）。
 *
 * 用来标"就是这一个"。实心光圈压在彩色地毯上会变成一块脏斑，
 * 一圈留了洞的环才像"聚光灯打在这儿"，底下的东西还看得见。
 */
fun Frame.ringXZ(cam: Camera, at: V3, rInner: Float, rOuter: Float, argb: Int, segments: Int = 40) {
    for (i in 0 until segments) {
        val a0 = (i.toFloat() / segments) * 6.2831853f
        val a1 = ((i + 1).toFloat() / segments) * 6.2831853f
        fun pt(a: Float, r: Float): Screen? = cam.project(
            V3(at.x + kotlin.math.cos(a) * r, at.y, at.z + kotlin.math.sin(a) * r)
        )
        val i0 = pt(a0, rInner) ?: continue
        val o0 = pt(a0, rOuter) ?: continue
        val o1 = pt(a1, rOuter) ?: continue
        val i1 = pt(a1, rInner) ?: continue
        quad(i0, o0, o1, i1, argb, null, writeDepth = false)
    }
}
