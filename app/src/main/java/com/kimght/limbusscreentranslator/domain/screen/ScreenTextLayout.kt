package com.kimght.limbusscreentranslator.domain.screen

import kotlin.math.abs

internal data class ScreenRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Double get() = (left + right) / 2.0
    val centerY: Double get() = (top + bottom) / 2.0

    fun union(other: ScreenRect): ScreenRect = ScreenRect(
        minOf(left, other.left), minOf(top, other.top),
        maxOf(right, other.right), maxOf(bottom, other.bottom),
    )

    fun overlaps(other: ScreenRect): Boolean {
        val w = minOf(right, other.right) - maxOf(left, other.left)
        val h = minOf(bottom, other.bottom) - maxOf(top, other.top)
        return w > 0 && h > 0 && w * h > minOf(width * height, other.width * other.height) * 0.2
    }
}

internal data class ScreenOcrLine(val text: String, val bounds: ScreenRect)

internal data class ScreenReplacement(
    val text: String,
    val bounds: ScreenRect,
    val sourceLines: Int,
    val centered: Boolean,
    val rightAligned: Boolean = false,
    val story: Boolean = false,
    val fontHeight: Float? = null,
    val lightBackground: Boolean = false,
)

internal object ScreenTextLayout {
    private data class Region(val lines: List<ScreenOcrLine>) {
        val text: String = lines.joinToString(" ") { it.text }
        val bounds: ScreenRect = lines.map { it.bounds }.reduce(ScreenRect::union)
        private val leftSpread = lines.maxOf { it.bounds.left } - lines.minOf { it.bounds.left }
        private val rightSpread = lines.maxOf { it.bounds.right } - lines.minOf { it.bounds.right }
        private val centerSpread = lines.maxOf { it.bounds.centerX } - lines.minOf { it.bounds.centerX }
        val centered = lines.size == 1 || (centerSpread < leftSpread && centerSpread < rightSpread)
        val rightAligned = lines.size > 1 && !centered && rightSpread < leftSpread
        val fontHeight = lines.map { it.bounds.height }.sorted()[lines.size / 2].toFloat()
    }

    fun translate(
        lines: List<ScreenOcrLine>, index: ScreenTextIndex, frameWidth: Int = 0, frameHeight: Int = 0,
    ): List<ScreenReplacement> {
        val visible = lines.asSequence()
            .filter {
                it.bounds.width > 0 && it.bounds.height > 4 && it.text.length >= 2 &&
                    it.bounds.width <= (it.text.length + 1) * it.bounds.height * 1.2
            }
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            .take(180)
            .toList()
        val joinedRows = joinFragments(visible)
        val regions = (regions(visible) + regions(joinedRows)).distinctBy { it.text to it.bounds }
        val anchors = regions.mapNotNull {
            val records = index.exactRecords(it.text)
            if (records.isEmpty()) null else Triple(it.bounds, screenTextKey(it.text), records)
        }

        val matches = regions.mapNotNull { region ->
            val key = screenTextKey(region.text)
            val nearRecords = anchors.asSequence()
                .filter { (bounds, otherKey, _) -> otherKey != key && nearby(bounds, region.bounds) }
                .flatMap { (_, _, records) -> records.asSequence() }
                .toSet()
            val inStory = storyBox(region.bounds, frameWidth, frameHeight) != null
            val storyExact = if (inStory) index.matchStoryExact(region.text, nearRecords) else null
            val ordinary = storyExact ?: index.match(region.text, nearRecords)
            val match = (if (inStory && ordinary?.score != 1.0)
                index.matchStoryTail(region.text, nearRecords) else null)
                ?: ordinary ?: return@mapNotNull null
            if (!match.changed) return@mapNotNull null
            region to match
        }.sortedWith(
            compareByDescending<Pair<Region, ScreenTextIndex.Match>> { (region, match) ->
                match.score + minOf(region.text.length, 160) * 0.00055
            }.thenByDescending { it.first.lines.size },
        )

        val replacements = mutableListOf<ScreenReplacement>()
        for ((region, match) in matches) {
            if (replacements.none { it.bounds.overlaps(region.bounds) }) {
                val story = if (match.record.startsWith("storydata/", ignoreCase = true)) {
                    storyBox(region.bounds, frameWidth, frameHeight)?.takeUnless { panel ->
                        // Do not erase a second, unrecognized line just to translate a fragment.
                        visible.any { line ->
                            panel.overlaps(line.bounds) && !region.bounds.overlaps(line.bounds) &&
                                screenTextKey(line.text).length >= 8
                        }
                    }
                } else null
                val bounds = story ?: region.bounds
                if (replacements.any { it.bounds.overlaps(bounds) }) continue
                replacements += ScreenReplacement(
                    match.translation, bounds, if (story != null) 1 else region.lines.size,
                    centered = story == null && region.centered,
                    rightAligned = story == null && region.rightAligned,
                    story = story != null,
                    fontHeight = if (story != null) frameHeight * 0.031f else region.fontHeight,
                )
            }
        }
        return replacements
    }

