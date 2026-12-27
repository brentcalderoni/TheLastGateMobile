/*
 * GameModel.kt - what the touch interface shows, read from the game.
 *
 * The Android port of the iOS app's GameModel.swift (and of the state handling
 * in web/mobile-ui.js): polls ui_state() / ui_log() (mobile_ui.c) and
 * web_login_state() (launcher.c), and sends actions back with ui_queue(),
 * which the game loop runs exactly like the desktop interface's clicks.
 *
 * Everything here runs on the main thread. Geometry (screen size, menus,
 * radial menus, the areas controls cover) is in dp, like iOS points: the same
 * units mobile.c lays the map out in on Android.
 */
package com.thelastgate.client

import android.content.Context
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** ui_queue() operations (enum in mobile_ui.c) */
enum class Op(val v: Int) {
	MAP(1), INV(2), WORN(3), GOLD(4), TRASH(5), GEARSWAP(6), STAT(7), UPDATE(8), SKILL(9), XBUTTON(10),
	BUTTON(11), MODE(12), UNTARGET(13), ATTRINFO(14), KEY(15),
	SHOP(16), DEPOT(17), DEPOT_PAGE(18), QSHOP(19), SHOP_CLOSE(20), NOTE(21), PENTS(22), XUSE(23), WPS(24),
	WPS_CLOSE(25), SELECT_GC(26), PENT(27), QUESTS(28), MAP_LOCK(29), META(30), LOOK_CHAR(31),
	SMITH(32), SMITH_PUT(33), POLES(34), TREE(35), TREE_DO(36), BULK_SELL(37), BANK(38)
}

/** Op.BANK: a=what b=account (its place in Bank.accounts, 0 you) c=silver */
object BankAction { const val DEPOT = 0; const val DEPOSIT = 1; const val WITHDRAW = 2; const val SORT = 3; const val REFRESH = 4 }

/** The bank (mobile_ui.c put_bank): the depots and accounts of the characters that share yours. */
data class Bank(
	val busy: Boolean,	// a deposit or withdrawal is under way
	val cur: Int, val going: Int,	// the account whose depot is open, the one being opened (-1 none)
	val loading: Boolean,	// the list or a balance is still to come
	val noteSeq: Int, val note: String,	// what went wrong last
	val accounts: List<Account>,	// while a depot is open; you first
) {
	/** balance: in silver, -1 not known; oneWay: out of your season, what you put there can't come back */
	data class Account(val name: String, val rank: String, val exp: Int, val balance: Int, val oneWay: Boolean)

	val account: Account? get() = accounts.getOrNull(cur)

	companion object {
		fun parse(o: JSONObject): Bank {
			val n = arr(o.opt("note"))
			return Bank(
				busy = int(o.opt("busy")) != 0, cur = int(o.opt("cur")), going = int(o.opt("go")), loading = int(o.opt("load")) != 0,
				noteSeq = int(n.getOrNull(0)), note = str(n.getOrNull(1)),
				accounts = arr(o.opt("ac")).map { e ->
					val a = arr(e)
					Account(str(a.getOrNull(0)), str(a.getOrNull(1)), int(a.getOrNull(2)), int(a.getOrNull(3)), int(a.getOrNull(4)) != 0)
				},
			)
		}

		/** 12G 30S */
		fun coins(v: Int): String = "${(v / 100).formatted()}G" + if (v % 100 != 0) " ${v % 100}S" else ""
	}
}

/** The casino table (mobile_ui.c put_casino). The games are played by talking to Yugi, the
 *  dealer; the table is read back from what the dealer says in chat. */
data class Casino(
	val seq: Int,	// counts games started
	val game: Int,	// 1 High Roller, 2 Snake Eyes, 3 Blackjack
	val live: Boolean, val acts: Int, val cost: Int,
	val result: Int,	// how the last game ended: 0 not yet, 1 won, 2 lost, 3 money back
	val won: Int, val said: String, val mood: Int, val busy: Boolean, val tokens: Int,
	/** High Roller: the dealer's dice, their total, your guess on the roll before (1 higher, 2 lower), the pot, the next multiplier (tenths) */
	val dice: List<Int>, val roll: Int, val prev: Int, val guess: Int, val pot: Int, val mult: Int,
	/** Snake Eyes: scores, your turn so far, your last dice, the dealer's last turn (pairs) */
	val you: Int, val dealer: Int, val turn: Int, val mine: List<Int>, val dealerRolls: List<Int>,
	/** Blackjack: the hands ("A", "10", "K"; "" face down) and totals */
	val yourCards: List<String>, val dealerCards: List<String>, val yourTotal: Int, val dealerTotal: Int,
	val tip: Int, val tipWhy: String,
) {
	/** what the dealer asks for (acts) and the move the odds favour (tip): CA_* in mobile_ui.c */
	object Act { const val HIGH = 1; const val LOW = 2; const val PAYOUT = 4; const val ROLL = 8; const val END = 16; const val HIT = 32; const val STAND = 64; const val DOUBLE = 128 }

	companion object {
		fun parse(o: JSONObject): Casino {
			val h = ints(o.opt("hr")) + List(8) { 0 }
			val e = arr(o.opt("se"))
			val b = arr(o.opt("bj"))
			val t = arr(o.opt("tip"))
			return Casino(
				int(o.opt("seq")), int(o.opt("game")), int(o.opt("live")) != 0, int(o.opt("acts")), int(o.opt("cost")),
				int(o.opt("result")), int(o.opt("won")), str(o.opt("said")), int(o.opt("mood")), int(o.opt("busy")) != 0, int(o.opt("tokens")),
				h.subList(0, 3), h[3], h[4], h[5], h[6], h[7],
				int(e.getOrNull(0)), int(e.getOrNull(1)), int(e.getOrNull(2)), listOf(int(e.getOrNull(3)), int(e.getOrNull(4))), ints(e.getOrNull(5)),
				arr(b.getOrNull(0)).map { str(it) }, arr(b.getOrNull(1)).map { str(it) }, int(b.getOrNull(2)), int(b.getOrNull(3)),
				int(t.getOrNull(0)), str(t.getOrNull(1)),
			)
		}
	}
}

/** A_TREEDO: on a skill tree node (the game window's left click, right click, Shift + left click) */
object TreeAction { const val ALLOCATE = 0; const val DESCRIBE = 1; const val DEALLOCATE = 2 }

/** A_NOTE buttons */
object NoteButton { const val CLOSE = 0; const val OK = 1; const val TUTORIAL = 2; const val PREVIOUS = 3; const val NEXT = 4 }

/** A_SHOP actions */
object ShopAction { const val TAKE = 0; const val LOOK = 1; const val TAKE_TEN = 2 }

/** A_SMITH: on a blacksmith slot or button */
object SmithAction { const val PUT = 0; const val LOOK = 1; const val TAKE_BACK = 2 }

/** actions on bag / equipment slots */
object ItemAction { const val USE = 0; const val TAKE = 1; const val LOOK = 2; const val SPLIT_SELL = 3; const val SHORTCUT = 4; const val DONATE = 5 }

const val SHIFT = 1
const val CTRL = 2
const val ALT = 4
val spellKeys = "12345QWERTASDFGZXCVB".toList()

/** mobile_cmd() numbers (mobile.c) */
enum class MobileCmd(val v: Int) { CLOSE_PANEL(50), ZOOM_IN(60), ZOOM_OUT(61) }

// ---------------------------------------------------------------- JSON helpers

private fun int(a: Any?): Int = when (a) { is Number -> a.toInt(); is Boolean -> if (a) 1 else 0; else -> 0 }
private fun str(a: Any?): String = if (a is String) a else ""
private fun arr(a: Any?): List<Any?> = if (a is JSONArray) List(a.length()) { a.opt(it) } else emptyList()
private fun ints(a: Any?): List<Int> = arr(a).map { int(it) }
private fun obj(json: String): JSONObject? = try { JSONObject(json) } catch (e: Exception) { null }

/** seconds since boot, for timing replies (Date() on iOS) */
fun now(): Double = SystemClock.uptimeMillis() / 1000.0

fun Int.formatted(): String = "%,d".format(this)

// ---------------------------------------------------------------- what the game says

data class StatRow(
	val id: Int,	// row for ui_queue(STAT): 0-4 attributes, 5 hitpoints, 6 mana, 100+n skill n
	val name: String,
	val value: Int, val base: Int, val cost: Int, val raised: Int,
	val show: Int,	// skills: 1 can be raised, 2 / 4 colored (see mobile-ui.js)
	val nr: Int = -1,	// skills: the server's skill number (what a macro casts)
	val used: Boolean = false,	// skills: one you cast (its description starts "Use"), not a passive
	val max: Int = 0,	// the most the base can be raised to (0 not known)
	val greater: Int = 0,	// points greater scrolls added (the server's [1])
)

/** A line of the server's stat page (the desktop's Cooldown Duration, Spell Aptitude,
 *  DPS ... and its Offense / Defense views; mobile_ui.c put_meta). */
data class MetaStat(
	val id: Int,	// the server's index: 0-6 general, 7-47 offense, 48-88 defense
	val heading: Boolean,	// "Passive Stats" / "Active Stats"
	val name: String, val value: String, val affix: String, val desc: String,
	val font: Int,	// the game's font color, as in the chat
) {
	val section: Int get() = if (id < 7) 0 else if (id < 48) 1 else 2
}

data class MetaGroup(val title: String, val rows: List<MetaStat>)

/** The character looked at last (the game's look box). */
data class LookInfo(
	val seq: Int = 0,	// counts looks: a new one opens the Look panel
	val name: String = "", val rank: String = "",
	val badge: Int = 0, val sprite: Int = 0,
	val hp: List<Int> = listOf(0, 0), val end: List<Int> = listOf(0, 0), val mana: List<Int> = listOf(0, 0),	// [current, max]
	val worn: List<Int> = emptyList(),
)

/** The open shop, grave or depot (the game's shop window), shown in the Shop panel. */
data class ShopInfo(
	val kind: Kind,
	val name: String, val sprite: Int,
	val cur: Int,	// what prices are in: 0 gold (silver units), 1 Stronghold points, 2 tokens, 3 contract points, 4 exp
	val have: Int,	// how much of it you have
	val sell: Int,	// the shop's price for what you hold
	val page: Int, val pages: List<Int>,	// depot: current page, items on each page
	val items: List<List<Int>>,	// shop/grave: [sprite, price, flags, catalyst]; depot: [sprite, stack, flags, catalyst]
	// blacksmith: slots [sprite, stack, flags]: 0 the item, 1 the stones, 2 the claystone's look-alike, 3 the result;
	// stone 1 whetstone, 2 claystone, 3 magestone, 4 gradestone (0 none); armor: the item is armor
	val slots: List<List<Int>> = emptyList(),
	val stone: Int = 0,
	val armor: Boolean = false,
) {
	enum class Kind { SHOP, LOOT, DEPOT, SMITH }

	/** a price as the game words it: 12G 30S, 500 Stronghold points, ... */
	fun price(p: Int, short: Boolean = false): String = when (cur) {
		1 -> if (short) "${p.formatted()} pts" else "${p.formatted()} Stronghold points"
		2 -> if (short) "${p.formatted()} tk" else "${p.formatted()} tokens"
		3 -> if (short) "${p.formatted()} pts" else "${p.formatted()} contract points"
		4 -> "${p.formatted()} exp"
		else -> {
			val g = p / 100; val s = p % 100
			if (short) {
				when {
					g >= 1_000_000 -> {
						val m = g / 1_000_000.0
						(if (m % 1.0 == 0.0) "%.0f" else "%.1f").format(m).trimEnd('0').trimEnd('.') + "M G"
					}
					g >= 10_000 -> "${g / 1000}k G"
					g > 0 -> "${g.formatted()}G"
					else -> "${s}S"
				}
			} else if (s > 0) "${g.formatted()}G ${s}S" else "${g.formatted()}G"
		}
	}

	companion object {
		fun parse(o: JSONObject) = ShopInfo(
			kind = when (int(o.opt("kind"))) { 2 -> Kind.LOOT; 3 -> Kind.DEPOT; 4 -> Kind.SMITH; else -> Kind.SHOP },
			name = str(o.opt("name")), sprite = int(o.opt("sprite")),
			cur = int(o.opt("cur")), have = int(o.opt("have")), sell = int(o.opt("sell")),
			page = int(o.opt("page")), pages = ints(o.opt("pages")),
			items = arr(o.opt("items")).map { ints(it) },
			slots = arr(o.opt("slots")).map { ints(it) },
			stone = int(o.opt("stone")), armor = int(o.opt("armor")) != 0,
		)
	}
}

/** The message of the day, new player notice, a tutorial or a book (the game's
 *  notice window), shown in the Notice panel. */
data class NoteInfo(
	val kind: Kind,
	val nr: Int,	// tutorial 1-6 / book
	val page: Int, val pages: Int,
	val image: Int,	// tutorial picture (sprite)
	val lines: List<Pair<Int, String>>,	// (font, text)
) {
	enum class Kind { MOTD, NEW_PLAYER, TUTORIAL, BOOK }

	companion object {
		fun parse(o: JSONObject): NoteInfo {
			val lines = arr(o.opt("lines")).map { val a = arr(it); int(a.getOrNull(0)) to str(a.getOrNull(1)) }.toMutableList()
			// the text buffer has room for more lines than are used
			while (lines.isNotEmpty() && lines.last().second.isBlank()) lines.removeAt(lines.size - 1)
			return NoteInfo(
				kind = when (int(o.opt("kind"))) { 2 -> Kind.NEW_PLAYER; 3 -> Kind.TUTORIAL; 4 -> Kind.BOOK; else -> Kind.MOTD },
				nr = int(o.opt("nr")), page = int(o.opt("page")), pages = int(o.opt("pages")), image = int(o.opt("image")),
				lines = lines,
			)
		}
	}
}

/** A quest you haven't done yet, from the server's /quest listing (mobile_ui.c: ui_quests).
 *  The listing cuts names to fit its columns; full names are put back here. */
