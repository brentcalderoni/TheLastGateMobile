/*
 * Sheets.kt - the panels that slide in from the right: Bag, Hero (attributes
 * and skills), Chat, Map, Look, Shop (shops, graves, the depot) Notice (message of the day,
 * tutorials, books), Waypoints and Settings. Mostly the same contents and actions as the sheets in
 * web/mobile-ui.js.
 *
 * The Android port of Sheets.swift. The Gear Guide is in Guide.kt, Settings
 * (and the macro editor) in SettingsSheet.kt.
 */
package com.thelastgate.client

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.DropdownMenu
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.hypot
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** SwiftUI's .easeOut curve */
internal val sheetEaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

@Composable
fun SheetHost() {
	val m = GameModel
	val sheet = m.sheet
	val st = m.st
	// what was shown last, so the panel can slide out with its contents
	val last = remember { arrayOfNulls<Any>(2) }
	if (sheet != null && st != null) { last[0] = sheet; last[1] = st }
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
		AnimatedVisibility(
			visible = sheet != null && st != null,
			enter = slideInHorizontally(tween(180, easing = sheetEaseOut)) { it },
			exit = slideOutHorizontally(tween(180, easing = sheetEaseOut)) { it },
		) {
			val s = (sheet ?: last[0]) as? Sheet ?: return@AnimatedVisibility
			val gs = (st ?: last[1]) as? GameState ?: return@AnimatedVisibility
			Box(
				Modifier
					.fillMaxHeight()
					// the shadow to the left of the panel (radius 12, x -6)
					.drawBehind {
						val w = 18.dp.toPx()
						drawRect(
							Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)), startX = -w, endX = 0f),
							topLeft = Offset(-w, 0f), size = Size(w, size.height),
						)
					}
					.background(hex(0x100e14))	// to the screen's edges
					.drawWithContent {
						drawContent()
						drawRect(Theme.line, size = Size(1.dp.toPx(), size.height))
					}
					// touches on the panel never fall through to the map
					.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
			) {
				Column(
					Modifier
						.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
						.width(m.sheetWidth.dp)
						.fillMaxHeight()
						.padding(horizontal = 10.dp, vertical = 8.dp),
					verticalArrangement = Arrangement.spacedBy(6.dp),
				) {
					Row(
						Modifier
							.fillMaxWidth()
							// as tall as the ⋯ button (46×42, top right) and clear of it, so nothing below sits under it;
							// on a tablet held sideways, below the row of panel buttons instead
							.padding(top = if (m.wide) (PANEL_BUTTONS_HEIGHT + 6).dp else 0.dp)
							.height(42.dp)
							.padding(end = if (m.wide) 0.dp else 50.dp),
						verticalAlignment = Alignment.CenterVertically,
					) {
						Text(sheetTitle(s, gs), fontFamily = FontFamily.Serif, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
							color = Theme.accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
						Spacer(Modifier.weight(1f))
						val shape = RoundedCornerShape(8.dp)
						Text("✕", fontSize = 17.sp, color = Theme.text,
							modifier = Modifier
								.background(Theme.button, shape)
								.border(1.dp, Theme.line, shape)
								.clickable { m.toggleSheet(null) }
								.padding(horizontal = 10.dp, vertical = 5.dp))
					}
					Box(Modifier.weight(1f).fillMaxWidth()) {
						when (s) {
							Sheet.BAG -> BagSheet(gs)
							Sheet.HERO -> HeroSheet(gs)
							Sheet.CHAT -> ChatSheet()
							Sheet.MAP -> MapSheet()
							Sheet.LOOK -> LookSheet(gs.lookInfo)
							Sheet.SHOP -> gs.shopInfo?.let { if (it.kind == ShopInfo.Kind.SMITH) SmithSheet(gs, it) else ShopSheet(gs, it) }
							Sheet.NOTE -> gs.noteInfo?.let { NoteSheet(it) }
							Sheet.WPS -> gs.waypoints?.let { WaypointSheet(it) }
							Sheet.TREE -> gs.tree?.let { SkillTreeSheet(gs, it) }
							Sheet.CASINO -> gs.casino?.let { CasinoSheet(gs, it) }
							Sheet.SETTINGS -> SettingsSheet(gs)
							Sheet.GUIDE -> GuideSheet(gs)
						}
					}
				}
			}
		}
	}
}

private fun sheetTitle(s: Sheet, st: GameState): String = when (s) {
	Sheet.SHOP -> {
		val sh = st.shopInfo
		when {
			sh == null -> "Shop"
			sh.kind == ShopInfo.Kind.DEPOT && st.bank != null -> "Bank — ${sh.name}"
			sh.name.isNotEmpty() -> sh.name
			sh.kind == ShopInfo.Kind.SMITH -> "Blacksmith"
			sh.kind == ShopInfo.Kind.DEPOT -> "Depot"
			sh.kind == ShopInfo.Kind.LOOT -> "Loot"
			else -> "Shop"
		}
	}
	Sheet.BAG -> "Bag"
	Sheet.HERO -> "Character"
	Sheet.CHAT -> "Chat"
	Sheet.MAP -> "Map"
	Sheet.LOOK -> "Look"
	Sheet.NOTE -> when (st.noteInfo?.kind) {
		NoteInfo.Kind.NEW_PLAYER -> "Welcome"
		NoteInfo.Kind.TUTORIAL -> "Tutorial"
		NoteInfo.Kind.BOOK -> "Book"
		else -> "News"
	}
	Sheet.WPS -> "Waypoints"
	Sheet.TREE -> if (st.tree?.which == 2) "Contract Tree" else "Skill Tree"
	Sheet.CASINO -> "Casino"
	Sheet.SETTINGS -> "Settings"
	Sheet.GUIDE -> "Gear Guide"
}

// ---------------------------------------------------------------- small pieces the panels share

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
	Text(text.uppercase(), fontSize = 11.sp, letterSpacing = 0.6.sp, color = Theme.dim,
		modifier = modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp))
}

/** Text with the panels' usual options; minScale is SwiftUI's minimumScaleFactor. */
@Composable
internal fun PanelText(
	text: String,
	size: Float,
	modifier: Modifier = Modifier,
	color: Color = Theme.text,
	weight: FontWeight = FontWeight.Normal,
	mono: Boolean = false,
	italic: Boolean = false,
	maxLines: Int = Int.MAX_VALUE,
	minScale: Float? = null,
	align: TextAlign? = null,
	tracking: Float = 0f,
	shadow: Boolean = false,
	serif: Boolean = false,
	tabular: Boolean = false,	// SwiftUI's monospacedDigit
	minLines: Int = 1,	// room kept for this many lines (SwiftUI's lineLimit(_, reservesSpace: true))
) {
	Text(
		text,
		modifier = modifier,
		color = color,
		autoSize = minScale?.let { TextAutoSize.StepBased(minFontSize = (size * it).sp, maxFontSize = size.sp, stepSize = 0.25.sp) },
		fontSize = size.sp,
		fontWeight = weight,
		fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
		fontFamily = if (mono) FontFamily.Monospace else if (serif) FontFamily.Serif else null,
		letterSpacing = tracking.sp,
		textAlign = align,
		maxLines = maxLines,
		minLines = minLines,
		overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
		style = TextStyle(shadow = if (shadow) Shadow(Color.Black, Offset.Zero, 3f) else null,
			fontFeatureSettings = if (tabular) "tnum" else null),
	)
}

/** A tap without a pressed look (SwiftUI's onTapGesture). */
internal fun Modifier.plainTap(act: () -> Unit): Modifier = clickable(interactionSource = null, indication = null, onClick = act)

/** SwiftUI's ProgressView (a small spinner). */
@Composable
internal fun Spinner(size: Dp = 16.dp, color: Color = Theme.accent) {
	CircularProgressIndicator(Modifier.size(size), color = color, strokeWidth = 2.dp)
}

/** SwiftUI's ViewThatFits(in: .horizontal): the first option whose natural width fits, else the last. */
@Composable
internal fun ViewThatFits(modifier: Modifier = Modifier, slack: Dp = 0.dp, vararg options: @Composable () -> Unit) {
	SubcomposeLayout(modifier) { c ->
		val loose = c.copy(minWidth = 0, minHeight = 0)
		var chosen: List<androidx.compose.ui.layout.Measurable> = emptyList()
		for ((i, opt) in options.withIndex()) {
			val ms = subcompose(i, opt)
			chosen = ms
			if (i == options.lastIndex) break
			val need = ms.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
			if (need + slack.roundToPx() <= c.maxWidth) break
		}
		val ps = chosen.map { it.measure(loose) }
		val w = (ps.maxOfOrNull { it.width } ?: 0).coerceIn(c.minWidth, c.maxWidth)
		val h = (ps.maxOfOrNull { it.height } ?: 0).coerceIn(c.minHeight, c.maxHeight)
		layout(w, h) { ps.forEach { it.place(0, 0) } }
	}
}

/** A grid of fixed-size cells, the columns centered (LazyVGrid with .fixed columns). Not lazy:
 *  it sits inside the panel's scrolling column. */
@Composable
internal fun FixedGrid(count: Int, columns: Int, cell: Dp, hSpacing: Dp = 4.dp, vSpacing: Dp = 4.dp, content: @Composable (Int) -> Unit) {
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(vSpacing), horizontalAlignment = Alignment.CenterHorizontally) {
		val rows = (count + columns - 1) / columns
		for (r in 0 until rows) {
			Row(horizontalArrangement = Arrangement.spacedBy(hSpacing), verticalAlignment = Alignment.Top) {
				for (c in 0 until columns) {
					val i = r * columns + c
					Box(Modifier.width(cell), contentAlignment = Alignment.TopCenter) { if (i < count) content(i) }
				}
			}
		}
	}
}

/** A grid of equal flexible columns (LazyVGrid with .flexible columns). */
@Composable
internal fun FlexGrid(count: Int, columns: Int, hSpacing: Dp, vSpacing: Dp, modifier: Modifier = Modifier,
		      cellAlignment: Alignment = Alignment.Center, content: @Composable (Int) -> Unit) {
	Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(vSpacing)) {
		val rows = (count + columns - 1) / columns
		for (r in 0 until rows) {
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(hSpacing), verticalAlignment = Alignment.CenterVertically) {
				for (c in 0 until columns) {
					val i = r * columns + c
					Box(Modifier.weight(1f), contentAlignment = cellAlignment) { if (i < count) content(i) }
				}
			}
		}
	}
}

/** a game sprite as a picture (Sprites.image), scaled to fit without smoothing */
@Composable
private fun SpriteImage(nr: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit, colorFilter: ColorFilter? = null) {
	val img = remember(nr) { Sprites.image(nr) }
	if (img != null) Image(img, contentDescription = null, modifier = modifier, contentScale = scale, filterQuality = FilterQuality.None, colorFilter = colorFilter)
	else Box(modifier)
}

// slots fit five across the panel (narrow in portrait), at most 52pt
private fun slotSize(): Float = min(52f, max(36f, floor((GameModel.sheetWidth - 20 - 4 * 4) / 5)))
private fun slotColumns(size: Float): Int = max(5, ((GameModel.sheetWidth - 20 + 4) / (size + 4)).toInt())

// ---------------------------------------------------------------- bag

// equipment: [slot, label, column, row] (worn[] index as in the game)
internal data class EquipSlot(val slot: Int, val label: String, val col: Int, val row: Int)

internal val bagSlots = listOf(
	EquipSlot(1, "Neck", 0, 0), EquipSlot(0, "Head", 2, 0), EquipSlot(5, "Charm", 3, 0), EquipSlot(12, "Charm 2", 4, 0),
	EquipSlot(8, "Main hand", 0, 1), EquipSlot(3, "Arms", 1, 1), EquipSlot(2, "Body", 2, 1), EquipSlot(9, "Cloak", 3, 1), EquipSlot(7, "Off hand", 4, 1),
	EquipSlot(11, "Ring", 0, 2), EquipSlot(4, "Belt", 2, 2), EquipSlot(10, "Ring", 4, 2), EquipSlot(6, "Feet", 2, 3),
)

@Composable
private fun BagSheet(st: GameState) {
	val m = GameModel
	val size = slotSize()
	val columns = slotColumns(size)
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(4.dp),
	) {
		// one line if it fits, else the gold and silver to take go underneath
		ViewThatFits(Modifier.fillMaxWidth(), slack = 4.dp,
			{
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
					BagGold(st)
					Spacer(Modifier.weight(1f))
					GoldTake(st)
				}
			},
			{
				Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
					BagGold(st)
					GoldTake(st)
				}
			},
		)
		if (casinoShown(st)) {
			Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
				PanelText("🎟️ ${(st.casino?.tokens ?: 0).formatted()}", 14f, weight = FontWeight.SemiBold)
				PanelText("casino tokens", 12f, color = Theme.dim)
				Spacer(Modifier.weight(1f))
				SmallButton("🎰 Casino") { m.toggleSheet(Sheet.CASINO) }
			}
		}
		if (st.bank != null) {
			Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
				PanelText("Your characters' depots and money", 12f, color = Theme.dim, modifier = Modifier.weight(1f))
				SmallButton("🏦 Bank") { m.q(Op.BANK, BankAction.DEPOT, 0) }	// works in a bank; a hint says so elsewhere
			}
		}
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			SectionTitle("Equipment", Modifier.weight(1f))
			SmallButton("📖 Guide") { m.toggleSheet(Sheet.GUIDE) }
			SmallButton("⇄ Swap set") { m.q(Op.GEARSWAP) }
		}
		BagEquipment(st, size)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			SectionTitle(if (st.citem != 0) "Backpack — tap a slot to put down what you hold, hold to use it on an item"
				else "Backpack — tap to use, hold to look, keep holding to pick up", Modifier.weight(1f))
			SmallButton("↕ Sort") { m.sayAloud("/sort") }
		}
		FixedGrid(st.inv.size, columns, size.dp) { i -> InvSlot(st, i, size) }
		if (st.citem != 0) {
			SmallButton("🗑️ Destroy item in hand", modifier = Modifier.padding(top = 8.dp)) { confirmTrash() }
		}
	}
}

/** the way to the Casino panel, always (with no tokens yet, it's where you buy them) */
private fun casinoShown(st: GameState): Boolean = st.casino != null

@Composable
private fun BagGold(st: GameState) {
	Text("💰 ${(st.gold / 100).formatted()}G ${st.gold % 100}S", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Theme.text,
		softWrap = false, maxLines = 1)
}

/** Take gold out of the purse into your hand: how much gold and silver (any of each: 134S is 1G 34S), then Take
 *  (mobile_ui.c A_GOLD 3: the server hands over any amount up to what you have). */
@Composable
private fun GoldTake(st: GameState, taken: () -> Unit = {}) {
	val m = GameModel
	var g by remember { mutableStateOf(0) }
	var s by remember { mutableStateOf(0) }
	val amount = g * 100 + s
	Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
		PanelText("Take", 13f, color = Theme.dim)
		GoldField(g, 7, 78, "Gold to take") { g = it }
		PanelText("G", 13f, color = Theme.dim, weight = FontWeight.SemiBold)
		GoldField(s, 9, 78, "Silver to take") { s = it }
		PanelText("S", 13f, color = Theme.dim, weight = FontWeight.SemiBold)
		// the server hands nothing over while you hold something
		SmallButton("Take", primary = true, enabled = amount > 0 && amount <= st.gold && st.citem == 0) {
			m.q(Op.GOLD, 3, amount)
			taken()
		}
	}
}

@Composable
private fun GoldField(value: Int, digits: Int, width: Int, label: String, modifier: Modifier = Modifier.width(width.dp), onChange: (Int) -> Unit) {
	val shape = RoundedCornerShape(7.dp)
	val text = if (value > 0) "$value" else ""
	BasicTextField(
		value = text,
		onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(digits).toIntOrNull() ?: 0) },
		modifier = modifier
			.background(Theme.field, shape)
			.border(1.dp, Theme.line, shape)
			.padding(horizontal = 6.dp, vertical = 5.dp)
			.semantics { contentDescription = label },
		textStyle = TextStyle(fontSize = 14.sp, color = Theme.text, textAlign = TextAlign.End),
		cursorBrush = SolidColor(Theme.accent),
		singleLine = true,
		keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
		decorationBox = { inner ->
			Box(contentAlignment = Alignment.CenterEnd) {
				if (text.isEmpty()) PanelText("0", 14f, color = Theme.dim)
				inner()
			}
		},
	)
}

@Composable
private fun BagEquipment(st: GameState, size: Float) {
	val m = GameModel
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		for (row in 0 until 4) {
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				for (col in 0 until 5) {
					val s = bagSlots.firstOrNull { it.row == row && it.col == col }
					if (s != null) {
						WornSlot(st, s, size)
					} else {
						Spacer(Modifier.size(size.dp))
					}
				}
			}
		}
	}
}

/** A backpack slot: tap uses it, or with something in hand puts that here (swapping);
 *  hold: the look card, then pick it up (in hand: use the held item on it). */
