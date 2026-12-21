/*
 * android.c - Android platform layer, used with -DTLG_ANDROID (see android/).
 *
 * The same SDL2 client as on Linux and iOS, running natively: real TCP
 * sockets to the game server, SDL's OpenGL ES renderer and audio. The touch
 * interface around the map (HUD, bag, character sheet, chat, menus, login
 * form) is Jetpack Compose, in android/app/src/main/java/com/thelastgate/client/.
 * It talks to the game through the same C functions the iOS app and the
 * browser use (mobile_ui.c, mobile.c, launcher.c), via the JNI functions at
 * the end of this file, and provides the tlg_ui_* calls below (Native.kt).
 *
 * Threads: SDL runs the game loop on its own thread; the interface runs on
 * Android's main thread. On iOS both are the main thread, so the interface
 * only ever runs between two steps of the game loop. Here app_lock gives the
 * same guarantee: the game thread holds it except while it sleeps (Sleep and
 * SDL_Delay are app_delay(), platform.h), and every call from the interface
 * into the game takes it. Calls from the game to the interface only post work
 * to the main thread, so they never wait for it.
 *
 * - Game data is unpacked from the APK into the app's files folder on first
 *   launch (MainActivity.kt); TLG.dat and the unique ID live next to it.
 * - Character files: Load/Save use Android's document pickers, so they go
 *   wherever the player chooses (Downloads, Google Drive, ...), not into the app.
 * - Connection: non-blocking connect (IPv6 too), and when it's lost the game
 *   logs in again instead of quitting (socket.c).
 */
#include "platform.h"
#include <poll.h>
#include <signal.h>
#include <pthread.h>
#include <netinet/tcp.h>
#include <jni.h>
#include "common.h"
#include "inter.h"

#undef SDL_Delay	// the real one, for app_delay()
#undef Sleep

int SDL_main(int argc, char *argv[]);
void launcher_idle(void);

extern SDL_Window *sdl_window;

/* ------------------------------------------------------------ taking turns */

static pthread_mutex_t app_lock=PTHREAD_MUTEX_INITIALIZER;
static pthread_t game_thread;
static int game_running=0;
float app_density=1;

void app_delay(int ms)
{
	// only the game loop holds the lock; other threads (sound, name lookup) just sleep
	int mine=game_running && pthread_equal(pthread_self(),game_thread);

	if (mine) pthread_mutex_unlock(&app_lock);
	SDL_Delay(ms>0 ? ms : 0);
	if (mine) pthread_mutex_lock(&app_lock);
}

// SDLActivity runs this on SDL's thread (MainActivity.getMainFunction)
JNIEXPORT int app_main(int argc,char *argv[])
{
	int ret;

	signal(SIGPIPE,SIG_IGN);	// a dropped connection is noticed by send()/recv(), not a signal
	pthread_mutex_lock(&app_lock);
	game_thread=pthread_self();
	game_running=1;
	ret=SDL_main(argc,argv);
	game_running=0;
	pthread_mutex_unlock(&app_lock);
	return ret;
}

/* ------------------------------------------------------------ calling the interface (Native.kt) */

static JavaVM *jvm;
static jclass native_class;

JNIEXPORT jint JNI_OnLoad(JavaVM *vm,void *reserved)
{
	JNIEnv *env;
	jclass c;

	(void)reserved;
	jvm=vm;
	if ((*vm)->GetEnv(vm,(void**)&env,JNI_VERSION_1_6)!=JNI_OK) return JNI_ERR;
	// found here: SDL's thread can't see the app's classes by name
	c=(*env)->FindClass(env,"com/thelastgate/client/Native");
	if (!c) return JNI_ERR;
	native_class=(*env)->NewGlobalRef(env,c);
	(*env)->DeleteLocalRef(env,c);
	return JNI_VERSION_1_6;
}

static JNIEnv *jenv(void)
{
	JNIEnv *env=NULL;

	if ((*jvm)->GetEnv(jvm,(void**)&env,JNI_VERSION_1_6)!=JNI_OK) (*jvm)->AttachCurrentThread(jvm,&env,NULL);
	return env;
}

// calls Native.<name>(sig) with the given arguments
static void call(const char *name,const char *sig,...)
{
	JNIEnv *env=jenv();
	jmethodID m;
	va_list args;

	if (!env || !native_class) return;
	m=(*env)->GetStaticMethodID(env,native_class,name,sig);
	if (!m) { (*env)->ExceptionClear(env); return; }
	va_start(args,sig);
	(*env)->CallStaticVoidMethodV(env,native_class,m,args);
	va_end(args);
	if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionDescribe(env); (*env)->ExceptionClear(env); }
}

