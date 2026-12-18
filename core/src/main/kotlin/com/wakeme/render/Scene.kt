package com.wakeme.render

import com.wakeme.sem.V3
import com.wakeme.soul.Pose
import com.wakeme.vocab.Behavior
import com.wakeme.vocab.Vocabulary

/**
 * 房间里的一个东西。语义网格识别出来的和我手工摆的演示房间，都变成这个。
 */
data class SceneItem(
    val id: Int,
    val label: String,
    /** 英文词，就是玩家要喊的那个词 */
    val en: String,
    val zh: String,
    val center: V3,
    val size: V3,
    val yawDeg: Float = 0f,
    val color: Int = 0xFFB9AFA0.toInt(),
    val behavior: Behavior = Behavior.GLOW,
    /** 挂在墙上的东西不落地，不画影子 */
    val onWall: Boolean = false,
) {
    val minY: Float get() = center.y - size.y / 2f
    val maxY: Float get() = center.y + size.y / 2f

    /** 标签挂点 */
    val anchor: V3 get() = V3(center.x, maxY + 0.12f, center.z)
}

/** 一个物体的当前状态：醒了没、醒来多久、随时在等你叫 */
enum class ItemPhase { DORMANT, ASKED, AWAKE }

data class ItemState(
    val phase: ItemPhase = ItemPhase.DORMANT,
    /** 醒来后经过的秒数 */
    val awakeFor: Float = 0f,
    val phaseSeed: Float = 0f,
)

/**
 * 演示房间。
 *
 * 为什么要有他：语义网格得在真房间里跑，我这边没有头显。但一个作品不能只有逻辑，
 * 所以我按一间真实的两居室摆了一套东西——朝向、尺寸、离地高度都是照着实物来的。
 * 头显里识别成功就用真网格，识别不到就用他兜底：至少 demo 永远能演。
 */
object DemoRoom {

    const val W = 6.2f   // 宽（x）
    const val D = 5.2f   // 深（z）
    const val H = 2.75f  // 层高

    /**
     * 马卡龙配色。
     *
     * 规矩：饱和度不高但明度很高，相邻两件东西的色相必须拉开——
     * 一屋子东西同时入画时，你靠颜色就能分清"那张桌子"和"那把椅子"。
     * 深色只留给屏幕（他要当一块黑），其余全往奶、杏、薄荷、樱粉上走。
     */
    fun colorOf(label: String): Int = when (label) {
        "TABLE" -> 0xFFF0C095.toInt()          // 奶油杏
        "CHAIR" -> 0xFFFFD98A.toInt()          // 柠檬奶黄
        "SOFA" -> 0xFFB6AFE0.toInt()           // 薰衣草
        "BED" -> 0xFF9ACBEE.toInt()            // 天空蓝
        "PLANT" -> 0xFF8FCB9A.toInt()          // 抹茶绿
        "LAMP" -> 0xFFFFE9B0.toInt()           // 奶油白（他会发光）
        "REFRIGERATOR" -> 0xFFA6D8E4.toInt()   // 冰蓝
        "WASHING_MACHINE" -> 0xFFC8BCE8.toInt() // 淡紫
        "AIR_CONDITIONER" -> 0xFFA9DFC9.toInt() // 薄荷
        "CURTAIN" -> 0xFFF0A0B4.toInt()        // 樱粉
        "CABINET" -> 0xFFE3AC72.toInt()        // 焦糖
        "WALL_ART" -> 0xFFF5B98C.toInt()       // 蜜桃
        "DOOR" -> 0xFFE6CE9E.toInt()           // 米白
        "WINDOW" -> 0xFFB9DAF2.toInt()         // 天光
        "SCREEN" -> 0xFF6F6890.toInt()         // 靛紫（唯一的深色）
        "STAIRWAY" -> 0xFFE3D8C4.toInt()
        else -> 0xFFD8D2C6.toInt()
    }

