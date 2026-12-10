package com.example.life_counter

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Comprehensive Rules reader. Scroll to read, jump via the table of
 * contents, and search smartly — a rule reference ("8.3.5") or a keyword ("go
 * again") jumps straight there, anything else full-text filters with matches
 * highlighted. Cross-references like [1.3.2a] in the text are tappable.
 *
 * [initialReference], when set, opens scrolled to that rule — used when the card
 * search's "Go to rule" hands off to this view.
 */
@Composable
fun RuleReferenceOverlay(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialReference: String? = null,
) {
    // Portrait-only, like the card search: long rules text reads badly sideways.
    ForcePortrait()

    val context = LocalContext.current

    // Which document is on screen (CR by default, switchable in the drawer).
    var selectedDoc by remember { mutableStateOf(RulesDoc.CR) }
    var query by remember { mutableStateOf(initialReference ?: "") }
    // Which cross-reference is being peeked in a popup, if any. Peeking keeps the
    // reading position; only "Go to rule" actually navigates.
    var peekRef by remember { mutableStateOf<String?>(null) }
    // A one-shot scroll target (used by the table of contents, whose chapters
    // share reference numbers so can't be reached by a reference query).
    var pendingScroll by remember { mutableStateOf<Int?>(null) }
    val listState = rememberLazyListState()
    // Measured height of the pinned chapter/section bar over the list.
    var pinnedHeight by remember { mutableIntStateOf(0) }
    // Measured height of the bar's chapter line. Section headings in the list get
    // exactly this much space above their text, so a heading's text sits in the
    // same pixels as the bar's section label: the handover can then be exact at
    // any font size (a fixed 18dp drifted from the label with font scaling).
    var chapterLinePx by remember { mutableIntStateOf(0) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // The selected document, parsed from cache/bundle (reloads on switch). A
    // one-time background refresh re-reads if anything newer was adopted.
    val document by produceState<CrDocument?>(initialValue = null, selectedDoc) {
        value = withContext(Dispatchers.IO) { CrProvider.document(context, selectedDoc) }
        val updated = withContext(Dispatchers.IO) { CrProvider.refreshOnce(context) }
        if (updated) {
            value = withContext(Dispatchers.IO) { CrProvider.document(context, selectedDoc) }
        }
    }
    // Keyword glossary is Comprehensive-Rules-only; it drives keyword jumps there.
    val glossary by produceState<RulesGlossary?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { CrProvider.glossary(context) }
    }

    LaunchedEffect(pendingScroll) {
        pendingScroll?.let {
            listState.scrollToItem(it)
            pendingScroll = null
        }
    }

    // Switching documents resets the view to the top with no active search, but
    // keeps the drawer open so its contents update in place for browsing.
    val onSelectDoc: (RulesDoc) -> Unit = { doc ->
        selectedDoc = doc
        query = ""
        peekRef = null
        pendingScroll = 0
    }

    // The table of contents lives in a slide-in drawer (opened by the hamburger)
    // so it doesn't crowd the header.
    ModalNavigationDrawer(
        modifier = modifier.fillMaxSize(),
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                DrawerContent(
                    selectedDoc = selectedDoc,
                    onSelectDoc = onSelectDoc,
                    contents = document?.contents ?: emptyList(),
                    onSelectSection = { index ->
                        query = ""
                        pendingScroll = index
                        scope.launch { drawerState.close() }
                    },
                    onClose = { scope.launch { drawerState.close() } },
                )
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .systemBarsPadding()
                    .padding(horizontal = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = "Contents",
                                tint = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        Text(
                            text = selectedDoc.headerLabel,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 18.sp,
                        )
                    }
                    TextButton(onClick = onClose) { Text(text = "CLOSE") }
                }

                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(text = "Search rules, or jump to e.g. 8.3.5") },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(imageVector = Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                )

                val loadedDoc = document
                if (loadedDoc == null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                    return@Column
                }

                // Keyword jumps only make sense in the CR; the other docs search
                // by reference and full text only.
                val activeGlossary = if (selectedDoc == RulesDoc.CR) glossary else null
                val result = remember(query, loadedDoc, activeGlossary) {
                    loadedDoc.search(query, activeGlossary)
                }

                LaunchedEffect(result) {
                    if (result is CrSearchResult.Jump) {
                        listState.scrollToItem(result.index)
                        // A heading needs nothing more: it lines up with the bar's
                        // label exactly. Anything else: back off by the pinned bar's height so it doesn't cover
                        // the rule. The list may have only just been (re)created (the
                        // search results list was showing), so first wait until it has
                        // actually laid out at the rule: snapshotFlow turns Compose
                        // state into a Flow, and first{} suspends until it matches.
                        if (!loadedDoc.isHeading(result.index)) {
                            snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index }
                                .first { it == result.index }
                            listState.scrollBy(-pinnedHeight.toFloat())
                        }
                    }
                }

                // The reference column is only as wide as this document's longest
                // rule number needs. TextMeasurer lays the text out without drawing
                // it, giving its real width on this device — font, display density
                // and the user's font-size setting included (Density carries the
                // font scale, so a change there re-measures).
                val textMeasurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val gutter = remember(loadedDoc, density) {
                    val widest = textMeasurer.measure(
                        text = "0".repeat(loadedDoc.longestRuleReference),
                        style = TextStyle(fontSize = REFERENCE_FONT_SIZE, fontFamily = FontFamily.Monospace),
                    ).size.width
                    with(density) { widest.toDp() } + 8.dp
                }
                val sectionTopPadding =
                    if (chapterLinePx > 0) with(density) { chapterLinePx.toDp() } else SECTION_TOP_PADDING

                when (result) {
                    is CrSearchResult.NoMatch -> Hint("No rules match “${query.trim()}”.")

                    is CrSearchResult.Matches -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(result.hits) { hit ->
                            MatchRow(
                                entry = hit.entry,
                                query = query.trim(),
                                gutter = gutter,
                                onClick = { loadedDoc.nearestReference(hit.index)?.let { query = it } },
                            )
                        }
                    }

                    // Browse and Jump both show the whole document; Jump also highlights.
                    else -> {
                        val highlight = (result as? CrSearchResult.Jump)?.reference
                        // A Box stacks children: the list first, the pinned header drawn on top.
                        // clipToBounds: the pinned bar slides up out of this box when
                        // pushed, and must not draw over the search field above.
                        Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(loadedDoc.entries) { index, entry ->
                                val underRule = loadedDoc.isUnderRule(index)
                                EntryRow(
                                    entry = entry,
                                    highlighted = entry.reference == highlight,
                                    onPeek = { peekRef = it },
                                    isKnownReference = loadedDoc::hasReference,
                                    gutter = gutter,
                                    // Text under a numbered rule lines up with the
                                    // rule's text; text under a heading uses the full width.
                                    textIndent = if (underRule) gutter else 0.dp,
                                    // Prose that isn't a side note to a rule is the main
                                    // content (most of the TRP/PPG): full brightness, roomier.
                                    isMainText = !underRule,
                                    // A paragraph right after another gets a visible gap, so
                                    // a long run reads as separate paragraphs, not one wall.
                                    followsParagraph = isParagraph(entry) &&
                                        loadedDoc.entries.getOrNull(index - 1)?.let(::isParagraph) == true,
                                    sectionTopPadding = sectionTopPadding,
                                )
                            }
                        }
                        PinnedHeadings(
                            document = loadedDoc,
                            listState = listState,
                            onSelect = { index -> scope.launch { listState.animateScrollToItem(index) } },
                            onHeightChanged = { pinnedHeight = it },
                            onChapterLineHeight = { chapterLinePx = it },
                        )
                        }
                    }
                }
            }

            // Peek popup for a tapped cross-reference. Refs inside it re-peek;
            // "Go to rule" navigates the document and closes the popup.
            document?.let { doc ->
                peekRef?.let { reference ->
                    RulePeekDialog(
                        document = doc,
                        reference = reference,
                        onPeek = { peekRef = it },
                        onGoTo = {
                            query = reference
                            peekRef = null
                        },
                        onDismiss = { peekRef = null },
                    )
                }
            }
        }
    }
}

