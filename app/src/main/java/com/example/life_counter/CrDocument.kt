package com.example.life_counter

/** How a line sits in the CR hierarchy, from its reference shape. */
enum class CrLevel { CHAPTER, SECTION, RULE, TEXT }

/**
 * How an unnumbered (TEXT) line should be presented. The published .txt files
 * have no markup, so these are recovered from patterns in the text at parse
 * time — see [CrDocument.parse].
 */
enum class CrStyle {
    PLAIN,
    /** An example ("Example: …", or an item under an "Examples:" label). */
    EXAMPLE,
    /** A boxed aside with a [CrEntry.label]: "Note", or the PPG's "Philosophy". */
    CALLOUT,
    /** A short unnumbered heading ("Procedure and Penalty", a glossary term). */
    SUBHEADING,
    /** A table rebuilt from one-cell-per-line text; see [CrEntry.table]. */
    TABLE,
}

/**
 * A table: a header row plus body rows. A body row with a single cell is a
 * group heading spanning the table ("Gameplay Infractions").
 */
data class CrTable(val header: List<String>, val rows: List<List<String>>)

/**
 * One line of the Comprehensive Rules. A numbered line carries its reference
 * ("1.0.2a") and level; prose, examples, and glossary lines have no reference
 * and are TEXT, with a [style] saying how to present them.
 */
data class CrEntry(
    val reference: String?,
    val text: String,
    val level: CrLevel,
    val style: CrStyle = CrStyle.PLAIN,
    /** Callout title ("Note", "Philosophy"); null for other styles. */
    val label: String? = null,
    /** A list item — shown with a bullet and hanging indent. */
    val bullet: Boolean = false,
    val table: CrTable? = null,
) {
    val isExample: Boolean get() = style == CrStyle.EXAMPLE
}

/** The outcome of a smart search over the document. */
sealed interface CrSearchResult {
    /** Empty query — show the whole document for reading. */
    data object Browse : CrSearchResult
    /** The query resolved to a specific rule; scroll the document to [index]. */
    data class Jump(val index: Int, val reference: String) : CrSearchResult
    /** Free-text hits, in document order. */
    data class Matches(val hits: List<CrHit>) : CrSearchResult
    /** A non-empty query that matched nothing. */
    data object NoMatch : CrSearchResult
}

data class CrHit(val index: Int, val entry: CrEntry)

/** Indices of the chapter and section heading an entry sits under; null before the first. */
data class CrHeadings(val chapter: Int? = null, val section: Int? = null)

/**
 * The full Comprehensive Rules, parsed once from the bundled/cached text into an
 * ordered list of entries that a reader can scroll and a search can query.
 */
class CrDocument(val entries: List<CrEntry>) {

    // First index at which each reference appears (bare chapter numbers can repeat
    // in the source; rule references are unique).
    private val refToIndex: Map<String, Int> = buildMap {
        // `entries` here would resolve to Map.entries — qualify to the class's list.
        this@CrDocument.entries.forEachIndexed { i, entry ->
            entry.reference?.let { ref -> putIfAbsent(ref, i) }
        }
    }

    /** Chapter/section headings with their indices — the table of contents. */
    val contents: List<CrHit> = entries.mapIndexedNotNull { index, entry ->
        if (entry.level == CrLevel.CHAPTER || entry.level == CrLevel.SECTION) {
            CrHit(index, entry)
        } else {
            null
        }
    }

    /** Characters in the longest rule reference ("8.3.48a" → 7); sizes the reference column. */
    val longestRuleReference: Int =
        entries.filter { it.level == CrLevel.RULE }.maxOfOrNull { it.reference.orEmpty().length } ?: 0

    // For each entry: is it unnumbered text that belongs to a numbered rule (an
    // example or note under 1.0.2a), rather than prose under a heading (the
    // Preface, the Glossary, most of the TRP/PPG)? `runningFold` is like JS
    // `reduce`, but keeps every intermediate result — here "the level of the
    // nearest entry above that isn't plain text".
    private val underRule: List<Boolean> = entries
        .runningFold(null as CrLevel?) { last, entry -> if (entry.level == CrLevel.TEXT) last else entry.level }
        .drop(1)
        .mapIndexed { i, owner -> entries[i].level == CrLevel.TEXT && owner == CrLevel.RULE }

    /** Whether entry [index] is text belonging to a numbered rule; it lines up with the rule's text. */
    fun isUnderRule(index: Int): Boolean = underRule.getOrElse(index) { false }

    // For each entry: the chapter and section it falls under. Same `runningFold`
    // idea — carry "the current headings" down the list, updating at each heading.
    // A new chapter clears the section (2.3 doesn't belong to chapter 3).
    // `withIndex()` is like JS `Array.entries()`: (index, value) pairs, destructured
    // right in the lambda parameters.
    private val headings: List<CrHeadings> = entries
        .withIndex()
        .runningFold(CrHeadings()) { current, (i, entry) ->
            when (entry.level) {
                CrLevel.CHAPTER -> CrHeadings(chapter = i, section = null)
                CrLevel.SECTION -> current.copy(section = i)
                else -> current
            }
        }
        .drop(1)

