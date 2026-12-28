/*
 * GameView.kt - the touch interface around the map (the Compose version of
 * GameView.swift / web/mobile-ui.js).
 *
 * The map is the game's own rendering underneath (mobile.c): touches that
 * reach it (tap to walk, long-press for a menu, pinch to zoom) go to mobile.c
 * through TouchSurface. Around it: vitals, chips, the chat box with the ⋯ menu
 * (Bag, Hero, Chat, Settings...) in its corner, the spell buttons and the
 * drag-to-target action buttons. A tablet held sideways gets the iPad's layout
 * (WideHUD.kt): the interface in the map's free corners, and touchpad mode.
 *
 * Theme, Bar, confirmTrash, the radial menu, tap / hold and blocksMap live in
 * Platform.kt and Shared.kt.
 */
package com.thelastgate.client

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// ---------------------------------------------------------------- small helpers (SwiftUI has these built in)

private val mainHandler = Handler(Looper.getMainLooper())

/** DispatchQueue.main.asyncAfter */
private fun later(seconds: Double, block: () -> Unit) {
	mainHandler.postDelayed(block, (seconds * 1000).toLong())
}

/** A JSON reply from the game (ui_drag, ui_target_next...), or null */
private fun parseJson(s: String?): JSONObject? = s?.let { try { JSONObject(it) } catch (e: Exception) { null } }

/** The safe area: SwiftUI lays views out inside it unless they ignoresSafeArea() */
private val safeArea: Modifier @Composable get() = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)

/** A tap that shows no press highlight (SwiftUI's onTapGesture) */
private fun Modifier.onTap(act: () -> Unit): Modifier = clickable(interactionSource = null, indication = null, onClick = act)

/** Takes touches that land here without doing anything with them, so they never
 *  reach what is underneath (a SwiftUI view with a background does that by itself). */
private fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }

/** SwiftUI's .position(x, y): this view centered on a point (dp) of its parent, which it fills. */
private fun Modifier.centeredAt(x: Float, y: Float): Modifier = layout { measurable, constraints ->
	val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
	layout(constraints.maxWidth, constraints.maxHeight) {
		p.place(x.dp.roundToPx() - p.width / 2, y.dp.roundToPx() - p.height / 2)
	}
}

/** Text that shrinks to fit (SwiftUI's .minimumScaleFactor). */
@Composable
private fun ScaledText(
	text: String, size: Float, minScale: Float, maxLines: Int, modifier: Modifier = Modifier,
	weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Center, color: Color = Color.Unspecified,
) {
	val c = if (color.isSpecified) color else LocalContentColor.current
	BasicText(
		text, modifier,
		style = TextStyle(color = c, fontSize = size.sp, fontWeight = weight, textAlign = align),
		maxLines = maxLines, overflow = TextOverflow.Ellipsis,
		autoSize = TextAutoSize.StepBased(minFontSize = (size * minScale).sp, maxFontSize = size.sp, stepSize = 0.5.sp),
	)
}

/** Shows `value` while there is one, with a transition in and out (keeps the last one while it goes away). */
@Composable
private fun <T : Any> Presented(value: T?, enter: EnterTransition, exit: ExitTransition, content: @Composable (T) -> Unit) {
	val last = remember { arrayOfNulls<Any>(1) }
	if (value != null) last[0] = value
	AnimatedVisibility(value != null, enter = enter, exit = exit) {
		@Suppress("UNCHECKED_CAST")
		(last[0] as? T)?.let { content(it) }
	}
}

// ---------------------------------------------------------------- root: login form or game interface

@Composable
fun RootView() {
	val m = GameModel
	val density = LocalDensity.current.density
	CompositionLocalProvider(LocalContentColor provides Theme.text) {
		Box(
			Modifier
				.fillMaxSize()
				// the whole window: map menus and drag targets use window coordinates (mobile.c)
				.onSizeChanged { m.setScreen(IntSize((it.width / density).roundToInt(), (it.height / density).roundToInt())) },
		) {
			if (m.gameVisible) {
				GameView()
			}
			if (m.loginVisible) {
				LoginView()
			}
		}
	}
}

@Composable
fun GameView() {
	val m = GameModel
	Box(Modifier.fillMaxSize()) {
		TouchSurface()	// the whole window

		val st = m.st
		if (st != null) {
			if (m.wide) {
				WideHUD(st)
			} else {
				Column(safeArea.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
					// the ⋯ menu takes the chat's place while it's open
					VitalsAndChat(st, chat = m.sheet == null && !m.drawerOpen)
					ChipsView(st)
					if (st.dialog && !m.landscape) CloseWindow(Modifier.align(Alignment.CenterHorizontally))
				}
			}

			if (st.dialog && m.wide) {
				// a tablet held sideways: the vitals are top middle
				Box(safeArea.padding(top = WIDE_BELOW_VITALS.dp), contentAlignment = Alignment.TopCenter) { CloseWindow() }
			} else if (st.dialog && m.landscape) {
				// between the vitals and the chat
				Box(safeArea.padding(top = 8.dp, start = 212.dp)) { CloseWindow() }
			}

			ActionButtons(st)
			Box(safeArea.padding(8.dp), contentAlignment = Alignment.BottomEnd) {
				SpellBar(st)
			}

			if (m.touchpad) {
				CursorView()
			}
		}

		if (m.toasts.isNotEmpty()) {
			// no touches: they go through to the map
			if (m.wide) {
				Box(safeArea.padding(top = (WIDE_BELOW_VITALS + 44).dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.TopCenter) {
					ToastStack(m.toasts, fromTop = true)
				}
			} else {
				// above the spell bar, left of the action buttons: never over the vitals, the chips or the chat.
				// In landscape in the corner, clear of your character, and above a hint (below).
				val bottom = if (!m.landscape) 102 else if (m.hint == null) 64 else 92
				Box(safeArea.padding(start = 8.dp, end = 84.dp, bottom = bottom.dp),
					contentAlignment = if (m.landscape) Alignment.BottomStart else Alignment.BottomCenter) {
					ToastStack(m.toasts, fromTop = false, alignment = if (m.landscape) Alignment.Start else Alignment.CenterHorizontally)
				}
			}
		}

		m.hint?.let { h ->
			// no touches: they go through to the map
			// above the one-row spell bar; on a tablet held sideways, bottom middle (minimap left, spell bar right)
			Box(safeArea.padding(8.dp).padding(bottom = if (m.landscape && !m.wide) 54.dp else 0.dp),
				contentAlignment = if (m.wide) Alignment.BottomCenter else Alignment.BottomStart) {
				Text(
					h, fontSize = 12.sp, color = hex(0xffe9a8),
					modifier = Modifier
						.background(Color(0.24f, 0.2f, 0.12f, 0.9f), RoundedCornerShape(8.dp))
						.padding(horizontal = 9.dp, vertical = 4.dp),
				)
			}
		}

		// An open panel or the ⋯ menu: a tap anywhere else closes it, and only that.
		// Only drawn here: TouchSurface underneath turns a quiet tap into closePanels()
		// (and a hold still opens the map's radial menu), so this takes no touches.
		AnimatedVisibility(m.sheet != null || m.drawerOpen, enter = fadeIn(tween(140)), exit = fadeOut(tween(140))) {
			Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (m.sheet != null) 0.18f else 0.001f)))
		}

		SheetHost()

		AnimatedContent(
			targetState = m.itemCard,
			contentKey = { it?.id },
			transitionSpec = {
				(fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.96f)) togetherWith
					(fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.96f))
			},
			label = "itemCard",
		) { card ->
			if (card != null) ItemCardView(card)
		}

		Box(safeArea.padding(8.dp), contentAlignment = Alignment.TopEnd) {
			if (m.wide && m.st != null) PanelButtons() else MenuButton()
		}

		val st2 = m.st
		if (st2 != null && (st2.net != 0 || st2.exited)) {
			Box(safeArea, contentAlignment = Alignment.Center) {
				SessionBanner(st2)
			}
		}

		m.menu?.let { menu ->
			ContextMenuView(menu)
		}

		val st3 = m.st
		Presented(
			if (st3 != null) m.assign else null,
			enter = fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.95f),
			exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.95f),
		) { a ->
			m.st?.let { AssignView(a, it) }
		}

		m.radial?.let { r ->
			RadialMenuView(r)
		}
	}
}

