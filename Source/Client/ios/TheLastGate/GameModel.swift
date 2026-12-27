/*
 * GameModel.swift - what the touch interface shows, read from the game.
 *
 * The SwiftUI counterpart of the state handling in web/mobile-ui.js: polls
 * ui_state() / ui_log() (mobile_ui.c) and web_login_state() (launcher.c), and
 * sends actions back with ui_queue(), which the game loop runs exactly like
 * the desktop interface's clicks.
 */
import SwiftUI
import UIKit

// ui_queue() operations (enum in mobile_ui.c)
enum Op: Int32 {
	case map = 1, inv, worn, gold, trash, gearswap, stat, update, skill, xbutton, button, mode, untarget, attrinfo, key
	case shop, depot, depotPage, qshop, shopClose, note, pents, xuse, wps, wpsClose, selectGC, pent, quests, mapLock, meta, lookChar
	case smith, smithPut, poles, tree, treeDo, bulkSell, bank
}

/// A_BANK: a=what b=account (its place in Bank.accounts, 0 you) c=silver
enum BankAction: Int { case depot, deposit, withdraw, sort, refresh }

// A_TREEDO: on a skill tree node (the game window's left click, right click, Shift + left click)
enum TreeAction: Int { case allocate = 0, describe, deallocate }

// A_NOTE buttons
enum NoteButton: Int { case close = 0, ok, tutorial, previous, next }

// A_SHOP actions
enum ShopAction: Int { case take = 0, look, takeTen }

// A_SMITH: on a blacksmith slot or button
enum SmithAction: Int { case put = 0, look, takeBack }

// actions on bag / equipment slots
enum ItemAction: Int { case use = 0, take, look, splitSell, shortcut, donate }

let SHIFT = 1, CTRL = 2, ALT = 4
let spellKeys = Array("12345QWERTASDFGZXCVB")

// mobile_cmd() numbers (mobile.c)
enum MobileCmd: Int32 { case closePanel = 50, zoomIn = 60, zoomOut = 61 }

private func int(_ a: Any?) -> Int { (a as? NSNumber)?.intValue ?? 0 }
private func str(_ a: Any?) -> String { a as? String ?? "" }
private func arr(_ a: Any?) -> [Any] { a as? [Any] ?? [] }
private func ints(_ a: Any?) -> [Int] { arr(a).map { int($0) } }

struct StatRow: Identifiable {
	let id: Int	// row for ui_queue(STAT): 0-4 attributes, 5 hitpoints, 6 mana, 100+n skill n
	let name: String
	let value, base, cost, raised: Int
	let show: Int	// skills: 1 can be raised, 2 / 4 colored (see mobile-ui.js)
	var nr = -1	// skills: the server's skill number (what a macro casts)
	var used = false	// skills: one you cast (its description starts "Use"), not a passive
	var max = 0	// the most the base can be raised to (0 not known)
	var greater = 0	// points greater scrolls added (the server's [1])
}

/// A line of the server's stat page (the desktop's Cooldown Duration, Spell Aptitude,
/// DPS ... and its Offense / Defense views; mobile_ui.c put_meta).
struct MetaStat: Identifiable {
	let id: Int	// the server's index: 0-6 general, 7-47 offense, 48-88 defense
	let heading: Bool	// "Passive Stats" / "Active Stats"
	let name, value, affix, desc: String
	let font: Int	// the game's font color, as in the chat
	var section: Int { id < 7 ? 0 : id < 48 ? 1 : 2 }
}

/// The character looked at last (the game's look box).
struct LookInfo {
	var seq = 0	// counts looks: a new one opens the Look panel
	var name = "", rank = ""
	var badge = 0, sprite = 0
	var hp = [0, 0], end = [0, 0], mana = [0, 0]	// [current, max]
	var worn: [Int] = []
}

/// The open shop, grave, depot or blacksmith (the game's shop window), shown in the Shop panel.
struct ShopInfo {
	enum Kind: Int { case shop = 1, loot, depot, smith }
	var kind = Kind.shop
	var name = ""
	var sprite = 0
	var cur = 0	// what prices are in: 0 gold (silver units), 1 Stronghold points, 2 tokens, 3 contract points, 4 exp
	var have = 0	// how much of it you have
	var sell = 0	// the shop's price for what you hold
	var page = 0, pages: [Int] = []	// depot: current page, items on each page
	var items: [[Int]] = []	// shop/grave: [sprite, price, flags, catalyst]; depot: [sprite, stack, flags, catalyst]
	// blacksmith: slots [sprite, stack, flags]: 0 the item, 1 the stones, 2 the claystone's look-alike, 3 the result;
	// stone 1 whetstone, 2 claystone, 3 magestone, 4 gradestone (0 none); armor: the item is armor
	var slots: [[Int]] = []
	var stone = 0
	var armor = false

	init(_ o: [String: Any]) {
		kind = Kind(rawValue: int(o["kind"])) ?? .shop
		name = str(o["name"]); sprite = int(o["sprite"])
		cur = int(o["cur"]); have = int(o["have"]); sell = int(o["sell"])
		page = int(o["page"]); pages = ints(o["pages"])
		items = arr(o["items"]).map { ints($0) }
		slots = arr(o["slots"]).map { ints($0) }
		stone = int(o["stone"]); armor = int(o["armor"]) != 0
	}

	/// a price as the game words it: 12G 30S, 500 Stronghold points, ...
	func price(_ p: Int, short: Bool = false) -> String {
		switch cur {
		case 1: return short ? "\(p.formatted()) pts" : "\(p.formatted()) Stronghold points"
		case 2: return short ? "\(p.formatted()) tk" : "\(p.formatted()) tokens"
		case 3: return short ? "\(p.formatted()) pts" : "\(p.formatted()) contract points"
		case 4: return short ? "\(p.formatted()) exp" : "\(p.formatted()) exp"
		default:
			let g = p / 100, s = p % 100
			if short {
				if g >= 1_000_000 { return "\((Double(g) / 1_000_000).formatted(.number.precision(.fractionLength(0...1))))M G" }
				if g >= 10_000 { return "\(g / 1000)k G" }
				return g > 0 ? "\(g.formatted())G" : "\(s)S"
			}
			return s > 0 ? "\(g.formatted())G \(s)S" : "\(g.formatted())G"
		}
	}
}

/// The message of the day, new player notice, a tutorial or a book (the game's
/// notice window), shown in the Notice panel.
struct NoteInfo {
	enum Kind: Int { case motd = 1, newPlayer, tutorial, book }
	var kind = Kind.motd
	var nr = 0	// tutorial 1-6 / book
	var page = 1, pages = 1
	var image = 0	// tutorial picture (sprite)
	var lines: [(font: Int, text: String)] = []

	init(_ o: [String: Any]) {
		kind = Kind(rawValue: int(o["kind"])) ?? .motd
		nr = int(o["nr"]); page = int(o["page"]); pages = int(o["pages"]); image = int(o["image"])
		lines = arr(o["lines"]).map { let a = arr($0); return (int(a[safe: 0]), str(a[safe: 1])) }
		// the text buffer has room for more lines than are used
		while let last = lines.last, last.text.trimmingCharacters(in: .whitespaces).isEmpty { lines.removeLast() }
	}
}

/// One place in the waypoint list (standing at a waypoint), shown in the Waypoints panel.
/// A quest you haven't done yet, from the server's /quest listing (mobile_ui.c: ui_quests).
/// The listing cuts names to fit its columns; full names are put back here.
struct Quest: Identifiable {
	let id: Int
	let rank: Int		// rank number, -1 unknown
	let rankName: String, badge: Int
	let who: String, place: String, rawReward: String
	let exp: Int
	let repeatable: Bool	// a repeatable one for your rank (the server's orange line)
	let done: Bool		// done, or not open to your class (the server lists both alike): hidden unless Show done
	let seasonal: Bool	// one the seasonal challenge "Clear all available Quests" counts (seasonal characters only)
	let bring: String	// what its giver asks you to bring, "" not known (mobile_ui.c quest_challenge)

	enum Kind { case skill, gold, special, item, expOnly, unknown }

	var kind: Kind {
		if who == "???" { return .unknown }
		switch rawReward.first {
		case "*": return .skill
		case "@": return .gold
		case "+": return .special
		case "-": return .expOnly
		default: return rawReward == "Gold" ? .gold : .item
		}
	}

	/// what you get, without the listing's marks
	var reward: String {
		var r = rawReward
		if let f = r.first, "*@+".contains(f) { r.removeFirst() }
		return Quest.rewards[r] ?? r
	}

	init(id: Int, _ a: [Any]) {
		self.id = id
		rank = int(a[safe: 0] ?? -1)
		rankName = str(a[safe: 1]); badge = int(a[safe: 2])
		let w = str(a[safe: 3]), p = str(a[safe: 4])
		place = Quest.places[p] ?? p
		// "Lab XVIII" doesn't fit: it comes out as "Lab XVII", told apart by its gorge
		who = w == "Lab XVII" && p.hasPrefix("Commandment") ? "Lab XVIII" : Quest.names[w] ?? w
		rawReward = str(a[safe: 5]); exp = int(a[safe: 6])
		repeatable = int(a[safe: 7]) == 6 || rawReward.hasPrefix("@")
		done = int(a[safe: 8]) != 0
		seasonal = int(a[safe: 9]) != 0
		bring = str(a[safe: 10])
	}

	static let names = [
		"Jefferso": "Jefferson", "Guard Ca": "Guard Captain", "Tacticia": "Tactician", "Superint": "Superintendant",
		"WesternW": "Western Watch", "EasternW": "Eastern Watch", "Charlott": "Charlotte", "Trafalga": "Trafalgar",
	]
	static let places = [
		"Bluebird Tav": "Bluebird Tavern", "Lynbore Libr": "Lynbore Library", "Second Stree": "Second Street",
		"Silver Avenu": "Silver Avenue", "Shore Cresce": "Shore Crescent", "Merchant's W": "Merchant's Way",
		"Temple Stree": "Temple Street", "Astonia Peni": "Astonia Penitentiary", "Light/Dark G": "Light/Dark Gorge",
		"Underwater G": "Underwater Gorge", "Seasons Gorg": "Seasons Gorge", "West Barrack": "West Barracks",
		"East Barrack": "East Barracks", "Blue Ogre Ta": "Blue Ogre Tavern", "Bulwark Aven": "Bulwark Avenue",
		"Gatekeeper's": "Gatekeeper's Gorge", "Miner's Gorg": "Miner's Gorge", "Vantablack G": "Vantablack Gorge",
		"Pirate's Gor": "Pirate's Gorge", "Gargoyle's G": "Gargoyle's Gorge", "Commandment": "Commandment Gorge",
		"Divinity Gor": "Divinity Gorge", "Winding Vall": "Winding Valley", "Burning Plai": "Burning Plains",
		"Ravaged Prai": "Ravaged Prairie", "Damor's Magi": "Damor's Magic Shop",
	]
	static let rewards = [
		"Econimi": "Economize", "Magic S": "Magic Shield", "Lockpic": "Lockpick", "Immunit": "Immunity",
		"Surroun": "Surround Hit", "Sense M": "Sense Magic", "Resista": "Resistance", "Identif": "Identify",
		"Apprais": "Appraise", "Metabol": "Metabolism", "Precisi": "Precision", "Letharg": "Lethargy",
		"Compani": "Companion Mastery", "Spellkn": "Spell Knowledge (#buffs)", "Arch": "Arch class", "1 SP": "1 skill point",
	]
}

/// The contract you hold, from the server's /contract (read with the quest list).
struct Contract {
	let mission: String
	let tier: Int	// 0 none, 1 green, 2 blue, 3 red
	let prog: Int, goal: Int
	let mods: [String]

	init(_ o: [String: Any]) {
		mission = str(o["mission"]); tier = int(o["tier"])
		prog = int(o["prog"]); goal = max(1, int(o["goal"]))
		mods = arr(o["mods"]).map { str($0) }
	}
}

/// A seasonal challenge, from the server's /challenges (seasonal characters only).
struct Challenge: Identifiable {
	let id: Int
	let name: String
	let done: Bool

	/// what clearing 4, 8 and 12 of them gives (Server/helper.c check_challenge)
	static let rewards = [(4, "Level 9 Soulstone"), (8, "Golden Grace Boots"), (12, "Ancient Belt Scroll")]
}

struct QuestList {
	var seq = -1
	var me = 0	// your rank number
	var list: [Quest] = []
	var contract: Contract?
	var challenges: [Challenge]?	// nil: not a seasonal character

	init() {}
	init?(json: String) {
		guard let data = json.data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
		seq = int(o["seq"]); me = int(o["me"])
		list = arr(o["list"]).enumerated().map { Quest(id: $0.offset, arr($0.element)) }
		if let c = o["contract"] as? [String: Any] { contract = Contract(c) }
		if let c = o["chal"] as? [Any] {
			challenges = c.enumerated().map { let a = arr($0.element); return Challenge(id: $0.offset, name: str(a[safe: 0]), done: int(a[safe: 1]) != 0) }
		}
	}
}

/// A quest location recorded for the quest guide (the Quests tab's Record buttons): where you stood
/// at the quest giver or where its item is, and the character you had selected (mobile_ui.c ui_where).
/// Kept between runs; the login screen's Export quest data shares them all as JSON.
struct QuestMark: Codable, Identifiable {
	var id = UUID()
	let kind: String	// "giver", "item", or "step": a place on the way to the item (a hole, a door...)
	let rank: String, who: String, place: String, reward: String	// the quest, as the Quests tab shows it ("who" "" undiscovered)
	let x: Int, y: Int	// your tile
	let npc: String?, npcX: Int?, npcY: Int?	// the character you had selected, when in sight
	let character: String	// who recorded it
	let time: Date
	var step: Int? = nil	// a step's number on the way: 1 first

	/// the quest it's for, the same for every record of it
	var questKey: String { QuestMark.key(rank: rank, who: who, place: place, reward: reward) }
	/// A quest's guide is its giver's: every quest from the same giver (Inga's four, Faiza's three, a Lab's two ...)
	/// shares the same records. A pole or shrine (no giver) is its own.
	static func key(rank: String, who: String, place: String, reward: String) -> String {
		who.isEmpty ? [rank, who, place, reward].joined(separator: "|") : ["giver", who, place].joined(separator: "|")
	}
	static func key(_ q: Quest) -> String { q.target.key }
}

/// What a QuestMark is for: a quest (Quest.target), or a pole or a Seyan shrine (Spot.target).
struct MarkTarget {
	let rank: String, who: String, place: String, reward: String
	var key: String { QuestMark.key(rank: rank, who: who, place: place, reward: reward) }
}

extension Quest {
	var target: MarkTarget { MarkTarget(rank: rankName, who: kind == .unknown ? "" : who, place: place, reward: reward) }
}

