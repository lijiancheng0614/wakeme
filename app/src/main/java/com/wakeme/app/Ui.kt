package com.wakeme.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.wakeme.game.ObjectState

private val BG = Color(Chrome.BG)
private val PANEL = Color(Chrome.PANEL)
private val CARD = Color(Chrome.CARD)
private val LINE = Color(Chrome.LINE)
private val INK = Color(Chrome.INK)
private val DIM = Color(Chrome.DIM)
private val FAINT = Color(Chrome.FAINT)
private val AMBER = Color(Chrome.AMBER)
private val AMBER_LIGHT = Color(Chrome.AMBER_LIGHT)
private val AMBER_WASH = Color(Chrome.AMBER_WASH)
private val MINT = Color(Chrome.MINT)
private val CORAL = Color(Chrome.CORAL)

/**
 * 面板：一扇开在你家墙上的窗 + 一列说明。
 *
 * 左边是画面，右边按"你现在该干什么"排：认出了几样、有几个醒了、
 * 这一刻在等哪一件、他刚才听到了什么（人会想知道机器到底听见了什么）。
 */
@Composable
fun PanelScreen(modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<RenderResult?>(null) }

    // 每一帧都重画：物体的呼吸、被你叫醒后的抽高、灯亮起来，全靠这个循环
    LaunchedEffect(Unit) {
        // 面板这层不自动开麦：它可能就摆在客厅里给人看进度，突然开始录音会吓人
        SpeechHub.autoScanShouldListen = false
        while (true) {
            withFrameNanos { t ->
                val now = Game.seconds(t)
                Game.tick(now)
                frame = Scene3D.render(now)
            }
        }
    }

    Row(modifier.fillMaxSize().background(BG)) {
        Column(Modifier.weight(1f).fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.Center) {
            // 画面自己带一圈很淡的边框，像一张贴在墙上的窗户
            Box(
                Modifier.fillMaxWidth().aspectRatio(760f / 570f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFE6D6BE)),
            ) {
                frame?.let { SceneView(it, Modifier.fillMaxSize(), fit = true) }
            }
        }
        Sidebar(Modifier.width(378.dp).fillMaxSize())
    }
}

/**
 * 沉浸场景：只有那间屋子和他回你的那句话。
 * 这一层是"你人在屋里"，所以不放按钮，也不放进度。
 */
