/*
 * mobile_ui.c - game state and actions for the touch interface (web/mobile-ui.js
 * in the browser, SwiftUI in ios/ and Jetpack Compose in android/).
 *
 * The touch UI draws its own HUD, bag, character sheet and chat. This
 * file gives it:
 *   ui_state()  a JSON snapshot of what those screens show,
 *   ui_log()    new chat lines,
 *   ui_queue()  actions (use item, raise stat, cast...). They are queued and
 *               run from the game loop (mobile_tick), and they issue exactly
 *               the commands the desktop click handlers in inter.c issue.
 * and it implements the touch replacements for Shift/Ctrl/Alt-clicking:
 *   - mode chips (ui_mode): the next map tap (or every tap, when locked) is
 *     sent with that modifier,
 *   - long press on the map: asks what is under the finger and shows a menu
 *     of the actions that apply (attack, look, pick up, target...).
 */
#include "platform.h"
#include "common.h"
#include "inter.h"
#include <time.h>
#include <ctype.h>
#include <math.h>

extern int stat_raised[],stat_points_used;
extern int skill_pos,inv_pos,hudmode,selected_char;
extern int show_look;
extern unsigned char inv_block[];
extern struct cmap *map;
extern short screen_renderdist;
extern int screen_tilexoff,screen_tileyoff,screen_viewsize,view_subedges;
extern short screen_windowed;
extern int tlog_count;
extern int do_exit;
extern int look_seq;
extern int noshop;
extern int map_looks;
extern int got_meta;
void cmd1s(int cmd,int x);
extern char tutorial_text[6][3][12][45];
extern int tutorial_image[6][3];
const char *eng_motd_line(int i,int *font);
const char *eng_rank_name(int points);
int eng_rank_sprite(int points);
int points2rank(int v);
int rank2points(int v);
int points_tolevel(int curr_exp);

int at_score(int n);
int sk_score(int n);
char *lookup(int nr,unsigned short id);
const char *eng_log_line(int i,int *font,int *kind);
int eng_log_size(void);
int mouse_statbox(int x,int y,int state);
int mouse_statbox2(int x,int y,int state);
void button_command(int nr);
void button_help(int nr);
void cmd(int cmd,int x,int y);
void cmd3(int cmd,int x,int y,int z);
void mobile_click(int gx,int gy,int right,int mods);
int  mobile_map_point(float x,float y,int *gx,int *gy);

int mobile_mods=0;		// modifier keys held "virtually" while a synthesized click runs
int mobile_drag_mods=0;		// ... and while an action button is dragged over the map (the game highlights the target)
EMSCRIPTEN_KEEPALIVE void ui_queue(int op,int a,int b,int c);
static int ui_mode=0;		// 1 = Shift (items), 2 = Ctrl (fight), 4 = Alt (target)
static int ui_lock=0;		// mode stays on after a tap

/* ------------------------------------------------------------ JSON helpers */

static char *out=NULL;
static int outlen=0,outcap=0;

static void put(const char *fmt,...)
{
	va_list args;
	int n;

	for (;;) {
		va_start(args,fmt);
		n=vsnprintf(out+outlen,outcap-outlen,fmt,args);
		va_end(args);
		if (n>=0 && outlen+n<outcap) { outlen+=n; return; }
		outcap=outcap ? outcap*2 : 32768;
		out=realloc(out,outcap);
	}
}

static void put_str(const char *s)
{
	char buf[512];
	int n=0;

	buf[n++]='"';
	for (; *s && n<(int)sizeof(buf)-8; s++) {
		if (*s=='"' || *s=='\\') { buf[n++]='\\'; buf[n++]=*s; }
		else if ((unsigned char)*s>=32 && (unsigned char)*s<127) buf[n++]=*s;
	}
	buf[n++]='"';
	buf[n]=0;
	put("%s",buf);
}

static void begin(void)
{
	if (!out) { outcap=32768; out=malloc(outcap); }
	outlen=0;
	out[0]=0;
}

/* ------------------------------------------------------------ state */

static int cost(int c)
{
	return c==HIGH_VAL ? -1 : c;
}

// Their name, whatever the Show Names / Show Percent toggles say (those are for
// the names over heads on the map; lookup() with an id follows them)
static const char *real_name(int nr,unsigned short id)
{
	lookup(nr,id);		// checks the id, asks the server for a name it doesn't know yet
	return lookup(nr,0);	// with no id: the plain name
}

static const char *char_name(int nr)
{
	int n;

	if (!nr || !map) return "";
	for (n=0; n<screen_renderdist*screen_renderdist; n++)
		if (map[n].ch_nr==nr) return real_name(nr,map[n].ch_id);
	return "";
}

// The touch interfaces (the apps, and the browser's web/mobile-ui.js) show
// shops, graves, the depot and the blacksmith in their own panel: mobile.c
// doesn't pop up the game's.
int mobile_native_shop(void)
{
	return show_shop!=0;
}

// ... and the message of the day, the new player notice, the tutorials and books.
int mobile_native_note(void)
{
	return show_motd || show_newp || show_tuto || show_book;
}

// ... and the waypoint list.
int mobile_native_wps(void)
{
	return show_wps!=0;
}

// the waypoint list (standing at a waypoint): [nr, known, name, desc] in the
// game's order; the picture is sprite 4500+nr (known) / 4533+nr (unknown)
static void put_wps(void)
{
	int n;

	put("\"wps\":");
	if (!mobile_native_wps()) { put("null,"); return; }
	put("[");
	for (n=0; n<MAXWPS; n++) {
		put("%s[%d,%d,",n?",":"",wpslist[n].nr,(pl.waypoints&(1u<<wpslist[n].nr)) ? 1 : 0);
		put_str(wpslist[n].name); put(","); put_str(wpslist[n].desc); put("]");
	}
	put("],");
}

// ... and the skill trees (the class tree, show_tree 1, and the contract tree, 2).
int mobile_native_tree(void)
{
	return show_tree!=0;
}

int st_learned_skill(int st_val,int v);	// engine.c
int st_skill_pts_have(int st_val);
int st_skill_pts_all(int st_val);

// What both trees hold, always (the Character panel's Skill tree button):
// "tpts":[class points to spend, class points in all, contract to spend, contract in all]
// and the open tree (engine.c draws it, inter.c mouse_tree clicks it):
//   which 1 class / 2 contract, have / all its points, center (the middle picture),
//   nodes [icon, learned, corrupted (class tree: the server's tree_node), name, desc 1, desc 2]
//   in the game's order: 0-2 the three next to the middle (W, N, E), then three
//   past each of them (3-5 past 0, 6-8 past 1, 9-11 past 2; Server do_treeupdate)
// a tree text: the server sends them ten letters at a time and a full one has no
// 0 at its end; "%%" is a "%" (the game prints them as a format, Server print_tree_desc)
static void tree_str(const char *s,int max)
{
	char buf[64];
	int n,i;

	for (n=i=0; i<max && s[i] && n<(int)sizeof(buf)-1; i++) {
		if (s[i]=='%' && i+1<max && s[i+1]=='%') i++;
		buf[n++]=s[i];
	}
	buf[n]=0;
	put_str(buf);
}

static void put_tree(void)
{
	int n,m,v;

	put("\"tpts\":[%d,%d,%d,%d],\"tree\":",st_skill_pts_have(pl.tree_points),st_skill_pts_all(pl.tree_points),
	    st_skill_pts_have(pl.os_tree),st_skill_pts_all(pl.os_tree));
	if (!mobile_native_tree()) { put("null,"); return; }
	m=show_tree==2 ? 1 : 0;
	v=m ? pl.os_tree : pl.tree_points;
	put("{\"which\":%d,\"have\":%d,\"all\":%d,\"center\":%d,\"nodes\":[",m+1,st_skill_pts_have(v),st_skill_pts_all(v),m ? 7066 : 6600);
	for (n=0; n<12; n++) {
		put("%s[%d,%d,%d,",n?",":"",sk_tree[m][n].icon,st_learned_skill(v,n+1),!m && pl.tree_node[n] ? 1 : 0);
		tree_str(sk_tree[m][n].name,sizeof(sk_tree[m][n].name)); put(",");
		tree_str(sk_tree[m][n].dsc1,sizeof(sk_tree[m][n].dsc1)); put(",");
		tree_str(sk_tree[m][n].dsc2,sizeof(sk_tree[m][n].dsc2)); put("]");
	}
	put("]},");
}

// the notice that's open: kind 1 message of the day, 2 new player notice (offers
// the tutorial), 3 tutorial (nr 1-6, a picture per page), 4 book; page / pages
// (tutorials and books: three pages); lines [font, text]
static void put_note(void)
{
	int n,font,first,last,kind;
	const char *t;

	put("\"note\":");
	if (!mobile_native_note()) { put("null,"); return; }

	kind=show_tuto ? 3 : show_newp ? 2 : show_book ? 4 : 1;
	if (kind==3 && show_tuto>6) { put("null,"); return; }
	put("{\"kind\":%d,\"nr\":%d,\"page\":%d,\"pages\":%d,",kind,kind==3 ? show_tuto : show_book,
	    kind>=3 ? tuto_page : 1,kind>=3 ? tuto_max : 1);
	put("\"image\":%d,\"lines\":[",kind==3 && tuto_page>=1 && tuto_page<=3 ? tutorial_image[show_tuto-1][tuto_page-1] : 0);
	if (kind==3) {
		for (n=0; n<12 && tuto_page>=1 && tuto_page<=3; n++) {
			put("%s[1,",n?",":""); put_str(tutorial_text[show_tuto-1][tuto_page-1][n]); put("]");
		}
	} else {
		// a book shows a third of the text per page (engine.c)
		first=kind==4 ? 9*((int)tuto_page-1) : 0;
		last=kind==4 ? 9*(int)tuto_page : 27;
		for (n=first; n<last; n++) {
			if (!(t=eng_motd_line(n,&font))) break;
			put("%s[%d,",n>first?",":"",font); put_str(t); put("]");
		}
	}
	put("]},");
}

// The blacksmith's smithing stones, by sprite (the server's IT_SM_WHET..IT_SM_GRAD,
// Server/numbers.h; engine.c draws the smith window by the first two):
// 1 whetstone, 2 claystone, 3 magestone, 4 gradestone, 0 not a stone
static int smith_stone(int sprite)
{
	return sprite>=17356 && sprite<=17359 ? sprite-17355 : 0;
}

// The open window is a merchant's, not a grave (no prices, or carried / worn / held items), the depot or the blacksmith
static int shop_merchant(void)
{
	int n,priced=0;

	if (!show_shop || show_shop>=110) return 0;
	for (n=0; n<62; n++) {
		if (!shop.item[n]) continue;
		if (n>=40) return 0;	// a body's worn items, held item and gold
		if (shop.price[n]&~(3u<<30)) priced=1;
	}
	return priced || (show_shop>=102 && show_shop<=105) || shop.pl_price;
}

// the open shop / grave / depot / blacksmith:
//   kind 1 shop, 2 loot (a grave: no prices, or carried / worn / held items), 3 depot, 4 blacksmith
//   shops and graves: items [sprite, price, flags (1 soulstone, 2 enchanted), catalyst],
//     cur (0 gold, 1 Stronghold points, 2 tokens, 3 contract points, 4 exp), have, sell (price of the held item)
//   depot: the current page's items [sprite, stack, flags (1 SS, 2 EN, 4 CR), catalyst], page, pages (items on each)
//   blacksmith: slots [sprite, stack, flags] (0 the item, 1 the stone, 2 the claystone's
//     look-alike, 3 the result: Server do_blacksmith), stone (smith_stone of slot 1),
//     armor (1: the item is armor, the whetstone's buttons are Smooth / Polish / Thicken)
static void put_shop(void)
{
	unsigned int v;
	int n,m,c,cur,have;
	const char *name;

	put("\"shp\":");
	if (!mobile_native_shop()) { put("null,"); return; }

	if (show_shop==110 || show_shop==111) {
		name=char_name(shop.nr);
		put("{\"kind\":4,\"name\":"); put_str(*name ? name : "Blacksmith");
		put(",\"stone\":%d,\"armor\":%d,\"slots\":[",pl.sitem[1] ? smith_stone(pl.sitem[1]) : 0,show_shop==111);
		for (n=0; n<4; n++) put("%s[%d,%d,%d]",n?",":"",pl.sitem[n],pl.sitem[n] ? pl.sitem_s[n] : 0,pl.sitem[n] ? pl.sitem_f[n] : 0);
		put("]},");
		return;
	}

	if (show_shop==112) {
		int page=dept_page<8 ? (int)dept_page : 0;
		put("{\"kind\":3,\"name\":"); put_str(shop.name);
		put(",\"sprite\":%d,\"page\":%d,\"pages\":[",shop.sprite,page);
		for (n=0; n<8; n++) {
			for (m=c=0; m<64; m++) if (shop.depot[n][m]) c++;
			put("%s%d",n?",":"",c);
		}
		put("],\"items\":[");
		for (m=0; m<64; m++)
			put("%s[%d,%d,%d,%d]",m?",":"",shop.depot[page][m],shop.depot_s[page][m],shop.depot_f[page][m],shop.depot_c[page][m]);
		put("]},");
		return;
	}

	cur=(show_shop>=102 && show_shop<=105) ? show_shop-101 : 0;
	have=cur==1 ? pl.bs_points : cur==2 ? pl.tokens : cur==3 ? pl.os_points : cur==4 ? pl.points : pl.gold;

	put("{\"kind\":%d,\"name\":",shop_merchant() ? 1 : 2); put_str(shop.name);
	put(",\"sprite\":%d,\"cur\":%d,\"have\":%d,\"sell\":%u,\"items\":[",shop.sprite,cur,have,shop.pl_price);
	for (n=0; n<62; n++) {
		v=shop.price[n];
		put("%s[%d,%u,%d,%d]",n?",":"",shop.item[n],v&~(3u<<30),((v>>30)&1)|((v>>31)<<1),shop.item_p[n]);
	}
	put("]},");
}

// The gods' shrine (sprite 792: give it an item and the gods may reward you)
// on the tile the player faces (engine.c facing()): its map index, or -1.
#define SPR_SHRINE 792
static int facing_shrine(void)
{
	int c=screen_renderdist/2,x=c,y=c,m;

	if (!map) return -1;
	switch (pl.dir) {
		case 1: x++; break;
		case 2: x--; break;
		case 3: y--; break;
		case 4: y++; break;
		default: return -1;
	}
	m=x+y*screen_renderdist;
	return ((map[m].flags&ISITEM) && map[m].it_sprite==SPR_SHRINE) ? m : -1;
}

/* ------------------------------------------------------------ pentagram quest (from the chat log) */

// The server only tells pent numbers in chat lines, so read them from there:
//   "Next solve is at N pentagrammas."        (the /pentagrammas command)
//   "Next solve will be at N pentagrammas."   (to everyone, after a solve)
//   "Solve has been changed to N pentagrammas."
//   "X of the Y pentagrammas are now active." (when you touch one)
// These must match Source/Server/use_driver.c.
static int pent_next=0;			// pents needed for the next solve, 0 = not known yet
static int pent_active=-1;		// lit right now as of the last pent you touched, -1 = not known
static time_t pent_asked=0;		// we sent /pentagrammas ourselves: hide its reply
static int pent_popup=0;		// a pent was touched before the solve count was known: pop up when the reply comes
static int pent_saying=0;		// the popup line is going into the log right now
static void pents_request(void);

// "X of Y pents active" (Y: needed for the solve) pops up, like the other notices
static void pent_pop(void)
{
	char buf[64];

	sprintf(buf,"%d of %d pents active",pent_active,pent_next);
	pent_saying=1;
	tlog(buf,1);
	pent_saying=0;
}

// in the pentagram quest areas (server: is_inpents())
static int in_pents(void)
{
	int c,x,y;

	if (!map) return 0;
	c=screen_renderdist/2;
	x=map[c+c*screen_renderdist].x; y=map[c+c*screen_renderdist].y;
	return (x>=658 && y>=344 && x<=730 && y<=461) || (x>=217 && y>=232 && x<=441 && y<=586);
}

/* ------------------------------------------------------------ the Ghost Companion (from the chat log) */

// The server doesn't say which character on screen is your companion, but its
// name is unique (Server/svr_god.c god_create_char) and shows in two places:
//   /who lists it last, in blue (font 3): "%.5s %-10.10s ..." rank, name (user_who)
//   summoned, it says "<name>: "I shall defend you and obey your COMMAND, <you>. ..."
// These must match the server.
#define WHO_LINE "-----------------------------------------------"
#define GC_HELLO ": \"I shall defend you and obey your COMMAND, "
static char gc_name[16];		// "" = not known / none
static int gc_who=0;			// in a /who reply: 1 the list, 2 past it
static time_t gc_who_t=0;		// when it started (other replies use the dashes too)
static int gc_who_gc=0;			// this /who listed a companion
static time_t gc_asked=0;		// we sent /who ourselves: hide its reply, then select
static int gc_known=0;			// a /who reply was read: gc_name is right
// waiting for that reply: then select who (2 companion, 3 nearest enemy) and run these skills on them
static struct { int who,unselect,n,list[12]; } pend;
static void gc_select(int ask);
static void enemy_select(int ask);
static void macro_begin(int target,const int *list,int count,int unselect);

// returns -1 for a line that isn't about the companion, else what mobile_log_hook returns
static int gc_log(const char *text,int font)
{
	const char *p;
	int n,ours=gc_asked && time(NULL)-gc_asked<10;

	if (gc_who && time(NULL)-gc_who_t>3) gc_who=0;
	if (!strcmp(text,WHO_LINE)) {
		if (gc_who==1) gc_who=2;
		else { gc_who=1; gc_who_gc=0; gc_who_t=time(NULL); }
		return ours ? 1 : -1;
	}
	if (gc_who==1) {
		if (font==3 && strlen(text)>6 && text[5]==' ') {
			for (n=0; n<10 && text[6+n] && text[6+n]!=' '; n++) gc_name[n]=text[6+n];
			gc_name[n]=0;
			gc_who_gc=1;
		}
		return ours ? 1 : -1;
	}
	if (gc_who==2 && strstr(text," online.")) {
		gc_who=0;
		if (!gc_who_gc) gc_name[0]=0;
		gc_known=1;
		if (ours) {
			gc_asked=0;
			if (pend.who==3) enemy_select(0);
			else gc_select(0);
			return 1;
		}
		return -1;
	}
	// its greeting, to you (others' companions greet them in your hearing too)
	if ((p=strstr(text,GC_HELLO)) && p-text<(int)sizeof(gc_name) && pl.name[0]) {
		n=strlen(pl.name);
		if (!strncmp(p+strlen(GC_HELLO),pl.name,n) && p[strlen(GC_HELLO)+n]=='.') {
			memcpy(gc_name,text,p-text);
			gc_name[p-text]=0;
		}
	}
	return -1;
}

// is the character at map tile m your companion? (/who cuts names at 10 letters)
static int is_gc(int m)
{
	const char *name;
	int len=strlen(gc_name);

	if (!len || !map[m].ch_nr) return 0;
	name=real_name(map[m].ch_nr,map[m].ch_id);
	return len>=10 ? !strncmp(name,gc_name,len) : !strcmp(name,gc_name);
}

static void who_ask(void)
{
	static char buf[16];

	strcpy(buf,"/who");
	gc_asked=time(NULL);
	say(buf);
}

// selected: run pend's skills on them
static void pend_run(void)
{
	if (pend.n) macro_begin(selected_char,pend.list,pend.n,pend.unselect);
	pend.n=0;
}

// select your companion (then pend's skills); not on screen, or its name not
// known yet: ask /who quietly and try again with the reply
static void gc_select(int ask)
{
	int n;

	pend.who=2;
	if (map && gc_name[0]) {
		for (n=0; n<screen_renderdist*screen_renderdist; n++) {
			if (!is_gc(n)) continue;
			selected_char=map[n].ch_nr;
			pend_run();
			return;
		}
	}
	if (ask) { who_ask(); return; }
	pend.n=0;
	if (gc_name[0]) xlog(0,"Your Ghost Companion is not in sight.");
	else xlog(0,"You have no Ghost Companion.");
}

// select the nearest enemy (then pend's skills), never your companion: until a
// /who said what it's called, ask first
static int nearest_enemy(void);
static void enemy_select(int ask)
{
	int nr;

	pend.who=3;
	if (!gc_known && ask) { who_ask(); return; }
	if ((nr=nearest_enemy())) {
		selected_char=nr;
		pend_run();
		return;
	}
	pend.n=0;
	xlog(0,"You see no enemies nearby.");
}

/* ------------------------------------------------------------ the quest list (from /allquests) */

// The Quests tab of the character panel. The server has /quest (the quests you haven't done) and
// /allquests (all of them, done ones too), text listings 16 to a page (Server/svr_do.c
// do_questlist / display_quest):
//   "Now listing available quests (PAGE %d):"
//   "%-5.5s  %-8.8s  %-12.12s  %-8.8s  %6d"   rank, who, where, reward, exp
//       (font 6: a repeatable one for your rank; else 3 done, a quarter of the exp; else 1)
//   "Showing page %d of %d. #quest <x> to swap."
// We read /allquests, every page quietly, one after another, and keep the rows; the Quests tab hides
// the done ones unless asked (Show done), and they keep Record so a quest turned in before it was
// recorded can still be. "Done" is the server's: a quest not open to your class is listed as done too.
// The page count it gives stops at 8 though /allquests can fill 9, so a full page always asks for the next.
// The server turns down commands sent too fast (svr_do.c do_say: each adds a second to a count that runs
// down a tick at a time, and over seven seconds' worth it says "Oops, you're a bit too fast for me!"), so
// the pages go as quiet_ready allows: a few at once, then about one a second, leaving room for your own.
// A page turned down is asked for again QUEST_RETRY later. The first read shows the rows page by page.
// These must match the server.
#define QUEST_MAX	200
#define QUEST_PAGES	9	// the server takes #allquests 2..9
#define QUEST_RETRY	3000

// the quiet reads' commands (the quest list's, the poles'), counted as the server counts them
#define QUIET_SAY	1000	// what a command adds to the server's count (CNTSAY, a second), in ms
#define QUIET_BURST	4000	// how far up the quest list lets it go (the server stops at seven seconds)
static unsigned int quiet_said=0;	// when the last one went (GetTickCount)
static int quiet_count=0;		// the server's count then, as far as we know (ms)
static int quiet_last=0;		// whose it was: 1 the quest list, 2 the poles, 3 the login /fightback read

static int quiet_now(unsigned int now)
{
	int c=quiet_count-(int)(now-quiet_said);
	return c>0 ? c : 0;
}

// may n more go now without nearing the server's limit
static int quiet_ready(unsigned int now,int n) { return quiet_now(now)+n*QUIET_SAY<=QUIET_BURST; }

// one went: n commands, whose (quiet_last)
static void quiet_sent(unsigned int now,int n,int whose)
{
	quiet_count=quiet_now(now)+n*QUIET_SAY;
	quiet_said=now;
	quiet_last=whose;
}

struct quest_row { char rank[8],who[12],where[16],reward[12]; int exp,font,done; };
static struct quest_row quest[QUEST_MAX],quest_new[QUEST_MAX];
static int quest_n=0,quest_new_n=0;
static int quest_state=0;	// 0 never asked, 1 reading, 2 read, 3 no reply
static int quest_seq=0;		// counts finished reads (the app fetches ui_quests() when it changes)
static int quest_page=0;	// the page asked for
static int quest_in=0;		// inside that page's reply
static int quest_rows=0;	// rows on the page being read
static int quest_first=0;	// a read with nothing shown yet (the first): its rows are shown page by page
static int quest_wait=0;	// a page (or, in phase 1, the contract and challenges) waits its turn (quest_tick)
static int quest_tail=0;	// the page's closing " " is still to come
static unsigned int quest_due=0;	// when it may go (GetTickCount)
static time_t quest_asked=0;

