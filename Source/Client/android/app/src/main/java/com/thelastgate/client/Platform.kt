/*
 * Platform.kt - the Android side of what Bridge.swift and parts of
 * GameView.swift do in the iOS app: the colors, haptics, character files and
 * screenshots, game sprites as images, the map's touch surface (touches ->
 * mobile.c), and the gestures the controls use (tap / hold / radial menus,
 * controls that keep touches off the map).
 */
package com.thelastgate.client

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.libsdl.app.SDLActivity
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

// ---------------------------------------------------------------- colors

object Theme {
	val bg = hex(0x0b0a0f)
	val panel = hex(0x18161e)
	val field = hex(0x0d0c11)
	val line = hex(0x6e643f)
	val text = hex(0xe8dfc0)
	val dim = hex(0x8f8770)
	val accent = hex(0xc8b46e)
	val good = hex(0x7fd17f)
	val bad = hex(0xe07a6a)
	val button = Color(40, 36, 30).copy(alpha = 0.92f)
	val chrome = Color(10, 9, 14).copy(alpha = 0.72f)
	/** chat colors by the game's font number */
	val log = listOf(0xff6a5c, 0xffd76a, 0x7fe07f, 0x7fb4ff, 0xff8fd0, 0xffae5c, 0xc6ff5c, 0x8fe3ff, 0xc49cff, 0xeeeeee).map { hex(it) }
	fun logColor(font: Int): Color = log.getOrNull(font) ?: log[1]
}

/** Color(hex: 0xrrggbb) on iOS */
fun hex(rgb: Int): Color = Color(0xff000000.toInt() or rgb)

// ---------------------------------------------------------------- haptics

object Haptics {
	const val LIGHT = 0
	const val MEDIUM = 1
	var view: View? = null

	fun tap(style: Int = LIGHT) {
		view?.performHapticFeedback(if (style == MEDIUM) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
	}

	fun select() {
		view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
	}
}

// ---------------------------------------------------------------- character files and screenshots

/** Load and Save use Android's document pickers: character files (.moa) are
 *  read from and written to wherever the player chooses (Downloads, Google
 *  Drive, ...), not kept inside the app. They are the same files the Windows,
 *  Linux, browser and iOS clients use. MainActivity runs the pickers. */
object Files {
	private var pickDest: File? = null
	private var exporting: File? = null

	/** Load: a picker; the chosen file is copied to dest, then the game hears back (Native.appFileDone) */
	fun pick(dest: File) {
		val a = MainActivity.instance
		if (a == null || pickDest != null) { Native.appFileDone(false); return }
		pickDest = dest
		a.openDocument.launch(arrayOf("*/*"))
	}

	/** a file's contents, picked by the player (the login screen's Import quest data); null: cancelled */
	private var pickDone: ((ByteArray?) -> Unit)? = null
	fun pickData(done: (ByteArray?) -> Unit) {
		val a = MainActivity.instance
		if (a == null || pickDest != null || pickDone != null) { done(null); return }
		pickDone = done
		a.openDocument.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
	}

