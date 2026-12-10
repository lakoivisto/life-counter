package com.example.life_counter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The format quirks of the Nov 2026 rules .txt files, one per test. */
class CrParserTest {

    private fun parse(text: String) = CrDocument.parse(text.trimIndent()).entries

    @Test
    fun `the Sirens of Safe Harbor life-symbol typo is corrected`() {
        val entry = parse(
            "Sirens of Safe Harbor has the text \"When this is put into your graveyard from anywhere, gain 1{g}.\" The phrase",
        ).single()
        assertTrue(entry.text.contains("gain 1{h}."))
    }

    @Test
    fun `a lone Example label is joined with its paragraph`() {
        val entries = parse(
            """
            1.0.2 A restriction is a rule.
            Example:
            "They can't defend this" is a restriction.
            """,
        )
        val example = entries.last()
        assertEquals(CrStyle.EXAMPLE, example.style)
        assertEquals("Example: \"They can't defend this\" is a restriction.", example.text)
        assertEquals(2, entries.size)
    }

    @Test
    fun `the old inline Example form is still an example`() {
        val example = parse("Example: prose on one line.").single()
        assertEquals(CrStyle.EXAMPLE, example.style)
    }

    @Test
    fun `a lone Note label becomes a Note callout`() {
        val note = parse(
            """
            Note:
            A macro is not a card.
            """,
        ).single()
        assertEquals(CrStyle.CALLOUT, note.style)
        assertEquals("Note", note.label)
        assertEquals("A macro is not a card.", note.text)
    }

    @Test
    fun `items under Examples are bulleted examples until the next subheading`() {
        val entries = parse(
            """
            This infraction happens when nobody notices an error in time.
            Examples:
            The opponent defends with a card without the defense property.
            The opponent plays and resolves a card and starts searching their deck.
            Procedure and Penalty
            Warning
            Addition: Issue a Warning to the player in addition to the penalty.
            """,
        )
        val examples = entries.filter { it.bullet }
        assertEquals(2, examples.size)
        assertTrue(examples.all { it.style == CrStyle.EXAMPLE })
        val heading = entries.first { it.text == "Procedure and Penalty" }
        assertEquals(CrStyle.SUBHEADING, heading.style)
        // A short line right after a heading is a value, not another heading.
        assertEquals(CrStyle.PLAIN, entries.first { it.text == "Warning" }.style)
    }

    @Test
    fun `a website info box becomes a labelled callout`() {
        val callout = parse(
            """
            !!! info ""
                Philosophy
                In the most typical case, the player gains an advantage.
            """,
        ).single()
        assertEquals(CrStyle.CALLOUT, callout.style)
        assertEquals("Philosophy", callout.label)
        assertEquals("In the most typical case, the player gains an advantage.", callout.text)
    }

    @Test
    fun `appendix sections are numbered, grouped under an Appendix chapter, and jumpable`() {
        val doc = CrDocument.parse(
            """
            9 Special Formats
            9.1 Team Format
            Teams have three members, and each member plays one format at a time.
            A.1 Organized Play Programs
            A.2 Time Limits
            """.trimIndent(),
        )
        val appendix = doc.entries.first { it.text == "Appendix" }
        assertEquals(CrLevel.CHAPTER, appendix.level)
        assertEquals(CrLevel.SECTION, doc.entries.first { it.reference == "A.1" }.level)
        assertTrue(doc.contents.any { it.entry.reference == "A.2" })
        assertTrue(doc.search("a.1") is CrSearchResult.Jump)
        // The prose before the appendix doesn't swallow it in a peek.
        assertEquals(listOf("9.1", null), doc.ruleBlock("9.1").map { it.reference })
    }

    @Test
    fun `Preface and Glossary are chapters even without a number`() {
        val entries = parse(
            """
            Preface
            Flesh and Blood is a competitive trading card game for two players.
            Glossary
            """,
        )
        assertEquals(CrLevel.CHAPTER, entries.first().level)
        assertEquals(CrLevel.CHAPTER, entries.last().level)
    }

    @Test
    fun `star lines are bullets and double spaces collapse`() {
        val entries = parse(
            """
            * A card with a red color strip is considered red.
            Note that offers do not have to be explicit.  The rule extends to implied bribes.
            """,
        )
        assertTrue(entries[0].bullet)
        assertEquals("A card with a red color strip is considered red.", entries[0].text)
        assertFalse(entries[1].text.contains("  "))
    }

    @Test
    fun `a glossary term between definitions is a subheading, a list is not`() {
        val entries = parse(
            """
            The player who currently has priority, allowing them to play cards.[1.2]
            Affliction
            A generic aura token.[8.6.28]
            Acceptable forms of identification include the following list items here:
            Driver License
            Passport
            School ID card
            """,
        )
        assertEquals(CrStyle.SUBHEADING, entries.first { it.text == "Affliction" }.style)
        assertTrue(entries.filter { it.text in setOf("Driver License", "Passport") }.all { it.style == CrStyle.PLAIN })
    }

    @Test
    fun `a known table is rebuilt into rows, with chapter titles as group rows`() {
        val entries = parse(
            """
            2 Gameplay Infractions
            A.1 Quick Reference Table
            Infraction Name
            Recommended Penalty
            Gameplay Infractions
            Game Rules Violation
            Warning
            Missed Trigger
            Caution
            """,
        )
        val table = entries.single { it.style == CrStyle.TABLE }.table
        assertNotNull(table)
        assertEquals(listOf("Infraction Name", "Recommended Penalty"), table!!.header)
        assertEquals(
            listOf(listOf("Gameplay Infractions"), listOf("Game Rules Violation", "Warning"), listOf("Missed Trigger", "Caution")),
            table.rows,
        )
    }

    @Test
    fun `a table stops at an incomplete row and fixes joined header words`() {
        val entries = parse(
            """
            Single-Day Tournament (Teams)
            Teams
            SwissRounds
            Up to 16
            6
            17 -- 32
            7
            All play-offs are top 4
            Multi-day premier tournaments should follow the following structure.
            """,
        )
        assertEquals(CrStyle.SUBHEADING, entries.first().style)
        val table = entries.single { it.style == CrStyle.TABLE }.table!!
        assertEquals(listOf("Teams", "Swiss Rounds"), table.header)
        assertEquals(2, table.rows.size)
        assertEquals("All play-offs are top 4", entries[2].text)
    }
}