// After the quest pages the same read asks /contract and /challenges, quietly:
//   /contract (svr_do.c do_showcontract, look_driver.c look_contract), nothing at all without one:
//     "CONTRACT: <mission>"          in the tier's font (1 yellow, 2 green, 3 blue, 0 red)
//     " "  then "Modifiers:" " " "  <modifier>"... " "  or "It has no other details." " "
//     "Progress: %d out of %d."
//   /challenges (do_showchallengelist), seasonal characters only, else "Unknown command #challenges":
//     "Now listing seasonal challenges:" " "  "[X] <name>" / "[ ] <name>"...  " "
// The challenges reply always comes, so it also ends the contract's.
#define QX_MODS		16
#define QX_CHAL		16
struct quest_extra {
	int contract,tier,prog,goal,nmod;	// contract: 1 one held
	char mission[64],mod[QX_MODS][64];
	int seasonal,nchal;			// seasonal: -1 unknown, 0 not a seasonal character, 1 one
	char chal[QX_CHAL][64],chal_done[QX_CHAL];
};
static struct quest_extra qx={0,0,0,0,0,"",{{0}},-1},qx_new;
static int quest_phase=0;	// 0 the /quest pages, 1 /contract and /challenges
static int cont_font=-1;	// the contract's font while inside its reply, else -1
static int chal_in=0;		// inside the challenge list

static const char *who_rank_abbr[]={
	"Pvt","PFC","LCp","Cpl","Sgt","SSg","MSg","1Sg","SgM","2Lieu","1Lieu","Captn",
	"Major","LtCol","Colnl","BrGen","MaGen","LtGen","Genrl","FDMAR","KNIGT","BARON","EARL","MARQS","WARLD",NULL
};

// asks for a page (page 0: the contract and the challenges), delay ms from now at the soonest
static void quest_ask_in(int page,unsigned int delay)
{
	unsigned int now=GetTickCount();

	quest_page=page;
	quest_in=0;
	quest_rows=0;
	quest_wait=1;
	quest_due=now+delay;
	quest_asked=time(NULL);
}

static void quest_ask(int page) { quest_ask_in(page,0); }

static void quest_done(int state);

// from mobile_ui_tick: sends the page that waits once its time comes
static void quest_tick(void)
{
	static char buf[32];
	unsigned int now;

	if (quest_state!=1) return;
	if (!quest_wait) {	// waiting for a reply: no answer at all ends the read
		if (time(NULL)-quest_asked>10) quest_done(3);
		return;
	}
	now=GetTickCount();
	if ((int)(now-quest_due)<0 || !quiet_ready(now,quest_phase==1 ? 2 : 1)) return;
	quest_wait=0;
	quiet_sent(now,quest_phase==1 ? 2 : 1,1);
	quest_asked=time(NULL);	// the reply's 10 seconds start now
	if (quest_phase==1) {
		memset(buf,0,sizeof(buf)); strcpy(buf,"/contract"); say(buf);
		memset(buf,0,sizeof(buf)); strcpy(buf,"/challenges"); say(buf);
		return;
	}
	memset(buf,0,sizeof(buf));
	if (quest_page>1) sprintf(buf,"/allquests %d",quest_page);
	else strcpy(buf,"/allquests");
	say(buf);
}

// the Quests tab opened: read the list again
static void quests_request(void)
{
	if (quest_state==1 && time(NULL)-quest_asked<10) return;
	quest_new_n=0;
	quest_state=1;
	quest_phase=0;
	quest_first=quest_n==0;
	quest_ask(1);
}

// the quest pages are read: on to the contract and the challenges
// (again, delay ms from now, when the server turned them down: what came of the first try is dropped)
static void quest_ask_extra_in(unsigned int delay)
{
	memset(&qx_new,0,sizeof(qx_new));
	qx_new.seasonal=-1;
	quest_phase=1;
	cont_font=-1;
	chal_in=0;
	quest_ask_in(0,delay);
}

static void quest_ask_extra(void) { quest_ask_extra_in(0); }

// Quests that stay open once done: Robin's and Monica's potion turn-ins (svr_do.c do_questlist) can be
// done again and again, but the server lists them as done afterwards. Shown as repeatable (font 6) and
// not done, so the Quests tab keeps them in view, with Record and Track.
static const char *quest_again[][2]={ {"Robin","South End"}, {"Monica","South End"} };

// The quests the seasonal challenge "Clear all available Quests" counts (Server/helper.c check_challenge:
// the bits of data[72] and data[94], #101 to #164 in svr_do.c do_questlist's quest2[] and quest3[]; #159
// and #164 are commented out there, which leaves 62, and it asks for 62). The listing doesn't say which
// they are, so they're told by who and where, as its columns cut them (no other row shares both).
// With each, what its giver asks you to bring, from their lines in driver.c (npc_quest_talk); "" where
// the server's code doesn't say (#144's lines are in its character data, #155's aren't with the rest).
// These must match the server (upstream ZarroTsu/TheLastGate 9bce9e47).
static const char *quest_challenge[][3]={
	{"April","Marble Lane","Yellow Tulip from the park behind her house"},	// #101
	{"Alphonse","Rose Street","The butcher's weapon from the bell house"},	// #102
	{"Cherri","Merchant's W","Spider's Fang from the Webbed Bush"},	// #103
	{"Rocky","Merchant's W","Flask of the golems' mud from Mine level 2"},	// #104
	{"Bradley","Astonia Peni","Evidence of the Warden's crimes"},	// #105
	{"Roxie","Temple Stree","Ruby Axe from the Grolm Lab (Pentagram Quest)"},	// #106
	{"Elric","Merchant's W","Pink Orchid from the mad hermit (Strange Forest)"},	// #107
	{"Marline","Marble Lane","Rattan Bo from the lizards in the Southern Swamp"},	// #108
	{"Rufus","Temple Stree","Royal Targe from the Gargoyle Nest"},	// #109
	{"Gomez","Temple Stree","Golden Ring with a Huge Diamond (Mine 3)"},	// #110
	{"Donna","Merchant's W","Gargoyle Statuette from the lowest mine floor"},	// #111
	{"Robin","South End","Green herbs from the Underground"},	// #112
	{"Monica","South End","Completed Greenling Eye Collection"},	// #113
	{"Oscar","Temple Stree","Templar Heater from the Forgotten Canyon"},	// #114
	{"Castor","Marble Lane","The Traveller's Guide (Archives)"},	// #115
	{"Grover","Marble Lane","Sapphire Golden Helmet from the Jagged Pass"},	// #116
	{"Regal","Winding Vall","The blade from the golems"},	// #117
	{"Shera","Bulwark Aven","Fire Egg from the Gargoyle Nest"},	// #118
	{"Tacticia","West Gate","Shiva's staff (Black Stronghold)"},	// #119
	{"Danica","Warlock Way","Completed Sogling Eye Collection"},	// #120
	{"Blanche","Turtle Road","Ice Egg from the Ice Gargoyle Nest"},	// #121
	{"Aster","Aston Farms","Lion's Paws from the Ice Gargoyle Nest"},	// #122
	{"Ludolf","Aston Farms","The cult leader's dagger (Cathedral)"},	// #123
	{"Flanders","Aston Farms","Family heirloom from the striders"},	// #124
	{"Topham","Temple Stree","Sturdy shield from the Thug's Camp"},	// #125
	{"Navarre","Settlement","The source of Venominous's poison"},	// #126
	{"Tsulu","Settlement","Regal's sword"},	// #127
	{"Shafira","Settlement","Shadefang's claws (Emerald Cave)"},	// #128
	{"Dracus","Settlement","The Lizard Emperor's helmet"},	// #129
	{"Rassa","Settlement","Onyx Egg from the Onyx Gargoyle Nest"},	// #130
	{"Makira","Settlement","The sword at the Volcano's summit"},	// #131
	{"Vora","Settlement","The Necronomicon from the Demilich (under the Abandoned Archives)"},	// #132
	{"Oswald","Aston Farms","Water from the old well cistern"},	// #133
	{"Maude","Aston Farms","Emerald chalice from the Buried Brush"},	// #134
	{"Brenna","Victory Road","Khopesh from the marauders (Empty Outset)"},	// #135
	{"Wicker","Warlock Way","Proof of the noises from Merlin's shop"},	// #136
	{"Jasper","Ravaged Prai","His antique amulet from the smugglers"},	// #137
	{"Soyala","Last Avenue","Shining shield from the Cold Cavern"},	// #138
	{"Runa","Last Avenue","A ninja book"},	// #139
	{"Zephan","Last Avenue","The ninja lord's dagger"},	// #140
	{"Rikus","Victory Road","The necromancer's dagger (Ziggurat, Basalt Desert)"},	// #141
	{"Charlott","Warlock Way","The witch's memoire (Widower)"},	// #142
	{"Marco","Warlock Way","Blue Beard's sword"},	// #143
	{"Ratling","Underground",""},	// #144
	{"WesternW","West Barrack","Proof of Malte's rescue (Black Stronghold)"},	// #145
	{"EasternW","East Barrack","Sapphire Chalice from the snow gargoyle (Sadem Ridge)"},	// #146
	{"Superint","South Aston","Ruby Chalice from the thugs"},	// #147
	{"Diplomat","East Gate","The Sign of Skua from the Lizard Temple"},	// #148
	{"Vincent","Turtle Road","Silver dagger from the dimling queen (Dimling's Den)"},	// #149
	{"Jabilo","Warlock Way","The thaumaturge's staff (Violet Bog hut)"},	// #150
	{"Caine","Warlock Way","The vileling queen's scythe (Violet Thicket)"},	// #151
	{"Trafalga","Warlock Way","Cap'n Kuro's claws (pirates on the southern shore)"},	// #152
	{"Solaire","Warlock Way","Proof of the sun-worshipping lizards (Untainted Isle)"},	// #153
	{"Marshall","Warlock Way","The Barnacle King's shield (Aqueduct)"},	// #154
	{"Damor","Damor's Magi",""},	// #155
	{"Brye","Warlock Way","The legendary shield from the Temple in the Sky"},	// #156
	{"Hamako","Titan Street","The Seagrel King's axe (deep in the Pentagram Quest)"},	// #157
	{"Ichi","Titan Street","Gungnir from the Edge of the World king"},	// #158
	{"Calliope","Turtle Road","The emerald sword from the Emerald Catacomb"},	// #160
	{"Kid","Warlock Way","The dead pirate lord's flag (Coastal Cave)"},	// #161
	{"Luna","Warlock Way","Proof of the moon-worshipping lizards (Untainted Isle)"},	// #162
	{"Marle","Turtle Road","The legendary shield from the Desolate Peak"},	// #163
};

// the quest_challenge row for this quest, -1 none
static int quest_challenge_nr(const struct quest_row *q)
{
	int a;

	for (a=0; a<(int)(sizeof(quest_challenge)/sizeof(quest_challenge[0])); a++)
		if (!strcmp(q->who,quest_challenge[a][0]) && !strcmp(q->where,quest_challenge[a][1])) return a;
	return -1;
}

static void quest_keep_again(void)
{
	int a,n;

	for (n=0; n<quest_n; n++) {
		if (!quest[n].done) continue;
		for (a=0; a<(int)(sizeof(quest_again)/sizeof(quest_again[0])); a++) {
			if (strcmp(quest[n].who,quest_again[a][0]) || strcmp(quest[n].where,quest_again[a][1])) continue;
			quest[n].done=0;
			quest[n].font=6;
		}
	}
}

static void quest_done(int state)
{
	if (state==2 || (state==3 && quest_phase==1)) {	// the quests were read even if the rest wasn't
		memcpy(quest,quest_new,sizeof(quest[0])*quest_new_n);
		quest_n=quest_new_n;
		quest_keep_again();
		if (quest_phase==1) qx=qx_new;
		state=2;
	}
	quest_state=state;
	quest_in=0;
	quest_wait=0;
	quest_phase=0;
	cont_font=-1;
	chal_in=0;
	quest_seq++;
}

static void qx_copy(char *dst,int size,const char *text)
{
	int n;

	while (*text==' ') text++;
	for (n=0; n<size-1 && text[n]; n++) dst[n]=text[n];
	while (n>0 && (dst[n-1]==' ' || dst[n-1]=='\n')) n--;
	dst[n]=0;
}

// a line of the /contract or /challenges reply; -1 not ours
static int quest_extra_log(const char *text,int font)
{
	int a,b;

	if (!strncmp(text,"CONTRACT: ",10)) {
		qx_new.contract=1;
		qx_new.tier=font==2 ? 1 : font==3 ? 2 : font==0 ? 3 : 0;
		qx_copy(qx_new.mission,sizeof(qx_new.mission),text+10);
		cont_font=font;
		return 1;
	}
	if (sscanf(text,"Progress: %d out of %d.",&a,&b)==2 && cont_font>=0) {
		qx_new.prog=a; qx_new.goal=b;
		cont_font=-1;
		return 1;
	}
	if (!strncmp(text,"Now listing seasonal challenges",31)) {
		qx_new.seasonal=1;
		cont_font=-1;
		chal_in=1;
		return 1;
	}
	if (!strncmp(text,"Unknown command #ch",19)) {	// not a seasonal character
		qx_new.seasonal=0;
		quest_done(2);
		return 1;
	}
	if (!strcmp(text," ") || !text[0]) {
		if (chal_in && qx_new.nchal>0) quest_done(2);
		return 1;	// the replies' spacing (and the quest list's last one)
	}
	if (chal_in && (!strncmp(text,"[X] ",4) || !strncmp(text,"[ ] ",4))) {
		if (qx_new.nchal<QX_CHAL) {
			qx_copy(qx_new.chal[qx_new.nchal],sizeof(qx_new.chal[0]),text+4);
			qx_new.chal_done[qx_new.nchal]=text[1]=='X';
			qx_new.nchal++;
		}
		return 1;
	}
	if (cont_font>=0 && font==cont_font) {
		if (!strcmp(text,"Modifiers:") || !strncmp(text,"It has no other details",23)) return 1;
		if (text[0]==' ' && qx_new.nmod<QX_MODS) {
			qx_copy(qx_new.mod[qx_new.nmod],sizeof(qx_new.mod[0]),text);
			qx_new.nmod++;
			return 1;
		}
	}
	return -1;	// chat in between
}

// copies text[from..from+len) without the padding
static void quest_field(char *dst,int size,const char *text,int from,int len)
{
	int n,e;

	while (len>0 && text[from]==' ') { from++; len--; }
	for (e=len; e>0 && (text[from+e-1]==' ' || !text[from+e-1]); e--) ;
	for (n=0; n<e && n<size-1 && text[from+n]; n++) dst[n]=text[from+n];
	dst[n]=0;
}

// one row of the listing: rank (5) who (8) where (12) reward (8) exp (6), two spaces apart
static int quest_parse(const char *text,int font,struct quest_row *q)
{
	int len=strlen(text),n;

	if (len<41 || len>48) return 0;
	if (text[5]!=' ' || text[6]!=' ' || text[15]!=' ' || text[16]!=' ' || text[29]!=' ' || text[30]!=' ' || text[39]!=' ' || text[40]!=' ') return 0;
	for (n=41; n<len; n++) if (text[n]!=' ' && (text[n]<'0' || text[n]>'9')) return 0;
	quest_field(q->rank,sizeof(q->rank),text,0,5);
	quest_field(q->who,sizeof(q->who),text,7,8);
	quest_field(q->where,sizeof(q->where),text,17,12);
	quest_field(q->reward,sizeof(q->reward),text,31,8);
	q->exp=atoi(text+41);
	q->font=font;
	q->done=font==3;
	return 1;
}

// returns -1 for a line that isn't ours, else what mobile_log_hook returns
static int quest_log(const char *text,int font)
{
	int a,b;

	if (quest_tail && (!strcmp(text," ") || !text[0])) { quest_tail=0; return 1; }
	if (quest_state!=1) return -1;
	if (quest_wait) return -1;	// nothing asked for yet
	if (time(NULL)-quest_asked>10) { quest_done(3); return -1; }
	// the server turned the request down (too many commands): the same again, a little later
	if (!quest_in && quiet_last==1 && !strncmp(text,"Oops, you're a bit too fast",27)) {
		if (quest_phase==1) quest_ask_extra_in(QUEST_RETRY);
		else quest_ask_in(quest_page,QUEST_RETRY);
		return 1;
	}
	if (quest_phase==1) return quest_extra_log(text,font);

	if (sscanf(text,"Now listing available quests (PAGE %d)",&a)==1) {
		if (a!=quest_page) return -1;
		quest_in=1;
		return 1;
	}
	if (!quest_in) return -1;
	if (!strcmp(text," ") || !text[0]) return 1;
	if (sscanf(text,"Showing page %d of %d.",&a,&b)==2) {
		quest_tail=1;
		if (quest_first) {	// the first read: show what's in so far (quest_done gives the whole list)
			memcpy(quest,quest_new,sizeof(quest[0])*quest_new_n);
			quest_n=quest_new_n;
			quest_keep_again();
			quest_seq++;
		}
		if ((a<b || quest_rows>=16) && a<QUEST_PAGES) quest_ask(a+1);
		else quest_ask_extra();
		return 1;
	}
	if (quest_new_n<QUEST_MAX && quest_parse(text,font,&quest_new[quest_new_n])) {
		quest_new_n++;
		quest_rows++;
		return 1;
	}
	return -1;	// chat in between
}

/* ------------------------------------------------------------ poles and shrines
 * The Poles and Shrines tabs, read quietly as the quest list is:
 *   /allpoles <page> (svr_do.c do_showpoles): "Now listing poles (PAGE n):" " ", then a row per pole
 *     "%-23.23s  %6d" (area, exp; font 3 and exp 0 once reached, else 1), and for a rebirth character
 *     its rebirth poles "%-23.23s" (font 6 reached, 9 not), " " "Showing page n of m. #poles <x> to swap." " "
 *   /shrine <page> (do_showkwai, Seyan'du only, else "Unknown command #shrine"): "Now listing Shrines
 *     of Kwai (PAGE n):" " ", the names of those not reached yet, " " "Showing page n of m. #shrine <x> to swap."
 * The shrines are always the same 32 (shrine_name, the server's order); /shrine says which are left.
 */
#define POLE_MAX	256
#define POLE_PAGES	16	// do_showpoles takes pages up to 16, though it says "of 12" at most
struct pole_row { char area[32]; int exp,reached,rb; };
// areas the listing's 23 columns cut short, put back
static const char *pole_long[][2]={
	{"Black Stronghold Baseme","Black Stronghold Basement"},{"Lab VII, Light/Dark Gor","Lab VII, Light/Dark Gorge"},
	{"Lab VIII, Underwater Go","Lab VIII, Underwater Gorge"},{"Lab XV, Vantablack Gorg","Lab XV, Vantablack Gorge"},
	{"Lab XVII, Gargoyle's Go","Lab XVII, Gargoyle's Gorge"},{"Lab XVIII, Commandment","Lab XVIII, Commandment Gorge"},
	{"",""}
};
static struct pole_row pole[POLE_MAX],pole_new[POLE_MAX];
static int pole_n=0,pole_new_n=0;
static const char *shrine_name[]={
	"Cursed Tomb","Magic Maze","Novice Pentagram Quest","Lab I, Grolm Gorge","Earth Pentagram Quest",
	"Lab II, Lizard Gorge","Lab III, Undead Gorge","Underground I","Lab IV, Caster Gorge","Lab V, Knight Gorge",
	"Stronghold, North","Lab VI, Desert Gorge","Lab VII, Light/Dark Gorge","Damor's Magic Shop","Winding Valley",
	"Lab VIII, Underwater Gorge","Lab IX, Riddle Gorge","Underground II","Lab X, Forest Gorge","Lab XI, Seasons Gorge",
	"Gargoyle Nest","Lab XII, Ascent Gorge","Black Stronghold","Northern Mountains","Empty Outset",
	"Stronghold, South","Underground III","The Emerald Cavern","Ice Gargoyle Nest","Jungle Pentagram Quest",
	"Cold Cavern","Onyx Gargoyle Nest",NULL
};
#define SHRINE_MAX	32
static char shrine_left[SHRINE_MAX],shrine_left_new[SHRINE_MAX];	// listed by /shrine: not reached yet
static int shrine_seyan=-1,shrine_seyan_new;	// -1 unknown, 0 not a Seyan'du (no /shrine), 1 read
static int pole_state=0;	// 0 never asked, 1 reading, 2 read, 3 no reply
static int pole_seq=0;		// counts finished reads (the app fetches ui_poles() when it changes)
static int pole_phase=0;	// 0 the /allpoles pages, 1 the /shrine pages
static int pole_page=0,pole_in=0,pole_rows=0;	// pole_rows: rows on the page being read
static int pole_tail=0;		// the last reply's closing " " is still to come
static time_t pole_asked=0;
// The server takes about one command a second (svr_do.c do_say: each adds CNTSAY, a second's ticks, to a
// count that runs down a tick at a time; over MAXSAY, seven seconds' worth, "Oops, you're a bit too fast
// for me!" and the command is dropped). So the pages are asked for POLE_GAP apart (pole_tick), and a
// page the server turned down is asked for again POLE_RETRY later.
#define POLE_GAP	1200
#define POLE_RETRY	3000
#define POLE_GAP_SLOW	2000	// the quiet read at login (A_POLES a=2), and how long after entering it starts
#define POLE_SLOW_START	5000
static unsigned int pole_gap=POLE_GAP;
// Auto recording: "You found a new exploration point!" (use_driver.c explorer_point), "... new rebirth
// exploration point!", "You found a new shrine of Kwai!" (use_seyan_shrine): each find is queued with where
// you stood, and the list read again. A read is told against the last one (the "before", per character):
// a kind (poles, shrines) with one find waiting and one spot newly reached records that spot where you
// stood (pole_rec; ui_poles "rec", the apps' notePoleRead). A read a find came in the middle of isn't
// used, as it may already show the spot: the list is read again. A find its read doesn't show yet (the
// shrine pages went unanswered, say) waits for up to FIND_TRIES reads; several finds or spots of a kind
// at once can't be told apart, and record nothing.
#define FIND_MAX	8
#define FIND_TRIES	3
struct pole_find { int id,shrine,x,y,tries; };
static struct pole_find finds[FIND_MAX];	// waiting to be told, oldest first
static int find_n=0,find_id=0;
static int pole_read_find=0;	// the last find the read under way covers
static int pole_again=0;	// a find came while reading: that read isn't used, the list is read again
static int pole_shrine_tries=0;	// the shrine page asked again after no reply
// the last read used: the "before" finds are told from
static char base_name[40];
static int base_ok=0,base_shrines=0;	// base_shrines: the shrines were read in it (a Seyan'du's)
static struct pole_row base_pole[POLE_MAX];
static int base_pole_n=0;
static char base_shrine_left[SHRINE_MAX];
// what the last read recorded (ui_poles "rec")
struct pole_rec { int id,shrine,idx,x,y; };
static struct pole_rec pole_rec[FIND_MAX];
static int pole_rec_n=0;
static int pole_wait=0;		// a page is waiting its turn (pole_tick sends it)
static unsigned int pole_due=0;	// when it may go (GetTickCount); the last quiet command: quiet_said

static void pole_ask_in(int phase,int page,unsigned int delay)
{
	unsigned int now=GetTickCount();

	pole_phase=phase;
	pole_page=page;
	pole_in=0;
	pole_rows=0;
	pole_wait=1;
	pole_due=now+delay;
	if (quiet_said && (int)(quiet_said+pole_gap-pole_due)>0) pole_due=quiet_said+pole_gap;
	pole_asked=time(NULL);
}

static void pole_ask(int phase,int page) { pole_ask_in(phase,page,0); }

static void pole_done(int state);

// a page went unanswered: a shrine page is asked again (twice), else the read ends
static void pole_timeout(void)
{
	if (pole_phase==1 && pole_shrine_tries<2) {
		pole_shrine_tries++;
		pole_ask_in(1,pole_page,POLE_RETRY);
		return;
	}
	pole_done(3);
}

