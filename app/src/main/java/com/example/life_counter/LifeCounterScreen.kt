package com.example.life_counter

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAP_STEP = 1
private const val HOLD_STEP = 5
private const val HOLD_REPEAT_INTERVAL_MS = 500L

// How far the +/− glyph sits in from its zone's outer edge. Purely cosmetic —
// the whole half stays tappable regardless of where its label is drawn.
// Kept small so top-aligned glyphs sit close to the panel's top edge — the
// middle bar in portrait.
private val ZONE_LABEL_INSET = 20.dp

// How a player's half is divided into its + and − tap zones, as seen by that
// player. Playtesters mostly reached for left/right, so that's the default.
// An enum constructor property (`label`) gives each option its own display
// text — like a TS string-literal union where each member can carry data.
enum class ZoneSplit(val label: String) {
    LEFT_RIGHT("Left / Right"),
    TOP_BOTTOM("Top / Bottom"),
}

@Composable
fun LifeCounterScreen(
    state: GameState,
    onLifeChange: (Player, Int) -> Unit,
    onToggleTimer: () -> Unit,
    onReset: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Whether the history overlay / reset dialog are open is pure UI state —
    // no game rule depends on it — so it lives here, not in the ViewModel.
    var showHistory by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    // When set, the rules overlay opens scrolled to this reference (from the card
    // search's "Go to rule"); null for a plain rules-button open.
    var rulesInitialRef by remember { mutableStateOf<String?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }
    // `rememberSaveable` stashes the value in the saved-instance Bundle, so it
    // survives the Activity being recreated — by a config change the manifest
    // doesn't opt out of (font size, dark mode, locale) or by Android killing
    // the backgrounded process. (Rotation is in the manifest's configChanges,
    // so it doesn't recreate the Activity — plain `remember` survives that.)
    // Enums are Serializable, so no custom Saver is needed. It still resets on
    // a full app restart — DataStore would fix that.
    var zoneSplit by rememberSaveable { mutableStateOf(ZoneSplit.LEFT_RIGHT) }

    // LocalConfiguration is a CompositionLocal — think of it like React context,
    // but supplied by the platform: it recomposes whenever the device config
    // (orientation, screen size, ...) changes, e.g. on a rotation.
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Portrait stacks the two panels top/bottom (a Column, split by
        // height). Landscape's height is short, so that same split would
        // squeeze each panel into a thin band — instead landscape uses a Row,
        // splitting the (now generous) width between the panels. The players
        // still sit at the long edges, so it's the same 0°/180° orientation
        // as portrait: each PlayerPanel always draws in its player's own
        // frame, and "left/right" means the same thing in both orientations.
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                PlayerPanel(
                    player = state.player2,
                    onAdjust = { delta -> onLifeChange(Player.TWO, delta) },
                    split = zoneSplit,
                    isLandscape = true,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .rotate(180f),
                )
                MiddleBar(
                    elapsedSeconds = state.elapsedSeconds,
                    isTimerRunning = state.isTimerRunning,
                    onToggleTimer = onToggleTimer,
                    onShowHistory = { showHistory = true },
                    onShowSearch = { showSearch = true },
                    onShowRules = { showRules = true },
                    onResetRequest = { showResetDialog = true },
                    isLandscape = true,
                    // A fixed share of the screen width: autoSize then shrinks
                    // the clock to fit, instead of the clock's natural 60sp
                    // width squeezing the player panels on small phones.
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.22f),
                )
                PlayerPanel(
                    player = state.player1,
                    onAdjust = { delta -> onLifeChange(Player.ONE, delta) },
                    split = zoneSplit,
                    isLandscape = true,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                // Opponent's half: composed upright, then rotated 180° so it
                // reads correctly for the player sitting across the table.
                // Touch input is rotated along with it.
                PlayerPanel(
                    player = state.player2,
                    onAdjust = { delta -> onLifeChange(Player.TWO, delta) },
                    split = zoneSplit,
                    isLandscape = false,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .rotate(180f),
                )
                MiddleBar(
                    elapsedSeconds = state.elapsedSeconds,
                    isTimerRunning = state.isTimerRunning,
                    onToggleTimer = onToggleTimer,
                    onShowHistory = { showHistory = true },
                    onShowSearch = { showSearch = true },
                    onShowRules = { showRules = true },
                    onResetRequest = { showResetDialog = true },
                    isLandscape = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                PlayerPanel(
                    player = state.player1,
                    onAdjust = { delta -> onLifeChange(Player.ONE, delta) },
                    split = zoneSplit,
                    isLandscape = false,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
        if (showHistory) {
            HistoryOverlay(
                history = state.history,
                startingLife = state.startingLife,
                onClose = { showHistory = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (showSearch) {
            CardSearchOverlay(
                onClose = { showSearch = false },
                // "Go to rule" from a keyword peek: close search, open the CR
                // reader scrolled to that rule.
                onOpenRule = { reference ->
                    showSearch = false
                    rulesInitialRef = reference
                    showRules = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (showRules) {
            RuleReferenceOverlay(
                onClose = {
                    showRules = false
                    rulesInitialRef = null
                },
                initialReference = rulesInitialRef,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (showResetDialog) {
            ResetDialog(
                split = zoneSplit,
                onSplitChange = { zoneSplit = it },
                onConfirm = { startingLife ->
                    showResetDialog = false
                    onReset(startingLife)
                },
                onCancel = { showResetDialog = false },
            )
        }
    }
}

@Composable
private fun ResetDialog(
    split: ZoneSplit,
    onSplitChange: (ZoneSplit) -> Unit,
    onConfirm: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel, // tap outside / back button = cancel
        title = { Text(text = "Reset game?") },
        text = {
            Column {
                Text(text = "Life totals, history and the round timer will be cleared. Choose the starting life.")
                // The button layout is a display preference, not part of the
                // reset: it applies the moment it's tapped, so players can
                // switch mid-game and dismiss the dialog without resetting.
                Text(
                    text = "+/− BUTTONS",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    // `entries` is the enum's list of values (newer, allocation-
                    // free replacement for `values()`).
                    ZoneSplit.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = option == split,
                            onClick = { onSplitChange(option) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ZoneSplit.entries.size,
                            ),
                        ) {
                            Text(text = option.label)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(40) }) {
                Text(text = "RESET TO 40")
            }
        },
        dismissButton = {
            TextButton(onClick = { onConfirm(20) }) {
                Text(text = "RESET TO 20")
            }
        },
    )
}

@Composable
private fun HistoryOverlay(
    history: List<LifeChange>,
    startingLife: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            // Swallows taps so they can't reach the +/− zones underneath;
            // indication = null turns off the ripple for this catch-all area.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            )
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "HISTORY",
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 22.sp,
            )
            TextButton(onClick = onClose) {
                Text(text = "CLOSE")
            }
        }
        HistoryTimeline(
            history = history,
            startingLife = startingLife,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// One shared timeline, read top to bottom like a paper scoresheet: the
// starting life on the first line, then each change, oldest first. Each entry
// sits in its player's column (labelled YOU / OPPONENT — clearer than P1/P2,
// which appears nowhere else), with the round time in the
// middle, so reading straight down gives the true order of events across both
// players.
@Composable
private fun HistoryTimeline(
    history: List<LifeChange>,
    startingLife: Int,
    modifier: Modifier = Modifier,
) {
    // The START line is item 0, so the newest entry is item history.size.
    val lastItem = history.size
    // Open at the bottom — the latest change is what you usually want to check.
    // initialFirstVisibleItemIndex asks for the last row at the top of the
    // viewport; the list clamps that so the end of the list sits at the bottom.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = lastItem)
    // A change can still land while the panel is open (the 1 s grouping window
    // commits it): follow it down. Keyed on size, so it runs once per new row.
    LaunchedEffect(history.size) {
        listState.animateScrollToItem(lastItem)
    }
    Column(modifier = modifier) {
        TimelineRow(
            you = { HistoryHeader("YOU") },
            time = { },
            opponent = { HistoryHeader("OPPONENT") },
        )
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            // The first line of the sheet: what both players started at.
            item {
                TimelineRow(
                    you = { HistoryTotal(startingLife) },
                    time = { HistoryTimeLabel("START") },
                    opponent = { HistoryTotal(startingLife) },
                )
            }
            items(history) { change ->
                val entry: @Composable () -> Unit = { HistoryTotal(change.resultingTotal, change.amount) }
                val empty: @Composable () -> Unit = { }
                TimelineRow(
                    // `if` is an expression in Kotlin: pick which side this entry draws on.
                    you = if (change.player == Player.ONE) entry else empty,
                    time = { HistoryTimeLabel(formatTime(change.elapsedSeconds)) },
                    opponent = if (change.player == Player.TWO) entry else empty,
                )
            }
            if (history.isEmpty()) {
                item {
                    Text(
                        text = "No life changes yet.",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                        fontSize = 16.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

// The three timeline columns. Slots (composable lambdas as parameters) are
// Compose's version of React children/render props: the row owns the layout,
// the caller decides what goes in each cell.
@Composable
private fun TimelineRow(
    you: @Composable () -> Unit,
    time: @Composable () -> Unit,
    opponent: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) { you() }
        Box(modifier = Modifier.width(72.dp), contentAlignment = Alignment.Center) { time() }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) { opponent() }
    }
}

@Composable
private fun HistoryHeader(label: String) {
    Text(
        text = label,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        fontSize = 16.sp,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun HistoryTimeLabel(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        fontSize = 15.sp,
        fontFamily = FontFamily.Monospace,
    )
}

// One cell of the sheet: the resulting total big — on paper that's the number
// you write and read — with the change that led to it small beside it, red for
// a loss and green for a gain. The START line has no change (`amount` = null).
@Composable
private fun HistoryTotal(total: Int, amount: Int? = null) {
    // The total must sit in the same spot on every line (START included), so it
    // owns the column's centre: two equal flexible spaces either side of it
    // (weight 1f each), with the change tucked into the right-hand one. Centring
    // "37 −3" as one unit would instead shift the total left by the change's width.
    // alignByBaseline keeps the small change on the big total's text line, like
    // handwriting on a ruled line.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = total.toString(),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            // Tabular digits: every digit equally wide, so 37 and 35 line up too.
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.alignByBaseline(),
        )
        Box(modifier = Modifier.weight(1f).alignByBaseline()) {
            if (amount != null) {
                Text(
                    text = formatDelta(amount),
                    color = if (amount < 0) HISTORY_LOSS else HISTORY_GAIN,
                    fontSize = 15.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

// Soft red/green: readable on OLED black without glaring.
private val HISTORY_LOSS = Color(0xFFEF7A7A)
private val HISTORY_GAIN = Color(0xFF7BD389)

@Preview(widthDp = 380, heightDp = 640)
@Composable
private fun HistoryOverlayPreview() {
    LifeCounterTheme {
        HistoryOverlay(
            history = listOf(
                LifeChange(Player.ONE, -3, 37, 42),
                LifeChange(Player.TWO, -5, 35, 95),
                LifeChange(Player.TWO, +2, 37, 101),
                LifeChange(Player.ONE, -7, 30, 160),
                LifeChange(Player.TWO, -14, 23, 214),
            ),
            startingLife = 40,
            onClose = {},
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Preview(widthDp = 380, heightDp = 400)
@Composable
private fun HistoryOverlayEmptyPreview() {
    LifeCounterTheme {
        HistoryOverlay(
            history = emptyList(),
            startingLife = 20,
            onClose = {},
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// The panel is always composed in its player's own frame of reference (the
// opponent's is turned 180° as a whole), so "left", "right" and "top" below
// mean what that player sees. In portrait "top" is the edge against the
// middle bar; in landscape (panels side by side) it's the panel's left edge,
// and top/bottom/right are all physical screen edges.
@Composable
private fun PlayerPanel(
    player: PlayerState,
    onAdjust: (Int) -> Unit,
    split: ZoneSplit,
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        // Size the text off the shorter side, so the number fits in both the
        // tall-ish portrait halves and the wide-ish landscape halves.
        // Landscape panels are narrow and tall, so the width is what limits
        // the number there — count only 80% of it, leaving room beside the
        // number for the pending delta.
        val panelSize = if (isLandscape) min(maxWidth * 0.8f, maxHeight) else min(maxWidth, maxHeight)
        val isLeftRight = split == ZoneSplit.LEFT_RIGHT
        // `weight` only exists on Row/ColumnScope, so the zones are declared
        // inside each branch. Glyphs sit at the zone's top edge (the − of
        // top/bottom at its bottom edge), clear of the big life total. In
        // portrait that top edge is the middle bar; in landscape it isn't.
        when (split) {
            ZoneSplit.LEFT_RIGHT -> Row(modifier = Modifier.fillMaxSize()) {
                AdjustZone("−", -1, onAdjust, Alignment.TopCenter, Modifier.weight(1f).fillMaxHeight())
                AdjustZone("+", +1, onAdjust, Alignment.TopCenter, Modifier.weight(1f).fillMaxHeight())
            }
            // Far half increments, near half decrements.
            ZoneSplit.TOP_BOTTOM -> Column(modifier = Modifier.fillMaxSize()) {
                AdjustZone("+", +1, onAdjust, Alignment.TopCenter, Modifier.weight(1f).fillMaxWidth())
                AdjustZone("−", -1, onAdjust, Alignment.BottomCenter, Modifier.weight(1f).fillMaxWidth())
            }
        }
        val lifeText = player.life.toString()
        val factor = when (lifeText.length) {
            1, 2 -> 0.55f
            else -> 0.45f
        }
        // A subtle line below the number for 6 and 9 to clarify orientation.
        val isAmbiguous = lifeText == "6" || lifeText == "9"

        // Where the life total's *ink* actually is. A Text's layout box is much
        // taller than its digits (the font reserves ascent/descent space), so
        // we derive tight bounds from the TextLayoutResult: digits sit on the
        // baseline with no descenders, and are ~0.71em tall. Positions come
        // from onPlaced. These are only read in drawBehind below, so when
        // they change Compose just redraws — no recomposition.
        val lifeFontSize = (panelSize.value * factor).sp
        var glyphBounds by remember { mutableStateOf<Rect?>(null) }   // in Text coords
        var textOffset by remember { mutableStateOf(Offset.Zero) }    // Text within Column
        var columnOffset by remember { mutableStateOf(Offset.Zero) }  // Column within panel
        // remember(key) starts fresh when the key changes, so a stale
        // underline rect is dropped as soon as the number stops being 6/9.
        var underlineBounds by remember(isAmbiguous) { mutableStateOf<Rect?>(null) }

        // Same idea for the pending delta ("−3"), which sits just left of the
        // number, vertically centred on the number's ink.
        val deltaFontSize = (panelSize.value * 0.14f).sp
        val hasPendingDelta = player.pendingDelta != 0
        var deltaInk by remember { mutableStateOf<Rect?>(null) }       // in delta Text coords
        var deltaOffset by remember { mutableStateOf(Offset.Zero) }    // delta Text within panel

        // Line on the seam between the + and − zones, so the two tap areas are
        // visible at arm's length with the phone flat on the table. It's drawn
        // as two segments with a gap around the number's ink. Ends that meet
        // the middle bar or the number fade out; ends at the physical screen
        // edge stay solid. The seam runs across the split, so it flips with it.
        val seamColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val glyphs = glyphBounds ?: return@drawBehind
                    var ink = glyphs.translate(columnOffset + textOffset)
                    underlineBounds?.let { ink = ink.unionWith(it.translate(columnOffset)) }
                    if (hasPendingDelta) {
                        deltaInk?.let { ink = ink.unionWith(it.translate(deltaOffset)) }
                    }
                    val gap = SEAM_GAP.toPx()
                    val fade = SEAM_FADE.toPx()
                    val stroke = SEAM_WIDTH.toPx()
                    // Fade only where a segment meets the middle bar or the
                    // number; ends at a physical screen edge stay solid.
                    val topFade = if (isLandscape) 0f else fade   // top = middle bar in portrait
                    val leftFade = if (isLandscape) fade else 0f  // left = middle bar in landscape
                    if (isLeftRight) {
                        val x = size.width / 2
                        drawSeamSegment(seamColor, Offset(x, 0f), Offset(x, ink.top - gap), stroke, topFade, fade)
                        drawSeamSegment(seamColor, Offset(x, ink.bottom + gap), Offset(x, size.height), stroke, fade, 0f)
                    } else {
                        val y = size.height / 2
                        drawSeamSegment(seamColor, Offset(0f, y), Offset(ink.left - gap, y), stroke, leftFade, fade)
                        drawSeamSegment(seamColor, Offset(ink.right + gap, y), Offset(size.width, y), stroke, fade, 0f)
                    }
                },
        )
        // The life total is centered in the panel.
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .onPlaced { columnOffset = it.positionInParent() },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = lifeText,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = lifeFontSize,
                fontWeight = FontWeight.ExtraBold,
                onTextLayout = { glyphBounds = it.digitInkBounds() },
                modifier = Modifier.onPlaced { textOffset = it.positionInParent() },
            )
            if (isAmbiguous) {
                Box(
                    modifier = Modifier
                        .offset(y = (-panelSize.value * 0.11f).dp)
                        .width(panelSize * 0.28f)
                        .height(panelSize * 0.005f)
                        .background(color = MaterialTheme.colorScheme.onBackground)
                        .onPlaced { underlineBounds = it.boundsInParent() },
                )
            }
        }

        // The pending delta, left of the life total and vertically centred on
        // it. The lambda form of offset runs in the *layout* phase, so it can
        // read the measured positions without triggering recomposition.
        // autoSize shrinks it below its normal size if "−12" won't fit in
        // deltaRoom (narrow landscape panels, three-digit totals).
        Text(
            text = formatDelta(player.pendingDelta),
            color = MaterialTheme.colorScheme.onBackground,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = deltaFontSize),
            maxLines = 1,
            onTextLayout = { deltaInk = it.digitInkBounds() },
            modifier = Modifier
                .align(Alignment.TopStart)
                // Cap the delta's width at the room left of the number's ink
                // (minus a gap on both sides). Like offset below, `layout`
                // runs in the layout phase, so reading the measured positions
                // here only re-measures — and autoSize picks its font size
                // during that measure, from these constraints.
                .layout { measurable, constraints ->
                    val number = glyphBounds
                    val capped = if (number == null) constraints else {
                        val room = columnOffset.x + textOffset.x + number.left - 2 * DELTA_GAP.toPx()
                        constraints.copy(minWidth = 0, maxWidth = room.roundToInt().coerceIn(1, constraints.maxWidth))
                    }
                    val placeable = measurable.measure(capped)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .offset {
                    val number = glyphBounds ?: return@offset IntOffset.Zero
                    val delta = deltaInk ?: return@offset IntOffset.Zero
                    // Number's ink in panel coordinates.
                    val numberInk = number.translate(columnOffset + textOffset)
                    // Delta's ink right edge sits DELTA_GAP left of the number;
                    // never closer than DELTA_GAP to the screen edge.
                    val x = (numberInk.left - DELTA_GAP.toPx() - delta.right)
                        .coerceAtLeast(DELTA_GAP.toPx() - delta.left)
                    val y = numberInk.center.y - delta.center.y
                    IntOffset(x.roundToInt(), y.roundToInt())
                }
                .onPlaced { deltaOffset = it.positionInParent() }
                .alpha(if (hasPendingDelta) 1f else 0f),
        )
    }
}

private val SEAM_WIDTH = 5.dp
private val SEAM_GAP = 12.dp   // clearance between the seam and the number's ink
private val SEAM_FADE = 24.dp  // length of a faded end
private val SEAM_MIN_LENGTH = 16.dp
private val DELTA_GAP = 12.dp  // clearance between the pending delta and the number
// Height of a digit glyph as a fraction of font size (Roboto ≈ 0.71, rounded up).
private const val DIGIT_HEIGHT_EM = 0.73f

// Tight bounds of a run of digits (and ± signs), in the Text's own coords.
// The layout box is much taller than the ink; digits sit on the baseline with
// no descenders and are DIGIT_HEIGHT_EM tall.
private fun TextLayoutResult.digitInkBounds(): Rect {
    val last = layoutInput.text.length - 1
    if (last < 0) return Rect.Zero
    // The font size actually used (autoSize may have picked a smaller one),
    // converted to px with the density the text was laid out at.
    val fontPx = with(layoutInput.density) { layoutInput.style.fontSize.toPx() }
    val baseline = firstBaseline
    return Rect(
        left = getBoundingBox(0).left,
        top = baseline - fontPx * DIGIT_HEIGHT_EM,
        right = getBoundingBox(last).right,
        bottom = baseline,
    )
}

private fun Rect.unionWith(other: Rect) = Rect(
    left = minOf(left, other.left),
    top = minOf(top, other.top),
    right = maxOf(right, other.right),
    bottom = maxOf(bottom, other.bottom),
)

// One seam segment from start to end. fadeIn/fadeOut are the lengths (px) of
// the transparent→solid ramp at each end; 0 means a solid, hard end.
private fun DrawScope.drawSeamSegment(
    color: Color,
    start: Offset,
    end: Offset,
    strokeWidth: Float,
    fadeIn: Float,
    fadeOut: Float,
) {
    val length = (end - start).getDistance()
    // Skip stubs too short to read as a line (e.g. landscape, delta showing).
    if (end.x < start.x || end.y < start.y || length < SEAM_MIN_LENGTH.toPx()) return
    // On a very short segment the two ramps would cross; squeeze them so the
    // gradient stops stay in order.
    val scale = if (fadeIn + fadeOut > length) length / (fadeIn + fadeOut) else 1f
    val brush = Brush.linearGradient(
        0f to if (fadeIn > 0f) Color.Transparent else color,
        (fadeIn * scale / length) to color,
        (1f - fadeOut * scale / length) to color,
        1f to if (fadeOut > 0f) Color.Transparent else color,
        start = start,
        end = end,
    )
    drawLine(brush, start, end, strokeWidth)
}

// Tap: ±1. Press and hold: ±5 once the long-press threshold passes, then
// ±5 again every repeat interval for as long as the finger stays down.
@Composable
private fun AdjustZone(
    label: String,
    direction: Int,
    onAdjust: (Int) -> Unit,
    contentAlignment: Alignment,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    Box(
        modifier = modifier.pointerInput(direction) {
            val holdDelayMs = viewConfiguration.longPressTimeoutMillis
            detectTapGestures(
                onTap = { onAdjust(direction * TAP_STEP) },
                // Present so that detectTapGestures does NOT also fire onTap
                // when a long hold is released; the actual work happens in the
                // repeat job below.
                onLongPress = {},
                onPress = {
                    val repeatJob = scope.launch {
                        delay(holdDelayMs)
                        while (isActive) {
                            onAdjust(direction * HOLD_STEP)
                            delay(HOLD_REPEAT_INTERVAL_MS)
                        }
                    }
                    tryAwaitRelease()
                    repeatJob.cancel()
                },
            )
        },
        contentAlignment = contentAlignment,
    ) {
        // Full-strength white and bold: playtesters kept hitting the wrong
        // zone when the glyphs were a faint grey, so they must be obvious.
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 56.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = ZONE_LABEL_INSET),
        )
    }
}

private fun formatDelta(delta: Int): String =
    if (delta < 0) "−${-delta}" else "+$delta"

@Composable
private fun MiddleBar(
    elapsedSeconds: Int,
    isTimerRunning: Boolean,
    onToggleTimer: () -> Unit,
    onShowHistory: () -> Unit,
    onShowSearch: () -> Unit,
    onShowRules: () -> Unit,
    onResetRequest: () -> Unit,
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val clockText: @Composable () -> Unit = {
        Text(
            text = formatTime(elapsedSeconds),
            color = MaterialTheme.colorScheme.onBackground
                .copy(alpha = if (isTimerRunning) 1f else 0.4f),
            // autoSize picks the largest size in [min, max] that fits the
            // width the parent allows (see the clock's padding below), so
            // big phones keep the full 60sp and small ones shrink just enough.
            autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 60.sp),
            maxLines = 1,
            fontFamily = FontFamily.Monospace,
        )
    }
    // In landscape this becomes a vertical strip between the two panels, so
    // the icon groups stack in Columns instead of Rows. Nothing is rotated:
    // the clock reads upright for the bottom player in both orientations.
    // A Box (rather than a Row/Column with SpaceBetween) lets the clock sit at
    // the true centre of the screen, independent of the icons' widths, while
    // the icons hug the edges. History + Search pair up at one edge, Reset at
    // the other.
    if (isLandscape) {
        Box(modifier = modifier.padding(vertical = 24.dp, horizontal = 4.dp)) {
            Column(
                modifier = Modifier.align(Alignment.TopCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BarIconButton(onShowHistory, Icons.AutoMirrored.Filled.List, "History")
                BarIconButton(onShowSearch, Icons.Filled.Search, "Search")
            }
            // Tap the clock to pause/resume; it dims while paused.
            TextButton(
                onClick = onToggleTimer,
                modifier = Modifier.align(Alignment.Center),
            ) { clockText() }
            // Rules reference sits with Reset on the far side of the clock.
            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BarIconButton(onShowRules, Icons.Filled.Info, "Rules")
                BarIconButton(onResetRequest, Icons.Filled.Refresh, "Reset")
            }
        }
    } else {
        Box(modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(modifier = Modifier.align(Alignment.CenterStart)) {
                BarIconButton(onShowHistory, Icons.AutoMirrored.Filled.List, "History")
                BarIconButton(onShowSearch, Icons.Filled.Search, "Search")
            }
            // Tap the clock to pause/resume; it dims while paused.
            // The horizontal padding reserves room for the two 48dp icon
            // buttons on each side, so the clock's max width is only the gap
            // between them and autoSize shrinks it instead of overlapping.
            TextButton(
                onClick = onToggleTimer,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 96.dp),
            ) { clockText() }
            // Rules reference sits just right of the clock, with Reset at the edge.
            Row(modifier = Modifier.align(Alignment.CenterEnd)) {
                BarIconButton(onShowRules, Icons.Filled.Info, "Rules")
                BarIconButton(onResetRequest, Icons.Filled.Refresh, "Reset")
            }
        }
    }
}

// Compact icon buttons keep all three actions to a fixed 48dp footprint, so
// they no longer crowd the clock out of the centre the way the text labels did.
@Composable
private fun BarIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(32.dp),
        )
    }
}

private fun formatTime(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

private fun previewGameState() = GameState(
    player1 = PlayerState(life = 9, pendingDelta = -2),
    player2 = PlayerState(life = 21),
    history = listOf(
        LifeChange(Player.ONE, -2, 18, 145),
        LifeChange(Player.TWO, +1, 21, 312),
        LifeChange(Player.ONE, -7, 11, 600),
    ),
    elapsedSeconds = 754,
    isTimerRunning = true,
)

// Multipreview annotations: an annotation class carrying several @Preview
// annotations. Putting it on a composable renders one preview per @Preview —
// a reusable "device matrix" (think of a TS decorator that expands into many).
// Sizes are in dp, so they reflect real phone *layout* sizes, not pixels.
@Preview(name = "Small phone 360x640", widthDp = 360, heightDp = 640, group = "Portrait")
@Preview(name = "Compact 360x760", widthDp = 360, heightDp = 760, group = "Portrait")
@Preview(name = "Medium 411x891", widthDp = 411, heightDp = 891, group = "Portrait")
@Preview(name = "Large 480x1040", widthDp = 480, heightDp = 1040, group = "Portrait")
@Preview(name = "Foldable inner 673x841", widthDp = 673, heightDp = 841, group = "Portrait")
@Preview(name = "Small + 1.5x font", widthDp = 360, heightDp = 640, fontScale = 1.5f, group = "Portrait")
internal annotation class PortraitPhonePreviews

// widthDp/heightDp alone do NOT set Configuration.orientation, so the app's
// landscape layout never showed. A device spec with orientation=landscape
// does (width/height are the device's portrait dimensions; it gets rotated).
@Preview(name = "Small phone 640x360", device = "spec:width=360dp,height=640dp,orientation=landscape", group = "Landscape")
@Preview(name = "Medium 891x411", device = "spec:width=411dp,height=891dp,orientation=landscape", group = "Landscape")
@Preview(name = "Large 1040x480", device = "spec:width=480dp,height=1040dp,orientation=landscape", group = "Landscape")
@Preview(name = "Small + 1.5x font", device = "spec:width=360dp,height=640dp,orientation=landscape", fontScale = 1.5f, group = "Landscape")
internal annotation class LandscapePhonePreviews

@PortraitPhonePreviews
@Composable
private fun LifeCounterScreenPreview() {
    LifeCounterTheme {
        LifeCounterScreen(
            state = previewGameState(),
            onLifeChange = { _, _ -> },
            onToggleTimer = {},
            onReset = {},
        )
    }
}

// Landscape: the orientation=landscape device specs in LandscapePhonePreviews
// make LocalConfiguration.current.orientation report ORIENTATION_LANDSCAPE,
// so this shows the real side-by-side layout without an emulator.
@LandscapePhonePreviews
@Composable
private fun LifeCounterScreenLandscapePreview() {
    LifeCounterTheme {
        LifeCounterScreen(
            state = previewGameState(),
            onLifeChange = { _, _ -> },
            onToggleTimer = {},
            onReset = {},
        )
    }
}

// Worst case for the pending delta: two-digit deltas on the smallest screens,
// next to both a narrow (8) and a wide (37) life total. `copy` makes a new
// GameState with just these fields changed — like `{ ...state, player1: ... }`.
@Preview(name = "Big deltas – small portrait", widthDp = 360, heightDp = 640, group = "Edge cases")
@Preview(name = "Big deltas – small landscape", device = "spec:width=360dp,height=640dp,orientation=landscape", group = "Edge cases")
@Composable
private fun LifeCounterScreenBigDeltaPreview() {
    LifeCounterTheme {
        LifeCounterScreen(
            state = previewGameState().copy(
                player1 = PlayerState(life = 8, pendingDelta = -12),
                player2 = PlayerState(life = 37, pendingDelta = +15),
            ),
            onLifeChange = { _, _ -> },
            onToggleTimer = {},
            onReset = {},
        )
    }
}
