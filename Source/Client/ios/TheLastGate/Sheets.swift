/*
 * Sheets.swift - the panels that slide in from the right: Bag, Hero (attributes
 * and skills), Chat, Map, Look, Shop (shops, graves, the depot, the blacksmith) Notice (message of the day,
 * tutorials, books), Waypoints and Settings. Mostly the same contents and actions as the sheets in
 * web/mobile-ui.js.
 */
import SwiftUI

struct SheetHost: View {
	@EnvironmentObject var m: GameModel

	var body: some View {
		ZStack(alignment: .trailing) {
			if let sheet = m.sheet, let st = m.st {
				VStack(spacing: 6) {
					HStack {
						Text(title(sheet, st)).font(.custom("Georgia", size: 16).weight(.semibold)).foregroundColor(Theme.accent)
						Spacer()
						Button { m.toggleSheet(nil) } label: {
							Text("✕").padding(.horizontal, 10).padding(.vertical, 5)
								.background(RoundedRectangle(cornerRadius: 8).fill(Theme.button))
								.overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.line))
						}
					}
					// as tall as the ⋯ button (46×42, top right) and clear of it, so nothing below sits under it;
					// on an iPad held sideways, below the row of panel buttons instead
					.frame(height: 42)
					.padding(.trailing, m.wide ? 0 : 50)
					.padding(.top, m.wide ? PanelButtons.height + 6 : 0)
					switch sheet {
					case .bag: BagSheet(st: st).scrollDisabled(m.radial != nil)
					case .hero: HeroSheet(st: st).scrollDisabled(m.radial != nil)
					case .chat: ChatSheet()
					case .map: MapSheet()
					case .look: LookSheet(lk: st.lookInfo)
					case .shop:
						if let sh = st.shopInfo, sh.kind == .smith { SmithSheet(st: st, sh: sh).scrollDisabled(m.radial != nil) }
						else if let sh = st.shopInfo { ShopSheet(st: st, sh: sh).scrollDisabled(m.radial != nil) }
						else { Spacer() }
					case .note:
						if let n = st.noteInfo { NoteSheet(n: n) } else { Spacer() }
					case .wps:
						if let w = st.waypoints { WaypointSheet(list: w).scrollDisabled(m.radial != nil) } else { Spacer() }
					case .tree:
						if let t = st.tree { SkillTreeSheet(st: st, tree: t).scrollDisabled(m.radial != nil) } else { Spacer() }
					case .casino:
						if let c = st.casino { CasinoSheet(st: st, c: c).scrollDisabled(m.radial != nil) } else { Spacer() }
					case .settings: SettingsSheet(st: st)
					case .guide: GuideSheet(st: st)
					}
				}
				.padding(.horizontal, 10).padding(.vertical, 8)
				.frame(width: m.sheetWidth)
				.frame(maxHeight: .infinity)
				.background(Color(hex: 0x100e14).ignoresSafeArea())
				.overlay(Rectangle().fill(Theme.line).frame(width: 1).ignoresSafeArea(), alignment: .leading)
				.shadow(color: .black.opacity(0.5), radius: 12, x: -6)
				.transition(.move(edge: .trailing))
			}
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing)
		.animation(.easeOut(duration: 0.18), value: m.sheet)
	}

	private func title(_ s: Sheet, _ st: GameState) -> String {
		switch s {
		case .shop:
			guard let sh = st.shopInfo else { return "Shop" }
			if sh.kind == .depot && st.bank != nil { return "Bank — \(sh.name)" }
			if !sh.name.isEmpty { return sh.name }
			return sh.kind == .smith ? "Blacksmith" : sh.kind == .depot ? "Depot" : sh.kind == .loot ? "Loot" : "Shop"
		case .bag: return "Bag"
		case .hero: return "Character"
		case .chat: return "Chat"
		case .map: return "Map"
		case .look: return "Look"
		case .note:
			switch st.noteInfo?.kind {
			case .newPlayer: return "Welcome"
			case .tutorial: return "Tutorial"
			case .book: return "Book"
			default: return "News"
			}
		case .wps: return "Waypoints"
		case .tree: return st.tree?.which == 2 ? "Contract Tree" : "Skill Tree"
		case .casino: return "Casino"
		case .settings: return "Settings"
		case .guide: return "Gear Guide"
		}
	}
}

private struct SectionTitle: View {
	let text: String
	var body: some View {
		Text(text.uppercased()).font(.system(size: 11)).tracking(0.6).foregroundColor(Theme.dim)
			.frame(maxWidth: .infinity, alignment: .leading).padding(.top, 10).padding(.bottom, 2)
	}
}

struct SmallButton: View {
	let label: String
	var primary = false
	var enabled = true
	let act: () -> Void

	var body: some View {
		Button(action: act) {
			Text(label).font(.system(size: 13, weight: .semibold))
				.padding(.horizontal, 10).padding(.vertical, 6)
				.background(RoundedRectangle(cornerRadius: 8).fill(primary ? Color(hex: 0x5b4d2a) : Theme.button))
				.overlay(RoundedRectangle(cornerRadius: 8).stroke(primary ? Theme.accent : Theme.line))
		}
		.disabled(!enabled)
		.opacity(enabled ? 1 : 0.45)
	}
}

// MARK: - bag

/// Take gold out of the purse into your hand: how much gold and silver (any of each: 134S is 1G 34S), then Take
/// (mobile_ui.c A_GOLD 3: the server hands over any amount up to what you have).
struct GoldTake: View {
	@EnvironmentObject var m: GameModel
	let purse: Int		// in silver
	let holding: Bool	// the server hands nothing over while you hold something
	var taken: () -> Void = {}
	@State private var g = 0
	@State private var s = 0

	private var amount: Int { g * 100 + s }

	var body: some View {
		HStack(spacing: 6) {
			Text("Take").font(.system(size: 13)).foregroundColor(Theme.dim)
			field("0", value: $g, digits: 7, width: 78, label: "Gold to take")
			Text("G").font(.system(size: 13, weight: .semibold)).foregroundColor(Theme.dim)
			field("0", value: $s, digits: 9, width: 78, label: "Silver to take")
			Text("S").font(.system(size: 13, weight: .semibold)).foregroundColor(Theme.dim)
			SmallButton(label: "Take", primary: true, enabled: amount > 0 && amount <= purse && !holding) {
				m.q(.gold, 3, amount)
				taken()
			}
		}
		.fixedSize()
	}

	private func field(_ hint: String, value: Binding<Int>, digits: Int, width: CGFloat, label: String) -> some View {
		TextField(hint, text: Binding(get: { value.wrappedValue > 0 ? "\(value.wrappedValue)" : "" },
					     set: { value.wrappedValue = Int($0.filter(\.isNumber).prefix(digits)) ?? 0 }))
			.keyboardType(.numberPad).multilineTextAlignment(.trailing)
			.font(.system(size: 14).monospacedDigit()).foregroundColor(Theme.text)
			.frame(width: width)
			.padding(.horizontal, 6).padding(.vertical, 5)
			.background(RoundedRectangle(cornerRadius: 7).fill(Theme.field))
			.overlay(RoundedRectangle(cornerRadius: 7).stroke(Theme.line))
			.accessibilityLabel(label)
	}
}

struct BagSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	/// Docked in the top left corner of an iPad held sideways (WideHUD) instead of a panel:
	/// the backpack, or (dockGear) the equipment in a box of its own below it
	var docked = false
	var dockGear = false
	@AppStorage("bagDockPackFolded") private var packFolded = false
	@AppStorage("bagDockGearFolded") private var gearFolded = false
	@State private var takeOpen = false	// the docked bag's Take: the gold and silver to take

	// equipment: [slot, label, column, row] (worn[] index as in the game)
	static let slots: [(slot: Int, label: String, col: Int, row: Int)] = [
		(1, "Neck", 0, 0), (0, "Head", 2, 0), (5, "Charm", 3, 0), (12, "Charm 2", 4, 0),
		(8, "Main hand", 0, 1), (3, "Arms", 1, 1), (2, "Body", 2, 1), (9, "Cloak", 3, 1), (7, "Off hand", 4, 1),
		(11, "Ring", 0, 2), (4, "Belt", 2, 2), (10, "Ring", 4, 2), (6, "Feet", 2, 3),
	]

	// slots fit five across the panel (narrow in portrait), at most 52pt; docked: twelve across
	private var size: CGFloat { docked ? Self.dockSlot : min(52, max(36, ((m.sheetWidth - 20 - 4 * 4) / 5).rounded(.down))) }
	private var columns: Int { docked ? Self.dockColumns : max(5, Int((m.sheetWidth - 20 + 4) / (size + 4))) }
	static let dockSlot: CGFloat = 39	// big enough to tap easily
	static let dockColumns = 10	// as wide as fits left of the vitals
	static let dockRows = 3		// rows shown at once; the backpack's 6 scroll
	/// the docked bag's width, padding included
	static var dockWidth: CGFloat { CGFloat(dockColumns) * dockSlot + CGFloat(dockColumns - 1) * 4 + 16 }

	var body: some View {
		if docked { dockBody } else { sheetBody }
	}

	// MARK: docked (iPad, sideways)

	@ViewBuilder private var dockBody: some View {
		if dockGear {
			gearDock
		} else {
			VStack(alignment: .leading, spacing: 6) { packDock }
				.padding(8)
				.frame(width: Self.dockWidth, alignment: .leading)
				.background(RoundedRectangle(cornerRadius: 10).fill(Theme.chrome))
				.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.55)))
		}
	}

	@ViewBuilder private var packDock: some View {
		HStack(spacing: 4) {
			foldButton("🎒 Backpack", folded: $packFolded)
			Spacer(minLength: 4)
			gold
			if casinoShown {
				dockButton("🎟️ \(st.casino?.tokens.formatted() ?? "0")") { m.toggleSheet(.casino) }.accessibilityLabel("Casino tokens: open the Casino")
			}
			if st.citem != 0 {	// in the header, so holding something doesn't make the bag taller
				dockButton("🗑️") { confirmTrash(m) }.accessibilityLabel("Destroy item in hand")
			}
			dockButton("↕ Sort") { m.sayAloud("/sort") }
			Button { takeOpen = true } label: { dockLabel("💰 Gold", on: takeOpen) }
				.popover(isPresented: $takeOpen) {
					VStack(alignment: .leading, spacing: 10) {	// (the header has no room for a Bank button)
						GoldTake(purse: st.gold, holding: st.citem != 0) { takeOpen = false }
						if st.bank != nil {
							SmallButton(label: "🏦 Bank: depots and accounts") { m.q(.bank, BankAction.depot.rawValue, 0); takeOpen = false }
						}
					}
						.environmentObject(m)
						.padding(12)	// docked only on an iPad held sideways, where this is a popover
				}
		}
		if !packFolded {
			// a few rows at a time, the rest a scroll away (no scrolling while a hold menu is open)
			ScrollView { backpack }
				.scrollDisabled(m.radial != nil)
				.frame(height: CGFloat(Self.dockRows) * (size + 4) - 4)
		}
	}

	/// The gear as steps down the map's top left edge: a row of 7 under its
	/// buttons, then weapons and rings (4), then the charms (2).
	private var gearDock: some View {
		let pad: CGFloat = 8, gap: CGFloat = 4
		return VStack(alignment: .leading, spacing: gap) {
			HStack(spacing: 4) {
				foldButton("🛡️ Gear", folded: $gearFolded)
				Spacer(minLength: 4)
				dockButton("⇄ Swap") { m.q(.gearswap) }
				dockButton("📖 Guide") { m.toggleSheet(.guide) }
			}
			.frame(width: Self.rowWidth(Self.gearRows[0].count) - 2 * pad)
			.padding(.bottom, 6 - gap)
			if !gearFolded {
				ForEach(Self.gearRows, id: \.self) { row in
					HStack(spacing: gap) { ForEach(row, id: \.self) { gearSlot($0) } }
				}
			}
		}
		.padding(pad)
		.background(GearSteps(rows: gearFolded ? [] : Self.gearRows.map { Self.rowWidth($0.count) }, slot: size).fill(Theme.chrome))
		.overlay(GearSteps(rows: gearFolded ? [] : Self.gearRows.map { Self.rowWidth($0.count) }, slot: size).stroke(Theme.line.opacity(0.55)))
	}

	@ViewBuilder private func gearSlot(_ n: Int) -> some View {
		if let s = Self.slots.first(where: { $0.slot == n }) { wornSlot(s) }
	}

	/// the docked gear, worn[] slots by row: head, neck, body, arms, belt, feet, cloak;
	/// main hand, off hand, rings; charms
	static let gearRows: [[Int]] = [[0, 1, 2, 3, 4, 6, 9], [8, 7, 11, 10], [5, 12]]
	/// a row of n docked slots, padding included
	static func rowWidth(_ n: Int) -> CGFloat { CGFloat(n) * dockSlot + CGFloat(n - 1) * 4 + 16 }

	/// a box's title; tapping it folds the box away (and back)
	private func foldButton(_ label: String, folded: Binding<Bool>) -> some View {
		Button { folded.wrappedValue.toggle() } label: {
			dockLabel(label + (folded.wrappedValue ? " ▸" : ""), on: !folded.wrappedValue)
		}
		.accessibilityLabel(folded.wrappedValue ? "Show \(label)" : "Fold away \(label)")
	}

	private func dockButton(_ label: String, _ act: @escaping () -> Void) -> some View {
		Button(action: act) { dockLabel(label, on: false) }
	}

	private func dockLabel(_ label: String, on: Bool) -> some View {
		Text(label).font(.system(size: 12, weight: .semibold)).lineLimit(1).fixedSize()
			.padding(.horizontal, 8).padding(.vertical, 5)
			.background(RoundedRectangle(cornerRadius: 7).fill(on ? Color(hex: 0x5b4d2a) : Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 7).stroke(on ? Theme.accent : Theme.line))
	}

	// MARK: panel

	private var sheetBody: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 4) {
				// one line if it fits, else the gold and silver to take go underneath
				ViewThatFits(in: .horizontal) {
					HStack(spacing: 6) {
						gold
						Spacer(minLength: 4)
						GoldTake(purse: st.gold, holding: st.citem != 0)
					}
					VStack(alignment: .leading, spacing: 6) {
						gold
						GoldTake(purse: st.gold, holding: st.citem != 0)
					}
				}
				if casinoShown {
					HStack(spacing: 6) {
						Text("🎟️ \(st.casino?.tokens.formatted() ?? "0")").font(.system(size: 14, weight: .semibold))
						Text("casino tokens").font(.system(size: 12)).foregroundColor(Theme.dim)
						Spacer(minLength: 4)
						SmallButton(label: "🎰 Casino") { m.toggleSheet(.casino) }
					}
					.padding(.top, 4)
				}
				if st.bank != nil {
					HStack(spacing: 6) {
						Text("Your characters' depots and money").font(.system(size: 12)).foregroundColor(Theme.dim)
						Spacer(minLength: 4)
						SmallButton(label: "🏦 Bank") { m.q(.bank, BankAction.depot.rawValue, 0) }	// works in a bank; a hint says so elsewhere
					}
					.padding(.top, 4)
				}
				HStack {
					SectionTitle(text: "Equipment")
					SmallButton(label: "📖 Guide") { m.toggleSheet(.guide) }
					SmallButton(label: "⇄ Swap set") { m.q(.gearswap) }
				}
				equipment
				HStack {
					SectionTitle(text: st.citem != 0 ? "Backpack — tap a slot to put down what you hold, hold to use it on an item" : "Backpack — tap to use, hold to look, keep holding to pick up")
					SmallButton(label: "↕ Sort") { m.sayAloud("/sort") }
				}
				backpack
				if st.citem != 0 {
					SmallButton(label: "🗑️ Destroy item in hand") { confirmTrash(m) }.padding(.top, 8)
				}
			}
		}
	}

	private var backpack: some View {
		LazyVGrid(columns: Array(repeating: GridItem(.fixed(size), spacing: 4), count: columns), spacing: 4) {
			ForEach(Array(st.inv.enumerated()), id: \.offset) { i, it in
				let sprite = it[safe: 0] ?? 0, full = sprite != 0, holding = st.citem != 0
				let act = { (a: ItemAction) in m.q(.inv, i, a.rawValue) }
				slot(sprite: sprite, stack: it[safe: 1] ?? 0, locked: (it[safe: 2] ?? 0) != 0)
					// tap: use it, or with something in hand put that here (swapping);
					// hold: the look card, then pick it up (in hand: use the held item on it)
					.itemPress(enabled: full || holding,
						   tap: { act(holding ? .take : .use) },
						   half: full ? { m.lookItem(sprite: sprite, source: .inv(i)) { act(.look) } } : nil,
						   full: full ? { act(holding ? .use : .take) } : nil)
			}
		}
	}

	/// the way to the Casino panel, always (with no tokens yet, it's where you buy them)
	private var casinoShown: Bool { st.casino != nil }

	private var gold: some View {
		Text("💰 \((st.gold / 100).formatted())G \(st.gold % 100)S").font(.system(size: 14, weight: .semibold)).fixedSize()
	}

	private var equipment: some View {
		VStack(spacing: 4) {
			ForEach(0..<4, id: \.self) { row in
				HStack(spacing: 4) {
					ForEach(0..<5, id: \.self) { col in
						if let s = Self.slots.first(where: { $0.row == row && $0.col == col }) {
							wornSlot(s)
						} else {
							Color.clear.frame(width: size, height: size)
						}
					}
				}
			}
		}
		.frame(maxWidth: .infinity)
	}

	private func wornSlot(_ s: (slot: Int, label: String, col: Int, row: Int)) -> some View {
		let it = st.worn[safe: s.slot] ?? [0, 0]
		let sprite = it[safe: 0] ?? 0, full = sprite != 0, holding = st.citem != 0
		let blocked = holding && (it[safe: 2] ?? 0) != 0	// the held item can't go here: nothing to do
		let act = { (a: ItemAction) in m.q(.worn, s.slot, a.rawValue) }
		return slot(sprite: sprite, stack: it[safe: 1] ?? 0, locked: false, label: s.label, blocked: blocked)
			// tap: use it, or wear what you hold (swapping); hold: the look card, then
			// take it off into your hand (in hand: use the held item on it)
			.itemPress(enabled: (full || holding) && !blocked,
				   tap: { act(holding ? .take : .use) },
				   half: full ? { m.lookItem(sprite: sprite, source: .worn(s.slot)) { act(.look) } } : nil,
				   full: full ? { act(holding ? .use : .take) } : nil)
	}

	private func slot(sprite: Int, stack: Int, locked: Bool, label: String? = nil, blocked: Bool = false) -> some View {
		ZStack(alignment: .bottomTrailing) {
			RoundedRectangle(cornerRadius: 7).fill(sprite != 0 ? Color(hex: 0x221f28) : Color(hex: 0x15131a))
			if sprite != 0 {
				SpriteView(nr: sprite, size: (size * 0.77).rounded()).frame(maxWidth: .infinity, maxHeight: .infinity)
			} else if let label {
				Text(label).font(.system(size: 9)).foregroundColor(Theme.dim).multilineTextAlignment(.center)
					.minimumScaleFactor(0.8).padding(2)
					.frame(maxWidth: .infinity, maxHeight: .infinity)
			}
			if stack > 1 {
				Text("\(stack)").font(.system(size: 10, weight: .bold)).padding(.horizontal, 3)
					.shadow(color: .black, radius: 1)
			}
		}
		.frame(width: size, height: size)
		.overlay {
			if blocked {	// the held item can't be equipped here
				Path { p in
					let i = size * 0.2, e = size - i
					p.move(to: CGPoint(x: i, y: i)); p.addLine(to: CGPoint(x: e, y: e))
					p.move(to: CGPoint(x: e, y: i)); p.addLine(to: CGPoint(x: i, y: e))
				}
				.stroke(Theme.bad.opacity(0.85), style: StrokeStyle(lineWidth: 3, lineCap: .round))
				.allowsHitTesting(false)
			}
		}
		.overlay(RoundedRectangle(cornerRadius: 7).stroke(locked ? Theme.bad.opacity(0.7) : Color(hex: 0x3a3426)))
		.contentShape(Rectangle())
	}
}

