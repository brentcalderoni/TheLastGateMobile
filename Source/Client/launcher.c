/*
 * launcher.c - login / "Game Setup" screen for the Linux (SDL2) build.
 *
 * Replaces the Win32 OPTIONS dialog (MERC.RC + OptionsProc in options.c). It
 * offers the same fields and buttons and follows the same rules, but is drawn
 * inside the game window with the game's own font. socket.c reports login
 * progress through SetDlgItemText()/EndDialog(), which platform.h maps to
 * launcher_set_text()/launcher_end().
 */
#include "platform.h"
#include "dd.h"
#include "common.h"
#include "inter.h"
#include "merc.rh"

extern struct key okey;
extern char passwd[15];
extern int quit;
extern int so_status;
extern int race,sex,gamemode,season;
extern int domusic,dosound,do_shadow,do_darkmode;
extern int screen_width,screen_height;
extern short screen_windowed;
extern int server_dev;
extern char dev_host[84];

void dd_showbar(int xf,int yf,int xs,int ys,unsigned short col);
void dd_showbox(int xf,int yf,int xs,int ys,unsigned short col);
void dd_flip(void);
void so_connect(HWND hwnd);
void translate_okey2race(int *race_ptr,int *sex_ptr,int *gamemode_ptr,int *season_ptr);
void setres_1280(void);
int load_char(HWND hwnd,char *name);
int load_char_ask(HWND hwnd,char *name,int ask);
void save_char(HWND hwnd,char *name);
void platform_apply_screenmode(void);
void platform_set_cursor(int type);

/* ---------------------------------------------------------------- state */

static SDL_mutex *status_lock;
static char status[512]="STATUS: OK";
static SDL_atomic_t login_done;

static int opsound,opshadow,opdarkmode;

enum { F_NAME, F_PASS, F_DESC, F_HOST, F_COUNT };	// F_HOST: the Dev server's address
static char fname[80],fpass[16],fdesc[160];
static int focus=F_NAME;
static const int field_max[F_COUNT]={ 38, 14, 150, 80 };

static char *field_buf(int f)
{
	return f==F_NAME ? fname : f==F_PASS ? fpass : f==F_DESC ? fdesc : dev_host;
}

void launcher_set_text(int id,const char *text)
{
	if (id!=IDC_STATUS) return;	// IDC_MOD isn't shown (it's commented out in MERC.RC too)

	if (status_lock) SDL_LockMutex(status_lock);
	snprintf(status,sizeof(status),"%s",text);
	if (status_lock) SDL_UnlockMutex(status_lock);
}

void launcher_end(void)
{
	SDL_AtomicSet(&login_done,1);
}

/* ---------------------------------------------------------------- drawing helpers */

#define RGB565(r,g,b) ((unsigned short)((((r)>>3)<<11)|(((g)>>2)<<5)|((b)>>3)))

#define COL_BACK    RGB565(  8,  8, 12)
#define COL_PANEL   RGB565( 24, 22, 30)
#define COL_FRAME   RGB565(110,100, 70)
#define COL_FIELD   RGB565( 10, 10, 14)
#define COL_FOCUS   RGB565(200,180,110)
#define COL_BUTTON  RGB565( 50, 45, 40)
#define COL_HOVER   RGB565( 80, 70, 55)

#define FONT_TEXT   1	// yellow
#define FONT_HEAD   2	// green
#define FONT_DIM    3	// blue
#define FONT_ERR    0	// red

#define PX 340		// panel
#define PY 96
#define PW 600
#define PH 536

#define MAXHIT 64
static struct hit { int id,x,y,w,h; } hits[MAXHIT];
static int nhits;
static int mouse_x,mouse_y;

static int ysh(void)	// the dd_* routines draw 4px lower in windowed mode
{
	return screen_windowed==1 ? 4 : 0;
}

static void add_hit(int id,int x,int y,int w,int h)
{
	if (nhits<MAXHIT) {
		hits[nhits].id=id; hits[nhits].x=x; hits[nhits].y=y; hits[nhits].w=w; hits[nhits].h=h; nhits++;
	}
}

static int hovered(int x,int y,int w,int h)
{
	int my=mouse_y-ysh();
	return mouse_x>=x && mouse_x<x+w && my>=y && my<y+h;
}

static void text(int x,int y,int font,const char *s)
{
	dd_puttext(x,y,font,(char*)s);
}

static void button(int id,int x,int y,int w,const char *label)
{
	int h=20;

	dd_showbar(x,y,w,h,hovered(x,y,w,h) ? COL_HOVER : COL_BUTTON);
	dd_showbox(x,y,w,h,COL_FRAME);
	text(x+(w-(int)strlen(label)*6)/2,y+6,FONT_TEXT,label);
	add_hit(id,x,y,w,h);
}

static void radio(int id,int x,int y,const char *label,int checked,int enabled)
{
	char buf[80];

	sprintf(buf,"(%c) %s",checked ? '*' : ' ',label);
	text(x,y,enabled ? (checked ? FONT_HEAD : FONT_TEXT) : FONT_DIM,buf);
	if (enabled) add_hit(id,x-2,y-3,(int)strlen(buf)*6+4,14);
}

static void checkbox(int id,int x,int y,const char *label,int checked)
{
	char buf[80];

	sprintf(buf,"[%c] %s",checked ? 'x' : ' ',label);
	text(x,y,checked ? FONT_HEAD : FONT_TEXT,buf);
	add_hit(id,x-2,y-3,(int)strlen(buf)*6+4,14);
}

// draws a wrapped block of text; returns number of lines used
static int wrapped(int x,int y,int cols,int maxlines,int font,const char *s,int wordwrap)
{
	char line[256];
	int lines=0,n,brk;

	while (*s && lines<maxlines) {
		for (n=0; s[n] && s[n]!='\n' && n<cols; n++) ;
		brk=n;
		if (wordwrap && s[n] && s[n]!='\n') {	// back up to the last space
			while (brk>0 && s[brk]!=' ') brk--;
			if (brk==0) brk=n;
		}
		memcpy(line,s,brk); line[brk]=0;
		text(x,y+lines*12,font,line);
		lines++;
		s+=brk;
		if (*s=='\n' || (wordwrap && *s==' ')) s++;
	}
	return lines;
}

