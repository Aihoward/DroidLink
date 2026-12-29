"""python3 -m pytest -q tools/voice-dsp-tests   (needs numpy scipy pytest espeakng-loader and a C compiler)"""
import time
import pytest
from voicelab import *

DELAY = 4  # frames from microphone to output: 10 ms RNNoise + 30 ms look-ahead
def kept(op, mask): m = mask[:len(op) - DELAY]; return op[DELAY:][m].mean()
def report(**k): print('\nVOICE_DSP_RESULT', ' '.join(f'{a}={b}' for a, b in k.items()))

@pytest.mark.parametrize('voice', VOICES)
@pytest.mark.parametrize('loud', [-20, -32, -44])
def test_loud_and_quiet_speech_gets_through(voice, loud):
    x, m = talk(*voice); o, op, _ = run(level(x, loud) + room(len(x) / SR))
    report(voice=voice[0], input=loud, kept=round(kept(op, m), 3), output=round(db(o[np.repeat(op, N) > 0]), 1))
    assert kept(op, m) > .95

def test_first_syllable_is_not_cut():
    x, m = talk(gap=1.2); _, op, _ = run(level(x, -28) + room(len(x) / SR))
    starts = [i for i in range(60, len(m) - 40) if m[i] and not m[i - 60:i].any()]
    first = [op[i + DELAY:i + DELAY + 10].mean() for i in starts]
    report(words=len(first), first100ms=round(float(np.mean(first)), 3)); assert len(first) >= 4 and np.mean(first) > .8

@pytest.mark.parametrize('peak', [.05, .15, .4, .8])
def test_button_clicks_are_not_sent(peak):
    c, at = presses(20, 8, peak); mic = c + fan(20, -52); o, op, _ = run(mic, buttons=at); _, plain, _ = run(mic)
    report(click_peak=peak, presses=len(at), input=round(db(mic), 1), sent=round(op.mean(), 4), sent_without_key_hints=round(plain.mean(), 4))
    assert op.mean() < .005 and plain.mean() < .05

def test_mashing_does_not_hide_speech():
    x, m = talk(); s = len(x) / SR; c, at = presses(s, 8, .25)
    _, op, _ = run(level(x, -30) + c + fan(s, -52), buttons=at); report(kept=round(kept(op, m), 3)); assert kept(op, m) > .93

def test_fan_and_silence_are_not_sent():
    for noise in (fan(15, -38), fan(15, -50), room(15, -55), silence(5)):
        o, op, _ = run(noise); assert op.mean() < .005

def far_voice(): return level(np.concatenate([talk(*VOICES[1])[0], talk(*VOICES[2])[0]]), -18)

@pytest.mark.parametrize('coupling', [-8, -15, -25, -40])
@pytest.mark.parametrize('delay', [30, 90, 140, 240])
def test_friends_voice_does_not_come_back(coupling, delay):
    far = far_voice(); mic = speaker_to_mic(far, coupling, delay) + room(len(far) / SR)
    o, op, s = run(mic, ref=far); report(coupling=coupling, delay=delay, sent=round(op[150:].mean(), 4), learned=round(float(s['coupling'][-1])))
    assert op[150:].mean() < .05 and abs(s['coupling'][-1] - coupling) < 8

@pytest.mark.parametrize('coupling', [-8, -15, -25, -40])
def test_game_sound_and_dialogue_do_not_leak(coupling):
    far = far_voice(); game = music(len(far) / SR, -18)[:len(far)] + far * .8
    mic = speaker_to_mic(game, coupling, 70) + room(len(far) / SR)
    _, op, _ = run(mic, ref=game); _, off, _ = run(mic, ref=game, guard=0)
    report(coupling=coupling, sent=round(op[150:].mean(), 4), without_guard=round(off[150:].mean(), 4)); assert op[150:].mean() < .02

def test_player_is_heard_over_a_loud_game():
    x, m = talk(); far = far_voice()[:len(x)]; game = music(len(x) / SR, -18)[:len(x)] + far * .8
    for coupling, loud, least in ((-25, -28, .9), (-40, -28, .95), (-25, -20, .95), (-15, -20, .7)):
        _, op, _ = run(speaker_to_mic(game, coupling, 70) + level(x, loud), ref=game)
        report(coupling=coupling, voice=loud, kept=round(kept(op, m), 3)); assert kept(op, m) > least

def test_both_players_talk_at_once():
    x, m = talk(); far = far_voice()[:len(x)]
    for coupling, least in ((-40, .75), (-25, .65)):
        _, op, _ = run(speaker_to_mic(far, coupling, 70) + level(x, -28), ref=far)
        report(coupling=coupling, kept=round(kept(op, m), 3)); assert kept(op, m) > least

def test_levels_are_evened_out_without_clipping():
    x, _ = talk(); outs = []
    for loud in (-14, -26, -38):
        long = np.tile(level(x, loud), 3); o, op, _ = run(long); outs.append(level_active(o[len(o) // 2:])); assert np.abs(o).max() < 1
    report(spread_in=24, spread_out=round(max(outs) - min(outs), 1)); assert max(outs) - min(outs) < 14

def level_active(x):
    e = np.mean(x[:len(x) // N * N].reshape(-1, N) ** 2, 1); return 10 * np.log10(np.mean(e[e > e.max() * .01]))

def test_push_to_talk_and_light_mode_pass_sound():
    x, m = talk(); o, op, _ = run(level(x, -28), gate=0, noise=1); assert op.all() and db(o) > -40

def test_cost_per_frame():
    mic = talk()[0]; d = LIB.vd_create(); buf = (C.c_float * N)(*(mic[SR:SR + N] * 32767)); t = time.perf_counter()
    for _ in range(3000): LIB.vd_process(d, buf)
    ms = (time.perf_counter() - t) / 3; LIB.vd_destroy(d); report(ms_per_10ms_frame=round(ms, 3)); assert ms < 1

def test_game_sound_is_low_between_words():
    """While a player talks the gate is open. Game sound left over by the echo canceller must stay far below the voice."""
    x, m = talk(gap=.25); s = len(x) / SR; game = music(s, -14)[:len(x)]
    for coupling in (-30, -38):
        o, op, _ = run(level(x, -28) + speaker_to_mic(game, coupling, 70), ref=game)
        f = o.reshape(-1, N); e = 10 * np.log10(np.mean(f ** 2, 1) + 1e-12); near = m[:len(op) - DELAY]
        words = e[DELAY:][near]; pauses = e[DELAY:][~near & (op[DELAY:] == 1)]
        gap = np.mean(10 ** (words / 10)) / np.mean(10 ** (pauses / 10)); gap = 10 * np.log10(gap)
        report(leak=coupling, voice_db=round(10 * np.log10(np.mean(10 ** (words / 10))), 1), voice_over_game_db=round(gap, 1), kept=round(kept(op, m), 3)); assert gap > 20 and kept(op, m) > .93