@Composable
private fun InvSlot(st: GameState, i: Int, size: Float) {
	val m = GameModel
	val it = st.inv.getOrNull(i) ?: listOf(0, 0, 0)
	val sprite = it.getOrNull(0) ?: 0
	val full = sprite != 0
	val holding = st.citem != 0
	val act = { a: Int -> m.q(Op.INV, i, a) }
	BagSlot(size, sprite = sprite, stack = it.getOrNull(1) ?: 0, locked = (it.getOrNull(2) ?: 0) != 0,
		modifier = Modifier.itemPress(
			enabled = full || holding,
			tap = { act(if (holding) ItemAction.TAKE else ItemAction.USE) },
			half = if (full) ({ m.lookItem(sprite, ItemSource.Inv(i)) { act(ItemAction.LOOK) } }) else null,
			full = if (full) ({ act(if (holding) ItemAction.USE else ItemAction.TAKE) }) else null,
		))
}

/** A gear slot: tap uses it, or wears what you hold (swapping); hold: the look card,
 *  then take it off into your hand (in hand: use the held item on it). */
@Composable
private fun WornSlot(st: GameState, s: EquipSlot, size: Float) {
	val m = GameModel
	val it = st.worn.getOrNull(s.slot) ?: listOf(0, 0)
	val sprite = it.getOrNull(0) ?: 0
	val full = sprite != 0
	val holding = st.citem != 0
	val blocked = holding && (it.getOrNull(2) ?: 0) != 0	// the held item can't go here: nothing to do
	val act = { a: Int -> m.q(Op.WORN, s.slot, a) }
	BagSlot(size, sprite = sprite, stack = it.getOrNull(1) ?: 0, locked = false, label = s.label, blocked = blocked,
		modifier = Modifier.itemPress(
			enabled = (full || holding) && !blocked,
			tap = { act(if (holding) ItemAction.TAKE else ItemAction.USE) },
			half = if (full) ({ m.lookItem(sprite, ItemSource.Worn(s.slot)) { act(ItemAction.LOOK) } }) else null,
			full = if (full) ({ act(if (holding) ItemAction.USE else ItemAction.TAKE) }) else null,
		))
}

// ---------------------------------------------------------------- docked (a tablet held sideways)

const val DOCK_SLOT = 39f	// big enough to tap easily
const val DOCK_COLUMNS = 10	// as wide as fits left of the vitals
const val DOCK_ROWS = 3		// rows shown at once; the backpack's 6 scroll
/** the docked bag's width, padding included */
const val DOCK_WIDTH = DOCK_COLUMNS * DOCK_SLOT + (DOCK_COLUMNS - 1) * 4 + 16

/** the docked gear, worn[] slots by row: head, neck, body, arms, belt, feet, cloak;
 *  main hand, off hand, rings; charms */
private val gearRows = listOf(listOf(0, 1, 2, 3, 4, 6, 9), listOf(8, 7, 11, 10), listOf(5, 12))
/** a row of n docked slots, padding included */
private fun gearRowWidth(n: Int): Float = n * DOCK_SLOT + (n - 1) * 4 + 16
private const val DOCK_HEADER = 25f	// a dock box's header row

/** The backpack, always out in the top left corner (WideHUD): gold, Sort, take gold,
 *  destroy what you hold; a few rows at a time, the rest a scroll away. Tap its
 *  title to fold it away. */
@Composable
fun BagDock(st: GameState, modifier: Modifier = Modifier) {
	val m = GameModel
	var folded by remember { mutableStateOf(Prefs.p.getBoolean("bagDockPackFolded", false)) }
	var takeOpen by remember { mutableStateOf(false) }
	val shape = RoundedCornerShape(10.dp)
	Column(
		modifier
			.width(DOCK_WIDTH.dp)
			.background(Theme.chrome, shape)
			.border(1.dp, Theme.line.copy(alpha = 0.55f), shape)
			.padding(8.dp),
		verticalArrangement = Arrangement.spacedBy(6.dp),
	) {
		Row(Modifier.height(DOCK_HEADER.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
			DockFoldButton("🎒 Backpack", folded) { folded = !folded; Prefs.p.edit().putBoolean("bagDockPackFolded", folded).apply() }
			Spacer(Modifier.weight(1f))
			BagGold(st)
			if (casinoShown(st)) {
				DockButton("🎟️ ${(st.casino?.tokens ?: 0).formatted()}", Modifier.semantics { contentDescription = "Casino tokens: open the Casino" }) {
					m.toggleSheet(Sheet.CASINO)
				}
			}
			if (st.citem != 0) {	// in the header, so holding something doesn't make the bag taller
				DockButton("🗑️", Modifier.semantics { contentDescription = "Destroy item in hand" }) { confirmTrash() }
			}
			DockButton("↕ Sort") { m.sayAloud("/sort") }
			Box {
				DockButton("💰 Gold") { takeOpen = true }
				DropdownMenu(takeOpen, onDismissRequest = { takeOpen = false }, containerColor = Theme.panel) {
					Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {	// (the header has no room for a Bank button)
						GoldTake(st) { takeOpen = false }
						if (st.bank != null) SmallButton("🏦 Bank: depots and accounts") { m.q(Op.BANK, BankAction.DEPOT, 0); takeOpen = false }
					}
				}
			}
		}
		if (!folded) {
			// a few rows at a time, the rest a scroll away (no scrolling while a hold menu is open)
			Column(
				Modifier
					.height((DOCK_ROWS * (DOCK_SLOT + 4) - 4).dp)
					.verticalScroll(rememberScrollState(), enabled = m.radial == null),
			) {
				FixedGrid(st.inv.size, DOCK_COLUMNS, DOCK_SLOT.dp) { i -> InvSlot(st, i, DOCK_SLOT) }
			}
		}
	}
}

/** The gear as steps down the map's top left edge: a row of 7 under its
 *  buttons, then weapons and rings (4), then the charms (2). */
@Composable
fun GearDock(st: GameState, modifier: Modifier = Modifier) {
	val m = GameModel
	var folded by remember { mutableStateOf(Prefs.p.getBoolean("bagDockGearFolded", false)) }
	val gap = 4f
	val steps = GearSteps(if (folded) emptyList() else gearRows.map { gearRowWidth(it.size) }, DOCK_SLOT)
	Column(
		modifier
			.background(Theme.chrome, steps)
			.border(1.dp, Theme.line.copy(alpha = 0.55f), steps)
			.padding(8.dp),
		verticalArrangement = Arrangement.spacedBy(gap.dp),
	) {
		// header (25), then 6 down to the first row, like the outline expects (GearSteps)
		Row(
			Modifier.width((gearRowWidth(gearRows[0].size) - 16).dp).height(DOCK_HEADER.dp),
			horizontalArrangement = Arrangement.spacedBy(4.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			DockFoldButton("🛡️ Gear", folded) { folded = !folded; Prefs.p.edit().putBoolean("bagDockGearFolded", folded).apply() }
			Spacer(Modifier.weight(1f))
			DockButton("⇄ Swap") { m.q(Op.GEARSWAP) }
			DockButton("📖 Guide") { m.toggleSheet(Sheet.GUIDE) }
		}
		if (!folded) {
			gearRows.forEachIndexed { r, row ->
				Row(Modifier.padding(top = if (r == 0) (6 - gap).dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
					row.forEach { n -> bagSlots.firstOrNull { it.slot == n }?.let { WornSlot(st, it, DOCK_SLOT) } }
				}
			}
		}
	}
}

/** a box's title; tapping it folds the box away (and back) */
@Composable
private fun DockFoldButton(label: String, folded: Boolean, toggle: () -> Unit) {
	DockLabel(label + if (folded) " ▸" else "", on = !folded,
		modifier = Modifier.clickable(onClick = toggle).semantics { contentDescription = if (folded) "Show $label" else "Fold away $label" })
}

@Composable
private fun DockButton(label: String, modifier: Modifier = Modifier, act: () -> Unit) {
	DockLabel(label, on = false, modifier = modifier.clickable(onClick = act))
}

@Composable
private fun DockLabel(label: String, on: Boolean, modifier: Modifier = Modifier) {
	val shape = RoundedCornerShape(7.dp)
	Box(
		Modifier
			.height(DOCK_HEADER.dp)
			.background(if (on) hex(0x5b4d2a) else Theme.button, shape)
			.border(1.dp, if (on) Theme.accent else Theme.line, shape)
			.clip(shape)
			.then(modifier)
			.padding(horizontal = 8.dp),
		contentAlignment = Alignment.Center,
	) {
		Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Theme.text, maxLines = 1, softWrap = false)
	}
}

/** The docked gear box's outline: the header and first row full width, then
 *  each further row as wide as its slots (`rows`: each row's width, dp), stepping
 *  in on the right. No rows: a plain box. */
private class GearSteps(val rows: List<Float>, val slot: Float, val r: Float = 10f) : Shape {
	override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
		val d = density.density
		val rad = r * d
		if (rows.size < 2) return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(rad)))
		// where each row's part ends: header and first row (padding, header, spacing, row, half a gap), then a row each
		val ys = ArrayList<Float>()
		ys.add((8 + DOCK_HEADER + 6 + slot + 2) * d)
		for (i in 1 until rows.size) ys.add(ys.last() + (slot + 4) * d)
		ys[ys.size - 1] = size.height
		// clockwise from the top left: across, then down the right side step by step, back along the bottom
		val pts = ArrayList<Offset>()
		pts.add(Offset(0f, 0f)); pts.add(Offset(rows[0] * d, 0f))
		for (i in rows.indices) {
			pts.add(Offset(rows[i] * d, ys[i]))
			if (i + 1 < rows.size) pts.add(Offset(rows[i + 1] * d, ys[i]))
		}
		pts.add(Offset(0f, size.height))
		// each corner rounded: cut back along both edges, a curve through the corner
		val path = Path()
		val n = pts.size
		for (i in 0 until n) {
			val prev = pts[(i + n - 1) % n]; val c = pts[i]; val next = pts[(i + 1) % n]
			val a = toward(c, prev, rad); val b = toward(c, next, rad)
			if (i == 0) path.moveTo(a.x, a.y) else path.lineTo(a.x, a.y)
			path.quadraticTo(c.x, c.y, b.x, b.y)
		}
		path.close()
		return Outline.Generic(path)
	}

	/** from c toward p, by r at most (half the edge, so two corners never overlap) */
	private fun toward(c: Offset, p: Offset, r: Float): Offset {
		val len = hypot(p.x - c.x, p.y - c.y)
		if (len < 0.01f) return c
		val t = min(r, len / 2) / len
		return Offset(c.x + (p.x - c.x) * t, c.y + (p.y - c.y) * t)
	}
}

@Composable
private fun BagSlot(size: Float, sprite: Int, stack: Int, locked: Boolean, label: String? = null, blocked: Boolean = false, modifier: Modifier = Modifier) {
	val shape = RoundedCornerShape(7.dp)
	Box(
		modifier
			.size(size.dp)
			.background(if (sprite != 0) hex(0x221f28) else hex(0x15131a), shape)
			.drawWithContent {
				drawContent()
				if (blocked) {	// the held item can't be equipped here
					val i = size.dp.toPx() * 0.2f
					val e = size.dp.toPx() - i
					val c = Theme.bad.copy(alpha = 0.85f)
					val w = 3.dp.toPx()
					drawLine(c, Offset(i, i), Offset(e, e), strokeWidth = w, cap = StrokeCap.Round)
					drawLine(c, Offset(e, i), Offset(i, e), strokeWidth = w, cap = StrokeCap.Round)
				}
			}
			.border(1.dp, if (locked) Theme.bad.copy(alpha = 0.7f) else hex(0x3a3426), shape),
	) {
		if (sprite != 0) {
			SpriteView(sprite, size = (size * 0.77f).roundToInt().dp, modifier = Modifier.align(Alignment.Center))
		} else if (label != null) {
			Box(Modifier.fillMaxSize().padding(2.dp), contentAlignment = Alignment.Center) {
				PanelText(label, 9f, color = Theme.dim, align = TextAlign.Center, minScale = 0.8f)
			}
		}
		if (stack > 1) {
			PanelText("$stack", 10f, weight = FontWeight.Bold, shadow = true,
				modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 3.dp))
		}
	}
}

// ---------------------------------------------------------------- waypoints

/** The game's waypoint window: every waypoint, with its picture, lit for the
 *  ones found (listed first). Tap one to travel there; ⓘ says where it goes.
 *  Opens by itself when a waypoint is used. */
@Composable
private fun WaypointSheet(list: List<Waypoint>) {
	val m = GameModel
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(6.dp),
	) {
		PanelText("${list.count { it.known }} of ${list.size} found · tap to travel", 12f, color = Theme.dim, modifier = Modifier.fillMaxWidth())
		// the ones found first (Pentagram Quest ones are far down the game's list)
		for (w in list.filter { it.known } + list.filter { !it.known }) {
			key(w.id) {
				// a plain tap, no hold: the rows fill the panel, and a long press
				// gesture on them kept the list from scrolling
				WaypointRow(w, Modifier.plainTap { travel(w) })
			}
		}
	}
}

@Composable
private fun WaypointRow(w: Waypoint, modifier: Modifier) {
	val m = GameModel
	val shape = RoundedCornerShape(9.dp)
	Row(
		modifier
			.fillMaxWidth()
			.alpha(if (w.known) 1f else 0.6f)
			.background(hex(if (w.known) 0x1d1a22 else 0x15131a), shape)
			.border(1.dp, Theme.line.copy(alpha = if (w.known) 0.6f else 0.3f), shape)
			.padding(6.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		// the game's pictures are 70×33
		val pic = RoundedCornerShape(5.dp)
		SpriteImage(w.sprite, Modifier.size(84.dp, 40.dp).clip(pic).border(1.dp, hex(0x3a3426), pic))
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
			PanelText(if (w.known) w.name else "Unknown Location", 14f, weight = FontWeight.SemiBold,
				color = if (w.known) Theme.accent else Theme.dim, maxLines = 1, minScale = 0.8f)
			PanelText(if (w.known) w.desc.trim('"') else "Not yet found", 12f, italic = true, color = Theme.dim, maxLines = 1, minScale = 0.8f)
		}
		if (w.known) {
			// "This will send you to ..." in the chat
			Box(Modifier.size(34.dp).plainTap { m.q(Op.WPS, w.nr, 1) }, contentAlignment = Alignment.Center) {
				PanelText("ⓘ", 18f, color = Theme.dim)
			}
		}
	}
}

private fun travel(w: Waypoint) {
	val m = GameModel
	if (!w.known) {
		m.showHint("Find and use this waypoint in the world first")
		return
	}
	m.q(Op.WPS, w.nr, 0)
	Haptics.tap()
}

// ---------------------------------------------------------------- skill tree

// where the game window puts each node (engine.c sk_icon), the middle at (140, 140)
private val treeSpots = listOf(
	Offset(96f, 165f), Offset(140f, 89f), Offset(184f, 165f),
	Offset(96f, 216f), Offset(52f, 190f), Offset(52f, 140f),
	Offset(96f, 64f), Offset(140f, 38f), Offset(184f, 64f),
	Offset(228f, 140f), Offset(228f, 190f), Offset(184f, 216f),
)
private val treeMiddle = Offset(140f, 140f)
// the part of the game window the nodes are in (their centers ± a node)
private const val TREE_X = 26f
private const val TREE_Y = 12f
private const val TREE_W = 228f
private const val TREE_H = 230f
private val treeCorrupt = hex(0xb58ae6)
private val greyed = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** The game's skill tree window, drawn as a tree: the middle, the three nodes
 *  around it and three past each of those. Tap a node to read it, then
 *  allocate it (with a point) or de-allocate it (for 1000G). The class tree
 *  and the contract tree (when the character has one) are tabs. */