static void field(int f,int x,int y,int w,int lines)
{
	char shown[160];
	int n,len,h=lines*12+8,cols=(w-8)/6;
	char *buf=field_buf(f);

	dd_showbar(x,y,w,h,COL_FIELD);
	dd_showbox(x,y,w,h,focus==f ? COL_FOCUS : COL_FRAME);

	len=strlen(buf);
	if (f==F_PASS) { for (n=0; n<len; n++) shown[n]='*'; shown[len]=0; }
	else snprintf(shown,sizeof(shown),"%s",buf);

	if (focus==f && (SDL_GetTicks()/500)&1) {	// caret
		if (len<(int)sizeof(shown)-1) { shown[len]='_'; shown[len+1]=0; }
	}
	if (lines==1 && (int)strlen(shown)>cols) wrapped(x+4,y+5,cols,1,FONT_TEXT,shown+strlen(shown)-cols,0);
	else wrapped(x+4,y+5,cols,lines,FONT_TEXT,shown,0);

	add_hit(1000+f,x,y,w,h);
}

static const char *class_name(void)
{
	switch (race) {
		case  4: return "Arch-Templar";
		case  5: return "Skald";
		case  6: return "Warrior";
		case  7: return "Seyan'du";
		case  8: return "Sorcerer";
		case  9: return "Summoner";
		case 10: return "Arch-Harakim";
		case 11: return "Braver";
		case 12: return "Lycanthrope";
		case 13: return "Renegade";
		case 14: return "Rogue";
		case 15: return "Ritualist";
	}
	return "Null";
}

static void draw(void)
{
	char buf[600];
	int x,y;

	nhits=0;

	dd_showbar(0,0,screen_width,screen_height-ysh(),COL_BACK);
	dd_showbar(PX,PY,PW,PH,COL_PANEL);
	dd_showbox(PX,PY,PW,PH,COL_FRAME);

	sprintf(buf,MNAME" v%d.%02d.%02d  --  Game Setup",VERSION>>16,(VERSION>>8)&255,VERSION&255);
	text(PX+(PW-(int)strlen(buf)*6)/2,PY+12,FONT_HEAD,buf);

	// account row
	x=PX+16; y=PY+40;
	sprintf(buf,"Account: %s",okey.name);
	text(x,y+6,FONT_TEXT,buf);
	button(IDC_NEW,PX+PW-16-150,y,150,"Create New Account");

	// name / password
	y=PY+76;
	text(x,y+5,FONT_TEXT,"Name:");
	field(F_NAME,x+48,y,244,1);
	text(PX+324,y+5,FONT_TEXT,"Password:");
	field(F_PASS,PX+384,y,200,1);

	// description
	y=PY+108;
	text(x,y,FONT_TEXT,"Description:");
	field(F_DESC,x,y+14,PW-32,2);

	// option columns
	y=PY+176;
	text(x,y,FONT_DIM,"Game Mode:");
	radio(IDC_GAMENORM, x+4,y+18,"Normal",gamemode==0,1);
	radio(IDC_GAMEHARD, x+4,y+34,"Hard Mode",gamemode==1,1);
	radio(IDC_GAMEROGUE,x+4,y+50,"Roguelike",gamemode==2,0);
	text(x,y+80,FONT_TEXT,"Game Season:");
	radio(IDC_LEGACY,x+4,y+98,"Legacy",season==0,1);
	radio(IDC_SEASON,x+4,y+114,"Current",season==1,1);

	x=PX+200;
	text(x,y,FONT_TEXT,"Character Class:");
	if (race<4) {
		radio(IDC_TEMP,x+4,y+18,"Templar",race==1,1);
		radio(IDC_MERC,x+4,y+34,"Mercenary",race==2,1);
		radio(IDC_HARA,x+4,y+50,"Harakim",race==3,1);
	} else {
		radio(IDC_ARCH,x+4,y+18,class_name(),1,1);
	}
	text(x,y+80,FONT_TEXT,"Character Body:");
	radio(IDC_MALE,  x+4,y+98, "Masculine",sex==1,1);
	radio(IDC_FEMALE,x+4,y+114,"Feminine",sex==2,1);

	x=PX+400;
	text(x,y,FONT_TEXT,"Client Settings:");
	radio(IDC_WINDOWED,  x+4,y+18,"Windowed",screen_windowed==1,1);
	radio(IDC_FULLSCREEN,x+4,y+34,"Fullscreen",screen_windowed==0,1);
	checkbox(IDC_DOSHADOW,  x+4,y+62,"Shadows",opshadow);
	checkbox(IDC_DOSOUND,   x+4,y+78,"Sound Effects",opsound);
	checkbox(IDC_DODARKMODE,x+4,y+94,"Dark GUI",opdarkmode);

	// server: the live one, or a dev server at the address typed (kept for next time)
	x=PX+16; y=PY+314;
	text(x,y+5,FONT_TEXT,"Server:");
	radio(IDC_PROD,x+52,y+5,"Prod",!server_dev,1);
	radio(IDC_DEV,x+112,y+5,"Dev",server_dev,1);
	if (server_dev) field(F_HOST,x+168,y,PW-32-168,1);
	else text(x+168,y+5,FONT_DIM,dev_host[0] ? dev_host : "host or host:port");

	// status box
	x=PX+16; y=PY+344;
	dd_showbar(x,y,PW-32,126,COL_FIELD);
	dd_showbox(x,y,PW-32,126,COL_FRAME);
	SDL_LockMutex(status_lock);
	snprintf(buf,sizeof(buf),"%s",status);
	SDL_UnlockMutex(status_lock);
	wrapped(x+8,y+8,(PW-48)/6,9,strstr(buf,"ERROR") ? FONT_ERR : FONT_TEXT,buf,1);

	// buttons
	y=PY+PH-36;
	button(IDOK,     PX+16, y,80,"Start");
	button(IDC_LOAD, PX+104,y,80,"Load");
	button(IDC_SAVE, PX+192,y,80,"Save");
	button(IDC_NEWS, PX+316,y,90,"Discord");
	button(IDCANCEL, PX+PW-16-80,y,80,"Quit");

	text(PX+16,PY+PH+12,FONT_DIM,"Tab: next field   Enter: start   Esc: quit");
}

/* ---------------------------------------------------------------- dialog logic (mirrors OptionsProc) */

#define STR_PRON_1    "He looks"
#define STR_PRON_2    "She looks"
#define STR_PRON_3    "They look"

