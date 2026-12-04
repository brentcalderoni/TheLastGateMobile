/*
 * web.c - browser (Emscripten) platform layer, used with -DTLG_WEB.
 *
 * - Networking: one WebSocket to /ws on the page's own server, which bridges
 *   it to the game server's TCP port (web/server.js), or to the login
 *   screen's Dev server when the page's server allows it. socket.c's send()/recv()
 *   are mapped onto web_send()/web_recv() in platform.h.
 * - Storage: TLG.dat and the unique ID live in /persist, an IndexedDB-backed
 *   folder, so settings survive page reloads.
 * - Character files: Load opens the browser's file picker, Save downloads.
 * - Message boxes use the browser's alert()/confirm().
 *
 * Needs -sASYNCIFY: blocking waits are emscripten_sleep(), which yields to the
 * browser so the page stays responsive.
 */
#include "platform.h"
#include "common.h"
#include "inter.h"

void launcher_idle(void);

/* ------------------------------------------------------------ waiting */

unsigned int web_last_yield=0;

void web_sleep(int ms)
{
	emscripten_sleep(ms);
	web_last_yield=SDL_GetTicks();
}

void web_wait(int ms)
{
	launcher_idle();	// keeps the login screen's status text updating
	web_sleep(ms);
}

/* ------------------------------------------------------------ websocket */

