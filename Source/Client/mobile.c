        /*
 * mobile.c - touch layout for phones and tablets: the browser build (-DTLG_WEB)
 * and the iOS app (-DTLG_IOS). The interface around the map is HTML in the
 * browser (web/mobile-ui.js) and SwiftUI in the iOS app (ios/).
 *
 * The game still draws its normal 1280x720 screen. On phones and tablets that
 * screen is not shown as-is; instead:
 *   - the map around the player fills the display (pinch / +/- to zoom),
 *   - a few small pieces stay on screen (vitals, the last chat lines, the spell
 *     quickbar),
 *   - every other panel (inventory, stats, chat, ...) is a region of the game
 *     screen that pops up enlarged when its toolbar button (web/shell.html) is
 *     tapped; shops and other windows pop up on their own.
 * Touches are mapped back to game-screen coordinates and fed to MainWndProc,
 * so all of the original interface logic is used unchanged.
 *
 * Touch: tap = left click, long press = right click, drag inside a panel =
 * scroll wheel, two fingers = zoom.
 */
#include "platform.h"
#include "common.h"
#include "inter.h"

extern SDL_Window *sdl_window;
extern SDL_Renderer *sdl_renderer;
extern int screen_width,screen_height;

int mobile_on=0;

/* ------------------------------------------------------------ regions of the 1280x720 game screen */

enum { P_ITEMS, P_STATS, P_SPELLS, P_CHAT, P_INFO, P_MAP, P_COUNT, P_DIALOG=P_COUNT };

struct panel {
	int n;			// number of source rectangles (stacked vertically)
	SDL_Rect src[2];
};

static const struct panel panels[P_COUNT+1]={
	{ 1, { {  256,  2, 588,206 } } },			// inventory, money, equipment
	{ 1, { {    2,  2, 248,332 } } },			// attributes, skills, vitals
	{ 1, { { 1030,584, 250,134 } } },			// spell buttons, buffs, mode buttons
	{ 1, { {  970,  2, 308,250 } } },			// chat log
	{ 2, { {  840,  2, 134,196 }, { 1104,258,174,54 } } },	// look, weapon/armor/exp
	{ 1, { {    2,576, 226,142 } } },			// minimap, zoom, compass
	{ 1, { {  476,282, 328,328 } } },			// shop / depot / waypoints / skill tree / book (GUI_SHOP_X/Y)
};


extern int show_look;

#define PLAYER_X 637	// where the player stands on the game screen
#define PLAYER_Y 440
#define TOOLBAR  0	// the HTML interface reports what it covers through mobile_set_inset()
#define CHATBAR  58	// css px at the bottom for the chat input box (chat panel open)

static int open_panel=-1;
static int inset_right=0,inset_bottom=0;	// css px covered by the HTML interface (sheets, bottom bars)
static int inset_left=0;			// and on the left (the iPad's docked bag)

EMSCRIPTEN_KEEPALIVE void mobile_set_inset(int right,int bottom)
{
	inset_right=right;
	inset_bottom=bottom;
}

EMSCRIPTEN_KEEPALIVE void mobile_set_inset_left(int left)
{
	inset_left=left;
}
// The window's size in the units the touch interface works in: css px in the
// browser, points on iOS, dp on Android (SDL's Android window is in pixels;
// mobile_render() scales up to the renderer's real pixels).
static void window_size(int *w,int *h)
{
	SDL_GetWindowSize(sdl_window,w,h);
#ifdef TLG_ANDROID
	if (app_density>0) { *w=(int)(*w/app_density+0.5f); *h=(int)(*h/app_density+0.5f); }
#endif
}

static int pin_quick=1;
static float zoom=0;	// css px per game px for the map; 0 = pick a default

static float zoom_min(void);

/* ------------------------------------------------------------ layout */

#define MAXAREA 8
static struct area {
	SDL_Rect src;		// game screen
	SDL_FRect dst;		// window (css px)
	int panel;		// panel id, or -1 for HUD pieces / the map
} areas[MAXAREA];
static int nareas;

int mobile_native_shop(void);
int mobile_native_note(void);
int mobile_native_wps(void);
int mobile_native_tree(void);