    /**
     * 一间"活人住着"的屋子：餐桌对着窗、沙发靠墙、绿植在角落、冰箱贴墙、空调挂高处。
     * 位置不是随便填的——站在屋里看一圈，东西该在的地方他就在。
     */
    fun items(): List<SceneItem> {
        val byLabel = Vocabulary.all.associateBy { it.label }
        var next = 0
        fun make(
            label: String, center: V3, size: V3,
            yaw: Float = 0f, onWall: Boolean = false,
        ): SceneItem {
            val w = byLabel[label]
                ?: error("词表里没有 $label")
            return SceneItem(
                id = next++,
                label = label,
                en = w.en,
                zh = w.zh,
                center = center,
                size = size,
                yawDeg = yaw,
                color = colorOf(label),
                behavior = w.behavior,
                onWall = onWall,
            )
        }

        return listOf(
            // 后墙（-z）：窗居中偏左，窗帘挂在窗右侧，左边一幅画
            make("WINDOW", V3(-0.45f, 1.60f, -(D / 2f) + 0.05f), V3(1.52f, 1.32f, 0.07f), onWall = true),
            make("CURTAIN", V3(0.86f, 1.66f, -(D / 2f) + 0.13f), V3(0.54f, 2.02f, 0.06f), onWall = true),
            make("WALL_ART", V3(-2.05f, 1.62f, -(D / 2f) + 0.05f), V3(0.80f, 0.62f, 0.06f), onWall = true),
            // 左墙（-x）：电视、冰箱、洗衣机
            make("SCREEN", V3(-(W / 2f) + 0.06f, 1.38f, -0.75f), V3(0.07f, 0.76f, 1.30f), onWall = true),
            make("REFRIGERATOR", V3(-(W / 2f) + 0.42f, 1.78f / 2f, 0.55f), V3(0.66f, 1.78f, 0.70f), yaw = -90f),
            make("WASHING_MACHINE", V3(-(W / 2f) + 0.40f, 0.86f / 2f, 1.62f), V3(0.62f, 0.86f, 0.62f), yaw = -90f),
            // 右墙（+x）：空调挂高处，门在前段
            make("AIR_CONDITIONER", V3((W / 2f) - 0.20f, 2.30f, -1.55f), V3(0.30f, 0.34f, 1.02f), onWall = true),
            make("DOOR", V3((W / 2f) - 0.06f, 1.02f, 1.55f), V3(0.08f, 2.04f, 0.94f), onWall = true),
            // 后左角：床
            make("BED", V3(-2.05f, 0.52f / 2f, -1.80f), V3(1.34f, 0.52f, 1.92f)),
            // 中间：餐桌 + 两把椅子
            make("TABLE", V3(-0.35f, 0.74f / 2f, -0.55f), V3(1.40f, 0.74f, 0.85f)),
            // 只留一把，拉到桌子这一侧、正对桌面：一个人坐的位置，比两把对称摆放更像真有人住
            make("CHAIR", V3(-0.62f, 0.90f / 2f, 0.36f), V3(0.48f, 0.92f, 0.50f), yaw = 198f),
            // 右侧：沙发朝向桌子，后面一盏落地灯
            make("SOFA", V3(2.02f, 0.80f / 2f, -0.55f), V3(0.94f, 0.80f, 1.58f)),
            make("LAMP", V3(1.05f, 1.55f / 2f, -1.62f), V3(0.34f, 1.55f, 0.34f)),
            // 后右角：绿植
            make("PLANT", V3(2.58f, 1.18f / 2f, -2.02f), V3(0.52f, 1.18f, 0.52f)),
            // 门前：鞋柜
            make("CABINET", V3(-2.62f, 0.94f / 2f, 1.95f), V3(0.50f, 0.94f, 0.98f)),
        )
    }
}