static jstring jstr(JNIEnv *env,const char *s)
{
	return (*env)->NewStringUTF(env,s ? s : "");
}

static void call_str(const char *name,const char *s)
{
	JNIEnv *env=jenv();
	jstring j;

	if (!env) return;
	j=jstr(env,s);
	call(name,"(Ljava/lang/String;)V",j);
	(*env)->DeleteLocalRef(env,j);
}

/* ------------------------------------------------------------ paths */

static char game_dir[1024],data_dir[1024],temp_dir[1024];

// from MainActivity before SDL starts: where the game data was unpacked, where settings go, temp files
JNIEXPORT void JNICALL Java_com_thelastgate_client_Native_setPaths(JNIEnv *env,jclass c,jstring game,jstring data,jstring temp,jfloat density)
{
	const char *s;

	(void)c;
	s=(*env)->GetStringUTFChars(env,game,NULL); snprintf(game_dir,sizeof(game_dir),"%s",s); (*env)->ReleaseStringUTFChars(env,game,s);
	s=(*env)->GetStringUTFChars(env,data,NULL); snprintf(data_dir,sizeof(data_dir),"%s",s); (*env)->ReleaseStringUTFChars(env,data,s);
	s=(*env)->GetStringUTFChars(env,temp,NULL); snprintf(temp_dir,sizeof(temp_dir),"%s",s); (*env)->ReleaseStringUTFChars(env,temp,s);
	if (density>0) app_density=density;
}

void app_init_paths(void)
{
	char cfg[1100];

	if (chdir(game_dir)) fprintf(stderr,"game data missing: %s\n",game_dir);
	mkdir(data_dir,0700);

	// socket.c keeps the unique ID in $HOME/.config/thelastgate/
	setenv("HOME",data_dir,1);
	snprintf(cfg,sizeof(cfg),"%s/.config",data_dir);
	mkdir(cfg,0700);
	mkdir(temp_dir,0700);
}

const char *app_data_dir(void) { return data_dir; }
const char *app_temp_dir(void) { return temp_dir; }

/* ------------------------------------------------------------ waiting */

// Waits while connecting or while a file picker is open; keeps the login screen updating.
void app_wait(int ms)
{
	launcher_idle();
	SDL_PumpEvents();
	app_delay(ms);
}

/* ------------------------------------------------------------ background
 * Android keeps the game loop running when the player switches away (SDL is
 * told not to block on pause). On its own that lasts only until Android
 * freezes the app or cuts its network (screen locked, Doze), so while you're
 * in the game a foreground service (KeepAlive, Platform.kt) holds it up.
 * Nothing may be drawn meanwhile: the window's surface is gone.
 */
int app_background=0;
int app_keepalive=0;	// KeepAlive (Platform.kt) runs: reconnect in the background too
static unsigned int fg_since=0;	// SDL_GetTicks() of the return to the foreground

static void note_background(int on)
{
	void save_options(void);
	void xmap_save(void);

	app_background=on;
	if (on) { save_options(); xmap_save(); }	// Android may end the app while it's away: keep the settings and the map
	if (!on) fg_since=SDL_GetTicks();
}

// in the background now, or back from it only just now (the server's
// "idle" logout from while it was away arrives right after)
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
	hints.ai_family=AF_UNSPEC;	// IPv4 or IPv6
	hints.ai_socktype=SOCK_STREAM;
	dns.err=getaddrinfo(dns.host,dns.port,&hints,&dns.res);
	SDL_AtomicSet(&dns.done,1);
	return 0;
}

// Connects to host:port without blocking the app. Returns a non-blocking socket, or -1.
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

void app_attach_ui(void) { call("uiAttach","()V"); }

int touch_wanted(void) { return 1; }
void touch_haptic(int ms) { call("haptic","(I)V",(jint)ms); }
void touch_login_show(int on) { call("loginShow","(Z)V",(jboolean)(on!=0)); }
void app_set_in_game(int flag) { call("gameShow","(Z)V",(jboolean)(flag!=0)); }

void touch_map_menu(float x,float y,int gx,int gy,const char *json)
{
	JNIEnv *env=jenv();
	jstring j;

	if (!env) return;
	j=jstr(env,json);
	call("mapMenu","(FFIILjava/lang/String;)V",(jfloat)x,(jfloat)y,(jint)gx,(jint)gy,j);
	(*env)->DeleteLocalRef(env,j);
}

