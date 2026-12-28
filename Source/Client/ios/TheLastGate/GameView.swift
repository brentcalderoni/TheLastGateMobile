/*
 * GameView.swift - the touch interface around the map (the SwiftUI version of
 * web/mobile-ui.js).
 *
 * The map is the game's own rendering underneath (mobile.c): touches that
 * reach it (tap to walk, long-press for a menu, pinch to zoom) go to mobile.c
 * through TouchSurface. Around it: vitals, chips, the chat box with the ⋯ menu
 * (Bag, Hero, Chat, Settings...) in its corner, the spell buttons and the
 * drag-to-target action buttons.
 */
import SwiftUI

enum Theme {
	static let bg = Color(hex: 0x0b0a0f)
	static let panel = Color(hex: 0x18161e)
	static let field = Color(hex: 0x0d0c11)
	static let line = Color(hex: 0x6e643f)
	static let text = Color(hex: 0xe8dfc0)
	static let dim = Color(hex: 0x8f8770)
	static let accent = Color(hex: 0xc8b46e)
	static let good = Color(hex: 0x7fd17f)
	static let bad = Color(hex: 0xe07a6a)
	static let button = Color(red: 40 / 255, green: 36 / 255, blue: 30 / 255).opacity(0.92)
	static let chrome = Color(red: 10 / 255, green: 9 / 255, blue: 14 / 255).opacity(0.72)
	// chat colors by the game's font number
	static let log: [Color] = [0xff6a5c, 0xffd76a, 0x7fe07f, 0x7fb4ff, 0xff8fd0, 0xffae5c, 0xc6ff5c, 0x8fe3ff, 0xc49cff, 0xeeeeee].map { Color(hex: $0) }
	static func logColor(_ font: Int) -> Color { log[safe: font] ?? log[1] }
}

extension Color {
	init(hex: UInt32) {
		self.init(red: Double((hex >> 16) & 255) / 255, green: Double((hex >> 8) & 255) / 255, blue: Double(hex & 255) / 255)
	}
}

// MARK: - root: login form or game interface

struct RootView: View {
	@EnvironmentObject var m: GameModel

	var body: some View {
		ZStack {
			if m.gameVisible {
				GameView()
			}
			if m.loginVisible {
				LoginView()
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		// the whole window: map menus and drag targets use window coordinates (mobile.c)
		.background(GeometryReader { g in
			Color.clear
				.onAppear { m.screenSize = g.size }
				.onChange(of: g.size) { m.screenSize = $0 }
		}.ignoresSafeArea())
		.foregroundColor(Theme.text)
		.preferredColorScheme(.dark)
	}
}

struct GameView: View {
	@EnvironmentObject var m: GameModel

	/// closes the open game window
	private var closeWindow: some View {
		Button { m.q(.key, 27) } label: {
			Text("✕ Close window").font(.system(size: 14, weight: .semibold))
				.padding(.horizontal, 14).padding(.vertical, 8)
				.background(Capsule().fill(Theme.button))
				.overlay(Capsule().stroke(Theme.line))
		}
	}

	var body: some View {
		ZStack {
			TouchSurface().ignoresSafeArea()

			if let st = m.st {
				if m.wide {
					WideHUD(st: st)
				} else {
					VStack(alignment: .leading, spacing: 6) {
						HStack(alignment: .top, spacing: 8) {
							VitalsView(st: st)
							// the ⋯ menu takes the chat's place while it's open
							if m.sheet == nil && !m.drawerOpen { CornerChat().transition(.opacity) }
						}
						.fixedSize(horizontal: false, vertical: true)	// the chat as tall as the vitals
						ChipsView(st: st)
						if st.dialog && !m.landscape { closeWindow.frame(maxWidth: .infinity) }
					}
					.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
					.padding(8)
				}

				if st.dialog && m.wide {
					closeWindow
						.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
						.padding(.top, WideHUD.belowVitals)	// iPad sideways: the vitals are top middle
				} else if st.dialog && m.landscape {
					closeWindow
						.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
						.padding(.top, 8).padding(.leading, 212)	// between the vitals and the chat
				}

				ActionButtons(st: st)
				SpellBar(st: st)
					.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
					.padding(8)

				if m.touchpad {
					CursorView()
				}
			}

			if !m.toasts.isEmpty {
				Group {
					if m.wide {
						ToastStack(toasts: m.toasts, edge: .top)
							.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
							.padding(.top, WideHUD.belowVitals + 44).padding(.horizontal, 16)
					} else {
						// above the spell bar, left of the action buttons: never over the vitals, the chips or the chat.
						// In landscape in the corner, clear of your character, and above a hint (below).
						ToastStack(toasts: m.toasts, edge: .bottom, alignment: m.landscape ? .leading : .center)
							.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: m.landscape ? .bottomLeading : .bottom)
							.padding(.leading, 8).padding(.trailing, 84)
							.padding(.bottom, m.landscape ? (m.hint == nil ? 64 : 92) : 102)
					}
				}
				.allowsHitTesting(false)
			}

			if let h = m.hint {
				Text(h).font(.system(size: 12)).foregroundColor(Color(hex: 0xffe9a8))
					.padding(.horizontal, 9).padding(.vertical, 4)
					.background(RoundedRectangle(cornerRadius: 8).fill(Color(red: 0.24, green: 0.2, blue: 0.12).opacity(0.9)))
					// above the one-row spell bar; on an iPad held sideways, bottom middle (minimap left, spell bar right)
					.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: m.wide ? .bottom : .bottomLeading)
					.padding(8).padding(.bottom, m.landscape && !m.wide ? 54 : 0)
					.allowsHitTesting(false)
			}

			// An open panel or the ⋯ menu: a tap anywhere else closes it, and only that.
			if m.sheet != nil || m.drawerOpen {
				Color.black.opacity(m.sheet != nil ? 0.18 : 0.001)
					.ignoresSafeArea()
					.contentShape(Rectangle())
					.onTapGesture { withAnimation(.easeOut(duration: 0.14)) { m.closePanels() } }
					.transition(.opacity)
			}

			SheetHost()

			if let card = m.itemCard {
				ItemCardView(card: card)
					.id(card.id)
					.transition(.opacity.combined(with: .scale(scale: 0.96)))
			}

			Group {
				if m.wide && m.st != nil { PanelButtons() } else { MenuButton() }
			}
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
			.padding(8)

			if let st = m.st, st.net != 0 || st.exited {
				SessionBanner(st: st)
			}

			if let menu = m.menu {
				ContextMenuView(menu: menu)
			}

			if let a = m.assign, let st = m.st {
				AssignView(a: a, st: st)
			}

			if let r = m.radial {
				RadialMenuView(r: r)
			}
		}
	}
}

// MARK: - vitals, buffs, chips

/// 950, 4.3k, 12k, 1.2M: short enough for the vitals box
func compactNumber(_ n: Int) -> String {
	let v = Double(n)
	func f(_ x: Double, _ unit: String) -> String { (x < 10 ? String(format: "%.1f", x) : String(format: "%.0f", x)) + unit }
	if n >= 1_000_000 { return f(v / 1_000_000, "M") }
	if n >= 1_000 { return f(v / 1_000, "k") }
	return "\(n)"
}

struct Bar: View {
	let label: String
	let v: [Int]
	let colors: [Color]

	var body: some View {
		let cur = v[safe: 0] ?? 0, max = v[safe: 1] ?? 0
		let f = max > 0 ? CGFloat(Swift.max(0, Swift.min(1, Double(cur) / Double(max)))) : 0
		ZStack(alignment: .leading) {
			RoundedRectangle(cornerRadius: 4).fill(Color(hex: 0x2a2630))
			GeometryReader { g in
				RoundedRectangle(cornerRadius: 4)
					.fill(LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom))
					.frame(width: g.size.width * f)
			}
			HStack {
				Text(label).bold()
				Spacer()
				Text("\(cur) / \(max)")
			}
			.font(.system(size: 11)).padding(.horizontal, 5).shadow(color: .black, radius: 1, y: 1)
		}
		.frame(height: 15)
		.animation(.easeOut(duration: 0.2), value: f)
	}
}

/// A buff's icon in a ring that runs out with it: green, then yellow under 70%, orange at 50%, red at 25%.
struct BuffIcon: View {
	let nr: Int
	let left: Int	// 0..16

	var body: some View {
		let f = CGFloat(min(max(left, 0), 16)) / 16
		let color: Color = f > 0.7 ? Color(hex: 0x4cc35a) : f > 0.5 ? Color(hex: 0xe6cf3c) : f > 0.25 ? Color(hex: 0xec8a2c) : Color(hex: 0xe0443a)
		ZStack {
			Circle().stroke(color.opacity(0.22), lineWidth: 2)
			Circle().trim(from: 0, to: f)
				.stroke(color, style: StrokeStyle(lineWidth: 2, lineCap: .round))
				.rotationEffect(.degrees(-90))
				.animation(.easeOut(duration: 0.4), value: f)
			SpriteView(nr: nr, size: 16, trim: true)
		}
		.frame(width: 24, height: 24)
	}
}

/// Movement speed beside the name: three chevrons, one lit for slow, two for normal, all three
/// for fast (st.speed 0 slow, 1 normal, 2 fast). A tap goes to the next, fast back to slow.
struct SpeedButton: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	@State private var shown: Int?	// the speed just tapped, until the server's state agrees

	private static let names = ["Slow", "Normal", "Fast"]

	var body: some View {
		let sp = shown ?? (0...2 ~= st.speed ? st.speed : 1)
		Button {
			let n = (sp + 1) % 3
			m.q(.button, 2 - n)	// button_command: 0 fast (F1), 1 normal (F2), 2 slow (F3)
			shown = n
			m.showHint("🏃 \(Self.names[n])")
			DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { if shown == n { shown = nil } }
		} label: {
			HStack(spacing: -1) {
				ForEach(0..<3, id: \.self) { i in
					Text("›").font(.system(size: 14, weight: .bold))
						.foregroundColor(i <= sp ? Theme.accent : Theme.dim.opacity(0.35))
				}
			}
			.padding(.horizontal, 5).frame(height: 16)
			.overlay(RoundedRectangle(cornerRadius: 5).stroke(Theme.line.opacity(0.7)))
			.contentShape(Rectangle())
		}
		.buttonStyle(.plain)
		.accessibilityLabel("Speed: \(Self.names[sp])")
		.onChange(of: st.speed) { v in if v == shown { shown = nil } }
	}
}

struct VitalsView: View {
	let st: GameState
	static let width: CGFloat = 196

	private var rankProgress: CGFloat {
		guard st.rankNext > 0, st.rankTo > st.rankFrom else { return 1 }
		return CGFloat(min(max(Double(st.exp - st.rankFrom) / Double(st.rankTo - st.rankFrom), 0), 1))
	}

	/// a dim label and its value ("WV 12"), or with swap the value first ("4.3k xp to rank")
	private func stat(_ a: String, _ b: String, swap: Bool = false) -> Text {
		swap ? Text(a).foregroundColor(Theme.text) + Text(" " + b).foregroundColor(Theme.dim)
		     : Text(a + " ").foregroundColor(Theme.dim) + Text(b).foregroundColor(Theme.text)
	}

