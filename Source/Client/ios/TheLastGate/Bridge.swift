/*
 * Bridge.swift - the native side of ios.c.
 *
 * SDL owns the app (UIApplication and its delegate) and runs the game loop on
 * the main thread. Once its window exists, ios.c calls tlg_ui_attach() and
 * the SwiftUI interface is laid over SDL's view. UIKit (and so this
 * interface) runs whenever the game loop pumps SDL events, so everything here
 * is on the main thread, between two steps of the game loop.
 */
import AVFoundation
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import UserNotifications

// MARK: - called from C (ios.c)

@_cdecl("tlg_ui_attach")
public func tlg_ui_attach(_ window: UnsafeMutableRawPointer?) {
	guard let window else { return }
	let w = Unmanaged<UIWindow>.fromOpaque(window).takeUnretainedValue()
	MainActor.assumeIsolated { Overlay.attach(to: w) }
}

@_cdecl("tlg_ui_haptic")
public func tlg_ui_haptic(_ ms: Int32) {
	MainActor.assumeIsolated { Haptics.tap(ms >= 20 ? .medium : .light) }
}

@_cdecl("tlg_ui_map_menu")
public func tlg_ui_map_menu(_ x: Float, _ y: Float, _ gx: Int32, _ gy: Int32, _ json: UnsafePointer<CChar>?) {
	guard let json else { return }
	let s = String(cString: json)
	MainActor.assumeIsolated {
		GameModel.shared.mapMenu(at: CGPoint(x: CGFloat(x), y: CGFloat(y)), gx: Int(gx), gy: Int(gy), json: s)
	}
}

@_cdecl("tlg_ui_login_show")
public func tlg_ui_login_show(_ on: Int32) {
	MainActor.assumeIsolated { GameModel.shared.showLogin(on != 0) }
}

@_cdecl("tlg_ui_game_show")
public func tlg_ui_game_show(_ on: Int32) {
	MainActor.assumeIsolated { GameModel.shared.showGame(on != 0) }
}

@_cdecl("tlg_ui_pick_file")
public func tlg_ui_pick_file(_ dest: UnsafePointer<CChar>?) {
	guard let dest else { app_file_done(0); return }
	let path = String(cString: dest)
	MainActor.assumeIsolated { Files.shared.pick(to: URL(fileURLWithPath: path)) }
}

@_cdecl("tlg_ui_export_file")
public func tlg_ui_export_file(_ path: UnsafePointer<CChar>?, _ name: UnsafePointer<CChar>?) {
	guard let path, let name else { return }
	let p = String(cString: path), n = String(cString: name)
	MainActor.assumeIsolated { Files.shared.export(URL(fileURLWithPath: p), as: n) }
}

@_cdecl("tlg_ui_share_file")
public func tlg_ui_share_file(_ path: UnsafePointer<CChar>?) {
	guard let path else { return }
	let p = String(cString: path)
	MainActor.assumeIsolated { Files.shared.share(URL(fileURLWithPath: p)) }
}

// MARK: - the overlay

@MainActor
enum Overlay {
	private(set) static var host: UIViewController?

	static func attach(to window: UIWindow) {
		guard host == nil, let root = window.rootViewController else { return }
		let h = UIHostingController(rootView: RootView().environmentObject(GameModel.shared))
		h.view.backgroundColor = .clear
		h.view.isMultipleTouchEnabled = true
		root.addChild(h)
		h.view.frame = root.view.bounds
		h.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
		root.view.addSubview(h.view)
		h.didMove(toParent: root)
		host = h
		Background.shared.start()
		TellNotes.shared.start()
	}

	/// where pickers and share sheets are presented from
	static var presenter: UIViewController? {
		var vc = host?.parent ?? host
		while let p = vc?.presentedViewController, !p.isBeingDismissed { vc = p }
		return vc
	}
}

// MARK: - touches on the map -> mobile.c (as SDL finger events)

struct TouchSurface: UIViewRepresentable {
	func makeUIView(context: Context) -> TouchSurfaceView { TouchSurfaceView() }
	func updateUIView(_ view: TouchSurfaceView, context: Context) {}
}