@Composable
fun StageScreen(modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<RenderResult?>(null) }
    val navigator = LocalSpatialNavigator.current
    var panelOpen by remember { mutableStateOf(true) }
    // 退出 Stage（按 Home 等）时，若面板被收起来了，把它放回共享空间里——别让用户出来只剩一片空
    DisposableEffect(Unit) {
        onDispose {
            if (!panelOpen) runCatching { navigator.openWindowContainer(PANEL_CONTAINER_ID) }
            // 退出房间就把麦和位姿关掉：别在人去忙别的事时还开着录音
            SpeechHub.stopAutoListen()
            Head.stop()
            Pad.stop()
        }
    }
    LaunchedEffect(Unit) {
        // 进了 Stage 系统才切到 Full Space —— 空间网格这时才有数据，马上开始自动扫
        Head.start()
        // 手柄也是"喊一声"的一条路：麦不通的时候，人还能把这一场走完
        Pad.start()
        SpeechHub.autoScanShouldListen = true
        SpeechHub.autoScanRoom()
        while (true) {
            withFrameNanos { t ->
                val now = Game.seconds(t)
                Game.tick(now)
                // 第一视角：站在你站的地方，朝你看的方向
                val eye = Head.eye()
                // "叫最近的那个"要真的按你站的位置算，别按演示房间的门口算
                eye?.let { Game.eyePos = it.pos }
                frame = Scene3D.render(now, eye)
            }
        }
    }
    Box(modifier.fillMaxSize().background(Color(0xFF120F0C))) {
        frame?.let { SceneView(it, Modifier.fillMaxSize(), fit = false, big = true) }

        // 顶部：扫描状态 + 面板开关。进了房间才知道系统给不给网格，所以把这一步摆在明面上
        val rep = Game.report
        val scanning = Game.scanning
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 34.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (scanning || (rep != null && !rep.ok)) {
                StagePill(
                    when {
                        scanning -> "正在扫描你家的空间… 第 ${SpeechHub.scanAttempt} 次" +
                            (rep?.let { " · 锚点 ${it.anchors} · 三角面 ${it.triangles}" } ?: "")
                        rep != null -> "没扫到语义网格：${rep.note} · 点这里重扫"
                        else -> "正在准备扫描…"
                    },
                    onClick = if (scanning) null else ({ SpeechHub.autoScanRoom() }),
                )
            }
            StagePill(if (panelOpen) "收起面板" else "打开面板") {
                // 面板容器关掉不影响 Stage；开回来能让玩家在房间里看进度和体检报告
                runCatching {
                    if (panelOpen) navigator.closeWindowContainer(PANEL_CONTAINER_ID)
                    else navigator.openWindowContainer(PANEL_CONTAINER_ID)
                }
                panelOpen = !panelOpen
            }
        }

        // 底部的暗角：字压在任何颜色的家具上都读得清
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(260.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x00000000),
                        0.55f to Color(0x66000000),
                        1f to Color(0xCC000000),
                    ),
                ),
        )

        val asked = Game.roll.asked
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 46.dp).padding(horizontal = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                asked != null -> {
                    // 他正在被叫：一个空格卡 + 他说的话
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33FFFFFF))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            BasicText(
                                "· ".repeat(asked.word.en.length).trim(),
                                style = TextStyle(color = Color(0xFFFFD9A6), fontSize = 20.sp, letterSpacing = 4.sp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        BasicText(asked.word.zh, style = TextStyle(color = Color(0xCCFFFFFF), fontSize = 20.sp))
                    }
                    Spacer(Modifier.height(14.dp))
                    BasicText(
                        "“${asked.word.reply}”",
                        style = TextStyle(color = Color(0xFFFFF2DD), fontSize = 34.sp, fontWeight = FontWeight.Medium),
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicText(asked.word.replyZh, style = TextStyle(color = Color(0xB3FFFFFF), fontSize = 19.sp))
                }
                Game.roll.finished -> {
                    BasicText(
                        "整间屋子都醒了。",
                        style = TextStyle(color = Color(0xFFFFD9A6), fontSize = 36.sp, fontWeight = FontWeight.Medium),
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        "他记得你今天叫过他的名字。",
                        style = TextStyle(color = Color(0xB3FFFFFF), fontSize = 19.sp),
                    )
                }
                else -> {
                    BasicText(
                        "他醒了，在等你叫下一个。",
                        style = TextStyle(color = Color(0xCCFFFFFF), fontSize = 28.sp),
                    )
                }
            }
            // 麦克风的状态必须一直摆在眼前：没在听的时候，人喊十遍也没反应，
            // 还以为是识别坏了
            Spacer(Modifier.height(12.dp))
            // 自己听声音的时候，电平条是唯一能证明"麦克风真收到东西"的东西：
            // 你喊它不亮，一眼就能看出是没听见还是听见了没反应
            if (SpeechHub.inputMode == InputMode.VOICE) {
                LevelBar(SpeechHub.micLevel)
                Spacer(Modifier.height(8.dp))
            }
            BasicText(
                when {
                    SpeechHub.inputMode == InputMode.VOICE && Game.roll.asked != null ->
                        "在听——喊一声它的名字，或按手柄 A"
                    SpeechHub.inputMode == InputMode.VOICE -> "在听"
                    SpeechHub.autoListening && SpeechHub.listening -> "在听——直接喊它的名字"
                    SpeechHub.autoListening -> "在听（刚说完一句，接着听）"
                    SpeechHub.error.isNotEmpty() -> SpeechHub.error
                    else -> "麦克风关着。点面板上的「开麦说」"
                },
                style = TextStyle(color = Color(0x99FFE2B4), fontSize = 18.sp),
            )
        }
    }
}

/** 麦克风电平：一条会跳的横条 */
@Composable
private fun LevelBar(level: Float, modifier: Modifier = Modifier) {
    Box(
        modifier.width(240.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
            .background(Color(0x33FFFFFF)),
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0.01f, 1f))
                .background(Brush.horizontalGradient(listOf(Color(0xFFFFD9A6), Color(0xFFFF9D4D)))),
        )
    }
}

/** Stage 顶部的小状态条：可点（重扫/开关面板），也可只显示 */
@Composable
private fun StagePill(text: String, onClick: (() -> Unit)? = null) {
    var base = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xB3120F0C))
        .border(1.dp, Color(0x40FFB74D), RoundedCornerShape(14.dp))
    if (onClick != null) base = base.clickable { onClick() }
    Box(base.padding(horizontal = 18.dp, vertical = 9.dp)) {
        BasicText(text, style = TextStyle(color = Color(0xFFFFE2B4), fontSize = 17.sp))
    }
}