/// A pole or a Seyan shrine, from the Poles and Shrines tabs (mobile_ui.c: ui_poles): somewhere to reach
/// once. The guide's records for it (QuestMark) are "step"s on the way and an "item", the spot itself;
/// their quest is rank "Pole" / "Shrine", place its area, reward which of the area's poles (the
/// server's order: "1", "2"...; "R1"... a rebirth pole; "" a shrine).
struct Spot: Identifiable {
	let id: Int
	let pole: Bool		// else a shrine
	let area: String
	let exp: Int		// a pole's exp, 0 once reached (and for a rebirth pole)
	let reached: Bool
	let rebirth: Bool
	let nth: String
	var target: MarkTarget { MarkTarget(rank: pole ? "Pole" : "Shrine", who: "", place: area, reward: nth) }
}

/// ui_poles: the server's poles (all of them, those you reached marked) and the Seyan shrines
struct PoleList {
	var seq = 0
	var poles: [Spot] = []
	var seyan = -1		// -1 not known yet, 0 not a Seyan'du (no shrine list), 1
	var shrines: [Spot] = []
	var state = 0		// 2 read, 3 the server didn't answer
	/// what this read recorded (mobile_ui.c pole_tell): a find, the pole or shrine (index into poles /
	/// shrines) it turned out to be, and where you stood: GameModel.notePoleRead
	var rec: [(id: Int, shrine: Bool, idx: Int, x: Int, y: Int)] = []

	init() {}
	init?(json: String) {
		guard let d = json.data(using: .utf8), let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] else { return nil }
		seq = int(o["seq"])
		seyan = int(o["seyan"])
		state = int(o["st"])
		rec = arr(o["rec"]).compactMap { e in
			let a = arr(e)
			return a.count == 5 ? (int(a[0]), int(a[1]) != 0, int(a[2]), int(a[3]), int(a[4])) : nil
		}
		var count: [String: Int] = [:]
		poles = arr(o["poles"]).enumerated().map { i, e in
			let a = arr(e), area = str(a[safe: 0]), rb = int(a[safe: 3]) != 0
			let c = (count[(rb ? "R" : "") + area] ?? 0) + 1
			count[(rb ? "R" : "") + area] = c
			return Spot(id: i, pole: true, area: area, exp: int(a[safe: 1]), reached: int(a[safe: 2]) != 0, rebirth: rb, nth: (rb ? "R" : "") + "\(c)")
		}
		shrines = arr(o["shrines"]).enumerated().map { i, e in
			let a = arr(e)
			return Spot(id: i, pole: false, area: str(a[safe: 0]), exp: 0, reached: int(a[safe: 1]) != 0, rebirth: false, nth: "")
		}
	}
}

/// The quest guide's arrow (the Quests tab's Track): which way to go for a quest's item (through its
/// steps, if it has any: a hole, a door...), then its giver, from the recorded locations (QuestMark).
/// Of several records of the same kind (and step), the nearest is the one pointed at.
struct QuestTrack: Equatable {
	let key: String		// QuestMark.questKey
	let giver: Bool		// pointing at the giver, else at the item or a step on the way
	let step: Int		// the step pointed at, 1 first; 0 the item / giver itself
	let steps: Int		// how many steps the item has
	let title: String	// whose quest (the giver, or the place for an undiscovered one; a pole's / shrine's area)
	let what: String	// what the item is: "Item", or "Pole" / "Shrine"
	let dist: Int		// steps away, -1 not known
	let angle: Double	// on the screen, degrees clockwise from straight up
	let next: Bool		// Track again goes on to the giver (at the item; else it stops)
	let me: [Int]?		// where you stand, for the map's markers
	let points: [TrackPoint]	// the quest's records, for the map's markers
}

/// A recorded place of the tracked quest, drawn on the maps.
struct TrackPoint: Equatable {
	let x: Int, y: Int
	let kind: String	// "step", "item", "giver"
	let n: Int		// a step's number
	let current: Bool	// the one the arrow points at
}

struct Waypoint: Identifiable {
	let nr: Int	// the server's number: travel with it
	let known: Bool	// found and used in the world
	let name: String, desc: String
	var id: Int { nr }
	var sprite: Int { known ? 4500 + nr : 4533 + nr }
}

/// The open skill tree (mobile_ui.c put_tree): the class tree (which 1) or the contract tree (2).
/// Nodes in the game's order: 0-2 next to the middle (left, top, right), then three past each
/// of them (3-5 past 0, 6-8 past 1, 9-11 past 2).
struct SkillTree {
	struct Node: Identifiable {
		let id: Int
		let icon: Int
		let learned: Bool
		let corrupted: Bool	// a corruptor changed it (the class tree)
		let name: String, desc: String
	}
	var which = 1, have = 0, all = 0, center = 0
	var nodes: [Node] = []

	init(_ o: [String: Any]) {
		which = int(o["which"]); have = int(o["have"]); all = int(o["all"]); center = int(o["center"])
		nodes = arr(o["nodes"]).enumerated().map { i, v in
			let a = arr(v)
			let d = (str(a[safe: 4]) + str(a[safe: 5])).trimmingCharacters(in: .whitespaces)
			return Node(id: i, icon: int(a[safe: 0]), learned: int(a[safe: 1]) != 0, corrupted: int(a[safe: 2]) != 0,
				    name: str(a[safe: 3]).trimmingCharacters(in: .whitespaces), desc: d)
		}
	}

	/// the node a node hangs from (-1: from the middle)
	static func parent(_ n: Int) -> Int { n < 3 ? -1 : (n - 3) / 3 }
	/// the nodes that hang from a node
	static func children(_ n: Int) -> [Int] { n < 3 ? [3 + n * 3, 4 + n * 3, 5 + n * 3] : [] }
	func learned(_ n: Int) -> Bool { nodes[safe: n]?.learned ?? false }
	/// can be allocated now: not yet, the one before it is, and there's a point to spend
	func open(_ n: Int) -> Bool { !learned(n) && (Self.parent(n) < 0 || learned(Self.parent(n))) }
	/// can be de-allocated: nothing past it is allocated
	func removable(_ n: Int) -> Bool { learned(n) && !Self.children(n).contains { learned($0) } }
}

/// The bank (mobile_ui.c put_bank): the depots and accounts of the characters that share yours.
struct Bank {
	struct Account {
		var name = "", rank = "", exp = 0
		var balance = -1	// in silver, -1 not known
		var oneWay = false	// out of your season: what you put there can't come back
	}
	var busy = false	// a deposit or withdrawal is under way
	var cur = -1, going = -1	// the account whose depot is open, the one being opened
	var loading = false	// the list or a balance is still to come
	var noteSeq = 0, note = ""	// what went wrong last
	var accounts: [Account] = []	// while a depot is open; you first
	var account: Account? { accounts[safe: cur] }

	init(_ o: [String: Any]) {
		busy = int(o["busy"]) != 0; cur = int(o["cur"]); going = int(o["go"]); loading = int(o["load"]) != 0
		let n = arr(o["note"]); noteSeq = int(n[safe: 0]); note = str(n[safe: 1])
		accounts = arr(o["ac"]).map { let a = arr($0)
			return Account(name: str(a[safe: 0]), rank: str(a[safe: 1]), exp: int(a[safe: 2]), balance: int(a[safe: 3]), oneWay: int(a[safe: 4]) != 0) }
	}

	/// 12G 30S
	static func coins(_ v: Int) -> String { "\((v / 100).formatted())G" + (v % 100 != 0 ? " \(v % 100)S" : "") }
}

/// The casino table (mobile_ui.c put_casino). The games are played by talking to Yugi, the
/// dealer; the table is read back from what the dealer says in chat.
struct Casino {
	/// what the dealer asks for (acts) and the move the odds favour (tip): CA_* in mobile_ui.c
	enum Act { static let high = 1, low = 2, payout = 4, roll = 8, end = 16, hit = 32, stand = 64, double = 128 }
	var seq = 0	// counts games started
	var game = 0	// 1 High Roller, 2 Snake Eyes, 3 Blackjack
	var live = false, acts = 0, cost = 0
	var result = 0	// how the last game ended: 0 not yet, 1 won, 2 lost, 3 money back
	var won = 0, said = "", mood = 0, busy = false, tokens = 0
	/// High Roller: the dealer's dice, their total, your guess on the roll before (1 higher, 2 lower), the pot, the next multiplier (tenths)
	var dice = [0, 0, 0], roll = 0, prev = 0, guess = 0, pot = 0, mult = 0
	/// Snake Eyes: scores, your turn so far, your last dice, the dealer's last turn (pairs)
	var you = 0, dealer = 0, turn = 0, mine = [0, 0], dealerRolls: [Int] = []
	/// Blackjack: the hands ("A", "10", "K"; "" face down) and totals
	var yourCards: [String] = [], dealerCards: [String] = [], yourTotal = 0, dealerTotal = 0
	var tip = 0, tipWhy = ""

	init(_ o: [String: Any]) {
		seq = int(o["seq"]); game = int(o["game"]); live = int(o["live"]) != 0; acts = int(o["acts"]); cost = int(o["cost"])
		result = int(o["result"]); won = int(o["won"]); said = str(o["said"]); mood = int(o["mood"])
		busy = int(o["busy"]) != 0; tokens = int(o["tokens"])
		let h = ints(o["hr"]) + Array(repeating: 0, count: 8)
		dice = Array(h[0..<3]); roll = h[3]; prev = h[4]; guess = h[5]; pot = h[6]; mult = h[7]
		let e = arr(o["se"])
		you = int(e[safe: 0]); dealer = int(e[safe: 1]); turn = int(e[safe: 2]); mine = [int(e[safe: 3]), int(e[safe: 4])]
		dealerRolls = ints(e[safe: 5])
		let b = arr(o["bj"])
		yourCards = arr(b[safe: 0]).map { str($0) }; dealerCards = arr(b[safe: 1]).map { str($0) }
		yourTotal = int(b[safe: 2]); dealerTotal = int(b[safe: 3])
		let t = arr(o["tip"]); tip = int(t[safe: 0]); tipWhy = str(t[safe: 1])
	}
}

struct GameState {
	var hp = [0, 0], end = [0, 0], mana = [0, 0]
	var name = ""
	var speed = 0, gold = 0, citem = 0, citemStack = 0, points = 0, avail = 0
	var weapon = 0, armor = 0, exp = 0
	var rank = "", rankSprite = 0, rankNext = 0, rankFrom = 0, rankTo = 0	// rankNext: exp to the next rank, 0 at the top
	// pentagram quest, read from the chat log: in the pents, needed for the next solve (0 unknown), lit (-1 unknown)
	var inPents = false, pentNext = 0, pentActive = -1
	// the quest list (ui_quests): 0 never asked, 1 reading, 2 read, 3 no reply; seq counts finished reads
	var questState = 0, questSeq = 0
	/// buff gear: [on, both sets known, wearing 1 the buff gear / 2 the other set / 0 can't tell,
	/// 1 saving / 2 in the buff gear to cast / 0] (mobile_ui.c put_buffgear)
	var buffGear: [Int]?
	var buffGearSets = ""	// the two sets' sprites, for the app to keep ("" none known)
	// the poles and shrines (ui_poles), the same way
	var poleState = 0, poleSeq = 0
	/// the bulk sale (mobile_ui.c bulksell_start): running, items done with, items to sell
	var bulkSell: (on: Bool, done: Int, total: Int) = (false, 0, 0)
	var bsPoints = 0, contractPoints = 0	// Black Stronghold points, contract (Osiris) points
	var shrine = false	// facing the gods' shrine: bag items can be donated
	// /fightback and /spellignore: 1 on, 0 off, -1 not known yet (read from the server's replies)
	var fightback = -1, spellIgnore = -1
	var inv: [[Int]] = []	// [sprite, stack, locked]
	var worn: [[Int]] = []	// [sprite, stack, blocked: the held item can't go here]
	var xbuttons: [(name: String, skill: Int)] = []

	/// A spell button set to a bag slot (100+) or a gear slot (200+): what's in that slot now, [sprite, stack].
	func xbuttonItem(_ n: Int) -> [Int]? { slotItem(xbuttons[safe: n]?.skill ?? -1) }
	func slotItem(_ sk: Int) -> [Int]? {
		guard sk >= 100, sk < 300 else { return nil }	// 300+: a macro
		return sk >= 200 ? (worn[safe: sk - 200] ?? [0, 0]) : (inv[safe: sk - 100] ?? [0, 0, 0])
	}
	/// what a spell button would take now (the skill / item picked with 📌): its skill number (-1 none) and name
	var pick = (skill: -1, name: "")
	var attrs: [StatRow] = []
	var skills: [StatRow] = []
	var gscroll: [Int] = []	// greater scrolls used: attribute points, of (10), skill points, of (one per skill known)
	var meta: [MetaStat] = []
	var buffs: [Int] = []
	var buffLeft: [Int] = []	// per buff, how much is left: 0..16
	var targetNr = 0, target = "", targetBadge = 0	// targetBadge: their rank insignia sprite, 0 not known yet
	var attackNr = 0	// who you're fighting (the server's attack target), 0 none
	var shop = 0, dialog = false, look = false
	var toggles = [0, 0, 0, 0, 0]	// show_proz, show_stats, hide, show_names, show_bars
	var net = 0, exited = false
	var lookInfo = LookInfo()
	var shopInfo: ShopInfo?
	var noteInfo: NoteInfo?
	var waypoints: [Waypoint]?	// the waypoint list is open
	/// the skill trees' points: [class to spend, class in all, contract to spend, contract in all]
	var treePoints = [0, 0, 0, 0]
	var tree: SkillTree?	// a skill tree is open
	var casino: Casino?
	var bank: Bank?

