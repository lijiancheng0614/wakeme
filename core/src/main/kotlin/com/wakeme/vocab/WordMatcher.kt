package com.wakeme.vocab

import kotlin.math.max
import kotlin.math.min

enum class Verdict {
    /** 一字不差 */
    EXACT,
    /** 差一两个字母，语音识别或口音的正常误差，算过但要提示"再清楚一点" */
    CLOSE,
    /** 说了中文，也算过 —— 但会引导他说英文 */
    CHINESE,
    /** 不是这个词 */
    MISS,
}

data class MatchResult(
    val verdict: Verdict,
    /** 从这句话里挑出来的那个词，给界面回显用 */
    val heard: String,
    /** 编辑距离，0 表示完全一致 */
    val distance: Int,
    val word: Word,
) {
    val accepted: Boolean get() = verdict != Verdict.MISS
}

/**
 * 把语音识别的结果和"该说的那个词"对上。
 *
 * 这件事比看起来难：识别引擎会给整句（"there's a chair over there"），
 * 会把 washing machine 拆成两个词，会因为口音把 chair 听成 chare，
 * 也会在你沉默时返回一句无关的话。
 *
 * 所以不是字符串相等，是三道闸：
 * 1. 先看有没有说中文（说了也让你过，但会引导）；
 * 2. 多词词条（washing machine）按"包含"判；
 * 3. 单词按编辑距离判，词越短越严 —— bed 只认一字不差，因为 bad/bid 太容易混。
 *
 * 阈值是刻意放松的：**"说对了却判错"比"说错了却放行"伤害大得多**。
 * 一个人对着灯喊了三遍 lamp 都没反应，他不会再玩第二次；
 * 而偶尔放过一个近音词，只是少了一次纠正机会。
 * 所以 4 个字母以上给 2 的容差，并且容忍换位（chair / chiar）。
 */
object WordMatcher {

    private val cjk = Regex("[\\u4e00-\\u9fa5]")

    fun normalize(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw.lowercase()) {
            when {
                ch in 'a'..'z' -> sb.append(ch)
                ch in '0'..'9' -> sb.append(ch)
                ch == '\'' -> Unit
                ch in '\u4e00'..'\u9fa5' -> sb.append(ch)
                else -> sb.append(' ')
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /**
     * 带换位的最短编辑距离（Damerau-Levenshtein）。
     * 多这一项，是因为识别引擎常把相邻字母调个个儿（chair → chiar），
     * 纯 Levenshtein 会算成 2，太严。
     */
    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = min(v, d[i - 2][j - 2] + 1)
                }
                d[i][j] = v
            }
        }
        return d[a.length][b.length]
    }

    /**
     * 容差：三字母的 bed 只认一字不差，四到六个字母容 1 个（换位也算 1），长词容 2 个。
     *
     * 这个数下调过一次。原来是 4~6 字母给 2、7 字母以上给 3，
     * 端到端跑起来才发现问题：容差被用来判"差一点"而不是"算你对"，
     * 于是 door 被听成 odor 也不唤醒 —— 玩家会觉得"我说对了它不理我"，正是最该避免的挫败。
     * 现在的分工是：容差之内直接算对，容差再多一个才说"差一点"。
     */
    private fun tolerance(target: String): Int = when {
        target.length <= 3 -> 0
        target.length <= 6 -> 1
        else -> 2
    }

    fun match(heardRaw: String, word: Word): MatchResult {
        val heard = normalize(heardRaw)
        if (heard.isEmpty()) return MatchResult(Verdict.MISS, "", 99, word)

        // 1) 说了中文
        if (cjk.containsMatchIn(heard) && heard.contains(word.zh)) {
            return MatchResult(Verdict.CHINESE, word.zh, 0, word)
        }

        val target = word.en.lowercase()
        val tokens = heard.split(' ').filter { it.isNotEmpty() }

        // 2) 多词词条：整句里包含即可（washing machine / air conditioner）
        if (target.contains(' ')) {
            if (heard.contains(target)) return MatchResult(Verdict.EXACT, target, 0, word)
            // 允许漏一个字母：在整句里滑窗比一遍
            val flat = heard.replace(" ", "")
            val flatTarget = target.replace(" ", "")
            val tol = tolerance(flatTarget)
            if (flat.length >= flatTarget.length) {
                var best = 99
                for (i in 0..flat.length - flatTarget.length) {
                    val d = levenshtein(flat.substring(i, i + flatTarget.length), flatTarget)
                    best = min(best, d)
                }
                if (best <= tol) return MatchResult(Verdict.EXACT, flatTarget, best, word)
                if (best <= tol + 1) return MatchResult(Verdict.CLOSE, flatTarget, best, word)
            }
            return MatchResult(Verdict.MISS, tokens.firstOrNull() ?: "", 99, word)
        }

        // 3) 单词：逐个 token 比
        val tol = tolerance(target)
        var bestTok = ""
        var bestD = 99
        for (tok in tokens) {
            val d = levenWithPlural(tok, target)
            if (d < bestD) {
                bestD = d
                bestTok = tok
            }
        }
        return when {
            bestD == 0 -> MatchResult(Verdict.EXACT, bestTok, 0, word)
            // 容差之内算说对了；再多一个字母才判"差一点"
            bestD <= tol -> MatchResult(Verdict.EXACT, bestTok, bestD, word)
            tol > 0 && bestD <= tol + 1 -> MatchResult(Verdict.CLOSE, bestTok, bestD, word)
            else -> MatchResult(Verdict.MISS, bestTok, bestD, word)
        }
    }

    /** 复数算对：chairs 之于 chair */
    private fun levenWithPlural(token: String, target: String): Int {
        var best = levenshtein(token, target)
        if (token == target + "s" || token == target + "es") best = 0
        if (target == token + "s" || target == token + "es") best = 0
        // 长词去掉词尾再比一次，容忍 "curtains" 被识别成 "curtains"
        if (token.length > target.length + 1 && token.startsWith(target)) {
            best = min(best, token.length - target.length - 1)
        }
        return max(best, 0)
    }
}