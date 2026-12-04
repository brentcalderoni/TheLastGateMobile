/*
 * sdl_main.c - Linux/SDL2 entry point and platform layer.
 *
 * Takes the place of WinMain()/InitWindow() from main.c and implements the
 * shims declared in platform.h. SDL events are translated into the window
 * messages main.c's MainWndProc() already understands, so all key, text and
 * mouse handling stays shared with the Windows build.
 */
#define TLG_NO_PATH_MACROS
#include "platform.h"
#include <dirent.h>
#include <signal.h>
#include <sys/file.h>
#include "dd.h"
#include "common.h"
#include "inter.h"
#include "cursors.h"

SDL_Window *sdl_window=NULL;
SDL_Renderer *sdl_renderer=NULL;

extern int quit;
extern int screen_width,screen_height;
extern short screen_windowed;
extern short screen_renderdist;
extern char path[];
extern int tricky_flag;
extern int RED,GREEN,BLUE,RGBM,MAXCACHE;
extern char *DDERR;
extern HWND desk_hwnd;

int parse_cmd(char *s);
void say(char *input);
void log_system_data(void);
void init_xalloc(void);
void conv_init(void);
int init_pnglib(void);
int init_sound(HWND hwnd);
void engine(void);

/* ---------------------------------------------------------------- misc shims */

long filelength(int handle)
{
	struct stat st;

	if (fstat(handle,&st)) return -1;
	return (long)st.st_size;
}

short GetAsyncKeyState(int vk)
{
	SDL_Keymod mod=SDL_GetModState();
#ifdef TLG_TOUCH
	extern int mobile_mods,mobile_drag_mods;	// Shift/Ctrl/Alt chosen on the touch screen (mobile_ui.c)
	int vm=mobile_mods|mobile_drag_mods;

	if (vk==VK_SHIFT && (vm&1)) return (short)0x8000;
	if (vk==VK_CONTROL && (vm&2)) return (short)0x8000;
	if (vk==VK_MENU && (vm&4)) return (short)0x8000;
#endif
#ifdef TLG_WEB
	// The browser's interface keeps the keyboard (the chat box takes the typing),
	// so the game canvas never sees Shift / Ctrl / Alt: the page reports them
	// (web_set_mods), for Ctrl-clicks on the map and the highlights while held.
	if (mobile_on) {
		extern int web_key_mods;
		mod=(web_key_mods&1 ? KMOD_SHIFT : 0)|(web_key_mods&2 ? KMOD_CTRL : 0)|(web_key_mods&4 ? KMOD_ALT : 0);
	}
#endif

	switch (vk) {
		case VK_SHIFT:   return (mod&KMOD_SHIFT) ? (short)0x8000 : 0;
		case VK_CONTROL: return (mod&KMOD_CTRL)  ? (short)0x8000 : 0;
		case VK_MENU:    return (mod&KMOD_ALT)   ? (short)0x8000 : 0;
	}
	return 0;
}

#ifndef TLG_WEB	// web.c has browser versions of these two
int MessageBox(HWND hwnd,const char *text,const char *title,int flags)
{
	SDL_MessageBoxButtonData yesno[2]={
		{ SDL_MESSAGEBOX_BUTTON_RETURNKEY_DEFAULT, IDYES, "Yes" },
		{ SDL_MESSAGEBOX_BUTTON_ESCAPEKEY_DEFAULT, IDNO,  "No"  },
	};
	SDL_MessageBoxButtonData ok[1]={
		{ SDL_MESSAGEBOX_BUTTON_RETURNKEY_DEFAULT|SDL_MESSAGEBOX_BUTTON_ESCAPEKEY_DEFAULT, IDOK, "OK" },
	};
	SDL_MessageBoxData data;
	int button=IDOK;

	(void)hwnd;

	memset(&data,0,sizeof(data));
	data.window=sdl_window;
	data.title=title;
	data.message=text;
	if ((flags&0xF0)==MB_ICONSTOP) data.flags=SDL_MESSAGEBOX_ERROR;
	else if ((flags&0xF0)==MB_ICONEXCLAMATION) data.flags=SDL_MESSAGEBOX_WARNING;
	else data.flags=SDL_MESSAGEBOX_INFORMATION;

	if ((flags&0x0F)==MB_YESNO) {
		data.numbuttons=2; data.buttons=yesno; button=IDNO;
	} else {
		data.numbuttons=1; data.buttons=ok;
	}

	if (SDL_ShowMessageBox(&data,&button)) {
		fprintf(stderr,"%s: %s\n",title,text);
		return (flags&0x0F)==MB_YESNO ? IDNO : IDOK;
	}
	return button;
}

