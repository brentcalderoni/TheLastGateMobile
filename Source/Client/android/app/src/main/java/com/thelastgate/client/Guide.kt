/*
 * Guide.kt - the Gear Guide panel (the "gear guide" part of Sheets.swift): what
 * the server's list commands say about gear, drawn as tables.
 */
package com.thelastgate.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

// ---------------------------------------------------------------- gear guide

/** What the server's list commands say about gear (#weapon, #armor, #belt, #ring, #tarot),
 *  drawn as tables; requirements you meet (base values, as the server checks) are green. */
@Composable
internal fun GuideSheet(st: GameState) {
	val m = GameModel
	val topic = m.guideTopic
	LaunchedEffect(topic.cmd) { m.loadGuide(topic.cmd) }	// on opening, and on another page
	Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			SmallButton("‹ Bag") { m.toggleSheet(Sheet.BAG) }
			Spacer(Modifier.weight(1f))
			if (m.guideBusy != null) Spinner(14.dp, Theme.dim)
			SmallButton("↻", enabled = m.guideBusy == null) { m.loadGuide(topic.cmd, force = true) }
		}
		GuideChips(GuideCategory.entries.map { it.name to it.label }, on = m.guideCat.name) {
			m.guideCat = GuideCategory.valueOf(it)
		}
		val topics = m.guideCat.topics
		if (topics.size > 1) {
			GuideChips(topics.map { it.cmd to it.label }, on = topic.cmd, small = true) {
				m.guidePick = m.guidePick + (m.guideCat to it)
			}
		}
		Column(
			Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(6.dp),
		) {
			val lines = m.guide[topic.cmd]
			if (lines != null) {
				GuidePage(lines, topic, st)
			} else {
				PanelText(if (m.guideBusy != null) "Asking the server…" else "Nothing yet. Tap ↻ to ask the server.", 13f, color = Theme.dim,
					align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
			}
		}
	}
}

@Composable
private fun GuideChips(items: List<Pair<String, String>>, on: String, small: Boolean = false, pick: (String) -> Unit) {
	val state = rememberLazyListState()
	// the chosen one in the middle, when it appears
	LaunchedEffect(Unit) {
		val idx = items.indexOfFirst { it.first == on }
		if (idx < 0) return@LaunchedEffect
		state.scrollToItem(idx)
		val info = state.layoutInfo
		val item = info.visibleItemsInfo.firstOrNull { it.index == idx } ?: return@LaunchedEffect
		val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
		state.scrollBy((item.offset + item.size / 2 - center).toFloat())
	}
	LazyRow(
		Modifier.fillMaxWidth(),
		state = state,
		horizontalArrangement = Arrangement.spacedBy(5.dp),
		verticalAlignment = Alignment.CenterVertically,
		contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 1.dp),
	) {
		itemsIndexed(items, key = { _, it -> it.first }) { _, it ->
			val sel = it.first == on
			PanelText(it.second, if (small) 11.5f else 12.5f, weight = FontWeight.SemiBold, maxLines = 1,
				color = if (sel) Theme.accent else Theme.text,
				modifier = Modifier
					.background(if (sel) hex(0x5b4d2a) else Theme.button, CircleShape)
					.border(1.dp, if (sel) Theme.accent else Theme.line.copy(alpha = 0.6f), CircleShape)
					.clip(CircleShape)
					.plainTap { pick(it.first) }
					.padding(horizontal = if (small) 8.dp else 10.dp, vertical = if (small) 4.dp else 5.dp))
		}
	}
}

/** One reply: tables (lines with |), notes ("* ...") and text (a tarot card's name and meaning). */
private sealed class GuideBlock {
	class Table(val t: GuideTable) : GuideBlock()
	class Text(val font: Int, val text: String, val head: Boolean) : GuideBlock()	// font, text, a heading
}

@Composable
private fun GuidePage(lines: List<LogLine>, topic: GuideTopic, st: GameState) {
	val blocks = remember(lines) { guideBlocks(lines) }
	Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
		for (b in blocks) {
			when (b) {
				is GuideBlock.Table -> GuideTableView(b.t, topic, st)
				is GuideBlock.Text ->
					PanelText(b.text, if (b.head) 14f else 12f, weight = if (b.head) FontWeight.SemiBold else FontWeight.Normal,
						color = if (b.head) Theme.accent else Theme.logColor(b.font),
						modifier = Modifier.padding(top = if (b.head) 6.dp else 0.dp))
			}
		}
		if (blocks.any { it is GuideBlock.Table }) {
			PanelText("Green: you meet it (base values, as the server checks). Red: not yet.", 11f, color = Theme.dim,
				modifier = Modifier.padding(top = 4.dp))
		}
	}
}