static int dialog_open(void)
{
	return (show_shop && !mobile_native_shop()) || (show_wps && !mobile_native_wps()) || (show_tree && !mobile_native_tree()) ||
	       (!mobile_native_note() && (show_book || show_motd || show_newp || show_tuto));
}

// is this game screen point on a part of the desktop interface the touch layout shows (mobile_strip_gui)?
int mobile_gui_at(int x,int y)
{
	SDL_Point p={ x,y };
	int i;

	if (dialog_open() && SDL_PointInRect(&p,&panels[P_DIALOG].src[0])) return 1;
	if (open_panel>=0) for (i=0; i<panels[open_panel].n; i++) if (SDL_PointInRect(&p,&panels[open_panel].src[i])) return 1;
	return 0;
}

static void add_area(SDL_Rect src,float x,float y,float scale,int panel)
{
	if (nareas>=MAXAREA) return;
	areas[nareas].src=src;
	areas[nareas].dst.x=x; areas[nareas].dst.y=y;
	areas[nareas].dst.w=src.w*scale; areas[nareas].dst.h=src.h*scale;
	areas[nareas].panel=panel;
	nareas++;
}

// fit a (possibly two-part) panel into the box and add its areas
static void place_panel(int p,float bx,float by,float bw,float bh)
{
	const struct panel *pn=&panels[p];
	int i,sw=0,sh=0;
	float s,x,y;

	for (i=0; i<pn->n; i++) { sw=max(sw,pn->src[i].w); sh+=pn->src[i].h; }
	s=min(bw/sw,bh/sh);
	if (s>3) s=3;
	x=bx+(bw-sw*s)/2;
	y=by+(bh-sh*s)/2;
	for (i=0; i<pn->n; i++) {
		add_area(pn->src[i],x+(sw-pn->src[i].w)*s/2,y,s,p);
		y+=pn->src[i].h*s;
	}
}

static void layout(void)
{
	int w,h;
	float hs,mw,mh,sx,sy;
	SDL_Rect m;
	int shown[2],ns=0,i;

	window_size(&w,&h);
	nareas=0;

#ifdef TLG_APP
	if (zoom<=0) zoom=0.65f;	// the app starts almost fully zoomed out (0.6 is all the way)
#else
	// a browser window as tall as a tablet or more starts with the whole view on
	// screen, as the iPad does; a phone's smaller one closer in
	if (zoom<=0) zoom=h>=600 ? clamp(h/720.0f,zoom_min(),4.0f) : clamp(h/330.0f,0.8f,2.5f);
#endif

	// map: the area around the player, filling the window
	if (zoom<zoom_min()) zoom=zoom_min();
	mw=w/zoom; mh=h/zoom;
	if (mw>screen_width) mw=screen_width;
	if (mh>screen_height) mh=screen_height;
	sx=clamp(PLAYER_X-mw/2,0,screen_width-mw);
	sy=clamp(PLAYER_Y-mh/2,0,screen_height-mh);
	m.x=(int)sx; m.y=(int)sy; m.w=(int)mw; m.h=(int)mh;
	if (nareas<MAXAREA) {
		float s=min(w/mw,h/mh);
		areas[nareas].src=m;
		areas[nareas].dst.w=mw*s; areas[nareas].dst.h=mh*s;
		areas[nareas].dst.x=(w-areas[nareas].dst.w)/2; areas[nareas].dst.y=(h-areas[nareas].dst.h)/2;
		areas[nareas].panel=-1;
		nareas++;
	}

	(void)hs;

	// pop-up panels: a game window (shop etc.), the character you just looked
	// at, and/or the one picked from the toolbar (the minimap)
	if (dialog_open()) shown[ns++]=P_DIALOG;
	if (open_panel>=0) shown[ns++]=open_panel;	// looks: the interface shows them itself

	if (open_panel==P_CHAT) h-=CHATBAR;	// keep the newest lines above the input box
	w-=inset_right+inset_left;		// keep game windows clear of the HTML sheets / bars
	h-=inset_bottom;

	if (ns==1) place_panel(shown[0],inset_left+8,8,w-TOOLBAR-16,h-16);
	else if (ns==2) {
		if (w>=h) {
			float half=(w-TOOLBAR-24)/2.0f;
			place_panel(shown[0],inset_left+8,8,half,h-16);
			place_panel(shown[1],inset_left+16+half,8,half,h-16);
		} else {
			float half=(h-24)/2.0f;
			place_panel(shown[0],inset_left+8,8,w-TOOLBAR-16,half);
			place_panel(shown[1],inset_left+8,16+half,w-TOOLBAR-16,half);
		}
	}
	(void)i;
}

