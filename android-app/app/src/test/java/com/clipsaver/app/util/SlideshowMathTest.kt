package com.clipsaver.app.util

import com.clipsaver.app.model.EditableSlide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideshowMathTest {

    @Test
    fun computeTimeline_accumulatesStartAndEndCorrectly() {
        val slides = listOf(
            EditableSlide(id = "a", imageSource = "https://example.com/1.jpg", durationSec = 2.5f),
            EditableSlide(id = "b", imageSource = "https://example.com/2.jpg", durationSec = 5.0f),
            EditableSlide(id = "c", imageSource = "https://example.com/3.jpg", durationSec = 1.5f)
        )
        val ranges = SlideshowMath.computeTimeline(slides)
        assertEquals(3, ranges.size)

        assertEquals(0.0f, ranges[0].startSec, 0.01f)
        assertEquals(2.5f, ranges[0].endSec, 0.01f)

        assertEquals(2.5f, ranges[1].startSec, 0.01f)
        assertEquals(7.5f, ranges[1].endSec, 0.01f)

        assertEquals(7.5f, ranges[2].startSec, 0.01f)
        assertEquals(9.0f, ranges[2].endSec, 0.01f)

        assertEquals(9.0f, SlideshowMath.totalDuration(slides), 0.01f)
    }

    @Test
    fun activeSlideIndexAt_returnsCorrectSlideAcrossBoundaries() {
        val slides = listOf(
            EditableSlide(id = "1", imageSource = "1.jpg", durationSec = 3.0f),
            EditableSlide(id = "2", imageSource = "2.jpg", durationSec = 4.0f)
        )
        val ranges = SlideshowMath.computeTimeline(slides)

        assertEquals(0, SlideshowMath.activeSlideIndexAt(ranges, 0.0f))
        assertEquals(0, SlideshowMath.activeSlideIndexAt(ranges, 2.95f))
        assertEquals(1, SlideshowMath.activeSlideIndexAt(ranges, 3.0f))
        assertEquals(1, SlideshowMath.activeSlideIndexAt(ranges, 6.9f))
        assertEquals(1, SlideshowMath.activeSlideIndexAt(ranges, 9.9f))
    }

    @Test
    fun rescaleToTotalDuration_preservesProportionsAndMatchesTarget() {
        val slides = listOf(
            EditableSlide(id = "1", imageSource = "1.jpg", durationSec = 2.0f),
            EditableSlide(id = "2", imageSource = "2.jpg", durationSec = 4.0f)
        )
        val rescaled = SlideshowMath.rescaleToTotalDuration(slides, 15.0f)

        assertEquals(5.0f, rescaled[0].durationSec, 0.1f)
        assertEquals(10.0f, rescaled[1].durationSec, 0.1f)
        assertEquals(15.0f, SlideshowMath.totalDuration(rescaled), 0.1f)
    }

    @Test
    fun rescaleToTotalDuration_respectsMinimumSlideDuration() {
        val slides = listOf(
            EditableSlide(id = "1", imageSource = "1.jpg", durationSec = 10.0f),
            EditableSlide(id = "2", imageSource = "2.jpg", durationSec = 1.0f)
        )
        val rescaled = SlideshowMath.rescaleToTotalDuration(slides, 1.0f)

        assertTrue(rescaled.all { it.durationSec >= SlideshowMath.MIN_SLIDE_SEC })
    }

    @Test
    fun buildConcatScript_formatsDecimalAndEscapesSingleQuotes() {
        val script = SlideshowMath.buildConcatScript(
            filePaths = listOf("/cache/it's_1.jpg", "/cache/img_2.jpg"),
            durationsSec = listOf(2.5f, 4.0f)
        )
        assertTrue(script.contains("file '/cache/it'\\''s_1.jpg'"))
        assertTrue(script.contains("duration 2.50"))
        assertTrue(script.contains("file '/cache/img_2.jpg'"))
        assertTrue(script.contains("duration 4.00"))
        // FFmpeg concat demuxer requires repeating the last file at the end
        assertTrue(script.trimEnd().endsWith("file '/cache/img_2.jpg'"))
    }

    @Test
    fun buildXfadeFilterGraph_producesValidOffsetsAndExactTotalDuration() {
        val (inputDurs, graph) = SlideshowMath.buildXfadeFilterGraph(
            durationsSec = listOf(3.0f, 5.0f, 2.0f),
            width = 1080,
            height = 1920,
            fadeSec = 0.4f
        )

        // Input 0 = 3.0, Input 1 = 5.4, Input 2 = 2.4
        assertEquals(3, inputDurs.size)
        assertEquals(3.0f, inputDurs[0], 0.01f)
        assertEquals(5.4f, inputDurs[1], 0.01f)
        assertEquals(2.4f, inputDurs[2], 0.01f)

        // First xfade offset = 3.0 - 0.4 = 2.60; second = 8.0 - 0.4 = 7.60
        assertTrue(graph.contains("xfade=transition=fade:duration=0.40:offset=2.60[xf1]"))
        assertTrue(graph.contains("xfade=transition=fade:duration=0.40:offset=7.60[vout]"))
        assertTrue(graph.contains("scale=1080:1920"))
        assertTrue(graph.contains("settb=AVTB"))
    }
}