// ---------------------------------------------------------------- vitals, buffs, chips

/** 950, 4.3k, 12k, 1.2M: short enough for the vitals box */
fun compactNumber(n: Int): String {
	fun f(x: Double, unit: String) = (if (x < 10) "%.1f".format(x) else "%.0f".format(x)) + unit
	return when {
		n >= 1_000_000 -> f(n / 1_000_000.0, "M")
		n >= 1_000 -> f(n / 1_000.0, "k")
		else -> "$n"
	}
}

/** a dim label and its value ("WV 12"), or with valueFirst the value first ("4.3k xp to rank") */
private fun stat(a: String, b: String, valueFirst: Boolean = false) = buildAnnotatedString {
	withStyle(SpanStyle(color = if (valueFirst) Theme.text else Theme.dim)) { append(a) }
	withStyle(SpanStyle(color = if (valueFirst) Theme.dim else Theme.text)) { append(b) }
}

/** A buff's icon in a ring that runs out with it: green, then yellow under 70%, orange at 50%, red at 25%. */
@Composable
private fun BuffIcon(nr: Int, left: Int) {	// left: 0..16
	val f = left.coerceIn(0, 16) / 16f
	val color = if (f > 0.7f) hex(0x4cc35a) else if (f > 0.5f) hex(0xe6cf3c) else if (f > 0.25f) hex(0xec8a2c) else hex(0xe0443a)
	val shown by animateFloatAsState(f, tween(400), label = "buff")
	Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
		Canvas(Modifier.size(24.dp)) {
			val w = 2.dp.toPx()
			drawCircle(color.copy(alpha = 0.22f), style = Stroke(w))
			drawArc(color, startAngle = -90f, sweepAngle = 360f * shown, useCenter = false, style = Stroke(w, cap = StrokeCap.Round))
		}
		SpriteView(nr, size = 16.dp, trim = true)
	}
}

private val speedNames = listOf("Slow", "Normal", "Fast")

/** Movement speed beside the name: three chevrons, one lit for slow, two for normal, all three
 *  for fast (st.speed 0 slow, 1 normal, 2 fast). A tap goes to the next, fast back to slow. */