@Composable
private fun SkillTreeSheet(st: GameState, tree: SkillTree) {
	val m = GameModel
	var picked by remember { mutableStateOf<Pair<Int, Int>?>(null) }	// (tree, node)
	val selected = picked?.takeIf { it.first == tree.which }?.second
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		TreeHeader(st, tree)
		BoxWithConstraints(Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(TREE_W / TREE_H).align(Alignment.CenterHorizontally)) {
			val k = maxWidth.value / TREE_W	// dp per game pixel
			val node = 40f * k	// the game's nodes are about 50 apart
			fun at(p: Offset) = Offset((p.x - TREE_X) * k, (p.y - TREE_Y) * k)
			Canvas(Modifier.fillMaxSize()) {
				val px = density
				fun pt(p: Offset) = at(p) * px
				val r = node / 2 * px
				// the branches: lit where both ends are allocated, dashed where the next one can be
				for (n in 0 until 12) {
					val from = SkillTree.parent(n)
					val a = pt(if (from < 0) treeMiddle else treeSpots[from]); val b = pt(treeSpots[n])
					when {
						tree.learned(n) -> {
							drawLine(Theme.accent.copy(alpha = 0.35f), a, b, 7 * k * px)
							drawLine(Theme.accent, a, b, 2.5f * k * px)
						}
						tree.open(n) -> drawLine(Theme.accent.copy(alpha = 0.7f), a, b, 1.5f * k * px,
							pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * k * px, 3 * k * px)))
						else -> drawLine(Theme.line.copy(alpha = 0.45f), a, b, 1.5f * k * px)
					}
				}
				// the middle
				drawCircle(hex(0x1d1a22), r * 1.1f, pt(treeMiddle))
				drawCircle(Theme.accent, r * 1.1f, pt(treeMiddle), style = Stroke(2 * px))
				// the nodes: a glow and a full ring when allocated, a dashed ring when one can be
				for (n in tree.nodes) {
					val c = pt(treeSpots[n.id])
					val ready = tree.open(n.id) && tree.have > 0
					val tint = if (n.corrupted) treeCorrupt else Theme.accent
					if (n.learned) drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent), c, r * 1.5f), r * 1.5f, c)
					drawCircle(hex(if (n.learned) 0x2a2418 else 0x15131a), r, c)
					when {
						n.learned -> drawCircle(tint, r, c, style = Stroke(2.5f * px))
						ready -> drawCircle(Theme.accent.copy(alpha = 0.8f), r, c,
							style = Stroke(1.5f * px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * px, 3 * px))))
						else -> drawCircle(Theme.line.copy(alpha = 0.6f), r, c, style = Stroke(1.5f * px))
					}
					if (selected == n.id) drawCircle(Theme.text, r + 5 * px, c, style = Stroke(2 * px))
				}
			}
			val mid = at(treeMiddle); val ms = node * 1.1f
			SpriteImage(tree.center, Modifier.offset((mid.x - ms / 2).dp, (mid.y - ms / 2).dp).size(ms.dp).padding((ms * 0.12f).dp))
			for (n in tree.nodes) {
				key(n.id) {
					val c = at(treeSpots[n.id])
					val lit = n.learned || tree.open(n.id)
					Box(
						Modifier.offset((c.x - node / 2).dp, (c.y - node / 2).dp).size(node.dp).clip(CircleShape)
							.semantics { contentDescription = n.name }
							.plainTap { picked = tree.which to n.id; Haptics.select() }
							.padding((node * 0.14f).dp),
					) {
						SpriteImage(n.icon, Modifier.fillMaxSize().alpha(if (n.learned) 1f else if (lit) 0.8f else 0.4f),
							colorFilter = if (lit) null else greyed)
						if (n.corrupted) SpriteImage(7067, Modifier.fillMaxSize())
					}
				}
			}
		}
		TreeDetails(st, tree, selected)
	}
}

@Composable
private fun TreeHeader(st: GameState, tree: SkillTree) {
	val both = st.treePoints[1] > 0 && st.treePoints[3] > 0
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
		if (both) {
			TreeTab("Class", 1, tree.which == 1, st.treePoints[0])
			TreeTab("Contract", 2, tree.which == 2, st.treePoints[2])
		}
		Spacer(Modifier.weight(1f))
		Text(buildAnnotatedString {
			withStyle(SpanStyle(color = Theme.dim)) { append("Points ") }
			withStyle(SpanStyle(color = if (tree.have > 0) Theme.accent else Theme.text, fontWeight = FontWeight.Bold)) { append("${tree.have}") }
			withStyle(SpanStyle(color = Theme.dim)) { append(" / ${tree.all}") }
		}, fontSize = 14.sp)
	}
}

@Composable
private fun TreeTab(label: String, which: Int, on: Boolean, unspent: Int) {
	val shape = RoundedCornerShape(8.dp)
	Row(
		Modifier
			.background(if (on) hex(0x2c2618) else Theme.button, shape)
			.border(1.dp, if (on) Theme.accent else Theme.line, shape)
			.plainTap { if (!on) { GameModel.q(Op.TREE, which); Haptics.select() } }
			.padding(horizontal = 12.dp, vertical = 6.dp),
		horizontalArrangement = Arrangement.spacedBy(4.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		PanelText(label, 13f, weight = FontWeight.SemiBold, color = if (on) Theme.accent else Theme.dim)
		if (unspent > 0) Box(Modifier.size(6.dp).background(Theme.accent, CircleShape))
	}
}

@Composable
private fun TreeDetails(st: GameState, tree: SkillTree, selected: Int?) {
	val m = GameModel
	val n = selected?.let { tree.nodes.getOrNull(it) }
	if (n == null) {
		PanelText(if (tree.have > 0) "Tap a node to read it. Dashed rings can be allocated now." else "Tap a node to read it.",
			12f, color = Theme.dim, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
		return
	}
	val i = n.id
	val parent = SkillTree.parent(i)
	val (status, statusColor) = when {
		n.learned -> if (n.corrupted) "Corrupted · allocated" to treeCorrupt else "Allocated" to Theme.good
		!tree.open(i) -> "Allocate ${tree.nodes.getOrNull(parent)?.name ?: "the node before it"} first" to Theme.dim
		tree.have > 0 -> "Ready to allocate" to Theme.accent
		else -> "No points to spend" to Theme.dim
	}
	val shape = RoundedCornerShape(10.dp)
	Column(
		Modifier.fillMaxWidth().background(hex(0x1d1a22), shape).border(1.dp, Theme.line.copy(alpha = 0.6f), shape).padding(10.dp),
		verticalArrangement = Arrangement.spacedBy(6.dp),
	) {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			SpriteImage(n.icon, Modifier.size(28.dp))
			Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
				PanelText(n.name.ifEmpty { "…" }, 16f, weight = FontWeight.SemiBold, serif = true, color = if (n.corrupted) treeCorrupt else Theme.accent)
				PanelText(status, 12f, color = statusColor)
			}
		}
		if (n.desc.isNotEmpty()) PanelText(n.desc, 13f)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			if (n.learned) {
				SmallButton("De-allocate · 1000G", enabled = tree.removable(i) && st.gold > 100000) {
					m.menu = ContextMenu("De-allocate ${n.name} for 1000G?", listOf(
						MenuItem("↺", "De-allocate", danger = true) { m.q(Op.TREE_DO, i, TreeAction.DEALLOCATE) },
						MenuItem("↩︎", "Keep it") {},
					))
				}
			} else {
				SmallButton("Allocate", primary = true, enabled = tree.open(i) && tree.have > 0) {
					m.q(Op.TREE_DO, i, TreeAction.ALLOCATE)
					Haptics.tap(Haptics.MEDIUM)
				}
			}
			// a corruptor in hand changes the node it's used on (Server do_treeupdate)
			if (tree.which == 1 && st.citem != 0) {
				SmallButton("Use held item") { m.q(Op.TREE_DO, i, TreeAction.ALLOCATE); Haptics.tap() }
			}
		}
		if (n.learned && !tree.removable(i)) PanelText("De-allocate the nodes past it first", 11f, color = Theme.dim)
	}
}

// ---------------------------------------------------------------- casino

private data class CasinoGame(val id: Int, val name: String, val rules: String)

private val casinoGames = listOf(
	CasinoGame(1, "🎲 High Roller", "Three dice. Guess if the next roll is higher or lower; each right guess grows the pot. Cash out when you like."),
	CasinoGame(2, "🐍 Snake Eyes", "Roll two dice and add them up; a 1 ends your turn with nothing, two 1s wipe your score. First to 100 wins 5×."),
	CasinoGame(3, "🃏 Blackjack", "Get closer to 21 than the dealer (who stands on 17). A win pays 3×, a blackjack 5×."),
)
private val casinoDie = listOf("", "⚀", "⚁", "⚂", "⚃", "⚄", "⚅")
private val casinoFelt = hex(0x1a2e21)
private fun die(n: Int): String = casinoDie.getOrNull(n) ?: ""

/** The casino (Server/talk.c: casino_play ...): its games are played by talking to Yugi, the
 *  dealer, and these buttons say the words (GameModel.casino); the table is read back from what
 *  the dealer says in chat (mobile_ui.c put_casino). The move the odds favour is lit, with why. */
@Composable
private fun CasinoSheet(st: GameState, c: Casino) {
	val m = GameModel
	val cost = if (c.cost > 0) c.cost else 10
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			PanelText("🎟️ ${c.tokens.formatted()}", 15f, weight = FontWeight.SemiBold)
			PanelText("tokens", 12f, color = Theme.dim)
			Spacer(Modifier.weight(1f))
			PanelText("A game: ${cost.formatted()} tokens", 12f, color = Theme.dim)
		}
		// top to bottom, nothing above the table changes size as a game goes on, so its buttons stay put
		val tableShown = c.live || c.result != 0
		if (tableShown || c.said.isNotEmpty()) {	// with a table: two lines kept for it, said or not
			val shape = RoundedCornerShape(8.dp)
			PanelText(c.said, 13f, Modifier.fillMaxWidth()
				.background(hex(0x1d1a22), shape)
				.border(1.dp, if (c.mood == 1) Theme.good else if (c.mood == 2) Theme.bad else Theme.line, shape)
				.padding(horizontal = 10.dp, vertical = 7.dp),
				maxLines = 2, minLines = if (tableShown) 2 else 1)
		}
		if (tableShown) CasinoTable(c, cost)
		if (!c.live) CasinoGames(c, cost)
		SectionTitle("Buy tokens from Kaiba — 10G each")
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			listOf(10 to 50, 100 to 51, 1000 to 52).forEach { (n, what) ->
				SmallButton("${n.formatted()} · ${(n * 10).formatted()}G", enabled = !c.busy && st.gold >= n * 1000) { m.casino(what) }
			}
		}
	}
}

/** a move of this game: always there (so the buttons don't move), greyed out when the dealer isn't
 *  asking for it; lit when the odds favour it */
@Composable
private fun CasinoAct(c: Casino, label: String, bit: Int, what: Int) {
	SmallButton(label, primary = c.live && c.tip == bit,
		enabled = c.live && (c.acts and bit) != 0 && !c.busy) { GameModel.casino(what) }
}

@Composable
private fun CasinoTable(c: Casino, cost: Int) {
	val m = GameModel
	val shape = RoundedCornerShape(12.dp)
	Column(
		Modifier.fillMaxWidth().background(casinoFelt, shape).border(1.dp, Theme.line, shape).padding(12.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		// the game's name, and Stop in the corner (there even when it can't be pressed)
		Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
			PanelText(casinoGames.firstOrNull { it.id == c.game }?.name ?: " ", 16f, color = Theme.accent, serif = true)
			Box(Modifier.align(Alignment.CenterEnd)) {
				SmallButton("Stop", enabled = c.live && !c.busy) {
					m.menu = ContextMenu("Stop this game? Your ${cost.formatted()} tokens are lost.", listOf(
						MenuItem("✋", "Stop and lose them", danger = true) { m.casino(40) },
						MenuItem("↩︎", "Keep playing") {},
					))
				}
			}
		}
		when (c.game) {
			1 -> HighRollerTable(c)
			2 -> SnakeEyesTable(c)
			3 -> BlackjackTable(c)
		}
		// one slot, two lines kept: the tip, the dealer thinking, or how the game ended (the same height for
		// each, so the table doesn't change size when a game ends)
		Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) { if (!c.live && c.result != 0) {
			PanelText(
				when (c.result) { 1 -> "You won ${c.won.formatted()} tokens"; 3 -> "Your ${c.won.formatted()} tokens back"; else -> "No win this time" },
				15f, weight = FontWeight.Bold, align = TextAlign.Center, maxLines = 2,
				color = when (c.result) { 1 -> Theme.good; 2 -> Theme.bad; else -> Theme.text },
			)
		} else {
			PanelText(if (c.live && c.tipWhy.isNotEmpty()) "💡 " + c.tipWhy else if (c.busy) "The dealer…" else "",
				12f, color = Theme.dim, align = TextAlign.Center, maxLines = 2)
		} }
	}
}

@Composable
private fun HighRollerTable(c: Casino) {
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		if (c.roll > 0) {
			PanelText(c.dice.joinToString("") { die(it) }, 40f)
			PanelText("${c.roll}", 24f, color = Theme.accent, weight = FontWeight.Bold)
		} else PanelText("…", 40f, color = Theme.dim)
	}
	PanelText(if (c.guess != 0) "You said ${if (c.guess == 1) "higher" else "lower"} than ${c.prev}" else "", 12f, color = Theme.dim)
	Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
		PanelText("Pot", 14f)
		PanelText(c.pot.formatted(), 14f, color = Theme.accent, weight = FontWeight.Bold)
		if (c.mult > 0) PanelText("· next win ×${c.mult / 10}.${c.mult % 10}", 14f, color = Theme.dim)
	}
	Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		CasinoAct(c, "⬆ Higher", Casino.Act.HIGH, 10)
		CasinoAct(c, "⬇ Lower", Casino.Act.LOW, 11)
		CasinoAct(c, "💰 Cash out", Casino.Act.PAYOUT, 12)
	}
}

@Composable
private fun CasinoBar(label: String, v: Int) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		PanelText(label, 13f, Modifier.width(50.dp), color = Theme.dim)
		Box(Modifier.weight(1f).height(8.dp).background(Color.Black.copy(alpha = 0.4f), CircleShape)) {
			Box(Modifier.fillMaxHeight().fillMaxWidth(v.coerceIn(0, 100) / 100f).background(Theme.accent, CircleShape))
		}
		PanelText("$v", 13f, Modifier.width(34.dp), weight = FontWeight.SemiBold, align = TextAlign.End)
	}
}

@Composable
private fun SnakeEyesTable(c: Casino) {
	CasinoBar("You", c.you)
	CasinoBar("Dealer", c.dealer)
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
		PanelText(if (c.mine[0] > 0) c.mine.joinToString("") { die(it) } else "", 30f)
		PanelText("This turn", 14f)
		PanelText("${c.turn}", 14f, color = Theme.accent, weight = FontWeight.Bold)
	}
	val pairs = (0 until (c.dealerRolls.size - 1).coerceAtLeast(0) step 2).map { die(c.dealerRolls[it]) + die(c.dealerRolls[it + 1]) }
	PanelText(if (pairs.isEmpty()) "" else "Dealer rolled " + pairs.joinToString(" · "), 12f, color = Theme.dim, maxLines = 1)
	Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		CasinoAct(c, "🎲 Roll", Casino.Act.ROLL, 20)
		CasinoAct(c, "✋ End turn", Casino.Act.END, 21)
	}
}

@Composable
private fun CasinoHand(who: String, cards: List<String>, total: Int, mine: Boolean) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		PanelText(who, 13f, Modifier.width(46.dp), color = Theme.dim)
		if (cards.isEmpty()) Box(Modifier.height(42.dp), contentAlignment = Alignment.Center) { PanelText("—", 14f, color = Theme.dim) }
		Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { cards.forEach { PlayingCard(it) } }
		Spacer(Modifier.weight(1f))
		if (total > 0) PanelText("$total", 18f, color = if (mine) Theme.accent else Theme.text, weight = FontWeight.Bold)
	}
}

/** a card on the casino table: its rank ("" face down: the back) */
@Composable
private fun PlayingCard(rank: String) {
	val shape = RoundedCornerShape(5.dp)
	val cream = hex(0xf2ead6)
	Box(
		(if (rank.isEmpty()) Modifier.size(30.dp, 42.dp).background(hex(0x5b4d2a), shape).border(2.dp, cream, shape)
			else Modifier.size(30.dp, 42.dp).background(cream, shape)),
		contentAlignment = Alignment.Center,
	) {
		if (rank.isNotEmpty()) {
			PanelText(rank, 17f, color = if (rank in listOf("A", "J", "Q", "K")) hex(0x8a2020) else hex(0x1a1714), weight = FontWeight.Bold, serif = true)
		}
	}
}

@Composable
private fun BlackjackTable(c: Casino) {
	CasinoHand("Dealer", c.dealerCards, c.dealerTotal, mine = false)
	CasinoHand("You", c.yourCards, c.yourTotal, mine = true)
	Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		CasinoAct(c, "Hit", Casino.Act.HIT, 30)
		CasinoAct(c, "Stand", Casino.Act.STAND, 31)
		CasinoAct(c, "Double down", Casino.Act.DOUBLE, 32)
	}
}

@Composable
private fun CasinoGames(c: Casino, cost: Int) {
	val m = GameModel
	Column {
		SectionTitle(if (c.result != 0) "Play again" else "Games — stand by Yugi, the dealer")
		casinoGames.forEach { g ->
			Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
					PanelText(g.name, 14f, weight = FontWeight.SemiBold)
					PanelText(g.rules, 12f, color = Theme.dim)
				}
				SmallButton("Play", primary = c.result != 0 && c.game == g.id, enabled = !c.busy && c.tokens >= cost) { m.casino(g.id) }
			}
			Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.line.copy(alpha = 0.4f)))
		}
		if (c.tokens < cost) {
			PanelText("You need ${cost.formatted()} tokens a game (30 at a new moon, 40 at a full moon; the prizes grow with it).",
				12f, Modifier.padding(top = 6.dp), color = Theme.dim)
		}
	}
}

// ---------------------------------------------------------------- notices

/** The game's notice window: the message of the day, the new player notice
 *  (with its offer of the tutorial), the tutorials (three pages with a
 *  picture each) and books (three pages). Opens by itself. */
