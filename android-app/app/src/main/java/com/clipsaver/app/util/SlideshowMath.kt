package com.clipsaver.app.util

import com.clipsaver.app.model.EditableSlide
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SlideTimeRange(
    val slideId: String,
    val startSec: Float,
    val endSec: Float,
    val durationSec: Float
)

object SlideshowMath {
    const val MIN_SLIDE_SEC = 0.5f
    const val MAX_SLIDE_SEC = 60.0f

    fun clampSlideDuration(seconds: Float): Float {
        if (!seconds.isFinite()) return 3.0f
        return roundToTenth(seconds.coerceIn(MIN_SLIDE_SEC, MAX_SLIDE_SEC))
    }

    fun roundToTenth(value: Float): Float {
        return (value * 10f).roundToInt() / 10f
    }

    fun computeTimeline(slides: List<EditableSlide>): List<SlideTimeRange> {
        var cursor = 0f
        return slides.map { slide ->
            val dur = clampSlideDuration(slide.durationSec)
            val start = roundToTenth(cursor)
            val end = roundToTenth(cursor + dur)
            cursor = end
            SlideTimeRange(
                slideId = slide.id,
                startSec = start,
                endSec = end,
                durationSec = dur
            )
        }
    }

    fun totalDuration(slides: List<EditableSlide>): Float {
        if (slides.isEmpty()) return MIN_SLIDE_SEC
        val sum = slides.sumOf { clampSlideDuration(it.durationSec).toDouble() }.toFloat()
        return max(MIN_SLIDE_SEC, roundToTenth(sum))
    }

    fun activeSlideIndexAt(ranges: List<SlideTimeRange>, timeSec: Float): Int {
        if (ranges.isEmpty()) return -1
        val clamped = timeSec.coerceAtLeast(0f)
        for (i in ranges.indices) {
            val range = ranges[i]
            if (clamped < range.endSec || i == ranges.lastIndex) {
                return i
            }
        }
        return ranges.lastIndex
    }

    fun rescaleToTotalDuration(
        slides: List<EditableSlide>,
        targetTotalSec: Float
    ): List<EditableSlide> {
        if (slides.isEmpty()) return emptyList()
        val safeTarget = targetTotalSec.coerceAtLeast(slides.size * MIN_SLIDE_SEC)
        val currentTotal = slides.sumOf { clampSlideDuration(it.durationSec).toDouble() }.toFloat()
        if (currentTotal <= 0f) {
            val each = clampSlideDuration(safeTarget / slides.size)
            return slides.map { it.copy(durationSec = each) }
        }
        val factor = safeTarget / currentTotal
        val scaled = slides.map { slide ->
            clampSlideDuration(clampSlideDuration(slide.durationSec) * factor)
        }.toMutableList()

        // Adjust the last slide slightly so sum lands close to target when within bounds
        if (scaled.size > 1) {
            val prefixSum = scaled.dropLast(1).sumOf { it.toDouble() }.toFloat()
            val remainder = roundToTenth(safeTarget - prefixSum)
            if (remainder in MIN_SLIDE_SEC..MAX_SLIDE_SEC) {
                scaled[scaled.lastIndex] = remainder
            }
        }
        return slides.mapIndexed { idx, slide -> slide.copy(durationSec = scaled[idx]) }
    }

    fun buildConcatScript(filePaths: List<String>, durationsSec: List<Float>): String {
        require(filePaths.isNotEmpty()) { "La lista de archivos no puede estar vacía." }
        require(filePaths.size == durationsSec.size) { "Cada imagen debe tener una duración asociada." }
        return buildString {
            filePaths.forEachIndexed { idx, rawPath ->
                val escaped = rawPath.replace("'", "'\\''")
                val dur = clampSlideDuration(durationsSec[idx])
                append("file '").append(escaped).append("'\n")
                append("duration ").append(String.format(Locale.US, "%.2f", dur)).append("\n")
            }
            val lastEscaped = filePaths.last().replace("'", "'\\''")
            append("file '").append(lastEscaped).append("'\n")
        }
    }

    /**
     * Builds per-input durations and FFmpeg `-filter_complex` string for crossfade transitions
     * so that slide k completes fading in right at the cumulative switch point sum(D_0..D_{k-1})
     * and the final output duration equals sum(durationsSec).
     */
    fun buildXfadeFilterGraph(
        durationsSec: List<Float>,
        width: Int,
        height: Int,
        fadeSec: Float = 0.4f
    ): Pair<List<Float>, String> {
        require(durationsSec.size >= 2) { "xfade requiere al menos 2 imágenes." }
        val safeDurations = durationsSec.map { clampSlideDuration(it) }
        val minDur = safeDurations.minOrNull() ?: MIN_SLIDE_SEC
        val effectiveFade = roundToTenth(min(fadeSec.coerceIn(0.1f, 1.0f), minDur * 0.45f).coerceAtLeast(0.1f))

        // Input 0 lasts D_0; inputs 1..n-1 include +effectiveFade overlap padding so output sum equals sum(D_i).
        val inputDurations = safeDurations.mapIndexed { idx, dur ->
            if (idx == 0) dur else roundToTenth(dur + effectiveFade)
        }

        val parts = mutableListOf<String>()
        safeDurations.indices.forEach { idx ->
            parts += "[${idx}:v]scale=${width}:${height}:force_original_aspect_ratio=decrease," +
                "pad=${width}:${height}:(ow-iw)/2:(oh-ih)/2:black," +
                "setsar=1,fps=30,format=yuv420p,settb=AVTB[v${idx}]"
        }

        var prevLabel = "v0"
        var cumulativeSwitch = 0f
        for (i in 0 until safeDurations.size - 1) {
            cumulativeSwitch += safeDurations[i]
            val offset = (cumulativeSwitch - effectiveFade).coerceAtLeast(0f)
            val isLast = i == safeDurations.size - 2
            val outLabel = if (isLast) "vout" else "xf${i + 1}"
            parts += "[${prevLabel}][v${i + 1}]xfade=transition=fade:" +
                "duration=${String.format(Locale.US, "%.2f", effectiveFade)}:" +
                "offset=${String.format(Locale.US, "%.2f", offset)}[${outLabel}]"
            prevLabel = outLabel
        }

        return inputDurations to parts.joinToString(";")
    }

    fun formatSeconds(seconds: Float): String {
        val safe = seconds.coerceAtLeast(0f)
        return String.format(Locale.US, "%.1fs", safe)
    }
}