void platform_open_url(const char *url)
{
#ifdef TLG_APP
	if (SDL_OpenURL(url)) fprintf(stderr,"could not open %s\n",url);
#else
	if (SDL_OpenURL(url)) {
		char cmd[512];
		snprintf(cmd,sizeof(cmd),"xdg-open '%s' >/dev/null 2>&1 &",url);
		if (system(cmd)) fprintf(stderr,"could not open %s\n",url);
	}
#endif
}
#endif

/* ---------------------------------------------------------------- file paths */

// Resolve "dir\\File.EXT" style names: convert separators, then fix up the
// case of each path component that doesn't exist as written.
void tlg_fix_path(const char *in,char *out,int outlen)
{
	char tmp[1024],dir[1024],*comp,*next;
	DIR *d;
	struct dirent *de;
	int n;

	for (n=0; in[n] && n<(int)sizeof(tmp)-1; n++) tmp[n]=(in[n]=='\\') ? '/' : in[n];
	tmp[n]=0;

	snprintf(out,outlen,"%s",tmp);
	if (access(out,F_OK)==0) return;

	// walk the components and match each one case-insensitively
	if (tmp[0]=='/') { strcpy(dir,"/"); comp=tmp+1; }
	else { strcpy(dir,""); comp=tmp; }

	while (comp && *comp) {
		char found[256];

		next=strchr(comp,'/');
		if (next) *next++=0;

		snprintf(found,sizeof(found),"%s",comp);
		d=opendir(dir[0] ? dir : ".");
		if (d) {
			while ((de=readdir(d))) {
				if (!strcasecmp(de->d_name,comp)) {
					snprintf(found,sizeof(found),"%s",de->d_name); break;
				}
			}
			closedir(d);
		}
		n=strlen(dir);
		snprintf(dir+n,sizeof(dir)-n,"%s%s",(n && dir[n-1]!='/') ? "/" : "",found);
		comp=next;
	}
	snprintf(out,outlen,"%s",dir);
}

#if defined(TLG_WEB) || defined(TLG_APP)
// The settings file lives in the browser's persistent storage / in the iOS
// app's Application Support folder; the game data next to it is read-only.
static void web_redirect(char *fixed,int len)
{
	char name[16];

	if (strcasecmp(fixed,"TLG.dat") && strcasecmp(fixed,"TLG.map")) return;
	snprintf(name,sizeof(name),"%s",fixed);
#ifdef TLG_WEB
	snprintf(fixed,len,"/persist/%s",name);
#else
	snprintf(fixed,len,"%s/%s",app_data_dir(),name);
#endif
}
#endif

int tlg_open(const char *name,int flags,...)
{
	char fixed[1024];
	int mode=0;
	va_list args;

	if (flags&O_CREAT) {
		va_start(args,flags);
		mode=va_arg(args,int);
		va_end(args);
	}
	tlg_fix_path(name,fixed,sizeof(fixed));
#if defined(TLG_WEB) || defined(TLG_APP)
	web_redirect(fixed,sizeof(fixed));
#endif
#ifdef TLG_WEB
	if (flags&(O_WRONLY|O_RDWR)) web_storage_changed();
#endif

	return open(fixed,flags,mode);
}

FILE *tlg_fopen(const char *name,const char *mode)
{
	char fixed[1024];

	tlg_fix_path(name,fixed,sizeof(fixed));
#if defined(TLG_WEB) || defined(TLG_APP)
	web_redirect(fixed,sizeof(fixed));
#endif
#ifdef TLG_WEB
	if (strpbrk(mode,"wa+")) web_storage_changed();
#endif

	return fopen(fixed,mode);
}

/* ---------------------------------------------------------------- cursors */

static SDL_Cursor *cursors[TLG_NUM_CURSORS];
static int cur_cursor=-1;

static void init_cursors(void)
{
	int n;
	SDL_Surface *s;

	for (n=0; n<TLG_NUM_CURSORS; n++) {
		if (!tlg_cursors[n].pixels) continue;
		s=SDL_CreateRGBSurfaceWithFormatFrom((void*)tlg_cursors[n].pixels,tlg_cursors[n].w,tlg_cursors[n].h,
						     32,tlg_cursors[n].w*4,SDL_PIXELFORMAT_ARGB8888);
		if (!s) continue;
		cursors[n]=SDL_CreateColorCursor(s,tlg_cursors[n].hotx,tlg_cursors[n].hoty);
		SDL_FreeSurface(s);
	}
}