	init?(json: String) {
		guard let data = json.data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
		hp = ints(o["hp"]); end = ints(o["end"]); mana = ints(o["mana"])
		name = str(o["name"])
		speed = int(o["speed"]); gold = int(o["gold"]); citem = int(o["citem"]); citemStack = int(o["citem_s"])
		points = int(o["points"]); avail = int(o["avail"])
		weapon = int(o["weapon"]); armor = int(o["armor"]); exp = int(o["exp"])
		shrine = int(o["shrine"]) != 0
		let fb = ints(o["fight"]); fightback = fb[safe: 0] ?? -1; spellIgnore = fb[safe: 1] ?? -1
		let pk = arr(o["pick"]); pick = (int(pk[safe: 0] ?? -1), str(pk[safe: 1]))
		let p = ints(o["pents"]); inPents = (p[safe: 0] ?? 0) != 0; pentNext = p[safe: 1] ?? 0; pentActive = p[safe: 2] ?? -1
		let qs = ints(o["quests"]); questState = qs[safe: 0] ?? 0; questSeq = qs[safe: 1] ?? 0
		if o["bgear"] != nil { buffGear = ints(o["bgear"]) }
		buffGearSets = str(o["bgear_sets"])
		let ps = ints(o["poles"]); poleState = ps[safe: 0] ?? 0; poleSeq = ps[safe: 1] ?? 0
		let bs = ints(o["bulk"]); if bs.count == 3 { bulkSell = (bs[0] != 0, bs[1], bs[2]) }
		let bo = ints(o["bsos"]); bsPoints = bo[safe: 0] ?? 0; contractPoints = bo[safe: 1] ?? 0
		rank = str(o["rank"]); rankSprite = int(o["rank_spr"]); rankNext = int(o["rank_next"])
		rankFrom = int(o["rank_from"]); rankTo = int(o["rank_to"])
		inv = arr(o["inv"]).map { ints($0) }
		worn = arr(o["worn"]).map { ints($0) }
		xbuttons = arr(o["xb"]).map { let a = arr($0); return (str(a.first), int(a.count > 1 ? a[1] : nil)) }
		attrs = arr(o["attr"]).enumerated().map { i, v in
			let a = arr(v)
			return StatRow(id: i, name: str(a[safe: 0]), value: int(a[safe: 1]), base: int(a[safe: 2]),
				       cost: int(a[safe: 3]), raised: int(a[safe: 4]), show: 1, max: int(a[safe: 5]), greater: int(a[safe: 6]))
		}
		gscroll = ints(o["gscroll"])
		skills = arr(o["skills"]).map { v in
			let a = arr(v)
			return StatRow(id: 100 + int(a[safe: 0]), name: str(a[safe: 1]), value: int(a[safe: 2]), base: int(a[safe: 3]),
				       cost: int(a[safe: 4]), raised: int(a[safe: 5]), show: int(a[safe: 6]),
				       nr: int(a[safe: 7]), used: int(a[safe: 8]) != 0, max: int(a[safe: 9]), greater: int(a[safe: 10]))
		}
		meta = arr(o["meta"]).map { v in
			let a = arr(v)
			return MetaStat(id: int(a[safe: 0]), heading: int(a[safe: 1]) != 0, name: str(a[safe: 2]), value: str(a[safe: 3]),
					affix: str(a[safe: 4]), desc: str(a[safe: 6]), font: int(a[safe: 5]))
		}
		buffs = ints(o["buffs"])
		buffLeft = ints(o["buffl"])
		targetNr = int(o["target_nr"]); target = str(o["target"]); targetBadge = int(o["target_badge"]); attackNr = int(o["attack_nr"])
		shop = int(o["shop"]); dialog = int(o["dialog"]) != 0; look = int(o["look"]) != 0
		toggles = ints(o["toggles"])
		net = int(o["net"]); exited = int(o["exit"]) != 0
		if let sh = o["shp"] as? [String: Any] { shopInfo = ShopInfo(sh) }
		if let n = o["note"] as? [String: Any] { noteInfo = NoteInfo(n) }
		if let w = o["wps"] as? [Any] {
			waypoints = w.map { let a = arr($0); return Waypoint(nr: int(a[safe: 0]), known: int(a[safe: 1]) != 0,
									     name: str(a[safe: 2]), desc: str(a[safe: 3])) }
		}
		treePoints = ints(o["tpts"]) + [0, 0, 0, 0]
		if let t = o["tree"] as? [String: Any] { tree = SkillTree(t) }
		if let c = o["casino"] as? [String: Any] { casino = Casino(c) }
		if let b = o["bank"] as? [String: Any] { bank = Bank(b) }
		if let lk = o["lk"] as? [String: Any] {
			lookInfo = LookInfo(seq: int(lk["seq"]), name: str(lk["name"]), rank: str(lk["rank"]),
					    badge: int(lk["badge"]), sprite: int(lk["sprite"]),
					    hp: ints(lk["hp"]), end: ints(lk["end"]), mana: ints(lk["mana"]), worn: ints(lk["worn"]))
		}
	}
}

extension GameState {
	/// The Combat tab's sections: the general stats, then offense and defense, each split
	/// where the server's "Active Stats" heading starts the numbers of your skills and spells.
	/// A defense stat also on the offense side (Cast Speed, Thorns ...) shows once; headings
	/// with nothing under them are left out.
	var combatGroups: [(title: String, rows: [MetaStat])] {
		var out: [(title: String, rows: [MetaStat])] = []
		var seen = Set<String>()
		for sec in 0..<3 {
			let base = ["General", "Offense", "Defense"][sec]
			var title = base, rows: [MetaStat] = []
			func flush() { if !rows.isEmpty { out.append((title, rows)) }; rows = [] }
			for s in meta where s.section == sec {
				if s.heading {
					flush()
					title = s.name.hasPrefix("Active") ? "\(base) — your skills & spells" : base
				} else if sec != 2 || !seen.contains(s.name) {
					rows.append(s)
					seen.insert(s.name)
				}
			}
			flush()
		}
		return out
	}

	/// Knows Ghost Companion or Shadow Copy: the spell bar gets a third page of companion commands.
	var summoner: Bool { summonSkill != nil }

	/// Blast (or Scorch, its other form), if this character knows it.
	var blastSkill: StatRow? { skills.first { $0.name.hasPrefix("Blast") && $0.base > 0 } }

	/// Identify, if this character knows it (the server sends the row only then; its base is 0).
	var identifySkill: StatRow? { skills.first { $0.nr == 52 } }

	/// The summoning spell this character knows: Ghost Companion, else Shadow Copy.
	var summonSkill: StatRow? {
		let known = { (name: String) in skills.first { $0.name == name && $0.base > 0 } }
		return known("Ghost Companion") ?? known("Shadow Copy")
	}
}

extension Array {
	subscript(safe i: Int) -> Element? { indices.contains(i) ? self[i] : nil }
}

struct LogLine: Identifiable {
	let id: Int
	let font: Int
	let text: String
	var kind = 0	// 0 chat, 1 a notice's first line, 2 the rest of it (mobile_ui.c: is_notice)
	var chan: ChatTab?	// which chat tab besides All shows it (nil: only All)
	var notice: Bool { kind != 0 }
}

/// A tab of the Chat panel: everything, one channel, or the talk with one player.
enum ChatTab: Hashable {
	case all, shout, local, group, dm(String)

	var label: String {
		switch self {
		case .all: return "All"
		case .shout: return "Shout"
		case .local: return "Local"
		case .group: return "Group"
		case .dm(let n): return n
		}
	}

	/// what a line typed on this tab is sent with (the server's #shout, #gtell, #tell)
	var prefix: String {
		switch self {
		case .shout: return "/shout "
		case .group: return "/gtell "
		case .dm(let n): return "/tell \(n) "
		default: return ""
		}
	}

	var peer: String? { if case .dm(let n) = self { return n }; return nil }
}

/// Sorts chat lines into channels by the server's wording (svr_do.c: do_tell,
/// do_gtell, do_shout, do_area_say1). A long message the game wrapped onto more
/// lines keeps its channel until the closing quote.
struct ChatSorter {
	private var carry: ChatTab?
	private var carried = 0

	mutating func sort(_ l: LogLine) -> ChatTab? {
		if l.notice { carry = nil; return nil }
		let t = l.text.trimmingCharacters(in: .whitespaces)
		if let tab = Self.match(l.font, t) {
			carry = t.contains("\"") && !t.hasSuffix("\"") ? tab : nil
			carried = 0
			// an invite wrapped onto a second line ("group."): just that one more line
			if Self.inviter(t) != nil { carry = t.hasSuffix("group.") ? nil : tab; carried = 3 }
			return tab
		}
		guard let c = carry else { return nil }
		carried += 1
		if t.hasSuffix("\"") || carried >= 4 { carry = nil }
		return c
	}

	/// the text before sep, if it looks like a name (no quotes, not too long)
	private static func lead(_ t: String, _ sep: String) -> String? {
		guard let r = t.range(of: sep) else { return nil }
		let n = String(t[..<r.lowerBound])
		return !n.isEmpty && n.count <= 40 && !n.contains("\"") ? n : nil
	}

	static let groupNews = [" added to your group.", " removed from your group.", "Two way group established.",
	                        "You are now part of ", "You are no longer part of ", "Inactive player removed from your group.",
	                        "You don't have a group to talk to!"]

	/// an incoming tell's sender and words: `NAME tells you: "..."` (font 7; Somebody when you can't see them)
	static func tell(_ font: Int, _ text: String) -> (from: String, text: String)? {
		let t = text.trimmingCharacters(in: .whitespaces)
		guard font == 7, let n = lead(t, " tells you: \""), let r = t.range(of: " tells you: \"") else { return nil }
		return (n, unquote(String(t[r.upperBound...])))
	}

	static func unquote(_ t: String) -> String {
		let t = t.trimmingCharacters(in: .whitespaces)
		return t.hasSuffix("\"") ? String(t.dropLast()) : t
	}

	/// who asked you into their group: the server's `Use "#group NAME" to add her/him to your group.`
	/// (svr_do.c: do_group), sent when someone adds you and you haven't added them. The game wraps
	/// log lines at 48 letters (engine.c: tlog), so this is usually only its first line.
	static func inviter(_ text: String) -> String? {
		let t = text.trimmingCharacters(in: .whitespaces)
		let pre = "Use \"#group ", post = "\" to add her/him to your group."
		guard t.hasPrefix(pre) else { return nil }
		let rest = t.dropFirst(pre.count)
		guard let q = rest.firstIndex(of: "\"") else { return nil }
		let n = String(rest[..<q]), tail = String(rest[q...])
		guard !n.isEmpty, !n.contains(" "), tail.count >= 4, post.hasPrefix(tail) else { return nil }
		return n
	}

	static func match(_ font: Int, _ t: String) -> ChatTab? {
		if font == 7, let n = lead(t, " tells you: \"") {
			return n == "Somebody" ? .local : .dm(n)
		}
		if t.hasPrefix("Told the group: \"") { return .group }
		if t.hasPrefix("Told "), let n = lead(String(t.dropFirst(5)), ": \""), !n.contains(" ") { return .dm(n) }
		if lead(t, " group-tells: \"") != nil { return .group }
		if lead(t, " shouts: \"") != nil { return .shout }
		if groupNews.contains(where: { t.contains($0) }) || inviter(t) != nil { return .group }
		if let n = lead(t, ": \""), !n.contains(":") { return .local }
		return nil
	}
}

/// A player in the #who list.
struct WhoEntry: Identifiable, Equatable {
	var id: String { name }
	let rank: String
	let name: String	// cut to 10 letters by the server; #tell and #group take the start of a name
	let area: String
	var staff = false
}

/// Someone in your group (#group): acknowledged when they added you back.
struct GroupMember: Identifiable, Equatable {
	var id: String { name }
	let name: String
	var acked = true
	var hp = "", end = "", mana = ""
}

/// A short message about you (an item you got, a spell on you, exhaustion...),
/// shown briefly over the map instead of in the last lines of chat.
struct Toast: Identifiable, Equatable {
	let id: Int
	let font: Int
	var text: String
}

/// An item's description, shown on the main screen instead of only in chat.
/// The server sends it as ordinary chat lines (look_driver), so the lines that
/// arrive right after a 🔍 are caught (see GameModel.catchLook).
struct ItemCard: Identifiable {
	let id = UUID()
	var sprite: Int
	var source: ItemSource?	// the slot it was looked at in: the card's buttons act on it
	var title: String?
	var lines: [LogLine] = []
}

/// Where an item on the card was looked at
enum ItemSource: Equatable {
	case inv(Int), worn(Int)	// backpack, equipment
	case ware(Int), depot(Int)	// a shop's or grave's wares, a depot slot
	case shopInv(Int)		// your backpack beside a shop or depot
	case smith(Int)			// a blacksmith slot
}

struct LoginState {
	var race = 1, sex = 1, gamemode = 0, season = 1
	var sound = false, shadow = false, dark = false, existing = false, busy = false
	var dev = false	// Server: the Dev one at host, not the live one
	var bundle = false	// Load bundle brought settings: take them (web_login_bundle_take)
	var lib = 0	// changes whenever the in-app character library does (web_login_chars)
	var account = "", classname = "", name = "", pass = "", desc = "", status = "", host = ""
	var display = [0, 0, 0, 0, 0]	// show_proz, show_stats, hide, show_names, show_bars (as GameState.toggles)

	init?(json: String) {
		guard let data = json.data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
		race = int(o["race"]); sex = int(o["sex"]); gamemode = int(o["gamemode"]); season = int(o["season"])
		sound = int(o["sound"]) != 0; shadow = int(o["shadow"]) != 0; dark = int(o["dark"]) != 0
		existing = int(o["existing"]) != 0; busy = int(o["busy"]) != 0; dev = int(o["dev"]) != 0
		bundle = int(o["bundle"]) != 0
		lib = int(o["lib"])
		account = str(o["account"]); classname = str(o["classname"])
		name = str(o["name"]); pass = str(o["pass"]); desc = str(o["desc"]); status = str(o["status"]); host = str(o["host"])
		display = ints(o["display"])
	}
}

/// A character kept in the app (launcher.c web_login_chars): every one played here is,
/// so the login screen can switch between them without the Files app.
struct CharEntry: Identifiable, Equatable {
	var id: String { file }
	var file = "", name = "", classname = ""
	var hard = false, legacy = false, current = false
	var saved = Date.distantPast

	static func list(json: String) -> [CharEntry] {
		guard let data = json.data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
		      let a = o["chars"] as? [[String: Any]] else { return [] }
		return a.map { c in
			var e = CharEntry()
			e.file = str(c["file"]); e.name = str(c["name"]); e.classname = str(c["class"])
			e.hard = int(c["hard"]) != 0; e.legacy = int(c["legacy"]) != 0; e.current = int(c["current"]) != 0
			e.saved = Date(timeIntervalSince1970: TimeInterval(int(c["saved"])))
			return e
		}
	}
}

struct MenuItem: Identifiable {
	let id = UUID()
	let icon: String
	let label: String
	var danger = false
	let act: () -> Void
}

struct ContextMenu: Identifiable {
	let id = UUID()
	let title: String
	let items: [MenuItem]
	var at: CGPoint?	// beside this point (window coordinates), or centered
}

enum Sheet: String { case bag, hero, chat, map, look, shop, note, wps, tree, casino, settings, guide }

/// A page of the Gear Guide: a server command that lists gear and what it needs
/// (svr_do.c: do_listweapons, do_listarmors, do_listbelts, do_listrings, do_listtarots).
struct GuideTopic: Identifiable, Hashable {
	var id: String { cmd }
	let cmd: String
	let label: String
	var skills: [String] = []	// the skills a "Skill" column means
}

enum GuideCategory: String, CaseIterable {
	case weapons = "Weapons", armor = "Armor", belts = "Belts", rings = "Rings", tarot = "Tarot"