// from mobile_ui_tick(): sends the page waiting its turn
static void pole_tick(void)
{
	static char buf[32];
	unsigned int now;

	if (pole_state!=1) return;
	if (!pole_wait) {	// waiting for a reply: no answer at all ends the read
		if (time(NULL)-pole_asked>10) pole_timeout();
		return;
	}
	now=GetTickCount();
	if ((int)(now-pole_due)<0) return;
	pole_wait=0;
	quiet_sent(now,1,2);
	pole_asked=time(NULL);	// the reply's 10 seconds start now
	memset(buf,0,sizeof(buf));
	if (pole_page>1) sprintf(buf,pole_phase ? "/shrine %d" : "/allpoles %d",pole_page);
	else strcpy(buf,pole_phase ? "/shrine" : "/allpoles");
	say(buf);
}

// a read from the start (slow: the quiet one at login)
static void pole_start(int slow)
{
	pole_new_n=0;
	memset(shrine_left_new,0,sizeof(shrine_left_new));
	shrine_seyan_new=-1;
	pole_state=1;
	pole_read_find=find_id;
	pole_again=0;
	pole_shrine_tries=0;
	pole_gap=slow ? POLE_GAP_SLOW : POLE_GAP;
	pole_ask_in(0,1,slow ? POLE_SLOW_START : 0);
}

// the Poles or Shrines tab opened (force 0: not if read in the last minute), Refresh (1), or the app's
// quiet read at login (2: slowly, the "before" its finds are told from)
static void poles_request(int force)
{
	if (pole_state==1 && time(NULL)-pole_asked<10) return;
	if (!force && pole_state==2 && time(NULL)-pole_asked<60) return;
	if (force==2) base_ok=0;	// a new login: its first read is the "before"
	pole_start(force==2);
}

// a find's message: queue it with where you stand, and read the list again (the read under way, if any,
// is dropped when it ends: it may already show the spot, so it can't be the "before")
static void pole_found(int shrine)
{
	int c=screen_renderdist/2;
	struct pole_find *f;

	if (!map) return;
	if (find_n==FIND_MAX) { memmove(finds,finds+1,sizeof(finds[0])*(FIND_MAX-1)); find_n--; }
	f=&finds[find_n++];
	f->id=++find_id;
	f->shrine=shrine;
	f->x=map[c+c*screen_renderdist].x;
	f->y=map[c+c*screen_renderdist].y;
	f->tries=0;
	if (pole_state==1) pole_again=1;
	else pole_start(0);
}

// which of its area's poles row i is (1, 2...), as the apps number them (Spot.nth)
static int pole_nth(struct pole_row *rows,int i)
{
	int n,c=1;

	for (n=0; n<i; n++) if (rows[n].rb==rows[i].rb && !strcmp(rows[n].area,rows[i].area)) c++;
	return c;
}

// was the pole that's row i now reached in the "before"
static int pole_was_reached(int i)
{
	int n,nth=pole_nth(pole,i);

	for (n=0; n<base_pole_n; n++)
		if (base_pole[n].rb==pole[i].rb && !strcmp(base_pole[n].area,pole[i].area) && pole_nth(base_pole,n)==nth)
			return base_pole[n].reached;
	return 0;
}

static void find_drop(int i)
{
	memmove(finds+i,finds+i+1,sizeof(finds[0])*(find_n-i-1));
	find_n--;
}

// a read used (shrines: its shrine pages answered): the finds it covers told against the "before", and it
// becomes the new "before"
static void pole_tell(int shrines)
{
	int k,n,fresh,idx,waiting,fi,same,told;

	pole_rec_n=0;
	same=base_ok && !strcmp(base_name,pl.name);
	for (k=0; k<2; k++) {
		waiting=0; fi=-1;
		for (n=0; n<find_n; n++) if (finds[n].shrine==k && finds[n].id<=pole_read_find) { waiting++; fi=n; }
		if (!waiting) continue;
		// shrines: this read's and the "before"'s both read, and a Seyan'du's
		told=same && (!k || (shrines && shrine_seyan==1 && base_shrines));
		fresh=0; idx=-1;
		if (told && !k) { for (n=0; n<pole_n; n++) if (pole[n].reached && !pole_was_reached(n)) { fresh++; idx=n; } }
		else if (told) { for (n=0; shrine_name[n]; n++) if (!shrine_left[n] && base_shrine_left[n]) { fresh++; idx=n; } }
		if (!same) {	// no "before" (the first read since login): these can't be told
			for (n=find_n-1; n>=0; n--) if (finds[n].shrine==k && finds[n].id<=pole_read_find) find_drop(n);
		} else if (told && fresh==1 && waiting==1) {
			pole_rec[pole_rec_n].id=finds[fi].id;
			pole_rec[pole_rec_n].shrine=k;
			pole_rec[pole_rec_n].idx=idx;
			pole_rec[pole_rec_n].x=finds[fi].x;
			pole_rec[pole_rec_n].y=finds[fi].y;
			pole_rec_n++;
			find_drop(fi);
		} else if (!told || !fresh) {	// not shown yet: the next read, up to FIND_TRIES
			for (n=find_n-1; n>=0; n--) if (finds[n].shrine==k && finds[n].id<=pole_read_find && ++finds[n].tries>=FIND_TRIES) find_drop(n);
		} else {	// several: which is where can't be told
			for (n=find_n-1; n>=0; n--) if (finds[n].shrine==k && finds[n].id<=pole_read_find) find_drop(n);
		}
	}
	// the new "before" (a read without its shrines keeps the last shrines)
	strncpy(base_name,pl.name,sizeof(base_name)-1);
	base_name[sizeof(base_name)-1]=0;
	memcpy(base_pole,pole,sizeof(pole[0])*pole_n);
	base_pole_n=pole_n;
	if (shrines) {
		memcpy(base_shrine_left,shrine_left,sizeof(base_shrine_left));
		base_shrines=(shrine_seyan==1);
	} else if (!same) base_shrines=0;
	base_ok=1;
}

static void pole_done(int state)
{
	int n,phase=pole_phase;

	pole_in=0;
	pole_phase=0;
	pole_wait=0;
	pole_gap=POLE_GAP;
	if (pole_again) {	// a find came in the middle: not used (see pole_found), read again
		pole_tail=(state==2);
		pole_start(0);
		return;
	}
	pole_rec_n=0;
	if (state==2 || (state==3 && phase==1)) {	// the poles were read even if the shrines weren't
		int shrines=(state==2);
		memcpy(pole,pole_new,sizeof(pole[0])*pole_new_n);
		pole_n=pole_new_n;
		if (shrines) {
			memcpy(shrine_left,shrine_left_new,sizeof(shrine_left));
			shrine_seyan=shrine_seyan_new;
		}
		state=2;
		pole_tell(shrines);
	} else {	// no list: the finds it covers wait for the next read, up to FIND_TRIES
		for (n=find_n-1; n>=0; n--) if (finds[n].id<=pole_read_find && ++finds[n].tries>=FIND_TRIES) find_drop(n);
	}
	pole_tail=(state==2);
	pole_state=state;
	pole_seq++;
	// finds still waiting: read again
	for (n=0; n<find_n; n++) if (finds[n].id<=pole_read_find) break;
	if (n<find_n) pole_start(0);
}

// a row of /allpoles: "%-23.23s  %6d", or a rebirth pole's "%-23.23s"
static int pole_parse(const char *text,int font,struct pole_row *p)
{
	int len=strlen(text),n;

	if (len==31 && text[23]==' ' && text[24]==' ' && (font==1 || font==3)) {
		for (n=25; n<31; n++) if (text[n]!=' ' && (text[n]<'0' || text[n]>'9')) return 0;
		if (text[30]<'0' || text[30]>'9') return 0;
		p->exp=atoi(text+25);
		p->reached=(font==3);
		p->rb=0;
	} else if (len==23 && (font==6 || font==9)) {
		p->exp=0;
		p->reached=(font==6);
		p->rb=1;
	} else return 0;
	quest_field(p->area,sizeof(p->area),text,0,23);
	for (n=0; pole_long[n][0][0]; n++) if (!strcmp(p->area,pole_long[n][0])) { strcpy(p->area,pole_long[n][1]); break; }
	return p->area[0]!=0;
}

// returns -1 for a line that isn't ours, else what mobile_log_hook returns
static int pole_log(const char *text,int font)
{
	int a,b,n;

	if (!strcmp(text,"You found a new exploration point!") || !strcmp(text,"You found a new rebirth exploration point!")) { pole_found(0); return -1; }
	if (!strcmp(text,"You found a new shrine of Kwai!")) { pole_found(1); return -1; }
	if (pole_tail && (!strcmp(text," ") || !text[0])) { pole_tail=0; return 1; }
	if (pole_state!=1) return -1;
	if (!strcmp(text," ") || !text[0]) return 1;	// the replies' spacing (a page's last one comes after the next is asked for)
	if (pole_wait) return -1;	// nothing asked for yet
	if (time(NULL)-pole_asked>10) { pole_timeout(); return -1; }

	// the server turned the page down (too many commands): the same page again, a little later
	if (!pole_in && quiet_last==2 && !strncmp(text,"Oops, you're a bit too fast",27)) {
		pole_ask_in(pole_phase,pole_page,POLE_RETRY);
		return 1;
	}

	if (pole_phase==1 && !strncmp(text,"Unknown command #shrine",23)) {	// not a Seyan'du
		shrine_seyan_new=0;
		pole_done(2);
		return 1;
	}
	if (sscanf(text,pole_phase ? "Now listing Shrines of Kwai (PAGE %d)" : "Now listing poles (PAGE %d)",&a)==1) {
		if (a!=pole_page) return -1;
		pole_in=1;
		if (pole_phase) shrine_seyan_new=1;
		return 1;
	}
	if (!pole_in) return -1;
	if (sscanf(text,"Showing page %d of %d.",&a,&b)==2) {
		if (!pole_phase) {
			// "of 12" at most, so a full page may have more after it (a rebirth character's)
			if ((a<b || pole_rows==16) && a<POLE_PAGES) pole_ask(0,a+1);
			else pole_ask(1,1);
		} else {
			if (a<b && a<2) pole_ask(1,a+1);
			else pole_done(2);
		}
		return 1;
	}
	if (pole_phase) {	// a shrine not reached yet
		for (n=0; shrine_name[n]; n++) if (!strcmp(text,shrine_name[n])) { shrine_left_new[n]=1; return 1; }
		return -1;
	}
	if (pole_new_n<POLE_MAX && pole_parse(text,font,&pole_new[pole_new_n])) {
		pole_new_n++;
		pole_rows++;
		return 1;
	}
	return -1;	// chat in between
}

// {"st":state,"seq":n,"poles":[["area",exp,reached 0/1,rebirth 0/1],...],
//  "seyan":-1 unknown / 0 not a Seyan'du / 1,"shrines":[["name",reached 0/1],...],
//  "rec":[[find id,shrine 0/1,index into poles / shrines,x,y],...]: what this read recorded (auto recording:
//  where you stood at each find, pole_tell)}
// The poles are in the server's order (by exp); reached ones show exp 0.
EMSCRIPTEN_KEEPALIVE const char *ui_poles(void)
{
	int n;

	begin();
	put("{\"st\":%d,\"seq\":%d,\"poles\":[",pole_state,pole_seq);
	for (n=0; n<pole_n; n++) {
		put("%s[",n?",":"");
		put_str(pole[n].area);
		put(",%d,%d,%d]",pole[n].exp,pole[n].reached,pole[n].rb);
	}
	put("],\"seyan\":%d,\"shrines\":[",shrine_seyan);
	for (n=0; shrine_name[n]; n++) {
		put("%s[",n?",":"");
		put_str(shrine_name[n]);
		put(",%d]",shrine_seyan==1 && !shrine_left[n]);
	}
	put("],\"rec\":[");
	for (n=0; n<pole_rec_n; n++)
		put("%s[%d,%d,%d,%d,%d]",n?",":"",pole_rec[n].id,pole_rec[n].shrine,pole_rec[n].idx,pole_rec[n].x,pole_rec[n].y);
	put("]}");
	return out;
}

// the list: {"st":state,"seq":n,"me":your rank,"list":[[rank nr,"rank","badge sprite","who","where","reward",exp,font,done,
//   seasonal,"bring"],...] (seasonal 1: a seasonal character's quest that "Clear all available Quests" counts;
//   bring: what its giver asks for, "" not known; both quest_challenge),
//   "contract":null or {"mission":"...","tier":0-3,"prog":n,"goal":n,"mods":["...",...]},
//   "chal":null (not seasonal, or unknown) or [["name",done 0/1],...]}
EMSCRIPTEN_KEEPALIVE const char *ui_quests(void)
{
	int n,r,c;

	begin();
	put("{\"st\":%d,\"seq\":%d,\"me\":%d,\"list\":[",quest_state,quest_seq,points2rank(pl.points_tot));
	for (n=0; n<quest_n; n++) {
		for (r=0; who_rank_abbr[r] && strcmp(who_rank_abbr[r],quest[n].rank); r++) ;
		if (!who_rank_abbr[r]) r=-1;
		put("%s[%d,",n?",":"",r);
		put_str(r>=0 ? eng_rank_name(rank2points(r)) : quest[n].rank);
		put(",%d,",r>=0 ? eng_rank_sprite(rank2points(r)) : 0);
		put_str(quest[n].who); put(",");
		put_str(quest[n].where); put(",");
		put_str(quest[n].reward);
		c=quest_challenge_nr(&quest[n]);
		put(",%d,%d,%d,%d,",quest[n].exp,quest[n].font,quest[n].done,qx.seasonal==1 && c>=0);
		put_str(c>=0 ? quest_challenge[c][2] : "");
		put("]");
	}
	put("],\"contract\":");
	if (qx.contract) {
		put("{\"mission\":"); put_str(qx.mission);
		put(",\"tier\":%d,\"prog\":%d,\"goal\":%d,\"mods\":[",qx.tier,qx.prog,qx.goal);
		for (n=0; n<qx.nmod; n++) { if (n) put(","); put_str(qx.mod[n]); }
		put("]}");
	} else put("null");
	put(",\"chal\":");
	if (qx.seasonal==1) {
		put("[");
		for (n=0; n<qx.nchal; n++) { put("%s[",n?",":""); put_str(qx.chal[n]); put(",%d]",qx.chal_done[n]); }
		put("]");
	} else put("null");
	put("}");
	return out;
}

// Where you stand, and the character you have selected when it's in sight, for the apps'
// quest location log (the Quests tab's Record buttons):
//   {"x":X,"y":Y,"t":"<selected character>","tx":X,"ty":Y}   ("t" "" and no tx/ty: none in sight)
//   {} when not in the game
EMSCRIPTEN_KEEPALIVE const char *ui_where(void)
{
	int c=screen_renderdist/2,n,size=screen_renderdist*screen_renderdist;

	begin();
	if (!map || !pl.name[0]) { put("{}"); return out; }
	put("{\"x\":%d,\"y\":%d,\"t\":",map[c+c*screen_renderdist].x,map[c+c*screen_renderdist].y);
	for (n=0; selected_char && n<size; n++) if (map[n].ch_nr==selected_char) break;
	if (selected_char && n<size) {
		put_str(real_name(selected_char,map[n].ch_id));
		put(",\"tx\":%d,\"ty\":%d}",map[n].x,map[n].y);
	} else put("\"\"}");
	return out;
}

// The quest guide's arrow (the Quests tab's Track): from you to world tile x,y.
//   {"d":tiles,"a":degrees}   d: steps away (diagonal steps count one), a: the way to go on the
//   screen, clockwise from straight up (the map draws tile x,y at ((x+y)*16, (x-y)*8): engine.c)
//   {} when not in the game
// The apps ask this all the while they track something, so it also puts the arrow over your head
// (engine.c guide_arrow_draw, through mobile_guide) until they stop asking.
static int guide_x,guide_y;
static unsigned int guide_at=0;	// when last asked (0 never)

static int guide_calc(int x,int y,int *d,double *a)
{
	int c=screen_renderdist/2,dx,dy;
	double sx,sy;

	if (!map || !pl.name[0]) return 0;
	dx=x-map[c+c*screen_renderdist].x;
	dy=y-map[c+c*screen_renderdist].y;
	sx=(dx+dy)*16.0; sy=(dx-dy)*8.0;
	*a=(dx || dy) ? atan2(sx,-sy)*(180.0/3.14159265358979) : 0;
	if (*a<0) *a+=360;
	*d=max(abs(dx),abs(dy));
	return 1;
}

EMSCRIPTEN_KEEPALIVE const char *ui_guide(int x,int y)
{
	int d;
	double a;

	begin();
	if (!guide_calc(x,y,&d,&a)) { put("{}"); return out; }
	guide_x=x; guide_y=y; guide_at=GetTickCount()|1;
	put("{\"d\":%d,\"a\":%d}",d,(int)(a+0.5)%360);
	return out;
}

// engine.c: the arrow over your head, while something is tracked (asked for in the last second) and
// you're not on it. 1 and the way to go in degrees (as ui_guide's a), or 0.
int mobile_guide(double *angle)
{
	int d;

	if (!guide_at || GetTickCount()-guide_at>1000) return 0;
	if (!guide_calc(guide_x,guide_y,&d,angle) || !d) return 0;
	return 1;
}

// tlog() (engine.c) hands every log line here first; 1 = don't show it
void eng_xp_pop(int amount);

static int starts(const char *text,const char *with) { return strncmp(text,with,strlen(with))==0; }
static int ends(const char *text,const char *with)
{
	int a=strlen(text),b=strlen(with);
	return a>=b && strcmp(text+a-b,with)==0;
}

// Is this server message a notice about you (an item you got, a spell on you,
// exhaustion, lost focus, ...) rather than chat or a listing? Notices are the
// short red / yellow / green / orange lines that talk to you ("You ...", "Your ...") or
// say someone cast something on you, or that a spell on you is running out. Speech, listings ("...:") and the look /
// help colours (blue, purple and the rest) stay in the chat.
// What the caster is told when a spell lands (the "other" texts of splog[] in
// Server/skill_driver.c): "Bob is now protected.", "Bob's Magic Shield activated."
static const char *spell_landed[]={
	" was crushed."," was scorched."," had their focus improved."," had their focus reduced.",
	"'s Zephyr activated."," was doused.","'s Magic Shield activated.","'s Magic Shell activated.",
	" becomes lethargic."," rose their guard."," is now protected.","'s weapon is now stronger.",
	" was slowed."," was cursed."," was blessed."," starts a pact."," was granted starlight.",
	" was immunized."," was healed."," starts regenerating."," was envenomed."," was rallied.",
	" was inoculated."," was granted a phalanx."," was aggravated."," was weakened."," was poisoned.",
	" began pulsing with energy."," has been hasted."," was taunted."," was obliterated."," was slammed.",
	NULL
};

static int is_notice(const char *text,int font)
{
	int len=strlen(text),n;

	if (len<80 && !strchr(text,'"')) {
		// a spell on you that doesn't say "You": "Magic Shield active!", "Zephyr active!"
		if (ends(text," active!")) return 1;
		for (n=0; spell_landed[n]; n++) if (ends(text,spell_landed[n])) return 1;
	}

	// a spell on you is ending (svr_do.c, helper.c): "<spell> is about to run out." (orange), "<spell> ran out."
	if (len<80 && !strchr(text,'"') && (ends(text," is about to run out.") || ends(text," ran out."))) return 1;

	if ((font<0 || font>2) && font!=5) return 0;	// red, yellow, green; orange ("Your spell was suppressed...")
	if (len<4 || len>160) return 0;
	if (strstr(text,": \"") || text[len-1]==':') return 0;	// someone talking; a list follows
	if (starts(text,"You tell") || starts(text,"You say") || starts(text,"You shout")) return 0;

	if (starts(text,"You ") || starts(text,"Your ") || starts(text,"You'")) return 1;
	if (strstr(text," cast ") && strstr(text," on you")) return 1;	// "Bob cast protect on you."
	if (strstr(text," neutralized the ")) return 1;
	return 0;
}

static void macro_lost_focus(void);

// /fightback and /spellignore (the menu's toggles): the server keeps them with the
// character but never sends them, so they're read from its replies; -1 not known yet
static int fightback=-1,spellignore=-1;
static char fight_who[sizeof(pl.name)];	// whose they are: forgotten for another character

// So the buttons show them from the start, on login each is sent twice, quietly: the first
// turns it the other way, the second back, and the replies (hidden) say how it is.
#define FP_DELAY	2500	// after the name comes, for the login to settle (ms)
#define FP_HIDE		15000	// replies still hidden this long after the last went (ms)
static int fp_state=0;		// 0 done, 1 /fightback twice next, 2 /spellignore twice next, 3 sent
static int fp_hide=0;		// replies still to hide
static unsigned int fp_t=0;	// when the next may go (1, 2) or the last went (3) (GetTickCount)

static void fight_check(void)
{
	if (strncmp(fight_who,pl.name,sizeof(fight_who))) {
		memcpy(fight_who,pl.name,sizeof(fight_who));
		fightback=spellignore=-1;
		fp_hide=0;
		fp_state=pl.name[0] ? 1 : 0;
		fp_t=GetTickCount()+FP_DELAY;
	}
}

// from mobile_ui_tick(): the login read, as quiet_ready allows (two commands a time)
static void fight_tick(void)
{
	static char buf[32];
	unsigned int now;
	int i;

	fight_check();
	if (!fp_state) return;
	now=GetTickCount();
	if (fp_state==3) {
		if ((int)(now-fp_t)>FP_HIDE) fp_state=fp_hide=0;	// a reply that never came: stop hiding
		return;
	}
	if (!pl.name[0] || so_net_state || (int)(now-fp_t)<0 || !quiet_ready(now,2)) return;
	for (i=0; i<2; i++) {
		memset(buf,0,sizeof(buf));
		strcpy(buf,fp_state==1 ? "/fightback" : "/spellignore");
		say(buf);
	}
	quiet_sent(now,2,3);
	fp_hide+=2;
	fp_state++;
	fp_t=now;
}

// one of their replies: kept, and hidden while the login read waits for it
static int fight_log(const char *text)
{
	int hit=1;

	if (starts(text,"Auto-Fightback enabled")) fightback=1;
	else if (starts(text,"Auto-Fightback disabled")) fightback=0;
	else if (starts(text,"Now ignoring spell attacks")) spellignore=1;
	else if (starts(text,"Now reacting to spell attacks")) spellignore=0;
	else hit=0;
	if (!hit || fp_hide<=0) return 0;
	if (--fp_hide==0 && fp_state==3) fp_state=0;
	return 1;
}

/* ------------------------------------------------------------ the bank (the depot's panel) */

// Your characters' depots and bank accounts in one panel. The server lets every character that shares a
// login address with you into the others' (upstream ZarroTsu/TheLastGate 9bce9e47b, Server/svr_do.c):
//   /chars (do_showchars): who they are, you among them; works anywhere
//     "Now listing characters from this PC:" " " "Character      Rank ..." then "%12s   %19s   %10d" each, " "
//   /depot [name] (do_depot): opens that depot's window
//   /deposit, /withdraw [name] gold silver: "You deposited 1G 0S into NAME's account; their new balance is 2G 0S."
//   /balance: yours only. Another's is read by withdrawing 0G 0S, which moves nothing and tells the new
//     balance; where the season forbids that, by depositing 0G 0S.
// All but /chars work only in a bank, and the server doesn't tell the client where one is, so the panel's
// button is always there and the server's refusal is passed on (note).
// deposit and withdraw compare the name letter for letter: always the name as the server writes it.
// One command is out at a time; yours go before the reads. The reads' replies are hidden, yours stay in the chat.
#define BANK_MAX	40
#define BANK_QUEUE	8
#define BANK_WAIT	8000	// ms for an answer
#define BANK_RETRY	3000	// ms after "too fast"
#define BANK_FRESH	60000	// ms the characters and balances are good for when the depot is opened again
#define BANK_BURST	6000	// how far up your own commands may take the server's count (quiet_now); it stops at 7000

enum { BC_NONE, BC_CHARS, BC_BALANCE, BC_PEEK, BC_PEEK2, BC_DEPOT, BC_DEPOSIT, BC_WITHDRAW, BC_SORT };

extern int shop_hold;	// engine.c

struct bank_ac {
	char name[40],rank[24];
	int exp,bal;		// bal: silver, -1 not known
	int need;		// its balance is to be read: 1 yes, 2 the other way (BC_PEEK2)
	int oneway;		// out of your season: what you put there can't come back
};
struct bank_cmd { int cmd,ac,amount; };

