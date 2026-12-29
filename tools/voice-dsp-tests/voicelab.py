"""Test bench for app/src/main/jni/voice_dsp.c. It runs the exact C code that ships in the app.
Speech is synthesized (eSpeak NG, several voices); clicks, fan, room and game sound are modelled.
These are computer measurements. They do not replace listening tests on real handhelds."""
import ctypes as C, glob, os, subprocess, tempfile
import numpy as np
from scipy import signal
import espeakng_loader

SR, N = 48000, 480
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app/src/main/jni')

class Stats(C.Structure):
    _fields_ = [('input_db', C.c_float), ('speech', C.c_float), ('coupling_db', C.c_float),
                ('open', C.c_int), ('echo_blocked', C.c_int), ('frames', C.c_long)]

def build():
    out = os.path.join(tempfile.mkdtemp(), 'libvd.so')
    subprocess.check_call(['cc', '-O2', '-shared', '-fPIC', '-o', out, ROOT + '/voice_dsp.c', *glob.glob(ROOT + '/rnnoise/*.c'), '-lm'])
    lib = C.CDLL(out)
    lib.vd_create.restype = C.c_void_p
    for name, args in dict(vd_destroy=[], vd_reset=[], vd_button=[], vd_configure=[C.c_int] * 5, vd_reference=[C.c_float],
                           vd_process=[C.POINTER(C.c_float)], vd_stats=[C.POINTER(Stats)]).items():
        getattr(lib, name).argtypes = [C.c_void_p, *args]; getattr(lib, name).restype = None
    return lib

LIB = build()
rng = np.random.default_rng(7)

