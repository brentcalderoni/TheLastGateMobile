/*
 * WideHUD.kt - a tablet held sideways (the iPad layout of GameView.swift,
 * "iPad held sideways" and "touchpad mode"): the map is a diamond with its
 * corners free, so the interface sits in them. The docked bag and gear top
 * left, vitals top middle, the minimap bottom left, a row of panel buttons
 * (no ☰ menu) and a longer chat top right, the spell bar as a two-row block
 * bottom right.
 *
 * Touchpad mode (Settings): a pad under the chat moves a cursor over the map
 * (tap: left click, double tap: right click), with Shift / Ctrl / Alt keys
 * where the minimap was, both in the black beyond the map's edge.
 */
package com.thelastgate.client

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** clear of the vitals (top middle), for what else wants the top middle: vitals and a chip */
const val WIDE_BELOW_VITALS = 160f
/** the chat's width: clear of the vitals (top middle) on a small tablet */
const val WIDE_CHAT_WIDTH = 450f
/** what the left column covers (mobile.c keeps game windows clear of it) */
const val WIDE_LEFT_WIDTH = 8f + DOCK_WIDTH + 8f
/** the row of panel buttons, top right */
const val PANEL_BUTTONS_HEIGHT = 46f
/** the docked minimap's side */
const val DOCKED_MAP_SIDE = 180f

/** The safe area: SwiftUI lays views out inside it unless they ignoresSafeArea() */
private val safeArea: Modifier @Composable get() = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)

@Composable
fun WideHUD(st: GameState) {
	val m = GameModel
	val density = LocalDensity.current.density
	// the chat's lowest bottom edge so far (window dp): the touchpad goes below it
	var chatBottom by remember { mutableStateOf(0f) }
	Box(Modifier.fillMaxSize()) {
		Column(safeArea.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
			BagDock(st, Modifier.blocksMap("bagdock"))
			GearDock(st, Modifier.blocksMap("geardock"))	// in the black below it, left of the map's edge
		}

		Box(safeArea.padding(8.dp), contentAlignment = Alignment.TopCenter) {
			Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
				VitalsView(st)
				ChipsView(st)
			}
		}

		if (m.touchpad) {
			// the pad (under the chat) and Shift / Ctrl / Alt (where the minimap was, which
			// is a tap away: the Map button), each in the black beyond the map's edge
			TouchpadLayer(chatBottom)
		} else {
			Box(safeArea.padding(8.dp), contentAlignment = Alignment.BottomStart) {
				DockedMap()
			}
		}

		if (m.sheet == null) {
			Box(safeArea.padding(top = (8 + PANEL_BUTTONS_HEIGHT + 6).dp, end = 8.dp), contentAlignment = Alignment.TopEnd) {
				Box(
					Modifier
						.width(WIDE_CHAT_WIDTH.dp)
						.blocksMap("chat")
						.onGloballyPositioned { chatBottom = max(chatBottom, it.frameDp(density).bottom) },
				) {
					MiniChat(count = 8)
				}
			}
		}
	}
}

// ---------------------------------------------------------------- panel buttons (no ☰ menu)

/** The panels, a tap away: Hero, Chat, Map, the fightback / spell ignore toggles, Settings. */
@Composable
fun PanelButtons() {
	val m = GameModel
	Row(Modifier.blocksMap("panelbuttons"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		PanelButton("📜", "Hero", on = m.sheet == Sheet.HERO) { m.toggleSheet(Sheet.HERO) }
		PanelButton("💬", "Chat", on = m.sheet == Sheet.CHAT, badges = true) { m.toggleSheet(Sheet.CHAT) }
		PanelButton("🗺️", "Map", on = m.sheet == Sheet.MAP) { m.toggleSheet(Sheet.MAP) }
		PanelButton("⚔️", "Fightback", on = m.st?.fightback == 1) { m.sayAloud("/fightback") }
		PanelButton("🔮", "Ignore spells", short = "Spell ign.", on = m.st?.spellIgnore == 1) { m.sayAloud("/spellignore") }
		PanelButton("⚙️", "Settings", on = m.sheet == Sheet.SETTINGS) { m.toggleSheet(Sheet.SETTINGS) }
	}
}

@Composable
private fun PanelButton(icon: String, name: String, short: String? = null, on: Boolean, badges: Boolean = false, act: () -> Unit) {
	val shape = RoundedCornerShape(10.dp)
	Box(
		Modifier
			.size(52.dp, PANEL_BUTTONS_HEIGHT.dp)
			.background(if (on) hex(0x5b4d2a) else Theme.button, shape)
			.border(1.dp, if (on) Theme.accent else Theme.line, shape)
			.clickable(onClick = act)
			.semantics { contentDescription = name },
		contentAlignment = Alignment.Center,
	) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
			Text(icon, fontSize = 18.sp)
			Text(short ?: name, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = if (on) Theme.accent else Theme.dim,
				maxLines = 1, softWrap = false)
		}
		if (badges) ChatBadges(Modifier.align(Alignment.TopEnd).padding(4.dp), dot = 7)	// unread chat
	}
}