static struct {
	char who[sizeof(pl.name)];	// whose all this is: forgotten for another character
	struct bank_ac ac[BANK_MAX];	// 0 is you
	int n;
	struct bank_cmd q[BANK_QUEUE];
	int qn;
	struct bank_cmd out;		// waiting for its answer (cmd 0: none)
	unsigned int sent,hold;		// when it went; nothing goes before hold (GetTickCount)
	int chars;			// the list is to be read
	int in;				// inside its reply: 1 started, 2 past the heading
	int tail;			// your balance came, the depot's item count may follow
	unsigned int tail_t;
	int read;			// read once
	unsigned int read_t;		// ... then
	int open;			// the depot's window was open last tick
	int named;			// the account of the last "This is ...'s depot."
	int seq;			// counts notes
	char note[120];			// the last thing that went wrong
} bank;

static void bank_check(void)
{
	int seq;

	if (!strncmp(bank.who,pl.name,sizeof(bank.who)) && bank.n) return;
	seq=bank.seq;
	memset(&bank,0,sizeof(bank));
	bank.seq=seq;
	memcpy(bank.who,pl.name,sizeof(bank.who));
	snprintf(bank.ac[0].name,sizeof(bank.ac[0].name),"%s",pl.name);
	bank.ac[0].bal=-1;
	bank.n=1;
	bank.chars=1;
}

static void bank_note(const char *text)
{
	snprintf(bank.note,sizeof(bank.note),"%s",text);
	bank.seq++;
}

// the account of this name, added if it's new (places never change: the apps' buttons go by them)
static int bank_find(const char *name,int add)
{
	int n;

	for (n=0; n<bank.n; n++) if (!strcmp(bank.ac[n].name,name)) return n;
	if (!add || !name[0] || bank.n>=BANK_MAX) return -1;
	memset(&bank.ac[n],0,sizeof(bank.ac[n]));
	snprintf(bank.ac[n].name,sizeof(bank.ac[n].name),"%s",name);
	bank.ac[n].bal=-1;
	bank.ac[n].need=1;
	bank.n++;
	return n;
}

// the account whose depot is on screen, -1 none (the window gives 15 letters of the name)
static int bank_shown(void)
{
	int n;

	if (show_shop!=112) return -1;
	for (n=0; n<bank.n; n++) if (!strncmp(bank.ac[n].name,shop.name,15)) return n;
	return -1;
}

static void bank_refresh(void)
{
	int n;

	bank.chars=1;
	for (n=0; n<bank.n; n++) bank.ac[n].need=1;
	bank.read=1;
	bank.read_t=GetTickCount();
}

static int bank_money(int cmd) { return cmd==BC_DEPOSIT || cmd==BC_WITHDRAW; }

// a deposit or withdrawal waits to go or for its answer: no second one meanwhile
static int bank_busy(void)
{
	int n;

	for (n=0; n<bank.qn; n++) if (bank_money(bank.q[n].cmd)) return 1;
	return bank_money(bank.out.cmd);
}

// the depot being opened: an account, or -1
static int bank_going(void)
{
	int n;

	for (n=bank.qn-1; n>=0; n--) if (bank.q[n].cmd==BC_DEPOT) return bank.q[n].ac;
	return bank.out.cmd==BC_DEPOT ? bank.out.ac : -1;
}

static void bank_ask(int cmd,int ac,int amount)
{
	int n;

	if (cmd==BC_DEPOT) {	// only the last one tapped
		for (n=0; n<bank.qn; n++) if (bank.q[n].cmd==BC_DEPOT) { bank.q[n].ac=ac; return; }
	}
	if (bank.qn>=BANK_QUEUE) return;
	bank.q[bank.qn].cmd=cmd; bank.q[bank.qn].ac=ac; bank.q[bank.qn].amount=amount;
	bank.qn++;
}

// A_BANK: what 0 open the depot, 1 deposit, 2 withdraw (amount in silver), 3 sort the depot, 4 read it all again
static void bank_do(int what,int ac,int amount)
{
	bank_check();
	if (what==4) { bank_refresh(); return; }
	if (ac<0 || ac>=bank.n) return;
	switch (what) {
		case 0: bank_ask(BC_DEPOT,ac,0); break;
		case 1:
		case 2:
			if (amount<=0 || bank_busy()) break;
			if (what==1 && amount>pl.gold) { bank_note("You don't have that much money with you."); break; }
			bank_ask(what==1 ? BC_DEPOSIT : BC_WITHDRAW,ac,amount);
			break;
		case 3: bank_ask(BC_SORT,ac,0); break;
	}
}

static void bank_send(struct bank_cmd c)
{
	static char buf[128];
	const char *name=c.ac>0 ? bank.ac[c.ac].name : "",*sp=c.ac>0 ? " " : "";
	unsigned int now=GetTickCount();

	memset(buf,0,sizeof(buf));
	switch (c.cmd) {
		case BC_CHARS:    strcpy(buf,"/chars"); break;
		case BC_BALANCE:  strcpy(buf,"/balance"); break;
		case BC_PEEK:     snprintf(buf,sizeof(buf),"/withdraw %s 0 0",name); break;
		case BC_PEEK2:    snprintf(buf,sizeof(buf),"/deposit %s 0 0",name); break;
		case BC_DEPOT:    snprintf(buf,sizeof(buf),"/depot%s%s",sp,name); noshop=0; break;
		case BC_DEPOSIT:  snprintf(buf,sizeof(buf),"/deposit%s%s %d %d",sp,name,c.amount/100,c.amount%100); break;
		case BC_WITHDRAW: snprintf(buf,sizeof(buf),"/withdraw%s%s %d %d",sp,name,c.amount/100,c.amount%100); break;
		case BC_SORT:     snprintf(buf,sizeof(buf),"/sortdepot%s%s",sp,name); break;
		default: return;
	}
	say(buf);
	quiet_sent(now,1,4);
	bank.in=0;
	bank.sent=now;
	bank.out=c;
	shop_hold=c.cmd==BC_DEPOT;
	if (c.cmd==BC_SORT) bank.out.cmd=BC_NONE;	// it has no answer; the window shows it
}

// from mobile_ui_tick()
static void bank_tick(void)
{
	unsigned int now=GetTickCount();
	struct bank_cmd c;
	int n,open=show_shop==112;

	if (!pl.name[0]) return;
	bank_check();
	if (open && !bank.open && (!bank.read || now-bank.read_t>BANK_FRESH)) bank_refresh();
	bank.open=open;
	// The open window asks for its depot again and again (engine.c, lookstep). Not while another is being
	// opened: that answer would come after the new depot's and put the old one back.
	shop_hold=0;
	if (so_net_state) { bank.qn=0; bank.out.cmd=BC_NONE; return; }	// nothing is sent again after reconnecting

	if (bank.out.cmd) {
		if (now-bank.sent<=BANK_WAIT) { shop_hold=bank.out.cmd==BC_DEPOT; return; }
		if (bank_money(bank.out.cmd)) { bank_note("The bank didn't answer. Check the balance before you try again."); bank.ac[bank.out.ac].need=1; }
		else if (bank.out.cmd==BC_DEPOT) bank_note("The bank didn't answer. Try again.");
		else if (bank.out.cmd==BC_CHARS) bank.chars=0;
		else bank.ac[bank.out.ac].need=0;
		bank.out.cmd=BC_NONE;
	}
	if ((int)(now-bank.hold)<0) return;

	if (bank.qn) {
		if (quiet_now(now)+QUIET_SAY>BANK_BURST) return;
		c=bank.q[0];
		memmove(bank.q,bank.q+1,(bank.qn-1)*sizeof(bank.q[0]));
		bank.qn--;
		bank_send(c);
		return;
	}

	if (!open || !quiet_ready(now,1)) return;	// reads only while you look
	memset(&c,0,sizeof(c));
	if (bank.chars) { c.cmd=BC_CHARS; bank_send(c); return; }
	n=bank_shown();		// the one on screen first
	if (n<0 || !bank.ac[n].need) for (n=0; n<bank.n && !bank.ac[n].need; n++) ;
	if (n>=bank.n) return;
	c.ac=n;
	c.cmd=!n ? BC_BALANCE : bank.ac[n].need==2 ? BC_PEEK2 : BC_PEEK;
	bank_send(c);
}

// "        Name          Second Lieutenant        1234": one row of /chars
static int bank_row(const char *text)
{
	const char *p,*e,*r;
	char name[40];
	int len=strlen(text),n;

	if (len<47 || strchr(text,':') || strchr(text,'"')) return 0;
	for (p=text; *p==' '; p++) ;
	for (n=0; p[n] && p[n]!=' '; n++) {
		if (!isalpha((unsigned char)p[n]) || n>=(int)sizeof(name)-1) return 0;
		name[n]=p[n];
	}
	name[n]=0;
	if (!n) return 0;
	for (e=text+len; e>p && e[-1]==' '; e--) ;	// the exp, from the end
	for (r=e; r>p+n && r[-1]!=' '; r--) ;
	if (r==e || r<=p+n || !(isdigit((unsigned char)*r) || *r=='-')) return 0;
	for (len=1; r+len<e; len++) if (!isdigit((unsigned char)r[len])) return 0;
	len=atoi(r);
	for (p+=n; *p==' '; p++) ;
	for (e=r; e>p && e[-1]==' '; e--) ;
	if ((n=bank_find(name,1))<0) return 1;
	bank.ac[n].exp=len;
	snprintf(bank.ac[n].rank,sizeof(bank.ac[n].rank),"%.*s",(int)(e>p ? e-p : 0),p);
	return 1;
}

// "You deposited 1G 0S into NAME's account; their new balance is 2G 0S." and the like, whoever asked:
// the account, or -1 when it isn't one of these; the new balance is kept
static int bank_moved(const char *text)
{
	const char *p=strstr(text," new balance is "),*a,*b;
	char name[40];
	int dep=starts(text,"You deposited "),g,s,n=0;

	if ((!dep && !starts(text,"You withdraw ")) || !p) return -1;
	if (sscanf(p," new balance is %dG %dS",&g,&s)!=2) return -1;
	if ((b=strstr(text,"'s account;"))) {
		a=strstr(text,dep ? "S into " : "S from ");
		if (!a || a+7>=b || b-a-7>=(int)sizeof(name)) return -1;
		snprintf(name,sizeof(name),"%.*s",(int)(b-a-7),a+7);
		if ((n=bank_find(name,1))<0) return -1;
	}
	bank.ac[n].bal=g*100+s;
	bank.ac[n].need=0;
	return n;
}

// why the server won't (do_deposit, do_withdraw, do_depot, do_balance)
static int bank_refused(const char *text)
{
	return starts(text,"Sorry, deposit works only") || starts(text,"Sorry, withdraw works only") || starts(text,"Sorry, balance works only") ||
	       starts(text,"You cannot access your depot outside") || starts(text,"That character doesn't exist") ||
	       starts(text,"This is not one of your characters") || starts(text,"You're not allowed to give") ||
	       starts(text,"You're not allowed to withdraw") || starts(text,"Sorry, you don't have that much money") ||
	       (starts(text,"Sorry, ") && strstr(text," doesn't have that much money in the bank")) || starts(text,"If you want to ");
}

// returns -1 for a line that isn't ours, else what mobile_log_hook returns
static int bank_log(const char *text)
{
	struct bank_cmd c;
	char name[40];
	const char *e;
	int g,s,n;

	bank_check();
	c=bank.out;

	// whoever asked: the balances, and which depot opened
	if ((n=bank_moved(text))>=0) {
		if ((c.cmd==BC_PEEK || c.cmd==BC_PEEK2) && c.ac==n && strstr(text," 0G 0S ")) { bank.out.cmd=BC_NONE; return 1; }
		if (bank_money(c.cmd) && c.ac==n) bank.out.cmd=BC_NONE;
		return 0;
	}
	if (sscanf(text,"Your balance is %dG %dS",&g,&s)==2) {
		bank.ac[0].bal=g*100+s;
		bank.ac[0].need=0;
		if (c.cmd!=BC_BALANCE) return 0;
		bank.out.cmd=BC_NONE;
		bank.tail=1; bank.tail_t=GetTickCount();
		return 1;
	}
	if (starts(text,"You currently have ") && strstr(text," items in your depot")) {
		if (!bank.tail || GetTickCount()-bank.tail_t>2000) return 0;
		bank.tail=0;
		return 1;
	}
	if (starts(text,"This is your bank depot.")) {
		bank.named=0;
		if (c.cmd!=BC_DEPOT) return 0;
		bank.out.cmd=BC_NONE;
		return 1;	// the panel says as much
	}
	if (starts(text,"This is ") && (e=strstr(text,"'s depot. Anything you take")) && e-text-8<(int)sizeof(name)) {
		snprintf(name,sizeof(name),"%.*s",(int)(e-text-8),text+8);
		if ((bank.named=bank_find(name,1))>=0) bank.ac[bank.named].oneway=0;
		if (c.cmd!=BC_DEPOT) return 0;
		bank.out.cmd=BC_NONE;
		return 1;
	}
	if (starts(text,"Items transferred to out-of-season characters")) {	// right after it
		if (bank.named>0) bank.ac[bank.named].oneway=1;
		return 0;
	}

	if (!c.cmd) return -1;

	// turned down, too many commands: a read or a depot goes again a little later. Money doesn't: the line
	// could be about something else you said, and it would go twice.
	if (quiet_last==4 && starts(text,"Oops, you're a bit too fast")) {
		bank.out.cmd=BC_NONE;
		bank.hold=GetTickCount()+BANK_RETRY;
		if (bank_money(c.cmd)) {
			bank_note("Too fast for the server. Check the balance, then try again.");
			bank.ac[c.ac].need=1;
			return 0;
		}
		if (c.cmd==BC_DEPOT && bank_going()<0) bank_ask(BC_DEPOT,c.ac,0);
		return 1;	// (a read is still marked as to be done)
	}

	if (c.cmd==BC_CHARS) {
		if (starts(text,"Now listing characters from this PC")) { bank.in=1; return 1; }
		if (!bank.in) return -1;
		if (!strcmp(text," ") || !text[0]) {
			if (bank.in==2) { bank.in=0; bank.chars=0; bank.out.cmd=BC_NONE; }
			return 1;
		}
		if (starts(text,"Character ") && strstr(text,"Total EXP")) { bank.in=2; return 1; }
		return bank.in==2 && bank_row(text) ? 1 : -1;
	}

	if (!bank_refused(text)) return -1;
	bank.out.cmd=BC_NONE;
	if (c.cmd==BC_BALANCE || c.cmd==BC_PEEK || c.cmd==BC_PEEK2) {
		if (c.cmd==BC_PEEK && starts(text,"You're not allowed to withdraw")) bank.ac[c.ac].need=2;
		else if (strstr(text,"works only in banks")) for (n=0; n<bank.n; n++) bank.ac[n].need=0;	// you left it
		else bank.ac[c.ac].need=0;
		return 1;
	}
	if (starts(text,"You cannot access your depot outside")) bank_note("You're not in a bank. Go to one to use your depots and accounts.");
	else bank_note(text);
	if (bank_money(c.cmd) && !strstr(text,"works only in banks")) bank.ac[c.ac].need=1;
	return 0;
}

// "bank":{"busy":a deposit or withdrawal is under way,"cur":the account whose depot is open (-1 none),
//  "go":the one being opened (-1 none),"load":1 the list or a balance is still to come,"note":[seq,"what went wrong"],
//  "ac":[["name","rank",exp,balance in silver (-1 not known),one way],...]}: ac only while the depot is open
static void put_bank(void)
{
	int n,load=0,open=show_shop==112;

	bank_check();
	if (open) {
		load=bank.chars;
		for (n=0; n<bank.n; n++) if (bank.ac[n].need) load=1;
	}
	put("\"bank\":{\"busy\":%d,\"cur\":%d,\"go\":%d,\"load\":%d,\"note\":[%d,",bank_busy(),bank_shown(),bank_going(),load,bank.seq);
	put_str(bank.note);
	put("],\"ac\":[");
	for (n=0; open && n<bank.n; n++) {
		put("%s[",n?",":""); put_str(bank.ac[n].name);
		put(","); put_str(bank.ac[n].rank);
		put(",%d,%d,%d]",bank.ac[n].exp,bank.ac[n].bal,bank.ac[n].oneway);
	}
	put("]},");
}

/* ------------------------------------------------------------ the casino (Casino panel) */

// The casino's games (Server/talk.c: casino_play, casino_hroll, casino_seyes, casino_bjack) are
// played by talking to the dealer: "play blackjack", "hit", "stand" ... and it answers in chat.
// The server sends nothing else about them, so the table is read from those lines here and the
// apps' Casino panel draws it; its buttons say the words (ui_casino). The lines stay in the chat.
// A game ends with the server's casino_clear(): "You have N tokens."

// what the dealer's "Will you ...?" line offers (the apps' buttons)
#define CA_HIGH		1
#define CA_LOW		2
#define CA_PAYOUT	4
#define CA_ROLL		8
#define CA_END		16
#define CA_HIT		32
#define CA_STAND	64
#define CA_DOUBLE	128

#define CS_HR_TAKE	5	// High Roller: cash out once the pot is this many times the stake (cs_tip)
#define CS_BUSY		2500	// after a button, the others wait this long for the dealer's answer (ms)

static struct casino {
	int game;		// on the table (or played last): 1 High Roller, 2 Snake Eyes, 3 Blackjack, 0 none yet
	int live;		// a game is going
	int seq;		// counts games started: the apps open the panel when it changes
	int acts;		// CA_*: what the dealer asks for now
	int cost;		// what a game costs today (paid or asked for), 0 not known yet
	int result;		// how the last game ended: 0 not yet, 1 won, 2 lost, 3 money back
	int won;		// tokens it paid out
	char said[100];		// the dealer's last word on it ("Good guess!", "Ace! Your turn ends with 0.")
	int mood;		// that line: 0 neutral, 1 good for you, 2 bad
	int staked;		// tokens on the table (a double down doubles it)
	unsigned int busy;	// a button was pressed then (GetTickCount), 0 none waiting
	int asked;		// that button: 1 the dealer, 2 Kaiba (tokens)
	int asked_acts;		// what the dealer asked for before it (back if the server drops the word: too fast)
	unsigned int slow;	// the server said we talk too fast then (GetTickCount), 0 not lately
	// High Roller: the dealer's three dice, their total, your guess on the one before, the pot, the next multiplier (tenths)
	int dice[3],roll,prev,guess,pot,mult;
	// Snake Eyes: scores, your turn so far, your last dice, the dealer's last turn (up to three rolls)
	int you,dealer,turn,mine[2],dl[6],dln;
	// Blackjack: the hands as shown ("A", "10", "K"; "" face down), your total, the next line is 1 the dealer's cards, 2 yours
	char pc[9][3],dc[9][3];
	int pn,dn,ptot,dtot,hand;
} cs;

static void cs_say(const char *text,int mood)
{
	strncpy(cs.said,text,sizeof(cs.said)-1);
	cs.said[sizeof(cs.said)-1]=0;
	while (cs.said[0]==' ') memmove(cs.said,cs.said+1,strlen(cs.said));
	cs.mood=mood;
}

// a new game: the table cleared
static void cs_begin(int game)
{
	int seq=cs.seq,cost=cs.cost;

	memset(&cs,0,sizeof(cs));
	cs.seq=seq+1; cs.cost=cost;
	cs.game=game; cs.live=1;
}

// sscanf with the whole pattern matched (sscanf stops counting at the last number: "You have 3
// tokens" would match "You have 3 seconds")
static int cs_scan(const char *text,const char *fmt,int *a)
{
	int k=0;
	char f[64];

	snprintf(f,sizeof(f),"%s%%n",fmt);
	return sscanf(text,f,a,&k)==1 && k>0;
}

// " [A ] [10] [><]": the cards in a hand ("" a card face down)
static int cs_cards(const char *text,char cards[9][3])
{
	const char *p=text,*e;
	int n=0,i,k;

	while (n<9 && (p=strchr(p,'[')) && (e=strchr(p,']'))) {
		for (i=1,k=0; p+i<e && k<2; i++) if (p[i]!=' ' && p[i]!='>' && p[i]!='<') cards[n][k++]=p[i];
		cards[n][k]=0;
		n++; p=e+1;
	}
	return n;
}

// what a card is worth (an ace 11), 0 face down
static int cs_card_value(const char *c)
{
	if (!c[0]) return 0;
	if (c[0]=='A') return 11;
	if (c[0]=='J' || c[0]=='Q' || c[0]=='K') return 10;
	return atoi(c);
}

static int cs_log(const char *text,int font)
{
	static const char *good[]={ "Good guess!","You cashed out. Congrats!","The pot grew so large","You beat the dealer! You win!",
		"The dealer busts! You win!","You got a Blackjack!","Snake Eyes! Dealer's score","Ace! Dealer's turn",NULL };
	static const char *bad[]={ "Bad luck! You lose","The dealer beat you. You lose","You bust. You lose","Snake Eyes! Your score",
		"Ace! Your turn","You stopped playing","You may only double-down",NULL };
	static const char *even[]={ "It's a draw.","Looks like you both got a Blackjack.","Seems an error occured.",NULL };
	const char *p;
	int a,b,c,d,n;
	char who[128];

	// the dealer talking (do_sayx: 'Name: "..."'): to you only when it names you
	if ((p=strstr(text,": \"")) && pl.name[0]) {
		snprintf(who,sizeof(who),"I'm sorry %s, but it looks like you can't afford that.",pl.name);
		if (strstr(p,who)) { cs.busy=0; cs_say("Not enough gold for those tokens.",2); return 0; }
		snprintf(who,sizeof(who),"Sorry %s,",pl.name);
		if (!strstr(p,who)) return 0;
		if ((p=strstr(text,"You will need ")) && cs_scan(p,"You will need %d to play today",&a)) {
			cs.cost=a; cs.busy=0;
			cs_say("Not enough tokens for a game today.",2);
		} else if ((p=strstr(text,"busy with a game of "))) {	// one going that the panel missed
			p+=strlen("busy with a game of ");
			cs.game=starts(p,"High") ? 1 : starts(p,"Snake") ? 2 : starts(p,"Black") ? 3 : cs.game;
			cs.live=1; cs.busy=0;
			cs_say("A game is still going: play on, or stop it.",0);
		}
		return 0;
	}

	// the server's talk limit (Server/svr_do.c: about a line a second, 7 at once): the word was dropped,
	// so the dealer still asks for the same
	if (cs.busy && starts(text,"Oops, you're a bit too fast for me!")) {
		cs.busy=0; cs.acts=cs.asked_acts; cs.slow=GetTickCount();
		cs_say("Too fast for the server: wait a moment.",2);
		return 0;
	}
	if (sscanf(text,"You paid %d tokens. You now have %d",&a,&b)==2) { cs_begin(cs.game); cs.cost=cs.staked=a; return 0; }
	// Kaiba's tokens (answer_tokens)
	if (sscanf(text,"You got %d tokens. You now have %d",&a,&b)==2) { cs.busy=0; snprintf(who,sizeof(who),"Bought %d tokens.",a); cs_say(who,1); return 0; }
	if (!cs.live) return 0;

	cs.busy=0;
	if (cs_scan(text,"You got %d tokens.",&a)) { cs.won=a; return 0; }
	if (cs_scan(text,"You have %d tokens.",&a)) {	// the game is over
		cs.live=0; cs.acts=0;
		cs.result=!cs.won ? 2 : cs.won<=cs.staked ? 3 : 1;
		return 0;
	}
	if (cs_scan(text,"You doubled-down with an additional %d tokens.",&a)) { cs.staked+=a; return 0; }
	if (starts(text,"Will you ")) {
		cs.acts=(strstr(text,"HIGH") ? CA_HIGH : 0) | (strstr(text,"LOW") ? CA_LOW : 0) | (strstr(text,"PAYOUT") ? CA_PAYOUT : 0) |
			(strstr(text,"ROLL") ? CA_ROLL : 0) | (strstr(text,"END") ? CA_END : 0) | (strstr(text,"HIT") ? CA_HIT : 0) |
			(strstr(text,"STAND") ? CA_STAND : 0) | (strstr(text,"DOUBLE") ? CA_DOUBLE : 0);
		return 0;
	}
	for (n=0; good[n]; n++) if (starts(text,good[n])) { cs_say(text,1); break; }
	for (n=0; bad[n]; n++) if (starts(text,bad[n])) { cs_say(text,2); break; }
	for (n=0; even[n]; n++) if (starts(text,even[n])) { cs_say(text,0); break; }
	if (starts(text,"Ace! Your") || starts(text,"Snake Eyes! Your")) cs.turn=0;

	// High Roller
	if (sscanf(text," The dealer rolled: %d + %d + %d = %d",&a,&b,&c,&d)==4) {
		cs.game=1; cs.dice[0]=a; cs.dice[1]=b; cs.dice[2]=c; cs.roll=d;
		return 0;
	}
	if ((p=strstr(text,"You wagered:"))) {
		if (sscanf(p,"You wagered: HIGHER than %d",&a)==1) { cs.prev=a; cs.guess=1; }
		else if (sscanf(p,"You wagered: LOWER than %d",&a)==1) { cs.prev=a; cs.guess=2; }
		return 0;
	}
	if (sscanf(text," Current pot: %d",&a)==1) { cs.pot=a; return 0; }
	if (sscanf(text," Next win is worth: %d.%dx",&a,&b)==2) { cs.mult=a*10+b; return 0; }

	// Snake Eyes
	if (sscanf(text," You rolled: %d + %d",&a,&b)==2) { cs.game=2; cs.mine[0]=a; cs.mine[1]=b; cs.dln=0; return 0; }
	if (sscanf(text," Turn Total: = %d",&a)==1) { cs.turn=a; return 0; }
	if (sscanf(text,"Dealer rolled: %d + %d",&a,&b)==2) {
		if (cs.dln<6) { cs.dl[cs.dln++]=a; cs.dl[cs.dln++]=b; }
		return 0;
	}
	if (sscanf(text," Your Score: %d",&a)==1) { cs.you=a; return 0; }
	if (sscanf(text," Dealer Score: %d",&a)==1) { cs.dealer=a; return 0; }

	// Blackjack: "Dealer's Hand:", its cards, "TOTAL: n", "Your Hand:", yours, "TOTAL: n"
	if (starts(text,"Dealer's Hand:")) { cs.game=3; cs.hand=1; return 0; }
	if (starts(text,"Your Hand:")) { cs.hand=2; return 0; }
	if (cs.hand && strchr(text,'[')) {
		if (cs.hand==1) cs.dn=cs_cards(text,cs.dc);
		else cs.pn=cs_cards(text,cs.pc);
		return 0;
	}
	if (cs.hand && (p=strstr(text,"TOTAL:")) && sscanf(p,"TOTAL: %d",&a)==1) {
		if (cs.hand==1) {	// the server's total for a hand with a card face down is off (an ace counts 1): added up here
			for (n=b=c=d=0; n<cs.dn; n++) { b+=cs_card_value(cs.dc[n]); if (cs.dc[n][0]=='A') c++; if (!cs.dc[n][0]) d=1; }
			while (b>21 && c--) b-=10;
			cs.dtot=d ? b : a;
		} else cs.ptot=a;
		cs.hand=0;
		return 0;
	}
	return 0;
}