void platform_set_cursor(int type)
{
	if (type==cur_cursor) return;
	cur_cursor=type;

	if (type>=0 && type<TLG_NUM_CURSORS && cursors[type]) {
		SDL_SetCursor(cursors[type]);
		SDL_ShowCursor(SDL_ENABLE);
	} else {
		SDL_ShowCursor(SDL_DISABLE);	// Windows: SetCursor(NULL)
	}
}

/* ---------------------------------------------------------------- events */

static int vk_from_sdl(SDL_Keycode k)
{
	if (k>=SDLK_a && k<=SDLK_z) return 'A'+(k-SDLK_a);
	if (k>=SDLK_0 && k<=SDLK_9) return '0'+(k-SDLK_0);
	if (k>=SDLK_F1 && k<=SDLK_F12) return 112+(k-SDLK_F1);

	switch (k) {
		case SDLK_ESCAPE:    return 27;
		case SDLK_TAB:       return 9;
		case SDLK_BACKSPACE: return 8;
		case SDLK_RETURN:
		case SDLK_KP_ENTER:  return 13;
		case SDLK_DELETE:    return 46;
		case SDLK_INSERT:    return 45;
		case SDLK_PAGEUP:    return 33;
		case SDLK_PAGEDOWN:  return 34;
		case SDLK_END:       return 35;
		case SDLK_HOME:      return 36;
		case SDLK_LEFT:      return 37;
		case SDLK_UP:        return 38;
		case SDLK_RIGHT:     return 39;
		case SDLK_DOWN:      return 40;
	}
	return 0;
}

static int last_mx=0,last_my=0;

static LPARAM mouse_lparam(int x,int y)
{
	// clamp: in fullscreen the letterbox area can report coordinates outside the game screen
	if (x<0) x=0;
	if (y<0) y=0;
	if (x>=screen_width) x=screen_width-1;
	if (y>=screen_height) y=screen_height-1;
	last_mx=x; last_my=y;

	return MAKELPARAM(x,y);
}

void platform_pump_events(void)
{
	SDL_Event ev;
#ifdef TLG_WEB
	web_storage_flush();
#endif
#ifdef TLG_TOUCH
	mobile_tick();
#endif
	const unsigned char *t;
	int vk;
	float wheel;

	while (SDL_PollEvent(&ev)) {
#ifdef TLG_TOUCH
		if (mobile_event(&ev)) continue;
#endif
		switch (ev.type) {
#ifndef TLG_WEB
			case SDL_QUIT:
				// the Windows client has no close button; treat it like F12
				cmd_exit();
				break;
#endif

			case SDL_KEYDOWN:
				vk=vk_from_sdl(ev.key.keysym.sym);
				if (!vk) break;
				MainWndProc(desk_hwnd,(ev.key.keysym.mod&KMOD_ALT) ? WM_SYSKEYDOWN : WM_KEYDOWN,vk,0);
				if (vk==13) MainWndProc(desk_hwnd,WM_CHAR,13,0);
				break;

			case SDL_TEXTINPUT:
				for (t=(const unsigned char*)ev.text.text; *t; t++)
					if (*t>31 && *t<128) MainWndProc(desk_hwnd,WM_CHAR,*t,0);
				break;

			case SDL_MOUSEMOTION:
				MainWndProc(desk_hwnd,WM_MOUSEMOVE,0,mouse_lparam(ev.motion.x,ev.motion.y));
				break;

			case SDL_MOUSEBUTTONDOWN:
			case SDL_MOUSEBUTTONUP:
				if (ev.button.button==SDL_BUTTON_LEFT)
					MainWndProc(desk_hwnd,ev.type==SDL_MOUSEBUTTONDOWN ? WM_LBUTTONDOWN : WM_LBUTTONUP,0,mouse_lparam(ev.button.x,ev.button.y));
				else if (ev.button.button==SDL_BUTTON_RIGHT)
					MainWndProc(desk_hwnd,ev.type==SDL_MOUSEBUTTONDOWN ? WM_RBUTTONDOWN : WM_RBUTTONUP,0,mouse_lparam(ev.button.x,ev.button.y));
				break;

			case SDL_MOUSEWHEEL:
				wheel=ev.wheel.preciseY;
				if (ev.wheel.direction==SDL_MOUSEWHEEL_FLIPPED) wheel=-wheel;
				vk=(int)(wheel*120);
				if (vk) MainWndProc(desk_hwnd,WM_MOUSEWHEEL,MAKELPARAM(0,(short)vk),MAKELPARAM(last_mx,last_my));
				break;
		}
	}
}