final class TouchSurfaceView: UIView {
	// touches that began while a panel or menu was open: a tap only closes it
	// (never a click on the map), but holding still opens the map's radial menu
	private var quiet = Set<ObjectIdentifier>()
	// touches that began on a control over the map (GameModel.mapBlockers): the map never hears of them
	private var ignored = Set<ObjectIdentifier>()
	// where each touch started (window coordinates) and when, for GameModel.mapClaims
	private var starts: [ObjectIdentifier: (p: CGPoint, at: TimeInterval)] = [:]

	/// a control over the map took this touch after all (GameModel.claimMapTouch)
	private func claimed(_ t: UITouch) -> Bool {
		guard let s = starts[ObjectIdentifier(t)] else { return false }
		let claims = MainActor.assumeIsolated { GameModel.shared.mapClaims }
		return claims.contains { $0.at >= s.at - 0.5 && $0.rect.insetBy(dx: -8, dy: -8).contains(s.p) }
	}

	override init(frame: CGRect) {
		super.init(frame: frame)
		isMultipleTouchEnabled = true
		backgroundColor = .clear
	}

	required init?(coder: NSCoder) { fatalError() }

	// a long press on the map opened a radial menu: the same finger picks from it
	private func radial(_ touches: Set<UITouch>, ended: Bool) {
		MainActor.assumeIsolated {
			let m = GameModel.shared
			guard m.radial?.owner == "map", let window, let t = touches.first else { return }
			let p = t.location(in: window)
			if ended { m.radialEnd(p) } else { m.radialMove(p) }
		}
	}

	private func send(_ touches: Set<UITouch>, _ phase: Int32) {
		guard let window else { return }
		let size = window.bounds.size
		guard size.width > 0, size.height > 0 else { return }
		for t in touches {
			let p = t.location(in: window)
			let id = Int64(Int(bitPattern: Unmanaged.passUnretained(t).toOpaque()))	// the same UITouch for the whole gesture
			app_touch(phase, id, Float(p.x / size.width), Float(p.y / size.height))
		}
	}

	/// leave out the touches that belong to a control over the map
	private func mine(_ touches: Set<UITouch>) -> Set<UITouch> {
		touches.filter { !ignored.contains(ObjectIdentifier($0)) }
	}

	override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
		let blockers = MainActor.assumeIsolated { Array(GameModel.shared.mapBlockers.values) }
		var touches = touches
		if let window {
			for t in touches {
				let p = t.location(in: window)
				if blockers.contains(where: { $0.insetBy(dx: -4, dy: -4).contains(p) }) {
					ignored.insert(ObjectIdentifier(t))
					touches.remove(t)
				}
			}
		}
		guard !touches.isEmpty else { return }
		MainActor.assumeIsolated { GameModel.shared.mapTouched() }	// touch play: the touchpad's cursor steps aside
		if let window {
			for t in touches { starts[ObjectIdentifier(t)] = (t.location(in: window), t.timestamp) }
		}
		// While a panel or menu is open a tap elsewhere only closes it (the SwiftUI
		// layer above does that), so such a touch ends without a click (below).
		// It still goes to mobile.c: holding it opens the map's radial menu, which
		// closes the panels first (GameModel.mapMenu).
		let fresh = (event?.allTouches?.count ?? touches.count) == touches.count	// no other finger down
		let blocked = MainActor.assumeIsolated { () -> Bool in
			let m = GameModel.shared
			// a radial menu with no finger on it any more (its touch was lost): don't let it stick
			if fresh, m.radial != nil { m.radialCancel(owner: m.radial!.owner) }
			return m.sheet != nil || m.drawerOpen || m.menu != nil || m.radial != nil || m.assign != nil
		}
		if blocked { for t in touches { quiet.insert(ObjectIdentifier(t)) } }
		send(touches, 0)
	}
	override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
		let touches = mine(touches)
		guard !touches.isEmpty else { return }
		radial(touches, ended: false)
		send(touches, 1)
	}
	override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
		let all = touches
		let touches = mine(touches)
		for t in all { ignored.remove(ObjectIdentifier(t)) }
		guard !touches.isEmpty else { return }
		radial(touches, ended: true)
		let q = touches.filter { quiet.contains(ObjectIdentifier($0)) || claimed($0) }
		for t in touches { quiet.remove(ObjectIdentifier(t)); starts[ObjectIdentifier(t)] = nil }
		if !q.isEmpty { send(q, 3) }	// ends without a tap
		let rest = touches.subtracting(q)
		if !rest.isEmpty { send(rest, 2) }
	}
	override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
		// iOS took the touch away (e.g. the interface above recognized it): never a tap
		let all = touches
		let touches = mine(touches)
		for t in all { ignored.remove(ObjectIdentifier(t)) }
		guard !touches.isEmpty else { return }
		for t in touches { quiet.remove(ObjectIdentifier(t)); starts[ObjectIdentifier(t)] = nil }
		MainActor.assumeIsolated { GameModel.shared.radialCancel(owner: "map") }
		send(touches, 3)
	}
}