// A Casino panel button: says the words to the dealer (to Kaiba, for tokens). 0: the panel
// put away the dealer's last word
EMSCRIPTEN_KEEPALIVE void ui_casino(int what)
{
	static char buf[64];
	const char *s=NULL;

	switch (what) {
	case 1: s="play highroller?"; break;
	case 2: s="play snakeeyes?"; break;
	case 3: s="play blackjack?"; break;
	case 10: s="high!"; break;
	case 11: s="low!"; break;
	case 12: s="payout!"; break;
	case 20: s="roll!"; break;
	case 21: s="end turn!"; cs.turn=0; break;
	case 30: s="hit!"; break;
	case 31: s="stand!"; break;
	case 32: s="double down!"; break;
	case 40: s="stop!"; break;
	case 50: s="buy ten?"; break;
	case 51: s="buy hundred?"; break;
	case 52: s="buy thousand?"; break;
	case 0: cs.said[0]=0; return;	// the panel closed the message
	}
	if (!s) return;
	if (what>=1 && what<=3) { cs.game=what; cs.result=0; }
	if (what==20 || what==21) cs.dln=0;
	cs.asked_acts=cs.acts;
	cs.acts=0;	// until the dealer asks again
	cs.said[0]=0;
	cs.busy=GetTickCount();
	cs.asked=what>=50 ? 2 : 1;
	memset(buf,0,sizeof(buf));
	strcpy(buf,s);
	say(buf);
}

// Blackjack: what to do, by the dealer's open card (A 2 3 4 5 6 7 8 9 10 J Q K). Worked out exactly
// for this server (Server/talk.c casino_bjack), not the casino's usual basic strategy: a win pays 3x
// (not 2x), each hand comes from its own 26 cards (two of each rank), two aces can count 11 + 11
// (A A 10 busts), and the dealer shows the lower of his two cards in the deck's order, so a 10 hides
// more J Q K than a K does. 58.9% of the stake a game on average, the usual strategy 58.1%.
// H hit, S stand, D double down (the first move, with 9 to 11)
static const char *cs_bj_hard[6]={	// 12 .. 17; 11 or less hit, 18 or more stand
	"HHSSSSHHHHHHH",	// 12
	"HSSSSSHHHHHHH",	// 13
	"HSSSSSHHHHHHH",	// 14
	"HSSSSSHHHHHHH",	// 15
	"HSSSSSHHHHHHH",	// 16
	"SSSSSSSHHHSSS",	// 17: hit against 8, 9 or 10
};
static const char *cs_bj_soft[2]={	// 12 (two aces) and 18; 13 to 17 hit, 19 or more stand
	"HHHSSSHHHHHHH",	// 12
	"HSSSSSSHHHHHH",	// 18
};
static const char *cs_bj_double[3]={	// 9, 10, 11
	"HDDDDDDDHHHHH",	// 9
	"HDDDDDDDDDDDD",	// 10
	"DDDDDDDDDDDDD",	// 11
};

// The move the odds favour (the apps light its button): CA_* and why, in a few words
static int cs_tip(char *why,int size)
{
	// three dice: how many of the 216 rolls come to 3 .. 18
	static const int sum3[19]={ 0,0,0,1,3,6,10,15,21,25,27,27,25,21,15,10,6,3,1 };
	int n,hard=0,aces=0,soft,hi,lo,best;
	char card[12];

	why[0]=0;
	if (!cs.live || !cs.acts || cs.busy) return 0;
	if (cs.game==1 && cs.roll>=3 && cs.roll<=18) {	// a tie loses: strictly higher or lower
		for (n=cs.roll+1,hi=0; n<=18; n++) hi+=sum3[n];
		for (n=3,lo=0; n<cs.roll; n++) lo+=sum3[n];
		best=hi>=lo ? hi : lo;
		// cash out once the next guess is worth less than what's in the pot (its chance times the multiplier),
		// or once the pot is 5x the stake. Guessing on while the odds hold wins more on average, but only
		// through the rare huge pot: most games end with nothing, and half of 20-game runs end down.
		// Taking 5x ends about 9 runs in 10 up (about +60% of the stake a game).
		if ((cs.acts&CA_PAYOUT) && cs.mult>0 && best*cs.mult<=216*10) {
			snprintf(why,size,"Cash out: %d%% to win after a %d, at x%d.%d",(best*100+108)/216,cs.roll,cs.mult/10,cs.mult%10);
			return CA_PAYOUT;
		}
		n=cs.staked>0 ? cs.staked : cs.cost;
		if ((cs.acts&CA_PAYOUT) && n>0 && cs.pot>=CS_HR_TAKE*n) {
			snprintf(why,size,"Cash out: the pot is %dx your stake",cs.pot/n);
			return CA_PAYOUT;
		}
		snprintf(why,size,"After a %d the next roll is %s %d%% of the time",cs.roll,hi>=lo ? "higher" : "lower",(best*100+108)/216);
		return hi>=lo ? CA_HIGH : CA_LOW;
	}
	if (cs.game==2) {	// bank around 20, or when it wins
		if (cs.you+cs.turn>=100) { snprintf(why,size,"End your turn: %d wins",cs.you+cs.turn); return CA_END; }
		if (cs.turn>=20) { snprintf(why,size,"Bank the %d you have",cs.turn); return CA_END; }
		snprintf(why,size,"Keep rolling until about 20");
		return CA_ROLL;
	}
	if (cs.game==3 && cs.pn) {	// against the dealer's open card: CS_BJ_* (worked out for this server's rules)
		const char *u=NULL,*row;
		int k=-1,act;

		for (n=0; n<cs.dn && !u; n++) if (cs.dc[n][0]) u=cs.dc[n];
		if (u) k=u[0]=='A' ? 0 : u[0]=='J' ? 10 : u[0]=='Q' ? 11 : u[0]=='K' ? 12 : atoi(u)-1;
		if (k<0 || k>12) return 0;
		for (n=0; n<cs.pn; n++) { int v=cs_card_value(cs.pc[n]); if (v==11) { aces++; v=1; } hard+=v; }
		soft=aces && hard+10<=21;
		if (k==0) strcpy(card,"an ace"); else snprintf(card,sizeof(card),k==7 ? "an %s" : "a %s",u);
		if (cs.ptot>=9 && cs.ptot<=11 && (cs.acts&CA_DOUBLE) && cs_bj_double[cs.ptot-9][k]=='D') {
			snprintf(why,size,"Double down: %d against %s",cs.ptot,card);
			return CA_DOUBLE;
		}
		if (soft) row=cs.ptot<=17 ? (cs.ptot==12 ? cs_bj_soft[0] : NULL) : cs.ptot==18 ? cs_bj_soft[1] : "SSSSSSSSSSSSS";
		else row=cs.ptot<=11 ? NULL : cs.ptot>=18 ? "SSSSSSSSSSSSS" : cs_bj_hard[cs.ptot-12];
		act=row && row[k]=='S' ? CA_STAND : CA_HIT;
		snprintf(why,size,"%s: %s%d against %s",act==CA_STAND ? "Stand" : "Hit",soft ? "soft " : "",cs.ptot,card);
		return act;
	}
	return 0;
}

// the dealer didn't answer a button in time: out of earshot
static void cs_busy_check(void)
{
	if (cs.busy && (int)(GetTickCount()-cs.busy)>CS_BUSY) {
		cs.busy=0;
		cs_say(cs.asked==2 ? "No answer. Stand next to Kaiba to buy tokens." : "No answer. Stand next to Yugi, the dealer.",2);
	}
}

// from mobile_ui_tick(): the dealer's silence is noticed with the panel closed too
static void casino_tick(void)
{
	cs_busy_check();
}

// "casino":{"seq":games started,"game","live","acts","cost","result","won","said","mood","busy",
//  "hr":[d1,d2,d3,roll,prev,guess,pot,mult],"se":[you,dealer,turn,mine1,mine2,[dealer's rolls]],
//  "bj":[[your cards],[dealer's cards],your total,dealer's total],"tokens","tip":[CA_* the odds favour,why]}
static void put_casino(void)
{
	int n;

	cs_busy_check();
	put("\"casino\":{\"seq\":%d,\"game\":%d,\"live\":%d,\"acts\":%d,\"cost\":%d,\"result\":%d,\"won\":%d,\"said\":",
	    cs.seq,cs.game,cs.live,cs.acts,cs.cost,cs.result,cs.won);
	put_str(cs.said);
	put(",\"mood\":%d,\"busy\":%d,\"tokens\":%d,",cs.mood,cs.busy!=0,pl.tokens);
	put("\"hr\":[%d,%d,%d,%d,%d,%d,%d,%d],",cs.dice[0],cs.dice[1],cs.dice[2],cs.roll,cs.prev,cs.guess,cs.pot,cs.mult);
	put("\"se\":[%d,%d,%d,%d,%d,[",cs.you,cs.dealer,cs.turn,cs.mine[0],cs.mine[1]);
	for (n=0; n<cs.dln; n++) put("%s%d",n?",":"",cs.dl[n]);
	put("]],\"bj\":[[");
	for (n=0; n<cs.pn; n++) { put("%s",n?",":""); put_str(cs.pc[n]); }
	put("],[");
	for (n=0; n<cs.dn; n++) { put("%s",n?",":""); put_str(cs.dc[n]); }
	put("],%d,%d],",cs.ptot,cs.dtot);
	{
		char why[80];
		n=cs_tip(why,sizeof(why));
		put("\"tip\":[%d,",n); put_str(why); put("]},");
	}
}

static int log_hook(const char *text,int font);

// someone talking, as the server words it (svr_do.c: do_tell, do_gtell, do_shout, do_say):
// 'NAME tells you: "', 'NAME shouts: "', 'NAME group-tells: "', 'Told NAME: "', 'NAME: "'
static int talk_start(const char *text)
{
	const char *q=strstr(text,": \""),*p;

	if (!q || q==text || q-text>40) return 0;
	for (p=text; p<q; p++) if (*p=='"') return 0;
	return 1;
}

// A line the server sent (whole: tlog wraps it after this): mobile_log_hook's answer for it,
// except that someone talking is always kept. The quiet reads (the quest and pole lists) hide what comes in while they wait for
// their reply, and a shout arriving then went with it.
int mobile_log_hook(const char *text,int font)
{
	int r=log_hook(text,font);

	return r==1 && talk_start(text) ? 0 : r;
}

static int log_hook(const char *text,int font)
{
	int a,b,c;

	fight_check();
	if (fight_log(text)) return 1;	// the login read of /fightback and /spellignore
	if ((a=bank_log(text))>=0) return a;	// the bank panel's

	if (starts(text,"You lost your focus")) macro_lost_focus();	// a respell macro casts that buff again
	cs_log(text,font);

	// experience: shown floating over the player's head instead of in the chat
	if (sscanf(text,"You get %d experience points",&a)==1 || sscanf(text,"You got %d experience points",&a)==1) {
		if (a>0) eng_xp_pop(a);
		return 1;
	}
	if (sscanf(text,"You get %d exp and %dG %dS",&a,&b,&c)==3) {
		if (a>0) eng_xp_pop(a);
		return 0;	// keep the line: it also tells the gold
	}

	if (pent_saying) return 2;
	if ((a=gc_log(text,font))>=0) return a;
	if ((a=quest_log(text,font))>=0) return a;
	if ((a=pole_log(text,font))>=0) return a;
	if (sscanf(text,"Next solve is at %d pentagrammas",&a)==1) {
		pent_next=a;
		if (pent_popup) { pent_popup=0; if (pent_active>=0) pent_pop(); }
		if (pent_asked && time(NULL)-pent_asked<10) { pent_asked=0; return 1; }
		return 0;
	}
	if (sscanf(text,"Next solve will be at %d pentagrammas",&a)==1) { pent_next=a; pent_active=0; return 0; }
	if (sscanf(text,"Solve has been changed to %d pentagrammas",&a)==1) { pent_next=a; return 0; }
	if (sscanf(text,"%d of the %d pentagrammas are now active",&a,&b)==2) {
		pent_active=a;
		if (pent_next>0) pent_pop();
		else { pent_popup=1; pents_request(); }	// ask, quietly; pops up with the reply
		return 0;
	}
	return is_notice(text,font) ? 2 : 0;
}

// say something out loud, straight to the server (not through the chat input
// line, so it doesn't disturb what the player is typing): the Ghost Companion
// page of the spell bar uses it for the GC's spoken commands
EMSCRIPTEN_KEEPALIVE void ui_say(const char *text)
{
	static char buf[128];

	memset(buf,0,sizeof(buf));
	strncpy(buf,text,120-1);
	if (buf[0]) say(buf);
}

// the character panel opened: ask the server, quietly (only in the pents)
static void pents_request(void)
{
	static char buf[128];

	if (!in_pents()) return;
	memset(buf,0,sizeof(buf));
	strcpy(buf,"/pentagrammas");
	pent_asked=time(NULL);
	say(buf);
}

// text the server sent in fixed-size pieces, maybe without an end: at most max
// characters, runs of spaces made one, spaces at the ends and a trailing ':' dropped
static void put_meta_str(const char *s,int max)
{
	char buf[256];
	int i,n=0;

	if (max>(int)sizeof(buf)-1) max=sizeof(buf)-1;
	for (i=0; i<max && s[i]; i++) {
		if (s[i]==' ' && (n==0 || buf[n-1]==' ')) continue;
		buf[n++]=s[i];
	}
	while (n>0 && (buf[n-1]==' ' || buf[n-1]==':')) n--;
	buf[n]=0;
	put_str(buf);
}

// The desktop's stat page (Cooldown Duration, Spell Aptitude, DPS, Attack Speed ... and
// the Offense / Defense views): the server's meta stats, values sent as they change,
// names and descriptions once asked for (A_META). [index, kind (0 a stat, 1 a heading),
// name, value as the desktop shows it ("" none), affix, font color, description].
// Index 0-6 the general stats, 7-47 offense, 48-88 defense (common.h MAXMETA).
static void put_meta(void)
{
	int n,m=0,v;
	struct metaStat *s;

	put("\"meta\":[");
	for (n=0; metaStats && n<MAXMETA; n++) {
		s=&metaStats[n];
		if (!s->show || !s->name[0]) continue;
		put("%s[%d,%d,",m++?",":"",n,s->name[0]==' ');
		put_meta_str(s->name,sizeof(s->name));
		v=s->value;
		if (s->name[0]==' ' || v==65535) put(",\"\"");
		else if (s->flag) put(",\"%d.%02d\"",v/100,v%100);
		else put(",\"%d\"",v);
		put(",");
		put_meta_str(s->affix,sizeof(s->affix));
		put(",%d,",s->font);
		put_meta_str(s->desc,120);	// the server sends 120 of its 200 (plr_update_meta_terminology)
		put("]");
	}
	put("],");
}

static void put_buffgear(void);
static void put_bulksell(void);
EMSCRIPTEN_KEEPALIVE const char *ui_state(void)
{
	int n,m,avail,pts;
	const char *name;

	begin();
	avail=pl.points-stat_points_used;

	put("{\"hp\":[%d,%d],\"end\":[%d,%d],\"mana\":[%d,%d],",pl.a_hp,pl.hp[5],pl.a_end,pl.end[5],pl.a_mana,pl.mana[5]);
	put("\"name\":"); put_str(pl.name);
	put(",\"speed\":%d,\"gold\":%d,\"citem\":%d,\"citem_s\":%d,\"points\":%d,\"avail\":%d,",
	    pl.mode,pl.gold,pl.citem,pl.citem_s,pl.points,avail);
	put("\"weapon\":%d,\"armor\":%d,\"exp\":%d,",pl.weapon,pl.armor,pl.points_tot);
	put("\"shrine\":%d,",facing_shrine()>=0);
	fight_check();
	put("\"fight\":[%d,%d],",fightback,spellignore);
	put("\"pents\":[%d,%d,%d],",in_pents(),pent_next,pent_active);
	if (quest_state==1 && time(NULL)-quest_asked>10) quest_done(3);	// no reply
	put("\"quests\":[%d,%d],",quest_state,quest_seq);
	put("\"poles\":[%d,%d],",pole_state,pole_seq);
	put("\"bsos\":[%d,%d],",pl.bs_points,pl.os_points);	// Black Stronghold and contract points
	put_casino();
	put_bank();
	// what a spell button would take now (inter.c's assign: last_skill), as a
	// button's skill number and name; the app keeps its extra buttons itself
	if (last_skill>=0 && last_skill<60 && skilltab) {
		put("\"pick\":[%d,",skilltab[last_skill].nr); put_str(skilltab[last_skill].name); put("],");
	} else if (last_skill>=100 && last_skill<200+20) {
		put("\"pick\":[%d,\"\"],",last_skill);
	} else put("\"pick\":[-1,\"\"],");
	// rank: name, badge, exp still needed for the next one (0 at the top rank)
	// and where this rank starts / the next begins, for a progress bar
	{
		int r=points2rank(pl.points_tot),top=r>=24;
		put("\"rank\":"); put_str(eng_rank_name(pl.points_tot));
		put(",\"rank_spr\":%d,\"rank_next\":%d,\"rank_from\":%d,\"rank_to\":%d,",
		    eng_rank_sprite(pl.points_tot),top ? 0 : points_tolevel(pl.points_tot),
		    rank2points(r),top ? 0 : rank2points(r+1));
	}

	put("\"inv\":[");
	for (n=0; n<MAXITEMS; n++) put("%s[%d,%d,%d]",n?",":"",pl.item[n],pl.item_s[n],pl.item_l[n]);
	put("],\"worn\":[");
	// third: 1 when the held item can't go in that slot (the desktop's red X, inv_block)
	reset_block();
	for (n=0; n<13; n++) put("%s[%d,%d,%d]",n?",":"",pl.worn[n],pl.worn_s[n],pl.citem && inv_block[n]);
	put("],\"xb\":[");
	for (n=0; n<20; n++) { put("%s[",n?",":""); put_str(pdata.xbutton[n].name); put(",%d]",pdata.xbutton[n].skill_nr); }

	// attributes, hitpoints, mana: [name, value, base, cost, raised, max, greater]
	// (max: the most the base can be raised to, the server's [2]; greater: the points greater
	// attribute scrolls added, the server's [1]: Server/data.h struct character)
	put("],\"attr\":[");
	for (n=0; n<5; n++) {
		put("%s[",n?",":""); put_str(at_name[n]);
		put(",%d,%d,%d,%d,%d,%d]",at_score(n)+stat_raised[n],pl.attrib[n][0]+stat_raised[n],
		    cost(attrib_needed(n,pl.attrib[n][0]+stat_raised[n])),stat_raised[n],pl.attrib[n][2],pl.attrib[n][1]);
	}
	put(",[\"Hitpoints\",%d,%d,%d,%d,%d,0]",pl.hp[5]+stat_raised[5],pl.hp[0]+stat_raised[5],cost(hp_needed(pl.hp[0]+stat_raised[5])),stat_raised[5],pl.hp[2]);
	put(",[\"Mana\",%d,%d,%d,%d,%d,0]",pl.mana[5]+stat_raised[7],pl.mana[0]+stat_raised[7],cost(mana_needed(pl.mana[0]+stat_raised[7])),stat_raised[7],pl.mana[2]);

	// greater scrolls used, as the server counts them (use_scrollA): attribute points of the 10
	// allowed, skill points, and the skill allowance (one per skill known, of the first 50)
	{
		int ga=0,gs=0,known=0;
		for (n=0; n<5; n++) ga+=pl.attrib[n][1];
		for (n=0; n<50; n++) { gs+=pl.skill[n][1]; if (pl.skill[n][0]) known++; }
		put("],\"gscroll\":[%d,10,%d,%d",ga,gs,known);
	}

	// skills in display order: [index, name, value, base, cost, raised, show, skill number,
	// used: 1 the description starts "Use" (a spell or skill you cast), 0 passive, max (as the attributes'),
	// greater (as the attributes')]
	put("],\"skills\":[");
	for (n=m=0; skilltab && n<MAXSKILL; n++) {	// engine() allocates skilltab when the game starts
		int nr=skilltab[n].nr;
		if (!skilltab[n].show || !skilltab[n].name[0]) continue;
		put("%s[%d,",m++?",":"",n); put_str(skilltab[n].name);
		put(",%d,%d,%d,%d,%d,%d,%d,%d,%d]",sk_score(nr)+stat_raised[n+8],pl.skill[nr][0]+stat_raised[n+8],
		    cost(skill_needed(nr,pl.skill[nr][0]+stat_raised[n+8])),stat_raised[n+8],skilltab[n].show,
		    nr,strncmp(skilltab[n].desc,"Use",3)==0,pl.skill[nr][2],nr<50 ? pl.skill[nr][1] : 0);
	}

	put("],");
	put_bulksell();
	put_meta();
	put("\"buffs\":[");
	for (n=m=0; n<MAXBUFFS; n++) if (pl.spell[n]) put("%s%d",m++?",":"",pl.spell[n]);
	put("],\"buffl\":[");	// how much of each buff is left, 0..16 (the server only sends sixteenths)
	for (n=m=0; n<MAXBUFFS; n++) if (pl.spell[n]) put("%s%d",m++?",":"",pl.active[n]);

	put("],\"target_nr\":%d,\"target\":",selected_char); put_str(name=char_name(selected_char));
	// their rank badge, 0 until an autolook has told us their experience (or they're off screen)
	pts=*name ? lookup_points(selected_char) : -1;
	put(",\"target_badge\":%d",pts>=0 ? eng_rank_sprite(pts) : 0);
	put(",\"attack_nr\":%d",pl.attack_cn);	// who you're fighting (the server's attack target), 0 none
	put(",\"shop\":%d,\"dialog\":%d,\"look\":%d,",show_shop,
	    ((show_shop && !mobile_native_shop())||(show_wps && !mobile_native_wps())||(show_tree && !mobile_native_tree())||(!mobile_native_note() && (show_book||show_motd||show_newp||show_tuto))) ? 1 : 0,
	    show_look ? 1 : 0);
	put_shop();
	put_note();
	put_wps();
	put_tree();
	put("\"toggles\":[%d,%d,%d,%d,%d],",pdata.show_proz,pdata.show_stats,pdata.hide,pdata.show_names,pdata.show_bars);
	put("\"mode\":%d,\"lock\":%d,\"log\":%d,",ui_mode,ui_lock,tlog_count);
	// the character looked at last (look_seq counts looks): portrait, rank, vitals, gear
	put("\"lk\":{\"seq\":%d,\"name\":",look_seq); put_str(look.name);
	put(",\"rank\":"); put_str(eng_rank_name(look.points));
	put(",\"badge\":%d,\"sprite\":%d,\"hp\":[%d,%d],\"end\":[%d,%d],\"mana\":[%d,%d],\"worn\":[",
	    eng_rank_sprite(look.points),look.sprite,look.a_hp,look.hp,look.a_end,look.end,look.a_mana,look.mana);
	for (n=0; n<13; n++) put("%s%d",n?",":"",look.worn[n]);
	put("]},");
	put_buffgear();
	put("\"net\":%d,\"exit\":%d}",so_net_state,do_exit);

	return out;
}

