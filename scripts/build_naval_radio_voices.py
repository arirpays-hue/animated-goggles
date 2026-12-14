#!/usr/bin/env python3
"""
V25 Gritty Human Military Naval Radio Voice Generator!
Synthesizes authentic multi-crew English naval bridge/CIC radio comms using
expressive neural voices (edge-tts) + heavy Military VHF Radio DSP:
  - Multi-crew expressive casting (AndrewMultilingual, BrianMultilingual, Davis, Roger)
  - Natural human cadence, urgency pacing, and realistic naval callouts
  - Steel CIC/cockpit micro-reflections + heavy broadcast AGC radio compressor
  - Steep 4th-order VHF bandpass (460Hz - 2550Hz) + handset horn resonances (1220Hz & 2180Hz)
  - Asymmetric carbon-mic overdrive + voice-modulated VHF intermodulation fuzz
  - Subtle 9.5kHz radio codec crunch + pumping VHF static bed + organic RF crackles & flutter
  - Crisp PTT mic relay clicks, squelch bursts, CIC battle-stations klaxon, and Roger beep

Run automatically in GitHub Actions before `./gradlew assembleRelease`:
    python3 -m pip install --quiet edge-tts numpy scipy
    python3 scripts/build_naval_radio_voices.py
"""
import asyncio
import math
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np
from scipy import signal

OUT_DIR = Path("app/src/main/assets/naval_audio")
OUT_DIR.mkdir(parents=True, exist_ok=True)

# Distinct expressive neural voices with natural human prosody (no artificial pitch warping!)
VOICE_CMD = "en-US-AndrewMultilingualNeural"   # Natural, grounded Tactical Commander
VOICE_WPN = "en-US-BrianMultilingualNeural"    # Gritty, intense Weapons Officer
VOICE_AIR = "en-US-DavisNeural"                # Crisp Air / Sonar Operations
VOICE_BRG = "en-US-RogerNeural"                # Seasoned deep Bridge Watch Officer

PHRASES = [
    # (filename, spoken_text, voice, fallback_voice, rate, pitch, grit, with_klaxon, with_roger_beep)
    ("comms_direct_hit.wav",        "Good hit! Stay on target, keep firing!",               VOICE_WPN, VOICE_CMD, "+10%", "+0Hz", 1.05, False, True),
    ("comms_target_sunk.wav",       "Target's going down! Scratch one enemy warship!",      VOICE_CMD, VOICE_WPN, "+8%",  "-1Hz", 1.10, False, True),
    ("comms_roger_launch.wav",      "Copy that... missile away.",                           VOICE_WPN, VOICE_CMD, "+6%",  "+0Hz", 0.95, False, True),
    ("comms_torpedo_away.wav",      "Torpedo in the water! Running hot, locked on target.", VOICE_BRG, VOICE_CMD, "+8%",  "-1Hz", 1.05, False, True),
    ("comms_airstrike.wav",         "Viper flight inbound! Rolling in hot on target!",      VOICE_AIR, VOICE_WPN, "+12%", "+1Hz", 1.18, False, True),
    ("comms_salvo_launch.wav",      "Firing full salvo... all rockets away!",               VOICE_WPN, VOICE_CMD, "+9%",  "+0Hz", 1.12, False, True),
    ("comms_sonar_contact.wav",     "Sonar contact! Bearing marked... hostile hull below.", VOICE_AIR, VOICE_BRG, "+5%",  "+0Hz", 1.00, False, True),
    ("comms_incoming_alert.wav",    "Heads up! Incoming enemy fire, brace for impact!",     VOICE_CMD, VOICE_WPN, "+14%", "+1Hz", 1.22, True,  False),
    ("comms_miss_splash.wav",       "Splash, no joy... adjusting fire.",                    VOICE_BRG, VOICE_CMD, "+5%",  "-1Hz", 0.95, False, True),
    ("comms_ambient_chatter_0.wav", "Bridge to C I C... all stations report green, over.",  VOICE_BRG, VOICE_CMD, "+2%",  "-1Hz", 0.92, False, True),
    ("comms_ambient_chatter_1.wav", "Radar sweep's clear... holding steady, over.",         VOICE_AIR, VOICE_CMD, "+3%",  "+0Hz", 0.92, False, True),
]


