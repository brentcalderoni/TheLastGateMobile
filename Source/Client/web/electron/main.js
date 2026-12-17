/*
 * The Last Gate desktop app: the browser client (web/) in its own window.
 *
 * The page can't open TCP connections, so the app runs web/server.js inside
 * itself, on this computer only (127.0.0.1): it serves the page and bridges
 * its WebSocket to the game server. Each player connects from their own
 * machine, as with the Windows client.
 *
 * dist/ is a build without the map extras (TLG_NO_MAP_EXTRAS): see `npm run web` in package.json.
 */
'use strict';

const { app, BrowserWindow, Menu, dialog, shell } = require('electron');
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

// web/server.js: next to this file once packaged, one folder up in the source tree
const bridge = require(fs.existsSync(path.join(__dirname, 'server.js')) ? './server.js' : '../server.js');

// A fixed port keeps the page's origin (http://127.0.0.1:PORT) the same from one
// run to the next, and with it the settings the page keeps in browser storage.
//
// Several copies of the app can run at once, each with its own server. Copy N gets a
// slot: its own folder in the app's storage (two copies can't share one Chromium
// profile) and its own port, PORT + N - 1. Slot 1 is the app as it always was; slot N
// keeps its own settings and window size, so the second copy opened remembers what the
// second copy had last time.
const PORT = 47731;
const SLOTS = 16;
const HOST = '127.0.0.1';

let slot = 0;
let origin = null;	// http://127.0.0.1:PORT once the server listens

/* ------------------------------------------------------------ the slot */

// Electron's single-instance lock is per storage folder: the first folder whose lock
// this copy gets is its slot. Done before Electron is ready, when Chromium opens the folder.
function takeSlot() {
	const base = app.getPath('userData');
	for (let n = 1; n <= SLOTS; n++) {
		if (n > 1) app.setPath('userData', path.join(base, `Instance ${n}`));
		if (app.requestSingleInstanceLock()) return n;
	}
	return 0;
}

/* ------------------------------------------------------------ the server */

async function startServer() {
	// allow-dev: the login screen's Dev server choice (only this computer can reach this server)
	const opts = { host: HOST, root: path.join(__dirname, 'dist'), 'max-clients': 16, 'allow-dev': true };
	const port = PORT + slot - 1;
	let server;
	try {
		server = await bridge.start(Object.assign({ port }, opts));
	} catch (e) {
		if (e.code !== 'EADDRINUSE') throw e;
		// something else has the port: any free one (settings then start afresh this run)
		bridge.log(`port ${port} in use, taking another`);
		server = await bridge.start(Object.assign({ port: 0 }, opts));
	}
	origin = `http://${HOST}:${server.address().port}`;
}

// Another copy of the app, as its own process (macOS only opens a second copy when asked)
function newInstance() {
	try {
		spawn(process.execPath, process.argv.slice(1), { detached: true, stdio: 'ignore' }).unref();
	} catch (e) {
		dialog.showErrorBox('The Last Gate', 'Could not open another copy: ' + e.message);
	}
}

/* ------------------------------------------------------------ window size, kept between runs */

const BOUNDS_FILE = () => path.join(app.getPath('userData'), 'window.json');

function loadBounds() {
	try {
		const b = JSON.parse(fs.readFileSync(BOUNDS_FILE(), 'utf8'));
		if (b && b.width >= 640 && b.height >= 480) return b;
	} catch (e) { /* first run */ }
	return { width: 1280, height: 800 };
}

function saveBounds(win) {
	try {
		const b = win.getNormalBounds();
		b.maximized = win.isMaximized();
		fs.writeFileSync(BOUNDS_FILE(), JSON.stringify(b));
	} catch (e) { /* not important */ }
}

/* ------------------------------------------------------------ windows */

function createWindow() {
	const b = loadBounds();
	const win = new BrowserWindow({
		x: b.x, y: b.y, width: b.width, height: b.height,
		minWidth: 800, minHeight: 600,
		backgroundColor: '#000000',
		title: 'The Last Gate',
		show: false,
		webPreferences: {
			contextIsolation: true,
			nodeIntegration: false,
			sandbox: true,
			backgroundThrottling: false,	// keep the game running (and connected) in the background
		},
	});
	if (b.maximized) win.maximize();
	win.once('ready-to-show', () => win.show());
	win.on('close', () => saveBounds(win));

	// The page asks before it is left mid-game (shell.html's beforeunload). A browser shows
	// that question itself; here it's ours to ask.
	win.webContents.on('will-prevent-unload', (e) => {
		const choice = dialog.showMessageBoxSync(win, {
			type: 'question',
			buttons: ['Leave', 'Stay'],
			defaultId: 1,
			cancelId: 1,
			message: 'Leave The Last Gate?',
			detail: 'You are still in the game.',
		});
		if (choice === 0) e.preventDefault();	// leave anyway
	});

	// links (the game's web pages) open in the browser; the window only ever shows the game
	win.webContents.setWindowOpenHandler(({ url }) => {
		if (/^https?:/.test(url)) shell.openExternal(url);
		return { action: 'deny' };
	});
	win.webContents.on('will-navigate', (e, url) => {
		if (url.startsWith(origin + '/')) return;
		e.preventDefault();
		if (/^https?:/.test(url)) shell.openExternal(url);
	});

	// developer tools while working on it (npm start), F12 as in a browser
	if (!app.isPackaged) {
		win.webContents.on('before-input-event', (e, input) => {
			if (input.type === 'keyDown' && input.key === 'F12') win.webContents.toggleDevTools();
		});
	}

	win.loadURL(origin + '/?acts=0');	// no Select / Use / Attack buttons: the mouse does those (mobile-ui.js NO_ACTS)
	return win;
}

/* ------------------------------------------------------------ menu */

// Windows / Linux: no menu bar, so Alt (the spell keys) and the F keys stay the game's.
// macOS has to have one; copy and paste need its Edit menu. The page handles Cmd + a
// spell key itself (mobile-ui.js), before the menu sees it.
function setMenu() {
	if (process.platform !== 'darwin') {
		Menu.setApplicationMenu(null);
		return;
	}
	const view = [{ role: 'togglefullscreen' }];
	if (!app.isPackaged) view.push({ role: 'reload' }, { role: 'toggleDevTools' });
	Menu.setApplicationMenu(Menu.buildFromTemplate([
		{ role: 'appMenu' },
		{ role: 'fileMenu', submenu: [
			{ label: 'New Window', accelerator: 'Cmd+Shift+N', click: () => createWindow() },
			{ label: 'New Copy of the App', accelerator: 'Cmd+Alt+N', click: () => newInstance() },
			{ role: 'close' },
		] },
		{ role: 'editMenu' },
		{ label: 'View', submenu: view },
		{ role: 'windowMenu' },
	]));
}

/* ------------------------------------------------------------ start */

// Any number of copies can run, up to SLOTS (see PORT above).
slot = takeSlot();
if (!slot) {
	app.whenReady().then(() => {
		dialog.showErrorBox('The Last Gate', `${SLOTS} copies of The Last Gate are already running.`);
		app.quit();
	});
} else {
	app.whenReady().then(async () => {
		try {
			await startServer();
		} catch (e) {
			dialog.showErrorBox('The Last Gate', 'Could not start: ' + e.message);
			app.quit();
			return;
		}
		setMenu();
		createWindow();
		app.on('activate', () => { if (!BrowserWindow.getAllWindows().length) createWindow(); });
	});

	app.on('window-all-closed', () => app.quit());
}