@Composable
private fun NoteSheet(n: NoteInfo) {
	Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		key("${n.kind}${n.nr}-${n.page}") {	// a new page starts at the top
			Column(
				Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(8.dp),
			) {
				if (n.kind == NoteInfo.Kind.TUTORIAL) {
					val img = remember(n.image) { Sprites.image(n.image) }
					if (img != null) {
						val shape = RoundedCornerShape(8.dp)
						Image(img, contentDescription = null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None,
							modifier = Modifier.fillMaxWidth().aspectRatio(img.width.toFloat() / max(1, img.height))
								.clip(shape).border(1.dp, hex(0x3a3426), shape))
					}
					PanelText(noteParagraphs(n), 15f)
				} else {
					// the game wraps these to its window: keep its lines and colors, like the chat
					SelectionContainer {
						Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
							for (l in n.lines) {
								PanelText(l.second.ifEmpty { " " }, 13f, mono = true, color = Theme.logColor(l.first), modifier = Modifier.fillMaxWidth())
							}
						}
					}
				}
			}
		}
		NoteButtons(n)
	}
}

// the tutorial's short lines as paragraphs (blank lines separate them)
private fun noteParagraphs(n: NoteInfo): String {
	val out = ArrayList<String>()
	var cur = ArrayList<String>()
	for (l in n.lines) {
		val t = l.second.trim(' ', '\t')
		if (t.isEmpty()) { if (cur.isNotEmpty()) { out.add(cur.joinToString(" ")); cur = ArrayList() } }
		else cur.add(t)
	}
	if (cur.isNotEmpty()) out.add(cur.joinToString(" "))
	return out.joinToString("\n\n")
}

private fun notePress(b: Int) {
	GameModel.q(Op.NOTE, b)
	Haptics.tap()
}

@Composable
private fun NoteButtons(n: NoteInfo) {
	when (n.kind) {
		NoteInfo.Kind.MOTD ->
			Row(Modifier.fillMaxWidth()) { Spacer(Modifier.weight(1f)); SmallButton("OK", primary = true) { notePress(NoteButton.OK) } }
		NoteInfo.Kind.NEW_PLAYER ->
			Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
					SmallButton("📖 Tutorial", primary = true) { notePress(NoteButton.TUTORIAL) }
					Spacer(Modifier.weight(1f))
					SmallButton("Skip tutorials") { notePress(NoteButton.OK) }
				}
				PanelText("The tutorials describe the computer version's mouse controls. On touch: tap the ground to walk, and hold anything (the ground, someone, an item) for its choices.",
					11f, color = Theme.dim)
			}
		NoteInfo.Kind.TUTORIAL, NoteInfo.Kind.BOOK -> {
			val last = n.page >= n.pages
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				SmallButton("‹ Back", enabled = n.page > 1) { notePress(NoteButton.PREVIOUS) }
				Spacer(Modifier.weight(1f))
				PanelText("${n.page} / ${n.pages}", 12f, color = Theme.dim)
				Spacer(Modifier.weight(1f))
				if (last) {
					SmallButton(if (n.kind == NoteInfo.Kind.TUTORIAL) "Done" else "Close", primary = true) { notePress(NoteButton.CLOSE) }
				} else {
					SmallButton("Next ›", primary = true) { notePress(NoteButton.NEXT) }
				}
			}
		}
	}
}

// ---------------------------------------------------------------- shop, grave, depot

/** The game's shop window, natively: a merchant (buy, sell), a grave (take),
 *  or the depot (take, put away; eight pages). Opens by itself when the game
 *  opens the window and closes with it. */
@Composable
private fun ShopSheet(st: GameState, sh: ShopInfo) {
	val m = GameModel
	val size = slotSize()
	val columns = slotColumns(size)
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(6.dp),
	) {
		ShopHeader(st, sh)
		when (sh.kind) {
			ShopInfo.Kind.DEPOT -> {
				st.bank?.let { BankView(st, it) }
				ShopDepot(st, sh, size, columns)
			}
			ShopInfo.Kind.SHOP, ShopInfo.Kind.LOOT -> ShopWares(st, sh, size, columns)
			ShopInfo.Kind.SMITH -> {}	// SmithSheet
		}
		if (sh.kind != ShopInfo.Kind.LOOT) ShopBackpack(st, sh, size, columns)
	}
}

// who you're dealing with, and what you can spend
@Composable
private fun ShopHeader(st: GameState, sh: ShopInfo) {
	val m = GameModel
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
		if (sh.sprite != 0) {
			val shape = RoundedCornerShape(8.dp)
			Box(Modifier.size(46.dp).background(hex(0x15131a), shape).border(1.dp, hex(0x3a3426), shape), contentAlignment = Alignment.Center) {
				SpriteView(sh.sprite, size = 40.dp)
			}
		}
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
			when (sh.kind) {
				ShopInfo.Kind.SHOP -> {
					PanelText("Your " + listOf("money", "Stronghold points", "tokens", "contract points", "unspent exp")[sh.cur.coerceIn(0, 4)],
						11f, color = Theme.dim)
					PanelText((if (sh.cur == 0) "💰 " else "") + sh.price(sh.have), 14f, weight = FontWeight.SemiBold)
				}
				ShopInfo.Kind.LOOT ->
					PanelText(if (sh.items.any { (it.getOrNull(0) ?: 0) != 0 }) "Tap to take · hold to look" else "Nothing left to take",
						13f, color = Theme.dim)
				ShopInfo.Kind.DEPOT ->
					PanelText("${sh.pages.sum()} items stored", 13f, color = Theme.dim)
				ShopInfo.Kind.SMITH -> {}
			}
		}
		val b = st.bank
		if (sh.kind == ShopInfo.Kind.DEPOT && b?.account != null) SmallButton("↕ Sort") {
			m.q(Op.BANK, BankAction.SORT, b.cur)
			m.showHint("↕ Depot sorted, each page by itself")
		}
	}
}

// -------- shop and grave

@Composable
private fun ShopWares(st: GameState, sh: ShopInfo, size: Float, columns: Int) {
	val m = GameModel
	val list = sh.items.withIndex().filter { (it.value.getOrNull(0) ?: 0) != 0 }
	Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
		if (sh.kind == ShopInfo.Kind.SHOP && st.citem != 0 && !st.bulkSell.on) {
			ShopSellHeld(st, sh)
		}
		SectionTitle(if (sh.kind == ShopInfo.Kind.LOOT) "Loot" else "For sale — tap to buy, hold to look")
		if (list.isEmpty()) {
			PanelText(if (sh.kind == ShopInfo.Kind.LOOT) "Empty." else "Nothing for sale.", 13f, color = Theme.dim)
		} else {
			FixedGrid(list.size, columns, size.dp, vSpacing = 6.dp) { n ->
				val (i, it) = list[n]
				val pr = it.getOrNull(1) ?: 0
				Column(
					// tap: buy / take; hold: the look card (Buy ten on it)
					Modifier.itemPress(tap = { shopTake(st, sh, i) },
						half = { m.lookItem(it.getOrNull(0) ?: 0, ItemSource.Ware(i)) { m.q(Op.SHOP, i, ShopAction.LOOK) } }),
					verticalArrangement = Arrangement.spacedBy(1.dp),
					horizontalAlignment = Alignment.CenterHorizontally,
				) {
					ItemTile(it.getOrNull(0) ?: 0, size, flags = it.getOrNull(2) ?: 0, catalyst = it.getOrNull(3) ?: 0)
					if (sh.kind == ShopInfo.Kind.SHOP && pr > 0) {
						PanelText(sh.price(pr, short = true), 9f, weight = FontWeight.SemiBold,
							color = if (pr <= sh.have) Theme.accent else Theme.bad, maxLines = 1, minScale = 0.6f,
							align = TextAlign.Center, modifier = Modifier.width(size.dp))
					}
				}
			}
		}
	}
}

// holding something in a shop: what the shop pays for it
@Composable
private fun ShopSellHeld(st: GameState, sh: ShopInfo) {
	val m = GameModel
	val shape = RoundedCornerShape(9.dp)
	Row(
		Modifier
			.fillMaxWidth()
			.background(hex(0x1d1a22), shape)
			.border(1.dp, Theme.line.copy(alpha = 0.6f), shape)
			.padding(8.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		SpriteView(st.citem, size = 30.dp)
		if (sh.sell > 0) {
			Text(buildAnnotatedString {
				append("Sell for ")
				withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Theme.accent)) { append(sh.price(sh.sell)) }
			}, fontSize = 13.sp, color = Theme.text, modifier = Modifier.weight(1f))
		} else {
			PanelText("The shop won't pay for this", 13f, color = Theme.dim, modifier = Modifier.weight(1f))
		}
		SmallButton("💰 Sell", primary = true, enabled = sh.sell > 0) {
			m.q(Op.SHOP, 0, ShopAction.TAKE)	// a click on the shop with something in hand sells it
			Haptics.tap()
		}
	}
}

private fun shopTake(st: GameState, sh: ShopInfo, i: Int) {
	val m = GameModel
	if (sh.kind == ShopInfo.Kind.SHOP && st.bulkSell.on) {
		m.showHint("Selling: wait until it's done, or stop it")
		return
	}
	if (sh.kind == ShopInfo.Kind.SHOP && st.citem != 0) {
		m.showHint("Sell or put away what you hold first")
		return
	}
	m.q(Op.SHOP, i, ShopAction.TAKE)
}

// -------- the bank

/** Above the depot (mobile_ui.c bank_do): your characters, tap one to open its depot, and the
 *  open one's account: deposit from and withdraw to the money you carry. */
@Composable
private fun BankView(st: GameState, b: Bank) {
	val m = GameModel
	Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			SectionTitle("Characters", Modifier.weight(1f))
			SmallButton("↻", enabled = !b.loading, modifier = Modifier.semantics { contentDescription = "Read the characters and balances again" }) {
				m.q(Op.BANK, BankAction.REFRESH)
			}
		}
		Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
			b.accounts.forEachIndexed { i, a -> BankChip(b, i, a) }
		}
		b.account?.let { a ->
			if (a.oneWay) PanelText("⚠️ ${a.name} is out of your season: what you put here can't be taken back.", 12f, color = hex(0xffae5c))
			BankMoney(st, b, a)
		}
	}
}

@Composable
private fun BankChip(b: Bank, i: Int, a: Bank.Account) {
	val m = GameModel
	val shape = RoundedCornerShape(8.dp)
	val on = i == b.cur
	val going = i == b.going
	Column(
		Modifier
			.alpha(if (going) 0.7f else 1f)
			.background(if (on) hex(0x5b4d2a) else Theme.button, shape)
			.border(1.dp, if (on || going) Theme.accent else Theme.line, shape)
			.clickable { m.q(Op.BANK, BankAction.DEPOT, i); Haptics.tap() }
			.padding(horizontal = 10.dp, vertical = 6.dp),
		verticalArrangement = Arrangement.spacedBy(1.dp),
	) {
		PanelText(a.name + if (i == 0) " (you)" else "", 13f, weight = FontWeight.SemiBold, maxLines = 1)
		PanelText(if (a.balance >= 0) "💰 " + Bank.coins(a.balance) else if (b.loading) "…" else "Balance not known", 10f,
			color = if (on) Theme.text else Theme.dim, maxLines = 1, tabular = true)
	}
}

@Composable
private fun BankMoney(st: GameState, b: Bank, a: Bank.Account) {
	val shape = RoundedCornerShape(9.dp)
	val focus = LocalFocusManager.current
	var g by remember { mutableStateOf(0) }
	var s by remember { mutableStateOf(0) }
	val amount = g * 100 + s
	val button: @Composable (String, Int, Int, Boolean, Modifier) -> Unit = { label, what, v, ok, mod ->
		BankButton(label, enabled = !b.busy && b.going < 0 && ok && v > 0, modifier = mod) {
			GameModel.q(Op.BANK, what, b.cur, v)
			g = 0; s = 0
			focus.clearFocus()
			Haptics.tap()
		}
	}
	Column(
		Modifier
			.fillMaxWidth()
			.background(hex(0x1d1a22), shape)
			.border(1.dp, Theme.line.copy(alpha = 0.6f), shape)
			.padding(8.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
				PanelText("${a.name}'s account", 11f, color = Theme.dim)
				PanelText(if (a.balance >= 0) Bank.coins(a.balance) else "…", 15f, weight = FontWeight.SemiBold, tabular = true)
			}
			Column(verticalArrangement = Arrangement.spacedBy(1.dp), horizontalAlignment = Alignment.End) {
				PanelText("With you", 11f, color = Theme.dim)
				PanelText(Bank.coins(st.gold), 15f, weight = FontWeight.SemiBold, tabular = true)
			}
		}
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			GoldField(g, 7, 78, "Gold to move", Modifier.weight(1f)) { g = it }
			PanelText("G", 13f, color = Theme.dim, weight = FontWeight.SemiBold)
			GoldField(s, 9, 78, "Silver to move", Modifier.weight(1f)) { s = it }
			PanelText("S", 13f, color = Theme.dim, weight = FontWeight.SemiBold)
		}
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			button("⬇ Deposit", BankAction.DEPOSIT, amount, amount <= st.gold, Modifier.weight(1f))
			button("⬆ Withdraw", BankAction.WITHDRAW, amount, a.balance < 0 || amount <= a.balance, Modifier.weight(1f))
		}
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			button("Deposit all", BankAction.DEPOSIT, st.gold, true, Modifier.weight(1f))
			button("Withdraw all", BankAction.WITHDRAW, max(0, a.balance), true, Modifier.weight(1f))
		}
	}
}

@Composable
private fun BankButton(label: String, enabled: Boolean, modifier: Modifier, act: () -> Unit) {
	val shape = RoundedCornerShape(8.dp)
	Box(
		modifier
			.alpha(if (enabled) 1f else 0.45f)
			.background(Theme.button, shape)
			.border(1.dp, Theme.line, shape)
			.clickable(enabled = enabled, onClick = act)
			.padding(vertical = 7.dp),
		contentAlignment = Alignment.Center,
	) { PanelText(label, 13f, weight = FontWeight.SemiBold, maxLines = 1) }
}

// -------- depot

@Composable
private fun ShopDepot(st: GameState, sh: ShopInfo, size: Float, columns: Int) {
	val m = GameModel
	Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
		SectionTitle("Depot" + (st.bank?.account?.let { " — ${it.name}" } ?: ""))
		// pages 1-8, with how many items each holds
		FlexGrid(8, 4, 4.dp, 4.dp) { p ->
			val on = p == sh.page
			val shape = RoundedCornerShape(7.dp)
			Column(
				Modifier
					.fillMaxWidth()
					.background(if (on) hex(0x5b4d2a) else Theme.button, shape)
					.border(1.dp, if (on) Theme.accent else Theme.line, shape)
					.clickable { m.q(Op.DEPOT_PAGE, p) }
					.padding(vertical = 4.dp),
				horizontalAlignment = Alignment.CenterHorizontally,
			) {
				PanelText("Page ${p + 1}", 12f, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
				PanelText("${sh.pages.getOrNull(p) ?: 0}/64", 9f, color = if (on) Theme.text else Theme.dim)
			}
		}
		SectionTitle(if (st.citem != 0) "Tap a slot to put away what you hold" else "Tap to take · hold to look")
		FixedGrid(sh.items.size, columns, size.dp) { i ->
			val it = sh.items[i]
			val full = (it.getOrNull(0) ?: 0) != 0
			ItemTile(it.getOrNull(0) ?: 0, size, stack = it.getOrNull(1) ?: 0, flags = it.getOrNull(2) ?: 0, catalyst = it.getOrNull(3) ?: 0,
				// tap: take it, or put away what you hold; hold: the look card
				modifier = Modifier.itemPress(
					enabled = full || st.citem != 0,
					tap = { m.q(Op.DEPOT, i, 0) },
					half = if (full) ({ m.lookItem(it.getOrNull(0) ?: 0, ItemSource.Depot(i)) { m.q(Op.DEPOT, i, 1) } }) else null,
				))
		}
	}
}

// -------- your backpack: sell / put away

