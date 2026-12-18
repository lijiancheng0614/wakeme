package com.wakeme.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wakeme.game.Phase
import com.wakeme.game.RollCall
import com.wakeme.game.RollTarget
import com.wakeme.render.DemoRoom
import com.wakeme.render.ItemPhase
import com.wakeme.render.ItemState
import com.wakeme.render.SceneItem
import com.wakeme.sem.SemObject
import com.wakeme.vocab.Vocabulary

/**
 * 全局状态。
 *
 * 一个房间、一场唤醒、一句话。就这么点东西，所以全是 var + mutableStateOf，
 * 不引入 ViewModel —— 这个体量再用架构就只是给自己加噪音。
 */
object Game {

    /** 进程统一的时基。两棵 Compose 树各记各的起点，时间就永远对不上，动画会来回跳 */
    private val epoch = System.nanoTime()

    /** 把 withFrameNanos 给的绝对纳秒换成"应用启动后过了几秒" */
    fun seconds(tNanos: Long): Float = (tNanos - epoch) / 1_000_000_000f

    /** 房间里的东西。识别成功就是真网格，识别不到就是演示房间 */
    var items by mutableStateOf(DemoRoom.items())
        private set

    var roll by mutableStateOf(build())
        private set

    /** 底部那行提示："不是他。再听听自己的声音。" */
    var note by mutableStateOf("先叫离你最近的那个。")
        internal set

    /** 上一次听到的原话，显示出来让人知道自己被听成了什么 */
    var heard by mutableStateOf("")
        private set

    /** 场景从哪来的：真网格 / 演示房间 */
    var source by mutableStateOf("演示房间（还没扫过你家）")
        private set

    var scanning by mutableStateOf(false)

    /** 上一次扫描的体检报告，扫完就在面板上摊开给人看 */
    var report by mutableStateOf<ScanReport?>(null)

    /**
     * 真实房间的边界，来自这次扫描的网格顶点。
     *
     * 房间那一层（Full Space 第一视角）照着它画墙和地板——没有它，
     * 人站在自己家里看到的还是演示房间那个 6.2×5.2 米的壳，识别出来的东西
     * 就会飘在墙外或者嵌进墙里。
     */
    var roomBox by mutableStateOf<com.wakeme.render.RoomBox?>(null)

    /** 时间轴，秒。渲染和逻辑共用同一条，动画才不会各走各的 */
    var now by mutableStateOf(0f)
        private set

    /**
     * 你现在站在哪。房间那一层每帧把它刷进来，
     * 于是"叫最近的那个"才是真的叫离你最近的，而不是叫离演示房间门口最近的。
     */
    var eyePos by mutableStateOf(com.wakeme.sem.V3(1f, 1.6f, 1.9f))

    /** 上一次唤醒之后空着的起点，用来接下一个 */
    private var idleSince = -1f

    /**
     * 醒了几个 / 一共几个。
     *
     * 这两个必须单独出成 Compose 状态：`roll` 是个普通对象，里面改了什么外面看不见。
     * 面板上的进度条之前直接读 `roll.awakenedCount`，而 `Progress()` 又没有参数、
     * 会被 Compose 当成可跳过 —— 于是喊醒了一件，右上角还一直停在 0/24。
     */
    var awakened by mutableStateOf(0)
        private set

    var totalCount by mutableStateOf(0)
        private set

    private fun syncCounts() {
        awakened = roll.awakenedCount
        totalCount = roll.total
    }

    /** 版本号，变了就重画一帧 */
    var version by mutableStateOf(0)

    init {
        // 一进来就先点最近的那个：不让人面对一屋子问号不知道该干嘛
        roll.askNearest(com.wakeme.sem.V3(1f, 1.6f, 1.9f), 0f)
        syncCounts()
    }

    private fun build(): RollCall {
        val targets = items.mapNotNull { it ->
            val w = Vocabulary.of(it.label) ?: return@mapNotNull null
            RollTarget(it.toSemObject(), w)
        }
        return RollCall(targets)
    }

    fun replaceRoom(newItems: List<SceneItem>, from: String) {
        if (newItems.isEmpty()) return
        items = newItems
        roll = build()
        source = from
        note = "认出 ${newItems.size} 样东西。开始叫他们的名字吧。"
        syncCounts()
        version++
    }

    /** 扫不到语义网格时：保留原来的东西（已经认出真房间就别降级），只把来源说明白 */
    fun markDemo(from: String) {
        if (source.startsWith("你家的房间")) return
        source = from
        note = "没扫到语义网格，先用演示房间。体检报告在面板下面。"
        version++
    }

    fun tick(t: Float) {
        // 面板和房间是两棵 Compose 树，各自跑自己的 withFrameNanos，时间基准并不一样。
        // 以前谁后到就用谁的时间，进了房间之后两棵树同时在跑，时间一进一退，
        // 动画跟着抖。这里定死一个方向：只许往前走。
        if (t <= now) return
        now = t
        roll.tick(t)

        // 一件醒了之后自动把下一件点亮：房间那一层没有按钮，
        // 停下等人回面板点"叫最近的"，那口节奏就断了
        if (roll.asked == null && !roll.finished) {
            if (idleSince < 0f) {
                idleSince = t
            } else if (t - idleSince >= 2.2f) {
                roll.askNearest(eyePos, t)
                idleSince = -1f
            }
        } else {
            idleSince = -1f
        }
        version++
    }

    fun say(text: String) {
        heard = text
        val out = roll.say(text, now)
        note = out.note
        idleSince = if (out.state?.phase == Phase.AWAKE) now else -1f
        syncCounts()
        version++
    }

    /**
     * 只听见了一声。
     *
     * 这台机器没有可用的语音识别（Qualcomm 那套没带模型），所以"喊名字"落到
     * 声音本身：你对着它喊，它应你。界面上的词卡照旧显示该怎么叫，
     * 只是判分不再假装听得懂拼写。
     */
    fun shout(peakDb: Float) {
        val cur = roll.asked
        if (cur == null) {
            note = if (roll.finished) "整间屋子都醒了。" else "正好，说吧。"
            version++
            return
        }
        heard = "（一声）"
        val woke = roll.wakeByVoice(now)
        note = woke?.word?.reply ?: note
        idleSince = now
        syncCounts()
        version++
        android.util.Log.d("WakeMe", "shout peak=$peakDb -> ${cur.word.en} awake")
    }

    fun askNearest(fromX: Float, fromY: Float, fromZ: Float) {
        val s = roll.askNearest(com.wakeme.sem.V3(fromX, fromY, fromZ), now)
        if (s != null) note = "在等你说出他的名字。"
        idleSince = -1f
        version++
    }

    fun ask(id: Int) {
        roll.ask(id, now)
        idleSince = -1f
        version++
    }

    fun skip() {
        roll.skip(now)
        note = "换一个。"
        idleSince = -1f
        syncCounts()
        version++
    }

    fun restart() {
        roll = build()
        note = "重新开始。"
        heard = ""
        idleSince = -1f
        syncCounts()
        version++
    }

    /** 给渲染器用的状态表 */
    fun renderStates(): Map<Int, ItemState> = roll.all.associate { s ->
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
}

/**
 * 场景物体 → 语义物体。
 * 分割器只认"一坨三角面"，演示房间没有三角面，就拿包围盒造一个等效的。
 */
fun SceneItem.toSemObject(): SemObject = SemObject(
    id = id,
    label = label,
    center = center,
    size = size,
    triangles = 12,
    area = (size.x * size.y + size.y * size.z + size.x * size.z) * 2f,
    minY = minY,
    maxY = maxY,
)