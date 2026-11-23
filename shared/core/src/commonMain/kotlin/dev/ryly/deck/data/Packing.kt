package dev.ryly.deck.data

// Packs Add widget's previews: each group's widgets into a tight block of cells, then a source's
// groups into rows of cards that fill the width. Groups are small (8 widgets at most), so both
// steps can afford to search; order is kept wherever it costs no space.

/** A group's widgets packed into [cols]×[rows] cells; [x] and [y] are each widget's cell, in input order. */
class PackedBlock(val cols: Int, val rows: Int, val x: IntArray, val y: IntArray)

/** A card in a [PackedRow]: the group's index in the input, its block, and how many columns the card takes. */
class PackedCard(val group: Int, val block: PackedBlock, val cols: Int)

/** One row of cards, all [rows] cells tall. */
class PackedRow(val rows: Int, val cards: List<PackedCard>)

object Packing {
    /**
     * Packs [sizes] (width to height, in cells) into exactly [cols]×[rows], or null when they don't
     * fit. Fills cells left to right, top to bottom, trying widgets in their given order at each
     * cell, so the first packing found keeps that order as far as it can.
     */
    fun fit(sizes: List<Pair<Int, Int>>, cols: Int, rows: Int): PackedBlock? {
        val area = sizes.sumOf { it.first * it.second }
        if (area > cols * rows || sizes.any { it.first > cols || it.second > rows }) return null
        val taken = BooleanArray(cols * rows)
        val x = IntArray(sizes.size) { -1 }
        val y = IntArray(sizes.size) { -1 }
        fun free(cx: Int, cy: Int, w: Int, h: Int): Boolean {
            if (cx + w > cols || cy + h > rows) return false
            for (yy in cy until cy + h) for (xx in cx until cx + w) if (taken[yy * cols + xx]) return false
            return true
        }
        fun mark(cx: Int, cy: Int, w: Int, h: Int, v: Boolean) {
            for (yy in cy until cy + h) for (xx in cx until cx + w) taken[yy * cols + xx] = v
        }
        fun place(placed: Int, holes: Int): Boolean {
            if (placed == sizes.size) return true
            val cell = taken.indexOfFirst { !it }
            if (cell < 0) return false
            val cx = cell % cols
            val cy = cell / cols
            val tried = HashSet<Pair<Int, Int>>()
            for (i in sizes.indices) {
                if (x[i] >= 0) continue
                val (w, h) = sizes[i]
                // Two widgets of the same size would only find the same packings.
                if (!tried.add(sizes[i]) || !free(cx, cy, w, h)) continue
                mark(cx, cy, w, h, true); x[i] = cx; y[i] = cy
                if (place(placed + 1, holes)) return true
                mark(cx, cy, w, h, false); x[i] = -1; y[i] = -1
            }
            // Or leave this cell empty, while the block has room to spare.
            if (holes > 0) {
                taken[cell] = true
                if (place(placed, holes - 1)) return true
                taken[cell] = false
            }
            return false
        }
        return if (place(0, cols * rows - area)) PackedBlock(cols, rows, x, y) else null
    }

    /** The narrowest packing of [sizes] that is [rows] tall, at most [maxCols] wide. */
    fun narrowest(sizes: List<Pair<Int, Int>>, rows: Int, maxCols: Int): PackedBlock? =
        (1..maxCols).firstNotNullOfOrNull { fit(sizes, it, rows) }

    /** The tightest packing: as few rows as possible, then as few columns. */
    fun compact(sizes: List<Pair<Int, Int>>, maxCols: Int): PackedBlock {
        val cols = maxOf(maxCols, sizes.maxOfOrNull { it.first } ?: 1)
        var rows = 1
        while (true) narrowest(sizes, rows, cols)?.let { return it } ?: rows++
    }

    /**
     * Lays out groups (each a list of widget sizes) as rows of cards across [cols] columns. A row
     * starts with a group's tightest block, and other groups join it when they fit in its height
     * and the columns left; a card is at least [minCols] wide (room for its title). Every order of
     * the groups is tried, and the one with the shortest total height wins ([header] is a card
     * title's height, in cells); on a tie, the one closest to the given order.
     */
    fun rows(groups: List<List<Pair<Int, Int>>>, cols: Int, minCols: Int, header: Float): List<PackedRow> {
        if (groups.isEmpty()) return emptyList()
        val narrow = HashMap<Pair<Int, Int>, PackedBlock?>()
        fun narrowestOf(g: Int, rows: Int) = narrow.getOrPut(g to rows) { narrowest(groups[g], rows, cols) }
        val tight = groups.map { compact(it, cols) }

        fun layout(order: List<Int>): List<PackedRow> {
            val left = order.toMutableList()
            val out = ArrayList<PackedRow>()
            while (left.isNotEmpty()) {
                val first = left.removeAt(0)
                val block = tight[first]
                val row = arrayListOf(PackedCard(first, block, maxOf(block.cols, minCols)))
                var room = cols - row[0].cols
                val it = left.iterator()
                while (it.hasNext()) {
                    val g = it.next()
                    val b = narrowestOf(g, block.rows) ?: continue
                    val w = maxOf(b.cols, minCols)
                    if (w > room) continue
                    row += PackedCard(g, b, w)
                    room -= w
                    it.remove()
                }
                out += PackedRow(block.rows, row)
            }
            return out
        }
        fun height(rows: List<PackedRow>) = rows.sumOf { (it.rows + header).toDouble() }
        fun drift(rows: List<PackedRow>) = rows.flatMap { r -> r.cards.map { it.group } }.withIndex().sumOf { (i, g) -> kotlin.math.abs(i - g) }

        var best = layout(groups.indices.toList())
        if (groups.size > 6) return best // 720 orders at most
        var bestKey = height(best) to drift(best)
        permutations(groups.indices.toList()) { order ->
            val l = layout(order)
            val key = height(l) to drift(l)
            if (key.first < bestKey.first || (key.first == bestKey.first && key.second < bestKey.second)) { best = l; bestKey = key }
        }
        return best
    }

    private fun permutations(items: List<Int>, each: (List<Int>) -> Unit) {
        val used = BooleanArray(items.size)
        val cur = ArrayList<Int>(items.size)
        fun go() {
            if (cur.size == items.size) { each(cur); return }
            for (i in items.indices) {
                if (used[i]) continue
                used[i] = true; cur += items[i]
                go()
                cur.removeAt(cur.lastIndex); used[i] = false
            }
        }
        go()
    }
}
