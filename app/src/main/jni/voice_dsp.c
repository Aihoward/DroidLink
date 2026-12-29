#include "voice_dsp.h"
#include <math.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include "rnnoise/rnnoise.h"

#define LOOKAHEAD 3     /* frames of delay that let the gate open before the first syllable */
#define REF_FRAMES 32   /* how long played sound can still arrive at the microphone: 320 ms covers Bluetooth speakers */
#define HOLD_FRAMES 28  /* keep the gate open over the short pauses between words */
#define BUTTON_FRAMES 9 /* a click reaches the processing up to 90 ms after its key event */
#ifndef ECHO_MARGIN_DB
#define ECHO_MARGIN_DB 5.f /* the player must be this much louder than the expected echo */
#endif
#define SILENCE_DB -100.f

struct VoiceDsp {
  DenoiseState *rn;
  float dry[VD_FRAME];
  float line[LOOKAHEAD][VD_FRAME];
  int line_pos;
  unsigned history; /* one bit per recent frame that looked like speech */
  int hold;
  float gate_gain;
  float gain_db;
  float ref[REF_FRAMES];
  int ref_pos;
  int lag; /* delay from speaker to microphone in frames, -1 while unknown */
  float mic_mean, mic_var, ref_mean, ref_var, cov[REF_FRAMES];
  float coupling_db;
  int button;
  int learned; /* frames used to learn the coupling, up to three seconds */
  int quiet; /* frames in a row without speech */
  int playing; /* this device played sound a moment ago */
  /* shared with other threads */
  _Atomic int noise, sensitivity, gate, guard, agc, button_pending, reset_pending;
  _Atomic float ref_pending;
  _Atomic float s_input, s_speech, s_coupling;
  _Atomic int s_open, s_blocked;
  _Atomic long s_frames;
};

static float to_db(float power) { return power < 1e-10f ? SILENCE_DB : 10.f * log10f(power); }

float vd_level_db(const float *x, int n) {
  float sum = 0;
  for (int i = 0; i < n; i++) sum += x[i] * x[i];
  return n > 0 ? to_db(sum / n / (32768.f * 32768.f)) : SILENCE_DB;
}

static void clear_state(VoiceDsp *d) {
  memset(d->dry, 0, sizeof(d->dry));
  memset(d->line, 0, sizeof(d->line));
  d->line_pos = 0; d->history = 0; d->hold = 0; d->gate_gain = 0; d->gain_db = 0;
  for (int i = 0; i < REF_FRAMES; i++) d->ref[i] = -60.f;
  d->ref_pos = 0; d->button = 0; d->playing = 0; d->quiet = 0; d->learned = 0; d->lag = -1;
  d->mic_mean = -60.f; d->ref_mean = -60.f; d->mic_var = 0; d->ref_var = 0;
  memset(d->cov, 0, sizeof(d->cov));
  /* Start by assuming a noticeable echo, then learn the real figure while nobody speaks. */
  d->coupling_db = -18.f;
  rnnoise_init(d->rn, NULL);
}

VoiceDsp *vd_create(void) {
  VoiceDsp *d = calloc(1, sizeof(VoiceDsp));
  if (!d) return NULL;
  d->rn = rnnoise_create(NULL);
  if (!d->rn) { free(d); return NULL; }
  clear_state(d);
  atomic_store(&d->ref_pending, SILENCE_DB);
  atomic_store(&d->s_input, SILENCE_DB);
  vd_configure(d, VD_NOISE_STANDARD, 50, 1, 1, 1);
  return d;
}

void vd_destroy(VoiceDsp *d) { if (d) { rnnoise_destroy(d->rn); free(d); } }
void vd_reset(VoiceDsp *d) { atomic_store(&d->reset_pending, 1); }

void vd_configure(VoiceDsp *d, int noise, int sensitivity, int gate, int guard, int agc) {
  atomic_store(&d->noise, noise);
  atomic_store(&d->sensitivity, sensitivity < 0 ? 0 : sensitivity > 100 ? 100 : sensitivity);
  atomic_store(&d->gate, gate); atomic_store(&d->guard, guard); atomic_store(&d->agc, agc);
}

void vd_reference(VoiceDsp *d, float db) {
  float old = atomic_load(&d->ref_pending);
  while (db > old && !atomic_compare_exchange_weak(&d->ref_pending, &old, db)) {}
}