	var topics: [GuideTopic] {
		switch self {
		case .weapons:
			let w: [(String, String, [String])] = [
				("claw", "Claw", ["Hand to Hand"]), ("dagger", "Dagger", ["Dagger"]), ("staff", "Staff", ["Staff"]),
				("spear", "Spear", ["Dagger", "Staff"]), ("shield", "Shield", ["Shield"]), ("sword", "Sword", ["Sword"]),
				("dualsword", "Dual Sword", ["Dual Wield"]), ("axe", "Axe", ["Axe"]),
				("twohander", "Two-Hander", ["Two-Handed"]), ("greataxe", "Greataxe", ["Axe", "Two-Handed"]),
			]
			return w.map { GuideTopic(cmd: "/weapon \($0.0)", label: $0.1, skills: $0.2) }
		case .armor: return [GuideTopic(cmd: "/armor", label: "Armor")]
		case .belts: return [GuideTopic(cmd: "/belt", label: "Belts")]
		case .rings:
			return ["Diamond", "Sapphire", "Ruby", "Amethyst", "Topaz", "Emerald", "Spinel", "Citrine", "Opal",
			        "Aquamarine", "Beryl", "Zircon", "Sphalerite"].map { GuideTopic(cmd: "/ring \($0.lowercased())", label: $0) }
		case .tarot:
			return ["Fool · Magician", "Priestess · Empress", "Emperor · Hierophant", "Lovers · Chariot", "Strength · Hermit",
			        "Wheel · Justice", "Hanged Man · Death", "Temperance · Devil", "Tower · Star", "Moon · Sun",
			        "Judgement · World"].enumerated().map { GuideTopic(cmd: "/tarot \($0.offset * 2)", label: $0.element) }
		}
	}
}

/// A skill or item was selected for a spell button: the whole bar pops up to pick one.
struct Assign {
	let title: String
	var sprite = 0
}

/// One of the six macro buttons, the spell bar's sixth column (two per page:
/// slot = page × 2 + row). The player names it and picks the skills, in order,
/// and who they're cast on (Settings); mobile_ui.c (ui_macro) casts them one
/// after another.
struct MacroDef: Codable, Equatable {
	var name: String
	var who: Int		// who it selects first: 0 yourself, 1 no one (your target as it is),
				// 2 your Ghost Companion, 3 the nearest enemy (mobile_ui.c macro_run)
	var skills: [Int]	// the server's skill numbers, in order
	var unselect = false	// select no one when it's done

	static let whoNames = ["Self", "Target", "Companion", "Enemy"]	// the picker
	static let whoText = ["yourself", "your target", "your companion", "the nearest enemy"]
	static let maxSkills = 12
	static let light = 50	// everyone can cast Light, learned or not: it isn't in the Hero list

	init(name: String, who: Int, skills: [Int], unselect: Bool = false) {
		self.name = name; self.who = who; self.skills = skills; self.unselect = unselect
	}
	init(from d: Decoder) throws {	// saved before "unselect" was there
		let c = try d.container(keyedBy: CodingKeys.self)
		name = try c.decode(String.self, forKey: .name)
		who = try c.decode(Int.self, forKey: .who)
		skills = try c.decode([Int].self, forKey: .skills)
		unselect = try c.decodeIfPresent(Bool.self, forKey: .unselect) ?? false
	}

	// Bless 21, Protect 17, Enhance 18, Haste 47, Magic Shield 11, Heal 26
	static let respellOther = MacroDef(name: "Respell Other", who: 1, skills: [21, 17, 18])
	static let respellSelf = MacroDef(name: "Respell Self", who: 0, skills: [21, 17, 18, 47, 11], unselect: true)
	static let defaults: [MacroDef] = [
		respellOther, respellSelf,
		respellOther, respellSelf,
		MacroDef(name: "Respell Summon", who: 2, skills: [21, 17, 18]),
		MacroDef(name: "Heal Summon", who: 2, skills: [26]),
	]

	var icon: String { skills == [26] ? "💚" : "🔁" }
}

/// One choice of a long-press radial menu: just an icon.
struct RadialItem: Identifiable {
	let id = UUID()
	let icon: String
	var danger = false
	var tint: Color? = nil	// its outline: what it goes for, in the colour of its box on the map (RadialItem.someone ...)
	let act: () -> Void

	// the target boxes' colours (mobile.c draw_aim)
	static let someone = Color(red: 1, green: 90 / 255, blue: 70 / 255)
	static let item = Color(red: 120 / 255, green: 220 / 255, blue: 1)
	static let tile = Color(red: 1, green: 200 / 255, blue: 60 / 255)

	/// Where this kind of choice always sits in the ring (Radial.slots), so the
	/// player's finger learns the way: a choice that doesn't apply leaves its
	/// spot empty instead of the others moving round.
	var slot: Int { Radial.slot(icon) }
}

/// Long-press menu: the choices sit in a ring around the finger; drag onto one
/// and let go to do it. Letting go anywhere else does nothing.
struct Radial {
	let owner: String	// what opened it ("map", "inv3", ...)
	let center: CGPoint	// window coordinates
	let items: [RadialItem]
	let positions: [CGPoint]
	var hover: UUID?
	var finger: CGPoint?

	static let iconSize: CGFloat = 52
	static let radius: CGFloat = 84

	/// Eight spots around the finger, clockwise from the top, each for one kind of choice:
	static let slots = 8
	static func slot(_ icon: String) -> Int {
		switch icon {
		case "✋", "🔄", "📥", "📤", "⬇️": return 1		// top right: in your hand (take, swap, put here, take off, drop)
		case "🔍", "📖": return 2				// right: look at the item / skill
		case "🎯", "🚫", "📌", "🔟": return 3		// bottom right: aim (spell target), pin to a spell button, buy ten
		case "🚶": return 4					// bottom: walk here
		case "⤵️", "💰", "✂️", "🏦": return 5		// bottom left: face this way; sell, split, store in the depot
		case "⚔️", "🎁", "🙏", "🗑️": return 6		// left: attack, give away, donate, destroy
		case "👁️": return 7					// top left: look at the character
		default: return 0					// top: use it (use, cast, buy, macros, companion commands...)
		}
	}
}

@MainActor
final class GameModel: ObservableObject {
	static let shared = GameModel()

	@Published var loginVisible = false
	@Published var gameVisible = false
	@Published var login: LoginState?
	@Published var chars: [CharEntry] = []	// the characters kept in the app (pollLogin)
	private var charsSeen = -1
	@Published var st: GameState?
	/// Controls drawn over the map (window coordinates): a touch that starts on one never reaches the map.
	var mapBlockers: [String: CGRect] = [:]
	/// Areas a control's gesture just took a touch in (window coordinates, when):
	/// a map touch that started there ends without a tap (TouchSurfaceView).
	var mapClaims: [(rect: CGRect, at: TimeInterval)] = []
	func claimMapTouch(_ rect: CGRect) {
		let now = ProcessInfo.processInfo.systemUptime
		mapClaims.removeAll { now - $0.at > 3 }
		mapClaims.append((rect, now))
	}
	@Published var log: [LogLine] = []
	/// The six macro buttons, as the player set them up (Settings); remembered.
	@Published var macros: [MacroDef] = GameModel.loadMacros() {
		didSet { if let d = try? JSONEncoder().encode(macros) { UserDefaults.standard.set(d, forKey: "macros") } }
	}
	private static func loadMacros() -> [MacroDef] {
		guard let d = UserDefaults.standard.data(forKey: "macros"),
		      let list = try? JSONDecoder().decode([MacroDef].self, from: d),
		      list.count == MacroDef.defaults.count else { return MacroDef.defaults }
		return list
	}
	/// The Attack button is a Blast button (triple-tap it to switch); remembered.
	@Published var blastMode = UserDefaults.standard.bool(forKey: "blastMode") {
		didSet { UserDefaults.standard.set(blastMode, forKey: "blastMode") }
	}
	/// The Use button is a Pent button (triple-tap it to switch); remembered.
	@Published var pentMode = UserDefaults.standard.bool(forKey: "pentMode") {
		didSet { UserDefaults.standard.set(pentMode, forKey: "pentMode") }
	}

	/// Chat (Settings): answer a group invite by adding them back (#group NAME) right away; remembered.
	@Published var autoGroup = UserDefaults.standard.bool(forKey: "autoGroup") {
		didSet { UserDefaults.standard.set(autoGroup, forKey: "autoGroup") }
	}
	/// Chat (Settings): a tell that comes in while the app is in the background shows as a notification; remembered, on at first.
	@Published var notifyTells = UserDefaults.standard.object(forKey: "notifyTells") as? Bool ?? true {
		didSet { UserDefaults.standard.set(notifyTells, forKey: "notifyTells"); if notifyTells { TellNotes.shared.ask() } }
	}
	/// iPad held sideways: play with a touchpad (under the chat) that moves a cursor
	/// over the map, and Shift / Ctrl / Alt keys where the minimap was (Settings); remembered.
	@Published var touchpadMode = UserDefaults.standard.bool(forKey: "touchpadMode") {
		didSet { UserDefaults.standard.set(touchpadMode, forKey: "touchpadMode") }
	}
	/// How loud the game's sounds play, 0...100 (Settings); remembered.
	@Published var volume = UserDefaults.standard.object(forKey: "volume") as? Int ?? 100 {
		didSet { UserDefaults.standard.set(volume, forKey: "volume"); sound_set_volume(Int32(volume)) }
	}
	/// The touchpad is in use: switched on, and an iPad held sideways.
	var touchpad: Bool { touchpadMode && wide }
	/// The touchpad's cursor over the map (window points); nil: not shown.
	@Published private(set) var cursor: CGPoint?
	/// Shift 1, Ctrl 2, Alt 4: held down now, on for the next click, or locked on (tap the key: off → next click → locked → off)
	@Published private(set) var modHeld = 0
	@Published private(set) var modOnce = 0
	@Published private(set) var modLocked = 0
	var mods: Int { modHeld | modOnce | modLocked }
	private var modDownAt: [Int: TimeInterval] = [:]
	private var clickedWhileHeld = false
	@Published var sheet: Sheet? {
		didSet {
			if gameSwitch { return }	// the game opened / closed a window itself
			// the Shop panel went away (✕, a tap outside, another panel...): close the game's shop too
			if oldValue == .shop, sheet != .shop, gameVisible, st?.shopInfo != nil {
				ui_queue(Op.shopClose.rawValue, 0, 0, 0)
			}
			// ... and the notice panel: like the window's ✕ (a closed new player notice skips the tutorials)
			if oldValue == .note, sheet != .note, gameVisible, st?.noteInfo != nil {
				ui_queue(Op.note.rawValue, Int32(NoteButton.close.rawValue), 0, 0)
			}
			// ... and the waypoint list
			if oldValue == .wps, sheet != .wps, gameVisible, st?.waypoints != nil {
				ui_queue(Op.wpsClose.rawValue, 0, 0, 0)
			}
			// ... and the skill tree
			if oldValue == .tree, sheet != .tree, gameVisible, st?.tree != nil {
				ui_queue(Op.tree.rawValue, 0, 0, 0)
			}
		}
	}
	@Published var drawerOpen = false
	/// the Character panel's tab: 0 stats, 1 quests; remembered while the app runs
	@Published var heroTab = 0
	/// the quests you haven't done (the Quests tab), as of the last read
	@Published private(set) var quests = QuestList()
	/// the poles and Seyan shrines (the Poles and Shrines tabs), as of the last read
	@Published private(set) var poles = PoleList()
	/// the Poles and Shrines tabs' Show reached; remembered
	@Published var showReached = UserDefaults.standard.bool(forKey: "showReached") {
		didSet { UserDefaults.standard.set(showReached, forKey: "showReached") }
	}
	/// the Quests tab's Record switch: each quest shows buttons that save where its giver / item is; remembered
	@Published var questRecord = UserDefaults.standard.bool(forKey: "questRecord") {
		didSet { UserDefaults.standard.set(questRecord, forKey: "questRecord") }
	}
	/// the Quests tab lists the done quests too (greyed), so one turned in before it was recorded can still be
	@Published var questShowDone = UserDefaults.standard.bool(forKey: "questShowDone") {
		didSet { UserDefaults.standard.set(questShowDone, forKey: "questShowDone") }
	}
	/// the quest locations in use (QuestMark): the game's own (questDefault) or the player's, which
	/// are kept in a file between runs. Any change (changeQuestMarks) makes them the player's.
	@Published private(set) var questMarks: [QuestMark] = GameModel.questDefaultAtStart ? GameModel.defaultQuestMarks : GameModel.loadQuestMarks()
	/// the login screen's Use default quest data; turned off by any change to the locations, remembered
	@Published private(set) var questDefault = GameModel.questDefaultAtStart
	/// the quest being tracked (QuestMark.questKey) and whether it's on to the giver; remembered
	@Published private(set) var trackKey = UserDefaults.standard.string(forKey: "trackKey") {
		didSet { UserDefaults.standard.set(trackKey, forKey: "trackKey") }
	}
	@Published private(set) var trackGiver = UserDefaults.standard.bool(forKey: "trackGiver") {
		didSet { UserDefaults.standard.set(trackGiver, forKey: "trackGiver") }
	}
	/// the arrow on the map (nil: nothing tracked)
	@Published private(set) var track: QuestTrack?
	/// what the login screen's Import quest data did
	@Published var questImportNote: String?
	@Published var menu: ContextMenu?	// confirmations
	@Published var radial: Radial?
	@Published var assign: Assign?	// picking a spell button for the selected skill / item
	@Published var hint: String?
	@Published var spellPage = 0
	@Published var mapImage: UIImage?
	@Published var mapSize = 160	// tiles across the Map panel
	/// how far the Map panel's middle is from you (dragged: ui_map_pan), in tiles across and down; back to 0 when you move
	@Published private(set) var mapPan = [0, 0]
	@Published var dockMapImage: UIImage?
	@Published var dockMapSize = 96	// tiles across the iPad's docked minimap
	@Published var itemCard: ItemCard?
	@Published private(set) var cardLines = Set<Int>()	// log line ids shown on the card (not in the mini chat)
	@Published private(set) var toasts: [Toast] = []
	// the Chat panel's tabs (remembered while the app runs)
	@Published var chatTab: ChatTab = .all
	@Published var dmTabs: [String] = []
	@Published var unread = Set<ChatTab>() {
		didSet { if !unread.contains(.group) && groupInvite != nil { groupInvite = nil } }	// the Group tab was read
	}
	/// someone asked you into their group and you haven't looked at the Group tab since (the Chat button's red badge)
	@Published private(set) var groupInvite: String?
	@Published var chatWho = false	// the online list instead of the chat
	@Published private(set) var who: [WhoEntry] = []
	@Published private(set) var whoTotal = 0
	@Published private(set) var group: [GroupMember] = []
	@Published private(set) var whoBusy = false
	@Published private(set) var quietLines = Set<Int>()	// replies to our own #who / #group / guide commands, not shown in the chat
	// the Gear Guide: the page shown, and the server's replies (kept between runs)
	@Published var guideCat: GuideCategory = .weapons
	@Published var guidePick: [GuideCategory: String] = [:]
	@Published private(set) var guide: [String: [LogLine]] = GameModel.loadGuide()
	@Published private(set) var guideBusy: String?