/* ------------------------------------------------------------ no desktop interface */

// called at the end of each frame (engine.c): put the world back over the
// desktop interface, except for the game windows the touch layout shows
void mobile_view_diamond(float *x,float *y);

void mobile_strip_gui(void)
{
	SDL_Rect keep[4];
	float dx[4],dy[4];
	int n=0,i;

	if (dialog_open()) keep[n++]=panels[P_DIALOG].src[0];
	if (open_panel>=0 && open_panel!=P_INFO) for (i=0; i<panels[open_panel].n && n<4; i++) keep[n++]=panels[open_panel].src[i];

	mobile_view_diamond(dx,dy);
	dd_world_restore(keep,n,dx,dy);	// and black beyond the playfield
}

/* ------------------------------------------------------------ drawing */

int mobile_aim_boxes(float *gx,float *gy,int *kind,int max);

// a tile's diamond around cx/cy (output pixels), half width hw, grown by d
static void diamond(float cx,float cy,float hw,float hh,float d)
{
	SDL_FPoint p[5];
	float e=hw+d,f=e*hh/hw;

	p[0].x=cx; p[0].y=cy-f; p[1].x=cx+e; p[1].y=cy; p[2].x=cx; p[2].y=cy+f; p[3].x=cx-e; p[3].y=cy; p[4]=p[0];
	SDL_RenderDrawLinesF(sdl_renderer,p,5);
}

// The target boxes of a long press / an action drag (mobile_aim_boxes): a
// diamond around each tile, on the map (area 0). rx/ry: window to output pixels.
static void draw_aim(float rx,float ry)
{
	static const unsigned char col[5][3]={
		{ 255,235,150 },	// the tile aimed at
		{ 255,200, 60 },	// the tile, locked
		{ 255, 90, 70 },	// someone
		{ 120,220,255 },	// an item
		{ 160,160,160 },	// nothing to do there
	};
	float gx[4],gy[4],sx,sy,cx,cy,hw,hh,k;
	int kind[4],n,i;
	struct area *a=&areas[0];

	if (nareas<1 || (n=mobile_aim_boxes(gx,gy,kind,4))<1) return;
	sx=a->dst.w/a->src.w*rx; sy=a->dst.h/a->src.h*ry;

	for (i=0; i<n; i++) {
		cx=a->dst.x*rx+(gx[i]-a->src.x)*sx;
		cy=a->dst.y*ry+(gy[i]-a->src.y)*sy;
		hw=16*sx; hh=8*sy;	// a floor tile is 32x16 on the game screen
		SDL_SetRenderDrawColor(sdl_renderer,0,0,0,170);	// dark edges, so it shows on any ground
		diamond(cx,cy,hw,hh,-2*rx);
		diamond(cx,cy,hw,hh,2*rx);
		SDL_SetRenderDrawColor(sdl_renderer,col[kind[i]][0],col[kind[i]][1],col[kind[i]][2],255);
		for (k=-1.5f; k<=1.5f; k+=0.5f) diamond(cx,cy,hw,hh,k*rx);	// a few pixels thick
	}
}

