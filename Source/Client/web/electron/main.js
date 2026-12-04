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
const fs = require('fs');
const path = require('path');

// web/server.js: next to this file once packaged, one folder up in the source tree
const bridge = require(fs.existsSync(path.join(__dirname, 'server.js')) ? './server.js' : '../server.js');

// A fixed port keeps the page's origin (http://127.0.0.1:PORT) the same from one
// run to the next, and with it the settings the page keeps in browser storage.
const PORT = 47731;
const HOST = '127.0.0.1';

let origin = null;	// http://127.0.0.1:PORT once the server listens

/* ------------------------------------------------------------ the server */

async function startServer() {
	// allow-dev: the login screen's Dev server choice (only this computer can reach this server)
	const opts = { host: HOST, root: path.join(__dirname, 'dist'), 'max-clients': 16, 'allow-dev': true };
	let server;
	try {
		server = await bridge.start(Object.assign({ port: PORT }, opts));
	} catch (e) {
		if (e.code !== 'EADDRINUSE') throw e;
		// something else has the port: any free one (settings then start afresh this run)
		bridge.log(`port ${PORT} in use, taking another`);
		server = await bridge.start(Object.assign({ port: 0 }, opts));
	}
	origin = `http://${HOST}:${server.address().port}`;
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
			{ role: 'close' },
		] },
		{ role: 'editMenu' },
		{ label: 'View', submenu: view },
		{ role: 'windowMenu' },
	]));
}

/* ------------------------------------------------------------ start */

// One copy of the app runs the server; opening it again opens another window
// (another character), sharing its settings.
if (!app.requestSingleInstanceLock()) {
	app.quit();
} else {
	app.on('second-instance', () => { if (origin) createWindow(); });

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
