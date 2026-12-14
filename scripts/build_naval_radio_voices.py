#!/usr/bin/env python3
"""
V29 Cinema-Grade Acted Naval Radio Conversations Generator (75 Clips!)
Replaces monotonous/robotic TTS readers with TRUE voice acting:

  BACKEND 1 (RECOMMENDED — BEST QUALITY): Gemini 2.5 Flash Preview TTS (`--backend gemini`)
    - Native Multi-Speaker Acting (`multiSpeakerVoiceConfig`): 2 actors perform together in ONE
      continuous studio take, reacting organically to each other's timing, panic, gasps & energy!
    - Real Director's Notes per clip: breathless screaming under fire, voice cracking on Mayday,
      chilling quiet shock when a ship vanishes off radar, genuine combat hype, casual night-watch banter.
    - ZERO artificial pitch/speed distortion — real vocal emotion straight from the neural actor.
    - 100% stdlib HTTPS REST (no fragile SDK version issues), free-tier RPM pacing, 429 retry,
      and automatic resume via `.v29_acted_manifest.json` (never regenerates finished clips!).

  BACKEND 2 (ZERO API KEY — FREE GPU IN COLAB): Resemble AI Chatterbox TTS (`--backend chatterbox`)
    - Open-source expressive neural voice acting on GPU with dynamic `exaggeration` & `cfg_weight`.

  MASTERING (V29 Film-Grade Military VHF Handset DSP):
    - Warm, gritty 4th-order VHF bandpass (360Hz-2850Hz), steel CIC box micro-reflections,
      gentle radio AGC, natural carbon-mic saturation (saturates harder when actor actually yells!),
      live in-compartment background chaos (wailing shipboard alarm, fire roar, hull blasts,
      sinking steel groan, jet cockpit whine, sonar pings), PTT squelch clicks & mid-word RF cutoffs.

Usage:
    # With free Google AI Studio key (recommended!):
    export GEMINI_API_KEY="AIza..."
    python3 scripts/build_naval_radio_voices.py

    # Generate only the 25 panic/alert/sinking clips first (fast ~3 min test):
    python3 scripts/build_naval_radio_voices.py --only-panic

    # Force regenerate all 75 clips:
    python3 scripts/build_naval_radio_voices.py --force

    # In CI / GitHub Actions without a key (leaves committed V29 acted MP3s untouched!):
    python3 scripts/build_naval_radio_voices.py --backend auto
"""
import argparse
import base64
import json
import math
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import wave
from pathlib import Path

import numpy as np
from scipy import signal

OUT_DIR = Path("app/src/main/assets/naval_audio")
MANIFEST_PATH = OUT_DIR / ".v29_acted_manifest.json"
SR = 16000

# Scene Background IDs (mixed physically inside the VHF radio mic!)
BG_BRIDGE_SEA    = 0
BG_COCKPIT_JET   = 1
BG_SONAR_ROOM    = 2
BG_PANIC_ALARM   = 3
BG_SINKING_CHAOS = 4

# Distinct 6-Person Naval Crew Cast -> Official Gemini 2.5 TTS Prebuilt Voices
CAST = {
    "Commander": ("Charon", True),   # Veteran gravelly male captain
    "Weapons":   ("Fenrir", True),   # Intense, gritty male weapons officer
    "Pilot":     ("Puck",   True),   # High-energy fighter pilot / spotter
    "Bridge":    ("Orus",   True),   # Deep, grounded male watch officer
    "CIC":       ("Kore",   False),  # Sharp, crisp female tactical officer
    "Sonar":     ("Zephyr", False),  # Focused, perceptive female sonar / air control
}

# Acting Style Presets -> Director Instructions for Gemini TTS + Emotion Settings for Chatterbox
STYLE_DIRECTIVES = {
    "HIT": (
        "Act this as real, unscripted military naval combat movie dialogue over ship radio — NEVER like a narrator or voiceover. "
        "Speakers are pumped with genuine combat adrenaline, spontaneous, natural human cadence, slight breathy excitement as their missile slams into an enemy warship."
    ),
    "STREAK": (
        "Act this as raw, hyped-up naval crew members on a hot streak in the middle of a fierce sea battle — real triumph, energetic, shouting slightly over deck noise, natural overlapping momentum."
    ),
    "SUNK": (
        "Act this as a gripping war-film moment watching an enemy warship split in half and sink — genuine awe and urgency from the spotter/weapons officer, grounded fierce resolve from the Commander."
    ),
    "LAUNCH": (
        "Act this as crisp, realistic modern Navy bridge-to-weapons tactical radio — focused, brisk, authentic military cadence, totally human and understated (not robotic)."
    ),
    "TORPEDO": (
        "Act this as tense naval submarine/destroyer combat radio — focused, low urgency, realistic crew teamwork."
    ),
    "JETS": (
        "Act this as a fast-paced fighter pilot pulling G's in a noisy jet cockpit over military radio — breathless, intense, confident, rapid cockpit cadence."
    ),
    "SALVO": (
        "Act this as an intense warship command deck unleashing a full 5-missile barrage — loud, commanding, fired-up human energy."
    ),
    "RECON": (
        "Act this as a dark, quiet naval CIC / sonar room — sharp, focused, observant human voices catching subtle radar and hydrophone contacts."
    ),
    "MISS": (
        "Act this as tired, mildly frustrated real sailors reacting to a missed shot — an audible sigh or muttered groan, casual human disappointment, quick reset."
    ),
    "ALERT": (
        "Act this as a sudden terrifying war-movie incoming missile alert! "
        "Voices spike with genuine shock and dread, shouting urgently over blaring alarms — breathless, raw, desperate to warn the crew in time. ZERO calm narrator tone!"
    ),
    "PANIC_HIT": (
        "Act this as an intense, harrowing war-movie scene inside a burning warship that JUST took a direct missile hit! "
        "Speakers are genuinely TERRIFIED, screaming in panic, breathless, coughing/gasping slightly, voices strained and cracking under real mortal danger over sirens and explosions. "
        "Do NOT sound calm, polished, or like an announcer — sound like terrified human sailors fighting for their lives!"
    ),
    "PANIC_SUNK": (
        "Act this as a devastating, terrifying sinking-warship Mayday scene from a realistic war film! "
        "Sailors on the sinking ship are yelling in raw terror, frantic, out of breath, voices breaking as freezing seawater floods the hull. "
        "Any CIC/Commander line reacting to the loss sounds shaken, gut-punched, then fierce and angry. ZERO robotic polish!"
    ),
    "MINE": (
        "Act this as sudden shock and adrenaline when a ship accidentally detonates an underwater sea mine — startled gasp, tense urgent shouting."
    ),
    "CRATE": (
        "Act this as genuine relief and morale boost from tired sailors recovering a supply crate mid-battle — warm, natural, grateful human tone."
    ),
    "START": (
        "Act this as the tense opening seconds of a naval battle — sharp adrenaline, rallying the crew to battle stations, realistic human authority."
    ),
    "CHATTER": (
        "Act this as two real, slightly tired sailors having a casual, understated human check-in over ship intercom during a quiet patrol — relaxed, natural micro-pauses, conversational, NOT a formal announcement."
    ),
}