EM_JS(void, js_ws_open, (const char *host, int port), {
	var url = (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws';
	// a dev server: the page's server bridges to it if it allows that (server.js --allow-dev)
	if (host) url += '?host=' + encodeURIComponent(UTF8ToString(host)) + '&port=' + port;
	var s = { queue: [], qoff: 0, state: 0 };
	Module.tlgSock = s;
	try {
		s.ws = new WebSocket(url);
	} catch (e) {
		s.state = 2;
		return;
	}
	s.ws.binaryType = 'arraybuffer';
	s.ws.onopen = function () { s.state = 1; };
	s.ws.onmessage = function (e) { s.queue.push(new Uint8Array(e.data)); };
	s.ws.onclose = function () { s.state = 2; };
	s.ws.onerror = function () { s.state = 2; };
});

EM_JS(int, js_ws_state, (void), {
	return Module.tlgSock ? Module.tlgSock.state : 2;
});

EM_JS(int, js_ws_send, (const void *buf, int len), {
	var s = Module.tlgSock;
	if (!s || s.state !== 1) return -1;
	s.ws.send(HEAPU8.slice(buf, buf + len));
	return len;
});

EM_JS(int, js_ws_recv, (void *buf, int len), {
	var s = Module.tlgSock;
	if (!s) return 0;
	var n = 0;
	while (n < len && s.queue.length) {
		var a = s.queue[0];
		var take = Math.min(len - n, a.length - s.qoff);
		HEAPU8.set(a.subarray(s.qoff, s.qoff + take), buf + n);
		n += take;
		s.qoff += take;
		if (s.qoff >= a.length) { s.queue.shift(); s.qoff = 0; }
	}
	if (n) return n;
	return s.state === 2 ? 0 : -1;	// 0 = closed, -1 = nothing yet
});

#define WEB_SOCK 1000	// dummy descriptor handed to socket.c

int web_connect(const char *host,int port)
{
	int n;

	js_ws_open(host,port);
	for (n=0; n<15000/20 && js_ws_state()==0; n++) web_wait(20);

	return js_ws_state()==1 ? WEB_SOCK : -1;
}

static int in_game=0;
extern int do_exit;

// The TCP clients only notice a dropped connection when they next send (and
// then report a "transmit buffer overflow"). In a browser, think phones on
// mobile data, tell the player plainly and right away. Not when do_exit is set:
// then the server already said why it ended the session.
static void connection_lost(void)
{
	void so_error(char *err);

	if (!in_game || do_exit) return;
	in_game=0;
	so_error("Connection to the server was lost");
}

int web_send(const void *buf,int len)
{
	int ret=js_ws_send(buf,len);

	if (ret<0) {
		errno=ENOTCONN;
		connection_lost();
	}
	return ret;
}

int web_recv(void *buf,int len)
{
	int ret=js_ws_recv(buf,len);

	if (ret<0) errno=EWOULDBLOCK;
	else if (ret==0) connection_lost();
	return ret;
}



/* ------------------------------------------------------------ persistent storage */

EM_ASYNC_JS(void, js_storage_init, (void), {
	try { FS.mkdir('/persist'); } catch (e) {}
	FS.mount(IDBFS, {}, '/persist');
	await new Promise(function (resolve) {
		FS.syncfs(true, function (err) {
			if (err) console.warn('could not load saved settings', err);
			resolve();
		});
	});
});

EM_JS(void, js_storage_flush, (void), {
	if (Module.tlgSyncing) { Module.tlgSyncAgain = true; return; }
	Module.tlgSyncing = true;
	var done = function (err) {
		if (err) console.warn('could not save settings', err);
		if (Module.tlgSyncAgain) {
			Module.tlgSyncAgain = false;
			FS.syncfs(false, done);
		} else Module.tlgSyncing = false;
	};
	FS.syncfs(false, done);
});

static int storage_dirty=0;

void web_storage_init(void)
{
	js_storage_init();
	setenv("HOME","/persist",1);	// socket.c keeps the unique ID under $HOME/.config
}

void web_storage_changed(void)
{
	storage_dirty=1;
}

// called regularly from the event pump; writes happen after the file is closed
void web_storage_flush(void)
{
	if (!storage_dirty) return;
	storage_dirty=0;
	js_storage_flush();
}

/* ------------------------------------------------------------ files in and out */

EM_ASYNC_JS(int, js_pick_file, (const char *dest, const char *accept), {
	var path = UTF8ToString(dest);
	var acc = UTF8ToString(accept);
	return await new Promise(function (resolve) {
		var inp = document.createElement('input');
		var picked = false, done = false;
		var finish = function (v) { if (!done) { done = true; inp.remove(); resolve(v); } };
		inp.type = 'file';
		if (acc) inp.accept = acc;
		inp.style.display = 'none';
		document.body.appendChild(inp);	// a detached input can be garbage collected before "change" fires
		inp.onchange = async function () {
			picked = true;
			if (!inp.files || !inp.files.length) { finish(0); return; }
			try {
				var data = new Uint8Array(await inp.files[0].arrayBuffer());
				FS.writeFile(path, data);
				finish(1);
			} catch (e) {
				console.error(e);
				finish(0);
			}
		};
		inp.oncancel = function () { finish(0); };
		// Not every browser fires "cancel", and the picker can be closed some
		// other way. Once the picker has taken focus away from the page and the
		// page gets it back with nothing picked, give up instead of leaving the
		// game waiting forever.
		window.addEventListener('blur', function () {
			window.addEventListener('focus', function () {
				setTimeout(function () { if (!picked) finish(0); }, 1000);
			}, { once: true });
		}, { once: true });
		inp.click();
	});
});

int web_pick_file(const char *dest,const char *accept)
{
	return js_pick_file(dest,accept);
}

EM_JS(void, web_download, (const char *path, const char *name), {
	var data = FS.readFile(UTF8ToString(path));
	var url = URL.createObjectURL(new Blob([data], { type: 'application/octet-stream' }));
	var a = document.createElement('a');
	a.href = url;
	a.download = UTF8ToString(name);
	document.body.appendChild(a);
	a.click();
	setTimeout(function () { URL.revokeObjectURL(url); a.remove(); }, 2000);
});

/* ------------------------------------------------------------ misc */

EM_JS(int, js_confirm, (const char *title, const char *text), {
	return confirm(UTF8ToString(title) + '\n\n' + UTF8ToString(text)) ? 1 : 0;
});

EM_JS(void, js_alert, (const char *title, const char *text), {
	alert(UTF8ToString(title) + '\n\n' + UTF8ToString(text));
});

int MessageBox(HWND hwnd,const char *text,const char *title,int flags)
{
	(void)hwnd;

	if ((flags&0x0F)==MB_YESNO) return js_confirm(title,text) ? IDYES : IDNO;
	js_alert(title,text);
	return IDOK;
}

EM_JS(void, platform_open_url, (const char *url), {
	window.open(UTF8ToString(url), '_blank', 'noopener');
});

EM_JS(void, js_set_in_game, (int flag), {
	Module.tlgInGame = flag;	// enables the "leave page?" prompt in shell.html
	if (Module.tlgGameShow) Module.tlgGameShow(flag);	// touch toolbar
});

void web_set_in_game(int flag)
{
	in_game=flag;
	js_set_in_game(flag);
}

/* ------------------------------------------------------------ touch layout hooks (platform.h) */

EM_JS(int, js_want_mobile, (void), {
	return Module.tlgMobile ? 1 : 0;
});

int touch_wanted(void)
{
	return js_want_mobile();
}

EM_JS(void, js_vibrate, (int ms), {
	try { if (navigator.vibrate) navigator.vibrate(ms); } catch (e) {}
});

void touch_haptic(int ms)
{
	js_vibrate(ms);
}

// Shift 1, Ctrl 2, Alt 4 held down, as the page sees them (sdl_main.c GetAsyncKeyState)
int web_key_mods=0;

EMSCRIPTEN_KEEPALIVE void web_set_mods(int mods)
{
	web_key_mods=mods&7;
}

EM_JS(void, js_map_menu, (float x, float y, int gx, int gy, const char *json), {
	if (Module.tlgMapMenu) Module.tlgMapMenu(x, y, gx, gy, JSON.parse(UTF8ToString(json)));
});

void touch_map_menu(float x,float y,int gx,int gy,const char *json)
{
	js_map_menu(x,y,gx,gy,json);
}

EM_JS(void, js_login_show, (int on), {
	if (Module.tlgLoginShow) Module.tlgLoginShow(on);
});

void touch_login_show(int on)
{
	js_login_show(on);
}