data class Quest(
	val id: Int,
	val rank: Int,	// rank number, -1 unknown
	val rankName: String, val badge: Int,
	val who: String, val place: String, val rawReward: String,
	val exp: Int,
	val repeatable: Boolean,	// a repeatable one for your rank (the server's orange line)
	val done: Boolean,	// done, or not open to your class (the server lists both alike): hidden unless Show done
	val seasonal: Boolean,	// one the seasonal challenge "Clear all available Quests" counts (seasonal characters only)
	val bring: String,	// what its giver asks you to bring, "" not known (mobile_ui.c quest_challenge)
) {
	enum class Kind { SKILL, GOLD, SPECIAL, ITEM, EXP_ONLY, UNKNOWN }

	val kind: Kind get() {
		if (who == "???") return Kind.UNKNOWN
		return when (rawReward.firstOrNull()) {
			'*' -> Kind.SKILL
			'@' -> Kind.GOLD
			'+' -> Kind.SPECIAL
			'-' -> Kind.EXP_ONLY
			else -> if (rawReward == "Gold") Kind.GOLD else Kind.ITEM
		}
	}

	/** what you get, without the listing's marks */
	val reward: String get() {
		var r = rawReward
		if (r.isNotEmpty() && r[0] in "*@+") r = r.substring(1)
		return rewards[r] ?: r
	}

	companion object {
		fun parse(id: Int, a: List<Any?>): Quest {
			val w = str(a.getOrNull(3)); val p = str(a.getOrNull(4))
			val raw = str(a.getOrNull(5))
			return Quest(
				id = id,
				rank = if (a.isNotEmpty()) int(a[0]) else -1,
				rankName = str(a.getOrNull(1)), badge = int(a.getOrNull(2)),
				place = places[p] ?: p,
				// "Lab XVIII" doesn't fit: it comes out as "Lab XVII", told apart by its gorge
				who = if (w == "Lab XVII" && p.startsWith("Commandment")) "Lab XVIII" else names[w] ?: w,
				rawReward = raw, exp = int(a.getOrNull(6)),
				repeatable = int(a.getOrNull(7)) == 6 || raw.startsWith("@"),
				done = int(a.getOrNull(8)) != 0,
				seasonal = int(a.getOrNull(9)) != 0,
				bring = str(a.getOrNull(10)),
			)
		}

		val names = mapOf(
			"Jefferso" to "Jefferson", "Guard Ca" to "Guard Captain", "Tacticia" to "Tactician", "Superint" to "Superintendant",
			"WesternW" to "Western Watch", "EasternW" to "Eastern Watch", "Charlott" to "Charlotte", "Trafalga" to "Trafalgar",
		)
		val places = mapOf(
			"Bluebird Tav" to "Bluebird Tavern", "Lynbore Libr" to "Lynbore Library", "Second Stree" to "Second Street",
			"Silver Avenu" to "Silver Avenue", "Shore Cresce" to "Shore Crescent", "Merchant's W" to "Merchant's Way",
			"Temple Stree" to "Temple Street", "Astonia Peni" to "Astonia Penitentiary", "Light/Dark G" to "Light/Dark Gorge",
			"Underwater G" to "Underwater Gorge", "Seasons Gorg" to "Seasons Gorge", "West Barrack" to "West Barracks",
			"East Barrack" to "East Barracks", "Blue Ogre Ta" to "Blue Ogre Tavern", "Bulwark Aven" to "Bulwark Avenue",
			"Gatekeeper's" to "Gatekeeper's Gorge", "Miner's Gorg" to "Miner's Gorge", "Vantablack G" to "Vantablack Gorge",
			"Pirate's Gor" to "Pirate's Gorge", "Gargoyle's G" to "Gargoyle's Gorge", "Commandment" to "Commandment Gorge",
			"Divinity Gor" to "Divinity Gorge", "Winding Vall" to "Winding Valley", "Burning Plai" to "Burning Plains",
			"Ravaged Prai" to "Ravaged Prairie", "Damor's Magi" to "Damor's Magic Shop",
		)
		val rewards = mapOf(
			"Econimi" to "Economize", "Magic S" to "Magic Shield", "Lockpic" to "Lockpick", "Immunit" to "Immunity",
			"Surroun" to "Surround Hit", "Sense M" to "Sense Magic", "Resista" to "Resistance", "Identif" to "Identify",
			"Apprais" to "Appraise", "Metabol" to "Metabolism", "Precisi" to "Precision", "Letharg" to "Lethargy",
			"Compani" to "Companion Mastery", "Spellkn" to "Spell Knowledge (#buffs)", "Arch" to "Arch class", "1 SP" to "1 skill point",
		)
	}
}

/** A quest location recorded for the quest guide (the Quests tab's Record buttons): where you stood
 *  at the quest giver or where its item is, and the character you had selected (mobile_ui.c ui_where).
 *  Kept between runs; the login screen's Export quest data shares them all as JSON. */