# All 75 Conversations (100% synced clip_ids with ArcadeNavalBattleshipGame.kt!)
# Entry: (clip_id, style_key, scene_bg, panic_lvl, with_roger_beep, cutoff_abrupt, turns)
# Turn:  (role_name, text)
CONVERSATIONS = [
    # --- 1. DIRECT HITS (7 clips) ---
    ("radio_hit_01", "HIT", BG_BRIDGE_SEA, 0.30, True, False, [
        ("Weapons", "Oh! Direct hit! Yeah, right in their side— black smoke's pouring out!"),
        ("CIC",     "Nice! Hold that bearing, hit 'em again before they turn!"),
    ]),
    ("radio_hit_02", "HIT", BG_COCKPIT_JET, 0.35, True, False, [
        ("Pilot",     "Whoa, boom! Right through the deck— got secondary blasts down there!"),
        ("Commander", "Haha, good shot! Reload, keep pouring it on!"),
    ]),
    ("radio_hit_03", "HIT", BG_BRIDGE_SEA, 0.30, True, False, [
        ("Weapons", "Got 'em! Solid hit— their whole bridge is lighting up!"),
    ]),
    ("radio_hit_04", "HIT", BG_BRIDGE_SEA, 0.25, True, False, [
        ("CIC",     "Yeah, radar confirms hull breach on that grid— they're definitely hurting!"),
        ("Weapons", "Copy that, next round's already loaded!"),
    ]),
    ("radio_hit_05", "HIT", BG_BRIDGE_SEA, 0.25, True, False, [
        ("Commander", "Right on the money! Stay locked right there, don't lose 'em!"),
    ]),
    ("radio_hit_06", "HIT", BG_BRIDGE_SEA, 0.25, True, False, [
        ("Bridge",    "Uh, Commander— I've got fire and debris off their port bow!"),
        ("Commander", "Good! Don't give 'em a second to breathe!"),
    ]),
    ("radio_hit_07", "HIT", BG_BRIDGE_SEA, 0.30, True, False, [
        ("Weapons", "Target nailed! Sparks and black smoke all across their deck!"),
    ]),

    # --- 2. HOT STREAKS / MULTI-HIT COMBOS (6 clips) ---
    ("radio_streak_01", "STREAK", BG_BRIDGE_SEA, 0.40, True, False, [
        ("Weapons",   "Yes! Another direct hit— we're chewing right through their armor!"),
        ("Commander", "That's what I'm talking about! Keep the pressure on, don't let up!"),
    ]),
    ("radio_streak_02", "STREAK", BG_BRIDGE_SEA, 0.35, True, False, [
        ("CIC",     "Back-to-back hits! Their damage control can't keep up!"),
        ("Weapons", "Walking fire right down their keel, watch this!"),
    ]),
    ("radio_streak_03", "STREAK", BG_BRIDGE_SEA, 0.38, True, False, [
        ("Bridge",    "Three in a row, sir! Their whole midsection's an inferno!"),
        ("Commander", "Finish her! All batteries stay hot!"),
    ]),
    ("radio_streak_04", "STREAK", BG_BRIDGE_SEA, 0.40, True, False, [
        ("Weapons", "Dead center again! Nowhere to run now, boys!"),
    ]),
    ("radio_streak_05", "STREAK", BG_COCKPIT_JET, 0.38, True, False, [
        ("Pilot", "Man, unbelievable shooting down there! Every shell's finding steel!"),
        ("CIC",   "Heh, copy that Spotter— locking the next grid now!"),
    ]),
    ("radio_streak_06", "STREAK", BG_BRIDGE_SEA, 0.35, True, False, [
        ("Commander", "Hammering 'em nonstop! Push the advantage, finish that fleet!"),
    ]),

    # --- 3. ENEMY SHIP SUNK (7 dramatic exchanges!) ---
    ("radio_sunk_01", "SUNK", BG_BRIDGE_SEA, 0.42, True, False, [
        ("Weapons",   "Whoa— she's breaking in half! Enemy warship's going under!"),
        ("CIC",       "Confirmed! Contact just vanished off surface radar— target destroyed!"),
        ("Commander", "Scratch one hostile! Shift fire, find the next bogey!"),
    ]),
    ("radio_sunk_02", "SUNK", BG_BRIDGE_SEA, 0.38, True, False, [
        ("Bridge",    "Huge magazine blast! She just rolled over and went under!"),
        ("Commander", "Roger, mark her sunk. Stay sharp on the horizon!"),
    ]),
    ("radio_sunk_03", "SUNK", BG_SONAR_ROOM, 0.35, True, False, [
        ("Sonar",     "Wait— got a loud hull collapse on hydrophones! Yeah, enemy sub's gone!"),
        ("Commander", "Awesome work, Sonar! Clear that sector!"),
    ]),
    ("radio_sunk_04", "SUNK", BG_COCKPIT_JET, 0.42, True, False, [
        ("Pilot",   "Capital ship's going down! Oil slick and wreckage everywhere down here!"),
        ("Weapons", "Yeah! That's gonna leave a dent in their fleet!"),
    ]),
    ("radio_sunk_05", "SUNK", BG_BRIDGE_SEA, 0.35, True, False, [
        ("Commander", "Target eliminated! Send the rest of 'em to the bottom!"),
    ]),
    ("radio_sunk_06", "SUNK", BG_BRIDGE_SEA, 0.40, True, False, [
        ("Weapons", "Kill shot! Look at her tilt— she's sinking fast!"),
        ("CIC",     "Copy, updating the plot— one less threat out there!"),
    ]),
    ("radio_sunk_07", "SUNK", BG_BRIDGE_SEA, 0.25, True, False, [
        ("Bridge",    "Nothing left but foam out there, Commander. She's history."),
        ("Commander", "Good. Don't relax yet, they still have hulls out there."),
    ]),

    # --- 4. CANNON & MISSILE LAUNCHES (5 clips) ---
    ("radio_launch_01", "LAUNCH", BG_BRIDGE_SEA, 0.20, True, False, [
        ("Commander", "Weapons, solution's good— let 'em have it!"),
        ("Weapons",   "Copy, bird away!"),
    ]),
    ("radio_launch_02", "LAUNCH", BG_BRIDGE_SEA, 0.22, True, False, [
        ("Weapons", "Shot out! Missile's up and tracking!"),
    ]),
    ("radio_launch_03", "LAUNCH", BG_BRIDGE_SEA, 0.20, True, False, [
        ("CIC",     "Grid locked— you're cleared hot, Weapons."),
        ("Weapons", "Roger that, firing now!"),
    ]),
    ("radio_launch_04", "LAUNCH", BG_BRIDGE_SEA, 0.22, True, False, [
        ("Commander", "Main battery, fire! Splash in three... two..."),
    ]),
    ("radio_launch_05", "LAUNCH", BG_BRIDGE_SEA, 0.22, True, False, [
        ("Weapons", "V L S hot! Cruise missile away!"),
    ]),

    # --- 5. TORPEDO LAUNCHES (3 clips) ---
    ("radio_torp_01", "TORPEDO", BG_BRIDGE_SEA, 0.25, True, False, [
        ("Commander", "Flood tube one and shoot— sweep that whole lane!"),
        ("Weapons",   "Torpedo in the water! Running hot and straight!"),
    ]),
    ("radio_torp_02", "TORPEDO", BG_SONAR_ROOM, 0.22, True, False, [
        ("Weapons", "Fish away, seeker's live!"),
        ("Sonar",   "Got her on hydrophones— fast and clean, Commander."),
    ]),
    ("radio_torp_03", "TORPEDO", BG_BRIDGE_SEA, 0.24, True, False, [
        ("Bridge", "Heavy torpedo out! Heading straight for their keel!"),
    ]),

    # --- 6. FIGHTER JETS AIRSTRIKE (3 clips) ---
    ("radio_jets_01", "JETS", BG_COCKPIT_JET, 0.42, True, False, [
        ("Pilot",     "Viper flight rolling in! Coming in low and fast— bombs away!"),
        ("Commander", "Copy Viper, light up that whole row!"),
    ]),
    ("radio_jets_02", "JETS", BG_COCKPIT_JET, 0.40, True, False, [
        ("Sonar", "Viper flight, you are cleared hot for bombing run!"),
        ("Pilot", "Roger that! Burners lit, diving in now— hold onto your hats!"),
    ]),
    ("radio_jets_03", "JETS", BG_COCKPIT_JET, 0.45, True, False, [
        ("Pilot", "Twin jets screaming right over the deck! Dropping ordnance now!"),
    ]),

    # --- 7. 5-MISSILE SALVO (3 clips) ---
    ("radio_salvo_01", "SALVO", BG_BRIDGE_SEA, 0.38, True, False, [
        ("Commander", "Open every launch cell! Hammer that grid with a full salvo!"),
        ("Weapons",   "Five birds out! Watch the sky light up!"),
    ]),
    ("radio_salvo_02", "SALVO", BG_BRIDGE_SEA, 0.38, True, False, [
        ("Weapons", "Unleashing full barrage! Rain hell on 'em!"),
    ]),
    ("radio_salvo_03", "SALVO", BG_BRIDGE_SEA, 0.30, True, False, [
        ("CIC",     "Five-rocket cross pattern programmed— cleared to fire!"),
        ("Weapons", "Copy! Salvo away!"),
    ]),

    # --- 8. SONAR & SATELLITE RECON (4 clips) ---
    ("radio_recon_01", "RECON", BG_SONAR_ROOM, 0.22, True, False, [
        ("Sonar",     "Hold on— active ping's back! Got metallic hull echoes right below us!"),
        ("Commander", "Good catch! Put 'em on the chart right now!"),
    ]),
    ("radio_recon_02", "RECON", BG_BRIDGE_SEA, 0.20, True, False, [
        ("Commander", "Spy sat's passing overhead— give me a thermal sweep!"),
        ("CIC",       "On it, sir. Pulling enemy heat signatures now."),
    ]),
    ("radio_recon_03", "RECON", BG_SONAR_ROOM, 0.20, True, False, [
        ("Bridge", "Sonar pulse out— keep an eye out for mines and hidden hulls."),
    ]),
    ("radio_recon_04", "RECON", BG_COCKPIT_JET, 0.28, True, False, [
        ("Pilot",     "Recon feed's live! Yeah, we've got eyes on their formation!"),
        ("Commander", "Roger, weapons ready to engage!"),
    ]),

    # --- 9. MISS / SPLASH (4 clips) ---
    ("radio_miss_01", "MISS", BG_COCKPIT_JET, 0.18, True, False, [
        ("Pilot",   "Ugh, splash— nothing there, just open water."),
        ("Weapons", "Damn... alright, shifting fire for the next shot."),
    ]),
    ("radio_miss_02", "MISS", BG_BRIDGE_SEA, 0.15, True, False, [
        ("Bridge", "Clean water... missed 'em. Let's try another sector."),
    ]),
    ("radio_miss_03", "MISS", BG_BRIDGE_SEA, 0.15, True, False, [
        ("CIC",       "Uh, negative impact— just ocean spray."),
        ("Commander", "Alright, stay calm. Narrow down the grid."),
    ]),
    ("radio_miss_04", "MISS", BG_BRIDGE_SEA, 0.18, True, False, [
        ("Weapons", "Missed 'em! Hang on, recalibrating range..."),
    ]),

    # --- 10. INCOMING ENEMY ALERT (5 terrified warning clips!) ---
    ("radio_alert_01", "ALERT", BG_PANIC_ALARM, 0.84, False, False, [
        ("CIC",       "Wait— INCOMING! Multiple bogeys just launched on radar!"),
        ("Commander", "BRACE! All hands, brace for impact! Hard to port!"),
    ]),
    ("radio_alert_02", "ALERT", BG_PANIC_ALARM, 0.82, False, False, [
        ("Bridge",    "Incoming fire! Heads down— shells coming right at us!"),
        ("Commander", "Hold on! Damage control stand by!"),
    ]),
    ("radio_alert_03", "ALERT", BG_PANIC_ALARM, 0.85, False, False, [
        ("Weapons",   "Oh crap— enemy salvo in the air! Right over our sector!"),
        ("Commander", "Everybody take cover! Brace!"),
    ]),
    ("radio_alert_04", "ALERT", BG_PANIC_ALARM, 0.85, False, False, [
        ("Bridge", "Heads up! Crimson Armada smart weapon— it's locked straight onto us!"),
    ]),
    ("radio_alert_05", "ALERT", BG_PANIC_ALARM, 0.82, False, False, [
        ("CIC",    "Enemy aircraft inbound! Radar's going crazy!"),
        ("Bridge", "Get the flak up! Brace on deck!"),
    ]),

    # --- 10B. PANICKED FLEET-HIT DISTRESS CALLS (12 raw terrifying clips!) ---
    ("radio_panic_hit_01", "PANIC_HIT", BG_PANIC_ALARM, 0.94, False, False, [
        ("Weapons", "WAIT— NO! WE'RE HIT! WE'RE HIT! Deck two's on fire— ah, it's spreading fast!"),
        ("CIC",     "Seal the bulkhead! SEAL IT NOW! Get fire teams down there!"),
    ]),
    ("radio_panic_hit_02", "PANIC_HIT", BG_PANIC_ALARM, 0.94, False, False, [
        ("Bridge",    "Starboard hit! Ah— water's pouring into the engine room!"),
        ("Commander", "Shut the hatches! Shut 'em! Every pump on max, MOVE!"),
    ]),
    ("radio_panic_hit_03", "PANIC_HIT", BG_PANIC_ALARM, 0.92, False, False, [
        ("CIC",    "BRACE! That missile went right through the hull— we're losing power!"),
        ("Bridge", "Switching to backup— hang on, hang on, we're tilting hard to port!"),
    ]),
    ("radio_panic_hit_04", "PANIC_HIT", BG_PANIC_ALARM, 0.96, False, False, [
        ("Weapons", "Hey! HEY! Smoke's everywhere down here, I can't breathe, I can't see the console!"),
        ("CIC",     "Weapons?! Get out of there right now, rescue team's coming!"),
    ]),
    ("radio_panic_hit_05", "PANIC_HIT", BG_PANIC_ALARM, 0.94, False, False, [
        ("Pilot",     "Flight deck's burning! Fuel line just blew— GET THE CREWS BACK!"),
        ("Commander", "Foam on that deck RIGHT NOW! Don't let it hit the hangar!"),
    ]),
    ("radio_panic_hit_06", "PANIC_HIT", BG_PANIC_ALARM, 0.94, False, False, [
        ("Sonar",     "Hull breach in compartment three! Pressure's dropping— we're taking water fast!"),
        ("Commander", "Blow emergency ballast! Blow it now, keep her up!"),
    ]),
    ("radio_panic_hit_07", "PANIC_HIT", BG_PANIC_ALARM, 0.90, False, False, [
        ("Bridge",  "They've got our range! One more hit like that and we're done!"),
        ("Weapons", "I'm trying, I'm trying! Rerouting power to the guns!"),
    ]),
    ("radio_panic_hit_08", "PANIC_HIT", BG_PANIC_ALARM, 0.96, False, False, [
        ("Weapons", "Ah! Turret two just blew! Men down— MEDICS! NEED MEDICS UP HERE!"),
        ("CIC",     "Medics are on the way! Hang in there, keep fighting!"),
    ]),
    ("radio_panic_hit_09", "PANIC_HIT", BG_PANIC_ALARM, 0.92, False, False, [
        ("Commander", "We're getting hammered out here! Fire teams, talk to me!"),
        ("Bridge",    "Two decks burning, Captain! Alarms won't stop— hull's barely holding!"),
    ]),
    ("radio_panic_hit_10", "PANIC_HIT", BG_PANIC_ALARM, 0.94, False, False, [
        ("CIC",       "Emergency! Rudder's jammed and fire's heading straight for the ammo!"),
        ("Commander", "Flood the forward magazine! DO IT NOW! Save the ship!"),
    ]),
    ("radio_panic_hit_11", "PANIC_HIT", BG_COCKPIT_JET, 0.88, False, False, [
        ("Pilot", "Whoa— oh god, our ship down there just took a massive hit! Black smoke everywhere!"),
    ]),
    ("radio_panic_hit_12", "PANIC_HIT", BG_PANIC_ALARM, 0.95, False, False, [
        ("Bridge",    "Hit amidships! Everything's shaking— every alarm's screaming up here!"),
        ("Commander", "Counter-flood starboard! Hold on— stay on your feet and shoot back!"),
    ]),

    # --- 10C. PANICKED PLAYER SHIP SUNK / MAYDAY ABANDON SHIP (8 harrowing clips!) ---
    ("radio_panic_sunk_01", "PANIC_SUNK", BG_SINKING_CHAOS, 1.00, False, False, [
        ("Bridge",    "Mayday! MAYDAY! She's breaking apart— ABANDON SHIP!"),
        ("Weapons",   "GET OUT! Water's coming over the deck, get to the rafts!"),
        ("CIC",       "Captain... we just lost her. She's gone..."),
        ("Commander", "Damn it! Choppers over those rafts! Everyone else, make 'em pay!"),
    ]),
    ("radio_panic_sunk_02", "PANIC_SUNK", BG_SINKING_CHAOS, 1.00, False, False, [
        ("Weapons",   "The magazine just blew! WE'RE GOING DOWN! Get to the rafts, MOVE!"),
        ("Commander", "We lost a ship! Keep your heads— do NOT let 'em sink another!"),
    ]),
    ("radio_panic_sunk_03", "PANIC_SUNK", BG_SINKING_CHAOS, 0.96, False, False, [
        ("Sonar",     "No— NO! Our sub's hull just collapsed! I lost all contact! She's gone!"),
        ("Commander", "Mark that enemy bearing and tear 'em apart!"),
    ]),
    ("radio_panic_sunk_04", "PANIC_SUNK", BG_SINKING_CHAOS, 0.98, False, False, [
        ("Pilot", "The carrier's flipping! She's capsizing— LAUNCH EVERY LIFEBOAT!"),
        ("CIC",   "All escorts, scramble rescue boats NOW! We're losing the flagship!"),
    ]),
    ("radio_panic_sunk_05", "PANIC_SUNK", BG_SINKING_CHAOS, 1.00, False, True, [
        ("Bridge", "Water's over the bridge! We can't hold her— JUMP! EVERYBODY OUT!"),
    ]),
    ("radio_panic_sunk_06", "PANIC_SUNK", BG_SINKING_CHAOS, 0.96, False, False, [
        ("CIC",       "S O S! Our destroyer just split in two! Sailors in the water!"),
        ("Commander", "Pop rescue flares! All surviving hulls, open fire NOW!"),
    ]),
    ("radio_panic_sunk_07", "PANIC_SUNK", BG_SINKING_CHAOS, 0.98, False, True, [
        ("Weapons", "Bulkheads failed! She's dragging us under— GET OFF THE DECK!"),
        ("Bridge",  "Abandon ship! Go, go, GO!"),
    ]),
    ("radio_panic_sunk_08", "PANIC_SUNK", BG_SINKING_CHAOS, 0.98, False, False, [
        ("Bridge",    "Mayday! Mayday! Going beneath the waves, we're losing her!"),
        ("Commander", "Hold the line, fleet! Make 'em pay for every ship we lost!"),
    ]),

    # --- 11. SPECIAL COMBAT EVENTS: MINE, CRATE & BATTLE START (3 clips) ---
    ("radio_mine_01", "MINE", BG_PANIC_ALARM, 0.65, True, False, [
        ("Weapons",   "Whoa! We just clipped a sea mine! Whole sector's blowing up!"),
        ("Commander", "Brace up! They definitely heard that blast— incoming any second!"),
    ]),
    ("radio_crate_01", "CRATE", BG_BRIDGE_SEA, 0.18, True, False, [
        ("Bridge",    "Hey, supply crate's aboard! Got repair kits and extra rounds!"),
        ("Commander", "Awesome! Patch the hull and load those tubes!"),
    ]),
    ("radio_start_01", "START", BG_BRIDGE_SEA, 0.30, True, False, [
        ("Commander", "Alright people, battle stations! Enemy armada's right over the horizon!"),
        ("CIC",       "Copy, Captain! Radar's hot and launchers are armed— ready when you are!"),
    ]),

    # --- 12. NATURAL HUMAN BRIDGE & CIC AMBIENT BANTER (5 clips) ---
    ("radio_chatter_01", "CHATTER", BG_BRIDGE_SEA, 0.10, True, False, [
        ("Bridge", "Uh, Bridge to C I C... how's the surface picture looking?"),
        ("CIC",    "Pretty quiet so far, Bridge. All stations green, holding sweep steady."),
    ]),
    ("radio_chatter_02", "CHATTER", BG_COCKPIT_JET, 0.16, True, False, [
        ("Pilot",  "Hey Bridge, chopper one— wind's kicking up out here, kinda bumpy."),
        ("Bridge", "Yeah, copy that. Keep an eye on their flank and yell if anything moves."),
    ]),
    ("radio_chatter_03", "CHATTER", BG_BRIDGE_SEA, 0.12, True, False, [
        ("Weapons",   "Weapons to Commander, magazines are topped off and tubes are pressurized."),
        ("Commander", "Got it, Weapons. Stand by for coordinates."),
    ]),
    ("radio_chatter_04", "CHATTER", BG_SONAR_ROOM, 0.10, True, False, [
        ("Sonar",  "Sonar watch... uh, just whale pods down deep. No enemy props yet."),
        ("Bridge", "Copy, Sonar. Keep listening, they're out there somewhere."),
    ]),
    ("radio_chatter_05", "CHATTER", BG_BRIDGE_SEA, 0.12, True, False, [
        ("Commander", "Helm, keep her nose into the swell."),
        ("Bridge",    "Aye, Captain. Holding steady at twelve knots."),
    ]),
]


