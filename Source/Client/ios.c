/*
 * ios.c - iOS platform layer, used with -DTLG_IOS (see ios/).
 *
 * The same SDL2 client as on Linux, running natively: real TCP sockets to the
 * game server, SDL's Metal renderer and audio. The touch interface around the
 * map (HUD, bag, character sheet, chat, menus, login form) is SwiftUI, in
 * ios/TheLastGate/. It talks to the game through the same C functions the
 * browser's HTML interface uses (mobile_ui.c, mobile.c, launcher.c), and the
 * Swift side provides the tlg_ui_* functions declared below.
 *
 * - Game data is read from the app bundle ("game" folder); TLG.dat and the
 *   unique ID live in Application Support.
 * - Character files: Load/Save use the iOS Files pickers, so they go wherever
 *   the player chooses, not into the app.
 * - Connection: non-blocking connect (IPv6 too), and when it's lost the game
 *   logs in again instead of quitting (socket.c). When the app goes to the
 *   background it keeps running (and connected) for as long as iOS allows.
 */
#define SDL_MAIN_HANDLED	// main() is here; sdl_main.c's main() is SDL_main()
#include "platform.h"
#include <poll.h>
#include <netinet/tcp.h>
#include <SDL_syswm.h>
#include "common.h"
#include "inter.h"

int SDL_main(int argc, char *argv[]);
void launcher_idle(void);

extern SDL_Window *sdl_window;

/* ------------------------------------------------------------ implemented in Swift (ios/TheLastGate/Bridge.swift) */

void tlg_ui_attach(void *uiwindow);
void tlg_ui_haptic(int ms);
void tlg_ui_map_menu(float x, float y, int gx, int gy, const char *json);
void tlg_ui_login_show(int on);
void tlg_ui_game_show(int on);
void tlg_ui_pick_file(const char *dest);
void tlg_ui_export_file(const char *path, const char *name);
void tlg_ui_share_file(const char *path);

/* ------------------------------------------------------------ entry point */

int main(int argc, char *argv[])
{
	// SDL creates the UIApplication and calls SDL_main() (sdl_main.c) once it has launched
	return SDL_UIKitRunApp(argc, argv, SDL_main);
}

/* ------------------------------------------------------------ paths */

static char data_dir[1024], temp_dir[1024];

void app_init_paths(void)
{
	char game[1024], cfg[1100], *base, *pref;
	const char *tmp;

	base=SDL_GetBasePath();		// the bundle's resource folder
	snprintf(game,sizeof(game),"%sgame",base ? base : "./");
	SDL_free(base);
	if (chdir(game)) fprintf(stderr,"game data missing: %s\n",game);

	pref=SDL_GetPrefPath("TheLastGate","TheLastGate");	// Library/Application Support/TheLastGate/
	snprintf(data_dir,sizeof(data_dir),"%s",pref ? pref : ".");
	SDL_free(pref);
	if (data_dir[0] && data_dir[strlen(data_dir)-1]=='/') data_dir[strlen(data_dir)-1]=0;

	// socket.c keeps the unique ID in $HOME/.config/thelastgate/
	setenv("HOME",data_dir,1);
	snprintf(cfg,sizeof(cfg),"%s/.config",data_dir);
	mkdir(cfg,0700);

	tmp=getenv("TMPDIR");
	snprintf(temp_dir,sizeof(temp_dir),"%s",tmp && *tmp ? tmp : data_dir);
	if (temp_dir[0] && temp_dir[strlen(temp_dir)-1]=='/') temp_dir[strlen(temp_dir)-1]=0;
}

const char *app_data_dir(void) { return data_dir; }
const char *app_temp_dir(void) { return temp_dir; }

/* ------------------------------------------------------------ waiting */

// Waits while connecting or while a file picker is open. UIKit only runs
// while SDL pumps events, so pump; and keep the login screen updating.
void app_wait(int ms)
{
	launcher_idle();
	SDL_PumpEvents();
	SDL_Delay(ms);
}

/* ------------------------------------------------------------ background
 * The Swift side (Bridge.swift: Background, KeepAlive) keeps the app running
 * when it goes to the background: background time, then silent audio for as
 * long as you're in the game, so it stays connected. Nothing may be drawn meanwhile.
 */
int app_background=0;
int app_keepalive=0;	// Bridge.swift keeps the app running in the background (silent audio)
static unsigned int fg_since=0;	// SDL_GetTicks() of the return to the foreground

void app_note_keepalive(int on)
{
	app_keepalive=on;
}

void app_note_background(int on)
{
	void save_options(void);
	void xmap_save(void);

	app_background=on;
	if (on) { save_options(); xmap_save(); }	// iOS may end the app while it's away: keep the settings and the map
	if (!on) fg_since=SDL_GetTicks();
}

// in the background now, or back from it only just now (the server's
// "idle" logout from while it was suspended arrives right after)
int app_recently_backgrounded(void)
{
	return app_background || (fg_since && SDL_GetTicks()-fg_since<60000);
}

/* ------------------------------------------------------------ connecting */

static struct {
	char host[256], port[16];
	struct addrinfo *res;
	int err;
	SDL_atomic_t done;
} dns;