// chat lines added since 'since' (oldest first): {"n":count,"lines":[[font,"text",kind],...]}
// kind: 0 chat, 1 the first line of a notice, 2 a notice's next line
EMSCRIPTEN_KEEPALIVE const char *ui_log(int since)
{
	int n,cnt,font,kind;
	const char *t;

	begin();
	cnt=tlog_count-since;
	if (cnt<0 || since<=0) cnt=tlog_count;
	if (cnt>eng_log_size()) cnt=eng_log_size();

	put("{\"n\":%d,\"lines\":[",tlog_count);
	for (n=cnt-1; n>=0; n--) {
		t=eng_log_line(n,&font,&kind);
		if (!t) continue;
		put("%s[%d,",n==cnt-1?"":",",font); put_str(t); put(",%d]",kind);
	}
	put("]}");
	return out;
}

/* ------------------------------------------------------------ the explored map (Map panel) */

extern unsigned short xmap[];

// The explored map around the player as RGBA, size x size tiles, laid out like
// the game's minimap (dd_show_map: rows are map x, columns map y); unexplored
// tiles are transparent, the player is white in the middle. The buffer starts
// with two ints (width, height) and is reused by the next call.
/* Dragging the map (the apps' Map panel, the browser's minimap: ui_minimap_view)
   looks around: pan_col / pan_row are how far its middle is from you, in tiles
   across (map y) and down (map x). It goes back to you when you move. */
static int pan_col,pan_row,pan_x,pan_y;

static void pan_check(void)
{
	int c=(screen_renderdist/2)+(screen_renderdist/2)*screen_renderdist;

	if (!map) { pan_col=pan_row=0; return; }
	if ((pan_col || pan_row) && (map[c].x!=pan_x || map[c].y!=pan_y)) pan_col=pan_row=0;
}

// op 0: back to you; 1: the middle a tiles across and b down from you; 2: how far across; 3: how far down
EMSCRIPTEN_KEEPALIVE int ui_map_pan(int op,int a,int b)
{
	int c=(screen_renderdist/2)+(screen_renderdist/2)*screen_renderdist;

	pan_check();
	switch (op) {
	case 0:	pan_col=pan_row=0; return 0;
	case 1:
		if (!map) return 0;
		pan_x=map[c].x; pan_y=map[c].y;
		// the middle stays on the map
		pan_col=a<-pan_y ? -pan_y : a>MAPY_MAX-1-pan_y ? MAPY_MAX-1-pan_y : a;
		pan_row=b<-pan_x ? -pan_x : b>MAPX_MAX-1-pan_x ? MAPX_MAX-1-pan_x : b;
		return 1;
	case 2:	return pan_col;
	case 3:	return pan_row;
	}
	return 0;
}

static unsigned char *minimap_at(int size,int dcol,int drow);

EMSCRIPTEN_KEEPALIVE unsigned char *ui_minimap(int size) { return minimap_at(size,0,0); }

// the map that can be dragged: ui_minimap, its middle moved by ui_map_pan
EMSCRIPTEN_KEEPALIVE unsigned char *ui_minimap_view(int size)
{
	pan_check();
	return minimap_at(size,pan_col,pan_row);
}

static unsigned char *minimap_at(int size,int dcol,int drow)
{
	static unsigned char *buf=NULL;
	static int cap=0;
	int c,x0,y0,i,j,mx,my,need;
	unsigned short v;
	unsigned char *p;

	if (!map || size<16 || size>1024) return NULL;
	need=8+size*size*4;
	if (need>cap) {
		free(buf);
		buf=malloc(need);
		cap=buf ? need : 0;
		if (!buf) return NULL;
	}
	((int*)buf)[0]=size;
	((int*)buf)[1]=size;

	c=(screen_renderdist/2)+(screen_renderdist/2)*screen_renderdist;	// the player
	x0=map[c].x+drow-size/2;
	y0=map[c].y+dcol-size/2;
	for (i=0; i<size; i++) {
		p=buf+8+i*size*4;
		for (j=0; j<size; j++,p+=4) {
			mx=x0+i; my=y0+j;
			if (mx<0 || my<0 || mx>=MAPX_MAX || my>=MAPY_MAX || !(v=xmap[my+mx*MAPX_MAX])) {
				p[0]=p[1]=p[2]=p[3]=0;
				continue;
			}
			p[0]=(unsigned char)(((v>>11)&31)*255/31);
			p[1]=(unsigned char)(((v>>5)&63)*255/63);
			p[2]=(unsigned char)((v&31)*255/31);
			p[3]=255;
		}
	}
	return buf;
}

/* ------------------------------------------------------------ map: what is under the finger */

// same tile math as mouse_mapbox() in inter.c; returns the map index or -1
static int map_tile(int x,int y,int *tx,int *ty)
{
	int mx,my,dd=(screen_renderdist-screen_viewsize)/2;

	x+=176-16; y+=8;
	if (screen_windowed==1) { y+=4; x+=4; }

	mx=2*y+x-(screen_tileyoff*2)-screen_tilexoff+((screen_renderdist-34)/2*32);
	my=x-2*y+(screen_tileyoff*2)-screen_tilexoff+((screen_renderdist-34)/2*32);
	if (mx<0 || my<0) return -1;
	mx/=32; my/=32;

	if (mx<dd+3 || mx>screen_renderdist-dd-view_subedges-3) return -1;
	if (my<dd+view_subedges+3 || my>screen_renderdist-dd-3) return -1;
	*tx=mx; *ty=my;
	return mx+my*screen_renderdist;
}

// The playfield, the tiles map_tile() accepts, as a diamond on the game
// screen: x/y of the top, right, bottom and left corners (map_tile() solved
// for x and y). mobile.c blacks out the map beyond it.
static void tiles_diamond(int a,int b,int c,int d,float *x,float *y);

void mobile_view_diamond(float *x,float *y)
{
	int dd=(screen_renderdist-screen_viewsize)/2;

	tiles_diamond(dd+3,screen_renderdist-dd-view_subedges-3,dd+view_subedges+3,screen_renderdist-dd-3,x,y);
}

// map tiles a..b across, c..d down, as a diamond on the game screen
static void tiles_diamond(int a,int b,int c,int d,float *x,float *y)
{
	int w4=(screen_windowed==1) ? 4 : 0,i;
	int p=(screen_renderdist-34)/2*32;
	float mx[4]={32*a,32*(b+1),32*(b+1),32*a},my[4]={32*(d+1),32*(d+1),32*c,32*c};

	for (i=0; i<4; i++) {
		x[i]=(mx[i]+my[i])/2+screen_tilexoff-p-(176-16)-w4;
		y[i]=(mx[i]-my[i])/4+screen_tileyoff-8-w4;
	}
}

// the neighbour search order mouse_mapbox() uses to find a character / item near the click
static const signed char nb[25][2]={
	{0,0},{1,-1},{2,-2},{1,0},{0,1},{-1,0},{0,-1},{1,1},{-1,1},{-1,-1},{2,0},{0,2},{-2,0},
	{0,-2},{1,2},{-1,2},{1,-2},{-1,-2},{2,1},{-2,1},{2,-1},{-2,-1},{2,2},{-2,2},{-2,-2}
};

static int find_near(int tx,int ty,unsigned int flag)
{
	int n,x,y;

	for (n=0; n<25; n++) {
		x=tx+nb[n][0]; y=ty+nb[n][1];
		if (x<0 || y<0 || x>=screen_renderdist || y>=screen_renderdist) continue;
		if (map[x+y*screen_renderdist].flags&flag) return x+y*screen_renderdist;
	}
	return -1;
}

/* ------------------------------------------------------------ the touch target: a box on the tile aimed at */

// A finger hides what it is on, so a long press and an action button dragged
// onto the map aim a little above the finger (mobile.c: TOUCH_LIFT), and a box
// on the map shows the tile there, and who or what it reaches. When a long
// press opens its menu the target is locked: the boxes stay on it while you
// walk, and the menu's choice goes there (A_MAPLOCK), not to whatever is under
// that spot of the screen by then.

extern int xoff,yoff;		// engine.c: where the map is drawn, -176 in x (which the mouse math has) plus the scroll in a step you're taking
// Where a tile is drawn, from the middle the mouse math gives it (tile_point):
// the scroll in a step you're taking (xoff without its -176, which the mouse
// math has too), and in windowed mode copysprite() draws 4 px lower (= +2, -1 on
// the screen) where the mouse math moved 4, 4 the other way.
#define SCROLL_X (xoff+176+(screen_windowed==1 ? 6 : 0))
#define SCROLL_Y (yoff+(screen_windowed==1 ? 3 : 0))

#define AIM_LOCK_MAX 15000	// ms: a lock nothing let go of (the menu went away some other way)

static struct {
	int on;			// 1 aiming (follows the finger), 2 locked
	int tile;		// box on the tile: 0 none, 1 the target, 2 nothing to do there (a drag)
	int wx,wy;		// the tile (world)
	int item,iwx,iwy;	// an item in reach of it (as mouse_mapbox finds it), and where
	int ch,ch_nr,ch_id;	// someone in reach of it, who
	unsigned int t;		// locked when
} aim;

// the map index of a world tile in sight, -1 none
static int find_world(int wx,int wy)
{
	int m;

	if (!map) return -1;
	for (m=0; m<screen_renderdist*screen_renderdist; m++) if (map[m].x==wx && map[m].y==wy) return m;
	return -1;
}

static int find_char(int nr,int id)
{
	int m;

	if (!map || !nr) return -1;
	for (m=0; m<screen_renderdist*screen_renderdist; m++)
		if ((map[m].flags&ISCHAR) && map[m].ch_nr==nr && map[m].ch_id==id) return m;
	return -1;
}

// the middle of a map tile on the game screen as the mouse sees it (map_tile() solved for x and y)
static void tile_point(int m,int *gx,int *gy)
{
	int tx=m%screen_renderdist,ty=m/screen_renderdist,w4=(screen_windowed==1) ? 4 : 0;
	int p=(screen_renderdist-34)/2*32,mx=32*tx+16,my=32*ty+16;

	*gx=(mx+my)/2+screen_tilexoff-p-(176-16)-w4;
	*gy=(mx-my)/4+screen_tileyoff-8-w4;
}

// The tile drawn under a game screen point. The mouse math is a little off from
// the drawing (SCROLL_X / SCROLL_Y); this isn't, so it's the tile you see there.
static int tile_at(int gx,int gy,int *tx,int *ty)
{
	return map ? map_tile(gx-SCROLL_X,gy-SCROLL_Y,tx,ty) : -1;
}

static int self_tile(int m)
{
	return m==(screen_renderdist/2)+(screen_renderdist/2)*screen_renderdist;
}

void mobile_aim_off(void)
{
	aim.on=0;
}

// Aim at a window point (css px, already above the finger) for a long press:
// the tile, and the character and item in reach of it. Returns 0 off the map.
int mobile_aim(float x,float y)
{
	extern HWND desk_hwnd;
	int gx,gy,m,tx,ty,c,i;

	aim.on=0;
	if (!mobile_map_point(x,y,&gx,&gy) || (m=tile_at(gx,gy,&tx,&ty))<0) return 0;

	aim.on=1; aim.tile=1;
	aim.wx=map[m].x; aim.wy=map[m].y;
	c=find_near(tx,ty,ISCHAR);
	aim.ch=c>=0;
	if (c>=0) { aim.ch_nr=map[c].ch_nr; aim.ch_id=map[c].ch_id; }
	i=find_near(tx,ty,ISITEM);
	aim.item=i>=0;
	if (i>=0) { aim.iwx=map[i].x; aim.iwy=map[i].y; }

	tile_point(m,&gx,&gy);
	MainWndProc(desk_hwnd,WM_MOUSEMOVE,0,MAKELPARAM(gx,gy));	// the game's own hover follows too
	return 1;
}

// Boxes to draw on the map (mobile.c): the middle of each on the game screen as
// drawn this frame, and what it is: 0 the tile, 1 locked tile, 2 someone,
// 3 an item, 4 nothing to do there. Returns how many.
int mobile_aim_boxes(float *gx,float *gy,int *kind,int max)
{
	int n=0,m,x,y;

	if (aim.on==2 && GetTickCount()-aim.t>AIM_LOCK_MAX) aim.on=0;
	if (!aim.on || !map) return 0;

	if (aim.tile && (m=find_world(aim.wx,aim.wy))>=0 && n<max) {
		tile_point(m,&x,&y);
		gx[n]=x+SCROLL_X; gy[n]=y+SCROLL_Y; kind[n]=aim.tile==2 ? 4 : aim.on==2 ? 1 : 0; n++;
	}
	if (aim.item && (aim.iwx!=aim.wx || aim.iwy!=aim.wy || !aim.tile) && (m=find_world(aim.iwx,aim.iwy))>=0 && n<max) {
		tile_point(m,&x,&y);
		gx[n]=x+SCROLL_X; gy[n]=y+SCROLL_Y; kind[n]=3; n++;
	}
	if (aim.ch && (m=find_char(aim.ch_nr,aim.ch_id))>=0 && !self_tile(m) && n<max) {
		tile_point(m,&x,&y);
		gx[n]=x+SCROLL_X+map[m].obj_xoff; gy[n]=y+SCROLL_Y+map[m].obj_yoff; kind[n]=2; n++;
	}
	return n;
}

// long press on the map (mobile.c), held on the target mobile_aim() found:
// lock it, and offer the actions that apply there. x/y: the finger (the menu goes around it).
void mobile_map_longpress(float x,float y)
{
	int m,c=-1,i=-1,gx=0,gy=0;

	if (!aim.on || !map) return;
	m=find_world(aim.wx,aim.wy);
	if (m<0) { aim.on=0; return; }
	if (aim.ch) c=find_char(aim.ch_nr,aim.ch_id);
	if (aim.item) i=find_world(aim.iwx,aim.iwy);
	aim.on=2; aim.t=GetTickCount();
	tile_point(m,&gx,&gy);

	begin();
	put("{\"tile\":1,\"wx\":%d,\"wy\":%d,\"holding\":%d",aim.wx,aim.wy,pl.citem!=0);
	if (c>=0) {
		put(",\"ch\":{\"name\":"); put_str(real_name(map[c].ch_nr,map[c].ch_id));
		put(",\"nr\":%d,\"selected\":%d,\"self\":%d}",map[c].ch_nr,map[c].ch_nr==selected_char,self_tile(c));
	}
	if (i>=0 && (map[i].flags&ISITEM)) put(",\"item\":{\"usable\":%d,\"sprite\":%d}",(map[i].flags&ISUSABLE) ? 1 : 0,map[i].it_sprite);
	put("}");
	touch_map_menu(x,y,gx,gy,out);
}

// A_MAPLOCK: a choice from the long press menu, made on the locked target
// wherever it is now: someone (Ctrl / Alt), the item (Shift) or the tile.
// c<0 lets go of the lock without doing anything (the menu closed).
// gx/gy: where the tile was when the menu opened, if nothing is locked any more.
static void map_locked(int gx,int gy,int c)
{
	int m=-1,mods;

	if (c<0) { if (aim.on==2) aim.on=0; return; }
	mods=c&255;
	if (aim.on==2) {
		aim.on=0;
		if (mods&(2|4)) m=aim.ch ? find_char(aim.ch_nr,aim.ch_id) : -1;
		else if ((mods&1) && aim.item) m=find_world(aim.iwx,aim.iwy);
		else m=find_world(aim.wx,aim.wy);
		if (m<0) { tlog("Out of sight now.",0); return; }
		tile_point(m,&gx,&gy);
	}
	mobile_click(gx,gy,c>>8,mods);
}

// map taps: apply the current mode chip
int mobile_tap_mods(void)
{
	int m=ui_mode;

	if (!ui_lock) ui_mode=0;
	return m;
}

/* ------------------------------------------------------------ drag an action button onto the map */

static int cursor_drag;	// an action button is being dragged over the map (ui_drag)

// kind: 1 = Select (Alt-click), 2 = Use (Shift-click), 3 = Attack / Give (Ctrl-click)
// phase: 0 = moving (the game highlights the target; returns what is there),
//        1 = released (sends the click), 2 = cancelled
// kind 1 Select, 2 Use, 3 Attack / Give, 4 Blast (the Attack button switched to
// Blast: letting go on someone selects them, never unselects, and the app casts)
EMSCRIPTEN_KEEPALIVE const char *ui_drag(int kind,float x,float y,int phase)
{
	extern HWND desk_hwnd;
	int mods=kind==1 || kind==4 ? 4 : kind==2 ? 1 : 2;
	int gx,gy,m=-1,tx,ty,c=-1,i=-1;

	begin();
	aim.on=0;
	cursor_drag=phase==0;	// the cursor's box waits until the drag ends
	if (phase==2 || !map) {
		mobile_drag_mods=0;
		put("{}");
		return out;
	}

	// x/y is the finger: aim above it, where you can see (as a long press does)
	y-=TOUCH_LIFT;
	if (mobile_map_point(x,y,&gx,&gy)) m=tile_at(gx,gy,&tx,&ty);
	if (m>=0) {
		tile_point(m,&gx,&gy);	// the tile's middle: the game finds the same one there
		if (kind!=2) c=find_near(tx,ty,ISCHAR);
		else i=find_near(tx,ty,ISITEM);
	}

	if (phase==1) {
		mobile_drag_mods=0;
		if (kind==4) {
			if (c>=0 && self_tile(c)) c=-1;	// not yourself
			if (c>=0) selected_char=map[c].ch_nr;
			put("{\"sent\":%d}",c>=0);
		} else {
			if (m>=0) ui_queue(1 /* A_MAP */,gx,gy,mods);
			put("{\"sent\":%d}",m>=0);
		}
		return out;
	}

	// hover there with the modifier held: the game draws its own highlight,
	// and a box shows what letting go would go for
	mobile_drag_mods=m>=0 ? mods : 0;
	if (m>=0) {
		MainWndProc(desk_hwnd,WM_MOUSEMOVE,0,MAKELPARAM(gx,gy));
		aim.on=1;
		aim.wx=map[m].x; aim.wy=map[m].y;
		aim.ch=c>=0 && !(kind!=1 && self_tile(c));
		if (aim.ch) { aim.ch_nr=map[c].ch_nr; aim.ch_id=map[c].ch_id; }
		aim.item=i>=0;
		if (aim.item) { aim.iwx=map[i].x; aim.iwy=map[i].y; }
		aim.tile=aim.ch || aim.item ? 0 : kind==2 && pl.citem ? 1 : 2;	// a drop goes on the tile itself
	}

	put("{\"map\":%d,\"holding\":%d,\"ax\":%.1f,\"ay\":%.1f",m>=0,pl.citem!=0,x,y);
	if (c>=0) {
		put(",\"ch\":{\"name\":"); put_str(real_name(map[c].ch_nr,map[c].ch_id));
		put(",\"selected\":%d,\"self\":%d}",map[c].ch_nr==selected_char,self_tile(c));
	}
	if (i>=0) put(",\"item\":{\"usable\":%d,\"sprite\":%d}",(map[i].flags&ISUSABLE) ? 1 : 0,map[i].it_sprite);
	put("}");
	return out;
}

/* ------------------------------------------------------------ the iPad's touchpad: a cursor on the map */

// An iPad held sideways can play like the desktop (the app's Settings): a
// touchpad beside the map moves a cursor over it, a tap on the pad is a left
// click there and a double tap a right click, with Shift / Ctrl / Alt from
// buttons. The cursor is a window point (points); the box shows the tile under
// it, and the game's own hover follows it with the modifiers held, as the
// desktop's mouse does.

static struct {
	int on;
	float x,y;	// window points
	int mods;	// Shift 1, Ctrl 2, Alt 4 held
} cursor;

void mobile_window_point(int gx,int gy,float *x,float *y);

// is this window point on the playfield (and not under a game window)?
EMSCRIPTEN_KEEPALIVE int ui_cursor_ok(float x,float y)
{
	int gx,gy,tx,ty;

	return map && mobile_map_point(x,y,&gx,&gy) && tile_at(gx,gy,&tx,&ty)>=0;
}

// how many looks a right click on the map has sent (inter.c): one that sent none looked at nothing
EMSCRIPTEN_KEEPALIVE int ui_map_looks(void)
{
	return map_looks;
}

// where you stand, in the window: where the cursor starts
EMSCRIPTEN_KEEPALIVE void ui_cursor_home(float *x,float *y)
{
	int gx,gy,c=screen_renderdist/2;

	tile_point(c+c*screen_renderdist,&gx,&gy);
	mobile_window_point(gx+SCROLL_X,gy+SCROLL_Y,x,y);
}

// every frame (mobile.c), unless a finger is on the map: the box and the
// game's hover stay on what is under the cursor while the map moves under it
void mobile_cursor_tick(void)
{
	if (!cursor.on || cursor_drag || aim.on==2) return;	// a drag, or a long press locked its target
	mobile_drag_mods=cursor.mods;
	mobile_aim(cursor.x,cursor.y);
}

// the cursor at x/y with these modifiers held; on=0 takes it away
EMSCRIPTEN_KEEPALIVE void ui_cursor(int on,float x,float y,int mods)
{
	int was=cursor.on;

	cursor.on=on; cursor.x=x; cursor.y=y; cursor.mods=mods;
	if (on) mobile_cursor_tick();
	else if (was) {
		if (aim.on==1) aim.on=0;
		mobile_drag_mods=0;
	}
}

// a click where the cursor is (right: a right click) with these modifiers.
// Returns 0 if the cursor isn't on the playfield.
EMSCRIPTEN_KEEPALIVE int ui_cursor_click(int right,int mods)
{
	int gx,gy,tx,ty,m;

	if (!cursor.on || !map || !mobile_map_point(cursor.x,cursor.y,&gx,&gy) || (m=tile_at(gx,gy,&tx,&ty))<0) return 0;
	tile_point(m,&gx,&gy);	// the tile's middle: the game finds the same one there
	ui_queue(1 /* A_MAP */,gx,gy,(right ? 256 : 0)|(mods&7));
	return 1;
}