# =====================================================================
# GEMINI 2.5 NATIVE MULTI-SPEAKER ACTING SYNTHESIS (100% STDLIB HTTPS)
# =====================================================================
def build_gemini_payload(style_key: str, turns: list) -> dict:
    """
    Builds a valid Gemini 2.5 TTS request payload.
    Guarantees <= 2 distinct speakers per request (official Gemini multiSpeakerVoiceConfig limit).
    """
    directive = STYLE_DIRECTIVES[style_key]
    unique_roles = []
    for role, _ in turns:
        if role not in unique_roles:
            unique_roles.append(role)
    assert 1 <= len(unique_roles) <= 2, f"Gemini TTS supports 1 or 2 speakers per call, got {unique_roles}"

    if len(unique_roles) == 1:
        role = unique_roles[0]
        voice_name = CAST[role][0]
        spoken = " ".join(txt for _, txt in turns)
        prompt = (
            f"{directive}\n"
            f"Read ONLY the spoken line below with full genuine human emotion (never read these instructions):\n\n"
            f"{spoken}"
        )
        speech_cfg = {
            "voiceConfig": {
                "prebuiltVoiceConfig": {"voiceName": voice_name}
            }
        }
    else:
        script_lines = "\n".join(f"{role}: {txt}" for role, txt in turns)
        prompt = (
            f"{directive}\n"
            f"Perform this tense, realistic two-person radio exchange between {unique_roles[0]} and {unique_roles[1]} "
            f"with natural overlapping human rhythm and authentic emotion. Read ONLY the dialogue (never read instructions or names):\n\n"
            f"{script_lines}"
        )
        speech_cfg = {
            "multiSpeakerVoiceConfig": {
                "speakerVoiceConfigs": [
                    {
                        "speaker": role,
                        "voiceConfig": {"prebuiltVoiceConfig": {"voiceName": CAST[role][0]}},
                    }
                    for role in unique_roles
                ]
            }
        }

    return {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "responseModalities": ["AUDIO"],
            "speechConfig": speech_cfg,
        },
    }