static void autogen_description(void)
{
	static const char *temp[4]={ "%s is a Templar. %s clad in dense armor with only a slit for eyes.",
		"%s is a Templar. %s somewhat nondescript.","%s is a Templar. %s like a walking tin can.","%s is a Templar. %s sort of silly." };
	static const char *merc[4]={ "%s is a Mercenary. %s like sitting still is not an option.",
		"%s is a Mercenary. %s somewhat nondescript.","%s is a Mercenary. %s quite dapper.","%s is a Mercenary. %s rather run of the mill." };
	static const char *hara[4]={ "%s is a Harakim. %s like a wiked sorcerer.",
		"%s is a Harakim. %s somewhat nondescript.","%s is a Harakim. %s close to exploding, figuratively.","%s is a Harakim. %s old and bold, with teeth made of gold." };
	const char *pron;

	if (fdesc[0] || !fname[0]) return;

	switch (random(3)) {
		case  1: pron=STR_PRON_1; break;
		case  2: pron=STR_PRON_2; break;
		default: pron=STR_PRON_3; break;
	}

	switch (race) {
		case 1:  snprintf(fdesc,field_max[F_DESC]+1,temp[random(4)],fname,pron); break;
		case 2:  snprintf(fdesc,field_max[F_DESC]+1,merc[random(4)],fname,pron); break;
		case 3:  snprintf(fdesc,field_max[F_DESC]+1,hara[random(4)],fname,pron); break;
		default: snprintf(fdesc,field_max[F_DESC]+1,"%s is a monster. They look somewhat nondescript.",fname); break;
	}
}

static void update_buttons(void)
{
	if (race<4 && !okey.usnr) autogen_description();
}

static void read_fields(void)
{
	dosound=opsound;
	do_shadow=opshadow;
	do_darkmode=opdarkmode;

	snprintf(pdata.cname,sizeof(pdata.cname),"%s",fname);
	snprintf(pdata.desc,sizeof(pdata.desc),"%s",fdesc);
}

static void load_fields(void)
{
	snprintf(fname,sizeof(fname),"%.38s",pdata.cname);
	snprintf(fdesc,sizeof(fdesc),"%.150s",pdata.desc);
}

static int sorry(const char *what)
{
	char buf[128];

	if (!okey.usnr) return 0;
	sprintf(buf,"Changing the %s has no effect for existing accounts.",what);
	MessageBox(NULL,buf,"Sorry",MB_OK|MB_ICONSTOP);
	return 1;
}

#if !defined(TLG_WEB) && !defined(TLG_APP)
static int connect_thread(void *data)
{
	(void)data;
	so_connect(NULL);
	return 0;
}

#endif

#if !defined(TLG_WEB) && !defined(TLG_APP)
// Load/Save use zenity (GNOME) or kdialog (KDE) when available, like the
// GetOpenFileName/GetSaveFileName dialogs of the Windows client.
static int file_dialog(int save,char *out,int outlen)
{
	char cmd[1024],def[64],*p;
	FILE *fp;
	int n;

	snprintf(def,sizeof(def),"%s.moa",okey.name);
	for (p=def; *p; p++) if (!isalnum((unsigned char)*p) && *p!='.' && *p!=' ' && *p!='-' && *p!='_') *p='_';

	if (!system("command -v zenity >/dev/null 2>&1")) {
		if (save) snprintf(cmd,sizeof(cmd),"zenity --file-selection --save --confirm-overwrite --title='Save Character as' "
				   "--filename='%s' --file-filter='"MNAME" Character Save | *.moa' 2>/dev/null",def);
		else snprintf(cmd,sizeof(cmd),"zenity --file-selection --title='Load Character' "
			      "--file-filter='"MNAME" Character Save | *.moa' 2>/dev/null");
	} else if (!system("command -v kdialog >/dev/null 2>&1")) {
		if (save) snprintf(cmd,sizeof(cmd),"kdialog --title 'Save Character as' --getsavefilename './%s' '*.moa' 2>/dev/null",def);
		else snprintf(cmd,sizeof(cmd),"kdialog --title 'Load Character' --getopenfilename . '*.moa' 2>/dev/null");
	} else {
		MessageBox(NULL,"No file dialog found. Install zenity (or kdialog) to load and save characters.","Load/Save",MB_OK|MB_ICONSTOP);
		return 0;
	}

	fp=popen(cmd,"r");
	if (!fp) return 0;
	if (!fgets(out,outlen,fp)) out[0]=0;
	pclose(fp);

	n=strlen(out);
	while (n && (out[n-1]=='\n' || out[n-1]=='\r')) out[--n]=0;
	if (!n) return 0;

	if (save && (n<4 || strcasecmp(out+n-4,".moa"))) strncat(out,".moa",outlen-n-1);	// lpstrDefExt

	return 1;
}
#elif defined(TLG_WEB)
// Browser: Save writes the file and hands it to the browser as a download;
// Load reads a file the user picks with the browser's file picker.
static void web_save(void)
{
	char name[64],*p;

	snprintf(name,sizeof(name),"%s.moa",okey.name);
	for (p=name; *p; p++) if (!isalnum((unsigned char)*p) && *p!='.' && *p!='-' && *p!='_') *p='_';

	read_fields();
	save_char(NULL,name);	// relative to /game, so the message shows just the name
	web_download(name,name);
	unlink(name);
}

static int web_load(char *out,int outlen)
{
	snprintf(out,outlen,"/tmp/upload.moa");
	return web_pick_file(out,".moa");
}
#else
// iOS: Save writes the file and asks where to put it in the Files app; Load
// lets the player pick a file there (ios.c). Not kept inside the app.
static void app_save(void)
{
	char name[64],path[1024],*p;

	snprintf(name,sizeof(name),"%s.moa",okey.name);
	for (p=name; *p; p++) if (!isalnum((unsigned char)*p) && *p!='.' && *p!='-' && *p!='_') *p='_';
	snprintf(path,sizeof(path),"%s/%s",app_temp_dir(),name);

	read_fields();
	save_char(NULL,path);
	app_export_file(path,name);	// copies it
	unlink(path);
}

static int app_load(char *out,int outlen)
{
	snprintf(out,outlen,"%s/upload.moa",app_temp_dir());
	return app_pick_file(out);
}
#endif

#ifdef TLG_TOUCH
/* ---------------------------------------------------------------- bundles (browser and apps)
 * A bundle is the character (the bytes of its .moa file) together with the
 * settings the interface keeps on its own: the volume and
 * the macros. One JSON file
 * (.tlgb) that the browser, the iOS app and the Android app all read:
 *
 *   {"tlgBundle":1,"account":"...","character":"<base64 of the .moa>","settings":{...}}
 *
 * "settings" is the interface's business (mobile-ui.js tlgBundleOut / In,
 * GameModel bundleSettings / applyBundle). It hands its settings over with
 * web_login_bundle() just before it presses Save bundle; after Load bundle,
 * web_login_state() says "bundle":1 until it takes them with web_login_bundle_take().
 * The file is plain ASCII: anything else in the settings is written \uXXXX.
 */