/* ------------------------------------------------------------ tap Select: the nearest enemy, then the next */

// The server doesn't say who is hostile, so this guesses with what the map
// packet carries: someone else on the playfield, not a player (orange name,
// ch_fontcolor 5), not dying, and neither of you on a no-fight tile (towns,
// shops: the server refuses the attack there anyway). Ghost Companions look
// like any other monster to the client, so they count too.
static int is_hostile(int m,int self)
{
	if (m==self) return 0;
	if (!(map[m].flags&ISCHAR) || !map[m].ch_nr) return 0;
	if (map[m].ch_fontcolor==5) return 0;
	if (map[m].flags&DEATH) return 0;
	if (map[m].flags2&MF_NOFIGHT) return 0;
	return 1;
}

// the nearest one is_hostile() takes, not your companion: its character number, 0 none
static int nearest_enemy(void)
{
	int x,y,m,d,dd,cx,self,best=0,bd=0;

	if (!map) return 0;
	cx=screen_renderdist/2;
	self=cx+cx*screen_renderdist;
	dd=(screen_renderdist-screen_viewsize)/2;
	if (map[self].flags2&MF_NOFIGHT) return 0;
	for (y=dd+view_subedges+3; y<=screen_renderdist-dd-3; y++) {
		for (x=dd+3; x<=screen_renderdist-dd-view_subedges-3; x++) {
			m=x+y*screen_renderdist;
			if (!is_hostile(m,self) || is_gc(m)) continue;
			d=(x-cx)*(x-cx)+(y-cx)*(y-cx);
			if (!best || d<bd) { best=map[m].ch_nr; bd=d; }
		}
	}
	return best;
}

#define TMAX 128

static unsigned short tseen[TMAX];	// already picked in this round of taps
static int tseen_n=0,tlast=0;

static int was_seen(int nr)
{
	int n;

	for (n=0; n<tseen_n; n++) if (tseen[n]==nr) return 1;
	return 0;
}

static void mark_seen(int nr)
{
	if (tseen_n>=TMAX) tseen_n=0;
	tseen[tseen_n++]=nr;
}

// Each tap selects the nearest enemy not picked yet in this round; when all
// of them have been, the round starts over. Selecting someone else (drag,
// map), or the target dying or leaving the screen, starts a new round too.
// Returns {"count":enemies on screen,"rank":1 = the nearest,"name":...}.
EMSCRIPTEN_KEEPALIVE const char *ui_target_next(void)
{
	int nr[TMAX],d2[TMAX],cnt=0;
	int dd,x,y,m,n,best=-1,rank,pass,self,cx;

	begin();
	if (!map) { put("{\"count\":0}"); return out; }

	cx=screen_renderdist/2;
	self=cx+cx*screen_renderdist;
	dd=(screen_renderdist-screen_viewsize)/2;

	// standing on a no-fight tile: you can't attack anyone from here
	if (!(map[self].flags2&MF_NOFIGHT)) {
		// the tiles map_tile() accepts: the playfield, not the black beyond it
		for (y=dd+view_subedges+3; y<=screen_renderdist-dd-3; y++) {
			for (x=dd+3; x<=screen_renderdist-dd-view_subedges-3; x++) {
				m=x+y*screen_renderdist;
				if (!is_hostile(m,self) || is_gc(m) || cnt>=TMAX) continue;
				nr[cnt]=map[m].ch_nr;
				d2[cnt]=(x-cx)*(x-cx)+(y-cx)*(y-cx);
				cnt++;
			}
		}
	}

	if (!cnt) { put("{\"count\":0}"); return out; }

	if (!selected_char || selected_char!=tlast) {
		// a new round: the nearest, but not the one already selected
		tseen_n=0;
		if (selected_char) mark_seen(selected_char);
	}

	for (pass=0; pass<2; pass++) {
		best=-1;
		for (n=0; n<cnt; n++) {
			if (was_seen(nr[n])) continue;
			if (best<0 || d2[n]<d2[best]) best=n;
		}
		if (best>=0) break;
		// everyone picked: start over, after the current one
		tseen_n=0;
		if (selected_char && cnt>1) mark_seen(selected_char);
	}
	if (best<0) best=0;	// the only one there

	selected_char=tlast=nr[best];
	mark_seen(nr[best]);

	for (rank=1,n=0; n<cnt; n++) if (d2[n]<d2[best]) rank++;

	put("{\"count\":%d,\"rank\":%d,\"name\":",cnt,rank);
	put_str(char_name(selected_char));
	put("}");
	return out;
}

/* ------------------------------------------------------------ actions */

enum {
	A_MAP=1,	// a=gx b=gy c=(right<<8)|mods
	A_INV,		// a=slot b=action
	A_WORN,		// a=slot b=action
	A_GOLD,		// a=0..2 (10000/1000/100 gold), a=3 b=any amount in silver (the bag's gold and silver fields)
	A_TRASH,
	A_GEARSWAP,
	A_STAT,		// a=row (0-4 attributes, 5 hp, 6 mana, 100+skill index) b=+1/-1 c=times
	A_UPDATE,
	A_SKILL,	// a=skill index b=0 use / 1 describe+select for shortcut / 2 use on whoever is selected, else your attack target (Blast)
	A_XBUTTON,	// a=0..19 b=0 use / 1 assign or explain
	A_BUTTON,	// a=button_command number (modes, toggles, exit, skill tree)
	A_MODE,		// a=mode b=lock
	A_UNTARGET,
	A_ATTRINFO,	// a=row
	A_KEY,		// a=VK code
	A_SHOP,		// a=shop / grave slot b=0 buy or take (sells / drops what you hold) / 1 look / 2 buy ten
	A_DEPOT,	// a=slot on the current depot page b=0 take or put down what you hold / 1 look
	A_DEPOTPAGE,	// a=0..7
	A_QSHOP,	// a=backpack slot: sell it to the shop / put it in the depot
	A_SHOPCLOSE,
	A_NOTE,		// a=0 close / 1 OK / 2 start the tutorial (new player notice) / 3 previous page / 4 next page
	A_PENTS,	// ask for the pentagram solve count (the character panel opened)
	A_XUSE,		// a=a spell button's skill number: use it (the app's extra buttons; as button_command() 16-35)
	A_WPS,		// a=waypoint nr b=0 travel / 1 where it goes
	A_WPSCLOSE,
	A_SELECTGC,	// select your Ghost Companion
	A_PENT,		// a=x b=y (world): use the pentagram there (ui_pent_next() queues it)
	A_QUESTS,	// read the quest list again (the Quests tab opened)
	A_MAPLOCK,	// as A_MAP, on what the long press locked (map_locked); c<0 lets go of the lock
	A_META,		// ask the server for the meta stats' names and descriptions (the Combat tab opened)
	A_LOOKCHAR,	// look at the selected character (the target pill's 🔍): by number, wherever they are
	A_SMITH,	// a=blacksmith slot 0-3 or button 4-6 (put_shop) b=0 put down what you hold / press / 1 look, explain / 2 take back
	A_SMITHPUT,	// a=backpack slot: hand it to the blacksmith (smith_put)
	A_POLES,	// a=1 read the poles and shrines again (Refresh), 0 unless read in the last minute (the tab opened), 2 quietly at login (poles_request)
	A_TREE,		// a=1 open the class skill tree / 2 the contract tree (the other one when that has no points) / 0 close
	A_TREEDO,	// a=node 0-11 of the open tree b=0 allocate (corrupt, holding a corruptor) / 1 describe in the chat / 2 de-allocate (1000G)
	A_BULKSELL,	// a, b=backpack slots to sell to the open shop, one bit each (a: 0-29, b: 30-59); both 0 stops (bulksell_start)
	A_BANK,		// a=0 open the depot / 1 deposit / 2 withdraw / 3 sort the depot / 4 read it all again b=account (ui_state's bank; 0 you) c=silver (bank_do)
};

/* ------------------------------------------------------------ respell macros */

// The app's macro buttons (ui_macro: the player sets each one's skills, their
// order and who they're cast on) and the extra spell buttons set to a macro
// (skill 300 + a number, the built-in ones below). A macro casts its skills one
// after another. The
// server keeps a single "skill to do next" per character, so a second cast sent
// before the first is done would replace it: each step waits until the cast
// went off (Skill Exhaustion shows up among your buffs) and the exhaustion has
// worn off, then sends the next. A cast that fails (no mana, out of range)
// leaves no exhaustion; after a while the macro moves on. One that lost its
// focus ("You lost your focus!", the 5% fail) is cast again, up to MACRO_RETRIES times.
// The companion macros select your Ghost Companion first (gc_select).

#define MACRO_MAX	12	// skills in one macro

#define SK_MSHIELD_	11
#define SK_PROTECT_	17
#define SK_ENHANCE_	18
#define SK_BLESS_	21
#define SK_HEAL_	26
#define SK_REPAIR_	13
#define SK_LIGHT_	50	// everyone can cast it, learned or not (Server/driver.c)
#define SK_HASTE_	47
#define BUF_SPR_EXHAUST_ 97
#define BUF_SPR_PROTECT_ 86
#define BUF_SPR_ENHANCE_ 87

#define MACRO_TIMEOUT	2500	// ms to wait for a cast to go off
#define MACRO_SETTLE	150	// ms after the exhaustion ends, before the next cast
#define MACRO_RETRIES	3	// casts of one buff that lost focus, before moving on

enum { MACRO_SELF, MACRO_OTHER, MACRO_GC, MACRO_GCHEAL, MACRO_COUNT };

static const int macro_skills[MACRO_COUNT][MACRO_MAX+1]={
	{ SK_BLESS_, SK_PROTECT_, SK_ENHANCE_, SK_HASTE_, SK_MSHIELD_, 0 },	// self: the self-only buffs too
	{ SK_BLESS_, SK_PROTECT_, SK_ENHANCE_, 0 },				// on your target
	{ SK_BLESS_, SK_PROTECT_, SK_ENHANCE_, 0 },				// on your Ghost Companion
	{ SK_HEAL_, 0 },							// heal your Ghost Companion
};

static struct {
	int on;
	int list[MACRO_MAX],count;	// the skill numbers, in order
	int target;		// character nr; 0 = yourself
	int step;		// index into list
	int sent;		// a cast is out, waiting for it
	int saw_exhaust;	// ...and its exhaustion showed up
	int retries;		// this step lost its focus and was sent again
	unsigned int t;		// when the cast was sent / the exhaustion ended
	int before[2];		// Protect / Enhance on you just before a Bless on yourself (buff_left)
	int unselect;		// when it's done, select no one
} mac;

// The Book of the Bishop makes Bless cast Protect and Enhance as well. The
// client can't tell the book from its sprite, so it watches: when a Bless on
// yourself also refreshes your Protect or Enhance, you're wearing it, and the
// macros leave those two out. Remembered until your gear changes.
static int bishop=-1;			// -1 not known yet, 0 no, 1 yes
static int bishop_worn[20];		// the gear it was found out with
static char bishop_name[40];

static int buff_left(int sprite)	// 0 not on you, else 1..16 = how much of it is left
{
	int n;

	for (n=0; n<MAXBUFFS; n++) if (pl.spell[n]==sprite) return pl.active[n] ? pl.active[n] : 1;
	return 0;
}

static int exhausted(void)
{
	return buff_left(BUF_SPR_EXHAUST_)!=0;
}

static void bishop_check_gear(void)
{
	if (memcmp(bishop_worn,pl.worn,sizeof(bishop_worn)) || strcmp(bishop_name,pl.name)) bishop=-1;
}

// the Bless on yourself just went off: did Protect or Enhance come with it?
static void bishop_learn(void)
{
	int p=buff_left(BUF_SPR_PROTECT_),e=buff_left(BUF_SPR_ENHANCE_);

	if ((p && p>mac.before[0]) || (e && e>mac.before[1])) bishop=1;
	else if (mac.before[0]>=16 && mac.before[1]>=16) return;	// both were fresh already: can't tell
	else bishop=0;
	memcpy(bishop_worn,pl.worn,sizeof(bishop_worn));
	strcpy(bishop_name,pl.name);
}

// cast these skills (server skill numbers) one after another on target (0 yourself)
static void macro_begin(int target,const int *list,int count,int unselect)
{
	int n,known=0;

	if (count>MACRO_MAX) count=MACRO_MAX;
	for (n=0; n<count; n++) if (list[n]==SK_LIGHT_ || (list[n]>=0 && list[n]<MAXSKILL && pl.skill[list[n]][0])) known++;
	if (!known) { xlog(0,"You don't know any of this macro's skills."); return; }
	memset(&mac,0,sizeof(mac));
	memcpy(mac.list,list,count*sizeof(int));
	mac.count=count;
	mac.on=1;
	mac.target=target;
	mac.unselect=unselect;
	mac.t=GetTickCount();
}

// who it selects first: 0 yourself, 1 no one (your target as it is), 2 your Ghost
// Companion, 3 the nearest enemy; unselect: select no one when it's done
static void macro_run(int who,int unselect,const int *list,int count)
{
	int c;

	if (count>MACRO_MAX) count=MACRO_MAX;
	if (!count) return;
	if (who==1 && !selected_char) { xlog(0,"You have no one selected."); return; }
	if (who==2 || who==3) {
		memcpy(pend.list,list,count*sizeof(int));
		pend.n=count;
		pend.unselect=unselect;
		if (who==2) gc_select(1); else enemy_select(1);
		return;
	}
	if (who==0) {
		if (map) { c=screen_renderdist/2; selected_char=map[c+c*screen_renderdist].ch_nr; }
		macro_begin(0,list,count,unselect);
		return;
	}
	macro_begin(selected_char,list,count,unselect);
}

// the app's macro buttons: who and unselect (as macro_run), skills "21,17,18"
// (server skill numbers, in order)
EMSCRIPTEN_KEEPALIVE void ui_macro(int who,int unselect,const char *skills)
{
	int list[MACRO_MAX],n=0;
	char *e;
	long v;

	while (skills && *skills && n<MACRO_MAX) {
		v=strtol(skills,&e,10);
		if (e==skills) { skills++; continue; }
		list[n++]=(int)v;
		skills=e;
	}
	macro_run(who,unselect,list,n);
}

// an extra spell button set to a built-in macro (300 + its number)
static void macro_start(int macro)
{
	int n;

	if (macro<0 || macro>=MACRO_COUNT) return;
	for (n=0; macro_skills[macro][n]; n++) ;
	macro_run(macro==MACRO_SELF ? 0 : macro==MACRO_OTHER ? 1 : 2,0,macro_skills[macro],n);
}

// leave a step out: a skill you don't know, or a buff the Bishop's Bless already cast
static int macro_skip(int sk)
{
	if (sk==SK_LIGHT_) return 0;
	if (sk<0 || sk>=MAXSKILL || pl.skill[sk][0]==0) return 1;
	if (bishop==1 && (sk==SK_PROTECT_ || sk==SK_ENHANCE_)) return 1;
	return 0;
}

static int bg_ready(int sk,unsigned int now);

static void macro_tick(void)
{
	unsigned int now=GetTickCount();
	int sk;

	if (!mac.on) return;

	if (mac.sent) {
		if (exhausted()) {
			if (!mac.saw_exhaust && mac.target==0 && mac.list[mac.step]==SK_BLESS_) bishop_learn();
			mac.saw_exhaust=1; mac.t=now;
			return;
		}
		if (mac.saw_exhaust) {			// it went off and the exhaustion is over
			if (now-mac.t<MACRO_SETTLE) return;
		} else if (now-mac.t<MACRO_TIMEOUT) return;	// not gone off yet
		mac.sent=0; mac.saw_exhaust=0;
		mac.step++; mac.retries=0;
	}

	if (exhausted()) return;			// from something cast before the macro

	// the next buff this character knows, cast in the buff gear (bg_ready), where
	// the Bishop's Bless may leave some out (bishop_check_gear: the gear it was found out in)
	while (mac.step<mac.count && macro_skip(mac.list[mac.step])) mac.step++;
	if (mac.step<mac.count) {
		if (!bg_ready(mac.list[mac.step],now)) return;
		bishop_check_gear();
		while (mac.step<mac.count && macro_skip(mac.list[mac.step])) mac.step++;
	}
	if (mac.step>=mac.count) {
		mac.on=0;
		if (mac.unselect) selected_char=0;
		return;
	}
	sk=mac.list[mac.step];

	if (sk==SK_BLESS_ && mac.target==0) {
		mac.before[0]=buff_left(BUF_SPR_PROTECT_);
		mac.before[1]=buff_left(BUF_SPR_ENHANCE_);
	}

	cmd3(CL_CMD_SKILL,sk,mac.target,1);
	mac.sent=1;
	mac.t=now;
}

/* ------------------------------------------------------------ buff gear: swap to it to cast buffs */

// The server keeps two gear sets: the one you wear and one in storage, and its
// swap (CL_CMD_INV 9 1, Server do_swap_gear) trades every slot but the charms.
// It never says which of the two you have on, so the client tells them apart by
// their sprites: Settings' "Save buff gear" (ui_buffgear_learn) notes what you
// wear as the buff gear, swaps, notes the other set and swaps back. Only the
// slots where the two differ count; whichever set matches more of them is on.
//
// With it switched on, respell macros swap to the buff gear
// before they cast one of the buffs in bg_skill (bg_ready), and once nothing
// more is to be cast (BG_LINGER later) swap back to the other set. Anything else
// (Heal, Light, curses...) is cast in whatever you have on. A swap that doesn't show within BG_WAIT is sent once more,
// then given up: the casts go ahead in the gear you have on for a while (BG_FAILWAIT).
// After each swap the set you're in is noted again, so the sprites follow your
// gear as it changes.

#define BG_SLOTS	12	// worn slots 0-11; the charms (WN_CHARM, 12) aren't swapped
#define BG_WAIT		2500	// ms for the other set to show after a swap
#define BG_TRIES	1	// swaps sent again when it didn't show
#define BG_SETTLE	300	// ms after the gear first changes, for the rest of the set to come in
#define BG_LINGER	1000	// ms with nothing wanting the buff gear, before swapping back
#define BG_FAILWAIT	15000	// ms casting without swapping, after a swap that didn't go through

static struct {
	int on;			// Settings' switch
	int have;		// both sets are known
	int set[2][BG_SLOTS];	// the sprites of 0 the buff gear, 1 the other set
	char who[sizeof(pl.name)];	// the character they're for
	int learn;		// "Save buff gear": 1 swapped to the other set, 2 swapped back
	int swapping;		// a swap is out, waiting for the gear to change
	int to;			// ...to set 0 / 1 (-1 not known)
	int tries;
	int before[BG_SLOTS];	// what you wore when it went out
	unsigned int t;		// when it went out
	unsigned int seen;	// when the gear first changed (0 not yet)
	int in;			// the buff gear was put on to cast: swap back when done
	unsigned int used;	// when a cast last wanted it
	unsigned int fail_t;	// when a swap last didn't go through (0 never)
	int warned;		// told that the sets can't be told apart
} bg={0,0,{{0}},"",0,0,-1};


static int bg_slot(int n) { return n!=WN_CHARM; }

// a character logged in: another's sets don't apply (the app sends its own, ui_buffgear)
static void bg_who(void)
{
	if (!pl.name[0] || !strncmp(bg.who,pl.name,sizeof(bg.who))) return;
	memset(&bg,0,sizeof(bg));
	bg.to=-1;
	memcpy(bg.who,pl.name,sizeof(bg.who));
}

static int bg_distinct(void)
{
	int n;
	for (n=0; n<BG_SLOTS; n++) if (bg_slot(n) && bg.set[0][n]!=bg.set[1][n]) return 1;
	return 0;
}

// 0 you wear the buff gear, 1 the other set, -1 can't tell / not known
static int bg_which(void)
{
	int n,a=0,b=0;

	if (!bg.have) return -1;
	for (n=0; n<BG_SLOTS; n++) {
		if (!bg_slot(n) || bg.set[0][n]==bg.set[1][n]) continue;
		if (pl.worn[n]==bg.set[0][n]) a++;
		else if (pl.worn[n]==bg.set[1][n]) b++;
	}
	return a>b ? 0 : b>a ? 1 : -1;
}

static void bg_note(int s)
{
	int n;
	for (n=0; n<BG_SLOTS; n++) bg.set[s][n]=bg_slot(n) ? pl.worn[n] : 0;
}

static void bg_swap(int to,unsigned int now)
{
	int n;

	for (n=0; n<BG_SLOTS; n++) bg.before[n]=pl.worn[n];
	cmd3(CL_CMD_INV,9,1,selected_char);
	bg.swapping=1; bg.to=to; bg.t=now; bg.seen=0;
}

static int bg_changed(void)
{
	int n;
	for (n=0; n<BG_SLOTS; n++) if (bg_slot(n) && pl.worn[n]!=bg.before[n]) return 1;
	return 0;
}

// a macro's cast is out
static int bg_casting(void) { return mac.on; }

// the buffs it swaps for: Bless, Protect, Enhance, Magic Shield, Haste, Pulse
// (not Heal, nor Light: not worth two swaps)
static int bg_skill(int sk)
{
	return sk==SK_BLESS_ || sk==SK_PROTECT_ || sk==SK_ENHANCE_ || sk==SK_MSHIELD_ || sk==SK_HASTE_ || sk==43;	// 43 Pulse
}

// skill sk is about to be cast: 1 cast it now, 0 not yet (on its way into the buff gear)
static int bg_ready(int sk,unsigned int now)
{
	int w;

	bg_who();
	if (bg.learn) return 0;			// "Save buff gear" is swapping
	if (!bg.on || !bg.have || !bg_skill(sk)) return 1;
	bg.used=now;
	if (bg.swapping) return 0;
	if (bg.fail_t && now-bg.fail_t<BG_FAILWAIT) return 1;
	w=bg_which();
	if (w==0) return 1;
	if (w<0) {
		if (!bg.warned) xlog(0,"Buff gear: can't tell which gear set you're wearing. Save your buff gear again in Settings.");
		bg.warned=1;
		return 1;
	}
	bg.warned=0;
	bg.in=1;
	bg_swap(0,now);
	return 0;
}

static void bg_tick(void)
{
	unsigned int now=GetTickCount();

	bg_who();
	if (!pl.name[0] || so_net_state) { bg.swapping=bg.learn=bg.in=0; return; }

	if (bg.swapping) {
		if (bg.seen || bg_changed()) {
			if (!bg.seen) bg.seen=now ? now : 1;
			if (now-bg.seen<BG_SETTLE) return;	// the whole set may take more than one update
			bg.swapping=0; bg.tries=0; bg.seen=0;
			if (bg.learn==1) {	// now in the other set: note it and go back
				bg_note(1);
				bg.learn=2;
				bg_swap(0,now);
				return;
			}
			if (bg.learn==2) {
				bg.learn=0;
				bg.have=bg_distinct();
				if (!bg.have || bg_which()!=0) { bg.have=0; xlog(0,"Buff gear: your gear changed while it was being saved. Try again."); return; }
				xlog(2,"Buff gear saved: it's what you're wearing now. The other set is the one you swap to.");
				return;
			}
			if (bg.to==1) bg.in=0;
			{	// follow the gear as it changes: note the set you're in again
				int keep[BG_SLOTS];
				memcpy(keep,bg.set[bg.to],sizeof(keep));
				bg_note(bg.to);
				if (!bg_distinct() || bg_which()!=bg.to) memcpy(bg.set[bg.to],keep,sizeof(keep));
			}
			return;
		}
		if (now-bg.t<BG_WAIT) return;
		if (bg.tries<BG_TRIES) {		// not through yet (stunned?): once more
			bg.tries++;
			cmd3(CL_CMD_INV,9,1,selected_char);
			bg.t=now;
			return;
		}
		bg.swapping=0; bg.tries=0;
		if (bg.learn) {
			bg.learn=0; bg.have=0;
			xlog(0,"Buff gear: the swap didn't change anything you wear. Your other set must hold different gear (charms aren't swapped).");
			return;
		}
		bg.fail_t=now;
		bg.in=0;
		xlog(0,bg.to==0 ? "Buff gear: the swap didn't go through. Casting in the gear you have on." :
				  "Buff gear: the swap back didn't go through. Swap back yourself.");
		return;
	}

	if (!bg.in) return;
	if (pl.a_hp<=0) { bg.in=0; return; }
	if (bg_casting()) { bg.used=now; return; }
	if (now-bg.used<BG_LINGER) return;
	if (bg_which()!=0) { bg.in=0; return; }	// you swapped yourself
	bg_swap(1,now);
}