/** The Chat button's badges, a dot for each kind of message waiting: blue shouts,
 *  green tells, purple group, red a group invite (until the Group tab is looked at). */
@Composable
fun ChatBadges(modifier: Modifier = Modifier, dot: Int = 7) {
	val m = GameModel
	val dots = buildList {
		if (ChatTab.Shout in m.unread) add(ChatBadgeColor.SHOUT)
		if (m.unread.any { it is ChatTab.Dm }) add(ChatBadgeColor.TELL)
		if (ChatTab.Group in m.unread) add(ChatBadgeColor.GROUP)
		if (m.groupInvite != null) add(ChatBadgeColor.INVITE)
	}
	if (dots.isEmpty()) return
	Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
		dots.forEach { Box(Modifier.size(dot.dp).background(it, CircleShape)) }
	}
}

object ChatBadgeColor {
	val SHOUT = hex(0x4a90e2)
	val TELL = hex(0x4cc36a)
	val GROUP = hex(0xa070e0)
	val INVITE = hex(0xe0504a)
}

// ---------------------------------------------------------------- the minimap, always out

/** The minimap in the bottom left corner; tap it for the Map panel. */
@Composable
private fun DockedMap() {
	val m = GameModel
	val shape = RoundedCornerShape(10.dp)
	LaunchedEffect(Unit) { m.refreshDockMap() }
	Box(Modifier.blocksMap("minimap"), contentAlignment = Alignment.BottomEnd) {
		Box(
			Modifier
				.size(DOCKED_MAP_SIDE.dp)
				.clip(shape)
				.background(Color.Black)
				.border(1.dp, Theme.line.copy(alpha = 0.7f), shape)
				.plainTap { m.toggleSheet(Sheet.MAP) }
				.semantics { contentDescription = "Map" },
			contentAlignment = Alignment.Center,
		) {
			val bmp = m.dockMapImage
			if (bmp != null) {
				val img = remember(bmp) { bmp.asImageBitmap() }
				Image(img, contentDescription = null, modifier = Modifier.size(DOCKED_MAP_SIDE.dp), contentScale = ContentScale.FillBounds,
					filterQuality = FilterQuality.None)
			}
			TrackMarkers(m.dockMapSize, DOCKED_MAP_SIDE.dp)
			// you are here
			Canvas(Modifier.size(12.dp)) {
				drawCircle(Color.White, radius = 6.dp.toPx() - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
				drawCircle(Theme.bad, radius = 2.5.dp.toPx())
			}
		}
		Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			MapZoomButton("➖", "Minimap zoom out", enabled = m.dockMapSize < 224) { m.zoomDockMap(1) }
			MapZoomButton("➕", "Minimap zoom in", enabled = m.dockMapSize > 48) { m.zoomDockMap(-1) }
		}
	}
}

@Composable
private fun MapZoomButton(label: String, name: String, enabled: Boolean, act: () -> Unit) {
	val shape = RoundedCornerShape(6.dp)
	Box(
		Modifier
			.size(28.dp, 24.dp)
			.alpha(if (enabled) 1f else 0.45f)
			.background(Theme.button, shape)
			.border(1.dp, Theme.line, shape)
			.clickable(enabled = enabled, onClick = act)
			.semantics { contentDescription = name },
		contentAlignment = Alignment.Center,
	) {
		Text(label, fontSize = 11.sp)
	}
}