// MARK: - tells as notifications

/// A tell that comes in while the app isn't in front (in the background, or another
/// app over it) shows as a notification, as long as "Notify me of tells" is on
/// (Settings). Tapping it opens the tell's tab in Chat. Coming back to the app
/// clears them, since they're all in the chat by then.
@MainActor
final class TellNotes: NSObject, UNUserNotificationCenterDelegate {
	static let shared = TellNotes()
	private var started = false

	func start() {
		guard !started else { return }
		started = true
		UNUserNotificationCenter.current().delegate = self
		NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { _ in
			UNUserNotificationCenter.current().removeAllDeliveredNotifications()
		}
	}

	/// iOS asks the player once; after that this does nothing (they can change it in the Settings app)
	func ask() {
		UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
	}

	func post(from: String, text: String) {
		guard UIApplication.shared.applicationState != .active else { return }
		let c = UNMutableNotificationContent()
		c.title = from
		c.body = text
		c.sound = .default
		c.threadIdentifier = "tell." + from.lowercased()	// one stack per player
		c.userInfo = ["tell": from]
		UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: c, trigger: nil))
	}

	// tapped: open their tab
	nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
						withCompletionHandler done: @escaping () -> Void) {
		let from = response.notification.request.content.userInfo["tell"] as? String
		DispatchQueue.main.async {
			MainActor.assumeIsolated {
				let m = GameModel.shared
				if let from, m.gameVisible { m.openChat(from == "Somebody" ? .local : .dm(from)) }
			}
			done()
		}
	}

	// in front: the chat shows it already
	nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
						withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
		done([])
	}
}

// MARK: - keeping the connection while in the background

/// When the player swipes away, iOS suspends the app after a few seconds. Two
/// things keep it running instead, so the game stays connected and the
/// character stays connected while you're in another app:
/// - background time (iOS grants about 30 seconds), to bridge the switch;
/// - KeepAlive: silent audio, played on and on while you're in the game. An app
///   playing audio isn't suspended (the "audio" background mode, project.yml),
///   for as long as the player likes. It costs some battery.
/// The game loop keeps running, without drawing. If iOS ends it all the same
/// (low memory, a long phone call), the game logs in again when the app comes
/// back (socket.c).
@MainActor
final class Background {
	static let shared = Background()
	private var task: UIBackgroundTaskIdentifier = .invalid
	private var started = false

	func start() {
		guard !started else { return }
		started = true
		let nc = NotificationCenter.default
		nc.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { _ in
			MainActor.assumeIsolated { Background.shared.entered() }
		}
		nc.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { _ in
			MainActor.assumeIsolated { Background.shared.returned() }
		}
		// the audio starts already on the way out (iOS is surer to let it start
		// while the app is still in front), and stops if it didn't go after all
		// (Control Center, a notification pulled down). The game's own sounds
		// pause while it's away: played in the background they would pause the
		// player's podcast or audiobook (sdl_sound.c), as Android's SDL does itself.
		nc.addObserver(forName: UIApplication.willResignActiveNotification, object: nil, queue: .main) { _ in
			MainActor.assumeIsolated {
				sound_pause(1)
				if GameModel.shared.gameVisible { KeepAlive.shared.start() }
			}
		}
		nc.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { _ in
			MainActor.assumeIsolated {
				KeepAlive.shared.stop()
				sound_pause(0)
			}
		}
	}