void mobile_render(SDL_Texture *tex)
{
	int w,h,ow,oh,i;
	float rx,ry;
	SDL_FRect d;

	layout();

	window_size(&w,&h);
	SDL_GetRendererOutputSize(sdl_renderer,&ow,&oh);
	rx=(float)ow/w; ry=(float)oh/h;

	SDL_SetRenderDrawBlendMode(sdl_renderer,SDL_BLENDMODE_BLEND);
	SDL_SetRenderDrawColor(sdl_renderer,0,0,0,255);
	SDL_RenderClear(sdl_renderer);

	for (i=0; i<nareas; i++) {
		d.x=areas[i].dst.x*rx; d.y=areas[i].dst.y*ry; d.w=areas[i].dst.w*rx; d.h=areas[i].dst.h*ry;
		if (i>0) {	// frame around everything that sits on top of the map
			SDL_FRect f={ d.x-3*rx, d.y-3*ry, d.w+6*rx, d.h+6*ry };
			SDL_SetRenderDrawColor(sdl_renderer,0,0,0,200);
			SDL_RenderFillRectF(sdl_renderer,&f);
			SDL_SetRenderDrawColor(sdl_renderer,150,130,70,255);
			SDL_RenderDrawRectF(sdl_renderer,&f);
		}
		SDL_RenderCopyF(sdl_renderer,tex,&areas[i].src,&d);
		if (i==0) { draw_aim(rx,ry); }
	}

	SDL_RenderPresent(sdl_renderer);
}

/* ------------------------------------------------------------ input */

static int map_point(float x,float y,int *gx,int *gy);

// is this window point (css px) on the map itself (not on a game window)? -> game screen coords
int mobile_map_point(float x,float y,int *gx,int *gy)
{
	layout();
	return map_point(x,y,gx,gy)==0;
}

// window (css px) -> game screen; topmost area wins. Returns area index or -1.
static int map_point(float x,float y,int *gx,int *gy)
{
	int i;
	struct area *a;

	for (i=nareas-1; i>=0; i--) {
		a=&areas[i];
		if (x<a->dst.x || y<a->dst.y || x>=a->dst.x+a->dst.w || y>=a->dst.y+a->dst.h) continue;
		*gx=a->src.x+(int)((x-a->dst.x)*a->src.w/a->dst.w);
		*gy=a->src.y+(int)((y-a->dst.y)*a->src.h/a->dst.h);
		return i;
	}
	return -1;
}

// game screen -> window (css px / points), on the map
void mobile_window_point(int gx,int gy,float *x,float *y)
{
	struct area *a=&areas[0];

	layout();
	*x=a->dst.x+(gx-a->src.x)*a->dst.w/a->src.w;
	*y=a->dst.y+(gy-a->src.y)*a->dst.h/a->src.h;
}

// The playfield's corners in the window (css px / points), as x/y pairs: top,
// right, bottom, left (the iPad's touchpad mode keeps its controls in the black beyond)
EMSCRIPTEN_KEEPALIVE void ui_view_diamond(float *xy)
{
	float dx[4],dy[4];
	int i;

	mobile_view_diamond(dx,dy);
	for (i=0; i<4; i++) mobile_window_point((int)dx[i],(int)dy[i],&xy[2*i],&xy[2*i+1]);
}

static void send_mouse(UINT msg,int gx,int gy)
{
	extern HWND desk_hwnd;
	MainWndProc(desk_hwnd,msg,0,MAKELPARAM(clamp(gx,0,screen_width-1),clamp(gy,0,screen_height-1)));
}

static void send_wheel(int gx,int gy,int delta)
{
	extern HWND desk_hwnd;
	MainWndProc(desk_hwnd,WM_MOUSEWHEEL,MAKELPARAM(0,(short)delta),MAKELPARAM(gx,gy));
}

extern int mobile_mods;
int  mobile_tap_mods(void);
void mobile_map_longpress(float x,float y);
int  mobile_aim(float x,float y);
void mobile_aim_off(void);
void mobile_ui_tick(void);
void mobile_cursor_tick(void);

// a click at a game-screen position with virtual Shift (1) / Ctrl (2) / Alt (4)
void mobile_click(int gx,int gy,int right,int mods)
{
	mobile_mods=mods;
	send_mouse(WM_MOUSEMOVE,gx,gy);
	send_mouse(right ? WM_RBUTTONDOWN : WM_LBUTTONDOWN,gx,gy);
	send_mouse(right ? WM_RBUTTONUP : WM_LBUTTONUP,gx,gy);
	mobile_mods=0;
}

#define LONGPRESS 450	// ms (in a game window: a right click)
#define AIM_DELAY 180	// ms held still on the map before the target box shows (TOUCH_LIFT above the finger)
#define AIM_HOLD  450	// ms the finger then rests before the menu opens and the target locks
#define AIM_SLOP  8	// css px the finger may wander while resting
#define MOVESLOP  12	// css px before a touch counts as a drag
#define WHEELSTEP 26	// css px of drag per scroll step

