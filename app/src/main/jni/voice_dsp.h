/* DroidLink voice processing: noise suppression, speech gate, echo guard and levelling.
 * Plain C, no allocation or locks after creation, so it can be tested on a computer.
 * One thread calls vd_process. The other functions may be called from any thread. */
#ifndef DROIDLINK_VOICE_DSP_H
#define DROIDLINK_VOICE_DSP_H

#define VD_FRAME 480 /* 10 ms, mono, 48 kHz, samples in the 16-bit range */

typedef struct VoiceDsp VoiceDsp;

enum { VD_NOISE_OFF = 0, VD_NOISE_LIGHT = 1, VD_NOISE_STANDARD = 2 };

enum { VD_GATE_OPEN = 0, VD_GATE_AUTO = 1, VD_GATE_CLOSED = 2 }; /* push-to-talk switches between open and closed */

typedef struct {
  float input_db;    /* microphone level before processing, dBFS */
  float speech;      /* speech likelihood, 0 to 1 */
  float coupling_db; /* learned loudness of the speaker in the microphone, relative to the sound being played */
  int open;          /* 1 while sound is being sent */
  int echo_blocked;  /* 1 while the echo guard holds the gate closed */
  long frames;
} VdStats;

VoiceDsp *vd_create(void);
void vd_destroy(VoiceDsp *d);
void vd_reset(VoiceDsp *d);
/* sensitivity: 0 (only loud speech) to 100 (whispers). */
void vd_configure(VoiceDsp *d, int noise, int sensitivity, int gate, int echo_guard, int auto_gain);
/* Level of the sound this device is playing right now, in dBFS. Peaks between two frames are kept. */
void vd_reference(VoiceDsp *d, float level_db);
/* A button of this device was just pressed or released. */
void vd_button(VoiceDsp *d);
void vd_process(VoiceDsp *d, float *samples);
void vd_stats(const VoiceDsp *d, VdStats *out);
float vd_level_db(const float *samples, int count);
#endif