	var body: some View {
		VStack(alignment: .leading, spacing: 3) {
			HStack(spacing: 4) {
				Text(st.name).font(.system(size: 12, weight: .semibold)).foregroundColor(Theme.accent).lineLimit(1)
				SpeedButton(st: st)
				Spacer(minLength: 4)
				Text(st.rank).font(.system(size: 10)).foregroundColor(Theme.dim).lineLimit(1).minimumScaleFactor(0.8)
			}
			Bar(label: "HP", v: st.hp, colors: [Color(hex: 0xe0584a), Color(hex: 0xa8322a)])
			Bar(label: "End", v: st.end, colors: [Color(hex: 0xd9c25a), Color(hex: 0xa08a2c)])
			Bar(label: "Mana", v: st.mana, colors: [Color(hex: 0x5a8fe0), Color(hex: 0x2f5aa8)])
			// experience toward the next rank, then weapon / armor value and what the rank still needs
			GeometryReader { g in
				ZStack(alignment: .leading) {
					Capsule().fill(Color(hex: 0x2a2630))
					Capsule().fill(Theme.accent).frame(width: g.size.width * rankProgress)
				}
			}
			.frame(height: 3)
			.animation(.easeOut(duration: 0.2), value: rankProgress)
			HStack(spacing: 6) {
				stat("WV", "\(st.weapon)")
				stat("AV", "\(st.armor)")
				Spacer(minLength: 4)
				if st.rankNext > 0 { stat(compactNumber(st.rankNext), "xp to rank", swap: true) }
				else { Text("Top rank").foregroundColor(Theme.dim) }
			}
			.font(.system(size: 10, weight: .medium)).lineLimit(1)
			if !st.buffs.isEmpty {
				LazyVGrid(columns: Array(repeating: GridItem(.fixed(24), spacing: 2), count: 7), alignment: .leading, spacing: 2) {
					ForEach(Array(st.buffs.enumerated()), id: \.offset) { i, nr in
						BuffIcon(nr: nr, left: st.buffLeft[safe: i] ?? 16)
					}
				}
				.padding(.top, 2)
			}
		}
		.padding(.horizontal, 8).padding(.vertical, 6)
		.frame(width: Self.width)
		.background(RoundedRectangle(cornerRadius: 10).fill(Theme.chrome))
		.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.55)))
	}
}

struct ChipsView: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	var body: some View {
		VStack(alignment: .leading, spacing: 5) {
			if let t = m.track { TrackChip(t: t) }
			if st.targetNr != 0 {
				HStack(spacing: 6) {
					// look at them, wherever they've run to
					Button { m.q(.lookChar); Haptics.tap() } label: { Text("🔍").font(.system(size: 15)).padding(.horizontal, 2) }
						.accessibilityLabel("Look")
					Text("🎯")
					if st.targetBadge != 0 { SpriteView(nr: st.targetBadge, size: 18, trim: true) }	// their rank insignia
					Text(st.target.isEmpty ? "Selected" : st.target).bold().lineLimit(1)
					Button { m.q(.untarget) } label: { Text("✕").font(.system(size: 15)).padding(.horizontal, 4) }
				}
				.font(.system(size: 13))
				.padding(.leading, 8).padding(.trailing, 6).padding(.vertical, 4)
				.background(Capsule().fill(Color(hex: 0x14121a).opacity(0.85)))
				.overlay(Capsule().stroke(Color(hex: 0xc0605a)))
			}
			if st.citem != 0 {
				HStack(spacing: 6) {
					SpriteView(nr: st.citem, size: 28)
					Text("In hand").bold()
				}
				.font(.system(size: 13))
				.padding(.leading, 8).padding(.trailing, 10).padding(.vertical, 4)
				.background(Capsule().fill(Color(hex: 0x14121a).opacity(0.85)))
				.overlay(Capsule().stroke(Theme.line))
				.radialPress("hand", tap: { putInBag() }) {
					[RadialItem(icon: "🎒") { putInBag() },
					 RadialItem(icon: "🗑️", danger: true) { confirmTrash(m) }]
				}
			}
		}
		.blocksMap("chips")	// a tap that misses a chip's button isn't one on the map behind it
	}
}

/// The quest guide's arrow (the Quests tab's Track): which way the quest's item, then its giver, is.
/// A tap goes on to the giver (or stops, at the giver); ✕ stops.
struct TrackChip: View {
	@EnvironmentObject var m: GameModel
	let t: QuestTrack

	var body: some View {
		let here = t.dist >= 0 && t.dist <= 1
		let color = TrackMarkers.color(t.giver ? "giver" : t.step > 0 ? "step" : "item")
		HStack(spacing: 6) {
			Button { m.trackTap(t.key) } label: {
				HStack(spacing: 6) {
					if here {
						Text("✓").font(.system(size: 15, weight: .bold)).foregroundColor(color).frame(width: 20)
					} else {
						Image(systemName: "location.north.fill").font(.system(size: 15, weight: .bold)).foregroundColor(color)
							.rotationEffect(.degrees(t.angle)).frame(width: 20, height: 20)
							.opacity(t.dist < 0 ? 0.3 : 1)
					}
					VStack(alignment: .leading, spacing: 0) {
						Text((t.giver ? "Giver · " : t.step > 0 ? "Step \(t.step) of \(t.steps) · " : t.what + " · ") + t.title).bold().lineLimit(1)
						let tail = t.step > 0 ? " · tap to skip" : t.next ? " · tap for the giver" : ""
						Text(here ? "You're there" + tail
						     : t.dist < 0 ? "…" : "\(t.dist) tile\(t.dist == 1 ? "" : "s") away" + tail)
							.font(.system(size: 11)).foregroundColor(Theme.dim).lineLimit(1)
					}
				}
			}
			.buttonStyle(.plain)
			Button { m.trackStop() } label: { Text("✕").font(.system(size: 15)).padding(.horizontal, 4) }
				.accessibilityLabel("Stop tracking")
		}
		.font(.system(size: 13))
		.foregroundColor(Theme.text)
		.padding(.leading, 8).padding(.trailing, 6).padding(.vertical, 4)
		.background(Capsule().fill(Color(hex: 0x14121a).opacity(0.85)))
		.overlay(Capsule().stroke(color.opacity(0.8)))
	}
}

/// The tracked quest's records on a map (the Map panel, the docked minimap): its steps (numbered),
/// item and giver, the one the arrow points at ringed; those beyond the edge are pinned to it.
/// ui_minimap's picture has you in the middle, world x down and world y across; a dragged map
/// (ui_minimap_view) has its middle pan tiles across and down from you.
struct TrackMarkers: View {
	@EnvironmentObject var m: GameModel
	let size: Int		// tiles across the map
	let side: CGFloat	// points across the map
	var pan = [0, 0]

	static func color(_ kind: String) -> Color {
		kind == "giver" ? Color(hex: 0x8fd47a) : kind == "step" ? Color(hex: 0xffae5c) : Color(hex: 0x8fb4ff)
	}

	var body: some View {
		if let t = m.track, let me = t.me, me.count == 2 {
			ZStack {
				// the current one last: on top
				ForEach(Array(t.points.sorted { !$0.current && $1.current }.enumerated()), id: \.offset) { _, p in
					marker(p, me)
				}
			}
			.frame(width: side, height: side)
			.allowsHitTesting(false)
		}
	}

	private func marker(_ p: TrackPoint, _ me: [Int]) -> some View {
		let s = side / CGFloat(size), half = side / 2, lim = half - 8
		var dx = CGFloat(p.y - me[1] - pan[0]) * s, dy = CGFloat(p.x - me[0] - pan[1]) * s
		let out = abs(dx) > lim || abs(dy) > lim
		if out { let k = lim / max(abs(dx), abs(dy)); dx *= k; dy *= k }
		let d: CGFloat = p.current ? 13 : 10
		return ZStack {
			Circle().fill(Self.color(p.kind))
			Circle().stroke(p.current ? Color.white : Color.black.opacity(0.7), lineWidth: p.current ? 2 : 1)
			if p.kind == "step" {
				Text("\(p.n)").font(.system(size: 8, weight: .bold)).foregroundColor(.black)
			}
		}
		.frame(width: d, height: d)
		.opacity(out ? 0.65 : 1)
		.position(x: half + dx, y: half + dy)
	}
}

extension ChipsView {
	func putInBag() {
		if m.sheet != .bag { m.toggleSheet(.bag) }
		m.showHint("Tap a bag slot to put it there (drop it: hold the ground)")
	}
}

@MainActor
func confirmTrash(_ m: GameModel) {
	m.menu = ContextMenu(title: "Destroy the item in your hand?", items: [
		MenuItem(icon: "🗑️", label: "Destroy it", danger: true) { m.q(.trash) },
		MenuItem(icon: "↩︎", label: "Keep it") {},
	])
}

// MARK: - the last chat lines

extension GameModel {
	/// the newest chat lines, without what the item card or a notice popup shows
	func lastChat(_ count: Int) -> [LogLine] {
		Array(log.filter { !cardLines.contains($0.id) && !$0.notice && !quietLines.contains($0.id) }.suffix(count))
	}
}

/// The chat box in the top right corner (phones, and an iPad held upright): as tall as the vitals
/// beside it and as wide as the screen leaves, the newest line at the bottom, long ones wrapped.
/// The oldest fade out under the ⋯ button, which MenuButton draws in its corner. Tap it for the Chat panel.
struct CornerChat: View {
	@EnvironmentObject var m: GameModel

	var body: some View {
		// in landscape it ends above the action buttons, which reach higher there
		let width: CGFloat = m.landscape ? 300 : 520
		let height: CGFloat = m.landscape ? max(56, m.screenSize.height - 315) : .infinity
		Color.clear
			.frame(maxWidth: width, maxHeight: height)
			.overlay(alignment: .bottomLeading) {
				VStack(alignment: .leading, spacing: 0) {
					ForEach(m.lastChat(16)) { l in
						Text(l.text.isEmpty ? " " : l.text).foregroundColor(Theme.logColor(l.font))
							.fixedSize(horizontal: false, vertical: true)
					}
				}
				.font(.system(size: 11))
				.frame(maxWidth: .infinity, alignment: .leading)
				.fixedSize(horizontal: false, vertical: true)	// what doesn't fit goes out at the top
				.padding(.horizontal, 8).padding(.bottom, 6)
			}
			.mask(fade)
			.background(RoundedRectangle(cornerRadius: 10).fill(Theme.chrome))
			.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.55)))
			.contentShape(Rectangle())
			.onTapGesture { m.toggleSheet(.chat) }
			.blocksMap("chat")
			.frame(maxWidth: .infinity, alignment: .trailing)
	}

	/// the top line or two fade out, and nothing shows behind the ⋯
	private var fade: some View {
		VStack(spacing: 0) {
			LinearGradient(colors: [.clear, .black], startPoint: UnitPoint(x: 0.5, y: 0.1), endPoint: .bottom)
				.mask(HStack(spacing: 0) {
					Color.black
					LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 16)
					Color.clear.frame(width: 36)
				})
				.frame(height: 34)
			Color.black
		}
	}
}

/// The iPad held sideways: a few lines, cut where they don't fit.
struct MiniChat: View {
	@EnvironmentObject var m: GameModel
	var count = 3	// lines shown

	var body: some View {
		let lines = m.lastChat(count)
		if !lines.isEmpty {
			VStack(alignment: .leading, spacing: 1) {
				ForEach(lines) { l in
					Text(l.text.isEmpty ? " " : l.text).foregroundColor(Theme.logColor(l.font)).lineLimit(1)
				}
			}
			.font(.system(size: 12, design: .monospaced))
			.frame(maxWidth: 520, alignment: .leading)
			.padding(.horizontal, 8).padding(.vertical, 5)
			.background(RoundedRectangle(cornerRadius: 10).fill(Color(hex: 0x0a090e).opacity(0.6)))
			.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.35)))
			.frame(maxWidth: .infinity, alignment: .trailing)
			.onTapGesture { m.toggleSheet(.chat) }
		}
	}
}

// MARK: - notices

/// Notices (mobile_ui.c: is_notice) as brief popups above the spell bar (on an iPad held sideways
/// below the vitals), newest at the bottom.
struct ToastStack: View {
	let toasts: [Toast]
	let edge: Edge	// where they come in from
	var alignment: HorizontalAlignment = .center