	var screenSize = CGSize.zero {
		willSet { if newValue != screenSize { objectWillChange.send() } }	// a turn of the phone re-lays out the spell bar
		didSet { if screenSize != oldValue { updateInsets() } }
	}
	/// Wider than tall: the spell bar is one row across the bottom.
	var landscape: Bool { screenSize.width > screenSize.height }
	/// An iPad held sideways: the map leaves its corners free, so the bag, minimap,
	/// a longer chat and the panel buttons sit there (GameView: WideHUD).
	var wide: Bool { UIDevice.current.userInterfaceIdiom == .pad && landscape && screenSize.height >= 600 }
	var sheetWidth: CGFloat {
		// narrow (phone portrait): nearly the whole width, leaving a strip to tap to close
		if screenSize.width < 500 { return max(260, screenSize.width - 36) }
		return min(560, max(260, screenSize.width - 150))
	}

	private var timer: Timer?
	private var lastState = ""
	private var lastLogin = ""
	private var logN = 0
	private var lookSeen: Int?	// look_seq already shown
	private var shopWasOpen = false
	private var noteWasOpen = false
	private var wpsWasOpen = false
	private var treeWasOpen = false
	private var casinoSeq = -1	// games started, as last seen (-1: not yet): a new one opens the Casino panel
	private var bankNote = -1	// the last of the bank's notes shown (-1: none looked at yet)
	private var gameSwitch = false
	private var hintToken = 0
	private var lookAsked: (sprite: Int, source: ItemSource?, at: Date)?	// a look at an item was sent
	private var lookStart: Date?, lookLast: Date?	// the card is still collecting lines
	private var sorter = ChatSorter()
	private var sent: (tab: ChatTab, at: Date)?	// the last line sent from a channel tab: its errors go there too
	private var whoAsked: Date?, groupAsked: Date?
	private var reading: (what: Int, quiet: Bool, at: Date)?	// 1 the #who list, 2 the #group list
	private var whoBuf: [WhoEntry] = [], groupBuf: [GroupMember] = []
	private var guideAsk: (cmd: String, at: Date)?
	private var guideRead: (cmd: String, last: Date, lines: [LogLine])?
	private var guideFresh = Set<String>()	// asked the server this run
	private var guideWant: String?	// asked for while another page was coming: next

	private init() {
		sound_set_volume(Int32(volume))
	}

	// MARK: - shown by the game

	func showLogin(_ on: Bool) {
		loginVisible = on
		if on { pollLogin() }
		updateTimer()
	}

	func showGame(_ on: Bool) {
		gameVisible = on
		UIApplication.shared.isIdleTimerDisabled = on	// no screen lock while playing
		if on {
			// Not poll() here: this is called just before engine() starts and sets up
			// what ui_state() reads. The timer polls once the game loop is running.
			lastState = ""
			updateInsets()
			if notifyTells { TellNotes.shared.ask() }	// while the player is here to answer (only the first time asks)
		} else {
			sheet = nil
			menu = nil
			drawerOpen = false
			closeItemCard()
			st = nil
			shopWasOpen = false
			noteWasOpen = false
			wpsWasOpen = false
			treeWasOpen = false
			casinoSeq = -1
			bankNote = -1
			Background.shared.gameEnded()
		}
		updateTimer()
	}

	private func updateTimer() {
		let want = loginVisible || gameVisible
		if want && timer == nil {
			let t = Timer(timeInterval: 0.2, repeats: true) { _ in
				MainActor.assumeIsolated { GameModel.shared.tick() }
			}
			RunLoop.main.add(t, forMode: .common)
			timer = t
		} else if !want {
			timer?.invalidate()
			timer = nil
		}
	}

	private func tick() {
		if gameVisible { poll() }
		// the login status line also tells how reconnecting goes
		if loginVisible || (st?.net ?? 0) != 0 { pollLogin() }
	}

	// MARK: - reading the game

	func poll() {
		guard gameVisible, let p = ui_state() else { return }
		let j = String(cString: p)
		if j != lastState, let s = GameState(json: j) {
			lastState = j
			st = s
			buffGearSync()
			if s.questSeq != quests.seq, let q = ui_quests(), let ql = QuestList(json: String(cString: q)) { quests = ql }
			if s.poleSeq != poles.seq, let p = ui_poles(), let pl = PoleList(json: String(cString: p)) { poles = pl; notePoleRead(pl) }
			// at login: the poles read once, quietly, as the "before" finds are told from (mobile_ui.c pole_tell)
			if poleBaseAsked != s.name, !s.name.isEmpty {
				poleBaseAsked = s.name
				q(.poles, 2)
			}
			// looked at someone: show them in the Look panel
			let seq = s.lookInfo.seq
			if let seen = lookSeen, seq != seen, seq != 0, sheet != .look {
				sheet = .look
				drawerOpen = false
				updateInsets()
			}
			lookSeen = seq
			// a shop, grave or depot or a notice opened (or the game closed it: walked away, ...)
			let shopOpen = s.shopInfo != nil, noteOpen = s.noteInfo != nil, wpsOpen = s.waypoints != nil, treeOpen = s.tree != nil
			var opened: Sheet?
			if shopOpen && !shopWasOpen { opened = .shop }
			if wpsOpen && !wpsWasOpen { opened = .wps }
			if treeOpen && !treeWasOpen { opened = .tree }
			// a casino game started (from the panel or typed in the chat): its table
			if let c = s.casino {
				if casinoSeq >= 0 && c.seq != casinoSeq && sheet != .casino { opened = .casino }
				casinoSeq = c.seq
			}
			// the bank turned something down (mobile_ui.c bank_note)
			if let b = s.bank {
				if bankNote >= 0 && b.noteSeq != bankNote && !b.note.isEmpty { showHint("🏦 " + b.note) }
				bankNote = b.noteSeq
			}
			if noteOpen && !noteWasOpen { opened = .note }
			let closed = (sheet == .shop && !shopOpen) || (sheet == .note && !noteOpen) || (sheet == .wps && !wpsOpen)
				|| (sheet == .tree && !treeOpen)
			shopWasOpen = shopOpen
			noteWasOpen = noteOpen
			wpsWasOpen = wpsOpen
			treeWasOpen = treeOpen
			gameSwitch = true
			defer { gameSwitch = false }
			if let opened {
				sheet = opened
				drawerOpen = false
				assign = nil
				Haptics.tap()
				updateInsets()
			} else if closed {
				// back to the other game window if one is still open
				sheet = noteOpen ? .note : shopOpen ? .shop : wpsOpen ? .wps : treeOpen ? .tree : nil
				updateInsets()
			}
		}
		finishGuide()
		trackPoll()
		pollLog()
		if sheet == .map { refreshMap() }
		if wide && !touchpad { refreshDockMap() }	// touchpad mode: the Shift / Ctrl / Alt keys are there instead
		if touchpad { refreshDiamond() }
	}

	/// The map's playfield in the window (top, right, bottom, left corners): touchpad
	/// mode keeps the pad and the keys in the black beyond it. It changes with the zoom.
	@Published private(set) var diamond: [CGPoint] = []

	func refreshDiamond() {
		var xy = [Float](repeating: 0, count: 8)
		ui_view_diamond(&xy)
		let d = (0..<4).map { CGPoint(x: CGFloat(xy[2 * $0]), y: CGFloat(xy[2 * $0 + 1])) }
		if d.count != diamond.count || zip(d, diamond).contains(where: { abs($0.x - $1.x) > 0.5 || abs($0.y - $1.y) > 0.5 }) {
			diamond = d
		}
	}

	func refreshDockMap() {
		guard let p = ui_minimap(Int32(dockMapSize)) else { return }
		dockMapImage = rgbaImage(p)
	}

	func zoomDockMap(_ step: Int) {
		let sizes = [48, 64, 96, 128, 160, 224]
		let i = sizes.firstIndex(of: dockMapSize) ?? 2
		dockMapSize = sizes[min(max(i + step, 0), sizes.count - 1)]
		refreshDockMap()
	}

	func refreshMap() {
		guard let p = ui_minimap_view(Int32(mapSize)) else { return }
		mapImage = rgbaImage(p)
		let pan = [Int(ui_map_pan(2, 0, 0)), Int(ui_map_pan(3, 0, 0))]
		if pan != mapPan { mapPan = pan }
	}

	/// drag the Map panel: its middle col tiles across and row down from you (0, 0: back to you)
	func panMap(_ col: Int, _ row: Int) {
		if col == 0 && row == 0 { _ = ui_map_pan(0, 0, 0) } else { _ = ui_map_pan(1, Int32(col), Int32(row)) }
		refreshMap()
	}

	func zoomMap(_ step: Int) {
		let sizes = [64, 96, 128, 160, 224, 320, 448]
		let i = sizes.firstIndex(of: mapSize) ?? 3
		mapSize = sizes[min(max(i + step, 0), sizes.count - 1)]
		refreshMap()
	}

	private func pollLog() {
		guard let p = ui_log(Int32(logN)), let data = String(cString: p).data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
		let n = int(o["n"])
		if n == logN { return }
		logN = n
		var lines = log
		let new = arr(o["lines"])
		var id = (lines.last?.id ?? 0) + 1
		var added: [LogLine] = []
		for l in new {
			let a = arr(l)
			var line = LogLine(id: id, font: int(a[safe: 0]), text: str(a[safe: 1]), kind: int(a[safe: 2]))
			line.chan = sorter.sort(line)
			added.append(line)
			id += 1
		}
		readLists(&added)
		readGuide(&added)
		sortChat(&added)
		lines += added
		log = Self.trimLog(lines)
		if let first = lines.first?.id, quietLines.contains(where: { $0 < first }) { quietLines = quietLines.filter { $0 >= first } }
		catchLook(added)
		showToasts(added)
	}

	// MARK: - gear guide

	var guideTopic: GuideTopic {
		let list = guideCat.topics
		return list.first { $0.cmd == guidePick[guideCat] } ?? list[0]
	}