static int dns_thread(void *data)
{
	struct addrinfo hints;

	(void)data;
	memset(&hints,0,sizeof(hints));
	hints.ai_family=AF_UNSPEC;	// IPv4 or IPv6 (App Store review uses IPv6-only networks)
	hints.ai_socktype=SOCK_STREAM;
	dns.err=getaddrinfo(dns.host,dns.port,&hints,&dns.res);
	SDL_AtomicSet(&dns.done,1);
	return 0;
}

// Connects to host:port without blocking the app. Returns a non-blocking
// socket, or -1.
int app_tcp_connect(const char *host,int port)
{
	struct addrinfo *ai;
	struct pollfd pfd;
	SDL_Thread *th;
	unsigned int start;
	int s=-1,one=1,err;
	socklen_t len;

	if (!host || !*host) return -1;

	// name lookup in a thread: it can take a while on a bad network
	snprintf(dns.host,sizeof(dns.host),"%s",host);
	snprintf(dns.port,sizeof(dns.port),"%d",port);
	dns.res=NULL;
	SDL_AtomicSet(&dns.done,0);
	th=SDL_CreateThread(dns_thread,"dns",NULL);
	if (!th) return -1;
	while (!SDL_AtomicGet(&dns.done)) app_wait(10);
	SDL_WaitThread(th,NULL);
	if (dns.err || !dns.res) return -1;

	for (ai=dns.res; ai; ai=ai->ai_next) {
		s=socket(ai->ai_family,ai->ai_socktype,ai->ai_protocol);
		if (s==-1) continue;
		setsockopt(s,SOL_SOCKET,SO_NOSIGPIPE,&one,sizeof(one));
		setsockopt(s,IPPROTO_TCP,TCP_NODELAY,&one,sizeof(one));
		fcntl(s,F_SETFL,fcntl(s,F_GETFL,0)|O_NONBLOCK);

		if (connect(s,ai->ai_addr,ai->ai_addrlen)==0) break;
		if (errno==EINPROGRESS) {
			start=SDL_GetTicks();
			for (;;) {
				pfd.fd=s; pfd.events=POLLOUT; pfd.revents=0;
				if (poll(&pfd,1,0)>0) {
					err=0; len=sizeof(err);
					getsockopt(s,SOL_SOCKET,SO_ERROR,&err,&len);
					if (!err) goto connected;
					break;
				}
				if (SDL_GetTicks()-start>10000) break;	// timeout
				app_wait(10);
			}
		}
		close(s);
		s=-1;
	}
connected:
	freeaddrinfo(dns.res);
	dns.res=NULL;
	return s;
}

/* ------------------------------------------------------------ the native interface */

void app_attach_ui(void)
{
	SDL_SysWMinfo info;

	SDL_VERSION(&info.version);
	if (!SDL_GetWindowWMInfo(sdl_window,&info)) {
		fprintf(stderr,"no window info: %s\n",SDL_GetError());
		return;
	}
	tlg_ui_attach((void*)info.info.uikit.window);
}

int touch_wanted(void) { return 1; }
void touch_haptic(int ms) { tlg_ui_haptic(ms); }
void touch_login_show(int on) { tlg_ui_login_show(on); }
void app_set_in_game(int flag) { tlg_ui_game_show(flag); }

void touch_map_menu(float x,float y,int gx,int gy,const char *json)
{
	tlg_ui_map_menu(x,y,gx,gy,json);
}

// touches on the map, from the Swift interface: become SDL finger events for mobile.c
// phase: 0 down, 1 moved, 2 up, 3 cancelled (ends it without a tap); x, y: 0..1 across the window
void app_touch(int phase,long long finger,float x,float y)
{
	SDL_Event ev;

	memset(&ev,0,sizeof(ev));
	ev.type=phase==0 ? SDL_FINGERDOWN : phase==1 ? SDL_FINGERMOTION : SDL_FINGERUP;
	ev.tfinger.timestamp=SDL_GetTicks();
	ev.tfinger.touchId=APP_TOUCH_ID;
	ev.tfinger.fingerId=finger;
	ev.tfinger.x=x;
	ev.tfinger.y=y;
	ev.tfinger.pressure=phase==3 ? -1 : phase==2 ? 0 : 1;	// mobile.c: negative = cancelled
	ev.tfinger.windowID=SDL_GetWindowID(sdl_window);
	SDL_PushEvent(&ev);
}

/* ------------------------------------------------------------ files */

static volatile int file_result=0;	// 0 waiting, 1 picked, 2 cancelled

// from Swift once the picker has closed (and the file was copied to dest)
void app_file_done(int ok)
{
	file_result=ok ? 1 : 2;
}

// Load: the Files picker; copies the chosen file to dest. Waits for it.
int app_pick_file(const char *dest)
{
	file_result=0;
	tlg_ui_pick_file(dest);
	while (!file_result) app_wait(16);
	return file_result==1;
}

// Save: "Save to Files" for a file we just wrote (Swift takes a copy)
void app_export_file(const char *path,const char *name)
{
	tlg_ui_export_file(path,name);
}

// screenshots: the share sheet (Save Image, Save to Files, ...); Swift takes a copy
void app_share_file(const char *path)
{
	tlg_ui_share_file(path);
}

// "Back to login" while reconnecting or after the server ended the game
void app_leave_game(void)
{
	extern int quit;
	quit=1;
}