	fun picked(uri: Uri?) {
		pickDone?.let { done ->
			pickDone = null
			val a = MainActivity.instance
			val data = if (uri != null && a != null) {
				try { a.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0) } catch (e: Exception) { ByteArray(0) }
			} else null
			done(data)
			return
		}
		val dest = pickDest ?: return
		pickDest = null
		var ok = false
		val a = MainActivity.instance
		if (uri != null && a != null) {
			ok = try {
				dest.delete()
				a.contentResolver.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } } != null
			} catch (e: Exception) { false }
		}
		Native.appFileDone(ok)
	}

	/** Save: "save as" for a copy of the file the game wrote */
	fun export(copy: File) {
		val a = MainActivity.instance ?: return
		exporting = copy
		a.createDocument.launch(copy.name)
	}

	fun exported(uri: Uri?) {
		val f = exporting ?: return
		exporting = null
		val a = MainActivity.instance
		if (uri != null && a != null) {
			try {
				a.contentResolver.openOutputStream(uri, "wt")?.use { o -> f.inputStream().use { it.copyTo(o) } }
				GameModel.showHint("Saved ${f.name}")
			} catch (e: Exception) {
				GameModel.showHint("Could not save ${f.name}")
			}
		}
		f.parentFile?.deleteRecursively()
	}

	/** Screenshots, the quest location log: the share sheet (save to Photos, Drive, send, ...) */
	fun share(copy: File, mime: String = "image/png") {
		val a = MainActivity.instance ?: return
		val uri = FileProvider.getUriForFile(a, "${a.packageName}.files", copy)
		val send = Intent(Intent.ACTION_SEND).apply {
			type = mime
			putExtra(Intent.EXTRA_STREAM, uri)
			addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		}
		a.startActivity(Intent.createChooser(send, null))
	}

	/** the game deletes its file right after handing it over: a copy of our own (on the caller's thread) */
	fun tempCopy(file: File, name: String): File? {
		val a = MainActivity.instance ?: return null
		val dir = File(a.cacheDir, "out/${UUID.randomUUID()}")
		val safe = File(name).name.ifEmpty { file.name }
		return try {
			dir.mkdirs()
			file.copyTo(File(dir, safe), overwrite = true)
		} catch (e: Exception) { null }
	}
}

// ---------------------------------------------------------------- sprites

/** Game sprites (items, buffs) as images, from ui_sprite() in dd.c. */
object Sprites {
	private val cache = HashMap<Int, ImageBitmap?>()
	private val trimmedCache = HashMap<Int, ImageBitmap?>()

	fun image(nr: Int): ImageBitmap? {
		if (nr <= 0) return null
		if (cache.containsKey(nr)) return cache[nr]
		val img = Native.uiSprite(nr)?.let { bitmapOf(it) }?.asImageBitmap()
		cache[nr] = img
		return img
	}

	/** The sprite cut down to its visible pixels. Buff icons are small pictures in the
	 *  top-left corner of a full tile, so they need this to sit centered. */
	fun trimmed(nr: Int): ImageBitmap? {
		if (trimmedCache.containsKey(nr)) return trimmedCache[nr]
		if (nr <= 0) return null
		val img = Native.uiSprite(nr)?.let { bitmapOf(it) }?.let { trimTransparent(it) }?.asImageBitmap()
		trimmedCache[nr] = img
		return img
	}
}

/** The image cropped to the box around its non-transparent pixels (unchanged if it's all transparent). */
fun trimTransparent(b: Bitmap): Bitmap {
	val w = b.width; val h = b.height
	val px = IntArray(w * h)
	b.getPixels(px, 0, w, 0, 0, w, h)
	var minX = w; var minY = h; var maxX = -1; var maxY = -1
	for (y in 0 until h) for (x in 0 until w) {
		if ((px[y * w + x] ushr 24) != 0) {
			if (x < minX) minX = x; if (x > maxX) maxX = x
			if (y < minY) minY = y; if (y > maxY) maxY = y
		}
	}
	if (maxX < 0) return b
	return Bitmap.createBitmap(b, minX, minY, maxX - minX + 1, maxY - minY + 1)
}

/** A game sprite, scaled without smoothing. trim: crop to the visible pixels first (buff icons). */
@Composable
fun SpriteView(nr: Int, size: Dp = 32.dp, trim: Boolean = false, modifier: Modifier = Modifier) {
	val img = remember(nr, trim) { if (trim) Sprites.trimmed(nr) else Sprites.image(nr) }
	if (img != null) {
		Image(img, contentDescription = null, modifier = modifier.size(size), filterQuality = FilterQuality.None)
	} else {
		Box(modifier.size(size))
	}
}

// ---------------------------------------------------------------- geometry

/** this view's bounds in the window, in dp (SwiftUI's .global frame) */
fun LayoutCoordinates.frameDp(density: Float): Rect {
	val r = boundsInRoot()
	return Rect(r.left / density, r.top / density, r.right / density, r.bottom / density)
}

// ---------------------------------------------------------------- touches on the map -> mobile.c (as SDL finger events)