def decode_gemini_audio_bytes(raw_bytes: bytes, mime_type: str, target_sr: int = SR) -> np.ndarray:
    """Decodes Gemini inlineData audio (raw L16 PCM @ 24kHz or WAV) and resamples cleanly to target_sr."""
    if raw_bytes[:4] == b"RIFF":
        with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tf:
            tf.write(raw_bytes)
            tmp_p = Path(tf.name)
        try:
            with wave.open(str(tmp_p), "rb") as wf:
                in_sr = wf.getframerate()
                ch = wf.getnchannels()
                frames = wf.readframes(wf.getnframes())
        finally:
            tmp_p.unlink(missing_ok=True)
        arr = np.frombuffer(frames, dtype="<i2").astype(np.float64) / 32768.0
        if ch > 1:
            arr = arr.reshape(-1, ch).mean(axis=1)
    else:
        m = re.search(r"rate=(\d+)", mime_type or "")
        in_sr = int(m.group(1)) if m else 24000
        usable = len(raw_bytes) - (len(raw_bytes) % 2)
        arr = np.frombuffer(raw_bytes[:usable], dtype="<i2").astype(np.float64) / 32768.0

    if in_sr != target_sr and len(arr) > 16:
        g = math.gcd(in_sr, target_sr)
        arr = signal.resample_poly(arr, target_sr // g, in_sr // g)
    return arr


def call_gemini_tts(api_key: str, model: str, payload: dict, max_retries: int = 6) -> np.ndarray:
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    body = json.dumps(payload).encode("utf-8")
    headers = {
        "Content-Type": "application/json",
        "x-goog-api-key": api_key,
    }

    last_err = None
    for attempt in range(max_retries):
        req = urllib.request.Request(url, data=body, headers=headers, method="POST")
        try:
            with urllib.request.urlopen(req, timeout=90) as resp:
                data = json.loads(resp.read().decode("utf-8"))
            candidates = data.get("candidates") or []
            for cand in candidates:
                parts = (cand.get("content") or {}).get("parts") or []
                for part in parts:
                    inline = part.get("inlineData") or part.get("inline_data")
                    if inline and inline.get("data"):
                        raw = base64.b64decode(inline["data"])
                        mime = inline.get("mimeType") or inline.get("mime_type") or "audio/L16;codec=pcm;rate=24000"
                        arr = decode_gemini_audio_bytes(raw, mime, SR)
                        if len(arr) > int(SR * 0.15):
                            return arr
            raise RuntimeError(f"Gemini returned no audio inlineData: {json.dumps(data)[:320]}")
        except urllib.error.HTTPError as e:
            err_body = ""
            try:
                err_body = e.read().decode("utf-8", errors="ignore")[:320]
            except Exception:
                pass
            last_err = f"HTTP {e.code}: {err_body}"
            if e.code in (429, 500, 502, 503, 504):
                wait_s = min(65.0, (8.0 * (1.8 ** attempt)))
                print(f"    [retry {attempt+1}/{max_retries}] {last_err[:120]} -> waiting {wait_s:.1f}s...")
                time.sleep(wait_s)
            else:
                raise RuntimeError(last_err)
        except Exception as e:
            last_err = str(e)
            wait_s = min(30.0, 4.0 * (attempt + 1))
            print(f"    [retry {attempt+1}/{max_retries}] {last_err[:120]} -> waiting {wait_s:.1f}s...")
            time.sleep(wait_s)

    raise RuntimeError(f"Gemini TTS failed after {max_retries} attempts: {last_err}")


def split_turns_into_gemini_takes(turns: list) -> list:
    """
    Splits any 3- or 4-speaker conversation into sequential 1-2 speaker takes so every call
    respects Gemini's 2-speaker multiSpeakerVoiceConfig limit while keeping 100% continuous acting!
    """
    takes = []
    cur = []
    cur_roles = []
    for role, txt in turns:
        if role not in cur_roles and len(cur_roles) >= 2:
            takes.append(cur)
            cur = [(role, txt)]
            cur_roles = [role]
        else:
            cur.append((role, txt))
            if role not in cur_roles:
                cur_roles.append(role)
    if cur:
        takes.append(cur)
    return takes


# =====================================================================
# CHATTERBOX OPEN-SOURCE GPU VOICE ACTING BACKEND (ZERO API KEY!)
# =====================================================================
_CHATTERBOX_MODEL = None

def synth_chatterbox_clip(style_key: str, panic_lvl: float, turns: list) -> list:
    """Optional free GPU backend using Resemble AI Chatterbox TTS (run in Google Colab T4 GPU)."""
    global _CHATTERBOX_MODEL
    import torch
    from chatterbox.tts import ChatterboxTTS

    if _CHATTERBOX_MODEL is None:
        device = "cuda" if torch.cuda.is_available() else "cpu"
        print(f"Loading ChatterboxTTS on {device}...")
        _CHATTERBOX_MODEL = ChatterboxTTS.from_pretrained(device=device)

    model = _CHATTERBOX_MODEL
    exag = float(np.clip(0.32 + panic_lvl * 0.68, 0.28, 1.00))
    cfg = float(np.clip(0.55 - panic_lvl * 0.25, 0.25, 0.60))

    take_arrays = []
    for _, txt in turns:
        wav_tensor = model.generate(txt, exaggeration=exag, cfg_weight=cfg)
        arr = wav_tensor.squeeze().detach().cpu().numpy().astype(np.float64)
        in_sr = getattr(model, "sr", 24000)
        if in_sr != SR:
            g = math.gcd(in_sr, SR)
            arr = signal.resample_poly(arr, SR // g, in_sr // g)
        take_arrays.append(arr)
    return take_arrays


# =====================================================================
# V29 FILM-GRADE MILITARY VHF RADIO MASTERING (ZERO ARTIFICIAL PITCHING!)
# =====================================================================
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


def apply_radio_agc(x: np.ndarray, sr: int, target_rms: float = 0.28, max_gain: float = 3.8) -> np.ndarray:
    att = math.exp(-1.0 / (sr * 0.004))
    rel = math.exp(-1.0 / (sr * 0.070))
    env = 0.08
    out = np.empty_like(x)
    for i in range(len(x)):
        a = abs(x[i])
        env = att * env + (1.0 - att) * a if a > env else rel * env + (1.0 - rel) * a
        gain = min(max_gain, target_rms / max(env, 0.045))
        out[i] = x[i] * gain
    return out


def make_ptt_open(sr: int, rng: np.random.Generator, urgent: bool = False) -> np.ndarray:
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [750.0 / nyq, min(3300.0, nyq * 0.92) / nyq], btype="band")
    sq_n = int(sr * (0.044 if urgent else 0.036))
    sq = signal.lfilter(b_st, a_st, rng.standard_normal(sq_n))
    sq = sq / (np.max(np.abs(sq)) + 1e-9) * np.hanning(sq_n) * (0.48 if urgent else 0.36)
    clk_n = int(sr * 0.013)
    t_c = np.arange(clk_n) / sr
    clk = (np.sin(2.0 * np.pi * 1760.0 * t_c) + 0.5 * np.sin(2.0 * np.pi * 920.0 * t_c)) * np.exp(-t_c / 0.0032) * 0.32
    if urgent:
        clk = clk + np.sin(2.0 * np.pi * 145.0 * t_c) * np.exp(-t_c / 0.005) * 0.38
    return np.concatenate([sq, clk])


def make_ptt_close(sr: int, rng: np.random.Generator, with_roger: bool, harsh_cutoff: bool = False) -> np.ndarray:
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [700.0 / nyq, min(3400.0, nyq * 0.92) / nyq], btype="band")
    if harsh_cutoff:
        cr_n = int(sr * 0.11)
        cr = signal.lfilter(b_st, a_st, rng.standard_normal(cr_n))
        return cr / (np.max(np.abs(cr)) + 1e-9) * np.exp(-np.linspace(0, 2.4, cr_n)) * 0.72
    parts = []
    if with_roger:
        rb_n = int(sr * 0.046)
        t_rb = np.arange(rb_n) / sr
        parts.append(np.sin(2.0 * np.pi * 1340.0 * t_rb) * np.hanning(rb_n) * 0.22)
    sq_n = int(sr * 0.040)
    sq = signal.lfilter(b_st, a_st, rng.standard_normal(sq_n))
    sq = sq / (np.max(np.abs(sq)) + 1e-9) * np.hanning(sq_n) * 0.36
    parts.append(sq)
    return np.concatenate(parts)


