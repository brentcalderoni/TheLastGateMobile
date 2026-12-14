/*
 * sdl_sound.c - SDL2 replacement for sound.c (DirectSound) in the Linux build.
 *
 * Mirrors the Windows client's behaviour: the sample data is read raw starting
 * at offset 0x2e of the .wav file and played as 8 bit unsigned stereo at
 * 22050Hz on one of 9 effect channels (channel 0 was reserved for music).
 * Volume and pan use DirectSound's units (hundredths of a decibel).
 */
#include "platform.h"
#include "common.h"
#include "inter.h"

int domusic=0;
int dosound=1;

#define CHANNELS    10
#define MAXSAMPLES  128
#define RATE        22050
#define WAVE_SKIP   0x2e	// what sound.c skips as "wave header"

struct sample {
	char name[256];
	unsigned char *data;	// raw 8 bit unsigned stereo frames
	int len;		// bytes
};

struct channel {
	struct sample *smp;
	int frame;		// position in the sample (stereo frames) ...
	int frac;		// ... plus a 16 bit fraction (output rate may differ from RATE)
	int gain_l,gain_r;	// 16.16 fixed point
};

static int step=1<<16;		// sample frames per output frame, 16.16 (RATE / device rate)

static struct sample samples[MAXSAMPLES];
static int nsamples=0;
static struct channel chan[CHANNELS];
static SDL_AudioDeviceID dev=0;
static int master=65536;	// the apps' volume slider (sound_set_volume), 16.16

static void mix(void *userdata,Uint8 *stream,int len)
{
	Sint16 *out=(Sint16*)stream;
	int frames=len/4,f,n,l,r,s;
	struct channel *c;

	(void)userdata;

	for (f=0; f<frames; f++) {
		l=r=0;
		for (n=1; n<CHANNELS; n++) {
			const unsigned char *d;
			int fr;

			c=&chan[n];
			if (!c->smp) continue;
			if ((c->frame+1)*2+1>=c->smp->len) { c->smp=NULL; continue; }

			// linear interpolation between this frame and the next
			d=c->smp->data+c->frame*2;
			fr=c->frac;
			s=(((int)d[0]-128)*(65536-fr)+((int)d[2]-128)*fr)>>8;
			l+=(int)(((long long)s*c->gain_l)>>16);
			s=(((int)d[1]-128)*(65536-fr)+((int)d[3]-128)*fr)>>8;
			r+=(int)(((long long)s*c->gain_r)>>16);

			c->frac+=step;
			c->frame+=c->frac>>16;
			c->frac&=0xffff;
		}
		l=(int)(((long long)l*master)>>16);
		r=(int)(((long long)r*master)>>16);
		out[f*2+0]=(Sint16)clamp(l,-32768,32767);
		out[f*2+1]=(Sint16)clamp(r,-32768,32767);
	}
}

static void close_sound(void)
{
	if (dev) SDL_CloseAudioDevice(dev);
	dev=0;
}

// open the output device, at the device's own rate (e.g. 48kHz on phones): mix() resamples
static int open_device(void)
{
	SDL_AudioSpec want,have;

	memset(&want,0,sizeof(want));
	want.freq=RATE;
	want.format=AUDIO_S16SYS;
	want.channels=2;
#ifdef TLG_WEB
	// Browsers run the mixer on the page's main thread, which the game also
	// uses; small buffers underrun (heard as crackling/distortion, worst on iOS).
	want.samples=4096;
#else
	want.samples=512;
#endif
	want.callback=mix;

	dev=SDL_OpenAudioDevice(NULL,0,&want,&have,SDL_AUDIO_ALLOW_FREQUENCY_CHANGE);
	if (!dev) {
		fprintf(stderr,"could not open audio device: %s\n",SDL_GetError());
		return -1;
	}
	if (have.freq>0) step=(int)(((long long)RATE<<16)/have.freq);
	SDL_PauseAudioDevice(dev,0);
	return 0;
}