/** The whole window under the interface: touches that reach it go to mobile.c
 *  (tap to walk, hold for a menu, pinch to zoom). Controls drawn over the map
 *  take their own touches (Compose only hands a touch to the topmost control
 *  under it), and blocksMap() rectangles are left out as well.
 *
 *  While a panel, the ☰ menu or a confirmation is open, a tap on the map only
 *  closes it (never a click on the map), but holding still opens the map's
 *  radial menu, which closes the panels first (GameModel.mapMenu). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TouchSurface(modifier: Modifier = Modifier) {
	val density = LocalDensity.current.density
	val state = remember { TouchState() }
	Box(modifier.fillMaxSize().pointerInteropFilter { e -> state.handle(e, density); true })
}

private class TouchState {
	private class Track(val finger: Long, val start: Offset, val at: Double, var quiet: Boolean)
	private val tracks = HashMap<Int, Track>()	// by pointer id
	private val ignored = HashSet<Int>()	// began on a control over the map: the map never hears of them
	private var nextFinger = 1L
	private var w = 1f; private var h = 1f

	/** a control over the map took this touch after all (GameModel.claimMapTouch) */
	private fun claimed(t: Track) = GameModel.mapClaims.any { it.second >= t.at - 0.5 && it.first.inflate(8f).contains(t.start) }

	private fun send(phase: Int, t: Track, xPx: Float, yPx: Float) {
		Native.appTouch(phase, t.finger, xPx / w, yPx / h)
	}

	fun handle(e: MotionEvent, density: Float) {
		val root = MainActivity.instance?.overlaySize()
		if (root != null) { w = root.first.toFloat(); h = root.second.toFloat() }
		if (w <= 0 || h <= 0) return
		val m = GameModel
		fun dp(i: Int) = Offset(e.getX(i) / density, e.getY(i) / density)

		when (e.actionMasked) {
			MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
				val i = e.actionIndex
				val id = e.getPointerId(i)
				val p = dp(i)
				if (m.mapBlockers.values.any { it.inflate(4f).contains(p) }) { ignored.add(id); return }
				m.mapTouched()	// touch play: the touchpad's cursor steps aside
				val fresh = e.actionMasked == MotionEvent.ACTION_DOWN	// no other finger down
				// a radial menu with no finger on it any more (its touch was lost): don't let it stick
				if (fresh && m.radial != null) m.radialCancel(m.radial!!.owner)
				val blocked = m.sheet != null || m.drawerOpen || m.menu != null || m.radial != null || m.assign != null
				val t = Track(nextFinger++, p, now(), blocked)
				tracks[id] = t
				send(0, t, e.getX(i), e.getY(i))
			}
			MotionEvent.ACTION_MOVE -> {
				var first = true
				for (i in 0 until e.pointerCount) {
					val t = tracks[e.getPointerId(i)] ?: continue
					// a long press on the map opened a radial menu: the same finger picks from it
					if (first && m.radial?.owner == "map") m.radialMove(dp(i))
					first = false
					send(1, t, e.getX(i), e.getY(i))
				}
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
				val i = e.actionIndex
				val id = e.getPointerId(i)
				ignored.remove(id)
				val t = tracks.remove(id) ?: return
				if (m.radial?.owner == "map") m.radialEnd(dp(i))
				if (t.quiet || claimed(t)) {
					send(3, t, e.getX(i), e.getY(i))	// ends without a tap
					// a tap outside the open panel / menu: close it, and only that
					if (t.quiet && m.radial == null && (m.sheet != null || m.drawerOpen)) m.closePanels()
				} else {
					send(2, t, e.getX(i), e.getY(i))
				}
			}
			MotionEvent.ACTION_CANCEL -> {
				// Android took the touch away: never a tap
				ignored.clear()
				m.radialCancel("map")
				for (i in 0 until e.pointerCount) {
					val t = tracks.remove(e.getPointerId(i)) ?: continue
					send(3, t, e.getX(i), e.getY(i))
				}
				tracks.clear()
			}
		}
	}
}

// ---------------------------------------------------------------- controls over the map

/** A touch that starts on this view (it sits over the map) never reaches the map
 *  underneath, even in its gaps and edges. Each use keeps its own entry. */