private fun isDashLine(t: String) = t.isNotEmpty() && t.all { it == '-' || it == '+' }

private fun guideBlocks(lines: List<LogLine>): List<GuideBlock> {
	val out = ArrayList<GuideBlock>()
	val table = ArrayList<String>()
	data class Para(val font: Int, var text: String, var last: Int)
	var para: Para? = null
	fun flushPara() { para?.let { out.add(GuideBlock.Text(it.font, it.text, false)) }; para = null }
	fun flushTable() { if (table.isNotEmpty()) out.add(GuideBlock.Table(GuideTable(table.toList()))); table.clear() }
	for (l in lines) {
		val raw = l.text
		val t = raw.trim(' ', '\t')
		if (raw.contains("|") || (table.isNotEmpty() && isDashLine(t))) {
			flushPara(); table.add(raw); continue
		}
		flushTable()
		if (t.isEmpty()) { flushPara(); continue }
		if (t.startsWith("Now listing")) continue
		if (t.endsWith(":") && !t.startsWith("*")) { flushPara(); out.add(GuideBlock.Text(l.font, t.dropLast(1), true)); continue }
		// the game wraps long lines at 48 letters: a long line went on in the next
		val p = para
		if (p != null && p.font == l.font && !t.startsWith("*") && p.last >= 38) {
			p.text += " " + t; p.last = raw.length; continue
		}
		flushPara()
		para = Para(l.font, t, raw.length)
	}
	flushPara(); flushTable()
	return out
}

/** A header group: its text and the columns it sits over. */
private class GuideGroup(val text: String, val cols: IntRange)

/** A table as the server lays it out: header rows above a ---+--- line, data rows below
 *  (more ---+--- lines split sections). Cells keep the server's widths, so the
 *  group headers ("Requirements:", "Gives:") sit over their columns. */
private class GuideTable(lines: List<String>) {
	val groups = ArrayList<List<GuideGroup>>()	// header rows above the column names
	val names: List<String>	// the column names (the header row right above the line)
	val rawNames: List<String>	// the same, spaced as the server sent them
	val widths: List<Int>	// in letters
	val rows = ArrayList<List<String>?>()	// null: a section line
	val req = HashSet<Int>()	// columns that are requirements

	init {
		fun cells(l: String) = l.split("|")
		fun isLine(l: String) = isDashLine(l.trim(' ', '\t'))
		var header = ArrayList<String>()
		var i = 0
		while (i < lines.size && !isLine(lines[i])) { header.add(lines[i]); i += 1 }
		if (i == lines.size) { header = ArrayList(); i = 0 }	// no line under a header: all data
		for (l in lines.subList(i, lines.size)) rows.add(if (isLine(l)) null else cells(l))
		if (rows.isNotEmpty() && rows[0] == null) rows.removeAt(0)
		val nameRow = header.lastOrNull()?.let { cells(it) } ?: emptyList()
		rawNames = nameRow
		names = nameRow.map { it.trim(' ', '\t') }
		val n = maxOf(nameRow.size, rows.mapNotNull { it?.size }.maxOrNull() ?: 0)
		widths = (0 until n).map { c -> maxOf(nameRow.getOrNull(c)?.length ?: 0, rows.mapNotNull { it?.getOrNull(c)?.length }.maxOrNull() ?: 0) }
		// where each column starts, in letters (a | between columns)
		val starts = ArrayList<Int>()
		var at = 0
		for (w in widths) { starts.add(at); at += w + 1 }
		for (h in header.dropLast(1)) {
			val row = ArrayList<GuideGroup>()
			var pos = 0
			for (c in cells(h)) {
				val s = pos; val e = pos + c.length
				val cols = starts.indices.filter { starts[it] >= s && starts[it] < e }
				if (cols.isNotEmpty()) row.add(GuideGroup(c.trim(' ', '\t'), cols.first()..cols.last()))
				pos = e + 1
			}
			groups.add(row)
			for (g in row) if (g.text.startsWith("Requ") || g.text.startsWith("Need")) req.addAll(g.cols)
		}
	}
}

private const val GUIDE_SIZE = 11.5f