data class QuestMark(
	val id: String = UUID.randomUUID().toString().uppercase(),
	val kind: String,	// "giver", "item", or "step": a place on the way to the item (a hole, a door...)
	val rank: String, val who: String, val place: String, val reward: String,	// the quest, as the Quests tab shows it ("who" "" undiscovered)
	val x: Int, val y: Int,	// your tile
	val npc: String?, val npcX: Int?, val npcY: Int?,	// the character you had selected, when in sight
	val character: String,	// who recorded it
	val time: String,	// ISO 8601, UTC
	val step: Int? = null,	// a step's number on the way: 1 first
) {
	/** the quest it's for, the same for every record of it */
	val questKey: String get() = key(rank, who, place, reward)

	fun toJson(): JSONObject = JSONObject().apply {
		put("id", id); put("kind", kind); put("rank", rank); put("who", who); put("place", place); put("reward", reward)
		put("x", x); put("y", y)
		if (npc != null) { put("npc", npc); put("npcX", npcX); put("npcY", npcY) }
		put("character", character); put("time", time)
		if (step != null) put("step", step)
	}

	companion object {
		/** A quest's guide is its giver's: every quest from the same giver (Inga's four, Faiza's three, a Lab's two ...)
		 *  shares the same records. A pole or shrine (no giver) is its own. */
		fun key(rank: String, who: String, place: String, reward: String) =
			if (who.isEmpty()) listOf(rank, who, place, reward).joinToString("|") else listOf("giver", who, place).joinToString("|")
		fun key(q: Quest) = q.target.key

		fun fromJson(o: JSONObject) = QuestMark(
			id = o.optString("id").ifEmpty { UUID.randomUUID().toString().uppercase() }, kind = o.optString("kind"),
			rank = o.optString("rank"), who = o.optString("who"), place = o.optString("place"), reward = o.optString("reward"),
			x = o.optInt("x"), y = o.optInt("y"),
			npc = if (o.has("npc")) o.optString("npc") else null,
			npcX = if (o.has("npcX")) o.optInt("npcX") else null, npcY = if (o.has("npcY")) o.optInt("npcY") else null,
			character = o.optString("character"), time = o.optString("time"),
			step = if (o.has("step")) o.optInt("step") else null,
		)

		/** now, as iOS's JSONEncoder .iso8601 writes it */
		fun now(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
	}
}

/** The quest guide's arrow (the Quests tab's Track): which way to go for a quest's item (through its
 *  steps, if it has any: a hole, a door...), then its giver, from the recorded locations (QuestMark).
 *  Of several records of the same kind (and step), the nearest is the one pointed at. */
/** What a QuestMark is for: a quest (Quest.target), or a pole or a Seyan shrine (Spot.target). */
data class MarkTarget(val rank: String, val who: String, val place: String, val reward: String) {
	val key: String get() = QuestMark.key(rank, who, place, reward)
}

val Quest.target: MarkTarget get() = MarkTarget(rankName, if (kind == Quest.Kind.UNKNOWN) "" else who, place, reward)

/** A pole or a Seyan shrine, from the Poles and Shrines tabs (mobile_ui.c: ui_poles): somewhere to reach
 *  once. The guide's records for it (QuestMark) are "step"s on the way and an "item", the spot itself;
 *  their quest is rank "Pole" / "Shrine", place its area, reward which of the area's poles (the
 *  server's order: "1", "2"...; "R1"... a rebirth pole; "" a shrine). */
data class Spot(
	val id: Int,
	val pole: Boolean,	// else a shrine
	val area: String,
	val exp: Int,	// a pole's exp, 0 once reached (and for a rebirth pole)
	val reached: Boolean,
	val rebirth: Boolean,
	val nth: String,
) {
	val target: MarkTarget get() = MarkTarget(if (pole) "Pole" else "Shrine", "", area, nth)
}

/** the bulk sale (mobile_ui.c bulksell_start): running, items done with, items to sell */
data class BulkSell(val on: Boolean = false, val done: Int = 0, val total: Int = 0)

/** what a read recorded (mobile_ui.c pole_tell): a find, the pole or shrine (index into poles / shrines) it
 *  turned out to be, and where you stood */
data class PoleRec(val id: Int, val shrine: Boolean, val idx: Int, val x: Int, val y: Int)

/** ui_poles: the server's poles (all of them, those you reached marked) and the Seyan shrines */
data class PoleList(
	val seq: Int = 0,
	val poles: List<Spot> = emptyList(),
	val seyan: Int = -1,	// -1 not known yet, 0 not a Seyan'du (no shrine list), 1
	val shrines: List<Spot> = emptyList(),
	val state: Int = 0,	// 2 read, 3 the server didn't answer
	/** what this read recorded: GameModel.notePoleRead */
	val rec: List<PoleRec> = emptyList(),
) {
	companion object {
		fun parse(json: String): PoleList? {
			val o = obj(json) ?: return null
			val count = HashMap<String, Int>()
			val poles = arr(o.opt("poles")).mapIndexed { i, e ->
				val a = arr(e); val area = str(a.getOrNull(0)); val rb = int(a.getOrNull(3)) != 0
				val k = (if (rb) "R" else "") + area
				val c = (count[k] ?: 0) + 1
				count[k] = c
				Spot(i, true, area, int(a.getOrNull(1)), int(a.getOrNull(2)) != 0, rb, (if (rb) "R" else "") + c)
			}
			val shrines = arr(o.opt("shrines")).mapIndexed { i, e ->
				val a = arr(e)
				Spot(i, false, str(a.getOrNull(0)), 0, int(a.getOrNull(1)) != 0, false, "")
			}
			val rec = arr(o.opt("rec")).mapNotNull { e ->
				val a = ints(e)
				if (a.size == 5) PoleRec(a[0], a[1] != 0, a[2], a[3], a[4]) else null
			}
			return PoleList(int(o.opt("seq")), poles, int(o.opt("seyan")), shrines, int(o.opt("st")), rec)
		}
	}
}

data class QuestTrack(
	val key: String,	// QuestMark.questKey
	val giver: Boolean,	// pointing at the giver, else at the item or a step on the way
	val step: Int,	// the step pointed at, 1 first; 0 the item / giver itself
	val steps: Int,	// how many steps the item has
	val title: String,	// whose quest (the giver, or the place for an undiscovered one; a pole's / shrine's area)
	val what: String,	// what the item is: "Item", or "Pole" / "Shrine"
	val dist: Int,	// tiles away, -1 not known
	val angle: Float,	// on the screen, degrees clockwise from straight up
	val next: Boolean,	// Track again goes on to the giver (at the item; else it stops)
	val me: Pair<Int, Int>?,	// where you stand, for the map's markers
	val points: List<TrackPoint>,	// the quest's records, for the map's markers
)

/** A recorded place of the tracked quest, drawn on the maps. */
data class TrackPoint(
	val x: Int, val y: Int,
	val kind: String,	// "step", "item", "giver"
	val n: Int,	// a step's number
	val current: Boolean,	// the one the arrow points at
)

/** The contract you hold, from the server's /contract (read with the quest list). */
data class Contract(
	val mission: String,
	val tier: Int,	// 0 none, 1 green, 2 blue, 3 red
	val prog: Int, val goal: Int,
	val mods: List<String>,
) {
	companion object {
		fun parse(o: JSONObject) = Contract(
			mission = str(o.opt("mission")), tier = int(o.opt("tier")),
			prog = int(o.opt("prog")), goal = maxOf(1, int(o.opt("goal"))),
			mods = arr(o.opt("mods")).map { str(it) },
		)
	}
}

/** A seasonal challenge, from the server's /challenges (seasonal characters only). */
data class Challenge(val id: Int, val name: String, val done: Boolean) {
	companion object {
		/** what clearing 4, 8 and 12 of them gives (Server/helper.c check_challenge) */
		val rewards = listOf(4 to "Level 9 Soulstone", 8 to "Golden Grace Boots", 12 to "Ancient Belt Scroll")
	}
}

data class QuestList(
	val seq: Int = -1,
	val me: Int = 0,	// your rank number
	val list: List<Quest> = emptyList(),
	val contract: Contract? = null,
	val challenges: List<Challenge>? = null,	// null: not a seasonal character
) {
	companion object {
		fun parse(json: String): QuestList? {
			val o = obj(json) ?: return null
			val c = o.opt("chal")
			return QuestList(
				int(o.opt("seq")), int(o.opt("me")), arr(o.opt("list")).mapIndexed { i, q -> Quest.parse(i, arr(q)) },
				(o.opt("contract") as? JSONObject)?.let { Contract.parse(it) },
				if (c is JSONArray) arr(c).mapIndexed { i, a -> val x = arr(a); Challenge(i, str(x.getOrNull(0)), int(x.getOrNull(1)) != 0) } else null,
			)
		}
	}
}

/** One place in the waypoint list (standing at a waypoint), shown in the Waypoints panel. */
data class Waypoint(
	val nr: Int,	// the server's number: travel with it
	val known: Boolean,	// found and used in the world
	val name: String, val desc: String,
) {
	val id: Int get() = nr
	val sprite: Int get() = if (known) 4500 + nr else 4533 + nr
}

/** The open skill tree (mobile_ui.c put_tree): the class tree (which 1) or the contract tree (2).
 *  Nodes in the game's order: 0-2 next to the middle (left, top, right), then three past each
 *  of them (3-5 past 0, 6-8 past 1, 9-11 past 2). */
data class SkillTree(val which: Int, val have: Int, val all: Int, val center: Int, val nodes: List<Node>) {
	data class Node(
		val id: Int,
		val icon: Int,
		val learned: Boolean,
		val corrupted: Boolean,	// a corruptor changed it (the class tree)
		val name: String, val desc: String,
	)

	fun learned(n: Int): Boolean = nodes.getOrNull(n)?.learned ?: false
	/** can be allocated now: not yet, and the one before it is */
	fun open(n: Int): Boolean = !learned(n) && (parent(n) < 0 || learned(parent(n)))
	/** can be de-allocated: nothing past it is allocated */
	fun removable(n: Int): Boolean = learned(n) && children(n).none { learned(it) }

	companion object {
		/** the node a node hangs from (-1: from the middle) */
		fun parent(n: Int): Int = if (n < 3) -1 else (n - 3) / 3
		/** the nodes that hang from a node */
		fun children(n: Int): List<Int> = if (n < 3) listOf(3 + n * 3, 4 + n * 3, 5 + n * 3) else emptyList()

		fun parse(o: JSONObject): SkillTree = SkillTree(
			int(o.opt("which")), int(o.opt("have")), int(o.opt("all")), int(o.opt("center")),
			arr(o.opt("nodes")).mapIndexed { i, v ->
				val a = arr(v)
				Node(i, int(a.getOrNull(0)), int(a.getOrNull(1)) != 0, int(a.getOrNull(2)) != 0,
					str(a.getOrNull(3)).trim(), (str(a.getOrNull(4)) + str(a.getOrNull(5))).trim())
			},
		)
	}
}

data class XButton(val name: String, val skill: Int)

data class GameState(
	val hp: List<Int> = listOf(0, 0), val end: List<Int> = listOf(0, 0), val mana: List<Int> = listOf(0, 0),
	val name: String = "",
	val speed: Int = 0, val gold: Int = 0, val citem: Int = 0, val citemStack: Int = 0, val points: Int = 0, val avail: Int = 0,
	val weapon: Int = 0, val armor: Int = 0, val exp: Int = 0,
	val rank: String = "", val rankSprite: Int = 0, val rankNext: Int = 0, val rankFrom: Int = 0, val rankTo: Int = 0,	// rankNext: exp to the next rank, 0 at the top
	// pentagram quest, read from the chat log: in the pents, needed for the next solve (0 unknown), lit (-1 unknown)
	val inPents: Boolean = false, val pentNext: Int = 0, val pentActive: Int = -1,
	// the quest list (ui_quests): 0 never asked, 1 reading, 2 read, 3 no reply; seq counts finished reads
	val questState: Int = 0, val questSeq: Int = 0,
	/** buff gear: [on, both sets known, wearing 1 the buff gear / 2 the other set / 0 can't tell,
	 *  1 saving / 2 in the buff gear to cast / 0] (mobile_ui.c put_buffgear) */
	val bgear: List<Int>? = null,
	val bgearSets: String = "",	// the two sets' sprites, for the app to keep ("" none known)
	// the poles and shrines (ui_poles), the same way
	val poleState: Int = 0, val poleSeq: Int = 0,
	val bulkSell: BulkSell = BulkSell(),
	val bsPoints: Int = 0, val contractPoints: Int = 0,	// Black Stronghold points, contract (Osiris) points
	val shrine: Boolean = false,	// facing the gods' shrine: bag items can be donated
	// /fightback and /spellignore: 1 on, 0 off, -1 not known yet (read from the server's replies)
	val fightback: Int = -1, val spellIgnore: Int = -1,
	val inv: List<List<Int>> = emptyList(),	// [sprite, stack, locked]
	val worn: List<List<Int>> = emptyList(),	// [sprite, stack, blocked: the held item can't go here]
	val xbuttons: List<XButton> = emptyList(),
	/** what a spell button would take now (the skill / item picked with 📌): its skill number (-1 none) and name */
	val pickSkill: Int = -1, val pickName: String = "",
	val attrs: List<StatRow> = emptyList(),
	val skills: List<StatRow> = emptyList(),
	val gscroll: List<Int> = emptyList(),	// greater scrolls used: attribute points, of (10), skill points, of (one per skill known)
	val meta: List<MetaStat> = emptyList(),
	val buffs: List<Int> = emptyList(),
	val buffLeft: List<Int> = emptyList(),	// per buff, how much is left: 0..16
	val targetNr: Int = 0, val target: String = "", val targetBadge: Int = 0,	// targetBadge: their rank insignia sprite, 0 not known yet
	val attackNr: Int = 0,	// who you're fighting (the server's attack target), 0 none
	val shop: Int = 0, val dialog: Boolean = false, val look: Boolean = false,
	val toggles: List<Int> = listOf(0, 0, 0, 0, 0),	// show_proz, show_stats, hide, show_names, show_bars
	val net: Int = 0, val exited: Boolean = false,
	val lookInfo: LookInfo = LookInfo(),
	val shopInfo: ShopInfo? = null,
	val noteInfo: NoteInfo? = null,
	val waypoints: List<Waypoint>? = null,	// the waypoint list is open
	/** the skill trees' points: [class to spend, class in all, contract to spend, contract in all] */
	val treePoints: List<Int> = listOf(0, 0, 0, 0),
	val tree: SkillTree? = null,	// a skill tree is open
	val casino: Casino? = null,
	val bank: Bank? = null,
) {
	/** A spell button set to a bag slot (100+) or a gear slot (200+): what's in that slot now, [sprite, stack]. */
	fun xbuttonItem(n: Int): List<Int>? = slotItem(xbuttons.getOrNull(n)?.skill ?: -1)
	fun slotItem(sk: Int): List<Int>? {
		if (sk < 100 || sk >= 300) return null	// 300+: a macro
		return if (sk >= 200) worn.getOrNull(sk - 200) ?: listOf(0, 0) else inv.getOrNull(sk - 100) ?: listOf(0, 0, 0)
	}

	/** The Combat tab's sections: the general stats, then offense and defense, each split
	 *  where the server's "Active Stats" heading starts the numbers of your skills and spells.
	 *  A defense stat also on the offense side (Cast Speed, Thorns ...) shows once; headings
	 *  with nothing under them are left out. */
	val combatGroups: List<MetaGroup> get() {
		val out = mutableListOf<MetaGroup>()
		val seen = mutableSetOf<String>()
		for (sec in 0 until 3) {
			val base = listOf("General", "Offense", "Defense")[sec]
			var title = base
			var rows = mutableListOf<MetaStat>()
			fun flush() { if (rows.isNotEmpty()) out.add(MetaGroup(title, rows)); rows = mutableListOf() }
			for (s in meta) {
				if (s.section != sec) continue
				if (s.heading) {
					flush()
					title = if (s.name.startsWith("Active")) "$base — your skills & spells" else base
				} else if (sec != 2 || s.name !in seen) {
					rows.add(s)
					seen.add(s.name)
				}
			}
			flush()
		}
		return out
	}

	/** Knows Ghost Companion or Shadow Copy: the spell bar gets a third page of companion commands. */
	val summoner: Boolean get() = summonSkill != null

	/** Blast (or Scorch, its other form), if this character knows it. */
	val blastSkill: StatRow? get() = skills.firstOrNull { it.name.startsWith("Blast") && it.base > 0 }

	/** Identify, if this character knows it (the server sends the row only then; its base is 0). */
	val identifySkill: StatRow? get() = skills.firstOrNull { it.nr == 52 }

	/** The summoning spell this character knows: Ghost Companion, else Shadow Copy. */
	val summonSkill: StatRow? get() {
		fun known(n: String) = skills.firstOrNull { it.name == n && it.base > 0 }
		return known("Ghost Companion") ?: known("Shadow Copy")
	}

	companion object {
		fun parse(json: String): GameState? {
			val o = obj(json) ?: return null
			val pk = arr(o.opt("pick"))
			val p = ints(o.opt("pents"))
			val qs = ints(o.opt("quests"))
			val lk = o.optJSONObject("lk")
			return GameState(
				hp = ints(o.opt("hp")), end = ints(o.opt("end")), mana = ints(o.opt("mana")),
				name = str(o.opt("name")),
				speed = int(o.opt("speed")), gold = int(o.opt("gold")), citem = int(o.opt("citem")), citemStack = int(o.opt("citem_s")),
				points = int(o.opt("points")), avail = int(o.opt("avail")),
				weapon = int(o.opt("weapon")), armor = int(o.opt("armor")), exp = int(o.opt("exp")),
				shrine = int(o.opt("shrine")) != 0,
				fightback = ints(o.opt("fight")).getOrNull(0) ?: -1, spellIgnore = ints(o.opt("fight")).getOrNull(1) ?: -1,
				pickSkill = if (pk.isNotEmpty()) int(pk[0]) else -1, pickName = str(pk.getOrNull(1)),
				inPents = (p.getOrNull(0) ?: 0) != 0, pentNext = p.getOrNull(1) ?: 0, pentActive = p.getOrNull(2) ?: -1,
				questState = qs.getOrNull(0) ?: 0, questSeq = qs.getOrNull(1) ?: 0,
				bgear = (o.opt("bgear") as? JSONArray)?.let { ints(it) },
				bgearSets = str(o.opt("bgear_sets")),
				poleState = ints(o.opt("poles")).getOrNull(0) ?: 0, poleSeq = ints(o.opt("poles")).getOrNull(1) ?: 0,
				bulkSell = ints(o.opt("bulk")).takeIf { it.size == 3 }?.let { BulkSell(it[0] != 0, it[1], it[2]) } ?: BulkSell(),
				bsPoints = ints(o.opt("bsos")).getOrNull(0) ?: 0, contractPoints = ints(o.opt("bsos")).getOrNull(1) ?: 0,
				rank = str(o.opt("rank")), rankSprite = int(o.opt("rank_spr")), rankNext = int(o.opt("rank_next")),
				rankFrom = int(o.opt("rank_from")), rankTo = int(o.opt("rank_to")),
				inv = arr(o.opt("inv")).map { ints(it) },
				worn = arr(o.opt("worn")).map { ints(it) },
				xbuttons = arr(o.opt("xb")).map { val a = arr(it); XButton(str(a.firstOrNull()), int(a.getOrNull(1))) },
				attrs = arr(o.opt("attr")).mapIndexed { i, v ->
					val a = arr(v)
					StatRow(i, str(a.getOrNull(0)), int(a.getOrNull(1)), int(a.getOrNull(2)), int(a.getOrNull(3)), int(a.getOrNull(4)), 1,
						max = int(a.getOrNull(5)), greater = int(a.getOrNull(6)))
				},
				gscroll = ints(o.opt("gscroll")),
				skills = arr(o.opt("skills")).map { v ->
					val a = arr(v)
					StatRow(100 + int(a.getOrNull(0)), str(a.getOrNull(1)), int(a.getOrNull(2)), int(a.getOrNull(3)),
						int(a.getOrNull(4)), int(a.getOrNull(5)), int(a.getOrNull(6)),
						nr = int(a.getOrNull(7)), used = int(a.getOrNull(8)) != 0, max = int(a.getOrNull(9)), greater = int(a.getOrNull(10)))
				},
				meta = arr(o.opt("meta")).map { v ->
					val a = arr(v)
					MetaStat(int(a.getOrNull(0)), int(a.getOrNull(1)) != 0, str(a.getOrNull(2)), str(a.getOrNull(3)),
						str(a.getOrNull(4)), str(a.getOrNull(6)), int(a.getOrNull(5)))
				},
				buffs = ints(o.opt("buffs")),
				buffLeft = ints(o.opt("buffl")),
				targetNr = int(o.opt("target_nr")), target = str(o.opt("target")), targetBadge = int(o.opt("target_badge")), attackNr = int(o.opt("attack_nr")),
				shop = int(o.opt("shop")), dialog = int(o.opt("dialog")) != 0, look = int(o.opt("look")) != 0,
				toggles = ints(o.opt("toggles")),
				net = int(o.opt("net")), exited = int(o.opt("exit")) != 0,
				shopInfo = o.optJSONObject("shp")?.let { ShopInfo.parse(it) },
				noteInfo = o.optJSONObject("note")?.let { NoteInfo.parse(it) },
				waypoints = (o.opt("wps") as? JSONArray)?.let { w ->
					arr(w).map { val a = arr(it); Waypoint(int(a.getOrNull(0)), int(a.getOrNull(1)) != 0, str(a.getOrNull(2)), str(a.getOrNull(3))) }
				},
				treePoints = (ints(o.opt("tpts")) + listOf(0, 0, 0, 0)).take(4),
				tree = o.optJSONObject("tree")?.let { SkillTree.parse(it) },
				casino = o.optJSONObject("casino")?.let { Casino.parse(it) },
				bank = o.optJSONObject("bank")?.let { Bank.parse(it) },
				lookInfo = if (lk != null) LookInfo(
					seq = int(lk.opt("seq")), name = str(lk.opt("name")), rank = str(lk.opt("rank")),
					badge = int(lk.opt("badge")), sprite = int(lk.opt("sprite")),
					hp = ints(lk.opt("hp")), end = ints(lk.opt("end")), mana = ints(lk.opt("mana")), worn = ints(lk.opt("worn")),
				) else LookInfo(),
			)
		}
	}
}

data class LogLine(
	val id: Int,
	val font: Int,
	val text: String,
	val kind: Int = 0,	// 0 chat, 1 a notice's first line, 2 the rest of it (mobile_ui.c: is_notice)
	val chan: ChatTab? = null,	// which chat tab besides All shows it (null: only All)
) {
	val notice: Boolean get() = kind != 0
}

/** A tab of the Chat panel: everything, one channel, or the talk with one player. */
sealed class ChatTab {
	object All : ChatTab()
	object Shout : ChatTab()
	object Local : ChatTab()
	object Group : ChatTab()
	data class Dm(val name: String) : ChatTab()

	val label: String get() = when (this) {
		All -> "All"; Shout -> "Shout"; Local -> "Local"; Group -> "Group"; is Dm -> name
	}

	/** what a line typed on this tab is sent with (the server's #shout, #gtell, #tell) */
	val prefix: String get() = when (this) {
		Shout -> "/shout "; Group -> "/gtell "; is Dm -> "/tell $name "; else -> ""
	}

	val peer: String? get() = (this as? Dm)?.name
}

/** Sorts chat lines into channels by the server's wording (svr_do.c: do_tell,
 *  do_gtell, do_shout, do_area_say1). A long message the game wrapped onto more
 *  lines keeps its channel until the closing quote. */
class ChatSorter {
	private var carry: ChatTab? = null
	private var carried = 0

	fun sort(l: LogLine): ChatTab? {
		if (l.notice) { carry = null; return null }
		val t = l.text.trim()
		match(l.font, t)?.let { tab ->
			carry = if (t.contains("\"") && !t.endsWith("\"")) tab else null
			carried = 0
			// an invite wrapped onto a second line ("group."): just that one more line
			if (inviter(t) != null) { carry = if (t.endsWith("group.")) null else tab; carried = 3 }
			return tab
		}
		val c = carry ?: return null
		carried += 1
		if (t.endsWith("\"") || carried >= 4) carry = null
		return c
	}

	companion object {
		/** the text before sep, if it looks like a name (no quotes, not too long) */
		private fun lead(t: String, sep: String): String? {
			val i = t.indexOf(sep)
			if (i < 0) return null
			val n = t.substring(0, i)
			return if (n.isNotEmpty() && n.length <= 40 && !n.contains("\"")) n else null
		}

		val groupNews = listOf(" added to your group.", " removed from your group.", "Two way group established.",
			"You are now part of ", "You are no longer part of ", "Inactive player removed from your group.",
			"You don't have a group to talk to!")

		/** an incoming tell's sender and words: `NAME tells you: "..."` (font 7; Somebody when you can't see them) */
		fun tell(font: Int, text: String): Pair<String, String>? {
			if (font != 7) return null
			val t = text.trim()
			val sep = " tells you: \""
			val n = lead(t, sep) ?: return null
			return n to unquote(t.substring(t.indexOf(sep) + sep.length))
		}

		fun unquote(text: String): String {
			val t = text.trim()
			return if (t.endsWith("\"")) t.dropLast(1) else t
		}

		/** who asked you into their group: the server's `Use "#group NAME" to add her/him to your group.`
		 *  (svr_do.c: do_group), sent when someone adds you and you haven't added them. The game wraps
		 *  log lines at 48 letters (engine.c: tlog), so this is usually only its first line. */
		fun inviter(text: String): String? {
			val t = text.trim()
			val pre = "Use \"#group "
			val post = "\" to add her/him to your group."
			if (!t.startsWith(pre)) return null
			val rest = t.substring(pre.length)
			val q = rest.indexOf('"')
			if (q <= 0) return null
			val n = rest.substring(0, q)
			val tail = rest.substring(q)
			return if (!n.contains(" ") && tail.length >= 4 && post.startsWith(tail)) n else null
		}

		fun match(font: Int, t: String): ChatTab? {
			if (font == 7) lead(t, " tells you: \"")?.let { n -> return if (n == "Somebody") ChatTab.Local else ChatTab.Dm(n) }
			if (t.startsWith("Told the group: \"")) return ChatTab.Group
			if (t.startsWith("Told ")) lead(t.substring(5), ": \"")?.let { n -> if (!n.contains(" ")) return ChatTab.Dm(n) }
			if (lead(t, " group-tells: \"") != null) return ChatTab.Group
			if (lead(t, " shouts: \"") != null) return ChatTab.Shout
			if (groupNews.any { t.contains(it) } || inviter(t) != null) return ChatTab.Group
			lead(t, ": \"")?.let { n -> if (!n.contains(":")) return ChatTab.Local }
			return null
		}
	}
}

/** A player in the #who list. */
data class WhoEntry(
	val rank: String,
	val name: String,	// cut to 10 letters by the server; #tell and #group take the start of a name
	val area: String,
	val staff: Boolean = false,
) { val id: String get() = name }

/** Someone in your group (#group): acknowledged when they added you back. */
data class GroupMember(
	val name: String,
	val acked: Boolean = true,
	val hp: String = "", val end: String = "", val mana: String = "",
) { val id: String get() = name }

/** A short message about you (an item you got, a spell on you, exhaustion...),
 *  shown briefly over the map instead of in the last lines of chat. */
data class Toast(val id: Int, val font: Int, val text: String)

/** An item's description, shown on the main screen instead of only in chat.
 *  The server sends it as ordinary chat lines (look_driver), so the lines that
 *  arrive right after a 🔍 are caught (see GameModel.catchLook). */
data class ItemCard(
	val sprite: Int,
	val source: ItemSource? = null,	// the slot it was looked at in: the card's buttons act on it
	val title: String? = null,
	val lines: List<LogLine> = emptyList(),
	val id: Long = nextId(),
)

/** Where an item on the card was looked at */
sealed class ItemSource {
	data class Inv(val i: Int) : ItemSource()		// backpack
	data class Worn(val slot: Int) : ItemSource()		// equipment
	data class Ware(val i: Int) : ItemSource()		// a shop's or grave's wares
	data class Depot(val i: Int) : ItemSource()		// a depot slot
	data class ShopInv(val i: Int) : ItemSource()		// your backpack beside a shop or depot
	data class Smith(val i: Int) : ItemSource()		// a blacksmith slot
}

private var idCounter = 0L
fun nextId(): Long = ++idCounter

data class LoginState(
	val race: Int = 1, val sex: Int = 1, val gamemode: Int = 0, val season: Int = 1,
	val sound: Boolean = false, val shadow: Boolean = false, val dark: Boolean = false, val existing: Boolean = false, val busy: Boolean = false,
	val dev: Boolean = false,	// Server: the Dev one at host, not the live one
	val bundle: Boolean = false,	// Load bundle brought settings: take them (webLoginBundleTake)
	val lib: Int = 0,	// changes whenever the in-app character library does (webLoginChars)
	val account: String = "", val classname: String = "", val name: String = "", val pass: String = "", val desc: String = "", val status: String = "",
	val host: String = "",
	val display: List<Int> = listOf(0, 0, 0, 0, 0),	// show_proz, show_stats, hide, show_names, show_bars (as GameState.toggles)
) {
	companion object {
		fun parse(json: String): LoginState? {
			val o = obj(json) ?: return null
			return LoginState(
				race = int(o.opt("race")), sex = int(o.opt("sex")), gamemode = int(o.opt("gamemode")), season = int(o.opt("season")),
				sound = int(o.opt("sound")) != 0, shadow = int(o.opt("shadow")) != 0, dark = int(o.opt("dark")) != 0,
				existing = int(o.opt("existing")) != 0, busy = int(o.opt("busy")) != 0, dev = int(o.opt("dev")) != 0,
				bundle = int(o.opt("bundle")) != 0,
				lib = int(o.opt("lib")),
				account = str(o.opt("account")), classname = str(o.opt("classname")),
				name = str(o.opt("name")), pass = str(o.opt("pass")), desc = str(o.opt("desc")), status = str(o.opt("status")),
				host = str(o.opt("host")),
				display = ints(o.opt("display")),
			)
		}
	}
}

/** A character kept in the app (launcher.c web_login_chars): every one played here is,
 *  so the login screen can switch between them without the file picker. */
data class CharEntry(
	val file: String = "", val name: String = "", val classname: String = "",
	val hard: Boolean = false, val legacy: Boolean = false, val current: Boolean = false,
	val saved: Long = 0,	// seconds since 1970
) {
	companion object {
		fun list(json: String): List<CharEntry> {
			val o = obj(json) ?: return emptyList()
			return arr(o.opt("chars")).mapNotNull { a ->
				val c = a as? JSONObject ?: return@mapNotNull null
				CharEntry(
					file = str(c.opt("file")), name = str(c.opt("name")), classname = str(c.opt("class")),
					hard = int(c.opt("hard")) != 0, legacy = int(c.opt("legacy")) != 0, current = int(c.opt("current")) != 0,
					saved = (c.opt("saved") as? Number)?.toLong() ?: 0L,
				)
			}
		}
	}
}

data class MenuItem(
	val icon: String,
	val label: String,
	val danger: Boolean = false,
	val id: Long = nextId(),
	val act: () -> Unit,
)

data class ContextMenu(
	val title: String,
	val items: List<MenuItem>,
	val at: Offset? = null,	// beside this point (dp), or centered
	val id: Long = nextId(),
)

enum class Sheet { BAG, HERO, CHAT, MAP, LOOK, SHOP, NOTE, WPS, TREE, CASINO, SETTINGS, GUIDE }

/** A page of the Gear Guide: a server command that lists gear and what it needs
 *  (svr_do.c: do_listweapons, do_listarmors, do_listbelts, do_listrings, do_listtarots). */
data class GuideTopic(
	val cmd: String,
	val label: String,
	val skills: List<String> = emptyList(),	// the skills a "Skill" column means
) { val id: String get() = cmd }

enum class GuideCategory(val label: String) {
	WEAPONS("Weapons"), ARMOR("Armor"), BELTS("Belts"), RINGS("Rings"), TAROT("Tarot");

	val topics: List<GuideTopic> get() = when (this) {
		WEAPONS -> listOf(
			Triple("claw", "Claw", listOf("Hand to Hand")), Triple("dagger", "Dagger", listOf("Dagger")),
			Triple("staff", "Staff", listOf("Staff")), Triple("spear", "Spear", listOf("Dagger", "Staff")),
			Triple("shield", "Shield", listOf("Shield")), Triple("sword", "Sword", listOf("Sword")),
			Triple("dualsword", "Dual Sword", listOf("Dual Wield")), Triple("axe", "Axe", listOf("Axe")),
			Triple("twohander", "Two-Hander", listOf("Two-Handed")), Triple("greataxe", "Greataxe", listOf("Axe", "Two-Handed")),
		).map { GuideTopic("/weapon ${it.first}", it.second, it.third) }
		ARMOR -> listOf(GuideTopic("/armor", "Armor"))
		BELTS -> listOf(GuideTopic("/belt", "Belts"))
		RINGS -> listOf("Diamond", "Sapphire", "Ruby", "Amethyst", "Topaz", "Emerald", "Spinel", "Citrine", "Opal",
			"Aquamarine", "Beryl", "Zircon", "Sphalerite").map { GuideTopic("/ring ${it.lowercase()}", it) }
		TAROT -> listOf("Fool · Magician", "Priestess · Empress", "Emperor · Hierophant", "Lovers · Chariot", "Strength · Hermit",
			"Wheel · Justice", "Hanged Man · Death", "Temperance · Devil", "Tower · Star", "Moon · Sun",
			"Judgement · World").mapIndexed { i, l -> GuideTopic("/tarot ${i * 2}", l) }
	}
}

/** A skill or item was selected for a spell button: the whole bar pops up to pick one. */
data class Assign(val title: String, val sprite: Int = 0)

/** One of the six macro buttons, the spell bar's sixth column (two per page:
 *  slot = page × 2 + row). The player names it and picks the skills, in order,
 *  and who they're cast on (Settings); mobile_ui.c (ui_macro) casts them one
 *  after another. */
data class MacroDef(
	val name: String,
	val who: Int,	// who it selects first: 0 yourself, 1 no one (your target as it is),
			// 2 your Ghost Companion, 3 the nearest enemy (mobile_ui.c macro_run)
	val skills: List<Int>,	// the server's skill numbers, in order
	val unselect: Boolean = false,	// select no one when it's done
) {
	val icon: String get() = if (skills == listOf(26)) "💚" else "🔁"

	fun toJson(): JSONObject = JSONObject().put("name", name).put("who", who).put("skills", JSONArray(skills)).put("unselect", unselect)

	companion object {
		val whoNames = listOf("Self", "Target", "Companion", "Enemy")	// the picker
		val whoText = listOf("yourself", "your target", "your companion", "the nearest enemy")
		const val MAX_SKILLS = 12
		const val LIGHT = 50	// everyone can cast Light, learned or not: it isn't in the Hero list

		// Bless 21, Protect 17, Enhance 18, Haste 47, Magic Shield 11, Heal 26
		val respellOther = MacroDef("Respell Other", 1, listOf(21, 17, 18))
		val respellSelf = MacroDef("Respell Self", 0, listOf(21, 17, 18, 47, 11), unselect = true)
		val defaults = listOf(
			respellOther, respellSelf,
			respellOther, respellSelf,
			MacroDef("Respell Summon", 2, listOf(21, 17, 18)),
			MacroDef("Heal Summon", 2, listOf(26)),
		)

		fun fromJson(o: JSONObject) = MacroDef(	// saved before "unselect" was there: false
			o.optString("name"), o.optInt("who"), ints(o.optJSONArray("skills")), o.optBoolean("unselect", false))
	}
}

/** One choice of a long-press radial menu: just an icon. */
data class RadialItem(
	val icon: String,
	val danger: Boolean = false,
	val tint: Color? = null,	// its outline: what it goes for, in the colour of its box on the map (RadialItem.SOMEONE ...)
	val id: Long = nextId(),
	val act: () -> Unit,
) {
	companion object {
		// the target boxes' colours (mobile.c draw_aim)
		val SOMEONE = Color(255, 90, 70)
		val ITEM = Color(120, 220, 255)
		val TILE = Color(255, 200, 60)
	}

	/** Where this kind of choice always sits in the ring (Radial.SLOTS), so the
	 *  player's finger learns the way: a choice that doesn't apply leaves its
	 *  spot empty instead of the others moving round. */
	val slot: Int get() = Radial.slot(icon)
}

/** Long-press menu: the choices sit in a ring around the finger; drag onto one
 *  and let go to do it. Letting go anywhere else does nothing. */
data class Radial(
	val owner: String,	// what opened it ("map", "inv3", ...)
	val center: Offset,	// dp
	val items: List<RadialItem>,
	val positions: List<Offset>,
	val hover: Long? = null,
	val finger: Offset? = null,
) {
	companion object {
		const val ICON_SIZE = 52f
		const val RADIUS = 84f

		/** Eight spots around the finger, clockwise from the top, each for one kind of choice: */
		const val SLOTS = 8
		fun slot(icon: String): Int = when (icon) {
			"✋", "🔄", "📥", "📤", "⬇️" -> 1		// top right: in your hand (take, swap, put here, take off, drop)
			"🔍", "📖" -> 2				// right: look at the item / skill
			"🎯", "🚫", "📌", "🔟" -> 3		// bottom right: aim (spell target), pin to a spell button, buy ten
			"🚶" -> 4					// bottom: walk here
			"⤵️", "💰", "✂️", "🏦" -> 5		// bottom left: face this way; sell, split, store in the depot
			"⚔️", "🎁", "🙏", "🗑️" -> 6		// left: attack, give away, donate, destroy
			"👁️" -> 7					// top left: look at the character
			else -> 0					// top: use it (use, cast, buy, macros, companion commands...)
		}
	}
}

/** Small saved settings (UserDefaults on iOS). */
object Prefs {
	lateinit var p: SharedPreferences
	/** the app's own files (Application Support on iOS): the quest location log */
	lateinit var dir: File
	/** what the APK ships (assets/game): the quest guide's built-in locations */
	lateinit var assets: AssetManager
	fun init(c: Context) { p = c.getSharedPreferences("tlg", Context.MODE_PRIVATE); dir = c.filesDir; assets = c.applicationContext.assets }
}

object GameModel {
	private val main = Handler(Looper.getMainLooper())
	private fun after(seconds: Double, block: () -> Unit) { main.postDelayed(block, (seconds * 1000).toLong()) }

	var loginVisible by mutableStateOf(false)
	var gameVisible by mutableStateOf(false)
	var login by mutableStateOf<LoginState?>(null)
	var chars by mutableStateOf<List<CharEntry>>(emptyList())	// the characters kept in the app (pollLogin)
	private var charsSeen = -1
	var st by mutableStateOf<GameState?>(null)

	/** Controls drawn over the map (dp): a touch that starts on one never reaches the map. */
	val mapBlockers = HashMap<String, Rect>()
	/** Areas a control's gesture just took a touch in (dp, when):
	 *  a map touch that started there ends without a tap (TouchSurface). */
	val mapClaims = ArrayList<Pair<Rect, Double>>()
	fun claimMapTouch(rect: Rect) {
		val t = now()
		mapClaims.removeAll { t - it.second > 3 }
		mapClaims.add(rect to t)
	}

	var log by mutableStateOf<List<LogLine>>(emptyList())

	/** The six macro buttons, as the player set them up (Settings); remembered. */
	private var _macros by mutableStateOf<List<MacroDef>?>(null)
	var macros: List<MacroDef>
		get() = _macros ?: loadMacros().also { _macros = it }
		set(v) {
			_macros = v
			Prefs.p.edit().putString("macros", JSONArray(v.map { it.toJson() }).toString()).apply()
		}
	private fun loadMacros(): List<MacroDef> {
		val s = Prefs.p.getString("macros", null) ?: return MacroDef.defaults
		return try {
			val a = JSONArray(s)
			val list = List(a.length()) { MacroDef.fromJson(a.getJSONObject(it)) }
			if (list.size == MacroDef.defaults.size) list else MacroDef.defaults
		} catch (e: Exception) { MacroDef.defaults }
	}

	/** The Attack button is a Blast button (triple-tap it to switch); remembered. */
	private var _blastMode by mutableStateOf<Boolean?>(null)
	var blastMode: Boolean
		get() = _blastMode ?: Prefs.p.getBoolean("blastMode", false).also { _blastMode = it }
		set(v) { _blastMode = v; Prefs.p.edit().putBoolean("blastMode", v).apply() }

	/** The Use button is a Pent button (triple-tap it to switch); remembered. */
	private var _pentMode by mutableStateOf<Boolean?>(null)
	var pentMode: Boolean
		get() = _pentMode ?: Prefs.p.getBoolean("pentMode", false).also { _pentMode = it }
		set(v) { _pentMode = v; Prefs.p.edit().putBoolean("pentMode", v).apply() }

	/** A tablet held sideways: play with a touchpad (under the chat) that moves a cursor
	 *  over the map, and Shift / Ctrl / Alt keys where the minimap was (Settings); remembered. */
	/** Chat (Settings): answer a group invite by adding them back (#group NAME) right away; remembered. */
	private var _autoGroup by mutableStateOf<Boolean?>(null)
	var autoGroup: Boolean
		get() = _autoGroup ?: Prefs.p.getBoolean("autoGroup", false).also { _autoGroup = it }
		set(v) { _autoGroup = v; Prefs.p.edit().putBoolean("autoGroup", v).apply() }
	/** Chat (Settings): a tell that comes in while the app is in the background shows as a notification; remembered, on at first. */
	private var _notifyTells by mutableStateOf<Boolean?>(null)
	var notifyTells: Boolean
		get() = _notifyTells ?: Prefs.p.getBoolean("notifyTells", true).also { _notifyTells = it }
		set(v) { _notifyTells = v; Prefs.p.edit().putBoolean("notifyTells", v).apply(); if (v) TellNotes.ask() }
	private var _touchpadMode by mutableStateOf<Boolean?>(null)
	var touchpadMode: Boolean
		get() = _touchpadMode ?: Prefs.p.getBoolean("touchpadMode", false).also { _touchpadMode = it }
		set(v) { _touchpadMode = v; Prefs.p.edit().putBoolean("touchpadMode", v).apply() }
	/** How loud the game's sounds play, 0..100 (Settings); remembered. */
	// ---------------------------------------------------------------- buff gear

	// Settings' buff gear: respell macros swap to it to cast a buff (mobile_ui.c bg_skill),
	// and back afterwards (mobile_ui.c bg_ready / bg_tick). The game learns what both sets look
	// like ("Save buff gear", ui_buffgear_learn); the sets and the switch are kept per character.
	private var bgName: String? = null
	private fun bgKey(name: String) = "buffgear." + name.lowercase()
	private fun bgOnKey(name: String) = "buffgearOn." + name.lowercase()

	/** after a state update: a character just logged in gets its saved sets; after that the game's are kept */
	private fun buffGearSync(s: GameState) {
		if (s.bgear == null || s.name.isEmpty()) return
		if (bgName != s.name) {
			bgName = s.name
			Native.uiBuffgear(if (Prefs.p.getBoolean(bgOnKey(s.name), false)) 1 else 0, Prefs.p.getString(bgKey(s.name), null) ?: "")
			after(0.08) { poll() }
			return
		}
		if (s.bgearSets.isNotEmpty() && s.bgearSets != Prefs.p.getString(bgKey(s.name), null))
			Prefs.p.edit().putString(bgKey(s.name), s.bgearSets).apply()
	}

	fun buffGearToggle() {
		val s = st ?: return
		val bg = s.bgear ?: return
		if (s.name.isEmpty()) return
		val on = (bg.getOrNull(0) ?: 0) == 0
		Prefs.p.edit().putBoolean(bgOnKey(s.name), on).apply()
		Native.uiBuffgear(if (on) 1 else 0, s.bgearSets)
		showHint(if (on) "Macros swap to your buff gear to cast" else "Buff gear swapping off")
		after(0.08) { poll() }
	}

	fun buffGearLearn() { Native.uiBuffgearLearn(); after(0.08) { poll() } }

	fun buffGearForget() {
		val s = st ?: return
		val bg = s.bgear ?: return
		if (s.name.isEmpty()) return
		Prefs.p.edit().putString(bgKey(s.name), "").apply()
		Native.uiBuffgear(bg.getOrNull(0) ?: 0, "")
		after(0.08) { poll() }
	}

	/** Settings' note under the buff gear buttons */
	val buffGearNote = "With it on, respell macros swap to your buff gear before they cast Bless, Protect, Enhance, " +
		"Magic Shield, Haste or Pulse, and swap back to your other set once the last one has gone off. Heal, Light and the rest " +
		"are cast in whatever you have on. " +
		"Charms aren't swapped. It follows small changes to your gear; if it can't tell your sets apart any more, save it again."

	/** Settings' line under the buff gear switch: what you're wearing */
	fun buffGearStatus(bg: List<Int>): String {
		val have = (bg.getOrNull(1) ?: 0) != 0
		val busy = bg.getOrNull(3) ?: 0
		return when {
			busy == 1 -> "Saving: swapping to your other set and back..."
			!have -> "Not saved yet. Put on the gear you want to cast buffs in, then tap Save buff gear: it swaps to your other set and back to learn what both look like."
			bg.getOrNull(2) == 1 -> "You're wearing your buff gear." + if (busy == 2) " It swaps back once the casting is done." else ""
			bg.getOrNull(2) == 2 -> "You're wearing your other set."
			else -> "Can't tell which set you're wearing: the gear that told them apart has changed. Put on your buff gear and save it again."
		}
	}

	private var _volume by mutableStateOf<Int?>(null)
	var volume: Int
		get() = _volume ?: Prefs.p.getInt("volume", 100).also { _volume = it }
		set(v) { _volume = v; Prefs.p.edit().putInt("volume", v).apply(); Native.soundSetVolume(v) }
	/** The touchpad is in use: switched on, and a tablet held sideways. */
	val touchpad: Boolean get() = touchpadMode && wide
	/** The touchpad's cursor over the map (window dp); null: not shown. */
	var cursor by mutableStateOf<Offset?>(null); private set
	/** Shift 1, Ctrl 2, Alt 4: held down now, on for the next click, or locked on (tap the key: off → next click → locked → off) */
	var modHeld by mutableStateOf(0); private set
	var modOnce by mutableStateOf(0); private set
	var modLocked by mutableStateOf(0); private set
	val mods: Int get() = modHeld or modOnce or modLocked
	private val modDownAt = HashMap<Int, Double>()
	private var clickedWhileHeld = false
	/** Touch play on the map: the cursor steps aside until the touchpad is used again. */
	var cursorHidden by mutableStateOf(false); private set
	/** The map's playfield in the window (top, right, bottom, left corners, dp): touchpad
	 *  mode keeps the pad and the keys in the black beyond it. It changes with the zoom. */
	var diamond by mutableStateOf<List<Offset>>(emptyList()); private set

	private var _sheet by mutableStateOf<Sheet?>(null)
	var sheet: Sheet?
		get() = _sheet
		set(value) {
			val oldValue = _sheet
			_sheet = value
			if (gameSwitch) return	// the game opened / closed a window itself
			// the Shop panel went away (✕, a tap outside, another panel...): close the game's shop too
			if (oldValue == Sheet.SHOP && value != Sheet.SHOP && gameVisible && st?.shopInfo != null) Native.uiQueue(Op.SHOP_CLOSE.v, 0, 0, 0)
			// ... and the notice panel: like the window's ✕ (a closed new player notice skips the tutorials)
			if (oldValue == Sheet.NOTE && value != Sheet.NOTE && gameVisible && st?.noteInfo != null) Native.uiQueue(Op.NOTE.v, NoteButton.CLOSE, 0, 0)
			// ... and the waypoint list
			if (oldValue == Sheet.WPS && value != Sheet.WPS && gameVisible && st?.waypoints != null) Native.uiQueue(Op.WPS_CLOSE.v, 0, 0, 0)
			// ... and the skill tree
			if (oldValue == Sheet.TREE && value != Sheet.TREE && gameVisible && st?.tree != null) Native.uiQueue(Op.TREE.v, 0, 0, 0)
		}

	var drawerOpen by mutableStateOf(false)
	/** the Character panel's tab: 0 stats, 1 quests; remembered while the app runs */
	var heroTab by mutableStateOf(0)
	/** the quests you haven't done (the Quests tab), as of the last read */
	var quests by mutableStateOf(QuestList()); private set
	/** the poles and Seyan shrines (the Poles and Shrines tabs), as of the last read */
	var poles by mutableStateOf(PoleList()); private set
	/** the Poles and Shrines tabs' Show reached; remembered */
	private var _showReached by mutableStateOf<Boolean?>(null)
	var showReached: Boolean
		get() = _showReached ?: Prefs.p.getBoolean("showReached", false).also { _showReached = it }
		set(v) { _showReached = v; Prefs.p.edit().putBoolean("showReached", v).apply() }
	/** the Quests tab's Record switch: each quest shows buttons that save where its giver / item is; remembered */
	private var _questRecord by mutableStateOf<Boolean?>(null)
	var questRecord: Boolean
		get() = _questRecord ?: Prefs.p.getBoolean("questRecord", false).also { _questRecord = it }
		set(v) { _questRecord = v; Prefs.p.edit().putBoolean("questRecord", v).apply() }
	/** the Quests tab lists the done quests too (greyed), so one turned in before it was recorded can still be */
	private var _questShowDone by mutableStateOf<Boolean?>(null)
	var questShowDone: Boolean
		get() = _questShowDone ?: Prefs.p.getBoolean("questShowDone", false).also { _questShowDone = it }
		set(v) { _questShowDone = v; Prefs.p.edit().putBoolean("questShowDone", v).apply() }
	/** the quest locations in use (QuestMark): the game's own (questDefault) or the player's, which
	 *  are kept in a file between runs. Any change (changeQuestMarks) makes them the player's. */
	private var _questMarks by mutableStateOf<List<QuestMark>?>(null)
	var questMarks: List<QuestMark>
		get() = _questMarks ?: (if (questDefault) defaultQuestMarks else loadQuestMarks()).also { _questMarks = it }
		private set(v) { _questMarks = v }
	/** the login screen's Use default quest data; turned off by any change to the locations, remembered.
	 *  At first on, unless the player has recorded locations of their own. */
	private var _questDefault by mutableStateOf<Boolean?>(null)
	val questDefault: Boolean
		get() = _questDefault ?: (if (Prefs.p.contains("questDefault")) Prefs.p.getBoolean("questDefault", true)
			else defaultQuestMarks.isNotEmpty() && loadQuestMarks().isEmpty()).also { _questDefault = it }
	/** the quest being tracked (QuestMark.questKey) and whether it's on to the giver; remembered */
	private var _trackKey by mutableStateOf<String?>(null)
	private var trackLoaded = false
	var trackKey: String?
		get() { if (!trackLoaded) { trackLoaded = true; _trackKey = Prefs.p.getString("trackKey", null) }; return _trackKey }
		private set(v) { trackLoaded = true; _trackKey = v; Prefs.p.edit().putString("trackKey", v).apply() }
	private var _trackGiver by mutableStateOf<Boolean?>(null)
	var trackGiver: Boolean
		get() = _trackGiver ?: Prefs.p.getBoolean("trackGiver", false).also { _trackGiver = it }
		private set(v) { _trackGiver = v; Prefs.p.edit().putBoolean("trackGiver", v).apply() }
	/** the arrow on the map (null: nothing tracked) */
	var track by mutableStateOf<QuestTrack?>(null); private set
	/** what the login screen's Import quest data did */
	var questImportNote by mutableStateOf<String?>(null)
	var menu by mutableStateOf<ContextMenu?>(null)	// confirmations
	var radial by mutableStateOf<Radial?>(null)
	var assign by mutableStateOf<Assign?>(null)	// picking a spell button for the selected skill / item
	var hint by mutableStateOf<String?>(null)
	var spellPage by mutableStateOf(0)
	var mapImage by mutableStateOf<Bitmap?>(null)
	var mapSize by mutableStateOf(160)	// tiles across the Map panel
	/** how far the Map panel's middle is from you (dragged: ui_map_pan), tiles across and down; back to 0 when you move */
	var mapPan by mutableStateOf(0 to 0)
		private set
	var dockMapImage by mutableStateOf<Bitmap?>(null)
	var dockMapSize by mutableStateOf(96)	// tiles across a tablet's docked minimap
	var itemCard by mutableStateOf<ItemCard?>(null)
	var cardLines by mutableStateOf<Set<Int>>(emptySet()); private set	// log line ids shown on the card (not in the mini chat)
	var toasts by mutableStateOf<List<Toast>>(emptyList()); private set
	// the Chat panel's tabs (remembered while the app runs)
	var chatTab by mutableStateOf<ChatTab>(ChatTab.All)
	var dmTabs by mutableStateOf<List<String>>(emptyList())
	private var _unread by mutableStateOf<Set<ChatTab>>(emptySet())
	var unread: Set<ChatTab>
		get() = _unread
		set(v) { _unread = v; if (ChatTab.Group !in v) groupInvite = null }	// the Group tab was read
	/** someone asked you into their group and you haven't looked at the Group tab since (the Chat button's red badge) */
	var groupInvite by mutableStateOf<String?>(null); private set
	var chatWho by mutableStateOf(false)	// the online list instead of the chat
	var who by mutableStateOf<List<WhoEntry>>(emptyList()); private set
	var whoTotal by mutableStateOf(0); private set
	var group by mutableStateOf<List<GroupMember>>(emptyList()); private set
	var whoBusy by mutableStateOf(false); private set
	var quietLines by mutableStateOf<Set<Int>>(emptySet()); private set	// replies to our own #who / #group / guide commands, not shown in the chat
	// the Gear Guide: the page shown, and the server's replies (kept between runs)
	var guideCat by mutableStateOf(GuideCategory.WEAPONS)
	var guidePick by mutableStateOf<Map<GuideCategory, String>>(emptyMap())
	private var _guide by mutableStateOf<Map<String, List<LogLine>>?>(null)
	val guide: Map<String, List<LogLine>> get() = _guide ?: loadGuideStore().also { _guide = it }
	var guideBusy by mutableStateOf<String?>(null); private set

	/** the whole window, in dp (set by the root view) */
	var screenSize by mutableStateOf(IntSize.Zero)
	fun setScreen(size: IntSize) {
		if (size == screenSize) return
		screenSize = size	// a turn of the phone re-lays out the spell bar
		updateInsets()
	}
	/** Wider than tall: the spell bar is one row across the bottom. */
	val landscape: Boolean get() = screenSize.width > screenSize.height
	/** A tablet (the shorter side 600 dp or more), held any way: Settings offers the touchpad. */
	val tablet: Boolean get() = min(screenSize.width, screenSize.height) >= 600
	/** A tablet held sideways: the map leaves its corners free, so the bag, minimap,
	 *  a longer chat and the panel buttons sit there (GameView: WideHUD). The iPad's layout. */
	val wide: Boolean get() = landscape && screenSize.height >= 600
	/** dp */
	val sheetWidth: Float get() {
		val w = screenSize.width.toFloat()
		// narrow (phone portrait): nearly the whole width, leaving a strip to tap to close
		if (w < 500) return max(260f, w - 36)
		return min(560f, max(260f, w - 150))
	}

	private var timerOn = false
	private val timer = object : Runnable {
		override fun run() {
			if (!timerOn) return
			tick()
			main.postDelayed(this, 200)
		}
	}
	private var lastState = ""
	private var lastLogin = ""
	private var logN = 0
	private var lookSeen: Int? = null	// look_seq already shown
	private var shopWasOpen = false
	private var noteWasOpen = false
	private var wpsWasOpen = false
	private var treeWasOpen = false
	private var casinoSeq = -1	// games started, as last seen (-1: not yet): a new one opens the Casino panel
	private var bankNote = -1	// the last of the bank's notes shown (-1: none looked at yet)
	private var gameSwitch = false
	private var hintToken = 0
	private var lookAsked: Triple<Int, ItemSource?, Double>? = null	// a look at an item was sent: (sprite, where, when)
	private var lookStart: Double? = null; private var lookLast: Double? = null	// the card is still collecting lines
	private val sorter = ChatSorter()
	private var sent: Pair<ChatTab, Double>? = null	// the last line sent from a channel tab: its errors go there too
	private var whoAsked: Double? = null; private var groupAsked: Double? = null
	private data class Reading(val what: Int, val quiet: Boolean, val at: Double)	// 1 the #who list, 2 the #group list
	private var reading: Reading? = null
	private var whoBuf = ArrayList<WhoEntry>(); private var groupBuf = ArrayList<GroupMember>()
	private var guideAsk: Pair<String, Double>? = null
	private data class GuideRead(val cmd: String, var last: Double, val lines: ArrayList<LogLine>)
	private var guideRead: GuideRead? = null
	private val guideFresh = HashSet<String>()	// asked the server this run
	private var guideWant: String? = null	// asked for while another page was coming: next

	// ---------------------------------------------------------------- shown by the game

	fun showLogin(on: Boolean) {
		loginVisible = on
		if (on) pollLogin()
		updateTimer()
	}

	fun showGame(on: Boolean) {
		gameVisible = on
		MainActivity.instance?.keepScreenOn(on)	// no screen lock while playing
		if (on) {
			// Not poll() here: this is called just before engine() starts and sets up
			// what ui_state() reads. The timer polls once the game loop is running.
			lastState = ""
			updateInsets()
			if (notifyTells) TellNotes.ask()	// while the player is here to answer
		} else {
			KeepAlive.stop()	// left the game (logged out): nothing to keep up
			sheet = null
			menu = null
			drawerOpen = false
			closeItemCard()
			st = null
			shopWasOpen = false
			noteWasOpen = false
			wpsWasOpen = false
			treeWasOpen = false
			casinoSeq = -1
			bankNote = -1
		}
		updateTimer()
	}

	private fun updateTimer() {
		val want = loginVisible || gameVisible
		if (want && !timerOn) {
			timerOn = true
			main.postDelayed(timer, 200)
		} else if (!want) {
			timerOn = false
			main.removeCallbacks(timer)
		}
	}

	private fun tick() {
		if (gameVisible) poll()
		// the login status line also tells how reconnecting goes
		if (loginVisible || (st?.net ?: 0) != 0) pollLogin()
	}

	// ---------------------------------------------------------------- reading the game

	fun poll() {
		if (!gameVisible) return
		val j = Native.uiState() ?: return
		if (j != lastState) {
			val s = GameState.parse(j)
			if (s != null) {
				lastState = j
				st = s
				buffGearSync(s)
				if (s.questSeq != quests.seq) Native.uiQuests()?.let { QuestList.parse(it) }?.let { quests = it }
				if (s.poleSeq != poles.seq) Native.uiPoles()?.let { PoleList.parse(it) }?.let { poles = it; notePoleRead(it) }
				// at login: the poles read once, quietly, as the "before" finds are told from (mobile_ui.c pole_tell)
				if (poleBaseAsked != s.name && s.name.isNotEmpty()) {
					poleBaseAsked = s.name
					q(Op.POLES, 2)
				}
				// looked at someone: show them in the Look panel
				val seq = s.lookInfo.seq
				val seen = lookSeen
				if (seen != null && seq != seen && seq != 0 && sheet != Sheet.LOOK) {
					sheet = Sheet.LOOK
					drawerOpen = false
					updateInsets()
				}
				lookSeen = seq
				// a shop, grave or depot or a notice opened (or the game closed it: walked away, ...)
				val shopOpen = s.shopInfo != null; val noteOpen = s.noteInfo != null; val wpsOpen = s.waypoints != null
				val treeOpen = s.tree != null
				var opened: Sheet? = null
				if (shopOpen && !shopWasOpen) opened = Sheet.SHOP
				if (wpsOpen && !wpsWasOpen) opened = Sheet.WPS
				if (treeOpen && !treeWasOpen) opened = Sheet.TREE
				// a casino game started (from the panel or typed in the chat): its table
				s.casino?.let { c ->
					if (casinoSeq >= 0 && c.seq != casinoSeq && sheet != Sheet.CASINO) opened = Sheet.CASINO
					casinoSeq = c.seq
				}
				// the bank turned something down (mobile_ui.c bank_note)
				s.bank?.let { b ->
					if (bankNote >= 0 && b.noteSeq != bankNote && b.note.isNotEmpty()) showHint("🏦 " + b.note)
					bankNote = b.noteSeq
				}
				if (noteOpen && !noteWasOpen) opened = Sheet.NOTE
				val closed = (sheet == Sheet.SHOP && !shopOpen) || (sheet == Sheet.NOTE && !noteOpen) || (sheet == Sheet.WPS && !wpsOpen) ||
					(sheet == Sheet.TREE && !treeOpen)
				shopWasOpen = shopOpen
				noteWasOpen = noteOpen
				wpsWasOpen = wpsOpen
				treeWasOpen = treeOpen
				gameSwitch = true
				try {
					if (opened != null) {
						sheet = opened
						drawerOpen = false
						assign = null
						Haptics.tap()
						updateInsets()
					} else if (closed) {
						// back to the other game window if one is still open
						sheet = if (noteOpen) Sheet.NOTE else if (shopOpen) Sheet.SHOP else if (wpsOpen) Sheet.WPS else if (treeOpen) Sheet.TREE else null
						updateInsets()
					}
				} finally { gameSwitch = false }
			}
		}
		finishGuide()
		trackPoll()
		pollLog()
		if (sheet == Sheet.MAP) refreshMap()
		if (wide && !touchpad) refreshDockMap()	// touchpad mode: the Shift / Ctrl / Alt keys are there instead
		if (touchpad) refreshDiamond()
	}

	fun refreshDiamond() {
		val xy = Native.uiViewDiamond() ?: return
		val d = (0 until 4).map { Offset(xy[2 * it], xy[2 * it + 1]) }
		if (d.size != diamond.size || d.zip(diamond).any { (a, b) -> abs(a.x - b.x) > 0.5f || abs(a.y - b.y) > 0.5f }) diamond = d
	}

	fun refreshDockMap() {
		Native.uiMinimap(dockMapSize)?.let { bitmapOf(it) }?.let { dockMapImage = it }
	}

	fun zoomDockMap(step: Int) {
		val sizes = listOf(48, 64, 96, 128, 160, 224)
		val i = sizes.indexOf(dockMapSize).let { if (it < 0) 2 else it }
		dockMapSize = sizes[(i + step).coerceIn(0, sizes.size - 1)]
		refreshDockMap()
	}

	fun refreshMap() {
		Native.uiMinimapView(mapSize)?.let { bitmapOf(it) }?.let { mapImage = it }
		val pan = Native.uiMapPan(2, 0, 0) to Native.uiMapPan(3, 0, 0)
		if (pan != mapPan) mapPan = pan
	}

	/** drag the Map panel: its middle col tiles across and row down from you (0, 0: back to you) */
	fun panMap(col: Int, row: Int) {
		if (col == 0 && row == 0) Native.uiMapPan(0, 0, 0) else Native.uiMapPan(1, col, row)
		refreshMap()
	}

	fun zoomMap(step: Int) {
		val sizes = listOf(64, 96, 128, 160, 224, 320, 448)
		val i = sizes.indexOf(mapSize).let { if (it < 0) 3 else it }
		mapSize = sizes[(i + step).coerceIn(0, sizes.size - 1)]
		refreshMap()
	}

	private fun pollLog() {
		val o = Native.uiLog(logN)?.let { obj(it) } ?: return
		val n = int(o.opt("n"))
		if (n == logN) return
		logN = n
		val lines = log.toMutableList()
		val new = arr(o.opt("lines"))
		var id = (lines.lastOrNull()?.id ?: 0) + 1
		val added = ArrayList<LogLine>()
		for (l in new) {
			val a = arr(l)
			var line = LogLine(id, int(a.getOrNull(0)), str(a.getOrNull(1)), int(a.getOrNull(2)))
			line = line.copy(chan = sorter.sort(line))
			added.add(line)
			id += 1
		}
		readLists(added)
		readGuide(added)
		sortChat(added)
		lines += added
		log = trimLog(lines)
		lines.firstOrNull()?.id?.let { first -> if (quietLines.any { it < first }) quietLines = quietLines.filter { it >= first }.toSet() }
		catchLook(added)
		showToasts(added)
	}

	// ---------------------------------------------------------------- gear guide

	val guideTopic: GuideTopic get() {
		val list = guideCat.topics
		return list.firstOrNull { it.cmd == guidePick[guideCat] } ?: list[0]
	}

	/** Ask the server for a guide page, once a run (or again with force); the reply is read quietly. */
	fun loadGuide(cmd: String, force: Boolean = false) {
		if (guideFresh.contains(cmd) && !force) return
		if (guideRead != null || (guideAsk?.let { now() - it.second < 3 } ?: false)) { guideWant = cmd; return }	// one at a time
		guideWant = null
		guideFresh.add(cmd)
		guideAsk = cmd to now()
		guideBusy = cmd
		sayAloud(cmd)
		after(3.5) {
			if (guideBusy != cmd || guideRead != null) return@after
			guideBusy = null
			guideAsk = null
			guideFresh.remove(cmd)
			if (guide[cmd] == null) showHint("No answer from the server; try again")
			nextGuide()
		}
	}

	/** The reply starts with "Now listing ..." (a tarot page with a card's name) and comes in one go. */
	private fun readGuide(added: MutableList<LogLine>) {
		val t0 = now()
		for (l in added) {
			if (l.notice || l.chan != null || quietLines.contains(l.id)) continue
			val t = l.text.trim()
			val r = guideRead
			val ask = guideAsk
			if (r != null) {
				r.lines.add(l)
				r.last = t0
				quietLines = quietLines + l.id
			} else if (ask != null && t0 - ask.second < 3) {
				if (t.startsWith("Now listing") || (ask.first.startsWith("/tarot") && t.endsWith(":"))) {
					guideAsk = null
					guideRead = GuideRead(ask.first, t0, arrayListOf(l))
					quietLines = quietLines + l.id
				} else if (t.startsWith("Oops, you're a bit too fast")) {
					guideAsk = null
					guideBusy = null
					guideFresh.remove(ask.first)
					nextGuide()
				}
			}
		}
	}

	private fun finishGuide() {
		val r = guideRead ?: return
		if (now() - r.last <= 0.4) return
		guideRead = null
		guideBusy = null
		val lines = r.lines.toMutableList()
		while (lines.isNotEmpty() && lines.last().text.isBlank()) lines.removeAt(lines.size - 1)
		val g = guide.toMutableMap()
		g[r.cmd] = lines
		_guide = g
		val d = JSONObject()
		for ((k, v) in g) d.put(k, JSONArray(v.map { JSONArray(listOf(it.font.toString(), it.text)) }))
		Prefs.p.edit().putString("guide", d.toString()).apply()
		nextGuide()
	}

	private fun nextGuide() {
		val w = guideWant ?: return
		guideWant = null
		after(0.3) { loadGuide(w) }
	}

	private fun loadGuideStore(): Map<String, List<LogLine>> {
		val s = Prefs.p.getString("guide", null) ?: return emptyMap()
		return try {
			val o = JSONObject(s)
			o.keys().asSequence().associateWith { k ->
				arr(o.optJSONArray(k)).mapIndexed { i, e ->
					val a = arr(e)
					LogLine(i, str(a.getOrNull(0)).toIntOrNull() ?: 1, str(a.getOrNull(1)))
				}
			}
		} catch (e: Exception) { emptyMap() }
	}

	// ---------------------------------------------------------------- chat channels

	/** The log keeps the newest [LOG_MAX] lines, and besides them the newest [CHAN_MAX] lines of shout,
	 *  group and tells, so a busy fight or a crowd talking nearby doesn't push those out. */
	private const val LOG_MAX = 300
	private const val CHAN_MAX = 1000

	private fun trimLog(lines: List<LogLine>): List<LogLine> {
		if (lines.size <= LOG_MAX) return lines
		var other = 0
		var chan = 0
		return lines.asReversed().filter { l ->	// newest first
			val c = l.chan
			if (c != null && c != ChatTab.Local) ++chan <= CHAN_MAX else ++other <= LOG_MAX
		}.asReversed()
	}

	/** Send a line from the Chat panel: on a channel tab it goes to that channel,
	 *  unless it is a command of its own (/... or #...). */
	fun sendChat(text: String) {
		val t = text.trim()
		if (t.isEmpty()) return
		if (t.startsWith("/") || t.startsWith("#")) {
			say(t.take(119))
			return
		}
		val p = chatTab.prefix
		say(p + t.take(119 - p.length))
		if (p.isNotEmpty()) sent = chatTab to now()
	}

	fun openChat(tab: ChatTab) {
		tab.peer?.let { n -> if (!dmTabs.contains(n)) dmTabs = dmTabs + n }
		chatTab = tab
		chatWho = false
		unread = unread - tab
		if (sheet != Sheet.CHAT) toggleSheet(Sheet.CHAT)
	}

	fun closeDM(name: String) {
		dmTabs = dmTabs.filter { it != name }
		unread = unread - ChatTab.Dm(name)
		if (chatTab == ChatTab.Dm(name)) chatTab = ChatTab.All
	}

	fun selectChatTab(tab: ChatTab) {
		chatTab = tab
		chatWho = false
		unread = unread - tab
	}

	/** New lines: tells open their tab, other tabs get a dot, and a refusal right
	 *  after you sent something ("... is not listening") goes on the tab you sent it from. */
	private fun sortChat(added: MutableList<LogLine>) {
		val s = sent
		val recent = s != null && now() - s.second < 2
		var note: Pair<String, String>? = null	// a tell for a notification, with the lines it was wrapped onto
		for (i in added.indices) {
			val l = added[i]
			val t = ChatSorter.tell(l.font, l.text)
			val prev = note
			if (t != null) {
				if (prev != null) postTell(prev)
				note = t
			} else if (prev != null && l.font == 7 && l.chan != null && l.chan != ChatTab.Group && l.chan != ChatTab.Shout) {
				note = prev.first to prev.second + " " + ChatSorter.unquote(l.text)
			} else if (prev != null) {
				postTell(prev)
				note = null
			}
			if (l.chan == null && !l.notice && recent && s != null && (l.font == 0 || l.font == 7)) {
				added[i] = l.copy(chan = s.first)
				continue
			}
			val tab = l.chan ?: continue
			if (quietLines.contains(l.id)) continue
			var shown = tab
			if (tab is ChatTab.Dm) { shown = ChatTab.Dm(addDM(tab.name)); added[i] = l.copy(chan = shown) }
			val reading = sheet == Sheet.CHAT && !chatWho && chatTab == shown
			if (shown != ChatTab.Local && !reading) unread = unread + shown
			if (l.text.contains("Two way group established.")) groupInvite = null
			ChatSorter.inviter(l.text)?.let { n ->
				if (autoGroup) sayAloud("/group $n")	// the server's reply says they're added: no badge
				else if (!reading) groupInvite = n
			}
		}
		note?.let { postTell(it) }
	}

	private fun postTell(n: Pair<String, String>) {
		if (notifyTells) TellNotes.post(n.first, n.second)
	}

	/** the tab for a player who talked: the one already open (maybe under the 10 letters #who shows), or a new one */
	private fun addDM(name: String): String {
		dmTabs.firstOrNull { it.equals(name, ignoreCase = true) }?.let { return it }
		val i = dmTabs.indexOfFirst { it.length == 10 && name.lowercase().startsWith(it.lowercase()) }
		if (i >= 0) {
			val old = dmTabs[i]
			dmTabs = dmTabs.toMutableList().also { it[i] = name }
			if (chatTab == ChatTab.Dm(old)) chatTab = ChatTab.Dm(name)
			if (unread.contains(ChatTab.Dm(old))) unread = unread - ChatTab.Dm(old) + ChatTab.Dm(name)
			return name
		}
		dmTabs = dmTabs + name
		return name
	}

	/** Ask the server who is online and who is in your group; the replies fill the list, not the chat. */
	fun refreshWho() {
		whoAsked = now()
		groupAsked = now()
		whoBusy = true
		sayAloud("/who")
		sayAloud("/group")
		after(4.0) { whoBusy = false }
	}

	/** #group name adds them, or takes them out if they are in already; then read the group again. */
	fun toggleGroup(name: String) {
		sayAloud("/group $name")
		after(0.5) {
			groupAsked = now()
			sayAloud("/group")
		}
	}

	fun inGroup(name: String): GroupMember? = group.firstOrNull {
		it.name.equals(name, ignoreCase = true) ||
			(it.name.length >= 10 && name.lowercase().startsWith(it.name.lowercase())) ||
			(name.length == 10 && it.name.lowercase().startsWith(name.lowercase()))
	}

	/** The #who and #group replies (svr_god.c: user_who, svr_do.c: do_group). */
	private fun readLists(added: MutableList<LogLine>) {
		val t0 = now()
		reading?.let { if (t0 - it.at > 4) reading = null }
		for (i in added.indices) {
			val l = added[i]
			if (l.notice || l.chan != null) continue	// someone talking (a shout in the middle of the list) stays in the chat
			val t = l.text.trim()
			val r = reading
			if (r != null && r.what == 1) {
				if (r.quiet) quietLines = quietLines + l.id
				added[i] = l.copy(chan = null)
				if (t.endsWith(" online.") && t.contains(" player")) {
					who = whoBuf.toList()
					whoTotal = t.split(" ").firstOrNull()?.toIntOrNull() ?: whoBuf.size
					reading = null
				} else if (!t.startsWith("---") && l.font != 3) {
					whoEntry(l)?.let { whoBuf.add(it) }
				}
				continue
			}
			if (r != null && r.what == 2) {
				val g = groupMember(t)
				if (g != null) {
					if (r.quiet) quietLines = quietLines + l.id
					added[i] = l.copy(chan = null)
					if (!g.name.equals(st?.name ?: "", ignoreCase = true)) groupBuf.add(g)
					group = groupBuf.toList()
					continue
				}
				reading = null
			}
			val wa = whoAsked
			if (l.font == 1 && t.startsWith("-----") && wa != null && t0 - wa < 4) {
				whoAsked = null
				reading = Reading(1, true, t0)
				whoBuf = ArrayList()
				quietLines = quietLines + l.id
				added[i] = l.copy(chan = null)
			} else if (t == "Your group consists of:") {
				val quiet = groupAsked?.let { t0 - it < 4 } ?: false
				if (quiet) { groupAsked = null; quietLines = quietLines + l.id }
				reading = Reading(2, quiet, t0)
				groupBuf = ArrayList()
				group = emptyList()
				added[i] = l.copy(chan = null)
			}
		}
	}

	// "%.5s %-10.10s %c%c%c %.26s": rank, name, flags, area
	private fun whoEntry(l: LogLine): WhoEntry? {
		val c = l.text
		if (c.length >= 16 && c[5] == ' ') {
			val name = c.substring(6, 16).trim()
			if (name.isEmpty() || name.contains(" ")) return null
			val area = if (c.length > 21) c.substring(21).trim() else ""
			return WhoEntry(c.substring(0, 5).trim(), name, if (area.startsWith("---")) "" else area, staff = l.font == 2)
		}
		val w = l.text.split(" ").filter { it.isNotEmpty() }
		if (w.size < 2) return null
		return WhoEntry(w[0], w[1], "", staff = l.font == 2)
	}

	// "%-15.15s %3d/%3dH, %3d/%3dE, %3d/%3dM" or "%-15.15s (not acknowledged)"
	private fun groupMember(t: String): GroupMember? {
		if (t.endsWith("(not acknowledged)")) {
			val n = t.dropLast(18).trim()
			return if (n.isEmpty() || n.contains(" ")) null else GroupMember(n, acked = false)
		}
		val sp = t.indexOf(' ')
		if (!t.endsWith("M") || sp < 0) return null
		val name = t.substring(0, sp)
		val parts = t.substring(sp).split(",").map { it.trim() }
		if (parts.size != 3 || !parts[0].endsWith("H") || !parts[1].endsWith("E")) return null
		fun v(s: String) = s.dropLast(1).replace(" ", "")
		return GroupMember(name, hp = v(parts[0]), end = v(parts[1]), mana = v(parts[2]))
	}

	// ---------------------------------------------------------------- notices

	private const val TOAST_LIFE = 3.0
	private const val TOAST_MAX = 3

	/** New notice lines become popups; a long one the game wrapped onto more lines is joined again. */
	private fun showToasts(added: List<LogLine>) {
		val new = ArrayList<Toast>()
		for (l in added) {
			if (!l.notice || cardLines.contains(l.id)) continue
			val t = l.text.trim()
			if (l.kind == 2 && new.isNotEmpty()) { val last = new.last(); new[new.size - 1] = last.copy(text = last.text + " " + t); continue }
			if (l.kind == 1) new.add(Toast(l.id, l.font, t))
		}
		if (new.isEmpty()) return
		val all = toasts.toMutableList()
		for (t in new) {
			// the same message again (spamming a skill on cooldown...): just keep it up
			all.removeAll { it.text == t.text }
			all.add(t)
		}
		while (all.size > TOAST_MAX) all.removeAt(0)
		toasts = all
		for (t in new) {
			after(TOAST_LIFE) {
				if (toasts.any { it.id == t.id }) toasts = toasts.filter { it.id != t.id }
			}
		}
	}

	// ---------------------------------------------------------------- item descriptions

	/** Look at an item (send is the game command): its description goes on the item card. */
	fun lookItem(sprite: Int, source: ItemSource? = null, send: () -> Unit) {
		lookAsked = Triple(sprite, source, now())
		send()
	}

	/** New chat lines: the reply to a 🔍 goes on the item card. The server sends
	 *  all of it in one go; a late part may come with the next poll or two. */
	private fun catchLook(added: List<LogLine>) {
		if (added.isEmpty()) return
		val t0 = now()
		val ask = lookAsked
		val card0 = itemCard
		val start = lookStart; val last = lookLast
		if (ask != null && t0 - ask.third < 2.5) {
			lookAsked = null
			val card = addToCard(added, ItemCard(ask.first, ask.second))
			if (card.lines.isEmpty() && card.title == null) return	// only chat came: no reply to the look
			var cl = card.lines.map { it.id }.toSet()
			added.firstOrNull { isTitle(it) }?.let { cl = cl + it.id }
			cardLines = cardLines + cl	// earlier cards' lines stay out of the mini chat too
			itemCard = card
			lookStart = t0
			lookLast = t0
		} else if (card0 != null && start != null && last != null && t0 - last < 0.35 && t0 - start < 1) {
			val card = addToCard(added, card0)
			cardLines = cardLines + card.lines.map { it.id }
			itemCard = card
			lookLast = t0
		} else {
			lookStart = null
			lookLast = null
		}
	}

	private fun isTitle(l: LogLine) = l.font == 6 && l.text.endsWith(":") && !l.text.contains("\"")

	private fun addToCard(added: List<LogLine>, card0: ItemCard): ItemCard {
		var title = card0.title
		val lines = card0.lines.toMutableList()
		for (l in added) {
			val t = l.text.trim()
			if (t.contains(": \"") && t.endsWith("\"")) continue	// someone talking, not the item
			if (title == null && lines.isEmpty() && isTitle(l)) {	// "Name:" (your own items)
				title = t.dropLast(1)
				continue
			}
			if (lines.isEmpty() && t.isEmpty()) continue
			lines.add(l)
		}
		return card0.copy(title = title, lines = lines)
	}

	fun closeItemCard() {
		itemCard = null
		lookStart = null
		lookLast = null
	}

	fun pollLogin() {
		val j = Native.webLoginState() ?: return
		if (j != lastLogin) {
			LoginState.parse(j)?.let {
				lastLogin = j; login = it
				if (it.bundle) Native.webLoginBundleTake()?.let { b -> applyBundle(b) }
				if (it.lib != charsSeen) Native.webLoginChars()?.let { c ->
					charsSeen = it.lib
					chars = CharEntry.list(c)
				}
			}
		}
	}

	/** Switch the login screen to a character kept in the app. The one on it now is kept
	 *  first, with these settings, and the other one's settings come back (as Load bundle). */
	fun useChar(c: CharEntry) {
		Native.webLoginBundle(bundleSettings())
		Native.webLoginChar(0, c.file)
		after(0.06) { pollLogin() }
	}

	/** Take a character out of the app (a file saved with Save to Files is another matter) */
	fun deleteChar(c: CharEntry) {
		Native.webLoginChar(1, c.file)
		after(0.06) { pollLogin() }
	}

	// ---------------------------------------------------------------- acting

	fun q(op: Op, a: Int = 0, b: Int = 0, c: Int = 0) {
		Native.uiQueue(op.v, a, b, c)
		after(0.08) { poll() }
	}

	fun cmd(c: MobileCmd) {
		Native.mobileCmd(c.v)
		poll()
	}

	/** A Casino panel button (mobile_ui.c ui_casino): says the words to the dealer */
	fun casino(what: Int) {
		Native.uiCasino(what)
		after(0.08) { poll() }
	}

	/** Say it out loud straight to the server (the Ghost Companion commands), leaving the chat input alone. */
	fun sayAloud(text: String) {
		if (text.isEmpty()) return
		Native.uiSay(text)
		after(0.08) { poll() }
	}

	fun say(text: String) {
		if (text.isEmpty()) return
		Native.mobileType(text)
	}

	// ---------------------------------------------------------------- bundles: the settings that go with a character
	// (launcher.c bundle_save / bundle_load). The same keys in every client (mobile-ui.js tlgBundleOut / In,
	// GameModel.swift): here volume and macros: [{name, who, skills, unselect}].
	// Only what this client has: a bundle from another one may hold more, which is left alone.
	fun bundleSettings(): String =
		JSONObject().put("volume", volume).put("macros", JSONArray(macros.map { it.toJson() })).toString()

	fun applyBundle(json: String) {
		val b = try { JSONObject(json) } catch (e: Exception) { return }
		val e = Prefs.p.edit()
		(b.opt("volume") as? Number)?.let { e.putInt("volume", it.toInt()) }
		b.optJSONArray("macros")?.let { a ->
			val list = try { List(a.length()) { MacroDef.fromJson(a.getJSONObject(it)) } } catch (x: Exception) { null }
			if (list != null && list.size == MacroDef.defaults.size)
				e.putString("macros", JSONArray(list.map { it.copy(name = it.name.take(24), skills = it.skills.take(MacroDef.MAX_SKILLS)).toJson() }).toString())
		}
		e.apply()
		// read again from Prefs when next asked
		_volume = null; _macros = null
		Native.soundSetVolume(volume)
	}

	fun loginClick(id: Int) {
		// the settings go with the character: into Save bundle's file, and into the in-app library,
		// which keeps the character on the form when it logs in or something replaces it (launcher.c lib_keep)
		Native.webLoginBundle(bundleSettings())
		Native.webLoginClick(id)
		after(0.06) { pollLogin() }
	}

	fun loginSet(field: Int, text: String) = Native.webLoginSet(field, text)

	fun toggleSheet(s: Sheet?) {
		val s = if (wide && s == Sheet.BAG) null else s	// the bag is always out (docked) on a tablet held sideways
		sheet = if (sheet == s) null else s
		drawerOpen = false
		if (sheet == Sheet.CHAT && !chatWho) unread = unread - chatTab
		if (sheet == Sheet.MAP) refreshMap()
		if (sheet == Sheet.HERO) q(Op.PENTS)	// ask for the pent solve count (only sent while in the pents)
		updateInsets()
	}

	/** a tap outside the open panel / menu: close it (and nothing else happens) */
	fun closePanels() {
		if (sheet != null) toggleSheet(null)
		drawerOpen = false
	}

	/** Android's Back: closes what's open, innermost first. Returns false when nothing was. */
	fun back(): Boolean {
		when {
			radial != null -> radialCancel(radial!!.owner)
			menu != null -> menu = null
			assign != null -> assign = null
			itemCard != null -> closeItemCard()
			sheet != null -> toggleSheet(null)
			drawerOpen -> drawerOpen = false
			else -> return false
		}
		return true
	}

	// ---------------------------------------------------------------- quest location log

	private val questMarksFile: File get() = File(Prefs.dir, "quest-marks.json")
	/** the player's own locations (never the defaults: those stay in the app) */
	private fun loadQuestMarks(): List<QuestMark> = try {
		val a = JSONArray(questMarksFile.readText())
		List(a.length()) { QuestMark.fromJson(a.getJSONObject(it)) }
	} catch (e: Exception) { emptyList() }
	/** The default locations, which the game ships with (Source/Client/quest-marks.json, an Export
	 *  quest data file; bundle-game.sh puts it in assets/game). */
	val defaultQuestMarks: List<QuestMark> by lazy {
		try {
			val a = JSONObject(Prefs.assets.open("game/quest-marks.json").bufferedReader().use { it.readText() }).getJSONArray("marks")
			List(a.length()) { QuestMark.fromJson(a.getJSONObject(it)) }
		} catch (e: Exception) { emptyList() }
	}

	/** The login screen's Use default quest data: on, the defaults are used; off, the player's own.
	 *  Neither is lost: the player's own stay in their file until they change something. */
	fun setQuestDefault(on: Boolean) {
		_questDefault = on
		Prefs.p.edit().putBoolean("questDefault", on).apply()
		questMarks = if (on) defaultQuestMarks else loadQuestMarks()
		questImportNote = null
		trackStop()
	}
	/** Every change to the locations (Record, undo, Import, Clear): the result is saved as the player's
	 *  own, and if the defaults were in use they are where the change starts from and Use default
	 *  quest data turns off. */
	private fun changeQuestMarks(list: List<QuestMark>) {
		saveQuestMarks(list)
		if (questDefault) {
			_questDefault = false
			Prefs.p.edit().putBoolean("questDefault", false).apply()
		}
		questMarks = list
	}
	/** [list] added to [have], leaving out the records already there (the same id, or the same place for the
	 *  same quest); and how many were added */
	private fun mergedQuestMarks(have: List<QuestMark>, list: List<QuestMark>): Pair<List<QuestMark>, Int> {
		fun sig(mk: QuestMark) = "${mk.kind}|${mk.questKey}|${mk.x}|${mk.y}|${mk.npc ?: ""}"
		val ids = have.map { it.id }.toMutableSet(); val sigs = have.map { sig(it) }.toMutableSet()
		val add = ArrayList<QuestMark>()
		for (mk in list) if (mk.kind in listOf("giver", "item", "step") && mk.id !in ids && sig(mk) !in sigs) {
			add.add(mk); ids.add(mk.id); sigs.add(sig(mk))
		}
		return (have + add) to add.size
	}
	private fun saveQuestMarks(list: List<QuestMark>) {
		try {
			val tmp = File(Prefs.dir, "quest-marks.json.tmp")
			tmp.writeText(JSONArray(list.map { it.toJson() }).toString(1))
			tmp.renameTo(questMarksFile)
		} catch (e: Exception) { }
	}

	/** how many records of a kind ("giver", "item", "step") a quest has */
	fun questMarkCount(q: Quest, kind: String): Int = markCount(q.target, kind)
	fun markCount(t: MarkTarget, kind: String): Int {
		val k = t.key
		return questMarks.count { it.kind == kind && it.questKey == k }
	}

	/** The Record buttons: save where you stand (and who you have selected) as this quest's giver,
	 *  its item, or the next step on the way to the item. */
	fun recordQuest(q: Quest, kind: String) = recordMark(q.target, kind)
	/** the same for a pole or a shrine (Spot.target): "item" is the spot itself */
	fun recordMark(q: MarkTarget, kind: String) {
		val o = Native.uiWhere()?.let { try { JSONObject(it) } catch (e: Exception) { null } }
		if (o == null || !o.has("x")) { showHint("Can't tell where you are"); return }
		val npc = o.optString("t"); val seen = npc.isNotEmpty() && kind != "step"
		val k = q.key
		val step = if (kind == "step") (questMarks.filter { it.questKey == k }.mapNotNull { it.step }.maxOrNull() ?: 0) + 1 else null
		val mark = QuestMark(
			kind = kind, rank = q.rank, who = q.who,
			place = q.place, reward = q.reward, x = o.optInt("x"), y = o.optInt("y"),
			npc = if (seen) npc else null, npcX = if (seen) o.optInt("tx") else null, npcY = if (seen) o.optInt("ty") else null,
			character = st?.name ?: "", time = QuestMark.now(), step = step,
		)
		changeQuestMarks(questMarks + mark)
		Haptics.tap()
		val at = if (seen) "$npc at ${mark.npcX}, ${mark.npcY}" else "${mark.x}, ${mark.y}"
		val what = if (q.rank == "Pole" || q.rank == "Shrine") q.rank else "Item"
		showHint(if (kind == "step") "Step $step to the ${what.lowercase()} saved: $at" else "${if (kind == "item") what else "Giver"} saved: $at")
	}

	/** takes back the latest record for this quest */
	fun undoQuestMark(q: Quest) = undoMark(q.target)
	fun undoMark(t: MarkTarget) {
		val k = t.key
		val i = questMarks.indexOfLast { it.questKey == k }
		if (i < 0) return
		val gone = questMarks[i]
		changeQuestMarks(questMarks.filterIndexed { n, _ -> n != i })
		showHint("Removed the ${gone.kind} saved at ${gone.x}, ${gone.y}")
	}

	fun clearQuestMarks() { changeQuestMarks(emptyList()); trackStop() }

	// ---------------------------------------------------------------- auto recording of poles and shrines

	private var poleBaseAsked: String? = null	// the character the login read was asked for
	private var poleFindSeen = 0	// the last find recorded (mobile_ui.c find ids start over each run, as this does)

	/** Every finished read of the poles: mobile_ui.c tells each find (a new pole's or shrine's message)
	 *  against the read before it (pole_tell), and gives the ones it could tell apart as "rec": the pole or
	 *  shrine and where you stood when you found it, recorded here as Here does, unless already recorded. */
	private fun notePoleRead(pl: PoleList) {
		val name = st?.name ?: return
		if (pl.state != 2 || name.isEmpty()) return
		for (r in pl.rec) {
			if (r.id <= poleFindSeen) continue
			poleFindSeen = r.id
			val list = if (r.shrine) pl.shrines else pl.poles
			val spot = list.getOrNull(r.idx) ?: continue
			val t = spot.target
			if (markCount(t, "item") > 0) continue
			val mark = QuestMark(kind = "item", rank = t.rank, who = t.who, place = t.place, reward = t.reward, x = r.x, y = r.y,
				npc = null, npcX = null, npcY = null, character = name, time = QuestMark.now())
			changeQuestMarks(questMarks + mark)
			showHint("📍 ${t.rank} recorded: ${spot.area} at ${r.x}, ${r.y}")
		}
	}

	/** the records for a quest: of its item, of its giver */
	fun questMarkKinds(key: String): Pair<Boolean, Boolean> {
		var item = false; var giver = false
		for (mk in questMarks) if (mk.questKey == key) { if (mk.kind == "item") item = true else if (mk.kind == "giver") giver = true }
		return item to giver
	}

	/** the trackable step the arrow is on (index into the item's route), remembered */
	private var _trackStep by mutableStateOf<Int?>(null)
	private var trackStep: Int
		get() = _trackStep ?: Prefs.p.getInt("trackStep", 0).also { _trackStep = it }
		set(v) { _trackStep = v; Prefs.p.edit().putInt("trackStep", v).apply() }

	/** The item's way: its steps in order (a group per number: several people may have
	 *  recorded the same step), then the item. Each entry is the tiles it may be at. */
	private fun itemRoute(key: String): List<List<Pair<Int, Int>>> {
		val marks = questMarks.filter { it.questKey == key }
		val items = marks.filter { it.kind == "item" }.map { it.x to it.y }
		if (items.isEmpty()) return emptyList()	// steps to nothing
		val steps = marks.filter { it.kind == "step" }.groupBy { it.step ?: 1 }
		return steps.keys.sorted().map { n -> steps.getValue(n).map { it.x to it.y } } + listOf(items)
	}

	/** the giver's own tile when they were selected, else where the recorder stood */
	private fun giverSpots(key: String): List<Pair<Int, Int>> =
		questMarks.filter { it.questKey == key && it.kind == "giver" }.map { (it.npcX ?: it.x) to (it.npcY ?: it.y) }

	private fun whereAmI(): Pair<Int, Int>? {
		if (!gameVisible) return null
		val o = Native.uiWhere()?.let { try { JSONObject(it) } catch (e: Exception) { null } } ?: return null
		return if (o.has("x")) o.optInt("x") to o.optInt("y") else null
	}

	private fun tiles(a: Pair<Int, Int>, b: Pair<Int, Int>) = max(abs(a.first - b.first), abs(a.second - b.second))

	/** The Quests tab's Track (and a tap on the arrow): point at the quest's item (through its steps:
	 *  each tap skips one), then (again) at its giver, then (again) stop. A quest with no item
	 *  recorded goes straight to the giver. It starts at the first step. */
	fun trackTap(key: String) {
		val (item, giver) = questMarkKinds(key)
		if (trackKey != key) {
			if (!item && !giver) return
			trackGiver = !item
			trackStep = 0	// always from the first step
			trackKey = key
		} else if (!trackGiver && trackStep < itemRoute(key).size - 1) {
			trackStep += 1
		} else if (!trackGiver && giver) {
			trackGiver = true
		} else {
			trackStop()
			return
		}
		Haptics.tap()
		trackPoll()
	}

	fun trackStop() {
		trackKey = null
		trackGiver = false
		trackStep = 0
		track = null
	}

	/** the arrow, from where you stand to the nearest record of what's next (every poll);
	 *  reaching a step on the way to the item goes on to the next */
	fun trackPoll() {
		val key = trackKey
		if (key == null) { if (track != null) track = null; return }
		val route = itemRoute(key); val givers = giverSpots(key)
		if (!trackGiver && route.isEmpty()) { if (givers.isEmpty()) { trackStop(); return }; trackGiver = true }
		if (trackGiver && givers.isEmpty()) { trackStop(); return }
		if (trackStep >= route.size) trackStep = max(route.size - 1, 0)
		val spots = if (trackGiver) givers else route[trackStep]
		val last = track?.takeIf { it.key == key && it.giver == trackGiver }	// kept while the game is busy for a moment
		val me = whereAmI() ?: last?.me
		val target = if (me != null) spots.minBy { tiles(it, me) } else spots[0]
		var dist = -1
		var angle = last?.angle ?: 0f
		val g = if (me != null) Native.uiGuide(target.first, target.second)?.let { try { JSONObject(it) } catch (e: Exception) { null } } else null
		if (g != null && g.has("d")) { dist = g.optInt("d"); angle = g.optInt("a").toFloat() }
		else if (last != null && last.step == (if (!trackGiver && trackStep < route.size - 1) trackStep + 1 else 0)) dist = last.dist
		val onStep = !trackGiver && trackStep < route.size - 1
		if (onStep && dist in 0..1) {	// there (or stepping in): on to the next
			trackStep += 1
			Haptics.tap(Haptics.MEDIUM)
			showHint(if (trackStep < route.size - 1) "Step reached: on to step ${trackStep + 1}" else "Step reached: on to the item")
			trackPoll()
			return
		}
		val marks = questMarks.filter { it.questKey == key }
		val points = marks.map { mk ->
			val gv = mk.kind == "giver"
			val x = if (gv) mk.npcX ?: mk.x else mk.x; val y = if (gv) mk.npcY ?: mk.y else mk.y
			TrackPoint(x, y, mk.kind, mk.step ?: 0, x == target.first && y == target.second)
		}
		val first = marks.firstOrNull { it.kind != "step" } ?: marks[0]
		val t = QuestTrack(key, trackGiver, if (onStep) trackStep + 1 else 0, max(route.size - 1, 0),
			first.who.ifEmpty { first.place }, if (first.rank == "Pole" || first.rank == "Shrine") first.rank else "Item", dist, angle, !trackGiver && !onStep && givers.isNotEmpty(), me, points)
		if (t != track) track = t
	}

	/** The login screen's Import quest data: someone's Export quest data file, added to these
	 *  (records already here are left out). */
	fun importQuestMarks() {
		Files.pickData { data ->
			if (data == null) return@pickData
			val list = try {
				val text = String(data, Charsets.UTF_8).trim()
				val a = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).getJSONArray("marks")
				List(a.length()) { QuestMark.fromJson(a.getJSONObject(it)) }.filter { it.kind == "item" || it.kind == "giver" || it.kind == "step" }
			} catch (e: Exception) { null }
			if (list == null) { questImportNote = "That file isn't quest data."; return@pickData }
			val (all, added) = mergedQuestMarks(questMarks, list)
			if (added > 0) changeQuestMarks(all)
			val dup = list.size - added
			questImportNote = "Imported $added quest location${if (added == 1) "" else "s"}" + (if (dup > 0) " ($dup already here)." else ".")
		}
	}

	/** The login screen's Export quest data: every record as one JSON file, through the share sheet. */
	fun exportQuestMarks() {
		val a = MainActivity.instance ?: return
		val list = questMarks
		if (list.isEmpty()) return
		val o = JSONObject().apply {
			put("format", "tlg-quest-marks"); put("version", 1); put("exported", QuestMark.now()); put("count", list.size)
			put("marks", JSONArray(list.map { it.toJson() }))
		}
		val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())
		try {
			val dir = File(a.cacheDir, "out/${UUID.randomUUID()}").apply { mkdirs() }
			val f = File(dir, "quest-locations-$stamp.json").apply { writeText(o.toString(1)) }
			Files.share(f, "application/json")
		} catch (e: Exception) { }
	}

	/** The login screen's Export map: the explored minimap as a TLG.map file (engine.c xmap_export), through
	 *  the share sheet, for merge_map.py to fold into the default.map the game ships with. */
	fun exportMap() {
		val a = MainActivity.instance ?: return
		val d = Native.xmapExport()
		if (d == null || d.isEmpty()) { questImportNote = "There's no explored map yet."; return }
		val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())
		try {
			val dir = File(a.cacheDir, "out/${UUID.randomUUID()}").apply { mkdirs() }
			val f = File(dir, "explored-map-$stamp.map").apply { writeBytes(d) }
			Files.share(f, "application/octet-stream")
		} catch (e: Exception) { }
	}

	fun showHint(text: String) {
		hint = text
		hintToken += 1
		val token = hintToken
		after(3.5) { if (hintToken == token) hint = null }
	}

	/** tell mobile.c which part of the screen the interface covers (dp), so game windows (shops...) stay visible */
	fun updateInsets() {
		val right = if (sheet != null) sheetWidth else 84f
		if (wide) {
			// the action buttons and the two-row spell bar on the right, the docked bag on the left
			Native.mobileSetInset(right.toInt(), 104)
			Native.mobileSetInsetLeft(WIDE_LEFT_WIDTH.toInt())
		} else {
			Native.mobileSetInset(right.toInt(), 62)
			Native.mobileSetInsetLeft(0)
		}
	}

	// ---------------------------------------------------------------- a tablet's touchpad

	/** Show the cursor (where you stand, the first time) or take it away. */
	fun cursorShown(on: Boolean) {
		if (on) {
			refreshDiamond()
			cursorHidden = false
			val c = cursor
			if (c == null || !cursorOK(c)) {
				val h = Native.uiCursorHome()
				val above = Offset(h[0], h[1] - 40)	// a little above you, not on you
				cursor = if (cursorOK(above)) above else Offset(h[0], h[1])
			}
			syncCursor()
		} else {
			Native.uiCursor(0, 0f, 0f, 0)
			modHeld = 0; modOnce = 0; modLocked = 0
		}
	}

	private fun cursorOK(p: Offset) = Native.uiCursorOk(p.x, p.y)

	/** A finger on the map (or an action button dragged onto it): hide the cursor. */
	fun mapTouched() {
		if (!touchpad || cursor == null || cursorHidden) return
		cursorHidden = true
		Native.uiCursor(0, 0f, 0f, 0)	// its box and its modifiers go too
	}

	/** A finger on the touchpad: the cursor comes back where it was. True if it was hidden. */
	fun padTouched(): Boolean {
		if (!cursorHidden) return false
		cursorHidden = false
		syncCursor()
		return true
	}

	private fun syncCursor() {
		val p = cursor ?: return
		if (cursorHidden) return
		Native.uiCursor(1, p.x, p.y, mods)
	}

	/** Move the cursor by the finger's movement on the pad (already scaled). It
	 *  stays on the playfield, sliding along its edge; from under a game window it
	 *  moves freely until it is back on the map. */
	fun moveCursor(dx: Float, dy: Float) {
		var p = cursor ?: return
		val steps = max(1, ceil(max(abs(dx), abs(dy)) / 4).toInt())
		val sx = dx / steps; val sy = dy / steps
		repeat(steps) {
			val both = Offset(p.x + sx, p.y + sy)
			p = when {
				!cursorOK(p) || cursorOK(both) -> both
				cursorOK(Offset(p.x + sx, p.y)) -> Offset(p.x + sx, p.y)
				cursorOK(Offset(p.x, p.y + sy)) -> Offset(p.x, p.y + sy)
				else -> p
			}
		}
		cursor = Offset(p.x.coerceIn(0f, screenSize.width.toFloat()), p.y.coerceIn(0f, screenSize.height.toFloat()))
		syncCursor()
	}

	/** A tap on the pad (left click) or a double tap (right click), where the cursor is. */
	fun cursorClick(right: Boolean) {
		if (cursor == null) return
		syncCursor()	// the game's hover where the click goes, with these modifiers
		if (Native.uiCursorClick(if (right) 1 else 0, mods) != 0) Haptics.tap()
		if (modHeld != 0) clickedWhileHeld = true
		modOnce = 0
		syncCursor()
		after(0.08) { poll() }
	}

	/** Shift (1), Ctrl (2) or Alt (4) pressed: held down while the finger stays. */
	fun modDown(bit: Int) {
		modDownAt[bit] = now()
		if (modHeld == 0) clickedWhileHeld = false
		modHeld = modHeld or bit
		Haptics.select()
		syncCursor()
	}

	/** ... and let go. A quick tap (nothing clicked meanwhile) steps it on:
	 *  off → the next click → locked → off. */
	fun modUp(bit: Int) {
		if (modHeld and bit == 0) return
		modHeld = modHeld and bit.inv()
		val quick = now() - (modDownAt[bit] ?: 0.0) < 0.35
		if (quick && !clickedWhileHeld) {
			when {
				modLocked and bit != 0 -> modLocked = modLocked and bit.inv()
				modOnce and bit != 0 -> { modOnce = modOnce and bit.inv(); modLocked = modLocked or bit }
				else -> modOnce = modOnce or bit
			}
		}
		syncCursor()
	}

	// ---------------------------------------------------------------- radial menus

	fun openRadial(owner: String, at: Offset, items: List<RadialItem>, haptic: Boolean = true) {
		if (items.isEmpty()) return
		val r = Radial.RADIUS
		// keep the whole ring on screen
		val pad = r + Radial.ICON_SIZE / 2 + 6
		val w = screenSize.width.toFloat(); val h = screenSize.height.toFloat()
		val c = Offset(
			if (w > 2 * pad) at.x.coerceIn(pad, w - pad) else w / 2,
			if (h > 2 * pad) at.y.coerceIn(pad, h - pad) else h / 2,
		)
		// each choice in its own spot (Radial.slot); should two ever want the same one, the next free spot clockwise
		val taken = HashSet<Int>()
		val positions = items.map { item ->
			var k = item.slot
			while (k in taken && taken.size < Radial.SLOTS) k = (k + 1) % Radial.SLOTS
			taken.add(k)
			val a = -PI / 2 + 2 * PI * k / Radial.SLOTS
			Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
		}
		if (haptic) Haptics.tap(Haptics.MEDIUM)
		menu = null
		radial = Radial(owner, c, items, positions)
	}

	/** the finger moved (dp): highlight the choice under it */
	fun radialMove(p: Offset) {
		val r = radial ?: return
		var hover: Long? = null
		r.positions.forEachIndexed { i, q ->
			if (hypot(p.x - q.x, p.y - q.y) <= Radial.ICON_SIZE / 2 + 10) hover = r.items[i].id
		}
		if (hover != r.hover && hover != null) Haptics.select()
		radial = r.copy(hover = hover, finger = p)
	}

	/** the finger lifted: do the choice under it, if any */
	fun radialEnd(p: Offset?) {
		if (p != null) radialMove(p)
		val r = radial ?: return
		radial = null
		val id = r.hover
		if (id != null) r.items.firstOrNull { it.id == id }?.act?.invoke()
		if (r.owner == "map") releaseMapLock()	// after the choice, which goes to the locked target
	}

	fun radialCancel(owner: String) {
		if (radial?.owner == owner) radial = null
		if (owner == "map") releaseMapLock()
	}

	/** The map's long press locked its target (mobile_ui.c): its menu is gone, let go of it. */
	fun releaseMapLock() {
		Native.uiQueue(Op.MAP_LOCK.v, 0, 0, -1)
	}

	// ---------------------------------------------------------------- assigning spell buttons

	/** after the game was told to select a skill / item for a shortcut (queued before this) */
	fun startAssign(title: String, sprite: Int = 0) {
		menu = null
		assign = Assign(title, sprite)
	}

	fun assignTo(n: Int) {
		q(Op.XBUTTON, n, 1)	// like right-clicking the button on the desktop: takes the selected skill / item
		Haptics.tap(Haptics.MEDIUM)
		showHint("Assigned to button ${spellKeys[n]}")
		assign = null
	}

	// ---------------------------------------------------------------- the respell macros

	fun runMacro(slot: Int) {
		val mac = macros.getOrNull(slot) ?: return
		if (mac.skills.isEmpty()) {
			showHint("${mac.name} has no skills yet: set it up in ⋯ Settings")
			return
		}
		if (mac.who == 1 && (st?.targetNr ?: 0) == 0) {
			showHint("Select someone first (🎯), then ${mac.name}")
			return
		}
		val on = if (mac.who == 1) (st?.target ?: "your target") else (MacroDef.whoText.getOrNull(mac.who) ?: "")
		showHint("${mac.icon} ${mac.name}: $on")
		Haptics.tap()
		Native.uiMacro(mac.who, if (mac.unselect) 1 else 0, mac.skills.joinToString(","))
	}

	// ---------------------------------------------------------------- long press on the map (mobile_ui.c asks, see Native.mapMenu)

	fun mapMenu(x: Float, y: Float, gx: Int, gy: Int, json: String) {
		val info = obj(json) ?: return
		// on what the long press locked, wherever it is by the time you choose (you may be walking)
		fun map(right: Int, mods: Int): () -> Unit = { q(Op.MAP_LOCK, gx, gy, (right shl 8) or mods) }
		val items = ArrayList<RadialItem>()
		val ch = info.optJSONObject("ch")
		val item = info.optJSONObject("item")
		val holding = int(info.opt("holding")) != 0
		val tile = int(info.opt("tile")) != 0

		if (ch != null && int(ch.opt("self")) == 0) {
			if ((st?.citem ?: 0) != 0) {
				items.add(RadialItem("🎁", tint = RadialItem.SOMEONE, act = map(0, CTRL)))			// give what you hold
			} else {
				items.add(RadialItem("⚔️", danger = true, tint = RadialItem.SOMEONE, act = map(0, CTRL)))	// attack
			}
			items.add(RadialItem("👁️", tint = RadialItem.SOMEONE, act = map(1, CTRL)))	// look at them
			items.add(RadialItem(if (int(ch.opt("selected")) != 0) "🚫" else "🎯", tint = RadialItem.SOMEONE, act = map(0, ALT)))	// (clear) spell target
		} else if (ch != null) {
			items.add(RadialItem("👁️", act = map(1, CTRL)))				// look at yourself
		}
		if (item != null) {
			val usable = int(item.opt("usable")) != 0
			items.add(RadialItem(if (usable) "⚙️" else if (holding) "🔄" else "✋", tint = RadialItem.ITEM, act = map(0, SHIFT)))	// use / pick up (swap)
			val sprite = int(item.opt("sprite"))
			items.add(RadialItem("🔍", tint = RadialItem.ITEM) { lookItem(sprite, send = map(1, SHIFT)) })	// look at the item
		} else if (holding && tile) {
			items.add(RadialItem("⬇️", tint = RadialItem.TILE, act = map(0, SHIFT)))			// drop here
		}
		if (tile) {
			items.add(RadialItem("🚶", tint = RadialItem.TILE, act = map(0, 0)))				// walk here
			items.add(RadialItem("⤵️", tint = RadialItem.TILE, act = map(1, 0)))				// face this way
		}
		if (items.isEmpty()) return
		// panels and menus go away, so the finger can use the radial menu
		if (sheet != null) { sheet = null; updateInsets() }
		drawerOpen = false
		assign = null
		openRadial("map", Offset(x, y), items, haptic = false)	// mobile.c already buzzed
	}
}

/** An image from the game's buffers ([width, height, ARGB pixels...], android.c) */
fun bitmapOf(a: IntArray): Bitmap? {
	if (a.size < 2) return null
	val w = a[0]; val h = a[1]
	if (w <= 0 || h <= 0 || a.size < 2 + w * h) return null
	return Bitmap.createBitmap(a, 2, w, w, h, Bitmap.Config.ARGB_8888)
}
