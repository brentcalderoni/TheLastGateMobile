/*
 * SettingsSheet.kt - the Settings panel and its macro editor (the "settings"
 * and "macros" parts of Sheets.swift).
 */
package com.thelastgate.client

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Collections

// ---------------------------------------------------------------- settings

@Composable
internal fun SettingsSheet(st: GameState) {
	val m = GameModel
	var editing by remember { mutableStateOf<Int?>(null) }	// the macro open for editing
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
		SectionTitle("Movement")
		val seg = RoundedCornerShape(9.dp)
		Row(Modifier.fillMaxWidth().clip(seg).border(1.dp, Theme.line, seg)) {
			listOf("Slow", "Normal", "Fast").forEachIndexed { i, name ->
				Box(
					Modifier
						.weight(1f)
						.background(if (st.speed == i) hex(0x5b4d2a) else Theme.button)
						.clickable { m.q(Op.BUTTON, 2 - i) }
						.padding(vertical = 8.dp),
					contentAlignment = Alignment.Center,
				) {
					PanelText(name, 14f, weight = if (st.speed == i) FontWeight.SemiBold else FontWeight.Normal)
				}
			}
		}

		SectionTitle("Sound")
		Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
			val v = m.volume
			Text(if (v == 0) "🔇" else if (v < 50) "🔉" else "🔊", fontSize = 16.sp, modifier = Modifier.size(24.dp))
			Slider(
				value = v.toFloat(), onValueChange = { m.volume = Math.round(it) }, valueRange = 0f..100f,
				modifier = Modifier.weight(1f).semantics { contentDescription = "Volume" },
				colors = SliderDefaults.colors(thumbColor = Theme.accent, activeTrackColor = Theme.accent, inactiveTrackColor = hex(0x3a3630)),
			)
			PanelText("$v%", 13f, color = Theme.dim, modifier = Modifier.width(42.dp), align = TextAlign.End)
		}

		SectionTitle("Display")
		SettingsToggle("Show names", button = 6, on = st.toggles.getOrNull(3) ?: 0)
		SettingsToggle("Health bars", button = 7, on = st.toggles.getOrNull(4) ?: 0)
		SettingsToggle("Health in %", button = 3, on = st.toggles.getOrNull(0) ?: 0)
		SettingsToggle("Hide walls", button = 5, on = st.toggles.getOrNull(2) ?: 0)
		SettingsToggle("Show base values", button = 4, on = st.toggles.getOrNull(1) ?: 0)

		SectionTitle("Chat")
		SettingsToggle("Notify me of tells", on = if (m.notifyTells) 1 else 0) { m.notifyTells = !m.notifyTells }
		PanelText("A tell that comes in while the game is in the background shows as a notification; tap it to answer. Android asks whether the game may notify you; to change your answer later, see the system settings.",
			12f, color = Theme.dim)
		SettingsToggle("Auto accept group invites", on = if (m.autoGroup) 1 else 0) { m.autoGroup = !m.autoGroup }
		PanelText("When someone adds you to their group, add them back (#group) so the group works both ways. Off: the Chat button gets a red badge instead.",
			12f, color = Theme.dim)
		if (m.tablet) {
			SectionTitle("Controls (tablet held sideways)")
			SettingsToggle("Touchpad and Shift / Ctrl / Alt", on = if (m.touchpadMode) 1 else 0) { m.touchpadMode = !m.touchpadMode }
			PanelText("Play like the desktop: slide on the pad under the chat to move a cursor over the map, tap it to click there, double tap to right click. Hold Shift, Ctrl or Alt (bottom left, where the minimap was) while you tap, or tap the key first: on for the next click, tap again to lock it on. The minimap is under the Map button.",
				12f, color = Theme.dim)
		}

		// buff gear: respell macros swap to it to cast
		st.bgear?.let { bg ->
			val have = (bg.getOrNull(1) ?: 0) != 0
			SectionTitle("Buff gear")
			SettingsToggle("Swap to buff gear to cast", on = bg.getOrNull(0) ?: 0) { m.buffGearToggle() }
			PanelText(m.buffGearStatus(bg), 12f, color = Theme.dim)
			FlexGrid(2, 2, 8.dp, 6.dp) { i ->
				if (i == 0) SmallButton("Save buff gear", primary = !have, enabled = (bg.getOrNull(3) ?: 0) == 0) { m.buffGearLearn() }
				else SmallButton("Forget", enabled = have && (bg.getOrNull(3) ?: 0) == 0) { m.buffGearForget() }
			}
			PanelText(m.buffGearNote, 12f, color = Theme.dim)
		}

		SectionTitle("Macros — the spell bar's last column, two per page")
		for (slot in MacroDef.defaults.indices) {
			MacroRow(slot, st, open = editing == slot) {
				editing = if (editing == slot) null else slot
			}
		}

		SectionTitle("Game")
		FlexGrid(2, 2, 8.dp, 6.dp) { i ->
			if (i == 0) SmallButton("✕ Close window") { m.q(Op.KEY, 27) }
			else SmallButton("📷 Screenshot") { m.q(Op.KEY, 120) }
		}
		val shape = RoundedCornerShape(8.dp)
		Box(
			Modifier
				.padding(top = 4.dp)
				.fillMaxWidth()
				.background(Theme.button, shape)
				.border(1.dp, Theme.bad, shape)
				.clickable {
					m.q(Op.BUTTON, 11)
					m.showHint("Leaving outside a tavern costs health. Tap Exit again to leave anyway.")
				}
				.padding(vertical = 8.dp),
			contentAlignment = Alignment.Center,
		) {
			PanelText("🚪 Exit game", 14f, weight = FontWeight.SemiBold)
		}

		SectionTitle("How to play on touch")
		Text(boldMarkdown("Tap the ground to walk. **Drag** Select, Use or Attack from the right edge onto someone or something, and let go to do it. **Tap** Select to target the nearest enemy; tap again for the next one. **Hold** on anything (the ground, someone, an item, a spell button) and its choices appear around your finger: slide onto one and let go. Let go anywhere else to cancel. Pinch to zoom. To put a skill on a spell button, hold its name in Hero, pick 📖 and tap the button (items: 📌 in the Bag). Leaving the app for a short while keeps you in the game."),
			fontSize = 12.sp, color = Theme.dim)
	}
}