@Composable
private fun GuideTableView(table: GuideTable, topic: GuideTopic, st: GameState) {
	val measurer = rememberTextMeasurer()
	val density = LocalDensity.current
	// a letter's width in the table's monospaced font (dp)
	val charW = remember(density) {
		val w = measurer.measure("0000000000", TextStyle(fontFamily = FontFamily.Monospace, fontSize = GUIDE_SIZE.sp)).size.width
		w / 10f / density.density
	}
	val calc = remember(table, st, topic) { GuideCheck(table, topic, st) }

	/** a column's width in letters: compound columns as the server spaced them, the rest as wide as their widest value */
	fun letters(c: Int): Int {
		val name = table.names.getOrNull(c) ?: ""
		if (name.contains("/") || name.contains(",")) return table.widths.getOrNull(c) ?: 0
		val vals = table.rows.mapNotNull { it?.getOrNull(c)?.trim(' ', '\t')?.length }
		return maxOf(name.length, vals.maxOrNull() ?: 0)
	}
	fun width(cols: IntRange): Float = cols.sumOf { letters(it) } * charW + cols.count() * 8f
	val tableW = width(0 until table.widths.size)

	/** a cell: compound columns ("AGL/STR", "SB,WIL,Res") keep the server's spacing, the rest are centered */
	@Composable
	fun cell(text: String, c: Int, size: Float, weight: FontWeight, color: Color) {
		val name = table.names.getOrNull(c) ?: ""
		val keep = name.contains("/") || name.contains(",")
		val shown = if (keep) text else text.trim(' ', '\t')
		Box(Modifier.width(width(c..c).dp), contentAlignment = if (c == 0 || keep) Alignment.CenterStart else Alignment.Center) {
			androidx.compose.material3.Text(shown, fontSize = size.sp, fontWeight = weight, fontFamily = FontFamily.Monospace, color = color,
				maxLines = 1, softWrap = false)
		}
	}

	val shape = RoundedCornerShape(8.dp)
	Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
		Column(
			Modifier
				.background(hex(0x1a1720), shape)
				.border(1.dp, Theme.line.copy(alpha = 0.35f), shape)
				.padding(6.dp),
		) {
			for (g in table.groups) {
				Row {
					for (grp in g) {
						val lo = grp.cols.first
						val isReq = table.req.contains(lo) && lo > 0
						val tint = if (isReq) hex(0xe0a86a) else Theme.good
						Box(
							Modifier
								.width(width(grp.cols).dp)
								.background(if (lo == 0) Color.Transparent else tint.copy(alpha = 0.1f))
								.drawWithContent {
									drawContent()
									drawRect(hex(0x100e14), topLeft = Offset(size.width - 2.dp.toPx(), 0f), size = Size(2.dp.toPx(), size.height))
								}
								.padding(vertical = 2.dp),
							contentAlignment = if (lo == 0) Alignment.CenterStart else Alignment.Center,
						) {
							PanelText(grp.text.replace(":", ""), 10f, weight = FontWeight.Bold, tracking = 0.4f, maxLines = 1, minScale = 0.6f,
								color = if (lo == 0) Theme.dim else tint)
						}
					}
				}
			}
			if (table.names.isNotEmpty()) {
				Row(
					Modifier
						.drawWithContent {
							drawContent()
							drawRect(Theme.line.copy(alpha = 0.5f), topLeft = Offset(0f, size.height - 1.dp.toPx()), size = Size(size.width, 1.dp.toPx()))
						}
						.padding(vertical = 3.dp),
				) {
					table.names.forEachIndexed { c, name -> cell(name, c, 10.5f, FontWeight.SemiBold, Theme.dim) }
				}
			}
			table.rows.forEachIndexed { r, row ->
				if (row != null) {
					val met = calc.rowMet(row)
					Row(
						Modifier
							.background(if (met == true) Theme.good.copy(alpha = 0.1f) else if (r % 2 == 0) Color.White.copy(alpha = 0.03f) else Color.Transparent)
							.drawWithContent {
								drawContent()
								if (met == true) drawRect(Theme.good, size = Size(2.dp.toPx(), size.height))
							}
							.padding(vertical = 3.dp),
					) {
						row.forEachIndexed { c, v ->
							val ok = if (table.req.contains(c)) calc.meets(v, c) else null
							cell(v, c, GUIDE_SIZE, if (c == 0) FontWeight.SemiBold else FontWeight.Normal,
								if (ok == true) Theme.good else if (ok == false) Theme.bad else if (c == 0) Theme.text else hex(0xd8d0b4))
						}
					}
				} else {
					Box(Modifier.padding(vertical = 2.dp).width(tableW.dp).height(1.dp).background(Theme.line.copy(alpha = 0.5f)))
				}
			}
		}
	}
}

