#!/usr/bin/env node
/*
 * The Last Gate - web client server.
 *
 * Serves the browser build of the client (web/dist, produced by
 * `make -f Makefile.web`) and bridges the client's WebSocket at /ws to the
 * game server's TCP port, since browsers can't open raw TCP connections.
 * The bridge only connects to the configured game server, unless started with
 * --allow-dev: then the login screen's Dev server choice (/ws?host=H&port=P)
 * goes to the address the player typed. Leave that off on a public server, or
 * anyone could use it to reach any host from it.
 *
 *   node server.js [--port 8080] [--host 0.0.0.0] [--game-host tlg.abyss.codes]
 *                  [--game-port 5555] [--fallback-host thelastgate.ddns.net]
 *                  [--max-clients 50] [--root ./dist] [--allow-dev]
 *
 * No npm packages needed (Node 18+). The desktop app (electron/) runs it
 * in-process through start().
 */
'use strict';

const http = require('http');
const net = require('net');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const DEFAULTS = {
	port: 8080,
	host: '0.0.0.0',
	'game-host': 'tlg.abyss.codes',	// MHOST in common.h
	'game-port': 5555,
	'fallback-host': 'thelastgate.ddns.net',	// MPROXY in common.h
	'max-clients': 50,
	root: path.join(__dirname, 'dist'),
	'allow-dev': false,	// let the page pick a dev server (see above)
};

function log(...a) {
	console.log(new Date().toISOString(), ...a);
}

/*
 * start(options) runs the server: options as on the command line (DEFAULTS),
 * plus log (a function, or false for none). It resolves to the http.Server once
 * it listens (server.address().port is the port, when options.port is 0). The
 * desktop app (electron/main.js) runs it this way.
 */