@Composable
private fun SettingsToggle(label: String, button: Int, on: Int) {
	SettingsToggle(label, on) { GameModel.q(Op.BUTTON, button) }
}

@Composable
private fun SettingsToggle(label: String, on: Int, action: () -> Unit) {
	Row(
		Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 5.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		PanelText(label, 15f)
		Spacer(Modifier.weight(1f))
		PanelSwitch(on != 0)
	}
}

/** The on / off capsule (Settings: 44×26; SwiftUI's Toggle: 51×31). */
@Composable
private fun PanelSwitch(on: Boolean, w: Float = 44f, h: Float = 26f, travel: Float = 9f) {
	val x by animateDpAsState(if (on) travel.dp else (-travel).dp, tween(150, easing = sheetEaseOut), label = "switch")
	Box(
		Modifier.size(w.dp, h.dp).background(if (on) Theme.accent else hex(0x3a3630), CircleShape),
		contentAlignment = Alignment.Center,
	) {
		Box(Modifier.offset(x = x).size((h - 6).dp).background(Color.White, CircleShape))
	}
}

// ---------------------------------------------------------------- macros (in Settings)

/** change one macro (the list is saved as a whole) */
private fun editMacro(slot: Int, f: (MacroDef) -> MacroDef) {
	val list = GameModel.macros.toMutableList()
	if (slot !in list.indices) return
	list[slot] = f(list[slot])
	GameModel.macros = list
}