static struct {
	int active;		// one finger down
	SDL_FingerID id;
	float x0,y0,x,y;
	int gx,gy,area;		// where it went down (game screen)
	unsigned int t0;
	int moved,done,scrolled;
	int aiming;		// on the map: the target box is up (mobile_aim), the menu opens when the finger rests
	float rx,ry;		// where the finger rests while aiming
	unsigned int rt;	// since when
	int pinch;		// two fingers down
	SDL_FingerID id2;
	float x2,y2,d0,zoom0;
} touch;

static int last_gx=PLAYER_X,last_gy=PLAYER_Y;

#define DOUBLETAP  300	// ms between the taps of a double tap
#define DOUBLESLOP 40	// css px between the taps of a double tap

static struct {
	int on;			// the last tap was a plain walk on the map
	unsigned int t;
	float x,y;
} last_tap;

static float fdist(float ax,float ay,float bx,float by)
{
	return sqrtf((ax-bx)*(ax-bx)+(ay-by)*(ay-by));
}

static void finger_down(SDL_TouchFingerEvent *f,int w,int h)
{
	float x=f->x*w,y=f->y*h;

	if (touch.active && !touch.pinch && f->fingerId!=touch.id) {	// second finger: zoom
		touch.pinch=1;
		touch.id2=f->fingerId;
		touch.x2=x; touch.y2=y;
		touch.d0=fdist(touch.x,touch.y,x,y);
		touch.zoom0=zoom;
		touch.done=1;
		if (touch.aiming) { touch.aiming=0; mobile_aim_off(); }
		return;
	}
	if (touch.active) return;

	memset(&touch,0,sizeof(touch));
	touch.active=1;
	touch.id=f->fingerId;
	touch.x0=touch.x=x; touch.y0=touch.y=y;
	touch.t0=SDL_GetTicks();
	touch.area=map_point(x,y,&touch.gx,&touch.gy);
	if (touch.area>=0) {
		last_gx=touch.gx; last_gy=touch.gy;
		send_mouse(WM_MOUSEMOVE,touch.gx,touch.gy);
	}
}

static void finger_motion(SDL_TouchFingerEvent *f,int w,int h)
{
	float x=f->x*w,y=f->y*h,d;
	int steps;

	if (!touch.active) return;

	if (touch.pinch) {
		if (f->fingerId==touch.id) { touch.x=x; touch.y=y; }
		else if (f->fingerId==touch.id2) { touch.x2=x; touch.y2=y; }
		d=fdist(touch.x,touch.y,touch.x2,touch.y2);
		if (touch.d0>10) zoom=clamp(touch.zoom0*d/touch.d0,zoom_min(),4.0f);
		return;
	}
	if (f->fingerId!=touch.id) return;

	touch.x=x; touch.y=y;
	if (touch.aiming && !touch.done) {
		// the box follows the finger; the menu waits until it rests again
		if (fdist(x,y,touch.rx,touch.ry)>AIM_SLOP) { touch.rx=x; touch.ry=y; touch.rt=SDL_GetTicks(); }
		if (!mobile_aim(x,y-TOUCH_LIFT)) touch.rt=SDL_GetTicks();	// off the map: nothing to open a menu on
		return;
	}
	if (!touch.moved && fdist(x,y,touch.x0,touch.y0)>MOVESLOP) touch.moved=1;

	// dragging over a panel scrolls it (inventory, skills, chat, ...)
	if (touch.moved && !touch.done && touch.area>=0 && areas[touch.area].panel>=0) {
		steps=(int)((touch.y0-y)/WHEELSTEP)-touch.scrolled;
		while (steps>0) { send_wheel(touch.gx,touch.gy,-120); touch.scrolled++; steps--; }
		while (steps<0) { send_wheel(touch.gx,touch.gy,120); touch.scrolled--; steps++; }
	}
}