/**
 * 真实房间的外壳。
 *
 * 演示房间是手写的 6.2×5.2 米，可真到了用户家里，那间屋多大、地面在多高、
 * 天花板在哪，只有网格知道。把扫描到的顶点拢成这个盒子，
 * 画出来的墙和地板才对得上他站的地方——否则东西会被塞进一个别人家的尺寸里，
 * 人站在屋里看着就像"根本没扫我的房间"。
 */
data class RoomBox(
    val minX: Float, val maxX: Float,
    val minY: Float, val maxY: Float,
    val minZ: Float, val maxZ: Float,
) {
    val w: Float get() = maxX - minX
    val d: Float get() = maxZ - minZ
    val h: Float get() = maxY - minY

    /** 尺寸像不像一个能住人的房间：太小是桌面/角落，太大是把走廊和隔壁都圈进来了 */
    val plausible: Boolean
        get() = w in 1.2f..14f && d in 1.2f..14f && h in 1.6f..4.5f

    companion object {
        fun of(points: List<V3>): RoomBox? {
            if (points.size < 8) return null
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (p in points) {
                if (p.x < minX) minX = p.x
                if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y
                if (p.y > maxY) maxY = p.y
                if (p.z < minZ) minZ = p.z
                if (p.z > maxZ) maxZ = p.z
            }
            return RoomBox(minX, maxX, minY, maxY, minZ, maxZ)
        }
    }
}

/**
 * 把一屋子东西画出来。
 *
 * 顺序是刻意的：天花板 → 后墙 → 地面 → 影子 → 物体（远的先画）。
 * 这样不用深度排序也不会穿帮，因为我们本来就有 z-buffer，顺序只是省事。
 *
 * @param room 真实房间的边界。传了就按你家的尺寸画墙和地板，不再用演示房间那套常量。
 */
