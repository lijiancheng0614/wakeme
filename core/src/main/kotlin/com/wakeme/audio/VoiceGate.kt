package com.wakeme.audio

/**
 * 一句话。
 *
 * seconds 是这段话有多长，peakDb 是最响那一帧 —— 界面要拿它决定"这一句算不算数"，
 * 也用来在日志里证明"麦克风真的收到声音了"，不是没反应却说是识别问题。
 */
data class Utterance(val seconds: Float, val peakDb: Float, val rmsDb: Float)

/**
 * 开口检测（VAD）。
 *
 * 为什么自己写：这台 PICO 的 system ASR 是 Qualcomm 那套离线 DSP 识别，
 * 但设备里根本没带模型（/vendor/etc/qasr 不存在），
 * `startListening` 一律在 initSession 就抛 INVALID —— 也就是说系统那一层
 * 永远是"你说什么它都听不见"。要让人喊了有反应，只能自己从麦克风拿 PCM。
 *
 * 判据只有一条：比底噪高出 8dB 并且连续 100ms。底噪是跟着环境走的（空调、
 * 冰箱、街道），所以底噪每帧都慢慢跟，跟得慢是为了别把一句长话当成底噪吃掉。
 */
class VoiceGate(
    private val startFrames: Int = 5,
    private val endFrames: Int = 26,
    private val maxFrames: Int = 130,
    private val gateDb: Float = 8f,
    private val floorDb: Float = -46f,
    private val frameSec: Float = 0.02f,
    /** 开麦后先只听不说，用这段时间把屋里的底噪学出来 */
    private val learnFrames: Int = 75,
) {
    /** 当前估出来的底噪，dBFS */
    var floor: Float = -60f
        private set

    var speaking: Boolean = false
        private set

    private var learned = 0
    private var voiced = 0
    private var silent = 0
    private var frames = 0
    private var peak = -120f
    private var sum = 0f

    /** 这一帧的门槛：跟着底噪走，但不低于绝对门槛 */
    val gate: Float get() = maxOf(floor + gateDb, floorDb)

    /**
     * 喂一帧（20ms）的 dBFS。
     * 返回非 null 表示"刚说完一句"，可以拿去唤醒东西了。
     */
    fun push(dbfs: Float): Utterance? {
        val db = if (dbfs.isNaN()) -90f else dbfs.coerceIn(-90f, 0f)

        // 底噪怎么跟，决定了这套东西在吵闹环境里会不会乱叫：
        // 静下来时跟得快（0.02），持续有声时只慢慢抬（0.002~0.004），
        // 正在说话时几乎不动 —— 否则你说到一半，门槛把自己的话吃掉了。
        val alpha = when {
            learned < learnFrames -> 0.05f
            db < floor + 3f -> 0.02f
            speaking -> 0.002f
            else -> 0.004f
        }
        floor = (floor + alpha * (db - floor)).coerceIn(-75f, -35f)
        if (learned < learnFrames) {
            learned++
            // 学习期不出句：刚开麦时那一声"开麦了"不该算你在叫它
            return null
        }

        val g = gate
        var out: Utterance? = null

        if (db > g) {
            voiced++
            silent = 0
        } else {
            silent++
            voiced = (voiced - 1).coerceAtLeast(0)
        }

        if (!speaking) {
            if (voiced >= startFrames) {
                speaking = true
                frames = 0
                sum = 0f
                peak = db
            }
        } else {
            frames++
            sum += db
            if (db > peak) peak = db
            if (silent >= endFrames || frames >= maxFrames) {
                // 时长扣掉收句那段静音，不然"一句 0.6 秒的话"会被记成 1.1 秒
                val voicedFrames = (frames - silent).coerceIn(1, frames)
                val u = Utterance(voicedFrames * frameSec, peak, sum / frames.coerceAtLeast(1))
                speaking = false
                voiced = 0
                silent = 0
                frames = 0
                peak = -120f
                sum = 0f
                out = u
            }
        }
        return out
    }

    fun reset() {
        learned = 0
        speaking = false
        voiced = 0
        silent = 0
        frames = 0
        peak = -120f
        sum = 0f
    }
}