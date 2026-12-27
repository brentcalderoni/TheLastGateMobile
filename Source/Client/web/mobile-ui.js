/*
 * The Last Gate - the browser's game interface (the iPad app's, in HTML).
 *
 * The map is the game's own rendering (canvas, see mobile.c). Everything around
 * it - vitals, chat, spell bar, action buttons, the panels (bag, character, map,
 * shops, notices, waypoints, settings) and the look / item cards - is HTML
 * built from the game state mobile_ui.c reports (ui_state / ui_log). Actions go
 * back through ui_queue() and run the same commands the desktop interface sends.
 * It follows the iOS app (ios/TheLastGate: GameModel.swift, GameView.swift,
 * Sheets.swift) screen for screen.
 *
 * With a mouse and keyboard:
 *   - the map takes clicks as on the desktop: left click walks / uses, right
 *     click looks; Shift, Ctrl and Alt work as there (the page reports them
 *     to the game, web_set_mods);
 *   - typing goes into the chat box, Enter sends, Up / Down bring back what
 *     you sent; Tab changes the chat tab; Esc closes a menu (panels close with their ✕);
 *   - Ctrl or Alt + 1-5 / Q-T / A-G / Z-B use the spell buttons, F1-F11 as on
 *     the desktop;
 *   - bag, gear, shop: click to use (or put down what you hold), Shift-click to
 *     take in hand, right click to look (the item card).
 * On touch: tap to walk, hold the map for a menu, drag Select / Use / Attack
 * onto the map, hold a slot to look (keep holding to take it).
 */