@Composable
private fun SpeedButton(st: GameState) {
	val m = GameModel
	var shown by remember { mutableStateOf<Int?>(null) }	// the speed just tapped, until the server's state agrees
	LaunchedEffect(st.speed) { if (st.speed == shown) shown = null }
	LaunchedEffect(shown) { if (shown != null) { delay(1500); shown = null } }
	val sp = shown ?: if (st.speed in 0..2) st.speed else 1
	val shape = RoundedCornerShape(5.dp)
	Row(
		Modifier
			.height(16.dp)
			.clip(shape)
			.border(1.dp, Theme.line.copy(alpha = 0.7f), shape)
			.clickable {
				val n = (sp + 1) % 3
				m.q(Op.BUTTON, 2 - n)	// button_command: 0 fast (F1), 1 normal (F2), 2 slow (F3)
				shown = n
				m.showHint("🏃 ${speedNames[n]}")
			}
			.padding(horizontal = 5.dp)
			.semantics { contentDescription = "Speed: ${speedNames[sp]}" },
		horizontalArrangement = Arrangement.spacedBy(0.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		for (i in 0..2)
			Text("›", fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp,
				color = if (i <= sp) Theme.accent else Theme.dim.copy(alpha = 0.35f))
	}
}

@Composable
internal fun VitalsView(st: GameState) {
	val shape = RoundedCornerShape(10.dp)
	Column(
		Modifier
			.width(196.dp)
			.background(Theme.chrome, shape)
			.border(1.dp, Theme.line.copy(alpha = 0.55f), shape)
			.padding(horizontal = 8.dp, vertical = 6.dp),
		verticalArrangement = Arrangement.spacedBy(3.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Text(st.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent, maxLines = 1,
				overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
			Spacer(Modifier.width(4.dp))
			SpeedButton(st)
			Spacer(Modifier.weight(1f).widthIn(min = 4.dp))
			Text(st.rank, fontSize = 10.sp, color = Theme.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		Bar("HP", st.hp, listOf(hex(0xe0584a), hex(0xa8322a)))
		Bar("End", st.end, listOf(hex(0xd9c25a), hex(0xa08a2c)))
		Bar("Mana", st.mana, listOf(hex(0x5a8fe0), hex(0x2f5aa8)))
		// experience toward the next rank, then weapon / armor value and what the rank still needs
		val progress = if (st.rankNext > 0 && st.rankTo > st.rankFrom)
			((st.exp - st.rankFrom).toFloat() / (st.rankTo - st.rankFrom)).coerceIn(0f, 1f) else 1f
		val shown by animateFloatAsState(progress, tween(200), label = "rank")
		Box(Modifier.fillMaxWidth().height(3.dp).background(hex(0x2a2630), RoundedCornerShape(2.dp))) {
			Box(Modifier.fillMaxWidth(shown).height(3.dp).background(Theme.accent, RoundedCornerShape(2.dp)))
		}
		Row(verticalAlignment = Alignment.CenterVertically) {
			Text(stat("WV ", "${st.weapon}") , fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
			Spacer(Modifier.width(6.dp))
			Text(stat("AV ", "${st.armor}"), fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
			Spacer(Modifier.weight(1f).widthIn(min = 4.dp))
			Text(if (st.rankNext > 0) stat(compactNumber(st.rankNext), " xp to rank", valueFirst = true) else stat("Top rank", ""),
				fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
		}
		if (st.buffs.isNotEmpty()) {
			// seven 24 dp columns, 2 dp apart
			Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
				st.buffs.withIndex().chunked(7).forEach { row ->
					Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
						row.forEach { (i, nr) ->
							BuffIcon(nr, st.buffLeft.getOrNull(i) ?: 16)
						}
					}
				}
			}
		}
	}
}

/** The quest guide's arrow (the Quests tab's Track): which way the quest's item, then its giver, is.
 *  A tap goes on to the giver (or stops, at the giver); ✕ stops. */
@Composable
private fun TrackChip(t: QuestTrack) {
	val m = GameModel
	val here = t.dist in 0..1
	val color = trackColor(if (t.giver) "giver" else if (t.step > 0) "step" else "item")
	Row(
		Modifier
			.background(hex(0x14121a).copy(alpha = 0.85f), CircleShape)
			.border(1.dp, color.copy(alpha = 0.8f), CircleShape)
			.padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Row(
			Modifier.clickable(interactionSource = null, indication = null) { m.trackTap(t.key) },
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			if (here) {
				Text("✓", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = color, modifier = Modifier.width(20.dp))
			} else {
				// an arrow pointing up, turned the way to go (SF Symbols' location.north.fill on iOS)
				Canvas(Modifier.size(20.dp).alpha(if (t.dist < 0) 0.3f else 1f)) {
					rotate(t.angle) {
						val w = size.width; val h = size.height
						drawPath(Path().apply {
							moveTo(w * 0.5f, h * 0.08f); lineTo(w * 0.86f, h * 0.9f)
							lineTo(w * 0.5f, h * 0.7f); lineTo(w * 0.14f, h * 0.9f); close()
						}, color)
					}
				}
			}
			Column {
				Text((if (t.giver) "Giver · " else if (t.step > 0) "Step ${t.step} of ${t.steps} · " else t.what + " · ") + t.title,
					fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				val tail = if (t.step > 0) " · tap to skip" else if (t.next) " · tap for the giver" else ""
				Text(
					when {
						here -> "You're there$tail"
						t.dist < 0 -> "…"
						else -> "${t.dist} tile${if (t.dist == 1) "" else "s"} away$tail"
					},
					fontSize = 11.sp, color = Theme.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
			}
		}
		Text("✕", fontSize = 15.sp, modifier = Modifier.clickable { m.trackStop() }.padding(horizontal = 4.dp))
	}
}

internal fun trackColor(kind: String): Color = when (kind) {
	"giver" -> hex(0x8fd47a)
	"step" -> hex(0xffae5c)
	else -> hex(0x8fb4ff)
}

/** The tracked quest's records on a map (the Map panel, the docked minimap): its steps (numbered),
 *  item and giver, the one the arrow points at ringed; those beyond the edge are pinned to it.
 *  ui_minimap's picture has you in the middle, world x down and world y across. */
@Composable
internal fun TrackMarkers(size: Int, side: Dp, pan: Pair<Int, Int> = 0 to 0) {	// pan: a dragged map's middle from you (ui_minimap_view)
	val t = GameModel.track ?: return
	val me = t.me ?: return
	Box(Modifier.size(side)) {
		val s = side.value / size; val half = side.value / 2; val lim = half - 8
		for (p in t.points.sortedBy { it.current }) {	// the current one last: on top
			var dx = (p.y - me.second - pan.first) * s; var dy = (p.x - me.first - pan.second) * s
			val out = abs(dx) > lim || abs(dy) > lim
			if (out) { val k = lim / max(abs(dx), abs(dy)); dx *= k; dy *= k }
			val d = if (p.current) 13f else 10f
			Box(
				Modifier
					.offset((half + dx - d / 2).dp, (half + dy - d / 2).dp)
					.size(d.dp)
					.alpha(if (out) 0.65f else 1f)
					.background(trackColor(p.kind), CircleShape)
					.border(if (p.current) 2.dp else 1.dp, if (p.current) Color.White else Color.Black.copy(alpha = 0.7f), CircleShape),
				contentAlignment = Alignment.Center,
			) {
				if (p.kind == "step") Text("${p.n}", fontSize = 8.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold, color = Color.Black)
			}
		}
	}
}

@Composable
internal fun ChipsView(st: GameState) {
	val m = GameModel
	val chipBg = hex(0x14121a).copy(alpha = 0.85f)
	// blocksMap: a tap that misses a chip's button isn't one on the map behind it
	Column(Modifier.blocksMap("chips"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
		m.track?.let { TrackChip(it) }
		if (st.targetNr != 0) {
			Row(
				Modifier
					.background(chipBg, CircleShape)
					.border(1.dp, hex(0xc0605a), CircleShape)
					.padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
				horizontalArrangement = Arrangement.spacedBy(6.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				// look at them, wherever they've run to
				Text("🔍", fontSize = 15.sp, modifier = Modifier.clickable { m.q(Op.LOOK_CHAR); Haptics.tap() }.padding(horizontal = 2.dp))
				Text("🎯", fontSize = 13.sp)
				if (st.targetBadge != 0) SpriteView(st.targetBadge, size = 18.dp, trim = true)	// their rank insignia
				Text(st.target.ifEmpty { "Selected" }, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text("✕", fontSize = 15.sp, modifier = Modifier.clickable { m.q(Op.UNTARGET) }.padding(horizontal = 4.dp))
			}
		}
		if (st.citem != 0) {
			Row(
				Modifier
					.background(chipBg, CircleShape)
					.border(1.dp, Theme.line, CircleShape)
					.radialPress("hand", tap = { putInBag() }) {
						listOf(
							RadialItem("🎒") { putInBag() },
							RadialItem("🗑️", danger = true) { confirmTrash() },
						)
					}
					.padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
				horizontalArrangement = Arrangement.spacedBy(6.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				SpriteView(st.citem, size = 28.dp)
				Text("In hand", fontSize = 13.sp, fontWeight = FontWeight.Bold)
			}
		}
	}
}

private fun putInBag() {
	val m = GameModel
	if (m.sheet != Sheet.BAG) m.toggleSheet(Sheet.BAG)
	m.showHint("Tap a bag slot to put it there (drop it: hold the ground)")
}

// ---------------------------------------------------------------- the last chat lines

/** closes the open game window */
@Composable
private fun CloseWindow(modifier: Modifier = Modifier) {
	Text(
		"✕ Close window", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
		modifier = modifier
			.background(Theme.button, CircleShape)
			.border(1.dp, Theme.line, CircleShape)
			.clickable { GameModel.q(Op.KEY, 27) }
			.padding(horizontal = 14.dp, vertical = 8.dp),
	)
}

/** the newest chat lines, without what the item card or a notice popup shows */
private fun GameModel.lastChat(count: Int): List<LogLine> =
	log.filter { it.id !in cardLines && !it.notice && it.id !in quietLines }.takeLast(count)

/** The vitals, and right of them (phones, and a tablet held upright) the chat box: as tall as
 *  they are and as wide as the screen leaves. In landscape it ends above the action buttons,
 *  which reach higher there. */
@Composable
private fun VitalsAndChat(st: GameState, chat: Boolean) {
	val m = GameModel
	val maxWidth = if (m.landscape) 300.dp else 520.dp
	val maxHeight = if (m.landscape) max(56, m.screenSize.height - 315).dp else Dp.Infinity
	Layout(
		content = {
			VitalsView(st)
			if (chat) CornerChat()
		},
		modifier = Modifier.fillMaxWidth(),
	) { parts, c ->
		val vitals = parts[0].measure(c.copy(minWidth = 0, minHeight = 0))
		val w = min(c.maxWidth - vitals.width - 8.dp.roundToPx(), maxWidth.roundToPx())
		val h = if (maxHeight == Dp.Infinity) vitals.height else min(vitals.height, maxHeight.roundToPx())
		val box = if (w > 0) parts.getOrNull(1)?.measure(Constraints.fixed(w, h)) else null
		layout(c.maxWidth, vitals.height) {
			vitals.place(0, 0)
			box?.place(c.maxWidth - w, 0)
		}
	}
}

/** The chat box in the top right corner: the newest line at the bottom, long ones wrapped. The
 *  oldest fade out under the ⋯ button, which MenuButton draws in its corner. Tap it for the Chat panel. */
@Composable
private fun CornerChat() {
	val m = GameModel
	val shape = RoundedCornerShape(10.dp)
	Box(
		Modifier
			.fillMaxSize()
			.blocksMap("chat")
			.background(Theme.chrome, shape)
			.border(1.dp, Theme.line.copy(alpha = 0.55f), shape)
			.onTap { m.toggleSheet(Sheet.CHAT) },
	) {
		Column(
			Modifier
				.fillMaxSize()
				.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
				.drawWithContent {
					drawContent()
					// the top line or two fade out, and nothing shows behind the ⋯
					val h = 34.dp.toPx(); val w = 52.dp.toPx(); val x = size.width - w
					drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = h * 0.1f, endY = h),
						size = Size(size.width, h), blendMode = BlendMode.DstOut)
					drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = x, endX = x + 16.dp.toPx()),
						topLeft = Offset(x, 0f), size = Size(w, h), blendMode = BlendMode.DstOut)
				}
				.clipToBounds()
				.wrapContentHeight(Alignment.Bottom, unbounded = true)	// what doesn't fit goes out at the top
				.padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
		) {
			m.lastChat(16).forEach { l ->
				key(l.id) {
					Text(l.text.ifEmpty { " " }, color = Theme.logColor(l.font), fontSize = 11.sp, lineHeight = 13.sp)
				}
			}
		}
	}
}

/** A tablet held sideways: a few lines, cut where they don't fit. */
@Composable
internal fun MiniChat(count: Int = 3) {	// lines shown
	val m = GameModel
	val lines = m.lastChat(count)
	if (lines.isNotEmpty()) {
		val shape = RoundedCornerShape(10.dp)
		Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
			Column(
				Modifier
					.widthIn(max = 520.dp)
					.fillMaxWidth()
					.background(hex(0x0a090e).copy(alpha = 0.6f), shape)
					.border(1.dp, Theme.line.copy(alpha = 0.35f), shape)
					.onTap { m.toggleSheet(Sheet.CHAT) }
					.padding(horizontal = 8.dp, vertical = 5.dp),
				verticalArrangement = Arrangement.spacedBy(1.dp),
			) {
				lines.forEach { l ->
					key(l.id) {
						Text(
							l.text.ifEmpty { " " }, color = Theme.logColor(l.font), maxLines = 1, overflow = TextOverflow.Ellipsis,
							fontSize = 12.sp, fontFamily = FontFamily.Monospace,
						)
					}
				}
			}
		}
	}
}

// ---------------------------------------------------------------- notices

/** Notices (mobile_ui.c: is_notice) as brief popups above the spell bar (on a tablet held sideways
 *  below the vitals: fromTop), newest at the bottom. */
@Composable
private fun ToastStack(toasts: List<Toast>, fromTop: Boolean, alignment: Alignment.Horizontal = Alignment.CenterHorizontally) {
	Column(horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(5.dp)) {
		toasts.forEach { t ->
			key(t.id) {
				val shown = remember { MutableTransitionState(false).apply { targetState = true } }
				AnimatedVisibility(shown, enter = fadeIn() + slideInVertically { if (fromTop) -it else it }) {
					Text(
						t.text,
						fontSize = 13.sp, fontWeight = FontWeight.Medium,
						color = Theme.logColor(t.font),
						textAlign = TextAlign.Center,
						maxLines = 3, overflow = TextOverflow.Ellipsis,
						modifier = Modifier
							.widthIn(max = 420.dp)
							.background(hex(0x0a090e).copy(alpha = 0.78f), CircleShape)
							.border(1.dp, Theme.logColor(t.font).copy(alpha = 0.35f), CircleShape)
							.padding(horizontal = 12.dp, vertical = 6.dp),
					)
				}
			}
		}
	}
}

// ---------------------------------------------------------------- item card

/** What a 🔍 on an item said, on the main screen: beside an open panel when
 *  there's room, otherwise over it. Tap it to close it. */
@Composable
private fun ItemCardView(card: ItemCard) {
	val m = GameModel
	val w = m.screenSize.width.toFloat()
	val h = m.screenSize.height.toFloat()
	val room = if (m.sheet != null) w - m.sheetWidth else w	// left of the open panel
	val fits = room >= 300
	val width = min(360f, (if (fits) room else w) - 24)
	val shape = RoundedCornerShape(12.dp)
	Box(safeArea.padding(top = if (m.wide) WIDE_BELOW_VITALS.dp else 70.dp)) {
		Box(
			(if (fits) Modifier.widthIn(max = room.dp) else Modifier).fillMaxWidth(),
			contentAlignment = Alignment.TopCenter,
		) {
			Column(
				Modifier
					.width(max(200f, width).dp)
					.shadow(8.dp, shape)
					.background(Theme.panel.copy(alpha = 0.96f), shape)
					.border(1.dp, Theme.line.copy(alpha = 0.8f), shape)
					.onTap { m.closeItemCard() }
					.padding(10.dp),
				verticalArrangement = Arrangement.spacedBy(6.dp),
			) {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
					if (card.sprite != 0) SpriteView(card.sprite, size = 32.dp)
					Text(
						card.title ?: "Item", fontFamily = FontFamily.Serif, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
						color = Theme.accent, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
					)
					Spacer(Modifier.width(4.dp))
					Text("✕", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Theme.dim)
				}
				Column(
					Modifier.heightIn(max = max(120f, h * 0.45f).dp).verticalScroll(rememberScrollState()),
					verticalArrangement = Arrangement.spacedBy(2.dp),
				) {
					card.lines.forEach { l ->
						key(l.id) {
							Text(l.text.ifEmpty { " " }, color = Theme.logColor(l.font), fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
						}
					}
				}
				val st = m.st
				val acts = if (st != null) itemCardActions(card, st) else emptyList()
				if (acts.isNotEmpty()) {
					Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
						acts.forEach { (label, act) ->
							SmallButton(label) {
								m.closeItemCard()
								act()
								Haptics.tap()
							}
						}
					}
				}
			}
		}
	}
}

/** What the item card offers for the slot it was looked at in: the rarer things
 *  that used to be in the slot's hold menu. (label, action) */
private fun itemCardActions(card: ItemCard, st: GameState): List<Pair<String, () -> Unit>> {
	val m = GameModel
	val out = itemCardSlotActions(card, st).toMutableList()
	// holding an item and knowing Identify: cast it (the server identifies the held
	// item, skill_identify), its properties coming back on a new card
	val id = st.identifySkill
	if (st.citem != 0 && id != null) {
		val held = st.citem
		out.add("🔮 Identify" to { m.lookItem(held) { m.q(Op.SKILL, id.id - 100, 0) } })
	}
	return out
}

private fun itemCardSlotActions(card: ItemCard, st: GameState): List<Pair<String, () -> Unit>> {
	val m = GameModel
	val src = card.source ?: return emptyList()
	val out = ArrayList<Pair<String, () -> Unit>>()
	fun add(label: String, act: () -> Unit) { out.add(label to act) }
	// still the item that was looked at (the bag can change under the card)
	fun there(list: List<List<Int>>, i: Int) = card.sprite != 0 && (list.getOrNull(i)?.getOrNull(0) ?: 0) == card.sprite
	when (src) {
		is ItemSource.Inv -> {
			val i = src.i
			if (!there(st.inv, i)) return emptyList()
			val shop = st.shop != 0 && st.shop < 110
			add(if (shop) "💰 Sell" else "✂️ Split") { m.q(Op.INV, i, ItemAction.SPLIT_SELL) }
			add("📌 Spell button") {
				m.q(Op.INV, i, ItemAction.SHORTCUT)
				m.startAssign("Bag item", card.sprite)
			}
			if (st.shrine) add("🙏 Shrine") { m.q(Op.INV, i, ItemAction.DONATE) }
		}
		is ItemSource.Worn -> {
			val n = src.slot
			if (!there(st.worn, n)) return emptyList()
			add("📌 Spell button") {
				m.q(Op.WORN, n, ItemAction.SHORTCUT)
				m.startAssign("Equipment", card.sprite)
			}
		}
		is ItemSource.Ware -> {
			val i = src.i
			val sh = st.shopInfo
			if (sh == null || !there(sh.items, i)) return emptyList()
			val pr = sh.items.getOrNull(i)?.getOrNull(1) ?: 0
			if (sh.kind == ShopInfo.Kind.LOOT) {
				add("✋ Take") { m.q(Op.SHOP, i, ShopAction.TAKE) }
			} else if (st.citem == 0) {
				add("🪙 Buy") { m.q(Op.SHOP, i, ShopAction.TAKE) }
				if (sh.cur == 0 && pr > 0) add("🔟 Buy ten") { m.q(Op.SHOP, i, ShopAction.TAKE_TEN) }
			}
		}
		is ItemSource.Depot -> {
			val i = src.i
			val sh = st.shopInfo
			if (sh == null || !there(sh.items, i) || st.citem != 0) return emptyList()
			add("✋ Take") { m.q(Op.DEPOT, i, 0) }
		}
		is ItemSource.ShopInv -> {
			val i = src.i
			val sh = st.shopInfo
			if (sh == null || !there(st.inv, i) || st.citem != 0) return emptyList()
			if (sh.kind == ShopInfo.Kind.SMITH) add("🔨 To the smith") { m.q(Op.SMITH_PUT, i) }
			else add(if (sh.kind == ShopInfo.Kind.DEPOT) "🏦 Store" else "💰 Sell") { m.q(Op.QSHOP, i) }
		}
		is ItemSource.Smith -> {
			val i = src.i
			val sh = st.shopInfo
			if (sh == null || !there(sh.slots, i) || st.citem != 0) return emptyList()
			add("🎒 Take back") { m.q(Op.SMITH, i, SmithAction.TAKE_BACK) }
		}
	}
	return out
}

// ---------------------------------------------------------------- ⋯ menu

private class Entry(
	val id: String,	// its label
	val icon: String,
	val on: Boolean,
	val act: () -> Unit,
)

/** The menu in the top right corner: three dots in the corner of the chat box, which turns into the
 *  menu's buttons while it's open. */
@Composable
private fun MenuButton() {
	val m = GameModel
	Box(contentAlignment = Alignment.TopEnd) {
		AnimatedVisibility(
			m.drawerOpen,
			enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.92f, transformOrigin = TransformOrigin(1f, 0f)),
			exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.92f, transformOrigin = TransformOrigin(1f, 0f)),
		) {
			MenuGrid()
		}
		if (!m.drawerOpen) MenuDots()
	}
}

/** Just the dots in the chat box's corner; a button of its own where there is no chat box (a panel is open). */
@Composable
private fun MenuDots() {
	val m = GameModel
	val bare = m.st != null && m.sheet == null
	val shape = RoundedCornerShape(10.dp)
	Box(
		Modifier
			.size(46.dp, 42.dp)
			.background(if (bare) Color.Transparent else Theme.button, shape)
			.border(1.dp, if (bare) Color.Transparent else Theme.line, shape)
			.clip(shape)
			.clickable { m.drawerOpen = true }
			.semantics { contentDescription = "Menu" },
		contentAlignment = Alignment.Center,
	) {
		Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			repeat(3) { Box(Modifier.size(4.dp).background(Theme.accent, CircleShape)) }
		}
		ChatBadges(Modifier.align(Alignment.TopEnd).padding(if (bare) 6.dp else 3.dp), dot = 6)	// chat waiting
	}
}

/** The open menu: the buttons in the chat box's place (in landscape two rows, there's less height),
 *  with a ✕ where the dots were. */
@Composable
private fun MenuGrid() {
	val m = GameModel
	val list = listOf(
		Entry("Bag", "🎒", m.sheet == Sheet.BAG) { m.toggleSheet(Sheet.BAG) },
		Entry("Hero", "📜", m.sheet == Sheet.HERO) { m.toggleSheet(Sheet.HERO) },
		Entry("Chat", "💬", m.sheet == Sheet.CHAT) { m.toggleSheet(Sheet.CHAT) },
		Entry("Map", "🗺️", m.sheet == Sheet.MAP) { m.toggleSheet(Sheet.MAP) },
		// the server's toggles, lit while on (once its reply told which); the menu stays open
		Entry("Fightback", "⚔️", m.st?.fightback == 1) { m.sayAloud("/fightback") },
		Entry("Ignore spells", "🔮", m.st?.spellIgnore == 1) { m.sayAloud("/spellignore") },
		Entry("Settings", "⚙️", m.sheet == Sheet.SETTINGS) { m.toggleSheet(Sheet.SETTINGS) },
		Entry("Close window", "✕", false) { m.q(Op.KEY, 27); m.drawerOpen = false },
	)
	val cols = if (m.landscape) 5 else 3
	// as wide as the chat box: what the vitals (196) leave
	val width = if (m.landscape) 300 else min(240, max(168, m.screenSize.width - 220))
	val shape = RoundedCornerShape(10.dp)
	Column(
		Modifier
			.width(width.dp)
			.shadow(4.dp, shape)
			.background(hex(0x0a090e).copy(alpha = 0.94f), shape)
			.border(1.dp, Theme.line, shape)
			.swallowTouches()	// a tap between the buttons doesn't close it
			.padding(5.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp),
	) {
		val cells = buildList<Entry?> { addAll(list); add(cols - 1, null) }	// null: the ✕, where the dots were
		cells.chunked(cols).forEach { row ->
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				row.forEach { e -> MenuCell(e, Modifier.weight(1f)) }
				repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
			}
		}
	}
}

/** One of the menu's buttons; null: the ✕ that closes it. */
@Composable
private fun MenuCell(e: Entry?, modifier: Modifier) {
	val m = GameModel
	val shape = RoundedCornerShape(8.dp)
	if (e == null) {
		Box(
			modifier.height(46.dp).clip(shape).clickable { m.drawerOpen = false }.semantics { contentDescription = "Close the menu" },
			contentAlignment = Alignment.Center,
		) {
			Text("✕", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent)
		}
		return
	}
	Box(
		modifier
			.height(46.dp)
			.background(if (e.on) hex(0x5b4d2a) else Theme.button, shape)
			.border(1.dp, if (e.on) Theme.accent else Theme.line, shape)
			.clip(shape)
			.clickable(onClick = e.act)
			.semantics { contentDescription = e.id },
		contentAlignment = Alignment.Center,
	) {
		Column(Modifier.padding(horizontal = 1.dp), horizontalAlignment = Alignment.CenterHorizontally) {
			Text(e.icon, fontSize = 17.sp, lineHeight = 20.sp)
			ScaledText(e.id, 9f, 0.7f, maxLines = if (' ' in e.id) 2 else 1, weight = FontWeight.Medium)
		}
		if (e.id == "Chat") ChatBadges(Modifier.align(Alignment.TopEnd).padding(3.dp), dot = 6)
	}
}

// ---------------------------------------------------------------- drag an action button onto the map

private class Drag(
	val kind: Int,
	val from: Offset,
	val to: Offset,
	val aim: Offset? = null,	// what it's aimed at, above the finger (ui_drag)
	val label: String = "",
	val ok: Boolean = false,
)

private class ActionKind(val kind: Int, val color: Color, val name: String)

private val actionKinds = listOf(
	ActionKind(1, hex(0x6a9ad8), "Select"), ActionKind(2, hex(0xc8b46e), "Use"), ActionKind(3, hex(0xe0705f), "Attack"),
)

/** Shift/Ctrl/Alt-clicking, the touch way: drag Select (Alt), Use (Shift) or
 *  Attack / Give (Ctrl) onto the map. It aims a little above the finger, where
 *  the game draws a box on the target (ui_drag); letting go does it. */
private class ActionButtonsState {
	private val m = GameModel
	var st: GameState = GameState()
	var drag by mutableStateOf<Drag?>(null)
	val centers = HashMap<Int, Offset>()
	private val taps = HashMap<Int, List<Double>>()	// triple-tap Attack / Use: switch to Blast / Pent and back
	/** The Attack button is a Blast button (not while holding something: that's Give). */
	val blasting: Boolean get() = m.blastMode && st.blastSkill != null && st.citem == 0

	/** What ui_drag does for this button: the Attack button switched to Blast is kind 4. */
	fun dragKind(kind: Int): Int = if (kind == 3 && blasting) 4 else kind

	private fun call(kind: Int, p: Offset, phase: Int): JSONObject =
		parseJson(Native.uiDrag(kind, p.x, p.y, phase)) ?: JSONObject()

	/** start: where the finger went down; p: where it is now (dp in the window) */
	fun moved(kind: Int, start: Offset, p: Offset) {
		if (drag == null) {
			Haptics.tap()
			m.mapTouched()	// touch play: the touchpad's cursor steps aside
			val c = centers[kind] ?: start
			m.claimMapTouch(Rect(c.x - 37, c.y - 37, c.x + 37, c.y + 37))	// never a walk as well
			drag = Drag(kind, c, start)
		}
		val d = drag ?: return
		if (d.kind != kind) return
		val dist = hypot(p.x - start.x, p.y - start.y)
		if (dist < 12 && d.label.isEmpty()) return
		val r = call(dragKind(kind), p, 0)
		val aim = if (r.has("ax") && r.has("ay")) Offset(r.optDouble("ax").toFloat(), r.optDouble("ay").toFloat()) else null
		val (ok, label) = describe(dragKind(kind), r)
		if (ok && label != d.label) Haptics.select()	// a little tick when a new target is under the finger
		drag = Drag(d.kind, d.from, p, aim, label, ok)
	}

	/** the finger went away without lifting (Android took the touch): nothing happens */
	fun cancelled(kind: Int) {
		val d = drag ?: return
		if (d.kind != kind) return
		drag = null
		call(dragKind(kind), Offset.Zero, 2)
	}

	fun ended(kind: Int, p: Offset) {
		val d = drag ?: return
		drag = null
		val dk = dragKind(kind)
		if (d.label.isNotEmpty() && dk == 4) {
			// Blast dragged onto someone: select them, then cast
			val b = st.blastSkill
			if (d.ok && call(4, p, 1).optInt("sent") == 1 && b != null) {
				m.q(Op.SKILL, b.id - 100, 0)
				Haptics.tap()
			} else {
				call(4, Offset.Zero, 2)
			}
			later(0.08) { m.poll() }
		} else if (d.label.isNotEmpty()) {
			call(kind, p, 1)
			later(0.08) { m.poll() }
		} else if (kind == 3 && st.citem == 0 && attackTapped()) {
			call(kind, Offset.Zero, 2)
		} else if (kind == 2 && useTapped()) {
			call(kind, Offset.Zero, 2)
		} else if (kind == 2 && m.pentMode) {
			// a tap on Pent: off to the nearest unlit pentagram
			call(kind, Offset.Zero, 2)
			pentNext()
		} else if (dk == 4) {
			// a tap on Blast: cast it on your target, or on whoever you're fighting
			call(kind, Offset.Zero, 2)
			val b = st.blastSkill
			if ((st.targetNr == 0 && st.attackNr == 0) || b == null) {
				m.showHint("Select someone first (🎯), or drag Blast onto them")
				return
			}
			m.q(Op.SKILL, b.id - 100, 2)
			Haptics.tap()
		} else if (kind == 1) {
			// a tap, no drag: the nearest enemy, then the next one on each tap
			call(kind, Offset.Zero, 2)
			targetNext()
		} else {
			call(kind, Offset.Zero, 2)
			m.showHint("Drag ${actionKinds[kind - 1].name} onto " +
				(if (kind == 2) "an item (or the ground, to drop what you hold)" else "someone on the map"))
		}
	}

	/** A tap on Attack / Blast: the third one in a row switches between them
	 *  (true: this tap did that, and does nothing else). */
	private fun attackTapped(): Boolean {
		if (!tripleTap(3)) return false
		if (st.blastSkill == null) {
			m.blastMode = false
			m.showHint("You don't know Blast")
			return true
		}
		m.blastMode = !m.blastMode
		Haptics.tap(Haptics.MEDIUM)
		m.showHint(if (m.blastMode) "💥 Blast button: tap to cast on your target, drag onto someone. Triple-tap for Attack"
			else "⚔️ Attack button. Triple-tap for Blast")
		return true
	}

	/** A tap on Use / Pent: the third one in a row switches between them
	 *  (true: this tap did that, and does nothing else). */
	private fun useTapped(): Boolean {
		if (!tripleTap(2)) return false
		m.pentMode = !m.pentMode
		Haptics.tap(Haptics.MEDIUM)
		m.showHint(if (m.pentMode) "⭐ Pent button: tap to go to the nearest unlit pentagram, drag to use. Triple-tap for Use"
			else "✋ Use button. Triple-tap for Pent")
		return true
	}

	/** This tap on the button is the third in a row */
	private fun tripleTap(kind: Int): Boolean {
		val t = now()
		val list = (taps[kind] ?: emptyList()).filter { t - it < 0.8 } + t
		taps[kind] = if (list.size >= 3) emptyList() else list
		return list.size >= 3
	}

	/** Walk to the nearest unlit pentagram in sight and use it (as a click on it) */
	private fun pentNext() {
		val o = parseJson(Native.uiPentNext()) ?: return
		val unlit = o.optInt("unlit")
		val lit = o.optInt("lit")
		if (unlit <= 0) {
			m.showHint(if (lit > 0) "Every pentagram in sight is lit" else "No pentagram in sight")
			return
		}
		Haptics.select()
		if (o.optInt("skip") > 0) m.showHint("Trying the next nearest pentagram")
		later(0.08) { m.poll() }
	}

	private fun targetNext() {
		val o = parseJson(Native.uiTargetNext()) ?: return
		val count = o.optInt("count")
		if (count <= 0) {
			m.showHint("No enemies in sight")
			return
		}
		Haptics.select()
		val name = o.optString("name").ifEmpty { "enemy" }
		val rank = o.optInt("rank", 1)
		m.showHint(if (count > 1) "🎯 $name ($rank of $count, tap for the next)" else "🎯 $name")
		later(0.08) { m.poll() }
	}

	companion object {
		fun describe(kind: Int, r: JSONObject): Pair<Boolean, String> {
			if (r.optInt("map") != 1) return false to "Drag onto the map"
			val ch = r.optJSONObject("ch")
			val name = ch?.optString("name")?.ifEmpty { null } ?: "someone"
			val isSelf = ch?.optInt("self") == 1
			val selected = ch?.optInt("selected") == 1
			val holding = r.optInt("holding") == 1
			return when (kind) {
				1 -> {
					if (ch != null) true to (if (selected) "🎯 Unselect $name" else "🎯 Select " + (if (isSelf) "yourself" else name))
					else true to "🎯 Clear selection"
				}
				2 -> {
					val item = r.optJSONObject("item")
					if (item != null) {
						val usable = item.optInt("usable") == 1
						true to (if (usable) "⚙️ Use" else if (holding) "✋ Swap with hand" else "✋ Pick up")
					} else if (holding) true to "⬇️ Drop here"
					else false to "Nothing to use here"
				}
				4 -> {
					if (ch != null && !isSelf) true to "💥 Blast $name"
					else false to "No one to blast here"
				}
				else -> {
					if (ch != null && !isSelf) true to (if (holding) "🎁 Give to $name" else "⚔️ Attack $name")
					else false to (if (holding) "Give to whom?" else "No one to attack here")
				}
			}
		}
	}
}

@Composable
private fun ActionButtons(st: GameState) {
	val m = GameModel
	val ab = remember { ActionButtonsState() }
	ab.st = st
	Box(Modifier.fillMaxSize()) {
		val d = ab.drag
		if (d != null && d.label.isNotEmpty()) {
			DragFeedback(d)	// window coordinates, like the touches
		}

		// no spacing: each button's touch area (below) reaches 5 dp past its
		// circle, so the buttons still sit 10 dp apart with no gap between them
		Box(
			safeArea.padding(end = 5.dp, bottom = if (m.landscape && !m.wide) 58.dp else 99.dp),	// above the spell bar
			contentAlignment = Alignment.BottomEnd,
		) {
			Column(Modifier.blocksMap("actions")) {
				actionKinds.forEach { k ->
					key(k.kind) { ActionButton(ab, k.kind, k.color) }
				}
			}
		}
	}
}

/** The dashed line from the button to the finger, and what letting go would do, over the target box. No touches. */
@Composable
private fun DragFeedback(d: Drag) {
	val m = GameModel
	val color = actionKinds[d.kind - 1].color
	Box(Modifier.fillMaxSize()) {
		Canvas(Modifier.fillMaxSize()) {
			val from = Offset(d.from.x.dp.toPx(), d.from.y.dp.toPx())
			val to = Offset(d.to.x.dp.toPx(), d.to.y.dp.toPx())
			drawLine(color, from, to, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round,
				pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())))
		}
		Text(
			d.label,
			fontSize = 14.sp, fontWeight = if (d.ok) FontWeight.SemiBold else FontWeight.Normal,
			color = if (d.ok) Theme.text else Theme.dim,
			maxLines = 1, softWrap = false,
			modifier = Modifier
				.centeredAt(min(max((d.aim ?: d.to).x, 90f), m.screenSize.width - 90f), max(40f, (d.aim ?: d.to).y - 40))
				.background(hex(0x14121a).copy(alpha = 0.95f), CircleShape)
				.border(1.dp, if (d.ok) Theme.accent else hex(0x4a4230), CircleShape)
				.padding(horizontal = 11.dp, vertical = 6.dp),
		)
	}
}

