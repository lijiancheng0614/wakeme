package com.wakeme.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 开口检测的回归测试。
 *
 * 这一层错了体验就是"喊了没反应"，而真机上没法单步调试，所以规则先在这里钉死：
 * 静音不出句、短噪声不出句、正常一句话要出、一直响也要能收句、底噪抬起来之后
 * 环境噪声不该再被当成说话。
 */
class VoiceGateTest {

    /** 喂 frames 帧同一个 dB 值 */
    private fun VoiceGate.feed(db: Float, frames: Int): List<Utterance> {
        val out = mutableListOf<Utterance>()
        repeat(frames) { push(db)?.let { out += it } }
        return out
    }

    @Test
    fun `静音不该出句`() {
        val g = VoiceGate()
        val out = g.feed(-70f, 200)
        assertTrue(out.isEmpty(), "静音被当成了说话：$out")
    }

    @Test
    fun `几十毫秒的咔哒不算说话`() {
        val g = VoiceGate()
        g.feed(-60f, 80)          // 先让底噪稳住
        g.feed(-25f, 3)           // 60ms 的撞击声
        val out = g.feed(-60f, 100)
        assertTrue(out.isEmpty(), "短噪声被当成一句话：$out")
    }

    @Test
    fun `正常说一句要出句，并且时长对得上`() {
        val g = VoiceGate()
        g.feed(-60f, 80)
        // 30 帧 = 600ms 的说话，然后静音 600ms 收句
        g.feed(-25f, 30)
        val out = g.feed(-60f, 30)
        assertEquals(1, out.size, "应该正好收到一句：$out")
        val u = out.first()
        assertTrue(u.seconds in 0.5f..0.8f, "时长应在 0.5~0.8s，实际 ${u.seconds}")
        assertTrue(u.peakDb > -30f, "峰值应记到 -25dB，实际 ${u.peakDb}")
    }

    @Test
    fun `一直响也要收句，不能永远卡在说话状态`() {
        val g = VoiceGate()
        g.feed(-60f, 80)
        val out = g.feed(-20f, 400)   // 8 秒不停
        assertTrue(out.isNotEmpty(), "长时间的声音必须被切成句：$out")
        assertTrue(out.first().seconds <= 2.6f, "每句不能超过 2.6s，实际 ${out.first().seconds}")
    }

    @Test
    fun `持续的环境噪声会被底噪吸收，之后不再触发`() {
        val g = VoiceGate()
        g.feed(-60f, 100)
        // 空调开了：突然高 15dB 并一直响。头几秒被当成说话是正常的，
        // 关键是底噪要跟着抬上去，之后同样的声音不该再出句
        g.feed(-45f, 1000)
        val floor = g.floor
        assertTrue(floor > -50f, "底噪应该跟上来了，实际 $floor")
        val out = g.feed(-45f, 100)
        assertTrue(out.isEmpty(), "底噪抬起来之后环境噪声还被当成说话：$out")
    }

    @Test
    fun `开麦头一秒半只学底噪，不出句`() {
        val g = VoiceGate()
        val out = g.feed(-20f, 40)   // 刚开麦就有人大声说话
        assertTrue(out.isEmpty(), "学习期不该出句：$out")
    }

    @Test
    fun `说了一句之后还能接着听下一句`() {
        val g = VoiceGate()
        g.feed(-60f, 80)
        g.feed(-25f, 30)
        assertNotNull(g.feed(-60f, 40).firstOrNull(), "第一句没出来")
        g.feed(-25f, 30)
        assertNotNull(g.feed(-60f, 40).firstOrNull(), "第二句没出来")
    }

    @Test
    fun `NaN 和越界输入不该把状态搞坏`() {
        val g = VoiceGate()
        g.push(Float.NaN)
        g.push(999f)
        g.push(-999f)
        val out = g.feed(-60f, 100)
        assertNull(out.firstOrNull(), "异常输入后不该冒出句子：$out")
    }
}