/** One macro button in Settings: where it is, its name and skills; tap to edit it. */
@Composable
private fun MacroRow(slot: Int, st: GameState, open: Boolean, toggle: () -> Unit) {
	val m = GameModel
	val mac = m.macros.getOrNull(slot) ?: MacroDef.defaults[slot]
	val shape = RoundedCornerShape(9.dp)
	Column(
		Modifier
			.fillMaxWidth()
			.background(hex(if (open) 0x1d1a22 else 0x15131a), shape)
			.border(1.dp, Theme.line.copy(alpha = if (open) 0.7f else 0.35f), shape)
			.padding(8.dp),
		verticalArrangement = Arrangement.spacedBy(6.dp),
	) {
		Row(Modifier.fillMaxWidth().plainTap(toggle), verticalAlignment = Alignment.Top) {
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
				PanelText("Page ${slot / 2 + 1} · ${if (slot % 2 == 0) "top" else "bottom"}" + (if (slot >= 4) " (Companion page)" else ""),
					11f, color = Theme.dim)
				PanelText("${mac.icon} ${mac.name}", 15f, weight = FontWeight.SemiBold, color = Theme.accent)
				PanelText("On ${MacroDef.whoText.getOrNull(mac.who) ?: "?"}: " +
					(if (mac.skills.isEmpty()) "no skills" else mac.skills.joinToString(", ") { skillName(it, st) }) +
					(if (mac.unselect) ", then unselect" else ""),
					12f, color = Theme.dim, maxLines = 2)
			}
			PanelText(if (open) "▲" else "✎", 13f, color = Theme.dim)
		}
		AnimatedVisibility(
			visible = open,
			enter = fadeIn(tween(150, easing = sheetEaseOut)) + expandVertically(tween(150, easing = sheetEaseOut)),
			exit = fadeOut(tween(150, easing = sheetEaseOut)) + shrinkVertically(tween(150, easing = sheetEaseOut)),
		) {
			MacroEditor(slot, st)
		}
	}
}

/** A skill's name by its server number (the Hero panel's list), "not learned" if you don't know it. */
private fun skillName(nr: Int, st: GameState): String {
	if (nr == MacroDef.LIGHT) return "Light"
	val s = st.skills.firstOrNull { it.nr == nr } ?: return "Skill $nr"
	return if (s.base > 0) s.name else "${s.name} (not learned)"
}

