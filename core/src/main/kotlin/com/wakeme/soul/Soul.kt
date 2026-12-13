package com.wakeme.soul

import com.wakeme.vocab.Behavior
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 一个物体的"身体"：他现在怎么动、多亮、朝哪偏。
 *
 * 这是整个作品最要紧的一层。说对了名字 → 东西活过来，
 * 但"活过来"不能只是换个颜色。灯要往上亮一截、植物要真的抽高、
 * 椅子要晃、冰箱门要开一条缝冒冷气。每种动法都得像那件东西自己会做的事。
 *
 * 全在这里算，渲染和逻辑都不用管动画细节：
 * 同一个 (Behavior, 时间) 一定得到同一个姿态，所以离线预览和头显里画出来一模一样。
 */
data class Pose(
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val scaleZ: Float = 1f,
    /** 竖直位移（米），正数向上 */
    val dy: Float = 0f,
    /** 水平位移，让东西"凑近你"一点 */
    val dx: Float = 0f,
    val dz: Float = 0f,
    /** 绕竖轴转，度 */
    val yawDeg: Float = 0f,
    /** 自发光强度 0..1，越高越亮 */
    val emissive: Float = 0f,
) {
    fun lerp(o: Pose, t: Float) = Pose(
        scaleX + (o.scaleX - scaleX) * t,
        scaleY + (o.scaleY - scaleY) * t,
        scaleZ + (o.scaleZ - scaleZ) * t,
        dy + (o.dy - dy) * t,
        dx + (o.dx - dx) * t,
        dz + (o.dz - dz) * t,
        yawDeg + (o.yawDeg - yawDeg) * t,
        emissive + (o.emissive - emissive) * t,
    )

    companion object {
        val STILL = Pose()
    }
}

object Soul {

    /** 刚醒过来的那一下：先深吸一口气，再慢慢安定下来（0..1 的"起势"） */
    private fun onset(t: Float): Float {
        if (t >= 1.6f) return 1f
        // 0.35 秒内弹起，之后回落到 1，像被叫到名字时的那一下激灵
        val rise = (t / 0.35f).coerceIn(0f, 1f)
        val settle = if (t < 0.35f) 0f else (t - 0.35f) / 1.25f
        return rise * (1f + 0.10f * sin(settle * PI.toFloat()) * (1f - settle))
    }

