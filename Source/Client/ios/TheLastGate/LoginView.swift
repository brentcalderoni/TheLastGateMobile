/*
 * LoginView.swift - the Game Setup screen (launcher.c) as a native form, like
 * the HTML one in web/shell.html. Buttons send the launcher's own ids
 * (web_login_click); the game decides what's checked and we show its state
 * (web_login_state).
 */
import SwiftUI

struct LoginView: View {
	@EnvironmentObject var m: GameModel
	@State private var name = ""
	@State private var pass = ""
	@State private var desc = ""
	@State private var host = ""
	@State private var confirmClear = false
	@FocusState private var focus: Field?

	enum Field: Int { case name = 0, pass, desc, host }

	var body: some View {
		GeometryReader { g in
			// an iPad (or other big screen) held sideways: two columns, so it all fits without scrolling
			let twoCol = g.size.width > g.size.height && g.size.width >= 900
			ScrollView {
				Group {
					if twoCol {
						VStack(spacing: 10) {
							header
							HStack(alignment: .top, spacing: 12) {
								VStack(spacing: 10) {
									accountCard
									statusCard
									startButton
									fileButtons
									bundleButtons
									questButtons
								}
								optionsCard
							}
						}
						.frame(maxWidth: 1040)
					} else {
						VStack(spacing: 10) {
							header
							accountCard
							optionsCard
							statusCard
							startButton
							fileButtons
							bundleButtons
							questButtons
						}
						.frame(maxWidth: 640)
					}
				}
				.padding(12)
				.frame(maxWidth: .infinity, minHeight: twoCol ? g.size.height : 0)	// centred top to bottom when it fits
			}
			.scrollDismissesKeyboard(.interactively)
		}
		.background(RadialGradient(colors: [Color(hex: 0x1d1a24), Theme.bg], center: .top, startRadius: 0, endRadius: 700).ignoresSafeArea())
		.onAppear { sync(m.login) }
		.onReceive(m.$login) { sync($0) }	// fires before m.login changes: use the new value
	}

	private var header: some View {
		VStack(spacing: 2) {
			Text("The Last Gate").font(.custom("Georgia", size: 22).weight(.semibold)).foregroundColor(Theme.accent)
			Text("Game Setup").font(.system(size: 12)).foregroundColor(Theme.dim)
		}
		.padding(.top, 4)
	}

