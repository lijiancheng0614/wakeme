package com.wakeme.game

import com.wakeme.sem.SemObject
import com.wakeme.sem.SemanticSegmenter
import com.wakeme.sem.V3
import com.wakeme.vocab.MatchResult
import com.wakeme.vocab.Verdict
import com.wakeme.vocab.Word
import com.wakeme.vocab.WordMatcher

/** 一个可以被唤醒的东西 = 空间里的物体 + 他该说的那个词 */
data class RollTarget(val obj: SemObject, val word: Word)

/**
 * 一个物体此刻的状态。
 *
 * 只有三个相位，但中间那些"数"才是体验：
 * hintLevel 决定问号旁边露出几个字母，attempts 决定他会不会有点不耐烦，
 * spokeChinese 决定词卡上要不要留一句"下次用英文"。
 */
enum class Phase {
    /** 还在沉睡：暗着，一个很淡的问号 */
    DORMANT,
    /** 正在被叫：问号亮起、轻轻脉动、等你开口 */
    ASKED,
    /** 醒了：词浮在上面，东西开始动，并且回你一句 */
    AWAKE,
}

data class ObjectState(
    val target: RollTarget,
    val phase: Phase = Phase.DORMANT,
    val askedAt: Float = -1f,
    val hintLevel: Int = 0,
    val wokeAt: Float = -1f,
    val lastHeard: String = "",
    val spokeChinese: Boolean = false,
    val attempts: Int = 0,
) {
    val word: Word get() = target.word
    val obj: SemObject get() = target.obj

    /** 提示：0 无，1 首字母，2 首字母 + 中文，3 整词虚影 */
    val hintText: String
        get() = when (hintLevel) {
            0 -> ""
            1 -> word.en.first().toString() + "·".repeat((word.en.length - 1).coerceAtLeast(1))
            2 -> "${word.en.first()}…（${word.zh}）"
            else -> word.en
        }
}

data class Outcome(
    val result: MatchResult?,
    val state: ObjectState?,
    /** 这一幕是否全部唤醒 */
    val finished: Boolean,
    /** 给界面的一句话 */
    val note: String,
)

/**
 * 一场"唤醒"。
 *
 * 规则只有一条：一次只点一个。你叫谁，谁应；没被叫到的东西只能是暗的。
 * 这条约束不是偷懒 —— 如果整屋子一起亮，你感觉不到"他在回应我"，
 * 只会觉得满屋子的标签在刷屏。
 */
class RollCall(
    targets: List<RollTarget>,
    private val hintDelay1: Float = 6f,
    private val hintDelay2: Float = 13f,
    private val hintDelay3: Float = 20f,
) {
    private val states = LinkedHashMap<Int, ObjectState>()

    init {
        targets.forEach { states[it.obj.id] = ObjectState(it) }
    }

    val all: List<ObjectState> get() = states.values.toList()

    val asked: ObjectState?
        get() = states.values.firstOrNull { it.phase == Phase.ASKED }

    val awakenedCount: Int get() = states.values.count { it.phase == Phase.AWAKE }

    val total: Int get() = states.size

    val finished: Boolean get() = states.isNotEmpty() && awakenedCount == states.size

    /** 已经学会的词，按唤醒顺序 */
    val learned: List<Word>
        get() = states.values
            .filter { it.phase == Phase.AWAKE }
            .sortedBy { it.wokeAt }
            .map { it.word }

    /** 挑最近的那个还没醒的，点他的名 */
    fun askNearest(from: V3, timeSec: Float): ObjectState? {
        asked?.let { return it }
        val next = states.values
            .filter { it.phase == Phase.DORMANT }
            .minByOrNull { SemanticSegmenter.distanceTo(it.obj, from) }
            ?: return null
        val s = next.copy(phase = Phase.ASKED, askedAt = timeSec, hintLevel = 0)
        states[s.obj.id] = s
        return s
    }

    fun ask(id: Int, timeSec: Float): ObjectState? {
        val s = states[id] ?: return null
        if (s.phase == Phase.AWAKE) return s
        asked?.let { if (it.obj.id != id) states[it.obj.id] = it.copy(phase = Phase.DORMANT) }
        val n = s.copy(phase = Phase.ASKED, askedAt = timeSec, hintLevel = 0)
        states[id] = n
        return n
    }

    /** 说了一句话 */
    fun say(text: String, timeSec: Float): Outcome {
        val cur = asked ?: return Outcome(null, null, finished, "现在没有东西在等你叫")
        val r = WordMatcher.match(text, cur.word)
        val next = cur.copy(attempts = cur.attempts + 1, lastHeard = r.heard)

        return when (r.verdict) {
            Verdict.MISS -> {
                states[cur.obj.id] = next
                Outcome(r, next, finished, "不是他。再听听自己的声音。")
            }
            Verdict.CLOSE -> {
                states[cur.obj.id] = next
                Outcome(r, next, finished, "差一点，再清楚一点。")
            }
            Verdict.CHINESE -> {
                val woke = next.copy(phase = Phase.AWAKE, wokeAt = timeSec, spokeChinese = true)
                states[cur.obj.id] = woke
                Outcome(r, woke, finished, "他听懂了。下次用英文叫他。")
            }
            Verdict.EXACT -> {
                val woke = next.copy(phase = Phase.AWAKE, wokeAt = timeSec)
                states[cur.obj.id] = woke
                Outcome(r, woke, finished, woke.word.reply)
            }
        }
    }

    /**
     * 只听见了一声，没听清词。
     *
     * 这是没有可用 ASR 的设备上的主路径：你对着它喊，它应你。
     * 判定不看内容，所以刻意不给"差一点"这种反馈 —— 不能假装自己听懂了拼写。
     */
    fun wakeByVoice(timeSec: Float): ObjectState? {
        val cur = asked ?: return null
        val woke = cur.copy(phase = Phase.AWAKE, wokeAt = timeSec, attempts = cur.attempts + 1)
        states[cur.obj.id] = woke
        return woke
    }

    /** 每帧推进：沉默越久，提示越具体 —— 但永远不直接把答案怼到脸上 */
    fun tick(timeSec: Float) {
        val cur = asked ?: return
        val waited = timeSec - cur.askedAt
        val lvl = when {
            waited >= hintDelay3 -> 3
            waited >= hintDelay2 -> 2
            waited >= hintDelay1 -> 1
            else -> 0
        }
        if (lvl != cur.hintLevel) states[cur.obj.id] = cur.copy(hintLevel = lvl)
    }

    /** 放弃了，换一个 */
    fun skip(timeSec: Float): ObjectState? {
        val cur = asked ?: return null
        states[cur.obj.id] = cur.copy(phase = Phase.DORMANT, hintLevel = 0, askedAt = -1f)
        return askNearest(V3(Float.MAX_VALUE, 0f, 0f), timeSec)
    }
}