package com.stevenwilliams.firefightersfitnesstest

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Plays the stepping beat for the whole test: three pips in the lead-in, then
 * up-up-down-down (four beats per step, the first of each step accented) for
 * each stage. Samples are generated on a background thread and streamed, so the
 * beat stays steady for the full ten minutes.
 */
class Metronome(private val leadIn: Double) {
    private val rate = 22050
    @Volatile private var running = false
    private var thread: Thread? = null

    private fun tone(freq: Double, duration: Double, decay: Double, gain: Double): ShortArray {
        val n = (duration * rate).toInt()
        return ShortArray(n) { i ->
            val t = i.toDouble() / rate
            (gain * sin(2 * PI * freq * t) * exp(-t * decay) * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** (start sample, sound) for every beat in the test, in order. */
    private fun schedule(): List<Pair<Long, ShortArray>> {
        val accent = tone(1500.0, 0.07, 55.0, 0.9)
        val beat = tone(1000.0, 0.07, 55.0, 0.65)
        val pip = tone(880.0, 0.2, 12.0, 0.6)
        val events = ArrayList<Pair<Long, ShortArray>>()
        for (t in listOf(leadIn - 3, leadIn - 2, leadIn - 1)) events.add((t * rate).toLong() to pip)
        Chester.stepRates.forEachIndexed { i, stepsPerMin ->
            val start = leadIn + i * Chester.STAGE_SECONDS
            val interval = 60.0 / (stepsPerMin * 4)
            val count = (Chester.STAGE_SECONDS / interval).roundToInt()
            for (k in 0 until count) {
                events.add(((start + k * interval) * rate).toLong() to (if (k % 4 == 0) accent else beat))
            }
        }
        return events.sortedBy { it.first }
    }

    fun start() {
        stop()
        running = true
        val events = schedule()
        val total = ((leadIn + Chester.STAGE_SECONDS * 5 + 1) * rate).toLong()
        thread = Thread {
            val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, rate / 5 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            try {
                track.play()
                val chunk = ShortArray(rate / 20)      // 50 ms at a time
                var pos = 0L
                var first = 0                           // first event that may still sound
                while (running && pos < total) {
                    java.util.Arrays.fill(chunk, 0)
                    val end = pos + chunk.size
                    while (first < events.size && events[first].first + events[first].second.size <= pos) first++
                    var e = first
                    while (e < events.size && events[e].first < end) {
                        val (at, sound) = events[e]
                        for (j in chunk.indices) {
                            val s = (pos + j - at).toInt()
                            if (s >= 0 && s < sound.size) {
                                chunk[j] = (chunk[j] + sound[s]).coerceIn(-32768, 32767).toShort()
                            }
                        }
                        e++
                    }
                    track.write(chunk, 0, chunk.size)
                    pos = end
                }
            } catch (_: Exception) {
            } finally {
                try { track.stop() } catch (_: Exception) {}
                track.release()
            }
        }.apply { name = "metronome"; priority = Thread.MAX_PRIORITY; start() }
    }

    fun stop() {
        running = false
        thread = null
    }
}