	private func entered() {
		app_note_background(1)
		guard GameModel.shared.gameVisible else { return }
		KeepAlive.shared.start()
		if task == .invalid {
			task = UIApplication.shared.beginBackgroundTask(withName: "Stay connected") {
				MainActor.assumeIsolated { Background.shared.end() }	// time's up: KeepAlive holds it from here
			}
		}
	}

	private func returned() {
		app_note_background(0)
		KeepAlive.shared.stop()
		end()
	}

	/// left the game (logged out): nothing to keep up
	func gameEnded() {
		KeepAlive.shared.stop()
	}

	private func end() {
		if task != .invalid {
			UIApplication.shared.endBackgroundTask(task)
			task = .invalid
		}
	}
}

/// Plays one second of silence over and over while the app is in the
/// background, which keeps iOS from suspending it. The audio session is
/// switched to playback (needed in the background) mixed with others (your
/// music keeps playing; the game's own sounds are paused meanwhile, see
/// Background); back in the foreground it returns to SDL's ambient
/// (sdl_main.c: follows the silent switch).
@MainActor
final class KeepAlive {
	static let shared = KeepAlive()
	private var player: AVAudioPlayer?
	private var observing = false

	func start() {
		guard player == nil else { return }
		let session = AVAudioSession.sharedInstance()
		observe()
		AudioLog.note("keepalive start, before")
		do {
			// Change the category while the session is inactive, as Apple advises:
			// changed while active (the game's sound has it active), other apps'
			// spoken audio (podcasts, audiobooks) could be stopped. Deactivating can
			// fail while the game's (paused) sound still holds the session; carry on.
			do { try session.setActive(false) } catch { AudioLog.note("deactivate failed: \(error)") }
			try session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
			try session.setActive(true)
			let p = try AVAudioPlayer(data: Self.silence)
			p.numberOfLoops = -1
			p.volume = 0.01		// silent samples anyway; not 0, which iOS may treat as not playing
			guard p.play() else { AudioLog.note("player would not play"); restore(); return }
			player = p
		} catch {
			AudioLog.note("keepalive start failed: \(error)")
			restore()
			return
		}
		app_note_keepalive(1)
		AudioLog.note("keepalive start, after")
	}

	func stop() {
		guard let p = player else { return }
		p.stop()
		player = nil
		app_note_keepalive(0)
		restore()
		AudioLog.note("keepalive stop")
	}

	private func observe() {
		guard !observing else { return }
		observing = true
		let nc = NotificationCenter.default
		// a phone call or Siri stops it: start again once that's over
		nc.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { n in
			let type = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
			let ended = type == AVAudioSession.InterruptionType.ended.rawValue
			AudioLog.note("interruption \(ended ? "ended" : "began") \(n.userInfo ?? [:])")
			MainActor.assumeIsolated { if ended { KeepAlive.shared.resume() } }
		}
		nc.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { n in
			AudioLog.note("route change \(n.userInfo?[AVAudioSessionRouteChangeReasonKey] ?? "?")")
		}
		nc.addObserver(forName: AVAudioSession.silenceSecondaryAudioHintNotification, object: nil, queue: .main) { n in
			AudioLog.note("silence secondary hint \(n.userInfo?[AVAudioSessionSilenceSecondaryAudioHintTypeKey] ?? "?")")
		}
	}

	private func resume() {
		guard let p = player else { return }
		try? AVAudioSession.sharedInstance().setActive(true)
		p.play()
	}

	/// back to SDL's ambient (sdl_main.c), set the way SDL sets it so SDL leaves it be.
	/// Deactivated first, telling other apps they may resume, should one have stopped.
	private func restore() {
		let session = AVAudioSession.sharedInstance()
		try? session.setActive(false, options: .notifyOthersOnDeactivation)
		try? session.setCategory(.ambient, mode: .default, options: [.mixWithOthers])
		try? session.setActive(true)
	}