/** Forces the hosting Activity to portrait while composed, restoring on dispose. */
@Composable
fun ForcePortrait() {
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            activity?.requestedOrientation = previous ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

// Navigation drawer: pick a document at the top, then its table of contents.
// Chapters are bold, sections indented/accented; tapping a section jumps there.
@Composable
private fun DrawerContent(
    selectedDoc: RulesDoc,
    onSelectDoc: (RulesDoc) -> Unit,
    contents: List<CrHit>,
    onSelectSection: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = "RULES", color = onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onClose) { Text(text = "CLOSE") }
        }

        // Document picker.
        RulesDoc.entries.forEach { doc ->
            val selected = doc == selectedDoc
            Text(
                text = doc.title,
                color = if (selected) MaterialTheme.colorScheme.primary else onSurface,
                fontSize = 16.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectDoc(doc) }
                    .padding(vertical = 8.dp),
            )
        }

        HorizontalDivider(
            color = onSurface.copy(alpha = 0.15f),
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Text(
            text = "CONTENTS",
            color = onSurface.copy(alpha = 0.5f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )

        if (contents.isEmpty()) {
            Text(
                text = "Loading…",
                color = onSurface.copy(alpha = 0.5f),
                fontSize = 15.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(contents) { item ->
                    val isChapter = item.entry.level == CrLevel.CHAPTER
                    Text(
                        text = if (isChapter) {
                            item.entry.text
                        } else {
                            "${item.entry.reference}  ${item.entry.text}"
                        },
                        color = if (isChapter) onSurface else MaterialTheme.colorScheme.primary,
                        fontSize = if (isChapter) 18.sp else 15.sp,
                        fontWeight = if (isChapter) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSection(item.index) }
                            .padding(
                                start = if (isChapter) 0.dp else 16.dp,
                                top = if (isChapter) 16.dp else 6.dp,
                                bottom = 6.dp,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        fontSize = 16.sp,
        modifier = Modifier.padding(vertical = 16.dp),
    )
}

// Reference numbers are monospace, so every character (digit, dot or letter) is
// the same width, and a run of "0"s as long as the longest reference measures it.
private val REFERENCE_FONT_SIZE = 12.sp

// One line of the document, styled by level. A jumped-to rule gets a highlight,
// and cross-references in its text peek in a popup.
@Composable
private fun EntryRow(
    entry: CrEntry,
    highlighted: Boolean,
    onPeek: (String) -> Unit,
    isKnownReference: (String) -> Boolean,
    gutter: Dp,
    textIndent: Dp,
    isMainText: Boolean,
    followsParagraph: Boolean,
    sectionTopPadding: Dp,
) {
    val onBg = MaterialTheme.colorScheme.onBackground
    when (entry.level) {
        CrLevel.CHAPTER -> Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                color = onBg.copy(alpha = 0.15f),
                modifier = Modifier.padding(top = 24.dp),
            )
            Text(
                text = entry.text,
                color = onBg,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
        }

        CrLevel.SECTION -> Text(
            text = "${entry.reference}  ${entry.text}",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = sectionTopPadding, bottom = 4.dp),
        )

        CrLevel.RULE -> {
            // Lettered sub-rules (1.0.2a) are nested under their parent rule —
            // a small step is enough, the letter already marks them.
            val isSubRule = entry.reference?.lastOrNull()?.isLetter() == true
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (isSubRule) 8.dp else 0.dp, top = 5.dp)
                    .highlightBackground(highlighted),
            ) {
                Text(
                    text = entry.reference.orEmpty(),
                    color = onBg.copy(alpha = 0.45f),
                    fontSize = REFERENCE_FONT_SIZE,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(gutter),
                )
                CrText(
                    text = entry.text,
                    color = onBg,
                    onReference = onPeek,
                    isKnownReference = isKnownReference,
                )
            }
        }

        CrLevel.TEXT -> CrTextEntry(
            entry = entry,
            color = onBg.copy(alpha = if (isMainText) 0.9f else 0.75f),
            onReference = onPeek,
            isKnownReference = isKnownReference,
            lineHeight = if (isMainText) 23.sp else 21.sp,
            modifier = Modifier
                .fillMaxWidth()
                // Tables always get the full width.
                .padding(
                    start = if (entry.style == CrStyle.TABLE) 0.dp else textIndent,
                    top = if (followsParagraph) 10.dp else 3.dp,
                ),
        )
    }
}

