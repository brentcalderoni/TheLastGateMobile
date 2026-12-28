/*
 * platform.h - Linux/SDL2 compatibility layer for The Last Gate client.
 *
 * Only used when building with -DTLG_SDL (see Makefile.linux). It stands in
 * for the Win32 / Borland headers the original sources include, and provides
 * small shims for the handful of Win32 and Borland runtime calls the shared
 * game code still uses, so that engine.c, inter.c, socket.c, etc. compile
 * unchanged apart from their include blocks.
 */
#ifndef TLG_PLATFORM_H
#define TLG_PLATFORM_H

#include <stdio.h>
#include <stdlib.h>
#include <stdarg.h>
#include <string.h>
#include <strings.h>
#include <ctype.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <math.h>
#include <time.h>
#include <sys/types.h>
#include <sys/stat.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <netdb.h>

#include <SDL.h>

/* the game has a global "int gamma"; glibc's math.h declares a gamma() function */
#define gamma tlg_gamma

/* ---------------- Borland / Win32 type & keyword compatibility ---------------- */

typedef void *HWND;
typedef void *HANDLE;
typedef void *HINSTANCE;
typedef unsigned int DWORD;
typedef unsigned short WORD;
typedef unsigned int UINT;
typedef long LRESULT;
typedef unsigned int WPARAM;
typedef unsigned int LPARAM;
typedef struct { int x, y; } POINT;

#define FAR
#define PASCAL
#define pascal
#define _export
#define APIENTRY

#ifndef min
#define min(a,b) (((a)<(b))?(a):(b))
#endif
#ifndef max
#define max(a,b) (((a)>(b))?(a):(b))
#endif

#ifndef O_BINARY
#define O_BINARY 0
#endif
#define O_DENYNONE 0

#define random(n)    (rand()%(n))
#define randomize()  srand((unsigned)time(NULL))

#define GetTickCount() ((unsigned int)SDL_GetTicks())
#define Sleep(ms)      SDL_Delay(ms)

long filelength(int handle);

/* ---------------- keyboard state ---------------- */

#define VK_SHIFT    0x10
#define VK_CONTROL  0x11
#define VK_MENU     0x12

short GetAsyncKeyState(int vk);

/* ---------------- window messages (fed to MainWndProc from SDL events) ---------------- */

#define WM_DESTROY      0x0002
#define WM_PAINT        0x000F
#define WM_KEYDOWN      0x0100
#define WM_CHAR         0x0102
#define WM_SYSKEYDOWN   0x0104
#define WM_MENUCHAR     0x0120
#define WM_MOUSEMOVE    0x0200
#define WM_LBUTTONDOWN  0x0201
#define WM_LBUTTONUP    0x0202
#define WM_RBUTTONDOWN  0x0204
#define WM_RBUTTONUP    0x0205
#define WM_MOUSEWHEEL   0x020A
#define MNC_CLOSE       1

#define LOWORD(l)        ((WORD)((DWORD)(l) & 0xffff))
#define HIWORD(l)        ((WORD)(((DWORD)(l) >> 16) & 0xffff))
#define MAKELPARAM(l,h)  ((LPARAM)(((WORD)(l)) | (((DWORD)(WORD)(h)) << 16)))
#define GET_X_LPARAM(lp) ((int)(short)LOWORD(lp))
#define GET_Y_LPARAM(lp) ((int)(short)HIWORD(lp))
#define ScreenToClient(h,p) ((void)0)   /* SDL already reports client coordinates */

LRESULT MainWndProc(HWND hWnd, UINT message, WPARAM wParam, LPARAM lParam);

/* ---------------- message boxes ---------------- */

#define MB_OK              0x00
#define MB_YESNO           0x04
#define MB_ICONSTOP        0x10
#define MB_ICONQUESTION    0x20
#define MB_ICONEXCLAMATION 0x30
#define MB_APPLMODAL       0x00
#define IDOK     1
#define IDCANCEL 2
#define IDYES  6
#define IDNO   7