def make_scene_background(n_samples: int, sr: int, scene_bg: int, rng: np.random.Generator) -> np.ndarray:
    t = np.arange(n_samples) / sr
    nyq = sr * 0.5
    bg = np.zeros(n_samples, dtype=np.float64)

    if scene_bg in (BG_PANIC_ALARM, BG_SINKING_CHAOS):
        is_sinking = (scene_bg == BG_SINKING_CHAOS)
        period = 0.54 if is_sinking else 0.70
        cyc = (t % period) / period
        siren_on = (cyc < 0.56).astype(np.float64)
        b_env, a_env = signal.butter(2, 42.0 / nyq, btype="low")
        env_s = np.clip(signal.lfilter(b_env, a_env, siren_on), 0.0, 1.0)
        f_siren = (660.0 if is_sinking else 580.0) + 65.0 * np.sin(2.0 * np.pi * cyc)
        ph = 2.0 * np.pi * np.cumsum(f_siren) / sr
        bg += (np.sin(ph) + 0.55 * np.sin(2.0 * ph) + 0.22 * np.sin(3.0 * ph)) * env_s * (0.11 if is_sinking else 0.09)

        # Compartment fire roar + muffled hull blast impacts
        b_fire, a_fire = signal.butter(2, [420.0 / nyq, 2300.0 / nyq], btype="band")
        fire = signal.lfilter(b_fire, a_fire, rng.standard_normal(n_samples))
        bg += fire / (np.std(fire) + 1e-9) * 0.048 * (0.72 + 0.28 * np.sin(2.0 * np.pi * 2.9 * t))

        for th_t in [0.28, 1.65, 3.15]:
            if th_t < (n_samples / sr) - 0.18:
                i0 = int(th_t * sr)
                ln = min(int(0.45 * sr), n_samples - i0)
                tt = np.arange(ln) / sr
                b_th, a_th = signal.butter(2, [160.0 / nyq, 850.0 / nyq], btype="band")
                thud = signal.lfilter(b_th, a_th, rng.standard_normal(ln)) * np.exp(-tt * 7.0) * 0.22
                bg[i0:i0 + ln] += thud

        if is_sinking:
            groan_ph = 2.0 * np.pi * np.cumsum(410.0 - 65.0 * (t / max(t[-1], 0.5))) / sr
            bg += (np.sin(groan_ph) + 0.45 * np.sin(1.88 * groan_ph)) * 0.040 * (0.5 + 0.5 * np.sin(2.0 * np.pi * 0.85 * t))

    elif scene_bg == BG_COCKPIT_JET:
        b_air, a_air = signal.butter(2, [850.0 / nyq, 2600.0 / nyq], btype="band")
        air = signal.lfilter(b_air, a_air, rng.standard_normal(n_samples))
        bg += air / (np.std(air) + 1e-9) * 0.038
        bg += np.sin(2.0 * np.pi * (1460.0 + 80.0 * np.sin(2.0 * np.pi * 0.4 * t)) * t) * 0.018

    elif scene_bg == BG_SONAR_ROOM:
        for p_t in [0.42, 2.05]:
            if p_t < (n_samples / sr) - 0.20:
                i0 = int(p_t * sr)
                ln = min(int(0.34 * sr), n_samples - i0)
                tt = np.arange(ln) / sr
                bg[i0:i0 + ln] += np.sin(2.0 * np.pi * 1280.0 * tt) * np.exp(-tt * 9.0) * 0.048

    else:
        b_w, a_w = signal.butter(2, [420.0 / nyq, 1750.0 / nyq], btype="band")
        wind = signal.lfilter(b_w, a_w, rng.standard_normal(n_samples))
        bg += wind / (np.std(wind) + 1e-9) * 0.018

    return bg


