package com.wakeme.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.wakeme.game.Phase
import com.wakeme.game.RollCall
import com.wakeme.game.RollTarget
import com.wakeme.render.Camera
import com.wakeme.render.DemoRoom
import com.wakeme.render.Frame
import com.wakeme.render.ItemPhase
import com.wakeme.render.ItemState
import com.wakeme.render.SceneItem
import com.wakeme.render.drawScene
import com.wakeme.sem.V3
import com.wakeme.vocab.Vocabulary

/**
 * 侧门：没有空间服务的设备上，把同一场游戏完整跑一遍。
 *
 * 为什么要有他：语义网格、Full Space、窗口容器全是 PICO 空间服务给的，
 * 普通安卓（包括 Mac 上的模拟器）一样都没有。但"认房间"只是这个作品的一半，
 * 另一半是"叫名字他就活过来"——那部分一行都不用空间 SDK。
 *
 * 所以这里是一个纯 View 的版本：同一套 core（分割后的词表、匹配、状态机、16 种活法、光栅器），
 * 换掉的是"房间从哪来"（固定演示房间）和"话从哪来"（键盘 / 系统语音）。
 * 一条代码路都不共用 Compose，这样它在任何 API 35 设备上都能起来。
 */
class FallbackActivity : Activity() {

    companion object {
        /** 进门的原因（"模拟器里拿不到空间容器"之类），由 EntryActivity 带进来 */
        const val EXTRA_REASON = "reason"
    }

    private lateinit var view: StageView
    private lateinit var input: EditText
    private lateinit var hint: TextView
    private var speech: AndroidSpeechSource? = null
    private var listening = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = StageView(this)
        speech = AndroidSpeechSource(this)