/**
 * 一张图 + 一堆浮在空中的词。
 *
 * 词不是画在图片里的：他是 Compose 的文字，所以清晰、能跟着状态变
 * （沉睡是问号、正在被叫是空格、醒了是单词 + 中文），也不用给每个字做贴图。
 *
 * 位置换算而不是硬挪：三维那一层是固定 760×570 的画布，标签给的是那块画布上的像素。
 * 以前是按 1.55 倍瞎乘，窗口一变形就对不上物体；现在按真实尺寸算缩放和留边，
 * 中心对齐也交给 Layout —— 词牌永远长在物体的正上方，不会偏半个字宽。
 */
@Composable
private fun SceneView(result: RenderResult, modifier: Modifier = Modifier, fit: Boolean, big: Boolean = false) {
    val density = LocalDensity.current
    val gap = with(density) { (if (big) 16.dp else 9.dp).toPx() }

    Box(modifier) {
        Image(
            result.image,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
        )

        // 标签单独一层：先量到自己的实际尺寸，再把标签按比例摆到物体正上方
        Layout(
            content = { result.labels.forEach { LabelChip(it, big) } },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            // 画布尺寸跟着这一帧走：面板是 760×570，房间那一层是 1280×800，
            // 写死常量的话，进了房间标签就会整体偏一小块
            val cw = result.image.width.toFloat()
            val ch = result.image.height.toFloat()
            // fit = 整幅塞进去（面板）；crop = 铺满再裁（沉浸场景）
            val k = if (fit) minOf(w / cw, h / ch) else maxOf(w / cw, h / ch)
            val ox = (w - cw * k) / 2f
            val oy = (h - ch * k) / 2f

            val chips = measurables.map { it.measure(Constraints()) }
            layout(w, h) {
                chips.forEachIndexed { i, chip ->
                    val l = result.labels[i]
                    chip.place(
                        (ox + l.x * k - chip.width / 2f).toInt(),
                        (oy + l.y * k - chip.height - gap).toInt(),
                    )
                }
            }
        }
    }
}

/** 三态小牌：沉睡 = 一个问号，被叫 = 空格或提示，醒了 = 单词 + 中文 */
@Composable
private fun LabelChip(l: LabelBox, big: Boolean) {
    val font = if (big) 28.sp else 18.sp
    val zhFont = if (big) 14.sp else 11.sp
    val padH = if (big) 16.dp else 10.dp
    val padV = if (big) 8.dp else 5.dp
    val radius = if (big) 13.dp else 9.dp

    when (l.phase) {
        2 -> Column(
            Modifier.clip(RoundedCornerShape(radius)).background(Color(Chrome.CHIP))
                .border(1.dp, Color(0x40FFB74D), RoundedCornerShape(radius))
                .padding(horizontal = padH, vertical = padV),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(l.en, style = TextStyle(color = Color(0xFFFFE2B4), fontSize = font, fontWeight = FontWeight.Bold))
            BasicText(l.zh, style = TextStyle(color = Color(0x99D9BE97), fontSize = zhFont))
        }

        1 -> Column(
            Modifier.clip(RoundedCornerShape(radius)).background(Color(Chrome.CHIP))
                .border(2.dp, AMBER_LIGHT, RoundedCornerShape(radius))
                .padding(horizontal = padH, vertical = padV),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                if (l.hint.isNotEmpty()) l.hint else "· · · ·",
                style = TextStyle(color = Color(0xFFFFC470), fontSize = font, fontWeight = FontWeight.Bold),
            )
        }

        else -> Box(
            Modifier.clip(RoundedCornerShape(radius)).background(Color(Chrome.CHIP_DORMANT))
                .border(1.dp, Color(Chrome.CHIP_EDGE), RoundedCornerShape(radius))
                .padding(horizontal = padH, vertical = padV),
        ) {
            BasicText("?", style = TextStyle(color = Color(0x99FFFFFF), fontSize = font, fontWeight = FontWeight.Normal))
        }
    }
}

/**
 * 右侧说明栏。
 *
 * 从上到下的顺序就是玩家此刻的注意力顺序：我在哪 → 有几个醒了 → 现在等他谁 →
 * 他听见我什么了 → 我能怎么操作 → 机器是不是健康的。
 */
