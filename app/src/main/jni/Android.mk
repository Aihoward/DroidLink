LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := droidlink_native
LOCAL_SRC_FILES := droidlink_native.c
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)

# Voice chat processing. Loaded only when a player turns voice chat on or tests the microphone.
include $(CLEAR_VARS)
LOCAL_MODULE := droidlink_voice
LOCAL_SRC_FILES := voice_jni.c voice_dsp.c rnnoise/denoise.c rnnoise/rnn.c rnnoise/rnn_data.c rnnoise/rnn_reader.c \
    rnnoise/pitch.c rnnoise/kiss_fft.c rnnoise/celt_lpc.c
LOCAL_CFLAGS := -O3 -fvisibility=hidden -Wno-unused-parameter
LOCAL_LDLIBS := -lm
include $(BUILD_SHARED_LIBRARY)