int MessageBox(HWND hwnd, const char *text, const char *title, int flags);
#define MessageBeep(x) ((void)0)

/* ---------------- login dialog plumbing (socket.c talks to the launcher) ---------------- */

void launcher_set_text(int id, const char *text);
void launcher_end(void);
#define SetDlgItemText(hwnd,id,text) launcher_set_text((id),(text))
#define EndDialog(hwnd,ret)          launcher_end()

/* ---------------- sockets ---------------- */

#define WSAGetLastError()     (errno)
#define WSASetLastError(x)    (errno=(x))
#define WSAEWOULDBLOCK        EWOULDBLOCK
#define WSAEINTR              EINTR
#define WSAEINPROGRESS        EINPROGRESS
#define WSAEFAULT             EFAULT
#define WSAENETDOWN           ENETDOWN
#define WSAENOTCONN           ENOTCONN
#define WSAENETRESET          ENETRESET
#define WSAENOTSOCK           ENOTSOCK
#define WSAEOPNOTSUPP         EOPNOTSUPP
#define WSAESHUTDOWN          ESHUTDOWN
#define WSAEMSGSIZE           EMSGSIZE
#define WSAEINVAL             EINVAL
#define WSAECONNABORTED       ECONNABORTED
#define WSAETIMEDOUT          ETIMEDOUT
#define WSAECONNRESET         ECONNRESET
#define WSANOTINITIALISED     (-12345)
#define ioctlsocket(s,cmd,arg) ioctl((s),(cmd),(arg))
typedef unsigned long u_long;

/* ---------------- event pump / cursor ---------------- */

void platform_pump_events(void);
void platform_set_cursor(int type);
void platform_open_url(const char *url);

/* ---------------- file paths ----------------
 * The game builds paths like "sfx\\12.wav" and the asset files have mixed-case
 * names (e.g. "12.WAV"). tlg_open/tlg_fopen convert backslashes and fall back
 * to a case-insensitive lookup so the original path strings keep working.
 */
/* engine.c: the explored minimap, kept in TLG.map */
void xmap_load(void);
void xmap_save(void);
int xmap_export(void);			// the login screen's Export map: its size, 0 for none
unsigned char *xmap_export_buf(void);	// and the file itself, until the next export
int   tlg_open(const char *name, int flags, ...);
FILE *tlg_fopen(const char *name, const char *mode);
void  tlg_fix_path(const char *in, char *out, int outlen);

#ifndef TLG_NO_PATH_MACROS
#define open(...)  tlg_open(__VA_ARGS__)
#define fopen(n,m) tlg_fopen((n),(m))
#endif

/* ---------------- browser build (Emscripten, -DTLG_WEB) ---------------- */
#ifdef TLG_WEB
#include <emscripten.h>

/* blocking waits must yield to the browser (needs -sASYNCIFY) */
#undef Sleep
#define Sleep(ms)     web_sleep(ms)
#define SDL_Delay(ms) web_sleep(ms)
void web_sleep(int ms);
extern unsigned int web_last_yield;	/* SDL_GetTicks() of the last time the browser got a turn */

/* socket.c's TCP connection becomes a WebSocket to the page's server */
int  web_connect(const char *host, int port);	// host NULL: the page server's own game server
int  web_send(const void *buf, int len);
int  web_recv(void *buf, int len);
void web_wait(int ms);
#define send(s,b,l,f) web_send((b),(l))
#define recv(s,b,l,f) web_recv((b),(l))
#undef ioctlsocket
#define ioctlsocket(s,cmd,arg) 0

void web_storage_init(void);
void web_storage_changed(void);
void web_storage_flush(void);
int  web_pick_file(const char *dest, const char *accept);
void web_download(const char *path, const char *name);
void web_set_in_game(int flag);
#endif