def biquad_peaking(samples: np.ndarray, sr: int, freq_hz: float, q: float, gain_db: float) -> np.ndarray:
    w0 = 2.0 * math.pi * freq_hz / sr
    cos_w0 = math.cos(w0)
    sin_w0 = math.sin(w0)
    alpha = sin_w0 / (2.0 * q)
    a_gain = 10.0 ** (gain_db / 40.0)
    b0 = 1.0 + alpha * a_gain
    b1 = -2.0 * cos_w0
    b2 = 1.0 - alpha * a_gain
    a0 = 1.0 + alpha / a_gain
    a1 = -2.0 * cos_w0
    a2 = 1.0 - alpha / a_gain
    return signal.lfilter([b0 / a0, b1 / a0, b2 / a0], [1.0, a1 / a0, a2 / a0], samples)


def apply_agc_compressor(x: np.ndarray, sr: int, target_rms: float = 0.28) -> np.ndarray:
    """Broadcast/military radio AGC compressor: lifts breaths & quiet consonants, squashes peaks."""
    att = math.exp(-1.0 / (sr * 0.004))
    rel = math.exp(-1.0 / (sr * 0.065))
    env = 0.08
    out = np.empty_like(x)
    for i in range(len(x)):
        a = abs(x[i])
        env = att * env + (1.0 - att) * a if a > env else rel * env + (1.0 - rel) * a
        gain = min(4.2, target_rms / max(env, 0.045))
        out[i] = x[i] * gain
    return out