@Composable
private fun ShopBackpack(st: GameState, sh: ShopInfo, size: Float, columns: Int) {
	val m = GameModel
	var pickOn by remember(sh.name) { mutableStateOf(false) }	// ticking items for a bulk sale
	var picks by remember(sh.name) { mutableStateOf(mapOf<Int, Int>()) }	// the ticked backpack slots, and the sprite each held then
	// the bulk sale: Stronghold points too (the Tactician takes his wares back); the other points shops buy nothing
	val canBulk = sh.kind == ShopInfo.Kind.SHOP && sh.cur <= 1
	val selling = sh.kind == ShopInfo.Kind.SHOP && st.bulkSell.on
	val picking = pickOn && canBulk && !selling && st.citem == 0
	Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			SectionTitle(if (selling) "Backpack"
				else if (picking) "Backpack — tap what you want to sell, hold to look"
				else if (st.citem != 0) "Backpack — tap a slot to put down what you hold"
				else if (sh.kind == ShopInfo.Kind.DEPOT) "Backpack — tap to put away, hold to look" else "Backpack — tap to see the price, hold to look (sell from there)",
				Modifier.weight(1f))
			if (canBulk && !selling) SmallButton("✓", primary = picking) {
				if (!picking && st.citem != 0) m.showHint("Put away what you hold first")
				else {
					pickOn = !picking; picks = emptyMap()
					Haptics.tap()
				}
			}
		}
		if (selling || picking) {
			// the ticked slots that still hold what was ticked
			ShopBulkBar(st, selling, picks.filter { (i, sprite) -> (st.inv.getOrNull(i)?.getOrNull(0) ?: 0) == sprite }.keys) {
				pickOn = false; picks = emptyMap()
			}
		}
		FixedGrid(st.inv.size, columns, size.dp) { i ->
			val it = st.inv[i]
			val sprite = it.getOrNull(0) ?: 0
			val full = sprite != 0
			val holding = st.citem != 0
			ItemTile(sprite, size, stack = it.getOrNull(1) ?: 0, locked = (it.getOrNull(2) ?: 0) != 0,
				// hold: the look card (Sell / Store on it), then pick it up (in hand: use the held item on it)
				modifier = Modifier.itemPress(
					enabled = (full || holding) && !selling,
					tap = {
						if (picking) { picks = if (picks[i] == sprite) picks - i else picks + (i to sprite); Haptics.tap() }
						else if (holding) m.q(Op.INV, i, ItemAction.TAKE)	// put it (back) here
						else if (sh.kind == ShopInfo.Kind.DEPOT) m.q(Op.QSHOP, i)	// straight into the depot
						else m.q(Op.INV, i, ItemAction.TAKE)	// in hand: the shop names its price
					},
					half = if (full) ({ m.lookItem(sprite, ItemSource.ShopInv(i)) { m.q(Op.INV, i, ItemAction.LOOK) } }) else null,
					full = if (full && !picking) ({ m.q(Op.INV, i, if (holding) ItemAction.USE else ItemAction.TAKE) }) else null,
				))
			if (picking && full && picks[i] == sprite) ShopTick(size)
		}
	}
}

// a ticked item
@Composable
private fun ShopTick(size: Float) {
	val shape = RoundedCornerShape(7.dp)
	Box(Modifier.size(size.dp).background(Theme.accent.copy(alpha = 0.18f), shape).border(2.dp, Theme.accent, shape)) {
		Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(16.dp).background(Theme.accent, CircleShape), contentAlignment = Alignment.Center) {
			PanelText("✓", 11f, weight = FontWeight.Bold, color = Color.Black)
		}
	}
}

// how many are ticked and Sell; while it sells, how far it is and Stop
@Composable
private fun ShopBulkBar(st: GameState, selling: Boolean, picked: Set<Int>, done: () -> Unit) {
	val m = GameModel
	val shape = RoundedCornerShape(9.dp)
	Row(
		Modifier
			.fillMaxWidth()
			.background(hex(0x1d1a22), shape)
			.border(1.dp, Theme.line.copy(alpha = 0.6f), shape)
			.padding(8.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (selling) {
			PanelText("Selling ${min(st.bulkSell.done + 1, st.bulkSell.total)} of ${st.bulkSell.total}…", 13f, modifier = Modifier.weight(1f))
			SmallButton("⏹ Stop") { m.q(Op.BULK_SELL, 0, 0) }
		} else {
			PanelText("${picked.size} selected", 13f, color = if (picked.isEmpty()) Theme.dim else Theme.text, modifier = Modifier.weight(1f))
			SmallButton("💰 Sell", primary = true, enabled = picked.isNotEmpty()) {
				// one bit a slot: 0-29 and 30-59
				m.q(Op.BULK_SELL, picked.filter { it < 30 }.fold(0) { a, i -> a or (1 shl i) },
					picked.filter { it >= 30 }.fold(0) { a, i -> a or (1 shl (i - 30)) })
				done()
				Haptics.tap()
			}
		}
	}
}

// ---------------------------------------------------------------- blacksmith

/** What the blacksmith's buttons do and how it all works (the same words in Sheets.swift and web/mobile-ui.js) */
object Smith {
	/** the slots (Server do_blacksmith): the item, the stones, the claystone's look-alike, the result */
	val slotNames = listOf("Item", "Stones", "Look", "Result")

	data class Button(val nr: Int, val label: String, val effect: String)

	/** the buttons for these stones (button number: A_SMITH 4-6) */
	fun buttons(stone: Int, armor: Boolean): List<Button> = when (stone) {
		1 -> if (armor) listOf(Button(4, "Smooth", "+2 Parry, −1 Armor"), Button(5, "Polish", "+1 Parry"), Button(6, "Thicken", "+2 Armor, −1 Parry"))
			else listOf(Button(4, "Grind", "+2 Hit, −1 Weapon"), Button(5, "Hone", "+1 Hit"), Button(6, "Sharpen", "+2 Weapon, −1 Hit"))
		2 -> listOf(Button(5, "Transform", "takes on the look-alike's appearance"))
		3 -> listOf(Button(5, "Upgrade", "to the next tier"))
		4 -> listOf(Button(5, "Improve", "into a better version"))
		else -> listOf(Button(5, "Smith", "add smithing stones first"))
	}

	/** what to do next, from what's on the anvil */
	fun next(sh: ShopInfo): String {
		fun has(n: Int) = (sh.slots.getOrNull(n)?.getOrNull(0) ?: 0) != 0
		return when {
			has(3) -> "Done! Tap the result to put it back in your backpack."
			!has(0) -> "Tap the weapon or armor you want worked on in your backpack below."
			sh.stone == 0 -> "Now tap a stack of smithing stones in your backpack."
			sh.stone == 2 && !has(2) -> "Now tap an item of the same type that has the look you want."
			else -> "Ready: choose what the blacksmith should do."
		}
	}

	const val INTRO = "The blacksmith improves your weapons and armor with smithing stones, which you find on your travels."
	val steps = listOf(
		"Tap the item to work on in your backpack: it goes on the anvil (Item).",
		"Tap a stack of smithing stones: they go in the Stones slot.",
		"Press a button. The finished item comes out on the right (Result): tap it to take it back.",
	)
	data class Stone(val name: String, val sprite: Int, val text: String)
	val stones = listOf(
		Stone("Whetstone", 17356, "Weapons, shields, helmets and body armor, once per item. Hone or Polish: +1 Hit or Parry. Grind or Smooth: +2 Hit or Parry for −1 Weapon or Armor Value. Sharpen or Thicken: +2 Weapon or Armor Value for −1 Hit or Parry."),
		Stone("Claystone", 17357, "Changes how an item looks. Add a second item of the same type with the look you want (Look); it is used up."),
		Stone("Magestone", 17358, "Upgrades a magic weapon or armor to its next tier: steel, gold, emerald, crystal and on."),
		Stone("Gradestone", 17359, "Improves certain weapons, shields and books. Items with a soulstone, enchantment or other changes can't be improved."),
	)
	const val FOOTER = "An item takes 1 to 10 stones depending on how strong it is; if you don't have enough, the blacksmith says how many it needs. Tap an item on the anvil to take it back. Anything you leave stays with the blacksmith until you come back for it."
}

/** The blacksmith, natively: the anvil (item, stones, the claystone's look-alike,
 *  the result), the buttons the stones allow, your backpack (tap an item to hand
 *  it over) and how it all works. */
@Composable
private fun SmithSheet(st: GameState, sh: ShopInfo) {
	val m = GameModel
	val size = slotSize()
	val columns = slotColumns(size)
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		SmithAnvil(st, sh)
		PanelText(Smith.next(sh), 13f, color = Theme.accent)
		SmithButtons(sh)
		SmithHelp()
		SmithBackpack(st, size, columns)
	}
}

private fun smithHas(sh: ShopInfo, n: Int) = (sh.slots.getOrNull(n)?.getOrNull(0) ?: 0) != 0

@Composable
private fun SmithAnvil(st: GameState, sh: ShopInfo) {
	val shape = RoundedCornerShape(10.dp)
	Row(
		Modifier
			.fillMaxWidth()
			.background(hex(0x1d1a22), shape)
			.border(1.dp, Theme.line.copy(alpha = 0.6f), shape)
			.padding(10.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
		verticalAlignment = Alignment.CenterVertically,
	) {
		SmithSlot(st, sh, 0)
		Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			SmithSlot(st, sh, 1)
			if (sh.stone == 2) SmithSlot(st, sh, 2)	// a claystone: the item whose look it takes
		}
		PanelText("→", 22f, color = Theme.dim)
		SmithSlot(st, sh, 3)
	}
}

@Composable
private fun SmithSlot(st: GameState, sh: ShopInfo, n: Int) {
	val m = GameModel
	val it = sh.slots.getOrNull(n) ?: emptyList()
	val sprite = it.getOrNull(0) ?: 0
	val holding = st.citem != 0
	Column(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		ItemTile(sprite, 54f, stack = it.getOrNull(1) ?: 0, flags = it.getOrNull(2) ?: 0,
			modifier = Modifier
				.border(1.dp, if (n == 3 && sprite != 0) Theme.good else Theme.line.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
				// tap: put down what you hold, else take it back; hold: the look card
				.itemPress(
					enabled = sprite != 0 || (holding && n != 3),
					tap = {
						if (holding && n != 3) m.q(Op.SMITH, n, SmithAction.PUT)
						else m.q(Op.SMITH, n, SmithAction.TAKE_BACK)
						Haptics.tap()
					},
					half = if (sprite != 0) ({ m.lookItem(sprite, ItemSource.Smith(n)) { m.q(Op.SMITH, n, SmithAction.LOOK) } }) else null,
				))
		PanelText(Smith.slotNames[n], 10f, color = Theme.dim)
	}
}

@Composable
private fun SmithButtons(sh: ShopInfo) {
	val m = GameModel
	val ready = smithHas(sh, 0) && sh.stone != 0 && (sh.stone != 2 || smithHas(sh, 2))
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		for (b in Smith.buttons(sh.stone, sh.armor)) {
			val shape = RoundedCornerShape(8.dp)
			Column(
				Modifier
					.weight(1f)
					.alpha(if (ready) 1f else 0.5f)
					.background(if (ready && b.nr == 5) hex(0x5b4d2a) else Theme.button, shape)
					.border(1.dp, if (ready) Theme.accent else Theme.line, shape)
					.clickable(enabled = ready) {
						m.q(Op.SMITH, b.nr, SmithAction.PUT)
						Haptics.tap(Haptics.MEDIUM)
					}
					.padding(vertical = 6.dp, horizontal = 4.dp),
				verticalArrangement = Arrangement.spacedBy(2.dp),
				horizontalAlignment = Alignment.CenterHorizontally,
			) {
				PanelText("🔨 " + b.label, 13f, weight = FontWeight.SemiBold)
				PanelText(b.effect, 10f, color = Theme.dim, align = TextAlign.Center, maxLines = 2, minScale = 0.8f)
			}
		}
	}
}

@Composable
private fun SmithHelp() {
	var open by remember { mutableStateOf(Prefs.p.getBoolean("smithHelpOpen", true)) }
	val shape = RoundedCornerShape(9.dp)
	Column(
		Modifier
			.fillMaxWidth()
			.background(hex(0x15131a), shape)
			.border(1.dp, Theme.line.copy(alpha = 0.4f), shape)
			.padding(8.dp),
		verticalArrangement = Arrangement.spacedBy(6.dp),
	) {
		Row(
			Modifier.fillMaxWidth().clickable { open = !open; Prefs.p.edit().putBoolean("smithHelpOpen", open).apply() },
			verticalAlignment = Alignment.CenterVertically,
		) {
			PanelText("How the blacksmith works", 13f, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
			PanelText(if (open) "▴" else "▾", 13f, color = Theme.dim)
		}
		if (open) {
			PanelText(Smith.INTRO, 12f)
			Smith.steps.forEachIndexed { i, t ->
				Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					PanelText("${i + 1}.", 12f, color = Theme.accent)
					PanelText(t, 12f, modifier = Modifier.weight(1f))
				}
			}
			for (s in Smith.stones) {
				Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { SpriteView(s.sprite, size = 24.dp) }
					Text(buildAnnotatedString {
						withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Theme.accent)) { append(s.name) }
						append(": " + s.text)
					}, fontSize = 12.sp, color = Theme.text, modifier = Modifier.weight(1f))
				}
			}
			PanelText(Smith.FOOTER, 12f, color = Theme.dim)
		}
	}
}

// -------- your backpack: hand items over

@Composable
private fun SmithBackpack(st: GameState, size: Float, columns: Int) {
	val m = GameModel
	Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
		SectionTitle(if (st.citem != 0) "Backpack — tap a slot to put down what you hold" else "Backpack — tap to hand to the smith, hold to look")
		FixedGrid(st.inv.size, columns, size.dp) { i ->
			val it = st.inv[i]
			val sprite = it.getOrNull(0) ?: 0
			val full = sprite != 0
			val holding = st.citem != 0
			ItemTile(sprite, size, stack = it.getOrNull(1) ?: 0, locked = (it.getOrNull(2) ?: 0) != 0,
				modifier = Modifier.itemPress(
					enabled = full || holding,
					tap = {
						if (holding) m.q(Op.INV, i, ItemAction.TAKE)	// put it (back) here
						else { m.q(Op.SMITH_PUT, i); Haptics.tap() }	// onto the anvil
					},
					half = if (full) ({ m.lookItem(sprite, ItemSource.ShopInv(i)) { m.q(Op.INV, i, ItemAction.LOOK) } }) else null,
				))
		}
	}
}

/** An item slot: the sprite, the game's soulstone / enchanted / corrupted marks,
 *  a catalyst's number and the stack size. */
@Composable
private fun ItemTile(
	sprite: Int,
	size: Float,
	stack: Int = 0,
	flags: Int = 0,	// 1 soulstone, 2 enchanted, 4 corrupted
	catalyst: Int = 0,
	locked: Boolean = false,
	modifier: Modifier = Modifier,
) {
	val s = (size * 0.77f).roundToInt().dp
	val shape = RoundedCornerShape(7.dp)
	Box(
		modifier
			.size(size.dp)
			.background(if (sprite != 0) hex(0x221f28) else hex(0x15131a), shape)
			.border(1.dp, if (locked) Theme.bad.copy(alpha = 0.7f) else hex(0x3a3426), shape),
	) {
		if (sprite != 0) {
			Box(Modifier.align(Alignment.Center)) {
				SpriteView(sprite, size = s)
				if (flags and 1 != 0) SpriteView(4496, size = s)
				if (flags and 2 != 0) SpriteView(4497, size = s)
				if (flags and 4 != 0) SpriteView(6881, size = s)
				if (catalyst != 0 && sprite == 16971) SpriteView(6999 + catalyst, size = s)	// soul catalyst
			}
		}
		if (sprite == 6880 && catalyst != 0) {	// corruptor
			PanelText("x$catalyst", 10f, weight = FontWeight.Bold, shadow = true,
				modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 3.dp))
		}
		if (stack > 1) {
			PanelText("$stack", 10f, weight = FontWeight.Bold, shadow = true,
				modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 3.dp))
		}
	}
}

// ---------------------------------------------------------------- character

@Composable
private fun HeroSheet(st: GameState) {
	val m = GameModel
	Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		val shape = RoundedCornerShape(9.dp)
		Row(Modifier.fillMaxWidth().clip(shape).border(1.dp, Theme.line, shape)) {
			listOf("Stats", "Combat", "Quests", "Poles", "Shrines").forEachIndexed { i, name ->
				val on = m.heroTab == i
				Box(
					Modifier
						.weight(1f)
						.background(if (on) hex(0x5b4d2a) else Theme.button)
						.clickable { m.heroTab = i }
						.padding(vertical = 7.dp),
					contentAlignment = Alignment.Center,
				) {
					PanelText(name, 13f, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) Theme.accent else Theme.text,
						maxLines = 1, minScale = 0.8f)
				}
			}
		}
		Box(Modifier.weight(1f).fillMaxWidth()) {
			when (m.heroTab) {
				1 -> CombatView(st)
				2 -> QuestsView(st)
				3 -> SpotsView(st, shrines = false)
				4 -> SpotsView(st, shrines = true)
				else -> HeroStats(st)
			}
		}
	}
}

// rank badge and name, the exp still needed for the next rank and a bar
@Composable
private fun HeroRankRow(st: GameState) {
	Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
		if (st.rankSprite != 0) SpriteView(st.rankSprite, size = 28.dp)
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
			Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				PanelText(st.rank, 14f, weight = FontWeight.SemiBold)
				Spacer(Modifier.weight(1f))
				PanelText(if (st.rankNext > 0) "${st.rankNext.formatted()} exp to next rank" else "Highest rank", 11f, color = Theme.dim)
			}
			if (st.rankNext > 0 && st.rankTo > st.rankFrom) {
				val f = ((st.exp - st.rankFrom).toDouble() / (st.rankTo - st.rankFrom).toDouble()).coerceIn(0.0, 1.0).toFloat()
				Box(Modifier.fillMaxWidth().height(5.dp).background(hex(0x2a2620), CircleShape)) {
					Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Theme.accent, CircleShape))
				}
			}
		}
	}
}

