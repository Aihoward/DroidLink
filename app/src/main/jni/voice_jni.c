#include <jni.h>
#include <stdint.h>
#include "voice_dsp.h"

#define D ((VoiceDsp *)(intptr_t)h)
#define F(ret, name) JNIEXPORT ret JNICALL Java_com_droidlink_app_VoiceDsp_##name

F(jlong, nativeCreate)(JNIEnv *e, jclass c) { return (jlong)(intptr_t)vd_create(); }
F(void, nativeDestroy)(JNIEnv *e, jclass c, jlong h) { vd_destroy(D); }
F(void, nativeReset)(JNIEnv *e, jclass c, jlong h) { vd_reset(D); }
F(void, nativeConfigure)(JNIEnv *e, jclass c, jlong h, jint noise, jint sensitivity, jint gate, jboolean guard, jboolean gain) {
  vd_configure(D, noise, sensitivity, gate, guard, gain);
}
F(void, nativeReference)(JNIEnv *e, jclass c, jlong h, jfloat db) { vd_reference(D, db); }
F(void, nativeButton)(JNIEnv *e, jclass c, jlong h) { vd_button(D); }
/* A direct buffer with 480 floats in the 16-bit range, changed in place. */
F(jboolean, nativeProcess)(JNIEnv *e, jclass c, jlong h, jobject buffer) {
  float *x = (*e)->GetDirectBufferAddress(e, buffer);
  if (!x || (*e)->GetDirectBufferCapacity(e, buffer) < (jlong)(VD_FRAME * sizeof(float))) return JNI_FALSE;
  vd_process(D, x);
  return JNI_TRUE;
}
F(void, nativeStats)(JNIEnv *e, jclass c, jlong h, jfloatArray out) {
  VdStats s; vd_stats(D, &s);
  jfloat v[6] = {s.input_db, s.speech, s.coupling_db, s.open, s.echo_blocked, (float)s.frames};
  (*e)->SetFloatArrayRegion(e, out, 0, 6, v);
}
/* Loudness of a direct 16-bit buffer in dBFS. Looks at every fourth sample, which is plenty for a level. */
F(jfloat, nativeLevel16)(JNIEnv *e, jclass c, jobject buffer, jint count) {
  const short *x = (*e)->GetDirectBufferAddress(e, buffer);
  float y[1024]; int n = 0;
  if (!x || count * 2LL > (*e)->GetDirectBufferCapacity(e, buffer)) return -100.f;
  for (int i = 0; i < count && n < 1024; i += 4) y[n++] = x[i];
  return vd_level_db(y, n);
}