/// The docked gear box's outline: the header and first row full width, then
/// each further row as wide as its slots (`rows`: each row's width), stepping in
/// on the right. No rows: a plain box.
private struct GearSteps: Shape {
	var rows: [CGFloat]
	var slot: CGFloat
	var r: CGFloat = 10

	func path(in rect: CGRect) -> Path {
		guard rows.count > 1 else { return Path(roundedRect: rect, cornerRadius: r) }
		// where each row's part ends: header and first row (padding, header, spacing, row, half a gap), then a row each
		let top: CGFloat = 8 + 25 + 6 + slot + 2
		var ys = [top]
		for _ in 1..<rows.count { ys.append(ys.last! + slot + 4) }
		ys[ys.count - 1] = rect.height
		// clockwise from the top left: across, then down the right side step by step, back along the bottom
		var pts = [CGPoint(x: 0, y: 0), CGPoint(x: rows[0], y: 0)]
		for i in 0..<rows.count {
			pts.append(CGPoint(x: rows[i], y: ys[i]))
			if i + 1 < rows.count { pts.append(CGPoint(x: rows[i + 1], y: ys[i])) }
		}
		pts.append(CGPoint(x: 0, y: rect.height))
		var p = Path()
		let n = pts.count
		p.move(to: CGPoint(x: (pts[0].x + pts[1].x) / 2, y: 0))
		for i in 1...n {
			let a = pts[i % n], b = pts[(i + 1) % n]
			p.addArc(tangent1End: a, tangent2End: b, radius: r)
		}
		p.closeSubpath()
		return p
	}
}

// MARK: - waypoints

/// The game's waypoint window: every waypoint, with its picture, lit for the
/// ones found (listed first). Tap one to travel there; ⓘ says where it goes.
/// Opens by itself when a waypoint is used.
struct WaypointSheet: View {
	@EnvironmentObject var m: GameModel
	let list: [Waypoint]

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 6) {
				Text("\(list.filter(\.known).count) of \(list.count) found · tap to travel")
					.font(.system(size: 12)).foregroundColor(Theme.dim)
					.frame(maxWidth: .infinity, alignment: .leading)
				// the ones found first (Pentagram Quest ones are far down the game's list)
				ForEach(list.filter(\.known) + list.filter { !$0.known }) { w in
					// a plain tap, no hold: the rows fill the panel, and a long press
					// gesture on them kept the list from scrolling
					row(w).onTapGesture { travel(w) }
				}
			}
		}
	}

	private func row(_ w: Waypoint) -> some View {
		HStack(spacing: 10) {
			// the game's pictures are 70×33
			Group {
				if let img = Sprites.image(w.sprite) {
					Image(uiImage: img).interpolation(.none).resizable().scaledToFit()
				} else { Color.clear }
			}
			.frame(width: 84, height: 40)
			.clipShape(RoundedRectangle(cornerRadius: 5))
			.overlay(RoundedRectangle(cornerRadius: 5).stroke(Color(hex: 0x3a3426)))
			VStack(alignment: .leading, spacing: 2) {
				Text(w.known ? w.name : "Unknown Location")
					.font(.system(size: 14, weight: .semibold))
					.foregroundColor(w.known ? Theme.accent : Theme.dim)
				Text(w.known ? w.desc.trimmingCharacters(in: CharacterSet(charactersIn: "\"")) : "Not yet found")
					.font(.system(size: 12).italic()).foregroundColor(Theme.dim)
			}
			.lineLimit(1).minimumScaleFactor(0.8)
			Spacer(minLength: 0)
			if w.known {
				// "This will send you to ..." in the chat
				Button { m.q(.wps, w.nr, 1) } label: {
					Text("ⓘ").font(.system(size: 18)).foregroundColor(Theme.dim)
						.frame(width: 34, height: 34).contentShape(Rectangle())
				}
				.buttonStyle(.plain)
			}
		}
		.padding(6)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: w.known ? 0x1d1a22 : 0x15131a)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line.opacity(w.known ? 0.6 : 0.3)))
		.opacity(w.known ? 1 : 0.6)
		.contentShape(Rectangle())
	}

	private func travel(_ w: Waypoint) {
		guard w.known else {
			m.showHint("Find and use this waypoint in the world first")
			return
		}
		m.q(.wps, w.nr, 0)
		Haptics.tap()
	}
}


// MARK: - casino

/// The casino (Server/talk.c: casino_play ...): its games are played by talking to Yugi, the
/// dealer, and these buttons say the words (GameModel.casino); the table is read back from what
/// the dealer says in chat (mobile_ui.c put_casino). The move the odds favour is lit, with why.
struct CasinoSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	let c: Casino

	static let games: [(id: Int, name: String, rules: String)] = [
		(1, "🎲 High Roller", "Three dice. Guess if the next roll is higher or lower; each right guess grows the pot. Cash out when you like."),
		(2, "🐍 Snake Eyes", "Roll two dice and add them up; a 1 ends your turn with nothing, two 1s wipe your score. First to 100 wins 5×."),
		(3, "🃏 Blackjack", "Get closer to 21 than the dealer (who stands on 17). A win pays 3×, a blackjack 5×."),
	]
	static let die = ["", "⚀", "⚁", "⚂", "⚃", "⚄", "⚅"]
	static let felt = Color(hex: 0x1a2e21)

	private var cost: Int { c.cost > 0 ? c.cost : 10 }

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 8) {
				HStack {
					Text("🎟️ \(c.tokens.formatted())").font(.system(size: 15, weight: .semibold))
					Text("tokens").font(.system(size: 12)).foregroundColor(Theme.dim)
					Spacer()
					Text("A game: \(cost.formatted()) tokens").font(.system(size: 12)).foregroundColor(Theme.dim)
				}
				// top to bottom, nothing above the table changes size as a game goes on, so its buttons stay put
				let tableShown = c.live || c.result != 0
				if tableShown || !c.said.isEmpty {	// with a table: two lines kept for it, said or not
					Text(c.said.isEmpty ? " " : c.said).font(.system(size: 13))
						.lineLimit(2, reservesSpace: tableShown)
						.frame(maxWidth: .infinity, alignment: .leading)
						.padding(.horizontal, 10).padding(.vertical, 7)
						.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x1d1a22)))
						.overlay(RoundedRectangle(cornerRadius: 8).stroke(c.mood == 1 ? Theme.good : c.mood == 2 ? Theme.bad : Theme.line))
				}
				if tableShown { table }
				if !c.live { gameList }
				SectionTitle(text: "Buy tokens from Kaiba — 10G each")
				HStack(spacing: 6) {
					ForEach([[10, 50], [100, 51], [1000, 52]], id: \.self) { b in	// [tokens, ui_casino]
						SmallButton(label: "\(b[0].formatted()) · \((b[0] * 10).formatted())G", enabled: !c.busy && st.gold >= b[0] * 1000) { m.casino(b[1]) }
					}
				}
			}
		}
	}

	/// a move of this game: always there (so the buttons don't move), greyed out when the dealer isn't asking for it
	private func act(_ label: String, _ bit: Int, _ what: Int) -> some View {
		SmallButton(label: label, primary: c.live && c.tip == bit, enabled: c.live && c.acts & bit != 0 && !c.busy) { m.casino(what) }
	}

	private var table: some View {
		VStack(spacing: 8) {
			// the game's name, and Stop in the corner (there even when it can't be pressed)
			ZStack {
				Text(Self.games.first(where: { $0.id == c.game })?.name ?? " ").font(.custom("Georgia", size: 16)).foregroundColor(Theme.accent)
				HStack {
					Spacer()
					SmallButton(label: "Stop", enabled: c.live && !c.busy) { stop() }
				}
			}
			switch c.game {
			case 1: highRoller
			case 2: snakeEyes
			case 3: blackjack
			default: EmptyView()
			}
			// one slot, two lines kept: the tip, the dealer thinking, or how the game ended
			Group {
				if !c.live && c.result != 0 {
					Text(c.result == 1 ? "You won \(c.won.formatted()) tokens" : c.result == 3 ? "Your \(c.won.formatted()) tokens back" : "No win this time")
						.font(.system(size: 15, weight: .bold))
						.foregroundColor(c.result == 1 ? Theme.good : c.result == 2 ? Theme.bad : Theme.text)
				} else if c.live && !c.tipWhy.isEmpty {
					Text("💡 " + c.tipWhy).font(.system(size: 12)).foregroundColor(Theme.dim)
				} else {
					Text(c.busy ? "The dealer…" : " ").font(.system(size: 12)).foregroundColor(Theme.dim)
				}
			}
			.lineLimit(2).multilineTextAlignment(.center)
			.frame(height: 40)	// the same for each, so the table doesn't change size when a game ends
		}
		.frame(maxWidth: .infinity)
		.padding(12)
		.background(RoundedRectangle(cornerRadius: 12).fill(Self.felt))
		.overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.line))
	}

	private var highRoller: some View {
		VStack(spacing: 6) {
			HStack(spacing: 6) {
				if c.roll > 0 {
					Text(c.dice.map { Self.die[safe: $0] ?? "" }.joined()).font(.system(size: 40))
					Text("\(c.roll)").font(.system(size: 24, weight: .bold)).foregroundColor(Theme.accent)
				} else { Text("…").font(.system(size: 40)).foregroundColor(Theme.dim) }
			}
			Text(c.guess != 0 ? "You said \(c.guess == 1 ? "higher" : "lower") than \(c.prev)" : " ").font(.system(size: 12)).foregroundColor(Theme.dim)
			HStack(spacing: 4) {
				Text("Pot"); Text(c.pot.formatted()).bold().foregroundColor(Theme.accent)
				if c.mult > 0 { Text("· next win ×\(c.mult / 10).\(c.mult % 10)").foregroundColor(Theme.dim) }
			}
			.font(.system(size: 14))
			HStack(spacing: 6) {
				act("⬆ Higher", Casino.Act.high, 10)
				act("⬇ Lower", Casino.Act.low, 11)
				act("💰 Cash out", Casino.Act.payout, 12)
			}
		}
	}

	private func bar(_ label: String, _ v: Int) -> some View {
		HStack(spacing: 8) {
			Text(label).font(.system(size: 13)).foregroundColor(Theme.dim).frame(width: 50, alignment: .leading)
			GeometryReader { g in
				ZStack(alignment: .leading) {
					Capsule().fill(Color.black.opacity(0.4))
					Capsule().fill(Theme.accent).frame(width: g.size.width * CGFloat(min(100, v)) / 100)
				}
			}
			.frame(height: 8)
			Text("\(v)").font(.system(size: 13, weight: .semibold)).frame(width: 34, alignment: .trailing)
		}
	}

	private var snakeEyes: some View {
		VStack(spacing: 6) {
			bar("You", c.you)
			bar("Dealer", c.dealer)
			HStack(spacing: 10) {
				Text(c.mine[0] > 0 ? c.mine.map { Self.die[safe: $0] ?? "" }.joined() : " ").font(.system(size: 30))
				HStack(spacing: 4) { Text("This turn"); Text("\(c.turn)").bold().foregroundColor(Theme.accent) }.font(.system(size: 14))
			}
			let pairs = stride(from: 0, to: max(0, c.dealerRolls.count - 1), by: 2).map { (Self.die[safe: c.dealerRolls[$0]] ?? "") + (Self.die[safe: c.dealerRolls[$0 + 1]] ?? "") }
			Text(pairs.isEmpty ? " " : "Dealer rolled " + pairs.joined(separator: " · ")).font(.system(size: 12)).foregroundColor(Theme.dim).lineLimit(1)
			HStack(spacing: 6) {
				act("🎲 Roll", Casino.Act.roll, 20)
				act("✋ End turn", Casino.Act.end, 21)
			}
		}
	}

	private func hand(_ who: String, _ cards: [String], _ total: Int, mine: Bool) -> some View {
		HStack(spacing: 8) {
			Text(who).font(.system(size: 13)).foregroundColor(Theme.dim).frame(width: 46, alignment: .leading)
			if cards.isEmpty { Text("—").foregroundColor(Theme.dim).frame(height: 42) }
			HStack(spacing: 4) {
				ForEach(Array(cards.enumerated()), id: \.offset) { _, card in PlayingCard(rank: card) }
			}
			Spacer(minLength: 4)
			if total > 0 { Text("\(total)").font(.system(size: 18, weight: .bold)).foregroundColor(mine ? Theme.accent : Theme.text) }
		}
	}

	private var blackjack: some View {
		VStack(spacing: 8) {
			hand("Dealer", c.dealerCards, c.dealerTotal, mine: false)
			hand("You", c.yourCards, c.yourTotal, mine: true)
			HStack(spacing: 6) {
				act("Hit", Casino.Act.hit, 30)
				act("Stand", Casino.Act.stand, 31)
				act("Double down", Casino.Act.double, 32)
			}
		}
	}

	private var gameList: some View {
		VStack(alignment: .leading, spacing: 0) {
			SectionTitle(text: c.result != 0 ? "Play again" : "Games — stand by Yugi, the dealer")
			ForEach(Self.games, id: \.id) { g in
				HStack(spacing: 8) {
					VStack(alignment: .leading, spacing: 2) {
						Text(g.name).font(.system(size: 14, weight: .semibold))
						Text(g.rules).font(.system(size: 12)).foregroundColor(Theme.dim).fixedSize(horizontal: false, vertical: true)
					}
					Spacer(minLength: 4)
					SmallButton(label: "Play", primary: c.result != 0 && c.game == g.id, enabled: !c.busy && c.tokens >= cost) { m.casino(g.id) }
				}
				.padding(.vertical, 6)
				Divider().background(Theme.line.opacity(0.4))
			}
			if c.tokens < cost {
				Text("You need \(cost.formatted()) tokens a game (30 at a new moon, 40 at a full moon; the prizes grow with it).")
					.font(.system(size: 12)).foregroundColor(Theme.dim).padding(.top, 6)
			}
		}
	}

	private func stop() {
		m.menu = ContextMenu(title: "Stop this game? Your \(cost.formatted()) tokens are lost.", items: [
			MenuItem(icon: "✋", label: "Stop and lose them", danger: true) { m.casino(40) },
			MenuItem(icon: "↩︎", label: "Keep playing") {},
		])
	}
}

/// A card on the casino table: its rank ("" face down: the back)
private struct PlayingCard: View {
	let rank: String
	var body: some View {
		ZStack {
			if rank.isEmpty {
				RoundedRectangle(cornerRadius: 5).fill(Color(hex: 0x5b4d2a))
					.overlay(RoundedRectangle(cornerRadius: 5).stroke(Color(hex: 0xf2ead6), lineWidth: 2))
			} else {
				RoundedRectangle(cornerRadius: 5).fill(Color(hex: 0xf2ead6))
				Text(rank).font(.custom("Georgia", size: 17).bold())
					.foregroundColor("AJQK".contains(rank) ? Color(hex: 0x8a2020) : Color(hex: 0x1a1714))
			}
		}
		.frame(width: 30, height: 42)
		.shadow(color: .black.opacity(0.5), radius: 1.5, y: 1)
	}
}

// MARK: - notices

// MARK: - skill tree