// The chapter and section you're reading in, pinned over the top of the list.
// Handovers mimic a classic sticky header:
//  - a chapter's own title fades the bar in as it scrolls away beneath it;
//  - the next section heading pushes just the section line up and out, landing
//    exactly where the old label was (the chapter line stays put);
//  - the next chapter heading pushes the whole bar out.
// Tap the bar to go back to the section start.
@Composable
private fun PinnedHeadings(
    document: CrDocument,
    listState: LazyListState,
    onSelect: (Int) -> Unit,
    onHeightChanged: (Int) -> Unit,
    onChapterLineHeight: (Int) -> Unit,
) {
    // firstVisibleItemIndex changes for every row scrolled past; derivedStateOf
    // re-runs this block each time but only recomposes when its *result* changes
    // (i.e. at a heading boundary).
    val headings by remember(document, listState) {
        derivedStateOf { document.headingsAt(listState.firstVisibleItemIndex) }
    }
    // Nothing to pin before the first chapter (top of the document).
    val chapterIndex = headings.chapter ?: return
    val onBg = MaterialTheme.colorScheme.onBackground
    val background = MaterialTheme.colorScheme.background
    // Measured, not guessed: where the section line starts inside the bar.
    var chapterLineHeight by remember { mutableIntStateOf(0) }

    // The first heading on screen below the top row. Called only from the layout
    // and draw lambdas below, so scrolling re-runs those phases, never composition.
    fun nextHeading(): Pair<LazyListItemInfo, CrLevel>? {
        val top = listState.firstVisibleItemIndex
        return listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index > top && document.isHeading(it.index) }
            ?.let { it to document.entries[it.index].level }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Whole-bar push by an arriving chapter heading.
            .layout { measurable, constraints ->
                val bar = measurable.measure(constraints)
                layout(bar.width, bar.height) {
                    val push = nextHeading()
                        ?.takeIf { (_, level) -> level == CrLevel.CHAPTER }
                        ?.let { (item, _) -> minOf(item.offset - bar.height, 0) }
                        ?: 0
                    bar.place(0, push)
                }
            }
            // While the chapter's own title row is at the top, cross-fade: the bar
            // appears as the title scrolls away under it, instead of duplicating it.
            .graphicsLayer {
                val top = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                alpha = if (top?.index == chapterIndex) {
                    val titleBottom = top.offset + top.size
                    (1f - titleBottom / size.height).coerceIn(0f, 1f)
                } else {
                    1f
                }
            }
            .onSizeChanged { onHeightChanged(it.height) }
            .clickable { onSelect(headings.section ?: chapterIndex) },
    ) {
        Text(
            text = document.entries[chapterIndex].text,
            color = onBg.copy(alpha = 0.55f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .background(background)
                .onSizeChanged {
                    chapterLineHeight = it.height
                    onChapterLineHeight(it.height)
                }
                .padding(top = 2.dp),
        )
        // The section line slides inside its own clipped slot. Only the label has
        // a background, so as it slides up the list shows through beneath it —
        // revealing the incoming heading in exactly the label's position.
        Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val label = measurable.measure(constraints)
                        layout(label.width, label.height) {
                            val push = nextHeading()
                                ?.takeIf { (_, level) -> level == CrLevel.SECTION }
                                ?.let { (item, _) ->
                                    // Where the incoming heading's text starts vs
                                    // where this label ends. The heading's top padding
                                    // *is* the chapter line height, so the label is fully
                                    // out exactly when the heading row reaches the top —
                                    // the same moment the label switches to it.
                                    val incomingText = item.offset + chapterLineHeight
                                    minOf(incomingText - (chapterLineHeight + label.height), 0)
                                }
                                ?: 0
                            label.place(0, push)
                        }
                    }
                    .background(background),
            ) {
                // Always present (empty before a chapter's first section), so the
                // bar keeps one height: no size jumps mid-scroll, and jumps can
                // rely on its measured height.
                val section = headings.section?.let { document.entries[it] }
                Text(
                    text = section?.let { "${it.reference}  ${it.text}" }.orEmpty(),
                    color = MaterialTheme.colorScheme.primary,
                    // Same as the in-list section heading, so the handover is seamless.
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HorizontalDivider(
                    color = onBg.copy(alpha = 0.15f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

// Space above a section heading in the list until the pinned bar's chapter line
// has been measured (after that, the measured height is used so they line up).
private val SECTION_TOP_PADDING = 18.dp

// An ordinary paragraph: plain unnumbered text, not a list item or heading.
private fun isParagraph(entry: CrEntry): Boolean =
    entry.level == CrLevel.TEXT && entry.style == CrStyle.PLAIN && !entry.bullet

private fun Modifier.highlightBackground(on: Boolean): Modifier =
    if (on) {
        clip(RoundedCornerShape(6.dp))
            .background(Color(0x33FFFFFF))
            .padding(horizontal = 4.dp, vertical = 2.dp)
    } else {
        this
    }

// A search hit: its reference (if any) plus its text with the query highlighted.
@Composable
private fun MatchRow(entry: CrEntry, query: String, gutter: Dp, onClick: () -> Unit) {
    val onBg = MaterialTheme.colorScheme.onBackground
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = entry.reference.orEmpty(),
            color = onBg.copy(alpha = 0.5f),
            fontSize = REFERENCE_FONT_SIZE,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(gutter),
        )
        Text(
            text = highlight(entry.text, query, MaterialTheme.colorScheme.primary),
            color = onBg,
            fontSize = 15.sp,
            lineHeight = 21.sp,
        )
    }
}

// Bold every occurrence of [query] in [text].
private fun highlight(text: String, query: String, color: Color): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(text)
    return buildAnnotatedString {
        var index = 0
        while (true) {
            val found = text.indexOf(query, index, ignoreCase = true)
            if (found < 0) {
                append(text.substring(index))
                break
            }
            append(text.substring(index, found))
            withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) {
                append(text.substring(found, found + query.length))
            }
            index = found + query.length
        }
    }
}
