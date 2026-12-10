package com.example.life_counter

/**
 * A rule reference: a chapter or dotted rule ("2", "8.3.5a"), or an appendix
 * section ("A.1"). Shared by the parser, the search and the link renderer.
 */
internal const val REFERENCE_PATTERN = """(?:\d+|[A-Z]\.\d+)(?:\.\d+)*[a-z]?"""

/**
 * Turns a rules document's plain text into [CrEntry]s.
 *
 * The published .txt files are a flattened web page: no markup survives, so
 * structure has to be recovered from patterns in the text. Each `read…`
 * function below handles one pattern and advances the cursor [i] past the
 * lines it consumed — a small hand-written parser, the same shape you'd write
 * in TS with an index variable and a `while` loop.
 *
 * Everything falls back to a PLAIN line, so a pattern that's misdetected (or a
 * future format change) degrades to the old look rather than losing text.
 */
internal class CrParser(text: String) {

    private val lines: List<String> = text.lines().map { fixKnownTypos(CrDocument.stripWebMarkup(it)) }
    private val entries = mutableListOf<CrEntry>()
    private var i = 0
    private var hasAppendixChapter = false

    // Chapter titles ("Gameplay Infractions"). The PPG's quick-reference table
    // repeats them as group rows, so they mark a table row that spans all columns.
    private val chapterTitles: Set<String> = lines
        .mapNotNull { NUMBERED.matchEntire(clean(it)) }
        .filter { it.groupValues[1].all(Char::isDigit) && looksLikeHeading(it.groupValues[2]) }
        .map { it.groupValues[2] }
        .toSet()

    fun parse(): List<CrEntry> {
        while (i < lines.size) {
            val raw = lines[i]
            when {
                raw.isBlank() -> i++
                raw.startsWith("!!!") -> readCallout()
                else -> readLine(clean(raw))
            }
        }
        return entries
    }

    private fun readLine(line: String) {
        NUMBERED.matchEntire(line)?.let { match ->
            addNumbered(line, match.groupValues[1], match.groupValues[2])
            i++
            return
        }
        if (line in UNNUMBERED_CHAPTERS) {
            entries += CrEntry(null, line, CrLevel.CHAPTER)
            i++
            return
        }
        tableAt(i)?.let { (table, consumed) ->
            entries += CrEntry(null, table.searchText(), CrLevel.TEXT, CrStyle.TABLE, table = table)
            i += consumed
            return
        }
        LONE_LABEL.matchEntire(line)?.let { match ->
            readLabel(line, plural = match.groupValues[1] == "Examples")
            return
        }
        NOTE.matchEntire(line)?.let { match ->
            entries += CrEntry(null, match.groupValues[1], CrLevel.TEXT, CrStyle.CALLOUT, label = "Note")
            i++
            return
        }
        entries += when {
            INLINE_EXAMPLE.containsMatchIn(line) -> CrEntry(null, line, CrLevel.TEXT, CrStyle.EXAMPLE)
            line.startsWith("* ") -> CrEntry(null, line.removePrefix("* "), CrLevel.TEXT, bullet = true)
            isSubheading(i) -> CrEntry(null, line, CrLevel.TEXT, CrStyle.SUBHEADING)
            else -> CrEntry(null, line, CrLevel.TEXT)
        }
        i++
    }

    private fun addNumbered(line: String, reference: String, body: String) {
        // The appendices ("A.1 …") have no chapter line of their own; add one so
        // they get a heading and their own group in the table of contents.
        if (reference.first().isLetter() && !hasAppendixChapter) {
            entries += CrEntry(null, "Appendix", CrLevel.CHAPTER)
            hasAppendixChapter = true
        }
        val dots = reference.trimEnd { it.isLetter() }.count { it == '.' }
        entries += when {
            dots >= 2 -> CrEntry(reference, body, CrLevel.RULE)
            dots == 1 -> CrEntry(reference, body, CrLevel.SECTION)
            // A bare number is only a chapter heading if it reads like one;
            // otherwise it's prose that merely starts with a digit.
            looksLikeHeading(body) -> CrEntry(reference, body, CrLevel.CHAPTER)
            else -> CrEntry(null, line, CrLevel.TEXT)
        }
    }