def db(x): return 10 * np.log10(np.mean(np.square(x)) + 1e-12)
def level(x, target):
    """Sets the loudness of the active parts to `target` dBFS."""
    f = x[:len(x) // N * N].reshape(-1, N); e = np.mean(f ** 2, 1)
    return x * 10 ** ((target - 10 * np.log10(np.mean(e[e > e.max() * 0.01]) + 1e-15)) / 20)

def run(mic, ref=None, buttons=(), noise=2, sens=50, gate=1, guard=1, agc=1, ref_delay=0):
    """mic and ref are float arrays, full scale 1. Returns output, gate state and stats per frame."""
    d = LIB.vd_create(); LIB.vd_configure(d, noise, sens, gate, guard, agc)
    frames = len(mic) // N; out = np.zeros(frames * N); st = Stats(); opened, blocked, coup, sp = [], [], [], []
    presses = {int(b * 100) for b in buttons}
    for i in range(frames):
        if i in presses: LIB.vd_button(d)
        if ref is not None:
            j = i - ref_delay
            if j >= 0: LIB.vd_reference(d, db(ref[j * N:(j + 1) * N]))
        buf = (C.c_float * N)(*(np.clip(mic[i * N:(i + 1) * N], -1, 1) * 32767))
        LIB.vd_process(d, buf); LIB.vd_stats(d, C.byref(st))
        out[i * N:(i + 1) * N] = np.frombuffer(buf, np.float32) / 32768
        opened.append(st.open); blocked.append(st.echo_blocked); coup.append(st.coupling_db); sp.append(st.speech)
    LIB.vd_destroy(d)
    return out, np.array(opened), dict(blocked=np.array(blocked), coupling=np.array(coup), speech=np.array(sp))

# --- sounds -------------------------------------------------------------------------------------
_es = None
def say(text, voice='en-us', rate=165, pitch=50):
    global _es
    if _es is None:
        _es = C.CDLL(espeakng_loader.get_library_path())
        _es_rate = _es.espeak_Initialize(2, 0, espeakng_loader.get_data_path().encode(), 0); _es.sr = _es_rate
    got = []
    CB = C.CFUNCTYPE(C.c_int, C.POINTER(C.c_short), C.c_int, C.c_void_p)
    cb = CB(lambda w, n, e: (got.append(np.ctypeslib.as_array(w, (n,)).copy()) if w and n else None) and 0 or 0)
    _es.espeak_SetSynthCallback(cb); _es.espeak_SetVoiceByName(voice.encode())
    _es.espeak_SetParameter(1, rate, 0); _es.espeak_SetParameter(3, pitch, 0)
    b = text.encode(); _es.espeak_Synth(b, len(b) + 1, 0, 0, 0, 1, None, None); _es.espeak_Synchronize()
    x = np.concatenate(got).astype(float) / 32768
    return signal.resample_poly(x, SR, _es.sr)

def silence(s): return np.zeros(round(s * SR))
def room(s, dbfs=-62):
    x = signal.lfilter([1], [1, -0.97], rng.standard_normal(round(s * SR))); return x * 10 ** ((dbfs - db(x)) / 20)
def fan(s, dbfs=-45):
    t = np.arange(round(s * SR)) / SR
    x = signal.lfilter(*signal.butter(2, 1800 / 24000), rng.standard_normal(len(t)))
    x = x / np.std(x) + sum(0.4 / k * np.sin(2 * np.pi * 118 * k * t + k) for k in range(1, 8))
    return x * 10 ** ((dbfs - db(x)) / 20)
def click(peak):
    """Short burst with a body resonance, plus the quieter release bounce."""
    n = int(.035 * SR); t = np.arange(n) / SR; f = rng.uniform(1800, 5200)
    x = rng.standard_normal(n) * np.exp(-t / .0018) + 1.2 * np.sin(2 * np.pi * f * t) * np.exp(-t / .004) + .5 * np.sin(2 * np.pi * rng.uniform(250, 600) * t) * np.exp(-t / .008)
    return x / np.abs(x).max() * peak
def presses(s, per_s=8, peak=.25):
    x = silence(s); at = []; t = .3
    while t < s - .2:
        for dt, g in ((0, 1), (rng.uniform(.05, .11), .6)):
            c = click(peak * g * rng.uniform(.5, 1)); i = int((t + dt) * SR); x[i:i + len(c)] += c[:len(x) - i]; at.append(t + dt)
        t += rng.exponential(1 / per_s) + .04
    return x, at
def music(s, dbfs=-20):
    x = silence(s); t = 0
    while t < s - .3:
        n = int(.28 * SR); k = np.arange(n) / SR
        note = sum(np.sign(np.sin(2 * np.pi * f * k)) * .2 for f in 220 * 2 ** (rng.choice([0, 3, 5, 7, 10, 12], 3) / 12)) * np.exp(-k * 4)
        note[:3000] += rng.standard_normal(3000) * np.exp(-np.arange(3000) / 600)
        i = int(t * SR); x[i:i + n] += note; t += .22
    return x * 10 ** ((dbfs - db(x)) / 20)
def speaker_to_mic(x, coupling_db, delay_ms=60):
    """Small speaker, plastic body and a little room, `coupling_db` below the played sound."""
    ir = np.zeros(int(.12 * SR)); ir[0] = 1; tail = rng.standard_normal(len(ir)) * np.exp(-np.arange(len(ir)) / (.02 * SR)) * .08; ir += tail
    y = signal.fftconvolve(x, ir)[:len(x)]; y = signal.sosfilt(signal.butter(2, [350, 9000], 'band', fs=SR, output='sos'), y)
    y = y * 10 ** ((db(x) + coupling_db - db(y)) / 20); k = int(delay_ms * SR / 1000)
    return np.concatenate([np.zeros(k), y])[:len(x)]
def fit(x, s):
    n = round(s * SR); return np.concatenate([x, np.zeros(max(0, n - len(x)))])[:n]

LINES = ["Hey, are you there? I am going left, watch the door.", "Nice shot! Get the health pack before he comes back.",
         "Wait, wait, pause it for a second.", "Pass me the ball. Shoot it now, three seconds left."]
def talk(voice='en-us', rate=165, pitch=50, gap=.7):
    """Returns speech with pauses and a mask of the frames where somebody is speaking."""
    parts = [silence(1.0)]
    for l in LINES: parts += [say(l, voice, rate, pitch), silence(gap)]
    x = np.concatenate(parts); x = x[:len(x) // N * N]
    e = np.mean(x.reshape(-1, N) ** 2, 1); return x, e > e.max() * 10 ** -3.0
VOICES = [('en-us', 165, 50), ('en-us+f3', 175, 60), ('en-us+m3', 150, 30), ('en-gb+f2', 190, 70)]