	var body: some View {
		VStack(alignment: alignment, spacing: 5) {
			ForEach(toasts) { t in
				Text(t.text)
					.font(.system(size: 13, weight: .medium))
					.foregroundColor(Theme.logColor(t.font))
					.multilineTextAlignment(.center)
					.lineLimit(3)
					.padding(.horizontal, 12).padding(.vertical, 6)
					.background(Capsule().fill(Color(hex: 0x0a090e).opacity(0.78)))
					.overlay(Capsule().stroke(Theme.logColor(t.font).opacity(0.35)))
					.frame(maxWidth: 420, alignment: Alignment(horizontal: alignment, vertical: .center))
					.transition(.opacity.combined(with: .move(edge: edge)))
			}
		}
	}
}

// MARK: - item card

/// What a 🔍 on an item said, on the main screen: beside an open panel when
/// there's room, otherwise over it. Tap it to close it.
struct ItemCardView: View {
	@EnvironmentObject var m: GameModel
	let card: ItemCard

	var body: some View {
		let w = m.screenSize.width, h = m.screenSize.height
		let room = m.sheet != nil ? w - m.sheetWidth : w	// left of the open panel
		let fits = room >= 300
		let width = min(360, (fits ? room : w) - 24)
		VStack(alignment: .leading, spacing: 6) {
			HStack(spacing: 8) {
				if card.sprite != 0 { SpriteView(nr: card.sprite, size: 32) }
				Text(card.title ?? "Item").font(.custom("Georgia", size: 15).weight(.semibold))
					.foregroundColor(Theme.accent).lineLimit(2)
				Spacer(minLength: 4)
				Button { withAnimation(.easeOut(duration: 0.14)) { m.closeItemCard() } } label: {
					Text("✕").font(.system(size: 14, weight: .semibold)).foregroundColor(Theme.dim)
						.frame(width: 30, height: 30).contentShape(Rectangle())
				}
				.accessibilityLabel("Close")
			}
			ScrollView {
				VStack(alignment: .leading, spacing: 2) {
					ForEach(card.lines) { l in
						Text(l.text.isEmpty ? " " : l.text).foregroundColor(Theme.logColor(l.font))
							.fixedSize(horizontal: false, vertical: true)
							.frame(maxWidth: .infinity, alignment: .leading)
					}
				}
				.font(.system(size: 13))
			}
			.frame(maxHeight: max(120, h * 0.45))
			.fixedSize(horizontal: false, vertical: true)
			if let st = m.st {
				let acts = ItemCardActions.list(card, st, m)
				if !acts.isEmpty {
					HStack(spacing: 6) {
						ForEach(acts) { a in
							SmallButton(label: a.label) {
								withAnimation(.easeOut(duration: 0.14)) { m.closeItemCard() }
								a.act()
								Haptics.tap()
							}
						}
						Spacer(minLength: 0)
					}
				}
			}
		}
		.padding(10)
		.frame(width: max(200, width))
		.background(RoundedRectangle(cornerRadius: 12).fill(Theme.panel.opacity(0.96)))
		.overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.line.opacity(0.8)))
		.shadow(color: .black.opacity(0.5), radius: 8, y: 3)
		.contentShape(Rectangle())
		.onTapGesture { withAnimation(.easeOut(duration: 0.14)) { m.closeItemCard() } }
		.frame(maxWidth: fits ? room : .infinity, maxHeight: .infinity, alignment: .top)
		.frame(maxWidth: .infinity, alignment: .leading)
		.padding(.top, m.wide ? WideHUD.belowVitals : 70)
	}
}

/// What the item card offers for the slot it was looked at in: the rarer things
/// that used to be in the slot's hold menu.
struct ItemCardActions: Identifiable {
	let id: String
	let label: String
	let act: () -> Void

	@MainActor
	static func list(_ card: ItemCard, _ st: GameState, _ m: GameModel) -> [ItemCardActions] {
		var out = forSlot(card, st, m)
		// holding an item and knowing Identify: cast it (the server identifies the held
		// item, skill_identify), its properties coming back on a new card
		if st.citem != 0, let id = st.identifySkill {
			let held = st.citem
			out.append(ItemCardActions(id: "identify", label: "🔮 Identify") {
				m.lookItem(sprite: held) { m.q(.skill, id.id - 100, 0) }
			})
		}
		return out
	}

	@MainActor
	private static func forSlot(_ card: ItemCard, _ st: GameState, _ m: GameModel) -> [ItemCardActions] {
		guard let src = card.source else { return [] }
		var out: [ItemCardActions] = []
		func add(_ label: String, _ act: @escaping () -> Void) { out.append(ItemCardActions(id: label, label: label, act: act)) }
		// still the item that was looked at (the bag can change under the card)
		func there(_ list: [[Int]], _ i: Int) -> Bool { (list[safe: i]?[safe: 0] ?? 0) == card.sprite && card.sprite != 0 }
		switch src {
		case .inv(let i):
			guard there(st.inv, i) else { return [] }
			let shop = st.shop != 0 && st.shop < 110
			add(shop ? "💰 Sell" : "✂️ Split") { m.q(.inv, i, ItemAction.splitSell.rawValue) }
			add("📌 Spell button") {
				m.q(.inv, i, ItemAction.shortcut.rawValue)
				m.startAssign("Bag item", sprite: card.sprite)
			}
			if st.shrine { add("🙏 Shrine") { m.q(.inv, i, ItemAction.donate.rawValue) } }
		case .worn(let n):
			guard there(st.worn, n) else { return [] }
			add("📌 Spell button") {
				m.q(.worn, n, ItemAction.shortcut.rawValue)
				m.startAssign("Equipment", sprite: card.sprite)
			}
		case .ware(let i):
			guard let sh = st.shopInfo, there(sh.items, i) else { return [] }
			let pr = sh.items[safe: i]?[safe: 1] ?? 0
			if sh.kind == .loot {
				add("✋ Take") { m.q(.shop, i, ShopAction.take.rawValue) }
			} else if st.citem == 0 {
				add("🪙 Buy") { m.q(.shop, i, ShopAction.take.rawValue) }
				if sh.cur == 0 && pr > 0 { add("🔟 Buy ten") { m.q(.shop, i, ShopAction.takeTen.rawValue) } }
			}
		case .depot(let i):
			guard let sh = st.shopInfo, there(sh.items, i), st.citem == 0 else { return [] }
			add("✋ Take") { m.q(.depot, i, 0) }
		case .shopInv(let i):
			guard let sh = st.shopInfo, there(st.inv, i), st.citem == 0 else { return [] }
			if sh.kind == .smith { add("🔨 To the smith") { m.q(.smithPut, i) } }
			else { add(sh.kind == .depot ? "🏦 Store" : "💰 Sell") { m.q(.qshop, i) } }
		case .smith(let i):
			guard let sh = st.shopInfo, there(sh.slots, i), st.citem == 0 else { return [] }
			add("🎒 Take back") { m.q(.smith, i, SmithAction.takeBack.rawValue) }
		}
		return out
	}
}

// MARK: - iPad held sideways

/// The map is a diamond with its corners free, so on an iPad held sideways the
/// interface sits in them: the docked bag and gear top left, vitals top middle (above the
/// diamond's top point), the minimap bottom left, the panel buttons (PanelButtons,
/// drawn above the panels) and a longer chat top right, and the spell bar (two
/// rows) bottom right.
struct WideHUD: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	/// what the left column covers (mobile.c keeps game windows clear of it)
	static var leftWidth: CGFloat { 8 + BagSheet.dockWidth + 8 }
	static let chatWidth: CGFloat = 450	// clear of the vitals (top middle) on an iPad mini
	/// clear of the vitals (top middle), for what else wants the top middle
	static let belowVitals: CGFloat = 160	// vitals and a chip

	var body: some View {
		ZStack {
			VStack(alignment: .leading, spacing: 8) {
				BagSheet(st: st, docked: true)
					.blocksMap("bagdock")
				BagSheet(st: st, docked: true, dockGear: true)	// in the black below it, left of the map's edge
					.blocksMap("geardock")
			}
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
			.padding(8)

			VStack(spacing: 6) {
				VitalsView(st: st)
				ChipsView(st: st)
			}
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
			.padding(8)

			if m.touchpad {
				// the pad (under the chat) and Shift / Ctrl / Alt (where the minimap was, which
				// is a tap away: the Map button), each in the black beyond the map's edge
				GeometryReader { g in
					let box = g.frame(in: .global)	// this layer in the window, where the map's corners are
					let pad = Touchpad.frame(m.diamond, box)
					ZStack {
						if m.sheet == nil {
							Touchpad()
								.frame(width: pad.width, height: pad.height)
								.position(x: pad.midX - box.minX, y: pad.midY - box.minY)
						}
						ModifierKeys(frames: ModifierKeys.frames(m.diamond, box).map { $0.offsetBy(dx: -box.minX, dy: -box.minY) })
					}
				}
			} else {
				DockedMap()
					.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
					.padding(8)
			}

			if m.sheet == nil {
				MiniChat(count: 8)
					.frame(width: Self.chatWidth)
					.blocksMap("chat")
					.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
					.padding(.top, 8 + PanelButtons.height + 6).padding(.trailing, 8)

			}
		}
	}
}

/// The panels, a tap away (no ⋯ menu): Hero, Chat, Map, the fightback / spell ignore toggles, Settings.
struct PanelButtons: View {
	@EnvironmentObject var m: GameModel
	static let height: CGFloat = 46

	var body: some View {
		HStack(spacing: 6) {
			button("📜", "Hero", on: m.sheet == .hero) { m.toggleSheet(.hero) }
			button("💬", "Chat", on: m.sheet == .chat, badges: true) { m.toggleSheet(.chat) }
			button("🗺️", "Map", on: m.sheet == .map) { m.toggleSheet(.map) }
			button("⚔️", "Fightback", on: m.st?.fightback == 1) { m.sayAloud("/fightback") }
			button("🔮", "Ignore spells", short: "Spell ign.", on: m.st?.spellIgnore == 1) { m.sayAloud("/spellignore") }
			button("⚙️", "Settings", on: m.sheet == .settings) { m.toggleSheet(.settings) }
		}
		.blocksMap("panelbuttons")
	}

	private func button(_ icon: String, _ name: String, short: String? = nil, on: Bool, badges: Bool = false,
			    _ act: @escaping () -> Void) -> some View {
		Button(action: act) {
			VStack(spacing: 1) {
				Text(icon).font(.system(size: 18))
				Text(short ?? name).font(.system(size: 9, weight: .semibold)).foregroundColor(on ? Theme.accent : Theme.dim)
			}
			.frame(width: 52, height: Self.height)
			.background(RoundedRectangle(cornerRadius: 10).fill(on ? Color(hex: 0x5b4d2a) : Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 10).stroke(on ? Theme.accent : Theme.line))
			.overlay(alignment: .topTrailing) {
				if badges { ChatBadges(dot: 7).padding(4) }	// unread chat
			}
		}
		.accessibilityLabel(name)
	}
}

/// The Chat button's badges, a dot for each kind of message waiting, in its channel's
/// chat color (tabColor): shouts, tells, group; red a group invite (until the Group tab is looked at).
struct ChatBadges: View {
	@EnvironmentObject var m: GameModel
	var dot: CGFloat = 7

	static let invite = Color(hex: 0xe0504a)

	var body: some View {
		let tells = m.unread.contains { $0.peer != nil }
		HStack(spacing: 2) {
			if m.unread.contains(.shout) { Circle().fill(tabColor(.shout)).frame(width: dot, height: dot) }
			if tells { Circle().fill(tabColor(.dm(""))).frame(width: dot, height: dot) }
			if m.unread.contains(.group) { Circle().fill(tabColor(.group)).frame(width: dot, height: dot) }
			if m.groupInvite != nil { Circle().fill(Self.invite).frame(width: dot, height: dot) }
		}
		.allowsHitTesting(false)
	}
}

// MARK: - iPad held sideways: touchpad mode (Settings)