/// The game's skill tree window, drawn as a tree: the middle, the three nodes
/// around it and three past each of those. Tap a node to read it, then
/// allocate it (with a point) or de-allocate it (for 1000G). The class tree
/// and the contract tree (when the character has one) are tabs.
struct SkillTreeSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	let tree: SkillTree
	@State private var picked: (which: Int, node: Int)?

	/// where the game window puts each node (engine.c sk_icon), the middle at (140, 140)
	static let spots: [CGPoint] = [
		CGPoint(x: 96, y: 165), CGPoint(x: 140, y: 89), CGPoint(x: 184, y: 165),
		CGPoint(x: 96, y: 216), CGPoint(x: 52, y: 190), CGPoint(x: 52, y: 140),
		CGPoint(x: 96, y: 64), CGPoint(x: 140, y: 38), CGPoint(x: 184, y: 64),
		CGPoint(x: 228, y: 140), CGPoint(x: 228, y: 190), CGPoint(x: 184, y: 216),
	]
	static let middle = CGPoint(x: 140, y: 140)
	// the part of the game window the nodes are in (their centers ± a node)
	static let box = CGRect(x: 26, y: 12, width: 228, height: 230)
	static let corrupt = Color(hex: 0xb58ae6)

	private var selected: Int? { picked?.which == tree.which ? picked?.node : nil }

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 10) {
				header
				GeometryReader { g in board(width: g.size.width).frame(width: g.size.width, height: g.size.height) }
					.aspectRatio(Self.box.width / Self.box.height, contentMode: .fit)
					.frame(maxWidth: 380)
					.frame(maxWidth: .infinity)
				details
			}
		}
	}

	private var header: some View {
		let both = st.treePoints[1] > 0 && st.treePoints[3] > 0
		return HStack(spacing: 6) {
			if both {
				tab("Class", 1, unspent: st.treePoints[0])
				tab("Contract", 2, unspent: st.treePoints[2])
			}
			Spacer(minLength: 0)
			(Text("Points ").foregroundColor(Theme.dim) + Text("\(tree.have)").bold().foregroundColor(tree.have > 0 ? Theme.accent : Theme.text)
			 + Text(" / \(tree.all)").foregroundColor(Theme.dim))
				.font(.system(size: 14))
		}
	}

	private func tab(_ label: String, _ which: Int, unspent: Int) -> some View {
		let on = tree.which == which
		return Button {
			if !on { m.q(.tree, which); Haptics.select() }
		} label: {
			HStack(spacing: 4) {
				Text(label)
				if unspent > 0 { Circle().fill(Theme.accent).frame(width: 6, height: 6) }
			}
			.font(.system(size: 13, weight: .semibold))
			.foregroundColor(on ? Theme.accent : Theme.dim)
			.padding(.horizontal, 12).padding(.vertical, 6)
			.background(RoundedRectangle(cornerRadius: 8).fill(on ? Color(hex: 0x2c2618) : Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(on ? Theme.accent : Theme.line))
		}
		.buttonStyle(.plain)
	}

	private func board(width: CGFloat) -> some View {
		let k = width / Self.box.width
		func at(_ p: CGPoint) -> CGPoint { CGPoint(x: (p.x - Self.box.minX) * k, y: (p.y - Self.box.minY) * k) }
		let size = 40 * k	// the game's nodes are about 50 apart
		return ZStack(alignment: .topLeading) {
			// the branches: lit where both ends are allocated, dashed where the next one can be
			Canvas { c, _ in
				for n in 0..<12 {
					let from = SkillTree.parent(n)
					let a = at(from < 0 ? Self.middle : Self.spots[from]), b = at(Self.spots[n])
					var p = Path(); p.move(to: a); p.addLine(to: b)
					if tree.learned(n) {
						c.stroke(p, with: .color(Theme.accent.opacity(0.35)), lineWidth: 7 * k)
						c.stroke(p, with: .color(Theme.accent), lineWidth: 2.5 * k)
					} else if tree.open(n) {
						c.stroke(p, with: .color(Theme.accent.opacity(0.7)), style: StrokeStyle(lineWidth: 1.5 * k, dash: [4 * k, 3 * k]))
					} else {
						c.stroke(p, with: .color(Theme.line.opacity(0.45)), lineWidth: 1.5 * k)
					}
				}
			}
			// the middle: the class's (or the contract's) picture
			ZStack {
				Circle().fill(Color(hex: 0x1d1a22))
				Circle().stroke(Theme.accent, lineWidth: 2)
				sprite(tree.center).padding(size * 0.12)
			}
			.frame(width: size * 1.1, height: size * 1.1)
			.position(at(Self.middle))
			ForEach(tree.nodes) { n in
				node(n, size: size)
					.position(at(Self.spots[n.id]))
			}
		}
	}

	private func node(_ n: SkillTree.Node, size: CGFloat) -> some View {
		let open = tree.open(n.id), ready = open && tree.have > 0, sel = selected == n.id
		let ring = n.learned ? (n.corrupted ? Self.corrupt : Theme.accent) : ready ? Theme.accent.opacity(0.8) : Theme.line.opacity(0.6)
		return ZStack {
			if n.learned {
				Circle().fill((n.corrupted ? Self.corrupt : Theme.accent).opacity(0.28)).blur(radius: size * 0.12)
			}
			Circle().fill(Color(hex: n.learned ? 0x2a2418 : 0x15131a))
			sprite(n.icon)
				.padding(size * 0.14)
				.saturation(n.learned || open ? 1 : 0)
				.opacity(n.learned ? 1 : open ? 0.8 : 0.4)
			if n.corrupted { sprite(7067).padding(size * 0.14) }
			Circle().stroke(ring, style: StrokeStyle(lineWidth: n.learned ? 2.5 : 1.5, dash: ready && !n.learned ? [4, 3] : []))
			if sel { Circle().stroke(Theme.text, lineWidth: 2).padding(-5) }
		}
		.frame(width: size, height: size)
		.contentShape(Circle().inset(by: -6))
		.onTapGesture {
			picked = (tree.which, n.id)
			Haptics.select()
		}
		.accessibilityLabel(n.name)
		.accessibilityAddTraits(.isButton)
	}

	@ViewBuilder private func sprite(_ nr: Int) -> some View {
		if let img = Sprites.image(nr) {
			Image(uiImage: img).interpolation(.none).resizable().scaledToFit()
		} else { Color.clear }
	}

	@ViewBuilder private var details: some View {
		if let i = selected, let n = tree.nodes[safe: i] {
			let parent = SkillTree.parent(i)
			let status: (String, Color) =
				n.learned ? (n.corrupted ? "Corrupted · allocated" : "Allocated", n.corrupted ? Self.corrupt : Theme.good)
				: !tree.open(i) ? ("Allocate \(tree.nodes[safe: parent]?.name ?? "the node before it") first", Theme.dim)
				: tree.have > 0 ? ("Ready to allocate", Theme.accent)
				: ("No points to spend", Theme.dim)
			VStack(alignment: .leading, spacing: 6) {
				HStack(spacing: 8) {
					sprite(n.icon).frame(width: 28, height: 28)
					VStack(alignment: .leading, spacing: 1) {
						Text(n.name.isEmpty ? "…" : n.name).font(.custom("Georgia", size: 16).weight(.semibold))
							.foregroundColor(n.corrupted ? Self.corrupt : Theme.accent)
						Text(status.0).font(.system(size: 12)).foregroundColor(status.1)
					}
				}
				if !n.desc.isEmpty {
					Text(n.desc).font(.system(size: 13)).foregroundColor(Theme.text).fixedSize(horizontal: false, vertical: true)
				}
				HStack(spacing: 8) {
					if n.learned {
						SmallButton(label: "De-allocate · 1000G", enabled: tree.removable(i) && st.gold > 100000) { deallocate(n) }
					} else {
						SmallButton(label: "Allocate", primary: true, enabled: tree.open(i) && tree.have > 0) {
							m.q(.treeDo, i, TreeAction.allocate.rawValue)
							Haptics.tap(.medium)
						}
					}
					// a corruptor in hand changes the node it's used on (Server do_treeupdate)
					if tree.which == 1 && st.citem != 0 {
						SmallButton(label: "Use held item") { m.q(.treeDo, i, TreeAction.allocate.rawValue); Haptics.tap() }
					}
				}
				if n.learned && !tree.removable(i) {
					Text("De-allocate the nodes past it first").font(.system(size: 11)).foregroundColor(Theme.dim)
				}
			}
			.padding(10)
			.frame(maxWidth: .infinity, alignment: .leading)
			.background(RoundedRectangle(cornerRadius: 10).fill(Color(hex: 0x1d1a22)))
			.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.6)))
		} else {
			Text(tree.have > 0 ? "Tap a node to read it. Dashed rings can be allocated now." : "Tap a node to read it.")
				.font(.system(size: 12)).foregroundColor(Theme.dim)
				.frame(maxWidth: .infinity, alignment: .center)
		}
	}

	private func deallocate(_ n: SkillTree.Node) {
		m.menu = ContextMenu(title: "De-allocate \(n.name) for 1000G?", items: [
			MenuItem(icon: "↺", label: "De-allocate", danger: true) { m.q(.treeDo, n.id, TreeAction.deallocate.rawValue) },
			MenuItem(icon: "↩︎", label: "Keep it") {},
		])
	}
}

/// The game's notice window: the message of the day, the new player notice
/// (with its offer of the tutorial), the tutorials (three pages with a
/// picture each) and books (three pages). Opens by itself.
struct NoteSheet: View {
	@EnvironmentObject var m: GameModel
	let n: NoteInfo

	var body: some View {
		VStack(spacing: 8) {
			ScrollView {
				VStack(alignment: .leading, spacing: 8) {
					if n.kind == .tutorial {
						if let img = Sprites.image(n.image) {
							Image(uiImage: img).interpolation(.none).resizable().scaledToFit()
								.frame(maxWidth: .infinity)
								.clipShape(RoundedRectangle(cornerRadius: 8))
								.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x3a3426)))
						}
						Text(paragraphs).font(.system(size: 15)).fixedSize(horizontal: false, vertical: true)
					} else {
						// the game wraps these to its window: keep its lines and colors, like the chat
						VStack(alignment: .leading, spacing: 1) {
							ForEach(Array(n.lines.enumerated()), id: \.offset) { _, l in
								Text(l.text.isEmpty ? " " : l.text).foregroundColor(Theme.logColor(l.font))
									.frame(maxWidth: .infinity, alignment: .leading)
							}
						}
						.font(.system(size: 13, design: .monospaced))
						.textSelection(.enabled)
					}
				}
				.frame(maxWidth: .infinity, alignment: .leading)
			}
			.id("\(n.kind)\(n.nr)-\(n.page)")	// a new page starts at the top
			buttons
		}
	}

	// the tutorial's short lines as paragraphs (blank lines separate them)
	private var paragraphs: String {
		var out: [String] = [], cur: [String] = []
		for l in n.lines {
			let t = l.text.trimmingCharacters(in: .whitespaces)
			if t.isEmpty { if !cur.isEmpty { out.append(cur.joined(separator: " ")); cur = [] } }
			else { cur.append(t) }
		}
		if !cur.isEmpty { out.append(cur.joined(separator: " ")) }
		return out.joined(separator: "\n\n")
	}

	private func press(_ b: NoteButton) {
		m.q(.note, b.rawValue)
		Haptics.tap()
	}

	@ViewBuilder private var buttons: some View {
		switch n.kind {
		case .motd:
			HStack { Spacer(); SmallButton(label: "OK", primary: true) { press(.ok) } }
		case .newPlayer:
			VStack(alignment: .leading, spacing: 6) {
				HStack(spacing: 8) {
					SmallButton(label: "📖 Tutorial", primary: true) { press(.tutorial) }
					Spacer()
					SmallButton(label: "Skip tutorials") { press(.ok) }
				}
				Text("The tutorials describe the computer version's mouse controls. On touch: tap the ground to walk, and hold anything (the ground, someone, an item) for its choices.")
					.font(.system(size: 11)).foregroundColor(Theme.dim)
			}
		case .tutorial, .book:
			let last = n.page >= n.pages
			HStack(spacing: 8) {
				SmallButton(label: "‹ Back", enabled: n.page > 1) { press(.previous) }
				Spacer()
				Text("\(n.page) / \(n.pages)").font(.system(size: 12)).foregroundColor(Theme.dim)
				Spacer()
				if last {
					SmallButton(label: n.kind == .tutorial ? "Done" : "Close", primary: true) { press(.close) }
				} else {
					SmallButton(label: "Next ›", primary: true) { press(.next) }
				}
			}
		}
	}
}

// MARK: - shop, grave, depot

/// The game's shop window, natively: a merchant (buy, sell), a grave (take),
/// or the depot (take, put away; eight pages). Opens by itself when the game
/// opens the window and closes with it.
struct ShopSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	let sh: ShopInfo
	@State private var pickOn = false		// ticking items for a bulk sale
	@State private var picks: [Int: Int] = [:]	// the ticked backpack slots, and the sprite each held then

	private var size: CGFloat { min(52, max(36, ((m.sheetWidth - 20 - 4 * 4) / 5).rounded(.down))) }
	private var columns: Int { max(5, Int((m.sheetWidth - 20 + 4) / (size + 4))) }
	private var grid: [GridItem] { Array(repeating: GridItem(.fixed(size), spacing: 4), count: columns) }

	// the bulk sale: Stronghold points too (the Tactician takes his wares back); the other points shops buy nothing
	private var canBulk: Bool { sh.kind == .shop && sh.cur <= 1 }
	private var selling: Bool { sh.kind == .shop && st.bulkSell.on }
	private var picking: Bool { pickOn && canBulk && !selling && st.citem == 0 }
	/// the ticked slots that still hold what was ticked
	private var picked: [Int] { picks.filter { (st.inv[safe: $0.key]?[safe: 0] ?? 0) == $0.value }.map { $0.key } }

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 6) {
				header
				switch sh.kind {
				case .depot:
					if let b = st.bank { BankView(st: st, b: b) }
					depot
				case .shop, .loot: wares
				case .smith: EmptyView()	// SmithSheet
				}
				if sh.kind != .loot { backpack }
			}
		}
		.onChange(of: sh.name) { _ in pickOn = false; picks = [:] }	// another shop
	}

	// who you're dealing with, and what you can spend
	private var header: some View {
		HStack(spacing: 10) {
			if sh.sprite != 0 {
				SpriteView(nr: sh.sprite, size: 40)
					.frame(width: 46, height: 46)
					.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x15131a)))
					.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x3a3426)))
			}
			VStack(alignment: .leading, spacing: 2) {
				switch sh.kind {
				case .shop:
					Text("Your " + ["money", "Stronghold points", "tokens", "contract points", "unspent exp"][min(max(sh.cur, 0), 4)])
						.font(.system(size: 11)).foregroundColor(Theme.dim)
					Text((sh.cur == 0 ? "💰 " : "") + sh.price(sh.have)).font(.system(size: 14, weight: .semibold))
				case .loot:
					Text(sh.items.contains { ($0[safe: 0] ?? 0) != 0 } ? "Tap to take · hold to look" : "Nothing left to take")
						.font(.system(size: 13)).foregroundColor(Theme.dim)
				case .depot:
					Text("\(sh.pages.reduce(0, +)) items stored").font(.system(size: 13)).foregroundColor(Theme.dim)
				case .smith:
					EmptyView()
				}
			}
			Spacer(minLength: 0)
			if sh.kind == .depot, let b = st.bank, b.account != nil {
				SmallButton(label: "↕ Sort") {
					m.q(.bank, BankAction.sort.rawValue, b.cur)
					m.showHint("↕ Depot sorted, each page by itself")
				}
			}
		}
	}

	// MARK: shop and grave

	private var wares: some View {
		let list = sh.items.enumerated().filter { ($0.element[safe: 0] ?? 0) != 0 }
		return VStack(alignment: .leading, spacing: 6) {
			if sh.kind == .shop && st.citem != 0 && !selling {
				sellHeld
			}
			SectionTitle(text: sh.kind == .loot ? "Loot" : "For sale — tap to buy, hold to look")
			if list.isEmpty {
				Text(sh.kind == .loot ? "Empty." : "Nothing for sale.").font(.system(size: 13)).foregroundColor(Theme.dim)
			} else {
				LazyVGrid(columns: grid, spacing: 6) {
					ForEach(list, id: \.offset) { i, it in
						let pr = it[safe: 1] ?? 0
						VStack(spacing: 1) {
							ItemTile(sprite: it[safe: 0] ?? 0, size: size, flags: it[safe: 2] ?? 0, catalyst: it[safe: 3] ?? 0)
							if sh.kind == .shop && pr > 0 {
								Text(sh.price(pr, short: true)).font(.system(size: 9, weight: .semibold))
									.foregroundColor(pr <= sh.have ? Theme.accent : Theme.bad)
									.lineLimit(1).minimumScaleFactor(0.6)
									.frame(width: size)
							}
						}
						// tap: buy / take; hold: the look card (Buy ten on it)
						.itemPress(tap: { take(i) },
							   half: { m.lookItem(sprite: it[safe: 0] ?? 0, source: .ware(i)) { m.q(.shop, i, ShopAction.look.rawValue) } })
					}
				}
			}
		}
	}

	// holding something in a shop: what the shop pays for it
	private var sellHeld: some View {
		HStack(spacing: 8) {
			SpriteView(nr: st.citem, size: 30)
			if sh.sell > 0 {
				Text("Sell for ") + Text(sh.price(sh.sell)).bold().foregroundColor(Theme.accent)
			} else {
				Text("The shop won't pay for this").foregroundColor(Theme.dim)
			}
			Spacer(minLength: 4)
			SmallButton(label: "💰 Sell", primary: true, enabled: sh.sell > 0) {
				m.q(.shop, 0, ShopAction.take.rawValue)	// a click on the shop with something in hand sells it
				Haptics.tap()
			}
		}
		.font(.system(size: 13))
		.padding(8)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x1d1a22)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line.opacity(0.6)))
	}

	private func take(_ i: Int) {
		if selling {
			m.showHint("Selling: wait until it's done, or stop it")
			return
		}
		if sh.kind == .shop && st.citem != 0 {
			m.showHint("Sell or put away what you hold first")
			return
		}
		m.q(.shop, i, ShopAction.take.rawValue)
	}

	// MARK: depot

	private var depot: some View {
		VStack(alignment: .leading, spacing: 6) {
			SectionTitle(text: "Depot" + (st.bank?.account.map { " — \($0.name)" } ?? ""))
			// pages 1-8, with how many items each holds
			LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 4), spacing: 4) {
				ForEach(0..<8, id: \.self) { p in
					let on = p == sh.page
					Button { m.q(.depotPage, p) } label: {
						VStack(spacing: 0) {
							Text("Page \(p + 1)").font(.system(size: 12, weight: on ? .semibold : .regular))
							Text("\(sh.pages[safe: p] ?? 0)/64").font(.system(size: 9)).foregroundColor(on ? Theme.text : Theme.dim)
						}
						.frame(maxWidth: .infinity).padding(.vertical, 4)
						.background(RoundedRectangle(cornerRadius: 7).fill(on ? Color(hex: 0x5b4d2a) : Theme.button))
						.overlay(RoundedRectangle(cornerRadius: 7).stroke(on ? Theme.accent : Theme.line))
					}
				}
			}
			SectionTitle(text: st.citem != 0 ? "Tap a slot to put away what you hold" : "Tap to take · hold to look")
			LazyVGrid(columns: grid, spacing: 4) {
				ForEach(Array(sh.items.enumerated()), id: \.offset) { i, it in
					let full = (it[safe: 0] ?? 0) != 0
					ItemTile(sprite: it[safe: 0] ?? 0, size: size, stack: it[safe: 1] ?? 0, flags: it[safe: 2] ?? 0,
						 catalyst: it[safe: 3] ?? 0)
						// tap: take it, or put away what you hold; hold: the look card
						.itemPress(enabled: full || st.citem != 0,
							   tap: { m.q(.depot, i, 0) },
							   half: full ? { m.lookItem(sprite: it[safe: 0] ?? 0, source: .depot(i)) { m.q(.depot, i, 1) } } : nil)
				}
			}
		}
	}

	// MARK: your backpack: sell / put away

	private var backpack: some View {
		VStack(alignment: .leading, spacing: 4) {
			HStack(spacing: 8) {
				SectionTitle(text: selling ? "Backpack"
					     : picking ? "Backpack — tap what you want to sell, hold to look"
					     : st.citem != 0 ? "Backpack — tap a slot to put down what you hold"
					     : sh.kind == .depot ? "Backpack — tap to put away, hold to look" : "Backpack — tap to see the price, hold to look (sell from there)")
				if canBulk && !selling {
					SmallButton(label: "✓", primary: picking) {
						if !picking && st.citem != 0 { m.showHint("Put away what you hold first"); return }
						pickOn = !picking; picks = [:]
						Haptics.tap()
					}
					.accessibilityLabel("Select items to sell")
				}
			}
			if selling || picking { bulkBar }
			LazyVGrid(columns: grid, spacing: 4) {
				ForEach(Array(st.inv.enumerated()), id: \.offset) { i, it in
					let sprite = it[safe: 0] ?? 0, full = sprite != 0, holding = st.citem != 0
					ItemTile(sprite: sprite, size: size, stack: it[safe: 1] ?? 0, locked: (it[safe: 2] ?? 0) != 0)
						.overlay { if picking && full && picks[i] == sprite { tick } }
						// hold: the look card (Sell / Store on it), then pick it up (in hand: use the held item on it)
						.itemPress(enabled: (full || holding) && !selling,
							   tap: {
								if picking { picks[i] = picks[i] == sprite ? nil : sprite; Haptics.tap() }
								else if holding { m.q(.inv, i, ItemAction.take.rawValue) }	// put it (back) here
								else if sh.kind == .depot { m.q(.qshop, i) }	// straight into the depot
								else { m.q(.inv, i, ItemAction.take.rawValue) }	// in hand: the shop names its price
							   },
							   half: full ? { m.lookItem(sprite: sprite, source: .shopInv(i)) { m.q(.inv, i, ItemAction.look.rawValue) } } : nil,
							   full: full && !picking ? { m.q(.inv, i, (holding ? ItemAction.use : .take).rawValue) } : nil)
				}
			}
		}
	}

	// a ticked item
	private var tick: some View {
		ZStack(alignment: .topTrailing) {
			RoundedRectangle(cornerRadius: 7).fill(Theme.accent.opacity(0.18))
			RoundedRectangle(cornerRadius: 7).stroke(Theme.accent, lineWidth: 2)
			Text("✓").font(.system(size: 11, weight: .bold)).foregroundColor(.black)
				.frame(width: 16, height: 16).background(Circle().fill(Theme.accent)).padding(2)
		}
		.allowsHitTesting(false)
	}

	// how many are ticked and Sell; while it sells, how far it is and Stop
	private var bulkBar: some View {
		let list = picked
		return HStack(spacing: 8) {
			if selling {
				Text("Selling \(min(st.bulkSell.done + 1, st.bulkSell.total)) of \(st.bulkSell.total)…")
				Spacer(minLength: 4)
				SmallButton(label: "⏹ Stop") { m.q(.bulkSell, 0, 0) }
			} else {
				Text("\(list.count) selected").foregroundColor(list.isEmpty ? Theme.dim : Theme.text)
				Spacer(minLength: 4)
				SmallButton(label: "💰 Sell", primary: true, enabled: !list.isEmpty) {
					// one bit a slot: 0-29 and 30-59
					m.q(.bulkSell, list.filter { $0 < 30 }.reduce(0) { $0 | 1 << $1 },
					    list.filter { $0 >= 30 }.reduce(0) { $0 | 1 << ($1 - 30) })
					pickOn = false; picks = [:]
					Haptics.tap()
				}
			}
		}
		.font(.system(size: 13))
		.padding(8)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x1d1a22)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line.opacity(0.6)))
	}
}

// MARK: - bank