    /**
     * A label alone on its line. "Example:"/"Note:" label the single paragraph
     * after them, so the two lines are joined back into one entry (older
     * releases had them on one line). "Examples:" introduces a list of examples
     * that runs until the next heading-like line.
     */
    private fun readLabel(line: String, plural: Boolean) {
        val next = lines.getOrNull(i + 1)?.let(::clean)
        if (!plural && next != null && isProse(next)) {
            entries += if (line == "Note:") {
                CrEntry(null, next, CrLevel.TEXT, CrStyle.CALLOUT, label = "Note")
            } else {
                CrEntry(null, "$line $next", CrLevel.TEXT, CrStyle.EXAMPLE)
            }
            i += 2
            return
        }
        entries += CrEntry(null, line, CrLevel.TEXT, CrStyle.EXAMPLE)
        i++
        if (!plural) return
        while (i < lines.size) {
            val item = clean(lines[i])
            if (item.isEmpty()) { i++; continue }
            val isItem = item.startsWith("* ") || (isProse(item) && !isShort(item) && tableAt(i) == null)
            if (!isItem) return
            entries += CrEntry(null, item.removePrefix("* "), CrLevel.TEXT, CrStyle.EXAMPLE, bullet = true)
            i++
        }
    }

    /**
     * A website info box: `!!! info ""` followed by indented lines, the first
     * being its title ("Philosophy"). Becomes one CALLOUT entry.
     */
    private fun readCallout() {
        i++ // the `!!!` line itself
        val body = mutableListOf<String>()
        while (i < lines.size && lines[i].isNotBlank() && lines[i].first().isWhitespace()) {
            body += clean(lines[i])
            i++
        }
        if (body.isEmpty()) return
        val label = body.first().takeIf(::isShort)
        val text = (if (label != null) body.drop(1) else body).joinToString(" ")
        entries += CrEntry(null, text, CrLevel.TEXT, CrStyle.CALLOUT, label = label)
    }

    /**
     * A table whose header row starts at [start], or null. The text has one cell
     * per line and no column count, so only tables with a known header (see
     * [TABLE_HEADERS]) are rebuilt; that header says how many cells make a row.
     * Rows are taken while every cell in them looks like a cell. Returns the
     * table and how many lines it used.
     */
    private fun tableAt(start: Int): Pair<CrTable, Int>? {
        val header = TABLE_HEADERS.firstOrNull { spec ->
            spec.indices.all { lines.getOrNull(start + it)?.let(::clean) == spec[it] }
        } ?: return null
        val rows = mutableListOf<List<String>>()
        var j = start + header.size
        while (true) {
            val first = cellAt(j) ?: break
            if (first in chapterTitles) {
                rows += listOf(first)
                j++
                continue
            }
            val row = header.indices.map { cellAt(j + it) }
            // Stop at an incomplete row, or where the next table's header begins.
            if (row.any { it == null || it in TABLE_FIRST_CELLS }) break
            rows += row.filterNotNull()
            j += header.size
        }
        if (rows.isEmpty()) return null
        return CrTable(header.map(::spaceOutJoinedWords), rows) to (j - start)
    }

    private fun cellAt(index: Int): String? {
        val cell = lines.getOrNull(index)?.let(::clean) ?: return null
        val looksLikeCell = cell.isNotEmpty() &&
            cell.length <= MAX_CELL_LENGTH &&
            !cell.endsWith('.') &&
            !cell.startsWith("*") &&
            !cell.startsWith("!!!") &&
            !isNumberedHeading(cell)
        return cell.takeIf { looksLikeCell }
    }

    /**
     * An unnumbered subheading ("Procedure and Penalty", or a glossary term): a
     * short line that stands alone — after a full paragraph, and followed by
     * one (or by a table). Runs of short lines are lists, not headings.
     */
    private fun isSubheading(index: Int): Boolean {
        fun shortAt(k: Int) = lines.getOrNull(k)?.let(::clean)?.let(::isShort) ?: false
        return shortAt(index) &&
            !shortAt(index - 1) &&
            (!shortAt(index + 1) || !shortAt(index + 2) || tableAt(index + 1) != null)
    }

    // Not a heading, label, list item or website box: an ordinary paragraph.
    private fun isProse(line: String): Boolean =
        line.isNotEmpty() &&
            NUMBERED.matchEntire(line) == null &&
            LONE_LABEL.matchEntire(line) == null &&
            !line.startsWith("!!!") &&
            line !in UNNUMBERED_CHAPTERS