// Settings' "Save buff gear": what you wear now is the buff gear
EMSCRIPTEN_KEEPALIVE void ui_buffgear_learn(void)
{
	bg_who();
	if (!pl.name[0]) return;
	if (bg.learn || bg.swapping || bg.in || bg_casting()) { xlog(0,"Buff gear: wait until the casting is done, then save it again."); return; }
	bg_note(0);
	bg.have=0; bg.warned=0; bg.fail_t=0;
	bg.learn=1;
	xlog(1,"Buff gear: saving what you wear, swapping to your other set and back...");
	bg_swap(1,GetTickCount());
}

// from the app: on 0/1, and the sets it saved for this character
// ("buff sprites;other sprites", BG_SLOTS each; "" none known)
EMSCRIPTEN_KEEPALIVE void ui_buffgear(int on,const char *sets)
{
	int v[2*BG_SLOTS],n=0;
	char *e;

	bg_who();
	bg.on=on!=0;
	if (!bg.on) bg.in=0;
	if (!sets || bg.learn) return;
	while (*sets && n<2*BG_SLOTS) {
		v[n]=(int)strtol(sets,&e,10);
		if (e==sets) { sets++; continue; }
		n++; sets=e;
	}
	if (n<2*BG_SLOTS) { bg.have=0; return; }
	memcpy(bg.set[0],v,sizeof(bg.set[0]));
	memcpy(bg.set[1],v+BG_SLOTS,sizeof(bg.set[1]));
	bg.have=bg_distinct();
	bg.warned=0;
}

// for ui_state: [on, both sets known, wearing 1 the buff gear / 2 the other set / 0 can't tell,
// 1 saving / 2 in the buff gear to cast / 0], and the sets for the app to keep
static void put_buffgear(void)
{
	int s,n,w;

	bg_who();
	w=bg_which();
	put("\"bgear\":[%d,%d,%d,%d],\"bgear_sets\":\"",bg.on,bg.have,w<0 ? 0 : w+1,bg.learn ? 1 : bg.in ? 2 : 0);
	if (bg.have) for (s=0; s<2; s++) for (n=0; n<BG_SLOTS; n++) put("%s%d",n ? "," : s ? ";" : "",bg.set[s][n]);
	put("\",");
}

// the cast that's out lost its focus: no exhaustion comes, so send the same buff again
static void macro_lost_focus(void)
{
	if (!mac.on || !mac.sent || mac.saw_exhaust) return;
	if (mac.retries>=MACRO_RETRIES) return;	// let it time out and move on
	mac.retries++;
	mac.sent=0;	// macro_tick sends this step again
}


#define QMAX 32
static int q[QMAX][4],qn=0;

EMSCRIPTEN_KEEPALIVE void ui_queue(int op,int a,int b,int c)
{
	if (op==A_MODE) { ui_mode=a; ui_lock=b; return; }	// pure UI state, no need to wait
	if (qn<QMAX) { q[qn][0]=op; q[qn][1]=a; q[qn][2]=b; q[qn][3]=c; qn++; }
}

/* ------------------------------------------------------------ the blacksmith */

// A tap on a backpack item beside the blacksmith hands it over: the server only
// takes what you hold (Server do_blacksmith), so pick it up, put it down on the
// smith's slot and put what comes back (the item that was there, or this one if
// the smith won't take it) where it came from. A smithing stone goes on the
// stone slot; anything else on the item slot, or beside a claystone, once the
// item slot is taken, on the look-alike slot.
static void smith_put(int slot)
{
	int nr;

	if ((show_shop!=110 && show_shop!=111) || pl.citem || slot<0 || slot>=MAXITEMS || !pl.item[slot]) return;
	if (smith_stone(pl.item[slot])) nr=1;
	else if (smith_stone(pl.sitem[1])==2 && pl.sitem[0] && !pl.sitem[2]) nr=2;
	else nr=0;
	cmd3(CL_CMD_INV,0,slot,selected_char);
	cmd(CL_CMD_SMITH,shop.nr,nr);
	cmd3(CL_CMD_INV,0,slot,selected_char);
}

/* ------------------------------------------------------------ bulk sale */

// Sells the backpack items ticked in the shop panel, one at a time. A quick sale (CL_CMD_QSHOP) moves the
// item into your hand and offers it; what the merchant won't buy, or can't afford, stays in your hand
// (upstream ZarroTsu/TheLastGate 9bce9e47b, Server svr_tick.c plr_cmd_qshop, svr_do.c do_shop_char). So: wait
// until the item has left its slot; hand empty, it's sold; else put it back where it was and go on with the
// next.
// An offer only ever goes out with an item for it: with an empty hand, a click on the shop buys.
#define BULK_WAIT	2500	// ms for the server to do what it was asked
#define BULK_SETTLE	120	// ms after the item left its slot, until what's in your hand is sure to be known
#define BULK_TRIES	3	// at putting an item back

enum { BULK_NEXT, BULK_OFFER, BULK_BACK };

static struct {
	int on,state,stop;
	int nr;			// the merchant (shop.nr)
	int slot[MAXITEMS],spr[MAXITEMS],n,cur;	// what to sell, and where it is in that list
	int sold,tries;
	unsigned int t,left_t;	// when the last command went out; when the item was seen gone from its slot (0 not yet)
} bulk;

static void bulk_end(const char *why)
{
	char buf[160];

	bulk.on=0;
	snprintf(buf,sizeof(buf),"Bulk sale%s%s: sold %d of %d item%s",why ? " stopped, " : "",why ? why : "",bulk.sold,bulk.n,bulk.n==1 ? "" : "s");
	tlog(buf,1);
}

static void bulk_next(void) { bulk.cur++; bulk.state=BULK_NEXT; }

// what wasn't bought goes from your hand to its slot, or any free one if that was filled meanwhile
static void bulk_back(unsigned int now)
{
	int to=bulk.slot[bulk.cur];

	if (pl.item[to]) for (to=0; to<MAXITEMS && pl.item[to]; to++) ;
	if (to==MAXITEMS) { bulk_end("no room to put back what you hold"); return; }
	cmd3(CL_CMD_INV,0,to,selected_char);
	bulk.state=BULK_BACK; bulk.t=now; bulk.tries++;
}

static void bulksell_start(int lo,int hi)
{
	int n;

	if (!lo && !hi) { bulk.stop=1; return; }	// once the item it's at is done with
	if (bulk.on || !shop_merchant()) return;
	if (pl.citem) { tlog("Bulk sale: put away what you hold first",1); return; }
	memset(&bulk,0,sizeof(bulk));
	for (n=0; n<MAXITEMS; n++) {
		if (!(((n<30 ? lo : hi)>>(n%30))&1) || !pl.item[n]) continue;
		bulk.slot[bulk.n]=n; bulk.spr[bulk.n]=pl.item[n]; bulk.n++;
	}
	if (!bulk.n) return;
	bulk.nr=shop.nr;
	bulk.on=1;
}

static void bulksell_tick(void)
{
	unsigned int now=GetTickCount();
	int slot;

	if (!bulk.on) return;
	if (!pl.name[0]) { bulk.on=0; return; }

	if (bulk.state==BULK_NEXT) {
		while (bulk.cur<bulk.n && pl.item[bulk.slot[bulk.cur]]!=bulk.spr[bulk.cur]) bulk.cur++;	// used or moved since
		if (bulk.cur>=bulk.n) { bulk_end(NULL); return; }
		if (bulk.stop) { bulk_end("as you asked"); return; }
		if (!shop_merchant() || shop.nr!=bulk.nr) { bulk_end("the shop closed"); return; }
		if (pl.citem) { bulk_end("your hand must be empty"); return; }
		slot=bulk.slot[bulk.cur];
		cmd3(CL_CMD_QSHOP,shop.nr,slot,0);
		bulk.state=BULK_OFFER;
		bulk.t=now; bulk.left_t=0; bulk.tries=0;
		return;
	}

	slot=bulk.slot[bulk.cur];
	switch (bulk.state) {
		case BULK_OFFER:
			if (pl.item[slot]==bulk.spr[bulk.cur]) {	// nothing happened yet; or never will (an item that can't be picked up)
				if (now-bulk.t>BULK_WAIT) bulk_next();
				return;
			}
			if (!bulk.left_t) bulk.left_t=now|1;
			if ((int)(now-bulk.left_t)<BULK_SETTLE) return;
			if (!pl.citem) { bulk.sold++; bulk_next(); return; }
			bulk_back(now);
			return;

		case BULK_BACK:
			if (!pl.citem) { bulk_next(); return; }
			if (now-bulk.t<BULK_WAIT) return;
			if (bulk.tries>=BULK_TRIES) { bulk_end("the item in your hand couldn't be put back"); return; }
			bulk_back(now);
			return;
	}
}

// running, items done with, items to sell
static void put_bulksell(void)
{
	put("\"bulk\":[%d,%d,%d],",bulk.on,bulk.cur,bulk.n);
}

/* ------------------------------------------------------------ the Pent button: the nearest unlit pentagram */

// A pentagram's sprite on the map: the server sends sprite[I_A] while it is
// lit and sprite[I_I] while not (svr_tick.c), from the driver 33 templates in
// Source/Server/.dat/titem.dat. Returns 1 unlit, 2 lit, 0 not a pentagram.
static int pent_sprite(int s)
{
	static const short unlit[]={644,650,653,656,664,666,668,673,677,681,685};
	int n;

	for (n=0; n<(int)(sizeof(unlit)/sizeof(unlit[0])); n++) {
		if (s==unlit[n]) return 1;
		if (s==unlit[n]-1) return 2;
	}
	if (s>=16674 && s<=16687) return (s&1) ? 2 : 1;
	return 0;
}

// Pents a tap already went for while you stood still: the server gave up on
// the walk (one behind a wall can be near by air but too far to walk), so the
// next tap goes for the next one.
#define PENT_TRIED	8
static int pent_tried[PENT_TRIED][2],pent_ntried=0;
static int pent_from_x=-1,pent_from_y=-1;	// where you stood for those taps
static time_t pent_tap=0;

static int pent_was_tried(int x,int y)
{
	int n;
	for (n=0; n<pent_ntried; n++) if (pent_tried[n][0]==x && pent_tried[n][1]==y) return 1;
	return 0;
}

// Finds the unlit pentagram nearest to you on the playfield and queues a use
// of it (the server walks you there, as with a click on it). Tapping again
// without having moved skips to the next nearest.
// Returns {"unlit":n,"lit":n,"skip":n} for the pentagrams in sight
// (skip: how many were passed over as tried; 0 again once all were).
EMSCRIPTEN_KEEPALIVE const char *ui_pent_next(void)
{
	int x,y,m,d,dd,cx,k,best=-1,bd=0,unlit=0,lit=0,me,pass,skip=0;

	begin();
	if (map) {
		cx=screen_renderdist/2;
		me=cx+cx*screen_renderdist;
		// moved, or a while since the last tap: start over from the nearest
		if (map[me].x!=pent_from_x || map[me].y!=pent_from_y || time(NULL)-pent_tap>10) pent_ntried=0;
		pent_from_x=map[me].x; pent_from_y=map[me].y; pent_tap=time(NULL);
		dd=(screen_renderdist-screen_viewsize)/2;
		// pass 0 leaves out the pents already tried; if that leaves none, pass 1 starts the round over
		for (pass=0; pass<2 && best<0; pass++) {
			if (pass==1) { if (!pent_ntried) break; pent_ntried=0; }
			unlit=lit=skip=0;
			// the tiles map_tile() accepts: the playfield, not the black beyond it
			for (y=dd+view_subedges+3; y<=screen_renderdist-dd-3; y++) {
				for (x=dd+3; x<=screen_renderdist-dd-view_subedges-3; x++) {
					m=x+y*screen_renderdist;
					if (!(map[m].flags&ISITEM) || !(k=pent_sprite(map[m].it_sprite))) continue;
					if (k==2) { lit++; continue; }
					unlit++;
					if (pent_was_tried(map[m].x,map[m].y)) { skip++; continue; }
					d=(x-cx)*(x-cx)+(y-cx)*(y-cx);
					if (best<0 || d<bd) { best=m; bd=d; }
				}
			}
		}
		if (best>=0) {
			ui_queue(A_PENT,map[best].x,map[best].y,0);
			if (pent_ntried<PENT_TRIED) { pent_tried[pent_ntried][0]=map[best].x; pent_tried[pent_ntried][1]=map[best].y; pent_ntried++; }
		}
	}
	put("{\"unlit\":%d,\"lit\":%d,\"skip\":%d}",unlit,lit,skip);
	return out;
}

// actions on a backpack / equipment slot, mirroring mouse_inventory()
enum { IA_USE, IA_TAKE, IA_LOOK, IA_SPLIT_SELL, IA_SHORTCUT, IA_DONATE };

static void do_inv(int slot,int action)
{
	if (slot<0 || slot>=MAXITEMS) return;
	switch (action) {
		case IA_USE:  cmd3(CL_CMD_INV,6,slot,selected_char); break;
		case IA_TAKE: cmd3(CL_CMD_INV,0,slot,selected_char); break;
		case IA_LOOK: cmd3(CL_CMD_INV_LOOK,slot,0,selected_char); break;
		case IA_SPLIT_SELL:
			if (show_shop && show_shop!=110 && show_shop!=111 && show_shop<112) cmd3(CL_CMD_QSHOP,shop.nr,slot,dept_page);
			else cmd3(CL_CMD_INV,3,slot,selected_char);
			break;
		case IA_SHORTCUT:
			last_skill=100+slot;
			xlog(6,"Inventory slot %d selected for a shortcut. Long-press a spell button and choose Assign.",slot);
			break;
		case IA_DONATE: {
			// take it in hand (swapping with anything already held) and use
			// the shrine with it, as the desktop does with the item on the cursor
			int m=facing_shrine();
			if (m<0 || !pl.item[slot]) break;
			cmd3(CL_CMD_INV,0,slot,selected_char);
			cmd(CL_CMD_USE,map[m].x,map[m].y);
			break;
		}
	}
}

static void do_worn(int slot,int action)
{
	if (slot<0 || slot>=13) return;
	switch (action) {
		case IA_USE:  cmd3(CL_CMD_INV,5,slot,selected_char); break;
		case IA_TAKE: cmd3(CL_CMD_INV,1,slot,selected_char); break;
		case IA_LOOK: cmd3(CL_CMD_INV,7,slot,selected_char); break;
		case IA_SHORTCUT:
			last_skill=200+slot;
			xlog(6,"Equipment slot selected for a shortcut. Long-press a spell button and choose Assign.");
			break;
	}
}

// raise/lower through the desktop stat box logic (it keeps the point bookkeeping)
static void do_stat(int row,int dir,int times)
{
	int save_pos=skill_pos,save_hud=hudmode,y,n;

	hudmode=0;
	if (row>=100) {
		skill_pos=row-100;
		y=2+8*14+7;
	} else y=2+row*14+7;
	for (n=0; n<times && n<100; n++) mouse_statbox(dir>0 ? 165 : 180,y,MS_LB_UP);
	skill_pos=save_pos;
	hudmode=save_hud;
}

// the buttons of the notices, as mouse_motd() / mouse_book() in inter.c
static void do_note(int what)
{
	switch (what) {
		case 0:	// [X]: a closed new player notice skips the tutorials, a closed tutorial counts as done
			if (show_newp) cmd1(CL_CMD_MOTD,16);
			if (show_tuto) cmd1(CL_CMD_MOTD,show_tuto);
			show_motd=show_newp=show_tuto=show_book=0;
			noshop=QSIZE*3;
			break;
		case 1:	// OK
			if (show_newp) { cmd1(CL_CMD_MOTD,16); show_newp=0; noshop=QSIZE*3; }
			else if (show_motd) { show_motd=0; noshop=QSIZE*3; }
			break;
		case 2:	// the new player notice's Tutorial button
			if (show_newp) {
				show_newp=0;
				show_tuto=1; tuto_page=1; tuto_max=3;
				play_sound("sfx\\click.wav",CLICKVOL,0);
			}
			break;
		case 3:
		case 4:
			if (!show_tuto && !show_book) break;
			if (what==3 ? tuto_page>1 : tuto_page<tuto_max) {
				tuto_page+=what==3 ? -1 : 1;
				play_sound("sfx\\click.wav",CLICKVOL,0);
			}
			break;
	}
}

static void run(int *c)
{
	int save_pos,save_hud,n;
	extern HWND desk_hwnd;

	switch (c[0]) {
		case A_MAP:      aim.on=0; mobile_click(c[1],c[2],c[3]>>8,c[3]&255); break;
		case A_MAPLOCK:  map_locked(c[1],c[2],c[3]); break;
		case A_INV:      do_inv(c[1],c[2]); break;
		case A_WORN:     do_worn(c[1],c[2]); break;
		case A_GOLD:	// the server takes it out of the purse into your hand (Server plr_cmd_inv 2: any amount up to what you have)
			n=c[1]==3 ? c[2] : c[1]==0 ? 1000000 : c[1]==1 ? 100000 : 10000;
			if (n>0 && n<=pl.gold) cmd3(CL_CMD_INV,2,n,selected_char);
			break;
		case A_TRASH:    cmd3(CL_CMD_INV,9,0,selected_char); break;
		case A_GEARSWAP: cmd3(CL_CMD_INV,9,1,selected_char); break;
		case A_STAT:     do_stat(c[1],c[2],c[3]); break;
		case A_UPDATE:
			save_hud=hudmode; hudmode=0;
			mouse_statbox(160,263,MS_LB_UP);	// the Update button
			hudmode=save_hud;
			break;
		case A_SKILL:
			if (c[1]<0 || c[1]>=MAXSKILL) break;
			if (c[2]==0) cmd3(CL_CMD_SKILL,skilltab[c[1]].nr,selected_char,skilltab[c[1]].attrib[0]);
			else if (c[2]==2) cmd3(CL_CMD_SKILL,skilltab[c[1]].nr,selected_char ? selected_char : pl.attack_cn,skilltab[c[1]].attrib[0]);
			else {	// describe (and select for a shortcut), like right-clicking it
				save_pos=skill_pos; save_hud=hudmode;
				skill_pos=c[1]; hudmode=0;
				mouse_statbox2(50,118+7,MS_RB_UP);
				skill_pos=save_pos; hudmode=save_hud;
			}
			break;
		case A_ATTRINFO:
			save_hud=hudmode; hudmode=0;
			mouse_statbox2(50,5+c[1]*14+7,MS_RB_UP);
			hudmode=save_hud;
			break;
		case A_XBUTTON:
			if (c[1]<0 || c[1]>=20) break;
			if (c[2]==0) button_command(16+c[1]);
			else button_help(16+c[1]);
			break;
		case A_BUTTON:   button_command(c[1]); break;
		case A_UNTARGET: selected_char=0; break;
		case A_LOOKCHAR: if (selected_char) { cmd1(CL_CMD_LOOK,selected_char); noshop=0; } break;	// as a right click on them (inter.c)
		case A_SELECTGC: pend.n=0; gc_select(1); break;
		case A_PENT:     cmd(CL_CMD_USE,c[1],c[2]); break;	// as a click on it (inter.c mouse_mapbox)
		case A_KEY:      MainWndProc(desk_hwnd,WM_KEYDOWN,c[1],0); break;
		// the shop / depot clicks of mouse_shop() and mouse_depot() in inter.c
		case A_SHOP:
			if (!show_shop || show_shop>105 || c[1]<0 || c[1]>=62) break;
			if (c[2]==1) cmd(CL_CMD_SHOP,shop.nr,c[1]+62);
			else if (c[2]==2 && show_shop<=101) cmd(CL_CMD_SHOP,shop.nr,c[1]+124);
			else cmd(CL_CMD_SHOP,shop.nr,c[1]);
			break;
		case A_DEPOT:
			if (show_shop!=112 || c[1]<0 || c[1]>=64 || dept_page>=8) break;
			cmd(CL_CMD_SHOP,shop.nr,dept_page*64+c[1]+(c[2]==1 ? 8*64 : 0));
			break;
		case A_DEPOTPAGE:
			if (c[1]>=0 && c[1]<8) dept_page=c[1];
			break;
		case A_QSHOP:
			if (!show_shop || show_shop==110 || show_shop==111 || c[1]<0 || c[1]>=MAXITEMS) break;
			cmd3(CL_CMD_QSHOP,shop.nr,c[1],dept_page);
			break;
		case A_SHOPCLOSE:
			if (show_shop) { show_shop=0; noshop=QSIZE*3; }
			break;
		// the clicks of mouse_shop() on the blacksmith (inter.c): Server do_blacksmith
		case A_SMITH:
			if ((show_shop!=110 && show_shop!=111) || c[1]<0 || c[1]>6 || c[2]<0 || c[2]>2) break;
			cmd(CL_CMD_SMITH,shop.nr,c[1]+c[2]*8);
			break;
		case A_SMITHPUT: smith_put(c[1]); break;
		case A_BULKSELL: bulksell_start(c[1],c[2]); break;
		case A_NOTE:     do_note(c[1]); break;
		case A_PENTS:    pents_request(); break;
		case A_QUESTS:   quests_request(); break;
		case A_POLES:    poles_request(c[1]); break;
		case A_BANK:     bank_do(c[1],c[2],c[3]); break;
		case A_META:     got_meta=1; cmd1s(CL_CMD_META,0); break;	// again each time: a card can rename some
		// the clicks of mouse_wps() in inter.c
		case A_WPS:
			if (!show_wps || c[1]<0 || c[1]>=32) break;
			if (c[2]==1) cmd1(CL_CMD_WPS,c[1]+32);
			else {
				cmd1(CL_CMD_WPS,c[1]);
				if (pl.waypoints&(1u<<c[1])) { show_wps=0; noshop=QSIZE*3; }
			}
			break;
		case A_WPSCLOSE:
			if (show_wps) show_wps=0;
			break;
		// the skill tree window (button_command 47 in inter.c, with Shift for the contract tree)
		case A_TREE:
			if (c[1]==1 && st_skill_pts_all(pl.tree_points)<=0) c[1]=2;
			else if (c[1]==2 && st_skill_pts_all(pl.os_tree)<=0) c[1]=1;
			if (c[1]==1 && st_skill_pts_all(pl.tree_points)<=0) c[1]=0;
			if (c[1]==2 && st_skill_pts_all(pl.os_tree)<=0) c[1]=0;
			if (c[1]) show_shop=show_wps=show_book=show_motd=show_newp=show_tuto=0;
			show_tree=c[1]==1 || c[1]==2 ? c[1] : 0;
			break;
		// the clicks of mouse_tree() in inter.c: left click, right click, Shift + left click
		case A_TREEDO:
			if (!show_tree || c[1]<0 || c[1]>=12 || c[2]<0 || c[2]>2) break;
			cmd1(CL_CMD_TREE,c[1]+c[2]*12+(show_tree==2 ? 36 : 0));
			break;
		case A_XUSE:
			if (c[1]<0) break;
			if (c[1]>=300) macro_start(c[1]-300);
			else if (c[1]<60)       cmd3(CL_CMD_SKILL,c[1],selected_char,1);
			else if (c[1]>=200) cmd3(CL_CMD_INV,5,c[1]-200,selected_char);
			else if (c[1]>=100) cmd3(CL_CMD_INV,6,c[1]-100,selected_char);
			break;
	}
}

// from mobile_tick(), inside the game loop
void mobile_ui_tick(void)
{
	int c[4];

	macro_tick();
	bg_tick();	// after it: a cast that wants the buff gear holds off the swap back
	casino_tick();
	quest_tick();
	pole_tick();
	fight_tick();
	bank_tick();
	bulksell_tick();

	while (qn) {	// pop first: run() can pump events and get back here
		memcpy(c,q[0],sizeof(c));
		memmove(q,q+1,(qn-1)*sizeof(q[0]));
		qn--;
		run(c);
	}
}