@Composable
private fun Sidebar(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val roll = Game.roll
    val asked = roll.asked

    Row(modifier) {
        Box(Modifier.width(1.dp).fillMaxSize().background(LINE))
        Column(
            Modifier.fillMaxSize().background(PANEL).padding(22.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Brand()
            Spacer(Modifier.height(18.dp))
            Progress()
            Spacer(Modifier.height(16.dp))
            NowCard(asked)
            Spacer(Modifier.height(14.dp))

            BasicText(
                Game.note,
                style = TextStyle(color = INK, fontSize = 14.sp),
            )
            if (Game.heard.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(AMBER))
                    Spacer(Modifier.width(7.dp))
                    BasicText("听到：${Game.heard}", style = TextStyle(color = DIM, fontSize = 13.sp))
                }
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                "场景：${Game.source}${if (Game.scanning) " · 正在扫描房间…（第 ${SpeechHub.scanAttempt} 次）" else ""}",
                style = TextStyle(color = MINT, fontSize = 12.sp),
            )
            Spacer(Modifier.height(3.dp))
            BasicText("房间：${RoomStage.last}", style = TextStyle(color = DIM, fontSize = 11.sp))

            Spacer(Modifier.height(18.dp))
            SayBar(Modifier.fillMaxWidth())

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("叫最近的", primary = true, modifier = Modifier.weight(1f)) { Game.askNearest(1f, 1.6f, 1.9f) }
                Btn("换一个", modifier = Modifier.weight(1f)) { Game.skip() }
                Btn("重来", modifier = Modifier.weight(1f)) { Game.restart() }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (Game.scanning) "扫描中…" else "扫房间", modifier = Modifier.weight(1f)) { SpeechHub.scanRoom() }
                Btn(if (SpeechHub.auto) "停演示" else "自动演示", modifier = Modifier.weight(1f)) { SpeechHub.toggleAuto(scope) }
            }
            Spacer(Modifier.height(8.dp))
            Btn("进房间（独占空间，会自动扫你家）", modifier = Modifier.fillMaxWidth()) { RoomStage.enter(ctx) }

            Game.report?.let { rep -> Spacer(Modifier.height(14.dp)); ScanReport(rep) }

            if (SpeechHub.error.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                BasicText(SpeechHub.error, style = TextStyle(color = CORAL, fontSize = 12.sp))
            }
            Spacer(Modifier.height(22.dp))
            BasicText(
                "叫对了他会动 —— 灯亮起来、植物抽高、椅子晃一下，还会回你一句话。",
                style = TextStyle(color = FAINT, fontSize = 11.sp),
            )
        }
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 一个小小的琥珀方块当标志，不用贴图
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(AMBER_WASH)
                .border(1.dp, Color(0x55D9853F), RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText("?", style = TextStyle(color = AMBER, fontSize = 20.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            BasicText("请唤醒我", style = TextStyle(color = INK, fontSize = 26.sp, fontWeight = FontWeight.Bold))
            BasicText("每一件东西，都在等你唤醒他", style = TextStyle(color = DIM, fontSize = 12.sp))
        }
    }
}

@Composable
private fun Progress() {
    // 读的是 Game 上的 Compose 状态，不是 roll 里的普通字段：
    // 后者改了不会触发重组，进度条会一直停在 0/24
    val total = Game.totalCount
    val done = Game.awakened
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CARD).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText("这间屋子里醒了几个", style = TextStyle(color = DIM, fontSize = 12.sp))
            Row(verticalAlignment = Alignment.Bottom) {
                BasicText("$done", style = TextStyle(color = AMBER, fontSize = 24.sp, fontWeight = FontWeight.Bold))
                BasicText(" / $total", style = TextStyle(color = FAINT, fontSize = 13.sp))
            }
        }
        Spacer(Modifier.height(9.dp))
        // 一格代表一件东西：比一根进度条更像"点名册"
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(total) { i ->
                Box(
                    Modifier.height(6.dp).weight(1f).clip(RoundedCornerShape(3.dp))
                        .background(if (i < done) AMBER else Color(Chrome.HOLLOW)),
                )
            }
        }
    }
}