/* ---------------------------------------------------------------- window */

void platform_apply_screenmode(void)
{
#ifdef TLG_APP
	return;		// always the whole screen
#endif
#ifdef TLG_WEB
	// the canvas always fills the page; "Fullscreen" makes the page fullscreen
	SDL_SetWindowFullscreen(sdl_window,screen_windowed ? 0 : SDL_WINDOW_FULLSCREEN_DESKTOP);
	return;
#endif
	SDL_SetWindowFullscreen(sdl_window,screen_windowed ? 0 : SDL_WINDOW_FULLSCREEN_DESKTOP);
	if (screen_windowed) {
		SDL_SetWindowSize(sdl_window,screen_width,screen_height);
		SDL_SetWindowPosition(sdl_window,SDL_WINDOWPOS_CENTERED,SDL_WINDOWPOS_CENTERED);
	}
}

static int create_window(void)
{
	char title[256];

	sprintf(title,MNAME" v%d.%02d.%02d",VERSION>>16,(VERSION>>8)&255,VERSION&255);

	SDL_SetHint(SDL_HINT_RENDER_SCALE_QUALITY,"nearest");

#ifdef TLG_APP
	sdl_window=SDL_CreateWindow(title,0,0,screen_width,screen_height,
				    SDL_WINDOW_FULLSCREEN|SDL_WINDOW_BORDERLESS|SDL_WINDOW_ALLOW_HIGHDPI);
	if (!sdl_window) return -1;
#else
	sdl_window=SDL_CreateWindow(title,SDL_WINDOWPOS_CENTERED,SDL_WINDOWPOS_CENTERED,
				    screen_width,screen_height,SDL_WINDOW_RESIZABLE|SDL_WINDOW_ALLOW_HIGHDPI);
	if (!sdl_window) return -1;
	SDL_SetWindowMinimumSize(sdl_window,screen_width/2,screen_height/2);
#endif

	sdl_renderer=SDL_CreateRenderer(sdl_window,-1,SDL_RENDERER_ACCELERATED);
	if (!sdl_renderer) sdl_renderer=SDL_CreateRenderer(sdl_window,-1,SDL_RENDERER_SOFTWARE);
	if (!sdl_renderer) return -2;

	// the game always renders at screen_width x screen_height; SDL scales it to
	// the window and maps mouse coordinates back
	SDL_RenderSetLogicalSize(sdl_renderer,screen_width,screen_height);
	SDL_SetRenderDrawColor(sdl_renderer,0,0,0,255);

	desk_hwnd=sdl_window;

	return 0;
}

/* ---------------------------------------------------------------- main */

// The Windows client refuses to start twice (except against a local server).
static int single_instance(void)
{
#if defined(TLG_WEB) || defined(TLG_APP)
	return 1;
#endif
	char name[512];
	const char *rt=getenv("XDG_RUNTIME_DIR");
	int fd;

	snprintf(name,sizeof(name),"%s/thelastgate-%d.lock",rt && *rt ? rt : "/tmp",(int)getuid());
	fd=open(name,O_RDWR|O_CREAT|O_CLOEXEC,0600);
	if (fd==-1) return 1;
	if (flock(fd,LOCK_EX|LOCK_NB)) return 0;

	return 1;	// fd intentionally kept open for the lifetime of the process
}

void options(void);
extern char host_addr[];

int main(int argc,char *argv[])
{
	char buf[2048];
	int n,tmp;

	signal(SIGPIPE,SIG_IGN);

	buf[0]=0;
	for (n=1; n<argc; n++) {
		strncat(buf,argv[n],sizeof(buf)-strlen(buf)-2);
		strcat(buf," ");
	}
	parse_cmd(buf);

	// assets and TLG.dat are relative to the working directory, as on Windows;
	// if they're not here (e.g. started from a desktop shortcut) use the binary's directory
#ifdef TLG_WEB
	if (chdir("/game")) fprintf(stderr,"game data missing\n");	// --preload-file target
	web_storage_init();
#endif
#ifdef TLG_APP
	app_init_paths();	// the game data is in the app bundle
#endif
	if (!path[0] && access("gx00.idx",F_OK)) {
		char *base=SDL_GetBasePath();
		if (base) {
			if (chdir(base)) fprintf(stderr,"could not change to %s\n",base);
			SDL_free(base);
		}
	}

	if (!single_instance() && strcmp(host_addr,"127.0.0.1")) {
		fprintf(stderr,"Another instance of "MNAME" is already running.\n");
		SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_ERROR,"Error","Another instance of "MNAME" is already running.",NULL);
		return 0;
	}

	// keep SIGINT/SIGTERM fatal; otherwise SDL turns them into SDL_QUIT,
	// which in-game only prints the "leave through a tavern" warning
	SDL_SetHint(SDL_HINT_NO_SIGNAL_HANDLERS,"1");
