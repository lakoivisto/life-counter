package com.example.life_counter

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The two parsed CR views shared by the reader and the card-search popup. */
internal class CrContent(val document: CrDocument, val glossary: RulesGlossary)

/** Width of the monospace reference column, shared so rules line up everywhere. */
internal val CR_REFERENCE_GUTTER = 60.dp

/**
 * Peek at a referenced rule (and its sub-rules) in a popup, without leaving
 * wherever the user was. Used both for cross-references in the CR reader and for
 * keyword links in the card-search rules text. Cross-references inside re-peek
 * (via [onPeek]); [onGoTo] — when non-null — is the only thing that navigates,
 * and its meaning is up to the caller (scroll the reader, or open the reader).
 */
@Composable
internal fun RulePeekDialog(
    document: CrDocument,
    reference: String,
    onPeek: (String) -> Unit,
    onGoTo: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val block = remember(reference, document) { document.ruleBlock(reference) }
    val onBg = MaterialTheme.colorScheme.onBackground
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = reference, fontFamily = FontFamily.Monospace) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (block.isEmpty()) {
                    Text(text = "Rule $reference not found.", color = onBg.copy(alpha = 0.6f))
                } else {
                    block.forEach { entry ->
                        Row(modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(
                                text = entry.reference.orEmpty(),
                                color = onBg.copy(alpha = 0.45f),
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(CR_REFERENCE_GUTTER),
                            )
                            if (entry.level == CrLevel.TEXT) {
                                CrTextEntry(
                                    entry = entry,
                                    color = onBg.copy(alpha = 0.9f),
                                    onReference = onPeek,
                                    isKnownReference = document::hasReference,
                                )
                            } else {
                                CrText(
                                    text = entry.text,
                                    color = onBg.copy(alpha = 0.9f),
                                    onReference = onPeek,
                                    isKnownReference = document::hasReference,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (block.isNotEmpty() && onGoTo != null) {
                TextButton(onClick = onGoTo) { Text(text = "GO TO RULE") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "CLOSE") }
        },
    )
}

/**
 * Rules text with each [x.y.z] cross-reference rendered as a tappable link —
 * but only when [isKnownReference] resolves it. References the published CR
 * cites but never defines (5.5, 4.6) stay as plain text, so there are no dead
 * links to tap.
 */
@Composable
internal fun CrText(
    text: String,
    color: Color,
    onReference: (String) -> Unit,
    isKnownReference: (String) -> Boolean,
    modifier: Modifier = Modifier,
    italic: Boolean = false,
    lineHeight: TextUnit = 21.sp,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = buildCrText(text, linkColor, onReference, isKnownReference)
    Text(
        text = annotated,
        inlineContent = FAB_SYMBOL_CONTENT,
        color = color,
        fontSize = 15.sp,
        lineHeight = lineHeight,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        modifier = modifier,
    )
}

/**
 * The Flesh and Blood symbols, written `{r}`, `{h}`, … in the rules text. Any
 * code not listed here (e.g. `{g}`) stays as text.
 */
private enum class FabSymbol(
    val code: String,
    @param:DrawableRes val drawable: Int,
    val description: String,
    // A black disc vanishes on the black background; a thin ring keeps its shape.
    val outlined: Boolean = false,
) {
    RESOURCE("r", R.drawable.fab_symbol_resource, "resource"),
    LIFE("h", R.drawable.fab_symbol_life, "life"),
    INTELLECT("i", R.drawable.fab_symbol_intellect, "intellect"),
    POWER("p", R.drawable.fab_symbol_power, "power"),
    DEFENSE("d", R.drawable.fab_symbol_defense, "defense"),
    CHI("c", R.drawable.fab_symbol_chi, "chi"),
    TAP("t", R.drawable.fab_symbol_tap, "tap", outlined = true),
    UNTAP("u", R.drawable.fab_symbol_untap, "untap"),
}

// Compose can't put an image inside a Text directly. Instead the string holds a
// placeholder (appendInlineContent below) with an id, and Text looks the id up in
// this map to draw an image the size of a letter in that spot.
private val FAB_SYMBOL_CONTENT: Map<String, InlineTextContent> =
    FabSymbol.entries.associate { symbol ->
        symbol.code to InlineTextContent(
            Placeholder(width = 1.1.em, height = 1.1.em, PlaceholderVerticalAlign.TextCenter),
        ) {
            Image(
                painter = painterResource(symbol.drawable),
                contentDescription = symbol.description,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (symbol.outlined) {
                            Modifier.border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }

// A token in CR text: either a cross-reference — a bare chapter/part number
// ("[2]"), a dotted rule ("[1.3.2a]") or an appendix section ("[A.1]") — or a
// stat symbol ("{r}"). Only refs that actually resolve are turned into links
// (see isKnownReference), so stray bracketed numbers stay plain text.
// Both braces must be escaped: the JVM (unit tests, previews) accepts a bare
// `}`, but Android's ICU regex engine rejects it and the app crashes.
private val CR_TOKEN = Regex("""\[($REFERENCE_PATTERN)]|\{([${FabSymbol.entries.joinToString("") { it.code }}])\}""")

private fun buildCrText(
    text: String,
    linkColor: Color,
    onReference: (String) -> Unit,
    isKnownReference: (String) -> Boolean,
): AnnotatedString = buildAnnotatedString {
    var index = 0
    for (match in CR_TOKEN.findAll(text)) {
        append(text.substring(index, match.range.first))
        val reference = match.groupValues[1]
        val symbol = match.groupValues[2]
        if (symbol.isNotEmpty()) {
            // alternateText is what copy/paste and accessibility see.
            appendInlineContent(id = symbol, alternateText = match.value)
        } else if (isKnownReference(reference)) {
            val link = LinkAnnotation.Clickable(
                tag = reference,
                styles = TextLinkStyles(
                    SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                ),
            ) { onReference(reference) }
            withLink(link) { append(match.value) }
        } else {
            // Dangling reference (missing from the published CR) — plain text.
            append(match.value)
        }
        index = match.range.last + 1
    }
    append(text.substring(index))
    // A short label opening the paragraph ("Upgrade:", "Step 3:", "Why this
    // matters:") is bolded so it can be scanned for. Links and symbols above keep
    // the text's length (a symbol's alternate text is its own "{r}"), so indices
    // in [text] are still valid in the built string.
    LEAD_IN.find(text)?.let { addStyle(SpanStyle(fontWeight = FontWeight.Bold), 0, it.range.last + 1) }
}

// A capitalised label of at most five words followed by a colon and a space.
private val LEAD_IN = Regex("""^[A-Z][\w'’-]*(?: [\w'’-]+){0,4}:(?= )""")

/**
 * An unnumbered line, drawn according to its [CrEntry.style]. Shared by the
 * reader and the peek popup so both present examples, callouts, lists, tables
 * the same way. [color] is the colour for ordinary text; examples are dimmer.
 */
@Composable
internal fun CrTextEntry(
    entry: CrEntry,
    color: Color,
    onReference: (String) -> Unit,
    isKnownReference: (String) -> Boolean,
    modifier: Modifier = Modifier,
    lineHeight: TextUnit = 21.sp,
) {
    // `when` on an enum must cover every case (or have an else) — add a style
    // and the compiler points here, like an exhaustive switch over a TS union.
    when (entry.style) {
        CrStyle.PLAIN, CrStyle.EXAMPLE -> {
            val isExample = entry.style == CrStyle.EXAMPLE
            val textColor = if (isExample) color.copy(alpha = color.alpha * 0.73f) else color
            if (entry.bullet) {
                // Hanging indent: the bullet gets its own column, so wrapped
                // lines start under the text, not under the bullet.
                Row(modifier = modifier) {
                    Text(text = "•", color = textColor, fontSize = 15.sp, modifier = Modifier.width(16.dp))
                    CrText(entry.text, textColor, onReference, isKnownReference, italic = isExample, lineHeight = lineHeight)
                }
            } else {
                CrText(entry.text, textColor, onReference, isKnownReference, modifier, italic = isExample, lineHeight = lineHeight)
            }
        }

        CrStyle.SUBHEADING -> Text(
            text = entry.text,
            color = color.copy(alpha = 1f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = modifier.padding(top = 10.dp),
        )

        CrStyle.CALLOUT -> {
            val accent = MaterialTheme.colorScheme.primary
            // IntrinsicSize.Min makes the Row as tall as its tallest child, so the
            // accent bar (fillMaxHeight) runs the full height of the text.
            Row(modifier = modifier.padding(vertical = 6.dp).height(IntrinsicSize.Min)) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(accent.copy(alpha = 0.7f)),
                )
                Column(modifier = Modifier.padding(start = 10.dp)) {
                    entry.label?.let { label ->
                        Text(
                            text = label.uppercase(),
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                    }
                    CrText(entry.text, color, onReference, isKnownReference)
                }
            }
        }

        CrStyle.TABLE -> entry.table?.let { CrTableView(it, color, modifier) }
    }
}

@Composable
private fun CrTableView(table: CrTable, color: Color, modifier: Modifier = Modifier) {
    val divider = color.copy(alpha = 0.15f)
    val columns = table.header.size
    // Wider columns for longer content ("Tournament Name" vs "Tier"), within
    // limits so a short column stays readable and a long one can't take over.
    val weights = remember(table) {
        (0 until columns).map { c ->
            (listOf(table.header) + table.rows.filter { it.size == columns })
                .maxOf { it[c].length }
                .coerceIn(4, 24)
                .toFloat()
        }
    }
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        TableRow(table.header, weights) { cell, cellModifier ->
            Text(cell, color = color.copy(alpha = 0.6f), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = cellModifier)
        }
        HorizontalDivider(color = divider)
        table.rows.forEach { row ->
            if (row.size == 1) {
                // A group row ("Conduct Infractions") spans the whole table.
                Text(
                    text = row.first(),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
            } else {
                TableRow(row, weights) { cell, cellModifier ->
                    Text(cell, color = color, fontSize = 14.sp, lineHeight = 19.sp, modifier = cellModifier)
                }
                HorizontalDivider(color = divider)
            }
        }
    }
}

// One sample of each text style, parsed from text in the live documents' format.
@Preview(widthDp = 380, heightDp = 900, backgroundColor = 0xFF000000, showBackground = true)
@Composable
private fun CrTextEntryPreview() {
    val doc = CrDocument.parse(
        """
        2 Gameplay Infractions
        1.12.4 A card with {r} in its cost needs resources; {p} is power, {d} defense, {h} life, {i} intellect, {c} chi, {t} tap, {u} untap.
        Example:
        "They can't defend this with equipment" is a restriction.
        Note:
        A macro is not a card, even if it is represented by an official card.
        !!! info ""
            Philosophy
            Rewinding removes any state advantage gained by the player.
        Examples:
        A player defends with a card from their arsenal.
        A player forgets to draw up to their hero's intellect.
        Procedure and Penalty
        Upgrade: If the player gained an advantage from the missed trigger, the penalty is a Warning.
        Step 3: The player with the lower Match Loss Percentage
        * A card with a red color strip is considered red.
        A.1 Quick Reference Table
        Infraction Name
        Recommended Penalty
        Gameplay Infractions
        Game Rules Violation
        Warning
        Missed Trigger
        Caution
        """.trimIndent(),
    )
    LifeCounterTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            doc.entries.filter { it.level == CrLevel.TEXT || it.level == CrLevel.RULE }.forEach { entry ->
                CrTextEntry(
                    entry = entry,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                    onReference = {},
                    isKnownReference = { false },
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

// One table row: each cell gets its column's weight, i.e. its share of the width.
@Composable
private fun TableRow(
    cells: List<String>,
    weights: List<Float>,
    cell: @Composable (String, Modifier) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        cells.forEachIndexed { c, text ->
            cell(text, Modifier.weight(weights[c]).padding(end = 8.dp))
        }
    }
}