#define IDC_LOADBUNDLE 95
#define IDC_SAVEBUNDLE 96
#define BUNDLE_MAX (1<<20)

static char *bundle_out=NULL;	// the interface's settings, for the next Save bundle
static char *bundle_in=NULL;	// a loaded bundle's settings, until the interface takes them

// A copy of s with every character beyond ASCII written \uXXXX (UTF-8 in; the
// surrogates of Java's modified UTF-8 come through as themselves). Only valid
// inside JSON strings, which is the only place JSON allows them anyway.
static char *json_ascii(const char *s,int len)
{
	const unsigned char *p=(const unsigned char *)s,*e=p+len;
	char *out=malloc(len*6+1),*o=out;
	unsigned int c;
	int n;

	if (!out) return NULL;
	while (p<e) {
		c=*p++;
		if (c<0x80) { *o++=c; continue; }
		if (c>=0xF0) { c&=0x07; n=3; }
		else if (c>=0xE0) { c&=0x0F; n=2; }
		else if (c>=0xC0) { c&=0x1F; n=1; }
		else continue;	// a stray continuation byte
		for (; n && p<e && (*p&0xC0)==0x80; n--) c=(c<<6)|(*p++&0x3F);
		if (n) continue;	// cut short
		if (c>=0x10000) {
			c-=0x10000;
			o+=sprintf(o,"\\u%04x\\u%04x",0xD800+(c>>10),0xDC00+(c&0x3FF));
		} else o+=sprintf(o,"\\u%04x",c);
	}
	*o=0;
	return out;
}

EMSCRIPTEN_KEEPALIVE void web_login_bundle(const char *json)
{
	free(bundle_out);
	bundle_out=json ? json_ascii(json,strlen(json)) : NULL;
}

EMSCRIPTEN_KEEPALIVE const char *web_login_bundle_take(void)
{
	static char *taken=NULL;

	free(taken);
	taken=bundle_in;
	bundle_in=NULL;
	return taken ? taken : "";
}

static const char b64[]="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

static void b64_put(FILE *fp,const unsigned char *d,int len)
{
	int i;
	unsigned int v;

	for (i=0; i<len; i+=3) {
		v=d[i]<<16 | (i+1<len ? d[i+1]<<8 : 0) | (i+2<len ? d[i+2] : 0);
		fputc(b64[v>>18&63],fp);
		fputc(b64[v>>12&63],fp);
		fputc(i+1<len ? b64[v>>6&63] : '=',fp);
		fputc(i+2<len ? b64[v&63] : '=',fp);
	}
}

// decodes base64 from s up to the closing quote; returns the bytes written to out
static int b64_get(const char *s,unsigned char *out,int max)
{
	unsigned int v=0;
	int bits=0,n=0;
	const char *p;

	for (; *s && *s!='"'; s++) {
		if (*s=='=' || !(p=strchr(b64,*s)) || !*s) continue;	// padding, line breaks
		v=v<<6 | (p-b64);
		bits+=6;
		if (bits>=8) {
			bits-=8;
			if (n<max) out[n]=v>>bits&255;
			n++;
		}
	}
	return n;
}

static const char *skip_ws(const char *p)
{
	while (*p==' ' || *p=='\t' || *p=='\r' || *p=='\n') p++;
	return p;
}

// the value of a top level "key": in a bundle (not one inside a string)
static const char *bundle_value(const char *json,const char *key)
{
	char pat[40];
	const char *p=json,*v;

	snprintf(pat,sizeof(pat),"\"%s\"",key);
	while ((p=strstr(p,pat))) {
		p+=strlen(pat);
		v=skip_ws(p);
		if (*v==':') return skip_ws(v+1);
	}
	return NULL;
}

// the JSON object at p, through its closing brace; NULL if it isn't one
static char *json_object(const char *p)
{
	const char *s=p;
	int depth=0,str=0;
	char *out;

	if (*p!='{') return NULL;
	for (; *p; p++) {
		if (str) {
			if (*p=='\\' && p[1]) p++;
			else if (*p=='"') str=0;
			continue;
		}
		if (*p=='"') str=1;
		else if (*p=='{' || *p=='[') depth++;
		else if ((*p=='}' || *p==']') && !--depth) {
			out=malloc(p-s+2);
			if (!out) return NULL;
			memcpy(out,s,p-s+1);
			out[p-s+1]=0;
			return out;
		}
	}
	return NULL;
}

static void bundle_name(char *name,int len)
{
	char *p;

	snprintf(name,len,"%s.tlgb",okey.name);
	for (p=name; *p; p++) if (!isalnum((unsigned char)*p) && *p!='.' && *p!='-' && *p!='_') *p='_';
}

// Writes the character (okey, pdata) and settings (a JSON object, or NULL for
// none) as a bundle at path. 1: written
static int bundle_write(const char *path,const char *settings)
{
	char *acct;
	const char *set;
	FILE *fp;

	fp=fopen(path,"wb");
	if (!fp) return 0;
	set=settings ? skip_ws(settings) : "";
	acct=json_ascii(okey.name,strnlen(okey.name,sizeof(okey.name)));
	fprintf(fp,"{\"tlgBundle\":1,\n\"account\":\"");
	for (const char *a=acct ? acct : ""; *a; a++) {
		if (*a=='"' || *a=='\\') fputc('\\',fp);
		if ((unsigned char)*a>=32) fputc(*a,fp);
	}
	free(acct);
	fprintf(fp,"\",\n\"character\":\"");
	{	// what save_char writes, encoded in one go (base64 pads only at its very end)
		unsigned char ch[sizeof(okey)+sizeof(pdata)];
		memcpy(ch,&okey,sizeof(okey));
		memcpy(ch+sizeof(okey),&pdata,sizeof(pdata));
		b64_put(fp,ch,sizeof(ch));
	}
	fprintf(fp,"\",\n\"settings\":%s}\n",*set=='{' ? set : "{}");
	return fclose(fp)==0;
}

static void bundle_save(void)
{
	char name[64],path[1024],msg[160];

	bundle_name(name,sizeof(name));
#ifdef TLG_WEB
	snprintf(path,sizeof(path),"%s",name);	// relative to /game
#else
	snprintf(path,sizeof(path),"%s/%s",app_temp_dir(),name);
#endif
	read_fields();

	if (!bundle_write(path,bundle_out)) {
		snprintf(msg,sizeof(msg),"Could not write \"%s\".",name);
		MessageBox(NULL,msg,"Error",MB_OK|MB_ICONSTOP);
		return;
	}

	snprintf(msg,sizeof(msg),"Saved as \"%s\": the character and its settings (volume and macros).",name);
	MessageBox(NULL,msg,"Done",MB_OK);
#ifdef TLG_WEB
	web_download(path,name);
#else
	app_export_file(path,name);	// copies it
#endif
	unlink(path);
}