@Composable
private fun HeroStats(st: GameState) {
	val m = GameModel
	val changed = st.attrs.any { it.raised != 0 } || st.skills.any { it.raised != 0 }
	Column(
		Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = m.radial == null),
		verticalArrangement = Arrangement.spacedBy(2.dp),
	) {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			Text(buildAnnotatedString {
				append("Points to spend: ")
				withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Theme.accent)) { append(st.avail.formatted()) }
			}, fontSize = 14.sp, color = Theme.text)
			Spacer(Modifier.weight(1f))
			SmallButton("Apply", primary = true, enabled = changed) { m.q(Op.UPDATE) }
		}
		HeroRankRow(st)
		if (st.inPents && st.pentNext > 0) {
			PanelText("⭐ Pents: " + (if (st.pentActive >= 0) "${st.pentActive} of ${st.pentNext} lit" else "next solve at ${st.pentNext}"),
				12f, color = Theme.dim)
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			PanelText("⚔️ Weapon ${st.weapon} · 🛡️ Armor ${st.armor} · ✦ Exp ${st.exp.formatted()}", 11f, color = Theme.dim, modifier = Modifier.weight(1f))
			if (st.treePoints[1] > 0 || st.treePoints[3] > 0) {
				// a dot: points to spend
				val unspent = st.treePoints[0] > 0 || st.treePoints[2] > 0
				SmallButton(if (unspent) "Skill tree •" else "Skill tree") {
					m.q(Op.TREE, if (st.treePoints[0] > 0 || st.treePoints[2] == 0) 1 else 2)
				}
			}
		}
		SectionTitle("Attributes — tap a name for details, hold +/− for ×10")
		if ((st.toggles.getOrNull(1) ?: 0) != 0) {
			PanelText("Blue: base value (what you raised it to) / the most it can be raised to; white: with gear and buffs", 11f, color = Theme.dim)
		}
		for (a in st.attrs) {
			key(a.id) {
				HeroRow(st, a, Theme.text, tapName = {
					m.q(Op.ATTRINFO, a.id)
					m.showHint("Description added to the chat log")
				})
			}
		}
		// greater scrolls used, as the server counts them (mobile_ui.c ui_state "gscroll")
		val g = st.gscroll
		if (g.size >= 4 && (g[0] > 0 || g[2] > 0)) {
			Text(buildAnnotatedString {
				append("Greater scrolls (")
				withStyle(SpanStyle(color = Theme.accent)) { append("+n") }
				append(" beside a name): ${g[0]} of ${g[1]} attribute · ${g[2]} of ${g[3]} skill")
			}, color = Theme.dim, fontSize = 11.sp)
		}
		SectionTitle("Skills & spells — tap a name to use it, hold for more")
		for (s in st.skills) {
			key(s.id) {
				HeroRow(st, s, if (s.show == 4) hex(0xe07a6a) else if (s.show == 2) hex(0xffae5c) else Theme.text, raisable = s.show == 1,
					tapName = { m.q(Op.SKILL, s.id - 100, 0) }, holdName = { skillItems(s) })
			}
		}
		if (st.skills.isEmpty()) {
			PanelText("No skills yet.", 14f, color = Theme.dim, modifier = Modifier.padding(vertical = 8.dp))
		}
	}
}

@Composable
private fun HeroRow(st: GameState, r: StatRow, color: Color, raisable: Boolean = true, tapName: () -> Unit,
		    holdName: (() -> List<RadialItem>)? = null) {
	val m = GameModel
	val canRaise = raisable && r.cost >= 0 && r.cost <= st.avail
	Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
		val nameMod = Modifier.weight(1f)
		val tapMod = if (holdName != null) Modifier.radialPress("skill${r.id}", tap = tapName, items = holdName) else Modifier.plainTap(tapName)
		Row(nameMod.then(tapMod), verticalAlignment = Alignment.CenterVertically) {
			PanelText(r.name, 14f, color = color, maxLines = 1, minScale = 0.85f, modifier = Modifier.weight(1f, fill = false))
			// greater scroll points: a gold +n after the name
			if (r.greater > 0) PanelText(" +${r.greater}", 12f, color = Theme.accent, weight = FontWeight.SemiBold, maxLines = 1)
		}
		if ((st.toggles.getOrNull(1) ?: 0) != 0) {	// Show base values: what you raised it to, before gear and buffs
			PanelText("${r.base}", 12f, color = hex(0x8fb4ff), align = TextAlign.End, modifier = Modifier.width(30.dp))
			// the most it can be raised to (gold once it's there)
			PanelText(if (r.max > 0) "/${r.max}" else "", 11f, color = if (r.max > 0 && r.base >= r.max) Theme.accent else Theme.dim,
				maxLines = 1, minScale = 0.8f, modifier = Modifier.width(30.dp))
		}
		PanelText("${r.value}", 14f, color = if (r.raised != 0) Theme.good else Theme.text, align = TextAlign.End, modifier = Modifier.width(36.dp))
		PanelText(if (raisable && r.cost >= 0) r.cost.formatted() else "", 11f, color = Theme.dim, maxLines = 1, minScale = 0.8f,
			align = TextAlign.End, modifier = Modifier.width(56.dp))
		HeroStepper("−", enabled = r.raised != 0, one = { m.q(Op.STAT, r.id, -1, 1) }, ten = { m.q(Op.STAT, r.id, -1, 10) })
		HeroStepper("+", enabled = canRaise, one = { m.q(Op.STAT, r.id, 1, 1) }, ten = { m.q(Op.STAT, r.id, 1, 10) })
	}
}

@Composable
private fun HeroStepper(label: String, enabled: Boolean, one: () -> Unit, ten: () -> Unit) {
	val shape = RoundedCornerShape(7.dp)
	Box(
		Modifier
			.size(34.dp, 28.dp)
			.alpha(if (enabled) 1f else 0.35f)
			.background(Theme.button, shape)
			.border(1.dp, Theme.line, shape)
			.tapOrHold(tap = { if (enabled) one() }, hold = { if (enabled) { Haptics.tap(); ten() } }),
		contentAlignment = Alignment.Center,
	) {
		PanelText(label, 17f, weight = FontWeight.SemiBold)
	}
}

private fun skillItems(s: StatRow): List<RadialItem> {
	val m = GameModel
	val idx = s.id - 100
	return listOf(
		RadialItem("✨") { m.q(Op.SKILL, idx, 0) },	// use (on the spell target)
		RadialItem("📖") {				// describe, and assign to a spell button
			m.q(Op.SKILL, idx, 1)
			m.startAssign(s.name)
		},
	)
}

// ---------------------------------------------------------------- quests

/** The Character panel's Combat tab: the server's stat page (cooldown, spell aptitude and
 *  modifier, hit and parry, DPS, damage per hit, attack and cast speed, regeneration,
 *  your skills' and spells' numbers), the desktop's Offense and Defense views on one page. */
@Composable
private fun CombatView(st: GameState) {
	val m = GameModel
	val groups = st.combatGroups
	var open by remember { mutableStateOf<Int?>(null) }	// the stat whose description shows
	LaunchedEffect(Unit) { m.q(Op.META) }	// names and descriptions (the values come by themselves)
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
		if (groups.isEmpty()) {
			Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				Spinner(16.dp)
				PanelText("Asking the gods…", 13f, color = Theme.dim)
			}
		} else {
			PanelText("Tap a stat for what it means.", 11f, color = Theme.dim)
		}
		for (g in groups) {
			SectionTitle(g.title)
			for (s in g.rows) key(s.id) {
				Column(
					Modifier.fillMaxWidth()
						.plainTap { open = if (open == s.id) null else s.id }
						.padding(vertical = 4.dp),
					verticalArrangement = Arrangement.spacedBy(2.dp),
				) {
					Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
						PanelText(s.name, 14f, Modifier.weight(1f), maxLines = 1, minScale = 0.85f)
						PanelText(s.value, 14f, color = Theme.logColor(s.font), tabular = true)
						PanelText(s.affix, 11f, Modifier.width(52.dp), color = Theme.dim, maxLines = 1)
					}
					if (open == s.id && s.desc.isNotEmpty()) PanelText(s.desc, 12f, color = Theme.dim)
				}
			}
		}
	}
}

/** The Character panel's Quests tab: your Stronghold and contract points, the contract
 *  you hold and (seasonal characters) the season's challenges, then the quests you
 *  haven't done (the server's /allquests, /contract and /challenges, read quietly when the
 *  tab opens), by rank; Show done adds those done, greyed, still with Record. */
@Composable
private fun QuestsView(st: GameState) {
	val m = GameModel
	val loading = st.questState == 1
	val ql = m.quests
	val left = ql.list.filter { !it.done }
	val doneCount = ql.list.size - left.size
	val shown = if (m.questShowDone) ql.list else left
	// by rank, in the server's order
	val groups = shown.groupBy { it.rank }
	val ranks = shown.map { it.rank }.distinct()
	LaunchedEffect(Unit) { m.q(Op.QUESTS) }
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			if (ql.seq <= 0 || (loading && ql.list.isEmpty())) {
				Spinner(16.dp)
				PanelText("Asking the gods…", 13f, color = Theme.dim)
			} else {
				Text(buildAnnotatedString {
					withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Theme.accent)) { append("${left.size}") }
					append(if (left.size == 1) " quest left to do" else " quests left to do")
				}, fontSize = 14.sp, color = Theme.text)
			}
			Spacer(Modifier.weight(1f))
			if (loading && ql.list.isNotEmpty()) Spinner(14.dp)
			SmallButton("📝 Record", primary = m.questRecord) { m.questRecord = !m.questRecord }
			SmallButton("↻ Refresh", enabled = !loading) { m.q(Op.QUESTS) }
		}
		if (doneCount > 0) {
			Row(Modifier.fillMaxWidth()) {
				SmallButton(if (m.questShowDone) "✓ Showing done · $doneCount" else "Show done · $doneCount", primary = m.questShowDone) { m.questShowDone = !m.questShowDone }
			}
		}
		if (m.questRecord) {
			PanelText("Recording for the quest guide: stand at a quest's giver (select them first) and tap Giver, or where its item is and tap Item. If the item takes a hole, a door or the like to reach, tap Step at each, in order, on the way. Export it all from the login screen.",
				11f, color = Theme.dim)
		}
		if (st.questState == 3) {
			PanelText("The server didn't answer. Try Refresh.", 12f, color = Theme.bad)
		}
		if (ql.seq > 0 && left.isEmpty() && !loading && st.questState != 3) {
			PanelText("🏆 Nothing left — you've done every quest open to you.", 13f, color = Theme.good, modifier = Modifier.padding(vertical = 12.dp))
		}
		QuestPoints(st)
		if (ql.seq > 0) {
			QuestContract(ql.contract)
			ql.challenges?.let { if (it.isNotEmpty()) QuestChallenges(it) }
		}
		if (shown.isNotEmpty()) QuestSectionHeader("Quests")
		for (r in ranks) {
			val list = groups[r] ?: emptyList()
			if (list.isEmpty()) continue
			QuestRankHeader(list[0], above = r > ql.me, mine = r == ql.me)
			for (q in list) key(q.id) { QuestRow(q, above = r > ql.me) }
		}
		if (shown.isNotEmpty()) {
			PanelText("Exp is what the quest gives at most. Quests above your rank are dimmed." +
				(if (m.questShowDone) " Done quests are greyed; the server lists those not open to your class as done too." else ""), 11f, color = Theme.dim,
				modifier = Modifier.padding(top = 6.dp))
		}
	}
}

@Composable
private fun QuestSectionHeader(title: String, extra: String = "") {
	Row(
		Modifier.fillMaxWidth().padding(top = 10.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		PanelText(title.uppercase(), 11f, weight = FontWeight.SemiBold, tracking = 0.6f, color = Theme.accent)
		if (extra.isNotEmpty()) PanelText(extra, 11f, weight = FontWeight.Medium, color = Theme.dim)
		Box(Modifier.weight(1f).height(1.dp).background(Theme.line))
	}
}

@Composable
private fun QuestCard(modifier: Modifier = Modifier, stroke: Color = hex(0x2e2a22), content: @Composable ColumnScope.() -> Unit) {
	val shape = RoundedCornerShape(9.dp)
	Column(
		modifier
			.background(hex(0x1a1720), shape)
			.border(1.dp, stroke, shape)
			.padding(horizontal = 10.dp, vertical = 8.dp),
		verticalArrangement = Arrangement.spacedBy(5.dp),
		content = content,
	)
}

/** Black Stronghold and contract points (what the Stronghold and Osiris shops take) */
@Composable
private fun QuestPoints(st: GameState) {
	Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		for ((label, v) in listOf("🏰 Stronghold pts" to st.bsPoints, "📜 Contract pts" to st.contractPoints)) {
			QuestCard(Modifier.weight(1f)) {
				PanelText(label, 11f, color = Theme.dim, maxLines = 1)
				PanelText(v.formatted(), 16f, weight = FontWeight.SemiBold, color = if (v > 0) Theme.accent else Theme.dim,
					maxLines = 1, minScale = 0.7f)
			}
		}
	}
}

/** the contract's tier as the game colors it (green, blue, red; yellow none) */
private fun tierColor(tier: Int): Color = Theme.logColor(listOf(1, 2, 3, 0).getOrNull(tier) ?: 1)

@Composable
private fun QuestContract(c: Contract?) {
	QuestSectionHeader("Contract")
	if (c == null) {
		PanelText("You aren't holding a contract. Osiris offers them.", 12f, color = Theme.dim)
		return
	}
	val color = tierColor(c.tier)
	QuestCard(Modifier.fillMaxWidth(), stroke = color.copy(alpha = 0.45f)) {
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			PanelText(c.mission, 14f, weight = FontWeight.SemiBold, color = color, modifier = Modifier.weight(1f))
			if (c.tier > 0) QuestTag("TIER ${c.tier}", color)
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			val f = (c.prog.toFloat() / c.goal.toFloat()).coerceIn(0f, 1f)
			Box(Modifier.weight(1f).height(5.dp).background(hex(0x2a2620), CircleShape)) {
				Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(color, CircleShape))
			}
			PanelText("${c.prog} / ${c.goal}", 12f, weight = FontWeight.Medium, color = Theme.text)
		}
		if (c.mods.isEmpty()) PanelText("No modifiers", 11f, color = Theme.dim)
		else for (mod in c.mods) PanelText("• $mod", 11f, color = Theme.dim)
	}
}

@Composable
private fun QuestChallenges(list: List<Challenge>) {
	val done = list.count { it.done }
	QuestSectionHeader("Seasonal challenges", "$done / ${list.size}")
	QuestCard(Modifier.fillMaxWidth()) {
		for (c in list) key(c.id) {
			Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
				PanelText(if (c.done) "✓" else "○", 13f, weight = FontWeight.Bold, color = if (c.done) Theme.good else Theme.dim,
					align = TextAlign.Center, modifier = Modifier.width(14.dp))
				PanelText(c.name, 13f, color = if (c.done) Theme.dim else Theme.text)
			}
		}
	}
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		for ((n, item) in Challenge.rewards) {
			val got = done >= n
			val color = if (got) Theme.good else Theme.dim
			PanelText("${if (got) "✓" else "🎁"} $n: $item", 10f, weight = FontWeight.Medium, color = color, maxLines = 1, minScale = 0.7f,
				modifier = Modifier.weight(1f, fill = false)
					.border(1.dp, color.copy(alpha = 0.5f), CircleShape)
					.padding(horizontal = 6.dp, vertical = 2.dp))
		}
	}
	PanelText("SEASONAL marks the quests \"Clear all available Quests\" counts.", 11f, color = Theme.dim)
}

@Composable
private fun QuestRankHeader(q: Quest, above: Boolean, mine: Boolean) {
	Row(
		Modifier.fillMaxWidth().padding(top = 10.dp).alpha(if (above) 0.6f else 1f),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (q.badge != 0) SpriteView(q.badge, size = 20.dp)
		PanelText(q.rankName.uppercase(), 11f, weight = FontWeight.SemiBold, tracking = 0.6f, color = if (mine) Theme.accent else Theme.dim)
		if (mine) {
			PanelText("YOUR RANK", 9f, weight = FontWeight.Bold, color = hex(0x100e14),
				modifier = Modifier.background(Theme.accent, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp))
		}
		Box(Modifier.weight(1f).height(1.dp).background(Theme.line))
	}
}

