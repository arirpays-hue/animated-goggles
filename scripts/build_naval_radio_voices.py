#!/usr/bin/env python3
"""
V27 Massive Multi-Crew Naval Radio Comms, Panicked Distress & Full Conversations Generator (75 Clips!)
Synthesizes authentic 1-, 2-, and 3-turn English naval Bridge/CIC/Pilot radio conversations
using 4 Male + 2 Female Microsoft Neural Voices (edge-tts) + heavy Military VHF Radio DSP:
  - Male Voices:  AndrewMultilingual (Commander), BrianMultilingual (Weapons),
                  Christopher (Pilot/Spotter), Roger (Deep Bridge Watch)
  - Female Voices: AvaMultilingual (CIC Tactical), Jenny (Sonar / Air Control)
  - Multi-turn stitching with authentic PTT release squelch -> air gap -> next mic key-up click
  - Steep 4th-order VHF bandpass (460Hz-2550Hz) + handset resonances + AGC radio compressor
  - Asymmetric carbon-mic overdrive + voice-coupled VHF fuzz + 9.5kHz codec crunch + static/crackles
  - Encodes compact 48kbps mono MP3s (~1.1 MB total for all 55 conversations!) into:
      app/src/main/assets/naval_audio/radio_*.mp3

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

# 4 Authoritative Male Voices + 2 Crisp Female CIC/Sonar Voices
M_CMD = "en-US-AndrewMultilingualNeural"   # Male Tactical Commander
M_WPN = "en-US-BrianMultilingualNeural"    # Male Gritty Weapons Officer
M_AIR = "en-US-ChristopherNeural"          # Male Pilot / Spotter
M_BRG = "en-US-RogerNeural"                # Deep Male Bridge Watch Officer
F_CIC = "en-US-AvaMultilingualNeural"      # Female CIC Tactical Officer
F_SON = "en-US-JennyNeural"                # Female Sonar / Air Control

FALLBACK_MALE = [M_CMD, M_WPN, M_AIR, M_BRG, "en-US-GuyNeural"]
FALLBACK_FEMALE = [F_CIC, F_SON, "en-US-AriaNeural"]

# Each entry: (clip_id, with_klaxon, with_roger_beep, turns)
# Each turn:  (voice, is_male, rate, pitch, grit, spoken_text)
CONVERSATIONS = [
    # --- 1. DIRECT HITS (7 clips + user's comms_hit_target.mp3 = 8 total!) ---
    ("radio_hit_01", False, True, [
        (M_WPN, True,  "+10%", "+0Hz", 1.08, "Direct hit on their hull! Black smoke rising!"),
        (F_CIC, False, "+8%",  "+0Hz", 1.00, "Copy that, Weapons! Hold that bearing and keep pouring it on!"),
    ]),
    ("radio_hit_02", False, True, [
        (M_AIR, True,  "+11%", "-1Hz", 1.15, "Boom! Right through their deck armor, secondary explosions confirmed!"),
        (M_CMD, True,  "+8%",  "+0Hz", 1.04, "Outstanding shot! Reload and hit em again!"),
    ]),
    ("radio_hit_03", False, True, [
        (M_WPN, True,  "+9%",  "+0Hz", 1.10, "Solid impact! Enemy superstructure is burning!"),
    ]),
    ("radio_hit_04", False, True, [
        (F_CIC, False, "+8%",  "+0Hz", 1.02, "Radar confirms heavy hull breach on that grid! They are hurting!"),
        (M_WPN, True,  "+10%", "+0Hz", 1.08, "Roger! Next round is already in the tube!"),
    ]),
    ("radio_hit_05", False, True, [
        (M_CMD, True,  "+8%",  "-1Hz", 1.05, "Right on the money! Stay locked on that sector!"),
    ]),
    ("radio_hit_06", False, True, [
        (M_BRG, True,  "+7%",  "-1Hz", 1.04, "Visual on fire and debris off their port bow, Commander!"),
        (M_CMD, True,  "+8%",  "+0Hz", 1.04, "Good! Do not give em a second to recover!"),
    ]),
    ("radio_hit_07", False, True, [
        (M_WPN, True,  "+10%", "+0Hz", 1.12, "Target struck! Sparks and flames across their deck!"),
    ]),

    # --- 2. HOT STREAKS / MULTI-HIT COMBOS (6 clips) ---
    ("radio_streak_01", False, True, [
        (M_WPN, True,  "+11%", "+0Hz", 1.12, "Another direct hit! We are tearing right through their armor!"),
        (M_CMD, True,  "+9%",  "+0Hz", 1.08, "That is how we fight! Keep the pressure on, do not let up!"),
    ]),
    ("radio_streak_02", False, True, [
        (F_CIC, False, "+9%",  "+0Hz", 1.04, "Back to back hits! Enemy damage control is completely overwhelmed!"),
        (M_WPN, True,  "+10%", "+0Hz", 1.12, "Copy! Walking fire right down their keel!"),
    ]),
    ("radio_streak_03", False, True, [
        (M_BRG, True,  "+8%",  "-1Hz", 1.06, "Three in a row, sir! Their whole midsection is an inferno!"),
        (M_CMD, True,  "+10%", "+0Hz", 1.10, "Finish that warship! All batteries stay hot!"),
    ]),
    ("radio_streak_04", False, True, [
        (M_WPN, True,  "+11%", "+0Hz", 1.14, "Dead center again! They have got nowhere to run!"),
    ]),
    ("radio_streak_05", False, True, [
        (M_AIR, True,  "+10%", "-1Hz", 1.16, "Unbelievable shooting down there! Every shell is finding steel!"),
        (F_CIC, False, "+8%",  "+0Hz", 1.02, "Roger that, Spotter! Locking next strike coordinates now!"),
    ]),
    ("radio_streak_06", False, True, [
        (M_CMD, True,  "+9%",  "-1Hz", 1.10, "Hammering em nonstop! Push the advantage!"),
    ]),

    # --- 3. ENEMY SHIP SUNK (7 full dramatic conversations!) ---
    ("radio_sunk_01", False, True, [
        (M_WPN, True,  "+10%", "+0Hz", 1.12, "She is breaking in half! Enemy warship is going under!"),
        (F_CIC, False, "+8%",  "+0Hz", 1.02, "Confirmed, contact lost on surface radar! Target destroyed!"),
        (M_CMD, True,  "+8%",  "-1Hz", 1.08, "Scratch one hostile! Shift fire to the next bogey!"),
    ]),
    ("radio_sunk_02", False, True, [
        (M_BRG, True,  "+8%",  "-1Hz", 1.08, "Massive magazine blast! Enemy vessel just went beneath the waves!"),
        (M_CMD, True,  "+7%",  "+0Hz", 1.05, "Roger! Mark her sunk and keep scanning the horizon!"),
    ]),
    ("radio_sunk_03", False, True, [
        (F_SON, False, "+8%",  "+0Hz", 1.02, "Hull implosion confirmed on hydrophones! Enemy submarine is history!"),
        (M_CMD, True,  "+8%",  "-1Hz", 1.06, "Outstanding work, Sonar! Clear that sector!"),
    ]),
    ("radio_sunk_04", False, True, [
        (M_AIR, True,  "+11%", "-1Hz", 1.16, "Capital ship going down! Oil slick and wreckage everywhere!"),
        (M_WPN, True,  "+9%",  "+0Hz", 1.10, "Copy! That is a major blow to their fleet!"),
    ]),
    ("radio_sunk_05", False, True, [
        (M_CMD, True,  "+9%",  "-1Hz", 1.12, "Target eliminated! Send the rest of em to the bottom!"),
    ]),
    ("radio_sunk_06", False, True, [
        (M_WPN, True,  "+10%", "+0Hz", 1.12, "Direct kill shot! She is rolling over and sinking fast!"),
        (F_CIC, False, "+8%",  "+0Hz", 1.02, "Affirmative! Updating tactical plot, one fewer threat!"),
    ]),
    ("radio_sunk_07", False, True, [
        (M_BRG, True,  "+7%",  "-1Hz", 1.05, "Enemy vessel completely neutralized, Commander! Nothing left but foam!"),
        (M_CMD, True,  "+7%",  "+0Hz", 1.04, "Copy, Bridge! Stay sharp, they still have ships out there!"),
    ]),

    # --- 4. CANNON & MISSILE LAUNCHES (5 clips) ---
    ("radio_launch_01", False, True, [
        (M_CMD, True,  "+8%",  "-1Hz", 1.02, "Weapons, fire solution approved! Let em have it!"),
        (M_WPN, True,  "+10%", "+0Hz", 1.06, "Copy! Cruise missile away!"),
    ]),
    ("radio_launch_02", False, True, [
        (M_WPN, True,  "+9%",  "+0Hz", 1.04, "Shot out! Bird is in the air, tracking to target!"),
    ]),
    ("radio_launch_03", False, True, [
        (F_CIC, False, "+8%",  "+0Hz", 1.00, "Coordinates locked! Cleared hot to engage!"),
        (M_WPN, True,  "+10%", "+0Hz", 1.06, "Roger that, missile away!"),
    ]),
    ("radio_launch_04", False, True, [
        (M_CMD, True,  "+8%",  "-1Hz", 1.05, "Firing main battery! Splash in three, two, one!"),
    ]),
    ("radio_launch_05", False, True, [
        (M_WPN, True,  "+9%",  "+0Hz", 1.06, "Vertical launch hot! Missile away on your mark!"),
    ]),

    # --- 5. TORPEDO LAUNCHES (3 clips) ---
    ("radio_torp_01", False, True, [
        (M_CMD, True,  "+8%",  "-1Hz", 1.05, "Flood tube one and fire! Sweep that whole column!"),
        (M_WPN, True,  "+10%", "+0Hz", 1.08, "Torpedo in the water! Running hot and straight!"),
    ]),
    ("radio_torp_02", False, True, [
        (M_WPN, True,  "+9%",  "+0Hz", 1.06, "Fish away! Acoustic seeker armed!"),
        (F_SON, False, "+7%",  "+0Hz", 1.00, "Tracking torpedo wake... fast and quiet, Commander!"),
    ]),
    ("radio_torp_03", False, True, [
        (M_BRG, True,  "+8%",  "-1Hz", 1.06, "Heavy torpedo launched! Locking onto enemy keel!"),
    ]),

    # --- 6. FIGHTER JETS AIRSTRIKE (3 clips) ---
    ("radio_jets_01", False, True, [
        (M_AIR, True,  "+12%", "+0Hz", 1.20, "Viper flight on approach! Diving hot along that row, bombs away!"),
        (M_CMD, True,  "+8%",  "-1Hz", 1.05, "Copy, Viper! Light up everything in that lane!"),
    ]),
    ("radio_jets_02", False, True, [
        (F_SON, False, "+9%",  "+0Hz", 1.04, "Strike package, you are cleared hot for low altitude bombing run!"),
        (M_AIR, True,  "+12%", "+0Hz", 1.20, "Roger control! Afterburners lit, rolling in now!"),
    ]),
    ("radio_jets_03", False, True, [
        (M_AIR, True,  "+12%", "-1Hz", 1.22, "Twin stealth jets screaming overhead! Dropping ordnance now!"),
    ]),

    # --- 7. 5-MISSILE SALVO (3 clips) ---
    ("radio_salvo_01", False, True, [
        (M_CMD, True,  "+9%",  "-1Hz", 1.08, "Open all launch cells! Saturate that grid with a full salvo!"),
        (M_WPN, True,  "+11%", "+0Hz", 1.14, "Rockets away! Five birds outbound, impact imminent!"),
    ]),
    ("radio_salvo_02", False, True, [
        (M_WPN, True,  "+10%", "+0Hz", 1.14, "Unleashing full missile barrage! Rain fire on em!"),
    ]),
    ("radio_salvo_03", False, True, [
        (F_CIC, False, "+8%",  "+0Hz", 1.02, "Cross pattern salvo programmed! Cleared to launch!"),
        (M_WPN, True,  "+10%", "+0Hz", 1.10, "Copy! Firing all five missiles now!"),
    ]),

    # --- 8. SONAR & SATELLITE RECON (4 clips) ---
    ("radio_recon_01", False, True, [
        (F_SON, False, "+7%",  "+0Hz", 1.00, "Active sonar ping complete! Picking up metallic hull echoes below!"),
        (M_CMD, True,  "+7%",  "-1Hz", 1.04, "Good catch! Mark those contacts on the tactical chart!"),
    ]),
    ("radio_recon_02", False, True, [
        (M_CMD, True,  "+7%",  "-1Hz", 1.02, "Orbital spy satellite passing overhead, give me a thermal sweep!"),
        (F_CIC, False, "+8%",  "+0Hz", 1.00, "Copy, Commander! Locking enemy heat signatures now!"),
    ]),
    ("radio_recon_03", False, True, [
        (M_BRG, True,  "+7%",  "-1Hz", 1.02, "Sonar pulse out! Watch the scope for mines and hidden hulls!"),
    ]),
    ("radio_recon_04", False, True, [
        (M_AIR, True,  "+9%",  "+0Hz", 1.08, "Recon telemetry received! We have got eyes on their formation!"),
        (M_CMD, True,  "+8%",  "-1Hz", 1.04, "Roger! Prepare weapons to engage!"),
    ]),

    # --- 9. MISS / SPLASH (4 clips) ---
    ("radio_miss_01", False, True, [
        (M_AIR, True,  "+8%",  "+0Hz", 1.04, "Splash in open water, no joy on that grid!"),
        (M_WPN, True,  "+7%",  "+0Hz", 1.00, "Copy, adjusting firing solution for the next round!"),
    ]),
    ("radio_miss_02", False, True, [
        (M_BRG, True,  "+6%",  "-1Hz", 0.98, "Clean water there! Shift our aim and try another sector!"),
    ]),
    ("radio_miss_03", False, True, [
        (F_CIC, False, "+7%",  "+0Hz", 0.98, "Negative impact, just ocean spray!"),
        (M_CMD, True,  "+6%",  "-1Hz", 1.00, "Stay calm, narrow down the search pattern!"),
    ]),
    ("radio_miss_04", False, True, [
        (M_WPN, True,  "+8%",  "+0Hz", 1.00, "Missed em! Recalibrating range now!"),
    ]),

    # --- 10. INCOMING ENEMY ALERT & FLEET UNDER FIRE (5 clips with CIC klaxon!) ---
    ("radio_alert_01", True, False, [
        (F_CIC, False, "+12%", "+0Hz", 1.16, "Warning! Multiple hostile launches detected on radar!"),
        (M_CMD, True,  "+12%", "+0Hz", 1.22, "All hands, brace for impact! Evasive maneuvers!"),
    ]),
    ("radio_alert_02", True, False, [
        (M_BRG, True,  "+11%", "+0Hz", 1.18, "We are taking fire! Hull breach on deck two, damage control scrambling!"),
        (M_CMD, True,  "+10%", "+0Hz", 1.16, "Hold her together, Bridge! Return fire on my mark!"),
    ]),
    ("radio_alert_03", True, False, [
        (M_WPN, True,  "+12%", "+0Hz", 1.22, "Mayday! Enemy just sunk one of our warships!"),
        (M_CMD, True,  "+10%", "-1Hz", 1.18, "Stay focused! Make em pay for that ship!"),
    ]),
    ("radio_alert_04", True, False, [
        (M_BRG, True,  "+12%", "+0Hz", 1.22, "Heads up! Crimson Armada smart weapon inbound!"),
    ]),
    ("radio_alert_05", True, False, [
        (F_CIC, False, "+11%", "+0Hz", 1.14, "Alert! Enemy fire hitting our fleet! Pumps at maximum!"),
        (M_BRG, True,  "+10%", "-1Hz", 1.16, "Copy, C I C! Fighting the fires now!"),
    ]),

    # --- 10B. PANICKED FLEET HIT DISTRESS CALLS (12 intense, frantic clips!) ---
    ("radio_panic_hit_01", True, False, [
        (M_WPN, True,  "+16%", "+2Hz", 1.28, "We're hit! Oh God, we're hit! Fire spreading across the main deck!"),
        (F_CIC, False, "+15%", "+1Hz", 1.22, "Damage control teams to deck two right now! Seal those bulkheads!"),
    ]),
    ("radio_panic_hit_02", True, False, [
        (M_BRG, True,  "+16%", "+1Hz", 1.30, "Direct hit on our starboard side! Water is pouring into the engine room!"),
        (M_CMD, True,  "+14%", "+1Hz", 1.24, "Close the watertight doors! Get every pump running, move it!"),
    ]),
    ("radio_panic_hit_03", True, False, [
        (F_CIC, False, "+16%", "+2Hz", 1.26, "Brace! Brace! That missile tore right through our hull! We are losing power!"),
        (M_BRG, True,  "+15%", "+1Hz", 1.28, "Switching to backup generators! Hold on, we're listing hard to port!"),
    ]),
    ("radio_panic_hit_04", True, False, [
        (M_WPN, True,  "+17%", "+2Hz", 1.32, "Ah! Smoke everywhere down here! I can't see the console! Need fire suppression NOW!"),
    ]),
    ("radio_panic_hit_05", True, False, [
        (M_AIR, True,  "+16%", "+2Hz", 1.30, "Flight deck is on fire! Fuel lines ruptured, get the crews clear!"),
        (M_CMD, True,  "+15%", "+1Hz", 1.26, "Foam on the deck immediately! Do not let that fire reach the hangar!"),
    ]),
    ("radio_panic_hit_06", True, False, [
        (F_SON, False, "+16%", "+2Hz", 1.26, "Hull breach in compartment three! Pressure dropping fast, we're taking on water!"),
        (M_CMD, True,  "+14%", "+1Hz", 1.24, "Blow emergency ballast! Keep that submarine afloat!"),
    ]),
    ("radio_panic_hit_07", True, False, [
        (M_BRG, True,  "+15%", "+1Hz", 1.28, "They got our range! Another blast like that and we're finished!"),
        (M_WPN, True,  "+16%", "+2Hz", 1.28, "Working as fast as I can, Bridge! Rerouting targeting power!"),
    ]),
    ("radio_panic_hit_08", True, False, [
        (M_WPN, True,  "+17%", "+2Hz", 1.32, "Secondary explosion in turret two! Medics to the gun deck, hurry!"),
        (F_CIC, False, "+15%", "+1Hz", 1.24, "Medical teams en route! Keep fighting, do not abandon your post!"),
    ]),
    ("radio_panic_hit_09", True, False, [
        (M_CMD, True,  "+16%", "+1Hz", 1.28, "We're taking a beating out here! Fire teams, report status!"),
        (M_BRG, True,  "+16%", "+2Hz", 1.30, "Fires raging on two decks, Captain! Hull integrity is critical!"),
    ]),
    ("radio_panic_hit_10", True, False, [
        (F_CIC, False, "+17%", "+2Hz", 1.28, "Emergency! Steering is jammed and fires are spreading toward the magazine!"),
        (M_CMD, True,  "+15%", "+1Hz", 1.26, "Flood the forward sprinkler system right now! Save the ship!"),
    ]),
    ("radio_panic_hit_11", True, False, [
        (M_AIR, True,  "+16%", "+2Hz", 1.30, "Our warship is burning heavy down there! Thick black smoke billowing off the stern!"),
    ]),
    ("radio_panic_hit_12", True, False, [
        (M_BRG, True,  "+17%", "+2Hz", 1.32, "Hit amidships! Alarms screaming on every panel! We can barely stay upright!"),
        (M_CMD, True,  "+15%", "+1Hz", 1.26, "Counter-flood starboard tanks! Hang on, crew, hit em back!"),
    ]),

    # --- 10C. PANICKED PLAYER SHIP SUNK / MAYDAY ABANDON SHIP (8 dramatic clips!) ---
    ("radio_panic_sunk_01", True, False, [
        (M_BRG, True,  "+17%", "+2Hz", 1.34, "Mayday! Mayday! She is breaking apart! Abandon ship! Abandon ship!"),
        (F_CIC, False, "+15%", "+1Hz", 1.26, "All hands into the lifeboats! We've lost her, Commander!"),
        (M_CMD, True,  "+14%", "+0Hz", 1.22, "Damn it! Rescue choppers move in! Remaining ships, avenge them!"),
    ]),
    ("radio_panic_sunk_02", True, False, [
        (M_WPN, True,  "+18%", "+2Hz", 1.34, "The magazine just blew! We're going under! Get to the rafts, MOVE!"),
        (M_CMD, True,  "+14%", "+1Hz", 1.24, "We just lost a ship! Keep your heads, do not let them sink another!"),
    ]),
    ("radio_panic_sunk_03", True, False, [
        (F_SON, False, "+17%", "+2Hz", 1.30, "Submarine hull just collapsed! Lost all contact! She's gone!"),
        (M_CMD, True,  "+14%", "+0Hz", 1.22, "No! Mark their position and tear that enemy fleet apart!"),
    ]),
    ("radio_panic_sunk_04", True, False, [
        (M_AIR, True,  "+17%", "+2Hz", 1.34, "Our carrier is capsizing! She's going down fast! Launch every lifeboat!"),
        (F_CIC, False, "+16%", "+2Hz", 1.28, "All escort vessels, scramble rescue boats! We lost the flagship!"),
    ]),
    ("radio_panic_sunk_05", True, False, [
        (M_BRG, True,  "+17%", "+2Hz", 1.34, "Water over the bridge! We can't hold her! Every man for himself, get out!"),
    ]),
    ("radio_panic_sunk_06", True, False, [
        (F_CIC, False, "+16%", "+2Hz", 1.28, "SOS! Our destroyer just split in two! Survivors in the water!"),
        (M_CMD, True,  "+14%", "+1Hz", 1.24, "Copy! Deploying rescue flares! All surviving ships, open fire!"),
    ]),
    ("radio_panic_sunk_07", True, False, [
        (M_WPN, True,  "+17%", "+2Hz", 1.32, "She's sinking! Bulkheads failed, get off the deck before she drags us down!"),
        (M_BRG, True,  "+15%", "+1Hz", 1.28, "Sound the abandon ship horn! Go, go, go!"),
    ]),
    ("radio_panic_sunk_08", True, False, [
        (M_BRG, True,  "+16%", "+2Hz", 1.32, "Mayday! Mayday! Our vessel is going beneath the waves!"),
        (M_CMD, True,  "+14%", "+0Hz", 1.22, "Hold the line, fleet! Make them pay for every hull we lost!"),
    ]),

    # --- 11. SPECIAL COMBAT EVENTS: MINE, CRATE & BATTLE START (3 clips) ---
    ("radio_mine_01", False, True, [
        (M_WPN, True,  "+11%", "+0Hz", 1.16, "Whoa! We clipped an underwater sea mine! Chain reaction across three sectors!"),
        (M_CMD, True,  "+9%",  "-1Hz", 1.12, "Brace yourselves! The enemy definitely heard that blast!"),
    ]),
    ("radio_crate_01", False, True, [
        (M_BRG, True,  "+8%",  "-1Hz", 1.02, "Supply crate recovered! Extra ordnance and repair kits aboard!"),
        (M_CMD, True,  "+8%",  "+0Hz", 1.02, "Outstanding! Patch the hull and load those weapons!"),
    ]),
    ("radio_start_01", False, True, [
        (M_CMD, True,  "+8%",  "-1Hz", 1.06, "All stations, battle stations! Enemy armada spotted on the horizon!"),
        (F_CIC, False, "+8%",  "+0Hz", 1.02, "Weapons hot and radar spinning, Commander! Ready to engage!"),
    ]),

    # --- 12. FULL LIVING BRIDGE & CIC AMBIENT CONVERSATIONS (5 clips) ---
    ("radio_chatter_01", False, True, [
        (M_BRG, True,  "+3%",  "-1Hz", 0.94, "Bridge to C I C, how is the surface picture looking?"),
        (F_CIC, False, "+4%",  "+0Hz", 0.94, "All stations report green, Bridge. Holding radar sweep steady, over."),
    ]),
    ("radio_chatter_02", False, True, [
        (M_AIR, True,  "+5%",  "+0Hz", 1.10, "Recon chopper checking in... seas are choppy, visibility holding."),
        (M_BRG, True,  "+3%",  "-1Hz", 0.96, "Copy, Recon. Keep an eye on their flank and report any movement, over."),
    ]),
    ("radio_chatter_03", False, True, [
        (M_WPN, True,  "+5%",  "+0Hz", 0.98, "Weapons deck to Commander, magazines full and launchers pressurized."),
        (M_CMD, True,  "+3%",  "-1Hz", 0.96, "Roger that, Weapons. Stand by for targeting orders, over."),
    ]),
    ("radio_chatter_04", False, True, [
        (F_SON, False, "+3%",  "+0Hz", 0.94, "Sonar watch here... picking up whale pods beneath the thermocline, no hostile subs yet."),
        (M_BRG, True,  "+3%",  "-1Hz", 0.96, "Copy, Sonar. Keep those hydrophones sharp, out."),
    ]),
    ("radio_chatter_05", False, True, [
        (M_CMD, True,  "+3%",  "-1Hz", 0.96, "Helm, maintain current heading into the swell."),
        (M_BRG, True,  "+4%",  "-1Hz", 0.96, "Aye, Captain! Holding course steady at twelve knots, over."),
    ]),
]

SR = 16000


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


def apply_agc_compressor(x: np.ndarray, sr: int, target_rms: float = 0.30) -> np.ndarray:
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


def make_ptt_open(sr: int, rng: np.random.Generator) -> np.ndarray:
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [750.0 / nyq, min(3300.0, nyq * 0.92) / nyq], btype="band")
    sq_n = int(sr * 0.040)
    sq = signal.lfilter(b_st, a_st, rng.standard_normal(sq_n))
    sq = sq / (np.max(np.abs(sq)) + 1e-9) * np.hanning(sq_n) * 0.44
    clk_n = int(sr * 0.013)
    t_c = np.arange(clk_n) / sr
    clk = (np.sin(2.0 * np.pi * 1760.0 * t_c) + 0.5 * np.sin(2.0 * np.pi * 920.0 * t_c)) * np.exp(-t_c / 0.0032) * 0.34
    return np.concatenate([sq, clk])


def make_ptt_close(sr: int, rng: np.random.Generator, with_roger: bool) -> np.ndarray:
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [750.0 / nyq, min(3300.0, nyq * 0.92) / nyq], btype="band")
    parts = []
    if with_roger:
        rb_n = int(sr * 0.052)
        t_rb = np.arange(rb_n) / sr
        parts.append(np.sin(2.0 * np.pi * 1340.0 * t_rb) * np.hanning(rb_n) * 0.27)
    sq_n = int(sr * 0.044)
    sq = signal.lfilter(b_st, a_st, rng.standard_normal(sq_n))
    sq = sq / (np.max(np.abs(sq)) + 1e-9) * np.hanning(sq_n) * 0.40
    parts.append(sq)
    return np.concatenate(parts)


def make_klaxon(sr: int, panic_mode: bool = False) -> np.ndarray:
    nyq = sr * 0.5
    if panic_mode:
        # Urgent rapid 3-pulse naval battle-stations / damage-control alarm!
        tk = np.arange(int(sr * 0.52)) / sr
        active = ((tk < 0.12) | ((tk >= 0.17) & (tk < 0.29)) | ((tk >= 0.34) & (tk < 0.48))).astype(np.float64)
        b_klp, a_klp = signal.butter(2, 75.0 / nyq, btype="low")
        env_k = np.clip(signal.lfilter(b_klp, a_klp, active), 0.0, 1.0)
        klax = (np.sin(2.0 * np.pi * 620.0 * tk) + 0.72 * np.sin(2.0 * np.pi * 930.0 * tk) + 0.30 * np.sin(2.0 * np.pi * 1240.0 * tk)) * env_k * 0.40
        return np.concatenate([klax, np.zeros(int(sr * 0.020))])
    tk = np.arange(int(sr * 0.38)) / sr
    active = ((tk < 0.14) | ((tk >= 0.20) & (tk < 0.34))).astype(np.float64)
    b_klp, a_klp = signal.butter(2, 70.0 / nyq, btype="low")
    env_k = np.clip(signal.lfilter(b_klp, a_klp, active), 0.0, 1.0)
    klax = (np.sin(2.0 * np.pi * 540.0 * tk) + 0.65 * np.sin(2.0 * np.pi * 810.0 * tk)) * env_k * 0.38
    return np.concatenate([klax, np.zeros(int(sr * 0.025))])


def process_radio_turn(pcm_samples: np.ndarray, sr: int, seed: int, grit: float, is_male: bool) -> np.ndarray:
    rng = np.random.default_rng(seed)
    x = pcm_samples.astype(np.float64)
    x = x - np.mean(x)

    peak_raw = np.max(np.abs(x)) + 1e-9
    idx = np.where(np.abs(x) > peak_raw * 0.016)[0]
    if len(idx) > int(sr * 0.08):
        start = max(0, idx[0] - int(sr * 0.016))
        end = min(len(x), idx[-1] + int(sr * 0.026))
        x = x[start:end]

    x = x / (np.max(np.abs(x)) + 1e-9) * 0.80

    # 1. Steel CIC / Cockpit micro-reflections
    box = x.copy()
    for d_ms, g in [(7.0, 0.16), (15.5, 0.10), (26.0, 0.06)]:
        d = int(sr * d_ms / 1000.0)
        if d < len(box):
            box[d:] += x[:-d] * g
    x = box

    # 2. Steep 4th-order Military VHF Bandpass (460Hz - 2550Hz; slightly lower 400Hz floor for male warmth!)
    nyq = sr * 0.5
    hp_hz = 410.0 if is_male else 470.0
    b_hp, a_hp = signal.butter(4, hp_hz / nyq, btype="high")
    b_lp, a_lp = signal.butter(4, min(2550.0, nyq * 0.90) / nyq, btype="low")
    x = signal.lfilter(b_lp, a_lp, signal.lfilter(b_hp, a_hp, x))

    # 3. Handset horn resonances (+ chest presence on male voices)
    if is_male:
        x = biquad_peaking(x, sr, freq_hz=560.0, q=1.10, gain_db=2.2)
    x = biquad_peaking(x, sr, freq_hz=1220.0, q=1.35, gain_db=5.0)
    x = biquad_peaking(x, sr, freq_hz=2180.0, q=1.55, gain_db=4.2)

    # 4. Heavy Radio AGC Compressor
    x = apply_agc_compressor(x, sr, target_rms=0.30)

    # 5. Asymmetric carbon-mic overdrive + voice-coupled VHF fuzz
    x = x / (np.max(np.abs(x)) + 1e-9) * 0.92
    drive = 2.65 * grit
    driven = np.tanh(x * drive + 0.16 * (x * x)) / math.tanh(drive)

    b_fuzz, a_fuzz = signal.butter(2, [800.0 / nyq, min(2950.0, nyq * 0.90) / nyq], btype="band")
    fuzz_noise = signal.lfilter(b_fuzz, a_fuzz, rng.standard_normal(len(driven)))
    fuzz_noise = fuzz_noise / (np.std(fuzz_noise) + 1e-9)
    driven = driven + fuzz_noise * np.abs(driven) * (0.095 * grit)

    # 6. Subtle 9.5 kHz tactical radio codec crunch
    step = max(2, int(round(sr / 9500.0)))
    crunched = np.repeat(driven[::step], step)[:len(driven)]
    crunched = signal.lfilter(b_lp, a_lp, crunched)
    speech = driven * 0.74 + crunched * 0.26

    # 7. Living VHF static bed + organic RF crackles + flutter + faint ship bridge hum
    t_sp = np.arange(len(speech)) / sr
    flutter = 1.0 - (0.11 * grit) * (0.5 + 0.5 * np.sin(2.0 * np.pi * (4.3 + (seed % 5) * 0.65) * t_sp + 0.6))
    speech = speech * flutter

    b_st, a_st = signal.butter(3, [650.0 / nyq, min(3200.0, nyq * 0.92) / nyq], btype="band")
    static_bed = signal.lfilter(b_st, a_st, rng.standard_normal(len(speech)))
    static_bed = static_bed / (np.std(static_bed) + 1e-9) * (0.048 * grit)

    crackle_imp = (rng.random(len(speech)) < (0.00065 * grit)).astype(np.float64) * rng.choice([-1.0, 1.0], size=len(speech))
    crackle = signal.lfilter(b_st, a_st, crackle_imp) * 0.42
    hum = np.sin(2.0 * np.pi * 180.0 * t_sp) * 0.008 + np.sin(2.0 * np.pi * 360.0 * t_sp) * 0.005

    b_fin_hp, a_fin_hp = signal.butter(2, 400.0 / nyq, btype="high")
    b_fin_lp, a_fin_lp = signal.butter(2, min(2850.0, nyq * 0.92) / nyq, btype="low")
    speech = signal.lfilter(b_fin_lp, a_fin_lp, signal.lfilter(b_fin_hp, a_fin_hp, speech * 0.86 + static_bed + crackle + hum))
    speech = np.tanh(speech * 1.35) / math.tanh(1.35)
    return speech


def stitch_conversation(turn_arrays: list, sr: int, seed: int, with_klaxon: bool, with_roger_beep: bool, panic_mode: bool = False) -> np.ndarray:
    rng = np.random.default_rng(seed)
    parts = [make_ptt_open(sr, rng)]
    if with_klaxon:
        parts.append(make_klaxon(sr, panic_mode=panic_mode))
    for i, arr in enumerate(turn_arrays):
        parts.append(arr)
        is_last = (i == len(turn_arrays) - 1)
        if not is_last:
            # Realistic VHF half-duplex handoff: Speaker A releases mic -> brief radio gap -> Speaker B keys mic!
            parts.append(make_ptt_close(sr, rng, with_roger=False))
            parts.append(np.zeros(int(sr * 0.14)))
            parts.append(make_ptt_open(sr, rng))
        else:
            parts.append(make_ptt_close(sr, rng, with_roger=with_roger_beep))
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


async def synth_turn_wav(edge_tts, tmp_dir: Path, tag: str, voice: str, is_male: bool, rate: str, pitch: str, text: str) -> np.ndarray:
    mp3_path = tmp_dir / f"{tag}.mp3"
    wav_path = tmp_dir / f"{tag}.wav"
    fallbacks = FALLBACK_MALE if is_male else FALLBACK_FEMALE
    voices_to_try = [voice] + [v for v in fallbacks if v != voice]
    last_err = None
    for v_try in voices_to_try:
        try:
            comm = edge_tts.Communicate(text=text, voice=v_try, rate=rate, pitch=pitch)
            await comm.save(str(mp3_path))
            if mp3_path.exists() and mp3_path.stat().st_size > 800:
                break
        except Exception as e:
            last_err = e
            await asyncio.sleep(0.7)
    else:
        raise RuntimeError(f"edge-tts failed for {tag}: {last_err}")

    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(mp3_path), "-ac", "1", "-ar", str(SR), "-sample_fmt", "s16", str(wav_path)],
        check=True,
    )
    arr, _ = read_wav_mono(wav_path)
    return arr


async def build_one_conversation(edge_tts, sem: asyncio.Semaphore, tmp_dir: Path, idx: int, spec: tuple):
    clip_id, with_klaxon, with_roger, turns = spec
    async with sem:
        processed_turns = []
        for t_i, (voice, is_male, rate, pitch, grit, text) in enumerate(turns):
            raw = await synth_turn_wav(edge_tts, tmp_dir, f"{clip_id}_t{t_i}", voice, is_male, rate, pitch, text)
            proc = process_radio_turn(raw, SR, seed=202626 + idx * 17 + t_i, grit=grit, is_male=is_male)
            processed_turns.append(proc)

        is_panic = clip_id.startswith("radio_panic_")
        stitched = stitch_conversation(processed_turns, SR, seed=202699 + idx, with_klaxon=with_klaxon, with_roger_beep=with_roger, panic_mode=is_panic)
        tmp_wav = tmp_dir / f"{clip_id}_final.wav"
        write_wav_mono(tmp_wav, stitched, SR)
        out_mp3 = OUT_DIR / f"{clip_id}.mp3"
        # Encode compact, crisp 48kbps mono MP3 (~6 KB/s -> ~1.2 MB total for all 55 full conversations!)
        subprocess.run(
            ["ffmpeg", "-y", "-loglevel", "error", "-i", str(tmp_wav), "-c:a", "libmp3lame", "-b:a", "48k", "-ac", "1", "-ar", str(SR), str(out_mp3)],
            check=True,
        )
        dur = len(stitched) / SR
        print(f"  [OK] {out_mp3.name:24s} | {len(turns)}T | {dur:4.2f}s | {out_mp3.stat().st_size/1024:5.1f} KB")


async def main():
    import edge_tts
    sem = asyncio.Semaphore(4)
    with tempfile.TemporaryDirectory() as td:
        tmp_dir = Path(td)
        tasks = [build_one_conversation(edge_tts, sem, tmp_dir, idx, spec) for idx, spec in enumerate(CONVERSATIONS)]
        await asyncio.gather(*tasks)
    tot_kb = sum((OUT_DIR / f"{c[0]}.mp3").stat().st_size for c in CONVERSATIONS) / 1024.0
    print(f"Done! Generated {len(CONVERSATIONS)} V27 multi-crew male+female + panicked radio conversations ({tot_kb:.1f} KB total) in {OUT_DIR}/")


if __name__ == "__main__":
    asyncio.run(main())