static void finger_up(SDL_TouchFingerEvent *f)
{
	if (!touch.active) return;
	if (f->pressure<0) touch.done=1;	// cancelled (iOS: the interface took the touch): no tap

	if (touch.pinch) {
		if (f->fingerId==touch.id || f->fingerId==touch.id2) {
			// keep the other finger from turning into a tap
			touch.pinch=0;
			if (f->fingerId==touch.id) { touch.id=touch.id2; }
			touch.done=1;
		}
		return;
	}
	if (f->fingerId!=touch.id) return;

	if (touch.aiming && !touch.done) {	// let go before the menu: never mind
		mobile_aim_off();
		touch.active=0;
		return;
	}
	if (!touch.done && !touch.moved && touch.area>=0) {
		// on the map and in game windows the mode chip (Items/Fight/Target) applies
		int mods=(areas[touch.area].panel<0 || areas[touch.area].panel==P_DIALOG) ? mobile_tap_mods() : 0;
		int onmap=(touch.area==0 && areas[0].panel<0 && mods==0);
		unsigned int now=SDL_GetTicks();

		if (onmap && last_tap.on && now-last_tap.t<DOUBLETAP && fdist(touch.x,touch.y,last_tap.x,last_tap.y)<DOUBLESLOP) {
			// double tap on the map: face that way without walking. The turn also
			// cancels the walk the first tap started (the server's turn stops goto).
			mobile_click(touch.gx,touch.gy,1,0);
			last_tap.on=0;
		} else {
			mobile_click(touch.gx,touch.gy,0,mods);
			last_tap.on=onmap; last_tap.t=now; last_tap.x=touch.x; last_tap.y=touch.y;
		}
	}
	touch.active=0;
}

// Long press, called every frame. In a game window: a right click. On the map,
// in two steps: held still a moment, a box shows the target, TOUCH_LIFT above
// the finger so it isn't hidden (the finger can slide to move it); once the
// finger rests there, the target locks and its menu opens around the finger.
static void check_longpress(void)
{
	unsigned int now=SDL_GetTicks();

	if (!touch.active || touch.done || touch.pinch || touch.area<0) return;

	if (areas[touch.area].panel<0 && touch.area==0) {	// the map
		if (!touch.aiming) {
			if (touch.moved || now-touch.t0<AIM_DELAY) return;
			touch.aiming=1;
			touch.rx=touch.x; touch.ry=touch.y; touch.rt=now;
			if (!mobile_aim(touch.x,touch.y-TOUCH_LIFT)) touch.rt=now;
			touch_haptic(10);
			return;
		}
		if (now-touch.rt<AIM_HOLD) return;
		if (!mobile_aim(touch.x,touch.y-TOUCH_LIFT)) { touch.rt=now; return; }	// still off the map
		touch.done=1;
		touch_haptic(25);
		mobile_map_longpress(touch.x,touch.y);
		return;
	}

	if (touch.moved || now-touch.t0<LONGPRESS) return;
	touch.done=1;
	touch_haptic(25);
	mobile_click(touch.gx,touch.gy,1,0);	// a game window: right click (look / explain)
}

/* ------------------------------------------------------------ commands from the HTML toolbar */

#define QSIZE_TEXT 256
static char text_queue[QSIZE_TEXT];
static int text_len=0,text_enter=0;
static int key_queue[16],nkeys=0;

EMSCRIPTEN_KEEPALIVE void mobile_cmd(int cmd)
{
	if (cmd>=0 && cmd<P_COUNT) { open_panel=(open_panel==cmd) ? -1 : cmd; return; }
	switch (cmd) {
		case 50: open_panel=-1; break;				// close
		case 60: zoom=clamp((zoom>0 ? zoom : 1)*1.25f,zoom_min(),4.0f); break;
		case 61: zoom=clamp((zoom>0 ? zoom : 1)/1.25f,zoom_min(),4.0f); break;
		case 62: pin_quick=!pin_quick; break;
		default:
			if (cmd>=1000 && cmd<1256 && nkeys<16) key_queue[nkeys++]=cmd-1000;	// key press (VK code)
	}
}

// chat line typed into the HTML input box
EMSCRIPTEN_KEEPALIVE void mobile_type(const char *s)
{
	while (*s && text_len<QSIZE_TEXT-1) {
		if ((unsigned char)*s>=32 && (unsigned char)*s<128) text_queue[text_len++]=*s;
		s++;
	}
	text_enter=1;
}