// a bundle file's contents (NUL-terminated, malloc'd), or NULL
static char *bundle_slurp(const char *path)
{
	char *data=malloc(BUNDLE_MAX+1);
	FILE *fp=data ? fopen(path,"rb") : NULL;
	int len=fp ? fread(data,1,BUNDLE_MAX,fp) : 0;

	if (fp) fclose(fp);
	if (!fp) { free(data); return NULL; }
	data[len]=0;
	return data;
}

// The bundle at path into the character (okey, pdata, via load_char), and its
// settings into bundle_in for the interface to take. tmp: a scratch path for
// the .moa it holds; ask: load_char's "Are you sure?" first; title: of the
// error boxes. 1: loaded
static int bundle_read(const char *path,const char *tmp,int ask,const char *title)
{
	char *data,*set;
	const char *p;
	unsigned char *bin;
	FILE *fp;
	int len,n,ok;

	data=bundle_slurp(path);
	p=data ? skip_ws(data) : NULL;
	if (!p || *p!='{' || !bundle_value(p,"tlgBundle") || !(p=bundle_value(p,"character")) || *p!='"') {
		MessageBox(NULL,"That file is not a bundle. Bundles are the .tlgb files Save bundle writes; a character file (.moa) goes in with Load.",title,MB_OK|MB_ICONSTOP);
		free(data);
		return 0;
	}

	// the character: the .moa file it holds, then load_char() as for Load
	n=sizeof(struct key)+sizeof(struct pdata);
	bin=malloc(n);
	len=bin ? b64_get(p+1,bin,n) : 0;
	fp=len>=(int)sizeof(struct key) && len<=n ? fopen(tmp,"wb") : NULL;
	if (!fp) {
		MessageBox(NULL,"The character in this bundle is damaged.",title,MB_OK|MB_ICONSTOP);
		free(bin); free(data);
		return 0;
	}
	fwrite(bin,1,len,fp);
	fclose(fp);
	free(bin);

	ok=load_char_ask(NULL,(char*)tmp,ask);
	if (ok) {
		// and its settings, for the interface to take
		p=bundle_value(data,"settings");
		set=p ? json_object(p) : NULL;
		free(bundle_in);
		bundle_in=set ? json_ascii(set,strlen(set)) : NULL;
		free(set);
	}
	unlink(tmp);
	free(data);
	return ok;
}

static void lib_keep(void);

static void bundle_load(void)
{
	char path[1024],moa[1024],msg[160];

#ifdef TLG_WEB
	snprintf(path,sizeof(path),"/tmp/upload.tlgb");
	snprintf(moa,sizeof(moa),"/tmp/bundle.moa");
	if (!web_pick_file(path,".tlgb,.json")) return;
#else
	snprintf(path,sizeof(path),"%s/upload.tlgb",app_temp_dir());
	snprintf(moa,sizeof(moa),"%s/bundle.moa",app_temp_dir());
	if (!app_pick_file(path)) return;
#endif

	lib_keep();	// the character it replaces stays in the library
	if (bundle_read(path,moa,1,"Load bundle")) {
		snprintf(msg,sizeof(msg),"Loaded %s%s.",okey.name,bundle_in ? " and its settings" : "");
		launcher_set_text(IDC_STATUS,msg);
	}
	unlink(path);
}

/* ---------------------------------------------------------------- the in-app character library
 * Every character played on this device is kept inside the app (the browser's
 * saved storage on the web), one bundle each, so the login form can switch
 * between them without going through files. Load / Save (to files) and the
 * bundle buttons stay as they were.
 *
 * A character goes in (or is brought up to date) when it logs in, and before
 * anything replaces it on the form: switching to another one, Load, Load
 * bundle, New account. The settings it keeps are the interface's, which it
 * hands over with web_login_bundle() before it presses a button, as for Save
 * bundle. Switching to one loads it as Load bundle does: the interface then
 * takes its settings (web_login_state() "bundle":1).
 *
 *   web_login_chars()         the list: {"chars":[{"file","name","class","hard","legacy","saved","current"}]}
 *   web_login_char(op,file)   0: switch to it, 1: delete it (the file as listed)
 *   web_login_state() "lib"   changes whenever the list does
 * A new account (usnr 0) isn't kept until the server has made it, and it is
 * kept again once the game has told its name (launcher_char_named()).
 */
#define IDC_CHARUSE 97
#define IDC_CHARDEL 98
#define LIB_MAX 200

#include <dirent.h>

void web_login_click(int id);
static void json_str(char *out,int len,const char *key,const char *val,int last);

static int launcher_active;	// the login screen is up (below)
static char lib_pick[96];	// the library file for the next IDC_CHARUSE / IDC_CHARDEL
static int lib_seq=1;		// web_login_state() "lib": the list changed

static void lib_dir(char *out,int len)
{
#ifdef TLG_WEB
	snprintf(out,len,"/persist/characters");
#else
	snprintf(out,len,"%s/characters",app_data_dir());
#endif
	mkdir(out,0700);
}

static void lib_changed(void)
{
	lib_seq++;
#ifdef TLG_WEB
	web_storage_changed();
#endif
}

// The file name an account is kept under: its number and first key, which
// the server never changes (a new account is only named once it's in the
// game, and a name can change), and which tell a Dev server's account from
// the live server's with the same number.
static void lib_name(char *out,int len,const struct key *k)
{
	snprintf(out,len,"%u-%08x.tlgb",k->usnr,k->pass1);
}

// a library file name from the interface: one of ours, nothing else
static int lib_ok(const char *file)
{
	int n=strlen(file);

	if (n<6 || n>=(int)sizeof(lib_pick) || strcasecmp(file+n-5,".tlgb")) return 0;
	for (; *file; file++) if (!isalnum((unsigned char)*file) && *file!='-' && *file!='_' && *file!='.') return 0;
	return 1;
}