/* ---------------- build options ----------------
 * TLG_NO_MAP_EXTRAS=1: leaves out keeping the explored map between runs, for a
 * build closer to the original game (TLG.map is neither read nor written; the
 * map is explored afresh each run). Set it with -DTLG_NO_MAP_EXTRAS=1 (Linux / browser: CFLAGS), in the
 * iOS project's TLG_NO_MAP_EXTRAS build setting, or with
 * ./gradlew -PnoMapExtras (Android).
 */
#ifndef TLG_NO_MAP_EXTRAS
#define TLG_NO_MAP_EXTRAS 0
#endif

/* ---------------- the phone / tablet apps ----------------
 * iOS (-DTLG_IOS, see ios.c and ios/) and Android (-DTLG_ANDROID, see
 * android.c and android/) share everything here: the same C client with a
 * native touch interface around the map, reconnecting instead of quitting.
 */
#if defined(TLG_IOS) || defined(TLG_ANDROID)
#define TLG_APP 1
#endif

#ifdef TLG_APP
extern int app_background;		/* the app is in the background: don't draw */
extern int app_keepalive;		/* iOS: kept running in the background (silent audio): reconnect there too */
void app_init_paths(void);		/* game data shipped with the app, settings in the app's own storage */
const char *app_data_dir(void);
const char *app_temp_dir(void);
void app_attach_ui(void);		/* puts the native touch interface over the SDL window */
void app_set_in_game(int flag);
void app_wait(int ms);			/* waits while keeping the app (and the login screen) responsive */
int  app_recently_backgrounded(void);
int  app_tcp_connect(const char *host, int port);
int  app_pick_file(const char *dest);
void app_export_file(const char *path, const char *name);
void app_share_file(const char *path);

/* The touches the app's touch surface hands to mobile.c (app_touch) carry this
   touch device id. SDL's own view reports touches too, and it can get touches
   that land on the interface (a tap on Select walked there): mobile.c drops
   every finger event that doesn't carry it. */
#define APP_TOUCH_ID 0x544C47

/* socket.c: the connection is re-established instead of quitting the app */
extern int so_lost;
void so_session_check(void);
void so_end_session(void);
void eng_reset_session(void);
#endif

#ifdef TLG_ANDROID
extern float app_density;	/* pixels per dp: mobile.c lays out in dp, like iOS points */

/* On Android the game loop runs on SDL's own thread and the Kotlin interface
   on the main thread. They take turns, as on iOS (where both are on the main
   thread): the game holds app_lock except while it sleeps, and every call the
   interface makes into the game takes it (android.c). */
void app_delay(int ms);
#undef Sleep
#define Sleep(ms)     app_delay(ms)
#define SDL_Delay(ms) app_delay(ms)
#endif

/* ---------------- touch layout (mobile.c, mobile_ui.c): browser and apps ---------------- */
#if defined(TLG_WEB) || defined(TLG_APP)
#define TLG_TOUCH 1

#ifndef TLG_WEB
#define EMSCRIPTEN_KEEPALIVE	/* the touch interface calls these; the apps' native code does so directly */
#endif

extern int mobile_on;
int mobile_gui_at(int x,int y);	/* mobile.c: a point of the desktop interface the touch layout shows */
int  mobile_wanted(void);
void mobile_set_enabled(int on);
void mobile_tick(void);
int  mobile_event(SDL_Event *ev);
void mobile_strip_gui(void);
void dd_world_save(void);
void dd_world_restore(const SDL_Rect *keep,int nkeep,const float *dx,const float *dy);

/* the touch interface itself (web.c: web/mobile-ui.js and shell.html; ios.c / android.c: the apps) */
int  touch_wanted(void);
void touch_haptic(int ms);
void touch_map_menu(float x, float y, int gx, int gy, const char *json);

/* A long press or an action button dragged onto the map aims this far (css px /
   points / dp) above the finger, so the finger doesn't hide what it is aimed at. */
#define TOUCH_LIFT 44
void touch_login_show(int on);
#endif

extern int so_net_state;	/* 0 connected, 1 connection lost, 2 reconnecting (socket.c) */

#endif /* TLG_PLATFORM_H */