// bit 0-7: open panel+1, bit 8: dialog open, bit 9: quickbar pinned
EMSCRIPTEN_KEEPALIVE int mobile_state(void)
{
	return (open_panel+1) | (dialog_open() ? 256 : 0) | (pin_quick ? 512 : 0);
}

EMSCRIPTEN_KEEPALIVE void mobile_set_enabled(int on)
{
	mobile_on=on;
	if (on) SDL_RenderSetLogicalSize(sdl_renderer,0,0);
	else SDL_RenderSetLogicalSize(sdl_renderer,screen_width,screen_height);
}

int mobile_wanted(void)
{
	return touch_wanted();
}

// called once per event pump
void mobile_tick(void)
{
	extern HWND desk_hwnd;
	static int busy=0;
	int n,keys[16],nk,len,enter;
	char text[QSIZE_TEXT];

	// The actions below can end up in tlog(), which pumps events (do_msg) and
	// so calls back in here; don't run anything twice.
	if (!mobile_on || busy) return;
	busy=1;

	check_longpress();
	if (!touch.active) mobile_cursor_tick();	// the iPad's touchpad cursor (mobile_ui.c)
	mobile_ui_tick();

	// take everything off the queues before acting on it
	nk=nkeys; memcpy(keys,key_queue,sizeof(int)*nk); nkeys=0;
	len=text_len; memcpy(text,text_queue,len); enter=text_enter; text_len=0; text_enter=0;

	for (n=0; n<nk; n++) MainWndProc(desk_hwnd,WM_KEYDOWN,keys[n],0);
	for (n=0; n<len; n++) MainWndProc(desk_hwnd,WM_CHAR,(unsigned char)text[n],0);
	if (enter) MainWndProc(desk_hwnd,WM_CHAR,13,0);

	busy=0;
}

// returns 1 if the event was handled here
int mobile_event(SDL_Event *ev)
{
	int w,h,gx,gy;

	if (!mobile_on) return 0;
	window_size(&w,&h);

#ifdef TLG_APP
	// only the touches the app's TouchSurface passed on (app_touch), never SDL's own
	if ((ev->type==SDL_FINGERDOWN || ev->type==SDL_FINGERMOTION || ev->type==SDL_FINGERUP) &&
	    ev->tfinger.touchId!=APP_TOUCH_ID) return 1;
#endif

	switch (ev->type) {
		case SDL_FINGERDOWN:   finger_down(&ev->tfinger,w,h); return 1;
		case SDL_FINGERMOTION: finger_motion(&ev->tfinger,w,h); return 1;
		case SDL_FINGERUP:     finger_up(&ev->tfinger); return 1;

		// a real mouse still works (and is handy for testing): same mapping, no gestures
		case SDL_MOUSEMOTION:
			if (ev->motion.which==SDL_TOUCH_MOUSEID) return 1;
			if (map_point(ev->motion.x,ev->motion.y,&gx,&gy)>=0) {
				last_gx=gx; last_gy=gy;
				send_mouse(WM_MOUSEMOVE,gx,gy);
			}
			return 1;
		case SDL_MOUSEBUTTONDOWN:
		case SDL_MOUSEBUTTONUP:
			if (ev->button.which==SDL_TOUCH_MOUSEID) return 1;
			if (map_point(ev->button.x,ev->button.y,&gx,&gy)<0) return 1;
			last_gx=gx; last_gy=gy;
			if (ev->button.button==SDL_BUTTON_LEFT) {
				if (ev->type==SDL_MOUSEBUTTONUP) mobile_click(gx,gy,0,mobile_tap_mods());
			}
			else if (ev->button.button==SDL_BUTTON_RIGHT)
				send_mouse(ev->type==SDL_MOUSEBUTTONDOWN ? WM_RBUTTONDOWN : WM_RBUTTONUP,gx,gy);
			return 1;
		case SDL_MOUSEWHEEL:
			if (ev->wheel.which==SDL_TOUCH_MOUSEID) return 1;
			if (ev->wheel.preciseY) send_wheel(last_gx,last_gy,(int)(ev->wheel.preciseY*120));
			return 1;
	}
	return 0;
}

// how far out the map can be zoomed
static float zoom_min(void) { return 0.6f; }
