# DroidLink voice processing tests

Runs the C code from `app/src/main/jni/voice_dsp.c` on synthetic speech, clicks, fan noise, game sound and echo.

    pip install numpy scipy pytest espeakng-loader
    python3 -m pytest -q -s tools/voice-dsp-tests

These are computer measurements. They do not replace listening on real handhelds.