void vd_button(VoiceDsp *d) { atomic_store(&d->button_pending, 1); }

static float past(const VoiceDsp *d, int frames) { return d->ref[(d->ref_pos - 1 - frames + 2 * REF_FRAMES) % REF_FRAMES]; }

/* Learns when and how loudly the speaker is heard by the microphone, and says whether this frame may just be echo.
 * It compares loudness over time, not samples, so it works with any device, delay or built-in echo canceller. */
static int is_echo(VoiceDsp *d, float mic_db, int gate_open) {
  float now = atomic_exchange(&d->ref_pending, SILENCE_DB);
  d->ref[d->ref_pos] = now < -60.f ? -60.f : now;
  d->ref_pos = (d->ref_pos + 1) % REF_FRAMES;
  float m = mic_db < -75.f ? -75.f : mic_db;
  /* How closely does the microphone follow the speaker, for every possible delay? About one second of memory. */
  float dm = m - d->mic_mean, best = 0.f; int lag = -1;
  d->mic_mean += 0.01f * dm;
  d->mic_var += 0.01f * (dm * dm - d->mic_var);
  float dr0 = d->ref[(d->ref_pos + REF_FRAMES - 1) % REF_FRAMES] - d->ref_mean;
  d->ref_mean += 0.01f * dr0;
  d->ref_var += 0.01f * (dr0 * dr0 - d->ref_var);
  for (int i = 0; i < REF_FRAMES; i++) {
    d->cov[i] += 0.01f * (dm * (past(d, i) - d->ref_mean) - d->cov[i]);
    float c = d->cov[i] / sqrtf(d->mic_var * d->ref_var + 1.f);
    if (c > best) { best = c; lag = i; }
  }
  if (best > 0.5f) d->lag = lag;
  int from = d->lag < 0 ? 0 : d->lag > 1 ? d->lag - 2 : 0, to = d->lag < 0 ? REF_FRAMES - 1 : d->lag + 5;
  if (to > REF_FRAMES - 1) to = REF_FRAMES - 1;
  float peak = SILENCE_DB;
  for (int i = from; i <= to; i++) if (past(d, i) > peak) peak = past(d, i);
  d->playing = peak >= -52.f;
  if (!d->playing) return 0;
  float played = past(d, d->lag < 0 ? 5 : d->lag);
  if (played > -45.f && (!gate_open || best > 0.8f)) {
    /* Follow the typical value. Something far louder than the learned echo is probably the player talking, so it
     * counts only a little, unless the microphone keeps following the speaker exactly. */
    float over = m - played - d->coupling_db;
    d->coupling_db += over > 9.f && best < 0.8f ? (best > 0.5f ? 0.015f : 0.003f) : over > 0.f ? 0.15f : d->learned < 300 ? -0.36f : -0.12f;
    if (d->learned < 300) d->learned++;
    if (d->coupling_db < -70.f) d->coupling_db = -70.f;
    if (d->coupling_db > 0.f) d->coupling_db = 0.f;
  }
  return mic_db < peak + d->coupling_db + ECHO_MARGIN_DB;
}

static int bits(unsigned v) { int n = 0; while (v) { n += v & 1; v >>= 1; } return n; }

