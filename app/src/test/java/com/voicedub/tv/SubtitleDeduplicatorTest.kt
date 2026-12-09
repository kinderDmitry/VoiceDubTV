package com.voicedub.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleDeduplicatorTest {
    @Test fun acceptsFirstSubtitle() {
        assertTrue(SubtitleDeduplicator().shouldAccept("Hello there", 100L))
    }

    @Test fun rejectsSameSubtitleDuringRepeatWindow() {
        val filter = SubtitleDeduplicator()
        assertTrue(filter.shouldAccept("Hello there", 100L))
        assertFalse(filter.shouldAccept("  HELLO   THERE ", 1_000L))
    }

    @Test fun acceptsSameSubtitleAfterRepeatWindow() {
        val filter = SubtitleDeduplicator()
        assertTrue(filter.shouldAccept("Hello there", 100L))
        assertTrue(filter.shouldAccept("Hello there", 4_200L))
    }

    @Test fun rejectsBlankText() {
        assertFalse(SubtitleDeduplicator().shouldAccept("   ", 100L))
    }
}