/// Above the depot (mobile_ui.c bank_do): your characters, tap one to open its depot, and the
/// open one's account: deposit from and withdraw to the money you carry.
struct BankView: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	let b: Bank
	@State private var g = 0
	@State private var s = 0
	@FocusState private var typing: Bool

	private var amount: Int { g * 100 + s }
	private var ready: Bool { !b.busy && b.going < 0 }

	var body: some View {
		VStack(alignment: .leading, spacing: 6) {
			HStack(spacing: 8) {
				SectionTitle(text: "Characters")
				SmallButton(label: "↻", enabled: !b.loading) { m.q(.bank, BankAction.refresh.rawValue) }
					.accessibilityLabel("Read the characters and balances again")
			}
			ScrollView(.horizontal, showsIndicators: false) {
				HStack(spacing: 5) {
					ForEach(Array(b.accounts.enumerated()), id: \.offset) { i, a in chip(i, a) }
				}
				.padding(.vertical, 1)
			}
			if let a = b.account {
				if a.oneWay {
					Text("⚠️ \(a.name) is out of your season: what you put here can't be taken back.")
						.font(.system(size: 12)).foregroundColor(Color(hex: 0xffae5c))
				}
				money(a)
			}
		}
	}

	private func chip(_ i: Int, _ a: Bank.Account) -> some View {
		let on = i == b.cur, going = i == b.going
		return Button { m.q(.bank, BankAction.depot.rawValue, i); Haptics.tap() } label: {
			VStack(alignment: .leading, spacing: 1) {
				Text(a.name + (i == 0 ? " (you)" : "")).font(.system(size: 13, weight: .semibold))
				Text(a.balance >= 0 ? "💰 " + Bank.coins(a.balance) : b.loading ? "…" : "Balance not known")
					.font(.system(size: 10).monospacedDigit()).foregroundColor(on ? Theme.text : Theme.dim)
			}
			.lineLimit(1)
			.padding(.horizontal, 10).padding(.vertical, 6)
			.background(RoundedRectangle(cornerRadius: 8).fill(on ? Color(hex: 0x5b4d2a) : Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(on || going ? Theme.accent : Theme.line))
			.opacity(going ? 0.7 : 1)
		}
	}

	private func money(_ a: Bank.Account) -> some View {
		VStack(alignment: .leading, spacing: 8) {
			HStack(alignment: .top) {
				VStack(alignment: .leading, spacing: 1) {
					Text("\(a.name)'s account").font(.system(size: 11)).foregroundColor(Theme.dim)
					Text(a.balance >= 0 ? Bank.coins(a.balance) : "…").font(.system(size: 15, weight: .semibold).monospacedDigit())
				}
				Spacer(minLength: 6)
				VStack(alignment: .trailing, spacing: 1) {
					Text("With you").font(.system(size: 11)).foregroundColor(Theme.dim)
					Text(Bank.coins(st.gold)).font(.system(size: 15, weight: .semibold).monospacedDigit())
				}
			}
			HStack(spacing: 6) {
				field($g, digits: 7, label: "Gold to move")
				Text("G").font(.system(size: 13, weight: .semibold)).foregroundColor(Theme.dim)
				field($s, digits: 9, label: "Silver to move")
				Text("S").font(.system(size: 13, weight: .semibold)).foregroundColor(Theme.dim)
			}
			LazyVGrid(columns: [GridItem(.flexible(), spacing: 6), GridItem(.flexible())], spacing: 6) {
				button("⬇ Deposit", .deposit, amount, amount <= st.gold)
				button("⬆ Withdraw", .withdraw, amount, a.balance < 0 || amount <= a.balance)
				button("Deposit all", .deposit, st.gold, true)
				button("Withdraw all", .withdraw, max(0, a.balance), true)
			}
		}
		.padding(8)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x1d1a22)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line.opacity(0.6)))
	}

	private func button(_ label: String, _ what: BankAction, _ v: Int, _ ok: Bool) -> some View {
		let enabled = ready && ok && v > 0
		return Button {
			m.q(.bank, what.rawValue, b.cur, v)
			g = 0; s = 0; typing = false
			Haptics.tap()
		} label: {
			Text(label).font(.system(size: 13, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.8)
				.frame(maxWidth: .infinity).padding(.vertical, 7)
				.background(RoundedRectangle(cornerRadius: 8).fill(Theme.button))
				.overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.line))
		}
		.disabled(!enabled)
		.opacity(enabled ? 1 : 0.45)
	}

	private func field(_ value: Binding<Int>, digits: Int, label: String) -> some View {
		TextField("0", text: Binding(get: { value.wrappedValue > 0 ? "\(value.wrappedValue)" : "" },
					     set: { value.wrappedValue = Int($0.filter(\.isNumber).prefix(digits)) ?? 0 }))
			.focused($typing)
			.keyboardType(.numberPad).multilineTextAlignment(.trailing)
			.font(.system(size: 14).monospacedDigit()).foregroundColor(Theme.text)
			.frame(maxWidth: .infinity)
			.padding(.horizontal, 6).padding(.vertical, 6)
			.background(RoundedRectangle(cornerRadius: 7).fill(Theme.field))
			.overlay(RoundedRectangle(cornerRadius: 7).stroke(Theme.line))
			.accessibilityLabel(label)
	}
}

// MARK: - blacksmith

/// What the blacksmith's buttons do and how it all works (the same words in Sheets.kt and web/mobile-ui.js)
enum Smith {
	/// the slots (Server do_blacksmith): the item, the stones, the claystone's look-alike, the result
	static let slotNames = ["Item", "Stones", "Look", "Result"]

	/// the buttons for these stones: [button number (A_SMITH 4-6), label, what it does]
	static func buttons(stone: Int, armor: Bool) -> [(nr: Int, label: String, effect: String)] {
		switch stone {
		case 1:
			return armor
				? [(4, "Smooth", "+2 Parry, −1 Armor"), (5, "Polish", "+1 Parry"), (6, "Thicken", "+2 Armor, −1 Parry")]
				: [(4, "Grind", "+2 Hit, −1 Weapon"), (5, "Hone", "+1 Hit"), (6, "Sharpen", "+2 Weapon, −1 Hit")]
		case 2: return [(5, "Transform", "takes on the look-alike's appearance")]
		case 3: return [(5, "Upgrade", "to the next tier")]
		case 4: return [(5, "Improve", "into a better version")]
		default: return [(5, "Smith", "add smithing stones first")]
		}
	}

	/// what to do next, from what's on the anvil
	static func next(_ sh: ShopInfo) -> String {
		func has(_ n: Int) -> Bool { (sh.slots[safe: n]?[safe: 0] ?? 0) != 0 }
		if has(3) { return "Done! Tap the result to put it back in your backpack." }
		if !has(0) { return "Tap the weapon or armor you want worked on in your backpack below." }
		if sh.stone == 0 { return "Now tap a stack of smithing stones in your backpack." }
		if sh.stone == 2 && !has(2) { return "Now tap an item of the same type that has the look you want." }
		return "Ready: choose what the blacksmith should do."
	}

	static let intro = "The blacksmith improves your weapons and armor with smithing stones, which you find on your travels."
	static let steps = [
		"Tap the item to work on in your backpack: it goes on the anvil (Item).",
		"Tap a stack of smithing stones: they go in the Stones slot.",
		"Press a button. The finished item comes out on the right (Result): tap it to take it back.",
	]
	static let stones: [(name: String, sprite: Int, text: String)] = [
		("Whetstone", 17356, "Weapons, shields, helmets and body armor, once per item. Hone or Polish: +1 Hit or Parry. Grind or Smooth: +2 Hit or Parry for −1 Weapon or Armor Value. Sharpen or Thicken: +2 Weapon or Armor Value for −1 Hit or Parry."),
		("Claystone", 17357, "Changes how an item looks. Add a second item of the same type with the look you want (Look); it is used up."),
		("Magestone", 17358, "Upgrades a magic weapon or armor to its next tier: steel, gold, emerald, crystal and on."),
		("Gradestone", 17359, "Improves certain weapons, shields and books. Items with a soulstone, enchantment or other changes can't be improved."),
	]
	static let footer = "An item takes 1 to 10 stones depending on how strong it is; if you don't have enough, the blacksmith says how many it needs. Tap an item on the anvil to take it back. Anything you leave stays with the blacksmith until you come back for it."
}

/// The blacksmith, natively: the anvil (item, stones, the claystone's look-alike,
/// the result), the buttons the stones allow, your backpack (tap an item to hand
/// it over) and how it all works.
struct SmithSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	let sh: ShopInfo
	@AppStorage("smithHelpOpen") private var helpOpen = true

	private var size: CGFloat { min(52, max(36, ((m.sheetWidth - 20 - 4 * 4) / 5).rounded(.down))) }
	private var columns: Int { max(5, Int((m.sheetWidth - 20 + 4) / (size + 4))) }
	private var grid: [GridItem] { Array(repeating: GridItem(.fixed(size), spacing: 4), count: columns) }

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 8) {
				anvil
				Text(Smith.next(sh)).font(.system(size: 13)).foregroundColor(Theme.accent)
					.fixedSize(horizontal: false, vertical: true)
				buttons
				help
				backpack
			}
		}
	}

	private func has(_ n: Int) -> Bool { (sh.slots[safe: n]?[safe: 0] ?? 0) != 0 }

	// MARK: the anvil

	private var anvil: some View {
		HStack(alignment: .center, spacing: 10) {
			slot(0)
			VStack(spacing: 6) {
				slot(1)
				if sh.stone == 2 { slot(2) }	// a claystone: the item whose look it takes
			}
			Text("→").font(.system(size: 22)).foregroundColor(Theme.dim)
			slot(3)
		}
		.frame(maxWidth: .infinity)
		.padding(10)
		.background(RoundedRectangle(cornerRadius: 10).fill(Color(hex: 0x1d1a22)))
		.overlay(RoundedRectangle(cornerRadius: 10).stroke(Theme.line.opacity(0.6)))
	}

	private func slot(_ n: Int) -> some View {
		let it = sh.slots[safe: n] ?? [], sprite = it[safe: 0] ?? 0, holding = st.citem != 0
		return VStack(spacing: 2) {
			ItemTile(sprite: sprite, size: 54, stack: it[safe: 1] ?? 0, flags: it[safe: 2] ?? 0)
				.frame(width: 54, height: 54)
				.overlay(RoundedRectangle(cornerRadius: 7).stroke(n == 3 && sprite != 0 ? Theme.good : Theme.line.opacity(0.5)))
				// tap: put down what you hold, else take it back; hold: the look card
				.itemPress(enabled: sprite != 0 || (holding && n != 3),
					   tap: {
						if holding && n != 3 { m.q(.smith, n, SmithAction.put.rawValue) }
						else { m.q(.smith, n, SmithAction.takeBack.rawValue) }
						Haptics.tap()
					   },
					   half: sprite != 0 ? { m.lookItem(sprite: sprite, source: .smith(n)) { m.q(.smith, n, SmithAction.look.rawValue) } } : nil)
			Text(Smith.slotNames[n]).font(.system(size: 10)).foregroundColor(Theme.dim)
		}
	}

	// MARK: the buttons

	private var buttons: some View {
		let list = Smith.buttons(stone: sh.stone, armor: sh.armor)
		let ready = has(0) && sh.stone != 0 && (sh.stone != 2 || has(2))
		return HStack(spacing: 6) {
			ForEach(Array(list.enumerated()), id: \.offset) { _, b in
				Button {
					m.q(.smith, b.nr, SmithAction.put.rawValue)
					Haptics.tap(.medium)
				} label: {
					VStack(spacing: 2) {
						Text("🔨 " + b.label).font(.system(size: 13, weight: .semibold))
						Text(b.effect).font(.system(size: 10)).foregroundColor(Theme.dim)
							.multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
					}
					.frame(maxWidth: .infinity).padding(.vertical, 6).padding(.horizontal, 4)
					.background(RoundedRectangle(cornerRadius: 8).fill(ready && b.nr == 5 ? Color(hex: 0x5b4d2a) : Theme.button))
					.overlay(RoundedRectangle(cornerRadius: 8).stroke(ready ? Theme.accent : Theme.line))
				}
				.disabled(!ready)
				.opacity(ready ? 1 : 0.5)
			}
		}
	}

	// MARK: how it works

	private var help: some View {
		VStack(alignment: .leading, spacing: 6) {
			Button { withAnimation(.easeOut(duration: 0.15)) { helpOpen.toggle() } } label: {
				HStack {
					Text("How the blacksmith works").font(.system(size: 13, weight: .semibold)).foregroundColor(Theme.text)
					Spacer()
					Text(helpOpen ? "▴" : "▾").foregroundColor(Theme.dim)
				}
			}
			if helpOpen {
				Text(Smith.intro)
				ForEach(Array(Smith.steps.enumerated()), id: \.offset) { i, t in
					HStack(alignment: .top, spacing: 6) {
						Text("\(i + 1).").foregroundColor(Theme.accent)
						Text(t)
					}
				}
				ForEach(Array(Smith.stones.enumerated()), id: \.offset) { _, s in
					HStack(alignment: .top, spacing: 6) {
						SpriteView(nr: s.sprite, size: 24).frame(width: 26, height: 26)
						(Text(s.name).bold().foregroundColor(Theme.accent) + Text(": " + s.text))
					}
				}
				Text(Smith.footer).foregroundColor(Theme.dim)
			}
		}
		.font(.system(size: 12))
		.foregroundColor(Theme.text)
		.fixedSize(horizontal: false, vertical: true)
		.padding(8)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x15131a)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line.opacity(0.4)))
	}

	// MARK: your backpack: hand items over

	private var backpack: some View {
		VStack(alignment: .leading, spacing: 4) {
			SectionTitle(text: st.citem != 0 ? "Backpack — tap a slot to put down what you hold" : "Backpack — tap to hand to the smith, hold to look")
			LazyVGrid(columns: grid, spacing: 4) {
				ForEach(Array(st.inv.enumerated()), id: \.offset) { i, it in
					let sprite = it[safe: 0] ?? 0, full = sprite != 0, holding = st.citem != 0
					ItemTile(sprite: sprite, size: size, stack: it[safe: 1] ?? 0, locked: (it[safe: 2] ?? 0) != 0)
						.itemPress(enabled: full || holding,
							   tap: {
								if holding { m.q(.inv, i, ItemAction.take.rawValue) }	// put it (back) here
								else { m.q(.smithPut, i); Haptics.tap() }	// onto the anvil
							   },
							   half: full ? { m.lookItem(sprite: sprite, source: .shopInv(i)) { m.q(.inv, i, ItemAction.look.rawValue) } } : nil)
				}
			}
		}
	}
}

/// An item slot: the sprite, the game's soulstone / enchanted / corrupted marks,
/// a catalyst's number and the stack size.
struct ItemTile: View {
	let sprite: Int
	let size: CGFloat
	var stack = 0
	var flags = 0	// 1 soulstone, 2 enchanted, 4 corrupted
	var catalyst = 0
	var locked = false

	var body: some View {
		let s = (size * 0.77).rounded()
		ZStack(alignment: .bottomTrailing) {
			RoundedRectangle(cornerRadius: 7).fill(sprite != 0 ? Color(hex: 0x221f28) : Color(hex: 0x15131a))
			if sprite != 0 {
				ZStack {
					SpriteView(nr: sprite, size: s)
					if flags & 1 != 0 { SpriteView(nr: 4496, size: s) }
					if flags & 2 != 0 { SpriteView(nr: 4497, size: s) }
					if flags & 4 != 0 { SpriteView(nr: 6881, size: s) }
					if catalyst != 0 && sprite == 16971 { SpriteView(nr: 6999 + catalyst, size: s) }	// soul catalyst
				}
				.frame(maxWidth: .infinity, maxHeight: .infinity)
			}
			if sprite == 6880 && catalyst != 0 {	// corruptor
				Text("x\(catalyst)").font(.system(size: 10, weight: .bold)).padding(.horizontal, 3)
					.shadow(color: .black, radius: 1)
					.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
			}
			if stack > 1 {
				Text("\(stack)").font(.system(size: 10, weight: .bold)).padding(.horizontal, 3)
					.shadow(color: .black, radius: 1)
			}
		}
		.frame(width: size, height: size)
		.overlay(RoundedRectangle(cornerRadius: 7).stroke(locked ? Theme.bad.opacity(0.7) : Color(hex: 0x3a3426)))
		.contentShape(Rectangle())
	}
}

// MARK: - character