	/// one second of 8 kHz mono 16-bit silence, as a WAV file
	private static let silence: Data = {
		let rate: UInt32 = 8000, samples: UInt32 = 8000, bytes = samples * 2
		var d = Data()
		func u32(_ v: UInt32) { var x = v.littleEndian; d.append(Data(bytes: &x, count: 4)) }
		func u16(_ v: UInt16) { var x = v.littleEndian; d.append(Data(bytes: &x, count: 2)) }
		d.append(contentsOf: Array("RIFF".utf8)); u32(36 + bytes)
		d.append(contentsOf: Array("WAVEfmt ".utf8)); u32(16)
		u16(1); u16(1); u32(rate); u32(rate * 2); u16(2); u16(16)
		d.append(contentsOf: Array("data".utf8)); u32(bytes)
		d.append(Data(count: Int(bytes)))
		return d
	}()
}

/// Diagnostics for background audio, in Xcode's console (and Console.app):
/// the session's state each time the app changes it, and what other apps do to it.
enum AudioLog {
	static func note(_ what: String) {
		let s = AVAudioSession.sharedInstance()
		NSLog("[audio] %@ | category %@ options %lu other audio %@ silence hint %@",
		      what, s.category.rawValue, s.categoryOptions.rawValue,
		      s.isOtherAudioPlaying ? "yes" : "no", s.secondaryAudioShouldBeSilencedHint ? "yes" : "no")
	}
}

// MARK: - character files and screenshots

/// Load and Save use the iOS Files pickers: character files (.moa), and bundles (.tlgb:
/// a character and its settings, launcher.c bundle_save), are read
/// from and written to wherever the player chooses (iCloud Drive, On My
/// iPhone, a USB drive...), not kept inside the app. They are the same files
/// the Windows, Linux and browser clients use.
@MainActor
final class Files: NSObject, UIDocumentPickerDelegate {
	static let shared = Files()
	static let moaType = UTType(importedAs: "com.thelastgate.character")
	static let bundleType = UTType(importedAs: "com.thelastgate.bundle")

	private var done: (([URL]?) -> Void)?

	func pick(to dest: URL) {
		let types = dest.pathExtension == "tlgb"	// launcher.c bundle_load
			? [Self.bundleType, UTType(filenameExtension: "tlgb"), .json].compactMap { $0 }
			: [Self.moaType, UTType(filenameExtension: "moa")].compactMap { $0 }
		let picker = UIDocumentPickerViewController(forOpeningContentTypes: types, asCopy: true)
		picker.allowsMultipleSelection = false
		present(picker) { urls in
			var ok = false
			if let url = urls?.first {
				let fm = FileManager.default
				try? fm.removeItem(at: dest)
				ok = (try? fm.copyItem(at: url, to: dest)) != nil
				try? fm.removeItem(at: url)
			}
			app_file_done(ok ? 1 : 0)
		}
	}

	/// a file's contents, picked by the player (the login screen's Import quest data); nil: cancelled
	func pickData(_ done: @escaping @MainActor (Data?) -> Void) {
		let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.json, .plainText, .data], asCopy: true)
		picker.allowsMultipleSelection = false
		present(picker) { urls in
			guard let url = urls?.first else { done(nil); return }
			let d = try? Data(contentsOf: url)
			try? FileManager.default.removeItem(at: url)
			done(d ?? Data())
		}
	}

	func export(_ file: URL, as name: String) {
		guard let copy = tempCopy(of: file, named: name) else { return }
		let picker = UIDocumentPickerViewController(forExporting: [copy], asCopy: true)
		present(picker) { _ in try? FileManager.default.removeItem(at: copy.deletingLastPathComponent()) }
	}

	func share(_ file: URL) {
		guard let copy = tempCopy(of: file, named: file.lastPathComponent), let top = Overlay.presenter else { return }
		let sheet = UIActivityViewController(activityItems: [copy], applicationActivities: nil)
		sheet.completionWithItemsHandler = { _, _, _, _ in
			try? FileManager.default.removeItem(at: copy.deletingLastPathComponent())
		}
		if let pop = sheet.popoverPresentationController {	// iPad
			pop.sourceView = top.view
			pop.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 1, height: 1)
			pop.permittedArrowDirections = []
		}
		top.present(sheet, animated: true)
	}

	// the game deletes its file right after handing it over
	private func tempCopy(of file: URL, named name: String) -> URL? {
		let fm = FileManager.default
		let dir = fm.temporaryDirectory.appendingPathComponent("out-\(UUID().uuidString)", isDirectory: true)
		let safe = (name as NSString).lastPathComponent
		let dest = dir.appendingPathComponent(safe.isEmpty ? file.lastPathComponent : safe)
		do {
			try fm.createDirectory(at: dir, withIntermediateDirectories: true)
			try fm.copyItem(at: file, to: dest)
			return dest
		} catch {
			NSLog("[TLG] could not copy %@: %@", file.path, error.localizedDescription)
			return nil
		}
	}

	private func present(_ picker: UIDocumentPickerViewController, done: @escaping ([URL]?) -> Void) {
		guard self.done == nil, let top = Overlay.presenter else { done(nil); return }
		self.done = done
		picker.delegate = self
		top.present(picker, animated: true)
	}

	private func finish(_ urls: [URL]?) {
		let d = done
		done = nil
		d?(urls)
	}

	nonisolated func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
		MainActor.assumeIsolated { finish(urls) }
	}

	nonisolated func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
		MainActor.assumeIsolated { finish(nil) }
	}
}