    /**
     * 主体姿态。
     * @param t 醒来后过了多少秒
     * @param phase 每个物体自己的相位，避免一屋子东西齐步走
     */
    fun pose(behavior: Behavior, t: Float, phase: Float = 0f): Pose {
        val k = onset(t)
        val w = t * 1.0f + phase
        return when (behavior) {
            // 灯：慢慢亮起来，带一点接触不良的抖
            Behavior.LIGHT_UP -> Pose(
                emissive = (0.55f + 0.45f * ((t / 1.2f).coerceAtMost(1f))) *
                    (1f - 0.06f * abs(sin(t * 31f)) * if (t < 1.5f) 1f else 0f),
                scaleY = 1f + 0.02f * sin(w * 2f),
            )

            // 植物：抽高，叶子（整体）跟着摆
            Behavior.GROW -> Pose(
                scaleY = 1f + 0.16f * ((t / 2.2f).coerceAtMost(1f)) + 0.008f * sin(w * 1.7f),
                scaleX = 1f + 0.10f * ((t / 2.2f).coerceAtMost(1f)) + 0.010f * sin(w * 1.7f + 1f),
                scaleZ = 1f + 0.10f * ((t / 2.2f).coerceAtMost(1f)),
                yawDeg = 3.5f * sin(w * 0.9f),
                emissive = 0.06f,
            )

            // 椅子：原地轻轻摇，像有人刚坐下又站起来
            Behavior.ROCK -> Pose(
                yawDeg = 4.5f * sin(w * 2.2f) * k,
                dy = 0.012f * abs(sin(w * 2.2f)),
                emissive = 0.05f,
            )

            // 沙发/床：呼吸，沉下去再回弹
            Behavior.BREATHE -> Pose(
                scaleY = 1f + 0.035f * sin(w * 1.15f),
                dy = -0.012f + 0.012f * sin(w * 1.15f),
                emissive = 0.05f,
            )

            // 桌子：桌面浮起一层暖光，整张桌子轻轻托一下
            Behavior.GLOW -> Pose(
                dy = 0.008f * sin(w * 1.4f),
                emissive = 0.20f + 0.06f * sin(w * 2.0f),
            )

            // 冰箱：门开一条缝，冷气慢慢往外涌（这里是整机前倾 + 下沿下压来示意门开）
            Behavior.STEAM -> Pose(
                dz = 0.02f * ((t / 0.8f).coerceAtMost(1f)),
                scaleZ = 1f + 0.02f * ((t / 0.8f).coerceAtMost(1f)),
                emissive = 0.16f,
                dy = 0.004f * sin(w * 6.0f) * (if (t < 2.5f) 1f else 0.3f),
            )

            // 洗衣机：滚筒转起来 → 整机跟着震
            Behavior.SPIN -> Pose(
                dx = 0.006f * sin(w * 13f),
                dz = 0.006f * sin(w * 13f + 1.7f),
                emissive = 0.14f,
            )

            // 空调：出风 → 微微上扬，风往外吹
            Behavior.BLOW -> Pose(
                dy = 0.006f * sin(w * 3.1f),
                scaleZ = 1f + 0.012f * sin(w * 3.1f),
                emissive = 0.12f,
            )

            // 窗帘：底部比顶部摆得大，这里用整体绕竖轴扭 + 横向缩放近似
            Behavior.WAVE -> Pose(
                scaleX = 1f + 0.05f * sin(w * 1.1f),
                yawDeg = 5f * sin(w * 1.1f + 0.6f),
                emissive = 0.05f,
            )

            // 柜子：抽屉弹出来一段
            Behavior.SLIDE -> Pose(
                dz = 0.06f * ((t / 0.6f).coerceAtMost(1f)) * (1f - 0.15f * sin(w * 0.8f)),
                emissive = 0.05f,
            )

            // 挂画：颜色在里面流动
            Behavior.FLOW -> Pose(
                emissive = 0.26f + 0.16f * sin(w * 0.7f),
            )

            // 门：慢慢推开
            Behavior.OPEN -> Pose(
                yawDeg = 26f * ((t / 1.4f).coerceAtMost(1f)),
                emissive = 0.05f,
            )

            // 窗：外面天亮一个色阶
            Behavior.DAWN -> Pose(
                emissive = 0.10f + 0.55f * ((t / 2.5f).coerceAtMost(1f)),
            )

            // 屏幕：亮起来，并且一直有极轻的亮暗起伏（像待机的呼吸灯）
            Behavior.WAKE_SCREEN -> Pose(
                emissive = 0.60f + 0.10f * sin(w * 1.3f),
            )

            // 楼梯：灯一格格亮上去 —— 空间效果靠分段发光，这里给整体一个慢脉冲
            Behavior.STEP_LIGHT -> Pose(
                emissive = 0.30f + 0.18f * sin(w * 2.4f),
            )
        }
    }

    /** 还没被叫到：暗着，但不是在"死"。极慢的呼吸，暗示他还在。 */
    fun dormantPose(behavior: Behavior, t: Float, phase: Float = 0f): Pose {
        val w = t * 0.55f + phase
        return Pose(
            scaleY = 1f + 0.004f * sin(w),
            emissive = 0f,
        )
    }

    /** 在等你叫他的名字：轻微一晃，注意是"朝你偏"，不是乱抖 */
    fun askingPose(t: Float, phase: Float = 0f): Pose = Pose(
        yawDeg = 2.4f * sin(t * 1.9f + phase),
        dy = 0.010f * sin(t * 1.9f + phase),
        emissive = 0.42f,
    )
}