fun drawScene(
    frame: Frame,
    cam: Camera,
    items: List<SceneItem>,
    states: Map<Int, ItemState>,
    now: Float,
    wallTop: Int = 0xFFEADFCE.toInt(),
    wallBottom: Int = 0xFFCEC0AA.toInt(),
    floorColor: Int = 0xFFDDCBAE.toInt(),
    room: RoomBox? = null,
) {
    val fog = Fog(3.6f, 9.5f, wallBottom)
    frame.clear(wallTop, wallBottom)

    if (room != null) {
        // 你家：地板就是你站的那块地，墙就在网格的边界上。
        // 天花板只用来看住"别画到天上去"，不额外上色——真天花板什么样，头显里本来就看得见。
        val y0 = room.minY
        frame.box(
            cam,
            center = V3((room.minX + room.maxX) / 2f, y0 - 0.02f, (room.minZ + room.maxZ) / 2f),
            size = V3(room.w, 0.04f, room.d),
            color = floorColor, fog = fog, skipBottom = true,
        )
        val wallH = room.h
        val wallY = y0 + wallH / 2f
        val cx = (room.minX + room.maxX) / 2f
        val cz = (room.minZ + room.maxZ) / 2f
        // 四面墙都画（演示房间只画三面，是因为固定机位永远看不到第四面）
        frame.box(cam, V3(cx, wallY, room.minZ - 0.03f), V3(room.w, wallH, 0.06f), 0xFFDCCDB8.toInt(), fog)
        frame.box(cam, V3(cx, wallY, room.maxZ + 0.03f), V3(room.w, wallH, 0.06f), 0xFFD8C9B4.toInt(), fog)
        frame.box(cam, V3(room.minX - 0.03f, wallY, cz), V3(0.06f, wallH, room.d), 0xFFD2C2AC.toInt(), fog)
        frame.box(cam, V3(room.maxX + 0.03f, wallY, cz), V3(0.06f, wallH, room.d), 0xFFC7B7A2.toInt(), fog)
    } else {
        val hw = DemoRoom.W / 2f
        val hd = DemoRoom.D / 2f

        // 地面：一块大平板
        frame.box(
            cam,
            center = V3(0f, -0.02f, 0f),
            size = V3(DemoRoom.W, 0.04f, DemoRoom.D),
            color = floorColor, fog = fog, skipBottom = true,
        )

        // 地毯：桌子底下垫一块，房间才像有人收拾过，而不是家具摆样
        frame.box(
            cam, V3(-0.34f, 0.002f, -0.50f), V3(2.20f, 0.004f, 1.55f),
            0xFFA9C9B6.toInt(), fog, skipBottom = true,
        )

        // 三面墙 + 天花板，只求围出一个能喘气的方盒子
        frame.box(
            cam, V3(0f, DemoRoom.H + 0.03f, 0f), V3(DemoRoom.W, 0.06f, DemoRoom.D),
            0xFFF2E9DC.toInt(), fog, skipBottom = false,
        )
        frame.box(cam, V3(0f, DemoRoom.H / 2f, -hd - 0.03f), V3(DemoRoom.W, DemoRoom.H, 0.06f), 0xFFDCCDB8.toInt(), fog)
        frame.box(cam, V3(-hw - 0.03f, DemoRoom.H / 2f, 0f), V3(0.06f, DemoRoom.H, DemoRoom.D), 0xFFD2C2AC.toInt(), fog)
        frame.box(cam, V3(hw + 0.03f, DemoRoom.H / 2f, 0f), V3(0.06f, DemoRoom.H, DemoRoom.D), 0xFFC7B7A2.toInt(), fog)
    }

    // 影子铺在地上。真实房间里地面在 y = room.minY，不能还按演示房间的 0 来贴
    val floorY = room?.minY ?: 0f

    // 影子先全部铺一遍（不写深度），物体再压上去
    for (it in items) {
        if (it.onWall) continue
        val st = states[it.id] ?: ItemState()
        // 影子用两枚同心圆叠出来：外层大而淡、内层小而深，边缘就成了渐隐。
        // 试过按占地画方影子，硬边方角在地上像贴了块灰瓷砖，还是圆的像光挡出来的。
        val awake = st.phase == ItemPhase.AWAKE
        val rOuter = maxOf(it.size.x, it.size.z) * 0.62f
        val rInner = maxOf(it.size.x, it.size.z) * 0.40f
        val cx = it.center.x - 0.03f
        val cz = it.center.z + 0.03f
        frame.disc(cam, V3(cx, floorY + 0.004f, cz), rOuter, if (awake) 0x08000000 else 0x0D000000)
        frame.disc(cam, V3(cx, floorY + 0.005f, cz), rInner, if (awake) 0x0C000000 else 0x16000000)
    }

    // 正在被叫的那个，地上再打一圈琥珀色聚光：光看物体的边还不够，
    // 一眼扫过去得知道"他在哪儿"。
    for (it in items) {
        val st = states[it.id] ?: continue
        if (st.phase != ItemPhase.ASKED) continue
        val r = maxOf(maxOf(it.size.x, it.size.z) * 0.62f, 0.42f)
        frame.ringXZ(cam, V3(it.center.x, floorY + 0.006f, it.center.z), r * 0.86f, r, 0x88FFB74D.toInt())
    }

    // 醒着的先画地面暖光，让"亮起来"有地方可落
    for (it in items) {
        val st = states[it.id] ?: continue
        if (st.phase != ItemPhase.AWAKE) continue
        val k = (st.awakeFor / 0.8f).coerceAtMost(1f)
        frame.disc(
            cam, V3(it.center.x, floorY + 0.008f, it.center.z),
            maxOf(it.size.x, it.size.z) * (0.34f + 0.14f * k),
            ((0.10f * k * 255).toInt() shl 24) or 0x00FFC070,
        )
    }

    // 物体：按离相机由远到近画（配合 z-buffer，纯属好看且稳）
    val sorted = items.sortedByDescending { (it.center - cam.pos).len() }
    for (it in sorted) {
        val st = states[it.id] ?: ItemState()
        val pose = when (st.phase) {
            ItemPhase.DORMANT -> com.wakeme.soul.Soul.dormantPose(it.behavior, now, st.phaseSeed)
            ItemPhase.ASKED -> com.wakeme.soul.Soul.askingPose(now, st.phaseSeed)
            ItemPhase.AWAKE -> com.wakeme.soul.Soul.pose(it.behavior, st.awakeFor, st.phaseSeed)
        }

        var color = it.color
        if (st.phase == ItemPhase.DORMANT) {
            // 没被叫到的东西是灰的——这就是整个游戏的目标可视化
            color = desaturate(color, 0.22f, 0.10f)
        }
        if (pose.emissive > 0f) {
            color = brighten(color, pose.emissive * 0.26f)
        }

        // 正在被叫的那个：先画一圈比自己大一点的琥珀色外壳，本体再压上去。
        // 世界里的"选中"必须有轮廓，光靠亮一点在暖色房间里根本看不出来（模拟器上试过）。
        if (st.phase == ItemPhase.ASKED) {
            drawItem(frame, cam, it, pose, RIM_COLOR, fog, inflate = RIM_INFLATE)
        }
        drawItem(frame, cam, it, pose, color, fog, inflate = 0f)
    }
}