fun Modifier.blocksMap(id: String): Modifier = composed {
	val density = LocalDensity.current.density
	val key = remember { "$id#${UUID.randomUUID()}" }
	DisposableEffect(key) { onDispose { GameModel.mapBlockers.remove(key) } }
	this
		.onGloballyPositioned { GameModel.mapBlockers[key] = it.frameDp(density) }
		.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }	// takes the touch from the map
}

// ---------------------------------------------------------------- tap / hold / radial menus

/** A tap and a hold (0.45 s) that work inside scrolling panels: a finger that
 *  moves first scrolls, one that stays still holds, a quick one taps. Once the
 *  hold has begun, its moves are consumed (the panel stops scrolling). Points
 *  are dp in the window. */
private fun Modifier.holdCatcher(
	touched: () -> Unit = {},
	tap: (() -> Unit)?,
	began: (Offset) -> Unit,
	moved: (Offset) -> Unit = {},
	ended: (Offset?) -> Unit,	// null: cancelled
): Modifier = composed {
	val density = LocalDensity.current.density
	val box = remember { arrayOfNulls<LayoutCoordinates>(1) }
	// the gesture lives across recompositions: always call the latest callbacks
	// (a spell button on another page does that page's skill)
	val touched by rememberUpdatedState(touched)
	val tap by rememberUpdatedState(tap)
	val began by rememberUpdatedState(began)
	val moved by rememberUpdatedState(moved)
	val ended by rememberUpdatedState(ended)
	this
		.onGloballyPositioned { box[0] = it }
		.pointerInput(Unit) {
			awaitEachGesture {
				val down = awaitFirstDown(requireUnconsumed = false)
				touched()
				fun window(local: Offset): Offset {
					val c = box[0]
					val r = if (c != null && c.isAttached) c.boundsInRoot().topLeft else Offset.Zero
					return Offset((r.x + local.x) / density, (r.y + local.y) / density)
				}
				var outcome = 0	// 0 hold, 1 tap, 2 moved away / cancelled
				withTimeoutOrNull(450) {
					while (true) {
						val ev = awaitPointerEvent(PointerEventPass.Main)
						val c = ev.changes.firstOrNull { it.id == down.id } ?: continue
						if (!c.pressed) { outcome = if (c.isConsumed) 2 else 1; return@withTimeoutOrNull }
						if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop || c.isConsumed) { outcome = 2; return@withTimeoutOrNull }
					}
				}
				when (outcome) {
					1 -> tap?.invoke()
					0 -> {
						began(window(down.position))
						while (true) {
							val ev = awaitPointerEvent(PointerEventPass.Initial)
							val c = ev.changes.firstOrNull { it.id == down.id }
							if (c == null) { ended(null); break }
							c.consume()
							if (!c.pressed) { ended(window(c.position)); break }
							moved(window(c.position))
						}
					}
				}
			}
		}
}

/** Tap does `tap`; holding does `hold` instead (once). Works inside scrolling panels. */
fun Modifier.tapOrHold(tap: () -> Unit, hold: () -> Unit): Modifier =
	holdCatcher(tap = tap, began = { hold() }, ended = {})

/** Tap does `tap`; a long press opens the radial menu (`items`) around this
 *  view, and the same finger drags onto a choice and lets go. */
fun Modifier.radialPress(id: String, tap: (() -> Unit)? = null, items: () -> List<RadialItem>): Modifier = composed {
	val density = LocalDensity.current.density
	val frame = remember { arrayOf(Rect.Zero) }
	val id by rememberUpdatedState(id)
	val items by rememberUpdatedState(items)
	this
		.onGloballyPositioned { frame[0] = it.frameDp(density) }
		.holdCatcher(
			touched = { GameModel.claimMapTouch(frame[0]) },	// never a walk as well
			tap = tap,
			began = { p ->
				GameModel.openRadial(id, frame[0].center, items())
				GameModel.radialMove(p)
			},
			moved = { p -> GameModel.radialMove(p) },
			ended = { p ->
				if (p != null && GameModel.radial?.owner == id) GameModel.radialEnd(p) else GameModel.radialCancel(id)
			},
		)
}