/// The touchpad under the chat: sliding a finger moves the cursor over the map
/// (CursorView), a tap is a left click where it is, a double tap a right click,
/// with the Shift / Ctrl / Alt keys (ModifierKeys): the desktop's mouse.
struct Touchpad: View {
	@EnvironmentObject var m: GameModel
	@State private var flash = false

	/// below the panel buttons and an eight-line chat
	static let top: CGFloat = 8 + PanelButtons.height + 6 + 134 + 8

	/// Where the pad goes (window points): right-aligned under the chat, as big as
	/// fits above the map's top right edge (`d`: its corners, GameModel.diamond) and
	/// the action buttons. `box`: the safe area in the window. Zoomed in far enough
	/// that the map fills the corner, a smaller pad goes over it.
	static func frame(_ d: [CGPoint], _ box: CGRect) -> CGRect {
		let right = box.maxX - 8, top = box.minY + Self.top, margin: CGFloat = 6
		let bottom = min(box.maxY - (3 * 74 + 99) - 10, top + 320)	// above the action buttons
		let fallback = CGRect(x: right - 300, y: top, width: 300, height: max(120, min(200, bottom - top)))
		guard d.count == 4 else { return fallback }
		let t = d[0], r = d[1]
		// the map's top right edge at x (the pad's bottom left corner stays above it)
		func edge(_ x: CGFloat) -> CGFloat {
			if x >= r.x || r.x - t.x < 1 { return .infinity }
			if x <= t.x { return t.y }
			return t.y + (x - t.x) * (r.y - t.y) / (r.x - t.x)
		}
		var best = CGRect.null, score: CGFloat = 0
		for w in stride(from: CGFloat(160), through: WideHUD.chatWidth, by: 4) {
			let h = min(edge(right - w) - margin, bottom) - top
			let s = min(w, 2 * h) * h	// the most room, not too flat
			if h >= 110 && s > score { score = s; best = CGRect(x: right - w, y: top, width: w, height: h) }
		}
		return best.isNull ? fallback : best
	}

	var body: some View {
		ZStack {
			RoundedRectangle(cornerRadius: 14).fill(Color(hex: 0x14121a).opacity(flash ? 0.95 : 0.8))
			RoundedRectangle(cornerRadius: 14).stroke(flash ? Theme.accent : Theme.line.opacity(0.6), lineWidth: flash ? 2 : 1)
			VStack(spacing: 3) {
				Text("Touchpad").font(.system(size: 12, weight: .semibold))
				Text("slide: move · tap: click · double tap: right click").font(.system(size: 10))
			}
			.foregroundColor(Theme.dim.opacity(0.6))
			.allowsHitTesting(false)
			TouchpadSurface(
				touched: { m.padTouched() },
				move: { dx, dy in m.moveCursor(dx, dy) },
				click: { right in
					m.cursorClick(right: right)
					flash = true
					DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { flash = false }
				})
		}
		.blocksMap("touchpad")
		.accessibilityLabel("Touchpad")
	}
}

/// The touchpad's touches (UIKit: every movement, and taps told apart from double taps).
struct TouchpadSurface: UIViewRepresentable {
	var touched: () -> Bool		// a finger came down; true: that brought the cursor back (no click)
	var move: (CGFloat, CGFloat) -> Void
	var click: (Bool) -> Void	// true: right click

	static let tapSlop: CGFloat = 8		// points a tap may wander
	static let tapTime = 0.3		// s a tap may last
	static let doubleTime = 0.28		// s between the taps of a double tap (a single tap waits this long)
	static let doubleSlop: CGFloat = 40

	final class View: UIView {
		var parent: TouchpadSurface!
		private var finger: UITouch?
		private var start = CGPoint.zero, last = CGPoint.zero
		private var startTime: TimeInterval = 0, lastTime: TimeInterval = 0
		private var moved = false
		private var revealing = false	// this touch brought the cursor back: it doesn't click
		private var pending: DispatchWorkItem?	// a tap's left click, waiting to see if a second tap comes
		private var pendingAt = CGPoint.zero

		override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
			guard finger == nil, let t = touches.first else { return }
			finger = t
			start = t.location(in: self); last = start
			startTime = t.timestamp; lastTime = t.timestamp
			moved = false
			revealing = parent.touched()
		}

		override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
			guard let t = finger, touches.contains(t) else { return }
			let p = t.location(in: self)
			if !moved && hypot(p.x - start.x, p.y - start.y) > TouchpadSurface.tapSlop {
				moved = true
				firePending()	// the first tap was a click after all; it goes where the cursor was
			}
			guard moved else { return }
			let dx = p.x - last.x, dy = p.y - last.y
			let dt = max(t.timestamp - lastTime, 1.0 / 240)
			// faster is farther, as a trackpad does: 1.2x slow, up to 3.2x
			let speed = hypot(dx, dy) / dt
			let gain = 1.2 + 2.0 * min(max((speed - 150) / 900, 0), 1)
			parent.move(dx * gain, dy * gain)
			last = p; lastTime = t.timestamp
		}

		override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
			guard let t = finger, touches.contains(t) else { return }
			finger = nil
			let p = t.location(in: self)
			guard !moved, !revealing, t.timestamp - startTime < TouchpadSurface.tapTime else { return }
			if let w = pending, hypot(p.x - pendingAt.x, p.y - pendingAt.y) < TouchpadSurface.doubleSlop {
				w.cancel()
				pending = nil
				parent.click(true)
				return
			}
			firePending()
			let w = DispatchWorkItem { [weak self] in
				guard let self else { return }
				pending = nil
				parent.click(false)
			}
			pending = w
			pendingAt = p
			DispatchQueue.main.asyncAfter(deadline: .now() + TouchpadSurface.doubleTime, execute: w)
		}

		override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
			guard let t = finger, touches.contains(t) else { return }
			finger = nil
		}

		private func firePending() {
			guard let w = pending else { return }
			w.cancel()
			pending = nil
			parent.click(false)
		}
	}

	func makeUIView(context: Context) -> View {
		let v = View()
		v.backgroundColor = .clear
		v.parent = self
		return v
	}

	func updateUIView(_ view: View, context: Context) { view.parent = self }
}

/// Shift, Ctrl and Alt for the touchpad's clicks, where the minimap was. Hold
/// one down while tapping the pad, or tap it: on for the next click, tap again
/// to lock it on, once more for off.
struct ModifierKeys: View {
	@EnvironmentObject var m: GameModel
	let frames: [CGRect]	// each key's, in this view (frames())

	static let keyHeight: CGFloat = 52

	/// The keys stacked in the bottom left corner (window points), each as wide as
	/// fits left of the map's bottom left edge (`d`: its corners, GameModel.diamond),
	/// so the bottom one is the widest. `box`: the safe area in the window.
	static func frames(_ d: [CGPoint], _ box: CGRect) -> [CGRect] {
		let left = box.minX + 8, margin: CGFloat = 6
		// the map's bottom left edge at height y (a key's top right corner stays left of it)
		func edge(_ y: CGFloat) -> CGFloat {
			guard d.count == 4 else { return .infinity }
			let l = d[3], b = d[2]
			if y >= b.y || b.y - l.y < 1 { return .infinity }
			if y <= l.y { return l.x }
			return l.x + (y - l.y) * (b.x - l.x) / (b.y - l.y)
		}
		var out: [CGRect] = []
		var bottom = box.maxY - 8
		for _ in keys {
			let top = bottom - keyHeight
			let w = min(DockedMap.side, max(112, edge(top) - margin - left))
			out.insert(CGRect(x: left, y: top, width: w, height: keyHeight), at: 0)
			bottom = top - 6
		}
		return out
	}

	private struct Key {
		let bit: Int
		let name: String
		let symbol: String
		let does: String
	}

	private static let keys = [
		Key(bit: 1, name: "Shift", symbol: "⇧", does: "use · take"),
		Key(bit: 2, name: "Ctrl", symbol: "⌃", does: "attack · give"),
		Key(bit: 4, name: "Alt", symbol: "⌥", does: "select"),
	]

	var body: some View {
		ZStack {
			ForEach(Array(Self.keys.enumerated()), id: \.element.bit) { i, k in
				if let f = frames[safe: i] {
					key(k)
						.frame(width: f.width, height: f.height)
						.blocksMap("modkey\(k.bit)")
						.position(x: f.midX, y: f.midY)
				}
			}
		}
	}

	private func key(_ k: Key) -> some View {
		let held = m.modHeld & k.bit != 0, once = m.modOnce & k.bit != 0, locked = m.modLocked & k.bit != 0
		let on = held || once || locked
		return HStack(spacing: 8) {
			Text(k.symbol).font(.system(size: 20, weight: .semibold))
			VStack(alignment: .leading, spacing: 0) {
				Text(k.name).font(.system(size: 15, weight: .semibold))
				Text(k.does).font(.system(size: 9)).foregroundColor(Theme.dim)
			}
			.lineLimit(1).minimumScaleFactor(0.75)
			Spacer(minLength: 0)
			if locked { Text("🔒").font(.system(size: 13)) }
			else if once { Text("next").font(.system(size: 9, weight: .semibold)).foregroundColor(Theme.accent) }
		}
		.foregroundColor(on ? Theme.text : Theme.text.opacity(0.85))
		.padding(.horizontal, 10)
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.background(RoundedRectangle(cornerRadius: 10).fill(held || locked ? Color(hex: 0x5b4d2a) : Theme.button))
		.overlay(RoundedRectangle(cornerRadius: 10).stroke(on ? Theme.accent : Theme.line, lineWidth: on ? 2 : 1))
		.overlay(KeyCatcher(down: { m.modDown(k.bit) }, up: { m.modUp(k.bit) }))
		.accessibilityLabel(k.name)
	}
}

/// A key's touches (UIKit, so it can be held while another finger is on the touchpad).
struct KeyCatcher: UIViewRepresentable {
	var down: () -> Void
	var up: () -> Void

	final class View: UIView {
		var parent: KeyCatcher!
		private var finger: UITouch?
		override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
			guard finger == nil, let t = touches.first else { return }
			finger = t
			parent.down()
		}
		override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {}
		override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { lift(touches) }
		override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { lift(touches) }
		private func lift(_ touches: Set<UITouch>) {
			guard let t = finger, touches.contains(t) else { return }
			finger = nil
			parent.up()
		}
	}

	func makeUIView(context: Context) -> View {
		let v = View()
		v.backgroundColor = .clear
		v.parent = self
		return v
	}

	func updateUIView(_ view: View, context: Context) { view.parent = self }
}

/// The touchpad's cursor: an arrow over the map, its tip on the point that clicks
/// (the game draws the box on the tile there, mobile_ui.c ui_cursor).
struct CursorView: View {
	@EnvironmentObject var m: GameModel