struct HeroSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	// rank badge and name, the exp still needed for the next rank and a bar
	private var rankRow: some View {
		HStack(spacing: 8) {
			if st.rankSprite != 0 { SpriteView(nr: st.rankSprite, size: 28) }
			VStack(alignment: .leading, spacing: 3) {
				HStack {
					Text(st.rank).font(.system(size: 14, weight: .semibold))
					Spacer()
					Text(st.rankNext > 0 ? "\(st.rankNext.formatted()) exp to next rank" : "Highest rank")
						.font(.system(size: 11)).foregroundColor(Theme.dim)
				}
				if st.rankNext > 0 && st.rankTo > st.rankFrom {
					let f = min(max(Double(st.exp - st.rankFrom) / Double(st.rankTo - st.rankFrom), 0), 1)
					GeometryReader { g in
						ZStack(alignment: .leading) {
							Capsule().fill(Color(hex: 0x2a2620))
							Capsule().fill(Theme.accent).frame(width: g.size.width * f)
						}
					}
					.frame(height: 5)
				}
			}
		}
		.padding(.vertical, 4)
	}

	var body: some View {
		VStack(spacing: 8) {
			HStack(spacing: 0) {
				ForEach(Array(["Stats", "Combat", "Quests", "Poles", "Shrines"].enumerated()), id: \.offset) { i, name in
					Button { m.heroTab = i } label: {
						Text(name).font(.system(size: 13, weight: m.heroTab == i ? .semibold : .regular))
							.lineLimit(1).minimumScaleFactor(0.8)
							.foregroundColor(m.heroTab == i ? Theme.accent : Theme.text)
							.frame(maxWidth: .infinity).padding(.vertical, 7)
							.background(m.heroTab == i ? Color(hex: 0x5b4d2a) : Theme.button)
					}
				}
			}
			.clipShape(RoundedRectangle(cornerRadius: 9))
			.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line))
			switch m.heroTab {
			case 1: CombatView(st: st)
			case 2: QuestsView(st: st)
			case 3: SpotsView(st: st, shrines: false)
			case 4: SpotsView(st: st, shrines: true)
			default: stats
			}
		}
	}

	private var stats: some View {
		let changed = st.attrs.contains { $0.raised != 0 } || st.skills.contains { $0.raised != 0 }
		return ScrollView {
			VStack(alignment: .leading, spacing: 2) {
				HStack {
					Text("Points to spend: ") + Text(st.avail.formatted()).bold().foregroundColor(Theme.accent)
					Spacer()
					SmallButton(label: "Apply", primary: true, enabled: changed) { m.q(.update) }
				}
				.font(.system(size: 14))
				rankRow
				if st.inPents && st.pentNext > 0 {
					Text("⭐ Pents: " + (st.pentActive >= 0 ? "\(st.pentActive) of \(st.pentNext) lit" : "next solve at \(st.pentNext)"))
						.font(.system(size: 12)).foregroundColor(Theme.dim)
				}
				HStack {
					Text("⚔️ Weapon \(st.weapon) · 🛡️ Armor \(st.armor) · ✦ Exp \(st.exp.formatted())")
						.font(.system(size: 11)).foregroundColor(Theme.dim)
					Spacer()
					if st.treePoints[1] > 0 || st.treePoints[3] > 0 {
						// a dot: points to spend
						SmallButton(label: st.treePoints[0] > 0 || st.treePoints[2] > 0 ? "Skill tree •" : "Skill tree") {
							m.q(.tree, st.treePoints[0] > 0 || st.treePoints[2] == 0 ? 1 : 2)
						}
					}
				}
				SectionTitle(text: "Attributes — tap a name for details, hold +/− for ×10")
				if (st.toggles[safe: 1] ?? 0) != 0 {
					Text("Blue: base value (what you raised it to) / the most it can be raised to; white: with gear and buffs")
						.font(.system(size: 11)).foregroundColor(Theme.dim)
				}
				ForEach(st.attrs) { a in
					row(a, color: Theme.text, tapName: {
						m.q(.attrinfo, a.id)
						m.showHint("Description added to the chat log")
					})
				}
				// greater scrolls used, as the server counts them (mobile_ui.c ui_state "gscroll")
				let g = st.gscroll
				if g.count >= 4, g[0] > 0 || g[2] > 0 {
					(Text("Greater scrolls (") + Text("+n").foregroundColor(Theme.accent)
					 + Text(" beside a name): \(g[0]) of \(g[1]) attribute · \(g[2]) of \(g[3]) skill"))
						.font(.system(size: 11)).foregroundColor(Theme.dim)
				}
				SectionTitle(text: "Skills & spells — tap a name to use it, hold for more")
				ForEach(st.skills) { s in
					row(s, color: s.show == 4 ? Color(hex: 0xe07a6a) : s.show == 2 ? Color(hex: 0xffae5c) : Theme.text, raisable: s.show == 1,
					    tapName: { m.q(.skill, s.id - 100, 0) }, holdName: { skillItems(s) })
				}
				if st.skills.isEmpty {
					Text("No skills yet.").foregroundColor(Theme.dim).padding(.vertical, 8)
				}
			}
		}
	}

	private func row(_ r: StatRow, color: Color, raisable: Bool = true, tapName: @escaping () -> Void,
			 holdName: (() -> [RadialItem])? = nil) -> some View {
		let canRaise = raisable && r.cost >= 0 && r.cost <= st.avail
		// greater scroll points: a gold +n after the name
		let name = (Text(r.name).foregroundColor(color)
			    + Text(r.greater > 0 ? " +\(r.greater)" : "").font(.system(size: 12, weight: .semibold)).foregroundColor(Theme.accent))
			.lineLimit(1).minimumScaleFactor(0.85)
			.frame(maxWidth: .infinity, alignment: .leading)
			.contentShape(Rectangle())
		return HStack(spacing: 6) {
			if let holdName {
				name.radialPress("skill\(r.id)", tap: tapName, items: holdName)
			} else {
				name.onTapGesture(perform: tapName)
			}
			if (st.toggles[safe: 1] ?? 0) != 0 {	// Show base values: what you raised it to, before gear and buffs
				Text("\(r.base)").font(.system(size: 12)).foregroundColor(Color(hex: 0x8fb4ff)).frame(width: 30, alignment: .trailing)
				// the most it can be raised to (gold once it's there)
				Text(r.max > 0 ? "/\(r.max)" : "").font(.system(size: 11))
					.foregroundColor(r.max > 0 && r.base >= r.max ? Theme.accent : Theme.dim)
					.lineLimit(1).minimumScaleFactor(0.8)
					.frame(width: 30, alignment: .leading)
			}
			Text("\(r.value)").foregroundColor(r.raised != 0 ? Theme.good : Theme.text).frame(width: 36, alignment: .trailing)
			Text(raisable && r.cost >= 0 ? r.cost.formatted() : "").font(.system(size: 11)).foregroundColor(Theme.dim)
				.lineLimit(1).minimumScaleFactor(0.8)
				.frame(width: 56, alignment: .trailing)
			stepper("−", enabled: r.raised != 0, one: { m.q(.stat, r.id, -1, 1) }, ten: { m.q(.stat, r.id, -1, 10) })
			stepper("+", enabled: canRaise, one: { m.q(.stat, r.id, 1, 1) }, ten: { m.q(.stat, r.id, 1, 10) })
		}
		.font(.system(size: 14))
		.padding(.vertical, 3)
	}

	private func stepper(_ label: String, enabled: Bool, one: @escaping () -> Void, ten: @escaping () -> Void) -> some View {
		Text(label).font(.system(size: 17, weight: .semibold))
			.frame(width: 34, height: 28)
			.background(RoundedRectangle(cornerRadius: 7).fill(Theme.button))
			.overlay(RoundedRectangle(cornerRadius: 7).stroke(Theme.line))
			.opacity(enabled ? 1 : 0.35)
			.tapOrHold(tap: { if enabled { one() } }, hold: { if enabled { Haptics.tap(); ten() } })
	}

	private func skillItems(_ s: StatRow) -> [RadialItem] {
		let idx = s.id - 100
		return [
			RadialItem(icon: "✨") { m.q(.skill, idx, 0) },	// use (on the spell target)
			RadialItem(icon: "📖") {				// describe, and assign to a spell button
				m.q(.skill, idx, 1)
				m.startAssign(s.name)
			},
		]
	}
}

// MARK: - combat stats

/// The Character panel's Combat tab: the server's stat page (cooldown, spell aptitude and
/// modifier, hit and parry, DPS, damage per hit, attack and cast speed, regeneration,
/// your skills' and spells' numbers), the desktop's Offense and Defense views on one page.
struct CombatView: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	@State private var open: Int?	// the stat whose description shows

	var body: some View {
		let groups = st.combatGroups
		ScrollView {
			VStack(alignment: .leading, spacing: 0) {
				if groups.isEmpty {
					HStack {
						ProgressView().tint(Theme.accent).scaleEffect(0.8)
						Text("Asking the gods…").font(.system(size: 13)).foregroundColor(Theme.dim)
					}
					.padding(.vertical, 8)
				} else {
					Text("Tap a stat for what it means.").font(.system(size: 11)).foregroundColor(Theme.dim)
				}
				ForEach(groups, id: \.title) { g in
					SectionTitle(text: g.title)
					ForEach(g.rows) { row($0) }
				}
			}
		}
		.onAppear { m.q(.meta) }	// names and descriptions (the values come by themselves)
	}

	private func row(_ s: MetaStat) -> some View {
		VStack(alignment: .leading, spacing: 2) {
			HStack(spacing: 6) {
				Text(s.name).foregroundColor(Theme.text).lineLimit(1).minimumScaleFactor(0.85)
				Spacer(minLength: 4)
				Text(s.value).foregroundColor(Theme.logColor(s.font)).monospacedDigit()
				Text(s.affix).font(.system(size: 11)).foregroundColor(Theme.dim).lineLimit(1)
					.frame(width: 52, alignment: .leading)
			}
			.font(.system(size: 14))
			if open == s.id && !s.desc.isEmpty {
				Text(s.desc).font(.system(size: 12)).foregroundColor(Theme.dim)
					.fixedSize(horizontal: false, vertical: true)
			}
		}
		.padding(.vertical, 4)
		.contentShape(Rectangle())
		.onTapGesture { open = open == s.id ? nil : s.id }
	}
}

// MARK: - quests

/// The Character panel's Quests tab: your Stronghold and contract points, the contract
/// you hold and (seasonal characters) the season's challenges, then the quests you
/// haven't done (the server's /allquests, /contract and /challenges, read quietly when the
/// tab opens), by rank; Show done adds those done, greyed, still with Record.
struct QuestsView: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	private var loading: Bool { st.questState == 1 }

	var body: some View {
		let ql = m.quests
		let left = ql.list.filter { !$0.done }, doneCount = ql.list.count - left.count
		let shown = m.questShowDone ? ql.list : left
		// by rank, in the server's order
		let groups = Dictionary(grouping: shown, by: { $0.rank })
		let ranks = shown.map(\.rank).reduce(into: [Int]()) { if !$0.contains($1) { $0.append($1) } }
		ScrollView {
			VStack(alignment: .leading, spacing: 6) {
				HStack {
					if ql.seq <= 0 || (loading && ql.list.isEmpty) {
						ProgressView().tint(Theme.accent).scaleEffect(0.8)
						Text("Asking the gods…").font(.system(size: 13)).foregroundColor(Theme.dim)
					} else {
						Text("\(left.count)").bold().foregroundColor(Theme.accent).font(.system(size: 14))
							+ Text(left.count == 1 ? " quest left to do" : " quests left to do").font(.system(size: 14))
					}
					Spacer()
					if loading && !ql.list.isEmpty { ProgressView().tint(Theme.accent).scaleEffect(0.7) }
					SmallButton(label: "📝 Record", primary: m.questRecord) { m.questRecord.toggle() }
					SmallButton(label: "↻ Refresh", enabled: !loading) { m.q(.quests) }
				}
				if doneCount > 0 {
					HStack {
						SmallButton(label: m.questShowDone ? "✓ Showing done · \(doneCount)" : "Show done · \(doneCount)", primary: m.questShowDone) { m.questShowDone.toggle() }
						Spacer()
					}
				}
				if m.questRecord {
					Text("Recording for the quest guide: stand at a quest's giver (select them first) and tap Giver, or where its item is and tap Item. If the item takes a hole, a door or the like to reach, tap Step at each, in order, on the way. Export it all from the login screen.")
						.font(.system(size: 11)).foregroundColor(Theme.dim)
				}
				if st.questState == 3 {
					Text("The server didn't answer. Try Refresh.").font(.system(size: 12)).foregroundColor(Theme.bad)
				}
				if ql.seq > 0 && left.isEmpty && !loading && st.questState != 3 {
					Text("🏆 Nothing left — you've done every quest open to you.")
						.font(.system(size: 13)).foregroundColor(Theme.good).padding(.vertical, 12)
				}
				points
				if ql.seq > 0 {
					contract(ql.contract)
					if let c = ql.challenges, !c.isEmpty { challenges(c) }
				}
				if !shown.isEmpty { header("Quests") }
				ForEach(ranks, id: \.self) { r in
					let list = groups[r] ?? []
					rankHeader(list[0], above: r > ql.me, mine: r == ql.me)
					ForEach(list) { row($0, above: r > ql.me) }
				}
				if !shown.isEmpty {
					Text("Exp is what the quest gives at most. Quests above your rank are dimmed."
						+ (m.questShowDone ? " Done quests are greyed; the server lists those not open to your class as done too." : ""))
						.font(.system(size: 11)).foregroundColor(Theme.dim).padding(.top, 6)
				}
			}
		}
		.onAppear { m.q(.quests) }
	}

	private func header(_ title: String, _ extra: String = "") -> some View {
		HStack(spacing: 6) {
			Text(title.uppercased()).font(.system(size: 11, weight: .semibold)).tracking(0.6).foregroundColor(Theme.accent)
			if !extra.isEmpty { Text(extra).font(.system(size: 11, weight: .medium)).foregroundColor(Theme.dim) }
			Rectangle().fill(Theme.line).frame(height: 1)
		}
		.padding(.top, 10)
	}

	private func card<C: View>(_ stroke: Color = Color(hex: 0x2e2a22), @ViewBuilder _ content: () -> C) -> some View {
		VStack(alignment: .leading, spacing: 5, content: content)
			.frame(maxWidth: .infinity, alignment: .leading)
			.padding(.horizontal, 10).padding(.vertical, 8)
			.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x1a1720)))
			.overlay(RoundedRectangle(cornerRadius: 9).stroke(stroke))
	}

	/// Black Stronghold and contract points (what the Stronghold and Osiris shops take)
	private var points: some View {
		HStack(spacing: 8) {
			pointTile("🏰", "Stronghold pts", st.bsPoints)
			pointTile("📜", "Contract pts", st.contractPoints)
		}
		.padding(.top, 4)
	}

	private func pointTile(_ icon: String, _ label: String, _ v: Int) -> some View {
		card {
			Text("\(icon) \(label)").font(.system(size: 11)).foregroundColor(Theme.dim).lineLimit(1)
			Text(v.formatted()).font(.system(size: 16, weight: .semibold)).foregroundColor(v > 0 ? Theme.accent : Theme.dim)
				.lineLimit(1).minimumScaleFactor(0.7)
		}
	}

	/// the contract's tier as the game colors it (green, blue, red; yellow none)
	private func tierColor(_ tier: Int) -> Color { Theme.logColor([1, 2, 3, 0][safe: tier] ?? 1) }

	@ViewBuilder private func contract(_ c: Contract?) -> some View {
		header("Contract")
		if let c {
			let color = tierColor(c.tier)
			card(color.opacity(0.45)) {
				HStack(alignment: .firstTextBaseline, spacing: 6) {
					Text(c.mission).font(.system(size: 14, weight: .semibold)).foregroundColor(color)
					Spacer(minLength: 4)
					if c.tier > 0 { tag("TIER \(c.tier)", color) }
				}
				HStack(spacing: 8) {
					let f = min(max(Double(c.prog) / Double(c.goal), 0), 1)
					GeometryReader { g in
						ZStack(alignment: .leading) {
							Capsule().fill(Color(hex: 0x2a2620))
							Capsule().fill(color).frame(width: g.size.width * f)
						}
					}
					.frame(height: 5)
					Text("\(c.prog) / \(c.goal)").font(.system(size: 12, weight: .medium)).foregroundColor(Theme.text)
						.monospacedDigit()
				}
				if c.mods.isEmpty {
					Text("No modifiers").font(.system(size: 11)).foregroundColor(Theme.dim)
				} else {
					ForEach(Array(c.mods.enumerated()), id: \.offset) { _, mod in
						Text("• " + mod).font(.system(size: 11)).foregroundColor(Theme.dim)
					}
				}
			}
		} else {
			Text("You aren't holding a contract. Osiris offers them.").font(.system(size: 12)).foregroundColor(Theme.dim)
		}
	}

	private func challenges(_ list: [Challenge]) -> some View {
		let done = list.filter(\.done).count
		return VStack(alignment: .leading, spacing: 6) {
			header("Seasonal challenges", "\(done) / \(list.count)")
			card {
				ForEach(list) { c in
					HStack(alignment: .firstTextBaseline, spacing: 7) {
						Text(c.done ? "✓" : "○").font(.system(size: 13, weight: .bold))
							.foregroundColor(c.done ? Theme.good : Theme.dim).frame(width: 14)
						Text(c.name).font(.system(size: 13)).foregroundColor(c.done ? Theme.dim : Theme.text)
					}
				}
			}
			HStack(spacing: 6) {
				ForEach(Challenge.rewards.indices, id: \.self) { i in
					let r = Challenge.rewards[i]
					let got = done >= r.0
					Text("\(got ? "✓" : "🎁") \(r.0): \(r.1)").font(.system(size: 10, weight: .medium))
						.foregroundColor(got ? Theme.good : Theme.dim).lineLimit(1).minimumScaleFactor(0.7)
						.padding(.horizontal, 6).padding(.vertical, 2)
						.overlay(Capsule().stroke((got ? Theme.good : Theme.dim).opacity(0.5)))
				}
			}
			Text("SEASONAL marks the quests \"Clear all available Quests\" counts.").font(.system(size: 11))
				.foregroundColor(Theme.dim)
		}
	}

	private func rankHeader(_ q: Quest, above: Bool, mine: Bool) -> some View {
		HStack(spacing: 6) {
			if q.badge != 0 { SpriteView(nr: q.badge, size: 20) }
			Text(q.rankName.uppercased()).font(.system(size: 11, weight: .semibold)).tracking(0.6)
				.foregroundColor(mine ? Theme.accent : Theme.dim)
			if mine {
				Text("YOUR RANK").font(.system(size: 9, weight: .bold)).foregroundColor(Color(hex: 0x100e14))
					.padding(.horizontal, 5).padding(.vertical, 1)
					.background(Capsule().fill(Theme.accent))
			}
			Rectangle().fill(Theme.line).frame(height: 1)
		}
		.padding(.top, 10)
		.opacity(above ? 0.6 : 1)
	}

	private func row(_ q: Quest, above: Bool) -> some View {
		let unknown = q.kind == .unknown
		return VStack(alignment: .leading, spacing: 4) {
			HStack(alignment: .firstTextBaseline, spacing: 6) {
				Text(unknown ? "Undiscovered" : q.who).font(.system(size: 14, weight: .semibold))
					.foregroundColor(unknown || q.done ? Theme.dim : Theme.text).lineLimit(1)
				if q.repeatable { tag("REPEATABLE", Color(hex: 0xffae5c)) }
				if q.seasonal { tag("SEASONAL", Color(hex: 0x7fd4ff)) }
				if q.done { tag("DONE", Theme.dim) }
				Spacer(minLength: 4)
				if q.exp > 0 && !q.done {
					Text("\(q.exp.formatted()) exp").font(.system(size: 12, weight: .medium)).foregroundColor(Theme.accent)
						.lineLimit(1)
				}
			}
			HStack(spacing: 6) {
				Text("📍 " + (unknown ? "Somewhere in \(q.place)" : q.place)).font(.system(size: 12)).foregroundColor(Theme.dim)
					.lineLimit(1).minimumScaleFactor(0.85)
				Spacer(minLength: 4)
				if !unknown { reward(q) }
			}
			if !unknown && !q.bring.isEmpty {
				Text("🎒 Bring: " + q.bring).font(.system(size: 12)).foregroundColor(Theme.dim).lineLimit(2)
			}
			if m.questRecord { recordButtons(q) }
			trackButton(q)
		}
		.padding(.horizontal, 10).padding(.vertical, 7)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x1a1720)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(q.repeatable ? Color(hex: 0xffae5c).opacity(0.45) : Color(hex: 0x2e2a22)))
		.opacity(q.done ? 0.55 : above ? 0.6 : 1)
	}

	/// Track: the arrow on the map points at the quest's item, Track again at its giver, again it stops
	/// (only for a quest with recorded locations: Record, or Import quest data on the login screen)
	@ViewBuilder private func trackButton(_ q: Quest) -> some View {
		let key = QuestMark.key(q), k = m.questMarkKinds(key)
		if k.item || k.giver {
			let on = m.trackKey == key
			let t = on ? m.track : nil
			let label = !on ? "🧭 Track" + (k.item ? "" : " giver")
				: m.trackGiver ? "🧭 Giver · tap to stop"
				: (t?.step ?? 0) > 0 ? "🧭 Step \(t!.step) of \(t!.steps) · tap to skip"
				: k.giver ? "🧭 Item · tap for the giver" : "🧭 Item · tap to stop"
			HStack(spacing: 6) {
				SmallButton(label: label, primary: on) { m.trackTap(key) }
				Spacer(minLength: 0)
			}
			.padding(.top, 2)
		}
	}

	/// the Record switch's buttons: save where you stand as this quest's giver / item (GameModel.recordQuest)
	private func recordButtons(_ q: Quest) -> some View {
		let givers = m.questMarkCount(q, kind: "giver"), items = m.questMarkCount(q, kind: "item"), steps = m.questMarkCount(q, kind: "step")
		return HStack(spacing: 6) {
			SmallButton(label: "📍 Giver" + (givers > 0 ? " · \(givers)" : ""), primary: givers > 0) { m.recordQuest(q, kind: "giver") }
			// a place on the way to the item (a hole, a door...): record them in order, then the item
			SmallButton(label: "🪜 Step" + (steps > 0 ? " · \(steps)" : ""), primary: steps > 0) { m.recordQuest(q, kind: "step") }
			SmallButton(label: "📦 Item" + (items > 0 ? " · \(items)" : ""), primary: items > 0) { m.recordQuest(q, kind: "item") }
			Spacer(minLength: 0)
			if givers + items + steps > 0 { SmallButton(label: "↶") { m.undoQuestMark(q) } }
		}
		.padding(.top, 2)
	}

	private func reward(_ q: Quest) -> some View {
		let (icon, color): (String, Color) = {
			switch q.kind {
			case .skill: return ("📖", Color(hex: 0x8fb4ff))
			case .gold: return ("🪙", Color(hex: 0xe8c860))
			case .special: return ("⭐", Color(hex: 0xd08cff))
			case .expOnly: return ("✦", Theme.dim)
			default: return ("🎁", Theme.good)
			}
		}()
		let label = q.kind == .expOnly ? "Exp only" : q.kind == .skill ? "Learn \(q.reward)" : q.reward
		return Text("\(icon) \(label)").font(.system(size: 11, weight: .medium)).foregroundColor(color).lineLimit(1)
			.padding(.horizontal, 7).padding(.vertical, 2)
			.background(Capsule().fill(color.opacity(0.12)))
			.overlay(Capsule().stroke(color.opacity(0.35)))
	}

	private func tag(_ text: String, _ color: Color) -> some View {
		Text(text).font(.system(size: 9, weight: .bold)).foregroundColor(color)
			.padding(.horizontal, 5).padding(.vertical, 1)
			.overlay(Capsule().stroke(color.opacity(0.6)))
	}
}