// ---------------------------------------------------------------- touchpad mode (Settings)

/** below the panel buttons and an eight-line chat */
private const val TOUCHPAD_TOP = 8 + PANEL_BUTTONS_HEIGHT + 6 + 134 + 8

/** Where the pad goes (window dp): right-aligned under the chat, as big as fits
 *  above the map's top right edge (`d`: its corners, GameModel.diamond) and the
 *  action buttons. `box`: the safe area in the window; `chatBottom`: the chat's
 *  lowest edge so far. Zoomed in far enough that the map fills the corner, a
 *  smaller pad goes over it. */
private fun touchpadFrame(d: List<Offset>, box: Rect, chatBottom: Float): Rect {
	val right = box.right - 8
	val top = max(box.top + TOUCHPAD_TOP, chatBottom + 8)
	val margin = 6f
	val bottom = min(box.bottom - (3 * 74 + 99) - 10, top + 320)	// above the action buttons
	val fallback = Rect(right - 300, top, right, top + max(120f, min(200f, bottom - top)))
	if (d.size != 4) return fallback
	val t = d[0]; val r = d[1]
	// the map's top right edge at x (the pad's bottom left corner stays above it)
	fun edge(x: Float): Float = when {
		x >= r.x || r.x - t.x < 1 -> Float.POSITIVE_INFINITY
		x <= t.x -> t.y
		else -> t.y + (x - t.x) * (r.y - t.y) / (r.x - t.x)
	}
	var best: Rect? = null
	var score = 0f
	var w = 160f
	while (w <= WIDE_CHAT_WIDTH) {
		val h = min(edge(right - w) - margin, bottom) - top
		val s = min(w, 2 * h) * h	// the most room, not too flat
		if (h >= 110 && s > score) { score = s; best = Rect(right - w, top, right, top + h) }
		w += 4
	}
	return best ?: fallback
}

private class ModKey(val bit: Int, val name: String, val symbol: String, val does: String)

private val modKeys = listOf(
	ModKey(1, "Shift", "⇧", "use · take"),
	ModKey(2, "Ctrl", "⌃", "attack · give"),
	ModKey(4, "Alt", "⌥", "select"),
)

private const val MOD_KEY_HEIGHT = 52f

/** The keys stacked in the bottom left corner (window dp), each as wide as fits
 *  left of the map's bottom left edge (`d`: its corners, GameModel.diamond), so
 *  the bottom one is the widest. `box`: the safe area in the window. */
private fun modKeyFrames(d: List<Offset>, box: Rect): List<Rect> {
	val left = box.left + 8
	val margin = 6f
	// the map's bottom left edge at height y (a key's top right corner stays left of it)
	fun edge(y: Float): Float {
		if (d.size != 4) return Float.POSITIVE_INFINITY
		val l = d[3]; val b = d[2]
		if (y >= b.y || b.y - l.y < 1) return Float.POSITIVE_INFINITY
		if (y <= l.y) return l.x
		return l.x + (y - l.y) * (b.x - l.x) / (b.y - l.y)
	}
	val out = ArrayList<Rect>()
	var bottom = box.bottom - 8
	repeat(modKeys.size) {
		val top = bottom - MOD_KEY_HEIGHT
		val w = min(DOCKED_MAP_SIDE, max(112f, edge(top) - margin - left))
		out.add(0, Rect(left, top, left + w, top + MOD_KEY_HEIGHT))
		bottom = top - 6
	}
	return out
}

/** The touchpad and the keys, placed around the map's diamond in the safe area. */
@Composable
private fun TouchpadLayer(chatBottom: Float) {
	val m = GameModel
	val density = LocalDensity.current.density
	var box by remember { mutableStateOf<Rect?>(null) }	// the safe area in the window (dp)
	Box(safeArea.onGloballyPositioned { box = it.frameDp(density) }) {
		val b = box
		if (b != null) {
			if (m.sheet == null) {
				val pad = touchpadFrame(m.diamond, b, chatBottom)
				Touchpad(Modifier.offset((pad.left - b.left).dp, (pad.top - b.top).dp).size(pad.width.dp, pad.height.dp))
			}
			modKeyFrames(m.diamond, b).forEachIndexed { i, f ->
				ModifierKey(modKeys[i], Modifier.offset((f.left - b.left).dp, (f.top - b.top).dp).size(f.width.dp, f.height.dp))
			}
		}
	}
}