// the character on the form into the library, with the interface's settings
static void lib_keep(void)
{
	char dir[1024],name[64],path[1200],tmp[1300];

	if (!okey.usnr || !okey.name[0]) return;	// not made yet
	if (launcher_active) {	// the form's name and description (not read_fields(): in the game that would undo the sound and shadow switches)
		snprintf(pdata.cname,sizeof(pdata.cname),"%s",fname);
		snprintf(pdata.desc,sizeof(pdata.desc),"%s",fdesc);
	}
	lib_dir(dir,sizeof(dir));
	lib_name(name,sizeof(name),&okey);
	snprintf(path,sizeof(path),"%s/%s",dir,name);
	snprintf(tmp,sizeof(tmp),"%s.tmp",path);
	if (bundle_write(tmp,bundle_out) && !rename(tmp,path)) lib_changed();	// never half a file in its place
	else unlink(tmp);
}

static void lib_use(const char *file)
{
	char dir[1024],path[1200],moa[1300],msg[160];

	if (!lib_ok(file)) return;
	lib_dir(dir,sizeof(dir));
	snprintf(path,sizeof(path),"%s/%s",dir,file);
	snprintf(moa,sizeof(moa),"%s/switch.moa",
#ifdef TLG_WEB
		 "/tmp"
#else
		 app_temp_dir()
#endif
		);

	lib_keep();	// nothing is lost by switching: no "Are you sure?"
	if (bundle_read(path,moa,0,"Switch character")) {
		fpass[0]=0;	// the other character's password
		snprintf(msg,sizeof(msg),"Switched to %s.",okey.name);
		launcher_set_text(IDC_STATUS,msg);
	}
	lib_changed();	// "current" moved
}

static void lib_delete(const char *file)
{
	char dir[1024],path[1200];

	if (!lib_ok(file)) return;
	lib_dir(dir,sizeof(dir));
	snprintf(path,sizeof(path),"%s/%s",dir,file);
	unlink(path);
	lib_changed();
}

// a class as the server names it (okey.race, as translate_okey2race reads it)
static const char *lib_class(int r)
{
	switch (r%10000) {
		case    4: case  5: return "Templar";
		case    6: case  7: return "Mercenary";
		case    8: case  9: return "Harakim";
		case   12: case 13: return "Arch-Templar";
		case   14: case 15: return "Skald";
		case   16: case 17: return "Warrior";
		case   18: case 19: return "Sorcerer";
		case   20: case 21: return "Summoner";
		case   22: case 23: return "Arch-Harakim";
		case   10: case 11: return "Seyan'du";
		case    2: case  3: return "Braver";
		case 1554:          return "Lycanthrope";
	}
	return "";
}

struct lib_entry { char file[96]; struct key key; long saved; };

static int lib_cmp(const void *a,const void *b)
{
	return strcasecmp(((const struct lib_entry*)a)->key.name,((const struct lib_entry*)b)->key.name);
}

EMSCRIPTEN_KEEPALIVE const char *web_login_chars(void)
{
	static char *out=NULL;
	struct lib_entry *list;
	char dir[1024],path[1200],cur[64],*data;
	const char *p;
	unsigned char bin[sizeof(struct key)];
	struct dirent *de;
	struct stat st;
	DIR *d;
	int n=0,i,len;

	list=malloc(sizeof(*list)*LIB_MAX);
	free(out);
	out=malloc(LIB_MAX*400+64);
	if (!list || !out) { free(list); return "{\"chars\":[]}"; }

	lib_dir(dir,sizeof(dir));
	if ((d=opendir(dir))) {
		while ((de=readdir(d)) && n<LIB_MAX) {
			if (!lib_ok(de->d_name)) continue;
			snprintf(path,sizeof(path),"%s/%s",dir,de->d_name);
			if (!(data=bundle_slurp(path))) continue;
			p=bundle_value(data,"character");
			len=p && *p=='"' ? b64_get(p+1,bin,sizeof(bin)) : 0;
			if (len>=(int)sizeof(bin)) {
				snprintf(list[n].file,sizeof(list[n].file),"%s",de->d_name);
				memcpy(&list[n].key,bin,sizeof(struct key));
				list[n].key.name[sizeof(list[n].key.name)-1]=0;
				list[n].saved=stat(path,&st) ? 0 : (long)st.st_mtime;
				n++;
			}
			free(data);
		}
		closedir(d);
	}
	qsort(list,n,sizeof(*list),lib_cmp);

	lib_name(cur,sizeof(cur),&okey);
	strcpy(out,"{\"chars\":[");
	for (i=0; i<n; i++) {
		int r=list[i].key.race;
		len=strlen(out);
		snprintf(out+len,400,"%s{\"file\":\"%s\",",i ? "," : "",list[i].file);
		json_str(out,LIB_MAX*400+64,"name",list[i].key.name,0);	// names are ASCII (web_login_set)
		len=strlen(out);
		snprintf(out+len,300,"\"class\":\"%s\",\"hard\":%d,\"legacy\":%d,\"saved\":%ld,\"current\":%d}",
			 lib_class(r),r/10000%10==1,r/10000/10==0,list[i].saved,
			 okey.usnr && !strcmp(list[i].file,cur));
	}
	strcat(out,"]}");
	free(list);
	return out;
}

// socket.c: the server told the character's name (in the game, at each login)
void launcher_char_named(void)
{
	lib_keep();
}

EMSCRIPTEN_KEEPALIVE void web_login_char(int op,const char *file)
{
	if (!file || !lib_ok(file)) return;
	snprintf(lib_pick,sizeof(lib_pick),"%s",file);
	web_login_click(op==1 ? IDC_CHARDEL : IDC_CHARUSE);
}
#endif

// redraws the login screen while socket.c waits for the server (browser build)
static int launcher_active=0;

void launcher_idle(void)
{
	if (!launcher_active) return;
	draw();
	dd_flip();
}

// Display settings on the touch login form (not on the desktop dialog): the
// same switches as the game's F buttons (button_command() 3-7), saved with the
// other settings in TLG.dat.
#define IDC_DISPLAY 9000

