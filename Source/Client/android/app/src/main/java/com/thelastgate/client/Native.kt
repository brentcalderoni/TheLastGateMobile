/*
 * Native.kt - the Kotlin side of android.c (the Android counterpart of the iOS
 * app's Bridge.swift and bridging header).
 *
 * SDL runs the game loop on its own thread. The functions below marked
 * "external" call into the game; android.c makes each one wait for the game
 * loop's turn (app_lock), so like on iOS they run between two steps of it.
 * The @JvmStatic functions are called by the game (on SDL's thread, holding
 * that lock): they only post work to the main thread, never call back in.
 */
package com.thelastgate.client

import android.os.Handler
import android.os.Looper
import java.io.File

object Native {
	private val main = Handler(Looper.getMainLooper())
	private fun ui(block: () -> Unit) { main.post(block) }

	// ---------------------------------------------------------------- the game (android.c)

	@JvmStatic external fun setPaths(game: String, data: String, temp: String, density: Float)

	/* mobile_ui.c: state as JSON, and actions (queued, run by the game loop).
	   The polling ones return null when the game is busy for a moment. */
	@JvmStatic external fun uiState(): String?
	@JvmStatic external fun uiLog(since: Int): String?
	@JvmStatic external fun uiQueue(op: Int, a: Int, b: Int, c: Int)
	@JvmStatic external fun uiDrag(kind: Int, x: Float, y: Float, phase: Int): String?
	@JvmStatic external fun uiTargetNext(): String?
	@JvmStatic external fun uiPentNext(): String?
	@JvmStatic external fun uiQuests(): String?
	@JvmStatic external fun uiPoles(): String?
	/** where you stand and the selected character's tile: {"x","y","t","tx","ty"} (the quest location log) */
	@JvmStatic external fun uiWhere(): String?
	/** the quest guide's arrow to a world tile: {"d": tiles, "a": degrees clockwise from up on the screen} */
	@JvmStatic external fun uiGuide(x: Int, y: Int): String?
	@JvmStatic external fun uiSay(text: String)
	/** a Casino panel button (mobile_ui.c ui_casino): says the words to the dealer */
	@JvmStatic external fun uiCasino(what: Int)
	@JvmStatic external fun uiMacro(who: Int, unselect: Int, skills: String)
	@JvmStatic external fun uiBuffgear(on: Int, sets: String)
	@JvmStatic external fun uiBuffgearLearn()

	/** the explored map around the player / a sprite: [width, height, ARGB pixels...] */
	@JvmStatic external fun uiMinimap(size: Int): IntArray?
	/** the same with its middle moved by uiMapPan (the Map panel, which can be dragged) */
	@JvmStatic external fun uiMinimapView(size: Int): IntArray?
	/** op 0: back to you, 1: the middle a tiles across and b down from you, 2 / 3: how far across / down now (mobile_ui.c ui_map_pan) */
	@JvmStatic external fun uiMapPan(op: Int, a: Int, b: Int): Int
	/** the login screen's Export map: the explored map as a TLG.map file (engine.c xmap_export), null for none */
	@JvmStatic external fun xmapExport(): ByteArray?
	@JvmStatic external fun uiSprite(nr: Int): IntArray?

	/* mobile_ui.c: a tablet held sideways, the touchpad's cursor on the map (window dp);
	   mobile.c: the map's playfield corners, top, right, bottom, left as x/y pairs (null: busy) */
	@JvmStatic external fun uiCursorOk(x: Float, y: Float): Boolean
	@JvmStatic external fun uiCursorHome(): FloatArray
	@JvmStatic external fun uiCursor(on: Int, x: Float, y: Float, mods: Int)
	@JvmStatic external fun uiCursorClick(right: Int, mods: Int): Int
	@JvmStatic external fun uiViewDiamond(): FloatArray?

	/* mobile.c: panels, zoom, keys; chat text; the area the interface covers (dp) */
	@JvmStatic external fun mobileCmd(cmd: Int)
	@JvmStatic external fun mobileType(text: String)
	@JvmStatic external fun mobileState(): Int
	@JvmStatic external fun mobileSetInset(right: Int, bottom: Int)
	@JvmStatic external fun mobileSetInsetLeft(left: Int)

	/** sdl_sound.c: the volume slider (Settings), 0..100 */
	@JvmStatic external fun soundSetVolume(pct: Int)

	/* launcher.c: the login screen */
	@JvmStatic external fun webLoginClick(id: Int)
	@JvmStatic external fun webLoginSet(f: Int, text: String)
	@JvmStatic external fun webLoginState(): String?
	@JvmStatic external fun webLoginBundle(json: String)
	@JvmStatic external fun webLoginBundleTake(): String?
	@JvmStatic external fun webLoginChars(): String?
	@JvmStatic external fun webLoginChar(op: Int, file: String)

	/* android.c */
	/** a touch on the map: phase 0 down, 1 moved, 2 up, 3 cancelled (no tap); x, y 0..1 across the window */
	@JvmStatic external fun appTouch(phase: Int, finger: Long, x: Float, y: Float)
	@JvmStatic external fun appFileDone(ok: Boolean)
	@JvmStatic external fun appNoteBackground(on: Boolean)
	@JvmStatic external fun appNoteKeepalive(on: Boolean)
	@JvmStatic external fun appLeaveGame()

	// ---------------------------------------------------------------- called by the game (tlg_ui_* on iOS)

	@JvmStatic fun uiAttach() = ui { MainActivity.instance?.attachUi() }

	@JvmStatic fun haptic(ms: Int) = ui { Haptics.tap(if (ms >= 20) Haptics.MEDIUM else Haptics.LIGHT) }

	/** x, y: dp across the window (mobile.c works in dp) */
	@JvmStatic fun mapMenu(x: Float, y: Float, gx: Int, gy: Int, json: String) =
		ui { GameModel.mapMenu(x, y, gx, gy, json) }

	@JvmStatic fun loginShow(on: Boolean) = ui { GameModel.showLogin(on) }

	@JvmStatic fun gameShow(on: Boolean) = ui { GameModel.showGame(on) }

	@JvmStatic fun pickFile(dest: String) = ui { Files.pick(File(dest)) }

	/** the game deletes its file right after: copy it now, on the game's thread */
	@JvmStatic fun exportFile(path: String, name: String) {
		val copy = Files.tempCopy(File(path), name) ?: return
		ui { Files.export(copy) }
	}

	@JvmStatic fun shareFile(path: String) {
		val f = File(path)
		val copy = Files.tempCopy(f, f.name) ?: return
		ui { Files.share(copy) }
	}
}