#pragma argsused
int init_sound(HWND hwnd)
{
	if (!dosound && !domusic) return -1;

	if (SDL_InitSubSystem(SDL_INIT_AUDIO)) {
		fprintf(stderr,"audio init failed: %s\n",SDL_GetError());
		dosound=domusic=0; return -1;
	}

	if (open_device()) { dosound=domusic=0; return -1; }
	atexit(close_sound);	// the browser would keep calling mix() after the game ends

	return 0;
}

static struct sample *get_sample(char *file)
{
	int n,fd;
	long size;
	struct sample *s;

	for (n=0; n<nsamples; n++)
		if (!strcmp(samples[n].name,file)) return &samples[n];

	fd=open(file,O_RDONLY);
	if (fd==-1) {
		xlog(0,"%s: %s",file,strerror(errno));
		return NULL;
	}
	size=filelength(fd)-WAVE_SKIP;
	if (size<2 || lseek(fd,WAVE_SKIP,SEEK_SET)!=WAVE_SKIP) { close(fd); return NULL; }

	if (nsamples<MAXSAMPLES) s=&samples[nsamples++];
	else {	// cache full: recycle a slot that isn't playing right now
		s=NULL;
		SDL_LockAudioDevice(dev);
		for (n=0; n<MAXSAMPLES && !s; n++) {
			int m,busy=0;
			for (m=0; m<CHANNELS; m++) if (chan[m].smp==&samples[n]) busy=1;
			if (!busy) s=&samples[n];
		}
		SDL_UnlockAudioDevice(dev);
		if (!s) { close(fd); return NULL; }
		free(s->data);
	}

	s->data=malloc(size);
	s->len=s->data ? (int)read(fd,s->data,size) : 0;
	if (s->len<0) s->len=0;
	snprintf(s->name,sizeof(s->name),"%s",file);
	close(fd);

	return s;
}

#if defined(TLG_APP) || defined(TLG_WEB)
// the apps' and the browser's volume slider, 0..100 (%): on everything, sounds already playing too.
// Squared, so the slider's middle sounds about half as loud, as ears hear it.
EMSCRIPTEN_KEEPALIVE void sound_set_volume(int pct)
{
	pct=clamp(pct,0,100);
	master=pct*pct*65536/10000;
}
#endif

#ifdef TLG_IOS
// iOS: the game's sounds stop while the app is away (Bridge.swift: Background). Played in
// the background, they would pause the player's podcast or audiobook, and sound over their
// music past the silent switch. Android's SDL pauses them on its own.
// The device is closed, not paused: SDL then lets go of the audio session, which Bridge.swift
// switches to background playback; and a device the session's switch had stopped (SDL doesn't
// notice) would stay silent until the game restarts. It's opened afresh on the way back.
static int away=0;

void sound_pause(int on)
{
	if (on) {
		if (!dev) return;
		SDL_CloseAudioDevice(dev);
		dev=0;
		memset(chan,0,sizeof(chan));	// sounds cut off, not resumed later
		away=1;
	} else if (away) {
		away=0;
		open_device();
	}
}
#endif

// DirectSound volume/pan are attenuations in 1/100 dB
static int db_gain(int centibel)
{
	if (centibel>=0) return 65536;
	if (centibel<=-10000) return 0;
	return (int)(65536.0*pow(10.0,centibel/2000.0));
}

int play_sound(char *file,int vol,int p)
{
	int n,g;
	struct sample *s;

	if (!dosound || !dev) return 0;
#ifdef TLG_TOUCH
	if (mobile_on && strstr(file,"click.wav")) return 0;	// no click on every tap in the touch layout
#endif

	for (n=1; n<CHANNELS; n++) if (!chan[n].smp) break;
	if (n==CHANNELS) return -1;

	s=get_sample(file);
	if (!s || s->len<2) return -1;

	g=db_gain(vol);

	SDL_LockAudioDevice(dev);
	chan[n].frame=0;
	chan[n].frac=0;
	chan[n].gain_l=(int)(((long long)g*db_gain(p>0 ? -p : 0))>>16);
	chan[n].gain_r=(int)(((long long)g*db_gain(p<0 ? p : 0))>>16);
	chan[n].smp=s;
	SDL_UnlockAudioDevice(dev);

	return n;
}