@Composable
private fun ActionButton(ab: ActionButtonsState, kind: Int, color: Color) {
	val m = GameModel
	val st = ab.st
	val blasting = ab.blasting
	val (icon, label) = when (kind) {
		1 -> "🎯" to "SELECT"
		2 -> if (m.pentMode) "⭐" to "PENT" else "✋" to "USE"
		else -> if (st.citem != 0) "🎁" to "GIVE" else if (blasting) "💥" to "BLAST" else "⚔️" to "ATTACK"
	}
	val active = ab.drag?.kind == kind
	val scale by animateFloatAsState(if (active) 1.08f else 1f, label = "action")
	val density = LocalDensity.current.density
	val box = remember { arrayOfNulls<LayoutCoordinates>(1) }
	val a11y = when {
		kind == 1 -> "Select: tap for the nearest enemy, or drag onto someone"
		kind == 2 -> if (m.pentMode) "Pent: tap to go to the nearest unlit pentagram, or drag onto an item" else "Use: drag onto an item"
		blasting && kind == 3 -> "Blast: tap to cast on your target, or drag onto someone"
		else -> "Attack: drag onto someone"
	}
	Box(
		Modifier
			.onGloballyPositioned { box[0] = it }
			.semantics { contentDescription = a11y }
			// The whole square (plus a margin) takes the touch, not just the drawn
			// circle and text. A drag from the first touch (no minimum distance),
			// in window dp like ui_drag wants.
			.pointerInput(kind) {
				fun window(local: Offset): Offset {
					val c = box[0]
					val r = if (c != null && c.isAttached) c.localToRoot(local) else local
					return Offset(r.x / density, r.y / density)
				}
				awaitEachGesture {
					val down = awaitFirstDown(requireUnconsumed = false)
					down.consume()
					val start = window(down.position)
					var done = false
					try {
						ab.moved(kind, start, start)
						while (true) {
							val ev = awaitPointerEvent()
							val c = ev.changes.firstOrNull { it.id == down.id } ?: break
							c.consume()
							if (!c.pressed) {
								done = true
								ab.ended(kind, window(c.position))
								break
							}
							ab.moved(kind, start, window(c.position))
						}
					} finally {
						if (!done) ab.cancelled(kind)
					}
				}
			}
			.padding(5.dp)
			.onGloballyPositioned { ab.centers[kind] = it.frameDp(density).center }
			.scale(scale)
			.size(64.dp)
			.shadow(4.dp, CircleShape)
			.drawBehind {
				drawCircle(Brush.radialGradient(
					listOf(hex(0x463e2e).copy(alpha = 0.95f), hex(0x1c1914).copy(alpha = 0.95f)),
					center = Offset(size.width * 0.5f, size.height * 0.35f), radius = 40.dp.toPx(),
				))
			}
			.border(2.dp, color, CircleShape),
		contentAlignment = Alignment.Center,
	) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
			Text(icon, fontSize = 24.sp)
			Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp)
		}
	}
}

