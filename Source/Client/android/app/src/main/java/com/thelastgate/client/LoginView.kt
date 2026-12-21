/*
 * LoginView.kt - the Game Setup screen (launcher.c) as a native form, like
 * the HTML one in web/shell.html. Buttons send the launcher's own ids
 * (web_login_click); the game decides what's checked and we show its state
 * (web_login_state). The Compose version of LoginView.swift.
 */
package com.thelastgate.client

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

/** the login fields, numbered as web_login_set() wants them */
private enum class LoginInput(val raw: Int) { NAME(0), PASS(1), DESC(2), HOST(3) }

@Composable
fun LoginView() {
	val m = GameModel
	val s = m.login
	var name by remember { mutableStateOf("") }
	var pass by remember { mutableStateOf("") }
	var desc by remember { mutableStateOf("") }
	var host by remember { mutableStateOf("") }
	var focus by remember { mutableStateOf<LoginInput?>(null) }
	val focusManager = LocalFocusManager.current
	val passFocus = remember { FocusRequester() }
	val hostFocus = remember { FocusRequester() }
	var wantHostFocus by remember { mutableStateOf(false) }

	// the game's values, except in the field being typed into
	fun sync(s: LoginState?) {
		if (s == null) return
		if (focus != LoginInput.NAME && name != s.name) name = s.name
		if (focus != LoginInput.PASS && pass != s.pass) pass = s.pass
		if (focus != LoginInput.DESC && desc != s.desc) desc = s.desc
		if (focus != LoginInput.HOST && host != s.host) host = s.host
	}
	LaunchedEffect(s) { sync(s) }

	fun Modifier.tracksFocus(f: LoginInput): Modifier = onFocusChanged {
		if (it.isFocused) focus = f else if (focus == f) focus = null
	}

	// dragging the form away puts the keyboard away (scrollDismissesKeyboard)
	val dismissKeyboard = remember {
		object : NestedScrollConnection {
			override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
				if (source == NestedScrollSource.UserInput && available.y > 0) focusManager.clearFocus()
				return Offset.Zero
			}
		}
	}

	val header: @Composable () -> Unit = {
		Column(Modifier.padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
			Text("The Last Gate", fontFamily = FontFamily.Serif, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Theme.accent)
			Text("Game Setup", fontSize = 12.sp, color = Theme.dim)
		}
	}

	// the characters kept in the app (GameModel.chars): tap one to put it on the form, with its
	// settings. Each is kept when it logs in and before anything replaces it, so switching loses nothing.
	var charToDelete by remember { mutableStateOf<CharEntry?>(null) }
	val charactersCard: @Composable () -> Unit = {
		val busy = s?.busy ?: false
		LoginCard {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text("Characters", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Theme.text)
				Spacer(Modifier.weight(1f))
				Text("on this device", fontSize = 12.sp, color = Theme.dim)
			}
			if (m.chars.isEmpty()) {
				Text("Each character you log in with is kept here, so you can switch without the file picker.",
					fontSize = 13.sp, color = Theme.dim, modifier = Modifier.padding(top = 4.dp))
			}
			for (c in m.chars) CharRow(c, busy,
				use = { focusManager.clearFocus(); Haptics.tap(); m.useChar(c) },
				remove = { charToDelete = c })
		}
		charToDelete?.let { c ->
			AlertDialog(
				onDismissRequest = { charToDelete = null },
				containerColor = Theme.panel,
				title = { Text("Remove ${c.name} from this device?", fontSize = 16.sp, color = Theme.text) },
				text = {
					Text(if (c.current) "It stays on the form until you switch, and is kept again when it next logs in."
						else "Only this device's copy goes. Files saved with Save to Files or Save bundle are not touched.",
						fontSize = 14.sp, color = Theme.dim)
				},
				confirmButton = {
					TextButton({ m.deleteChar(c); charToDelete = null }) { Text("Remove", color = Theme.bad) }
				},
				dismissButton = { TextButton({ charToDelete = null }) { Text("Cancel", color = Theme.accent) } },
			)
		}
	}

	val accountCard: @Composable () -> Unit = {
		LoginCard {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(
					buildAnnotatedString {
						append("Account: ")
						withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Theme.accent)) { append(s?.account ?: "") }
					},
					fontSize = 15.sp, color = Theme.text,
				)
				Spacer(Modifier.weight(1f))
				SmallButton("New account") { m.loginClick(17) }
			}
			LoginLabel("Character name")
			LoginField(
				name, focused = focus == LoginInput.NAME,
				onChange = { name = it; m.loginSet(LoginInput.NAME.raw, it.take(38)) },
				modifier = Modifier.tracksFocus(LoginInput.NAME).semantics { contentType = ContentType.Username },
				keyboard = KeyboardOptions(
					capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false,
					keyboardType = KeyboardType.Text, imeAction = ImeAction.Next,
				),
				actions = KeyboardActions(onNext = { passFocus.requestFocus() }),
			)
			LoginLabel("Password")
			LoginField(
				pass, focused = focus == LoginInput.PASS,
				onChange = { pass = it; m.loginSet(LoginInput.PASS.raw, it.take(14)) },
				modifier = Modifier.focusRequester(passFocus).tracksFocus(LoginInput.PASS).semantics { contentType = ContentType.Password },
				keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
				actions = KeyboardActions(onGo = { focusManager.clearFocus(); m.loginClick(1) }),
				visual = PasswordVisualTransformation(),
			)
			LoginLabel("Description")
			LoginField(
				desc, focused = focus == LoginInput.DESC,
				onChange = { desc = it; m.loginSet(LoginInput.DESC.raw, it.take(150)) },
				modifier = Modifier.tracksFocus(LoginInput.DESC),
				keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
				singleLine = false,
				height = 66f,
			)
			// the live server, or a dev one at the address typed (kept for next time)
			LoginLabel("Server")
			Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
				LoginRadio("Prod", on = !(s?.dev ?: false)) { m.loginClick(90) }
				LoginRadio("Dev", on = s?.dev ?: false) { m.loginClick(91); wantHostFocus = true }
			}
			if (s?.dev == true) {
				Box {
					LoginField(
						host, focused = focus == LoginInput.HOST,
						onChange = { host = it; m.loginSet(LoginInput.HOST.raw, it.take(80)) },
						modifier = Modifier.focusRequester(hostFocus).tracksFocus(LoginInput.HOST),
						keyboard = KeyboardOptions(
							capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
							keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
						),
						actions = KeyboardActions(onGo = { focusManager.clearFocus(); m.loginClick(1) }),
					)
					if (host.isEmpty()) {
						Text(
							"IP or domain, :port optional", fontSize = 16.sp, color = Theme.dim,
							modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
						)
					}
				}
				LaunchedEffect(wantHostFocus) {
					if (wantHostFocus) { wantHostFocus = false; hostFocus.requestFocus() }
				}
			}
		}
	}

	val optionsCard: @Composable () -> Unit = {
		LoginCard {
			AdaptiveGrid(minimum = 140f, spacing = 8f, listOf(
				{
					LoginGroup("Game mode") {
						LoginRadio("Normal", on = s?.gamemode == 0) { m.loginClick(80) }
						LoginRadio("Hard mode", on = s?.gamemode == 1) { m.loginClick(81) }
						LoginRadio("Roguelike", on = false, enabled = false) {}
					}
				},
				{
					LoginGroup("Season") {
						LoginRadio("Legacy", on = s?.season == 0) { m.loginClick(86) }
						LoginRadio("Current", on = s?.season == 1) { m.loginClick(85) }
					}
				},
				{
					LoginGroup("Class") {
						if ((s?.race ?: 1) >= 4) {
							LoginRadio(s?.classname ?: "", on = true) { m.loginClick(73) }
						} else {
							LoginRadio("Templar", on = s?.race == 1) { m.loginClick(70) }
							LoginRadio("Mercenary", on = s?.race == 2) { m.loginClick(71) }
							LoginRadio("Harakim", on = s?.race == 3) { m.loginClick(72) }
						}
					}
				},
				{
					LoginGroup("Body") {
						LoginRadio("Masculine", on = s?.sex == 1) { m.loginClick(19) }
						LoginRadio("Feminine", on = s?.sex == 2) { m.loginClick(22) }
					}
				},
				{
					LoginGroup("Settings") {
						LoginCheck("Sound effects", on = s?.sound ?: false) { m.loginClick(15) }
						LoginCheck("Shadows", on = s?.shadow ?: false) { m.loginClick(28) }
						LoginCheck("Dark interface", on = s?.dark ?: false) { m.loginClick(66) }
					}
				},
				{
					// the in-game LoginDisplay switches (Settings ▸ Display), as they'll be when you start
					LoginGroup("Display") {
						LoginDisplay("Show names", 3, button = 6)
						LoginDisplay("Health bars", 4, button = 7)
						LoginDisplay("Health in %", 0, button = 3)
						LoginDisplay("Hide walls", 2, button = 5)
						LoginDisplay("Show base values", 1, button = 4)
					}
				},
			))
		}
	}

	val statusCard: @Composable () -> Unit = {
		LoginCard {
			val status = s?.status ?: ""
			val shape = RoundedCornerShape(8.dp)
			Text(
				status.ifEmpty { " " },
				fontSize = 13.sp, fontFamily = FontFamily.Monospace,
				color = if (status.contains("ERROR") || status.contains("demands exit")) Theme.bad else Theme.text,
				modifier = Modifier
					.fillMaxWidth()
					.background(Theme.field, shape)
					.border(1.dp, hex(0x3a3426), shape)
					.padding(10.dp)
					.heightIn(min = 40.dp),
			)
		}
	}

	val startButton: @Composable () -> Unit = {
		val busy = s?.busy ?: false
		val shape = RoundedCornerShape(9.dp)
		Box(
			Modifier
				.fillMaxWidth()
				.alpha(if (busy) 0.5f else 1f)
				.background(hex(0x5b4d2a), shape)
				.border(1.dp, Theme.accent, shape)
				.clickable(enabled = !busy) {
					focusManager.clearFocus()
					m.loginClick(1)
				}
				.padding(vertical = 12.dp),
			contentAlignment = Alignment.Center,
		) {
			Text(if (busy) "Connecting…" else "Start", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Theme.text)
		}
	}

	val fileButtons: @Composable () -> Unit = {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			LoginWide("Load from Files", Modifier.weight(1f)) { m.loginClick(20) }
			LoginWide("Save to Files", Modifier.weight(1f)) { m.loginClick(39) }
			LoginWide("Discord", Modifier.weight(1f)) { m.loginClick(41) }
		}
	}

	// the character and its settings (volume and macros) in one file,
	// for the other app or the browser (launcher.c bundle_save / bundle_load)
	val bundleButtons: @Composable () -> Unit = {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			LoginWide("Load bundle", Modifier.weight(1f)) { m.loginClick(95) }
			LoginWide("Save bundle", Modifier.weight(1f)) { m.loginClick(96) }
		}
	}

	// the quest locations recorded in the Quests tab (its Record switch), for the quest guide:
	// shared as one JSON file (GameModel.exportQuestMarks)
	var confirmClear by remember { mutableStateOf(false) }
	val questButtons: @Composable () -> Unit = {
		// and someone else's added (GameModel.importQuestMarks), for the Quests tab's Track.
		// Use default quest data: the locations the game ships with; any change turns it off (GameModel.setQuestDefault)
		val n = m.questMarks.size
		if (m.defaultQuestMarks.isNotEmpty()) LoginCheck("Use default quest data", on = m.questDefault) { m.setQuestDefault(!m.questDefault) }
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			LoginWide("Import quest data", Modifier.weight(1f)) { m.questImportNote = null; m.importQuestMarks() }
			LoginWide(if (n > 0) "Export quest data ($n)" else "Export quest data", Modifier.weight(1f), enabled = n > 0) { m.exportQuestMarks() }
			if (n > 0) LoginWide("Clear", Modifier.widthIn(max = 90.dp).weight(0.35f)) { confirmClear = true }
		}
		// the explored minimap, for the default.map the game ships with (GameModel.exportMap)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			LoginWide("Export map", Modifier.weight(1f)) { m.questImportNote = null; m.exportMap() }
		}
		m.questImportNote?.let { Text(it, fontSize = 12.sp, color = Theme.dim) }
		if (confirmClear) {
			AlertDialog(
				onDismissRequest = { confirmClear = false },
				containerColor = Theme.panel,
				title = { Text("Delete all $n recorded quest locations?", fontSize = 16.sp, color = Theme.text) },
				confirmButton = {
					TextButton({ m.clearQuestMarks(); confirmClear = false }) { Text("Delete", color = Theme.bad) }
				},
				dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel", color = Theme.accent) } },
			)
		}
	}

	BoxWithConstraints(
		Modifier
			.fillMaxSize()
			.drawBehind {
				drawRect(Brush.radialGradient(
					listOf(hex(0x1d1a24), Theme.bg), center = Offset(size.width / 2, 0f), radius = 700.dp.toPx(),
				))
			},
	) {
		// a tablet held sideways: two columns, so it all fits without scrolling
		val twoCol = maxWidth > maxHeight && maxWidth >= 900.dp
		Column(
			Modifier
				.fillMaxSize()
				.nestedScroll(dismissKeyboard)
				.verticalScroll(rememberScrollState())
				.heightIn(min = if (twoCol) maxHeight else 0.dp)	// centred top to bottom when it fits
				.windowInsetsPadding(WindowInsets.safeDrawing)
				.padding(12.dp),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = if (twoCol) Arrangement.Center else Arrangement.Top,
		) {
			Column(
				Modifier.widthIn(max = if (twoCol) 1040.dp else 640.dp).fillMaxWidth(),
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(10.dp),
			) {
				header()
				if (twoCol) {
					Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
						Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
							charactersCard()
							accountCard()
							statusCard()
							startButton()
							fileButtons()
							bundleButtons()
							questButtons()
						}
						Box(Modifier.weight(1f)) { optionsCard() }
					}
				} else {
					charactersCard()
					accountCard()
					optionsCard()
					statusCard()
					startButton()
					fileButtons()
					bundleButtons()
					questButtons()
				}
			}
		}
	}
}