    // A dialogue uses a left-aligned panel, not the changing width of the OCR line.
    // The fixed rectangle also covers the animated next-line indicator.
    private fun storyBox(source: ScreenRect, width: Int, height: Int): ScreenRect? {
        if (width <= 0 || height <= 0 || width < height * 1.5) return null
        val box = ScreenRect(
            (width * .19).toInt(), (height * .805).toInt(),
            (width * .91).toInt(), (height * .935).toInt(),
        )
        if (source.left !in box.left..(width * .265).toInt() ||
            source.top !in box.top..(height * .87).toInt() ||
            source.right > box.right || source.bottom > box.bottom
        ) return null
        return box
    }

    private fun nearby(a: ScreenRect, b: ScreenRect): Boolean {
        val gap = maxOf(a.top - b.bottom, b.top - a.bottom, 0)
        val horizontalGap = maxOf(a.left - b.right, b.left - a.right, 0)
        val unit = minOf(a.height, b.height).coerceAtLeast(12)
        return gap <= unit * 8 && horizontalGap <= unit * 5 && !a.overlaps(b)
    }

    private fun joinFragments(lines: List<ScreenOcrLine>): List<ScreenOcrLine> {
        val pending = lines.toMutableList()
        val rows = mutableListOf<ScreenOcrLine>()
        while (pending.isNotEmpty()) {
            val first = pending.first()
            // OCR can give the right-hand fragment a slightly higher Y than the left.
            val start = pending.filter {
                abs(it.bounds.centerY - first.bounds.centerY) <=
                    minOf(it.bounds.height, first.bounds.height) * .65
            }.minByOrNull { it.bounds.left } ?: first
            pending.remove(start)
            var current = start
            while (true) {
                val a = current.bounds
                val next = pending.filter {
                    val b = it.bounds
                    val unit = minOf(a.height, b.height)
                    b.left > a.left && b.right > a.right &&
                        b.left - a.right in -(unit / 3)..(unit * 1.7).toInt() &&
                        abs(a.centerY - b.centerY) <= unit * .65
                }.minByOrNull { it.bounds.left } ?: break
                pending.remove(next)
                current = ScreenOcrLine(current.text + " " + next.text, a.union(next.bounds))
            }
            rows += current
        }
        return rows.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
    }

    private fun regions(lines: List<ScreenOcrLine>): List<Region> = buildList {
        for (line in lines) {
            val group = mutableListOf(line)
            add(Region(group.toList()))
            while (group.size < 7) {
                val current = group.last().bounds
                val next = lines.filter { follows(current, it.bounds) }
                    .minByOrNull { it.bounds.top } ?: break
                group += next
                add(Region(group.toList()))
            }
        }
    }

    private fun follows(a: ScreenRect, b: ScreenRect): Boolean {
        val unit = minOf(a.height, b.height)
        val dy = b.centerY - a.centerY
        if (dy < unit * 0.58 || dy > unit * 2.7) return false
        val overlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
        return overlap >= minOf(a.width, b.width) * 0.56 &&
            (abs(a.left - b.left) <= unit * 2.2 || abs(a.centerX - b.centerX) <= unit * 2.4 || abs(a.right - b.right) <= unit * 2.2)
    }
}
