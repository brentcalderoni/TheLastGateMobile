/*
 * The game's C functions the Swift interface calls (all on the main thread,
 * from inside SDL's event pump, i.e. between two steps of the game loop).
 */
#ifndef TLG_BRIDGING_HEADER_H
#define TLG_BRIDGING_HEADER_H

/* mobile_ui.c: state as JSON, and actions (queued, run by the game loop) */
const char *ui_state(void);
const char *ui_log(int since);
void ui_queue(int op, int a, int b, int c);
const char *ui_drag(int kind, float x, float y, int phase);
const char *ui_target_next(void);
const char *ui_pent_next(void);
const char *ui_quests(void);
const char *ui_poles(void);	/* the Poles and Shrines tabs: the server's pole list, which shrines are left */
const char *ui_where(void);	/* where you stand and the selected character's tile (quest location log) */
const char *ui_guide(int x, int y);	/* the quest guide's arrow to a tile: distance, screen angle */
void ui_say(const char *text);
void ui_casino(int what);	/* a Casino panel button: says the words to the dealer */
void ui_macro(int who, int unselect, const char *skills);
/* buff gear: respell macros swap to it to cast (Settings); ui_state()'s "bgear" */
void ui_buffgear(int on, const char *sets);
void ui_buffgear_learn(void);

/* mobile_ui.c: the iPad's touchpad, a cursor on the map (window points) */
int  ui_cursor_ok(float x, float y);
void ui_cursor_home(float *x, float *y);
void ui_cursor(int on, float x, float y, int mods);
int  ui_cursor_click(int right, int mods);

/* mobile.c: the map's playfield in the window, 4 x/y pairs (top, right, bottom, left) */
void ui_view_diamond(float *xy);

/* mobile_ui.c: the explored map around the player as RGBA, after two ints (width, height) */
unsigned char *ui_minimap(int size);
/* the same with its middle moved by ui_map_pan (the Map panel, which can be dragged);
   ui_map_pan op 0: back to you, 1: a tiles across and b down from you, 2/3: how far across / down now */
unsigned char *ui_minimap_view(int size);
int ui_map_pan(int op, int a, int b);

/* engine.c: the login screen's Export map, the explored map as a TLG.map file: its size (0: none), then where it is */
int xmap_export(void);
unsigned char *xmap_export_buf(void);

/* dd.c: a sprite as RGBA, after two ints (width, height) */
unsigned char *ui_sprite(int nr);

/* mobile.c: panels, zoom, keys; chat text; the area the interface covers */
void mobile_cmd(int cmd);
void mobile_type(const char *s);
int  mobile_state(void);
void mobile_set_inset(int right, int bottom);
void mobile_set_inset_left(int left);

/* sdl_sound.c: the volume slider (Settings), 0..100 */
void sound_set_volume(int pct);
void sound_pause(int on);

/* launcher.c: the login screen */
void web_login_click(int id);
void web_login_set(int f, const char *text);
const char *web_login_state(void);
void web_login_bundle(const char *json);
const char *web_login_bundle_take(void);
const char *web_login_chars(void);
void web_login_char(int op, const char *file);

/* ios.c */
void app_touch(int phase, long long finger, float x, float y);
void app_file_done(int ok);
void app_note_background(int on);
void app_note_keepalive(int on);
void app_leave_game(void);

#endif