	var body: some View {
		ZStack {
			if let p = m.cursor, !m.cursorHidden {
				Arrow()
					.fill(m.mods != 0 ? Theme.accent : Color.white)
					.overlay(Arrow().stroke(Color.black, lineWidth: 1.5))
					.frame(width: 16, height: 24)
					.shadow(color: .black.opacity(0.5), radius: 2, y: 1)
					.position(x: p.x + 8, y: p.y + 12)	// the tip (the frame's top left) on the point
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
		.ignoresSafeArea()	// window coordinates, like the touches
		.allowsHitTesting(false)
		.onAppear { m.cursorShown(true) }
		.onDisappear { m.cursorShown(false) }
	}

	/// a mouse pointer, its tip at the top left
	struct Arrow: Shape {
		func path(in r: CGRect) -> Path {
			let w = r.width, h = r.height
			var p = Path()
			p.move(to: CGPoint(x: 0, y: 0))
			p.addLine(to: CGPoint(x: 0, y: h * 0.82))
			p.addLine(to: CGPoint(x: w * 0.3, y: h * 0.62))
			p.addLine(to: CGPoint(x: w * 0.5, y: h))
			p.addLine(to: CGPoint(x: w * 0.68, y: h * 0.93))
			p.addLine(to: CGPoint(x: w * 0.48, y: h * 0.56))
			p.addLine(to: CGPoint(x: w, y: h * 0.56))
			p.closeSubpath()
			return p
		}
	}
}

/// The minimap, always out in the bottom left corner; tap it for the Map panel.
struct DockedMap: View {
	@EnvironmentObject var m: GameModel
	static let side: CGFloat = 180

	var body: some View {
		ZStack(alignment: .bottomTrailing) {
			ZStack {
				Color.black
				if let img = m.dockMapImage {
					Image(uiImage: img).interpolation(.none).resizable()
				}
				TrackMarkers(size: m.dockMapSize, side: Self.side)
				// you are here
				Circle().stroke(Color.white, lineWidth: 2).frame(width: 12, height: 12)
				Circle().fill(Theme.bad).frame(width: 5, height: 5)
			}
			.frame(width: Self.side, height: Self.side)
			.clipShape(RoundedRectangle(cornerRadius: 10))
			.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.7)))
			.contentShape(Rectangle())
			.onTapGesture { m.toggleSheet(.map) }
			.accessibilityLabel("Map")

			HStack(spacing: 4) {
				zoom("➖", "Minimap zoom out", enabled: m.dockMapSize < 224) { m.zoomDockMap(1) }
				zoom("➕", "Minimap zoom in", enabled: m.dockMapSize > 48) { m.zoomDockMap(-1) }
			}
			.padding(5)
		}
		.blocksMap("minimap")
		.onAppear { m.refreshDockMap() }
	}

	private func zoom(_ label: String, _ name: String, enabled: Bool, _ act: @escaping () -> Void) -> some View {
		Button(action: act) {
			Text(label).font(.system(size: 11))
				.frame(width: 28, height: 24)
				.background(RoundedRectangle(cornerRadius: 6).fill(Theme.button))
				.overlay(RoundedRectangle(cornerRadius: 6).stroke(Theme.line))
		}
		.disabled(!enabled).opacity(enabled ? 1 : 0.45)
		.accessibilityLabel(name)
	}
}

// MARK: - ⋯ menu

/// The menu in the top right corner: three dots in the corner of the chat box, which turns into the
/// menu's buttons while it's open.
struct MenuButton: View {
	@EnvironmentObject var m: GameModel

	private struct Entry: Identifiable {
		let id: String	// its label
		let icon: String
		let on: Bool
		let act: () -> Void
	}

	private var entries: [Entry] {
		[
			Entry(id: "Bag", icon: "🎒", on: m.sheet == .bag) { m.toggleSheet(.bag) },
			Entry(id: "Hero", icon: "📜", on: m.sheet == .hero) { m.toggleSheet(.hero) },
			Entry(id: "Chat", icon: "💬", on: m.sheet == .chat) { m.toggleSheet(.chat) },
			Entry(id: "Map", icon: "🗺️", on: m.sheet == .map) { m.toggleSheet(.map) },
			// the server's toggles, lit while on (once its reply told which); the menu stays open
			Entry(id: "Fightback", icon: "⚔️", on: m.st?.fightback == 1) { m.sayAloud("/fightback") },
			Entry(id: "Ignore spells", icon: "🔮", on: m.st?.spellIgnore == 1) { m.sayAloud("/spellignore") },
			Entry(id: "Settings", icon: "⚙️", on: m.sheet == .settings) { m.toggleSheet(.settings) },
			Entry(id: "Close window", icon: "✕", on: false) { m.q(.key, 27); m.drawerOpen = false },
		]
	}

	var body: some View {
		if m.drawerOpen {
			grid.transition(.opacity.combined(with: .scale(scale: 0.92, anchor: .topTrailing)))
		} else {
			dots.transition(.opacity)
		}
	}

	private func toggle() { withAnimation(.easeOut(duration: 0.16)) { m.drawerOpen.toggle() } }

	/// Just the dots in the chat box's corner; a button of its own where there is no chat box (a panel is open).
	private var dots: some View {
		let bare = m.st != nil && m.sheet == nil
		return Button(action: toggle) {
			HStack(spacing: 4) {
				ForEach(0..<3, id: \.self) { _ in Circle().fill(Theme.accent).frame(width: 4, height: 4) }
			}
			.frame(width: 46, height: 42)
			.background(RoundedRectangle(cornerRadius: 10).fill(bare ? Color.clear : Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 10).stroke(bare ? Color.clear : Theme.line))
			.overlay(alignment: .topTrailing) { ChatBadges(dot: 6).padding(bare ? 6 : 3) }	// chat waiting
			.contentShape(Rectangle())
		}
		.buttonStyle(.plain)
		.accessibilityLabel("Menu")
	}

	/// The open menu: the buttons in the chat box's place (in landscape two rows, there's less height),
	/// with a ✕ where the dots were.
	private var grid: some View {
		let cols = m.landscape ? 5 : 3, list = entries
		// as wide as the chat box: what the vitals (196) leave
		let width: CGFloat = m.landscape ? 300 : min(240, max(168, m.screenSize.width - 220))
		return LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: cols), spacing: 4) {
			ForEach(list.prefix(cols - 1)) { cell($0) }
			Button(action: toggle) {
				Text("✕").font(.system(size: 17, weight: .semibold)).foregroundColor(Theme.accent)
					.frame(maxWidth: .infinity).frame(height: 46).contentShape(Rectangle())
			}
			.buttonStyle(.plain)
			.accessibilityLabel("Close the menu")
			ForEach(list.dropFirst(cols - 1)) { cell($0) }
		}
		.padding(5)
		.frame(width: width)
		.background(RoundedRectangle(cornerRadius: 10).fill(Color(hex: 0x0a090e).opacity(0.94)))
		.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line))
		.shadow(color: .black.opacity(0.5), radius: 4, y: 2)
	}

	private func cell(_ e: Entry) -> some View {
		Button(action: e.act) {
			VStack(spacing: 1) {
				Text(e.icon).font(.system(size: 17))
				Text(e.id).font(.system(size: 9, weight: .medium)).multilineTextAlignment(.center)
					.lineLimit(e.id.contains(" ") ? 2 : 1).minimumScaleFactor(0.7)
			}
			.padding(.horizontal, 1)
			.frame(maxWidth: .infinity).frame(height: 46)
			.background(RoundedRectangle(cornerRadius: 8).fill(e.on ? Color(hex: 0x5b4d2a) : Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(e.on ? Theme.accent : Theme.line))
			.overlay(alignment: .topTrailing) { if e.id == "Chat" { ChatBadges(dot: 6).padding(3) } }
			.contentShape(Rectangle())
		}
		.buttonStyle(.plain)
		.accessibilityLabel(e.id)
	}
}

// MARK: - drag an action button onto the map

