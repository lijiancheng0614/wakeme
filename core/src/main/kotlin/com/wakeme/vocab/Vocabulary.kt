package com.wakeme.vocab

/** 物体"活过来"时的动作。每一种都在空间里有具体表现，不是换颜色就算动了。 */
enum class Behavior {
    /** 灯：从暗到亮，带一点电流的抖 */
    LIGHT_UP,
    /** 植物：抽高、叶子摆 */
    GROW,
    /** 椅子：轻轻前后摇 */
    ROCK,
    /** 沙发/床：下沉又回弹，像呼吸 */
    BREATHE,
    /** 桌子：桌面泛起一层光，托住东西 */
    GLOW,
    /** 冰箱：门开一条缝，冷气涌出来 */
    STEAM,
    /** 洗衣机：滚筒转、整机轻震 */
    SPIN,
    /** 空调：出风口送风，气流飘 */
    BLOW,
    /** 窗帘：波浪式飘动 */
    WAVE,
    /** 柜子：抽屉弹出一段 */
    SLIDE,
    /** 挂画：画里的颜色在流动 */
    FLOW,
    /** 门：慢慢打开 */
    OPEN,
    /** 窗：外面天亮了一个色阶 */
    DAWN,
    /** 屏幕：亮起并出现一行字 */
    WAKE_SCREEN,
    /** 楼梯：灯一格格亮上去 */
    STEP_LIGHT,
}

/**
 * 一个词。
 *
 * `reply` 是这东西"回你一句"的话 —— 这是整个作品的情绪落点：
 * 你说对了名字，他不只是显示单词，他会应你一声。
 * 所以每句都写得像人说话，不像词典例句。
 */
data class Word(
    val label: String,
    val en: String,
    val zh: String,
    val ipa: String,
    /** 用来教一句完整的话 */
    val sentenceEn: String,
    val sentenceZh: String,
    /** 他回你的那句 */
    val reply: String,
    val replyZh: String,
    val behavior: Behavior,
)

object Vocabulary {

    /** 全部可教的词。演示房间、关卡生成、UI 列表都从这里取，保证只有一份真相 */
    val all = listOf(
        Word(
            "TABLE", "table", "桌子", "/ˈteɪ.bəl/",
            "Put it on the table.", "放在桌上。",
            "Set it down. I'll hold it.", "放吧，我托着。", Behavior.GLOW,
        ),
        Word(
            "CHAIR", "chair", "椅子", "/tʃeər/",
            "Sit on the chair.", "坐在椅子上。",
            "Sit. You've been standing all day.", "坐吧，你站一天了。", Behavior.ROCK,
        ),
        Word(
            "SOFA", "sofa", "沙发", "/ˈsəʊ.fə/",
            "Lie on the sofa.", "躺在沙发上。",
            "Lean back. I'll take the weight.", "靠一下，我接得住。", Behavior.BREATHE,
        ),
        Word(
            "BED", "bed", "床", "/bed/",
            "Go to bed.", "去睡觉。",
            "Lie down. Nothing needs you tonight.", "躺下吧，今晚没你什么事。", Behavior.BREATHE,
        ),
        Word(
            "PLANT", "plant", "植物", "/plɑːnt/",
            "Water the plant.", "给植物浇水。",
            "I grew a new leaf while you were out.", "你出门的时候，我又长了一片。", Behavior.GROW,
        ),
        Word(
            "LAMP", "lamp", "灯", "/læmp/",
            "Turn on the lamp.", "打开灯。",
            "You called, so I'll stay lit.", "你叫我，我就亮着。", Behavior.LIGHT_UP,
        ),
        Word(
            "REFRIGERATOR", "fridge", "冰箱", "/frɪdʒ/",
            "Open the fridge.", "打开冰箱。",
            "There's something cold for you.", "有凉的，给你留的。", Behavior.STEAM,
        ),
        Word(
            "WASHING_MACHINE", "washing machine", "洗衣机", "/ˈwɒʃ.ɪŋ məˌʃiːn/",
            "The washing machine is running.", "洗衣机在转。",
            "Round and round. Like your week.", "转啊转，跟你这一周似的。", Behavior.SPIN,
        ),
        Word(
            "AIR_CONDITIONER", "air conditioner", "空调", "/eər kənˈdɪʃ.ən.ər/",
            "Turn on the air conditioner.", "打开空调。",
            "I'll make it easier to breathe.", "我让你好喘一点。", Behavior.BLOW,
        ),
        Word(
            "CURTAIN", "curtain", "窗帘", "/ˈkɜː.tən/",
            "Open the curtain.", "拉开窗帘。",
            "Want the light? Say so.", "想要光？说一声。", Behavior.WAVE,
        ),
        Word(
            "CABINET", "cabinet", "柜子", "/ˈkæb.ɪ.nət/",
            "It's in the cabinet.", "在柜子里。",
            "Everything's where you left it.", "东西都在你放的地方。", Behavior.SLIDE,
        ),
        Word(
            "WALL_ART", "picture", "画", "/ˈpɪk.tʃər/",
            "Look at the picture.", "看这幅画。",
            "Look at me for ten seconds. That's enough.", "看我十秒，就够了。", Behavior.FLOW,
        ),
        Word(
            "DOOR", "door", "门", "/dɔːr/",
            "Close the door.", "关上门。",
            "I'll open when you're ready.", "你准备好了，我就开。", Behavior.OPEN,
        ),
        Word(
            "WINDOW", "window", "窗", "/ˈwɪn.dəʊ/",
            "Open the window.", "打开窗。",
            "It's brighter out than you think.", "外面比你以为的亮。", Behavior.DAWN,
        ),
        Word(
            "SCREEN", "screen", "屏幕", "/skriːn/",
            "Turn off the screen.", "关掉屏幕。",
            "I've been waiting to show you something.", "我一直想给你看点东西。", Behavior.WAKE_SCREEN,
        ),
        Word(
            "STAIRWAY", "stairs", "楼梯", "/steəz/",
            "Go up the stairs.", "上楼。",
            "One step at a time. I'll light each one.", "一级一级来，我一级一级给你亮。", Behavior.STEP_LIGHT,
        ),
    )

    private val byLabel = all.associateBy { it.label }

    fun of(label: String): Word? = byLabel[label]

    fun teachable(labels: Collection<String>): List<Word> =
        labels.mapNotNull { byLabel[it] }.distinctBy { it.en }

    /** 可以唤醒的一共多少种 */
    val size: Int get() = all.size
}