/** 现在在等谁：这张卡是整栏的主角，所以给足留白 */
@Composable
private fun NowCard(asked: ObjectState?) {
    val finished = Game.roll.finished
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (finished) MINT.copy(alpha = 0.12f) else AMBER_WASH)
            .border(1.dp, if (finished) Color(0x335E9C8D) else Color(0x44D9853F), RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        BasicText(
            when {
                finished -> "整间屋子都醒了"
                asked != null -> "现在在等他"
                else -> "还没开始"
            },
            style = TextStyle(color = if (finished) MINT else AMBER, fontSize = 11.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(Modifier.height(8.dp))
        when {
            finished -> BasicText("十五件东西都记得你今天叫过他的名字。", style = TextStyle(color = INK, fontSize = 14.sp))
            asked != null -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(
                        if (asked.hintLevel >= 3) asked.word.en else "· ".repeat(asked.word.en.length).trim(),
                        style = TextStyle(
                            color = if (asked.hintLevel >= 3) AMBER else Color(0x59D9853F),
                            fontSize = if (asked.hintLevel >= 2) 26.sp else 20.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Spacer(Modifier.width(10.dp))
                    if (asked.hintLevel >= 2) {
                        BasicText(asked.word.zh, style = TextStyle(color = DIM, fontSize = 14.sp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                BasicText(
                    when (asked.hintLevel) {
                        0 -> "对着他说出这个英文词。说不出来也别急 —— 6 秒后他会给首字母。"
                        1 -> "首字母已经露出来了。13 秒后给中文。"
                        2 -> "中文也给了。20 秒后整词会浮出来。"
                        else -> "整词就在这儿了。大声念出来。"
                    },
                    style = TextStyle(color = DIM, fontSize = 12.sp),
                )
            }
            else -> BasicText("点「叫最近的」，离你最近的那件会先亮起来。", style = TextStyle(color = INK, fontSize = 14.sp))
        }
    }
}

/** 输入栏：说不清的时候还能打，是兜底也是我这边唯一能真跑起来的路 */
@Composable
private fun SayBar(modifier: Modifier = Modifier) {
    var typed by remember { mutableStateOf("") }
    Column(modifier) {
        BasicText(
            "说出来，或者打进去 · ${SpeechHub.sourceName}",
            style = TextStyle(color = DIM, fontSize = 12.sp),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(12.dp))
                    .background(CARD).border(1.dp, LINE, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    textStyle = TextStyle(color = INK, fontSize = 17.sp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    decorationBox = { inner ->
                        if (typed.isEmpty()) {
                            BasicText("lamp / 台灯 / chair…", style = TextStyle(color = FAINT, fontSize = 17.sp))
                        }
                        inner()
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Btn("叫他", primary = true, modifier = Modifier.height(46.dp)) {
                if (typed.isNotBlank()) {
                    Game.say(typed.trim())
                    typed = ""
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(
                when {
                    SpeechHub.inputMode == InputMode.VOICE && SpeechHub.listening -> "麦克风：开"
                    SpeechHub.inputMode == InputMode.VOICE -> "开麦克风"
                    SpeechHub.listening -> "在听…（点一下停）"
                    else -> "开麦说"
                },
                modifier = Modifier.weight(1f).height(40.dp),
            ) {
                if (SpeechHub.listening) SpeechHub.stopAutoListen() else {
                    SpeechHub.stopAutoListen()
                    if (SpeechHub.inputMode == InputMode.VOICE) SpeechHub.startAutoListen()
                    else SpeechHub.listenOnce()
                }
            }
            // 自动收音是房间里的主玩法：一句话说完自动接着听下一句。
            // 面板里也留一个，方便不戴着头显时先确认麦克风通不通
            Btn(
                if (SpeechHub.autoListening) "自动听：开" else "自动听：关",
                primary = SpeechHub.autoListening,
                modifier = Modifier.weight(1f).height(40.dp),
            ) { SpeechHub.toggleAutoListen() }
        }
    }
}

@Composable
private fun ScanReport(rep: com.wakeme.app.ScanReport) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CARD)
            .border(1.dp, LINE, RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
        BasicText(
            "扫描体检",
            style = TextStyle(color = if (rep.ok) MINT else CORAL, fontSize = 11.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(Modifier.height(6.dp))
        BasicText(rep.note, style = TextStyle(color = INK, fontSize = 12.sp))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "空间 ${rep.space} · 状态 ${rep.tracking} · 锚点 ${rep.anchors} · 三角面 ${rep.triangles} · 物体 ${rep.segmented} → ${rep.used} · ${rep.millis}ms",
            style = TextStyle(color = DIM, fontSize = 11.sp),
        )
        if (rep.labelHistogram.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            BasicText(
                rep.labelHistogram.joinToString("  ") { "${it.first} ${it.second}" },
                style = TextStyle(color = FAINT, fontSize = 11.sp),
            )
        }
    }
}

@Composable
private fun Btn(
    text: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (primary) AMBER else CARD
    val fg = if (primary) Color(0xFFFFFBF2) else INK
    Box(
        modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp)).background(bg)
            .let { if (primary) it else it.border(1.dp, LINE, RoundedCornerShape(12.dp)) }
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = TextStyle(color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium))
    }
}