@Composable
private fun QuestRow(q: Quest, above: Boolean) {
	val unknown = q.kind == Quest.Kind.UNKNOWN
	val shape = RoundedCornerShape(9.dp)
	Column(
		Modifier
			.fillMaxWidth()
			.alpha(if (q.done) 0.55f else if (above) 0.6f else 1f)
			.background(hex(0x1a1720), shape)
			.border(1.dp, if (q.repeatable) hex(0xffae5c).copy(alpha = 0.45f) else hex(0x2e2a22), shape)
			.padding(horizontal = 10.dp, vertical = 7.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp),
	) {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
				PanelText(if (unknown) "Undiscovered" else q.who, 14f, weight = FontWeight.SemiBold,
					color = if (unknown || q.done) Theme.dim else Theme.text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
				if (q.repeatable) QuestTag("REPEATABLE", hex(0xffae5c))
				if (q.seasonal) QuestTag("SEASONAL", hex(0x7fd4ff))
				if (q.done) QuestTag("DONE", Theme.dim)
			}
			if (q.exp > 0 && !q.done) {
				Spacer(Modifier.width(4.dp))
				PanelText("${q.exp.formatted()} exp", 12f, weight = FontWeight.Medium, color = Theme.accent, maxLines = 1)
			}
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			PanelText("📍 " + (if (unknown) "Somewhere in ${q.place}" else q.place), 12f, color = Theme.dim, maxLines = 1, minScale = 0.85f,
				modifier = Modifier.weight(1f))
			if (!unknown) QuestReward(q, Modifier.widthIn(max = (GameModel.sheetWidth * 0.6f).dp))
		}
		if (!unknown && q.bring.isNotEmpty()) PanelText("🎒 Bring: ${q.bring}", 12f, color = Theme.dim, maxLines = 2)
		if (GameModel.questRecord) QuestRecordButtons(q)
		QuestTrackButton(q)
	}
}

/** Track: the arrow on the map points at the quest's item, Track again at its giver, again it stops
 *  (only for a quest with recorded locations: Record, or Import quest data on the login screen) */
@Composable
private fun QuestTrackButton(q: Quest) {
	val m = GameModel
	val key = QuestMark.key(q)
	val (item, giver) = m.questMarkKinds(key)
	if (!item && !giver) return
	val on = m.trackKey == key
	val t = if (on) m.track else null
	val label = when {
		!on -> "🧭 Track" + (if (item) "" else " giver")
		m.trackGiver -> "🧭 Giver · tap to stop"
		t != null && t.step > 0 -> "🧭 Step ${t.step} of ${t.steps} · tap to skip"
		giver -> "🧭 Item · tap for the giver"
		else -> "🧭 Item · tap to stop"
	}
	Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
		SmallButton(label, primary = on) { m.trackTap(key) }
	}
}

/** the Record switch's buttons: save where you stand as this quest's giver / item (GameModel.recordQuest) */
@Composable
private fun QuestRecordButtons(q: Quest) {
	val m = GameModel
	val givers = m.questMarkCount(q, "giver"); val items = m.questMarkCount(q, "item"); val steps = m.questMarkCount(q, "step")
	Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
		SmallButton("📍 Giver" + (if (givers > 0) " · $givers" else ""), primary = givers > 0) { m.recordQuest(q, "giver") }
		// a place on the way to the item (a hole, a door...): record them in order, then the item
		SmallButton("🪜 Step" + (if (steps > 0) " · $steps" else ""), primary = steps > 0) { m.recordQuest(q, "step") }
		SmallButton("📦 Item" + (if (items > 0) " · $items" else ""), primary = items > 0) { m.recordQuest(q, "item") }
		Spacer(Modifier.weight(1f))
		if (givers + items + steps > 0) SmallButton("↶") { m.undoQuestMark(q) }
	}
}

@Composable
private fun QuestReward(q: Quest, modifier: Modifier = Modifier) {
	val (icon, color) = when (q.kind) {
		Quest.Kind.SKILL -> "📖" to hex(0x8fb4ff)
		Quest.Kind.GOLD -> "🪙" to hex(0xe8c860)
		Quest.Kind.SPECIAL -> "⭐" to hex(0xd08cff)
		Quest.Kind.EXP_ONLY -> "✦" to Theme.dim
		else -> "🎁" to Theme.good
	}
	val label = if (q.kind == Quest.Kind.EXP_ONLY) "Exp only" else if (q.kind == Quest.Kind.SKILL) "Learn ${q.reward}" else q.reward
	PanelText("$icon $label", 11f, weight = FontWeight.Medium, color = color, maxLines = 1,
		modifier = modifier
			.background(color.copy(alpha = 0.12f), CircleShape)
			.border(1.dp, color.copy(alpha = 0.35f), CircleShape)
			.padding(horizontal = 7.dp, vertical = 2.dp))
}

@Composable
private fun QuestTag(text: String, color: Color) {
	PanelText(text, 9f, weight = FontWeight.Bold, color = color,
		modifier = Modifier.border(1.dp, color.copy(alpha = 0.6f), CircleShape).padding(horizontal = 5.dp, vertical = 1.dp))
}

/** The Poles and Shrines tabs: the server's exp poles (/allpoles) or the Shrines of Kwai (Seyan'du only),
 *  which you have reached, and as in the Quests tab, Record (the way in and the spot itself, for the
 *  guide) and Track (GameModel.recordMark, trackTap). The records go with the quests' (QuestMark). */
@Composable
private fun SpotsView(st: GameState, shrines: Boolean) {
	val m = GameModel
	val loading = st.poleState == 1
	val what = if (shrines) "shrine" else "pole"
	val pl = m.poles
	val all = if (shrines) pl.shrines else pl.poles
	val known = pl.seq > 0 && (!shrines || pl.seyan == 1)	// whether "reached" means anything
	val left = all.count { !it.reached }
	val shown = if (known && !m.showReached) all.filter { !it.reached } else all
	LaunchedEffect(shrines) { m.q(Op.POLES) }
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			if (pl.seq <= 0) {
				Spinner(16.dp)
				PanelText("Asking the gods…", 13f, color = Theme.dim)
			} else if (known) {
				Text(buildAnnotatedString {
					withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Theme.accent)) { append("$left") }
					append(" of ${all.size} ${what}s left")
				}, fontSize = 14.sp, color = Theme.text)
			} else {
				PanelText("${all.size} ${what}s", 14f)
			}
			Spacer(Modifier.weight(1f))
			if (loading && pl.seq > 0) Spinner(14.dp)
			SmallButton("📝 Record", primary = m.questRecord) { m.questRecord = !m.questRecord }
			SmallButton("↻", enabled = !loading) { m.q(Op.POLES, 1) }
		}
		if (known) {
			Row(Modifier.fillMaxWidth()) {
				SmallButton(if (m.showReached) "✓ Showing reached" else "Show reached", primary = m.showReached) { m.showReached = !m.showReached }
			}
		}
		if (m.questRecord) {
			PanelText("Recording for the guide: stand at the $what and tap Here. If it takes a hole, a door or the like to reach, tap Step at each, in order, on the way. Export it all from the login screen.",
				11f, color = Theme.dim)
		}
		if (st.poleState == 3) PanelText("The server didn't answer. Try ↻.", 12f, color = Theme.bad)
		if (shrines && pl.seq > 0 && pl.seyan == 0) {
			PanelText("Only a Seyan'du can use the Shrines of Kwai. The list is here to record and track them.", 12f, color = Theme.dim)
		}
		if (known && left == 0 && all.isNotEmpty()) {
			PanelText("🏆 You've reached every $what.", 13f, color = Theme.good, modifier = Modifier.padding(vertical = 12.dp))
		}
		for (p in shown) key(p.id) { SpotRow(p, what) }
		if (!shrines && pl.seq > 0) {
			PanelText("In the server's order, by exp." + (if (pl.poles.any { it.rebirth }) " Rebirth poles give no exp." else ""), 11f,
				color = Theme.dim, modifier = Modifier.padding(top = 6.dp))
		}
	}
}

@Composable
private fun SpotRow(p: Spot, what: String) {
	val m = GameModel
	val shape = RoundedCornerShape(9.dp)
	val t = p.target
	Column(
		Modifier
			.fillMaxWidth()
			.alpha(if (p.reached) 0.6f else 1f)
			.background(hex(0x1a1720), shape)
			.border(1.dp, hex(0x2e2a22), shape)
			.padding(horizontal = 10.dp, vertical = 7.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp),
	) {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
				PanelText(p.area, 14f, weight = FontWeight.SemiBold, color = if (p.reached) Theme.dim else Theme.text, maxLines = 1,
					modifier = Modifier.weight(1f, fill = false))
				if (p.rebirth) QuestTag("REBIRTH", hex(0xd08cff))
			}
			if (p.reached) {
				Spacer(Modifier.width(4.dp))
				PanelText("✓ reached", 12f, weight = FontWeight.Medium, color = Theme.good, maxLines = 1)
			} else if (p.exp > 0) {
				Spacer(Modifier.width(4.dp))
				PanelText("${p.exp.formatted()} exp", 12f, weight = FontWeight.Medium, color = Theme.accent, maxLines = 1)
			}
		}
		if (m.questRecord) {
			// a step on the way, the spot itself, and take back the last one
			val here = m.markCount(t, "item"); val steps = m.markCount(t, "step")
			Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
				SmallButton("🪜 Step" + (if (steps > 0) " · $steps" else ""), primary = steps > 0) { m.recordMark(t, "step") }
				SmallButton("📍 Here" + (if (here > 0) " · $here" else ""), primary = here > 0) { m.recordMark(t, "item") }
				Spacer(Modifier.weight(1f))
				if (here + steps > 0) SmallButton("↶") { m.undoMark(t) }
			}
		}
		// Track: the arrow points the way (step by step) to it; tap again to stop
		val key = t.key
		if (m.questMarkKinds(key).first) {
			val on = m.trackKey == key
			val tr = if (on) m.track else null
			val label = when {
				!on -> "🧭 Track"
				tr != null && tr.step > 0 -> "🧭 Step ${tr.step} of ${tr.steps} · tap to skip"
				else -> "🧭 ${what.replaceFirstChar { it.uppercase() }} · tap to stop"
			}
			Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
				SmallButton(label, primary = on) { m.trackTap(key) }
			}
		}
	}
}

// ---------------------------------------------------------------- chat

@Composable
private fun ChatSheet() {
	val m = GameModel
	Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		ChatTabs()
		if (m.chatWho) {
			Box(Modifier.weight(1f).fillMaxWidth()) { WhoList() }
		} else {
			Box(Modifier.weight(1f).fillMaxWidth()) { ChatLines() }
			ChatInput()
		}
	}
}

private fun chatShown(): List<LogLine> {
	val m = GameModel
	val tab = m.chatTab
	return m.log.filter { !m.quietLines.contains(it.id) && (tab == ChatTab.All || it.chan == tab) }
}

@Composable
private fun ChatLines() {
	val m = GameModel
	val list = chatShown()
	val state = rememberLazyListState()
	val lastId = list.lastOrNull()?.id
	// on opening, and on another tab: straight to the newest line
	LaunchedEffect(m.chatTab) { if (list.isNotEmpty()) state.scrollToItem(list.lastIndex) }
	// a new line: slide to it
	LaunchedEffect(lastId) { if (list.isNotEmpty()) state.animateScrollToItem(list.lastIndex) }
	SelectionContainer {
		LazyColumn(Modifier.fillMaxSize(), state = state, verticalArrangement = Arrangement.spacedBy(1.dp)) {
			items(list, key = { it.id }) { l ->
				PanelText(l.text.ifEmpty { " " }, 13f, mono = true, color = Theme.logColor(l.font), modifier = Modifier.fillMaxWidth())
			}
			if (list.isEmpty()) {
				item {
					PanelText(chatEmpty(), 13f, color = Theme.dim, align = TextAlign.Center,
						modifier = Modifier.fillMaxWidth().padding(top = 20.dp))
				}
			}
		}
	}
}

private fun chatEmpty(): String = when (val t = GameModel.chatTab) {
	ChatTab.Shout -> "No shouts yet. Everyone online hears what you send here."
	ChatTab.Local -> "Nothing said nearby yet."
	ChatTab.Group -> "No group talk yet. Add players from 👥 Online."
	is ChatTab.Dm -> "Nothing with ${t.name} yet."
	ChatTab.All -> ""
}

private fun chatPlaceholder(): String = when (val t = GameModel.chatTab) {
	ChatTab.All, ChatTab.Local -> "Say something… (/commands work too)"
	ChatTab.Shout -> "Shout to everyone…"
	ChatTab.Group -> "Tell your group…"
	is ChatTab.Dm -> "Tell ${t.name}…"
}

@Composable
private fun ChatInput() {
	val m = GameModel
	var field by remember { mutableStateOf(TextFieldValue("")) }
	val text = field.text
	var focused by remember { mutableStateOf(false) }
	val focus = remember { FocusRequester() }
	fun send() {
		m.sendChat(text)
		field = TextFieldValue("")
		try { focus.requestFocus() } catch (_: IllegalStateException) {}
	}
	// a /command picked from the list: fill it in, the cursor after it
	fun pick(c: ChatCommand) {
		val t = text.take(1) + c.name + " "
		field = TextFieldValue(t, TextRange(t.length))
		try { focus.requestFocus() } catch (_: IllegalStateException) {}
	}
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		ChatCommandHelp(text, ::pick)
		ChatInputRow(text, field, { field = it }, focused, { focused = it }, focus, ::send)
	}
}

/**
 * Typing a /command (or #command): the commands that start with what's typed, tap one to fill
 * it in; once it's in, what it takes after it.
 */
@Composable
private fun ChatCommandHelp(text: String, pick: (ChatCommand) -> Unit) {
	val list = ChatCommand.matching(text)
	val shape = RoundedCornerShape(8.dp)
	if (list.isNotEmpty()) {
		Column(
			Modifier
				.fillMaxWidth()
				.height((minOf(list.size, 5) * 34).dp)
				.background(Theme.field, shape)
				.border(1.dp, hex(0x4a4230), shape)
				.clip(shape)
				.verticalScroll(rememberScrollState()),
		) {
			for (c in list) ChatCommandRow(text, c, Modifier.clickable { pick(c) })
		}
	} else {
		ChatCommand.typed(text)?.let { ChatCommandRow(text, it, Modifier.background(Theme.field, shape)) }
	}
}

@Composable
private fun ChatCommandRow(text: String, c: ChatCommand, modifier: Modifier) {
	Row(
		modifier.fillMaxWidth().height(34.dp).padding(horizontal = 10.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		PanelText(text.take(1) + c.name, 14f, weight = FontWeight.SemiBold, mono = true, color = Theme.accent, maxLines = 1)
		if (c.args.isNotEmpty()) PanelText(c.args, 13f, mono = true, maxLines = 1)
		PanelText(c.about, 12f, color = Theme.dim, maxLines = 1, align = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 2.dp))
	}
}

@Composable
private fun ChatInputRow(
	text: String,
	field: TextFieldValue,
	onChange: (TextFieldValue) -> Unit,
	focused: Boolean,
	onFocus: (Boolean) -> Unit,
	focus: FocusRequester,
	send: () -> Unit,
) {
	val m = GameModel
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
		val shape = RoundedCornerShape(8.dp)
		Row(
			Modifier
				.weight(1f)
				.background(Theme.field, shape)
				.border(1.dp, if (focused) Theme.accent else hex(0x4a4230), shape)
				.padding(horizontal = 10.dp, vertical = 8.dp),
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			val p = m.chatTab.prefix.trim()
			if (p.isNotEmpty() && !text.startsWith("/") && !text.startsWith("#")) {
				val c = tabColor(m.chatTab)
				PanelText(p, 12f, weight = FontWeight.SemiBold, mono = true, color = c, maxLines = 1,
					modifier = Modifier.background(c.copy(alpha = 0.15f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 3.dp))
			}
			BasicTextField(
				value = field,
				onValueChange = onChange,
				modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { onFocus(it.isFocused) },
				textStyle = TextStyle(fontSize = 16.sp, color = Theme.text),
				cursorBrush = SolidColor(Theme.accent),
				singleLine = true,
				keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = true, imeAction = ImeAction.Send),
				keyboardActions = KeyboardActions(onSend = { send() }),
				decorationBox = { inner ->
					Box(contentAlignment = Alignment.CenterStart) {
						if (text.isEmpty()) PanelText(chatPlaceholder(), 16f, color = Theme.dim, maxLines = 1)
						inner()
					}
				},
			)
		}
		SmallButton("Send", primary = true) { send() }
	}
}

/**
 * A command the server takes in the chat (Source/Server/svr_do.c, the player pages of its #help),
 * offered while you type one.
 */