/** An item slot's tap, and a press that fills a ring around the slot: `half`
 *  when it is half full (0.45 s; the look card), `full` when it closes (0.9 s;
 *  pick up / use). Without `full` the ring closes at `half`. Letting go before
 *  `half` is still a tap; sliding the finger away cancels. A finger that moves
 *  first scrolls the panel instead. (ItemPress in the iOS app.) */
fun Modifier.itemPress(enabled: Boolean = true, tap: (() -> Unit)?, half: (() -> Unit)?, full: (() -> Unit)? = null): Modifier = composed {
	val density = LocalDensity.current.density
	val frame = remember { arrayOf(Rect.Zero) }
	val tap by rememberUpdatedState(tap)
	val half by rememberUpdatedState(half)
	val full by rememberUpdatedState(full)
	val enabled by rememberUpdatedState(enabled)
	val progress = remember { Animatable(0f) }
	val scope = rememberCoroutineScope()
	this
		.onGloballyPositioned { frame[0] = it.frameDp(density) }
		.drawWithContent {
			drawContent()
			val p = progress.value
			if (p > 0f) {
				val d = maxOf(size.width, size.height) + 8.dp.toPx()
				val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
				drawCircle(Color.Black.copy(alpha = 0.45f), radius = d / 2, style = Stroke(4.dp.toPx()))
				drawArc(Theme.accent, -90f, 360f * p, useCenter = false, topLeft = tl, size = Size(d, d),
					style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
			}
		}
		.pointerInput(Unit) {
			awaitEachGesture {
				val down = awaitFirstDown(requireUnconsumed = false)
				if (!enabled) return@awaitEachGesture
				GameModel.claimMapTouch(frame[0])	// never a walk as well
				// the first moment: a quick tap, or a finger that moves (a scroll)
				var outcome = 0	// 0 pressing, 1 tap, 2 moved away / cancelled
				withTimeoutOrNull(ITEM_PRESS_START) {
					while (true) {
						val ev = awaitPointerEvent(PointerEventPass.Main)
						val c = ev.changes.firstOrNull { it.id == down.id } ?: continue
						if (!c.pressed) { outcome = if (c.isConsumed) 2 else 1; return@withTimeoutOrNull }
						if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop || c.isConsumed) { outcome = 2; return@withTimeoutOrNull }
					}
				}
				if (outcome == 1) { tap?.invoke(); return@awaitEachGesture }
				if (outcome == 2) return@awaitEachGesture
				val h = half; val f = full
				val total = if (h == null && f == null) null else if (f == null) ITEM_PRESS_HALF else ITEM_PRESS_FULL
				val ring = total?.let { t ->
					scope.launch {
						progress.snapTo(ITEM_PRESS_START.toFloat() / t)
						progress.animateTo(1f, tween((t - ITEM_PRESS_START).toInt(), easing = LinearEasing))
					}
				}
				var stage = 0	// 0 pressing, 1 half done, 2 full done
				val slide = 14.dp.toPx()
				while (true) {
					val elapsed = SystemClock.uptimeMillis() - down.uptimeMillis
					if (total != null && stage == 0 && elapsed >= ITEM_PRESS_HALF) {
						stage = 1
						Haptics.tap()
						h?.invoke()
					}
					if (f != null && stage == 1 && elapsed >= ITEM_PRESS_FULL) {
						stage = 2
						Haptics.tap(Haptics.MEDIUM)
						f()
						ring?.cancel()
						scope.launch { progress.snapTo(0f) }
					}
					val next = if (total == null) null else if (stage == 0) ITEM_PRESS_HALF else if (stage == 1 && f != null) ITEM_PRESS_FULL else null
					val ev = if (next != null) withTimeoutOrNull(maxOf(1L, next - elapsed)) { awaitPointerEvent(PointerEventPass.Initial) }
						else awaitPointerEvent(PointerEventPass.Initial)
					if (ev == null) continue	// time for the next stage
					val c = ev.changes.firstOrNull { it.id == down.id } ?: break
					c.consume()	// the panel doesn't scroll under a press
					if (!c.pressed) {
						if (stage == 0) tap?.invoke()	// let go early: a tap after all
						break
					}
					if (stage < 2 && (c.position - down.position).getDistance() > slide) break	// slid away: nothing more happens
				}
				ring?.cancel()
				scope.launch { progress.snapTo(0f) }
			}
		}
}