function start(options) {
	const opts = Object.assign({}, DEFAULTS, options);
	opts.port = +opts.port;
	opts['game-port'] = +opts['game-port'];
	opts['max-clients'] = +opts['max-clients'];
	opts['allow-dev'] = opts['allow-dev'] === true || opts['allow-dev'] === 'true' || opts['allow-dev'] === '1';
	const ROOT = path.resolve(opts.root);
	const log = opts.log === false ? () => {} : (opts.log || module.exports.log);

	/* ------------------------------------------------------------ static files */

	const MIME = {
		'.html': 'text/html; charset=utf-8',
		'.js': 'text/javascript; charset=utf-8',
		'.wasm': 'application/wasm',
		'.css': 'text/css; charset=utf-8',
		'.json': 'application/json; charset=utf-8',
		'.data': 'application/octet-stream',
		'.ico': 'image/x-icon',
		'.png': 'image/png',
	};

	function serveFile(req, res) {
		let url;
		try {
			url = decodeURIComponent(new URL(req.url, 'http://x').pathname);
		} catch (e) {
			res.writeHead(400).end();
			return;
		}
		if (url.endsWith('/')) url += 'index.html';
		const file = path.join(ROOT, path.normalize(url));
		if (!file.startsWith(ROOT + path.sep)) {
			res.writeHead(403).end();
			return;
		}

		// serve file.gz (made at build time) to clients that accept gzip
		const gz = /\bgzip\b/.test(req.headers['accept-encoding'] || '') && fs.existsSync(file + '.gz');
		const real = gz ? file + '.gz' : file;

		fs.stat(real, (err, st) => {
			if (err || !st.isFile()) {
				res.writeHead(404, { 'Content-Type': 'text/plain' }).end('not found');
				return;
			}
			const etag = '"' + st.size.toString(16) + '-' + st.mtimeMs.toString(16) + '"';
			const headers = {
				'Content-Type': MIME[path.extname(file)] || 'application/octet-stream',
				'Content-Length': st.size,
				'ETag': etag,
				'Cache-Control': url.endsWith('.html') ? 'no-cache' : 'public, max-age=0, must-revalidate',
				'Vary': 'Accept-Encoding',
			};
			if (gz) headers['Content-Encoding'] = 'gzip';
			if (req.headers['if-none-match'] === etag) {
				res.writeHead(304, headers).end();
				return;
			}
			res.writeHead(200, headers);
			if (req.method === 'HEAD') res.end();
			else fs.createReadStream(real).pipe(res);
		});
	}

	const server = http.createServer((req, res) => {
		if (req.method !== 'GET' && req.method !== 'HEAD') {
			res.writeHead(405).end();
			return;
		}
		serveFile(req, res);
	});

	/* ------------------------------------------------------------ websocket <-> tcp bridge */

	let clients = 0;

	function wsFrame(opcode, payload) {
		const len = payload.length;
		let head;
		if (len < 126) {
			head = Buffer.from([0x80 | opcode, len]);
		} else if (len < 65536) {
			head = Buffer.alloc(4);
			head[0] = 0x80 | opcode; head[1] = 126; head.writeUInt16BE(len, 2);
		} else {
			head = Buffer.alloc(10);
			head[0] = 0x80 | opcode; head[1] = 127; head.writeBigUInt64BE(BigInt(len), 2);
		}
		return Buffer.concat([head, payload]);
	}

	server.on('upgrade', (req, sock, head) => {
		const key = req.headers['sec-websocket-key'];
		const url = new URL(req.url, 'http://x');
		if (url.pathname !== '/ws' || !key ||
		    (req.headers.upgrade || '').toLowerCase() !== 'websocket') {
			sock.end('HTTP/1.1 400 Bad Request\r\n\r\n');
			return;
		}
		// the login screen's Dev server: only when this server allows it
		let dev = null;
		if (url.searchParams.has('host')) {
			const host = url.searchParams.get('host');
			const port = +(url.searchParams.get('port') || opts['game-port']);
			if (!opts['allow-dev']) {
				log('refused dev server', host, '(start with --allow-dev to allow)');
				sock.end('HTTP/1.1 403 Forbidden\r\n\r\n');
				return;
			}
			// only this server's own page (WebSockets ignore CORS: any site could otherwise use it as a relay)
			let origin = '';
			try { origin = new URL(req.headers.origin || '').host; } catch (e) { /* none */ }
			if (!origin || (origin !== req.headers.host && origin !== req.headers['x-forwarded-host'])) {
				log('refused dev server', host, 'for a page from', req.headers.origin || '(no origin)');
				sock.end('HTTP/1.1 403 Forbidden\r\n\r\n');
				return;
			}
			if (!/^[A-Za-z0-9.:_-]{1,80}$/.test(host) || !Number.isInteger(port) || port < 1 || port > 65535) {
				sock.end('HTTP/1.1 400 Bad Request\r\n\r\n');
				return;
			}
			dev = { host, port };
		}
		if (clients >= opts['max-clients']) {
			sock.end('HTTP/1.1 503 Service Unavailable\r\n\r\n');
			return;
		}

		const accept = crypto.createHash('sha1').update(key + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
		sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n' +
			   'Sec-WebSocket-Accept: ' + accept + '\r\n\r\n');
		sock.setNoDelay(true);

		clients++;
		const who = req.headers['x-forwarded-for'] || sock.remoteAddress;
		let closed = false;
		let game = null;
		let pending = [];	// client data that arrives before the game connection is up
		let buf = head && head.length ? Buffer.from(head) : Buffer.alloc(0);

		function close(reason) {
			if (closed) return;
			closed = true;
			clients--;
			log('closed', who, reason || '');
			try { sock.end(wsFrame(8, Buffer.alloc(0))); } catch (e) { /* ignore */ }
			if (game) game.destroy();
		}

		function connectGame(host, isFallback, port = opts['game-port']) {
			const g = net.connect({ host, port });
			let connected = false;
			g.setNoDelay(true);
			g.on('connect', () => {
				connected = true;
				game = g;
				log('bridge', who, '->', host + ':' + port);
				for (const p of pending) g.write(p);
				pending = null;
			});
			g.on('data', (d) => {
				if (!sock.write(wsFrame(2, d))) {
					g.pause();
					sock.once('drain', () => g.resume());
				}
			});
			g.on('error', (e) => {
				if (!connected && !isFallback && opts['fallback-host']) {
					log('game server', host, 'unreachable (' + e.code + '), trying', opts['fallback-host']);
					connectGame(opts['fallback-host'], true);
				} else {
					close('game server: ' + e.code);
				}
			});
			g.on('close', () => { if (connected) close('game server closed'); });
		}
		if (dev) connectGame(dev.host, true, dev.port);	// no fallback for a dev server
		else connectGame(opts['game-host'], false);

		sock.on('data', (d) => {
			buf = Buffer.concat([buf, d]);
			while (buf.length >= 2) {
				const op = buf[0] & 0x0f;
				const masked = buf[1] & 0x80;
				let len = buf[1] & 0x7f;
				let off = 2;
				if (len === 126) {
					if (buf.length < 4) return;
					len = buf.readUInt16BE(2); off = 4;
				} else if (len === 127) {
					if (buf.length < 10) return;
					const big = buf.readBigUInt64BE(2);
					if (big > 1048576n) { close('frame too large'); return; }
					len = Number(big); off = 10;
				}
				if (len > 1048576) { close('frame too large'); return; }
				if (!masked) { close('unmasked client frame'); return; }
				if (buf.length < off + 4 + len) return;

				const mask = buf.subarray(off, off + 4);
				const payload = Buffer.from(buf.subarray(off + 4, off + 4 + len));
				for (let i = 0; i < len; i++) payload[i] ^= mask[i & 3];
				buf = buf.subarray(off + 4 + len);

				if (op === 0x2 || op === 0x0) {	// binary / continuation
					if (game) {
						if (!game.write(payload)) {
							sock.pause();
							game.once('drain', () => sock.resume());
						}
					} else if (pending) {
						pending.push(payload);
					}
				} else if (op === 0x8) {
					close('client closed');
					return;
				} else if (op === 0x9) {
					sock.write(wsFrame(0xA, payload));
				}
			}
		});
		sock.on('error', () => close('socket error'));
		sock.on('close', () => close('client gone'));
	});

	return new Promise((resolve, reject) => {
		server.once('error', reject);
		server.listen(opts.port, opts.host, () => {
			server.removeListener('error', reject);
			const port = server.address().port;
			log(`The Last Gate web client on http://${opts.host === '0.0.0.0' ? 'localhost' : opts.host}:${port}/`);
			log(`bridging /ws to ${opts['game-host']}:${opts['game-port']}` +
			    (opts['fallback-host'] ? ` (fallback ${opts['fallback-host']})` : '') +
			    (opts['allow-dev'] ? ', or to a dev server the page asks for' : ''));
			if (!fs.existsSync(path.join(ROOT, 'index.html')))
				log(`warning: ${ROOT}/index.html not found - build it with: make -f Makefile.web`);
			resolve(server);
		});
	});
}

module.exports = { start, DEFAULTS, log };

if (require.main === module) {
	const opts = {};
	for (let i = 2; i < process.argv.length; i++) {
		const m = /^--([a-z-]+)(?:=(.*))?$/.exec(process.argv[i]);
		if (!m || !(m[1] in DEFAULTS)) {
			console.error('unknown option: ' + process.argv[i]);
			process.exit(1);
		}
		if (m[1] === 'allow-dev' && m[2] === undefined) opts[m[1]] = true;	// a switch
		else opts[m[1]] = m[2] !== undefined ? m[2] : process.argv[++i];
	}
	start(opts).catch((e) => {
		console.error(e.message);
		process.exit(1);
	});
}