    /** The chapter/section headings entry [index] falls under (a heading falls under itself). */
    fun headingsAt(index: Int): CrHeadings = headings.getOrElse(index) { CrHeadings() }

    /** Whether entry [index] is a chapter or section heading. */
    fun isHeading(index: Int): Boolean =
        entries.getOrNull(index)?.level.let { it == CrLevel.CHAPTER || it == CrLevel.SECTION }

    fun indexOfReference(reference: String): Int? = refToIndex[reference]

    /**
     * Whether [reference] resolves to a rule in this document. False for the
     * handful of references LSS's published CR cites but never defines (e.g. 5.5,
     * 4.6) — those are rendered as plain text rather than dead links.
     */
    fun hasReference(reference: String): Boolean = refToIndex.containsKey(reference)

    /** The reference of [index]'s entry, or the nearest numbered one above it. */
    fun nearestReference(index: Int): String? {
        for (i in index downTo 0) entries[i].reference?.let { return it }
        return null
    }

    /**
     * The referenced entry plus everything nested under it — lettered sub-rules
     * and the prose/examples that belong to them — for showing a rule in a peek
     * without leaving the reading position. Empty if the reference is unknown.
     */
    fun ruleBlock(reference: String): List<CrEntry> {
        val start = indexOfReference(reference) ?: return emptyList()
        // A whole chapter would be enormous in a peek — show a compact overview
        // instead: the chapter heading plus its section headings.
        if (entries[start].level == CrLevel.CHAPTER) {
            val overview = mutableListOf(entries[start])
            var j = start + 1
            while (j < entries.size && entries[j].level != CrLevel.CHAPTER) {
                if (entries[j].level == CrLevel.SECTION) overview += entries[j]
                j++
            }
            return overview
        }
        val block = mutableListOf(entries[start])
        var i = start + 1
        while (i < entries.size) {
            val entry = entries[i]
            val ref = entry.reference
            when {
                // An unnumbered heading ("Glossary", "Appendix") ends the rule.
                entry.level == CrLevel.CHAPTER || entry.level == CrLevel.SECTION -> return block
                // Prose/examples attach to the current rule.
                ref == null -> block += entry
                // A descendant: the reference then a letter or deeper dot ("1.3.2"
                // → "1.3.2a"), but not a numeric sibling ("1.3.2" → "1.3.20").
                ref.startsWith(reference) &&
                    ref.length > reference.length &&
                    (ref[reference.length].isLetter() || ref[reference.length] == '.') -> block += entry
                else -> return block
            }
            i++
        }
        return block
    }

    /**
     * Smart search:
     *  1. a reference-shaped query that exists → jump to that rule;
     *  2. an exact keyword (from the glossary) → jump to its definition;
     *  3. otherwise → free-text matches, in document order.
     */
    fun search(query: String, glossary: RulesGlossary? = null): CrSearchResult {
        val q = query.trim()
        if (q.isEmpty()) return CrSearchResult.Browse
        // Let "a.1" find appendix section "A.1".
        val asReference = q.replaceFirstChar { if (q.getOrNull(1) == '.') it.uppercaseChar() else it }

        if (REFERENCE_QUERY.matches(asReference)) {
            indexOfReference(asReference)?.let { return CrSearchResult.Jump(it, asReference) }
        }

        glossary?.lookup(q)?.reference?.let { reference ->
            indexOfReference(reference)?.let { return CrSearchResult.Jump(it, reference) }
        }

        val hits = entries.mapIndexedNotNull { index, entry ->
            if (entry.text.contains(q, ignoreCase = true)) CrHit(index, entry) else null
        }
        return if (hits.isEmpty()) CrSearchResult.NoMatch else CrSearchResult.Matches(hits)
    }

    companion object {
        // A jump target: a bare chapter number ("2"), a dotted rule ("8.3.5a"),
        // or an appendix section ("A.1").
        private val REFERENCE_QUERY = Regex(REFERENCE_PATTERN)

        // Web-page markup that leaked into the published .txt files (seen in the
        // Nov 2026 Penalty Guidelines): a Markdown link around a reference,
        // `[[3.5]](https://…)`, wrapped in an HTML superscript `<sup>…</sup>`,
        // sometimes also in parentheses. Each is reduced to the documents'
        // normal inline style, `[3.5]`, which CrText already makes tappable.
        private val MARKDOWN_REFERENCE_LINK = Regex("""\[(\[[^\]\n]+])]\(https?://[^)\s]*\)""")
        private val PARENTHESIZED_SUP_REFERENCE = Regex("""\(<sup>(\[[^\]\n]+])</sup>\)""")
        private val SUP_REFERENCE = Regex("""<sup>(\[[^\]\n]+])</sup>""")

        internal fun stripWebMarkup(line: String): String = line
            .replace(MARKDOWN_REFERENCE_LINK, "$1")
            .replace(PARENTHESIZED_SUP_REFERENCE, "$1")
            .replace(SUP_REFERENCE, "$1")

        /** Parse a rules document's text; see [CrParser] for the format quirks. */
        fun parse(crText: String): CrDocument = CrDocument(CrParser(crText).parse())
    }
}