/** The touchpad under the chat: sliding a finger moves the cursor over the map
 *  (CursorView), a tap is a left click where it is, a double tap a right click,
 *  with the Shift / Ctrl / Alt keys: the desktop's mouse. */
@Composable
private fun Touchpad(modifier: Modifier) {
	val m = GameModel
	var flash by remember { mutableStateOf(false) }
	val shape = RoundedCornerShape(14.dp)
	Box(
		modifier
			.blocksMap("touchpad")
			.semantics { contentDescription = "Touchpad" }
			.background(hex(0x14121a).copy(alpha = if (flash) 0.95f else 0.8f), shape)
			.border(if (flash) 2.dp else 1.dp, if (flash) Theme.accent else Theme.line.copy(alpha = 0.6f), shape)
			.touchpadInput(
				touched = { m.padTouched() },
				move = { dx, dy -> m.moveCursor(dx, dy) },
				click = { right ->
					m.cursorClick(right)
					flash = true
					padHandler.postDelayed({ flash = false }, 120)
				},
			),
		contentAlignment = Alignment.Center,
	) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
			Text("Touchpad", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Theme.dim.copy(alpha = 0.6f))
			Text("slide: move · tap: click · double tap: right click", fontSize = 10.sp, color = Theme.dim.copy(alpha = 0.6f))
		}
	}
}

private val padHandler = Handler(Looper.getMainLooper())

private const val TAP_SLOP = 8f		// dp a tap may wander
private const val TAP_TIME = 0.3		// s a tap may last
private const val DOUBLE_TIME = 0.28	// s between the taps of a double tap (a single tap waits this long)
private const val DOUBLE_SLOP = 40f

/** A left click waiting to see whether a second tap comes (a double tap: right click). */
private class PendingClick {
	var run: Runnable? = null
	var at = Offset.Zero
}

/** The touchpad's touches: every movement (faster is farther, as a trackpad does),
 *  and taps told apart from double taps. Positions in dp. */
@Composable
private fun Modifier.touchpadInput(
	touched: () -> Boolean,	// a finger came down; true: that brought the cursor back (no click)
	move: (Float, Float) -> Unit,
	click: (Boolean) -> Unit,	// true: right click
): Modifier {
	val density = LocalDensity.current.density
	val touchedF by rememberUpdatedState(touched)
	val moveF by rememberUpdatedState(move)
	val clickF by rememberUpdatedState(click)
	val pending = remember { PendingClick() }
	fun firePending() {
		val r = pending.run ?: return
		padHandler.removeCallbacks(r)
		pending.run = null
		clickF(false)
	}
	return this.pointerInput(Unit) {
		awaitEachGesture {
			val down = awaitFirstDown(requireUnconsumed = false)
			down.consume()
			val start = down.position / density
			var last = start
			val startTime = down.uptimeMillis
			var lastTime = startTime
			var moved = false
			val revealing = touchedF()	// this touch brought the cursor back: it doesn't click
			while (true) {
				val ev = awaitPointerEvent()
				val c = ev.changes.firstOrNull { it.id == down.id } ?: break
				c.consume()
				val p = c.position / density
				if (!c.pressed) {
					if (moved || revealing || (c.uptimeMillis - startTime) / 1000.0 >= TAP_TIME) break
					val r = pending.run
					if (r != null && hypot(p.x - pending.at.x, p.y - pending.at.y) < DOUBLE_SLOP) {
						padHandler.removeCallbacks(r)
						pending.run = null
						clickF(true)
						break
					}
					firePending()
					val w = Runnable { pending.run = null; clickF(false) }
					pending.run = w
					pending.at = p
					padHandler.postDelayed(w, (DOUBLE_TIME * 1000).toLong())
					break
				}
				if (!moved && hypot(p.x - start.x, p.y - start.y) > TAP_SLOP) {
					moved = true
					firePending()	// the first tap was a click after all; it goes where the cursor was
				}
				if (!moved) continue
				val dx = p.x - last.x
				val dy = p.y - last.y
				val dt = max((c.uptimeMillis - lastTime) / 1000.0, 1.0 / 240).toFloat()
				// faster is farther, as a trackpad does: 1.2x slow, up to 3.2x
				val speed = hypot(dx, dy) / dt
				val gain = 1.2f + 2.0f * ((speed - 150) / 900).coerceIn(0f, 1f)
				moveF(dx * gain, dy * gain)
				last = p
				lastTime = c.uptimeMillis
			}
		}
	}
}