def apply_military_radio_dsp(
    pcm_samples: np.ndarray,
    sr: int,
    seed: int,
    grit: float = 1.0,
    with_klaxon: bool = False,
    with_roger_beep: bool = True,
) -> np.ndarray:
    rng = np.random.default_rng(seed)
    x = pcm_samples.astype(np.float64)
    x = x - np.mean(x)

    # Trim silence tightly so radio callouts punch immediately in combat
    peak_raw = np.max(np.abs(x)) + 1e-9
    idx = np.where(np.abs(x) > peak_raw * 0.016)[0]
    if len(idx) > int(sr * 0.10):
        start = max(0, idx[0] - int(sr * 0.018))
        end = min(len(x), idx[-1] + int(sr * 0.032))
        x = x[start:end]

    # Normalize pre-DSP
    x = x / (np.max(np.abs(x)) + 1e-9) * 0.80

    # 1. Steel CIC Bridge / Helmet-Mic micro-box reflections (adds realistic physical space)
    box = x.copy()
    for d_ms, g in [(7.0, 0.16), (15.5, 0.10), (26.0, 0.06)]:
        d = int(sr * d_ms / 1000.0)
        if d < len(box):
            box[d:] += x[:-d] * g
    x = box

    # 2. Steep 4th-order Military VHF Bandpass (460 Hz - 2550 Hz: authentic blurred/narrow handset!)
    nyq = sr * 0.5
    b_hp, a_hp = signal.butter(4, 460.0 / nyq, btype="high")
    b_lp, a_lp = signal.butter(4, min(2550.0, nyq * 0.90) / nyq, btype="low")
    x = signal.lfilter(b_lp, a_lp, signal.lfilter(b_hp, a_hp, x))

    # 3. Military Handset / Cockpit Speaker Horn Resonances
    x = biquad_peaking(x, sr, freq_hz=1220.0, q=1.35, gain_db=5.0)
    x = biquad_peaking(x, sr, freq_hz=2180.0, q=1.55, gain_db=4.4)

    # 4. Heavy Radio AGC Compressor (squashes dynamics so voice feels intense & live-broadcast)
    x = apply_agc_compressor(x, sr, target_rms=0.30)

    # 5. Asymmetric Carbon-Mic Overdrive + Voice-Modulated VHF Fuzz/Blur
    x = x / (np.max(np.abs(x)) + 1e-9) * 0.92
    drive = 2.65 * grit
    driven = np.tanh(x * drive + 0.16 * (x * x)) / math.tanh(drive)

    # Voice-coupled intermodulation fuzz (subtle gritty crackle that rides on spoken syllables!)
    b_fuzz, a_fuzz = signal.butter(2, [800.0 / nyq, min(2950.0, nyq * 0.90) / nyq], btype="band")
    fuzz_noise = signal.lfilter(b_fuzz, a_fuzz, rng.standard_normal(len(driven)))
    fuzz_noise = fuzz_noise / (np.std(fuzz_noise) + 1e-9)
    driven = driven + fuzz_noise * np.abs(driven) * (0.095 * grit)

    # 6. Subtle 9.5 kHz Tactical Radio Codec Sample-Hold Crunch (26% blend)
    step = max(2, int(round(sr / 9500.0)))
    crunched = np.repeat(driven[::step], step)[:len(driven)]
    crunched = signal.lfilter(b_lp, a_lp, crunched)
    speech = driven * 0.74 + crunched * 0.26

    # 7. Living VHF Carrier Static Bed + Sparse Organic RF Crackles + Subtle Signal Flutter + Faint 180Hz Ship Hum
    t_sp = np.arange(len(speech)) / sr
    flutter = 1.0 - (0.11 * grit) * (0.5 + 0.5 * np.sin(2.0 * np.pi * (4.3 + (seed % 5) * 0.7) * t_sp + 0.6))
    speech = speech * flutter

    b_st, a_st = signal.butter(3, [650.0 / nyq, min(3200.0, nyq * 0.92) / nyq], btype="band")
    static_bed = signal.lfilter(b_st, a_st, rng.standard_normal(len(speech)))
    static_bed = static_bed / (np.std(static_bed) + 1e-9) * (0.048 * grit)

    # Organic radio static crackle pops
    crackle_imp = (rng.random(len(speech)) < (0.00065 * grit)).astype(np.float64) * rng.choice([-1.0, 1.0], size=len(speech))
    crackle = signal.lfilter(b_st, a_st, crackle_imp) * 0.42

    # Faint warship bridge/engine hum (180Hz + 360Hz)
    hum = (np.sin(2.0 * np.pi * 180.0 * t_sp) * 0.008 + np.sin(2.0 * np.pi * 360.0 * t_sp) * 0.005)

    # Re-apply final VHF speaker band-limit so static, crackle & speech fuse into one cohesive radio channel!
    b_fin_hp, a_fin_hp = signal.butter(2, 420.0 / nyq, btype="high")
    b_fin_lp, a_fin_lp = signal.butter(2, min(2850.0, nyq * 0.92) / nyq, btype="low")
    speech = signal.lfilter(b_fin_lp, a_fin_lp, signal.lfilter(b_fin_hp, a_fin_hp, speech * 0.86 + static_bed + crackle + hum))
    speech = np.tanh(speech * 1.35) / math.tanh(1.35)

    parts = []
    # Opening PTT mic relay click + gritty squelch burst
    sq1_n = int(sr * 0.042)
    sq1 = signal.lfilter(b_st, a_st, rng.standard_normal(sq1_n))
    sq1 = sq1 / (np.max(np.abs(sq1)) + 1e-9) * np.hanning(sq1_n) * 0.44
    clk_n = int(sr * 0.014)
    t_clk = np.arange(clk_n) / sr
    clk = (np.sin(2.0 * np.pi * 1760.0 * t_clk) + 0.5 * np.sin(2.0 * np.pi * 920.0 * t_clk)) * np.exp(-t_clk / 0.0032) * 0.34
    parts.extend([sq1, clk])

    # Optional urgent CIC battle-stations two-tone klaxon before incoming alert
    if with_klaxon:
        tk = np.arange(int(sr * 0.40)) / sr
        active = ((tk < 0.15) | ((tk >= 0.21) & (tk < 0.36))).astype(np.float64)
        b_klp, a_klp = signal.butter(2, 70.0 / nyq, btype="low")
        env_k = np.clip(signal.lfilter(b_klp, a_klp, active), 0.0, 1.0)
        klax = (np.sin(2.0 * np.pi * 540.0 * tk) + 0.65 * np.sin(2.0 * np.pi * 810.0 * tk)) * env_k * 0.38
        parts.append(klax)
        parts.append(np.zeros(int(sr * 0.024)))

    parts.append(speech)

    # Closing Roger beep + gritty VHF squelch tail
    if with_roger_beep:
        rb_n = int(sr * 0.056)
        t_rb = np.arange(rb_n) / sr
        rb = np.sin(2.0 * np.pi * 1340.0 * t_rb) * np.hanning(rb_n) * 0.28
        parts.append(rb)
    sq2_n = int(sr * 0.046)
    sq2 = signal.lfilter(b_st, a_st, rng.standard_normal(sq2_n))
    sq2 = sq2 / (np.max(np.abs(sq2)) + 1e-9) * np.hanning(sq2_n) * 0.40
    parts.append(sq2)

    out = np.concatenate(parts)
    out = out / (np.max(np.abs(out)) + 1e-9) * 0.90
    return np.clip(np.round(out * 32767.0), -32768, 32767).astype(np.int16)