private const val ITEM_PRESS_START = 120L	// ms: the ring starts
private const val ITEM_PRESS_HALF = 450L	// the look card
private const val ITEM_PRESS_FULL = 900L	// pick up / use

/** The ring of choices around a long press (GameModel.openRadial). It never
 *  takes touches itself: the finger that opened it drives it. Fills the window. */
@Composable
fun RadialMenuView(r: Radial) {
	Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f))) {
		Canvas(Modifier.fillMaxSize()) {
			val c = Offset(r.center.x.dp.toPx(), r.center.y.dp.toPx())
			r.finger?.let { f ->
				drawLine(Theme.accent.copy(alpha = 0.7f), c, Offset(f.x.dp.toPx(), f.y.dp.toPx()), strokeWidth = 2.dp.toPx(),
					cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
			}
			drawCircle(Theme.accent, radius = 5.dp.toPx(), center = c)
		}
		r.items.forEachIndexed { i, item ->
			val on = r.hover == item.id
			val s by animateFloatAsState(if (on) 1.2f else 1f, label = "radial")
			val p = r.positions[i]
			val half = Radial.ICON_SIZE / 2
			Box(
				Modifier
					.offset((p.x - half).dp, (p.y - half).dp)
					.size(Radial.ICON_SIZE.dp)
					.scale(s)
					.shadow(6.dp, CircleShape)
					.background(if (on) hex(0x5b4d2a) else hex(0x16141c).copy(alpha = 0.95f), CircleShape)
					.border(if (on) 3.dp else 2.dp, item.tint ?: if (on) Theme.accent else if (item.danger) Theme.bad else Theme.line, CircleShape),
				contentAlignment = Alignment.Center,
			) {
				Text(item.icon, fontSize = 26.sp)
			}
		}
	}
}

// ---------------------------------------------------------------- tells as notifications

/** A tell that comes in while the app isn't in front shows as a notification, as long as
 *  "Notify me of tells" is on (Settings). Tapping it opens the tell's tab in Chat
 *  (MainActivity.onNewIntent). Coming back to the app clears them, since they're all
 *  in the chat by then. Like TellNotes in Bridge.swift. */
object TellNotes {
	private const val CHANNEL = "tells"
	const val EXTRA = "tell"
	private var next = 1

	private fun channel(a: MainActivity) {
		val ch = NotificationChannel(CHANNEL, "Tells", NotificationManager.IMPORTANCE_HIGH)
		ch.description = "Players telling you something while the game is in the background"
		a.getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
	}

