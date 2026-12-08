/*
 * MainActivity.kt - the app: SDL's activity (it owns the window, runs the game
 * loop on its own thread and draws the map with OpenGL ES), with the Compose
 * touch interface laid over it, like the SwiftUI overlay on iOS.
 */
package com.thelastgate.client

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import org.libsdl.app.SDLActivity
import java.io.File

class MainActivity : SDLActivity() {
	companion object {
		var instance: MainActivity? = null
			private set
		/** in front (resumed): tells show in the chat, not as notifications (TellNotes) */
		var inFront = false
			private set
		private const val TAG = "TLG"
	}

	private var overlay: ComposeView? = null

	// Load / Save of character files (Files in Platform.kt)
	val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { Files.picked(it) }
	val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { Files.exported(it) }

	override fun getLibraries() = arrayOf("SDL2", "main")
	override fun getMainFunction() = "app_main"	// android.c: takes the game's turn lock, then SDL_main

	override fun onCreate(savedInstanceState: Bundle?) {
		instance = this
		Prefs.init(this)
		val game = unpackGame()
		super.onCreate(savedInstanceState)	// loads libmain.so; the game starts once the window's surface is ready
		if (SDLActivity.mBrokenLibraries) return

		val data = File(filesDir, "data").apply { mkdirs() }
		val temp = File(cacheDir, "tmp").apply { mkdirs() }
		Native.setPaths(game.path, data.path, temp.path, resources.displayMetrics.density)
		Native.soundSetVolume(GameModel.volume)

		attachUi()

		// Back closes panels and menus; with nothing open the app goes to the background
		// (it keeps the game, as switching away does) instead of ending it
		onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				if (!GameModel.back()) moveTaskToBack(true)
			}
		})
	}

	/** puts the Compose interface over SDL's view (once) */
	fun attachUi() {
		if (overlay != null) return
		val layout = SDLActivity.getContentView() as? ViewGroup ?: return
		val v = ComposeView(this).apply {
			setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
			setContent { RootView() }
		}
		layout.addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		Haptics.view = v
		overlay = v
	}

	/** the overlay's size in pixels (the same as SDL's window) */
	fun overlaySize(): Pair<Int, Int>? = overlay?.let { if (it.width > 0) it.width to it.height else null }

	fun keepScreenOn(on: Boolean) {
		if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
		else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
	}

	// The game keeps running (connected, not drawing) while the app is in the
	// background, held up by KeepAlive (Platform.kt) while you're in the game; if
	// Android stops it all the same, it logs in again on return (socket.c).
	// KeepAlive starts here, while the app is still in front: Android refuses
	// a foreground service started from the background.
	override fun onPause() {
		inFront = false
		if (!SDLActivity.mBrokenLibraries) {
			Native.appNoteBackground(true)
			KeepAlive.start()
		}
		super.onPause()
	}

	override fun onResume() {
		super.onResume()
		inFront = true
		if (!SDLActivity.mBrokenLibraries) Native.appNoteBackground(false)
		KeepAlive.stop()
		TellNotes.clear()
	}

	// a tell's notification tapped (TellNotes): open their tab
	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		val from = intent.getStringExtra(TellNotes.EXTRA) ?: return
		if (GameModel.gameVisible) GameModel.openChat(if (from == "Somebody") ChatTab.Local else ChatTab.Dm(from))
	}

	override fun onDestroy() {
		super.onDestroy()
		if (instance === this) instance = null
		Haptics.view = null
	}

	/** The graphics and sounds ship in the APK (assets/game); the game reads them
	 *  as files, so they're unpacked into the app's files folder, again only when
	 *  the APK brings different ones. */
	private fun unpackGame(): File {
		val dest = File(filesDir, "game")
		val want = try { assets.open("game/VERSION").bufferedReader().use { it.readText().trim() } } catch (e: Exception) { "" }
		val have = File(dest, "VERSION").let { if (it.exists()) it.readText().trim() else "-" }
		if (want == have) return dest
		Log.i(TAG, "unpacking game data")
		dest.deleteRecursively()
		copyAssets("game", dest)
		File(dest, "VERSION").writeText(want)
		return dest
	}

	private fun copyAssets(path: String, to: File) {
		val list = assets.list(path) ?: emptyArray()
		if (list.isEmpty()) {	// a file
			to.parentFile?.mkdirs()
			assets.open(path).use { i -> to.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
			return
		}
		to.mkdirs()
		for (name in list) if (name != "VERSION") copyAssets("$path/$name", File(to, name))
	}
}