// ---------------------------------------------------------------- spell buttons

private class GcCommand(val icon: String, val label: String, val word: String)

// Ghost Companion commands are spoken words (Source/Server/talk.c); only your own companion obeys
private val gcCommands = listOf(
	GcCommand("⇪", "Transfer", "transfer"), GcCommand("👣", "Follow", "follow"), GcCommand("✋", "Wait", "wait"),
	GcCommand("⏹", "Stop", "stop"), GcCommand("⚔️", "Attack", "attack"),
	GcCommand("🛡️", "Defense", "defense"), GcCommand("🕊️", "Passive", "passive"), GcCommand("🔥", "Offense", "offense"),
	GcCommand("💬", "Status", "geronimo"), GcCommand("👻", "Summon", "summon"),
)

@Composable
private fun SpellBar(st: GameState) {
	val m = GameModel
	// two pages of spell buttons, and a third of Ghost Companion commands for those who can summon one
	val pages = if (st.summoner) 3 else 2
	val page = min(m.spellPage, pages - 1)
	val shape = RoundedCornerShape(12.dp)
	// six buttons across: narrower on a phone held upright so the bar still fits
	val w = min(54f, floor((m.screenSize.width - 16f - 8 - 30 - 5 * 4) / 6)).dp
	val bar = Modifier
		.blocksMap("spellbar")
		.background(Theme.chrome, shape)
		.border(1.dp, Theme.line.copy(alpha = 0.5f), shape)
		.padding(4.dp)

	// landscape: one row across the bottom of the screen. Not on a tablet held sideways:
	// there it's the two-row block in the bottom right corner, clear of the map.
	if (m.landscape && !m.wide) {
		Row(Modifier.fillMaxWidth().then(bar), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
			// a spell bar button: an equal share of the row's width
			val cell = Modifier.weight(1f).height(38.dp)
			for (i in 0 until 10) {
				if (page == 2) GcButton(st, i, cell) else SpellButton(st, page * 10 + i, cell)
			}
			MacroButton(0, page, cell)
			MacroButton(1, page, cell)
			Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
				PageButton("▲", "Previous spell page", 38f) { m.spellPage = (page + pages - 1) % pages }
				Text("${page + 1}/$pages", fontSize = 8.sp, color = Theme.dim, softWrap = false, maxLines = 1)
				PageButton("▼", "Next spell page", 38f) { m.spellPage = (page + 1) % pages }
			}
		}
	} else {
		Row(bar, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
			// a spell bar button: a fixed width
			val cell = Modifier.width(w).height(38.dp)
			Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
				for (row in 0 until 2) {
					Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
						for (col in 0 until 5) {
							if (page == 2) GcButton(st, row * 5 + col, cell) else SpellButton(st, page * 10 + row * 5 + col, cell)
						}
						MacroButton(row, page, cell)	// the sixth column: the macros, two per page (Settings)
					}
				}
			}
			// up: 2 → 1, 1 → last, … ; down: the other way round (both wrap)
			Column(horizontalAlignment = Alignment.CenterHorizontally) {
				PageButton("▲", "Previous spell page") { m.spellPage = (page + pages - 1) % pages }
				Box(Modifier.height(10.dp), contentAlignment = Alignment.Center) {
					Text("${page + 1}/$pages", fontSize = 8.sp, color = Theme.dim, softWrap = false, maxLines = 1)
				}
				PageButton("▼", "Next spell page") { m.spellPage = (page + 1) % pages }
			}
		}
	}
}