	/** Android 13 and later ask the player (until they say no twice; then the system settings) */
	fun ask() {
		val a = MainActivity.instance ?: return
		channel(a)
		if (Build.VERSION.SDK_INT >= 33 &&
			ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
			ActivityCompat.requestPermissions(a, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
		}
	}

	fun post(from: String, text: String) {
		val a = MainActivity.instance ?: return
		if (MainActivity.inFront) return
		if (Build.VERSION.SDK_INT >= 33 &&
			ContextCompat.checkSelfPermission(a, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
		channel(a)
		val open = Intent(a, MainActivity::class.java).putExtra(EXTRA, from).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
		val tap = PendingIntent.getActivity(a, from.lowercase().hashCode(), open,
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
		val n = NotificationCompat.Builder(a, CHANNEL)
			.setSmallIcon(R.drawable.ic_stat_tell)
			.setContentTitle(from)
			.setContentText(text)
			.setStyle(NotificationCompat.BigTextStyle().bigText(text))
			.setCategory(NotificationCompat.CATEGORY_MESSAGE)
			.setPriority(NotificationCompat.PRIORITY_HIGH)
			.setContentIntent(tap)
			.setAutoCancel(true)
			.setGroup("tell." + from.lowercase())	// one stack per player
			.build()
		try { NotificationManagerCompat.from(a).notify(next++, n) } catch (_: SecurityException) {}
	}

	fun clear() {
		MainActivity.instance?.let { NotificationManagerCompat.from(it).cancelAll() }
	}
}

// ---------------------------------------------------------------- keeping the connection while in the background

/** When the player swipes away or locks the phone, Android soon freezes the app and
 *  cuts its network (cached apps, Doze), and the game drops off the server. A
 *  foreground service keeps it up instead, so the character stays connected while
 *  you're elsewhere, like KeepAlive in Bridge.swift: it
 *  runs from leaving the app while in the game until you're back (or log out), with a
 *  notification that says so, and holds the CPU and Wi-Fi awake. The game loop keeps
 *  running, without drawing. If Android ends it all the same (low memory, a phone
 *  maker's battery saver), the game logs in again when the app comes back (socket.c). */
class KeepAlive : android.app.Service() {
	companion object {
		private const val CHANNEL = "playing"
		private const val ID = 1_000_000	// apart from TellNotes' numbers
		var running = false
			private set

		fun start() {
			val a = MainActivity.instance ?: return
			if (running || !GameModel.gameVisible) return
			try {
				ContextCompat.startForegroundService(a, Intent(a, KeepAlive::class.java))
			} catch (e: Exception) {	// Android refused (it's already in the background): nothing to hold
				android.util.Log.w("TLG", "keepalive not started: $e")
			}
		}

		fun stop() {
			val a = MainActivity.instance ?: return
			a.stopService(Intent(a, KeepAlive::class.java))
		}
	}

	private var wake: android.os.PowerManager.WakeLock? = null
	private var wifi: android.net.wifi.WifiManager.WifiLock? = null

	override fun onBind(intent: Intent?) = null

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		val nm = getSystemService(NotificationManager::class.java)
		nm?.createNotificationChannel(NotificationChannel(CHANNEL, "Playing in the background", NotificationManager.IMPORTANCE_LOW).apply {
			description = "Shown while the game stays connected with the app in the background"
			setShowBadge(false)
		})
		val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
		val n = NotificationCompat.Builder(this, CHANNEL)
			.setSmallIcon(R.drawable.ic_stat_tell)
			.setContentTitle(getString(R.string.app_name))
			.setContentText("Still connected. Tap to return to the game.")
			.setOngoing(true)
			.setSilent(true)
			.setCategory(NotificationCompat.CATEGORY_SERVICE)
			.setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
			.build()
		try {
			if (Build.VERSION.SDK_INT >= 34)
				startForeground(ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
			else
				startForeground(ID, n)
		} catch (e: Exception) {
			android.util.Log.w("TLG", "keepalive not in the foreground: $e")
			stopSelf()
			return START_NOT_STICKY
		}

		if (wake == null) {
			val pm = getSystemService(android.os.PowerManager::class.java)
			wake = pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "TheLastGate:connected")?.apply {
				setReferenceCounted(false)
				acquire()
			}
		}
		if (wifi == null) {
			val wm = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
			@Suppress("DEPRECATION")	// still keeps Wi-Fi from sleeping with the screen off
			wifi = wm?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "TheLastGate:connected")?.apply {
				setReferenceCounted(false)
				acquire()
			}
		}
		if (!running) {
			running = true
			if (!SDLActivity.mBrokenLibraries) Native.appNoteKeepalive(true)
		}
		return START_NOT_STICKY	// if Android ends the app, there's no game left to hold
	}

	override fun onDestroy() {
		if (running) {
			running = false
			if (!SDLActivity.mBrokenLibraries) Native.appNoteKeepalive(false)
		}
		wake?.let { if (it.isHeld) it.release() }
		wake = null
		wifi?.let { if (it.isHeld) it.release() }
		wifi = null
		super.onDestroy()
	}

	/** swiped out of the recent apps: the game ends with it */
	override fun onTaskRemoved(rootIntent: Intent?) {
		stopSelf()
		super.onTaskRemoved(rootIntent)
	}
}