// -------- requirements

private val guideRanks = listOf("Pvt", "PFC", "LCp", "Cpl", "Sgt", "SSg", "MSg", "1Sg", "SgM", "2Lieu", "1Lieu", "Captn",
	"Major", "LtCol", "Colnl", "BrGen", "MaGen", "LtGen", "Genrl", "FDMAR", "KNIGT", "BARON", "EARL", "MARQS", "WARLD")
private val guideRankNames = listOf("Private", "Private First Class", "Lance Corporal", "Corporal", "Sergeant", "Staff Sergeant",
	"Master Sergeant", "First Sergeant", "Sergeant Major", "Second Lieutenant", "First Lieutenant",
	"Captain", "Major", "Lieutenant Colonel", "Colonel", "Brigadier General", "Major General",
	"Lieutenant General", "General", "Field Marshal", "Knight of Astonia", "Baron of Astonia",
	"Earl of Astonia", "Marquess of Astonia", "Warlord of Astonia")
private val guideAttrs = mapOf("BR" to "Braveness", "WI" to "Willpower", "IN" to "Intuition", "AG" to "Agility", "ST" to "Strength")

private class GuideCheck(val table: GuideTable, val topic: GuideTopic, val st: GameState) {
	private fun base(key: String): Int? {
		val name = guideAttrs[key.take(2).uppercase()] ?: return null
		return st.attrs.firstOrNull { it.name == name }?.base
	}

	/** whether you meet a requirement cell: null when there is nothing to check */
	fun meets(cell: String, c: Int): Boolean? {
		val name = table.names.getOrNull(c) ?: ""
		val t = cell.trim(' ', '\t')
		if (t.isEmpty()) return null
		if (name.startsWith("Rank")) {
			val need = guideRanks.indexOfFirst { it.equals(t, ignoreCase = true) }
			val have = guideRankNames.indexOf(st.rank)
			if (need < 0 || have < 0) return null
			return have >= need
		}
		if (name.startsWith("Sk")) {
			val v = t.toIntOrNull() ?: return null
			if (topic.skills.isEmpty()) return null
			return topic.skills.all { sk -> (st.skills.firstOrNull { it.name == sk }?.base ?: 0) >= v }
		}
		if (name.contains("/")) {
			// each number sits under its attribute's letters: "AGL/STR" over "  12  12"
			val keys = name.split("/")
			val ranges = ArrayList<Pair<String, IntRange>>()
			var pos = 0
			val padded = table.rawNames.getOrNull(c) ?: name
			for (k in keys) {
				val a = if (pos <= padded.length) padded.indexOf(k, pos) else -1
				if (a >= 0) {
					ranges.add(k to (a until a + k.length))
					pos = a + k.length
				}
			}
			var ok: Boolean? = null
			for ((range, v) in numbers(cell)) {
				val k = ranges.firstOrNull { overlaps(it.second, range) }?.first
					?: ranges.minByOrNull { abs(it.second.first - range.first) }?.first
					?: continue
				val have = base(k) ?: continue
				ok = (ok ?: true) && have >= v
			}
			return ok
		}
		val v = t.toIntOrNull() ?: return null
		val have = base(name) ?: return null
		return have >= v
	}

	private fun overlaps(a: IntRange, b: IntRange) = !a.isEmpty() && !b.isEmpty() && a.first <= b.last && b.first <= a.last

	private fun numbers(s: String): List<Pair<IntRange, Int>> {
		val out = ArrayList<Pair<IntRange, Int>>()
		var i = 0
		while (i < s.length) {
			if (s[i].isDigit() || (s[i] == '-' && i + 1 < s.length && s[i + 1].isDigit())) {
				val a = i
				i += 1
				while (i < s.length && s[i].isDigit()) i += 1
				s.substring(a, i).toIntOrNull()?.let { out.add((a until i) to it) }
			} else i += 1
		}
		return out
	}

	/** a row you can wear: every requirement in it met (null: nothing to check) */
	fun rowMet(row: List<String>): Boolean? {
		var any = false
		for (c in table.req) {
			if (c <= 0 || c >= row.size) continue
			val ok = meets(row[c], c) ?: continue
			if (!ok) return false
			any = true
		}
		return if (any) true else null
	}
}