/// Shift/Ctrl/Alt-clicking, the touch way: drag Select (Alt), Use (Shift) or
/// Attack / Give (Ctrl) onto the map. It aims a little above the finger, where
/// the game draws a box on the target (ui_drag); letting go does it.
struct ActionButtons: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	struct Drag {
		var kind: Int
		var from: CGPoint
		var to: CGPoint
		var aim: CGPoint? = nil	// what it's aimed at, above the finger (ui_drag)
		var label = ""
		var ok = false
	}
	@State private var drag: Drag?
	@State private var centers: [Int: CGPoint] = [:]
	@State private var taps: [Int: [Date]] = [:]	// triple-tap Attack / Use: switch to Blast / Pent and back

	/// The Attack button is a Blast button (not while holding something: that's Give).
	private var blasting: Bool { m.blastMode && st.blastSkill != nil && st.citem == 0 }

	/// What ui_drag does for this button: the Attack button switched to Blast is kind 4.
	private func dragKind(_ kind: Int) -> Int { kind == 3 && blasting ? 4 : kind }

	private static let kinds: [(kind: Int, color: Color, name: String)] = [
		(1, Color(hex: 0x6a9ad8), "Select"), (2, Color(hex: 0xc8b46e), "Use"), (3, Color(hex: 0xe0705f), "Attack"),
	]

	var body: some View {
		ZStack {
			if let d = drag, !d.label.isEmpty {
				dragFeedback(d).ignoresSafeArea()	// window coordinates, like the touches
			}

			// no spacing: each button's touch area (below) reaches 5pt past its
			// circle, so the buttons still sit 10pt apart with no gap between them
			VStack(spacing: 0) {
				ForEach(Self.kinds, id: \.kind) { k in
					button(k.kind, k.color)
				}
			}
			.blocksMap("actions")
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
			.padding(.trailing, 5).padding(.bottom, m.landscape && !m.wide ? 58 : 99)	// above the spell bar
		}
	}

	private func dragFeedback(_ d: Drag) -> some View {
		let color = Self.kinds[d.kind - 1].color
		return ZStack {
			Path { p in p.move(to: d.from); p.addLine(to: d.to) }
				.stroke(color, style: StrokeStyle(lineWidth: 3, lineCap: .round, dash: [8, 6]))
			Text(d.label)
					.font(.system(size: 14, weight: d.ok ? .semibold : .regular))
					.foregroundColor(d.ok ? Theme.text : Theme.dim)
					.padding(.horizontal, 11).padding(.vertical, 6)
					.background(Capsule().fill(Color(hex: 0x14121a).opacity(0.95)))
					.overlay(Capsule().stroke(d.ok ? Theme.accent : Color(hex: 0x4a4230)))
					.fixedSize()
					.position(x: min(max((d.aim ?? d.to).x, 90), m.screenSize.width - 90), y: max(40, (d.aim ?? d.to).y - 40))
		}
		.allowsHitTesting(false)
	}

	private func button(_ kind: Int, _ color: Color) -> some View {
		let (icon, label): (String, String) = kind == 1 ? ("🎯", "SELECT") : kind == 2 ? (m.pentMode ? ("⭐", "PENT") : ("✋", "USE")) :
			(st.citem != 0 ? ("🎁", "GIVE") : blasting ? ("💥", "BLAST") : ("⚔️", "ATTACK"))
		let active = drag?.kind == kind
		return VStack(spacing: 1) {
			Text(icon).font(.system(size: 24))
			Text(label).font(.system(size: 10, weight: .semibold)).tracking(0.3)
		}
		.frame(width: 64, height: 64)
		.background(Circle().fill(RadialGradient(colors: [Color(hex: 0x463e2e).opacity(0.95), Color(hex: 0x1c1914).opacity(0.95)],
							 center: UnitPoint(x: 0.5, y: 0.35), startRadius: 0, endRadius: 40)))
		.overlay(Circle().stroke(color, lineWidth: 2))
		.shadow(color: .black.opacity(0.6), radius: 4, y: 2)
		.scaleEffect(active ? 1.08 : 1)
		.background(GeometryReader { g in
			Color.clear.onAppear { centers[kind] = CGPoint(x: g.frame(in: .global).midX, y: g.frame(in: .global).midY) }
				.onChange(of: g.frame(in: .global)) { centers[kind] = CGPoint(x: $0.midX, y: $0.midY) }
		})
		// The whole square (plus a margin) takes the touch, not just the drawn
		// circle and text: a touch SwiftUI doesn't claim falls through to the map
		// underneath (TouchSurface) and walks there.
		.padding(5)
		.contentShape(Rectangle())
		.gesture(DragGesture(minimumDistance: 0, coordinateSpace: .global)
			.onChanged { v in moved(kind, v) }
			.onEnded { v in ended(kind, v) })
		.accessibilityLabel(kind == 1 ? "Select: tap for the nearest enemy, or drag onto someone" :
				    kind == 2 ? (m.pentMode ? "Pent: tap to go to the nearest unlit pentagram, or drag onto an item" : "Use: drag onto an item") :
				    blasting && kind == 3 ? "Blast: tap to cast on your target, or drag onto someone" : "Attack: drag onto someone")
	}

	private func call(_ kind: Int, _ p: CGPoint, _ phase: Int32) -> [String: Any] {
		guard let r = ui_drag(Int32(kind), Float(p.x), Float(p.y), phase),
		      let data = String(cString: r).data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [:] }
		return o
	}

	private func moved(_ kind: Int, _ v: DragGesture.Value) {
		if drag == nil {
			Haptics.tap()
			m.mapTouched()	// touch play: the touchpad's cursor steps aside
			let c = centers[kind] ?? v.startLocation
			m.claimMapTouch(CGRect(x: c.x - 37, y: c.y - 37, width: 74, height: 74))	// never a walk as well
			drag = Drag(kind: kind, from: c, to: v.startLocation)
		}
		guard var d = drag, d.kind == kind else { return }
		let dist = hypot(v.location.x - v.startLocation.x, v.location.y - v.startLocation.y)
		guard dist >= 12 || !d.label.isEmpty else { return }
		d.to = v.location
		let r = call(dragKind(kind), v.location, 0)
		if let ax = r["ax"] as? NSNumber, let ay = r["ay"] as? NSNumber { d.aim = CGPoint(x: ax.doubleValue, y: ay.doubleValue) }
		let (ok, label) = Self.describe(dragKind(kind), r)
		if ok && label != d.label { Haptics.select() }	// a little tick when a new target is under the finger
		d.ok = ok
		d.label = label
		drag = d
	}

	private func ended(_ kind: Int, _ v: DragGesture.Value) {
		guard let d = drag else { return }
		drag = nil
		let dk = dragKind(kind)
		if !d.label.isEmpty && dk == 4 {
			// Blast dragged onto someone: select them, then cast
			if d.ok, (call(4, v.location, 1)["sent"] as? NSNumber)?.intValue == 1, let b = st.blastSkill {
				m.q(.skill, b.id - 100, 0)
				Haptics.tap()
			} else {
				_ = call(4, .zero, 2)
			}
			DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { m.poll() }
		} else if !d.label.isEmpty {
			_ = call(kind, v.location, 1)
			DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { m.poll() }
		} else if kind == 3 && st.citem == 0 && attackTapped() {
			_ = call(kind, .zero, 2)
		} else if kind == 2 && useTapped() {
			_ = call(kind, .zero, 2)
		} else if kind == 2 && m.pentMode {
			// a tap on Pent: off to the nearest unlit pentagram
			_ = call(kind, .zero, 2)
			pentNext()
		} else if dk == 4 {
			// a tap on Blast: cast it on your target, or on whoever you're fighting
			_ = call(kind, .zero, 2)
			guard st.targetNr != 0 || st.attackNr != 0, let b = st.blastSkill else {
				m.showHint("Select someone first (🎯), or drag Blast onto them")
				return
			}
			m.q(.skill, b.id - 100, 2)
			Haptics.tap()
		} else if kind == 1 {
			// a tap, no drag: the nearest enemy, then the next one on each tap
			_ = call(kind, .zero, 2)
			targetNext()
		} else {
			_ = call(kind, .zero, 2)
			m.showHint("Drag \(Self.kinds[kind - 1].name) onto " +
				   (kind == 2 ? "an item (or the ground, to drop what you hold)" : "someone on the map"))
		}
	}

	/// A tap on Attack / Blast: the third one in a row switches between them
	/// (true: this tap did that, and does nothing else).
	private func attackTapped() -> Bool {
		guard tripleTap(3) else { return false }
		if st.blastSkill == nil {
			m.blastMode = false
			m.showHint("You don't know Blast")
			return true
		}
		m.blastMode.toggle()
		Haptics.tap(.medium)
		m.showHint(m.blastMode ? "💥 Blast button: tap to cast on your target, drag onto someone. Triple-tap for Attack"
				       : "⚔️ Attack button. Triple-tap for Blast")
		return true
	}

	/// A tap on Use / Pent: the third one in a row switches between them
	/// (true: this tap did that, and does nothing else).
	private func useTapped() -> Bool {
		guard tripleTap(2) else { return false }
		m.pentMode.toggle()
		Haptics.tap(.medium)
		m.showHint(m.pentMode ? "⭐ Pent button: tap to go to the nearest unlit pentagram, drag to use. Triple-tap for Use"
				      : "✋ Use button. Triple-tap for Pent")
		return true
	}

	/// This tap on the button is the third in a row
	private func tripleTap(_ kind: Int) -> Bool {
		let now = Date()
		let list = (taps[kind] ?? []).filter { now.timeIntervalSince($0) < 0.8 } + [now]
		taps[kind] = list.count >= 3 ? [] : list
		return list.count >= 3
	}

	/// Walk to the nearest unlit pentagram in sight and use it (as a click on it)
	private func pentNext() {
		guard let r = ui_pent_next(),
		      let data = String(cString: r).data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
		let unlit = (o["unlit"] as? NSNumber)?.intValue ?? 0
		let lit = (o["lit"] as? NSNumber)?.intValue ?? 0
		guard unlit > 0 else {
			m.showHint(lit > 0 ? "Every pentagram in sight is lit" : "No pentagram in sight")
			return
		}
		Haptics.select()
		if (o["skip"] as? NSNumber)?.intValue ?? 0 > 0 { m.showHint("Trying the next nearest pentagram") }
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { m.poll() }
	}

	private func targetNext() {
		guard let r = ui_target_next(),
		      let data = String(cString: r).data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
		let count = (o["count"] as? NSNumber)?.intValue ?? 0
		guard count > 0 else {
			m.showHint("No enemies in sight")
			return
		}
		Haptics.select()
		let name = (o["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "enemy"
		let rank = (o["rank"] as? NSNumber)?.intValue ?? 1
		m.showHint(count > 1 ? "🎯 \(name) (\(rank) of \(count), tap for the next)" : "🎯 \(name)")
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { m.poll() }
	}

	static func describe(_ kind: Int, _ r: [String: Any]) -> (Bool, String) {
		guard (r["map"] as? NSNumber)?.intValue == 1 else { return (false, "Drag onto the map") }
		let ch = r["ch"] as? [String: Any]
		let name = (ch?["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "someone"
		let isSelf = (ch?["self"] as? NSNumber)?.intValue == 1
		let selected = (ch?["selected"] as? NSNumber)?.intValue == 1
		let holding = (r["holding"] as? NSNumber)?.intValue == 1
		switch kind {
		case 1:
			if ch != nil { return (true, selected ? "🎯 Unselect \(name)" : "🎯 Select " + (isSelf ? "yourself" : name)) }
			return (true, "🎯 Clear selection")
		case 2:
			if let item = r["item"] as? [String: Any] {
				let usable = (item["usable"] as? NSNumber)?.intValue == 1
				return (true, usable ? "⚙️ Use" : (holding ? "✋ Swap with hand" : "✋ Pick up"))
			}
			if holding { return (true, "⬇️ Drop here") }
			return (false, "Nothing to use here")
		case 4:
			if ch != nil && !isSelf { return (true, "💥 Blast \(name)") }
			return (false, "No one to blast here")
		default:
			if ch != nil && !isSelf { return (true, holding ? "🎁 Give to \(name)" : "⚔️ Attack \(name)") }
			return (false, holding ? "Give to whom?" : "No one to attack here")
		}
	}
}

// MARK: - spell buttons

struct SpellBar: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	// Ghost Companion commands are spoken words (Source/Server/talk.c); only your own companion obeys
	private static let gcCommands: [(icon: String, label: String, word: String)] = [
		("⇪", "Transfer", "transfer"), ("👣", "Follow", "follow"), ("✋", "Wait", "wait"), ("⏹", "Stop", "stop"), ("⚔️", "Attack", "attack"),
		("🛡️", "Defense", "defense"), ("🕊️", "Passive", "passive"), ("🔥", "Offense", "offense"), ("💬", "Status", "geronimo"), ("👻", "Summon", "summon"),
	]

	var body: some View {
		// two pages of spell buttons, and a third of Ghost Companion commands for those who can summon one
		let pages = st.summoner ? 3 : 2
		let page = min(m.spellPage, pages - 1)
		Group {
			if oneRow {
				// landscape: one row across the bottom of the screen
				HStack(spacing: 4) {
					ForEach(0..<10, id: \.self) { i in
						if page == 2 { gcButton(i) } else { spell(page * 10 + i) }
					}
					macro(0, page: page)
					macro(1, page: page)
					HStack(spacing: 2) {
						pageButton("▲", "Previous spell page", height: 38) { m.spellPage = (page + pages - 1) % pages }
						Text("\(page + 1)/\(pages)").font(.system(size: 8)).foregroundColor(Theme.dim).fixedSize()
						pageButton("▼", "Next spell page", height: 38) { m.spellPage = (page + 1) % pages }
					}
				}
			} else {
				HStack(spacing: 4) {
					VStack(spacing: 4) {
						ForEach(0..<2, id: \.self) { row in
							HStack(spacing: 4) {
								ForEach(0..<5, id: \.self) { col in
									if page == 2 { gcButton(row * 5 + col) } else { spell(page * 10 + row * 5 + col) }
								}
								macro(row, page: page)	// the sixth column: the macros, two per page (Settings)
							}
						}
					}
					// up: 2 → 1, 1 → last, … ; down: the other way round (both wrap)
					VStack(spacing: 0) {
						pageButton("▲", "Previous spell page") { m.spellPage = (page + pages - 1) % pages }
						Text("\(page + 1)/\(pages)").font(.system(size: 8)).foregroundColor(Theme.dim).frame(height: 10)
						pageButton("▼", "Next spell page") { m.spellPage = (page + 1) % pages }
					}
				}
			}
		}
		.padding(4)
		.background(RoundedRectangle(cornerRadius: 12).fill(Theme.chrome))
		.overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.line.opacity(0.5)))
		.blocksMap("spellbar")
	}

	private func pageButton(_ arrow: String, _ label: String, height: CGFloat = 35, _ go: @escaping () -> Void) -> some View {
		Button(action: go) {
			Text(arrow).font(.system(size: 11))
				.frame(width: 26, height: height)
				.background(RoundedRectangle(cornerRadius: 8).fill(Theme.button))
				.overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.line))
		}
		.accessibilityLabel(label)
	}

	private func gcButton(_ i: Int) -> some View {
		let c = Self.gcCommands[i]
		return VStack(spacing: 0) {
			Text(c.icon).font(.system(size: 14))
			Text(c.label).font(.system(size: 10)).lineLimit(1).minimumScaleFactor(0.7)
		}
		.cell(oneRow ? nil : w)
		.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x1e2430).opacity(0.92)))
		.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x5a7a9a)))
		// the same press handling as the spell buttons: a plain onTapGesture doesn't
		// take the touch from the map underneath, which walked there as well
		.radialPress("gc\(i)", tap: { gcCommand(c.word, c.label) }) {
			var items = [RadialItem(icon: c.icon) { gcCommand(c.word, c.label) }]
			// hold Summon: select your companion (found by its name, mobile_ui.c gc_select)
			if c.word == "summon" { items.append(RadialItem(icon: "🎯") { m.q(.selectGC); Haptics.tap() }) }
			return items
		}
		.accessibilityLabel("Companion: \(c.label)")
	}

	private func gcCommand(_ word: String, _ label: String) {
		switch word {
		case "transfer":	// destroys the companion: ask first
			m.menu = ContextMenu(title: "Transfer your companion's experience to you? It will be gone.", items: [
				MenuItem(icon: "⇪", label: "Transfer", danger: true) { m.sayAloud("transfer") },
				MenuItem(icon: "↩︎", label: "Keep it") {},
			])
			return
		case "summon":		// cast Ghost Companion, or Shadow Copy if that's what this character has
			guard let s = st.summonSkill else {
				m.showHint("You don't know Ghost Companion or Shadow Copy")
				return
			}
			m.q(.skill, s.id - 100, 0)	// on the spell target, as the desktop casts it
		case "attack":		// attack <name>: the spell target
			guard !st.target.isEmpty, st.target != st.name else {
				m.showHint("Select someone first (🎯), then Attack")
				return
			}
			m.sayAloud("attack \(st.target)")
		default:
			m.sayAloud(word)
		}
		Haptics.tap()
	}

	/// Landscape: one row across the bottom of the screen. Not on an iPad held sideways:
	/// there it's the two-row block in the bottom right corner, clear of the map.
	private var oneRow: Bool { m.landscape && !m.wide }

	// six buttons across: narrower on a phone held upright so the bar still fits
	private var w: CGFloat { min(54, ((m.screenSize.width - 16 - 8 - 30 - 5 * 4) / 6).rounded(.down)) }

	private func macro(_ row: Int, page: Int) -> some View {
		let slot = page * 2 + row
		let mac = m.macros[safe: slot] ?? MacroDef.defaults[row]
		return Text(mac.name)
			.font(.system(size: 11)).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center)
			.cell(oneRow ? nil : w)
			.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x1e2a1e).opacity(0.92)))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x6a8a4a)))
			.radialPress("macro\(slot)", tap: { m.runMacro(slot) }) {
				[RadialItem(icon: mac.icon) { m.runMacro(slot) }]
			}
			.accessibilityLabel(mac.name)
	}

	private func spell(_ n: Int) -> some View {
		let b = st.xbuttons[safe: n]
		let empty = (b?.skill ?? -1) < 0
		return ZStack(alignment: .topTrailing) {
			XButtonFace(st: st, n: n, size: 11)
				.cell(oneRow ? nil : w)
			Text(String(spellKeys[n])).font(.system(size: 8)).foregroundColor(Theme.dim).padding(.top, 1).padding(.trailing, 3)
		}
		.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x301e1e).opacity(0.92)))
		.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x7a5a3a)))
		.opacity(empty ? 0.45 : 1)
		.radialPress("xb\(n)", tap: { m.q(.xbutton, n, 0) }) {
			var items: [RadialItem] = []
			if !empty { items.append(RadialItem(icon: "✨") { m.q(.xbutton, n, 0) }) }	// use
			items.append(RadialItem(icon: "📌") { m.q(.xbutton, n, 1) })			// assign the selected skill / item
			return items
		}
	}
}