#ifdef TLG_WEB
	if (mobile_wanted()) SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS,"0");	// mobile.c handles touches itself
	// only take keys aimed at the game canvas, so the page's HTML text fields work
	SDL_SetHint(SDL_HINT_EMSCRIPTEN_KEYBOARD_ELEMENT,"#canvas");
#endif
#ifdef TLG_APP
	SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS,"0");	// the app's touch interface hands touches to mobile.c
	SDL_SetHint(SDL_HINT_ORIENTATIONS,"LandscapeLeft LandscapeRight Portrait PortraitUpsideDown");
#endif
#ifdef TLG_IOS
	SDL_SetHint(SDL_HINT_IOS_HIDE_HOME_INDICATOR,"1");
	SDL_SetHint(SDL_HINT_AUDIO_CATEGORY,"ambient");	// mixes with the player's music, follows the silent switch
#endif
#ifdef TLG_ANDROID
	// keep the game loop running in the background (it stays connected; nothing is drawn),
	// and never block in the event pump: the interface waits for the game's turn (android.c)
	SDL_SetHint(SDL_HINT_ANDROID_BLOCK_ON_PAUSE,"0");
	SDL_SetHint(SDL_HINT_ANDROID_BLOCK_ON_PAUSE_PAUSEAUDIO,"1");
	SDL_SetHint(SDL_HINT_ANDROID_TRAP_BACK_BUTTON,"0");	// Back closes the interface's panels
#endif

	if (SDL_Init(SDL_INIT_VIDEO|SDL_INIT_EVENTS|SDL_INIT_TIMER)) {
		fprintf(stderr,"SDL_Init failed: %s\n",SDL_GetError());
		return 1;
	}

	screen_renderdist=RENDERDIST;
	screen_windowed=1;
	setres_default();
	load_options();
	setres_default();	// screen offsets depend on the windowed flag loaded above

	if (create_window()) {
		SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_ERROR,"Error",SDL_GetError(),NULL);
		return 1;
	}
#ifdef TLG_APP
	app_attach_ui();	// after the renderer: it adds its own view to the window
#endif
	init_cursors();
	platform_set_cursor(CT_NONE);

	init_xalloc();

	// The Windows client initialises DirectDraw after the options dialog. The
	// SDL launcher draws with the game's own fonts, so graphics come first.
	tmp=dd_init_windowed(desk_hwnd,screen_width,screen_height);
	if (tmp!=0) {
		sprintf(buf,"Graphics init failed with code %d.\n%s",-tmp,DDERR?DDERR:"");
		SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_ERROR,"Graphics init failed.",buf,sdl_window);
		return 1;
	}
	conv_init();
	init_pnglib();
	dd_init_sprites();

#ifdef TLG_APP
	// An iOS app doesn't quit: when a game ends, it's back to the login screen.
	for (n=0; ; n++) {
#endif
	options();		// login screen; returns once connected (or quit)
	if (quit) {
		dd_deinit();
		SDL_Quit();
		return 0;
	}

#ifdef TLG_TOUCH
	if (mobile_wanted()) {
		screen_windowed=1;	// the browser handles fullscreen; keep the windowed layout mobile.c expects
		mobile_set_enabled(1);
	}
#endif
	setres_default();
	platform_apply_screenmode();

#ifdef TLG_APP
	if (n==0) {
#endif
	init_engine();

	init_sound(desk_hwnd);
#ifdef TLG_APP
	}
#endif

	sprintf(buf,"|R=%04X, G=%04X, B=%04X, RGBM=%d",RED,GREEN,BLUE,RGBM);
	say(buf);

	log_system_data();

#ifndef TLG_APP
	SDL_StartTextInput();	// on iOS this would bring up the on-screen keyboard
#endif

#ifdef TLG_WEB
	web_set_in_game(1);
#endif
#ifdef TLG_APP
	app_set_in_game(1);
#endif
	engine();
#ifdef TLG_WEB
	web_set_in_game(0);
#endif
#ifdef TLG_APP
	app_set_in_game(0);
	save_options();
	xmap_save();
	mobile_set_enabled(0);
	so_end_session();
	eng_reset_session();
	quit=0;
	}
#endif

	dd_deinit();
	save_options();
	xmap_save();
	SDL_Quit();

	return 0;
}