/** Shift, Ctrl or Alt for the touchpad's clicks, where the minimap was. Hold one
 *  down while tapping the pad, or tap it: on for the next click, tap again to lock
 *  it on, once more for off. Its finger is its own, so it can be held while
 *  another is on the touchpad. */
@Composable
private fun ModifierKey(k: ModKey, modifier: Modifier) {
	val m = GameModel
	val held = m.modHeld and k.bit != 0
	val once = m.modOnce and k.bit != 0
	val locked = m.modLocked and k.bit != 0
	val on = held || once || locked
	val shape = RoundedCornerShape(10.dp)
	Row(
		modifier
			.blocksMap("modkey${k.bit}")
			.semantics { contentDescription = k.name }
			.background(if (held || locked) hex(0x5b4d2a) else Theme.button, shape)
			.border(if (on) 2.dp else 1.dp, if (on) Theme.accent else Theme.line, shape)
			.pointerInput(k.bit) {
				awaitEachGesture {
					val d = awaitFirstDown(requireUnconsumed = false)
					d.consume()
					m.modDown(k.bit)
					try {
						while (true) {
							val ev = awaitPointerEvent()
							val c = ev.changes.firstOrNull { it.id == d.id } ?: break
							c.consume()
							if (!c.pressed) break
						}
					} finally {
						m.modUp(k.bit)
					}
				}
			}
			.padding(horizontal = 10.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		val color = if (on) Theme.text else Theme.text.copy(alpha = 0.85f)
		Text(k.symbol, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = color)
		Column(Modifier.weight(1f)) {
			PanelText(k.name, 15f, color = color, weight = FontWeight.SemiBold, maxLines = 1, minScale = 0.75f)
			PanelText(k.does, 9f, color = Theme.dim, maxLines = 1, minScale = 0.75f)
		}
		if (locked) Text("🔒", fontSize = 13.sp)
		else if (once) Text("next", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent)
	}
}

/** The touchpad's cursor: an arrow over the map, its tip on the point that clicks
 *  (the game draws the box on the tile there, mobile_ui.c ui_cursor). No touches. */
@Composable
fun CursorView() {
	val m = GameModel
	DisposableEffect(Unit) {
		m.cursorShown(true)
		onDispose { m.cursorShown(false) }
	}
	val p = m.cursor
	if (p == null || m.cursorHidden) return
	val fill = if (m.mods != 0) Theme.accent else Color.White
	Canvas(Modifier.fillMaxSize()) {
		val w = 16.dp.toPx()
		val h = 24.dp.toPx()
		// a mouse pointer, its tip at the top left
		val arrow = Path().apply {
			moveTo(0f, 0f)
			lineTo(0f, h * 0.82f)
			lineTo(w * 0.3f, h * 0.62f)
			lineTo(w * 0.5f, h)
			lineTo(w * 0.68f, h * 0.93f)
			lineTo(w * 0.48f, h * 0.56f)
			lineTo(w, h * 0.56f)
			close()
		}
		translate(p.x.dp.toPx(), p.y.dp.toPx()) {
			translate(0f, 1.dp.toPx()) { drawPath(arrow, Color.Black.copy(alpha = 0.35f)) }	// a little shadow
			drawPath(arrow, fill)
			drawPath(arrow, Color.Black, style = Stroke(1.5.dp.toPx()))
		}
	}
}
