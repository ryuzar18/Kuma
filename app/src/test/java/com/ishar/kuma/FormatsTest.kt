package com.ishar.kuma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FormatsTest {
    @Test fun durationIsHoursMinutesSeconds() {
        assertEquals("0:00:00", Formats.duration(0))
        assertEquals("1:02:05", Formats.duration(3_725_000))
        assertEquals("0:00:59", Formats.duration(59_999))
    }

    @Test fun everyCriterionHasItsOwnTitle() {
        val titles = LibraryViewRules.Criterion.values().map { Formats.criterionTitleRes(it) }
        assertEquals(titles.size, titles.toSet().size)
        assertEquals(R.string.criterion_name, Formats.criterionTitleRes(LibraryViewRules.Criterion.NAME))
        assertEquals(R.string.criterion_last_modified, Formats.criterionTitleRes(LibraryViewRules.Criterion.LAST_MODIFIED))
    }

    @Test fun directionWordsFollowTheCriterion() {
        assertEquals(R.string.dir_newest, Formats.directionRes(LibraryViewRules.Criterion.LAST_MODIFIED, true))
        assertEquals(R.string.dir_oldest, Formats.directionRes(LibraryViewRules.Criterion.LAST_MODIFIED, false))
        assertEquals(R.string.dir_largest, Formats.directionRes(LibraryViewRules.Criterion.SIZE, true))
        assertEquals(R.string.dir_smallest, Formats.directionRes(LibraryViewRules.Criterion.SIZE, false))
        assertEquals(R.string.dir_za, Formats.directionRes(LibraryViewRules.Criterion.NAME, true))
        assertNotEquals(
            Formats.directionRes(LibraryViewRules.Criterion.NAME, true),
            Formats.directionRes(LibraryViewRules.Criterion.NAME, false),
        )
    }
}