void vd_process(VoiceDsp *d, float *x) {
  if (atomic_exchange(&d->reset_pending, 0)) clear_state(d);
  int noise = atomic_load(&d->noise), use_gate = atomic_load(&d->gate);
  float sens = atomic_load(&d->sensitivity) / 100.f;
  float mic_db = vd_level_db(x, VD_FRAME);

  /* 1. Noise suppression. RNNoise adds 10 ms, so the untouched copy is delayed to match. */
  float y[VD_FRAME];
  float speech = rnnoise_process_frame(d->rn, y, x);
  if (noise != VD_NOISE_STANDARD) {
    float keep = noise == VD_NOISE_OFF ? 1.f : 0.3f;
    for (int i = 0; i < VD_FRAME; i++) y[i] = y[i] * (1.f - keep) + d->dry[i] * keep;
  }
  memcpy(d->dry, x, sizeof(d->dry));

  /* 2. Decide whether this is speech from the person holding the device. */
  float level = vd_level_db(y, VD_FRAME);
  int was_open = d->hold > 0;
  int echo = is_echo(d, mic_db, was_open) && atomic_load(&d->guard);
  if (atomic_exchange(&d->button_pending, 0)) d->button = BUTTON_FRAMES;
  float floor_db = -32.f - 36.f * sens;     /* -32 at 0, -50 at 50, -68 at 100 */
  float need = 0.85f - 0.40f * sens;        /* likelihood that opens the gate */
  int talking = speech > need && level > floor_db && !echo;
  d->history = (d->history << 1 | (unsigned)talking) & 0x3F;
  /* A button click lasts one or two frames, speech lasts longer. Ask for more proof right after a press. */
  int enough = d->button > 0 ? bits(d->history & 0x3F) >= 5 : bits(d->history & 0x0F) >= 3;
  /* Clear, strong speech may open it a frame sooner, but not while this device plays sound. */
  if (d->button == 0 && !d->playing && speech > 0.9f && level > floor_db + 10.f && bits(d->history & 0x03) == 2) enough = 1;
  if (d->button > 0) d->button--;
  if (enough) d->hold = HOLD_FRAMES;
  else if (was_open && speech > need * 0.5f && level > floor_db - 8.f && !echo) { if (d->hold < HOLD_FRAMES / 2) d->hold = HOLD_FRAMES / 2; else d->hold--; }
  else if (d->hold > 0) d->hold--;
  if (use_gate == VD_GATE_CLOSED) d->hold = 0;
  int open = use_gate == VD_GATE_OPEN || d->hold > 0;

  /* 3. Even out quiet and loud voices, slowly, and only while the person speaks. */
  if (atomic_load(&d->agc)) {
    if (open && speech > 0.6f && level > floor_db && !echo) {
      float want = -15.f - level;
      if (want > 20.f) want = 20.f;
      if (want < -12.f) want = -12.f;
      float step = want - d->gain_db;
      d->gain_db += step > 0.f ? fminf(step, 0.06f) : fmaxf(step, -0.30f);
    }
  } else d->gain_db = 0.f;

  /* 4. Delay the sound a little so the beginning of the first word is not cut. */
  float out[VD_FRAME];
  float *slot = d->line[d->line_pos];
  memcpy(out, slot, sizeof(out));
  memcpy(slot, y, sizeof(y));
  d->line_pos = (d->line_pos + 1) % LOOKAHEAD;
  /* Between words the gate stays open so nothing is cut, but what is left then is mostly the game or the room. Turn it
   * down. Decided on the newest frame, so it is back to full before the next word leaves the delay line. */
  d->quiet = speech < 0.25f || echo ? d->quiet + 1 : 0;
  float target = !open ? 0.f : use_gate == VD_GATE_AUTO && noise == VD_NOISE_STANDARD && d->quiet > LOOKAHEAD + 1 ? 0.12f : 1.f;
  float step = target > d->gate_gain ? 1.f / 240.f : -1.f / 2400.f; /* 5 ms in, 50 ms out */
  float gain = powf(10.f, d->gain_db / 20.f);
  for (int i = 0; i < VD_FRAME; i++) {
    if (d->gate_gain != target) {
      d->gate_gain += step;
      if ((step > 0 && d->gate_gain > target) || (step < 0 && d->gate_gain < target)) d->gate_gain = target;
    }
    float v = out[i] * gain * d->gate_gain, a = fabsf(v);
    /* Rounds loud peaks instead of clipping them, so quiet voices can be raised enough to be heard over a game. */
    if (a > 16000.f) { v = copysignf(16000.f + 14500.f * tanhf((a - 16000.f) / 14500.f), v); }
    x[i] = v;
  }

  atomic_store(&d->s_input, mic_db);
  atomic_store(&d->s_speech, speech);
  atomic_store(&d->s_coupling, d->coupling_db);
  atomic_store(&d->s_open, open);
  atomic_store(&d->s_blocked, echo && speech > need && level > floor_db);
  atomic_fetch_add(&d->s_frames, 1);
}

void vd_stats(const VoiceDsp *c, VdStats *o) {
  VoiceDsp *d = (VoiceDsp *)c;
  o->input_db = atomic_load(&d->s_input); o->speech = atomic_load(&d->s_speech);
  o->coupling_db = atomic_load(&d->s_coupling); o->open = atomic_load(&d->s_open);
  o->echo_blocked = atomic_load(&d->s_blocked); o->frames = atomic_load(&d->s_frames);
}