/* ------------------------------------------------------------ files */

static volatile int file_result=0;	// 0 waiting, 1 picked, 2 cancelled

// Load: the document picker; Kotlin copies the chosen file to dest. Waits for it.
int app_pick_file(const char *dest)
{
	file_result=0;
	call_str("pickFile",dest);
	while (!file_result) app_wait(16);
	return file_result==1;
}

// Save: "save as" for a file we just wrote (Kotlin takes a copy before this returns)
void app_export_file(const char *path,const char *name)
{
	JNIEnv *env=jenv();
	jstring p,n;

	if (!env) return;
	p=jstr(env,path); n=jstr(env,name);
	call("exportFile","(Ljava/lang/String;Ljava/lang/String;)V",p,n);
	(*env)->DeleteLocalRef(env,p);
	(*env)->DeleteLocalRef(env,n);
}

// screenshots: the share sheet; Kotlin takes a copy before this returns
void app_share_file(const char *path)
{
	call_str("shareFile",path);
}

/* ------------------------------------------------------------ called by the interface (Native.kt)
 * Each takes app_lock, so it runs between two steps of the game loop.
 */

#define JNI(ret,name) JNIEXPORT ret JNICALL Java_com_thelastgate_client_Native_##name

const char *ui_state(void);
const char *ui_log(int since);
void ui_queue(int op,int a,int b,int c);
const char *ui_drag(int kind,float x,float y,int phase);
const char *ui_target_next(void);
const char *ui_pent_next(void);
const char *ui_quests(void);
const char *ui_poles(void);
const char *ui_where(void);
const char *ui_guide(int x,int y);
void ui_say(const char *text);
void ui_casino(int what);
void ui_macro(int who,int unselect,const char *skills);
void ui_buffgear(int on,const char *sets);
void ui_buffgear_learn(void);
unsigned char *ui_minimap(int size);
unsigned char *ui_minimap_view(int size);
int  ui_map_pan(int op,int a,int b);
int  xmap_export(void);
unsigned char *xmap_export_buf(void);
int  ui_cursor_ok(float x,float y);
void ui_cursor_home(float *x,float *y);
void ui_cursor(int on,float x,float y,int mods);
int  ui_cursor_click(int right,int mods);
void ui_view_diamond(float *xy);
unsigned char *ui_sprite(int nr);
void mobile_cmd(int cmd);
void sound_set_volume(int pct);
void mobile_type(const char *s);
int  mobile_state(void);
void mobile_set_inset(int right,int bottom);
void mobile_set_inset_left(int left);
void web_login_click(int id);
void web_login_set(int f,const char *text);
const char *web_login_state(void);
void web_login_bundle(const char *json);
const char *web_login_bundle_take(void);
const char *web_login_chars(void);
void web_login_char(int op,const char *file);

static void lock(void) { pthread_mutex_lock(&app_lock); }
static void unlock(void) { pthread_mutex_unlock(&app_lock); }

// polling: if the game is busy for a moment (loading, ...), skip this poll rather than freeze the interface
static int trylock(void)
{
	int i;

	for (i=0; i<50; i++) {
		if (!pthread_mutex_trylock(&app_lock)) return 1;
		usleep(1000);
	}
	return 0;
}

// a C string from the game as a Java string (NULL stays null)
static jstring out(JNIEnv *env,const char *s)
{
	return s ? (*env)->NewStringUTF(env,s) : NULL;
}

#define POLL(expr) { jstring r; if (!trylock()) return NULL; r=out(env,(expr)); unlock(); return r; }

JNI(jstring,uiState)(JNIEnv *env,jclass c) { (void)c; POLL(ui_state()); }
JNI(jstring,uiLog)(JNIEnv *env,jclass c,jint since) { (void)c; POLL(ui_log(since)); }
JNI(jstring,uiQuests)(JNIEnv *env,jclass c) { (void)c; POLL(ui_quests()); }
JNI(jstring,uiPoles)(JNIEnv *env,jclass c) { (void)c; POLL(ui_poles()); }
JNI(jstring,uiGuide)(JNIEnv *env,jclass c,jint x,jint y) { (void)c; POLL(ui_guide(x,y)); }
JNI(jstring,webLoginState)(JNIEnv *env,jclass c) { (void)c; POLL(web_login_state()); }
JNI(jstring,webLoginChars)(JNIEnv *env,jclass c) { jstring r; (void)c; lock(); r=out(env,web_login_chars()); unlock(); return r; }	// reads files: not a poll that may skip