private extension View {
	/// A spell bar button: a fixed width, or (nil) an equal share of the row's width.
	@ViewBuilder func cell(_ width: CGFloat?) -> some View {
		if let width { frame(width: width, height: 38) } else { frame(maxWidth: .infinity).frame(height: 38) }
	}
}

/// What a spell button shows: the skill's name, or for a bag / gear slot the
/// item in it now (sprite and stack), dimmed when the slot is empty.
struct XButtonFace: View {
	let st: GameState
	let name: String
	let skill: Int		// numbered like the game's buttons: -1 empty, <60 skill, 100+ bag slot, 200+ gear slot
	let size: CGFloat	// label font size

	init(st: GameState, n: Int, size: CGFloat) {	// one of the game's 20 buttons
		let b = st.xbuttons[safe: n]
		self.init(st: st, name: b?.name ?? "", skill: b?.skill ?? -1, size: size)
	}

	init(st: GameState, name: String, skill: Int, size: CGFloat) {
		self.st = st; self.name = name; self.skill = skill; self.size = size
	}

	var body: some View {
		if let it = st.slotItem(skill) {
			let sprite = it[safe: 0] ?? 0, stack = it[safe: 1] ?? 0
			if sprite != 0 {
				ZStack(alignment: .bottomTrailing) {
					SpriteView(nr: sprite, size: size * 3)
						.frame(maxWidth: .infinity, maxHeight: .infinity)
					if stack > 1 {
						Text("\(stack)").font(.system(size: size - 1, weight: .bold))
							.shadow(color: .black, radius: 1).padding(.trailing, 4).padding(.bottom, 1)
					}
				}
			} else {
				Text("empty").font(.system(size: size - 1)).foregroundColor(Theme.dim)	// the slot was used up / emptied
			}
		} else {
			Text(skill < 0 ? "–" : name)
				.font(.system(size: size)).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center)
		}
	}
}

// MARK: - long-press menus

struct ContextMenuView: View {
	@EnvironmentObject var m: GameModel
	let menu: ContextMenu
	@State private var size = CGSize.zero

	var body: some View {
		ZStack(alignment: .topLeading) {
			Color.black.opacity(0.25).ignoresSafeArea()
				.onTapGesture { m.menu = nil }

			VStack(alignment: .leading, spacing: 0) {
				if !menu.title.isEmpty {
					Text(menu.title).font(.system(size: 13, weight: .semibold)).foregroundColor(Theme.accent)
						.padding(.horizontal, 12).padding(.top, 10).padding(.bottom, 4)
				}
				ForEach(menu.items) { it in
					Button {
						m.menu = nil
						it.act()
					} label: {
						HStack(spacing: 10) {
							Text(it.icon).frame(width: 24)
							Text(it.label).foregroundColor(it.danger ? Theme.bad : Theme.text)
							Spacer(minLength: 0)
						}
						.font(.system(size: 15))
						.padding(.horizontal, 12).padding(.vertical, 10)
						.contentShape(Rectangle())
					}
				}
			}
			.frame(minWidth: 200, maxWidth: 300)
			.fixedSize()
			.background(RoundedRectangle(cornerRadius: 12).fill(Color(hex: 0x16141c).opacity(0.98)))
			.overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.line))
			.shadow(color: .black.opacity(0.6), radius: 14, y: 6)
			.background(GeometryReader { g in Color.clear.onAppear { size = g.size } })
			.offset(position)
		}
		.ignoresSafeArea()	// window coordinates, like the long press that opened it
	}

	// beside the finger rather than under it, so the choices aren't hidden by the hand
	private var position: CGSize {
		let screen = m.screenSize
		guard let p = menu.at else {
			return CGSize(width: (screen.width - size.width) / 2, height: (screen.height - size.height) / 2)
		}
		var left = p.x + 24
		if left + size.width > screen.width - 70 { left = p.x - 24 - size.width }
		let top = min(max(6, p.y - size.height / 2), screen.height - size.height - 6)
		return CGSize(width: max(6, left), height: top)
	}
}

// MARK: - connection lost / game ended

struct SessionBanner: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	var body: some View {
		VStack(spacing: 10) {
			if st.exited {
				Text("You have left the game.").font(.system(size: 16, weight: .semibold)).foregroundColor(Theme.accent)
			} else {
				HStack(spacing: 8) {
					ProgressView().tint(Theme.accent)
					Text(st.net == 2 ? "Reconnecting…" : "Connection lost — retrying…")
						.font(.system(size: 16, weight: .semibold)).foregroundColor(Theme.accent)
				}
				if let status = m.login?.status, !status.isEmpty {
					Text(status.replacingOccurrences(of: "STATUS: ", with: ""))
						.font(.system(size: 12, design: .monospaced)).foregroundColor(Theme.dim).multilineTextAlignment(.center)
				}
			}
			Button { app_leave_game() } label: {
				Text("Back to login").font(.system(size: 15, weight: .semibold))
					.padding(.horizontal, 16).padding(.vertical, 9)
					.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x5b4d2a)))
					.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.accent))
			}
		}
		.padding(16)
		.background(RoundedRectangle(cornerRadius: 14).fill(Color(hex: 0x16141c).opacity(0.96)))
		.overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line))
		.frame(maxWidth: 360)
		.onAppear { m.pollLogin() }
	}
}

// MARK: - radial long-press menus

/// The ring of choices around a long press (GameModel.openRadial). It never
/// takes touches itself: the finger that opened it drives it.
struct RadialMenuView: View {
	let r: Radial

	var body: some View {
		ZStack {
			Color.black.opacity(0.22)
			if let f = r.finger {
				Path { p in p.move(to: r.center); p.addLine(to: f) }
					.stroke(Theme.accent.opacity(0.7), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [6, 5]))
			}
			Circle().fill(Theme.accent).frame(width: 10, height: 10).position(r.center)
			ForEach(Array(r.items.enumerated()), id: \.element.id) { i, item in
				let on = r.hover == item.id
				Text(item.icon).font(.system(size: 26))
					.frame(width: Radial.iconSize, height: Radial.iconSize)
					.background(Circle().fill(on ? Color(hex: 0x5b4d2a) : Color(hex: 0x16141c).opacity(0.95)))
					.overlay(Circle().stroke(item.tint ?? (on ? Theme.accent : item.danger ? Theme.bad : Theme.line), lineWidth: on ? 3 : 2))
					.shadow(color: .black.opacity(0.6), radius: 6, y: 3)
					.scaleEffect(on ? 1.2 : 1)
					.position(r.positions[i])
			}
		}
		.ignoresSafeArea()	// window coordinates, like the touches
		.allowsHitTesting(false)
		.animation(.easeOut(duration: 0.1), value: r.hover)
		.transition(.opacity.combined(with: .scale(scale: 0.85)))
	}
}

/// Tap does `tap`; a long press opens the radial menu (`items`) around this
/// view, and the same finger drags onto a choice and lets go.
struct RadialPress: ViewModifier {
	@EnvironmentObject var m: GameModel
	let id: String
	var tap: (() -> Void)?
	let items: () -> [RadialItem]

	@State private var frame = CGRect.zero

	func body(content: Content) -> some View {
		content
			.contentShape(Rectangle())
			.background(GeometryReader { g in
				Color.clear
					.onAppear { frame = g.frame(in: .global) }
					.onChange(of: g.frame(in: .global)) { frame = $0 }
			})
			// The tap and the hold are UIKit's, not SwiftUI's: SwiftUI's long press got
			// in the way of a swipe that started here, so a panel full of these barely
			// scrolled. Once the menu is open the panels stop scrolling (scrollDisabled).
			.overlay(HoldCatcher(
				touched: { m.claimMapTouch(frame) },	// never a walk as well
				tap: tap,
				began: { p in
					m.openRadial(owner: id, at: CGPoint(x: frame.midX, y: frame.midY), items: items())
					m.radialMove(p)
				},
				moved: { p in m.radialMove(p) },
				ended: { p in
					if let p, m.radial?.owner == id { m.radialEnd(p) } else { m.radialCancel(owner: id) }
				}))
	}
}

/// Tap does `tap`; holding does `hold` instead (once). Works inside scrolling
/// panels without getting in the way of the scrolling.
struct TapOrHold: ViewModifier {
	let tap: () -> Void
	let hold: () -> Void

	func body(content: Content) -> some View {
		content
			.contentShape(Rectangle())
			.overlay(HoldCatcher(tap: tap, began: { _ in hold() }, ended: { _ in }))
	}
}

/// A UIKit tap and long press (0.45 s) over a SwiftUI view: in front, so UIKit
/// hands it the touch (behind, SwiftUI kept the touch and the hold never came).
/// They work together with a scroll view's pan: a finger that moves first
/// scrolls, one that stays still holds, a quick one taps. Points are in window
/// coordinates, like SwiftUI's .global.
struct HoldCatcher: UIViewRepresentable {
	var touched: () -> Void = {}
	var tap: (() -> Void)?
	var began: (CGPoint) -> Void
	var moved: (CGPoint) -> Void = { _ in }
	var ended: (CGPoint?) -> Void	// nil: cancelled