    private fun CrTable.searchText(): String =
        (listOf(header) + rows).joinToString("\n") { it.joinToString(" — ") }

    companion object {
        // A numbered line: leading reference then the rest of the line.
        private val NUMBERED = Regex("""^($REFERENCE_PATTERN) (.*)$""")
        // A label alone on its line: "Example:", "Note:", "Examples:",
        // "Examples of cases where this infraction is not applicable:".
        private val LONE_LABEL = Regex("""^(Example|Examples|Note)(?: of [^:]+)?:$""")
        // An example with its text on the same line ("Example of a partial fix: …").
        private val INLINE_EXAMPLE = Regex("""^Examples?(?: of [^:]{1,40})?: \S""")
        private val NOTE = Regex("""^Note: (.+)$""")
        private val MULTIPLE_SPACES = Regex(""" {2,}""")
        // Headers lost their spaces where the web table wrapped them ("SwissRounds").
        private val JOINED_WORDS = Regex("""(?<=[a-z])(?=[A-Z])""")

        // Headings with no number of their own.
        private val UNNUMBERED_CHAPTERS = setOf("Preface", "Glossary")

        private const val MAX_SHORT_LENGTH = 45
        private const val MAX_CELL_LENGTH = 80

        /**
         * The header rows of the tables that can be rebuilt (TRP and PPG, Nov
         * 2026). A table whose header isn't listed — or has merged cells, like the
         * TRP's set lists in A.7 — stays as plain lines.
         */
        private val TABLE_HEADERS = listOf(
            listOf("Severity", "Penalty"),
            listOf("Infraction Name", "Recommended Penalty"),
            listOf("#", "Card"),
            listOf("Tier", "Tournament Name", "Rules EnforcementLevel"),
            listOf("Players", "SwissRounds", "Play-off"),
            listOf("Teams", "SwissRounds"),
            listOf("Players", "Day 1 SwissRounds", "Day 2 Cut", "Day 2 SwissRounds"),
            listOf("Format", "Time Limit"),
            listOf("Cards", "Draft time"),
            listOf("Result", "Letter", "Points"),
            listOf("Rules EnforcementLevel", "Format", "Deck RegistrationRequired"),
            listOf("Set Name", "Limited Specific Rules"),
        )
        private val TABLE_FIRST_CELLS = TABLE_HEADERS.map { it.first() }.toSet()

        // Typos in the published text, as exact phrases (so a future fix upstream
        // simply stops matching). Sirens of Safe Harbor gains 1 life; the CR's
        // example under 3.0.7a writes the life symbol as an undefined {g}.
        private val KNOWN_TYPOS = mapOf(
            "from anywhere, gain 1{g}." to "from anywhere, gain 1{h}.",
        )

        private fun fixKnownTypos(line: String): String =
            KNOWN_TYPOS.entries.fold(line) { text, (typo, fix) -> text.replace(typo, fix) }

        // Trim the line and collapse the double spaces some sentences have.
        private fun clean(line: String): String = line.trim().replace(MULTIPLE_SPACES, " ")

        private fun spaceOutJoinedWords(cell: String): String = cell.replace(JOINED_WORDS, " ")

        // Heading-length, and not ending like a sentence, list item or reference.
        private fun isShort(line: String): Boolean =
            line.isNotEmpty() &&
                line.length <= MAX_SHORT_LENGTH &&
                line.last() !in ".:;,]\"”’!?" &&
                !line.startsWith("*") &&
                !line.startsWith("!!!") &&
                !isNumberedHeading(line)

        // A line that really is a numbered rule/section/chapter — not a table
        // cell that merely starts with a number ("55 minutes", "9 -- 16").
        private fun isNumberedHeading(line: String): Boolean {
            val match = NUMBERED.matchEntire(line) ?: return false
            val reference = match.groupValues[1]
            return '.' in reference || looksLikeHeading(match.groupValues[2])
        }

        fun looksLikeHeading(text: String): Boolean =
            text.isNotEmpty() &&
                text.first().isUpperCase() &&
                !text.endsWith('.') &&
                text.length <= 40 &&
                text.split(' ').size <= 6
    }
}
