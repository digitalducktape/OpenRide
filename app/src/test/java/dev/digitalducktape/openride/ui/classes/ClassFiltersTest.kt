package dev.digitalducktape.openride.ui.classes

import dev.digitalducktape.openride.core.content.ChannelSection
import dev.digitalducktape.openride.core.content.ContentCategory
import dev.digitalducktape.openride.core.content.Video
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassFiltersTest {

    private fun video(id: String, durationSec: Int?, publishedEpochMs: Long) = Video(
        id = id,
        title = "Class $id",
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        channelName = "Channel",
        durationSec = durationSec,
        publishedEpochMs = publishedEpochMs,
    )

    private val workout = ChannelSection(
        sourceId = 1L,
        channelId = "UCworkout",
        channelName = "Workout Channel",
        category = ContentCategory.Workout,
        videos = listOf(
            video("w15", 15 * 60, 3_000L),
            video("w25", 25 * 60, 1_000L),
            video("w50", 50 * 60, 5_000L),
        ),
        refreshFailed = false,
    )

    private val scenic = ChannelSection(
        sourceId = 2L,
        channelId = "UCscenic",
        channelName = "Scenic Channel",
        category = ContentCategory.Scenic,
        videos = listOf(
            video("s40", 40 * 60, 4_000L),
            video("sNull", null, 2_000L),
        ),
        refreshFailed = false,
    )

    private val sections = listOf(workout, scenic)

    @Test
    fun `Any length matches everything including unknown durations`() {
        assertTrue(ClassFiltering.matchesLength(video("a", null, 0L), LengthFilter.Any))
        assertTrue(ClassFiltering.matchesLength(video("b", 12 * 60, 0L), LengthFilter.Any))
    }

    @Test
    fun `length buckets are inclusive at their lower bound and exclusive at their upper`() {
        assertTrue(ClassFiltering.matchesLength(video("a", 25 * 60 - 1, 0L), LengthFilter.About20))
        assertFalse(ClassFiltering.matchesLength(video("b", 25 * 60, 0L), LengthFilter.About20))
        assertTrue(ClassFiltering.matchesLength(video("c", 25 * 60, 0L), LengthFilter.About30))
    }

    @Test
    fun `a class a little over or under its advertised length lands in that length's bucket`() {
        fun bucket(min: Int, sec: Int) = LengthFilter.entries
            .filter { it != LengthFilter.Any && ClassFiltering.matchesLength(video("x", min * 60 + sec, 0L), it) }

        assertEquals(listOf(LengthFilter.About15), bucket(10, 0))
        assertEquals(listOf(LengthFilter.About15), bucket(15, 40))
        assertEquals(listOf(LengthFilter.About20), bucket(19, 45))
        assertEquals(listOf(LengthFilter.About20), bucket(21, 30))
        assertEquals(listOf(LengthFilter.About30), bucket(29, 50))
        assertEquals(listOf(LengthFilter.About30), bucket(30, 12))
        assertEquals(listOf(LengthFilter.About45), bucket(44, 30))
        assertEquals(listOf(LengthFilter.About45), bucket(46, 10))
        assertEquals(listOf(LengthFilter.About60), bucket(58, 0))
        assertEquals(listOf(LengthFilter.About60), bucket(90, 0))
    }

    @Test
    fun `a video with unknown duration matches no specific bucket`() {
        val unknown = video("x", null, 0L)

        assertFalse(ClassFiltering.matchesLength(unknown, LengthFilter.About15))
        assertFalse(ClassFiltering.matchesLength(unknown, LengthFilter.About60))
    }

    private fun rowsFor(category: CategoryFilter) =
        ClassFiltering.rows(sections, ClassFilters(category = category), emptySet())

    @Test
    fun `rows keeps every section when the category is All`() {
        assertEquals(listOf(1L, 2L), rowsFor(CategoryFilter.All).map { it.sourceId })
    }

    @Test
    fun `rows keeps only the matching category`() {
        assertEquals(listOf(2L), rowsFor(CategoryFilter.Scenic).map { it.sourceId })
        assertEquals(listOf(1L), rowsFor(CategoryFilter.Workout).map { it.sourceId })
    }

    @Test
    fun `grid sorts newest first by default`() {
        val filters = ClassFilters(sort = ClassSort.Newest)

        val grid = ClassFiltering.grid(sections, filters, Random(0), emptySet())

        assertEquals(listOf("w50", "s40", "w15", "sNull", "w25"), grid.map { it.id })
    }

    @Test
    fun `grid sorts oldest first`() {
        val grid = ClassFiltering.grid(sections, ClassFilters(sort = ClassSort.Oldest), Random(0), emptySet())

        assertEquals(listOf("w25", "sNull", "w15", "s40", "w50"), grid.map { it.id })
    }

    @Test
    fun `grid random ordering is a permutation of the same videos`() {
        val grid = ClassFiltering.grid(sections, ClassFilters(sort = ClassSort.Random), Random(7), emptySet())

        assertEquals(5, grid.size)
        assertEquals(
            setOf("w15", "w25", "w50", "s40", "sNull"),
            grid.map { it.id }.toSet(),
        )
    }

    @Test
    fun `grid random ordering is stable for a given seed`() {
        val first = ClassFiltering.grid(sections, ClassFilters(sort = ClassSort.Random), Random(7), emptySet())
        val second = ClassFiltering.grid(sections, ClassFilters(sort = ClassSort.Random), Random(7), emptySet())

        assertEquals(first.map { it.id }, second.map { it.id })
    }

    @Test
    fun `grid applies category and length together`() {
        val filters = ClassFilters(
            category = CategoryFilter.Workout,
            sort = ClassSort.Newest,
            length = LengthFilter.About30,
        )

        assertEquals(listOf("w25"), ClassFiltering.grid(sections, filters, Random(0), emptySet()).map { it.id })
    }

    @Test
    fun `default browse is only the untouched filter set`() {
        assertTrue(ClassFilters().isDefaultBrowse)
        assertTrue(ClassFilters(category = CategoryFilter.Scenic).isDefaultBrowse)
        assertFalse(ClassFilters(sort = ClassSort.Oldest).isDefaultBrowse)
        assertFalse(ClassFilters(length = LengthFilter.About60).isDefaultBrowse)
    }

    @Test
    fun `hideTaken off keeps completed classes in the grid`() {
        val grid = ClassFiltering.grid(sections, ClassFilters(hideTaken = false), Random(0), setOf("w15"))

        assertTrue(grid.any { it.id == "w15" })
    }

    @Test
    fun `hideTaken on removes completed classes from the grid`() {
        val grid = ClassFiltering.grid(sections, ClassFilters(hideTaken = true), Random(0), setOf("w15", "s40"))

        assertFalse(grid.any { it.id == "w15" || it.id == "s40" })
        assertEquals(3, grid.size)
    }

    @Test
    fun `hideTaken on removes completed classes from each row`() {
        val rows = ClassFiltering.rows(sections, ClassFilters(hideTaken = true), setOf("w15"))

        assertEquals(listOf("w25", "w50"), rows.first { it.sourceId == 1L }.videos.map { it.id })
    }

    @Test
    fun `hideTaken off leaves rows untouched`() {
        val rows = ClassFiltering.rows(sections, ClassFilters(hideTaken = false), setOf("w15"))

        assertEquals(listOf("w15", "w25", "w50"), rows.first { it.sourceId == 1L }.videos.map { it.id })
    }

    @Test
    fun `hideTaken does not switch out of default browse`() {
        assertTrue(ClassFilters(hideTaken = true).isDefaultBrowse)
    }
}