@Composable
private fun PageButton(arrow: String, label: String, height: Float = 35f, go: () -> Unit) {
	val shape = RoundedCornerShape(8.dp)
	Box(
		Modifier
			.size(26.dp, height.dp)
			.background(Theme.button, shape)
			.border(1.dp, Theme.line, shape)
			.clickable(onClick = go)
			.semantics { contentDescription = label },
		contentAlignment = Alignment.Center,
	) {
		Text(arrow, fontSize = 11.sp)
	}
}

@Composable
private fun GcButton(st: GameState, i: Int, cell: Modifier) {
	val m = GameModel
	val c = gcCommands[i]
	val shape = RoundedCornerShape(8.dp)
	key(i) { Column(
		cell
			.background(hex(0x1e2430).copy(alpha = 0.92f), shape)
			.border(1.dp, hex(0x5a7a9a), shape)
			// the same press handling as the spell buttons: a tap or a hold, the
			// touch never reaching the map underneath
			.radialPress("gc$i", tap = { gcCommand(GameModel.st ?: st, c.word, c.label) }) {
				val items = arrayListOf(RadialItem(c.icon) { gcCommand(GameModel.st ?: st, c.word, c.label) })
				// hold Summon: select your companion (found by its name, mobile_ui.c gc_select)
				if (c.word == "summon") items.add(RadialItem("🎯") { m.q(Op.SELECT_GC); Haptics.tap() })
				items
			}
			.semantics { contentDescription = "Companion: ${c.label}" },
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.Center,
	) {
		Text(c.icon, fontSize = 14.sp)
		ScaledText(c.label, 10f, 0.7f, 1)
	} }
}