class ChatCommand(val name: String, val args: String, val about: String) {
	companion object {
		/** While the first word after / or # is being typed: the commands whose names start with it. */
		fun matching(text: String): List<ChatCommand> {
			if (!text.startsWith("/") && !text.startsWith("#")) return emptyList()
			val word = text.drop(1).lowercase()
			if (word.contains(' ')) return emptyList()
			return all.filter { it.name.startsWith(word) }
		}

		/** Once a space follows the name: that command, if it takes anything after it. */
		fun typed(text: String): ChatCommand? {
			if (!text.startsWith("/") && !text.startsWith("#")) return null
			val rest = text.drop(1)
			val sp = rest.indexOf(' ')
			if (sp < 0) return null
			val word = rest.substring(0, sp).lowercase()
			return all.firstOrNull { it.name == word && it.args.isNotEmpty() }
		}

		val all = listOf(
	ChatCommand("afk", "<message>", "mark yourself away from keyboard"),
	ChatCommand("allow", "<player>", "let a player into your grave"),
	ChatCommand("allpoles", "<page>", "list all poles"),
	ChatCommand("allquests", "<page>", "list all quests"),
	ChatCommand("amethyst", "", "list amethyst rings"),
	ChatCommand("appraise", "", "toggle appraise skill"),
	ChatCommand("aquamarine", "", "list aquamarine rings"),
	ChatCommand("area", "", "toggle area skills"),
	ChatCommand("armor", "", "list armor stats"),
	ChatCommand("autodepot", "", "automatic grave depoting"),
	ChatCommand("autoloot", "", "automatic grave looting"),
	ChatCommand("axe", "", "list axe stats"),
	ChatCommand("belt", "", "list belt stats"),
	ChatCommand("beryl", "", "list beryl rings"),
	ChatCommand("bow", "", "take a bow"),
	ChatCommand("bs", "", "display BS points"),
	ChatCommand("buffs", "", "display buff timers"),
	ChatCommand("challenges", "", "list seasonal challenges"),
	ChatCommand("change", "<thing> <val>", "adjust your house"),
	ChatCommand("chars", "", "list your chars and xp"),
	ChatCommand("citrine", "", "list citrine rings"),
	ChatCommand("claw", "", "list claw stats"),
	ChatCommand("contract", "", "list current contract"),
	ChatCommand("dagger", "", "list dagger stats"),
	ChatCommand("diamond", "", "list diamond rings"),
	ChatCommand("dualsword", "", "list dualsword stats"),
	ChatCommand("emerald", "", "list emerald rings"),
	ChatCommand("fightback", "", "toggle auto-fightback"),
	ChatCommand("follow", "<player|self>", "follow a player (self to stop)"),
	ChatCommand("garbage", "", "delete item from cursor"),
	ChatCommand("gcbuff", "", "display gc buff timers"),
	ChatCommand("gcmax", "", "list ghostcomp maximums"),
	ChatCommand("gctome", "", "gc travels with you"),
	ChatCommand("gold", "<amount>", "take gold out as coins"),
	ChatCommand("greataxe", "", "list greataxe stats"),
	ChatCommand("group", "<player>", "group with a player"),
	ChatCommand("gtell", "<message>", "say to your group"),
	ChatCommand("help", "<page>", "list the commands, a page at a time"),
	ChatCommand("home", "", "go home"),
	ChatCommand("ignore", "<player>", "ignore that player"),
	ChatCommand("iignore", "<player>", "ignore normal talk too"),
	ChatCommand("knowspells", "", "toggle knowledge skill"),
	ChatCommand("lag", "<seconds>", "lag control"),
	ChatCommand("lapse", "", "clear braver immunize"),
	ChatCommand("listskills", "<page>", "list skill attributes"),
	ChatCommand("max", "", "list character maximums"),
	ChatCommand("noshout", "", "you won't hear shouts"),
	ChatCommand("notell", "", "you won't hear tells"),
	ChatCommand("opal", "", "list opal rings"),
	ChatCommand("override", "", "you always spell self"),
	ChatCommand("poles", "<page>", "list poles you haven't reached"),
	ChatCommand("quest", "<page>", "list available quests"),
	ChatCommand("rank", "", "show exp for next rank"),
	ChatCommand("ranks", "", "show exp for all ranks"),
	ChatCommand("refund", "", "refund greater scrolls"),
	ChatCommand("ring", "<type>", "list ring stats"),
	ChatCommand("ruby", "", "list ruby rings"),
	ChatCommand("sapphire", "", "list sapphire rings"),
	ChatCommand("scbuff", "", "display sc buff timers"),
	ChatCommand("scmax", "", "list shadow maximums"),
	ChatCommand("seen", "<player>", "when a player was last here"),
	ChatCommand("sense", "", "disable enemy spell msgs"),
	ChatCommand("shield", "", "list shield stats"),
	ChatCommand("shout", "<text>", "say to all players"),
	ChatCommand("shrine", "<page>", "list unattained shrines"),
	ChatCommand("silence", "", "you won't hear enemies"),
	ChatCommand("skua", "", "leave the Purple, Gorn or Kwai"),
	ChatCommand("sort", "<order>", "sort inventory"),
	ChatCommand("sortdepot", "<ord/ch>", "sort depot"),
	ChatCommand("spawn", "", "set your recall point (in your house)"),
	ChatCommand("spear", "", "list spear stats"),
	ChatCommand("spellignore", "", "don't attack if spelled"),
	ChatCommand("sphalerite", "", "list sphalerite rings"),
	ChatCommand("spinel", "", "list spinel rings"),
	ChatCommand("staff", "", "list staff stats"),
	ChatCommand("swap", "", "swap with facing player"),
	ChatCommand("sword", "", "list sword stats"),
	ChatCommand("sysoff", "", "disable all system msgs"),
	ChatCommand("tarot", "", "list tarot cards"),
	ChatCommand("tavern", "", "leave the game (in your house)"),
	ChatCommand("tell", "<player> <text>", "say to one player"),
	ChatCommand("temple", "", "go to the temple (in your house)"),
	ChatCommand("topaz", "", "list topaz rings"),
	ChatCommand("trash", "", "delete item from cursor"),
	ChatCommand("twohander", "", "list twohander stats"),
	ChatCommand("wave", "", "wave"),
	ChatCommand("weapon", "<type>", "list weapon stats"),
	ChatCommand("who", "", "see who's online"),
	ChatCommand("zircon", "", "list zircon rings"),
		)
	}
}

/** the color a channel's lines have in the chat (the game's font numbers) */
fun tabColor(t: ChatTab): Color = when (t) {
	ChatTab.All -> Theme.accent
	ChatTab.Shout -> Theme.logColor(3)
	ChatTab.Local -> Theme.logColor(1)
	ChatTab.Group -> Theme.logColor(6)
	is ChatTab.Dm -> Theme.logColor(7)
}

/** All, Shout, Local, Group, a tab per player you talked with (✕ to close it), and 👥 Online. */
@Composable
private fun ChatTabs() {
	val m = GameModel
	Row(
		Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 1.dp),
		horizontalArrangement = Arrangement.spacedBy(5.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		for (t in listOf(ChatTab.All, ChatTab.Shout, ChatTab.Local, ChatTab.Group)) ChatTabChip(t)
		for (n in m.dmTabs) key(n) { ChatTabChip(ChatTab.Dm(n)) }
		PanelText("👥 Online", 12f, weight = FontWeight.SemiBold,
			modifier = Modifier
				.background(if (m.chatWho) hex(0x5b4d2a) else Theme.button, CircleShape)
				.border(1.dp, if (m.chatWho) Theme.accent else Theme.line.copy(alpha = 0.6f), CircleShape)
				.clip(CircleShape)
				.clickable { if (!m.chatWho) { m.chatWho = true; m.refreshWho() } else m.chatWho = false }
				.padding(horizontal = 9.dp, vertical = 5.dp))
	}
}

@Composable
private fun ChatTabChip(t: ChatTab) {
	val m = GameModel
	val on = !m.chatWho && m.chatTab == t
	val c = tabColor(t)
	val fg = if (on) c else Theme.text
	Row(
		Modifier
			.background(if (on) c.copy(alpha = 0.18f) else Theme.button, CircleShape)
			.border(1.dp, if (on) c else Theme.line.copy(alpha = 0.6f), CircleShape)
			.clip(CircleShape)
			.plainTap { m.selectChatTab(t) }
			.padding(horizontal = 9.dp, vertical = 5.dp),
		horizontalArrangement = Arrangement.spacedBy(4.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (t.peer != null) PanelText("✉︎", 11f, color = fg)
		PanelText(t.label, 12f, weight = FontWeight.SemiBold, color = fg, maxLines = 1)
		if (m.unread.contains(t)) Box(Modifier.size(6.dp).background(c, CircleShape))
		t.peer?.let { n ->
			PanelText("✕", 10f, weight = FontWeight.Bold, color = Theme.dim,
				modifier = Modifier.clickable { m.closeDM(n) }.padding(start = 2.dp))
		}
	}
}

/** Who is online (#who) and your group (#group): tell someone, add them to the group or take them out. */
@Composable
private fun WhoList() {
	val m = GameModel
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			PanelText("YOUR GROUP", 11f, tracking = 0.6f, color = Theme.dim)
			Spacer(Modifier.weight(1f))
			SmallButton(if (m.whoBusy) "…" else "↻ Refresh", enabled = !m.whoBusy) { m.refreshWho() }
		}
		if (m.group.isEmpty()) {
			PanelText("Nobody yet. Tap ➕ by a name to add them; they add you back to make it two-way.", 12f, color = Theme.dim,
				modifier = Modifier.padding(vertical = 4.dp))
		}
		val rowShape = RoundedCornerShape(8.dp)
		for (g in m.group) key(g.id) {
			Row(
				Modifier.fillMaxWidth().background(hex(0x1c1922), rowShape).padding(horizontal = 8.dp, vertical = 6.dp),
				horizontalArrangement = Arrangement.spacedBy(8.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
					PanelText(g.name, 14f, weight = FontWeight.SemiBold, maxLines = 1)
					PanelText(if (g.acked) "${g.hp} HP · ${g.end} End · ${g.mana} Mana" else "hasn't added you back", 11f, mono = true,
						color = if (g.acked) Theme.dim else Theme.bad, maxLines = 1)
				}
				WhoRowButton("✉︎") { m.openChat(ChatTab.Dm(g.name)) }
				WhoRowButton("➖", danger = true) { m.toggleGroup(g.name) }
			}
		}
		PanelText(if (m.who.isEmpty()) "ONLINE" else "ONLINE · ${m.whoTotal}", 11f, tracking = 0.6f, color = Theme.dim,
			modifier = Modifier.padding(top = 10.dp))
		if (m.who.isEmpty()) {
			PanelText(if (m.whoBusy) "Asking the server…" else "Nobody listed. Tap ↻ Refresh.", 12f, color = Theme.dim,
				modifier = Modifier.padding(vertical = 4.dp))
		}
		for (w in m.who) key(w.id) {
			val myName = m.st?.name ?: ""
			val me = w.name.equals(myName, ignoreCase = true) ||
				(w.name.length == 10 && myName.lowercase().startsWith(w.name.lowercase()))
			val member = m.inGroup(w.name) != null
			Row(
				Modifier.fillMaxWidth().background(hex(0x1c1922), rowShape).padding(horizontal = 8.dp, vertical = 5.dp),
				horizontalArrangement = Arrangement.spacedBy(8.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				PanelText(w.rank, 11f, mono = true, color = Theme.dim, modifier = Modifier.width(44.dp))
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
					Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
						PanelText(w.name, 14f, weight = FontWeight.SemiBold, color = if (w.staff) Theme.good else Theme.text, maxLines = 1,
							modifier = Modifier.weight(1f, fill = false))
						if (me) PanelText("you", 10f, color = Theme.dim)
						if (member) {
							PanelText("group", 9f, weight = FontWeight.Bold, color = Theme.logColor(6),
								modifier = Modifier.border(1.dp, Theme.logColor(6).copy(alpha = 0.6f), CircleShape).padding(horizontal = 4.dp))
						}
					}
					if (w.area.isNotEmpty()) {
						PanelText(w.area, 11f, color = Theme.dim, maxLines = 1)
					}
				}
				if (!me) {
					WhoRowButton("✉︎") { m.openChat(ChatTab.Dm(w.name)) }
					WhoRowButton(if (member) "➖" else "➕", danger = member) { m.toggleGroup(w.name) }
				}
			}
		}
	}
}

@Composable
private fun WhoRowButton(label: String, danger: Boolean = false, act: () -> Unit) {
	val shape = RoundedCornerShape(8.dp)
	Box(
		Modifier
			.size(38.dp, 32.dp)
			.background(Theme.button, shape)
			.border(1.dp, if (danger) Theme.bad.copy(alpha = 0.6f) else Theme.line, shape)
			.clickable(onClick = act),
		contentAlignment = Alignment.Center,
	) {
		PanelText(label, 15f)
	}
}

// ---------------------------------------------------------------- look

/** The character you looked at: portrait, name, rank, vitals and gear, in place
 *  of the game's look box. */
@Composable
private fun LookSheet(lk: LookInfo) {
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
			val shape = RoundedCornerShape(10.dp)
			Box(Modifier.size(72.dp).background(hex(0x15131a), shape).border(1.dp, hex(0x3a3426), shape), contentAlignment = Alignment.Center) {
				SpriteView(lk.sprite, size = 64.dp)
			}
			Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
				PanelText(lk.name.ifEmpty { "Someone" }, 17f, weight = FontWeight.SemiBold, maxLines = 1)
				Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
					if (lk.badge != 0) SpriteView(lk.badge, size = 22.dp)
					PanelText(lk.rank, 13f, color = Theme.dim, maxLines = 1)
				}
			}
		}
		Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
			Bar("HP", lk.hp, listOf(hex(0xe0584a), hex(0xa8322a)))
			Bar("End", lk.end, listOf(hex(0xd9c25a), hex(0xa08a2c)))
			Bar("Mana", lk.mana, listOf(hex(0x5a8fe0), hex(0x2f5aa8)))
		}
		if (lk.worn.any { it != 0 }) {
			PanelText("EQUIPMENT", 11f, tracking = 0.6f, color = Theme.dim)
			LookGear(lk)
		}
	}
}

@Composable
private fun LookGear(lk: LookInfo) {
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		for (row in 0 until 4) {
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				for (col in 0 until 5) {
					val s = bagSlots.firstOrNull { it.row == row && it.col == col }
					if (s != null) {
						val nr = lk.worn.getOrNull(s.slot) ?: 0
						val shape = RoundedCornerShape(7.dp)
						Box(
							Modifier.size(44.dp).background(if (nr != 0) hex(0x221f28) else hex(0x15131a), shape).border(1.dp, hex(0x3a3426), shape),
							contentAlignment = Alignment.Center,
						) {
							if (nr != 0) SpriteView(nr, size = 34.dp)
						}
					} else {
						Spacer(Modifier.size(44.dp))
					}
				}
			}
		}
	}
}

// ---------------------------------------------------------------- map

/** The explored map around the player (ui_minimap_view), refreshed while open. Drag it to look
 *  around; it goes back to you when you move (or with Center). */
@Composable
private fun MapSheet() {
	val m = GameModel
	Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
			val side = min(maxWidth.value, maxHeight.value).dp
			val shape = RoundedCornerShape(8.dp)
			Box(
				Modifier
					.size(side)
					.clip(shape)
					.background(Color.Black)
					.border(1.dp, Theme.line, shape)
					// pinch: in (bigger) shows less ground, out shows more; one finger drags it
					.pointerInput(Unit) {
						awaitEachGesture {
							awaitFirstDown(requireUnconsumed = false)
							var scale = 1f
							var pinched = false
							val from = m.mapPan
							var moved = Offset.Zero
							while (true) {
								val ev = awaitPointerEvent()
								if (ev.changes.count { it.pressed } >= 2) { pinched = true; scale *= ev.calculateZoom() }
								else if (!pinched && ev.changes.count { it.pressed } == 1) {
									moved += ev.calculatePan()
									val t = size.width.toFloat() / m.mapSize
									if (t > 0 && moved.getDistance() > 4.dp.toPx()) {
										val col = from.first - (moved.x / t).roundToInt()
										val row = from.second - (moved.y / t).roundToInt()
										if (col != m.mapPan.first || row != m.mapPan.second) m.panMap(col, row)
									}
								}
								if (ev.changes.none { it.pressed }) break
							}
							if (pinched) {
								if (scale > 1.15f) m.zoomMap(-1) else if (scale < 0.87f) m.zoomMap(1)
							}
						}
					},
				contentAlignment = Alignment.Center,
			) {
				val bmp = m.mapImage
				if (bmp != null) {
					val img = remember(bmp) { bmp.asImageBitmap() }
					Image(img, contentDescription = null, modifier = Modifier.size(side), contentScale = ContentScale.FillBounds,
						filterQuality = FilterQuality.None)
				}
				TrackMarkers(m.mapSize, side, m.mapPan)
				// you are here
				val s = side.value / m.mapSize
				Canvas(Modifier.offset((-m.mapPan.first * s).dp, (-m.mapPan.second * s).dp).size(14.dp)) {
					drawCircle(Color.White, radius = 7.dp.toPx() - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
					drawCircle(Theme.bad, radius = 3.dp.toPx())
				}
			}
		}
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			SmallButton("➖", enabled = m.mapSize < 448) { m.zoomMap(1) }
			PanelText("${m.mapSize} × ${m.mapSize}", 12f, color = Theme.dim, align = TextAlign.Center, modifier = Modifier.widthIn(min = 80.dp))
			SmallButton("➕", enabled = m.mapSize > 64) { m.zoomMap(-1) }
			if (m.mapPan != (0 to 0)) SmallButton("Center") { m.panMap(0, 0) }
		}
	}
}

/** "**bold**" spans (SwiftUI's markdown in a Text literal) */
internal fun boldMarkdown(s: String): AnnotatedString = buildAnnotatedString {
	val parts = s.split("**")
	parts.forEachIndexed { i, p ->
		if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p) } else append(p)
	}
}