/** 被叫到的物体外圈那道边的颜色：暖琥珀，和马卡龙底色拉得开 */
private val RIM_COLOR = 0xFFFFB74D.toInt()

/** 外圈厚度（米）。1.6cm 在大约 3 米外还有 2~3 像素，刚好能看见又不至于糊成一团 */
private const val RIM_INFLATE = 0.022f

/**
 * 物体本体任一维的最小值（米）。
 *
 * 真实的房间网格里，窗、画、门、墙上的装饰都是"一张面"，语义分割给出的包围盒
 * 某一维就是 0。零厚度的东西画不出来，还会让渲染器的圆角区间变空、抛异常。
 * 8 毫米：远看仍是薄片，但已经有了能画出来的体积。
 */
private const val MIN_BODY_SIZE = 0.008f

/** 单个零件的最小尺寸（米）。零件尺寸是从包围盒派生出来的，同样可能退化成 0 */
private const val MIN_PART_SIZE = 0.004f

/**
 * 画一件东西。inflate > 0 时是他的外圈：整体撑大一圈、统一颜色，不参与明暗。
 *
 * 为什么不用包围盒画个框：包围盒对"椅子"这种有洞的东西等于画了个大箱套，
 * 比他本身还难看。按零件撑大一圈，轮廓就贴着真实形状走。
 */