def master_acted_radio_clip(
    take_arrays: list,
    sr: int,
    seed: int,
    scene_bg: int,
    panic_lvl: float,
    with_roger_beep: bool,
    cutoff_abrupt: bool,
) -> np.ndarray:
    """
    Applies realistic Military VHF radio acoustics WITHOUT altering the actor's genuine human pitch/cadence!
    Preserves all real vocal emotion, gasps, screams, and subtle inflections.
    """
    rng = np.random.default_rng(seed)
    nyq = sr * 0.5
    is_panic = scene_bg in (BG_PANIC_ALARM, BG_SINKING_CHAOS)

    processed_takes = []
    for t_i, raw in enumerate(take_arrays):
        x = np.asarray(raw, dtype=np.float64)
        x = x - np.mean(x)
        pk = np.max(np.abs(x)) + 1e-9
        idx = np.where(np.abs(x) > pk * 0.014)[0]
        if len(idx) > int(sr * 0.08):
            x = x[max(0, idx[0] - int(sr * 0.016)):min(len(x), idx[-1] + int(sr * 0.028))]
        if cutoff_abrupt and t_i == len(take_arrays) - 1 and len(x) > int(sr * 0.30):
            x = x[:-int(sr * 0.065)]
        x = x / (np.max(np.abs(x)) + 1e-9) * 0.85

        # Subtle steel CIC/bridge micro-box reflection
        box = x.copy()
        for d_ms, g in [(6.0, 0.14), (14.0, 0.09)]:
            d = int(sr * d_ms / 1000.0)
            if d < len(box):
                box[d:] += x[:-d] * g
        x = box

        # Authentic Military VHF handset bandpass (360Hz-2850Hz preserves genuine human emotion!)
        b_hp, a_hp = signal.butter(4, (360.0 + panic_lvl * 40.0) / nyq, btype="high")
        b_lp, a_lp = signal.butter(4, min(2850.0 - panic_lvl * 150.0, nyq * 0.90) / nyq, btype="low")
        x = signal.lfilter(b_lp, a_lp, signal.lfilter(b_hp, a_hp, x))

        # Handset clarity resonances
        x = biquad_peaking(x, sr, freq_hz=1250.0, q=1.30, gain_db=3.6 + panic_lvl * 1.4)
        x = biquad_peaking(x, sr, freq_hz=2250.0, q=1.50, gain_db=3.0 + panic_lvl * 1.8)

        # Gentle radio AGC + natural carbon-mic warmth/saturation (driven harder only on real screams!)
        x = apply_radio_agc(x, sr, target_rms=0.29, max_gain=3.8)
        x = x / (np.max(np.abs(x)) + 1e-9) * 0.92
        drive = 1.85 + panic_lvl * 1.35
        x = np.tanh(x * drive + 0.10 * (x * x)) / math.tanh(drive)

        # Brief realistic RF dropout glitch only on extreme sinking/panic takes
        if panic_lvl >= 0.94 and len(x) > int(sr * 0.55):
            g0 = int(rng.uniform(0.30, 0.72) * len(x))
            gn = min(int(0.022 * sr), len(x) - g0)
            if gn > 8:
                b_f, a_f = signal.butter(2, [800.0 / nyq, 2900.0 / nyq], btype="band")
                x[g0:g0 + gn] = x[g0:g0 + gn] * 0.22 + signal.lfilter(b_f, a_f, rng.standard_normal(gn)) * 0.18

        processed_takes.append(x)

    # Assemble takes onto timeline (if a 3-4 speaker clip was split into 2 takes, overlap/handoff cleanly!)
    events = []
    ptt0 = make_ptt_open(sr, rng, urgent=is_panic)
    events.append((0, ptt0))
    cursor = len(ptt0)
    for i, arr in enumerate(processed_takes):
        if i > 0:
            # Brief tense VHF handoff (overlap slightly on intense combat, pause slightly on tragic sinking!)
            handoff_ms = 110 if scene_bg == BG_SINKING_CHAOS else -70
            gap_s = int(sr * (handoff_ms / 1000.0))
            if gap_s < 0:
                start_pos = max(len(ptt0), cursor + gap_s)
                ptt_cut = make_ptt_open(sr, rng, urgent=is_panic)
                events.append((max(0, start_pos - len(ptt_cut) // 2), ptt_cut * 0.8))
                events.append((start_pos, arr))
                cursor = max(cursor, start_pos + len(arr))
            else:
                ptt_rel = make_ptt_close(sr, rng, with_roger=False, harsh_cutoff=(scene_bg == BG_SINKING_CHAOS))
                events.append((cursor, ptt_rel))
                cursor += len(ptt_rel) + gap_s
                ptt_in = make_ptt_open(sr, rng, urgent=False)
                events.append((cursor, ptt_in))
                cursor += len(ptt_in)
                events.append((cursor, arr))
                cursor += len(arr)
        else:
            events.append((cursor, arr))
            cursor += len(arr)

    ptt_end = make_ptt_close(sr, rng, with_roger=(with_roger_beep and not cutoff_abrupt), harsh_cutoff=cutoff_abrupt)
    events.append((cursor, ptt_end))
    total_len = cursor + len(ptt_end)

    mix = np.zeros(total_len, dtype=np.float64)
    for st, seg in events:
        end = min(total_len, st + len(seg))
        if end > st:
            mix[st:end] += seg[:end - st]

    # Mix live in-compartment chaos + subtle VHF static bed + organic RF crackles
    b_st, a_st = signal.butter(3, [650.0 / nyq, min(3150.0, nyq * 0.92) / nyq], btype="band")
    static_bed = signal.lfilter(b_st, a_st, rng.standard_normal(total_len))
    static_bed = static_bed / (np.std(static_bed) + 1e-9) * (0.048 if is_panic else 0.030)

    crackle_prob = 0.00075 if is_panic else 0.00038
    crackle_imp = (rng.random(total_len) < crackle_prob).astype(np.float64) * rng.choice([-1.0, 1.0], size=total_len)
    crackle = signal.lfilter(b_st, a_st, crackle_imp) * 0.34

    scene_bed = make_scene_background(total_len, sr, scene_bg, rng)
    combined = mix * 0.90 + scene_bed + static_bed + crackle

    # Cohesive final VHF speaker filter + soft limiter
    b_fhp, a_fhp = signal.butter(2, 350.0 / nyq, btype="high")
    b_flp, a_flp = signal.butter(2, min(2950.0, nyq * 0.92) / nyq, btype="low")
    combined = signal.lfilter(b_flp, a_flp, signal.lfilter(b_fhp, a_fhp, combined))
    combined = np.tanh(combined * 1.32) / math.tanh(1.32)
    combined = combined / (np.max(np.abs(combined)) + 1e-9) * 0.92
    return np.clip(np.round(combined * 32767.0), -32768, 32767).astype(np.int16)


def write_wav_and_encode_mp3(pcm16: np.ndarray, out_mp3: Path, tmp_dir: Path):
    tmp_wav = tmp_dir / f"{out_mp3.stem}.wav"
    with wave.open(str(tmp_wav), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        wf.writeframes(pcm16.tobytes())
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(tmp_wav), "-c:a", "libmp3lame", "-b:a", "56k", "-ac", "1", "-ar", str(SR), str(out_mp3)],
        check=True,
    )


def load_manifest() -> dict:
    if MANIFEST_PATH.exists():
        try:
            return json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
        except Exception:
            return {}
    return {}


def save_manifest(m: dict):
    MANIFEST_PATH.write_text(json.dumps(m, indent=2, sort_keys=True), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description="V29 Cinema-Grade Acted Naval Radio Voice Builder")
    parser.add_argument("--backend", choices=["auto", "gemini", "chatterbox"], default="auto",
                        help="Voice acting backend (default: auto -> gemini if GEMINI_API_KEY set)")
    parser.add_argument("--model", default="gemini-2.5-flash-preview-tts",
                        help="Gemini TTS model (default: gemini-2.5-flash-preview-tts)")
    parser.add_argument("--rpm", type=float, default=8.5,
                        help="Max requests per minute for Gemini free-tier safety (default: 8.5)")
    parser.add_argument("--only-panic", action="store_true",
                        help="Generate only the 25 panicked hit/sunk/alert clips first")
    parser.add_argument("--force", action="store_true",
                        help="Regenerate even if V29 acted MP3 already exists")
    parser.add_argument("--out-dir", default=str(OUT_DIR),
                        help="Output directory for radio_*.mp3")
    args = parser.parse_args()

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    global MANIFEST_PATH
    MANIFEST_PATH = out_dir / ".v29_acted_manifest.json"
    manifest = load_manifest()

    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    backend = args.backend
    if backend == "auto":
        if api_key:
            backend = "gemini"
        else:
            existing_all = all((out_dir / f"{c[0]}.mp3").exists() and (out_dir / f"{c[0]}.mp3").stat().st_size > 4000 for c in CONVERSATIONS)
            if existing_all:
                print(f"[SKIP] All {len(CONVERSATIONS)} acted radio MP3s already exist in {out_dir}/ and GEMINI_API_KEY is unset. Keeping existing files untouched!")
                return
            print("ERROR: GEMINI_API_KEY is not set and radio MP3s are missing.")
            print("  Option A: Set GEMINI_API_KEY (free from https://aistudio.google.com/apikey) and re-run.")
            print("  Option B: Run with --backend chatterbox on a free Google Colab T4 GPU.")
            sys.exit(1)

    if backend == "gemini" and not api_key:
        print("ERROR: --backend gemini requires GEMINI_API_KEY environment variable.")
        sys.exit(1)

    targets = [
        (idx, c) for idx, c in enumerate(CONVERSATIONS)
        if (not args.only_panic) or c[1] in ("PANIC_HIT", "PANIC_SUNK", "ALERT")
    ]

    min_interval_sec = 60.0 / max(args.rpm, 1.0)
    last_req_ts = 0.0
    built = 0
    skipped = 0

    with tempfile.TemporaryDirectory() as td:
        tmp_dir = Path(td)
        for idx, spec in targets:
            clip_id, style_key, scene_bg, panic_lvl, with_roger, cutoff_abrupt, turns = spec
            out_mp3 = out_dir / f"{clip_id}.mp3"

            if not args.force and out_mp3.exists() and out_mp3.stat().st_size > 4000 and manifest.get(clip_id, {}).get("v") == "v29":
                skipped += 1
                continue

            print(f"[{built + skipped + 1}/{len(targets)}] Acting {clip_id} ({style_key}, {len(turns)} turns) via {backend}...")

            if backend == "gemini":
                takes = split_turns_into_gemini_takes(turns)
                take_arrays = []
                for tk in takes:
                    elapsed = time.time() - last_req_ts
                    if last_req_ts > 0 and elapsed < min_interval_sec:
                        time.sleep(min_interval_sec - elapsed)
                    payload = build_gemini_payload(style_key, tk)
                    last_req_ts = time.time()
                    arr = call_gemini_tts(api_key, args.model, payload)
                    take_arrays.append(arr)
            else:
                take_arrays = synth_chatterbox_clip(style_key, panic_lvl, turns)

            mastered = master_acted_radio_clip(
                take_arrays=take_arrays,
                sr=SR,
                seed=202629 + idx * 37,
                scene_bg=scene_bg,
                panic_lvl=panic_lvl,
                with_roger_beep=with_roger,
                cutoff_abrupt=cutoff_abrupt,
            )
            write_wav_and_encode_mp3(mastered, out_mp3, tmp_dir)
            manifest[clip_id] = {"v": "v29", "backend": backend, "model": args.model if backend == "gemini" else "chatterbox"}
            save_manifest(manifest)
            built += 1
            print(f"  [OK] {out_mp3.name:24s} | {len(mastered)/SR:4.2f}s | {out_mp3.stat().st_size/1024:5.1f} KB")

    tot_kb = sum((out_dir / f"{c[0]}.mp3").stat().st_size for c in CONVERSATIONS if (out_dir / f"{c[0]}.mp3").exists()) / 1024.0
    print(f"\nDONE! Built {built}, skipped {skipped} cached V29 clips ({tot_kb:.1f} KB total in {out_dir}/).")


if __name__ == "__main__":
    main()