def read_wav_mono(path: Path):
    with wave.open(str(path), "rb") as wf:
        sr = wf.getframerate()
        ch = wf.getnchannels()
        raw = wf.readframes(wf.getnframes())
    arr = np.frombuffer(raw, dtype=np.int16).astype(np.float64) / 32768.0
    if ch > 1:
        arr = arr.reshape(-1, ch).mean(axis=1)
    return arr, sr


def write_wav_mono(path: Path, pcm16: np.ndarray, sr: int):
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(pcm16.tobytes())


async def synthesize_one(edge_tts, tmp_dir: Path, idx: int, spec: tuple):
    filename, text, voice, fallback_voice, rate, pitch, grit, with_klaxon, with_roger = spec
    mp3_path = tmp_dir / f"{idx:02d}_raw.mp3"
    raw_wav = tmp_dir / f"{idx:02d}_raw.wav"
    out_wav = OUT_DIR / filename

    voices_to_try = [voice, fallback_voice, "en-US-ChristopherNeural", "en-US-GuyNeural"]
    last_err = None
    for v_try in voices_to_try:
        try:
            comm = edge_tts.Communicate(text=text, voice=v_try, rate=rate, pitch=pitch)
            await comm.save(str(mp3_path))
            if mp3_path.exists() and mp3_path.stat().st_size > 1024:
                break
        except Exception as e:
            last_err = e
            await asyncio.sleep(0.8)
    else:
        raise RuntimeError(f"edge-tts failed for {filename}: {last_err}")

    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(mp3_path), "-ac", "1", "-ar", "22050", "-sample_fmt", "s16", str(raw_wav)],
        check=True,
    )
    samples, sr = read_wav_mono(raw_wav)
    processed = apply_military_radio_dsp(samples, sr, seed=202625 + idx, grit=grit, with_klaxon=with_klaxon, with_roger_beep=with_roger)
    write_wav_mono(out_wav, processed, sr)
    dur = len(processed) / sr
    print(f"  [OK] {filename:30s} | {dur:4.2f}s | {out_wav.stat().st_size/1024:6.1f} KB | \"{text}\"")


async def main():
    import edge_tts
    with tempfile.TemporaryDirectory() as td:
        tmp_dir = Path(td)
        for idx, spec in enumerate(PHRASES):
            await synthesize_one(edge_tts, tmp_dir, idx, spec)
    print(f"Done! Generated {len(PHRASES)} V25 gritty human military radio WAVs in {OUT_DIR}/")


if __name__ == "__main__":
    asyncio.run(main())