	final class View: UIView {
		var touched: () -> Void = {}
		override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) { touched() }
		override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {}
		override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {}
		override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {}
	}

	final class Coordinator: NSObject {
		var parent: HoldCatcher
		init(_ p: HoldCatcher) { parent = p }

		@objc func tapped(_ g: UITapGestureRecognizer) {
			if g.state == .ended { parent.tap?() }
		}

		@objc func press(_ g: UILongPressGestureRecognizer) {
			// in the view's own window, like the map's touches (Bridge): `nil` gave the point
			// unrotated on an iPad held sideways, so the ring's line went off to a corner
			let p = g.location(in: g.view?.window)
			switch g.state {
			case .began: parent.began(p)
			case .changed: parent.moved(p)
			case .ended: parent.ended(p)
			case .cancelled, .failed: parent.ended(nil)
			default: break
			}
		}
	}

	func makeCoordinator() -> Coordinator { Coordinator(self) }

	func makeUIView(context: Context) -> View {
		let v = View()
		v.backgroundColor = .clear
		v.touched = touched
		let g = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.press(_:)))
		g.minimumPressDuration = 0.45
		g.cancelsTouchesInView = false
		v.addGestureRecognizer(g)
		let t = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped(_:)))
		t.cancelsTouchesInView = false
		t.require(toFail: g)	// a hold isn't a tap as well
		v.addGestureRecognizer(t)
		return v
	}

	func updateUIView(_ view: View, context: Context) {
		context.coordinator.parent = self
		view.touched = touched
	}
}

extension View {
	func tapOrHold(tap: @escaping () -> Void, hold: @escaping () -> Void) -> some View {
		modifier(TapOrHold(tap: tap, hold: hold))
	}

	func radialPress(_ id: String, tap: (() -> Void)? = nil, items: @escaping () -> [RadialItem]) -> some View {
		modifier(RadialPress(id: id, tap: tap, items: items))
	}

	/// An item slot's tap and press (ItemPress)
	func itemPress(enabled: Bool = true, tap: (() -> Void)?, half: (() -> Void)?, full: (() -> Void)? = nil) -> some View {
		modifier(ItemPress(enabled: enabled, tap: tap, half: half, full: full))
	}
}

// MARK: - item slots: tap, and a press that fills a ring

/// Tap does `tap`. Holding fills a ring around the slot: `half` when it is half
/// full (0.45 s; the look card), `full` when it closes (0.9 s; pick up / use).
/// Without `full` the ring closes at `half`. Letting go before `half` is still
/// a tap; sliding the finger away cancels. UIKit underneath, like HoldCatcher,
/// so a finger that moves first scrolls the panel instead.
struct ItemPress: ViewModifier {
	@EnvironmentObject var m: GameModel
	var enabled = true
	let tap: (() -> Void)?
	let half: (() -> Void)?
	let full: (() -> Void)?

	static let start = 0.12, halfAt = 0.45, fullAt = 0.9

	@State private var progress: CGFloat = 0
	@State private var frame = CGRect.zero

	func body(content: Content) -> some View {
		content
			.contentShape(Rectangle())
			.background(GeometryReader { g in
				Color.clear
					.onAppear { frame = g.frame(in: .global) }
					.onChange(of: g.frame(in: .global)) { frame = $0 }
			})
			.overlay {
				if progress > 0 {
					GeometryReader { g in
						let d = max(g.size.width, g.size.height) + 8
						ZStack {
							Circle().stroke(Color.black.opacity(0.45), lineWidth: 4)
							Circle().trim(from: 0, to: progress)
								.stroke(Theme.accent, style: StrokeStyle(lineWidth: 3, lineCap: .round))
								.rotationEffect(.degrees(-90))
								.shadow(color: Theme.accent.opacity(0.6), radius: 3)
						}
						.frame(width: d, height: d)
						.position(x: g.size.width / 2, y: g.size.height / 2)
					}
					.allowsHitTesting(false)
				}
			}
			.overlay(Group {
				if enabled {
					PressCatcher(touched: { m.claimMapTouch(frame) }, tap: tap,
						     total: half == nil && full == nil ? nil : full == nil ? Self.halfAt : Self.fullAt,
						     began: { ring(total: $0) }, half: { half?() }, full: { full?() }, reset: { setProgress(0) })
				}
			})
	}

	/// the ring from where the press is now to closed, at an even pace
	private func ring(total: Double) {
		setProgress(CGFloat(Self.start / total))
		DispatchQueue.main.async {
			withAnimation(.linear(duration: total - Self.start)) { progress = 1 }
		}
	}

	private func setProgress(_ p: CGFloat) {
		var t = Transaction()
		t.disablesAnimations = true
		withTransaction(t) { progress = p }
	}
}

/// ItemPress's touches: a tap, and a long press (from 0.12 s) timed in two stages.
struct PressCatcher: UIViewRepresentable {
	var touched: () -> Void
	var tap: (() -> Void)?
	var total: Double?	// when the ring closes; nil: no ring, a press is just a slow tap
	var began: (Double) -> Void
	var half: () -> Void
	var full: () -> Void
	var reset: () -> Void

	@MainActor
	final class Coordinator: NSObject {
		var parent: PressCatcher
		private var start = CGPoint.zero
		private var stage = 0		// 0 pressing, 1 half done, 2 full done
		private var active = false
		private var timers: [DispatchWorkItem] = []
		init(_ p: PressCatcher) { parent = p }

		@objc func tapped(_ g: UITapGestureRecognizer) {
			if g.state == .ended { parent.tap?() }
		}

		@objc func press(_ g: UILongPressGestureRecognizer) {
			let p = g.location(in: g.view?.window)
			switch g.state {
			case .began:
				start = p; stage = 0; active = true
				guard let total = parent.total else { return }
				parent.began(total)
				let twoStage = total > ItemPress.halfAt
				after(ItemPress.halfAt) { [weak self] in
					guard let self else { return }
					stage = 1
					Haptics.tap()
					parent.half()
				}
				if twoStage {
					after(ItemPress.fullAt) { [weak self] in
						guard let self else { return }
						stage = 2
						Haptics.tap(.medium)
						parent.full()
						parent.reset()
					}
				}
			case .changed:
				if active && hypot(p.x - start.x, p.y - start.y) > 14 {	// slid away: nothing happens
					stop()
					active = false
				}
			case .ended:
				guard active else { return }
				let was = stage
				stop()
				active = false
				if was == 0 { parent.tap?() }	// let go early: a tap after all
			default:
				stop()
				active = false
			}
		}

		private func after(_ at: Double, _ f: @escaping () -> Void) {
			let w = DispatchWorkItem(block: f)
			timers.append(w)
			DispatchQueue.main.asyncAfter(deadline: .now() + (at - ItemPress.start), execute: w)
		}

		private func stop() {
			timers.forEach { $0.cancel() }
			timers = []
			parent.reset()
		}
	}

	func makeCoordinator() -> Coordinator { Coordinator(self) }

	func makeUIView(context: Context) -> HoldCatcher.View {
		let v = HoldCatcher.View()
		v.backgroundColor = .clear
		v.touched = touched
		let g = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.press(_:)))
		g.minimumPressDuration = ItemPress.start
		g.cancelsTouchesInView = false
		v.addGestureRecognizer(g)
		let t = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped(_:)))
		t.cancelsTouchesInView = false
		t.require(toFail: g)
		v.addGestureRecognizer(t)
		return v
	}

	func updateUIView(_ view: HoldCatcher.View, context: Context) {
		context.coordinator.parent = self
		view.touched = touched
	}
}

// MARK: - controls over the map

extension View {
	/// A touch that starts on this view (it sits over the map) never reaches the map
	/// underneath, even where SwiftUI would let it through (gaps, edges, a quick tap).
	func blocksMap(_ id: String) -> some View {
		modifier(BlocksMap(id: id))
	}
}

/// Each copy of the view keeps its own entry: when SwiftUI rebuilds a view, the
/// new copy can appear before the old one disappears, and with a shared key the
/// old one's onDisappear removed the rect the new one had just put there.
private struct BlocksMap: ViewModifier {
	let id: String
	@State private var key = UUID()

	func body(content: Content) -> some View {
		let k = "\(id)#\(key)"
		return content
			.background(TouchShield())	// UIKit gives the touch to this view, not to the map's TouchSurface
			.background(GeometryReader { g in
				Color.clear
					.onAppear { GameModel.shared.mapBlockers[k] = g.frame(in: .global) }
					.onChange(of: g.frame(in: .global)) { GameModel.shared.mapBlockers[k] = $0 }
					.onDisappear { GameModel.shared.mapBlockers[k] = nil }
			})
	}
}

/// A real UIKit view behind a control over the map. The map's TouchSurface is a
/// UIKit view too, under the SwiftUI layer, and UIKit can hand it a touch that
/// lands on a SwiftUI control (a quick tap walked there as well). In front of
/// it, this view is what UIKit picks instead; it does nothing with the touch,
/// and the control's SwiftUI gestures, which see every touch in the hosting
/// view, still get it.
struct TouchShield: UIViewRepresentable {
	final class View: UIView {
		override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {}
		override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {}
		override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {}
		override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {}
	}

	func makeUIView(context: Context) -> View {
		let v = View()
		v.backgroundColor = .clear
		v.isMultipleTouchEnabled = true
		return v
	}

	func updateUIView(_ view: View, context: Context) {}
}

// MARK: - assigning a spell button

/// The whole spell bar (both pages) pops up: tap a button to put the selected
/// skill / item there, tap anywhere else to leave it.
struct AssignView: View {
	@EnvironmentObject var m: GameModel
	let a: Assign
	let st: GameState

	var body: some View {
		let wide = m.screenSize.width >= 700
		ZStack {
			Color.black.opacity(0.45).ignoresSafeArea()
				.contentShape(Rectangle())
				.onTapGesture { withAnimation(.easeOut(duration: 0.14)) { m.assign = nil } }

			VStack(spacing: 10) {
				HStack(spacing: 8) {
					if a.sprite != 0 { SpriteView(nr: a.sprite, size: 30) }
					Text("Assign ").foregroundColor(Theme.dim) + Text(a.title).bold().foregroundColor(Theme.accent)
				}
				.font(.system(size: 16))
				Group {
					if wide {
						HStack(alignment: .top, spacing: 14) { page(0); page(1) }
					} else {
						VStack(spacing: 10) { page(0); page(1) }
					}
				}
				Text("Tap a button · tap outside to cancel").font(.system(size: 11)).foregroundColor(Theme.dim)
			}
			.padding(14)
			.background(RoundedRectangle(cornerRadius: 14).fill(Color(hex: 0x16141c).opacity(0.97)))
			.overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.accent.opacity(0.7)))
			.shadow(color: .black.opacity(0.6), radius: 14, y: 6)
		}
		.transition(.opacity.combined(with: .scale(scale: 0.95)))
	}

	private func page(_ p: Int) -> some View {
		VStack(spacing: 6) {
			ForEach(0..<2, id: \.self) { row in
				HStack(spacing: 6) {
					ForEach(0..<5, id: \.self) { col in slot(p * 10 + row * 5 + col) }
				}
			}
		}
	}

	// five across (the respell column isn't assignable), narrower on a phone held upright
	private var w: CGFloat { m.screenSize.width >= 700 ? 62 : min(62, ((m.screenSize.width - 28 - 20 - 4 * 6) / 5).rounded(.down)) }

	private func slot(_ n: Int) -> some View {
		let b = st.xbuttons[safe: n]
		let empty = (b?.skill ?? -1) < 0
		return Button { m.assignTo(n) } label: {
			ZStack(alignment: .topTrailing) {
				XButtonFace(st: st, n: n, size: 12)
					.foregroundColor(empty ? Theme.dim : Theme.text)
					.frame(width: w, height: 46)
				Text(String(spellKeys[n])).font(.system(size: 9, weight: .semibold)).foregroundColor(Theme.accent)
					.padding(.top, 2).padding(.trailing, 4)
			}
			.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x301e1e).opacity(0.95)))
			.overlay(RoundedRectangle(cornerRadius: 9).stroke(Color(hex: 0x7a5a3a), lineWidth: 1.5))
		}
	}
}