private fun drawItem(
    frame: Frame,
    cam: Camera,
    it: SceneItem,
    pose: Pose,
    color: Int,
    fog: Fog?,
    inflate: Float,
) {
    val halo = inflate > 0f
    val boost = if (halo) 1f else 1f + pose.emissive * 0.25f
    val d = inflate

    // 真实房间的语义包围盒经常有一维是 0（窗、画、门就是一张面，分割出来的碎块更甚）。
    // 零厚度的物体撑不出体块，只会退化成一条线；先给它一个看得见的最小厚度，
    // 再交给渲染器——否则圆角计算里的区间会变空，整个应用被异常带崩。
    val sx = it.size.x.coerceAtLeast(MIN_BODY_SIZE)
    val sy = it.size.y.coerceAtLeast(MIN_BODY_SIZE)
    val sz = it.size.z.coerceAtLeast(MIN_BODY_SIZE)

    val h = sy * pose.scaleY
    val baseY = if (it.onWall) it.center.y - sy / 2f else it.minY
    val yOff = pose.dy

    val parts = Parts.of(it.label, V3(sx, sy, sz))
    if (parts.isEmpty()) {
        // 没有专门画法的（窗、画、门、空调）：一个盒子
        val y = if (it.onWall) it.center.y + yOff else baseY + h / 2f + yOff
        frame.roundBox(
            cam,
            center = V3(it.center.x + pose.dx, y, it.center.z + pose.dz),
            size = V3(sx * pose.scaleX + d * 2f, h + d * 2f, sz * pose.scaleZ + d * 2f),
            color = color, fog = fog,
            yawDeg = it.yawDeg + pose.yawDeg,
            shadeBoost = boost,
            round = minOf(sx, sy, sz) * 0.22f,
            bands = 5,
            writeDepth = !halo,
        )
        return
    }

    val rad = Math.toRadians((it.yawDeg + pose.yawDeg).toDouble()).toFloat()
    val cs = kotlin.math.cos(rad)
    val sn = kotlin.math.sin(rad)
    for (p in parts) {
        // 零件尺寸跟着姿态缩放：竖直方向乘 scaleY，水平方向乘 scaleX/scaleZ
        // 末位再兜一道底：零件自己的尺寸也可能是从退化包围盒算出来的 0。
        val pz = V3(
            (p.size.x * pose.scaleX + d * 2f).coerceAtLeast(MIN_PART_SIZE),
            (p.size.y * pose.scaleY + d * 2f).coerceAtLeast(MIN_PART_SIZE),
            (p.size.z * pose.scaleZ + d * 2f).coerceAtLeast(MIN_PART_SIZE),
        )
        // 零件中心（局部坐标 → 世界坐标，先缩放再旋转）
        val lx = p.cx * pose.scaleX
        val lz = p.cz * pose.scaleZ
        val wx = it.center.x + pose.dx + lx * cs - lz * sn
        val wz = it.center.z + pose.dz + lx * sn + lz * cs
        when (p.shape) {
            Shape.BOX -> {
                val wy = baseY + (p.cy + p.size.y / 2f) * pose.scaleY + yOff
                // 圆角按零件最薄那一维走：薄板只倒一点点，坐垫倒得多。
                // 这一行就是整个"玩具感"的开关——没有零件是尖角的。
                val thin = minOf(pz.x, pz.y, pz.z)
                val rr = (thin * 0.56f).coerceIn(0.010f, 0.120f)
                frame.roundBox(
                    cam,
                    center = V3(wx, wy, wz),
                    size = pz,
                    color = if (halo) color else shade(color, p.light),
                    fog = fog,
                    yawDeg = it.yawDeg + pose.yawDeg,
                    shadeBoost = boost,
                    round = rr,
                    bands = if (pz.y < 0.05f) 4 else 6,
                    writeDepth = !halo,
                )
            }
            // 旋转体：只有竖直方向有意义，yaw 对圆没用，但位置照样跟着转
            Shape.CONE -> {
                val r = pz.x / 2f
                frame.cone(
                    cam,
                    center = V3(wx, baseY + p.cy * pose.scaleY + yOff - d, wz),
                    rBottom = r, rTop = r * p.taper, height = pz.y,
                    color = if (halo) color else shade(color, p.light), fog = fog,
                    shadeBoost = 1f,
                    writeDepth = !halo,
                )
            }
            // 圆片：cy 就是圆心高度
            Shape.PLATE -> {
                frame.plate(
                    cam,
                    center = V3(wx, baseY + p.cy * pose.scaleY + yOff, wz),
                    radius = pz.x / 2f,
                    color = if (halo) color else shade(color, p.light), fog = fog,
                    writeDepth = !halo,
                )
            }
        }
    }
}

/** 抽掉饱和度往灰里走：还没被叫到的东西都长这样 */
fun desaturate(argb: Int, toGray: Float, darken: Float): Int {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    val lum = (r * 0.30f + g * 0.59f + b * 0.11f)
    fun ch(v: Int) = ((v + (lum - v) * toGray) * (1f - darken)).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

/** 往白里推，模拟自发光 */
fun brighten(argb: Int, k: Float): Int {
    fun ch(v: Int) = (v + (255 - v) * k).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or
        (ch((argb shr 16) and 0xFF) shl 16) or
        (ch((argb shr 8) and 0xFF) shl 8) or
        ch(argb and 0xFF)
}