        val root = FrameLayout(this)
        root.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        // 底部控制条：输入框 + 说 + 换一个 + 重来 + 自动演示 + 开麦
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(16))
            setBackgroundColor(Chrome.PANEL)
        }
        input = EditText(this).apply {
            hint = "说出他的名字，例如 lamp"
            setTextColor(Chrome.INK)
            setHintTextColor(Chrome.FAINT)
            inputType = InputType.TYPE_CLASS_TEXT
            textSize = 16f
            setSingleLine()
            setPadding(dp(14), 0, dp(14), 0)
            background = Chrome.block(Chrome.CARD, dp(13).toFloat(), Chrome.LINE, dp(1).toFloat())
        }
        bar.addView(input, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(12) })

        bar.addView(btn("叫他", primary = true) { submit(input.text.toString()) })
        bar.addView(btn("换一个") { view.skip() })
        bar.addView(btn("重来") { view.restart() })
        bar.addView(btn("自动演示") { view.toggleAuto() })
        bar.addView(btn("开麦") { toggleMic() })

        // 为什么进了侧门，说清楚。半句话就够，别让人猜自己是不是装错了版本
        val why = intent?.getStringExtra(EXTRA_REASON).orEmpty().ifEmpty { SpatialRuntime.reason }
        val voice = if (speech?.available == true) "可以开麦，也可以直接打字。" else "没有语音识别服务，用打字。"
        val head = if (why.isEmpty()) "演示房间：不去认你的屋子。" else "$why。房间是演示房间，不去认你的屋子。"

        hint = TextView(this).apply {
            setTextColor(Chrome.DIM)
            textSize = 13f
            setPadding(dp(20), dp(12), dp(20), dp(6))
            setBackgroundColor(Chrome.PANEL)
            text = "$head$voice"
        }

        val hairline = View(this).apply { setBackgroundColor(Chrome.LINE) }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Chrome.PANEL)
        }
        column.addView(hairline, LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        column.addView(hint, LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        column.addView(bar, LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        root.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { gravity = Gravity.BOTTOM })

        setContentView(root)

        // 控制条量完高矮再告诉画面，底部两行字要躲开它
        column.post { view.bottomInset = column.height }
    }

    private fun submit(text: String) {
        if (text.isBlank()) return
        view.say(text)
        input.setText("")
    }

    private fun toggleMic() {
        val s = speech ?: return
        if (!s.available) {
            hint.text = "这台设备没有语音识别服务（模拟器常见）。用打字一样能玩。"
            return
        }
        if (listening) {
            s.stop()
            listening = false
            hint.text = "麦克风已关。"
            return
        }
        listening = true
        hint.text = "在听……说完一句会自动判断。"
        s.start({ partial -> hint.text = "听到：$partial…" }, { final ->
            listening = false
            hint.text = "听到：$final"
            submit(final)
        }, { err ->
            listening = false
            if (err.isNotBlank()) hint.text = err else hint.text = "没听清，再来一次。"
        })
    }

    /**
     * 药丸按钮。
     *
     * 用 TextView 而不是 Button：系统 Button 自带一层 Material 底色和会跑偏的内边距，
     * 压在这个奶油界面上像一块补丁。自己给形状和边距，主次才分得清。
     */
    private fun btn(label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(if (primary) 0xFFFFFBF2.toInt() else Chrome.INK)
            typeface = Typeface.create(Typeface.DEFAULT, if (primary) Typeface.BOLD else Typeface.NORMAL)
            setPadding(dp(18), 0, dp(18), 0)
            background = if (primary) Chrome.pill(Chrome.AMBER) else Chrome.pill(Chrome.CARD, Chrome.LINE)
            isClickable = true
            setOnClickListener { onClick() }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48))
            lp.leftMargin = dp(8)
            layoutParams = lp
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        speech?.stop()
        view.stop()
        super.onDestroy()
    }

    /**
     * 画面本体：一帧一帧把 core 的光栅器画出来，再把标签叠上去。
     * 和头显里那块面板用的是同一个 drawScene，所以调色、动画、活法全都一致。
     */
    @SuppressLint("ViewConstructor")
    class StageView(context: Activity) : View(context) {

        private val w = 720
        private val h = 520
        private val frames = Frame(w, h)
        private val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        private val cam = Camera(
            pos = V3(0.95f, 2.22f, 2.56f),
            target = V3(-0.62f, 0.52f, -1.35f),
            fovYDeg = 61f,
            width = w, height = h,
        )

        private val items: List<SceneItem> = DemoRoom.items()
        private var roll: RollCall = build()
        private var note = "先叫离你最近的那个。"
        private var heard = ""
        private var auto = false
        private var lastAutoAt = 0f
        private var t0 = SystemClock.uptimeMillis()
        private var now = 0f
        private var started = false
        /** 底部控制条挡住的高度，文字要躲开他 */
        var bottomInset = 0
        private var lastDrawAt = 0L
        private var lastAwake = 0
        private var flashAt = -99f

        private val pChip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE61B1E26.toInt() }
        /** 正在被叫的那个标签描一道琥珀边，和地上那圈聚光是一个颜色 */
        private val pChipEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFB74D.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        // 屋子是奶油色的，字必须反过来：深褐压浅底，和面板那边同一套色
        private val pWord = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFE2B4.toInt(); textSize = 30f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val pZh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB99B76.toInt(); textSize = 20f }
        private val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Chrome.INK; textSize = 40f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        private val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Chrome.DIM; textSize = 21f }
        private val pNote = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Chrome.INK; textSize = 24f }
        private val pMeta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Chrome.AMBER; textSize = 30f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val pHeard = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Chrome.FAINT; textSize = 21f }
        /** 叫对的那一下，整屏泛一层很淡的琥珀，像灯真的亮了一下 */
        private val pFlash = Paint(Paint.ANTI_ALIAS_FLAG)

        private val dst = Rect()
        private val chip = RectF()

        init {
            isClickable = true
            setOnClickListener { /* 点画面也可以推进：没在等就直接点下一个 */ }
        }

        private fun build(): RollCall {
            val targets = items.mapNotNull { it ->
                val word = Vocabulary.of(it.label) ?: return@mapNotNull null
                RollTarget(
                    com.wakeme.sem.SemObject(
                        id = it.id, label = it.label, center = it.center, size = it.size,
                        triangles = 12,
                        area = (it.size.x * it.size.y + it.size.y * it.size.z + it.size.x * it.size.z) * 2f,
                        minY = it.minY, maxY = it.maxY,
                    ),
                    word,
                )
            }
            return RollCall(targets)
        }

        fun say(text: String) {
            heard = text
            val out = roll.say(text, now)
            note = out.note
            if (out.finished) note = "全屋都醒了。${out.note}"
            invalidate()
        }

        fun skip() {
            roll.skip(now)
            note = "换一个。"
            invalidate()
        }

        fun restart() {
            roll = build()
            heard = ""
            note = "重新开始。先叫离你最近的那个。"
            invalidate()
        }

        fun toggleAuto() {
            auto = !auto
            lastAutoAt = now
            note = if (auto) "自动演示：他会自己把每个名字叫一遍。" else "自动演示已停。"
            invalidate()
        }

        fun stop() { /* 没有后台线程，留着给 Activity 对称调用 */ }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            t0 = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }

        override fun onDraw(canvas: Canvas) {
            // 侧门是给人"随手跑一下"的，宁可画出一行错误也别整个崩掉
            try {
                drawStage(canvas)
            } catch (t: Throwable) {
                canvas.drawColor(Chrome.BG)
                canvas.drawText("画面出错了：${t.javaClass.simpleName} ${t.message}", 40f, 80f, pNote)
                canvas.drawText("把这一行发给我就能定位。", 40f, 120f, pSub)
            }
        }

        private fun drawStage(canvas: Canvas) {
            val wall = SystemClock.uptimeMillis()
            if (lastDrawAt != 0L && wall - lastDrawAt < 32L) {
                // 30fps 上限：模拟器上 CPU 光栅每帧要填 37 万像素，再快只是白烧电
                postInvalidateOnAnimation()
                return
            }
            lastDrawAt = wall
            now = (wall - t0) / 1000f
            roll.tick(now)

            if (!started) {
                started = true
                roll.askNearest(V3(1f, 1.6f, 1.9f), now)
                note = "他在等你叫他的名字。叫对了，他才肯动。"
            }

            // 自动演示：等 2.4 秒，把正确答案说出来
            if (auto) {
                val cur = roll.asked
                if (cur == null) {
                    if (roll.finished) {
                        auto = false
                        note = "全屋都醒了。${roll.awakenedCount}/${roll.total}"
                    } else {
                        roll.askNearest(V3(1f, 1.6f, 1.9f), now)
                        lastAutoAt = now
                    }
                } else if (now - lastAutoAt > 2.4f) {
                    say(cur.word.en)
                    lastAutoAt = now
                }
            }

            val states = roll.all.associate { s ->
                s.obj.id to ItemState(
                    phase = when (s.phase) {
                        Phase.DORMANT -> ItemPhase.DORMANT
                        Phase.ASKED -> ItemPhase.ASKED
                        Phase.AWAKE -> ItemPhase.AWAKE
                    },
                    awakeFor = if (s.phase == Phase.AWAKE) (now - s.wokeAt).coerceAtLeast(0f) else 0f,
                    phaseSeed = s.obj.id * 0.7f,
                )
            }
            drawScene(frames, cam, items, states, now)
            bmp.setPixels(frames.px, 0, w, 0, 0, w, h)

            // 等比铺满，留黑边也不拉伸
            val sx = width.toFloat() / w
            val sy = height.toFloat() / h
            val s = minOf(sx, sy)
            val dw = (w * s).toInt()
            val dh = (h * s).toInt()
            dst.set((width - dw) / 2, (height - dh) / 2, (width + dw) / 2, (height + dh) / 2)
            canvas.drawBitmap(bmp, null, dst, null)

            val ox = dst.left.toFloat()
            val oy = dst.top.toFloat()

            // 标题：衬线体压一角，像题在纸上
            canvas.drawText("请唤醒我", ox + 44 * s * 0.7f, oy + 64 * s * 0.7f, pTitle)
            canvas.drawText("Wake Me —— 每一件东西，都在等你唤醒他", ox + 44 * s * 0.7f, oy + 98 * s * 0.7f, pSub)

            // 标签
            for (st in roll.all) {
                val item = items.firstOrNull { it.id == st.obj.id } ?: continue
                val p = cam.project(item.anchor) ?: continue
                val x = ox + p.x * s
                val y = oy + p.y * s
                val awake = st.phase == Phase.AWAKE
                val asked = st.phase == Phase.ASKED
                val label = when {
                    awake -> st.word.en
                    asked && st.hintLevel > 0 -> st.hintText
                    else -> "?"
                }
                pWord.textSize = 30f * s * 0.75f
                pZh.textSize = 20f * s * 0.75f
                val tw = pWord.measureText(label)
                val zw = if (awake) pZh.measureText(st.word.zh) else 0f
                val bw = maxOf(tw, zw) + 34 * s
                val bh = if (awake) 74f * s else 52f * s
                chip.set(x - bw / 2, y - bh, x + bw / 2, y)
                canvas.drawRoundRect(chip, 14f * s, 14f * s, pChip)
                if (asked) canvas.drawRoundRect(chip, 14f * s, 14f * s, pChipEdge)
                if (awake) {
                    canvas.drawText(label, x - tw / 2, y - 30f * s, pWord)
                    canvas.drawText(st.word.zh, x - zw / 2, y - 8f * s, pZh)
                } else {
                    canvas.drawText(label, x - tw / 2, y - 14f * s, pWord)
                }
            }

            // 右上角：醒了几件，像墙上的计数牌
            val count = "${roll.awakenedCount} / ${roll.total}"
            canvas.drawText(count, ox + dst.width() - pMeta.measureText(count) - 48 * s * 0.7f, oy + 66 * s * 0.7f, pMeta)

            // 底部文案
            val bottom = oy + dst.height() - bottomInset - 22 * s * 0.7f
            canvas.drawText(note, ox + 44 * s * 0.7f, bottom - 34 * s * 0.7f, pNote)
            if (heard.isNotBlank()) {
                canvas.drawText("听到：$heard", ox + 44 * s * 0.7f, bottom, pHeard)
            }

            // 唤醒闪光：叫对之后 0.55 秒淡出，别抢戏
            val awake = roll.awakenedCount
            if (awake > lastAwake) {
                lastAwake = awake
                flashAt = now
            }
            val el = now - flashAt
            if (el in 0f..0.55f) {
                pFlash.alpha = ((1f - el / 0.55f) * 96).toInt().coerceIn(0, 255)
                pFlash.color = Chrome.AMBER_LIGHT
                canvas.drawRect(ox, oy, ox + dst.width(), oy + dst.height(), pFlash)
            }

            postInvalidateOnAnimation()
        }
    }
}