static void click(int id)
{
	char buf[512];

	if (id>IDC_DISPLAY+2 && id<IDC_DISPLAY+8) {
		switch (id) {
			case IDC_DISPLAY+3: pdata.show_proz=1-pdata.show_proz; break;
			case IDC_DISPLAY+4: pdata.show_stats=1-pdata.show_stats; break;
			case IDC_DISPLAY+5: pdata.hide=1-pdata.hide; break;
			case IDC_DISPLAY+6: pdata.show_names=1-pdata.show_names; break;
			case IDC_DISPLAY+7: pdata.show_bars=1-pdata.show_bars; break;
		}
		save_options();	// kept right away
		return;
	}

	switch (id) {
		case IDOK:
			if (so_status) return;

			read_fields();
			snprintf(pdata.desc,sizeof(pdata.desc),"%.158s",fdesc);
			snprintf(passwd,sizeof(passwd),"%.14s",fpass);

			// the following is exactly what the Windows dialog does
			if (race%10000==1) // Templar
			{
				if (sex==1) race=4; else race=5;
			}
			else if (race%10000==3) // Harakim
			{
				if (sex==1) race=8; else race=9;
			}
			else // Mercenary
			{
				if (sex==1) race=6; else race=7;
			}

			if (gamemode) race += gamemode*10000;
			if (season)   race += season*100000;

			save_options();
#if defined(TLG_WEB) || defined(TLG_APP)
			so_connect(NULL);	// keeps the screen responsive while it waits
#else
			SDL_DetachThread(SDL_CreateThread(connect_thread,"so_connect",NULL));
#endif
			return;

		case IDCANCEL:
			read_fields();
			save_options();
			quit=1;
			launcher_end();
			return;

		case IDC_NEWS:
			platform_open_url(MNEWS);
			return;

		case IDC_NEW:
#ifdef TLG_TOUCH
			// the old account stays in the in-app library: no need to frighten anyone
			if (okey.usnr) {
				if (MessageBox(NULL,"Create a new account?\n\nYour current character stays in Characters on this device.",
					       "New account",MB_YESNO|MB_ICONQUESTION)!=IDYES) return;
				lib_keep();
			} else
#endif
			{
			if (MessageBox(NULL,"Do you really want to create a new account?\n\n"
				       "Your old account will no longer be accessible, unless you remembered to save it. You did save it, didn't you?\n",
				       "Are you sure?",MB_YESNO|MB_ICONQUESTION)!=IDYES) return;
			if (MessageBox(NULL,"Have you read and understood the previous message?","Are you really sure?",MB_YESNO|MB_ICONQUESTION)!=IDYES) return;
			}
			okey.usnr=0;
			okey.race=0;
			okey.pass1=0;
			okey.pass2=0;
			pdata.changed=1;
			strcpy(okey.name,"New Account");
			fname[0]=fdesc[0]=fpass[0]=0;
			launcher_set_text(IDC_STATUS,"STATUS: OK");
			randomize();
			race=random(3)+1;
			sex=random(2)+1;
			gamemode=0;
			season=1;
			update_buttons();
			return;

		case IDC_SAVE:
#if defined(TLG_WEB)
			web_save();
#elif defined(TLG_APP)
			app_save();
#else
			if (file_dialog(1,buf,sizeof(buf))) {
				read_fields();
				save_char(NULL,buf);
			}
#endif
			return;

		case IDC_LOAD:
#if defined(TLG_WEB)
			if (web_load(buf,sizeof(buf))) { lib_keep(); load_char(NULL,buf); }
#elif defined(TLG_APP)
			if (app_load(buf,sizeof(buf))) { lib_keep(); load_char(NULL,buf); unlink(buf); }
#else
			if (file_dialog(0,buf,sizeof(buf))) load_char(NULL,buf);
#endif
			load_fields();
			translate_okey2race(&race,&sex,&gamemode,&season);
			update_buttons();
			return;

#ifdef TLG_TOUCH
		case IDC_SAVEBUNDLE:
			bundle_save();
			return;

		case IDC_LOADBUNDLE:
			bundle_load();
			load_fields();
			translate_okey2race(&race,&sex,&gamemode,&season);
			update_buttons();
			return;

		case IDC_CHARUSE:
			if (so_status) return;
			lib_use(lib_pick);
			load_fields();
			translate_okey2race(&race,&sex,&gamemode,&season);
			update_buttons();
			return;

		case IDC_CHARDEL:
			lib_delete(lib_pick);
			return;
#endif

		case IDC_PROD:
			server_dev=0;
			if (focus==F_HOST) focus=F_NAME;
			save_options();
			return;
		case IDC_DEV:
			server_dev=1;
			focus=F_HOST;
			save_options();
			return;

		case IDC_DOSOUND:    opsound=1-opsound; return;
		case IDC_DOSHADOW:   opshadow=1-opshadow; return;
		case IDC_DODARKMODE: opdarkmode=1-opdarkmode; return;

		case IDC_MALE:   if (!sorry("gender")) sex=1; update_buttons(); return;
		case IDC_FEMALE: if (!sorry("gender")) sex=2; update_buttons(); return;

		case IDC_TEMP:
			if (!sorry("race")) {
				race=1;
				launcher_set_text(IDC_STATUS,"Templar:\nAn adept at melee combat, these fighters can become heavy hitters or unbreakable tanks. They learn only a few utility spells.");
			}
			update_buttons(); return;
		case IDC_MERC:
			if (!sorry("race")) {
				race=2;
				launcher_set_text(IDC_STATUS,"Mercenary:\nJack of all trades, master of none. These fighters can do a bit of everything, and can become capable in any situation.");
			}
			update_buttons(); return;
		case IDC_HARA:
			if (!sorry("race")) {
				race=3;
				launcher_set_text(IDC_STATUS,"Harakim:\nSpellcaster extraordinare, these fighters can summon capable companions and hit foes with a powerful long-range blast.");
			}
			update_buttons(); return;
		case IDC_ARCH:
			if (!sorry("race")) race=2;
			update_buttons(); return;

		case IDC_WINDOWED:
			screen_windowed=1; setres_1280(); platform_apply_screenmode(); return;
		case IDC_FULLSCREEN:
			screen_windowed=0; setres_1280(); platform_apply_screenmode(); return;

		case IDC_GAMENORM:
			if (!sorry("game mode")) { gamemode=0; launcher_set_text(IDC_STATUS,"NORMAL MODE:\nThe normal The Last Gate experience."); }
			update_buttons(); return;
		case IDC_GAMEHARD:
			if (!sorry("game mode")) { gamemode=1; launcher_set_text(IDC_STATUS,"HARD MODE:\nStricter gameplay experience. Good luck!"); }
			update_buttons(); return;
		case IDC_LEGACY:
			if (!sorry("season")) { season=0; launcher_set_text(IDC_STATUS,"LEGACY SEASON (SEASONLESS):\nNo seasonal effects will be applied and the game will behave as normal."); }
			update_buttons(); return;
		case IDC_SEASON:
			if (!sorry("season")) { season=1; launcher_set_text(IDC_STATUS,"CURRENT SEASON:\nYour character will play in the current 'season'. You may only group with other players or interact with items found in the same 'season'."); }
			update_buttons(); return;
	}

	if (id>=1000 && id<1000+F_COUNT) focus=id-1000;
}