/// The Poles and Shrines tabs: the server's exp poles (/allpoles) or the Shrines of Kwai (Seyan'du only),
/// which you have reached, and as in the Quests tab, Record (the way in and the spot itself, for the
/// guide) and Track (GameModel.recordMark, trackTap). The records go with the quests' (QuestMark).
struct SpotsView: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	let shrines: Bool

	private var loading: Bool { st.poleState == 1 }
	private var what: String { shrines ? "shrine" : "pole" }

	var body: some View {
		let pl = m.poles
		let all = shrines ? pl.shrines : pl.poles
		let known = pl.seq > 0 && (!shrines || pl.seyan == 1)	// whether "reached" means anything
		let left = all.filter { !$0.reached }.count
		let shown = known && !m.showReached ? all.filter { !$0.reached } : all
		ScrollView {
			VStack(alignment: .leading, spacing: 6) {
				HStack {
					if pl.seq <= 0 {
						ProgressView().tint(Theme.accent).scaleEffect(0.8)
						Text("Asking the gods…").font(.system(size: 13)).foregroundColor(Theme.dim)
					} else if known {
						Text("\(left)").bold().foregroundColor(Theme.accent).font(.system(size: 14))
							+ Text(" of \(all.count) \(what)s left").font(.system(size: 14))
					} else {
						Text("\(all.count) \(what)s").font(.system(size: 14))
					}
					Spacer()
					if loading && pl.seq > 0 { ProgressView().tint(Theme.accent).scaleEffect(0.7) }
					SmallButton(label: "📝 Record", primary: m.questRecord) { m.questRecord.toggle() }
					SmallButton(label: "↻", enabled: !loading) { m.q(.poles, 1) }
				}
				if known {
					HStack {
						SmallButton(label: m.showReached ? "✓ Showing reached" : "Show reached", primary: m.showReached) { m.showReached.toggle() }
						Spacer()
					}
				}
				if m.questRecord {
					Text("Recording for the guide: stand at the \(what) and tap Here. If it takes a hole, a door or the like to reach, tap Step at each, in order, on the way. Export it all from the login screen.")
						.font(.system(size: 11)).foregroundColor(Theme.dim)
				}
				if st.poleState == 3 {
					Text("The server didn't answer. Try ↻.").font(.system(size: 12)).foregroundColor(Theme.bad)
				}
				if shrines && pl.seq > 0 && pl.seyan == 0 {
					Text("Only a Seyan'du can use the Shrines of Kwai. The list is here to record and track them.")
						.font(.system(size: 12)).foregroundColor(Theme.dim)
				}
				if known && left == 0 && !all.isEmpty {
					Text("🏆 You've reached every \(what).").font(.system(size: 13)).foregroundColor(Theme.good).padding(.vertical, 12)
				}
				ForEach(shown) { row($0) }
				if !shrines && pl.seq > 0 {
					Text("In the server's order, by exp.\(pl.poles.contains { $0.rebirth } ? " Rebirth poles give no exp." : "")")
						.font(.system(size: 11)).foregroundColor(Theme.dim).padding(.top, 6)
				}
			}
		}
		.onAppear { m.q(.poles) }
	}

	private func row(_ p: Spot) -> some View {
		VStack(alignment: .leading, spacing: 4) {
			HStack(alignment: .firstTextBaseline, spacing: 6) {
				Text(p.area).font(.system(size: 14, weight: .semibold)).foregroundColor(p.reached ? Theme.dim : Theme.text).lineLimit(1)
				if p.rebirth { tag("REBIRTH", Color(hex: 0xd08cff)) }
				Spacer(minLength: 4)
				if p.reached {
					Text("✓ reached").font(.system(size: 12, weight: .medium)).foregroundColor(Theme.good)
				} else if p.exp > 0 {
					Text("\(p.exp.formatted()) exp").font(.system(size: 12, weight: .medium)).foregroundColor(Theme.accent)
				}
			}
			if m.questRecord { recordButtons(p) }
			trackButton(p)
		}
		.padding(.horizontal, 10).padding(.vertical, 7)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x1a1720)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Color(hex: 0x2e2a22)))
		.opacity(p.reached ? 0.6 : 1)
	}

	/// Track: the arrow points the way (step by step) to it; tap again to stop
	@ViewBuilder private func trackButton(_ p: Spot) -> some View {
		let key = p.target.key
		if m.questMarkKinds(key).item {
			let on = m.trackKey == key
			let t = on ? m.track : nil
			let label = !on ? "🧭 Track" : (t?.step ?? 0) > 0 ? "🧭 Step \(t!.step) of \(t!.steps) · tap to skip" : "🧭 \(what.capitalized) · tap to stop"
			HStack(spacing: 6) {
				SmallButton(label: label, primary: on) { m.trackTap(key) }
				Spacer(minLength: 0)
			}
			.padding(.top, 2)
		}
	}

	/// Record's buttons: a step on the way, the spot itself, and take back the last one
	private func recordButtons(_ p: Spot) -> some View {
		let t = p.target
		let here = m.markCount(t, kind: "item"), steps = m.markCount(t, kind: "step")
		return HStack(spacing: 6) {
			SmallButton(label: "🪜 Step" + (steps > 0 ? " · \(steps)" : ""), primary: steps > 0) { m.recordMark(t, kind: "step") }
			SmallButton(label: "📍 Here" + (here > 0 ? " · \(here)" : ""), primary: here > 0) { m.recordMark(t, kind: "item") }
			Spacer(minLength: 0)
			if here + steps > 0 { SmallButton(label: "↶") { m.undoMark(t) } }
		}
		.padding(.top, 2)
	}

	private func tag(_ text: String, _ color: Color) -> some View {
		Text(text).font(.system(size: 9, weight: .bold)).foregroundColor(color)
			.padding(.horizontal, 5).padding(.vertical, 1)
			.overlay(Capsule().stroke(color.opacity(0.6)))
	}
}

// MARK: - chat

struct ChatSheet: View {
	@EnvironmentObject var m: GameModel
	@State private var text = ""
	@FocusState private var focused: Bool

	var body: some View {
		VStack(spacing: 6) {
			ChatTabs()
			if m.chatWho {
				WhoList()
			} else {
				lines
				input
			}
		}
	}

	private var shown: [LogLine] {
		let tab = m.chatTab
		return m.log.filter { !m.quietLines.contains($0.id) && (tab == .all || $0.chan == tab) }
	}

	private var lines: some View {
		ScrollViewReader { proxy in
			let list = shown
			ScrollView {
				LazyVStack(alignment: .leading, spacing: 1) {
					ForEach(list) { l in
						Text(l.text.isEmpty ? " " : l.text).foregroundColor(Theme.logColor(l.font))
							.frame(maxWidth: .infinity, alignment: .leading)
							.id(l.id)
					}
					if list.isEmpty {
						Text(empty).font(.system(size: 13)).foregroundColor(Theme.dim)
							.frame(maxWidth: .infinity, alignment: .center).padding(.top, 20)
					}
				}
				.font(.system(size: 13, design: .monospaced))
				.textSelection(.enabled)
			}
			.onAppear { if let last = list.last { proxy.scrollTo(last.id, anchor: .bottom) } }
			.onChange(of: list.last?.id) { id in
				if let id { withAnimation { proxy.scrollTo(id, anchor: .bottom) } }
			}
			.onChange(of: m.chatTab) { _ in
				if let last = shown.last { proxy.scrollTo(last.id, anchor: .bottom) }
			}
		}
	}

	private var empty: String {
		switch m.chatTab {
		case .shout: return "No shouts yet. Everyone online hears what you send here."
		case .local: return "Nothing said nearby yet."
		case .group: return "No group talk yet. Add players from 👥 Online."
		case .dm(let n): return "Nothing with \(n) yet."
		case .all: return ""
		}
	}

	private var placeholder: String {
		switch m.chatTab {
		case .all, .local: return "Say something… (/commands work too)"
		case .shout: return "Shout to everyone…"
		case .group: return "Tell your group…"
		case .dm(let n): return "Tell \(n)…"
		}
	}

	private var input: some View {
		VStack(spacing: 6) {
			commandHelp
			inputRow
		}
	}

	/// Typing a /command (or #command): the commands that start with what's typed, tap one to fill
	/// it in; once it's in, what it takes after it.
	@ViewBuilder private var commandHelp: some View {
		let list = ChatCommand.matching(text)
		if !list.isEmpty {
			ScrollView {
				VStack(spacing: 0) {
					ForEach(list) { c in
						Button { pick(c) } label: { commandRow(c) }.buttonStyle(.plain)
					}
				}
			}
			.frame(height: CGFloat(min(list.count, 5)) * 34)
			.background(RoundedRectangle(cornerRadius: 8).fill(Theme.field))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x4a4230)))
		} else if let c = ChatCommand.typed(text) {
			commandRow(c)
				.background(RoundedRectangle(cornerRadius: 8).fill(Theme.field))
		}
	}

	private func commandRow(_ c: ChatCommand) -> some View {
		HStack(spacing: 6) {
			Text(String(text.prefix(1)) + c.name)
				.font(.system(size: 14, weight: .semibold, design: .monospaced)).foregroundColor(Theme.accent)
			if !c.args.isEmpty {
				Text(c.args).font(.system(size: 13, design: .monospaced)).foregroundColor(Theme.text)
			}
			Spacer(minLength: 8)
			Text(c.about).font(.system(size: 12)).foregroundColor(Theme.dim).lineLimit(1)
		}
		.lineLimit(1)
		.padding(.horizontal, 10)
		.frame(height: 34)
		.contentShape(Rectangle())
	}

	private func pick(_ c: ChatCommand) {
		text = String(text.prefix(1)) + c.name + " "
		focused = true
	}

	private var inputRow: some View {
		HStack(spacing: 6) {
			HStack(spacing: 6) {
				let p = m.chatTab.prefix.trimmingCharacters(in: .whitespaces)
				if !p.isEmpty && !text.hasPrefix("/") && !text.hasPrefix("#") {
					Text(p).font(.system(size: 12, weight: .semibold, design: .monospaced))
						.foregroundColor(tabColor(m.chatTab)).lineLimit(1)
						.padding(.horizontal, 6).padding(.vertical, 3)
						.background(RoundedRectangle(cornerRadius: 5).fill(tabColor(m.chatTab).opacity(0.15)))
				}
				TextField(placeholder, text: $text)
					.textFieldStyle(.plain)
					.font(.system(size: 16))
					.focused($focused)
					.submitLabel(.send)
					.textInputAutocapitalization(.never)
					.onSubmit(send)
			}
			.padding(.horizontal, 10).padding(.vertical, 8)
			.background(RoundedRectangle(cornerRadius: 8).fill(Theme.field))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(focused ? Theme.accent : Color(hex: 0x4a4230)))
			SmallButton(label: "Send", primary: true, act: send)
		}
	}

	private func send() {
		m.sendChat(text)
		text = ""
		focused = true
	}
}

/// A command the server takes in the chat (Source/Server/svr_do.c, the player pages of its #help),
/// offered while you type one.
struct ChatCommand: Identifiable {
	let name: String
	let args: String
	let about: String
	var id: String { name }

	/// While the first word after / or # is being typed: the commands whose names start with it.
	static func matching(_ text: String) -> [ChatCommand] {
		guard let c = text.first, c == "/" || c == "#" else { return [] }
		let word = text.dropFirst().lowercased()
		if word.contains(" ") { return [] }
		return all.filter { $0.name.hasPrefix(word) }
	}

	/// Once a space follows the name: that command, if it takes anything after it.
	static func typed(_ text: String) -> ChatCommand? {
		guard let c = text.first, c == "/" || c == "#" else { return nil }
		let rest = text.dropFirst()
		guard let sp = rest.firstIndex(of: " ") else { return nil }
		let word = rest[..<sp].lowercased()
		return all.first { $0.name == word && !$0.args.isEmpty }
	}

	static let all: [ChatCommand] = [
		ChatCommand(name: "afk", args: "<message>", about: "mark yourself away from keyboard"),
		ChatCommand(name: "allow", args: "<player>", about: "let a player into your grave"),
		ChatCommand(name: "allpoles", args: "<page>", about: "list all poles"),
		ChatCommand(name: "allquests", args: "<page>", about: "list all quests"),
		ChatCommand(name: "amethyst", args: "", about: "list amethyst rings"),
		ChatCommand(name: "appraise", args: "", about: "toggle appraise skill"),
		ChatCommand(name: "aquamarine", args: "", about: "list aquamarine rings"),
		ChatCommand(name: "area", args: "", about: "toggle area skills"),
		ChatCommand(name: "armor", args: "", about: "list armor stats"),
		ChatCommand(name: "autodepot", args: "", about: "automatic grave depoting"),
		ChatCommand(name: "autoloot", args: "", about: "automatic grave looting"),
		ChatCommand(name: "axe", args: "", about: "list axe stats"),
		ChatCommand(name: "belt", args: "", about: "list belt stats"),
		ChatCommand(name: "beryl", args: "", about: "list beryl rings"),
		ChatCommand(name: "bow", args: "", about: "take a bow"),
		ChatCommand(name: "bs", args: "", about: "display BS points"),
		ChatCommand(name: "buffs", args: "", about: "display buff timers"),
		ChatCommand(name: "challenges", args: "", about: "list seasonal challenges"),
		ChatCommand(name: "change", args: "<thing> <val>", about: "adjust your house"),
		ChatCommand(name: "chars", args: "", about: "list your chars and xp"),
		ChatCommand(name: "citrine", args: "", about: "list citrine rings"),
		ChatCommand(name: "claw", args: "", about: "list claw stats"),
		ChatCommand(name: "contract", args: "", about: "list current contract"),
		ChatCommand(name: "dagger", args: "", about: "list dagger stats"),
		ChatCommand(name: "diamond", args: "", about: "list diamond rings"),
		ChatCommand(name: "dualsword", args: "", about: "list dualsword stats"),
		ChatCommand(name: "emerald", args: "", about: "list emerald rings"),
		ChatCommand(name: "fightback", args: "", about: "toggle auto-fightback"),
		ChatCommand(name: "follow", args: "<player|self>", about: "follow a player (self to stop)"),
		ChatCommand(name: "garbage", args: "", about: "delete item from cursor"),
		ChatCommand(name: "gcbuff", args: "", about: "display gc buff timers"),
		ChatCommand(name: "gcmax", args: "", about: "list ghostcomp maximums"),
		ChatCommand(name: "gctome", args: "", about: "gc travels with you"),
		ChatCommand(name: "gold", args: "<amount>", about: "take gold out as coins"),
		ChatCommand(name: "greataxe", args: "", about: "list greataxe stats"),
		ChatCommand(name: "group", args: "<player>", about: "group with a player"),
		ChatCommand(name: "gtell", args: "<message>", about: "say to your group"),
		ChatCommand(name: "help", args: "<page>", about: "list the commands, a page at a time"),
		ChatCommand(name: "home", args: "", about: "go home"),
		ChatCommand(name: "ignore", args: "<player>", about: "ignore that player"),
		ChatCommand(name: "iignore", args: "<player>", about: "ignore normal talk too"),
		ChatCommand(name: "knowspells", args: "", about: "toggle knowledge skill"),
		ChatCommand(name: "lag", args: "<seconds>", about: "lag control"),
		ChatCommand(name: "lapse", args: "", about: "clear braver immunize"),
		ChatCommand(name: "listskills", args: "<page>", about: "list skill attributes"),
		ChatCommand(name: "max", args: "", about: "list character maximums"),
		ChatCommand(name: "noshout", args: "", about: "you won't hear shouts"),
		ChatCommand(name: "notell", args: "", about: "you won't hear tells"),
		ChatCommand(name: "opal", args: "", about: "list opal rings"),
		ChatCommand(name: "override", args: "", about: "you always spell self"),
		ChatCommand(name: "poles", args: "<page>", about: "list poles you haven't reached"),
		ChatCommand(name: "quest", args: "<page>", about: "list available quests"),
		ChatCommand(name: "rank", args: "", about: "show exp for next rank"),
		ChatCommand(name: "ranks", args: "", about: "show exp for all ranks"),
		ChatCommand(name: "refund", args: "", about: "refund greater scrolls"),
		ChatCommand(name: "ring", args: "<type>", about: "list ring stats"),
		ChatCommand(name: "ruby", args: "", about: "list ruby rings"),
		ChatCommand(name: "sapphire", args: "", about: "list sapphire rings"),
		ChatCommand(name: "scbuff", args: "", about: "display sc buff timers"),
		ChatCommand(name: "scmax", args: "", about: "list shadow maximums"),
		ChatCommand(name: "seen", args: "<player>", about: "when a player was last here"),
		ChatCommand(name: "sense", args: "", about: "disable enemy spell msgs"),
		ChatCommand(name: "shield", args: "", about: "list shield stats"),
		ChatCommand(name: "shout", args: "<text>", about: "say to all players"),
		ChatCommand(name: "shrine", args: "<page>", about: "list unattained shrines"),
		ChatCommand(name: "silence", args: "", about: "you won't hear enemies"),
		ChatCommand(name: "skua", args: "", about: "leave the Purple, Gorn or Kwai"),
		ChatCommand(name: "sort", args: "<order>", about: "sort inventory"),
		ChatCommand(name: "sortdepot", args: "<ord/ch>", about: "sort depot"),
		ChatCommand(name: "spawn", args: "", about: "set your recall point (in your house)"),
		ChatCommand(name: "spear", args: "", about: "list spear stats"),
		ChatCommand(name: "spellignore", args: "", about: "don't attack if spelled"),
		ChatCommand(name: "sphalerite", args: "", about: "list sphalerite rings"),
		ChatCommand(name: "spinel", args: "", about: "list spinel rings"),
		ChatCommand(name: "staff", args: "", about: "list staff stats"),
		ChatCommand(name: "swap", args: "", about: "swap with facing player"),
		ChatCommand(name: "sword", args: "", about: "list sword stats"),
		ChatCommand(name: "sysoff", args: "", about: "disable all system msgs"),
		ChatCommand(name: "tarot", args: "", about: "list tarot cards"),
		ChatCommand(name: "tavern", args: "", about: "leave the game (in your house)"),
		ChatCommand(name: "tell", args: "<player> <text>", about: "say to one player"),
		ChatCommand(name: "temple", args: "", about: "go to the temple (in your house)"),
		ChatCommand(name: "topaz", args: "", about: "list topaz rings"),
		ChatCommand(name: "trash", args: "", about: "delete item from cursor"),
		ChatCommand(name: "twohander", args: "", about: "list twohander stats"),
		ChatCommand(name: "wave", args: "", about: "wave"),
		ChatCommand(name: "weapon", args: "<type>", about: "list weapon stats"),
		ChatCommand(name: "who", args: "", about: "see who's online"),
		ChatCommand(name: "zircon", args: "", about: "list zircon rings"),
	]
}

/// the color a channel's lines have in the chat (the game's font numbers)
func tabColor(_ t: ChatTab) -> Color {
	switch t {
	case .all: return Theme.accent
	case .shout: return Theme.logColor(3)
	case .local: return Theme.logColor(1)
	case .group: return Theme.logColor(6)
	case .dm: return Theme.logColor(7)
	}
}