	/// Ask the server for a guide page, once a run (or again with force); the reply is read quietly.
	func loadGuide(_ cmd: String, force: Bool = false) {
		if guideFresh.contains(cmd) && !force { return }
		if guideRead != nil || (guideAsk.map { Date().timeIntervalSince($0.at) < 3 } ?? false) { guideWant = cmd; return }	// one at a time
		guideWant = nil
		guideFresh.insert(cmd)
		guideAsk = (cmd, Date())
		guideBusy = cmd
		sayAloud(cmd)
		DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) { [weak self] in
			guard let self, self.guideBusy == cmd, self.guideRead == nil else { return }
			self.guideBusy = nil
			self.guideAsk = nil
			self.guideFresh.remove(cmd)
			if self.guide[cmd] == nil { self.showHint("No answer from the server; try again") }
			self.nextGuide()
		}
	}

	/// The reply starts with "Now listing ..." (a tarot page with a card's name) and comes in one go.
	private func readGuide(_ added: inout [LogLine]) {
		let now = Date()
		for l in added where !l.notice && l.chan == nil && !quietLines.contains(l.id) {
			let t = l.text.trimmingCharacters(in: .whitespaces)
			if var r = guideRead {
				r.lines.append(l)
				r.last = now
				guideRead = r
				quietLines.insert(l.id)
			} else if let ask = guideAsk, now.timeIntervalSince(ask.at) < 3 {
				if t.hasPrefix("Now listing") || (ask.cmd.hasPrefix("/tarot") && t.hasSuffix(":")) {
					guideAsk = nil
					guideRead = (ask.cmd, now, [l])
					quietLines.insert(l.id)
				} else if t.hasPrefix("Oops, you're a bit too fast") {
					guideAsk = nil
					guideBusy = nil
					guideFresh.remove(ask.cmd)
					nextGuide()
				}
			}
		}
	}

	private func finishGuide() {
		guard let r = guideRead, Date().timeIntervalSince(r.last) > 0.4 else { return }
		guideRead = nil
		guideBusy = nil
		var lines = r.lines
		while let l = lines.last, l.text.trimmingCharacters(in: .whitespaces).isEmpty { lines.removeLast() }
		guide[r.cmd] = lines
		let d = guide.mapValues { $0.map { [String($0.font), $0.text] } }
		if let data = try? JSONEncoder().encode(d) { UserDefaults.standard.set(data, forKey: "guide") }
		nextGuide()
	}

	private func nextGuide() {
		guard let w = guideWant else { return }
		guideWant = nil
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { [weak self] in self?.loadGuide(w) }
	}

	private static func loadGuide() -> [String: [LogLine]] {
		guard let d = UserDefaults.standard.data(forKey: "guide"),
		      let g = try? JSONDecoder().decode([String: [[String]]].self, from: d) else { return [:] }
		return g.mapValues { $0.enumerated().map { LogLine(id: $0.offset, font: Int($0.element[safe: 0] ?? "") ?? 1, text: $0.element[safe: 1] ?? "") } }
	}

	// MARK: - chat channels

	/// The log keeps the newest `logMax` lines, and besides them the newest `chanMax` lines of shout,
	/// group and tells, so a busy fight or a crowd talking nearby doesn't push those out.
	private static let logMax = 300, chanMax = 1000
	private static func trimLog(_ lines: [LogLine]) -> [LogLine] {
		guard lines.count > logMax else { return lines }
		var other = 0, chan = 0
		var keep: [LogLine] = []
		for l in lines.reversed() {	// newest first
			let kept: Bool
			if let c = l.chan, c != .local { chan += 1; kept = chan <= chanMax } else { other += 1; kept = other <= logMax }
			if kept { keep.append(l) }
		}
		return keep.reversed()
	}

	/// Send a line from the Chat panel: on a channel tab it goes to that channel,
	/// unless it is a command of its own (/... or #...).
	func sendChat(_ text: String) {
		let t = text.trimmingCharacters(in: .whitespaces)
		guard !t.isEmpty else { return }
		if t.hasPrefix("/") || t.hasPrefix("#") {
			say(String(t.prefix(119)))
			return
		}
		let p = chatTab.prefix
		say(p + String(t.prefix(119 - p.count)))
		if !p.isEmpty { sent = (chatTab, Date()) }
	}

	func openChat(_ tab: ChatTab) {
		if let n = tab.peer, !dmTabs.contains(n) { dmTabs.append(n) }
		chatTab = tab
		chatWho = false
		unread.remove(tab)
		if sheet != .chat { toggleSheet(.chat) }
	}

	func closeDM(_ name: String) {
		dmTabs.removeAll { $0 == name }
		unread.remove(.dm(name))
		if chatTab == .dm(name) { chatTab = .all }
	}

	func selectChatTab(_ tab: ChatTab) {
		chatTab = tab
		chatWho = false
		unread.remove(tab)
	}

	/// New lines: tells open their tab, other tabs get a dot, and a refusal right
	/// after you sent something ("... is not listening") goes on the tab you sent it from.
	private func sortChat(_ added: inout [LogLine]) {
		let recent = sent.map { Date().timeIntervalSince($0.at) < 2 } ?? false
		var note: (from: String, text: String)?	// a tell for a notification, with the lines it was wrapped onto
		defer { if let n = note { postTell(n) } }
		for i in added.indices {
			let l = added[i]
			if let t = ChatSorter.tell(l.font, l.text) {
				if let n = note { postTell(n) }
				note = t
			} else if note != nil, l.font == 7, l.chan != nil, l.chan != .group, l.chan != .shout {
				note!.text += " " + ChatSorter.unquote(l.text)
			} else if let n = note {
				postTell(n)
				note = nil
			}
			if l.chan == nil, !l.notice, recent, let s = sent, l.font == 0 || l.font == 7 {
				added[i].chan = s.tab
				continue
			}
			guard let tab = l.chan, !quietLines.contains(l.id) else { continue }
			var shown = tab
			if case .dm(let n) = tab { shown = .dm(addDM(n)); added[i].chan = shown }
			let reading = sheet == .chat && !chatWho && chatTab == shown
			if shown != .local, !reading { unread.insert(shown) }
			if l.text.contains("Two way group established.") { groupInvite = nil }
			if let n = ChatSorter.inviter(l.text) {
				if autoGroup { sayAloud("/group \(n)") }	// the server's reply says they're added: no badge
				else if !reading { groupInvite = n }
			}
		}
	}

	private func postTell(_ n: (from: String, text: String)) {
		if notifyTells { TellNotes.shared.post(from: n.from, text: n.text) }
	}

	/// the tab for a player who talked: the one already open (maybe under the 10 letters #who shows), or a new one
	private func addDM(_ name: String) -> String {
		if let n = dmTabs.first(where: { $0.caseInsensitiveCompare(name) == .orderedSame }) { return n }
		if let i = dmTabs.firstIndex(where: { $0.count == 10 && name.lowercased().hasPrefix($0.lowercased()) }) {
			let old = dmTabs[i]
			dmTabs[i] = name
			if chatTab == .dm(old) { chatTab = .dm(name) }
			if unread.remove(.dm(old)) != nil { unread.insert(.dm(name)) }
			return name
		}
		dmTabs.append(name)
		return name
	}

	/// Ask the server who is online and who is in your group; the replies fill the list, not the chat.
	func refreshWho() {
		whoAsked = Date()
		groupAsked = Date()
		whoBusy = true
		sayAloud("/who")
		sayAloud("/group")
		DispatchQueue.main.asyncAfter(deadline: .now() + 4) { [weak self] in self?.whoBusy = false }
	}

	/// #group name adds them, or takes them out if they are in already; then read the group again.
	func toggleGroup(_ name: String) {
		sayAloud("/group \(name)")
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
			self?.groupAsked = Date()
			self?.sayAloud("/group")
		}
	}

	func inGroup(_ name: String) -> GroupMember? {
		group.first { $0.name.caseInsensitiveCompare(name) == .orderedSame || ($0.name.count >= 10 && name.lowercased().hasPrefix($0.name.lowercased())) || (name.count == 10 && $0.name.lowercased().hasPrefix(name.lowercased())) }
	}

	/// The #who and #group replies (svr_god.c: user_who, svr_do.c: do_group).
	private func readLists(_ added: inout [LogLine]) {
		let now = Date()
		if let r = reading, now.timeIntervalSince(r.at) > 4 { reading = nil }
		for i in added.indices {
			let l = added[i]
			if l.notice || l.chan != nil { continue }	// someone talking (a shout in the middle of the list) stays in the chat
			let t = l.text.trimmingCharacters(in: .whitespaces)
			if let r = reading, r.what == 1 {
				if r.quiet { quietLines.insert(l.id) }
				added[i].chan = nil
				if t.hasSuffix(" online."), t.contains(" player") {
					who = whoBuf
					whoTotal = Int(t.split(separator: " ").first ?? "") ?? whoBuf.count
					reading = nil
				} else if !t.hasPrefix("---"), l.font != 3, let e = whoEntry(l) {
					whoBuf.append(e)
				}
				continue
			}
			if let r = reading, r.what == 2 {
				if let g = groupMember(t) {
					if r.quiet { quietLines.insert(l.id) }
					added[i].chan = nil
					if g.name.caseInsensitiveCompare(st?.name ?? "") != .orderedSame { groupBuf.append(g) }
					group = groupBuf
					continue
				}
				reading = nil
			}
			if l.font == 1, t.hasPrefix("-----"), let a = whoAsked, now.timeIntervalSince(a) < 4 {
				whoAsked = nil
				reading = (1, true, now)
				whoBuf = []
				quietLines.insert(l.id)
				added[i].chan = nil
			} else if t == "Your group consists of:" {
				let quiet = groupAsked.map { now.timeIntervalSince($0) < 4 } ?? false
				if quiet { groupAsked = nil; quietLines.insert(l.id) }
				reading = (2, quiet, now)
				groupBuf = []
				group = []
				added[i].chan = nil
			}
		}
	}

	// "%.5s %-10.10s %c%c%c %.26s": rank, name, flags, area
	private func whoEntry(_ l: LogLine) -> WhoEntry? {
		let c = Array(l.text)
		if c.count >= 16, c[5] == " " {
			let name = String(c[6..<16]).trimmingCharacters(in: .whitespaces)
			guard !name.isEmpty, !name.contains(" ") else { return nil }
			let area = c.count > 21 ? String(c[21...]).trimmingCharacters(in: .whitespaces) : ""
			return WhoEntry(rank: String(c[0..<5]).trimmingCharacters(in: .whitespaces), name: name,
			                area: area.hasPrefix("---") ? "" : area, staff: l.font == 2)
		}
		let w = l.text.split(separator: " ")
		guard w.count >= 2 else { return nil }
		return WhoEntry(rank: String(w[0]), name: String(w[1]), area: "", staff: l.font == 2)
	}

	// "%-15.15s %3d/%3dH, %3d/%3dE, %3d/%3dM" or "%-15.15s (not acknowledged)"
	private func groupMember(_ t: String) -> GroupMember? {
		if t.hasSuffix("(not acknowledged)") {
			let n = t.dropLast(18).trimmingCharacters(in: .whitespaces)
			return n.isEmpty || n.contains(" ") ? nil : GroupMember(name: n, acked: false)
		}
		guard t.hasSuffix("M"), let sp = t.firstIndex(of: " ") else { return nil }
		let name = String(t[..<sp])
		let parts = t[sp...].split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
		guard parts.count == 3, parts[0].hasSuffix("H"), parts[1].hasSuffix("E") else { return nil }
		let v = { (s: String) in s.dropLast().replacingOccurrences(of: " ", with: "") }
		return GroupMember(name: name, hp: v(parts[0]), end: v(parts[1]), mana: v(parts[2]))
	}

	// MARK: - notices

	private static let toastLife: TimeInterval = 3
	private static let toastMax = 3

	/// New notice lines become popups; a long one the game wrapped onto more lines is joined again.
	private func showToasts(_ added: [LogLine]) {
		var new: [Toast] = []
		for l in added where l.notice && !cardLines.contains(l.id) {
			let t = l.text.trimmingCharacters(in: .whitespaces)
			if l.kind == 2, var last = new.last { last.text += " " + t; new[new.count - 1] = last; continue }
			if l.kind == 1 { new.append(Toast(id: l.id, font: l.font, text: t)) }
		}
		if new.isEmpty { return }
		var all = toasts
		for t in new {
			// the same message again (spamming a skill on cooldown...): just keep it up
			all.removeAll { $0.text == t.text }
			all.append(t)
		}
		if all.count > Self.toastMax { all.removeFirst(all.count - Self.toastMax) }
		withAnimation(.easeOut(duration: 0.2)) { toasts = all }
		for t in new {
			DispatchQueue.main.asyncAfter(deadline: .now() + Self.toastLife) { [weak self] in
				guard let self, self.toasts.contains(where: { $0.id == t.id }) else { return }
				withAnimation(.easeIn(duration: 0.35)) { self.toasts.removeAll { $0.id == t.id } }
			}
		}
	}

	// MARK: - item descriptions

	/// Look at an item (send is the game command): its description goes on the item card.
	func lookItem(sprite: Int, source: ItemSource? = nil, _ send: () -> Void) {
		lookAsked = (sprite, source, Date())
		send()
	}


	/// New chat lines: the reply to a 🔍 goes on the item card. The server sends
	/// all of it in one go; a late part may come with the next poll or two.
	private func catchLook(_ added: [LogLine]) {
		guard !added.isEmpty else { return }
		let now = Date()
		if let ask = lookAsked, now.timeIntervalSince(ask.at) < 2.5 {
			lookAsked = nil
			var card = ItemCard(sprite: ask.sprite, source: ask.source)
			addToCard(added, &card)
			if card.lines.isEmpty && card.title == nil { return }	// only chat came: no reply to the look
			cardLines.formUnion(card.lines.map(\.id))	// earlier cards' lines stay out of the mini chat too
			if let t = added.first(where: { isTitle($0) }) { cardLines.insert(t.id) }
			itemCard = card
			lookStart = now
			lookLast = now
		} else if var card = itemCard, let start = lookStart, let last = lookLast,
			  now.timeIntervalSince(last) < 0.35, now.timeIntervalSince(start) < 1 {
			addToCard(added, &card)
			cardLines.formUnion(card.lines.map(\.id))
			itemCard = card
			lookLast = now
		} else {
			lookStart = nil
			lookLast = nil
		}
	}

	private func isTitle(_ l: LogLine) -> Bool { l.font == 6 && l.text.hasSuffix(":") && !l.text.contains("\"") }

	private func addToCard(_ added: [LogLine], _ card: inout ItemCard) {
		for l in added {
			let t = l.text.trimmingCharacters(in: .whitespaces)
			if t.contains(": \"") && t.hasSuffix("\"") { continue }	// someone talking, not the item
			if card.title == nil && card.lines.isEmpty && isTitle(l) {	// "Name:" (your own items)
				card.title = String(t.dropLast())
				continue
			}
			if card.lines.isEmpty && t.isEmpty { continue }
			card.lines.append(l)
		}
	}

	func closeItemCard() {
		itemCard = nil
		lookStart = nil
		lookLast = nil
	}

	func pollLogin() {
		guard let p = web_login_state() else { return }
		let j = String(cString: p)
		if j != lastLogin, let s = LoginState(json: j) {
			lastLogin = j
			login = s
			if s.bundle, let b = web_login_bundle_take() { applyBundle(String(cString: b)) }
			if s.lib != charsSeen, let c = web_login_chars() {
				charsSeen = s.lib
				chars = CharEntry.list(json: String(cString: c))
			}
		}
	}

	/// Switch the login screen to a character kept in the app. The one on it now is kept
	/// first, with these settings, and the other one's settings come back (as Load bundle).
	func useChar(_ c: CharEntry) {
		bundleSettings().withCString { web_login_bundle($0) }
		c.file.withCString { web_login_char(0, $0) }
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.06) {
			MainActor.assumeIsolated { GameModel.shared.pollLogin() }
		}
	}

	/// Take a character out of the app (a file saved with Save to Files is another matter)
	func deleteChar(_ c: CharEntry) {
		c.file.withCString { web_login_char(1, $0) }
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.06) {
			MainActor.assumeIsolated { GameModel.shared.pollLogin() }
		}
	}

	// MARK: - acting

	func q(_ op: Op, _ a: Int = 0, _ b: Int = 0, _ c: Int = 0) {
		ui_queue(op.rawValue, Int32(a), Int32(b), Int32(c))
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
			MainActor.assumeIsolated { GameModel.shared.poll() }
		}
	}

	func cmd(_ c: MobileCmd) {
		mobile_cmd(c.rawValue)
		poll()
	}

	/// A Casino panel button (mobile_ui.c ui_casino): says the words to the dealer
	func casino(_ what: Int) {
		ui_casino(Int32(what))
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
			MainActor.assumeIsolated { GameModel.shared.poll() }
		}
	}

	/// Say it out loud straight to the server (the Ghost Companion commands), leaving the chat input alone.
	func sayAloud(_ text: String) {
		guard !text.isEmpty else { return }
		text.withCString { ui_say($0) }
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
			MainActor.assumeIsolated { GameModel.shared.poll() }
		}
	}

	func say(_ text: String) {
		guard !text.isEmpty else { return }
		text.withCString { mobile_type($0) }
	}

	func loginClick(_ id: Int) {
		// the settings go with the character: into Save bundle's file, and into the in-app library,
		// which keeps the character on the form when it logs in or something replaces it (launcher.c lib_keep)
		bundleSettings().withCString { web_login_bundle($0) }
		web_login_click(Int32(id))
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.06) {
			MainActor.assumeIsolated { GameModel.shared.pollLogin() }
		}
	}

	func loginSet(_ field: Int, _ text: String) {
		text.withCString { web_login_set(Int32(field), $0) }
	}

	func toggleSheet(_ s: Sheet?) {
		let s = wide && s == .bag ? nil : s	// the bag is always out (docked) on an iPad held sideways
		sheet = (sheet == s) ? nil : s
		drawerOpen = false
		if sheet == .chat && !chatWho { unread.remove(chatTab) }
		if sheet == .map { refreshMap() }
		if sheet == .hero { q(.pents) }	// ask for the pent solve count (only sent while in the pents)
		updateInsets()
	}

	/// a tap outside the open panel / menu: close it (and nothing else happens)
	func closePanels() {
		if sheet != nil { toggleSheet(nil) }
		drawerOpen = false
	}

	// MARK: quest location log

	private static var questMarksFile: URL {
		let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
		try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
		return dir.appendingPathComponent("quest-marks.json")
	}
	private static let questCoder: (JSONEncoder, JSONDecoder) = {
		let e = JSONEncoder(), d = JSONDecoder()
		e.dateEncodingStrategy = .iso8601; d.dateDecodingStrategy = .iso8601
		e.outputFormatting = [.prettyPrinted, .sortedKeys]
		return (e, d)
	}()
	/// the player's own locations (never the defaults: those stay in the app)
	private static func loadQuestMarks() -> [QuestMark] {
		guard let d = try? Data(contentsOf: questMarksFile),
		      let list = try? questCoder.1.decode([QuestMark].self, from: d) else { return [] }
		return list
	}
	/// The default locations, which the game ships with (Source/Client/quest-marks.json, an Export
	/// quest data file; bundle-game.sh puts it in "game").
	static let defaultQuestMarks: [QuestMark] = {
		struct Export: Decodable { let marks: [QuestMark] }
		guard let url = Bundle.main.url(forResource: "quest-marks", withExtension: "json", subdirectory: "game"),
		      let d = try? Data(contentsOf: url), let e = try? questCoder.1.decode(Export.self, from: d) else { return [] }
		return e.marks
	}()
	/// Use default quest data as remembered; at first on, unless the player has recorded locations of their own
	private static let questDefaultAtStart: Bool = {
		if let on = UserDefaults.standard.object(forKey: "questDefault") as? Bool { return on }
		return !defaultQuestMarks.isEmpty && loadQuestMarks().isEmpty
	}()

	/// The login screen's Use default quest data: on, the defaults are used; off, the player's own.
	/// Neither is lost: the player's own stay in their file until they change something.
	func setQuestDefault(_ on: Bool) {
		questDefault = on
		UserDefaults.standard.set(on, forKey: "questDefault")
		questMarks = on ? GameModel.defaultQuestMarks : GameModel.loadQuestMarks()
		questImportNote = nil
		trackStop()
	}
	/// Every change to the locations (Record, undo, Import, Clear): the result is saved as the player's
	/// own, and if the defaults were in use they are where the change starts from and Use default
	/// quest data turns off.
	private func changeQuestMarks(_ change: (inout [QuestMark]) -> Void) {
		var list = questMarks
		change(&list)
		GameModel.saveQuestMarks(list)
		if questDefault {
			questDefault = false
			UserDefaults.standard.set(false, forKey: "questDefault")
		}
		questMarks = list
	}
	/// `list` added to `have`, leaving out the records already there (the same id, or the same place for the same quest)
	private static func merged(_ have: [QuestMark], _ list: [QuestMark]) -> (marks: [QuestMark], added: Int) {
		func sig(_ mk: QuestMark) -> String { "\(mk.kind)|\(mk.questKey)|\(mk.x)|\(mk.y)|\(mk.npc ?? "")" }
		var ids = Set(have.map(\.id)), sigs = Set(have.map(sig))
		var add: [QuestMark] = []
		for mk in list where ["giver", "item", "step"].contains(mk.kind) && !ids.contains(mk.id) && !sigs.contains(sig(mk)) {
			add.append(mk); ids.insert(mk.id); sigs.insert(sig(mk))
		}
		return (have + add, add.count)
	}
	private static func saveQuestMarks(_ list: [QuestMark]) {
		if let d = try? questCoder.0.encode(list) { try? d.write(to: questMarksFile, options: .atomic) }
	}

	/// how many records of a kind ("giver", "item", "step") a quest has
	func questMarkCount(_ q: Quest, kind: String) -> Int { markCount(q.target, kind: kind) }
	func markCount(_ t: MarkTarget, kind: String) -> Int {
		let k = t.key
		return questMarks.filter { $0.kind == kind && $0.questKey == k }.count
	}

	/// The Record buttons: save where you stand (and who you have selected) as this quest's giver,
	/// its item, or the next step on the way to the item.
	func recordQuest(_ q: Quest, kind: String) { recordMark(q.target, kind: kind) }
	/// the same for a pole or a shrine (Spot.target): "item" is the spot itself
	func recordMark(_ q: MarkTarget, kind: String) {
		guard let w = ui_where(), let d = String(cString: w).data(using: .utf8),
		      let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], o["x"] != nil else {
			showHint("Can't tell where you are")
			return
		}
		let npc = str(o["t"]), seen = !npc.isEmpty && kind != "step"
		let step = kind == "step" ? (questMarks.filter { $0.questKey == q.key }.compactMap(\.step).max() ?? 0) + 1 : nil
		let mark = QuestMark(kind: kind, rank: q.rank, who: q.who,
				     place: q.place, reward: q.reward, x: int(o["x"]), y: int(o["y"]),
				     npc: seen ? npc : nil, npcX: seen ? int(o["tx"]) : nil, npcY: seen ? int(o["ty"]) : nil,
				     character: st?.name ?? "", time: Date(), step: step)
		changeQuestMarks { $0.append(mark) }
		Haptics.tap(.light)
		let at = seen ? "\(npc) at \(mark.npcX ?? 0), \(mark.npcY ?? 0)" : "\(mark.x), \(mark.y)"
		let what = q.rank == "Pole" || q.rank == "Shrine" ? q.rank : "Item"
		showHint(kind == "step" ? "Step \(step ?? 1) to the \(what.lowercased()) saved: \(at)" : "\(kind == "item" ? what : "Giver") saved: \(at)")
	}

	/// takes back the latest record for this quest
	func undoQuestMark(_ q: Quest) { undoMark(q.target) }
	func undoMark(_ t: MarkTarget) {
		let k = t.key
		guard let i = questMarks.lastIndex(where: { $0.questKey == k }) else { return }
		let gone = questMarks[i]
		changeQuestMarks { $0.remove(at: i) }
		showHint("Removed the \(gone.kind) saved at \(gone.x), \(gone.y)")
	}

	func clearQuestMarks() { changeQuestMarks { $0 = [] }; trackStop() }

	// MARK: auto recording of poles and shrines

	private var poleBaseAsked: String?	// the character the login read was asked for
	private var poleFindSeen = 0		// the last find recorded (mobile_ui.c find ids start over each run, as this does)

	/// Every finished read of the poles: mobile_ui.c tells each find (a new pole's or shrine's message)
	/// against the read before it (pole_tell), and gives the ones it could tell apart as "rec": the pole or
	/// shrine and where you stood when you found it, recorded here as Here does, unless already recorded.
	private func notePoleRead(_ pl: PoleList) {
		guard pl.state == 2, let name = st?.name, !name.isEmpty else { return }
		for r in pl.rec where r.id > poleFindSeen {
			poleFindSeen = r.id
			let list = r.shrine ? pl.shrines : pl.poles
			guard r.idx >= 0, r.idx < list.count else { continue }
			let spot = list[r.idx], t = spot.target
			guard markCount(t, kind: "item") == 0 else { continue }
			let mark = QuestMark(kind: "item", rank: t.rank, who: t.who, place: t.place, reward: t.reward, x: r.x, y: r.y,
					     npc: nil, npcX: nil, npcY: nil, character: name, time: Date())
			changeQuestMarks { $0.append(mark) }
			showHint("📍 \(t.rank) recorded: \(spot.area) at \(r.x), \(r.y)")
		}
	}

	/// the records for a quest: of its item, of its giver
	func questMarkKinds(_ key: String) -> (item: Bool, giver: Bool) {
		var item = false, giver = false
		for mk in questMarks where mk.questKey == key { if mk.kind == "item" { item = true } else if mk.kind == "giver" { giver = true } }
		return (item, giver)
	}

	/// the trackable step the arrow is on (index into the item's route), remembered
	@Published private var trackStep = UserDefaults.standard.integer(forKey: "trackStep") {
		didSet { UserDefaults.standard.set(trackStep, forKey: "trackStep") }
	}

	/// The item's way: its steps in order (a group per number: several people may have
	/// recorded the same step), then the item. Each entry is the tiles it may be at.
	private func itemRoute(_ key: String) -> [[(x: Int, y: Int)]] {
		let marks = questMarks.filter { $0.questKey == key }
		let steps = Dictionary(grouping: marks.filter { $0.kind == "step" }, by: { $0.step ?? 1 })
		var route = steps.keys.sorted().map { n in steps[n]!.map { (x: $0.x, y: $0.y) } }
		let items = marks.filter { $0.kind == "item" }.map { (x: $0.x, y: $0.y) }
		guard !items.isEmpty else { return [] }	// steps to nothing
		route.append(items)
		return route
	}

	private func giverSpots(_ key: String) -> [(x: Int, y: Int)] {
		// the giver's own tile when they were selected, else where the recorder stood
		questMarks.filter { $0.questKey == key && $0.kind == "giver" }.map { (x: $0.npcX ?? $0.x, y: $0.npcY ?? $0.y) }
	}

	private func whereAmI() -> (x: Int, y: Int)? {
		guard gameVisible, let p = ui_where(), let d = String(cString: p).data(using: .utf8),
		      let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any], o["x"] != nil else { return nil }
		return (int(o["x"]), int(o["y"]))
	}

	private static func steps(_ a: (x: Int, y: Int), _ b: (x: Int, y: Int)) -> Int { max(abs(a.x - b.x), abs(a.y - b.y)) }

	/// The Quests tab's Track (and a tap on the arrow): point at the quest's item (through its steps:
	/// each tap skips one), then (again) at its giver, then (again) stop. A quest with no item
	/// recorded goes straight to the giver. It starts at the first step.
	func trackTap(_ key: String) {
		let k = questMarkKinds(key)
		if trackKey != key {
			guard k.item || k.giver else { return }
			trackGiver = !k.item
			trackStep = 0	// always from the first step
			trackKey = key
		} else if !trackGiver && trackStep < itemRoute(key).count - 1 {
			trackStep += 1
		} else if !trackGiver && k.giver {
			trackGiver = true
		} else {
			trackStop()
			return
		}
		Haptics.tap(.light)
		trackPoll()
	}

	func trackStop() {
		trackKey = nil
		trackGiver = false
		trackStep = 0
		track = nil
	}

	/// the arrow, from where you stand to the nearest record of what's next (every poll);
	/// reaching a step on the way to the item goes on to the next
	func trackPoll() {
		guard let key = trackKey else { if track != nil { track = nil }; return }
		let route = itemRoute(key), givers = giverSpots(key)
		if !trackGiver && route.isEmpty { if givers.isEmpty { trackStop(); return }; trackGiver = true }
		if trackGiver && givers.isEmpty { trackStop(); return }
		if trackStep >= route.count { trackStep = max(route.count - 1, 0) }
		let me = whereAmI()
		let spots = trackGiver ? givers : route[trackStep]
		let target = me.map { me in spots.min { GameModel.steps($0, me) < GameModel.steps($1, me) }! } ?? spots[0]
		var dist = -1, angle = track?.key == key ? track?.angle ?? 0 : 0
		if me != nil, let p = ui_guide(Int32(target.x), Int32(target.y)), let d = String(cString: p).data(using: .utf8),
		   let g = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any], g["d"] != nil {
			dist = int(g["d"]); angle = Double(int(g["a"]))
		}
		let onStep = !trackGiver && trackStep < route.count - 1
		if onStep && dist >= 0 && dist <= 1 {	// there (or stepping in): on to the next
			trackStep += 1
			Haptics.tap(.medium)
			showHint(trackStep < route.count - 1 ? "Step reached: on to step \(trackStep + 1)" : "Step reached: on to the item")
			trackPoll()
			return
		}
		let marks = questMarks.filter { $0.questKey == key }
		var points: [TrackPoint] = []
		for mk in marks {
			let giver = mk.kind == "giver"
			let x = giver ? mk.npcX ?? mk.x : mk.x, y = giver ? mk.npcY ?? mk.y : mk.y
			points.append(TrackPoint(x: x, y: y, kind: mk.kind, n: mk.step ?? 0, current: x == target.x && y == target.y))
		}
		let first = marks.first { $0.kind != "step" } ?? marks[0]
		let t = QuestTrack(key: key, giver: trackGiver, step: onStep ? trackStep + 1 : 0, steps: max(route.count - 1, 0),
				   title: first.who.isEmpty ? first.place : first.who,
				   what: first.rank == "Pole" || first.rank == "Shrine" ? first.rank : "Item", dist: dist, angle: angle,
				   next: !trackGiver && !onStep && !givers.isEmpty, me: me.map { [$0.x, $0.y] }, points: points)
		if t != track { track = t }
	}

	/// The login screen's Import quest data: someone's Export quest data file, added to these
	/// (records already here are left out).
	func importQuestMarks() {
		Files.shared.pickData { [weak self] data in
			guard let self else { return }
			struct Export: Decodable { let marks: [QuestMark] }
			let dec = GameModel.questCoder.1
			guard let data, let list = (try? dec.decode(Export.self, from: data))?.marks ?? (try? dec.decode([QuestMark].self, from: data)) else {
				if data != nil { self.questImportNote = "That file isn't quest data." }
				return
			}
			let m = GameModel.merged(self.questMarks, list)
			if m.added > 0 { self.changeQuestMarks { $0 = m.marks } }
			let dup = list.count - m.added
			self.questImportNote = "Imported \(m.added) quest location\(m.added == 1 ? "" : "s")" + (dup > 0 ? " (\(dup) already here)." : ".")
		}
	}

	/// The login screen's Export quest data: every record as one JSON file, through the share sheet.
	func exportQuestMarks() {
		struct Export: Encodable {
			let format: String, version: Int, exported: Date, count: Int
			let marks: [QuestMark]
		}
		let e = Export(format: "tlg-quest-marks", version: 1, exported: Date(), count: questMarks.count, marks: questMarks)
		guard !questMarks.isEmpty, let d = try? GameModel.questCoder.0.encode(e) else { return }
		let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd-HHmm"
		let url = FileManager.default.temporaryDirectory.appendingPathComponent("quest-locations-\(f.string(from: Date())).json")
		guard (try? d.write(to: url, options: .atomic)) != nil else { return }
		Files.shared.share(url)
	}

	/// The login screen's Export map: the explored minimap as a TLG.map file (engine.c xmap_export), through
	/// the share sheet, for merge_map.py to fold into the default.map the game ships with.
	func exportMap() {
		let n = Int(xmap_export())
		guard n > 0, let p = xmap_export_buf() else { questImportNote = "There's no explored map yet."; return }
		let d = Data(bytes: p, count: n)
		let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd-HHmm"
		let url = FileManager.default.temporaryDirectory.appendingPathComponent("explored-map-\(f.string(from: Date())).map")
		guard (try? d.write(to: url, options: .atomic)) != nil else { return }
		Files.shared.share(url)
	}

	func showHint(_ text: String) {
		hint = text
		hintToken += 1
		let token = hintToken
		DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) {
			MainActor.assumeIsolated {
				let m = GameModel.shared
				if m.hintToken == token { m.hint = nil }
			}
		}
	}

	// tell mobile.c which part of the screen the interface covers, so game windows (shops...) stay visible
	func updateInsets() {
		if wide {
			// the action buttons and the two-row spell bar on the right, the docked bag on the left
			mobile_set_inset(Int32(sheet != nil ? sheetWidth : 84), 104)
			mobile_set_inset_left(Int32(WideHUD.leftWidth))
		} else {
			mobile_set_inset(Int32(sheet != nil ? sheetWidth : 84), 62)
			mobile_set_inset_left(0)
		}
	}

	// MARK: - the iPad's touchpad

	/// Show the cursor (where you stand, the first time) or take it away.
	func cursorShown(_ on: Bool) {
		if on {
			refreshDiamond()
			cursorHidden = false
			if cursor == nil || !cursorOK(cursor!) {
				var x: Float = 0, y: Float = 0
				ui_cursor_home(&x, &y)
				cursor = CGPoint(x: CGFloat(x), y: CGFloat(y) - 40)	// a little above you, not on you
				if !cursorOK(cursor!) { cursor = CGPoint(x: CGFloat(x), y: CGFloat(y)) }
			}
			syncCursor()
		} else {
			ui_cursor(0, 0, 0, 0)
			modHeld = 0; modOnce = 0; modLocked = 0
		}
	}

	private func cursorOK(_ p: CGPoint) -> Bool { ui_cursor_ok(Float(p.x), Float(p.y)) != 0 }

	/// Touch play on the map: the cursor steps aside until the touchpad is used again.
	@Published private(set) var cursorHidden = false

	/// A finger on the map (or an action button dragged onto it): hide the cursor.
	func mapTouched() {
		guard touchpad, cursor != nil, !cursorHidden else { return }
		cursorHidden = true
		ui_cursor(0, 0, 0, 0)	// its box and its modifiers go too
	}

	/// A finger on the touchpad: the cursor comes back where it was. True if it was hidden.
	func padTouched() -> Bool {
		guard cursorHidden else { return false }
		cursorHidden = false
		syncCursor()
		return true
	}

	private func syncCursor() {
		guard let p = cursor, !cursorHidden else { return }
		ui_cursor(1, Float(p.x), Float(p.y), Int32(mods))
	}

	/// Move the cursor by the finger's movement on the pad (already scaled). It
	/// stays on the playfield, sliding along its edge; from under a game window it
	/// moves freely until it is back on the map.
	func moveCursor(_ dx: CGFloat, _ dy: CGFloat) {
		guard var p = cursor else { return }
		let steps = max(1, Int((max(abs(dx), abs(dy)) / 4).rounded(.up)))
		let sx = dx / CGFloat(steps), sy = dy / CGFloat(steps)
		for _ in 0..<steps {
			let both = CGPoint(x: p.x + sx, y: p.y + sy)
			if !cursorOK(p) || cursorOK(both) { p = both }
			else if cursorOK(CGPoint(x: p.x + sx, y: p.y)) { p.x += sx }
			else if cursorOK(CGPoint(x: p.x, y: p.y + sy)) { p.y += sy }
		}
		p.x = min(max(p.x, 0), screenSize.width)
		p.y = min(max(p.y, 0), screenSize.height)
		cursor = p
		syncCursor()
	}

	/// A tap on the pad (left click) or a double tap (right click), where the cursor is.
	func cursorClick(right: Bool) {
		guard cursor != nil else { return }
		syncCursor()	// the game's hover where the click goes, with these modifiers
		if ui_cursor_click(right ? 1 : 0, Int32(mods)) != 0 { Haptics.tap() }
		if modHeld != 0 { clickedWhileHeld = true }
		modOnce = 0
		syncCursor()
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) {
			MainActor.assumeIsolated { GameModel.shared.poll() }
		}
	}

	/// Shift (1), Ctrl (2) or Alt (4) pressed: held down while the finger stays.
	func modDown(_ bit: Int) {
		modDownAt[bit] = ProcessInfo.processInfo.systemUptime
		if modHeld == 0 { clickedWhileHeld = false }
		modHeld |= bit
		Haptics.select()
		syncCursor()
	}

	/// ... and let go. A quick tap (nothing clicked meanwhile) steps it on:
	/// off → the next click → locked → off.
	func modUp(_ bit: Int) {
		guard modHeld & bit != 0 else { return }
		modHeld &= ~bit
		let quick = ProcessInfo.processInfo.systemUptime - (modDownAt[bit] ?? 0) < 0.35
		if quick && !clickedWhileHeld {
			if modLocked & bit != 0 { modLocked &= ~bit }
			else if modOnce & bit != 0 { modOnce &= ~bit; modLocked |= bit }
			else { modOnce |= bit }
		}
		syncCursor()
	}

	// MARK: - radial menus

	func openRadial(owner: String, at p: CGPoint, items: [RadialItem], haptic: Bool = true) {
		guard !items.isEmpty else { return }
		let r = Radial.radius
		// keep the whole ring on screen
		let pad = r + Radial.iconSize / 2 + 6
		let w = screenSize.width, h = screenSize.height
		let c = CGPoint(x: w > 2 * pad ? min(max(p.x, pad), w - pad) : w / 2,
				y: h > 2 * pad ? min(max(p.y, pad), h - pad) : h / 2)
		// each choice in its own spot (Radial.slot); should two ever want the same one, the next free spot clockwise
		var taken = Set<Int>()
		let positions = items.map { item -> CGPoint in
			var k = item.slot
			while taken.contains(k) && taken.count < Radial.slots { k = (k + 1) % Radial.slots }
			taken.insert(k)
			let a = -CGFloat.pi / 2 + 2 * CGFloat.pi * CGFloat(k) / CGFloat(Radial.slots)
			return CGPoint(x: c.x + r * cos(a), y: c.y + r * sin(a))
		}
		if haptic { Haptics.tap(.medium) }
		menu = nil
		radial = Radial(owner: owner, center: c, items: items, positions: positions, hover: nil, finger: nil)
	}

	/// the finger moved (window coordinates): highlight the choice under it
	func radialMove(_ p: CGPoint) {
		guard var r = radial else { return }
		var hover: UUID?
		for (i, q) in r.positions.enumerated() where hypot(p.x - q.x, p.y - q.y) <= Radial.iconSize / 2 + 10 {
			hover = r.items[i].id
		}
		if hover != r.hover, hover != nil { Haptics.select() }
		r.hover = hover
		r.finger = p
		radial = r
	}

	/// the finger lifted: do the choice under it, if any
	func radialEnd(_ p: CGPoint?) {
		if let p { radialMove(p) }
		guard let r = radial else { return }
		radial = nil
		if let id = r.hover, let item = r.items.first(where: { $0.id == id }) { item.act() }
		if r.owner == "map" { releaseMapLock() }	// after the choice, which goes to the locked target
	}

	/// The map's long press locked its target (mobile_ui.c): its menu is gone, let go of it.
	func releaseMapLock() {
		ui_queue(Op.mapLock.rawValue, 0, 0, -1)
	}

	// MARK: - assigning spell buttons

	/// after the game was told to select a skill / item for a shortcut (queued before this)
	func startAssign(_ title: String, sprite: Int = 0) {
		menu = nil
		assign = Assign(title: title, sprite: sprite)
	}

	// MARK: - the respell macros

	func runMacro(_ slot: Int) {
		guard let mac = macros[safe: slot] else { return }
		guard !mac.skills.isEmpty else {
			showHint("\(mac.name) has no skills yet: set it up in ⋯ Settings")
			return
		}
		if mac.who == 1, (st?.targetNr ?? 0) == 0 {
			showHint("Select someone first (🎯), then \(mac.name)")
			return
		}
		let on = mac.who == 1 ? (st?.target ?? "your target") : (MacroDef.whoText[safe: mac.who] ?? "")
		showHint("\(mac.icon) \(mac.name): \(on)")
		Haptics.tap()
		mac.skills.map(String.init).joined(separator: ",").withCString { ui_macro(Int32(mac.who), mac.unselect ? 1 : 0, $0) }
	}

	func assignTo(_ n: Int) {
		q(.xbutton, n, 1)	// like right-clicking the button on the desktop: takes the selected skill / item
		Haptics.tap(.medium)
		showHint("Assigned to button \(spellKeys[n])")
		assign = nil
	}

	func radialCancel(owner: String) {
		if radial?.owner == owner { radial = nil }
		if owner == "map" { releaseMapLock() }
	}

	// MARK: - long press on the map (mobile_ui.c asks, see tlg_ui_map_menu)

	func mapMenu(at p: CGPoint, gx: Int, gy: Int, json: String) {
		guard let data = json.data(using: .utf8),
		      let info = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
		// on what the long press locked, wherever it is by the time you choose (you may be walking)
		let map = { (right: Int, mods: Int) in { GameModel.shared.q(.mapLock, gx, gy, (right << 8) | mods) } }
		var items: [RadialItem] = []
		let ch = info["ch"] as? [String: Any]
		let item = info["item"] as? [String: Any]
		let holding = int(info["holding"]) != 0
		let tile = int(info["tile"]) != 0

		if let ch, int(ch["self"]) == 0 {
			if (st?.citem ?? 0) != 0 {
				items.append(RadialItem(icon: "🎁", tint: RadialItem.someone, act: map(0, CTRL)))			// give what you hold
			} else {
				items.append(RadialItem(icon: "⚔️", danger: true, tint: RadialItem.someone, act: map(0, CTRL)))	// attack
			}
			items.append(RadialItem(icon: "👁️", tint: RadialItem.someone, act: map(1, CTRL)))	// look at them
			items.append(RadialItem(icon: int(ch["selected"]) != 0 ? "🚫" : "🎯", tint: RadialItem.someone, act: map(0, ALT)))	// (clear) spell target
		} else if ch != nil {
			items.append(RadialItem(icon: "👁️", act: map(1, CTRL)))				// look at yourself
		}
		if let item {
			let usable = int(item["usable"]) != 0
			items.append(RadialItem(icon: usable ? "⚙️" : (holding ? "🔄" : "✋"), tint: RadialItem.item, act: map(0, SHIFT)))	// use / pick up (swap)
			let sprite = int(item["sprite"])
			items.append(RadialItem(icon: "🔍", tint: RadialItem.item) {				// look at the item
				GameModel.shared.lookItem(sprite: sprite, map(1, SHIFT))
			})
		} else if holding && tile {
			items.append(RadialItem(icon: "⬇️", tint: RadialItem.tile, act: map(0, SHIFT)))			// drop here
		}
		if tile {
			items.append(RadialItem(icon: "🚶", tint: RadialItem.tile, act: map(0, 0)))				// walk here
			items.append(RadialItem(icon: "⤵️", tint: RadialItem.tile, act: map(1, 0)))				// face this way
		}
		guard !items.isEmpty else { return }
		// panels and menus go away, so the finger can use the radial menu
		if sheet != nil { sheet = nil; updateInsets() }
		drawerOpen = false
		assign = nil
		openRadial(owner: "map", at: p, items: items, haptic: false)	// mobile.c already buzzed
	}
}