private fun gcCommand(st: GameState, word: String, label: String) {
	val m = GameModel
	when (word) {
		"transfer" -> {	// destroys the companion: ask first
			m.menu = ContextMenu("Transfer your companion's experience to you? It will be gone.", listOf(
				MenuItem("⇪", "Transfer", danger = true) { m.sayAloud("transfer") },
				MenuItem("↩︎", "Keep it") {},
			))
			return
		}
		"summon" -> {	// cast Ghost Companion, or Shadow Copy if that's what this character has
			val s = st.summonSkill
			if (s == null) {
				m.showHint("You don't know Ghost Companion or Shadow Copy")
				return
			}
			m.q(Op.SKILL, s.id - 100, 0)	// on the spell target, as the desktop casts it
		}
		"attack" -> {	// attack <name>: the spell target
			if (st.target.isEmpty() || st.target == st.name) {
				m.showHint("Select someone first (🎯), then Attack")
				return
			}
			m.sayAloud("attack ${st.target}")
		}
		else -> m.sayAloud(word)
	}
	Haptics.tap()
}

@Composable
private fun MacroButton(row: Int, page: Int, cell: Modifier) {
	val m = GameModel
	val slot = page * 2 + row
	val mac = m.macros.getOrNull(slot) ?: MacroDef.defaults[row]
	val shape = RoundedCornerShape(8.dp)
	// radialPress keeps the tap / items it started with: a new one when they change
	key(slot, mac) { Box(
		cell
			.background(hex(0x1e2a1e).copy(alpha = 0.92f), shape)
			.border(1.dp, hex(0x6a8a4a), shape)
			.radialPress("macro$slot", tap = { m.runMacro(slot) }) {
				listOf(RadialItem(mac.icon) { m.runMacro(slot) })
			}
			.semantics { contentDescription = mac.name },
		contentAlignment = Alignment.Center,
	) {
		ScaledText(mac.name, 11f, 0.7f, 2)
	} }
}

@Composable
private fun SpellButton(st: GameState, n: Int, cell: Modifier) {
	val m = GameModel
	val b = st.xbuttons.getOrNull(n)
	val empty = (b?.skill ?: -1) < 0
	val shape = RoundedCornerShape(8.dp)
	// radialPress keeps the tap / items it started with: a new one when they change
	key(n, empty) { Box(
		cell
			.alpha(if (empty) 0.45f else 1f)
			.background(hex(0x301e1e).copy(alpha = 0.92f), shape)
			.border(1.dp, hex(0x7a5a3a), shape)
			.radialPress("xb$n", tap = { m.q(Op.XBUTTON, n, 0) }) {
				val items = ArrayList<RadialItem>()
				if (!empty) items.add(RadialItem("✨") { m.q(Op.XBUTTON, n, 0) })	// use
				items.add(RadialItem("📌") { m.q(Op.XBUTTON, n, 1) })			// assign the selected skill / item
				items
			},
	) {
		XButtonFace(st, n, 11f, Modifier.fillMaxSize())
		Text(spellKeys[n].toString(), fontSize = 8.sp, color = Theme.dim, modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp))
	} }
}