/// All, Shout, Local, Group, a tab per player you talked with (✕ to close it), and 👥 Online.
struct ChatTabs: View {
	@EnvironmentObject var m: GameModel

	var body: some View {
		ScrollView(.horizontal, showsIndicators: false) {
			HStack(spacing: 5) {
				ForEach([ChatTab.all, .shout, .local, .group], id: \.self) { tab($0) }
				ForEach(m.dmTabs, id: \.self) { tab(.dm($0)) }
				Button { if !m.chatWho { m.chatWho = true; m.refreshWho() } else { m.chatWho = false } } label: {
					Text("👥 Online").font(.system(size: 12, weight: .semibold))
						.padding(.horizontal, 9).padding(.vertical, 5)
						.background(Capsule().fill(m.chatWho ? Color(hex: 0x5b4d2a) : Theme.button))
						.overlay(Capsule().stroke(m.chatWho ? Theme.accent : Theme.line.opacity(0.6)))
				}
			}
			.padding(.vertical, 1)
		}
	}

	private func tab(_ t: ChatTab) -> some View {
		let on = !m.chatWho && m.chatTab == t
		let c = tabColor(t)
		return HStack(spacing: 4) {
			if t.peer != nil { Text("✉︎").font(.system(size: 11)) }
			Text(t.label).font(.system(size: 12, weight: .semibold)).lineLimit(1)
			if m.unread.contains(t) { Circle().fill(c).frame(width: 6, height: 6) }
			if let n = t.peer {
				Button { m.closeDM(n) } label: {
					Text("✕").font(.system(size: 10, weight: .bold)).foregroundColor(Theme.dim)
						.padding(.leading, 2).contentShape(Rectangle())
				}
			}
		}
		.foregroundColor(on ? c : Theme.text)
		.padding(.horizontal, 9).padding(.vertical, 5)
		.background(Capsule().fill(on ? c.opacity(0.18) : Theme.button))
		.overlay(Capsule().stroke(on ? c : Theme.line.opacity(0.6)))
		.contentShape(Capsule())
		.onTapGesture { m.selectChatTab(t) }
	}
}

/// Who is online (#who) and your group (#group): tell someone, add them to the group or take them out.
struct WhoList: View {
	@EnvironmentObject var m: GameModel

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 4) {
				HStack {
					Text("YOUR GROUP").font(.system(size: 11)).tracking(0.6).foregroundColor(Theme.dim)
					Spacer()
					SmallButton(label: m.whoBusy ? "…" : "↻ Refresh", enabled: !m.whoBusy) { m.refreshWho() }
				}
				if m.group.isEmpty {
					Text("Nobody yet. Tap ➕ by a name to add them; they add you back to make it two-way.")
						.font(.system(size: 12)).foregroundColor(Theme.dim).padding(.vertical, 4)
				}
				ForEach(m.group) { g in
					HStack(spacing: 8) {
						VStack(alignment: .leading, spacing: 1) {
							Text(g.name).font(.system(size: 14, weight: .semibold)).lineLimit(1)
							Text(g.acked ? "\(g.hp) HP · \(g.end) End · \(g.mana) Mana" : "hasn't added you back")
								.font(.system(size: 11, design: .monospaced))
								.foregroundColor(g.acked ? Theme.dim : Theme.bad).lineLimit(1)
						}
						Spacer()
						rowButton("✉︎") { m.openChat(.dm(g.name)) }
						rowButton("➖", danger: true) { m.toggleGroup(g.name) }
					}
					.padding(.horizontal, 8).padding(.vertical, 6)
					.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x1c1922)))
				}
				Text(m.who.isEmpty ? "ONLINE" : "ONLINE · \(m.whoTotal)").font(.system(size: 11)).tracking(0.6)
					.foregroundColor(Theme.dim).padding(.top, 10)
				if m.who.isEmpty {
					Text(m.whoBusy ? "Asking the server…" : "Nobody listed. Tap ↻ Refresh.")
						.font(.system(size: 12)).foregroundColor(Theme.dim).padding(.vertical, 4)
				}
				ForEach(m.who) { w in
					let me = w.name.caseInsensitiveCompare(m.st?.name ?? "") == .orderedSame
						|| (w.name.count == 10 && (m.st?.name ?? "").lowercased().hasPrefix(w.name.lowercased()))
					let member = m.inGroup(w.name) != nil
					HStack(spacing: 8) {
						Text(w.rank).font(.system(size: 11, design: .monospaced)).foregroundColor(Theme.dim)
							.frame(width: 44, alignment: .leading)
						VStack(alignment: .leading, spacing: 1) {
							HStack(spacing: 4) {
								Text(w.name).font(.system(size: 14, weight: .semibold))
									.foregroundColor(w.staff ? Theme.good : Theme.text).lineLimit(1)
								if me { Text("you").font(.system(size: 10)).foregroundColor(Theme.dim) }
								if member { Text("group").font(.system(size: 9, weight: .bold)).foregroundColor(Theme.logColor(6))
									.padding(.horizontal, 4).overlay(Capsule().stroke(Theme.logColor(6).opacity(0.6))) }
							}
							if !w.area.isEmpty {
								Text(w.area).font(.system(size: 11)).foregroundColor(Theme.dim).lineLimit(1)
							}
						}
						Spacer()
						if !me {
							rowButton("✉︎") { m.openChat(.dm(w.name)) }
							rowButton(member ? "➖" : "➕", danger: member) { m.toggleGroup(w.name) }
						}
					}
					.padding(.horizontal, 8).padding(.vertical, 5)
					.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x1c1922)))
				}
			}
		}
	}

	private func rowButton(_ label: String, danger: Bool = false, act: @escaping () -> Void) -> some View {
		Button(action: act) {
			Text(label).font(.system(size: 15))
				.frame(width: 38, height: 32)
				.background(RoundedRectangle(cornerRadius: 8).fill(Theme.button))
				.overlay(RoundedRectangle(cornerRadius: 8).stroke(danger ? Theme.bad.opacity(0.6) : Theme.line))
		}
	}
}

// MARK: - gear guide

/// What the server's list commands say about gear (#weapon, #armor, #belt, #ring, #tarot),
/// drawn as tables; requirements you meet (base values, as the server checks) are green.
struct GuideSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState

	var body: some View {
		let topic = m.guideTopic
		VStack(alignment: .leading, spacing: 6) {
			HStack(spacing: 6) {
				SmallButton(label: "‹ Bag") { m.toggleSheet(.bag) }
				Spacer()
				if m.guideBusy != nil { ProgressView().scaleEffect(0.7) }
				SmallButton(label: "↻", enabled: m.guideBusy == nil) { m.loadGuide(topic.cmd, force: true) }
			}
			chips(GuideCategory.allCases.map { ($0.rawValue, $0.rawValue) }, on: m.guideCat.rawValue) {
				m.guideCat = GuideCategory(rawValue: $0) ?? .weapons
			}
			let topics = m.guideCat.topics
			if topics.count > 1 {
				chips(topics.map { ($0.cmd, $0.label) }, on: topic.cmd, small: true) { m.guidePick[m.guideCat] = $0 }
			}
			ScrollView {
				VStack(alignment: .leading, spacing: 6) {
					if let lines = m.guide[topic.cmd] {
						GuidePage(lines: lines, topic: topic, st: st)
					} else {
						Text(m.guideBusy != nil ? "Asking the server…" : "Nothing yet. Tap ↻ to ask the server.")
							.font(.system(size: 13)).foregroundColor(Theme.dim)
							.frame(maxWidth: .infinity).padding(.top, 24)
					}
				}
				.frame(maxWidth: .infinity, alignment: .leading)
			}
		}
		.onAppear { m.loadGuide(topic.cmd) }
		.onChange(of: topic.cmd) { m.loadGuide($0) }
	}

	private func chips(_ items: [(id: String, label: String)], on: String, small: Bool = false, pick: @escaping (String) -> Void) -> some View {
		ScrollViewReader { proxy in
			ScrollView(.horizontal, showsIndicators: false) {
				HStack(spacing: 5) {
					ForEach(items, id: \.id) { it in
						let sel = it.id == on
						Text(it.label).font(.system(size: small ? 11.5 : 12.5, weight: .semibold)).lineLimit(1)
							.foregroundColor(sel ? Theme.accent : Theme.text)
							.padding(.horizontal, small ? 8 : 10).padding(.vertical, small ? 4 : 5)
							.background(Capsule().fill(sel ? Color(hex: 0x5b4d2a) : Theme.button))
							.overlay(Capsule().stroke(sel ? Theme.accent : Theme.line.opacity(0.6)))
							.contentShape(Capsule())
							.onTapGesture { pick(it.id) }
							.id(it.id)
					}
				}
				.padding(.vertical, 1)
			}
			.onAppear { proxy.scrollTo(on, anchor: .center) }
		}
	}
}

/// One reply: tables (lines with |), notes ("* ...") and text (a tarot card's name and meaning).
struct GuidePage: View {
	let lines: [LogLine]
	let topic: GuideTopic
	let st: GameState

	enum Block { case table(GuideTable), text(Int, String, Bool) }	// font, text, a heading

	var body: some View {
		let blocks = Self.blocks(lines)
		VStack(alignment: .leading, spacing: 8) {
			ForEach(blocks.indices, id: \.self) { i in
				switch blocks[i] {
				case .table(let t): GuideTableView(table: t, topic: topic, st: st)
				case .text(let font, let text, let head):
					Text(text)
						.font(.system(size: head ? 14 : 12, weight: head ? .semibold : .regular))
						.foregroundColor(head ? Theme.accent : Theme.logColor(font))
						.fixedSize(horizontal: false, vertical: true)
						.padding(.top, head ? 6 : 0)
				}
			}
			if blocks.contains(where: { if case .table = $0 { return true }; return false }) {
				Text("Green: you meet it (base values, as the server checks). Red: not yet.")
					.font(.system(size: 11)).foregroundColor(Theme.dim).padding(.top, 4)
			}
		}
	}

	static func blocks(_ lines: [LogLine]) -> [Block] {
		var out: [Block] = []
		var table: [String] = []
		var para: (font: Int, text: String, last: Int)?
		func flushPara() { if let p = para { out.append(.text(p.font, p.text, false)) }; para = nil }
		func flushTable() { if !table.isEmpty { out.append(.table(GuideTable(table))) }; table = [] }
		for l in lines {
			let raw = l.text
			let t = raw.trimmingCharacters(in: .whitespaces)
			if raw.contains("|") || (!table.isEmpty && t.allSatisfy({ $0 == "-" || $0 == "+" }) && !t.isEmpty) {
				flushPara(); table.append(raw); continue
			}
			flushTable()
			if t.isEmpty { flushPara(); continue }
			if t.hasPrefix("Now listing") { continue }
			if t.hasSuffix(":") && !t.hasPrefix("*") { flushPara(); out.append(.text(l.font, String(t.dropLast()), true)); continue }
			// the game wraps long lines at 48 letters: a long line went on in the next
			if var p = para, p.font == l.font, !t.hasPrefix("*"), p.last >= 38 {
				p.text += " " + t; p.last = raw.count; para = p; continue
			}
			flushPara()
			para = (l.font, t, raw.count)
		}
		flushPara(); flushTable()
		return out
	}
}

/// A table as the server lays it out: header rows above a ---+--- line, data rows below
/// (more ---+--- lines split sections). Cells keep the server's widths, so the
/// group headers ("Requirements:", "Gives:") sit over their columns.
struct GuideTable {
	var groups: [[(text: String, cols: Range<Int>)]] = []	// header rows above the column names
	var names: [String] = []	// the column names (the header row right above the line)
	var rawNames: [String] = []	// the same, spaced as the server sent them
	var widths: [Int] = []	// in letters
	var rows: [[String]?] = []	// nil: a section line
	var req = Set<Int>()	// columns that are requirements

	init(_ lines: [String]) {
		let cells = { (l: String) in l.split(separator: "|", omittingEmptySubsequences: false).map(String.init) }
		let isLine = { (l: String) in let t = l.trimmingCharacters(in: .whitespaces); return !t.isEmpty && t.allSatisfy { $0 == "-" || $0 == "+" } }
		var header: [String] = []
		var i = 0
		while i < lines.count, !isLine(lines[i]) { header.append(lines[i]); i += 1 }
		if i == lines.count { header = []; i = 0 }	// no line under a header: all data
		for l in lines[i...] { rows.append(isLine(l) ? nil : cells(l)) }
		if rows.first.flatMap({ $0 }) == nil, !rows.isEmpty { rows.removeFirst() }
		let nameRow = header.last.map(cells) ?? []
		rawNames = nameRow
		names = nameRow.map { $0.trimmingCharacters(in: .whitespaces) }
		let n = max(nameRow.count, rows.compactMap { $0?.count }.max() ?? 0)
		widths = (0..<n).map { c in max(nameRow[safe: c]?.count ?? 0, rows.compactMap { $0?[safe: c]?.count }.max() ?? 0) }
		// where each column starts, in letters (a | between columns)
		var starts: [Int] = [], at = 0
		for w in widths { starts.append(at); at += w + 1 }
		for h in header.dropLast() {
			var row: [(String, Range<Int>)] = [], pos = 0
			for c in cells(h) {
				let s = pos, e = pos + c.count
				let cols = starts.indices.filter { starts[$0] >= s && starts[$0] < e }
				if let a = cols.first, let b = cols.last { row.append((c.trimmingCharacters(in: .whitespaces), a..<(b + 1))) }
				pos = e + 1
			}
			groups.append(row)
			for g in row where g.0.hasPrefix("Requ") || g.0.hasPrefix("Need") { req.formUnion(g.1) }
		}
	}
}

struct GuideTableView: View {
	let table: GuideTable
	let topic: GuideTopic
	let st: GameState

	private static let size: CGFloat = 11.5
	private static let charW: CGFloat = ("0" as NSString).size(withAttributes: [.font: UIFont.monospacedSystemFont(ofSize: size, weight: .regular)]).width

	var body: some View {
		ScrollView(.horizontal, showsIndicators: false) {
			VStack(alignment: .leading, spacing: 0) {
				ForEach(table.groups.indices, id: \.self) { g in
					HStack(spacing: 0) {
						ForEach(table.groups[g].indices, id: \.self) { i in
							let grp = table.groups[g][i]
							let isReq = table.req.contains(grp.cols.lowerBound) && grp.cols.lowerBound > 0
							Text(grp.text.replacingOccurrences(of: ":", with: ""))
								.font(.system(size: 10, weight: .bold)).tracking(0.4).lineLimit(1).minimumScaleFactor(0.6)
								.foregroundColor(grp.cols.lowerBound == 0 ? Theme.dim : isReq ? Color(hex: 0xe0a86a) : Theme.good)
								.frame(width: width(grp.cols), alignment: grp.cols.lowerBound == 0 ? .leading : .center)
								.padding(.vertical, 2)
								.background(grp.cols.lowerBound == 0 ? Color.clear : (isReq ? Color(hex: 0xe0a86a) : Theme.good).opacity(0.1))
								.overlay(Rectangle().fill(Color(hex: 0x100e14)).frame(width: 2), alignment: .trailing)
						}
					}
				}
				if !table.names.isEmpty {
					HStack(spacing: 0) {
						ForEach(table.names.indices, id: \.self) { c in
							cell(table.names[c], c).font(.system(size: 10.5, weight: .semibold, design: .monospaced))
								.foregroundColor(Theme.dim)
						}
					}
					.padding(.vertical, 3)
					.overlay(Rectangle().fill(Theme.line.opacity(0.5)).frame(height: 1), alignment: .bottom)
				}
				ForEach(table.rows.indices, id: \.self) { r in
					if let row = table.rows[r] {
						let met = rowMet(row)
						HStack(spacing: 0) {
							ForEach(row.indices, id: \.self) { c in
								let ok = table.req.contains(c) ? meets(row[c], c) : nil
								cell(row[c], c)
									.font(.system(size: Self.size, weight: c == 0 ? .semibold : .regular, design: .monospaced))
									.foregroundColor(ok == true ? Theme.good : ok == false ? Theme.bad : c == 0 ? Theme.text : Color(hex: 0xd8d0b4))
							}
						}
						.padding(.vertical, 3)
						.background(met == true ? Theme.good.opacity(0.1) : r % 2 == 0 ? Color.white.opacity(0.03) : Color.clear)
						.overlay(alignment: .leading) { if met == true { Rectangle().fill(Theme.good).frame(width: 2) } }
					} else {
						Rectangle().fill(Theme.line.opacity(0.5)).frame(height: 1).padding(.vertical, 2)
					}
				}
			}
			.padding(6)
			.background(RoundedRectangle(cornerRadius: 8).fill(Color(hex: 0x1a1720)))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.line.opacity(0.35)))
		}
	}

	private func width(_ cols: Range<Int>) -> CGFloat {
		CGFloat(cols.reduce(0) { $0 + letters($1) }) * Self.charW + CGFloat(cols.count) * 8
	}

	/// a column's width in letters: compound columns as the server spaced them, the rest as wide as their widest value
	private func letters(_ c: Int) -> Int {
		let name = table.names[safe: c] ?? ""
		if name.contains("/") || name.contains(",") { return table.widths[safe: c] ?? 0 }
		let vals = table.rows.compactMap { $0?[safe: c]?.trimmingCharacters(in: .whitespaces).count }
		return max(name.count, vals.max() ?? 0)
	}

	/// a cell: compound columns ("AGL/STR", "SB,WIL,Res") keep the server's spacing, the rest are centered
	private func cell(_ text: String, _ c: Int) -> some View {
		let name = table.names[safe: c] ?? ""
		let keep = name.contains("/") || name.contains(",")
		let shown = keep ? text : text.trimmingCharacters(in: .whitespaces)
		return Text(shown).lineLimit(1)
			.frame(width: width(c..<(c + 1)), alignment: c == 0 || keep ? .leading : .center)
	}

	// MARK: requirements

	private static let ranks = ["Pvt", "PFC", "LCp", "Cpl", "Sgt", "SSg", "MSg", "1Sg", "SgM", "2Lieu", "1Lieu", "Captn",
	                            "Major", "LtCol", "Colnl", "BrGen", "MaGen", "LtGen", "Genrl", "FDMAR", "KNIGT", "BARON", "EARL", "MARQS", "WARLD"]
	private static let rankNames = ["Private", "Private First Class", "Lance Corporal", "Corporal", "Sergeant", "Staff Sergeant",
	                                "Master Sergeant", "First Sergeant", "Sergeant Major", "Second Lieutenant", "First Lieutenant",
	                                "Captain", "Major", "Lieutenant Colonel", "Colonel", "Brigadier General", "Major General",
	                                "Lieutenant General", "General", "Field Marshal", "Knight of Astonia", "Baron of Astonia",
	                                "Earl of Astonia", "Marquess of Astonia", "Warlord of Astonia"]
	private static let attrs = ["BR": "Braveness", "WI": "Willpower", "IN": "Intuition", "AG": "Agility", "ST": "Strength"]

	private func base(attr key: String) -> Int? {
		guard let name = Self.attrs[String(key.prefix(2)).uppercased()] else { return nil }
		return st.attrs.first { $0.name == name }?.base
	}

	/// whether you meet a requirement cell: nil when there is nothing to check
	private func meets(_ cell: String, _ c: Int) -> Bool? {
		let name = table.names[safe: c] ?? ""
		let t = cell.trimmingCharacters(in: .whitespaces)
		if t.isEmpty { return nil }
		if name.hasPrefix("Rank") {
			guard let need = Self.ranks.firstIndex(where: { $0.caseInsensitiveCompare(t) == .orderedSame }),
			      let have = Self.rankNames.firstIndex(of: st.rank) else { return nil }
			return have >= need
		}
		if name.hasPrefix("Sk") {
			guard let v = Int(t), !topic.skills.isEmpty else { return nil }
			return topic.skills.allSatisfy { sk in (st.skills.first { $0.name == sk }?.base ?? 0) >= v }
		}
		if name.contains("/") {
			// each number sits under its attribute's letters: "AGL/STR" over "  12  12"
			let keys = name.split(separator: "/").map(String.init)
			var ranges: [(String, Range<Int>)] = [], pos = 0
			let padded = table.rawNames[safe: c] ?? name
			for k in keys {
				if let r = padded.range(of: k, range: padded.index(padded.startIndex, offsetBy: pos)..<padded.endIndex) {
					let a = padded.distance(from: padded.startIndex, to: r.lowerBound)
					ranges.append((k, a..<(a + k.count)))
					pos = a + k.count
				}
			}
			var ok: Bool?
			for (range, v) in numbers(cell) {
				guard let k = ranges.first(where: { $0.1.overlaps(range) })?.0 ?? ranges.min(by: { abs($0.1.lowerBound - range.lowerBound) < abs($1.1.lowerBound - range.lowerBound) })?.0,
				      let have = base(attr: k) else { continue }
				ok = (ok ?? true) && have >= v
			}
			return ok
		}
		guard let v = Int(t), let have = base(attr: name) else { return nil }
		return have >= v
	}

	private func numbers(_ s: String) -> [(Range<Int>, Int)] {
		var out: [(Range<Int>, Int)] = []
		let ch = Array(s)
		var i = 0
		while i < ch.count {
			if ch[i].isNumber || (ch[i] == "-" && i + 1 < ch.count && ch[i + 1].isNumber) {
				let a = i
				i += 1
				while i < ch.count, ch[i].isNumber { i += 1 }
				if let v = Int(String(ch[a..<i])) { out.append((a..<i, v)) }
			} else { i += 1 }
		}
		return out
	}

	/// a row you can wear: every requirement in it met (nil: nothing to check)
	private func rowMet(_ row: [String]) -> Bool? {
		var any = false
		for c in table.req where c > 0 && c < row.count {
			guard let ok = meets(row[c], c) else { continue }
			if !ok { return false }
			any = true
		}
		return any ? true : nil
	}
}