// MARK: - bundles: the settings that go with a character (launcher.c bundle_save / bundle_load)

/// The same keys in every client (mobile-ui.js tlgBundleOut / In, GameModel.kt): here volume and
///   macros: [{name, who, skills, unselect}]
/// Only what this client has: a bundle from another one may hold more, which is left alone.
extension GameModel {
	func bundleSettings() -> String {
		var out: [String: Any] = ["volume": volume]
		if let d = try? JSONEncoder().encode(macros), let m = try? JSONSerialization.jsonObject(with: d) { out["macros"] = m }
		guard let d = try? JSONSerialization.data(withJSONObject: out) else { return "{}" }
		return String(data: d, encoding: .utf8) ?? "{}"
	}

	func applyBundle(_ json: String) {
		guard let data = json.data(using: .utf8),
		      let b = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return }
		if let v = (b["volume"] as? NSNumber)?.intValue { volume = v }
		if let m = b["macros"], let d = try? JSONSerialization.data(withJSONObject: m),
		   let list = try? JSONDecoder().decode([MacroDef].self, from: d), list.count == MacroDef.defaults.count {
			macros = list.map { MacroDef(name: String($0.name.prefix(24)), who: $0.who, skills: Array($0.skills.prefix(MacroDef.maxSkills)), unselect: $0.unselect) }
		}
	}
}

