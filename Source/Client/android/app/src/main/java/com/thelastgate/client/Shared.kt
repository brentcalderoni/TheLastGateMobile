/*
 * Shared.kt - small views both the main screen (GameView.kt) and the panels
 * (Sheets.kt) use.
 */
package com.thelastgate.client

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A small rounded button (the panels' buttons, the login form's). */
@Composable
fun SmallButton(label: String, primary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, act: () -> Unit) {
	val shape = RoundedCornerShape(8.dp)
	Text(
		label,
		fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Theme.text,
		modifier = modifier
			.alpha(if (enabled) 1f else 0.45f)
			.background(if (primary) hex(0x5b4d2a) else Theme.button, shape)
			.border(1.dp, if (primary) Theme.accent else Theme.line, shape)
			.clickable(enabled = enabled, onClick = act)
			.padding(horizontal = 10.dp, vertical = 6.dp),
	)
}

/** A hitpoints / endurance / mana bar: label, current / max, filled to the fraction. */
@Composable
fun Bar(label: String, v: List<Int>, colors: List<Color>, modifier: Modifier = Modifier) {
	val cur = v.getOrNull(0) ?: 0
	val max = v.getOrNull(1) ?: 0
	val f = if (max > 0) (cur.toFloat() / max).coerceIn(0f, 1f) else 0f
	val shown by animateFloatAsState(f, label = "bar")
	val shape = RoundedCornerShape(4.dp)
	val style = TextStyle(fontSize = 11.sp, color = Theme.text, shadow = Shadow(Color.Black, Offset(0f, 1f), 1f))
	Box(modifier.fillMaxWidth().height(15.dp).background(hex(0x2a2630), shape)) {
		Box(Modifier.fillMaxHeight().fillMaxWidth(shown).background(Brush.verticalGradient(colors), shape))
		Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp).align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
			Text(label, style = style.copy(fontWeight = FontWeight.Bold))
			Spacer(Modifier.weight(1f))
			Text("$cur / $max", style = style)
		}
	}
}

fun confirmTrash() {
	GameModel.menu = ContextMenu("Destroy the item in your hand?", listOf(
		MenuItem("🗑️", "Destroy it", danger = true) { GameModel.q(Op.TRASH) },
		MenuItem("↩︎", "Keep it") {},
	))
}