// MARK: - look

/// The character you looked at: portrait, name, rank, vitals and gear, in place
/// of the game's look box.
struct LookSheet: View {
	let lk: LookInfo

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 10) {
				HStack(alignment: .center, spacing: 12) {
					SpriteView(nr: lk.sprite, size: 64)
						.frame(width: 72, height: 72)
						.background(RoundedRectangle(cornerRadius: 10).fill(Color(hex: 0x15131a)))
						.overlay(RoundedRectangle(cornerRadius: 10).stroke(Color(hex: 0x3a3426)))
					VStack(alignment: .leading, spacing: 4) {
						Text(lk.name.isEmpty ? "Someone" : lk.name).font(.system(size: 17, weight: .semibold)).lineLimit(1)
						HStack(spacing: 6) {
							if lk.badge != 0 { SpriteView(nr: lk.badge, size: 22) }
							Text(lk.rank).font(.system(size: 13)).foregroundColor(Theme.dim).lineLimit(1)
						}
					}
				}
				VStack(spacing: 4) {
					Bar(label: "HP", v: lk.hp, colors: [Color(hex: 0xe0584a), Color(hex: 0xa8322a)])
					Bar(label: "End", v: lk.end, colors: [Color(hex: 0xd9c25a), Color(hex: 0xa08a2c)])
					Bar(label: "Mana", v: lk.mana, colors: [Color(hex: 0x5a8fe0), Color(hex: 0x2f5aa8)])
				}
				if lk.worn.contains(where: { $0 != 0 }) {
					Text("EQUIPMENT").font(.system(size: 11)).tracking(0.6).foregroundColor(Theme.dim)
					gear
				}
			}
		}
	}

	private var gear: some View {
		VStack(spacing: 4) {
			ForEach(0..<4, id: \.self) { row in
				HStack(spacing: 4) {
					ForEach(0..<5, id: \.self) { col in
						if let s = BagSheet.slots.first(where: { $0.row == row && $0.col == col }) {
							let nr = lk.worn[safe: s.slot] ?? 0
							ZStack {
								RoundedRectangle(cornerRadius: 7).fill(nr != 0 ? Color(hex: 0x221f28) : Color(hex: 0x15131a))
								if nr != 0 { SpriteView(nr: nr, size: 34) }
							}
							.frame(width: 44, height: 44)
							.overlay(RoundedRectangle(cornerRadius: 7).stroke(Color(hex: 0x3a3426)))
						} else {
							Color.clear.frame(width: 44, height: 44)
						}
					}
				}
			}
		}
		.frame(maxWidth: .infinity)
	}
}

// MARK: - map

/// The explored map around the player (ui_minimap_view), refreshed while open. Drag it to look
/// around; it goes back to you when you move (or with Center).
struct MapSheet: View {
	@EnvironmentObject var m: GameModel
	@State private var dragFrom: [Int]?	// mapPan when the drag began

	var body: some View {
		VStack(spacing: 8) {
			GeometryReader { g in
				let side = min(g.size.width, g.size.height)
				ZStack {
					RoundedRectangle(cornerRadius: 8).fill(Color.black)
					if let img = m.mapImage {
						Image(uiImage: img).interpolation(.none).resizable()
							.frame(width: side, height: side)
					}
					let s = side / CGFloat(m.mapSize)
					TrackMarkers(size: m.mapSize, side: side, pan: m.mapPan)
					// you are here
					ZStack {
						Circle().stroke(Color.white, lineWidth: 2).frame(width: 14, height: 14)
						Circle().fill(Theme.bad).frame(width: 6, height: 6)
					}
					.offset(x: -CGFloat(m.mapPan[0]) * s, y: -CGFloat(m.mapPan[1]) * s)
				}
				.frame(width: side, height: side)
				.clipShape(RoundedRectangle(cornerRadius: 8))
				.overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.line))
				.contentShape(Rectangle())
				.gesture(DragGesture(minimumDistance: 4).onChanged { v in
					let from = dragFrom ?? m.mapPan
					if dragFrom == nil { dragFrom = from }
					let s = side / CGFloat(m.mapSize)
					let col = from[0] - Int((v.translation.width / s).rounded()), row = from[1] - Int((v.translation.height / s).rounded())
					if col != m.mapPan[0] || row != m.mapPan[1] { m.panMap(col, row) }
				}.onEnded { _ in dragFrom = nil })
				.simultaneousGesture(MagnificationGesture().onEnded { s in
					if s > 1.15 { m.zoomMap(-1) } else if s < 0.87 { m.zoomMap(1) }
				})
				.frame(maxWidth: .infinity, maxHeight: .infinity)
			}
			HStack(spacing: 8) {
				SmallButton(label: "➖", enabled: m.mapSize < 448) { m.zoomMap(1) }
				Text("\(m.mapSize) × \(m.mapSize)").font(.system(size: 12)).foregroundColor(Theme.dim).frame(minWidth: 80)
				SmallButton(label: "➕", enabled: m.mapSize > 64) { m.zoomMap(-1) }
				if m.mapPan != [0, 0] {
					SmallButton(label: "Center") { m.panMap(0, 0) }
				}
			}
		}
	}
}

// MARK: - settings

struct SettingsSheet: View {
	@EnvironmentObject var m: GameModel
	let st: GameState
	@State private var editing: Int?	// the macro open for editing

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 4) {
				SectionTitle(text: "Movement")
				HStack(spacing: 0) {
					ForEach(Array(["Slow", "Normal", "Fast"].enumerated()), id: \.offset) { i, name in
						Button { m.q(.button, 2 - i) } label: {
							Text(name).font(.system(size: 14, weight: st.speed == i ? .semibold : .regular))
								.frame(maxWidth: .infinity).padding(.vertical, 8)
								.background(st.speed == i ? Color(hex: 0x5b4d2a) : Theme.button)
						}
					}
				}
				.clipShape(RoundedRectangle(cornerRadius: 9))
				.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line))

				SectionTitle(text: "Sound")
				HStack(spacing: 10) {
					Text(m.volume == 0 ? "🔇" : m.volume < 50 ? "🔉" : "🔊").font(.system(size: 16)).frame(width: 24)
					Slider(value: Binding(get: { Double(m.volume) }, set: { m.volume = Int($0.rounded()) }), in: 0...100)
						.tint(Theme.accent)
					Text("\(m.volume)%").font(.system(size: 13).monospacedDigit()).foregroundColor(Theme.dim).frame(width: 42, alignment: .trailing)
				}
				.padding(.vertical, 2)
				.accessibilityElement(children: .combine)
				.accessibilityLabel("Volume")

				SectionTitle(text: "Display")
				toggle("Show names", button: 6, on: st.toggles[safe: 3] ?? 0)
				toggle("Health bars", button: 7, on: st.toggles[safe: 4] ?? 0)
				toggle("Health in %", button: 3, on: st.toggles[safe: 0] ?? 0)
				toggle("Hide walls", button: 5, on: st.toggles[safe: 2] ?? 0)
				toggle("Show base values", button: 4, on: st.toggles[safe: 1] ?? 0)

				SectionTitle(text: "Chat")
				toggle("Notify me of tells", on: m.notifyTells ? 1 : 0) { m.notifyTells.toggle() }
				Text("A tell that comes in while the game is in the background shows as a notification; tap it to answer. iOS asks once whether the game may notify you; to change your answer later, see the Settings app.")
					.font(.system(size: 12)).foregroundColor(Theme.dim)
				toggle("Auto accept group invites", on: m.autoGroup ? 1 : 0) { m.autoGroup.toggle() }
				Text("When someone adds you to their group, add them back (#group) so the group works both ways. Off: the Chat button gets a red badge instead.")
					.font(.system(size: 12)).foregroundColor(Theme.dim)

				if UIDevice.current.userInterfaceIdiom == .pad {
					SectionTitle(text: "Controls (iPad held sideways)")
					toggle("Touchpad and Shift / Ctrl / Alt", on: m.touchpadMode ? 1 : 0) { m.touchpadMode.toggle() }
					Text("Play like the desktop: slide on the pad under the chat to move a cursor over the map, tap it to click there, double tap to right click. Hold Shift, Ctrl or Alt (bottom left, where the minimap was) while you tap, or tap the key first: on for the next click, tap again to lock it on. The minimap is under the Map button.")
						.font(.system(size: 12)).foregroundColor(Theme.dim)
				}

				// buff gear: respell macros swap to it to cast
				if let bg = st.buffGear {
					let have = (bg[safe: 1] ?? 0) != 0, idle = (bg[safe: 3] ?? 0) == 0
					SectionTitle(text: "Buff gear")
					toggle("Swap to buff gear to cast", on: bg[safe: 0] ?? 0) { m.buffGearToggle() }
					Text(buffGearStatus(bg))
						.font(.system(size: 12)).foregroundColor(Theme.dim)
					LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 6) {
						SmallButton(label: "Save buff gear", primary: !have, enabled: idle) { m.buffGearLearn() }
						SmallButton(label: "Forget", enabled: have && idle) { m.buffGearForget() }
					}
					Text(buffGearNote)
						.font(.system(size: 12)).foregroundColor(Theme.dim)
				}

				SectionTitle(text: "Macros — the spell bar's last column, two per page")
				ForEach(0..<MacroDef.defaults.count, id: \.self) { slot in
					MacroRow(slot: slot, st: st, open: editing == slot) {
						withAnimation(.easeOut(duration: 0.15)) { editing = editing == slot ? nil : slot }
					}
				}

				SectionTitle(text: "Game")
				LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 6) {
					SmallButton(label: "✕ Close window") { m.q(.key, 27) }
					SmallButton(label: "📷 Screenshot") { m.q(.key, 120) }
				}
				Button {
					m.q(.button, 11)
					m.showHint("Leaving outside a tavern costs health. Tap Exit again to leave anyway.")
				} label: {
					Text("🚪 Exit game").font(.system(size: 14, weight: .semibold)).frame(maxWidth: .infinity).padding(.vertical, 8)
						.background(RoundedRectangle(cornerRadius: 8).fill(Theme.button))
						.overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.bad))
				}
				.padding(.top, 4)

				SectionTitle(text: "How to play on touch")
				Text("Tap the ground to walk. **Drag** Select, Use or Attack from the right edge onto someone or something, and let go to do it. **Tap** Select to target the nearest enemy; tap again for the next one. **Hold** on anything (the ground, someone, an item, a spell button) and its choices appear around your finger: slide onto one and let go. Let go anywhere else to cancel. Pinch to zoom. To put a skill on a spell button, hold its name in Hero, pick 📖 and tap the button (items: 📌 in the Bag). Leaving the app for a short while keeps you in the game.")
					.font(.system(size: 12)).foregroundColor(Theme.dim)
			}
		}
	}

	private func toggle(_ label: String, button: Int, on: Int) -> some View {
		toggle(label, on: on) { m.q(.button, button) }
	}

	private func toggle(_ label: String, on: Int, action: @escaping () -> Void) -> some View {
		Button(action: action) {
			HStack {
				Text(label).font(.system(size: 15))
				Spacer()
				Capsule().fill(on != 0 ? Theme.accent : Color(hex: 0x3a3630))
					.frame(width: 44, height: 26)
					.overlay(Circle().fill(.white).padding(3).offset(x: on != 0 ? 9 : -9))
					.animation(.easeOut(duration: 0.15), value: on)
			}
			.padding(.vertical, 5)
			.contentShape(Rectangle())
		}
	}
}

// MARK: - macros (in Settings)

/// One macro button in Settings: where it is, its name and skills; tap to edit it.
private struct MacroRow: View {
	@EnvironmentObject var m: GameModel
	let slot: Int
	let st: GameState
	let open: Bool
	let toggle: () -> Void

	var body: some View {
		let mac = m.macros[safe: slot] ?? MacroDef.defaults[slot]
		VStack(alignment: .leading, spacing: 6) {
			Button(action: toggle) {
				HStack(alignment: .top) {
					VStack(alignment: .leading, spacing: 2) {
						Text("Page \(slot / 2 + 1) · \(slot % 2 == 0 ? "top" : "bottom")" + (slot >= 4 ? " (Companion page)" : ""))
							.font(.system(size: 11)).foregroundColor(Theme.dim)
						Text("\(mac.icon) \(mac.name)").font(.system(size: 15, weight: .semibold)).foregroundColor(Theme.accent)
						Text("On \(MacroDef.whoText[safe: mac.who] ?? "?"): " +
						     (mac.skills.isEmpty ? "no skills" : mac.skills.map { skillName($0, st) }.joined(separator: ", ")) +
						     (mac.unselect ? ", then unselect" : ""))
							.font(.system(size: 12)).foregroundColor(Theme.dim).lineLimit(2)
					}
					Spacer()
					Text(open ? "▲" : "✎").font(.system(size: 13)).foregroundColor(Theme.dim)
				}
				.contentShape(Rectangle())
			}
			.buttonStyle(.plain)
			if open { MacroEditor(slot: slot, st: st) }
		}
		.padding(8)
		.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: open ? 0x1d1a22 : 0x15131a)))
		.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line.opacity(open ? 0.7 : 0.35)))
	}
}

/// A skill's name by its server number (the Hero panel's list), "not learned" if you don't know it.
private func skillName(_ nr: Int, _ st: GameState) -> String {
	if nr == MacroDef.light { return "Light" }
	guard let s = st.skills.first(where: { $0.nr == nr }) else { return "Skill \(nr)" }
	return s.base > 0 ? s.name : "\(s.name) (not learned)"
}

/// Rename a macro, pick who it's cast on, and its skills in order.
private struct MacroEditor: View {
	@EnvironmentObject var m: GameModel
	let slot: Int
	let st: GameState

	var body: some View {
		let mac = m.macros[slot]
		VStack(alignment: .leading, spacing: 8) {
			TextField("Name", text: Binding(get: { m.macros[slot].name },
							set: { m.macros[slot].name = String($0.prefix(24)) }))
				.font(.system(size: 15)).foregroundColor(Theme.text)
				.padding(.horizontal, 8).padding(.vertical, 6)
				.background(RoundedRectangle(cornerRadius: 7).fill(Theme.field))
				.overlay(RoundedRectangle(cornerRadius: 7).stroke(Theme.line))
				.autocorrectionDisabled()

			Text("First select (Target: whoever is selected now)").font(.system(size: 11)).foregroundColor(Theme.dim)
			Picker("First select", selection: Binding(get: { m.macros[slot].who }, set: { m.macros[slot].who = $0 })) {
				ForEach(0..<MacroDef.whoNames.count, id: \.self) { Text(MacroDef.whoNames[$0]).tag($0) }
			}
			.pickerStyle(.segmented)

			Text("Casts, in this order").font(.system(size: 11)).foregroundColor(Theme.dim)
			if mac.skills.isEmpty {
				Text("No skills yet: add some below.").font(.system(size: 12)).foregroundColor(Theme.dim)
			}
			ForEach(Array(mac.skills.enumerated()), id: \.offset) { i, nr in
				HStack(spacing: 6) {
					Text("\(i + 1). \(skillName(nr, st))").font(.system(size: 14)).foregroundColor(Theme.text)
						.lineLimit(1).minimumScaleFactor(0.8)
					Spacer()
					step("▲", enabled: i > 0) { m.macros[slot].skills.swapAt(i, i - 1) }
					step("▼", enabled: i < mac.skills.count - 1) { m.macros[slot].skills.swapAt(i, i + 1) }
					step("✕", enabled: true) { m.macros[slot].skills.remove(at: i) }
				}
			}

			let can = st.skills.filter { $0.used && $0.base > 0 && $0.nr >= 0 && $0.nr != MacroDef.light && !mac.skills.contains($0.nr) }
				+ (mac.skills.contains(MacroDef.light) ? [] :
				   [StatRow(id: -MacroDef.light, name: "Light", value: 0, base: 1, cost: 0, raised: 0, show: 0, nr: MacroDef.light, used: true)])
			if mac.skills.count < MacroDef.maxSkills && !can.isEmpty {
				Text("Add a skill").font(.system(size: 11)).foregroundColor(Theme.dim)
				LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 6)], alignment: .leading, spacing: 6) {
					ForEach(can) { s in
						Button { m.macros[slot].skills.append(s.nr) } label: {
							Text("+ \(s.name)").font(.system(size: 12)).lineLimit(1).minimumScaleFactor(0.7)
								.frame(maxWidth: .infinity).padding(.vertical, 6)
								.background(RoundedRectangle(cornerRadius: 7).fill(Theme.button))
								.overlay(RoundedRectangle(cornerRadius: 7).stroke(Theme.line.opacity(0.6)))
						}
						.buttonStyle(.plain)
					}
				}
			}

			Toggle(isOn: Binding(get: { m.macros[slot].unselect }, set: { m.macros[slot].unselect = $0 })) {
				Text("Unselect when done").font(.system(size: 14)).foregroundColor(Theme.text)
			}
			.tint(Theme.accent)

			HStack {
				Spacer()
				SmallButton(label: "↺ Default", enabled: mac != MacroDef.defaults[slot]) { m.macros[slot] = MacroDef.defaults[slot] }
			}
		}
		.padding(.top, 2)
	}

	private func step(_ label: String, enabled: Bool, _ act: @escaping () -> Void) -> some View {
		Button(action: act) {
			Text(label).font(.system(size: 12))
				.frame(width: 30, height: 26)
				.background(RoundedRectangle(cornerRadius: 6).fill(Theme.button))
				.overlay(RoundedRectangle(cornerRadius: 6).stroke(Theme.line.opacity(0.6)))
		}
		.buttonStyle(.plain)
		.disabled(!enabled).opacity(enabled ? 1 : 0.35)
	}
}