/** What a spell button shows: the skill's name, or for a bag / gear slot the
 *  item in it now (sprite and stack), dimmed when the slot is empty.
 *  One of the game's 20 buttons. size: the label's font size. */
@Composable
private fun XButtonFace(st: GameState, n: Int, size: Float, modifier: Modifier = Modifier) {
	val b = st.xbuttons.getOrNull(n)
	XButtonFace(st, b?.name ?: "", b?.skill ?: -1, size, modifier)
}

/** skill: numbered like the game's buttons: -1 empty, <60 skill, 100+ bag slot, 200+ gear slot */
@Composable
private fun XButtonFace(st: GameState, name: String, skill: Int, size: Float, modifier: Modifier = Modifier) {
	Box(modifier, contentAlignment = Alignment.Center) {
		val item = st.slotItem(skill)
		if (item != null) {
			val sprite = item.getOrNull(0) ?: 0
			val stack = item.getOrNull(1) ?: 0
			if (sprite != 0) {
				Box(Modifier.fillMaxSize()) {
					SpriteView(sprite, size = (size * 3).dp, modifier = Modifier.align(Alignment.Center))
					if (stack > 1) {
						Text(
							"$stack", fontSize = (size - 1).sp, fontWeight = FontWeight.Bold,
							style = TextStyle(shadow = Shadow(Color.Black, blurRadius = 2f)),
							modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 1.dp),
						)
					}
				}
			} else {
				Text("empty", fontSize = (size - 1).sp, color = Theme.dim)	// the slot was used up / emptied
			}
		} else {
			ScaledText(if (skill < 0) "–" else name, size, 0.7f, 2)
		}
	}
}

// ---------------------------------------------------------------- long-press menus

@Composable
private fun ContextMenuView(menu: ContextMenu) {
	val m = GameModel
	val density = LocalDensity.current.density
	var size by remember(menu.id) { mutableStateOf<IntSize?>(null) }	// px, once measured
	val shape = RoundedCornerShape(12.dp)

	// beside the finger rather than under it, so the choices aren't hidden by the hand
	fun position(): Offset {
		val sw = m.screenSize.width.toFloat()
		val sh = m.screenSize.height.toFloat()
		val s = size
		val w = (s?.width ?: 0) / density
		val h = (s?.height ?: 0) / density
		val p = menu.at ?: return Offset((sw - w) / 2, (sh - h) / 2)
		var left = p.x + 24
		if (left + w > sw - 70) left = p.x - 24 - w
		val top = min(max(6f, p.y - h / 2), sh - h - 6)
		return Offset(max(6f, left), top)
	}

	// window coordinates, like the long press that opened it
	Box(Modifier.fillMaxSize()) {
		Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).onTap { m.menu = null })

		Column(
			Modifier
				.offset { val p = position(); IntOffset(p.x.dp.roundToPx(), p.y.dp.roundToPx()) }
				.onSizeChanged { size = it }
				.alpha(if (size == null) 0f else 1f)
				.widthIn(min = 200.dp, max = 300.dp)
				.width(IntrinsicSize.Max)
				.shadow(14.dp, shape)
				.background(hex(0x16141c).copy(alpha = 0.98f), shape)
				.border(1.dp, Theme.line, shape)
				.swallowTouches(),
		) {
			if (menu.title.isNotEmpty()) {
				Text(
					menu.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent,
					modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
				)
			}
			menu.items.forEach {
				key(it.id) {
					Row(
						Modifier
							.fillMaxWidth()
							.clickable {
								m.menu = null
								it.act()
							}
							.padding(horizontal = 12.dp, vertical = 10.dp),
						horizontalArrangement = Arrangement.spacedBy(10.dp),
						verticalAlignment = Alignment.CenterVertically,
					) {
						Text(it.icon, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.width(24.dp))
						Text(it.label, fontSize = 15.sp, color = if (it.danger) Theme.bad else Theme.text, modifier = Modifier.weight(1f))	// and the rest of the row
					}
				}
			}
		}
	}
}

// ---------------------------------------------------------------- connection lost / game ended

@Composable
private fun SessionBanner(st: GameState) {
	val m = GameModel
	val shape = RoundedCornerShape(14.dp)
	LaunchedEffect(Unit) { m.pollLogin() }
	Column(
		Modifier
			.widthIn(max = 360.dp)
			.background(hex(0x16141c).copy(alpha = 0.96f), shape)
			.border(1.dp, Theme.line, shape)
			.padding(16.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		if (st.exited) {
			Text("You have left the game.", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent)
		} else {
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				CircularProgressIndicator(Modifier.size(18.dp), color = Theme.accent, strokeWidth = 2.dp)
				Text(
					if (st.net == 2) "Reconnecting…" else "Connection lost — retrying…",
					fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent,
				)
			}
			val status = m.login?.status
			if (!status.isNullOrEmpty()) {
				Text(
					status.replace("STATUS: ", ""),
					fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Theme.dim, textAlign = TextAlign.Center,
				)
			}
		}
		val bshape = RoundedCornerShape(9.dp)
		Text(
			"Back to login", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
			modifier = Modifier
				.background(hex(0x5b4d2a), bshape)
				.border(1.dp, Theme.accent, bshape)
				.clickable { Native.appLeaveGame() }
				.padding(horizontal = 16.dp, vertical = 9.dp),
		)
	}
}

// ---------------------------------------------------------------- assigning a spell button

/** The whole spell bar (both pages) pops up: tap a button to put the selected
 *  skill / item there, tap anywhere else to leave it. */
@Composable
private fun AssignView(a: Assign, st: GameState) {
	val m = GameModel
	val wide = m.screenSize.width >= 700
	// five across (the respell column isn't assignable), narrower on a phone held upright
	val w = if (wide) 62f else min(62f, floor((m.screenSize.width - 28f - 20 - 4 * 6) / 5))
	val shape = RoundedCornerShape(14.dp)

	@Composable
	fun slot(n: Int) {
		val b = st.xbuttons.getOrNull(n)
		val empty = (b?.skill ?: -1) < 0
		val s = RoundedCornerShape(9.dp)
		Box(
			Modifier
				.background(hex(0x301e1e).copy(alpha = 0.95f), s)
				.border(1.5.dp, hex(0x7a5a3a), s)
				.clickable { m.assignTo(n) },
		) {
			CompositionLocalProvider(LocalContentColor provides if (empty) Theme.dim else Theme.text) {
				XButtonFace(st, n, 12f, Modifier.size(w.dp, 46.dp))
			}
			Text(
				spellKeys[n].toString(), fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent,
				modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp),
			)
		}
	}

	@Composable
	fun page(p: Int) {
		Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			for (row in 0 until 2) {
				Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					for (col in 0 until 5) slot(p * 10 + row * 5 + col)
				}
			}
		}
	}

	Box(Modifier.fillMaxSize()) {
		Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).onTap { m.assign = null })

		Box(safeArea, contentAlignment = Alignment.Center) {
			Column(
				Modifier
					.shadow(14.dp, shape)
					.background(hex(0x16141c).copy(alpha = 0.97f), shape)
					.border(1.dp, Theme.accent.copy(alpha = 0.7f), shape)
					.swallowTouches()
					.padding(14.dp),
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(10.dp),
			) {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
					if (a.sprite != 0) SpriteView(a.sprite, size = 30.dp)
					Text(
						buildAnnotatedString {
							withStyle(SpanStyle(color = Theme.dim)) { append("Assign ") }
							withStyle(SpanStyle(color = Theme.accent, fontWeight = FontWeight.Bold)) { append(a.title) }
						},
						fontSize = 16.sp,
					)
				}
				if (wide) {
					Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) { page(0); page(1) }
				} else {
					Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { page(0); page(1) }
				}
				Text("Tap a button · tap outside to cancel", fontSize = 11.sp, color = Theme.dim)
			}
		}
	}
}