JNI(jstring,uiTargetNext)(JNIEnv *env,jclass c) { jstring r; (void)c; lock(); r=out(env,ui_target_next()); unlock(); return r; }
JNI(jstring,uiPentNext)(JNIEnv *env,jclass c) { jstring r; (void)c; lock(); r=out(env,ui_pent_next()); unlock(); return r; }
JNI(jstring,uiWhere)(JNIEnv *env,jclass c) { jstring r; (void)c; lock(); r=out(env,ui_where()); unlock(); return r; }

JNI(jstring,uiDrag)(JNIEnv *env,jclass c,jint kind,jfloat x,jfloat y,jint phase)
{
	jstring r;
	(void)c;
	lock(); r=out(env,ui_drag(kind,x,y,phase)); unlock();
	return r;
}

JNI(void,uiQueue)(JNIEnv *env,jclass c,jint op,jint a,jint b,jint d) { (void)env; (void)c; lock(); ui_queue(op,a,b,d); unlock(); }

#define WITH_STR(js,code) { const char *s=(*env)->GetStringUTFChars(env,js,NULL); if (s) { lock(); code; unlock(); (*env)->ReleaseStringUTFChars(env,js,s); } }

JNI(void,uiSay)(JNIEnv *env,jclass c,jstring text) { (void)c; WITH_STR(text,ui_say(s)); }
JNI(void,uiCasino)(JNIEnv *env,jclass c,jint what) { (void)env; (void)c; lock(); ui_casino(what); unlock(); }
JNI(void,uiMacro)(JNIEnv *env,jclass c,jint who,jint unselect,jstring skills) { (void)c; WITH_STR(skills,ui_macro(who,unselect,s)); }
JNI(void,uiBuffgear)(JNIEnv *env,jclass c,jint on,jstring sets) { (void)c; WITH_STR(sets,ui_buffgear(on,s)); }
JNI(void,uiBuffgearLearn)(JNIEnv *env,jclass c) { (void)env; (void)c; lock(); ui_buffgear_learn(); unlock(); }
// the login screen's Export map (engine.c xmap_export): the explored map as a TLG.map file, null for none
JNI(jbyteArray,xmapExport)(JNIEnv *env,jclass c)
{
	jbyteArray r=NULL;
	int n;

	(void)c;
	lock();
	if ((n=xmap_export())>0 && (r=(*env)->NewByteArray(env,n))) (*env)->SetByteArrayRegion(env,r,0,n,(const jbyte*)xmap_export_buf());
	unlock();
	return r;
}
JNI(void,mobileType)(JNIEnv *env,jclass c,jstring text) { (void)c; WITH_STR(text,mobile_type(s)); }
JNI(void,webLoginSet)(JNIEnv *env,jclass c,jint f,jstring text) { (void)c; WITH_STR(text,web_login_set(f,s)); }
JNI(void,webLoginBundle)(JNIEnv *env,jclass c,jstring json) { (void)c; WITH_STR(json,web_login_bundle(s)); }
JNI(void,webLoginChar)(JNIEnv *env,jclass c,jint op,jstring file) { (void)c; WITH_STR(file,web_login_char(op,s)); }
JNI(jstring,webLoginBundleTake)(JNIEnv *env,jclass c) { jstring r; (void)c; lock(); r=out(env,web_login_bundle_take()); unlock(); return r; }	// ASCII: \uXXXX for the rest

JNI(void,soundSetVolume)(JNIEnv *env,jclass c,jint pct) { (void)env; (void)c; sound_set_volume(pct); }	// an int the mixer reads: no lock
JNI(void,mobileCmd)(JNIEnv *env,jclass c,jint cmd) { (void)env; (void)c; lock(); mobile_cmd(cmd); unlock(); }
JNI(jint,mobileState)(JNIEnv *env,jclass c) { jint r; (void)env; (void)c; lock(); r=mobile_state(); unlock(); return r; }
JNI(void,mobileSetInset)(JNIEnv *env,jclass c,jint right,jint bottom) { (void)env; (void)c; lock(); mobile_set_inset(right,bottom); unlock(); }
JNI(void,mobileSetInsetLeft)(JNIEnv *env,jclass c,jint left) { (void)env; (void)c; lock(); mobile_set_inset_left(left); unlock(); }
JNI(void,webLoginClick)(JNIEnv *env,jclass c,jint id) { (void)env; (void)c; lock(); web_login_click(id); unlock(); }