@Composable
private fun LoginCard(content: @Composable ColumnScope.() -> Unit) {
	val shape = RoundedCornerShape(12.dp)
	Column(
		Modifier
			.fillMaxWidth()
			.background(Theme.panel, shape)
			.border(1.dp, hex(0x3a3426), shape)
			.padding(12.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp),
		content = content,
	)
}

/** A row of the Characters card: tap to switch to it, ✕ to take it out of the app. */
@Composable
private fun CharRow(c: CharEntry, busy: Boolean, use: () -> Unit, remove: () -> Unit) {
	val shape = RoundedCornerShape(8.dp)
	Row(
		Modifier
			.fillMaxWidth()
			.background(if (c.current) hex(0x2b2720) else Theme.field, shape)
			.border(1.dp, if (c.current) Theme.accent.copy(alpha = 0.6f) else hex(0x3a3426), shape)
			.padding(start = 10.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Row(
			Modifier
				.weight(1f)
				.clickable(enabled = !busy && !c.current, onClick = use)
				.padding(vertical = 8.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(10.dp),
		) {
			Text(if (c.current) "●" else "○", fontSize = 16.sp, color = if (c.current) Theme.accent else Theme.dim)
			Column(Modifier.weight(1f)) {
				Text(c.name, fontSize = 15.sp, fontWeight = if (c.current) FontWeight.SemiBold else FontWeight.Normal,
					color = if (c.current) Theme.accent else Theme.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(charDetail(c), fontSize = 12.sp, color = Theme.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (c.current) Text("Selected", fontSize = 12.sp, color = Theme.accent)
		}
		Box(
			Modifier
				.size(40.dp)
				.clickable(onClick = remove),
			contentAlignment = Alignment.Center,
		) {
			Text("✕", fontSize = 14.sp, color = Theme.dim)
		}
	}
}

private fun charDetail(c: CharEntry): String {
	val parts = mutableListOf<String>()
	if (c.classname.isNotEmpty()) parts += c.classname
	if (c.hard) parts += "Hard mode"
	if (c.legacy) parts += "Legacy"
	if (c.saved > 0) {
		val ms = c.saved * 1000
		parts += "saved " + android.text.format.DateUtils.getRelativeTimeSpanString(
			ms, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
			android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE)
	}
	return parts.joinToString(" · ")
}

@Composable
private fun LoginLabel(t: String) {
	Text(t, fontSize = 12.sp, color = Theme.dim, modifier = Modifier.padding(top = 6.dp))
}

/** The text fields' look (FieldStyle in the iOS app): 16 sp text on a dark rounded field, outlined in gold while typing. */
fun Modifier.fieldStyle(focused: Boolean): Modifier {
	val shape = RoundedCornerShape(8.dp)
	return this
		.background(Theme.field, shape)
		.border(1.dp, if (focused) Theme.accent else hex(0x4a4230), shape)
		.padding(horizontal = 10.dp, vertical = 9.dp)
}

@Composable
private fun LoginField(
	value: String,
	focused: Boolean,
	onChange: (String) -> Unit,
	modifier: Modifier = Modifier,
	keyboard: KeyboardOptions = KeyboardOptions.Default,
	actions: KeyboardActions = KeyboardActions.Default,
	visual: VisualTransformation = VisualTransformation.None,
	singleLine: Boolean = true,
	height: Float? = null,	// the text area's own height (the Description box), inside the field's padding
) {
	BasicTextField(
		value, onChange,
		modifier = modifier
			.fillMaxWidth()
			.fieldStyle(focused)
			.then(if (height != null) Modifier.height(height.dp) else Modifier),
		textStyle = TextStyle(fontSize = 16.sp, color = Theme.text),
		cursorBrush = SolidColor(Theme.accent),
		keyboardOptions = keyboard,
		keyboardActions = actions,
		visualTransformation = visual,
		singleLine = singleLine,
	)
}

/** LazyVGrid with adaptive columns: as many columns of at least `minimum` dp as fit, each row's tops aligned. */
@Composable
private fun AdaptiveGrid(minimum: Float, spacing: Float, cells: List<@Composable () -> Unit>) {
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		val cols = max(1, ((maxWidth.value + spacing) / (minimum + spacing)).toInt())
		Column(verticalArrangement = Arrangement.spacedBy(spacing.dp)) {
			cells.chunked(cols).forEach { row ->
				Row(horizontalArrangement = Arrangement.spacedBy(spacing.dp), verticalAlignment = Alignment.Top) {
					for (i in 0 until cols) {
						Box(Modifier.weight(1f), contentAlignment = Alignment.TopStart) {
							row.getOrNull(i)?.invoke()
						}
					}
				}
			}
		}
	}
}

@Composable
private fun LoginGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
	Column {
		Text(
			title.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = Theme.dim,
			modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
		)
		content()
	}
}

/** SF Symbols' circle / largecircle.fill.circle */
@Composable
private fun RadioMark(on: Boolean) {
	val color = if (on) Theme.accent else Theme.dim
	Canvas(Modifier.size(20.dp)) {
		val w = 1.6.dp.toPx()
		drawCircle(color, radius = size.minDimension / 2 - w / 2, style = Stroke(w))
		if (on) drawCircle(color, radius = size.minDimension / 2 - 4.dp.toPx())
	}
}

/** SF Symbols' square / checkmark.square.fill */
@Composable
private fun CheckMark(on: Boolean) {
	val color = if (on) Theme.accent else Theme.dim
	Canvas(Modifier.size(20.dp)) {
		val w = 1.6.dp.toPx()
		val r = CornerRadius(4.dp.toPx())
		if (on) {
			drawRoundRect(color, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), cornerRadius = r)
			val p = Path().apply {
				moveTo(size.width * 0.27f, size.height * 0.52f)
				lineTo(size.width * 0.44f, size.height * 0.69f)
				lineTo(size.width * 0.74f, size.height * 0.33f)
			}
			drawPath(p, Theme.panel, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
		} else {
			drawRoundRect(color, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), cornerRadius = r, style = Stroke(w))
		}
	}
}

@Composable
private fun LoginRadio(label: String, on: Boolean, enabled: Boolean = true, act: () -> Unit) {
	Row(
		Modifier.clickable(enabled = enabled, onClick = act).padding(vertical = 6.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		RadioMark(on)
		Text(label, fontSize = 15.sp, color = if (enabled) Theme.text else hex(0x5c5648))
	}
}

@Composable
private fun LoginCheck(label: String, on: Boolean, act: () -> Unit) {
	Row(
		Modifier.clickable(onClick = act).padding(vertical = 6.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		CheckMark(on)
		Text(label, fontSize = 15.sp, color = Theme.text)
	}
}

// i: index in LoginState.display; button: the game's F button (launcher.c IDC_DISPLAY + button)
@Composable
private fun LoginDisplay(label: String, i: Int, button: Int) {
	val m = GameModel
	LoginCheck(label, on = (m.login?.display?.getOrNull(i) ?: 0) != 0) { m.loginClick(9000 + button) }
}

@Composable
private fun LoginWide(label: String, modifier: Modifier, enabled: Boolean = true, act: () -> Unit) {
	val shape = RoundedCornerShape(9.dp)
	Box(
		modifier
			.alpha(if (enabled) 1f else 0.5f)
			.background(hex(0x2b2720), shape)
			.border(1.dp, Theme.line, shape)
			.clickable(enabled = enabled, onClick = act)
			.padding(vertical = 11.dp),
		contentAlignment = Alignment.Center,
	) {
		BasicText(
			label,
			style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Theme.text, textAlign = TextAlign.Center),
			maxLines = 1, overflow = TextOverflow.Ellipsis,
			autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
		)
	}
}