// MARK: - small things

@MainActor
enum Haptics {
	static func tap(_ style: UIImpactFeedbackGenerator.FeedbackStyle = .light) {
		UIImpactFeedbackGenerator(style: style).impactOccurred()
	}
	static func select() {
		UISelectionFeedbackGenerator().selectionChanged()
	}
}

/// Game sprites (items, buffs) as images, from ui_sprite() in dd.c.
@MainActor
enum Sprites {
	private static var cache: [Int: UIImage?] = [:]

	static func image(_ nr: Int) -> UIImage? {
		guard nr > 0 else { return nil }
		if let c = cache[nr] { return c }
		let img = ui_sprite(Int32(nr)).flatMap { rgbaImage($0) }
		cache[nr] = img
		return img
	}

	private static var trimmedCache: [Int: UIImage?] = [:]

	/// The sprite cut down to its visible pixels. Buff icons are small pictures in the
	/// top-left corner of a full tile, so they need this to sit centered.
	static func trimmed(_ nr: Int) -> UIImage? {
		if let c = trimmedCache[nr] { return c }
		let img = image(nr).flatMap(trimTransparent)
		trimmedCache[nr] = img
		return img
	}
}

/// The image cropped to the box around its non-transparent pixels (unchanged if it's all transparent).
func trimTransparent(_ img: UIImage) -> UIImage? {
	guard let cg = img.cgImage, let data = cg.dataProvider?.data, let p = CFDataGetBytePtr(data),
	      cg.bitsPerPixel == 32 else { return img }
	let w = cg.width, h = cg.height, row = cg.bytesPerRow
	var minX = w, minY = h, maxX = -1, maxY = -1
	for y in 0..<h {
		for x in 0..<w where p[y * row + x * 4 + 3] != 0 {
			minX = min(minX, x); maxX = max(maxX, x)
			minY = min(minY, y); maxY = max(maxY, y)
		}
	}
	guard maxX >= 0, let c = cg.cropping(to: CGRect(x: minX, y: minY, width: maxX - minX + 1, height: maxY - minY + 1)) else { return img }
	return UIImage(cgImage: c)
}

/// An image from the game's RGBA buffers: two ints (width, height), then the pixels.
func rgbaImage(_ p: UnsafeMutablePointer<UInt8>) -> UIImage? {
	let (w, h) = p.withMemoryRebound(to: Int32.self, capacity: 2) { (Int($0[0]), Int($0[1])) }
	guard w > 0, h > 0, let provider = CGDataProvider(data: Data(bytes: p + 8, count: w * h * 4) as CFData),
	      let cg = CGImage(width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: w * 4,
			       space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.last.rawValue),
			       provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent) else { return nil }
	return UIImage(cgImage: cg)
}

struct SpriteView: View {
	let nr: Int
	var size: CGFloat = 32
	var trim = false	// crop to the visible pixels first (buff icons)

	var body: some View {
		if let img = trim ? Sprites.trimmed(nr) : Sprites.image(nr) {
			Image(uiImage: img).interpolation(.none).resizable().scaledToFit().frame(width: size, height: size)
		} else {
			Color.clear.frame(width: size, height: size)
		}
	}
}