(function () {
	'use strict';

	var M = window.Module;

	// ui_queue() operations (enum in mobile_ui.c)
	var A = { MAP: 1, INV: 2, WORN: 3, GOLD: 4, TRASH: 5, GEARSWAP: 6, STAT: 7, UPDATE: 8, SKILL: 9, XBUTTON: 10,
		  BUTTON: 11, MODE: 12, UNTARGET: 13, ATTRINFO: 14, KEY: 15, SHOP: 16, DEPOT: 17, DEPOTPAGE: 18, QSHOP: 19,
		  SHOPCLOSE: 20, NOTE: 21, PENTS: 22, XUSE: 23, WPS: 24, WPSCLOSE: 25, SELECTGC: 26, PENT: 27,
		  QUESTS: 28, MAPLOCK: 29, META: 30, LOOKCHAR: 31, SMITH: 32, SMITHPUT: 33, POLES: 34,
		  TREE: 35, TREEDO: 36, BULKSELL: 37, BANK: 38 };
	// A_BANK: b=account (its place in st.bank.ac, 0 you) c=silver
	var BA = { DEPOT: 0, DEPOSIT: 1, WITHDRAW: 2, SORT: 3, REFRESH: 4 };
	// A_TREEDO: on a skill tree node (the game window's left click, right click, Shift + left click)
	var TRA = { ALLOCATE: 0, DESCRIBE: 1, DEALLOCATE: 2 };
	// A_SMITH: on a blacksmith slot or button
	var SMA = { PUT: 0, LOOK: 1, TAKEBACK: 2 };
	var IA = { USE: 0, TAKE: 1, LOOK: 2, SPLIT_SELL: 3, SHORTCUT: 4, DONATE: 5 };
	var SHIFT = 1, CTRL = 2, ALT = 4;
	var COLORS = ['#ff6a5c', '#ffd76a', '#7fe07f', '#7fb4ff', '#ff8fd0', '#ffae5c', '#c6ff5c', '#8fe3ff', '#c49cff', '#eeeeee'];
	var KEYS = '12345QWERTASDFGZXCVB';
	// ?acts=0: no Select / Use / Attack buttons (the desktop app, web/electron): the mouse does all three
	var NO_ACTS = /[?&]acts=0\b/.test(location.search);
	var SLOTS = [	// equipment: [worn slot, label, grid column, grid row]
		[1, 'Neck', 1, 1], [0, 'Head', 3, 1], [5, 'Charm', 4, 1], [12, 'Charm 2', 5, 1],
		[8, 'Main hand', 1, 2], [3, 'Arms', 2, 2], [2, 'Body', 3, 2], [9, 'Cloak', 4, 2], [7, 'Off hand', 5, 2],
		[11, 'Ring', 1, 3], [4, 'Belt', 3, 3], [10, 'Ring', 5, 3], [6, 'Feet', 3, 4]
	];
	// Ghost Companion commands are spoken words (Source/Server/talk.c)
	var GC = [['⇪', 'Transfer', 'transfer'], ['👣', 'Follow', 'follow'], ['✋', 'Wait', 'wait'], ['⏹', 'Stop', 'stop'],
		  ['⚔️', 'Attack', 'attack'], ['🛡️', 'Defense', 'defense'], ['🕊️', 'Passive', 'passive'], ['🔥', 'Offense', 'offense'],
		  ['💬', 'Status', 'geronimo'], ['👻', 'Summon', 'summon']];

	/* ================================================================ small helpers */

	var root, st = null, stJson = '', timers = [];
	var spriteCache = {};

	function $(sel, from) { return (from || root).querySelector(sel); }
	function $$(sel, from) { return Array.prototype.slice.call((from || root).querySelectorAll(sel)); }
	function el(html) { var d = document.createElement('div'); d.innerHTML = html.trim(); return d.firstChild; }
	function esc(s) { return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
	function num(n) { return (+n || 0).toLocaleString('en-US'); }
	function compact(n) {
		var f = function (x, u) { return (x < 10 ? x.toFixed(1) : x.toFixed(0)) + u; };
		if (n >= 1e6) return f(n / 1e6, 'M');
		if (n >= 1e3) return f(n / 1e3, 'k');
		return String(n);
	}
	function vibrate(ms) { try { navigator.vibrate && navigator.vibrate(ms); } catch (e) {} }
	function pct(a) { return a && a[1] > 0 ? Math.max(0, Math.min(100, 100 * a[0] / a[1])) : 0; }
	function cstr(fn, types, args) { try { return M.ccall(fn, 'string', types || [], args || []); } catch (e) { return ''; } }
	function cjson(fn, types, args) { try { return JSON.parse(cstr(fn, types, args)); } catch (e) { return null; } }
	function store(k, v) { try { localStorage.setItem('tlg.' + k, JSON.stringify(v)); } catch (e) {} }
	function load(k, d) { try { var v = localStorage.getItem('tlg.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } }
	// write only when it changed: keeps hover states, scroll positions and clicks in progress
	function setHTML(e, h) { if (e && e._h !== h) { e._h = h; e.innerHTML = h; } }

	function q(op, a, b, c) { if (M._ui_queue) M._ui_queue(op, a | 0, b | 0, c | 0); soon(); }
	function soon() { setTimeout(poll, 70); }
	function say(text) { if (text && M.ccall) M.ccall('mobile_type', null, ['string'], [text]); }	// as typed into the chat line
	function casino(v) { if (M.ccall) M.ccall('ui_casino', null, ['number'], [v]); soon(); }	// mobile_ui.c ui_casino: says the words to the dealer
	function sayAloud(text) { if (text && M.ccall) M.ccall('ui_say', null, ['string'], [text]); soon(); }	// straight to the server

	/* ---------------- sprites -> images ---------------- */
	// trim: cut down to the visible pixels first. Buff icons are small pictures in the top
	// left corner of a full tile, so they need this to sit centered (as the apps do).
	function sprite(nr, trim) {
		if (!nr) return '';
		var key = trim ? 't' + nr : nr;
		if (spriteCache[key] !== undefined) return spriteCache[key];
		var url = '';
		try {
			var p = M._ui_sprite(nr);
			if (p) {
				var w = M.HEAP32[p >> 2], h = M.HEAP32[(p >> 2) + 1];
				var px = new Uint8ClampedArray(M.HEAPU8.buffer, p + 8, w * h * 4).slice();
				var x0 = 0, y0 = 0, cw = w, ch = h;
				if (trim) {
					var minX = w, minY = h, maxX = -1, maxY = -1;
					for (var y = 0; y < h; y++) for (var x = 0; x < w; x++) {
						if (px[(y * w + x) * 4 + 3]) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y; }
					}
					if (maxX >= 0) { x0 = minX; y0 = minY; cw = maxX - minX + 1; ch = maxY - minY + 1; }
				}
				var c = document.createElement('canvas');
				c.width = cw; c.height = ch;
				c.getContext('2d').putImageData(new ImageData(px, w, h), -x0, -y0);
				url = c.toDataURL();
			}
		} catch (e) { console.warn('sprite', nr, e); }
		return (spriteCache[key] = url);
	}
	function img(nr, cls, trim) { var u = sprite(nr, trim); return u ? '<img class="spr ' + (cls || '') + '" src="' + u + '" alt="" draggable="false">' : ''; }

	/* ================================================================ settings kept in the browser */

	var MACRO_DEFAULTS = (function () {
		var other = { name: 'Respell Other', who: 1, skills: [21, 17, 18], unselect: false };
		var self = { name: 'Respell Self', who: 0, skills: [21, 17, 18, 47, 11], unselect: true };
		return [other, self, other, self,
			{ name: 'Respell Summon', who: 2, skills: [21, 17, 18], unselect: false },
			{ name: 'Heal Summon', who: 2, skills: [26], unselect: false }];
	})();
	var WHO_NAMES = ['Self', 'Target', 'Companion', 'Enemy'];
	var WHO_TEXT = ['yourself', 'your target', 'your companion', 'the nearest enemy'];
	var LIGHT = 50;	// everyone can cast Light, learned or not

	var desktopish = !matchMedia('(pointer: coarse)').matches;
	var MAC = /mac/i.test((navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || '') && !/iPhone|iPad/.test(navigator.userAgent);
	var CTRL_NAME = MAC ? 'Cmd' : 'Ctrl';
	var cfg = {
		ui: load('ui', desktopish && innerWidth >= 1200 ? 1.1 : innerWidth < 700 ? 0.85 : 1),	// interface size
		chatFont: load('chatFont', 1.45),	// rem
		minimap: load('minimap', desktopish),	// the Map button
		gameFrame: load('gameFrame', false),	// the map (the game's own picture) can be moved and resized too
		dock: load('dock', true),	// wide windows: backpack and gear docked top left, vitals beside them (the iPad held sideways)
		packFolded: load('packFolded', false), gearFolded: load('gearFolded', false),
		volume: load('volume', 100),
		blast: load('blast', false), pent: load('pent', false), smithHelp: load('smithHelp', true),
		macros: load('macros', null),
		autoGroup: load('autoGroup', false),	// answer a group invite with #group NAME right away
		notifyTells: load('notifyTells', true)	// a tell while the page is hidden: a browser notification
	};
	if (!Array.isArray(cfg.macros) || cfg.macros.length !== MACRO_DEFAULTS.length) cfg.macros = JSON.parse(JSON.stringify(MACRO_DEFAULTS));
	function saveMacros() { store('macros', cfg.macros); }

	function applyScale() {
		document.documentElement.style.fontSize = (10 * cfg.ui) + 'px';
		if (root) $('.chat').style.setProperty('--cf', cfg.chatFont + 'rem');
		layoutSoon();
	}

	/* ================================================================ game state helpers */

	function skillByName(pred) { return st && st.skills.filter(function (s) { return pred(s) && s[3] > 0; })[0]; }
	function blastSkill() { return skillByName(function (s) { return /^Blast/.test(s[1]); }); }
	function summonSkill() { return skillByName(function (s) { return s[1] === 'Ghost Companion'; }) || skillByName(function (s) { return s[1] === 'Shadow Copy'; }); }
	function identifySkill() { return st && st.skills.filter(function (s) { return s[7] === 52; })[0]; }
	function blasting() { return cfg.blast && blastSkill() && st && !st.citem; }
	// a spell button set to a bag slot (100+) or a gear slot (200+): what is in it now
	function slotItem(sk) {
		if (!st || sk < 100 || sk >= 300) return null;
		return sk >= 200 ? (st.worn[sk - 200] || [0, 0]) : (st.inv[sk - 100] || [0, 0, 0]);
	}
	function skillName(nr) {
		if (nr === LIGHT) return 'Light';
		var s = st && st.skills.filter(function (s) { return s[7] === nr; })[0];
		if (!s) return 'Skill ' + nr;
		return s[3] > 0 ? s[1] : s[1] + ' (not learned)';
	}
	function priceText(sh, p, short) {
		switch (sh.cur) {
		case 1: return num(p) + (short ? ' pts' : ' Stronghold points');
		case 2: return num(p) + (short ? ' tk' : ' tokens');
		case 3: return num(p) + (short ? ' pts' : ' contract points');
		case 4: return num(p) + ' exp';
		default:
			var g = Math.floor(p / 100), s = p % 100;
			if (short) {
				if (g >= 1e6) return (g / 1e6).toFixed(1).replace(/\.0$/, '') + 'M G';
				if (g >= 1e4) return Math.floor(g / 1000) + 'k G';
				return g > 0 ? num(g) + 'G' : s + 'S';
			}
			return s > 0 ? num(g) + 'G ' + s + 'S' : num(g) + 'G';
		}
	}

	/* ================================================================ chat: channels, tabs, the online list */

	// a tab: 'all', 'shout', 'local', 'group' or 'dm:<name>'
	var chat = { tab: 'all', dms: [], unread: {}, invite: null, who: false, lines: [], nextId: 1, logN: 0, history: load('sent', []), hpos: -1, draft: '' };
	var TAB_COLOR = { all: 'var(--accent)', shout: COLORS[3], local: COLORS[1], group: COLORS[6], dm: COLORS[7] };
	function tabKind(t) { return t.indexOf('dm:') === 0 ? 'dm' : t; }
	function tabPeer(t) { return t.indexOf('dm:') === 0 ? t.slice(3) : null; }
	function tabLabel(t) { return tabPeer(t) || { all: 'All', shout: 'Shout', local: 'Local', group: 'Group' }[t]; }
	function tabPrefix(t) { var p = tabPeer(t); return p ? '/tell ' + p + ' ' : t === 'shout' ? '/shout ' : t === 'group' ? '/gtell ' : ''; }

	// Sorts chat lines into channels by the server's wording (svr_do.c: do_tell,
	// do_gtell, do_shout, do_area_say1). A long message the game wrapped onto more
	// lines keeps its channel until the closing quote. (GameModel.swift: ChatSorter)
	var sorter = { carry: null, carried: 0 };
	var GROUP_NEWS = [' added to your group.', ' removed from your group.', 'Two way group established.',
			  'You are now part of ', 'You are no longer part of ', 'Inactive player removed from your group.',
			  "You don't have a group to talk to!"];
	// the unread dots, in their channel's chat color (TAB_COLOR); red a group invite (as the apps' Chat button)
	var BADGE = { shout: TAB_COLOR.shout, dm: TAB_COLOR.dm, group: TAB_COLOR.group, invite: '#e0504a' };
	// who asked you into their group: the server's `Use "#group NAME" to add her/him to your group.`
	// (svr_do.c: do_group). The game wraps log lines at 48 letters (engine.c: tlog), so this is usually only its first line.
	function inviter(text) {
		var t = text.trim(), pre = 'Use "#group ', post = '" to add her/him to your group.';
		if (t.indexOf(pre) !== 0) return null;
		var rest = t.slice(pre.length), q = rest.indexOf('"');
		if (q <= 0) return null;
		var n = rest.slice(0, q), tail = rest.slice(q);
		return n.indexOf(' ') < 0 && tail.length >= 4 && post.indexOf(tail) === 0 ? n : null;
	}
	function unquote(text) { var t = text.trim(); return t[t.length - 1] === '"' ? t.slice(0, -1) : t; }
	// an incoming tell's sender and words: `NAME tells you: "..."` (font 7; Somebody when you can't see them)
	function tellOf(font, text) {
		var t = text.trim(), sep = ' tells you: "', n = font === 7 ? lead(t, sep) : null;
		return n ? { from: n, text: unquote(t.slice(t.indexOf(sep) + sep.length)) } : null;
	}
	function lead(t, sep) {
		var i = t.indexOf(sep);
		if (i <= 0) return null;
		var n = t.slice(0, i);
		return n.length <= 40 && n.indexOf('"') < 0 ? n : null;
	}
	function matchChan(font, t) {
		var n;
		if (font === 7 && (n = lead(t, ' tells you: "'))) return n === 'Somebody' ? 'local' : 'dm:' + n;
		if (t.indexOf('Told the group: "') === 0) return 'group';
		if (t.indexOf('Told ') === 0 && (n = lead(t.slice(5), ': "')) && n.indexOf(' ') < 0) return 'dm:' + n;
		if (lead(t, ' group-tells: "')) return 'group';
		if (lead(t, ' shouts: "')) return 'shout';
		if (GROUP_NEWS.some(function (g) { return t.indexOf(g) >= 0; }) || inviter(t)) return 'group';
		if ((n = lead(t, ': "')) && n.indexOf(':') < 0) return 'local';
		return null;
	}
	function sortLine(l) {
		if (l.kind) { sorter.carry = null; return null; }
		var t = l.text.trim(), tab = matchChan(l.font, t);
		if (tab) {
			sorter.carry = t.indexOf('"') >= 0 && t[t.length - 1] !== '"' ? tab : null;
			sorter.carried = 0;
			// an invite wrapped onto a second line ("group."): just that one more line
			if (inviter(t)) { sorter.carry = /group\.$/.test(t) ? null : tab; sorter.carried = 3; }
			return tab;
		}
		if (!sorter.carry) return null;
		var c = sorter.carry;
		if (t[t.length - 1] === '"' || ++sorter.carried >= 4) sorter.carry = null;
		return c;
	}

	// the tab for a player who talked: the one open already (maybe under the 10 letters #who shows), or a new one
	function addDM(name) {
		var lo = name.toLowerCase();
		for (var i = 0; i < chat.dms.length; i++) if (chat.dms[i].toLowerCase() === lo) return chat.dms[i];
		for (i = 0; i < chat.dms.length; i++) {
			var o = chat.dms[i];
			if (o.length === 10 && lo.indexOf(o.toLowerCase()) === 0) {
				chat.dms[i] = name;
				if (chat.tab === 'dm:' + o) chat.tab = 'dm:' + name;
				if (chat.unread['dm:' + o]) { delete chat.unread['dm:' + o]; chat.unread['dm:' + name] = 1; }
				return name;
			}
		}
		chat.dms.push(name);
		return name;
	}

	var sent = null;	// the last line sent from a channel tab: its errors go there too
	function sortChat(added) {
		var recent = sent && Date.now() - sent.at < 2000;
		var note = null;	// a tell for a notification, with the lines it was wrapped onto
		added.forEach(function (l) {
			var t = tellOf(l.font, l.text);
			if (t) { if (note) notifyTell(note); note = t; }
			else if (note && l.font === 7 && l.chan && l.chan !== 'group' && l.chan !== 'shout') note.text += ' ' + unquote(l.text);
			else if (note) { notifyTell(note); note = null; }
			if (!l.chan && !l.kind && recent && (l.font === 0 || l.font === 7)) { l.chan = sent.tab; return; }
			if (!l.chan || quiet[l.id]) return;
			if (tabKind(l.chan) === 'dm') l.chan = 'dm:' + addDM(tabPeer(l.chan));
			var reading = chat.tab === l.chan && !chat.who && (!narrow || talk);
			if (l.chan !== 'local' && !reading) chat.unread[l.chan] = 1;
			if (l.text.indexOf('Two way group established.') >= 0) chat.invite = null;
			var n = inviter(l.text);
			if (n) {
				if (cfg.autoGroup) sayAloud('/group ' + n);	// the server's reply says they're added: no red dot
				else if (!reading) chat.invite = n;
			}
		});
		if (note) notifyTell(note);
	}

	/* ---------------- tells as browser notifications ---------------- */
	// A tell that comes in while the page is hidden (another tab, minimized) shows as a
	// notification, as long as "Notify me of tells" is on; clicking it comes back to the
	// tell's tab. Coming back to the page clears them. (Bridge.swift / Platform.kt: TellNotes)
	var tellNotes = [];
	function notesOk() { return typeof Notification !== 'undefined'; }
	// browsers only ask from a click or key press: the first one in the game, or the switch
	function askNotes() {
		if (cfg.notifyTells && notesOk() && Notification.permission === 'default') { try { Notification.requestPermission(); } catch (e) {} }
	}
	function notifyTell(n) {
		if (!cfg.notifyTells || !notesOk() || Notification.permission !== 'granted') return;
		if (!document.hidden && document.hasFocus()) return;	// the chat shows it already
		try {
			var no = new Notification(n.from, { body: n.text, tag: 'tell.' + n.from.toLowerCase() + '.' + Date.now() });
			no.onclick = function () {
				window.focus();
				if (n.from === 'Somebody') selectTab('local'); else selectTab('dm:' + addDM(n.from));
				setTalk(true);
				no.close();
			};
			tellNotes.push(no);
		} catch (e) {}
	}
	function clearNotes() { tellNotes.forEach(function (no) { try { no.close(); } catch (e) {} }); tellNotes = []; }
	document.addEventListener('visibilitychange', function () { if (!document.hidden) clearNotes(); });
	window.addEventListener('focus', clearNotes);
	document.addEventListener('pointerdown', function first() { document.removeEventListener('pointerdown', first, true); askNotes(); }, true);

	function sendChat(text) {
		var t = text.trim();
		if (!t) return;
		chat.history = chat.history.filter(function (h) { return h !== t; });
		chat.history.push(t);
		if (chat.history.length > 50) chat.history = chat.history.slice(-50);
		store('sent', chat.history);
		if (t[0] === '/' || t[0] === '#') { say(t.slice(0, 119)); return; }
		var p = tabPrefix(chat.tab);
		say(p + t.slice(0, 119 - p.length));
		if (p) sent = { tab: chat.tab, at: Date.now() };
	}

	function selectTab(t) {
		if (tabPeer(t) && chat.dms.indexOf(tabPeer(t)) < 0) chat.dms.push(tabPeer(t));
		chat.tab = t;
		chat.who = false;
		delete chat.unread[t];
		if (t === 'group') chat.invite = null;
		renderChat(true);
	}
	function closeDM(n) {
		chat.dms = chat.dms.filter(function (d) { return d !== n; });
		delete chat.unread['dm:' + n];
		if (chat.tab === 'dm:' + n) chat.tab = 'all';
		renderChat(true);
	}
	function cycleTab(dir) {
		var list = ['all', 'shout', 'local', 'group'].concat(chat.dms.map(function (d) { return 'dm:' + d; }));
		var i = list.indexOf(chat.tab);
		selectTab(list[(i + dir + list.length) % list.length]);
	}

	/* ---------------- #who and #group, read quietly (GameModel.swift: readLists) ---------------- */
	var quiet = {};		// line ids of replies to our own commands: not in the chat
	var who = { list: [], total: 0, group: [], busy: false, asked: 0, gasked: 0, reading: null, buf: [], gbuf: [] };

	function refreshWho() {
		who.asked = who.gasked = Date.now();
		who.busy = true;
		sayAloud('/who');
		sayAloud('/group');
		setTimeout(function () { who.busy = false; renderWho(); }, 4000);
		renderWho();
	}
	function toggleGroup(name) {
		sayAloud('/group ' + name);
		setTimeout(function () { who.gasked = Date.now(); sayAloud('/group'); }, 500);
	}
	function inGroup(name) {
		var n = name.toLowerCase();
		return who.group.filter(function (g) {
			var gn = g.name.toLowerCase();
			return gn === n || (gn.length >= 10 && n.indexOf(gn) === 0) || (n.length === 10 && gn.indexOf(n) === 0);
		})[0];
	}
	function whoEntry(l) {
		var c = l.text;
		if (c.length >= 16 && c[5] === ' ') {
			var name = c.slice(6, 16).trim();
			if (!name || name.indexOf(' ') >= 0) return null;
			var area = c.length > 21 ? c.slice(21).trim() : '';
			return { rank: c.slice(0, 5).trim(), name: name, area: area.indexOf('---') === 0 ? '' : area, staff: l.font === 2 };
		}
		var w = c.split(' ').filter(Boolean);
		return w.length >= 2 ? { rank: w[0], name: w[1], area: '', staff: l.font === 2 } : null;
	}
	function groupMember(t) {
		var m = /^(\S+)\s+\(not acknowledged\)$/.exec(t);
		if (m) return { name: m[1], acked: false };
		m = /^(\S+)\s+(.+?)H,\s*(.+?)E,\s*(.+?)M$/.exec(t);
		if (!m) return null;
		var v = function (s) { return s.replace(/\s/g, ''); };
		return { name: m[1], acked: true, hp: v(m[2]), end: v(m[3]), mana: v(m[4]) };
	}
	function readLists(added) {
		var now = Date.now();
		if (who.reading && now - who.reading.at > 4000) who.reading = null;
		var changed = false;
		added.forEach(function (l) {
			if (l.kind || l.chan) return;	// someone talking (a shout in the middle of the list) stays in the chat
			var t = l.text.trim(), r = who.reading;
			if (r && r.what === 1) {
				if (r.quiet) quiet[l.id] = 1;
				l.chan = null;
				if (/ online\.$/.test(t) && t.indexOf(' player') >= 0) {
					who.list = who.buf; who.total = parseInt(t, 10) || who.buf.length; who.reading = null; changed = true;
				} else if (t.indexOf('---') !== 0 && l.font !== 3) {
					var e = whoEntry(l);
					if (e) who.buf.push(e);
				}
				return;
			}
			if (r && r.what === 2) {
				var g = groupMember(t);
				if (g) {
					if (r.quiet) quiet[l.id] = 1;
					l.chan = null;
					if (st && g.name.toLowerCase() !== st.name.toLowerCase()) who.gbuf.push(g);
					who.group = who.gbuf.slice(); changed = true;
					return;
				}
				who.reading = null;
			}
			if (l.font === 1 && t.indexOf('-----') === 0 && who.asked && now - who.asked < 4000) {
				who.asked = 0; who.reading = { what: 1, quiet: true, at: now }; who.buf = []; quiet[l.id] = 1; l.chan = null;
			} else if (t === 'Your group consists of:') {
				var qt = who.gasked && now - who.gasked < 4000;
				if (qt) { who.gasked = 0; quiet[l.id] = 1; }
				who.reading = { what: 2, quiet: qt, at: now }; who.gbuf = []; who.group = []; l.chan = null; changed = true;
			}
		});
		if (changed) renderWho();
	}

	/* ================================================================ notices, item card, look card */

	var toasts = [];
	function showToasts(added) {
		var fresh = [];
		added.forEach(function (l) {
			if (!l.kind || cardLines[l.id]) return;
			var t = l.text.trim();
			if (l.kind === 2 && fresh.length) { fresh[fresh.length - 1].text += ' ' + t; return; }
			if (l.kind === 1) fresh.push({ id: l.id, font: l.font, text: t });
		});
		if (!fresh.length) return;
		fresh.forEach(function (t) {
			toasts = toasts.filter(function (o) { return o.text !== t.text; });	// the same again: keep it up
			toasts.push(t);
			setTimeout(function () { toasts = toasts.filter(function (o) { return o.id !== t.id; }); renderToasts(); }, 3500);
		});
		if (toasts.length > 3) toasts = toasts.slice(-3);
		renderToasts();
	}
	function renderToasts() {
		setHTML($('.toasts'), toasts.map(function (t) {
			return '<div style="color:' + (COLORS[t.font] || COLORS[1]) + '">' + esc(t.text) + '</div>';
		}).join(''));
	}

	// An item's description, on a card instead of only in chat. The server sends
	// it as ordinary chat lines (look_driver): the lines that arrive right after
	// a look are caught. A right click on the map can look at someone instead:
	// then their description goes on the look card. (GameModel.swift: catchLook)
	var itemCard = null, lookCard = null, cardLines = {};
	var lookAsked = null, lookStart = 0, lookLast = 0;
	var hotkeyClip = null;	// the skill last right clicked with the mouse: a right click on a spell button puts it there

	function lookItem(spr, source, send) {
		lookAsked = { sprite: spr, source: source || null, at: Date.now() };
		send();
	}
	function isTitle(l) { return l.font === 6 && /:$/.test(l.text) && l.text.indexOf('"') < 0; }
	function addToCard(added, card) {
		added.forEach(function (l) {
			var t = l.text.trim();
			if (t.indexOf(': "') >= 0 && t[t.length - 1] === '"') return;	// someone talking
			if (!card.title && !card.lines.length && isTitle(l)) { card.title = t.slice(0, -1); return; }
			if (card.title && !card.lines.length && t === card.title) return;	// a skill's name, already the title
			if (!card.lines.length && !t) return;
			card.lines.push(l);
		});
	}
	function catchLook(added) {
		if (!added.length) return;
		var now = Date.now();
		// a right click on the map that has not sent a look (yet): what comes now is only chat
		var noLook = lookAsked && lookAsked.map && M._ui_map_looks && M._ui_map_looks() === lookAsked.looks;
		if (noLook && now - lookAsked.at >= 2500) { lookAsked = null; noLook = false; }
		if (lookAsked && !noLook && now - lookAsked.at < 2500) {
			var ask = lookAsked;
			lookAsked = null;
			var card = { sprite: ask.sprite, source: ask.source, title: ask.title || null, lines: [], map: ask.map, at: now };
			addToCard(added, card);
			if (!card.lines.length && (ask.title || !card.title)) return;	// only chat came
			card.lines.forEach(function (l) { cardLines[l.id] = 1; });
			// a right click on the map that turned out to be someone: their look card gets the text
			if (ask.map && lookCard && lookCard.at >= ask.at) {
				lookCard.lines = card.lines;
				lookCard.forLines = true;
			} else {
				itemCard = card;
			}
			lookStart = lookLast = now;
			renderCards();
		} else if (lookStart && now - lookLast < 350 && now - lookStart < 1000) {
			var c = lookCard && lookCard.forLines ? { lines: lookCard.lines } : itemCard;
			if (c) { addToCard(added, c); lookLast = now; renderCards(); }
		} else lookStart = 0;
	}
	function closeItemCard() { itemCard = null; lookStart = 0; renderCards(); }
	function closeLookCard() { lookCard = null; renderCards(); }

	// what the item card offers for the slot it was looked at in
	function cardActions(card) {
		var out = [];
		var add = function (label, f) { out.push([label, f]); };
		var there = function (list, i) { return card.sprite && list && list[i] && list[i][0] === card.sprite; };
		var s = card.source, sh = st.shp;
		if (s && s.kind === 'skill') {
			add('✨ Use' + (st.target ? ' on ' + st.target : ''), function () { q(A.SKILL, s.i, 0); });
			return out;
		}
		if (s) {
			var i = s.i;
			if (s.kind === 'inv' && there(st.inv, i)) {
				add(st.citem ? '✋ Use held item on it' : '✋ Take in hand', function () { q(A.INV, i, st.citem ? IA.USE : IA.TAKE); });
				add(st.shop && st.shop < 110 ? '💰 Sell' : '✂️ Split', function () { q(A.INV, i, IA.SPLIT_SELL); });
				add('📌 Spell button', function () { hotkeyClip = null; q(A.INV, i, IA.SHORTCUT); startAssign('Bag item', card.sprite); });
				if (st.shrine) add('🙏 Shrine', function () { q(A.INV, i, IA.DONATE); });
			} else if (s.kind === 'worn' && there(st.worn, i)) {
				add(st.citem ? '✋ Use held item on it' : '✋ Take off', function () { q(A.WORN, i, st.citem ? IA.USE : IA.TAKE); });
				add('📌 Spell button', function () { hotkeyClip = null; q(A.WORN, i, IA.SHORTCUT); startAssign('Equipment', card.sprite); });
			} else if (s.kind === 'ware' && sh && there(sh.items, i)) {
				var pr = sh.items[i][1];
				if (sh.kind === 2) add('✋ Take', function () { q(A.SHOP, i, 0); });
				else if (!st.citem) {
					add('🪙 Buy', function () { q(A.SHOP, i, 0); });
					if (sh.cur === 0 && pr > 0) add('🔟 Buy ten', function () { q(A.SHOP, i, 2); });
				}
			} else if (s.kind === 'depot' && sh && there(sh.items, i) && !st.citem) {
				add('✋ Take', function () { q(A.DEPOT, i, 0); });
			} else if (s.kind === 'sinv' && sh && there(st.inv, i) && !st.citem) {
				if (sh.kind === 4) add('🔨 To the smith', function () { q(A.SMITHPUT, i); });
				else add(sh.kind === 3 ? '🏦 Store' : '💰 Sell', function () { q(A.QSHOP, i); });
			} else if (s.kind === 'smith' && sh && sh.slots && there(sh.slots, i) && !st.citem) {
				add('🎒 Take back', function () { q(A.SMITH, i, SMA.TAKEBACK); });
			}
		}
		// holding an item and knowing Identify: cast it, the properties come back on a new card
		var id = identifySkill();
		if (st.citem && id) {
			var held = st.citem;
			add('🔮 Identify', function () { lookItem(held, null, function () { q(A.SKILL, id[0], 0); }); });
		}
		return out;
	}

	/* ================================================================ panels */

	// the panels open, in the order they opened: 'bag', 'hero', 'settings', 'guide', 'shop', 'note', 'wps', 'tree', 'casino'.
	// Any number can be open; one closes only with its ✕ (or when the game closes its window)
	var opened = [];
	var heroTab = 0, spellPage = 0, assign = null, editMacro = -1, gameSwitch = false;
	var treePick = null;	// the skill tree node read last: [tree, node]
	var dockSize = load('dockSize', 96);
	var wide = false;	// the docked layout is on (layout())
	var narrow = false;	// a phone-sized window: the fixed layout, panels can't be moved (layout())
	var talk = false;	// there, the chat is open (setTalk): its corner only shows the last lines

	function isOpen(name) { return opened.indexOf(name) >= 0; }
	// open a panel, or bring it to the front if it is open already
	function openSheet(name) {
		if (wide && name === 'bag') {	// the bag is always out: unfold it
			if (cfg.packFolded || cfg.gearFolded) { cfg.packFolded = cfg.gearFolded = false; store('packFolded', false); store('gearFolded', false); }
			renderAll(); return;
		}
		setTalk(false);	// (a small window: a panel takes the chat's place)
		if (!isOpen(name)) opened.push(name);
		if (name === 'guide') loadGuide(guideTopic().cmd);
		if (name === 'hero') { q(A.PENTS); if (heroTab === 1) q(A.META); if (heroTab === 2) q(A.QUESTS); if (heroTab >= 3) q(A.POLES); }
		renderAll();
		var s = sheetEl(name);
		if (s) raise(s);
	}
	function closeSheet(name) {
		if (!isOpen(name)) return;
		opened = opened.filter(function (n) { return n !== name; });
		if (!gameSwitch && st) {
			// the panel of a game window went away: close the game's window too
			if (name === 'shop' && st.shp) q(A.SHOPCLOSE);
			if (name === 'note' && st.note) q(A.NOTE, 0);
			if (name === 'wps' && st.wps) q(A.WPSCLOSE);
			if (name === 'tree' && st.tree) q(A.TREE, 0);
		}
		renderAll();
	}

	var hintTimer;
	function hint(text) {
		var h = $('.hint');
		clearTimeout(hintTimer);
		h.textContent = text || '';
		h.classList.toggle('hidden', !text);
		if (text) hintTimer = setTimeout(function () { h.classList.add('hidden'); }, 3800);
	}

	/* ---------------- menus: a list beside the pointer; confirmations in the middle ---------------- */
	var menuClose = null;
	function menu(x, y, title, items, onClose) {
		closeMenu();
		items = items.filter(Boolean);
		if (!items.length) { if (onClose) onClose(); return; }
		var bd = el('<div class="m-backdrop"></div>');
		var m = el('<div class="m-menu">' + (title ? '<h3>' + esc(title) + '</h3>' : '') + '</div>');
		// a finger that opened the menu lifts right after, and the browser then sends
		// a click to whatever is under it: only take a choice that started in the menu
		var armed = false;
		m.addEventListener('pointerdown', function () { armed = true; });
		items.forEach(function (it) {
			var b = el('<button class="' + (it.danger ? 'danger' : '') + '"><b>' + (it.icon || '') + '</b>' + esc(it.label) + '</button>');
			b.addEventListener('click', function () { if (!armed) return; var f = menuClose; menuClose = null; closeMenu(); it.act(); if (f) f(); });
			m.appendChild(b);
		});
		bd.addEventListener('pointerdown', function (e) { if (e.target === bd) closeMenu(); });
		bd.addEventListener('contextmenu', function (e) { e.preventDefault(); });
		bd.appendChild(m);
		document.body.appendChild(bd);
		menuClose = onClose || null;
		var r = m.getBoundingClientRect();
		if (x == null) { x = (innerWidth - r.width) / 2; y = innerHeight / 2; m.style.left = x + 'px'; }
		else {
			var left = x + 16;
			if (left + r.width > innerWidth - 8) left = x - 16 - r.width;
			m.style.left = Math.max(8, left) + 'px';
		}
		m.style.top = Math.max(8, Math.min(y - r.height / 2, innerHeight - r.height - 8)) + 'px';
	}
	function closeMenu() {
		var had = document.querySelector('.m-backdrop');
		document.querySelectorAll('.m-backdrop').forEach(function (b) { b.remove(); });
		if (had && menuClose) { var f = menuClose; menuClose = null; f(); }
	}
	function confirmTrash() {
		menu(null, null, 'Destroy the item in your hand?', [
			{ icon: '🗑️', label: 'Destroy it', danger: true, act: function () { q(A.TRASH); } },
			{ icon: '↩︎', label: 'Keep it', act: function () {} }
		]);
	}

	/* ---------------- press: tap, hold (touch), right click, Shift-click ----------------
	 * kinds: 'tap' (click / tap), 'alt' (right click, a touch held 0.45s),
	 * 'more' (Shift-click, a touch held on 1s): each handler gets (kind, dataset, x, y, event). */
	var pressing = false, pendingRender = false, sliding = false;
	function pressable(container, selector, handler) {
		var cur = null, t1 = null, t2 = null;
		function clear() { clearTimeout(t1); clearTimeout(t2); }
		container.addEventListener('pointerdown', function (e) {
			if (e.button !== 0) return;
			var it = e.target.closest(selector);
			if (!it || !container.contains(it) || it.disabled || cur) return;
			cur = { id: e.pointerId, d: Object.assign({}, it.dataset), x: e.clientX, y: e.clientY, done: 0, el: it };
			pressing = true;
			it.classList.add('pressed');
			if (e.pointerType !== 'mouse') {
				t1 = setTimeout(function () { if (!cur) return; cur.done = 1; vibrate(15); handler('alt', cur.d, cur.x, cur.y, e); }, 450);
				t2 = setTimeout(function () { if (!cur) return; cur.done = 2; vibrate(30); handler('more', cur.d, cur.x, cur.y, e); }, 1000);
			}
		});
		window.addEventListener('pointermove', function (e) {
			if (cur && e.pointerId === cur.id && e.pointerType !== 'mouse' && Math.hypot(e.clientX - cur.x, e.clientY - cur.y) > 10) end(e, true);
		}, true);
		function end(e, cancel) {
			if (!cur || e.pointerId !== cur.id) return;
			clear();
			var c = cur;
			cur = null;
			c.el.classList.remove('pressed');
			if (!cancel && !c.done && e.type === 'pointerup') handler(e.shiftKey ? 'more' : (ctrl(e) || e.altKey) ? 'alt' : 'tap', c.d, c.x, c.y, e);
			released();
		}
		window.addEventListener('pointerup', function (e) { end(e, false); }, true);
		window.addEventListener('pointercancel', function (e) { end(e, true); }, true);
		container.addEventListener('contextmenu', function (e) {
			e.preventDefault();
			var it = e.target.closest(selector);
			if (it && container.contains(it) && !it.disabled && !(cur && cur.done)) handler('alt', Object.assign({}, it.dataset), e.clientX, e.clientY, e);
		});
	}
	// a real mouse right click (not a touch held, not Ctrl/Alt-click): gets the desktop's direct behaviour
	function mouseRight(e) { return !!e && e.type === 'contextmenu' && e.pointerType !== 'touch' && e.pointerType !== 'pen'; }
	function released() {
		pressing = false;
		if (pendingRender) { pendingRender = false; renderAll(); }
	}

	/* ================================================================ building the page */

	function build() {
		root = el('<div id="mui" class="hidden"></div>');
		if (NO_ACTS) root.classList.add('no-acts');
		root.innerHTML =
			'<div class="dock"><div class="pack"><div class="in"></div></div><div class="gearbox"><div class="in"></div></div></div>' +
			'<div class="hud"><div class="vitals"></div><div class="qtrack"></div><div class="chips"></div></div>' +
			'<div class="topbar">' +
			'<button data-p="bag" title="Bag"><b>🎒</b>Bag</button>' +
			'<button data-p="hero" title="Character: attributes, skills, combat stats, quests"><b>📜</b>Hero</button>' +
			'<button class="nar" data-t="chat" title="Chat"><b>💬</b>Chat<u class="cb"></u></button>' +	// (small windows, where the corner only shows its last lines)
			'<button data-t="map" title="Show or hide the map (bottom left)"><b>🗺️</b>Map</button>' +
			'<button data-t="fight" title="Fight back when attacked (/fightback)"><b>⚔️</b>Fightback</button>' +
			'<button data-t="spell" title="Ignore spell attacks (/spellignore)"><b>🔮</b>Spell ign.</button>' +
			'<button data-p="settings" title="Settings"><b>⚙️</b>Settings</button>' +
			'<button data-t="full" title="Fullscreen"><b>⛶</b>Full</button>' +
			'<button class="burger" data-t="burger" title="Menu" aria-label="Menu"><s></s><s></s><s></s><u class="cb"></u></button></div>' +
			'<div class="chat"><div class="chat-mini"></div><div class="chat-tabs"></div>' +
			'<div class="chat-log" tabindex="-1"></div><div class="chat-who hidden"></div>' +
			'<div class="chat-cmds hidden"></div>' +
			'<form class="chat-say" autocomplete="off"><span class="pfx"></span>' +
			'<input type="text" maxlength="119" spellcheck="false" enterkeyhint="send" placeholder="">' +
			'<button class="m-btn pri">Send</button></form></div>' +
			'<button class="closewin hidden">✕ Close window</button>' +
			'<div class="minimap hidden"><canvas></canvas><div class="mm-marks"></div><i class="me"></i>' +
			'<div class="mm-z"><button data-z="0" class="hidden" title="Back to where you are">◎</button><button data-z="1" title="Zoom out">➖</button><button data-z="-1" title="Zoom in">➕</button></div></div>' +
			'<div class="acts">' +
			'<button data-k="1"></button><button data-k="2"></button><button data-k="3"></button></div>' +
			'<div class="spellbar"><div class="sb"></div><div class="pg"></div></div>' +
			'<div class="toasts"></div>' +
			'<div class="hint hidden"></div>' +
			'<div class="sheets"></div>' +
			'<div class="cards"><div class="card look hidden"><div class="cin"></div></div><div class="card item hidden"><div class="cin"></div></div></div>' +
			'<div class="gamefr hidden"></div>' +
			'<div class="banner hidden"></div>';
		document.body.appendChild(root);
		// the panels that are always there: drag their dots to move them, their corner to resize them
		[['.hud', 'hud'], ['.topbar', 'topbar'], ['.chat', 'chat'], ['.minimap', 'minimap'], ['.acts', 'acts'], ['.spellbar', 'spellbar'],
		 ['.dock .pack', 'pack'], ['.dock .gearbox', 'gear'], ['.card.look', 'card:look'], ['.card.item', 'card:item'], ['.gamefr', 'game']].forEach(function (f) {
			var e = $(f[0]);
			e.dataset.fr = f[1];
			addGrips(e);
		});
		applyScale();

		// panel buttons
		$('.topbar').addEventListener('click', function (e) {
			var b = e.target.closest('button');
			if (!b) return;
			if (b.dataset.p) { openSheet(b.dataset.p); root.classList.remove('drawer'); }
			else if (b.dataset.t === 'chat') setTalk(true);
			else if (b.dataset.t === 'fight') sayAloud('/fightback');
			else if (b.dataset.t === 'spell') sayAloud('/spellignore');
			else if (b.dataset.t === 'full') fullscreen();
			else if (b.dataset.t === 'map') { cfg.minimap = !cfg.minimap; store('minimap', cfg.minimap); renderAll(); }
			else if (b.dataset.t === 'burger') { if (talk) setTalk(false); else root.classList.toggle('drawer'); }
		});
		$('.closewin').addEventListener('click', function () { q(A.KEY, 27); });

		buildChat();
		buildHud();
		buildSpells();
		buildActions();
		buildSheet();
		buildCards();
		buildMinimap();
		buildDock();
		buildKeys();
		buildFrames();
		addEventListener('resize', layoutSoon);
	}

	/* ---------------- top left: vitals and chips ---------------- */
	function buildHud() {
		$('.vitals').addEventListener('click', function (e) {
			if (e.target.closest('[data-c="speed"]')) speedNext();
		});
		$('.qtrack').addEventListener('click', function (e) {
			var b = e.target.closest('[data-c]');
			if (!b || !track) return;
			if (b.dataset.c === 'tnext') trackTap(track.key);
			if (b.dataset.c === 'tstop') trackStop();
		});
		$('.chips').addEventListener('click', function (e) {
			var b = e.target.closest('[data-c]');
			if (!b) return;
			if (b.dataset.c === 'untarget') q(A.UNTARGET);
			if (b.dataset.c === 'look') q(A.LOOKCHAR);
			if (b.dataset.c === 'hand') {
				var r = b.getBoundingClientRect();
				menu(r.right, r.top + r.height / 2, 'In your hand', [
					{ icon: '🎒', label: 'Put it in the bag…', act: function () { openSheet('bag'); hint('Click a bag slot to put it there'); } },
					{ icon: '⬇️', label: 'Drop it: Shift-click the ground', act: function () {} },
					{ icon: '🗑️', label: 'Destroy it', danger: true, act: confirmTrash }
				]);
			}
		});
	}

	function bar(cls, label, a) {
		return '<div class="bar ' + cls + '"><i style="width:' + pct(a).toFixed(1) + '%"></i><span><b>' + label + '</b><em>' + a[0] + ' / ' + a[1] + '</em></span></div>';
	}

	// movement speed beside the name: three chevrons, one lit for slow, two for normal, all three
	// for fast (st.speed 0 slow, 1 normal, 2 fast); a tap goes to the next, fast back to slow
	var SPEEDS = ['Slow', 'Normal', 'Fast'];
	function speedHTML() {
		var sp = st.speed >= 0 && st.speed <= 2 ? st.speed : 1;
		return '<button class="spd" data-c="speed" title="Speed: ' + SPEEDS[sp] + ' (tap for ' + SPEEDS[(sp + 1) % 3].toLowerCase() + ')">' +
			[0, 1, 2].map(function (i) { return '<i' + (i <= sp ? ' class="on"' : '') + '>›</i>'; }).join('') + '</button>';
	}
	function speedNext() {
		var sp = st.speed >= 0 && st.speed <= 2 ? st.speed : 1, n = (sp + 1) % 3;
		q(A.BUTTON, 2 - n);	// button_command: 0 fast (F1), 1 normal (F2), 2 slow (F3)
		st.speed = n; renderHud();	// shown at once; the server's next state agrees
		hint('🏃 ' + SPEEDS[n]);
	}

	function renderHud() {
		var h = '<div class="vt"><b>' + esc(st.name) + '</b>' + speedHTML() + '<span>' + esc(st.rank) + '</span></div>' +
			bar('hp', 'HP', st.hp) + bar('end', 'End', st.end) + bar('mana', 'Mana', st.mana);
		var prog = st.rank_next > 0 && st.rank_to > st.rank_from ? Math.max(0, Math.min(1, (st.exp - st.rank_from) / (st.rank_to - st.rank_from))) : 1;
		h += '<div class="xp" title="Experience toward the next rank"><i style="width:' + (100 * prog).toFixed(1) + '%"></i></div>';
		h += '<div class="vs"><span><em>WV</em> ' + st.weapon + '</span><span><em>AV</em> ' + st.armor + '</span><span class="r">' +
			(st.rank_next > 0 ? compact(st.rank_next) + ' <em>xp to rank</em>' : '<em>Top rank</em>') + '</span></div>';
		if (st.buffs.length) {
			h += '<div class="buffs">' + st.buffs.map(function (b, i) {
				var f = Math.max(0, Math.min(16, st.buffl[i] == null ? 16 : st.buffl[i])) / 16;
				var c = f > 0.7 ? '#4cc35a' : f > 0.5 ? '#e6cf3c' : f > 0.25 ? '#ec8a2c' : '#e0443a';
				return '<div class="buff" style="--f:' + (f * 360).toFixed(0) + 'deg;--c:' + c + '">' + img(b, '', true) + '</div>';
			}).join('') + '</div>';
		}
		setHTML($('.vitals'), h);

		var c = '';
		if (st.target_nr) c += '<div class="chip target"><button data-c="look" title="Look at them">🔍</button><span>🎯</span>' +
			(st.target_badge ? img(st.target_badge, 'rk', true) : '') + '<b>' +	// their rank insignia, once known
			esc(st.target || 'Selected') + '</b><button data-c="untarget" title="Clear the spell target">✕</button></div>';
		if (st.citem) c += '<div class="chip" data-c="hand" role="button" title="What you hold">' + img(st.citem) + '<b>In hand</b><span>▾</span></div>';
		setHTML($('.chips'), c);

		var tb = $('.topbar');
		tb.querySelector('[data-t=fight]').classList.toggle('on', st.fight[0] === 1);
		tb.querySelector('[data-t=spell]').classList.toggle('on', st.fight[1] === 1);
		$$('.topbar [data-p]').forEach(function (b) { b.classList.toggle('on', isOpen(b.dataset.p)); });
		tb.querySelector('[data-t=map]').classList.toggle('on', !!cfg.minimap);
		$('.closewin').classList.toggle('hidden', !st.dialog);

		var ban = $('.banner');
		var lost = st.exit || st.net;
		ban.classList.toggle('hidden', !lost);
		if (lost) setHTML(ban, '<b>' + (st.exit ? 'You have left the game.' : st.net === 2 ? 'Reconnecting…' : 'Connection to the server was lost.') +
			'</b><button class="m-btn pri" onclick="location.reload()">Reload the page</button>');
	}

	/* ---------------- chat ---------------- */
	/* ---------------- /commands: offered while you type one (Sheets.swift ChatCommand) ---------------- */
	// The server's player commands (Source/Server/svr_do.c, the player pages of its #help): name, what it takes, what it does.
	var COMMANDS = [
		["afk", "<message>", "mark yourself away from keyboard"],
		["allow", "<player>", "let a player into your grave"],
		["allpoles", "<page>", "list all poles"],
		["allquests", "<page>", "list all quests"],
		["amethyst", "", "list amethyst rings"],
		["appraise", "", "toggle appraise skill"],
		["aquamarine", "", "list aquamarine rings"],
		["area", "", "toggle area skills"],
		["armor", "", "list armor stats"],
		["autodepot", "", "automatic grave depoting"],
		["autoloot", "", "automatic grave looting"],
		["axe", "", "list axe stats"],
		["belt", "", "list belt stats"],
		["beryl", "", "list beryl rings"],
		["bow", "", "take a bow"],
		["bs", "", "display BS points"],
		["buffs", "", "display buff timers"],
		["challenges", "", "list seasonal challenges"],
		["change", "<thing> <val>", "adjust your house"],
		["chars", "", "list your chars and xp"],
		["citrine", "", "list citrine rings"],
		["claw", "", "list claw stats"],
		["contract", "", "list current contract"],
		["dagger", "", "list dagger stats"],
		["diamond", "", "list diamond rings"],
		["dualsword", "", "list dualsword stats"],
		["emerald", "", "list emerald rings"],
		["fightback", "", "toggle auto-fightback"],
		["follow", "<player|self>", "follow a player (self to stop)"],
		["garbage", "", "delete item from cursor"],
		["gcbuff", "", "display gc buff timers"],
		["gcmax", "", "list ghostcomp maximums"],
		["gctome", "", "gc travels with you"],
		["gold", "<amount>", "take gold out as coins"],
		["greataxe", "", "list greataxe stats"],
		["group", "<player>", "group with a player"],
		["gtell", "<message>", "say to your group"],
		["help", "<page>", "list the commands, a page at a time"],
		["home", "", "go home"],
		["ignore", "<player>", "ignore that player"],
		["iignore", "<player>", "ignore normal talk too"],
		["knowspells", "", "toggle knowledge skill"],
		["lag", "<seconds>", "lag control"],
		["lapse", "", "clear braver immunize"],
		["listskills", "<page>", "list skill attributes"],
		["max", "", "list character maximums"],
		["noshout", "", "you won't hear shouts"],
		["notell", "", "you won't hear tells"],
		["opal", "", "list opal rings"],
		["override", "", "you always spell self"],
		["poles", "<page>", "list poles you haven't reached"],
		["quest", "<page>", "list available quests"],
		["rank", "", "show exp for next rank"],
		["ranks", "", "show exp for all ranks"],
		["refund", "", "refund greater scrolls"],
		["ring", "<type>", "list ring stats"],
		["ruby", "", "list ruby rings"],
		["sapphire", "", "list sapphire rings"],
		["scbuff", "", "display sc buff timers"],
		["scmax", "", "list shadow maximums"],
		["seen", "<player>", "when a player was last here"],
		["sense", "", "disable enemy spell msgs"],
		["shield", "", "list shield stats"],
		["shout", "<text>", "say to all players"],
		["shrine", "<page>", "list unattained shrines"],
		["silence", "", "you won't hear enemies"],
		["skua", "", "leave the Purple, Gorn or Kwai"],
		["sort", "<order>", "sort inventory"],
		["sortdepot", "<ord/ch>", "sort depot"],
		["spawn", "", "set your recall point (in your house)"],
		["spear", "", "list spear stats"],
		["spellignore", "", "don't attack if spelled"],
		["sphalerite", "", "list sphalerite rings"],
		["spinel", "", "list spinel rings"],
		["staff", "", "list staff stats"],
		["swap", "", "swap with facing player"],
		["sword", "", "list sword stats"],
		["sysoff", "", "disable all system msgs"],
		["tarot", "", "list tarot cards"],
		["tavern", "", "leave the game (in your house)"],
		["tell", "<player> <text>", "say to one player"],
		["temple", "", "go to the temple (in your house)"],
		["topaz", "", "list topaz rings"],
		["trash", "", "delete item from cursor"],
		["twohander", "", "list twohander stats"],
		["wave", "", "wave"],
		["weapon", "<type>", "list weapon stats"],
		["who", "", "see who's online"],
		["zircon", "", "list zircon rings"]
	];
	var cmdSel = 0;	// the highlighted one in the list
	// While the first word after / or # is being typed: the commands whose names start with it
	function cmdMatching(text) {
		if (!/^[\/#]/.test(text)) return [];
		var w = text.slice(1).toLowerCase();
		if (w.indexOf(' ') >= 0) return [];
		return COMMANDS.filter(function (c) { return c[0].indexOf(w) === 0; });
	}
	// Once a space follows the name: that command, if it takes anything after it
	function cmdTyped(text) {
		if (!/^[\/#]/.test(text)) return null;
		var sp = text.indexOf(' ');
		if (sp < 0) return null;
		var w = text.slice(1, sp).toLowerCase();
		return COMMANDS.filter(function (c) { return c[0] === w && c[1]; })[0] || null;
	}
	function cmdRow(lead, c, i, on) {
		return '<div class="cmd' + (on ? ' on' : '') + '"' + (i != null ? ' data-cmd="' + i + '"' : '') + '><b>' + esc(lead + c[0]) + '</b>' +
			(c[1] ? '<span class="args">' + esc(c[1]) + '</span>' : '') + '<span class="about">' + esc(c[2]) + '</span></div>';
	}
	function renderCmds() {
		var box = $('.chat-cmds'), inp = chatInput();
		if (!box || !inp) return;
		var t = inp.value, list = cmdMatching(t), one = list.length ? null : cmdTyped(t);
		if (cmdSel >= list.length) cmdSel = Math.max(0, list.length - 1);
		box.classList.toggle('hidden', !list.length && !one);
		box.classList.toggle('one', !!one);
		if (list.length) {
			setHTML(box, list.map(function (c, i) { return cmdRow(t[0], c, i, i === cmdSel); }).join(''));
			var sel = box.querySelector('.cmd.on');
			if (sel) sel.scrollIntoView({ block: 'nearest' });
		} else if (one) setHTML(box, cmdRow(t[0], one, null, false));
	}
	function cmdShown() { return cmdMatching(chatInput().value).length > 0; }
	function cmdPick(i) {
		var inp = chatInput(), list = cmdMatching(inp.value), c = list[i];
		if (!c) return;
		inp.value = inp.value[0] + c[0] + ' ';
		cmdSel = 0;
		updatePrefix(); renderCmds();
		inp.focus({ preventScroll: true });
		inp.setSelectionRange(inp.value.length, inp.value.length);
	}

	function buildChat() {
		var box = $('.chat'), f = $('.chat-say'), inp = f.querySelector('input');
		box.style.setProperty('--cf', cfg.chatFont + 'rem');
		f.addEventListener('submit', function (e) {
			e.preventDefault();
			sendChat(inp.value);
			inp.value = '';
			chat.hpos = -1;
			chat.draft = '';
			updatePrefix(); renderCmds();
		});
		inp.addEventListener('input', function () { cmdSel = 0; updatePrefix(); renderCmds(); });
		// a /command in the list: fill it in (mousedown: the input keeps the focus)
		$('.chat-cmds').addEventListener('mousedown', function (e) {
			var c = e.target.closest('[data-cmd]');
			if (!c) return;
			e.preventDefault();
			cmdPick(+c.dataset.cmd);
		});
		inp.addEventListener('keydown', function (e) {
			// the /command list: Up / Down move the highlight, Tab fills it in
			if (cmdShown() && chat.hpos < 0 && (e.key === 'ArrowUp' || e.key === 'ArrowDown' || e.key === 'Tab')) {
				e.preventDefault();
				var n = cmdMatching(inp.value).length;
				if (e.key === 'Tab') cmdPick(cmdSel);
				else { cmdSel = (cmdSel + (e.key === 'ArrowUp' ? -1 : 1) + n) % n; renderCmds(); }
				return;
			}
			// Up / Down: what you sent before (Up first brings back the last one)
			if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
				e.preventDefault();
				var h = chat.history;
				if (!h.length) return;
				if (chat.hpos < 0) { if (e.key === 'ArrowDown') return; chat.draft = inp.value; chat.hpos = h.length; }
				chat.hpos += e.key === 'ArrowUp' ? -1 : 1;
				if (chat.hpos < 0) chat.hpos = 0;
				if (chat.hpos >= h.length) { chat.hpos = -1; inp.value = chat.draft; }
				else inp.value = h[chat.hpos];
				updatePrefix(); renderCmds();
				setTimeout(function () { inp.setSelectionRange(inp.value.length, inp.value.length); }, 0);
			} else if (e.key === 'Tab') {
				e.preventDefault();
				cycleTab(e.shiftKey ? -1 : 1);
			} else if (e.key === 'Escape') {
				e.preventDefault();
				e.stopPropagation();
				if (inp.value) { inp.value = ''; chat.hpos = -1; updatePrefix(); renderCmds(); }
				else inp.blur();
			} else if (e.key === 'Enter' && !inp.value.trim()) {
				e.preventDefault();
				inp.blur();
			} else if (e.key === 'PageUp' || e.key === 'PageDown') {
				e.preventDefault();
				var lg = $('.chat-log');
				lg.scrollTop += (e.key === 'PageUp' ? -1 : 1) * lg.clientHeight * 0.85;
			}
		});

		// the corner of a small window: a tap anywhere on it opens the chat
		box.addEventListener('click', function (e) { if (narrow && !talk) { e.stopPropagation(); setTalk(true); } }, true);
		wheelSideways($('.chat-tabs'));
		$('.chat-tabs').addEventListener('click', function (e) {
			var x = e.target.closest('[data-x]');
			if (x) { closeDM(x.dataset.x); return; }
			var b = e.target.closest('[data-tab]');
			if (!b) return;
			if (b.dataset.tab === 'who') {
				chat.who = !chat.who;
				if (chat.who) refreshWho();
				renderChat(true);
			} else selectTab(b.dataset.tab);
		});
		$('.chat-who').addEventListener('click', function (e) {
			var b = e.target.closest('[data-w]');
			if (!b) return;
			var n = b.dataset.n;
			if (b.dataset.w === 'tell') selectTab('dm:' + n);
			if (b.dataset.w === 'group') toggleGroup(n);
			if (b.dataset.w === 'refresh') refreshWho();
		});
		// a name in the chat: talk to them
		$('.chat-log').addEventListener('click', function (e) {
			var n = e.target.closest('[data-who]');
			if (n && !getSelection().toString()) { selectTab('dm:' + n.dataset.who); focusChat(); }
		});

		updatePrefix();
	}

	function chatInput() { return $('.chat-say input'); }
	function focusChat() { var i = chatInput(); setTalk(true); if (i && document.activeElement !== i) i.focus({ preventScroll: true }); }

	// A phone-sized window: the chat box in the top right corner shows the newest lines (renderMini), and
	// opens into the whole chat (tabs, the online list, the input) with a tap, as the apps' Chat panel
	function setTalk(on) {
		on = !!on && narrow;
		if (on) root.classList.remove('drawer');
		if (on === talk) return;
		talk = on;
		root.classList.toggle('talk', talk);
		if (talk) { delete chat.unread[chat.tab]; if (chat.tab === 'group') chat.invite = null; renderChat(true); }
		else if (document.activeElement === chatInput()) chatInput().blur();
	}
	// the corner's lines: the newest of every channel, without what the item card or a popup shows
	function renderMini() {
		if (!narrow) return;
		setHTML($('.chat-mini'), chat.lines.filter(function (l) { return !l.kind && !quiet[l.id] && !cardLines[l.id]; }).slice(-16).map(function (l) {
			return '<div style="color:' + (COLORS[l.font] || COLORS[1]) + '">' + (esc(l.text) || '&nbsp;') + '</div>';
		}).join(''));
	}

	function updatePrefix() {
		var inp = chatInput(), p = tabPrefix(chat.tab).trim(), raw = /^[\/#]/.test(inp.value);
		var pf = $('.chat-say .pfx');
		pf.textContent = p && !raw ? p : '';
		pf.style.color = TAB_COLOR[tabKind(chat.tab)];
		inp.placeholder = { all: 'Type to talk… Enter sends, ↑ brings back the last line (/commands work too)', local: 'Say something nearby…',
			shout: 'Shout to everyone online…', group: 'Tell your group…' }[chat.tab] || ('Tell ' + tabPeer(chat.tab) + '…');
	}

	// "Name: "..." / "Name tells you: "..." -> the name, to click on
	function lineHTML(l) {
		var t = esc(l.text) || '&nbsp;', m;
		if (!l.kind && (m = /^([A-Za-z][A-Za-z' -]{1,24}?)( tells you| shouts| group-tells)?: &quot;/.exec(t)) && st && m[1] !== st.name && m[1] !== 'Somebody' && m[1].indexOf(' ') < 0)
			t = '<span class="nm" data-who="' + m[1] + '" title="Talk to ' + m[1] + '">' + m[1] + '</span>' + t.slice(m[1].length);
		return '<div class="' + (l.kind ? 'nt' : '') + '" style="color:' + (COLORS[l.font] || COLORS[1]) + '">' + t + '</div>';
	}
	// A strip that scrolls only sideways (the chat tabs): a mouse wheel turns up / down only, so over
	// the strip up / down moves it left / right. A touchpad's own sideways swipe is left as it is.
	function wheelSideways(el) {
		el.addEventListener('wheel', function (e) {
			if (e.ctrlKey || Math.abs(e.deltaX) >= Math.abs(e.deltaY)) return;
			var room = el.scrollWidth - el.clientWidth;
			if (room <= 0) return;
			var d = e.deltaMode === 1 ? e.deltaY * 40 : e.deltaMode === 2 ? e.deltaY * el.clientWidth : e.deltaY;
			e.preventDefault();
			el.scrollLeft = Math.max(0, Math.min(room, el.scrollLeft + d));
		}, { passive: false });
	}

	function shownIn(l, tab) { return !quiet[l.id] && (tab === 'all' || l.chan === tab); }

	function renderTabs() {
		var h = ['all', 'shout', 'local', 'group'].concat(chat.dms.map(function (d) { return 'dm:' + d; })).map(function (t) {
			var on = !chat.who && chat.tab === t, c = TAB_COLOR[tabKind(t)], peer = tabPeer(t);
			return '<button data-tab="' + esc(t) + '" class="' + (on ? 'on' : '') + '" style="--tc:' + c + '">' + (peer ? '✉︎ ' : '') + esc(tabLabel(t)) +
				(chat.unread[t] ? '<i style="background:' + BADGE[tabKind(t)] + '"></i>' : '') +
				(t === 'group' && chat.invite ? '<i style="background:' + BADGE.invite + '" title="' + esc(chat.invite) + ' asked you into their group"></i>' : '') + (peer ? '<span data-x="' + esc(peer) + '" title="Close">✕</span>' : '') + '</button>';
		}).join('');
		h += '<button data-tab="who" class="' + (chat.who ? 'on' : '') + '" style="--tc:var(--accent)">👥 Online</button>';
		setHTML($('.chat-tabs'), h);
		// chat waiting: the same dots on the menu's ⋯ and its Chat button (small windows)
		var kinds = ['shout', 'dm', 'group'].filter(function (k) { return Object.keys(chat.unread).some(function (t) { return tabKind(t) === k; }); });
		if (chat.invite) kinds.push('invite');
		var dots = kinds.map(function (k) { return '<i style="background:' + BADGE[k] + '"></i>'; }).join('');
		$$('.topbar .cb').forEach(function (b) { setHTML(b, dots); });
	}

	function renderChat(full) {
		renderTabs();
		var lg = $('.chat-log'), wb = $('.chat-who');
		lg.classList.toggle('hidden', chat.who);
		wb.classList.toggle('hidden', !chat.who);
		$('.chat-say').classList.toggle('hidden', chat.who);
		if (chat.who) $('.chat-cmds').classList.add('hidden'); else renderCmds();
		updatePrefix();
		if (chat.who) { renderWho(); return; }
		if (full) {
			var list = chat.lines.filter(function (l) { return shownIn(l, chat.tab); });
			lg.innerHTML = list.length ? list.map(lineHTML).join('') : '<p class="empty">' + ({
				shout: 'No shouts yet. Everyone online hears what you send here.', local: 'Nothing said nearby yet.',
				group: 'No group talk yet. Add players from 👥 Online.' }[chat.tab] || (tabPeer(chat.tab) ? 'Nothing with ' + esc(tabPeer(chat.tab)) + ' yet.' : '')) + '</p>';
			lg.scrollTop = lg.scrollHeight;
		}
	}

	function appendChat(added) {
		var lg = $('.chat-log');
		renderTabs();
		if (chat.who) return;
		var list = added.filter(function (l) { return shownIn(l, chat.tab); });
		if (!list.length) return;
		var atEnd = lg.scrollTop + lg.clientHeight >= lg.scrollHeight - 40;
		var empty = lg.querySelector('.empty');
		if (empty) empty.remove();
		lg.insertAdjacentHTML('beforeend', list.map(lineHTML).join(''));
		while (lg.childNodes.length > 600) lg.removeChild(lg.firstChild);
		if (atEnd) lg.scrollTop = lg.scrollHeight;
	}

	function renderWho() {
		if (!chat.who) return;
		var me = st ? st.name.toLowerCase() : '';
		var h = '<div class="sec">Your group <button class="m-btn" data-w="refresh"' + (who.busy ? ' disabled' : '') + '>' + (who.busy ? '…' : '↻ Refresh') + '</button></div>';
		if (!who.group.length) h += '<p class="dim">Nobody yet. Click ➕ by a name to add them; they add you back to make it two-way.</p>';
		who.group.forEach(function (g) {
			h += '<div class="wrow"><div><b>' + esc(g.name) + '</b><small class="' + (g.acked ? '' : 'bad') + '">' +
				(g.acked ? esc(g.hp) + ' HP · ' + esc(g.end) + ' End · ' + esc(g.mana) + ' Mana' : "hasn't added you back") + '</small></div>' +
				'<button class="m-btn" data-w="tell" data-n="' + esc(g.name) + '" title="Talk">✉︎</button><button class="m-btn danger" data-w="group" data-n="' + esc(g.name) + '" title="Take out of the group">➖</button></div>';
		});
		h += '<div class="sec">Online' + (who.list.length ? ' · ' + who.total : '') + '</div>';
		if (!who.list.length) h += '<p class="dim">' + (who.busy ? 'Asking the server…' : 'Nobody listed. Click ↻ Refresh.') + '</p>';
		who.list.forEach(function (w) {
			var n = w.name.toLowerCase(), self = n === me || (n.length === 10 && me.indexOf(n) === 0), member = !!inGroup(w.name);
			h += '<div class="wrow"><span class="rk">' + esc(w.rank) + '</span><div><b class="' + (w.staff ? 'good' : '') + '">' + esc(w.name) + '</b>' +
				(self ? ' <small>you</small>' : '') + (member ? ' <span class="tag">group</span>' : '') +
				(w.area ? '<small>' + esc(w.area) + '</small>' : '') + '</div>' +
				(self ? '' : '<button class="m-btn" data-w="tell" data-n="' + esc(w.name) + '" title="Talk">✉︎</button><button class="m-btn' + (member ? ' danger' : '') +
					'" data-w="group" data-n="' + esc(w.name) + '" title="' + (member ? 'Take out of' : 'Add to') + ' your group">' + (member ? '➖' : '➕') + '</button>') + '</div>';
		});
		setHTML($('.chat-who'), h);
	}

	// The log keeps the newest LOG_MAX lines, and besides them the newest CHAN_MAX lines of shout,
	// group and tells, so a busy fight or a crowd talking nearby doesn't push those out.
	var LOG_MAX = 600, CHAN_MAX = 1000;
	function kept(l) { return l.chan && l.chan !== 'local'; }
	function trimLog(lines) {
		if (lines.length <= LOG_MAX) return lines;
		var other = 0, chan = 0, keep = [];
		for (var i = lines.length - 1; i >= 0; i--) {	// newest first
			var l = lines[i];
			if (kept(l) ? ++chan <= CHAN_MAX : ++other <= LOG_MAX) keep.push(l);
		}
		return keep.reverse();
	}

	function pollLog() {
		var r = cjson('ui_log', ['number'], [chat.logN]);
		if (!r || r.n === chat.logN) return;
		chat.logN = r.n;
		var added = r.lines.map(function (a) {
			var l = { id: chat.nextId++, font: a[0], text: a[1] || '', kind: a[2] || 0 };
			l.chan = sortLine(l);
			return l;
		});
		readLists(added);
		readGuide(added);
		sortChat(added);
		chat.lines = chat.lines.concat(added);
		chat.lines = trimLog(chat.lines);
		catchLook(added);
		showToasts(added);
		appendChat(added);
		renderMini();
	}

	/* ---------------- spell bar ---------------- */
	function buildSpells() {
		pressable($('.spellbar'), '[data-x],[data-mac],[data-gc],[data-pg]', function (kind, d, x, y, e) {
			if (d.pg) { var pages = st && summonSkill() ? 3 : 2; spellPage = (spellPage + (+d.pg) + pages) % pages; renderSpells(); return; }
			if (d.x != null) {
				var n = +d.x, b = st.xb[n];
				if (kind === 'tap') { q(A.XBUTTON, n, 0); return; }
				if (mouseRight(e) && hotkeyClip) {	// paste what was copied (the same skill again clears the button, as on the desktop)
					var same = b && b[1] >= 0 && b[0] && hotkeyClip.indexOf(b[0]) === 0;
					q(A.XBUTTON, n, 1);
					hint(same ? 'Button ' + KEYS[n] + ' cleared' : hotkeyClip + ' put on button ' + KEYS[n]);
					return;
				}
				menu(x, y, 'Button ' + KEYS[n] + (b && b[1] >= 0 ? ' — ' + b[0] : ''), [
					b && b[1] >= 0 ? { icon: '✨', label: 'Use', act: function () { q(A.XBUTTON, n, 0); } } : null,
					{ icon: '📌', label: 'Put the selected skill / item here', act: function () { q(A.XBUTTON, n, 1); hint('Assigned to button ' + KEYS[n]); } },
					{ icon: '❔', label: 'How to fill it', act: function () { hint('Right click a skill in Hero to copy it, then right click a spell button (items: 📌 on the item card)'); } }
				]);
			} else if (d.mac != null) {
				var slot = +d.mac;
				if (kind === 'tap') runMacro(slot);
				else { editMacro = slot; openSheet('settings'); }
			} else if (d.gc != null) {
				if (kind === 'tap') gcCommand(GC[+d.gc]);
				else if (GC[+d.gc][2] === 'summon') menu(x, y, 'Companion', [
					{ icon: '👻', label: 'Summon', act: function () { gcCommand(GC[+d.gc]); } },
					{ icon: '🎯', label: 'Select your companion', act: function () { q(A.SELECTGC); } }]);
				else gcCommand(GC[+d.gc]);
			}
		});
	}

	function gcCommand(c) {
		var word = c[2];
		if (word === 'transfer') {
			menu(null, null, "Transfer your companion's experience to you? It will be gone.", [
				{ icon: '⇪', label: 'Transfer', danger: true, act: function () { sayAloud('transfer'); } },
				{ icon: '↩︎', label: 'Keep it', act: function () {} }]);
			return;
		}
		if (word === 'summon') {
			var s = summonSkill();
			if (!s) { hint("You don't know Ghost Companion or Shadow Copy"); return; }
			q(A.SKILL, s[0], 0);
			return;
		}
		if (word === 'attack') {
			if (!st.target || st.target === st.name) { hint('Select someone first (🎯), then Attack'); return; }
			sayAloud('attack ' + st.target);
			return;
		}
		sayAloud(word);
	}

	function runMacro(slot) {
		var mac = cfg.macros[slot];
		if (!mac) return;
		if (!mac.skills.length) { hint(mac.name + ' has no skills yet: set it up in ⚙️ Settings'); return; }
		if (mac.who === 1 && !st.target_nr) { hint('Select someone first (🎯), then ' + mac.name); return; }
		hint(macroIcon(mac) + ' ' + mac.name + ': ' + (mac.who === 1 ? st.target || 'your target' : WHO_TEXT[mac.who]));
		M.ccall('ui_macro', null, ['number', 'number', 'string'], [mac.who, mac.unselect ? 1 : 0, mac.skills.join(',')]);
		soon();
	}
	function macroIcon(m) { return m.skills.length === 1 && m.skills[0] === 26 ? '💚' : '🔁'; }

	function xbFace(name, sk) {
		var it = slotItem(sk);
		if (it) return it[0] ? img(it[0]) + (it[1] > 1 ? '<em>' + it[1] + '</em>' : '') : '<span class="dim">empty</span>';
		return '<span>' + esc(sk < 0 ? '–' : name) + '</span>';
	}

	// The bar lays its buttons out to its size: wide and low, one row; thin and tall, a column
	// (Settings: drag its corner). Each page is twelve buttons (ten spells, two macros); as many
	// pages as fit show at once, all of them when there is room, without the ▲▼ then.
	var SB = { w: 7, h: 5.4, gap: 0.5, padX: 2.5, padY: 1, pgW: 9, pgH: 6 };	// rem: a button at its smallest, the bar's padding, the ▲▼
	function pageHTML(page) {
		var h = '';
		for (var i = 0; i < 10; i++) {
			if (page === 2) h += '<button class="gc" data-gc="' + i + '" title="Companion: ' + GC[i][1] + '"><b>' + GC[i][0] + '</b><span>' + GC[i][1] + '</span></button>';
			else {
				var n = page * 10 + i, b = st.xb[n];
				h += '<button class="xb' + (b[1] < 0 ? ' empty' : '') + '" data-x="' + n + '" title="' + esc(b[1] < 0 ? 'Empty — right click to assign' : b[0]) +
					' (Ctrl/Alt+' + KEYS[n] + ')"><small>' + KEYS[n] + '</small>' + xbFace(b[0], b[1]) + '</button>';
			}
		}
		for (var r = 0; r < 2; r++) {
			var slot = page * 2 + r, m = cfg.macros[slot];
			h += '<button class="mac" data-mac="' + slot + '" title="' + esc(m.name) + ' — right click to edit"><span>' + esc(m.name) + '</span></button>';
		}
		return h;
	}
	function renderSpells() {
		var pages = summonSkill() ? 3 : 2, bar = $('.spellbar'), rem = 10 * cfg.ui;
		var g = !narrow && geo.spellbar, sized = !!(g && g.h);
		var W = bar.clientWidth - SB.padX * rem, H = bar.clientHeight - SB.padY * rem;
		var vert = sized && bar.clientHeight > bar.clientWidth, cw = SB.w * rem, ch = SB.h * rem, gp = SB.gap * rem;
		function fit(w, h) { return { c: Math.max(1, Math.floor((w + gp) / (cw + gp))), r: sized ? Math.max(1, Math.floor((h + gp) / (ch + gp))) : 1 }; }
		// the most pages that fit (less room for the ▲▼ when not all of them do)
		var n, f;
		for (n = pages; n >= 1; n--) {
			f = n === pages ? fit(W, H) : vert ? fit(W, H - SB.pgH * rem) : fit(W - SB.pgW * rem, H);
			if (f.c * f.r >= n * 12 || n === 1) break;
		}
		if (narrow) { n = 1; f = { c: 6, r: 2 }; }
		// columns: one row when it isn't sized; else what the rows need, rounded to keep a page's buttons together
		var need = n * 12, c = need;
		if (narrow) c = 6;
		else if (sized) {
			c = Math.min(f.c, Math.ceil(need / f.r));
			for (var k = c; k <= f.c; k++) if (12 % k === 0 || k % 12 === 0) { c = k; break; }
		}
		var page = Math.min(spellPage, pages - 1), list = [];
		for (var i = 0; i < n; i++) list.push(n === pages ? i : (page + i) % pages);
		var sb = bar.querySelector('.sb'), cols = 'repeat(' + c + ', minmax(0, 1fr))';
		if (sb.style.gridTemplateColumns !== cols) sb.style.gridTemplateColumns = cols;
		bar.classList.toggle('vert', vert);
		bar.classList.toggle('sized', sized);
		setHTML(sb, list.map(pageHTML).join(''));
		var pg = bar.querySelector('.pg');
		pg.classList.toggle('hidden', n === pages);
		setHTML(pg, n === pages ? '' : '<button data-pg="-1" title="Previous spell page">▲</button><small>' + (page + 1) + '/' + pages + '</small><button data-pg="1" title="Next spell page">▼</button>');
	}

	/* ---------------- assigning a spell button ---------------- */
	function startAssign(title, spr) {
		closeMenu();
		assign = { title: title, sprite: spr || 0 };
		var ov = el('<div class="m-assign"><div class="box"><h3>' + (spr ? img(spr) : '') + '<span class="dim">Assign</span> ' + esc(title) +
			'</h3><div class="pages"></div><p class="dim">Click a button · click outside or Esc to cancel</p></div></div>');
		var pages = ov.querySelector('.pages'), h = '';
		for (var p = 0; p < 2; p++) {
			h += '<div class="grid">';
			for (var i = 0; i < 10; i++) {
				var n = p * 10 + i, b = st.xb[n];
				h += '<button class="xb' + (b[1] < 0 ? ' empty' : '') + '" data-n="' + n + '"><small>' + KEYS[n] + '</small>' + xbFace(b[0], b[1]) + '</button>';
			}
			h += '</div>';
		}
		pages.innerHTML = h;
		ov.addEventListener('click', function (e) {
			var b = e.target.closest('[data-n]');
			if (b) { q(A.XBUTTON, +b.dataset.n, 1); hint('Assigned to button ' + KEYS[+b.dataset.n]); vibrate(20); }
			else if (e.target.closest('.box')) return;
			endAssign();
		});
		document.body.appendChild(ov);
	}
	function endAssign() { assign = null; document.querySelectorAll('.m-assign').forEach(function (o) { o.remove(); }); }

	/* ---------------- right edge: drag-to-target action buttons ---------------- */
	var KIND = { 1: { color: '#6a9ad8', name: 'Select' }, 2: { color: '#c8b46e', name: 'Use' }, 3: { color: '#e0705f', name: 'Attack' }, 4: { color: '#e0705f', name: 'Blast' } };

	function dragLabel(kind, r) {
		if (!r.map) return [false, 'Drag onto the map'];
		var ch = r.ch, nm = ch && (ch.name || 'someone');
		if (kind === 1) return ch ? [true, ch.selected ? '🎯 Unselect ' + nm : '🎯 Select ' + (ch.self ? 'yourself' : nm)] : [true, '🎯 Clear selection'];
		if (kind === 2) {
			if (r.item) return [true, r.item.usable ? '⚙️ Use' : (r.holding ? '✋ Swap with hand' : '✋ Pick up')];
			return r.holding ? [true, '⬇️ Drop here'] : [false, 'Nothing to use here'];
		}
		if (kind === 4) return ch && !ch.self ? [true, '💥 Blast ' + nm] : [false, 'No one to blast here'];
		if (ch && !ch.self) return [true, r.holding ? '🎁 Give to ' + nm : '⚔️ Attack ' + nm];
		return [false, r.holding ? 'Give to whom?' : 'No one to attack here'];
	}

	function renderActs() {
		var b = $$('.acts button');
		var use = cfg.pent ? ['⭐', 'PENT'] : ['✋', 'USE'];
		var atk = st.citem ? ['🎁', 'GIVE'] : blasting() ? ['💥', 'BLAST'] : ['⚔️', 'ATTACK'];
		setHTML(b[0], '<b>🎯</b>SELECT');
		setHTML(b[1], '<b>' + use[0] + '</b>' + use[1]);
		setHTML(b[2], '<b>' + atk[0] + '</b>' + atk[1]);
		b[0].title = 'Select: click for the nearest enemy (again for the next), or drag onto someone. On the map: Alt-click';
		b[1].title = cfg.pent ? 'Pent: click to go to the nearest unlit pentagram, or drag onto an item. Triple-click for Use' :
			'Use: drag onto an item (or the ground, to drop what you hold). On the map: Shift-click. Triple-click for Pent';
		b[2].title = st.citem ? 'Give: drag onto someone. On the map: ' + CTRL_NAME + '-click' : blasting() ? 'Blast: click to cast on your target, or drag onto someone. Triple-click for Attack' :
			'Attack: drag onto someone. On the map: ' + CTRL_NAME + '-click. Triple-click for Blast';
	}

	function buildActions() {
		var box = $('.acts');
		var svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
		svg.setAttribute('class', 'm-dragsvg hidden');
		svg.innerHTML = '<line></line><circle r="22"></circle>';
		var lbl = el('<div class="m-draglbl hidden"></div>');
		document.body.appendChild(svg);
		document.body.appendChild(lbl);
		var line = svg.querySelector('line'), ring = svg.querySelector('circle');
		var d = null, taps = {};

		function kindOf(k) { return k === 3 && blasting() ? 4 : k; }
		// (the game works in the map's own points: the map may have been moved, Settings > Movable game area)
		function call(kind, phase, x, y) {
			var o = cvOff(), r = cjson('ui_drag', ['number', 'number', 'number', 'number'], [kind, (x || 0) - o.x, (y || 0) - o.y, phase]) || {};
			if (r.ax != null) { r.ax += o.x; r.ay += o.y; }
			return r;
		}
		function stop() {
			if (d && d.btn) d.btn.classList.remove('dragging');
			svg.classList.add('hidden');
			lbl.classList.add('hidden');
			d = null;
		}
		function triple(k) {
			var now = Date.now(), l = (taps[k] || []).filter(function (t) { return now - t < 800; }).concat(now);
			taps[k] = l.length >= 3 ? [] : l;
			return l.length >= 3;
		}

		box.addEventListener('pointerdown', function (e) {
			var b = e.target.closest('button');
			if (!b || d || e.button !== 0) return;
			e.preventDefault();
			b.setPointerCapture(e.pointerId);
			var r = b.getBoundingClientRect();
			d = { id: e.pointerId, k: +b.dataset.k, btn: b, x0: e.clientX, y0: e.clientY, cx: r.left + r.width / 2, cy: r.top + r.height / 2, moving: false };
			b.classList.add('dragging');
			vibrate(10);
		});
		box.addEventListener('pointermove', function (e) {
			if (!d || e.pointerId !== d.id) return;
			if (!d.moving && Math.hypot(e.clientX - d.x0, e.clientY - d.y0) < 12) return;
			d.moving = true;
			var x = e.clientX, y = e.clientY, kind = kindOf(d.k), k = KIND[kind];
			var r = call(kind, 0, x, y), l = dragLabel(kind, r);
			if (l[0] && l[1] !== d.last) vibrate(8);
			d.last = l[1];
			var ax = r.ax != null ? r.ax : x, ay = r.ay != null ? r.ay : y;
			line.setAttribute('x1', d.cx); line.setAttribute('y1', d.cy); line.setAttribute('x2', x); line.setAttribute('y2', y);
			line.style.stroke = k.color; ring.style.stroke = l[0] ? k.color : '#777';
			ring.setAttribute('cx', ax); ring.setAttribute('cy', ay);
			svg.classList.remove('hidden');
			lbl.textContent = l[1];
			lbl.classList.toggle('none', !l[0]);
			lbl.style.left = Math.max(100, Math.min(ax, innerWidth - 100)) + 'px';
			lbl.style.top = Math.max(40, ay - 46) + 'px';
			lbl.classList.remove('hidden');
		});
		function end(e) {
			if (!d || e.pointerId !== d.id) return;
			var k = d.k, kind = kindOf(k), moving = d.moving;
			stop();
			if (e.type !== 'pointerup') { if (moving) call(kind, 2); return; }
			if (moving) {
				if (kind === 4) {
					var bs = blastSkill();
					if (call(4, 1, e.clientX, e.clientY).sent && bs) q(A.SKILL, bs[0], 0);
				} else call(kind, 1, e.clientX, e.clientY);
				soon();
				return;
			}
			if (k === 3 && !st.citem && triple(3)) {
				if (!blastSkill()) { cfg.blast = false; hint("You don't know Blast"); }
				else { cfg.blast = !cfg.blast; hint(cfg.blast ? '💥 Blast button: click to cast on your target, drag onto someone. Triple-click for Attack' : '⚔️ Attack button. Triple-click for Blast'); }
				store('blast', cfg.blast); renderActs(); return;
			}
			if (k === 2 && triple(2)) {
				cfg.pent = !cfg.pent; store('pent', cfg.pent); renderActs();
				hint(cfg.pent ? '⭐ Pent button: click to go to the nearest unlit pentagram, drag to use. Triple-click for Use' : '✋ Use button. Triple-click for Pent');
				return;
			}
			if (k === 2 && cfg.pent) { pentNext(); return; }
			if (kind === 4) {
				var b = blastSkill();
				if ((!st.target_nr && !st.attack_nr) || !b) { hint('Select someone first (🎯), or drag Blast onto them'); return; }
				q(A.SKILL, b[0], 2);
				return;
			}
			if (k === 1) { targetNext(); return; }
			hint('Drag ' + KIND[k].name + ' onto ' + (k === 2 ? 'an item (or the ground, to drop what you hold)' : 'someone on the map'));
		}
		box.addEventListener('pointerup', end);
		box.addEventListener('pointercancel', end);
		box.addEventListener('contextmenu', function (e) { e.preventDefault(); });
	}

	function targetNext() {
		var o = cjson('ui_target_next');
		if (!o) return;
		if (!o.count) { hint('No enemies in sight'); return; }
		var name = o.name || 'enemy';
		hint(o.count > 1 ? '🎯 ' + name + ' (' + o.rank + ' of ' + o.count + ', click for the next)' : '🎯 ' + name);
		soon();
	}
	function pentNext() {
		var o = cjson('ui_pent_next');
		if (!o) return;
		if (!o.unlit) { hint(o.lit ? 'Every pentagram in sight is lit' : 'No pentagram in sight'); return; }
		if (o.skip) hint('Trying the next nearest pentagram');
		soon();
	}

	/* ---------------- the map: long press menu on touch (called from mobile_ui.c) ---------------- */
	M.tlgMapMenu = function (x, y, gx, gy, info) {
		var done = false, o = cvOff();
		x += o.x; y += o.y;	// the map's points -> the page's
		var lock = function (right, mods) { return function () { done = true; q(A.MAPLOCK, gx, gy, (right << 8) | mods); }; };
		var items = [], title = '';
		if (info.ch && !info.ch.self) {
			title = info.ch.name || 'Someone';
			items.push(st && st.citem ? { icon: '🎁', label: 'Give what you hold', act: lock(0, CTRL) } : { icon: '⚔️', label: 'Attack', act: lock(0, CTRL), danger: true });
			items.push({ icon: '👁️', label: 'Look', act: lock(1, CTRL) });
			items.push({ icon: info.ch.selected ? '🚫' : '🎯', label: info.ch.selected ? 'Clear spell target' : 'Make spell target', act: lock(0, ALT) });
		} else if (info.ch) items.push({ icon: '👁️', label: 'Look at yourself', act: lock(1, CTRL) });
		if (info.item) {
			if (!title) title = 'Item';
			items.push({ icon: info.item.usable ? '⚙️' : info.holding ? '🔄' : '✋', label: info.item.usable ? 'Use' : (info.holding ? 'Pick up (swap)' : 'Pick up'), act: lock(0, SHIFT) });
			var spr = info.item.sprite;
			items.push({ icon: '🔍', label: 'Look at item', act: function () { lookItem(spr, null, lock(1, SHIFT)); } });
		} else if (info.holding && info.tile) items.push({ icon: '⬇️', label: 'Drop here', act: lock(0, SHIFT) });
		if (info.tile) {
			items.push({ icon: '🚶', label: 'Walk here', act: lock(0, 0) });
			items.push({ icon: '⤵️', label: 'Face this way', act: lock(1, 0) });
		}
		menu(x, y, title, items, function () { if (!done) q(A.MAPLOCK, 0, 0, -1); });
	};

	/* ---------------- docked minimap (bottom left) ----------------
	 * Dragging it looks around (mobile_ui.c ui_minimap_view / ui_map_pan): mmPan is how far its
	 * middle is from you, in tiles across and down. It goes back to you when you move, or with ◎. */
	var mmPan = [0, 0];
	function drawMinimap(canvas, size) {
		if (!M._ui_minimap) return;
		var p = M._ui_minimap_view ? M._ui_minimap_view(size) : M._ui_minimap(size);
		if (!p) return;
		var w = M.HEAP32[p >> 2], h = M.HEAP32[(p >> 2) + 1];
		if (w <= 0 || h <= 0) return;
		if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
		canvas.getContext('2d').putImageData(new ImageData(new Uint8ClampedArray(M.HEAPU8.buffer, p + 8, w * h * 4).slice(), w, h), 0, 0);
		var pan = M._ui_map_pan ? [M._ui_map_pan(2, 0, 0), M._ui_map_pan(3, 0, 0)] : [0, 0];
		if (pan[0] !== mmPan[0] || pan[1] !== mmPan[1] || size !== mmPan.size) {
			mmPan = pan;
			mmPan.size = size;
			var me = $('.minimap .me');
			me.style.left = (50 - pan[0] * 100 / size) + '%';
			me.style.top = (50 - pan[1] * 100 / size) + '%';
			$('.minimap [data-z="0"]').classList.toggle('hidden', !pan[0] && !pan[1]);
			renderTrack();
		}
	}
	function panMinimap(col, row) {
		if (!M._ui_map_pan) return;
		if (!col && !row) M._ui_map_pan(0, 0, 0); else M._ui_map_pan(1, col, row);
		drawMinimap($('.minimap canvas'), dockSize);
	}
	var DOCK_SIZES = [48, 64, 96, 128, 160, 224, 320, 448];
	function step(list, v, d) { var i = list.indexOf(v); if (i < 0) i = 2; return list[Math.max(0, Math.min(list.length - 1, i + d))]; }
	function buildMinimap() {
		var mm = $('.minimap'), drag = null;
		mm.addEventListener('click', function (e) {
			var z = e.target.closest('[data-z]');
			if (z && +z.dataset.z === 0) panMinimap(0, 0);
			else if (z) { dockSize = step(DOCK_SIZES, dockSize, +z.dataset.z); store('dockSize', dockSize); drawMinimap($('.minimap canvas'), dockSize); renderTrack(); }
		});
		// drag (a finger or the mouse) to look around
		mm.addEventListener('pointerdown', function (e) {
			if (e.button || e.target.closest('button, .fr-move, .fr-size')) return;	// not its buttons, nor its move / resize grips
			drag = { id: e.pointerId, x: e.clientX, y: e.clientY, from: mmPan.slice(), moved: false };
			mm.setPointerCapture(e.pointerId);
		});
		mm.addEventListener('pointermove', function (e) {
			if (!drag || e.pointerId !== drag.id) return;
			var dx = e.clientX - drag.x, dy = e.clientY - drag.y, t = mm.clientWidth / dockSize;
			if (!drag.moved && Math.abs(dx) + Math.abs(dy) < 4) return;
			drag.moved = true;
			var col = drag.from[0] - Math.round(dx / t), row = drag.from[1] - Math.round(dy / t);
			if (col !== mmPan[0] || row !== mmPan[1]) panMinimap(col, row);
		});
		var end = function (e) { if (drag && e.pointerId === drag.id) drag = null; };
		mm.addEventListener('pointerup', end);
		mm.addEventListener('pointercancel', end);
	}


	/* ---------------- docked backpack and gear (top left, wide windows) ----------------
	 * As on an iPad held sideways (WideHUD): the backpack (three rows, the rest a scroll
	 * away) and the gear in steps down the map's top left edge, each foldable. */
	var GEAR_ROWS = [[0, 1, 2, 3, 4, 6, 9], [8, 7, 11, 10], [5, 12]];	// head, neck, body, arms, belt, feet, cloak; hands, rings; charms
	function slotLabel(n) { for (var i = 0; i < SLOTS.length; i++) if (SLOTS[i][0] === n) return SLOTS[i][1]; return ''; }

	function buildDock() {
		var d = $('.dock');
		pressable(d, '[data-slot]', function (kind, ds) { slotPress(kind, ds.slot, +ds.i); });
		d.addEventListener('click', function (e) {
			var b = e.target.closest('[data-d]');
			if (!b) return;
			switch (b.dataset.d) {
			case 'pack': cfg.packFolded = !cfg.packFolded; store('packFolded', cfg.packFolded); renderDock(); layoutSoon(); break;
			case 'gear': cfg.gearFolded = !cfg.gearFolded; store('gearFolded', cfg.gearFolded); renderDock(); layoutSoon(); break;
			case 'sort': sayAloud('/sort'); break;
			case 'swap': q(A.GEARSWAP); break;
			case 'guide': openSheet('guide'); break;
			case 'casino': openSheet('casino'); break;
			case 'trash': confirmTrash(); break;
			case 'take': goldTakeMenu(b); break;
			case 'bank': q(A.BANK, BA.DEPOT, 0); break;
			}
		});
	}

	function dockBtn(label, d, o) {
		o = o || {};
		return '<button class="db' + (o.on ? ' on' : '') + (o.danger ? ' danger' : '') + '" data-d="' + d + '"' + (o.title ? ' title="' + esc(o.title) + '"' : '') + '>' + label + '</button>';
	}

	function renderDock() {
		if (!wide || !st) return;
		var pf = cfg.packFolded, gf = cfg.gearFolded;
		var h = '<header>' + dockBtn('🎒 Backpack' + (pf ? ' ▸' : ''), 'pack', { on: !pf, title: pf ? 'Show the backpack' : 'Fold the backpack away' }) +
			'<span class="grow"></span>' + goldLine() + (casinoShown() ? dockBtn('🎟️ ' + num(st.casino.tokens), 'casino', { on: isOpen('casino'), title: 'Casino tokens: open the Casino' }) : '') +
			(st.citem ? dockBtn('🗑️', 'trash', { danger: true, title: 'Destroy the item in your hand' }) : '') +
			dockBtn('↕ Sort', 'sort', { title: 'Sort the backpack' }) + dockBtn('💰 Take', 'take', { title: 'Take gold in hand' }) +
			(st.bank ? dockBtn('🏦', 'bank', { title: 'Bank: your characters\' depots and accounts (when you\'re in a bank)' }) : '') + '</header>';
		if (!pf) h += '<div class="dinv">' + st.inv.map(function (it, i) { return tile(it[0], { what: 'inv', i: i, stack: it[1], locked: it[2] }); }).join('') + '</div>';
		var pack = $('.dock .pack .in'), sc = pack.querySelector('.dinv'), top = sc ? sc.scrollTop : 0;
		setHTML(pack, h);
		sc = pack.querySelector('.dinv');
		if (sc && sc.scrollTop !== top) sc.scrollTop = top;

		var g = '<header>' + dockBtn('🛡️ Gear' + (gf ? ' ▸' : ''), 'gear', { on: !gf, title: gf ? 'Show the gear' : 'Fold the gear away' }) +
			'<span class="grow"></span>' + dockBtn('⇄ Swap', 'swap', { title: 'Swap to your other gear set (Ctrl+` or Insert)' }) +
			dockBtn('📖 Guide', 'guide', { on: isOpen('guide'), title: 'Gear Guide: what each weapon, armor, belt, ring and tarot card needs and gives' }) + '</header>';
		if (!gf) g += GEAR_ROWS.map(function (row) {
			return '<div class="grow-row">' + row.map(function (n) {
				var it = st.worn[n] || [0, 0, 0], lbl = slotLabel(n);
				return tile(it[0], { what: 'worn', i: n, label: lbl, stack: it[1], blocked: st.citem && it[2], title: lbl });
			}).join('') + '</div>';
		}).join('');
		setHTML($('.dock .gearbox .in'), g);
	}


	/* ---------------- the gear guide: the server's list commands as tables ----------------
	 * #weapon, #armor, #belt, #ring, #tarot (svr_do.c); the reply is read quietly, kept
	 * between visits, and requirements you meet (base values, as the server checks) are green. */
	var GUIDE_CATS = (function () {
		var w = [['claw', 'Claw', ['Hand to Hand']], ['dagger', 'Dagger', ['Dagger']], ['staff', 'Staff', ['Staff']],
			['spear', 'Spear', ['Dagger', 'Staff']], ['shield', 'Shield', ['Shield']], ['sword', 'Sword', ['Sword']],
			['dualsword', 'Dual Sword', ['Dual Wield']], ['axe', 'Axe', ['Axe']],
			['twohander', 'Two-Hander', ['Two-Handed']], ['greataxe', 'Greataxe', ['Axe', 'Two-Handed']]];
		return [
			{ name: 'Weapons', topics: w.map(function (x) { return { cmd: '/weapon ' + x[0], label: x[1], skills: x[2] }; }) },
			{ name: 'Armor', topics: [{ cmd: '/armor', label: 'Armor', skills: [] }] },
			{ name: 'Belts', topics: [{ cmd: '/belt', label: 'Belts', skills: [] }] },
			{ name: 'Rings', topics: ['Diamond', 'Sapphire', 'Ruby', 'Amethyst', 'Topaz', 'Emerald', 'Spinel', 'Citrine', 'Opal',
				'Aquamarine', 'Beryl', 'Zircon', 'Sphalerite'].map(function (r) { return { cmd: '/ring ' + r.toLowerCase(), label: r, skills: [] }; }) },
			{ name: 'Tarot', topics: ['Fool · Magician', 'Priestess · Empress', 'Emperor · Hierophant', 'Lovers · Chariot', 'Strength · Hermit',
				'Wheel · Justice', 'Hanged Man · Death', 'Temperance · Devil', 'Tower · Star', 'Moon · Sun',
				'Judgement · World'].map(function (t, i) { return { cmd: '/tarot ' + (i * 2), label: t, skills: [] }; }) }
		];
	})();
	var guide = { cat: 0, pick: {}, pages: load('guide', {}), busy: null, ask: null, read: null, fresh: {}, want: null, timer: 0 };

	function guideTopic() {
		var list = GUIDE_CATS[guide.cat].topics;
		return list.filter(function (t) { return t.cmd === guide.pick[guide.cat]; })[0] || list[0];
	}

	// ask the server for a page, once a visit (or again with force); one at a time
	function loadGuide(cmd, force) {
		if (guide.fresh[cmd] && !force) return;
		if (guide.read || (guide.ask && Date.now() - guide.ask.at < 3000)) { guide.want = cmd; return; }
		guide.want = null;
		guide.fresh[cmd] = 1;
		guide.ask = { cmd: cmd, at: Date.now() };
		guide.busy = cmd;
		sayAloud(cmd);
		clearTimeout(guide.timer);
		guide.timer = setTimeout(function () {
			if (guide.busy !== cmd || guide.read) return;
			guide.busy = null; guide.ask = null; delete guide.fresh[cmd];
			if (!guide.pages[cmd]) hint('No answer from the server; try again');
			nextGuide(); renderAll();
		}, 3500);
		renderAll();
	}

	// the reply starts "Now listing ..." (a tarot page with a card's name) and comes in one go
	function readGuide(added) {
		var now = Date.now();
		added.forEach(function (l) {
			if (l.kind || l.chan || quiet[l.id]) return;	// someone talking is never part of the reply (as the apps)
			var t = l.text.trim();
			if (guide.read) {
				guide.read.lines.push([l.font, l.text]); guide.read.last = now; quiet[l.id] = 1; l.chan = null;
			} else if (guide.ask && now - guide.ask.at < 3000) {
				if (t.indexOf('Now listing') === 0 || (guide.ask.cmd.indexOf('/tarot') === 0 && /:$/.test(t))) {
					guide.read = { cmd: guide.ask.cmd, last: now, lines: [[l.font, l.text]] }; guide.ask = null; quiet[l.id] = 1; l.chan = null;
				} else if (t.indexOf("Oops, you're a bit too fast") === 0) {
					delete guide.fresh[guide.ask.cmd]; guide.ask = null; guide.busy = null; nextGuide();
				}
			}
		});
	}
	function finishGuide() {
		var r = guide.read;
		if (!r || Date.now() - r.last < 400) return;
		guide.read = null; guide.busy = null;
		var lines = r.lines;
		while (lines.length && !lines[lines.length - 1][1].trim()) lines.pop();
		guide.pages[r.cmd] = lines;
		store('guide', guide.pages);
		nextGuide();
		renderAll();
	}
	function nextGuide() {
		var w = guide.want;
		if (!w) return;
		guide.want = null;
		setTimeout(function () { loadGuide(w); }, 300);
	}

	// a reply in blocks: tables (lines with |), headings ("...:") and text, joining the lines the game wrapped
	function guideBlocks(lines) {
		var out = [], table = [], para = null;
		function isLine(t) { return t && /^[-+]+$/.test(t); }
		function flushPara() { if (para) out.push({ font: para.font, text: para.text }); para = null; }
		function flushTable() { if (table.length) out.push({ table: guideTable(table) }); table = []; }
		lines.forEach(function (l) {
			var font = l[0], raw = l[1], t = raw.trim();
			if (raw.indexOf('|') >= 0 || (table.length && isLine(t))) { flushPara(); table.push(raw); return; }
			flushTable();
			if (!t) { flushPara(); return; }
			if (t.indexOf('Now listing') === 0) return;
			if (/:$/.test(t) && t[0] !== '*') { flushPara(); out.push({ font: font, text: t.slice(0, -1), head: true }); return; }
			if (para && para.font === font && t[0] !== '*' && para.last >= 38) { para.text += ' ' + t; para.last = raw.length; return; }
			flushPara();
			para = { font: font, text: t, last: raw.length };
		});
		flushPara(); flushTable();
		return out;
	}

	// header rows above a ---+--- line, data rows below (more lines split sections)
	function guideTable(lines) {
		function cells(l) { return l.split('|'); }
		function isLine(l) { var t = l.trim(); return t && /^[-+]+$/.test(t); }
		var header = [], i = 0, rows = [];
		while (i < lines.length && !isLine(lines[i])) header.push(lines[i++]);
		if (i === lines.length) { header = []; i = 0; }
		lines.slice(i).forEach(function (l) { rows.push(isLine(l) ? null : cells(l)); });
		if (rows.length && !rows[0]) rows.shift();
		var raw = header.length ? cells(header[header.length - 1]) : [];
		var names = raw.map(function (c) { return c.trim(); });
		var n = Math.max(raw.length, Math.max.apply(null, [0].concat(rows.filter(Boolean).map(function (r) { return r.length; }))));
		var widths = [], starts = [], at = 0;
		for (var c = 0; c < n; c++) {
			var w = (raw[c] || '').length;
			rows.forEach(function (r) { if (r && r[c] != null) w = Math.max(w, r[c].length); });
			widths.push(w); starts.push(at); at += w + 1;
		}
		var groups = [], req = {};
		header.slice(0, -1).forEach(function (h) {
			var row = [], pos = 0;
			cells(h).forEach(function (cell) {
				var s0 = pos, e0 = pos + cell.length, cols = [];
				starts.forEach(function (st0, k) { if (st0 >= s0 && st0 < e0) cols.push(k); });
				if (cols.length) row.push({ text: cell.trim().replace(/:/g, ''), a: cols[0], b: cols[cols.length - 1] + 1 });
				pos = e0 + 1;
			});
			groups.push(row);
			row.forEach(function (g) { if (/^(Requ|Need)/.test(g.text)) for (var k = g.a; k < g.b; k++) req[k] = 1; });
		});
		return { groups: groups, names: names, raw: raw, rows: rows, req: req, n: n };
	}

	var RANKS = ['Pvt', 'PFC', 'LCp', 'Cpl', 'Sgt', 'SSg', 'MSg', '1Sg', 'SgM', '2Lieu', '1Lieu', 'Captn',
		'Major', 'LtCol', 'Colnl', 'BrGen', 'MaGen', 'LtGen', 'Genrl', 'FDMAR', 'KNIGT', 'BARON', 'EARL', 'MARQS', 'WARLD'];
	var RANK_NAMES = ['Private', 'Private First Class', 'Lance Corporal', 'Corporal', 'Sergeant', 'Staff Sergeant',
		'Master Sergeant', 'First Sergeant', 'Sergeant Major', 'Second Lieutenant', 'First Lieutenant',
		'Captain', 'Major', 'Lieutenant Colonel', 'Colonel', 'Brigadier General', 'Major General',
		'Lieutenant General', 'General', 'Field Marshal', 'Knight of Astonia', 'Baron of Astonia',
		'Earl of Astonia', 'Marquess of Astonia', 'Warlord of Astonia'];
	var ATTR_KEYS = { BR: 'Braveness', WI: 'Willpower', IN: 'Intuition', AG: 'Agility', ST: 'Strength' };
	function attrBase(key) {
		var name = ATTR_KEYS[key.slice(0, 2).toUpperCase()];
		var a = name && st.attr.filter(function (x) { return x[0] === name; })[0];
		return a ? a[2] : null;
	}
	// whether you meet a requirement cell: null when there is nothing to check
	function guideMeets(tb, topic, cell, c) {
		var name = tb.names[c] || '', t = cell.trim();
		if (!t) return null;
		if (/^Rank/.test(name)) {
			var need = -1, have = RANK_NAMES.indexOf(st.rank);
			RANKS.forEach(function (r, k) { if (r.toLowerCase() === t.toLowerCase()) need = k; });
			return need < 0 || have < 0 ? null : have >= need;
		}
		if (/^Sk/.test(name)) {
			var v = parseInt(t, 10);
			if (isNaN(v) || !topic.skills.length) return null;
			return topic.skills.every(function (sk) { var s0 = st.skills.filter(function (x) { return x[1] === sk; })[0]; return (s0 ? s0[3] : 0) >= v; });
		}
		if (name.indexOf('/') >= 0) {
			// each number sits under its attribute's letters: "AGL/STR" over "  12  12"
			var padded = tb.raw[c] || name, ranges = [], pos = 0;
			name.split('/').forEach(function (k) {
				var a = padded.indexOf(k, pos);
				if (a >= 0) { ranges.push([k, a, a + k.length]); pos = a + k.length; }
			});
			var ok = null, re = /-?\d+/g, m;
			while ((m = re.exec(cell))) {
				var s1 = m.index, e1 = s1 + m[0].length, best = null;
				ranges.forEach(function (r) { if (r[1] < e1 && s1 < r[2]) best = best || r; });
				if (!best) ranges.forEach(function (r) { if (!best || Math.abs(r[1] - s1) < Math.abs(best[1] - s1)) best = r; });
				var hv = best ? attrBase(best[0]) : null;
				if (hv == null) continue;
				ok = (ok == null ? true : ok) && hv >= +m[0];
			}
			return ok;
		}
		var n = parseInt(t, 10), hb = attrBase(name);
		return isNaN(n) || hb == null || String(n) !== t ? null : hb >= n;
	}

	function guideTableHTML(tb, topic) {
		var h = '<div class="gtable"><table>';
		tb.groups.forEach(function (row) {
			h += '<tr class="grp">';
			var c = 0;
			row.forEach(function (g) {
				if (g.a > c) h += '<td colspan="' + (g.a - c) + '"></td>';
				var cls = g.a === 0 ? 'first' : tb.req[g.a] ? 'req' : 'gives';
				h += '<td colspan="' + (g.b - g.a) + '" class="' + cls + '">' + esc(g.text) + '</td>';
				c = g.b;
			});
			h += '</tr>';
		});
		function keep(c) { var nm = tb.names[c] || ''; return nm.indexOf('/') >= 0 || nm.indexOf(',') >= 0; }
		if (tb.names.length) h += '<tr class="names">' + tb.names.map(function (nm, c) { return '<th' + (keep(c) ? ' class="pre"' : '') + '>' + esc(keep(c) ? tb.raw[c] : nm) + '</th>'; }).join('') + '</tr>';
		tb.rows.forEach(function (row, r) {
			if (!row) { h += '<tr class="sep"><td colspan="' + tb.n + '"></td></tr>'; return; }
			var any = false, met = true;
			var cellsH = row.map(function (cell, c) {
				var ok = tb.req[c] && c > 0 ? guideMeets(tb, topic, cell, c) : null;
				if (ok != null) { any = true; if (!ok) met = false; }
				return '<td class="' + (c === 0 ? 'first ' : '') + (keep(c) ? 'pre ' : '') + (ok === true ? 'good' : ok === false ? 'bad' : '') + '">' + esc(keep(c) ? cell : cell.trim()) + '</td>';
			}).join('');
			h += '<tr class="' + (any && met ? 'met' : r % 2 ? '' : 'odd') + '">' + cellsH + '</tr>';
		});
		return h + '</table></div>';
	}

	function guideHTML() {
		var topic = guideTopic(), cat = GUIDE_CATS[guide.cat];
		var h = '<div class="row">' + (wide ? '' : btn('‹ Bag', 'gbag')) + '<span class="grow"></span>' +
			(guide.busy ? '<span class="dim small">Asking the server…</span>' : '') +
			btn('↻', 'gload', null, { dis: !!guide.busy, title: 'Ask the server again' }) + '</div>';
		h += '<div class="chips2">' + GUIDE_CATS.map(function (c, i) { return btn(c.name, 'gcat', i, { on: i === guide.cat }); }).join('') + '</div>';
		if (cat.topics.length > 1) h += '<div class="chips2 small">' + cat.topics.map(function (t, i) { return btn(esc(t.label), 'gtopic', i, { on: t.cmd === topic.cmd }); }).join('') + '</div>';
		var lines = guide.pages[topic.cmd];
		if (!lines) return h + '<p class="dim" style="text-align:center;padding-top:2.4rem">' + (guide.busy ? 'Asking the server…' : 'Nothing yet. Click ↻ to ask the server.') + '</p>';
		var blocks = guideBlocks(lines), tables = false;
		h += '<div class="guide">' + blocks.map(function (b) {
			if (b.table) { tables = true; return guideTableHTML(b.table, topic); }
			return b.head ? '<h4>' + esc(b.text) + '</h4>' : '<p style="color:' + (COLORS[b.font] || COLORS[1]) + '">' + esc(b.text) + '</p>';
		}).join('') + '</div>';
		if (tables) h += '<p class="dim small">Green: you meet it (base values, as the server checks). Red: not yet.</p>';
		return h;
	}

	/* ================================================================ the panels' contents */

	function buildSheet() {
		var body = $('.sheets');	// every open panel's body: one listener for them all
		wireGoldTake(body);	// the bag panel's gold and silver to take
		wireBank(body);

		// item slots everywhere: bag, gear, shop wares, depot, backpack beside a shop
		pressable(body, '[data-slot]', function (kind, d) { slotPress(kind, d.slot, +d.i); });

		// stat steppers: click one, Shift-click (or hold) ten
		pressable(body, '[data-up],[data-down]', function (kind, d) {
			var up = d.up != null, row = +(up ? d.up : d.down), n = kind === 'tap' ? 1 : 10;
			q(A.STAT, row, up ? 1 : -1, n);
		});
		// skill names: click to use; right click to describe & assign
		pressable(body, '[data-skill]', function (kind, d, x, y, e) {
			var i = +d.skill;
			if (kind === 'tap') { q(A.SKILL, i, 0); return; }
			if (mouseRight(e)) {	// as on the desktop: describe it (on a card) and copy it for the spell buttons
				hotkeyClip = d.name;
				lookAsked = { sprite: 0, source: { kind: 'skill', i: i, name: d.name }, title: d.name, at: Date.now() };
				q(A.SKILL, i, 1);
				hint('📋 ' + d.name + ' copied — right click a spell button to put it there');
				return;
			}
			menu(x, y, d.name, [
				{ icon: '✨', label: 'Use' + (st.target ? ' on ' + st.target : ''), act: function () { q(A.SKILL, i, 0); } },
				{ icon: '📖', label: 'Describe & put on a spell button', act: function () { q(A.SKILL, i, 1); startAssign(d.name); } }
			]);
		});

		body.addEventListener('click', function (e) {
			var x = e.target.closest('[data-close]');
			if (x) { closeSheet(x.dataset.close); return; }
			var b = e.target.closest('[data-a]');
			if (!b || b.disabled) return;
			var a = b.dataset.a, v = b.dataset.v != null ? +b.dataset.v : 0;
			switch (a) {
			case 'swap': q(A.GEARSWAP); break;
			case 'sort': sayAloud('/sort'); break;
			case 'trash': confirmTrash(); break;
			case 'guide': openSheet('guide'); break;
			case 'gbag': openSheet('bag'); break;
			case 'gload': loadGuide(guideTopic().cmd, true); break;
			case 'gcat': guide.cat = v; loadGuide(guideTopic().cmd); renderAll(); break;
			case 'gtopic': guide.pick[guide.cat] = GUIDE_CATS[guide.cat].topics[v].cmd; loadGuide(guideTopic().cmd); renderAll(); break;
			case 'update': q(A.UPDATE); break;
			case 'tree': q(A.TREE, st.tpts[0] > 0 || st.tpts[2] === 0 ? 1 : 2); break;
			case 'ttab': q(A.TREE, v); break;
			case 'bank': q(A.BANK, BA.DEPOT, v); break;
			case 'banksort': q(A.BANK, BA.SORT, v); hint('↕ Depot sorted, each page by itself'); break;
			case 'bankload': q(A.BANK, BA.REFRESH); break;
			case 'casino': openSheet('casino'); break;
			case 'cs': casino(v); break;
			case 'csstop':
				menu(null, null, 'Stop this game? Your ' + num(st.casino.cost) + ' tokens are lost.', [
					{ icon: '✋', label: 'Stop and lose them', danger: true, act: function () { casino(40); } },
					{ icon: '↩︎', label: 'Keep playing', act: function () {} }
				]);
				break;
			case 'tnode': treePick = [st.tree.which, v]; renderAll(); break;
			case 'talloc': q(A.TREEDO, v, TRA.ALLOCATE); break;
			case 'tdealloc':
				var tn = st.tree && st.tree.nodes[v];
				if (tn) menu(null, null, 'De-allocate ' + tn[3] + ' for 1000G?', [
					{ icon: '↺', label: 'De-allocate', danger: true, act: function () { q(A.TREEDO, v, TRA.DEALLOCATE); } },
					{ icon: '↩︎', label: 'Keep it', act: function () {} }
				]);
				break;
			case 'attr': q(A.ATTRINFO, v); hint('Description added to the chat'); break;
			case 'htab': heroTab = v; if (v === 1) q(A.META); if (v === 2) q(A.QUESTS); if (v >= 3) q(A.POLES); renderAll(); break;
			case 'meta': openMeta = openMeta === v ? -1 : v; renderAll(); break;
			case 'quests': q(A.QUESTS); break;
			case 'qrec': qrec = !qrec; store('questRecord', qrec); renderAll(); break;
			case 'qdone': qdone = !qdone; store('questShowDone', qdone); renderAll(); break;
			case 'qgiver': case 'qstep': case 'qitem': if (quests.list[v]) recordQuest(quests.list[v], a.slice(1)); renderAll(); break;
			case 'qundo': if (quests.list[v]) undoMark(quests.list[v]); renderAll(); break;
			case 'qtrack': if (quests.list[v]) trackTap(qkeyOf(quests.list[v])); renderAll(); break;
			// the Poles and Shrines tabs (v: index into the tab's list)
			case 'poles': q(A.POLES, 1); break;
			case 'preached': showReached = !showReached; store('showReached', showReached); renderAll(); break;
			case 'pstep': case 'phere': if (spotList()[v]) recordQuest(spotList()[v].target, a === 'pstep' ? 'step' : 'item'); renderAll(); break;
			case 'pundo': if (spotList()[v]) undoMark(spotList()[v].target); renderAll(); break;
			case 'ptrack': if (spotList()[v]) trackTap(qkeyOf(spotList()[v].target)); renderAll(); break;
			case 'speed': q(A.BUTTON, v); break;
			case 'tog': q(A.BUTTON, v); break;
			case 'mm': cfg.minimap = !cfg.minimap; store('minimap', cfg.minimap); renderAll(); break;
			case 'gamefr': cfg.gameFrame = !cfg.gameFrame; store('gameFrame', cfg.gameFrame); layout(); renderAll();
				if (cfg.gameFrame) { raise($('.gamefr')); hint('Drag the map\'s dots (top left) to move it, its bottom left corner to resize it'); } break;
			case 'resetfr': geo = {}; store('frames', geo); $$('[data-fr]').forEach(function (f) { f.style.margin = ''; applyFrame(f); }); renderAll(); hint('Every panel is back in its place'); break;
			case 'dock': cfg.dock = !cfg.dock; store('dock', cfg.dock); layout(); renderAll(); break;
			case 'key': q(A.KEY, v); break;
			case 'full': fullscreen(); break;
			case 'classic': if (confirm('Switch to the classic desktop layout? (Reload the page to come back.)')) classic(); break;
			case 'exit': q(A.BUTTON, 11); hint('Leaving outside a tavern costs health. Click Exit again to leave anyway.'); break;
			case 'note': q(A.NOTE, v); break;
			case 'notetells': cfg.notifyTells = !cfg.notifyTells; store('notifyTells', cfg.notifyTells); askNotes(); renderAll(); break;
			case 'autogroup': cfg.autoGroup = !cfg.autoGroup; store('autoGroup', cfg.autoGroup);
				hint(cfg.autoGroup ? 'Group invites are accepted right away' : 'Group invites: a red dot on the Group tab'); renderAll(); break;
			case 'bgtoggle': bgToggle(); break;
			case 'bglearn': try { M.ccall('ui_buffgear_learn', null, [], []); } catch (e2) {} soon(); break;
			case 'bgforget': bgForget(); break;
			case 'dpage': q(A.DEPOTPAGE, v); break;
			case 'sell': q(A.SHOP, 0, 0); break;
			case 'pick':
				if (!picking() && st.citem) { hint('Put away what you hold first'); break; }
				pickOn = !picking(); picks = {}; renderAll(); break;
			case 'bulksell':
				var bits = [0, 0];	// one bit a slot: 0-29 and 30-59
				picked().forEach(function (i) { bits[i < 30 ? 0 : 1] |= 1 << (i % 30); });
				if (bits[0] || bits[1]) q(A.BULKSELL, bits[0], bits[1]);
				pickOn = false; picks = {}; soon(); renderAll(); break;
			case 'bulkstop': q(A.BULKSELL, 0, 0); break;
			case 'smith': q(A.SMITH, v, SMA.PUT); break;
			case 'smithhelp': cfg.smithHelp = !cfg.smithHelp; store('smithHelp', cfg.smithHelp); renderAll(); break;
			case 'wps': if (b.dataset.known === '1') q(A.WPS, v, 0); else hint('Find and use this waypoint in the world first'); break;
			case 'wpsinfo': e.stopPropagation(); q(A.WPS, v, 1); break;
			case 'medit': editMacro = editMacro === v ? -1 : v; renderAll(); break;
			case 'mwho': cfg.macros[editMacro].who = v; saveMacros(); renderAll(); break;
			case 'mup': swap(cfg.macros[editMacro].skills, v, v - 1); break;
			case 'mdown': swap(cfg.macros[editMacro].skills, v, v + 1); break;
			case 'mdel': cfg.macros[editMacro].skills.splice(v, 1); saveMacros(); renderAll(); break;
			case 'madd': cfg.macros[editMacro].skills.push(v); saveMacros(); renderAll(); break;
			case 'munsel': cfg.macros[editMacro].unselect = !cfg.macros[editMacro].unselect; saveMacros(); renderAll(); break;
			case 'mreset': cfg.macros[editMacro] = JSON.parse(JSON.stringify(MACRO_DEFAULTS[editMacro])); saveMacros(); renderAll(); break;
			}
		});
		function swap(list, i, j) { if (j < 0 || j >= list.length) return; var t = list[i]; list[i] = list[j]; list[j] = t; saveMacros(); renderAll(); }

		body.addEventListener('input', function (e) {
			var t = e.target;
			if (t.dataset.in === 'volume') { cfg.volume = +t.value; store('volume', cfg.volume); setVolume(); t.nextElementSibling.textContent = cfg.volume + '%'; }
			if (t.dataset.in === 'ui') { cfg.ui = +t.value / 100; store('ui', cfg.ui); applyScale(); t.nextElementSibling.textContent = t.value + '%'; }
			if (t.dataset.in === 'chatfont') { cfg.chatFont = +t.value / 10; store('chatFont', cfg.chatFont); applyScale(); t.nextElementSibling.textContent = t.value * 10 + '%'; }
		});
		// a slider held down: the panel waits (renderSheet), else the input under the
		// pointer would be replaced mid-drag and the browser keeps dragging the old one
		body.addEventListener('pointerdown', function (e) {
			if (e.target.type !== 'range') return;
			sliding = true;
		});
		function slid() { if (sliding) { sliding = false; setTimeout(renderAll, 0); } }
		['pointerup', 'pointercancel', 'lostpointercapture'].forEach(function (ev) { window.addEventListener(ev, slid, true); });
		body.addEventListener('change', function (e) {
			var t = e.target;
			if (t.type === 'range') t.blur();	// the panel updates again (it waits while a field has focus)
			if (t.dataset.in === 'mname' && editMacro >= 0) { cfg.macros[editMacro].name = t.value.slice(0, 24) || 'Macro'; saveMacros(); t.blur(); renderAll(); }
		});
	}

	function setVolume() { if (M._sound_set_volume) M._sound_set_volume(cfg.volume); }

	// The bulk sale (mobile_ui.c bulksell_start): the ✓ beside the shop's backpack, tick items, Sell. st.bulk is
	// [running, items done with, items to sell]
	var pickShop = '', pickOn = false, picks = {};	// the shop's name; ticking items; the ticked backpack slots, and the sprite each held then
	// Stronghold points too (the Tactician takes his wares back); the other points shops buy nothing
	function canBulk() { return !!st && !!st.shp && st.shp.kind === 1 && st.shp.cur <= 1; }
	function selling() { return !!st && !!st.shp && st.shp.kind === 1 && !!st.bulk && !!st.bulk[0]; }
	function picking() { return pickOn && canBulk() && !selling() && !st.citem; }
	// the ticked slots that still hold what was ticked
	function picked() { return Object.keys(picks).map(Number).filter(function (i) { return st.inv[i] && st.inv[i][0] === picks[i]; }); }
	function bulkBar() {
		if (selling()) return '<div class="row sellheld bulkbar"><span>Selling ' + Math.min(st.bulk[1] + 1, st.bulk[2]) + ' of ' + st.bulk[2] + '…</span><span class="grow"></span>' + btn('⏹ Stop', 'bulkstop') + '</div>';
		if (!picking()) return '';
		var n = picked().length;
		return '<div class="row sellheld bulkbar"><span' + (n ? '' : ' class="dim"') + '>' + n + ' selected</span><span class="grow"></span>' + btn('💰 Sell', 'bulksell', null, { pri: true, dis: !n }) + '</div>';
	}

	// one press on an item slot. kind: tap, alt (look), more (take in hand / use the held item on it)
	function slotPress(kind, what, i) {
		var holding = !!st.citem, sh = st.shp;
		if (what === 'inv') {
			var it = st.inv[i];
			if (!it) return;
			if (kind === 'alt') { if (it[0]) lookItem(it[0], { kind: 'inv', i: i }, function () { q(A.INV, i, IA.LOOK); }); return; }
			if (kind === 'more') { if (it[0]) q(A.INV, i, holding ? IA.USE : IA.TAKE); return; }
			if (holding) q(A.INV, i, IA.TAKE); else if (it[0]) q(A.INV, i, IA.USE);
		} else if (what === 'worn') {
			var w = st.worn[i];
			if (!w || (holding && w[2])) return;	// the held item can't go there
			if (kind === 'alt') { if (w[0]) lookItem(w[0], { kind: 'worn', i: i }, function () { q(A.WORN, i, IA.LOOK); }); return; }
			if (kind === 'more') { if (w[0]) q(A.WORN, i, holding ? IA.USE : IA.TAKE); return; }
			if (holding) q(A.WORN, i, IA.TAKE); else if (w[0]) q(A.WORN, i, IA.USE);
		} else if (what === 'ware' && sh) {
			var x = sh.items[i];
			if (!x || !x[0]) return;
			if (kind === 'alt') { lookItem(x[0], { kind: 'ware', i: i }, function () { q(A.SHOP, i, 1); }); return; }
			if (selling()) { hint('Selling: wait until it\'s done, or stop it'); return; }
			if (kind === 'more' && sh.kind === 1 && sh.cur === 0 && x[1] > 0 && !holding) { q(A.SHOP, i, 2); return; }
			if (sh.kind === 1 && holding) { hint('Sell or put away what you hold first'); return; }
			q(A.SHOP, i, 0);
		} else if (what === 'depot' && sh) {
			var dp = sh.items[i];
			if (!dp) return;
			if (kind === 'alt') { if (dp[0]) lookItem(dp[0], { kind: 'depot', i: i }, function () { q(A.DEPOT, i, 1); }); return; }
			if (dp[0] || holding) q(A.DEPOT, i, 0);
		} else if (what === 'smith' && sh && sh.slots) {
			var sm = sh.slots[i];
			if (!sm) return;
			if (kind === 'alt') { if (sm[0]) lookItem(sm[0], { kind: 'smith', i: i }, function () { q(A.SMITH, i, SMA.LOOK); }); return; }
			if (holding && i !== 3) q(A.SMITH, i, SMA.PUT);		// put down what you hold
			else if (sm[0]) q(A.SMITH, i, SMA.TAKEBACK);		// back into the backpack
		} else if (what === 'sinv' && sh) {
			var s = st.inv[i];
			if (!s || selling()) return;
			if (picking() && kind !== 'alt') {
				if (!s[0]) return;
				if (picks[i] === s[0]) delete picks[i]; else picks[i] = s[0];
				renderAll();
				return;
			}
			if (kind === 'alt') { if (s[0]) lookItem(s[0], { kind: 'sinv', i: i }, function () { q(A.INV, i, IA.LOOK); }); return; }
			if (kind === 'more') { if (s[0]) q(A.INV, i, holding ? IA.USE : IA.TAKE); return; }
			if (holding) q(A.INV, i, IA.TAKE);
			else if (!s[0]) return;
			else if (sh.kind === 4) q(A.SMITHPUT, i);	// onto the blacksmith's anvil
			else if (sh.kind === 3) q(A.QSHOP, i);	// straight into the depot
			else q(A.INV, i, IA.TAKE);		// in hand: the shop names its price
		}
	}

	function tile(spr, o) {
		o = o || {};
		var h = '<div class="slot' + (spr ? ' full' : '') + (o.locked ? ' locked' : '') + (o.blocked ? ' blocked' : '') + (o.picked ? ' picked' : '') + '" data-slot="' + o.what + '" data-i="' + o.i + '"' +
			(o.style ? ' style="' + o.style + '"' : '') + (o.title ? ' title="' + esc(o.title) + '"' : '') + '>';
		if (spr) {
			h += img(spr);
			if (o.flags & 1) h += img(4496, 'ov');
			if (o.flags & 2) h += img(4497, 'ov');
			if (o.flags & 4) h += img(6881, 'ov');
			if (o.cat && spr === 16971) h += img(6999 + o.cat, 'ov');
			if (spr === 6880 && o.cat) h += '<em class="tl">x' + o.cat + '</em>';
		} else if (o.label) h += '<span class="lbl">' + esc(o.label) + '</span>';
		if (o.stack > 1) h += '<em>' + o.stack + '</em>';
		if (o.price) h += '<i class="pr' + (o.dear ? ' dear' : '') + '">' + esc(o.price) + '</i>';
		return h + '</div>';
	}
	function sec(text, extra) { return '<div class="sec"><span>' + text + '</span>' + (extra || '') + '</div>'; }
	function btn(label, a, v, o) {
		o = o || {};
		return '<button class="m-btn' + (o.pri ? ' pri' : '') + (o.danger ? ' danger' : '') + (o.on ? ' on' : '') + '" data-a="' + a + '"' +
			(v != null ? ' data-v="' + v + '"' : '') + (o.dis ? ' disabled' : '') + (o.title ? ' title="' + esc(o.title) + '"' : '') + '>' + label + '</button>';
	}
	function gearGrid() {
		return '<div class="gear">' + SLOTS.map(function (s) {
			var it = st.worn[s[0]] || [0, 0, 0];
			return tile(it[0], { what: 'worn', i: s[0], label: s[1], stack: it[1], blocked: st.citem && it[2], title: s[1], style: 'grid-column:' + s[2] + ';grid-row:' + s[3] });
		}).join('') + '</div>';
	}
	// Take gold out of the purse into your hand: how much gold and silver (any of each: 134S is 1G 34S), then Take (mobile_ui.c
	// A_GOLD 3: the server hands over any amount up to what you have, and nothing while you hold something).
	// The fields keep what was typed; the bag panel waits while one has focus (renderSheet).
	var takeG = 0, takeS = 0;
	function takeAmount() { return takeG * 100 + takeS; }
	function canTake() { var v = takeAmount(); return !!st && v > 0 && v <= st.gold && !st.citem; }
	function goldTakeHTML() {
		return '<span class="gtake"><span class="dim">Take</span>' +
			'<input class="gtin" type="text" inputmode="numeric" maxlength="7" data-gt="g" placeholder="0" aria-label="Gold to take" value="' + (takeG || '') + '"><b>G</b>' +
			'<input class="gtin" type="text" inputmode="numeric" maxlength="9" data-gt="s" placeholder="0" aria-label="Silver to take" value="' + (takeS || '') + '"><b>S</b>' +
			'<button class="gtbtn" data-gt="take"' + (canTake() ? '' : ' disabled') + '>Take</button></span>';
	}
	// the fields' and the button's events, in the bag panel or the docked bag's popup
	function wireGoldTake(root, taken) {
		root.addEventListener('input', function (e) {
			var t = e.target, k = t.dataset && t.dataset.gt;
			if (k !== 'g' && k !== 's') return;
			var d = t.value.replace(/\D/g, '').slice(0, k === 's' ? 9 : 7);
			if (t.value !== d) t.value = d;
			if (k === 'g') takeG = +d || 0; else takeS = +d || 0;
			var b = t.closest('.gtake').querySelector('[data-gt="take"]');
			if (b) b.disabled = !canTake();
		});
		function take() {
			if (!canTake()) return;
			q(A.GOLD, 3, takeAmount());
			if (document.activeElement && root.contains(document.activeElement)) document.activeElement.blur();
			if (taken) taken();
		}
		root.addEventListener('keydown', function (e) {
			if (e.key !== 'Enter' || !e.target.dataset || !e.target.dataset.gt) return;
			e.preventDefault(); e.stopPropagation(); take();
		});
		// keep the field focused under a press on Take: the panel waits while it has focus, and
		// would otherwise be rebuilt between the press and the click, losing the click
		root.addEventListener('mousedown', function (e) { if (e.target.closest('[data-gt="take"]')) e.preventDefault(); });
		root.addEventListener('click', function (e) { if (e.target.closest('[data-gt="take"]')) take(); });
	}
	function goldTakeMenu(b) {
		closeMenu();
		var r = b.getBoundingClientRect();
		var bd = el('<div class="m-backdrop"></div>');
		var m = el('<div class="m-menu gtmenu"><h3>Take gold</h3>' + goldTakeHTML() + '</div>');
		bd.addEventListener('pointerdown', function (e) { if (e.target === bd) closeMenu(); });
		bd.addEventListener('contextmenu', function (e) { e.preventDefault(); });
		m.addEventListener('keydown', function (e) { if (e.key === 'Escape') { e.stopPropagation(); closeMenu(); } });
		wireGoldTake(m, closeMenu);
		bd.appendChild(m);
		document.body.appendChild(bd);
		var mr = m.getBoundingClientRect();
		m.style.left = Math.max(8, Math.min(r.right - mr.width, innerWidth - mr.width - 8)) + 'px';
		m.style.top = Math.max(8, Math.min(r.bottom + 6, innerHeight - mr.height - 8)) + 'px';
		var f = m.querySelector('[data-gt="g"]');
		if (f) f.focus();
	}
	function goldLine() { return '<span class="gold">💰 ' + num(Math.floor(st.gold / 100)) + 'G ' + (st.gold % 100) + 'S</span>'; }

	// The bank (mobile_ui.c bank_do, put_bank): your characters' depots and accounts. st.bank.ac is
	// [name, rank, exp, balance in silver (-1 not known), one way] each, you first; cur the one whose depot is open.
	var bankG = 0, bankS = 0, bankNote = -1;	// the amount typed; the last st.bank.note shown
	function coins(v) { return num(Math.floor(v / 100)) + 'G' + (v % 100 ? ' ' + v % 100 + 'S' : ''); }
	function bankAccount() { var b = st && st.bank; return b && b.ac[b.cur] || null; }
	// what each money button would move now, 0: nothing (disabled)
	function bankMoves(k) {
		var ac = bankAccount(), v = bankG * 100 + bankS;
		if (!ac || st.bank.busy || st.bank.go >= 0) return 0;
		switch (k) {
		case 'in': return v <= st.gold ? v : 0;
		case 'out': return ac[3] < 0 || v <= ac[3] ? v : 0;
		case 'allin': return st.gold;
		case 'allout': return Math.max(0, ac[3]);
		}
		return 0;
	}
	function bankHTML() {
		var b = st.bank, ac = bankAccount();
		if (!b) return '';
		var h = sec('Characters', btn('↻', 'bankload', null, { dis: !!b.load, title: 'Read the characters and balances again' }));
		h += '<div class="bkacs">' + b.ac.map(function (a, i) {
			return '<button class="m-btn' + (i === b.cur ? ' on' : '') + (i === b.go ? ' going' : '') + '" data-a="bank" data-v="' + i + '" title="' + esc(a[0] + (a[1] ? ' · ' + a[1] : '')) + '"><b>' + esc(a[0]) + (i ? '' : ' (you)') + '</b>' +
				'<small>' + (a[3] >= 0 ? '💰 ' + coins(a[3]) : b.load ? '…' : 'Balance not known') + '</small></button>';
		}).join('') + '</div>';
		if (!ac) return h;
		if (ac[4]) h += '<p class="bkwarn">⚠️ ' + esc(ac[0]) + ' is out of your season: what you put here can\'t be taken back.</p>';
		var mb = function (k, label) { return '<button class="m-btn" data-bk="' + k + '"' + (bankMoves(k) > 0 ? '' : ' disabled') + '>' + label + '</button>'; };
		h += '<div class="bkmoney"><div class="row"><div><small class="dim">' + esc(ac[0]) + '\'s account</small><b>' + (ac[3] >= 0 ? coins(ac[3]) : '…') + '</b></div><span class="grow"></span>' +
			'<div class="r"><small class="dim">With you</small><b>' + coins(st.gold) + '</b></div></div>' +
			'<div class="row gtake"><input class="gtin" type="text" inputmode="numeric" maxlength="7" data-bk="g" placeholder="0" aria-label="Gold to move" value="' + (bankG || '') + '"><b>G</b>' +
			'<input class="gtin" type="text" inputmode="numeric" maxlength="9" data-bk="s" placeholder="0" aria-label="Silver to move" value="' + (bankS || '') + '"><b>S</b></div>' +
			'<div class="bkbtns">' + mb('in', '⬇ Deposit') + mb('out', '⬆ Withdraw') + mb('allin', 'Deposit all') + mb('allout', 'Withdraw all') + '</div></div>';
		return h;
	}
	// The fields' and the money buttons' events. As with Take: the panel waits while a field has focus, so a press keeps
	// it focused until the click has landed.
	function wireBank(root) {
		function press(k) {
			var v = bankMoves(k), put = k === 'in' || k === 'allin';
			if (!(v > 0)) return;
			q(A.BANK, put ? BA.DEPOSIT : BA.WITHDRAW, st.bank.cur, v);
			bankG = bankS = 0;
			if (document.activeElement && root.contains(document.activeElement)) document.activeElement.blur();
			renderAll();
		}
		root.addEventListener('input', function (e) {
			var t = e.target, k = t.dataset && t.dataset.bk;
			if (k !== 'g' && k !== 's') return;
			var d = t.value.replace(/\D/g, '').slice(0, k === 's' ? 9 : 7);
			if (t.value !== d) t.value = d;
			if (k === 'g') bankG = +d || 0; else bankS = +d || 0;
			$$('.bkbtns [data-bk]').forEach(function (b) { b.disabled = !(bankMoves(b.dataset.bk) > 0); });
		});
		root.addEventListener('keydown', function (e) {
			if (e.key !== 'Enter' || !e.target.dataset || !/^[gs]$/.test(e.target.dataset.bk || '')) return;
			e.preventDefault(); e.stopPropagation(); e.target.blur(); renderAll();	// which way isn't said: the buttons do that
		});
		root.addEventListener('mousedown', function (e) { if (e.target.closest('.bkbtns')) e.preventDefault(); });
		root.addEventListener('click', function (e) { var b = e.target.closest('.bkbtns [data-bk]'); if (b && !b.disabled) press(b.dataset.bk); });
	}

	function bagHTML() {
		var h = '<div class="row wrap">' + goldLine() + '<span class="grow"></span>' + goldTakeHTML() + '</div>';
		if (casinoShown()) h += '<div class="row"><span class="gold">🎟️ ' + num(st.casino.tokens) + ' <span class="dim small">casino tokens</span></span><span class="grow"></span>' + btn('🎰 Casino', 'casino') + '</div>';
		if (st.bank) h += '<div class="row"><span class="dim small">Your characters\' depots and money</span><span class="grow"></span>' + btn('🏦 Bank', 'bank', 0, { title: 'Works when you\'re in a bank' }) + '</div>';
		h += sec('Equipment', btn('📖 Guide', 'guide', null, { title: 'Gear Guide: what each weapon, armor, belt, ring and tarot card needs and gives' }) +
			btn('⇄ Swap set', 'swap', null, { title: 'Swap to your other gear set (Ctrl+` or Insert)' })) + gearGrid();
		h += sec(st.citem ? 'Backpack — click a slot to put down what you hold' : 'Backpack — click to use · right click to look · Shift-click to take in hand',
			btn('↕ Sort', 'sort'));
		h += '<div class="inv">' + st.inv.map(function (it, i) { return tile(it[0], { what: 'inv', i: i, stack: it[1], locked: it[2] }); }).join('') + '</div>';
		if (st.citem) h += '<div class="row" style="margin-top:1rem">' + btn('🗑️ Destroy item in hand', 'trash', null, { danger: true }) + '</div>';
		return h;
	}

	function statRow(r, color, raisable, nameAttrs) {
		var canRaise = raisable && r.cost >= 0 && r.cost <= st.avail;
		return '<div class="stat">' + '<span class="nm" ' + nameAttrs + ' style="color:' + color + '">' + esc(r.name) +
			(r.greater > 0 ? ' <b class="gs" title="Greater scroll points">+' + r.greater + '</b>' : '') + '</span>' +
			(st.toggles[1] ? '<span class="base">' + r.base + '</span>' +	// and the most it can be raised to (gold once it's there)
				'<span class="max' + (r.max > 0 && r.base >= r.max ? ' top' : '') + '">' + (r.max > 0 ? '/' + r.max : '') + '</span>' : '') +
			'<span class="val' + (r.raised ? ' up' : '') + '">' + r.value + '</span>' +
			'<span class="cost">' + (raisable && r.cost >= 0 ? num(r.cost) : '') + '</span>' +
			'<button class="step" data-down="' + r.id + '"' + (r.raised ? '' : ' disabled') + ' title="Lower (Shift: ×10)">−</button>' +
			'<button class="step" data-up="' + r.id + '"' + (canRaise ? '' : ' disabled') + ' title="Raise (Shift: ×10)">+</button></div>';
	}

	// greater scrolls used, as the server counts them: attribute points of the 10 allowed,
	// skill points of one per skill known (mobile_ui.c ui_state "gscroll")
	function gscrollHTML() {
		var g = st.gscroll || [];
		if (!(g[0] > 0 || g[2] > 0)) return '';
		return '<p class="dim small">Greater scrolls (<b class="gs">+n</b> beside a name): ' + g[0] + ' of ' + g[1] + ' attribute · ' +
			g[2] + ' of ' + g[3] + ' skill</p>';
	}

	function heroHTML() {
		var h = '<div class="seg">' + ['Stats', 'Combat', 'Quests', 'Poles', 'Shrines'].map(function (n, i) { return btn(n, 'htab', i, { on: heroTab === i }); }).join('') + '</div>';
		if (heroTab === 1) return h + combatHTML();
		if (heroTab === 2) return h + questsHTML();
		if (heroTab >= 3) return h + spotsHTML(heroTab === 4);
		var changed = st.attr.some(function (a) { return a[4]; }) || st.skills.some(function (s) { return s[5]; });
		h += '<div class="row"><span>Points to spend: <b class="acc">' + num(st.avail) + '</b></span><span class="grow"></span>' + btn('Apply', 'update', null, { pri: true, dis: !changed }) + '</div>';
		h += '<div class="rank">' + (st.rank_spr ? img(st.rank_spr) : '') + '<div class="grow"><div class="row"><b>' + esc(st.rank) + '</b><span class="grow"></span><small class="dim">' +
			(st.rank_next > 0 ? num(st.rank_next) + ' exp to next rank' : 'Highest rank') + '</small></div>';
		if (st.rank_next > 0 && st.rank_to > st.rank_from)
			h += '<div class="xp"><i style="width:' + (100 * Math.max(0, Math.min(1, (st.exp - st.rank_from) / (st.rank_to - st.rank_from)))).toFixed(1) + '%"></i></div>';
		h += '</div></div>';
		if (st.pents[0] && st.pents[1] > 0) h += '<p class="dim">⭐ Pents: ' + (st.pents[2] >= 0 ? st.pents[2] + ' of ' + st.pents[1] + ' lit' : 'next solve at ' + st.pents[1]) + '</p>';
		h += '<div class="row dim small"><span>⚔️ Weapon ' + st.weapon + ' · 🛡️ Armor ' + st.armor + ' · ✦ Exp ' + num(st.exp) + '</span><span class="grow"></span>' +
			(st.tpts[1] > 0 || st.tpts[3] > 0 ? btn(st.tpts[0] > 0 || st.tpts[2] > 0 ? 'Skill tree •' : 'Skill tree', 'tree', null, { title: 'Points to spend: a dot' }) : '') + '</div>';
		h += sec('Attributes — click a name for details · Shift-click +/− for ×10');
		if (st.toggles[1]) h += '<p class="dim small">Blue: base value (what you raised it to) / the most it can be raised to; white: with gear and buffs</p>';
		st.attr.forEach(function (a, i) {
			h += statRow({ id: i, name: a[0], value: a[1], base: a[2], cost: a[3], raised: a[4], max: a[5], greater: a[6] }, 'var(--text)', true, 'data-a="attr" data-v="' + i + '" role="button"');
		});
		h += gscrollHTML();
		h += sec('Skills &amp; spells — click to use · right click to read &amp; copy for a spell button');
		st.skills.forEach(function (s) {
			var color = s[6] === 4 ? '#e07a6a' : s[6] === 2 ? '#ffae5c' : 'var(--text)';
			h += statRow({ id: 100 + s[0], name: s[1], value: s[2], base: s[3], cost: s[4], raised: s[5], max: s[9], greater: s[10] }, color, s[6] === 1,
				'data-skill="' + s[0] + '" data-name="' + esc(s[1]) + '" role="button"');
		});
		if (!st.skills.length) h += '<p class="dim">No skills yet.</p>';
		return h;
	}

	var openMeta = -1;

	/* ---------------------------------------------------------------- buff gear */

	// Settings' buff gear: respell macros swap to it to cast a buff (mobile_ui.c bg_skill),
	// and back afterwards (bg_ready / bg_tick). The game learns what both sets look like ("Save buff
	// gear", ui_buffgear_learn); the sets and the switch are kept per character. (GameModel.swift: buff gear)
	// st.bgear: [on, both sets known, wearing 1 the buff gear / 2 the other set / 0 can't tell, 1 saving / 2 in the buff gear to cast / 0]
	var bgName = null;
	function bgSend(on, sets) { try { M.ccall('ui_buffgear', null, ['number', 'string'], [on ? 1 : 0, sets || '']); } catch (e) {} }
	// after a state update: a character just logged in gets its saved sets; after that the game's are kept
	function bgSync() {
		if (!st.bgear || !st.name) return;
		var n = st.name.toLowerCase();
		if (bgName !== st.name) { bgName = st.name; bgSend(load('buffgearOn.' + n, false), load('buffgear.' + n, '')); soon(); return; }
		if (st.bgear_sets && st.bgear_sets !== load('buffgear.' + n, '')) store('buffgear.' + n, st.bgear_sets);
	}
	function bgToggle() {
		if (!st.bgear) return;
		var on = !st.bgear[0];
		store('buffgearOn.' + st.name.toLowerCase(), on);
		bgSend(on, st.bgear_sets);
		hint(on ? 'Macros swap to your buff gear to cast' : 'Buff gear swapping off');
		soon();
	}
	function bgForget() {
		if (!st.bgear) return;
		store('buffgear.' + st.name.toLowerCase(), '');
		bgSend(st.bgear[0], '');
		soon();
	}
	function bgStatus(bg) {
		if (bg[3] === 1) return 'Saving: swapping to your other set and back...';
		if (!bg[1]) return 'Not saved yet. Put on the gear you want to cast buffs in, then click Save buff gear: it swaps to your other set and back to learn what both look like.';
		if (bg[2] === 1) return 'You\'re wearing your buff gear.' + (bg[3] === 2 ? ' It swaps back once the casting is done.' : '');
		if (bg[2] === 2) return 'You\'re wearing your other set.';
		return 'Can\'t tell which set you\'re wearing: the gear that told them apart has changed. Put on your buff gear and save it again.';
	}
	function bgHTML() {
		var bg = st.bgear;
		if (!bg) return '';
		var have = !!bg[1], idle = !bg[3];
		return sec('Buff gear') + toggleRow('Swap to buff gear to cast', 'bgtoggle', null, bg[0]) +
			'<p class="dim small">' + esc(bgStatus(bg)) + '</p>' +
			'<div class="grid2">' + btn('Save buff gear', 'bglearn', null, { pri: !have, dis: !idle }) + btn('Forget', 'bgforget', null, { dis: !(have && idle) }) + '</div>' +
			'<p class="dim small">With it on, respell macros swap to your buff gear before they cast Bless, Protect, Enhance, ' +
			'Magic Shield, Haste or Pulse, and swap back to your other set once the last one has gone off. Heal, Light and the rest ' +
			'are cast in whatever you have on. ' +
			'Charms aren\'t swapped. It follows small changes to your gear; if it can\'t tell your sets apart any more, save it again.</p>';
	}
	function combatHTML() {
		var groups = [], seen = {};
		for (var sec_ = 0; sec_ < 3; sec_++) {
			var base = ['General', 'Offense', 'Defense'][sec_], title = base, rows = [];
			var flush = function () { if (rows.length) groups.push([title, rows]); rows = []; };
			st.meta.forEach(function (m) {
				var s = m[0] < 7 ? 0 : m[0] < 48 ? 1 : 2;
				if (s !== sec_) return;
				if (m[1]) { flush(); title = /^Active/.test(m[2]) ? base + ' — your skills & spells' : base; }
				else if (sec_ !== 2 || !seen[m[2]]) { rows.push(m); seen[m[2]] = 1; }
			});
			flush();
		}
		var h = groups.length ? '<p class="dim small">Click a stat for what it means.</p>' : '<p class="dim">Asking the gods…</p>';
		groups.forEach(function (g) {
			h += sec(esc(g[0]));
			g[1].forEach(function (m) {
				h += '<div class="meta" data-a="meta" data-v="' + m[0] + '" role="button"><span class="grow">' + esc(m[2]) + '</span><b style="color:' + (COLORS[m[5]] || COLORS[1]) + '">' +
					esc(m[3]) + '</b><small>' + esc(m[4]) + '</small></div>';
				if (openMeta === m[0] && m[6]) h += '<p class="dim small desc">' + esc(m[6]) + '</p>';
			});
		});
		return h;
	}

	// the quest list (ui_quests): names the listing cut short, put back (GameModel.swift: Quest)
	var QNAMES = { 'Jefferso': 'Jefferson', 'Guard Ca': 'Guard Captain', 'Tacticia': 'Tactician', 'Superint': 'Superintendant',
		'WesternW': 'Western Watch', 'EasternW': 'Eastern Watch', 'Charlott': 'Charlotte', 'Trafalga': 'Trafalgar' };
	var QPLACES = { 'Bluebird Tav': 'Bluebird Tavern', 'Lynbore Libr': 'Lynbore Library', 'Second Stree': 'Second Street',
		'Silver Avenu': 'Silver Avenue', 'Shore Cresce': 'Shore Crescent', "Merchant's W": "Merchant's Way",
		'Temple Stree': 'Temple Street', 'Astonia Peni': 'Astonia Penitentiary', 'Light/Dark G': 'Light/Dark Gorge',
		'Underwater G': 'Underwater Gorge', 'Seasons Gorg': 'Seasons Gorge', 'West Barrack': 'West Barracks',
		'East Barrack': 'East Barracks', 'Blue Ogre Ta': 'Blue Ogre Tavern', 'Bulwark Aven': 'Bulwark Avenue',
		"Gatekeeper's": "Gatekeeper's Gorge", "Miner's Gorg": "Miner's Gorge", 'Vantablack G': 'Vantablack Gorge',
		"Pirate's Gor": "Pirate's Gorge", "Gargoyle's G": "Gargoyle's Gorge", 'Commandment': 'Commandment Gorge',
		'Divinity Gor': 'Divinity Gorge', 'Winding Vall': 'Winding Valley', 'Burning Plai': 'Burning Plains',
		'Ravaged Prai': 'Ravaged Prairie', "Damor's Magi": "Damor's Magic Shop" };
	var QREWARDS = { 'Econimi': 'Economize', 'Magic S': 'Magic Shield', 'Lockpic': 'Lockpick', 'Immunit': 'Immunity',
		'Surroun': 'Surround Hit', 'Sense M': 'Sense Magic', 'Resista': 'Resistance', 'Identif': 'Identify',
		'Apprais': 'Appraise', 'Metabol': 'Metabolism', 'Precisi': 'Precision', 'Letharg': 'Lethargy',
		'Compani': 'Companion Mastery', 'Spellkn': 'Spell Knowledge (#buffs)', 'Arch': 'Arch class', '1 SP': '1 skill point' };
	var quests = { seq: -1, me: 0, list: [], contract: null, chal: null };
	// what clearing 4, 8 and 12 seasonal challenges gives (Server/helper.c check_challenge)
	var CHAL_REWARDS = [[4, 'Level 9 Soulstone'], [8, 'Golden Grace Boots'], [12, 'Ancient Belt Scroll']];
	// a contract's tier as the game colors it: none yellow, 1 green, 2 blue, 3 red (the chat's font colors)
	var TIER_COLOR = ['#ffd76a', '#7fe07f', '#7fb4ff', '#ff6a5c'];
	// Black Stronghold and contract points, the contract you hold, the season's challenges
	function questExtrasHTML(ql) {
		var bo = st.bsos || [0, 0];
		var h = '<div class="qpts">' + [['🏰 Stronghold pts', bo[0]], ['📜 Contract pts', bo[1]]].map(function (p) {
			return '<div class="qcard"><span class="dim small">' + p[0] + '</span><b class="' + (p[1] > 0 ? 'acc' : 'dim') + '">' + num(p[1]) + '</b></div>';
		}).join('') + '</div>';
		if (ql.seq <= 0) return h;
		h += '<div class="qrank qsec"><b class="acc">Contract</b><hr></div>';
		var c = ql.contract;
		if (!c) h += '<p class="dim small">You aren\'t holding a contract. Osiris offers them.</p>';
		else {
			var col = TIER_COLOR[c.tier] || TIER_COLOR[0], goal = Math.max(1, c.goal), f = Math.min(1, Math.max(0, c.prog / goal));
			h += '<div class="qcard" style="--tc:' + col + '"><div class="row"><b style="color:' + col + '">' + esc(c.mission) + '</b><span class="grow"></span>' +
				(c.tier > 0 ? '<span class="tag" style="color:' + col + '">TIER ' + c.tier + '</span>' : '') + '</div>' +
				'<div class="row"><div class="qbar"><i style="width:' + (f * 100) + '%;background:' + col + '"></i></div><span class="small">' + c.prog + ' / ' + goal + '</span></div>' +
				((c.mods || []).length ? c.mods.map(function (m) { return '<div class="dim small">• ' + esc(m) + '</div>'; }).join('') : '<div class="dim small">No modifiers</div>') +
				'</div>';
		}
		if (ql.chal && ql.chal.length) {
			var done = ql.chal.filter(function (x) { return x[1]; }).length;
			h += '<div class="qrank qsec"><b class="acc">Seasonal challenges</b><span>' + done + ' / ' + ql.chal.length + '</span><hr></div><div class="qcard">' +
				ql.chal.map(function (x) {
					return '<div class="row"><b class="' + (x[1] ? 'good' : 'dim') + '">' + (x[1] ? '✓' : '○') + '</b><span class="' + (x[1] ? 'dim' : '') + '">' + esc(x[0]) + '</span></div>';
				}).join('') + '</div><div class="row qrw">' + CHAL_REWARDS.map(function (r) {
					var got = done >= r[0];
					return '<span class="tag ' + (got ? 'good' : 'dim') + '">' + (got ? '✓' : '🎁') + ' ' + r[0] + ': ' + esc(r[1]) + '</span>';
				}).join('') + '</div><p class="dim small">SEASONAL marks the quests "Clear all available Quests" counts.</p>';
		}
		if (ql.list.some(questShown)) h += '<div class="qrank qsec"><b class="acc">Quests</b><hr></div>';
		return h;
	}
	function quest(a) {
		var w = a[3] || '', p = a[4] || '', raw = a[5] || '';
		var qd = { rank: a[0], rankName: a[1] || '', badge: a[2] || 0, place: QPLACES[p] || p, raw: raw, exp: a[6] || 0,
			who: w === 'Lab XVII' && p.indexOf('Commandment') === 0 ? 'Lab XVIII' : QNAMES[w] || w };
		qd.repeatable = a[7] === 6 || raw[0] === '@';
		qd.done = !!a[8];	// done, or not open to your class (the server lists both alike): hidden unless Show done
		qd.seasonal = !!a[9];	// one the seasonal challenge "Clear all available Quests" counts (seasonal characters only)
		qd.bring = a[10] || '';	// what its giver asks you to bring, '' not known (mobile_ui.c quest_challenge)
		qd.kind = qd.who === '???' ? 'unknown' : raw[0] === '*' ? 'skill' : raw[0] === '@' ? 'gold' : raw[0] === '+' ? 'special' : raw[0] === '-' ? 'exp' : raw === 'Gold' ? 'gold' : 'item';
		var r = '*@+'.indexOf(raw[0]) >= 0 ? raw.slice(1) : raw;
		qd.reward = QREWARDS[r] || r;
		return qd;
	}
	/* The Poles and Shrines tabs (ui_poles), as in the apps (GameModel.swift / .kt: PoleList, Spot;
	 * Sheets: SpotsView): the server's exp poles or the Shrines of Kwai (Seyan'du only), which you have
	 * reached, Record (the way in and the spot itself) and Track. A spot's records are a quest's
	 * ("step"s and an "item"), rank "Pole" / "Shrine", place its area, reward which of the area's
	 * poles ("1", "2"...; "R1"... a rebirth pole; "" a shrine). */
	var poles = { seq: 0, poles: [], seyan: -1, shrines: [] };
	var showReached = !!load('showReached', false);
	function polesFrom(o) {
		var count = {};
		var spot = function (pole, area, exp, reached, rb, nth) {
			return { area: area, exp: exp, reached: reached, rebirth: rb,
				target: { rankName: pole ? 'Pole' : 'Shrine', kind: 'spot', who: '', place: area, reward: nth } };
		};
		return { seq: o.seq, seyan: o.seyan, state: o.st,
			rec: (o.rec || []).filter(function (a) { return a.length === 5; })
				.map(function (a) { return { id: a[0], shrine: !!a[1], idx: a[2], x: a[3], y: a[4] }; }),
			poles: (o.poles || []).map(function (a) {
				var rb = !!a[3], k = (rb ? 'R' : '') + a[0];
				count[k] = (count[k] || 0) + 1;
				return spot(true, a[0], a[1], !!a[2], rb, (rb ? 'R' : '') + count[k]);
			}),
			shrines: (o.shrines || []).map(function (a) { return spot(false, a[0], 0, !!a[1], false, ''); }) };
	}
	// Auto recording (as GameModel.swift / .kt: notePoleRead): mobile_ui.c tells each find (a new pole's or
	// shrine's message) against the read before it (pole_tell), and gives the ones it could tell apart as
	// "rec": the pole or shrine and where you stood when you found it, recorded here as Here does, unless
	// already recorded.
	var poleBaseAsked = null, poleFindSeen = 0;	// the character the login read was asked for / the last find recorded
	function notePoleRead(pl) {
		var name = st && st.name;
		if (pl.state !== 2 || !name) return;
		var added = false;
		pl.rec.forEach(function (r) {
			if (r.id <= poleFindSeen) return;
			poleFindSeen = r.id;
			var spot = (r.shrine ? pl.shrines : pl.poles)[r.idx];
			if (!spot) return;
			var t = spot.target;
			if (markCount(qkeyOf(t), 'item')) return;
			qmarks.push({ id: uuid(), kind: 'item', rank: t.rankName, who: t.who, place: t.place, reward: t.reward,
				x: r.x, y: r.y, character: name, time: isoNow() });
			added = true;
			hint('📍 ' + t.rankName + ' recorded: ' + spot.area + ' at ' + r.x + ', ' + r.y);
		});
		if (added) { saveMarks(); renderAll(); }
	}

	// what the open tab lists, as its buttons number it
	function spotList() {
		var all = heroTab === 4 ? poles.shrines : poles.poles;
		var known = poles.seq > 0 && (heroTab !== 4 || poles.seyan === 1);
		return known && !showReached ? all.filter(function (p) { return !p.reached; }) : all;
	}
	function spotsHTML(shrines) {
		var loading = st.poles && st.poles[0] === 1, pl = poles, what = shrines ? 'shrine' : 'pole';
		var all = shrines ? pl.shrines : pl.poles;
		var known = pl.seq > 0 && (!shrines || pl.seyan === 1);
		var left = all.filter(function (p) { return !p.reached; }).length;
		var h = '<div class="row">' + (pl.seq <= 0 ? '<span class="dim">Asking the gods…</span>' :
			known ? '<span><b class="acc">' + left + '</b> of ' + all.length + ' ' + what + 's left</span>' : '<span>' + all.length + ' ' + what + 's</span>') +
			'<span class="grow"></span>' + btn('📝 Record', 'qrec', null, { on: qrec, title: 'Save where ' + what + 's are and the steps on the way, for the guide' }) +
			btn('↻', 'poles', null, { dis: loading, title: 'Read the list again' }) + '</div>';
		if (known) h += '<div class="row">' + btn(showReached ? '✓ Showing reached' : 'Show reached', 'preached', null, { on: showReached }) + '</div>';
		if (qrec) h += '<p class="dim small">Recording for the guide: stand at the ' + what + ' and click Here. If it takes a hole, a door or the like to reach, ' +
			'click Step at each, in order, on the way. Export it all from the login screen.</p>';
		if (st.poles && st.poles[0] === 3) h += '<p class="bad small">The server didn\'t answer. Try ↻.</p>';
		if (shrines && pl.seq > 0 && pl.seyan === 0) h += '<p class="dim small">Only a Seyan\'du can use the Shrines of Kwai. The list is here to record and track them.</p>';
		if (known && !left && all.length) h += '<p class="good">🏆 You\'ve reached every ' + what + '.</p>';
		spotList().forEach(function (p, i) {
			var t = p.target, key = qkeyOf(t), k = markKinds(key);
			h += '<div class="quest' + (p.reached ? ' above' : '') + '"><div class="row"><b class="' + (p.reached ? 'dim' : '') + '">' + esc(p.area) + '</b>' +
				(p.rebirth ? '<span class="tag" style="color:#d08cff;border-color:#d08cff99">REBIRTH</span>' : '') + '<span class="grow"></span>' +
				(p.reached ? '<span class="good small">✓ reached</span>' : p.exp > 0 ? '<span class="acc small">' + num(p.exp) + ' exp</span>' : '') + '</div>';
			if (qrec) {
				var s = markCount(key, 'step'), it = markCount(key, 'item');
				h += '<div class="row wrap qtools">' + btn('🪜 Step' + (s ? ' · ' + s : ''), 'pstep', i, { on: s > 0, title: 'A place on the way (a hole, a door...): record them in order, then the ' + what }) +
					btn('📍 Here' + (it ? ' · ' + it : ''), 'phere', i, { on: it > 0, title: 'Save where you stand as where the ' + what + ' is' }) +
					'<span class="grow"></span>' + (s + it ? btn('↶', 'pundo', i, { title: 'Take back the last one' }) : '') + '</div>';
			}
			if (k.item) {
				var on = qtr && qtr.key === key, tr = on ? track : null;
				h += '<div class="row qtools">' + btn(!on ? '🧭 Track' : tr && tr.step > 0 ? '🧭 Step ' + tr.step + ' of ' + tr.steps + ' · click to skip'
					: '🧭 ' + (shrines ? 'Shrine' : 'Pole') + ' · click to stop', 'ptrack', i, { on: on }) + '</div>';
			}
			h += '</div>';
		});
		if (!shrines && pl.seq > 0) h += '<p class="dim small">In the server\'s order, by exp.' + (pl.poles.some(function (p) { return p.rebirth; }) ? ' Rebirth poles give no exp.' : '') + '</p>';
		return h;
	}

	// the Quests tab lists /allquests: the done ones only with Show done (greyed, still with Record)
	function questShown(x) { return qdone || !x.done; }
	function questsHTML() {
		var loading = st.quests[0] === 1, ql = quests;
		var left = ql.list.filter(function (x) { return !x.done; }).length, doneN = ql.list.length - left;
		var h = '<div class="row">' + (ql.seq <= 0 || (loading && !ql.list.length) ? '<span class="dim">Asking the gods…</span>' :
			'<span><b class="acc">' + left + '</b> ' + (left === 1 ? 'quest' : 'quests') + ' left to do</span>') +
			'<span class="grow"></span>' + btn('📝 Record', 'qrec', null, { on: qrec, title: 'Save where quests\' givers, items and the steps on the way are, for the quest guide' }) +
			btn('↻ Refresh', 'quests', null, { dis: loading }) + '</div>';
		if (doneN > 0) h += '<div class="row">' + btn(qdone ? '✓ Showing done · ' + doneN : 'Show done · ' + doneN, 'qdone', null,
			{ on: qdone, title: 'List the quests you have done too, so one turned in before it was recorded can still be' }) + '</div>';
		if (qrec) h += '<p class="dim small">Recording for the quest guide: stand at a quest\'s giver (select them first) and click Giver, or where its item is and click Item. ' +
			'If the item takes a hole, a door or the like to reach, click Step at each, in order, on the way. Export it all from the login screen.</p>';
		if (st.quests[0] === 3) h += '<p class="bad small">The server didn\'t answer. Try Refresh.</p>';
		if (ql.seq > 0 && !left && !loading && st.quests[0] !== 3) h += '<p class="good">🏆 Nothing left — you\'ve done every quest open to you.</p>';
		h += questExtrasHTML(ql);
		var last = null;
		ql.list.forEach(function (x, qi) {
			if (!questShown(x)) return;
			var above = x.rank > ql.me;
			if (x.rank !== last) {
				last = x.rank;
				h += '<div class="qrank' + (above ? ' above' : '') + '">' + (x.badge ? img(x.badge) : '') + '<b class="' + (x.rank === ql.me ? 'acc' : '') + '">' + esc(x.rankName) + '</b>' +
					(x.rank === ql.me ? '<span class="you">YOUR RANK</span>' : '') + '<hr></div>';
			}
			var unknown = x.kind === 'unknown';
			var rw = { skill: ['📖', '#8fb4ff'], gold: ['🪙', '#e8c860'], special: ['⭐', '#d08cff'], exp: ['✦', 'var(--dim)'] }[x.kind] || ['🎁', 'var(--good)'];
			h += '<div class="quest' + (x.done ? ' done' : above ? ' above' : '') + (x.repeatable ? ' rep' : '') + '"><div class="row"><b class="' + (unknown || x.done ? 'dim' : '') + '">' +
				esc(unknown ? 'Undiscovered' : x.who) + '</b>' + (x.repeatable ? '<span class="tag orange">REPEATABLE</span>' : '') +
				(x.seasonal ? '<span class="tag seasonal">SEASONAL</span>' : '') +
				(x.done ? '<span class="tag dim">DONE</span>' : '') + '<span class="grow"></span>' +
				(x.exp > 0 && !x.done ? '<span class="acc small">' + num(x.exp) + ' exp</span>' : '') + '</div><div class="row small"><span class="dim">📍 ' +
				esc(unknown ? 'Somewhere in ' + x.place : x.place) + '</span><span class="grow"></span>' +
				(unknown ? '' : '<span class="reward" style="--rc:' + rw[1] + '">' + rw[0] + ' ' + esc(x.kind === 'exp' ? 'Exp only' : x.kind === 'skill' ? 'Learn ' + x.reward : x.reward) + '</span>') +
				'</div>' + (!unknown && x.bring ? '<div class="dim small">🎒 Bring: ' + esc(x.bring) + '</div>' : '') + questToolsHTML(x, qi) + '</div>';
		});
		if (ql.list.some(questShown)) h += '<p class="dim small">Exp is what the quest gives at most. Quests above your rank are dimmed.' +
			(qdone ? ' Done quests are greyed; the server lists those not open to your class as done too.' : '') + '</p>';
		return h;
	}

	// What the blacksmith's buttons do and how it all works (the same words in Sheets.swift and Sheets.kt)
	var SMITH = {
		slots: ['Item', 'Stones', 'Look', 'Result'],
		buttons: function (stone, armor) {	// [button number (A_SMITH 4-6), label, what it does]
			switch (stone) {
			case 1: return armor ? [[4, 'Smooth', '+2 Parry, −1 Armor'], [5, 'Polish', '+1 Parry'], [6, 'Thicken', '+2 Armor, −1 Parry']]
				: [[4, 'Grind', '+2 Hit, −1 Weapon'], [5, 'Hone', '+1 Hit'], [6, 'Sharpen', '+2 Weapon, −1 Hit']];
			case 2: return [[5, 'Transform', 'takes on the look-alike\'s appearance']];
			case 3: return [[5, 'Upgrade', 'to the next tier']];
			case 4: return [[5, 'Improve', 'into a better version']];
			default: return [[5, 'Smith', 'add smithing stones first']];
			}
		},
		next: function (sh) {	// what to do next, from what's on the anvil
			var has = function (n) { return sh.slots[n] && sh.slots[n][0]; };
			if (has(3)) return 'Done! Click the result to put it back in your backpack.';
			if (!has(0)) return 'Click the weapon or armor you want worked on in your backpack below.';
			if (!sh.stone) return 'Now click a stack of smithing stones in your backpack.';
			if (sh.stone === 2 && !has(2)) return 'Now click an item of the same type that has the look you want.';
			return 'Ready: choose what the blacksmith should do.';
		},
		intro: 'The blacksmith improves your weapons and armor with smithing stones, which you find on your travels.',
		steps: ['Click the item to work on in your backpack: it goes on the anvil (Item).',
			'Click a stack of smithing stones: they go in the Stones slot.',
			'Press a button. The finished item comes out on the right (Result): click it to take it back.'],
		stones: [['Whetstone', 17356, 'Weapons, shields, helmets and body armor, once per item. Hone or Polish: +1 Hit or Parry. Grind or Smooth: +2 Hit or Parry for −1 Weapon or Armor Value. Sharpen or Thicken: +2 Weapon or Armor Value for −1 Hit or Parry.'],
			['Claystone', 17357, 'Changes how an item looks. Add a second item of the same type with the look you want (Look); it is used up.'],
			['Magestone', 17358, 'Upgrades a magic weapon or armor to its next tier: steel, gold, emerald, crystal and on.'],
			['Gradestone', 17359, 'Improves certain weapons, shields and books. Items with a soulstone, enchantment or other changes can\'t be improved.']],
		footer: 'An item takes 1 to 10 stones depending on how strong it is; if you don\'t have enough, the blacksmith says how many it needs. Click an item on the anvil to take it back. Anything you leave stays with the blacksmith until you come back for it.'
	};

	// the blacksmith: the anvil, the buttons its stones allow, how it works, your backpack
	function smithHTML(sh) {
		var has = function (n) { return sh.slots[n] && sh.slots[n][0]; };
		var slot = function (n) {
			var x = sh.slots[n] || [0, 0, 0];
			return '<div class="smslot' + (n === 3 && x[0] ? ' done' : '') + '">' + tile(x[0], { what: 'smith', i: n, stack: x[1], flags: x[2] }) + '<small>' + SMITH.slots[n] + '</small></div>';
		};
		var ready = has(0) && sh.stone && (sh.stone !== 2 || has(2));
		var h = '<div class="anvil">' + slot(0) + '<div class="col">' + slot(1) + (sh.stone === 2 ? slot(2) : '') + '</div><span class="arrow">→</span>' + slot(3) + '</div>';
		h += '<p class="acc smnext">' + esc(SMITH.next(sh)) + '</p>';
		h += '<div class="smbtns">' + SMITH.buttons(sh.stone, sh.armor).map(function (b) {
			return btn('🔨 ' + b[1] + '<small>' + esc(b[2]) + '</small>', 'smith', b[0], { pri: ready && b[0] === 5, dis: !ready });
		}).join('') + '</div>';
		h += '<div class="smhelp"><button class="smhd" data-a="smithhelp"><b>How the blacksmith works</b><span class="dim">' + (cfg.smithHelp ? '▴' : '▾') + '</span></button>';
		if (cfg.smithHelp) {
			h += '<p>' + esc(SMITH.intro) + '</p><ol>' + SMITH.steps.map(function (t) { return '<li>' + esc(t) + '</li>'; }).join('') + '</ol>';
			h += SMITH.stones.map(function (s) { return '<div class="smstone">' + img(s[1]) + '<p><b class="acc">' + s[0] + '</b>: ' + esc(s[2]) + '</p></div>'; }).join('');
			h += '<p class="dim">' + esc(SMITH.footer) + '</p>';
		}
		h += '</div>';
		h += sec(st.citem ? 'Backpack — click a slot to put down what you hold' : 'Backpack — click to hand to the smith · right click to look');
		h += '<div class="inv">' + st.inv.map(function (it, i) { return tile(it[0], { what: 'sinv', i: i, stack: it[1], locked: it[2] }); }).join('') + '</div>';
		return h;
	}

	function shopHTML() {
		var sh = st.shp;
		if (!sh) return '';
		if (sh.kind === 4) return smithHTML(sh);
		var h = '<div class="row shophd">' + (sh.sprite ? '<div class="who">' + img(sh.sprite) + '</div>' : '') + '<div>';
		if (sh.kind === 1) h += '<small class="dim">Your ' + ['money', 'Stronghold points', 'tokens', 'contract points', 'unspent exp'][Math.max(0, Math.min(4, sh.cur))] + '</small><b>' + (sh.cur === 0 ? '💰 ' : '') + priceText(sh, sh.have) + '</b>';
		else if (sh.kind === 2) h += '<span class="dim">' + (sh.items.some(function (x) { return x[0]; }) ? 'Click to take · right click to look' : 'Nothing left to take') + '</span>';
		else h += '<span class="dim">' + num(sh.pages.reduce(function (a, b) { return a + b; }, 0)) + ' items stored</span>';
		h += '</div>' + (sh.kind === 3 && bankAccount() ? '<span class="grow"></span>' + btn('↕ Sort', 'banksort', st.bank.cur, { title: 'Sort this depot, each page by itself' }) : '') + '</div>';
		if (sh.kind === 3) {
			h += bankHTML() + sec('Depot' + (bankAccount() ? ' — ' + esc(bankAccount()[0]) : ''));
			h += '<div class="seg pages">' + sh.pages.map(function (n, p) { return btn('Page ' + (p + 1) + '<small>' + n + '/64</small>', 'dpage', p, { on: p === sh.page }); }).join('') + '</div>';
			h += sec(st.citem ? 'Click a slot to put away what you hold' : 'Click to take · right click to look');
			h += '<div class="inv">' + sh.items.map(function (x, i) { return tile(x[0], { what: 'depot', i: i, stack: x[1], flags: x[2], cat: x[3] }); }).join('') + '</div>';
		} else {
			if (sh.kind === 1 && st.citem && !selling()) {
				h += '<div class="row sellheld">' + img(st.citem) + (sh.sell > 0 ? '<span>Sell for <b class="acc">' + priceText(sh, sh.sell) + '</b></span>' : '<span class="dim">The shop won\'t pay for this</span>') +
					'<span class="grow"></span>' + btn('💰 Sell', 'sell', null, { pri: true, dis: !(sh.sell > 0) }) + '</div>';
			}
			var list = sh.items.map(function (x, i) { return [x, i]; }).filter(function (p) { return p[0][0]; });
			h += sec(sh.kind === 2 ? 'Loot' : 'For sale — click to buy · Shift-click to buy ten · right click to look');
			if (!list.length) h += '<p class="dim">' + (sh.kind === 2 ? 'Empty.' : 'Nothing for sale.') + '</p>';
			else h += '<div class="inv wares">' + list.map(function (p) {
				var x = p[0];
				return tile(x[0], { what: 'ware', i: p[1], flags: x[2], cat: x[3], price: sh.kind === 1 && x[1] > 0 ? priceText(sh, x[1], true) : '', dear: x[1] > sh.have });
			}).join('') + '</div>';
		}
		if (sh.kind !== 2) {
			var pk = picking();
			h += sec(selling() ? 'Backpack' : pk ? 'Backpack — click what you want to sell · right click to look' : st.citem ? 'Backpack — click a slot to put down what you hold' : sh.kind === 3 ? 'Backpack — click to put away · right click to look' : 'Backpack — click to see the price · right click to look (sell from there)',
				canBulk() && !selling() ? btn('✓', 'pick', null, { on: pk, pri: pk, title: 'Select items to sell' }) : '');
			h += bulkBar();
			h += '<div class="inv">' + st.inv.map(function (it, i) { return tile(it[0], { what: 'sinv', i: i, stack: it[1], locked: it[2], picked: pk && it[0] && picks[i] === it[0] }); }).join('') + '</div>';
		}
		return h;
	}

	function noteHTML() {
		var n = st.note;
		if (!n) return '';
		var lines = n.lines.slice();
		while (lines.length && !lines[lines.length - 1][1].trim()) lines.pop();
		var h = '<div class="note">';
		if (n.kind === 3) {
			if (n.image) h += '<div class="tutimg">' + img(n.image) + '</div>';
			var paras = [], cur = [];
			lines.forEach(function (l) { var t = l[1].trim(); if (!t) { if (cur.length) { paras.push(cur.join(' ')); cur = []; } } else cur.push(t); });
			if (cur.length) paras.push(cur.join(' '));
			h += paras.map(function (p) { return '<p>' + esc(p) + '</p>'; }).join('');
		} else {
			h += '<div class="mono">' + lines.map(function (l) { return '<div style="color:' + (COLORS[l[0]] || COLORS[1]) + '">' + (esc(l[1]) || '&nbsp;') + '</div>'; }).join('') + '</div>';
		}
		h += '</div><div class="row notebtns">';
		if (n.kind === 1) h += '<span class="grow"></span>' + btn('OK', 'note', 1, { pri: true });
		else if (n.kind === 2) h += btn('📖 Tutorial', 'note', 2, { pri: true }) + '<span class="grow"></span>' + btn('Skip tutorials', 'note', 1);
		else {
			var lastPage = n.page >= n.pages;
			h += btn('‹ Back', 'note', 3, { dis: n.page <= 1 }) + '<span class="grow"></span><span class="dim">' + n.page + ' / ' + n.pages + '</span><span class="grow"></span>' +
				(lastPage ? btn(n.kind === 3 ? 'Done' : 'Close', 'note', 0, { pri: true }) : btn('Next ›', 'note', 4, { pri: true }));
		}
		return h + '</div>';
	}

	function wpsHTML() {
		var list = st.wps;
		if (!list) return '';
		var known = list.filter(function (w) { return w[1]; }), unknown = list.filter(function (w) { return !w[1]; });
		var h = '<p class="dim small">' + known.length + ' of ' + list.length + ' found · click to travel</p>';
		known.concat(unknown).forEach(function (w) {
			h += '<div class="wp' + (w[1] ? '' : ' unknown') + '" data-a="wps" data-v="' + w[0] + '" data-known="' + w[1] + '" role="button"><div class="pic">' + img(w[1] ? 4500 + w[0] : 4533 + w[0]) + '</div>' +
				'<div class="grow"><b>' + esc(w[1] ? w[2] : 'Unknown Location') + '</b><small>' + esc(w[1] ? String(w[3]).replace(/"/g, '') : 'Not yet found') + '</small></div>' +
				(w[1] ? '<button class="m-btn" data-a="wpsinfo" data-v="' + w[0] + '" title="Where does it go?">ⓘ</button>' : '') + '</div>';
		});
		return h;
	}

	// The game's skill tree window, drawn as a tree: the middle, the three nodes around it and
	// three past each of those (mobile_ui.c put_tree: nodes [icon, learned, corrupted, name, desc 1,
	// desc 2]; 0-2 next to the middle, 3-5 past 0, 6-8 past 1, 9-11 past 2). Click a node to read it,
	// then allocate it (with a point) or de-allocate it (for 1000G). Class and contract trees are tabs.
	// Where the game window puts each node (engine.c sk_icon), the middle at (140, 140):
	var TREE_SPOTS = [[96, 165], [140, 89], [184, 165], [96, 216], [52, 190], [52, 140], [96, 64], [140, 38], [184, 64], [228, 140], [228, 190], [184, 216]];
	var TREE_BOX = [26, 12, 228, 230];	// the part of the window the nodes are in (their centers ± a node)
	function treeParent(n) { return n < 3 ? -1 : Math.floor((n - 3) / 3); }
	function treeLearned(t, n) { return !!(t.nodes[n] && t.nodes[n][1]); }
	function treeOpen(t, n) { var p = treeParent(n); return !treeLearned(t, n) && (p < 0 || treeLearned(t, p)); }
	function treeRemovable(t, n) { return treeLearned(t, n) && (n >= 3 || ![3, 4, 5].some(function (c) { return treeLearned(t, c + n * 3); })); }

	function treeHTML() {
		var t = st.tree;
		if (!t) return '';
		var sel = treePick && treePick[0] === t.which ? treePick[1] : -1, R = 20;
		var h = '<div class="row tree-head">';
		if (st.tpts[1] > 0 && st.tpts[3] > 0)
			h += btn('Class' + (st.tpts[0] > 0 ? ' <i class="dot"></i>' : ''), 'ttab', 1, { on: t.which === 1 }) +
				btn('Contract' + (st.tpts[2] > 0 ? ' <i class="dot"></i>' : ''), 'ttab', 2, { on: t.which === 2 });
		h += '<span class="grow"></span><span><span class="dim">Points </span><b class="' + (t.have > 0 ? 'acc' : '') + '">' + t.have + '</b><span class="dim"> / ' + t.all + '</span></span></div>';

		// the branches and rings (SVG, in the game window's pixels), the pictures over them
		var svg = '<svg viewBox="' + TREE_BOX.join(' ') + '" aria-hidden="true">';
		for (var n = 0; n < 12; n++) {
			var p = treeParent(n), a = p < 0 ? [140, 140] : TREE_SPOTS[p], b = TREE_SPOTS[n];
			var ln = 'x1="' + a[0] + '" y1="' + a[1] + '" x2="' + b[0] + '" y2="' + b[1] + '"';
			if (treeLearned(t, n)) svg += '<line ' + ln + ' class="br-glow"/><line ' + ln + ' class="br-lit"/>';
			else svg += '<line ' + ln + ' class="' + (treeOpen(t, n) ? 'br-open' : 'br-off') + '"/>';
		}
		svg += '<circle cx="140" cy="140" r="' + R * 1.1 + '" class="mid"/>';
		t.nodes.forEach(function (nd, i) {
			var c = TREE_SPOTS[i], ready = treeOpen(t, i) && t.have > 0;
			if (nd[1]) svg += '<circle cx="' + c[0] + '" cy="' + c[1] + '" r="' + R * 1.5 + '" fill="url(#tglow' + (nd[2] ? 'c' : '') + ')"/>';
			svg += '<circle cx="' + c[0] + '" cy="' + c[1] + '" r="' + R + '" class="ring' + (nd[1] ? ' lit' + (nd[2] ? ' corrupt' : '') : ready ? ' ready' : '') + '"/>';
			if (i === sel) svg += '<circle cx="' + c[0] + '" cy="' + c[1] + '" r="' + (R + 5) + '" class="sel"/>';
		});
		svg += '<defs><radialGradient id="tglow"><stop offset="0" stop-color="#c8b46e" stop-opacity=".45"/><stop offset="1" stop-color="#c8b46e" stop-opacity="0"/></radialGradient>' +
			'<radialGradient id="tglowc"><stop offset="0" stop-color="#b58ae6" stop-opacity=".45"/><stop offset="1" stop-color="#b58ae6" stop-opacity="0"/></radialGradient></defs></svg>';
		function pos(c, d) {
			return 'left:' + (100 * (c[0] - d / 2 - TREE_BOX[0]) / TREE_BOX[2]).toFixed(2) + '%;top:' + (100 * (c[1] - d / 2 - TREE_BOX[1]) / TREE_BOX[3]).toFixed(2) +
				'%;width:' + (100 * d / TREE_BOX[2]).toFixed(2) + '%;height:' + (100 * d / TREE_BOX[3]).toFixed(2) + '%';
		}
		h += '<div class="tree-board">' + svg + '<div class="tmid" style="' + pos([140, 140], R * 2.2) + '">' + img(t.center) + '</div>';
		t.nodes.forEach(function (nd, i) {
			var lit = nd[1] || treeOpen(t, i);
			h += '<button class="tnode' + (nd[1] ? ' lit' : lit ? '' : ' off') + '" data-a="tnode" data-v="' + i + '" style="' + pos(TREE_SPOTS[i], R * 2) + '" title="' + esc(nd[3]) + '">' +
				img(nd[0]) + (nd[2] ? img(7067, 'over') : '') + '</button>';
		});
		h += '</div>';

		var nd = sel >= 0 && t.nodes[sel];
		if (!nd) return h + '<p class="dim small center">' + (t.have > 0 ? 'Click a node to read it. Dashed rings can be allocated now.' : 'Click a node to read it.') + '</p>';
		var par = t.nodes[treeParent(sel)];
		var status = nd[1] ? (nd[2] ? '<span class="corrupt">Corrupted · allocated</span>' : '<span class="good">Allocated</span>') :
			!treeOpen(t, sel) ? '<span class="dim">Allocate ' + esc(par ? par[3] : 'the node before it') + ' first</span>' :
			t.have > 0 ? '<span class="acc">Ready to allocate</span>' : '<span class="dim">No points to spend</span>';
		h += '<div class="tcard"><div class="row"><span class="ic">' + img(nd[0]) + '</span><div><b class="' + (nd[2] ? 'corrupt' : '') + '">' + esc(nd[3] || '…') + '</b><small>' + status + '</small></div></div>';
		var desc = (String(nd[4]) + String(nd[5])).trim();
		if (desc) h += '<p>' + esc(desc) + '</p>';
		h += '<div class="row">' + (nd[1] ? btn('De-allocate · 1000G', 'tdealloc', sel, { dis: !treeRemovable(t, sel) || st.gold <= 100000 }) :
			btn('Allocate', 'talloc', sel, { pri: true, dis: !treeOpen(t, sel) || t.have <= 0 }));
		// a corruptor in hand changes the node it's used on (Server do_treeupdate)
		if (t.which === 1 && st.citem) h += btn('Use held item', 'talloc', sel);
		h += '</div>';
		if (nd[1] && !treeRemovable(t, sel)) h += '<p class="dim small">De-allocate the nodes past it first</p>';
		return h + '</div>';
	}


	// The casino (mobile_ui.c put_casino): the games are played by talking to Yugi, the dealer, and
	// this panel's buttons say the words; the table is read back from what the dealer says in chat.
	// acts / tip: CA_* bits, what the dealer asks for now and the move the odds favour.
	var CA = { HIGH: 1, LOW: 2, PAYOUT: 4, ROLL: 8, END: 16, HIT: 32, STAND: 64, DOUBLE: 128 };
	var CS_GAMES = [
		[1, '🎲 High Roller', 'Three dice. Guess if the next roll is higher or lower; each right guess grows the pot. Cash out when you like.'],
		[2, '🐍 Snake Eyes', 'Roll two dice and add them up; a 1 ends your turn with nothing, two 1s wipe your score. First to 100 wins 5×.'],
		[3, '🃏 Blackjack', 'Get closer to 21 than the dealer (who stands on 17). A win pays 3×, a blackjack 5×.']
	];
	var DIE = ['', '⚀', '⚁', '⚂', '⚃', '⚄', '⚅'];
	function casinoShown() { return !!(st && st.casino); }	// always (with no tokens yet, it's where you buy them)
	function csCards(cards) {
		return '<div class="cscards">' + (cards.length ? cards.map(function (c) {
			return c ? '<span class="cscard' + (/[AJQK]/.test(c) ? ' face' : '') + '">' + esc(c) + '</span>' : '<span class="cscard down"></span>';
		}).join('') : '<span class="dim">—</span>') + '</div>';
	}
	function csBar(label, v) {
		return '<div class="csbar"><span>' + label + '</span><div class="track"><i style="width:' + Math.min(100, v) + '%"></i></div><b>' + v + '</b></div>';
	}
	function casinoHTML() {
		var c = st.casino;
		if (!c) return '';
		var cost = c.cost || 10, busy = c.busy, acts = c.acts, tip = c.tip[0];
		// a move of this game: always there (so the buttons don't move), greyed out when the dealer isn't asking for it
		function act(label, bit, v, o) {
			o = o || {};
			return btn(label, 'cs', v, { pri: c.live && tip === bit, dis: !c.live || !(acts & bit) || busy, title: o.title });
		}
		var h = '<div class="row"><span class="gold">🎟️ ' + num(c.tokens) + ' <span class="dim small">tokens</span></span><span class="grow"></span>' +
			'<span class="dim small">A game: ' + num(cost) + ' tokens</span></div>';
		// top to bottom, nothing above the table changes size as a game goes on, so its buttons stay put
		var tableShown = c.live || c.result;
		if (tableShown || c.said) h += '<p class="cssaid ' + (c.mood === 1 ? 'good' : c.mood === 2 ? 'bad' : '') + (tableShown ? ' keep' : '') + '">' + esc(c.said) + '</p>';

		if (tableShown) {
			var g = CS_GAMES[c.game - 1];
			// the game's name, and Stop in the corner (there even when it can't be pressed)
			h += '<div class="cstable"><div class="cshead"><h3>' + (g ? g[1] : '&nbsp;') + '</h3>' +
				btn('Stop', 'csstop', null, { danger: true, dis: !c.live || busy, title: 'Leave the game: the tokens on the table are lost' }) + '</div>';
			if (c.game === 1) {
				var hr = c.hr;
				h += '<div class="dice">' + (hr[3] ? DIE[hr[0]] + DIE[hr[1]] + DIE[hr[2]] + '<b>' + hr[3] + '</b>' : '<span class="dim">…</span>') + '</div>';
				h += '<p class="center dim small">' + (hr[5] ? 'You said ' + (hr[5] === 1 ? 'higher' : 'lower') + ' than ' + hr[4] : '&nbsp;') + '</p>';
				h += '<div class="row center"><span>Pot <b class="acc">' + num(hr[6]) + '</b></span>' +
					(hr[7] ? '<span class="dim">· next win ×' + (hr[7] / 10).toFixed(1) + '</span>' : '') + '</div>';
				h += '<div class="row center wrap csacts">' + act('⬆ Higher', CA.HIGH, 10) + act('⬇ Lower', CA.LOW, 11) +
					act('💰 Cash out', CA.PAYOUT, 12) + '</div>';
			} else if (c.game === 2) {
				var se = c.se;
				h += csBar('You', se[0]) + csBar('Dealer', se[1]);
				h += '<div class="row center"><span class="dice">' + (se[3] ? DIE[se[3]] + DIE[se[4]] : '&nbsp;') + '</span>' +
					'<span>This turn <b class="acc">' + se[2] + '</b></span></div>';
				var d = [];
				for (var i = 0; i + 1 < se[5].length; i += 2) d.push(DIE[se[5][i]] + DIE[se[5][i + 1]]);
				h += '<p class="center dim small nowrap">' + (d.length ? 'Dealer rolled ' + d.join(' · ') : '&nbsp;') + '</p>';
				h += '<div class="row center wrap csacts">' + act('🎲 Roll', CA.ROLL, 20) + act('✋ End turn', CA.END, 21) + '</div>';
			} else if (c.game === 3) {
				var bj = c.bj;
				h += '<div class="cshand"><span class="dim">Dealer</span>' + csCards(bj[1]) + '<b>' + (bj[3] || '') + '</b></div>';
				h += '<div class="cshand"><span class="dim">You</span>' + csCards(bj[0]) + '<b class="acc">' + (bj[2] || '') + '</b></div>';
				h += '<div class="row center wrap csacts">' + act('Hit', CA.HIT, 30) + act('Stand', CA.STAND, 31) +
					act('Double down', CA.DOUBLE, 32, { title: 'Double your bet, take one more card and stand' }) + '</div>';
			}
			// one slot, two lines kept: the tip, the dealer thinking, or how the game ended
			if (!c.live && c.result) h += '<p class="center csslot csres ' + (c.result === 1 ? 'good' : c.result === 2 ? 'bad' : '') + '">' +
				(c.result === 1 ? 'You won ' + num(c.won) + ' tokens' : c.result === 3 ? 'Your ' + num(c.won) + ' tokens back' : 'No win this time') + '</p>';
			else h += '<p class="center csslot dim small">' + (c.live && c.tip[1] ? '💡 ' + esc(c.tip[1]) : busy ? 'The dealer…' : '') + '</p>';
			h += '</div>';
		}

		if (!c.live) {
			h += sec(c.result ? 'Play again' : 'Games — stand by Yugi, the dealer');
			CS_GAMES.forEach(function (g) {
				h += '<div class="csgame"><div class="grow"><b>' + g[1] + '</b><small class="dim">' + g[2] + '</small></div>' +
					btn('Play', 'cs', g[0], { pri: c.result && c.game === g[0], dis: busy || c.tokens < cost }) + '</div>';
			});
			if (c.tokens < cost) h += '<p class="dim small">You need ' + num(cost) + ' tokens a game (30 at a new moon, 40 at a full moon; the prizes grow with it).</p>';
		}
		h += sec('Buy tokens from Kaiba — 10G each');
		h += '<div class="row wrap">' + [[10, 50], [100, 51], [1000, 52]].map(function (b) {
			return btn(num(b[0]) + ' · ' + num(b[0] * 10) + 'G', 'cs', b[1], { dis: busy || st.gold < b[0] * 1000 });
		}).join('') + '</div>';
		return h;
	}

	function toggleRow(label, a, v, on, title) {
		return '<button class="tog' + (on ? ' on' : '') + '" data-a="' + a + '"' + (v != null ? ' data-v="' + v + '"' : '') + (title ? ' title="' + esc(title) + '"' : '') + '><span>' + label + '</span><i></i></button>';
	}

	function settingsHTML() {
		var t = st.toggles;
		var h = sec('Movement') + '<div class="seg">' + ['Slow', 'Normal', 'Fast'].map(function (n, i) { return btn(n, 'speed', 2 - i, { on: st.speed === i, title: 'F' + (3 - i) }); }).join('') + '</div>';
		h += sec('Sound') + '<div class="row slider"><span>' + (cfg.volume === 0 ? '🔇' : cfg.volume < 50 ? '🔉' : '🔊') + '</span><input type="range" min="0" max="100" value="' + cfg.volume +
			'" data-in="volume"><span class="dim">' + cfg.volume + '%</span></div>';
		h += sec('Interface') + '<div class="row slider"><span>Size</span><input type="range" min="70" max="160" step="5" value="' + Math.round(cfg.ui * 100) +
			'" data-in="ui"><span class="dim">' + Math.round(cfg.ui * 100) + '%</span></div>';
		h += '<div class="row slider"><span>Chat text</span><input type="range" min="10" max="22" step="1" value="' + Math.round(cfg.chatFont * 10) +
			'" data-in="chatfont"><span class="dim">' + Math.round(cfg.chatFont * 100) + '%</span></div>';
		h += toggleRow('Map (bottom left)', 'mm', null, cfg.minimap, 'The 🗺️ Map button does the same');
		h += toggleRow('Backpack and gear always out (wide windows)', 'dock', null, cfg.dock, 'The bag and gear docked top left, vitals beside them, as on an iPad held sideways');
		h += toggleRow('Movable game area', 'gamefr', null, cfg.gameFrame, 'Move and resize the game\'s own picture (the playfield) like the panels');
		h += '<p class="dim small">Every panel: drag the dots top left to move it, the bottom left corner to resize it; double click either to put it back. ' +
			'Panels that pop up open where you last put them, and close only with their ✕.</p>';
		h += '<div class="row"><span class="grow"></span>' + btn('↺ Reset panel layout', 'resetfr', null, { title: 'Every panel back to its own place and size' }) + '</div>';
		h += sec('Display');
		h += toggleRow('Show names', 'tog', 6, t[3], 'F7') + toggleRow('Health bars', 'tog', 7, t[4], 'F8') + toggleRow('Health in %', 'tog', 3, t[0], 'F4') +
			toggleRow('Hide walls', 'tog', 5, t[2], 'F6');
		h += toggleRow('Show base values', 'tog', 4, t[1], 'F5');

		h += sec('Chat');
		h += toggleRow('Notify me of tells', 'notetells', null, cfg.notifyTells, 'A tell while this page is hidden shows as a notification');
		h += '<p class="dim small">A tell that comes in while this page is in the background or minimized shows as a notification; click it to answer. ' +
			(!notesOk() ? 'This browser doesn\'t offer notifications.' : Notification.permission === 'denied' ? 'The browser has notifications for this page turned off: allow them in its site settings.' :
			'The browser asks once whether the game may notify you.') + '</p>';
		h += toggleRow('Auto accept group invites', 'autogroup', null, cfg.autoGroup, 'When someone adds you to their group, add them back (#group)');
		h += '<p class="dim small">When someone adds you to their group, add them back (#group) so the group works both ways. Off: the Group tab gets a red dot instead.</p>';

		h += bgHTML();

		h += sec('Macros — the spell bar\'s last two buttons, two per page');
		cfg.macros.forEach(function (m, slot) {
			var open = editMacro === slot;
			h += '<div class="macro' + (open ? ' open' : '') + '"><div class="mhead" data-a="medit" data-v="' + slot + '" role="button"><div class="grow"><small class="dim">Page ' + (Math.floor(slot / 2) + 1) +
				' · ' + (slot % 2 ? 'second' : 'first') + (slot >= 4 ? ' (Companion page)' : '') + '</small><b class="acc">' + macroIcon(m) + ' ' + esc(m.name) + '</b><small class="dim">On ' + WHO_TEXT[m.who] + ': ' +
				(m.skills.length ? m.skills.map(skillName).map(esc).join(', ') : 'no skills') + (m.unselect ? ', then unselect' : '') + '</small></div><span class="dim">' + (open ? '▲' : '✎') + '</span></div>';
			if (open) {
				h += '<input class="txt" data-in="mname" maxlength="24" value="' + esc(m.name) + '" placeholder="Name">';
				h += '<small class="dim">First select (Target: whoever is selected now)</small><div class="seg">' + WHO_NAMES.map(function (n, i) { return btn(n, 'mwho', i, { on: m.who === i }); }).join('') + '</div>';
				h += '<small class="dim">Casts, in this order</small>';
				if (!m.skills.length) h += '<p class="dim small">No skills yet: add some below.</p>';
				m.skills.forEach(function (nr, i) {
					h += '<div class="row mskill"><span class="grow">' + (i + 1) + '. ' + esc(skillName(nr)) + '</span>' + btn('▲', 'mup', i, { dis: i === 0 }) +
						btn('▼', 'mdown', i, { dis: i === m.skills.length - 1 }) + btn('✕', 'mdel', i) + '</div>';
				});
				var can = st.skills.filter(function (s) { return s[8] && s[3] > 0 && s[7] >= 0 && s[7] !== LIGHT && m.skills.indexOf(s[7]) < 0; }).map(function (s) { return [s[7], s[1]]; });
				if (m.skills.indexOf(LIGHT) < 0) can.push([LIGHT, 'Light']);
				if (m.skills.length < 12 && can.length) {
					h += '<small class="dim">Add a skill</small><div class="adds">' + can.map(function (c) { return btn('+ ' + esc(c[1]), 'madd', c[0]); }).join('') + '</div>';
				}
				h += toggleRow('Unselect when done', 'munsel', null, m.unselect);
				var dflt = JSON.stringify(m) === JSON.stringify(MACRO_DEFAULTS[slot]);
				h += '<div class="row"><span class="grow"></span>' + btn('↺ Default', 'mreset', null, { dis: dflt }) + '</div>';
			}
			h += '</div>';
		});

		h += sec('Game') + '<div class="grid2">' + btn('✕ Close window', 'key', 27, { title: 'Esc' }) + btn('📷 Screenshot', 'key', 120, { title: 'F9' }) +
			btn('⛶ Fullscreen', 'full') + btn('🖥️ Classic layout', 'classic') + '</div>' +
			'<button class="m-btn danger wide" data-a="exit">🚪 Exit game</button>';
		h += sec('How to play') + '<div class="help">' +
			'<p><b>Mouse:</b> click the ground to walk, click things to use them, right click to look. <b>Shift</b>-click picks up / uses items, <b>' + CTRL_NAME + '</b>-click attacks (or gives what you hold), <b>Alt</b>-click selects a spell target. Wheel over the map zooms.</p>' +
			'<p><b>Keyboard:</b> just type to talk — Enter sends, ↑ brings back what you sent, Tab changes the chat tab, Esc closes the game\'s windows (panels close with their ✕). ' + CTRL_NAME + ' or ' + (MAC ? 'Option' : 'Alt') + ' + 1–5, Q–T, A–G, Z–B use the spell buttons (use ' + (MAC ? 'Option' : 'Alt') + ' for the ones your browser keeps, like ' + CTRL_NAME + '+W). F1–F3 speed, F4–F8 display, F9 screenshot. Ctrl or ' + (MAC ? 'Option' : 'Alt') + ' + ` (left of 1) swaps gear, as does Insert.</p>' +
			'<p><b>Items:</b> click to use (or to put down what you hold), Shift-click to take in hand, right click for the item card. Right click a skill to read it and copy it, then right click a spell button to put it there.</p>' +
			'<p><b>Touch:</b> tap to walk, hold the map for a menu, drag Select / Use / Attack onto the map, hold a slot to look at it (keep holding to take it), pinch to zoom.</p></div>';
		return h;
	}

	function sheetTitle(sheet) {
		switch (sheet) {
		case 'bag': return 'Bag';
		case 'hero': return 'Character';
		case 'settings': return 'Settings';
		case 'guide': return 'Gear Guide';
		case 'wps': return 'Waypoints';
		case 'tree': return st.tree && st.tree.which === 2 ? 'Contract Tree' : 'Skill Tree';
		case 'casino': return 'Casino';
		case 'note': return { 2: 'Welcome', 3: 'Tutorial', 4: 'Book' }[st.note && st.note.kind] || 'News';
		case 'shop': var sh = st.shp; return sh ? (sh.kind === 3 && st.bank ? 'Bank — ' + sh.name : sh.name || (sh.kind === 4 ? 'Blacksmith' : sh.kind === 3 ? 'Depot' : sh.kind === 2 ? 'Loot' : 'Shop')) : 'Shop';
		}
		return '';
	}

	// a panel's element (made when it opens: then where it was put last time)
	function sheetEl(name, make) {
		var s = $('.sheets [data-sheet="' + name + '"]');
		if (!s && make) {
			s = el('<section class="sheet" data-sheet="' + name + '" data-fr="sheet:' + name + '"><header><h2></h2>' +
				'<button class="m-btn x" data-close="' + name + '" title="Close">✕</button></header><div class="body"></div></section>');
			addGrips(s);
			$('.sheets').appendChild(s);
			raise(s);
		}
		return s;
	}

	function renderSheets() {
		$$('.sheets .sheet').forEach(function (s) { if (!isOpen(s.dataset.sheet)) s.parentNode.removeChild(s); });
		opened.forEach(function (name) {
			var s = sheetEl(name, true), made = !s._made;
			s._made = 1;
			renderSheet(name, s);
			if (made) applyFrame(s);
		});
	}

	function renderSheet(sheet, s) {
		var body = s.querySelector('.body'), ae = document.activeElement;
		// don't rebuild under a slider being dragged or a name being typed (a slider isn't
		// always focused while dragged, Safari: so the drag itself counts too)
		if ((sliding && sheet === 'settings') || (ae && body.contains(ae) && (ae.tagName === 'INPUT' || ae.tagName === 'SELECT'))) return;
		setHTML(s.querySelector('h2'), esc(sheetTitle(sheet)));
		var h = { bag: bagHTML, hero: heroHTML, settings: settingsHTML, guide: guideHTML, shop: shopHTML, note: noteHTML, wps: wpsHTML, tree: treeHTML, casino: casinoHTML }[sheet]();
		var top = sheet + (sheet === 'note' && st.note ? st.note.kind + '.' + st.note.nr + '.' + st.note.page : '') + (sheet === 'hero' ? heroTab : '') + (sheet === 'guide' ? guideTopic().cmd : '');
		setHTML(body, h);
		if (body._top !== top) { body._top = top; body.scrollTop = 0; }
	}

	/* ---------------- the look card and the item card ---------------- */
	function buildCards() {
		var c = $('.cards');
		c.addEventListener('click', function (e) {
			var b = e.target.closest('[data-card]');
			if (!b) return;
			var k = b.dataset.card;
			if (k === 'xitem') closeItemCard();
			else if (k === 'xlook') closeLookCard();
			else if (k === 'tell') { selectTab('dm:' + st.lk.name); focusChat(); }
			else if (k === 'act' && itemCard) {	// the card stays: only its ✕ closes it
				var a = itemCard.acts && itemCard.acts[+b.dataset.v];
				if (a) { a[1](); setTimeout(renderCards, 150); }
			}
		});
	}

	function renderCards() {
		if (!root || !st) return;
		var h = '', lc = $('.card.look'), ic = $('.card.item');
		if (lookCard) {
			var lk = st.lk;
			h += '<header><div class="portrait">' + img(lk.sprite) + '</div><div class="grow"><b>' + esc(lk.name || 'Someone') + '</b><div class="row">' +
				(lk.badge ? img(lk.badge, 'badge') : '') + '<small class="dim">' + esc(lk.rank) + '</small></div></div><button class="m-btn x" data-card="xlook" title="Close">✕</button></header>' +
				bar('hp', 'HP', lk.hp) + bar('end', 'End', lk.end) + bar('mana', 'Mana', lk.mana);
			if (lk.worn.some(function (w) { return w; })) {
				h += '<div class="gear small">' + SLOTS.map(function (s) {
					var nr = lk.worn[s[0]];
					return '<div class="slot' + (nr ? ' full' : '') + '" style="grid-column:' + s[2] + ';grid-row:' + s[3] + '" title="' + s[1] + '">' + (nr ? img(nr) : '') + '</div>';
				}).join('') + '</div>';
			}
			if (lookCard.lines && lookCard.lines.length) h += '<div class="desc">' + lookCard.lines.map(function (l) { return '<div style="color:' + (COLORS[l.font] || COLORS[1]) + '">' + (esc(l.text) || '&nbsp;') + '</div>'; }).join('') + '</div>';
			if (lk.name && st.name !== lk.name) h += '<div class="row">' + '<button class="m-btn" data-card="tell">✉︎ Talk to ' + esc(lk.name) + '</button></div>';
		}
		setHTML(lc.firstChild, h);
		h = '';
		if (itemCard) {
			var acts = cardActions(itemCard);
			itemCard.acts = acts;
			h += '<header>' + (itemCard.sprite ? img(itemCard.sprite) : '') + '<b class="grow">' + esc(itemCard.title || 'Item') +
				'</b><button class="m-btn x" data-card="xitem" title="Close">✕</button></header><div class="desc">' +
				itemCard.lines.map(function (l) { return '<div style="color:' + (COLORS[l.font] || COLORS[1]) + '">' + (esc(l.text) || '&nbsp;') + '</div>'; }).join('') + '</div>';
			if (acts.length) h += '<div class="row wrap">' + acts.map(function (a, i) { return '<button class="m-btn" data-card="act" data-v="' + i + '">' + esc(a[0]) + '</button>'; }).join('') + '</div>';
		}
		setHTML(ic.firstChild, h);
		[[lc, lookCard], [ic, itemCard]].forEach(function (c) {
			var was = !c[0].classList.contains('hidden');
			c[0].classList.toggle('hidden', !c[1]);
			if (c[1] && !was) { raise(c[0]); applyFrame(c[0]); }	// opens where it was put last time
		});
		layoutSoon();
	}

	/* ================================================================ layout */

	var layoutTimer = 0;
	function layoutSoon() { if (!layoutTimer) layoutTimer = requestAnimationFrame(layout); }
	function layout() {
		layoutTimer = 0;
		if (!root || root.classList.contains('hidden')) return;
		var wasNarrow = narrow;
		narrow = innerWidth < 760;
		root.classList.toggle('narrow', narrow);
		if (narrow !== wasNarrow) { setTalk(false); renderMini(); }
		// room for the docked bag and gear left of the vitals, and the chat right of them
		var rem = 10 * cfg.ui, wasWide = wide;
		wide = cfg.dock && !narrow && innerWidth >= 120 * rem && innerHeight >= 58 * rem;
		root.classList.toggle('wide', wide);
		if (wide !== wasWide) renderAll();
		var dock = $('.dock');
		dock.classList.toggle('hidden', !wide);
		$('.minimap').classList.toggle('hidden', !cfg.minimap);

		// every panel where it was put (the window may have changed: they stay inside it)
		$$('[data-fr]').forEach(applyFrame);

		var dr = wide ? dock.getBoundingClientRect() : null;
		if (wide) root.style.setProperty('--dock-right', Math.round(dr.right) + 'px');
		var hud = $('.hud').getBoundingClientRect(), sb = $('.spellbar').getBoundingClientRect(), acts = $('.acts').getBoundingClientRect();
		var top = Math.round(hud.bottom + 8), bottom = Math.round(innerHeight - sb.top + 8);
		// (where the panels go by default: below the vitals, above the spell bar)
		if (hud.top > innerHeight / 2) top = Math.round(8 + 2 * rem);
		if (sb.top + sb.height / 2 < innerHeight / 2 || sb.width < innerWidth / 2) bottom = 8;
		root.style.setProperty('--below-hud', top + 'px');
		root.style.setProperty('--above-bar', bottom + 'px');
		// the chat sits right of the vitals, below the panel buttons
		var tb = $('.topbar').getBoundingClientRect();
		root.style.setProperty('--below-top', Math.round(tb.bottom + 6) + 'px');
		root.style.setProperty('--right-of-hud', Math.round(hud.right + (narrow ? 8 : 10)) + 'px');
		// a small window: the chat's corner is as tall as the vitals, and ends above the action buttons
		if (narrow) {
			var vt = $('.vitals').getBoundingClientRect(), end = acts.width ? Math.min(vt.bottom, acts.top - 8) : vt.bottom;
			root.style.setProperty('--corner-h', Math.round(Math.max(56, end - vt.top)) + 'px');
		}

		// a panel nobody placed yet opens left (right of the docked bag); the cards beside it
		var sx = wide ? Math.round(dr.right + rem) : 8, sw = Math.min(56 * rem, innerWidth - 16 - 10 * rem);
		root.style.setProperty('--sheet-x', sx + 'px');
		var right = !NO_ACTS && acts.width ? acts.left : innerWidth;
		root.style.setProperty('--card-x', (sx + sw + 8 + 38 * rem < right ? sx + sw + 8 : sx + 4 * rem) + 'px');
		root.style.setProperty('--card-y', top + 'px');
		// several open that nobody placed: each a step lower and to the right, so none hides another
		var k = 0;
		$$('.sheets .sheet').concat($$('.cards .card')).forEach(function (f) {
			if (f.classList.contains('hidden') || (geo[f.dataset.fr] && hasPos(geo[f.dataset.fr]))) return;
			f.style.margin = narrow ? '' : (k * 2.4 * rem) + 'px 0 0 ' + (k * 2.4 * rem) + 'px';
			k++;
		});

		applyGame();
		if (st) renderSpells();

		// keep the game's own windows (skill tree, blacksmith) clear of the interface (in the map's own points)
		if (M._mobile_set_inset) {
			var cr = M.canvas.getBoundingClientRect(), half = function (v, m) { return Math.max(0, Math.min(Math.round(v), Math.round(m / 2))); };
			var ri = !NO_ACTS && acts.width && acts.left + acts.width / 2 > innerWidth / 2 ? cr.right - acts.left + 8 : 8;
			var bi = sb.top + sb.height / 2 > innerHeight / 2 && sb.width > innerWidth / 2 ? cr.bottom - sb.top + 8 : 8;
			var li = wide && dr.width && dr.left < innerWidth / 3 ? dr.right + 8 - cr.left : 0;
			$$('.sheets .sheet').forEach(function (s) { var r = s.getBoundingClientRect(); if (r.left - cr.left < 60) li = Math.max(li, r.right + 8 - cr.left); });
			M._mobile_set_inset(half(ri, cr.width), half(bi, cr.height));
			if (M._mobile_set_inset_left) M._mobile_set_inset_left(half(li, cr.width));
		}
	}

	/* ================================================================ panels you can move and resize
	 *
	 * Every panel has a square of nine dots top left (drag: move it) and a corner bottom left (drag:
	 * resize it; its top right corner stays put). The panels that come and go (Bag, Character, the
	 * shop, the look and item cards...) open again where they were put. A place is kept from the
	 * nearer edges of the window, so a panel at the right or the bottom stays there when the window
	 * changes size. Double click the dots: back to its own place; the corner: its own size.
	 * Settings > Movable map does the same for the map itself (the game's canvas). A phone-sized
	 * window keeps its fixed layout. Kept in the browser: tlg.frames, { panel: { l|r, t|b, w, h } }. */
	var geo = load('frames', {});
	if (!geo || typeof geo !== 'object') geo = {};
	(function () {	// the chat's size from before every panel could be resized
		var w = load('chatW', 0), h = load('chatH', 0);
		if ((w || h) && !geo.chat) { geo.chat = {}; if (w) geo.chat.w = w; if (h) geo.chat.h = h; store('frames', geo); }
		if (w || h) { store('chatW', 0); store('chatH', 0); }
	})();

	function addGrips(f) {
		f.insertAdjacentHTML('beforeend', '<i class="fr-move" title="Drag to move · double click: back to its place"></i>' +
			'<i class="fr-size" title="Drag to resize · double click: back to its size"></i>');
	}
	function frameOpt(id) {
		var k = id.split(':')[0];
		return {
			wOnly: k === 'hud' || k === 'topbar' || k === 'acts' || k === 'gear',	// its height is its contents'
			keepH: k === 'sheet' || k === 'game',	// moved, it keeps the height it had (by default the window gives it)
			minW: { chat: 260, spellbar: 90, hud: 180, acts: 70, minimap: 100, game: 240, topbar: 70 }[k] || 160,
			minH: { spellbar: 50, minimap: 80, game: 180 }[k] || 100
		};
	}
	function hasPos(g) { return !!g && (g.l != null || g.r != null); }
	function place(g, w, h) {
		var x = g.l != null ? g.l : innerWidth - g.r - w, y = g.t != null ? g.t : innerHeight - g.b - h;
		return { x: Math.round(Math.max(0, Math.min(x, innerWidth - w))), y: Math.round(Math.max(0, Math.min(y, innerHeight - h))) };
	}
	function anchored(x, y, w, h) {
		var a = {};
		if (x + w / 2 > innerWidth / 2) a.r = Math.round(innerWidth - x - w); else a.l = Math.round(x);
		if (y + h / 2 > innerHeight / 2) a.b = Math.round(innerHeight - y - h); else a.t = Math.round(y);
		return a;
	}

	function applyFrame(f) {
		var id = f.dataset.fr, g = geo[id], s = f.style;
		if (id === 'game') { applyGame(); return; }
		if (narrow || !g) {
			s.position = s.left = s.top = s.right = s.bottom = s.width = s.height = s.maxWidth = s.maxHeight = '';
			if (id !== 'spellbar') f.classList.remove('sized');
			return;
		}
		var h = g.h && !(id === 'pack' && cfg.packFolded) ? g.h : 0;
		s.width = g.w ? g.w + 'px' : ''; s.maxWidth = g.w ? 'none' : '';
		s.height = h ? h + 'px' : ''; s.maxHeight = h ? 'none' : '';
		f.classList.toggle('sized', !!h);
		if (!hasPos(g)) { s.position = s.left = s.top = s.right = s.bottom = ''; return; }
		var w = f.offsetWidth, ht = f.offsetHeight;
		if (!w && !ht) return;	// hidden: placed when it shows
		var p = place(g, w, ht);
		s.position = 'fixed'; s.left = p.x + 'px'; s.top = p.y + 'px'; s.right = s.bottom = 'auto'; s.margin = '0';
		if (!h) s.maxHeight = Math.max(120, innerHeight - p.y - 8) + 'px';
	}

	// the map: the game's canvas, full window unless Settings > Movable map and it was moved or resized
	var cvSize = '';
	function applyGame() {
		var cv = M.canvas, s = cv.style, gf = root && $('.gamefr'), g = geo.game;
		var on = !!root && live() && cfg.gameFrame && !narrow;
		if (on && g && g.w && g.h) {
			var w = Math.min(g.w, innerWidth), h = Math.min(g.h, innerHeight), p = place(g, w, h);
			s.position = 'fixed'; s.left = p.x + 'px'; s.top = p.y + 'px'; s.width = w + 'px'; s.height = h + 'px';
		} else s.position = s.left = s.top = s.width = s.height = '';
		var r = cv.getBoundingClientRect();
		if (gf) {
			gf.classList.toggle('hidden', !on);
			gf.style.left = r.left + 'px'; gf.style.top = r.top + 'px'; gf.style.width = r.width + 'px'; gf.style.height = r.height + 'px';
		}
		// SDL sizes its window to the canvas' css size when the browser window changes: tell it
		var sz = Math.round(r.width) + 'x' + Math.round(r.height);
		if (sz !== cvSize) { cvSize = sz; window.dispatchEvent(new Event('resize')); }
	}
	// a point in the page -> in the map's window (the game's points), and back
	function cvOff() { var r = M.canvas.getBoundingClientRect(); return { x: r.left, y: r.top }; }

	// the panel clicked comes to the front (menus and notices stay above them all)
	var zs = [];
	function raise(f) {
		if (!f || zs[zs.length - 1] === f) return;
		zs = zs.filter(function (x) { return x !== f && x.isConnected; });
		zs.push(f);
		zs.forEach(function (x, i) { x.style.zIndex = 2 + i; });
	}

	function buildFrames() {
		var d = null;
		root.addEventListener('pointerdown', function (e) {
			var f = e.target.closest('[data-fr]');
			if (f) raise(f);
			var gr = e.target.closest('.fr-move,.fr-size');
			if (!gr || e.button !== 0 || narrow) return;
			e.preventDefault(); e.stopPropagation();
			f = gr.parentNode;
			gr.setPointerCapture(e.pointerId);
			d = { id: e.pointerId, f: f, key: f.dataset.fr, move: gr.classList.contains('fr-move'), x: e.clientX, y: e.clientY,
				r: f.getBoundingClientRect(), o: frameOpt(f.dataset.fr), on: false };
		}, true);
		root.addEventListener('pointermove', function (e) {
			if (!d || e.pointerId !== d.id) return;
			var dx = e.clientX - d.x, dy = e.clientY - d.y, r = d.r, old = geo[d.key] || {}, g;
			if (!d.on && Math.abs(dx) + Math.abs(dy) < 4) return;	// a click (or the first of a double click) isn't a move
			d.on = true;
			d.f.classList.add('moving');
			if (d.move) {
				var x = Math.max(0, Math.min(r.left + dx, innerWidth - r.width)), y = Math.max(0, Math.min(r.top + dy, innerHeight - r.height));
				g = anchored(x, y, r.width, r.height);
				g.w = old.w || Math.round(r.width);	// keeps its size where it goes
				if (old.h || d.o.keepH) g.h = old.h || Math.round(r.height);
			} else {
				var w = Math.round(Math.max(d.o.minW, Math.min(r.width - dx, r.right)));
				var h = d.o.wOnly ? r.height : Math.round(Math.max(d.o.minH, Math.min(r.height + dy, innerHeight - r.top)));
				g = anchored(r.right - w, r.top, w, h);
				g.w = w;
				if (!d.o.wOnly) g.h = h;
			}
			geo[d.key] = g;
			applyFrame(d.f);
			if (d.key === 'spellbar' && st) renderSpells();
			layoutSoon();
		});
		function end(e) {
			if (!d || e.pointerId !== d.id) return;
			d.f.classList.remove('moving');
			if (d.on) store('frames', geo);
			d = null;
			layoutSoon();
		}
		root.addEventListener('pointerup', end);
		root.addEventListener('pointercancel', end);
		root.addEventListener('dblclick', function (e) {
			var gr = e.target.closest('.fr-move,.fr-size');
			if (!gr) return;
			var f = gr.parentNode, k = f.dataset.fr, g = geo[k];
			if (!g) return;
			if (gr.classList.contains('fr-move')) delete geo[k];
			else { delete g.w; delete g.h; if (!hasPos(g)) delete geo[k]; }
			store('frames', geo);
			applyFrame(f);
			if (k === 'spellbar' && st) renderSpells();
			layoutSoon();
		});
	}

	/* ================================================================ rendering and polling */

	function renderAll() {
		if (!st) return;
		renderHud();
		renderSpells();
		renderActs();
		if (pressing) { pendingRender = true; return; }
		renderDock();
		renderSheets();
		if (lookCard || itemCard) renderCards();
		layoutSoon();
	}

	var lookSeen = null, shopWas = false, noteWas = false, wpsWas = false, treeWas = false, casinoSeq = -1, dockT = 0;
	function poll() {
		if (!root || root.classList.contains('hidden') || !M.ccall) return;
		var j = cstr('ui_state');
		if (j && j !== stJson) {
			var s;
			try { s = JSON.parse(j); } catch (e) { s = null; }
			if (s) {
				stJson = j;
				st = s;
				bgSync();
				gameState();
				renderAll();
			}
		}
		finishGuide();
		trackPoll();
		pollLog();
		var now = Date.now();
		if (cfg.minimap && now - dockT > 400 && !$('.minimap').classList.contains('hidden')) { dockT = now; drawMinimap($('.minimap canvas'), dockSize); }
	}

	// what the new state opens or closes by itself
	function gameState() {
		if (st.quests[1] !== quests.seq) {
			var ql = cjson('ui_quests');
			if (ql) quests = { seq: ql.seq, me: ql.me, list: (ql.list || []).map(quest), contract: ql.contract || null, chal: ql.chal || null };
		}
		if (st.poles && st.poles[1] !== poles.seq) {
			var pl = cjson('ui_poles');
			if (pl) { poles = polesFrom(pl); notePoleRead(poles); }
		}
		// at login: the poles read once, quietly, as the "before" finds are told from (mobile_ui.c pole_tell)
		if (st.name && poleBaseAsked !== st.name) { poleBaseAsked = st.name; q(A.POLES, 2); }
		// looked at someone: the look card
		var seq = st.lk.seq;
		if (lookSeen != null && seq !== lookSeen && seq) {
			lookCard = { seq: seq, at: Date.now(), lines: [] };
			// a right click's text came before the look itself: it was about them, not an item
			if (itemCard && itemCard.map && Date.now() - itemCard.at < 2500) { lookCard.lines = itemCard.lines; lookCard.forLines = true; itemCard = null; }
		}
		lookSeen = seq;
		// the bank turned something down (mobile_ui.c bank_note)
		if (st.bank) {
			if (bankNote >= 0 && st.bank.note[0] !== bankNote && st.bank.note[1]) hint('🏦 ' + st.bank.note[1]);
			bankNote = st.bank.note[0];
		}
		// a shop, grave or depot, a notice or the waypoints opened (or the game closed them)
		var shopOpen = !!st.shp, noteOpen = !!st.note, wpsOpen = !!st.wps, treeOpen = !!st.tree, now = [];
		if (shopOpen && !shopWas) now.push('shop');
		var shopName = shopOpen ? st.shp.name : '';
		if (shopName !== pickShop) { pickShop = shopName; pickOn = false; picks = {}; }	// another shop, or closed
		if (wpsOpen && !wpsWas) now.push('wps');
		if (treeOpen && !treeWas) now.push('tree');
		// a casino game started (from the panel or typed in the chat): its table
		if (st.casino && casinoSeq >= 0 && st.casino.seq !== casinoSeq && !isOpen('casino')) now.push('casino');
		if (st.casino) casinoSeq = st.casino.seq;
		if (noteOpen && !noteWas) now.push('note');
		shopWas = shopOpen; noteWas = noteOpen; wpsWas = wpsOpen; treeWas = treeOpen;
		gameSwitch = true;
		// the game closed its window: its panel has nothing left to show
		if (!shopOpen) closeSheet('shop');
		if (!noteOpen) closeSheet('note');
		if (!wpsOpen) closeSheet('wps');
		if (!treeOpen) closeSheet('tree');
		now.forEach(function (n) { openSheet(n); endAssign(); vibrate(15); });
		gameSwitch = false;
	}

	/* ================================================================ keyboard and mouse */

	function typing(t) { return t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable); }
	// On a Mac, Cmd is Ctrl too: Ctrl-click is the Mac's right click there, and Cmd sits where Windows has Ctrl
	function ctrl(e) { return e.ctrlKey || (MAC && e.metaKey); }
	function mods(e) { return (e.shiftKey ? SHIFT : 0) | (ctrl(e) ? CTRL : 0) | (e.altKey ? ALT : 0); }
	var lastMods = -1;
	function reportMods(m) { if (m !== lastMods && M._web_set_mods) { lastMods = m; M._web_set_mods(m); } }

	// the spell keys: Digit1..5, KeyQ..T, KeyA..G, KeyZ..B (where they sit, whatever the layout)
	function spellIndex(code) {
		var k = /^Digit([1-5])$/.exec(code);
		if (k) return +k[1] - 1;
		k = /^Key([A-Z])$/.exec(code);
		return k ? KEYS.indexOf(k[1], 5) : -1;
	}

	function escape() {
		if (document.querySelector('.m-backdrop')) { closeMenu(); return; }
		if (assign) { endAssign(); return; }
		if (root.classList.contains('drawer')) { root.classList.remove('drawer'); return; }
		if (talk) { setTalk(false); return; }
		q(A.KEY, 27);	// the game: stop, close its windows (the panels close only with their ✕)
	}

	function buildKeys() {
		// The page keeps the keyboard: the game canvas never gets it (SDL listens there),
		// so nothing is typed twice. Keys the game uses go to it through ui_queue.
		window.addEventListener('keydown', function (e) {
			reportMods(mods(e));
			if (!live()) return;
			var t = e.target, inChat = t === chatInput(), m = mods(e) & (CTRL | ALT);
			if (/^(Shift|Control|Alt|Meta)$/.test(e.key)) { if (e.key === 'Alt') e.preventDefault(); return; }

			// spell buttons: Alt + key always; Ctrl (on a Mac Cmd too) + key, also while the chat box has
			// the focus (it keeps it after you talk), except its editing keys when they have something to
			// do (select all, copy, cut, undo with text in it; paste always) and in other text fields
			var si = spellIndex(e.code), copying = e.code === 'KeyC' && String(getSelection()).length > 0;
			var editing = typing(t) && (!inChat || e.code === 'KeyV' || (/^Key[ACXZ]$/.test(e.code) && t.value !== ''));
			if (si >= 0 && (e.altKey || (ctrl(e) && !editing && !copying))) {
				e.preventDefault(); e.stopPropagation();
				if (!e.repeat) q(A.XBUTTON, si, 0);
				return;
			}
			if (e.metaKey) return;	// other Cmd shortcuts are the browser's
			// Ctrl or Alt + ` (the key left of 1; IntlBackslash on some Mac keyboards): swap gear sets, also while in the chat box.
			// Not both at once: that is AltGr, which types something on some layouts
			if ((e.code === 'Backquote' || e.code === 'IntlBackslash') && e.ctrlKey !== e.altKey && !e.shiftKey) {
				e.preventDefault(); e.stopPropagation();
				if (!e.repeat) { q(A.GEARSWAP); }
				return;
			}
			var f = /^F([1-9]|10)$/.exec(e.key);	// F11 / F12 stay the browser's (fullscreen, developer tools)
			if (f) {
				e.preventDefault(); e.stopPropagation();
				if (!e.repeat) q(A.KEY, 111 + +f[1]);
				return;
			}
			if (e.key === 'Escape') { if (inChat) return; e.preventDefault(); e.stopPropagation(); escape(); return; }
			if (typing(t)) return;	// the chat box (or a field in a panel) handles the rest
			e.stopPropagation();
			if (e.key === 'Insert') { e.preventDefault(); q(A.KEY, 45); return; }
			if (e.key === 'Enter') { e.preventDefault(); focusChat(); return; }
			if (e.key === 'PageUp' || e.key === 'PageDown') { e.preventDefault(); var lg = $('.chat-log'); lg.scrollTop += (e.key === 'PageUp' ? -1 : 1) * lg.clientHeight * 0.85; return; }
			if (e.key === 'ArrowUp' && !m) { e.preventDefault(); focusChat(); chatInput().dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp' })); return; }
			// anything typed goes into the chat box: focus it now and the key lands there
			if (e.key.length === 1 && !m) focusChat();
		}, true);
		window.addEventListener('keyup', function (e) {
			reportMods(mods(e));
			if (!live()) return;
			if (e.key === 'Alt') e.preventDefault();	// no browser menu bar
			if (!typing(e.target)) e.stopPropagation();
		}, true);
		window.addEventListener('keypress', function (e) { if (live() && !typing(e.target)) e.stopPropagation(); }, true);
		window.addEventListener('blur', function () { reportMods(0); });
		['pointerdown', 'pointermove', 'wheel'].forEach(function (ev) {
			window.addEventListener(ev, function (e) { reportMods(mods(e)); }, { capture: true, passive: true });
		});

		var cv = M.canvas;
		// clicking the map leaves the chat box (what you typed stays: type on to finish it)
		cv.addEventListener('pointerdown', function (e) {
			if (!live()) return;
			if (typing(document.activeElement)) document.activeElement.blur();
			root.classList.remove('drawer');
			setTalk(false);
			// a right click: if it looks at something (the game counts the looks it sends), its text goes on a card
			if (e.button === 2) lookAsked = { sprite: 0, source: null, at: Date.now(), map: true, looks: M._ui_map_looks ? M._ui_map_looks() : -1 };
		}, true);
		cv.addEventListener('focus', function () { if (live()) cv.blur(); });
		// the wheel over the map zooms (over a game window it scrolls it)
		var wheelAcc = 0;
		window.addEventListener('wheel', function (e) {
			if (!live() || e.target !== cv) return;
			var o = cvOff();
		if (M._ui_cursor_ok && !M._ui_cursor_ok(e.clientX - o.x, e.clientY - o.y)) return;
			e.preventDefault(); e.stopPropagation();
			wheelAcc += e.deltaMode ? e.deltaY * 40 : e.deltaY;
			while (Math.abs(wheelAcc) >= 100) { M._mobile_cmd(wheelAcc > 0 ? 61 : 60); wheelAcc -= wheelAcc > 0 ? 100 : -100; }
		}, { capture: true, passive: false });
	}

	function live() { return root && !root.classList.contains('hidden'); }

	/* ================================================================ fullscreen, classic layout, show / hide */

	// Fullscreen: ask for the spell keys (Keyboard Lock, Chrome / Edge) so that Cmd + 1-5, Cmd+W,
	// Cmd+T (Ctrl+W... elsewhere) reach the game instead of switching or closing tabs. Only a page
	// in fullscreen may; the lock ends with it. Esc still leaves fullscreen (it isn't locked).
	document.addEventListener('fullscreenchange', function () {
		var kb = navigator.keyboard;
		if (!kb || !kb.lock || !live()) return;
		if (document.fullscreenElement) kb.lock(KEYS.split('').map(function (c) { return /\d/.test(c) ? 'Digit' + c : 'Key' + c; })).catch(function () {});
		else if (kb.unlock) kb.unlock();
	});

	function fullscreen() {
		var e = document.documentElement, req = e.requestFullscreen || e.webkitRequestFullscreen;
		if (document.fullscreenElement) { document.exitFullscreen(); return; }
		if (req) Promise.resolve(req.call(e, { navigationUI: 'hide' })).then(function () {
			if (screen.orientation && screen.orientation.lock) screen.orientation.lock('landscape').catch(function () {});
		}).catch(function () {});
	}

	/* ---------------- bundles: the settings that go with a character (launcher.c bundle_save / bundle_load) ----------------
	 * The same keys in every client (GameModel.swift / .kt bundleSettings, applyBundle): here volume and
	 *   macros: [{name, who, skills, unselect}]
	 * Only what this client has: a bundle from another one may hold more, which is left alone. */
	M.tlgBundleOut = function () {
		return JSON.stringify({ volume: +cfg.volume, macros: cfg.macros });
	};
	M.tlgBundleIn = function (json) {
		var b;
		try { b = JSON.parse(json); } catch (e) { return; }
		if (!b || typeof b !== 'object') return;
		if (typeof b.volume === 'number') { cfg.volume = b.volume; store('volume', b.volume); }
		if (Array.isArray(b.macros) && b.macros.length === MACRO_DEFAULTS.length) {
			cfg.macros = b.macros.map(function (m, i) {
				return m && typeof m.name === 'string' && Array.isArray(m.skills) ?
					{ name: m.name.slice(0, 24), who: m.who | 0, skills: m.skills.map(Number).slice(0, 12), unselect: !!m.unselect } :
					JSON.parse(JSON.stringify(MACRO_DEFAULTS[i]));
			});
			saveMacros();
		}
		setVolume();
	};

	/* ================================================================ quest guide
	 * As in the apps (GameModel.swift / .kt: QuestMark, recordQuest, trackTap, trackPoll): the Quests
	 * tab's Record switch saves where a quest's giver and item are, and the steps on the way to the
	 * item (a hole, a door...); Track points an arrow at the item (step by step), then at the giver,
	 * and marks them on the minimap. The login form exports and imports the records: the same JSON
	 * file in every client ({format: "tlg-quest-marks", version: 1, exported, count, marks}). */
	// The locations in use: the game's defaults (qdef, the login form's Use default quest data) or the
	// player's own, kept as 'questMarks'. Any change (saveMarks) makes them the player's own.
	var qown = load('questMarks', []);
	if (!Array.isArray(qown)) qown = [];
	var qdefaults = [];	// web/dist/quest-marks.json, once fetched
	var qdef = load('questDefault', null);	// null: not chosen yet, on once the defaults arrive unless the player has their own
	if (qdef === null && qown.length) qdef = false;
	var qmarks = qdef === false ? qown : [];
	var qrec = !!load('questRecord', false);
	var qdone = !!load('questShowDone', false);	// the Quests tab's Show done
	var qtr = load('questTrack', null);	// what's tracked: {key, giver, step (index into the item's route)}
	var track = null;	// what the arrow shows: {key, giver, step, steps, title, dist, angle, next, me, points}

	// a quest's guide is its giver's: every quest from the same giver (Inga's four, Faiza's three, a Lab's two ...)
	// shares the same records; a pole or shrine (no giver) is its own (as GameModel.swift / .kt QuestMark.key)
	function qkey(rank, who, place, reward) { return who ? ['giver', who, place].join('|') : [rank, who, place, reward].join('|'); }
	function qkeyOf(x) { return qkey(x.rankName, x.kind === 'unknown' ? '' : x.who, x.place, x.reward); }
	function mkey(m) { return qkey(m.rank, m.who, m.place, m.reward); }
	// after every change (Record, undo, Import, Clear): saved as the player's own; if the defaults were
	// in use, they are where the change started from, and Use default quest data turns off
	function saveMarks() {
		store('questMarks', qmarks);
		if (qdef !== false) { qdef = false; store('questDefault', false); }
	}
	function uuid() {
		try { if (crypto.randomUUID) return crypto.randomUUID().toUpperCase(); } catch (e) {}
		return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
			var r = Math.random() * 16 | 0; return (c === 'x' ? r : (r & 3 | 8)).toString(16);
		}).toUpperCase();
	}
	function isoNow() { return new Date().toISOString().replace(/\.\d+Z$/, 'Z'); }	// as iOS writes it: no fractions
	function markCount(key, kind) { return qmarks.filter(function (m) { return m.kind === kind && mkey(m) === key; }).length; }
	function markKinds(key) {
		var k = { item: false, giver: false };
		qmarks.forEach(function (m) { if (mkey(m) === key) { if (m.kind === 'item') k.item = true; else if (m.kind === 'giver') k.giver = true; } });
		return k;
	}
	function whereAmI() {
		var o = cjson('ui_where');
		return o && o.x != null ? o : null;
	}

	// the Record buttons: where you stand (and who you have selected) as the quest's giver, item or next step
	function recordQuest(x, kind) {
		var o = whereAmI();
		if (!o) { hint('Can\'t tell where you are'); return; }
		var key = qkeyOf(x), seen = !!o.t && kind !== 'step';
		var m = { id: uuid(), kind: kind, rank: x.rankName, who: x.kind === 'unknown' ? '' : x.who, place: x.place, reward: x.reward,
			x: o.x, y: o.y, character: st ? st.name : '', time: isoNow() };
		if (seen) { m.npc = o.t; m.npcX = o.tx; m.npcY = o.ty; }
		if (kind === 'step') m.step = qmarks.reduce(function (n, k) { return mkey(k) === key && k.step ? Math.max(n, k.step) : n; }, 0) + 1;
		qmarks.push(m);
		saveMarks();
		vibrate(15);
		var at = seen ? m.npc + ' at ' + m.npcX + ', ' + m.npcY : m.x + ', ' + m.y;
		var what = x.rankName === 'Pole' || x.rankName === 'Shrine' ? x.rankName : 'Item';
		hint(kind === 'step' ? 'Step ' + m.step + ' to the ' + what.toLowerCase() + ' saved: ' + at : (kind === 'item' ? what : 'Giver') + ' saved: ' + at);
	}
	function undoMark(x) {
		var key = qkeyOf(x);
		for (var i = qmarks.length - 1; i >= 0; i--) {
			if (mkey(qmarks[i]) !== key) continue;
			var gone = qmarks.splice(i, 1)[0];
			saveMarks();
			hint('Removed the ' + gone.kind + ' saved at ' + gone.x + ', ' + gone.y);
			return;
		}
	}

	// the Quests tab: Record's buttons, and Track for a quest with recorded places
	function questToolsHTML(x, i) {
		var key = qkeyOf(x), h = '';
		if (qrec) {
			var g = markCount(key, 'giver'), s = markCount(key, 'step'), it = markCount(key, 'item');
			h += '<div class="row wrap qtools">' + btn('📍 Giver' + (g ? ' · ' + g : ''), 'qgiver', i, { on: g > 0, title: 'Save where you stand (and who you have selected) as its giver' }) +
				btn('🪜 Step' + (s ? ' · ' + s : ''), 'qstep', i, { on: s > 0, title: 'A place on the way to the item (a hole, a door...): record them in order, then the item' }) +
				btn('📦 Item' + (it ? ' · ' + it : ''), 'qitem', i, { on: it > 0, title: 'Save where you stand as where its item is' }) +
				'<span class="grow"></span>' + (g + s + it ? btn('↶', 'qundo', i, { title: 'Take back the last one' }) : '') + '</div>';
		}
		var k = markKinds(key);
		if (k.item || k.giver) {
			var on = qtr && qtr.key === key, t = on ? track : null;
			var label = !on ? '🧭 Track' + (k.item ? '' : ' giver') : qtr.giver ? '🧭 Giver · click to stop'
				: t && t.step > 0 ? '🧭 Step ' + t.step + ' of ' + t.steps + ' · click to skip'
				: k.giver ? '🧭 Item · click for the giver' : '🧭 Item · click to stop';
			h += '<div class="row qtools">' + btn(label, 'qtrack', i, { on: on }) + '</div>';
		}
		return h;
	}

	// the item's way: its steps in order (a list of tiles per number: several people may have
	// recorded the same step), then the item; [] when no item is recorded
	function itemRoute(key) {
		var marks = qmarks.filter(function (m) { return mkey(m) === key; });
		var items = marks.filter(function (m) { return m.kind === 'item'; }).map(function (m) { return [m.x, m.y]; });
		if (!items.length) return [];
		var by = {};
		marks.forEach(function (m) { if (m.kind === 'step') (by[m.step || 1] = by[m.step || 1] || []).push([m.x, m.y]); });
		return Object.keys(by).map(Number).sort(function (a, b) { return a - b; }).map(function (n) { return by[n]; }).concat([items]);
	}
	// the giver's own tile when they were selected, else where the recorder stood
	function giverSpots(key) {
		return qmarks.filter(function (m) { return mkey(m) === key && m.kind === 'giver'; })
			.map(function (m) { return [m.npcX != null ? m.npcX : m.x, m.npcY != null ? m.npcY : m.y]; });
	}
	function tiles(a, b) { return Math.max(Math.abs(a[0] - b[0]), Math.abs(a[1] - b[1])); }

	// Track (and a click on the arrow): the item, from its first step (each click skips one),
	// then the giver, then stop. A quest with no item recorded goes straight to the giver.
	function trackTap(key) {
		var k = markKinds(key);
		if (!qtr || qtr.key !== key) {
			if (!k.item && !k.giver) return;
			qtr = { key: key, giver: !k.item, step: 0 };
		} else if (!qtr.giver && qtr.step < itemRoute(key).length - 1) {
			qtr.step++;
		} else if (!qtr.giver && k.giver) {
			qtr.giver = true;
		} else {
			trackStop();
			return;
		}
		store('questTrack', qtr);
		vibrate(10);
		track = null;
		trackPoll();
	}
	function trackStop() {
		qtr = null; track = null;
		store('questTrack', null);
		renderTrack();
		renderAll();
	}

	// every poll: the arrow to the nearest record of what's next; reaching a step goes on to the next
	function trackPoll() {
		if (!qtr) { if (track) { track = null; renderTrack(); } return; }
		var key = qtr.key, route = itemRoute(key), givers = giverSpots(key);
		if (!qtr.giver && !route.length) { if (!givers.length) { trackStop(); return; } qtr.giver = true; }
		if (qtr.giver && !givers.length) { trackStop(); return; }
		if (qtr.step >= route.length) qtr.step = Math.max(route.length - 1, 0);
		var spots = qtr.giver ? givers : route[qtr.step];
		var o = st ? whereAmI() : null, me = o ? [o.x, o.y] : null;
		var target = spots[0];
		if (me) spots.forEach(function (p) { if (tiles(p, me) < tiles(target, me)) target = p; });
		var g = me ? cjson('ui_guide', ['number', 'number'], [target[0], target[1]]) : null;
		var dist = g && g.d != null ? g.d : -1, angle = g && g.a != null ? g.a : (track && track.key === key ? track.angle : 0);
		var onStep = !qtr.giver && qtr.step < route.length - 1;
		if (onStep && dist >= 0 && dist <= 1) {	// there (or stepping in): on to the next
			qtr.step++;
			store('questTrack', qtr);
			vibrate(25);
			hint(qtr.step < route.length - 1 ? 'Step reached: on to step ' + (qtr.step + 1) : 'Step reached: on to the item');
			trackPoll();
			return;
		}
		var marks = qmarks.filter(function (m) { return mkey(m) === key; });
		var points = marks.map(function (m) {
			var gv = m.kind === 'giver', x = gv && m.npcX != null ? m.npcX : m.x, y = gv && m.npcY != null ? m.npcY : m.y;
			return { x: x, y: y, kind: m.kind, n: m.step || 0, current: x === target[0] && y === target[1] };
		});
		var first = marks.filter(function (m) { return m.kind !== 'step'; })[0] || marks[0];
		var t = { key: key, giver: qtr.giver, step: onStep ? qtr.step + 1 : 0, steps: Math.max(route.length - 1, 0),
			title: first.who || first.place, what: first.rank === 'Pole' || first.rank === 'Shrine' ? first.rank : 'Item', dist: dist, angle: angle, next: !qtr.giver && !onStep && givers.length > 0, me: me, points: points };
		var was = track;
		track = t;
		if (JSON.stringify(was) !== JSON.stringify(t)) {
			renderTrack();
			if (!was || was.step !== t.step || was.giver !== t.giver) renderAll();	// the Track button's label
		}
	}

	var TRACK_COLORS = { giver: '#8fd47a', step: '#ffae5c', item: '#8fb4ff' };
	// the arrow chip under the vitals, and the tracked quest's places on the minimap
	function renderTrack() {
		if (!root) return;
		var t = track, h = '', mk = '';
		if (t) {
			var here = t.dist >= 0 && t.dist <= 1;
			var c = TRACK_COLORS[t.giver ? 'giver' : t.step > 0 ? 'step' : 'item'];
			var tail = t.step > 0 ? ' · click to skip' : t.next ? ' · click for the giver' : '';
			h = '<div class="chip trk" style="--tc:' + c + '"><button class="go" data-c="tnext" title="' + (t.step > 0 ? 'Skip this step' : t.next ? 'On to the giver' : 'Stop') + '">' +
				(here ? '<span class="ok">✓</span>' : '<svg viewBox="0 0 20 20" style="transform:rotate(' + t.angle + 'deg);opacity:' + (t.dist < 0 ? .3 : 1) + '"><path d="M10 1.6 17.2 18 10 14 2.8 18z"/></svg>') +
				'<span class="tx"><b>' + esc((t.giver ? 'Giver · ' : t.step > 0 ? 'Step ' + t.step + ' of ' + t.steps + ' · ' : t.what + ' · ') + t.title) + '</b><small>' +
				esc(here ? 'You\'re there' + tail : t.dist < 0 ? '…' : t.dist + ' tile' + (t.dist === 1 ? '' : 's') + ' away' + tail) + '</small></span></button>' +
				'<button data-c="tstop" title="Stop tracking">✕</button></div>';
			if (t.me) {
				var half = 50, lim = 46;
				t.points.slice().sort(function (a, b) { return a.current - b.current; }).forEach(function (p) {
					var dx = (p.y - t.me[1] - mmPan[0]) * 100 / dockSize, dy = (p.x - t.me[0] - mmPan[1]) * 100 / dockSize;	// ui_minimap: world x down, y across
					var out = Math.abs(dx) > lim || Math.abs(dy) > lim;
					if (out) { var k = lim / Math.max(Math.abs(dx), Math.abs(dy)); dx *= k; dy *= k; }
					mk += '<i class="' + (p.current ? 'cur' : '') + (out ? ' out' : '') + '" style="left:' + (half + dx).toFixed(2) + '%;top:' + (half + dy).toFixed(2) + '%;--tc:' +
						TRACK_COLORS[p.kind] + '">' + (p.kind === 'step' ? p.n : '') + '</i>';
				});
			}
		}
		setHTML($('.qtrack'), h);
		setHTML($('.mm-marks'), mk);
	}

	// a record from a file, checked and tidied (null: not a record)
	function cleanMark(m) {
		if (!m || (m.kind !== 'item' && m.kind !== 'giver' && m.kind !== 'step') || typeof m.x !== 'number' || typeof m.y !== 'number') return null;
		var c = { id: typeof m.id === 'string' && m.id ? m.id.toUpperCase() : uuid(), kind: m.kind, rank: String(m.rank || ''), who: String(m.who || ''),
			place: String(m.place || ''), reward: String(m.reward || ''), x: m.x | 0, y: m.y | 0,
			character: String(m.character || ''), time: typeof m.time === 'string' ? m.time.replace(/\.\d+Z$/, 'Z') : isoNow() };
		if (typeof m.npc === 'string' && m.npc) { c.npc = m.npc; c.npcX = m.npcX | 0; c.npcY = m.npcY | 0; }
		if (c.kind === 'step') c.step = Math.max(1, m.step | 0);
		return c;
	}
	// an exported file's records added to these (those already here left out): {n: the records it has, added}
	function mergeMarks(list) {
		var sig = function (m) { return [m.kind, mkey(m), m.x, m.y, m.npc || ''].join('|'); };
		var ids = {}, sigs = {}, added = 0, n = 0;
		qmarks.forEach(function (m) { ids[m.id] = 1; sigs[sig(m)] = 1; });
		list.forEach(function (m) {
			var c = cleanMark(m);
			if (!c) return;
			n++;
			if (ids[c.id] || sigs[sig(c)]) return;
			ids[c.id] = 1; sigs[sig(c)] = 1;
			qmarks.push(c);
			added++;
		});
		if (added) saveMarks();
		return { n: n, added: added };
	}

	// The default locations, which the game ships with (Source/Client/quest-marks.json, next to
	// index.html), as in the apps (GameModel.swift / .kt: defaultQuestMarks)
	if (window.fetch) fetch('quest-marks.json').then(function (r) { return r.ok ? r.json() : null; }).then(function (o) {
		if (!o || !Array.isArray(o.marks)) return;
		qdefaults = o.marks.map(cleanMark).filter(Boolean);
		if (qdef === null) qdef = qdefaults.length > 0;
		if (qdef) { qmarks = qdefaults.slice(); renderAll(); }	// a copy: a change goes to the player's own
	}).catch(function () {});

	// the login form's Use default quest data: on, the defaults are used; off, the player's own.
	// Neither is lost: the player's own stay saved until they change something.
	function setQuestDefault(on) {
		qdef = !!on;
		store('questDefault', qdef);
		var own = load('questMarks', []);
		qmarks = qdef ? qdefaults.slice() : Array.isArray(own) ? own : [];
		trackStop();
	}

	// for the login form (shell.html): Import / Export / Clear quest data
	M.tlgQuest = {
		count: function () { return qmarks.length; },
		hasDefaults: function () { return qdefaults.length > 0; },
		isDefault: function () { return qdef === true; },
		setDefault: setQuestDefault,
		exportFile: function () {
			if (!qmarks.length) return;
			var out = { format: 'tlg-quest-marks', version: 1, exported: isoNow(), count: qmarks.length, marks: qmarks };
			var d = new Date(), z = function (n) { return (n < 10 ? '0' : '') + n; };
			var name = 'quest-locations-' + d.getFullYear() + '-' + z(d.getMonth() + 1) + '-' + z(d.getDate()) + '-' + z(d.getHours()) + z(d.getMinutes()) + '.json';
			var a = document.createElement('a');
			a.href = URL.createObjectURL(new Blob([JSON.stringify(out, null, 1)], { type: 'application/json' }));
			a.download = name;
			document.body.appendChild(a);
			a.click();
			setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 2000);
		},
		// someone's exported file: its records added, those already here left out; says what it did
		importText: function (text) {
			var list;
			try { var o = JSON.parse(text); list = Array.isArray(o) ? o : o && o.marks; } catch (e) { list = null; }
			var r = Array.isArray(list) ? mergeMarks(list) : { n: 0 };
			if (!r.n) return 'That file isn\'t quest data.';
			return 'Imported ' + r.added + ' quest location' + (r.added === 1 ? '' : 's') + (r.n > r.added ? ' (' + (r.n - r.added) + ' already here).' : '.');
		},
		clear: function () { qmarks = []; saveMarks(); qtr = null; track = null; store('questTrack', null); renderTrack(); }
	};

	function classic() {
		M.tlgMobile = false;
		if (M._web_set_mods) M._web_set_mods(0);
		if (M._mobile_set_enabled) M._mobile_set_enabled(0);
		show(0);
		M.canvas.focus();
	}

	function show(on) {
		if (!root) build();
		on = on && M.tlgMobile;
		root.classList.toggle('hidden', !on);
		timers.forEach(clearInterval);
		timers = [];
		if (on) {
			setVolume();
			renderChat(true);
			timers.push(setInterval(poll, 150));
			poll();
			layoutSoon();
			if (document.activeElement === M.canvas) M.canvas.blur();
		} else {
			closeMenu();
			endAssign();
			applyGame();	// the map fills the window again (the login screen, the classic layout)
		}
	}
	M.tlgGameShow = show;
})();