// MARK: - buff gear

// Settings' buff gear: respell macros swap to it to cast a buff (mobile_ui.c bg_skill),
// and back afterwards (mobile_ui.c bg_ready / bg_tick). The game learns what both sets look
// like ("Save buff gear", ui_buffgear_learn); the sets and the switch are kept per character.
private var bgName: String?

extension GameModel {
	private func bgKey(_ what: String) -> String? {
		guard let n = st?.name, !n.isEmpty else { return nil }
		return what + "." + n.lowercased()
	}
	private func bgSoon() {
		DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { [weak self] in self?.poll() }
	}

	/// after a state update: a character just logged in gets its saved sets; after that the game's are kept
	func buffGearSync() {
		guard let st, st.buffGear != nil, let k = bgKey("buffgear"), let ko = bgKey("buffgearOn") else { return }
		let d = UserDefaults.standard
		if bgName != st.name {
			bgName = st.name
			(d.string(forKey: k) ?? "").withCString { ui_buffgear(d.bool(forKey: ko) ? 1 : 0, $0) }
			bgSoon()
			return
		}
		if !st.buffGearSets.isEmpty && st.buffGearSets != d.string(forKey: k) { d.set(st.buffGearSets, forKey: k) }
	}

	func buffGearToggle() {
		guard let st, let bg = st.buffGear, let ko = bgKey("buffgearOn") else { return }
		let on = (bg[safe: 0] ?? 0) == 0
		UserDefaults.standard.set(on, forKey: ko)
		st.buffGearSets.withCString { ui_buffgear(on ? 1 : 0, $0) }
		showHint(on ? "Macros swap to your buff gear to cast" : "Buff gear swapping off")
		bgSoon()
	}

	func buffGearLearn() { ui_buffgear_learn(); bgSoon() }

	func buffGearForget() {
		guard let st, let bg = st.buffGear, let k = bgKey("buffgear") else { return }
		UserDefaults.standard.set("", forKey: k)
		ui_buffgear(Int32(bg[safe: 0] ?? 0), "")
		bgSoon()
	}
}

/// Settings' note under the buff gear buttons
let buffGearNote = "With it on, respell macros swap to your buff gear before they cast Bless, Protect, Enhance, " +
	"Magic Shield, Haste or Pulse, and swap back to your other set once the last one has gone off. Heal, Light and the rest " +
	"are cast in whatever you have on. " +
	"Charms aren't swapped. It follows small changes to your gear; if it can't tell your sets apart any more, save it again."
/// Settings' line under the buff gear switch: what you're wearing
func buffGearStatus(_ bg: [Int]) -> String {
	let have = (bg[safe: 1] ?? 0) != 0, busy = bg[safe: 3] ?? 0
	if busy == 1 { return "Saving: swapping to your other set and back..." }
	if !have { return "Not saved yet. Put on the gear you want to cast buffs in, then tap Save buff gear: it swaps to your other set and back to learn what both look like." }
	switch bg[safe: 2] {
	case 1: return "You're wearing your buff gear." + (busy == 2 ? " It swaps back once the casting is done." : "")
	case 2: return "You're wearing your other set."
	default: return "Can't tell which set you're wearing: the gear that told them apart has changed. Put on your buff gear and save it again."
	}
}