	private var accountCard: some View {
		let s = m.login
		return card {
			HStack {
				(Text("Account: ") + Text(s?.account ?? "").bold().foregroundColor(Theme.accent)).font(.system(size: 15))
				Spacer()
				SmallButton(label: "New account") { m.loginClick(17) }
			}
			label("Character name")
			textField("", text: $name, field: .name)
				.textContentType(.username)
				.textInputAutocapitalization(.words)
			label("Password")
			SecureField("", text: $pass)
				.textContentType(.password)
				.modifier(FieldStyle(focused: focus == .pass))
				.focused($focus, equals: .pass)
				.submitLabel(.go)
				.onSubmit { m.loginClick(1) }
				.onChange(of: pass) { m.loginSet(Field.pass.rawValue, String($0.prefix(14))) }
			label("Description")
			TextEditor(text: $desc)
				.scrollContentBackground(.hidden)
				.frame(height: 66)
				.modifier(FieldStyle(focused: focus == .desc))
				.focused($focus, equals: .desc)
				.onChange(of: desc) { m.loginSet(Field.desc.rawValue, String($0.prefix(150))) }
			// the live server, or a dev one at the address typed (kept for next time)
			label("Server")
			HStack(spacing: 18) {
				radio("Prod", on: !(s?.dev ?? false)) { m.loginClick(90) }
				radio("Dev", on: s?.dev ?? false) {
					m.loginClick(91)
					DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) { focus = .host }
				}
			}
			if s?.dev ?? false {
				TextField("IP or domain, :port optional", text: $host)
					.modifier(FieldStyle(focused: focus == .host))
					.focused($focus, equals: .host)
					.keyboardType(.URL)
					.textInputAutocapitalization(.never)
					.autocorrectionDisabled()
					.submitLabel(.go)
					.onSubmit { m.loginClick(1) }
					.onChange(of: host) { m.loginSet(Field.host.rawValue, String($0.prefix(80))) }
			}
		}
	}

	private var optionsCard: some View {
		let s = m.login
		return card {
			LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), alignment: .topLeading)], alignment: .leading, spacing: 8) {
				group("Game mode") {
					radio("Normal", on: s?.gamemode == 0) { m.loginClick(80) }
					radio("Hard mode", on: s?.gamemode == 1) { m.loginClick(81) }
					radio("Roguelike", on: false, enabled: false) {}
				}
				group("Season") {
					radio("Legacy", on: s?.season == 0) { m.loginClick(86) }
					radio("Current", on: s?.season == 1) { m.loginClick(85) }
				}
				group("Class") {
					if (s?.race ?? 1) >= 4 {
						radio(s?.classname ?? "", on: true) { m.loginClick(73) }
					} else {
						radio("Templar", on: s?.race == 1) { m.loginClick(70) }
						radio("Mercenary", on: s?.race == 2) { m.loginClick(71) }
						radio("Harakim", on: s?.race == 3) { m.loginClick(72) }
					}
				}
				group("Body") {
					radio("Masculine", on: s?.sex == 1) { m.loginClick(19) }
					radio("Feminine", on: s?.sex == 2) { m.loginClick(22) }
				}
				group("Settings") {
					check("Sound effects", on: s?.sound ?? false) { m.loginClick(15) }
					check("Shadows", on: s?.shadow ?? false) { m.loginClick(28) }
					check("Dark interface", on: s?.dark ?? false) { m.loginClick(66) }
				}
				// the in-game Display switches (Settings ▸ Display), as they'll be when you start
				group("Display") {
					display("Show names", 3, button: 6)
					display("Health bars", 4, button: 7)
					display("Health in %", 0, button: 3)
					display("Hide walls", 2, button: 5)
					display("Show base values", 1, button: 4)
				}
			}
		}
	}

	private var statusCard: some View {
		let status = m.login?.status ?? ""
		return card {
			Text(status.isEmpty ? " " : status)
				.font(.system(size: 13, design: .monospaced))
				.foregroundColor(status.contains("ERROR") || status.contains("demands exit") ? Theme.bad : Theme.text)
				.frame(maxWidth: .infinity, minHeight: 40, alignment: .topLeading)
				.padding(10)
				.background(RoundedRectangle(cornerRadius: 8).fill(Theme.field))
				.overlay(RoundedRectangle(cornerRadius: 8).stroke(Color(hex: 0x3a3426)))
		}
	}

	private var startButton: some View {
		let busy = m.login?.busy ?? false
		return Button {
			focus = nil
			m.loginClick(1)
		} label: {
			Text(busy ? "Connecting…" : "Start").font(.system(size: 17, weight: .semibold))
				.frame(maxWidth: .infinity).padding(.vertical, 12)
				.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x5b4d2a)))
				.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.accent))
		}
		.disabled(busy)
		.opacity(busy ? 0.5 : 1)
	}

	private var fileButtons: some View {
		HStack(spacing: 8) {
			wide("Load from Files") { m.loginClick(20) }
			wide("Save to Files") { m.loginClick(39) }
			wide("Discord") { m.loginClick(41) }
		}
	}

	/// the character and its settings (volume and macros) in one file,
	/// for the other app or the browser (launcher.c bundle_save / bundle_load)
	private var bundleButtons: some View {
		HStack(spacing: 8) {
			wide("Load bundle") { m.loginClick(95) }
			wide("Save bundle") { m.loginClick(96) }
		}
	}

	/// the quest locations recorded in the Quests tab (its Record switch), for the quest guide:
	/// shared as one JSON file (GameModel.exportQuestMarks)
	/// and someone else's added (GameModel.importQuestMarks), for the Quests tab's Track.
	/// Use default quest data: the locations the game ships with; any change turns it off (GameModel.setQuestDefault)
	private var questButtons: some View {
		let n = m.questMarks.count
		return VStack(spacing: 6) {
			if !GameModel.defaultQuestMarks.isEmpty {
				HStack {
					check("Use default quest data", on: m.questDefault) { m.setQuestDefault(!m.questDefault) }
					Spacer()
				}
			}
			HStack(spacing: 8) {
				wide("Import quest data") { m.questImportNote = nil; m.importQuestMarks() }
				wide(n > 0 ? "Export quest data (\(n))" : "Export quest data") { m.exportQuestMarks() }
					.disabled(n == 0).opacity(n == 0 ? 0.5 : 1)
				if n > 0 {
					wide("Clear") { confirmClear = true }
						.frame(maxWidth: 90)
						.confirmationDialog("Delete all \(n) recorded quest locations?", isPresented: $confirmClear, titleVisibility: .visible) {
							Button("Delete", role: .destructive) { m.clearQuestMarks() }
						}
				}
			}
			if let note = m.questImportNote {
				Text(note).font(.system(size: 12)).foregroundColor(Theme.dim)
			}
		}
	}

	// the game's values, except in the field being typed into
	private func sync(_ s: LoginState?) {
		guard let s else { return }
		if focus != .name && name != s.name { name = s.name }
		if focus != .pass && pass != s.pass { pass = s.pass }
		if focus != .desc && desc != s.desc { desc = s.desc }
		if focus != .host && host != s.host { host = s.host }
	}

	private func card<C: View>(@ViewBuilder _ content: () -> C) -> some View {
		VStack(alignment: .leading, spacing: 4, content: content)
			.padding(12)
			.background(RoundedRectangle(cornerRadius: 12).fill(Theme.panel))
			.overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(hex: 0x3a3426)))
	}

	private func label(_ t: String) -> some View {
		Text(t).font(.system(size: 12)).foregroundColor(Theme.dim).padding(.top, 6)
	}

	private func textField(_ placeholder: String, text: Binding<String>, field: Field) -> some View {
		TextField(placeholder, text: text)
			.modifier(FieldStyle(focused: focus == field))
			.focused($focus, equals: field)
			.autocorrectionDisabled()
			.onChange(of: text.wrappedValue) { m.loginSet(field.rawValue, String($0.prefix(38))) }
	}

	private func group<C: View>(_ title: String, @ViewBuilder _ content: () -> C) -> some View {
		VStack(alignment: .leading, spacing: 0) {
			Text(title.uppercased()).font(.system(size: 12, weight: .semibold)).tracking(0.6).foregroundColor(Theme.dim)
				.padding(.top, 6).padding(.bottom, 2)
			content()
		}
	}

	private func radio(_ label: String, on: Bool, enabled: Bool = true, _ act: @escaping () -> Void) -> some View {
		Button(action: act) {
			HStack(spacing: 8) {
				Image(systemName: on ? "largecircle.fill.circle" : "circle").foregroundColor(on ? Theme.accent : Theme.dim)
				Text(label).font(.system(size: 15)).foregroundColor(enabled ? Theme.text : Color(hex: 0x5c5648))
			}
			.padding(.vertical, 6)
			.contentShape(Rectangle())
		}
		.disabled(!enabled)
	}

	private func check(_ label: String, on: Bool, _ act: @escaping () -> Void) -> some View {
		Button(action: act) {
			HStack(spacing: 8) {
				Image(systemName: on ? "checkmark.square.fill" : "square").foregroundColor(on ? Theme.accent : Theme.dim)
				Text(label).font(.system(size: 15))
			}
			.padding(.vertical, 6)
			.contentShape(Rectangle())
		}
	}

	// i: index in LoginState.display; button: the game's F button (launcher.c IDC_DISPLAY + button)
	private func display(_ label: String, _ i: Int, button: Int) -> some View {
		check(label, on: (m.login?.display[safe: i] ?? 0) != 0) { m.loginClick(9000 + button) }
	}

	private func wide(_ label: String, _ act: @escaping () -> Void) -> some View {
		Button(action: act) {
			Text(label).font(.system(size: 15, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.8)
				.frame(maxWidth: .infinity).padding(.vertical, 11)
				.background(RoundedRectangle(cornerRadius: 9).fill(Color(hex: 0x2b2720)))
				.overlay(RoundedRectangle(cornerRadius: 9).stroke(Theme.line))
		}
	}
}

struct FieldStyle: ViewModifier {
	let focused: Bool

	func body(content: Content) -> some View {
		content
			.font(.system(size: 16))
			.padding(.horizontal, 10).padding(.vertical, 9)
			.background(RoundedRectangle(cornerRadius: 8).fill(Theme.field))
			.overlay(RoundedRectangle(cornerRadius: 8).stroke(focused ? Theme.accent : Color(hex: 0x4a4230)))
	}
}