// an RGBA image from the game (two ints, width and height, then the pixels) as
// [width, height, ARGB pixels...] for Bitmap.createBitmap
static jintArray image(JNIEnv *env,unsigned char *p)
{
	int w,h,i,n;
	jint *buf;
	jintArray r;

	if (!p) return NULL;
	memcpy(&w,p,4); memcpy(&h,p+4,4);
	if (w<=0 || h<=0 || w>4096 || h>4096) return NULL;
	n=w*h;
	buf=malloc((n+2)*sizeof(jint));
	if (!buf) return NULL;
	buf[0]=w; buf[1]=h;
	for (i=0; i<n; i++) {
		unsigned char *q=p+8+i*4;
		buf[i+2]=(jint)(((unsigned)q[3]<<24)|((unsigned)q[0]<<16)|((unsigned)q[1]<<8)|q[2]);
	}
	r=(*env)->NewIntArray(env,n+2);
	if (r) (*env)->SetIntArrayRegion(env,r,0,n+2,buf);
	free(buf);
	return r;
}

JNI(jintArray,uiMinimap)(JNIEnv *env,jclass c,jint size) { jintArray r; (void)c; if (!trylock()) return NULL; r=image(env,ui_minimap(size)); unlock(); return r; }
JNI(jintArray,uiMinimapView)(JNIEnv *env,jclass c,jint size) { jintArray r; (void)c; if (!trylock()) return NULL; r=image(env,ui_minimap_view(size)); unlock(); return r; }
JNI(jint,uiMapPan)(JNIEnv *env,jclass c,jint op,jint a,jint b) { int r; (void)env; (void)c; lock(); r=ui_map_pan(op,a,b); unlock(); return r; }
// a tablet held sideways: the touchpad's cursor on the map (window dp), and the map's corners
JNI(jboolean,uiCursorOk)(JNIEnv *env,jclass c,jfloat x,jfloat y) { int r; (void)env; (void)c; lock(); r=ui_cursor_ok(x,y); unlock(); return r ? JNI_TRUE : JNI_FALSE; }
JNI(void,uiCursor)(JNIEnv *env,jclass c,jint on,jfloat x,jfloat y,jint mods) { (void)env; (void)c; lock(); ui_cursor(on,x,y,mods); unlock(); }
JNI(jint,uiCursorClick)(JNIEnv *env,jclass c,jint right,jint mods) { int r; (void)env; (void)c; lock(); r=ui_cursor_click(right,mods); unlock(); return r; }
static jfloatArray floats(JNIEnv *env,const float *v,int n)
{
	jfloatArray r=(*env)->NewFloatArray(env,n);
	if (r) (*env)->SetFloatArrayRegion(env,r,0,n,v);
	return r;
}
// [x, y]
JNI(jfloatArray,uiCursorHome)(JNIEnv *env,jclass c) { float v[2]; (void)c; lock(); ui_cursor_home(&v[0],&v[1]); unlock(); return floats(env,v,2); }
// top, right, bottom, left as x/y pairs; null when the game is busy for a moment
JNI(jfloatArray,uiViewDiamond)(JNIEnv *env,jclass c) { float v[8]; (void)c; if (!trylock()) return NULL; ui_view_diamond(v); unlock(); return floats(env,v,8); }
JNI(jintArray,uiSprite)(JNIEnv *env,jclass c,jint nr) { jintArray r; (void)c; lock(); r=image(env,ui_sprite(nr)); unlock(); return r; }

// touches on the map: become SDL finger events for mobile.c (SDL_PushEvent is thread-safe)
// phase: 0 down, 1 moved, 2 up, 3 cancelled (ends it without a tap); x, y: 0..1 across the window
JNI(void,appTouch)(JNIEnv *env,jclass c,jint phase,jlong finger,jfloat x,jfloat y)
{
	SDL_Event ev;

	(void)env; (void)c;
	if (!sdl_window) return;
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

// the document picker has closed (and the file was copied to dest)
JNI(void,appFileDone)(JNIEnv *env,jclass c,jboolean ok) { (void)env; (void)c; file_result=ok ? 1 : 2; }

JNI(void,appNoteBackground)(JNIEnv *env,jclass c,jboolean on) { (void)env; (void)c; lock(); note_background(on); unlock(); }

// "Back to login" while reconnecting or after the server ended the game
JNI(void,appNoteKeepalive)(JNIEnv *env,jclass c,jboolean on) { (void)env; (void)c; lock(); app_keepalive=on; unlock(); }
JNI(void,appLeaveGame)(JNIEnv *env,jclass c) { extern int quit; (void)env; (void)c; lock(); quit=1; unlock(); }