#ifdef TLG_TOUCH
/* ---------------------------------------------------------------- touch login form (phones/tablets)
 * Phones only show a keyboard for real text fields, so on touch devices
 * web/shell.html (browser) or the iOS app shows its own version of this screen. It reads the state with
 * web_login_state(), writes the text fields with web_login_set() and presses
 * buttons with web_login_click() (same ids as the dialog). Button presses are
 * queued and run from the loop in options(), because Start and Load wait for
 * the network / the file picker.
 */
static volatile int web_pending_click=0;

EMSCRIPTEN_KEEPALIVE void web_login_click(int id)
{
	web_pending_click=id;
}

EMSCRIPTEN_KEEPALIVE void web_login_set(int f,const char *text)
{
	char *buf;
	int n=0;

	if (f<0 || f>=F_COUNT) return;
	buf=field_buf(f);
	for (; *text && n<field_max[f]; text++)
		if ((unsigned char)*text>=32 && (unsigned char)*text<127) buf[n++]=*text;
	buf[n]=0;
	if (f!=F_PASS && f!=F_HOST) pdata.changed=1;
}

static void json_str(char *out,int len,const char *key,const char *val,int last)
{
	int n=strlen(out);

	n+=snprintf(out+n,len-n,"\"%s\":\"",key);
	for (; *val && n<len-8; val++) {
		if (*val=='"' || *val=='\\') { out[n++]='\\'; out[n++]=*val; }
		else if (*val=='\n') { out[n++]='\\'; out[n++]='n'; }
		else if ((unsigned char)*val>=32) out[n++]=*val;
	}
	n+=snprintf(out+n,len-n,"\"%s",last ? "" : ",");
}

EMSCRIPTEN_KEEPALIVE const char *web_login_state(void)
{
	static char out[2048];
	char st[512];

	SDL_LockMutex(status_lock);
	snprintf(st,sizeof(st),"%s",status);
	SDL_UnlockMutex(status_lock);

	snprintf(out,sizeof(out),"{\"race\":%d,\"sex\":%d,\"gamemode\":%d,\"season\":%d,\"sound\":%d,\"shadow\":%d,"
		 "\"dark\":%d,\"existing\":%d,\"busy\":%d,\"dev\":%d,\"bundle\":%d,\"lib\":%d,\"display\":[%d,%d,%d,%d,%d],",
		 race,sex,gamemode,season,opsound,opshadow,opdarkmode,okey.usnr!=0,so_status,server_dev,bundle_in!=NULL,lib_seq,
		 pdata.show_proz,pdata.show_stats,pdata.hide,pdata.show_names,pdata.show_bars);
	json_str(out,sizeof(out),"account",okey.name,0);
	json_str(out,sizeof(out),"classname",class_name(),0);
	json_str(out,sizeof(out),"name",fname,0);
	json_str(out,sizeof(out),"pass",fpass,0);
	json_str(out,sizeof(out),"desc",fdesc,0);
	json_str(out,sizeof(out),"host",dev_host,0);
	json_str(out,sizeof(out),"status",st,1);
	strcat(out,"}");

	return out;
}

#endif

static void type_text(const char *s)
{
	char *buf=field_buf(focus);
	int len=strlen(buf);

	for (; *s; s++) {
		if ((unsigned char)*s<32 || (unsigned char)*s>126) continue;
		if (len>=field_max[focus]) break;
		buf[len++]=*s;
		buf[len]=0;
		if (focus!=F_PASS && focus!=F_HOST) pdata.changed=1;
	}
}

void options(void)
{
	SDL_Event ev;
	int n,my;

	status_lock=SDL_CreateMutex();
	SDL_AtomicSet(&login_done,0);

	opsound=dosound; opshadow=do_shadow; opdarkmode=do_darkmode;
	load_fields();
	fpass[0]=0;
	translate_okey2race(&race,&sex,&gamemode,&season);
	update_buttons();

	platform_apply_screenmode();
	platform_set_cursor(CT_NONE);
#ifndef TLG_APP
	SDL_StartTextInput();	// on iOS this would bring up the on-screen keyboard; the app has its own form
#endif
	launcher_active=1;
#ifdef TLG_TOUCH
	if (mobile_wanted()) touch_login_show(1);
#endif

	while (!SDL_AtomicGet(&login_done)) {
#ifdef TLG_TOUCH
		if (web_pending_click) {
			int id=web_pending_click;
			web_pending_click=0;
			click(id);
			continue;
		}
#endif
		while (SDL_PollEvent(&ev)) {
			switch (ev.type) {
				case SDL_QUIT:		// WM_CLOSE
					click(IDCANCEL);
					break;
				case SDL_MOUSEMOTION:
					mouse_x=ev.motion.x; mouse_y=ev.motion.y;
					break;
				case SDL_MOUSEBUTTONDOWN:
					if (ev.button.button!=SDL_BUTTON_LEFT) break;
					mouse_x=ev.button.x; mouse_y=ev.button.y;
					my=mouse_y-ysh();
					for (n=nhits-1; n>=0; n--) {
						if (mouse_x>=hits[n].x && mouse_x<hits[n].x+hits[n].w && my>=hits[n].y && my<hits[n].y+hits[n].h) {
							click(hits[n].id);
							break;
						}
					}
					break;
				case SDL_TEXTINPUT:
					type_text(ev.text.text);
					break;
				case SDL_KEYDOWN:
					switch (ev.key.keysym.sym) {
						case SDLK_TAB:
							do focus=(focus+((ev.key.keysym.mod&KMOD_SHIFT) ? F_COUNT-1 : 1))%F_COUNT;
							while (focus==F_HOST && !server_dev);	// only while Dev is chosen
							if (focus==F_DESC && !okey.usnr && race<4) autogen_description();
							break;
						case SDLK_BACKSPACE:
							n=strlen(field_buf(focus));
							if (n) field_buf(focus)[n-1]=0;
							break;
						case SDLK_RETURN:
						case SDLK_KP_ENTER:
							click(IDOK);
							break;
						case SDLK_ESCAPE:	// IDCANCEL, like the Windows dialog
							click(IDCANCEL);
							break;
						case SDLK_v:
							if (ev.key.keysym.mod&KMOD_CTRL) {
								char *clip=SDL_GetClipboardText();
								if (clip) { type_text(clip); SDL_free(clip); }
							}
							break;
					}
					break;
			}
		}

		draw();
		dd_flip();
		SDL_Delay(16);
	}

	launcher_active=0;
#ifdef TLG_TOUCH
	touch_login_show(0);
	if (!quit) lib_keep();	// logged in: kept (a new account now has its number), up to date
#endif
	SDL_StopTextInput();
	save_options();
}