/** Rename a macro, pick who it's cast on, and its skills in order. */
@Composable
private fun MacroEditor(slot: Int, st: GameState) {
	val m = GameModel
	val mac = m.macros.getOrNull(slot) ?: MacroDef.defaults[slot]
	Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		val fieldShape = RoundedCornerShape(7.dp)
		BasicTextField(
			value = mac.name,
			onValueChange = { v -> editMacro(slot) { it.copy(name = v.take(24)) } },
			modifier = Modifier
				.fillMaxWidth()
				.background(Theme.field, fieldShape)
				.border(1.dp, Theme.line, fieldShape)
				.padding(horizontal = 8.dp, vertical = 6.dp),
			textStyle = TextStyle(fontSize = 15.sp, color = Theme.text),
			cursorBrush = SolidColor(Theme.accent),
			singleLine = true,
			keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
			decorationBox = { inner ->
				Box(contentAlignment = Alignment.CenterStart) {
					if (mac.name.isEmpty()) PanelText("Name", 15f, color = Theme.dim)
					inner()
				}
			},
		)

		PanelText("First select (Target: whoever is selected now)", 11f, color = Theme.dim)
		// the segmented picker
		val seg = RoundedCornerShape(8.dp)
		Row(Modifier.fillMaxWidth().clip(seg).border(1.dp, Theme.line, seg)) {
			MacroDef.whoNames.forEachIndexed { i, name ->
				val on = mac.who == i
				Box(
					Modifier
						.weight(1f)
						.background(if (on) hex(0x5b4d2a) else Theme.button)
						.clickable { editMacro(slot) { it.copy(who = i) } }
						.padding(vertical = 6.dp),
					contentAlignment = Alignment.Center,
				) {
					PanelText(name, 13f, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) Theme.accent else Theme.text,
						maxLines = 1, minScale = 0.7f)
				}
			}
		}

		PanelText("Casts, in this order", 11f, color = Theme.dim)
		if (mac.skills.isEmpty()) {
			PanelText("No skills yet: add some below.", 12f, color = Theme.dim)
		}
		mac.skills.forEachIndexed { i, nr ->
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
				PanelText("${i + 1}. ${skillName(nr, st)}", 14f, maxLines = 1, minScale = 0.8f, modifier = Modifier.weight(1f))
				MacroStep("▲", enabled = i > 0) { editMacro(slot) { it.copy(skills = it.skills.toMutableList().also { l -> Collections.swap(l, i, i - 1) }) } }
				MacroStep("▼", enabled = i < mac.skills.size - 1) { editMacro(slot) { it.copy(skills = it.skills.toMutableList().also { l -> Collections.swap(l, i, i + 1) }) } }
				MacroStep("✕", enabled = true) { editMacro(slot) { it.copy(skills = it.skills.toMutableList().also { l -> l.removeAt(i) }) } }
			}
		}

		val can = st.skills.filter { it.used && it.base > 0 && it.nr >= 0 && it.nr != MacroDef.LIGHT && !mac.skills.contains(it.nr) } +
			(if (mac.skills.contains(MacroDef.LIGHT)) emptyList() else
				listOf(StatRow(id = -MacroDef.LIGHT, name = "Light", value = 0, base = 1, cost = 0, raised = 0, show = 0, nr = MacroDef.LIGHT, used = true)))
		if (mac.skills.size < MacroDef.MAX_SKILLS && can.isNotEmpty()) {
			PanelText("Add a skill", 11f, color = Theme.dim)
			// adaptive columns, at least 104 wide
			BoxWithConstraints(Modifier.fillMaxWidth()) {
				val cols = maxOf(1, ((maxWidth.value + 6) / (104 + 6)).toInt())
				FlexGrid(can.size, cols, 6.dp, 6.dp) { n ->
					val s = can[n]
					val shape = RoundedCornerShape(7.dp)
					Box(
						Modifier
							.fillMaxWidth()
							.background(Theme.button, shape)
							.border(1.dp, Theme.line.copy(alpha = 0.6f), shape)
							.clickable { editMacro(slot) { it.copy(skills = it.skills + s.nr) } }
							.padding(vertical = 6.dp),
						contentAlignment = Alignment.Center,
					) {
						PanelText("+ ${s.name}", 12f, maxLines = 1, minScale = 0.7f, align = TextAlign.Center)
					}
				}
			}
		}

		Row(
			Modifier.fillMaxWidth().clickable { editMacro(slot) { it.copy(unselect = !it.unselect) } },
			verticalAlignment = Alignment.CenterVertically,
		) {
			PanelText("Unselect when done", 14f, modifier = Modifier.weight(1f))
			PanelSwitch(mac.unselect, w = 51f, h = 31f, travel = 10f)
		}

		Row(Modifier.fillMaxWidth()) {
			Spacer(Modifier.weight(1f))
			SmallButton("↺ Default", enabled = mac != MacroDef.defaults[slot]) { editMacro(slot) { MacroDef.defaults[slot] } }
		}
	}
}

@Composable
private fun MacroStep(label: String, enabled: Boolean, act: () -> Unit) {
	val shape = RoundedCornerShape(6.dp)
	Box(
		Modifier
			.size(30.dp, 26.dp)
			.alpha(if (enabled) 1f else 0.35f)
			.background(Theme.button, shape)
			.border(1.dp, Theme.line.copy(alpha = 0.6f), shape)
			.clickable(enabled = enabled, onClick = act),
		contentAlignment = Alignment.Center,
	) {
		PanelText(label, 12f)
	}
}
