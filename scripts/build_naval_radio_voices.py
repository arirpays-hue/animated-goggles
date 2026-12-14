#!/usr/bin/env python3
"""
V28 Raw Human & Panicked Battlefield Naval Radio Conversations Generator (75 Clips!)
Eliminates "neat/robotic TTS" pacing by combining:
  1. Imperfect, natural human radio dialogue (stutters, cutoffs, reactions, slang, short urgent bursts)
  2. True multi-track overlapping speaker mixing (negative gap_ms = frantic talk-overs & interruptions!)
  3. Dynamic per-burst urgency (rate up to +28%, adrenaline pitch boost up to +18Hz for real panic shouts)
  4. Scene-matched live background chaos INSIDE the VHF radio mic:
       - BG_PANIC_ALARM:   Continuous wailing shipboard alarm siren + hull blast thumps + fire roar
       - BG_SINKING_CHAOS: Urgent abandon-ship klaxon + metallic hull groans + rushing water + RF dropouts
       - BG_COCKPIT_JET:   Fighter jet turbine whine + cockpit wind/mask hiss
       - BG_SONAR_ROOM:    Faint CIC sonar pings in quiet ops room
       - BG_BRIDGE_SEA:    Subtle bridge engine hum & ocean wind
  5. Heavy Military VHF Handset DSP: asymmetric shout-clipping overdrive, 4th-order bandpass,
     adrenaline vocal tremor, abrupt mid-word static cutoffs, and organic RF crackles.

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

# 4 Distinct Male Voices + 2 Crisp Female Voices
M_CMD = "en-US-AndrewMultilingualNeural"   # Male Tactical Commander
M_WPN = "en-US-BrianMultilingualNeural"    # Male Gritty Weapons Officer
M_AIR = "en-US-ChristopherNeural"          # Male Pilot / Spotter
M_BRG = "en-US-RogerNeural"                # Deep Male Bridge Watch Officer
F_CIC = "en-US-AvaMultilingualNeural"      # Female CIC Tactical Officer
F_SON = "en-US-JennyNeural"                # Female Sonar / Air Control

FALLBACK_MALE = [M_CMD, M_WPN, M_AIR, M_BRG, "en-US-GuyNeural"]
FALLBACK_FEMALE = [F_CIC, F_SON, "en-US-AriaNeural"]

BG_BRIDGE_SEA    = 0
BG_COCKPIT_JET   = 1
BG_SONAR_ROOM    = 2
BG_PANIC_ALARM   = 3
BG_SINKING_CHAOS = 4

# Each conversation: (clip_id, scene_bg, with_roger_beep, turns)
# Each turn: (voice, is_male, rate, pitch, panic_lvl, gap_ms, cutoff_abrupt, text)
#   - gap_ms < 0  => REAL OVERLAPPING TALK-OVER / INTERRUPTION!
#   - gap_ms >= 0 => natural human reaction delay (40ms urgent .. 280ms casual)
#   - cutoff_abrupt = True => mic abruptly cuts off with static/blast mid-shout!
CONVERSATIONS = [
    # --- 1. DIRECT HITS (7 raw human calls + user's comms_hit_target.mp3 = 8 total!) ---
    ("radio_hit_01", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+16%", "+6Hz",  0.35, 0,    False, "Oh! Direct hit! Yeah, right in their side— smoke's pouring out!"),
        (F_CIC, False, "+14%", "+4Hz",  0.25, -80,  False, "Nice! Hold that bearing, hit 'em again before they turn!"),
    ]),
    ("radio_hit_02", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+18%", "+8Hz",  0.40, 0,    False, "Whoa, boom! Right through the deck— got secondary blasts down there!"),
        (M_CMD, True,  "+10%", "+2Hz",  0.20, -40,  False, "Haha, good shot! Reload, keep pouring it on!"),
    ]),
    ("radio_hit_03", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+15%", "+5Hz",  0.30, 0,    False, "Got 'em! Solid hit— their whole bridge is lighting up!"),
    ]),
    ("radio_hit_04", BG_BRIDGE_SEA, True, [
        (F_CIC, False, "+13%", "+4Hz",  0.25, 0,    False, "Yeah, radar confirms hull breach on that grid— they're definitely hurting!"),
        (M_WPN, True,  "+15%", "+4Hz",  0.25, -60,  False, "Copy that, next round's already loaded!"),
    ]),
    ("radio_hit_05", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+12%", "+2Hz",  0.20, 0,    False, "Right on the money! Stay locked right there, don't lose 'em!"),
    ]),
    ("radio_hit_06", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+11%", "+1Hz",  0.25, 0,    False, "Uh, Commander— I've got fire and debris off their port bow!"),
        (M_CMD, True,  "+12%", "+3Hz",  0.25, -50,  False, "Good! Don't give 'em a second to breathe!"),
    ]),
    ("radio_hit_07", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+16%", "+6Hz",  0.35, 0,    False, "Target nailed! Sparks and black smoke all across their deck!"),
    ]),

    # --- 2. HOT STREAKS / MULTI-HIT COMBOS (6 excited human exchanges!) ---
    ("radio_streak_01", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+18%", "+8Hz",  0.45, 0,    False, "Yes! Another direct hit— we're chewing right through their armor!"),
        (M_CMD, True,  "+14%", "+5Hz",  0.35, -90,  False, "That's what I'm talking about! Keep the pressure on, don't let up!"),
    ]),
    ("radio_streak_02", BG_BRIDGE_SEA, True, [
        (F_CIC, False, "+16%", "+6Hz",  0.35, 0,    False, "Back-to-back hits! Their damage control can't keep up—"),
        (M_WPN, True,  "+18%", "+7Hz",  0.40, -100, False, "Walking fire right down their keel, watch this!"),
    ]),
    ("radio_streak_03", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+14%", "+4Hz",  0.35, 0,    False, "Three in a row, sir! Their whole midsection's an inferno!"),
        (M_CMD, True,  "+15%", "+6Hz",  0.40, -70,  False, "Finish her! All batteries stay hot!"),
    ]),
    ("radio_streak_04", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+18%", "+7Hz",  0.45, 0,    False, "Dead center again! Nowhere to run now, boys!"),
    ]),
    ("radio_streak_05", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+17%", "+7Hz",  0.40, 0,    False, "Man, unbelievable shooting down there! Every shell's finding steel!"),
        (F_CIC, False, "+12%", "+3Hz",  0.25, 30,   False, "Heh, copy that Spotter— locking the next grid now!"),
    ]),
    ("radio_streak_06", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+15%", "+5Hz",  0.35, 0,    False, "Hammering 'em nonstop! Push the advantage, finish that fleet!"),
    ]),

    # --- 3. ENEMY SHIP SUNK (7 intense 2-3 speaker celebrations!) ---
    ("radio_sunk_01", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+18%", "+8Hz",  0.45, 0,    False, "Whoa— she's breaking in half! Enemy warship's going under!"),
        (F_CIC, False, "+14%", "+5Hz",  0.30, -80,  False, "Confirmed! Contact just vanished off surface radar— target destroyed!"),
        (M_CMD, True,  "+12%", "+3Hz",  0.25, -40,  False, "Scratch one hostile! Shift fire, find the next bogey!"),
    ]),
    ("radio_sunk_02", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+15%", "+5Hz",  0.40, 0,    False, "Huge magazine blast! She just rolled over and went under!"),
        (M_CMD, True,  "+10%", "+2Hz",  0.25, 30,   False, "Roger, mark her sunk. Stay sharp on the horizon!"),
    ]),
    ("radio_sunk_03", BG_SONAR_ROOM, True, [
        (F_SON, False, "+14%", "+5Hz",  0.35, 0,    False, "Wait— got a loud hull collapse on hydrophones! Yeah, enemy sub's gone!"),
        (M_CMD, True,  "+12%", "+3Hz",  0.25, -50,  False, "Awesome work, Sonar! Clear that sector!"),
    ]),
    ("radio_sunk_04", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+19%", "+9Hz",  0.45, 0,    False, "Capital ship's going down! Oil slick and wreckage everywhere down here!"),
        (M_WPN, True,  "+15%", "+6Hz",  0.35, -90,  False, "Yeah! That's gonna leave a dent in their fleet!"),
    ]),
    ("radio_sunk_05", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+14%", "+4Hz",  0.35, 0,    False, "Target eliminated! Send the rest of 'em to the bottom!"),
    ]),
    ("radio_sunk_06", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+18%", "+8Hz",  0.45, 0,    False, "Kill shot! Look at her tilt— she's sinking fast!"),
        (F_CIC, False, "+12%", "+4Hz",  0.25, -50,  False, "Copy, updating the plot— one less threat out there!"),
    ]),
    ("radio_sunk_07", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+10%", "+1Hz",  0.25, 0,    False, "Nothing left but foam out there, Commander. She's history."),
        (M_CMD, True,  "+10%", "+1Hz",  0.20, 80,   False, "Good. Don't relax yet, they still have hulls out there."),
    ]),

    # --- 4. CANNON & MISSILE LAUNCHES (5 crisp human calls) ---
    ("radio_launch_01", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+12%", "+2Hz",  0.20, 0,    False, "Weapons, solution's good— let 'em have it!"),
        (M_WPN, True,  "+14%", "+4Hz",  0.25, -40,  False, "Copy, bird away!"),
    ]),
    ("radio_launch_02", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+13%", "+3Hz",  0.25, 0,    False, "Shot out! Missile's up and tracking!"),
    ]),
    ("radio_launch_03", BG_BRIDGE_SEA, True, [
        (F_CIC, False, "+11%", "+2Hz",  0.20, 0,    False, "Grid locked— you're cleared hot, Weapons."),
        (M_WPN, True,  "+14%", "+3Hz",  0.25, 20,   False, "Roger that, firing now!"),
    ]),
    ("radio_launch_04", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+12%", "+2Hz",  0.25, 0,    False, "Main battery, fire! Splash in three... two..."),
    ]),
    ("radio_launch_05", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+14%", "+4Hz",  0.25, 0,    False, "V L S hot! Cruise missile away!"),
    ]),

    # --- 5. TORPEDO LAUNCHES (3 clips) ---
    ("radio_torp_01", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+13%", "+3Hz",  0.25, 0,    False, "Flood tube one and shoot— sweep that whole lane!"),
        (M_WPN, True,  "+15%", "+5Hz",  0.30, -50,  False, "Torpedo in the water! Running hot and straight!"),
    ]),
    ("radio_torp_02", BG_SONAR_ROOM, True, [
        (M_WPN, True,  "+13%", "+4Hz",  0.25, 0,    False, "Fish away, seeker's live!"),
        (F_SON, False, "+10%", "+2Hz",  0.20, 40,   False, "Got her on hydrophones— fast and clean, Commander."),
    ]),
    ("radio_torp_03", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+12%", "+2Hz",  0.25, 0,    False, "Heavy torpedo out! Heading straight for their keel!"),
    ]),

    # --- 6. FIGHTER JETS AIRSTRIKE (3 intense cockpit clips) ---
    ("radio_jets_01", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+20%", "+9Hz",  0.45, 0,    False, "Viper flight rolling in! Coming in low and fast— bombs away!"),
        (M_CMD, True,  "+12%", "+3Hz",  0.25, -60,  False, "Copy Viper, light up that whole row!"),
    ]),
    ("radio_jets_02", BG_COCKPIT_JET, True, [
        (F_SON, False, "+13%", "+3Hz",  0.25, 0,    False, "Viper flight, you are cleared hot for bombing run!"),
        (M_AIR, True,  "+19%", "+8Hz",  0.45, -70,  False, "Roger that! Burners lit, diving in now— hold onto your hats!"),
    ]),
    ("radio_jets_03", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+20%", "+9Hz",  0.50, 0,    False, "Twin jets screaming right over the deck! Dropping ordnance now!"),
    ]),

    # --- 7. 5-MISSILE SALVO (3 intense launch clips) ---
    ("radio_salvo_01", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+15%", "+5Hz",  0.35, 0,    False, "Open every launch cell! Hammer that grid with a full salvo!"),
        (M_WPN, True,  "+18%", "+7Hz",  0.45, -70,  False, "Five birds out! Watch the sky light up!"),
    ]),
    ("radio_salvo_02", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+17%", "+7Hz",  0.40, 0,    False, "Unleashing full barrage! Rain hell on 'em!"),
    ]),
    ("radio_salvo_03", BG_BRIDGE_SEA, True, [
        (F_CIC, False, "+13%", "+3Hz",  0.25, 0,    False, "Five-rocket cross pattern programmed— cleared to fire!"),
        (M_WPN, True,  "+16%", "+5Hz",  0.35, -50,  False, "Copy! Salvo away!"),
    ]),

    # --- 8. SONAR & SATELLITE RECON (4 clips) ---
    ("radio_recon_01", BG_SONAR_ROOM, True, [
        (F_SON, False, "+11%", "+3Hz",  0.25, 0,    False, "Hold on— active ping's back! Got metallic hull echoes right below us!"),
        (M_CMD, True,  "+11%", "+2Hz",  0.20, -30,  False, "Good catch! Put 'em on the chart right now!"),
    ]),
    ("radio_recon_02", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+10%", "+1Hz",  0.20, 0,    False, "Spy sat's passing overhead— give me a thermal sweep!"),
        (F_CIC, False, "+12%", "+3Hz",  0.20, 50,   False, "On it, sir. Pulling enemy heat signatures now."),
    ]),
    ("radio_recon_03", BG_SONAR_ROOM, True, [
        (M_BRG, True,  "+10%", "+1Hz",  0.20, 0,    False, "Sonar pulse out— keep an eye out for mines and hidden hulls."),
    ]),
    ("radio_recon_04", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+14%", "+4Hz",  0.30, 0,    False, "Recon feed's live! Yeah, we've got eyes on their formation!"),
        (M_CMD, True,  "+11%", "+2Hz",  0.20, -40,  False, "Roger, weapons ready to engage!"),
    ]),

    # --- 9. MISS / SPLASH (4 casual/frustrated human calls) ---
    ("radio_miss_01", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+10%", "+0Hz",  0.20, 0,    False, "Ah, splash— nothing there, just open water."),
        (M_WPN, True,  "+10%", "-1Hz",  0.20, -30,  False, "Damn... alright, shifting fire for the next shot."),
    ]),
    ("radio_miss_02", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+8%",  "-2Hz",  0.15, 0,    False, "Clean water... missed 'em. Let's try another sector."),
    ]),
    ("radio_miss_03", BG_BRIDGE_SEA, True, [
        (F_CIC, False, "+10%", "+0Hz",  0.15, 0,    False, "Uh, negative impact— just ocean spray."),
        (M_CMD, True,  "+8%",  "-2Hz",  0.15, 90,   False, "Alright, stay calm. Narrow down the grid."),
    ]),
    ("radio_miss_04", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+11%", "+0Hz",  0.20, 0,    False, "Missed 'em! Hang on, recalibrating range..."),
    ]),

    # --- 10. INCOMING ENEMY ALERT (5 urgent panicked warning clips!) ---
    ("radio_alert_01", BG_PANIC_ALARM, False, [
        (F_CIC, False, "+24%", "+15Hz", 0.85, 0,    False, "Wait— INCOMING! Multiple bogeys just launched on radar!"),
        (M_CMD, True,  "+22%", "+12Hz", 0.80, -110, False, "BRACE! All hands, brace for impact! Hard to port!"),
    ]),
    ("radio_alert_02", BG_PANIC_ALARM, False, [
        (M_BRG, True,  "+24%", "+14Hz", 0.85, 0,    False, "Incoming fire! Heads down— shells coming right at us!"),
        (M_CMD, True,  "+20%", "+10Hz", 0.78, -90,  False, "Hold on! Damage control stand by!"),
    ]),
    ("radio_alert_03", BG_PANIC_ALARM, False, [
        (M_WPN, True,  "+25%", "+15Hz", 0.88, 0,    False, "Oh crap— enemy salvo in the air! Right over our sector!"),
        (M_CMD, True,  "+20%", "+11Hz", 0.80, -100, False, "Everybody take cover! Brace!"),
    ]),
    ("radio_alert_04", BG_PANIC_ALARM, False, [
        (M_BRG, True,  "+24%", "+15Hz", 0.88, 0,    False, "Heads up! Crimson Armada smart weapon— it's locked onto us!"),
    ]),
    ("radio_alert_05", BG_PANIC_ALARM, False, [
        (F_CIC, False, "+23%", "+14Hz", 0.82, 0,    False, "Enemy aircraft inbound! Radar's going crazy—"),
        (M_BRG, True,  "+22%", "+12Hz", 0.82, -120, False, "Get the flak up! Brace on deck!"),
    ]),

    # --- 10B. RAW PANICKED FLEET-HIT DISTRESS CALLS (12 chaotic, frantic, overlapping clips!) ---
    ("radio_panic_hit_01", BG_PANIC_ALARM, False, [
        (M_WPN, True,  "+27%", "+17Hz", 0.96, 0,    False, "WAIT— NO! WE'RE HIT! WE'RE HIT!"),
        (M_WPN, True,  "+23%", "+13Hz", 0.92, 45,   False, "Deck two's on fire— ah, it's spreading fast!"),
        (F_CIC, False, "+22%", "+15Hz", 0.88, -130, False, "Seal the bulkhead! SEAL IT NOW! Get fire teams down there!"),
    ]),
    ("radio_panic_hit_02", BG_PANIC_ALARM, False, [
        (M_BRG, True,  "+26%", "+16Hz", 0.95, 0,    False, "Starboard hit! Ah— water's pouring into the engine room!"),
        (M_CMD, True,  "+23%", "+12Hz", 0.90, -110, False, "Shut the hatches! Shut 'em! Every pump on max, MOVE!"),
    ]),
    ("radio_panic_hit_03", BG_PANIC_ALARM, False, [
        (F_CIC, False, "+25%", "+16Hz", 0.94, 0,    False, "BRACE! That missile went right through the hull— we're losing power!"),
        (M_BRG, True,  "+24%", "+14Hz", 0.92, -120, False, "Switching to backup— hang on, hang on, we're tilting hard to port!"),
    ]),
    ("radio_panic_hit_04", BG_PANIC_ALARM, False, [
        (M_WPN, True,  "+28%", "+18Hz", 0.98, 0,    True,  "Hey! HEY! Smoke's everywhere down here, I can't breathe, I can't see the—"),
        (F_CIC, False, "+24%", "+15Hz", 0.90, -30,  False, "Weapons?! Say again, Weapons! Get out of there, rescue team's coming!"),
    ]),
    ("radio_panic_hit_05", BG_PANIC_ALARM, False, [
        (M_AIR, True,  "+26%", "+17Hz", 0.96, 0,    False, "Flight deck's burning! Fuel line just blew— GET THE CREWS BACK!"),
        (M_CMD, True,  "+22%", "+12Hz", 0.88, -100, False, "Foam on that deck RIGHT NOW! Don't let it hit the hangar!"),
    ]),
    ("radio_panic_hit_06", BG_PANIC_ALARM, False, [
        (F_SON, False, "+26%", "+17Hz", 0.95, 0,    False, "Hull breach in compartment three! Pressure's dropping— we're taking water fast!"),
        (M_CMD, True,  "+23%", "+12Hz", 0.90, -110, False, "Blow emergency ballast! Blow it now, keep her up!"),
    ]),
    ("radio_panic_hit_07", BG_PANIC_ALARM, False, [
        (M_BRG, True,  "+25%", "+15Hz", 0.92, 0,    False, "They've got our range! One more like that and we're done!"),
        (M_WPN, True,  "+26%", "+16Hz", 0.92, -100, False, "I'm trying, I'm trying! Rerouting power to the guns!"),
    ]),
    ("radio_panic_hit_08", BG_PANIC_ALARM, False, [
        (M_WPN, True,  "+28%", "+18Hz", 0.98, 0,    False, "Ah! Turret two just blew! Men down— MEDICS! NEED MEDICS UP HERE!"),
        (F_CIC, False, "+22%", "+14Hz", 0.88, -110, False, "Medics are on the way! Hang in there, keep fighting!"),
    ]),
    ("radio_panic_hit_09", BG_PANIC_ALARM, False, [
        (M_CMD, True,  "+24%", "+13Hz", 0.90, 0,    False, "We're getting hammered out here! Fire teams, talk to me!"),
        (M_BRG, True,  "+26%", "+16Hz", 0.95, -90,  False, "Two decks burning, Captain! Alarms won't stop— hull's barely holding!"),
    ]),
    ("radio_panic_hit_10", BG_PANIC_ALARM, False, [
        (F_CIC, False, "+27%", "+17Hz", 0.96, 0,    False, "Emergency! Rudder's jammed and fire's heading straight for the ammo!"),
        (M_CMD, True,  "+24%", "+13Hz", 0.92, -120, False, "Flood the forward magazine! DO IT NOW! Save the ship!"),
    ]),
    ("radio_panic_hit_11", BG_COCKPIT_JET, False, [
        (M_AIR, True,  "+25%", "+16Hz", 0.92, 0,    False, "Whoa— our ship down there just took a massive hit! Black smoke everywhere!"),
    ]),
    ("radio_panic_hit_12", BG_PANIC_ALARM, False, [
        (M_BRG, True,  "+28%", "+17Hz", 0.98, 0,    False, "Hit amidships! Everything's shaking— every alarm's screaming up here!"),
        (M_CMD, True,  "+23%", "+12Hz", 0.90, -110, False, "Counter-flood starboard! Hold on— stay on your feet and shoot back!"),
    ]),

    # --- 10C. RAW PANICKED PLAYER SHIP SUNK / MAYDAY ABANDON SHIP (8 terrifying clips!) ---
    ("radio_panic_sunk_01", BG_SINKING_CHAOS, False, [
        (M_BRG, True,  "+28%", "+18Hz", 1.00, 0,    False, "Mayday! MAYDAY! She's breaking apart— ABANDON SHIP!"),
        (M_WPN, True,  "+27%", "+17Hz", 1.00, -150, True,  "GET OUT! Water's coming over the deck, get to the—"),
        (F_CIC, False, "+18%", "+10Hz", 0.85, 160,  False, "Captain... we just lost her. She's gone..."),
        (M_CMD, True,  "+18%", "+8Hz",  0.85, -60,  False, "Damn it! Choppers over those rafts! Everyone else, make 'em pay!"),
    ]),
    ("radio_panic_sunk_02", BG_SINKING_CHAOS, False, [
        (M_WPN, True,  "+28%", "+18Hz", 1.00, 0,    True,  "The magazine just blew! WE'RE GOING DOWN! Get to the rafts, MOVE—"),
        (M_CMD, True,  "+20%", "+10Hz", 0.88, 60,   False, "We lost a ship! Keep your heads— do NOT let 'em sink another!"),
    ]),
    ("radio_panic_sunk_03", BG_SINKING_CHAOS, False, [
        (F_SON, False, "+25%", "+16Hz", 0.96, 0,    False, "No— NO! Our sub's hull just collapsed! I lost all contact! She's gone!"),
        (M_CMD, True,  "+18%", "+8Hz",  0.86, -80,  False, "Mark that enemy bearing and tear 'em apart!"),
    ]),
    ("radio_panic_sunk_04", BG_SINKING_CHAOS, False, [
        (M_AIR, True,  "+27%", "+17Hz", 0.98, 0,    False, "The carrier's flipping! She's capsizing— LAUNCH EVERY LIFEBOAT!"),
        (F_CIC, False, "+24%", "+15Hz", 0.94, -130, False, "All escorts, scramble rescue boats NOW! We're losing the flagship!"),
    ]),
    ("radio_panic_sunk_05", BG_SINKING_CHAOS, False, [
        (M_BRG, True,  "+28%", "+18Hz", 1.00, 0,    True,  "Water's over the bridge! We can't hold her— JUMP! EVERYBODY OUT—"),
    ]),
    ("radio_panic_sunk_06", BG_SINKING_CHAOS, False, [
        (F_CIC, False, "+26%", "+16Hz", 0.96, 0,    False, "S O S! Our destroyer just split in two! Sailors in the water!"),
        (M_CMD, True,  "+20%", "+10Hz", 0.88, -90,  False, "Pop rescue flares! All surviving hulls, open fire NOW!"),
    ]),
    ("radio_panic_sunk_07", BG_SINKING_CHAOS, False, [
        (M_WPN, True,  "+27%", "+17Hz", 0.98, 0,    False, "Bulkheads failed! She's dragging us under— GET OFF THE DECK!"),
        (M_BRG, True,  "+25%", "+15Hz", 0.96, -130, True,  "Abandon ship! Go, go, GO—"),
    ]),
    ("radio_panic_sunk_08", BG_SINKING_CHAOS, False, [
        (M_BRG, True,  "+27%", "+17Hz", 0.98, 0,    True,  "Mayday! Mayday! Going beneath the waves, we're losing—"),
        (M_CMD, True,  "+19%", "+9Hz",  0.86, 90,   False, "Hold the line, fleet! Make 'em pay for every ship we lost!"),
    ]),

    # --- 11. SPECIAL COMBAT EVENTS: MINE, CRATE & BATTLE START (3 clips) ---
    ("radio_mine_01", BG_PANIC_ALARM, True, [
        (M_WPN, True,  "+20%", "+9Hz",  0.65, 0,    False, "Whoa! We just clipped a sea mine! Whole sector's blowing up!"),
        (M_CMD, True,  "+17%", "+7Hz",  0.60, -80,  False, "Brace up! They definitely heard that blast— incoming any second!"),
    ]),
    ("radio_crate_01", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+11%", "+3Hz",  0.20, 0,    False, "Hey, supply crate's aboard! Got repair kits and extra rounds!"),
        (M_CMD, True,  "+10%", "+2Hz",  0.18, 40,   False, "Awesome! Patch the hull and load those tubes!"),
    ]),
    ("radio_start_01", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+14%", "+4Hz",  0.30, 0,    False, "Alright people, battle stations! Enemy armada's right over the horizon!"),
        (F_CIC, False, "+12%", "+3Hz",  0.25, -40,  False, "Copy, Captain! Radar's hot and launchers are armed— ready when you are!"),
    ]),

    # --- 12. NATURAL HUMAN BRIDGE & CIC AMBIENT BANTER (5 clips) ---
    ("radio_chatter_01", BG_BRIDGE_SEA, True, [
        (M_BRG, True,  "+3%",  "-2Hz",  0.10, 0,    False, "Uh, Bridge to C I C... how's the surface picture looking?"),
        (F_CIC, False, "+5%",  "+0Hz",  0.10, 240,  False, "Pretty quiet so far, Bridge. All stations green, holding sweep steady."),
    ]),
    ("radio_chatter_02", BG_COCKPIT_JET, True, [
        (M_AIR, True,  "+7%",  "+1Hz",  0.20, 0,    False, "Hey Bridge, chopper one— wind's kicking up out here, kinda bumpy."),
        (M_BRG, True,  "+3%",  "-2Hz",  0.12, 190,  False, "Yeah, copy that. Keep an eye on their flank and yell if anything moves."),
    ]),
    ("radio_chatter_03", BG_BRIDGE_SEA, True, [
        (M_WPN, True,  "+6%",  "+0Hz",  0.15, 0,    False, "Weapons to Commander, magazines are topped off and tubes are pressurized."),
        (M_CMD, True,  "+3%",  "-2Hz",  0.12, 210,  False, "Got it, Weapons. Stand by for coordinates."),
    ]),
    ("radio_chatter_04", BG_SONAR_ROOM, True, [
        (F_SON, False, "+4%",  "+0Hz",  0.10, 0,    False, "Sonar watch... uh, just whale pods down deep. No enemy props yet."),
        (M_BRG, True,  "+3%",  "-2Hz",  0.12, 230,  False, "Copy, Sonar. Keep listening, they're out there somewhere."),
    ]),
    ("radio_chatter_05", BG_BRIDGE_SEA, True, [
        (M_CMD, True,  "+3%",  "-2Hz",  0.12, 0,    False, "Helm, keep her nose into the swell."),
        (M_BRG, True,  "+5%",  "-1Hz",  0.12, 160,  False, "Aye, Captain. Holding steady at twelve knots."),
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


def apply_agc_compressor(x: np.ndarray, sr: int, target_rms: float = 0.30, max_gain: float = 4.6) -> np.ndarray:
    att = math.exp(-1.0 / (sr * 0.003))
    rel = math.exp(-1.0 / (sr * 0.055))
    env = 0.08
    out = np.empty_like(x)
    for i in range(len(x)):
        a = abs(x[i])
        env = att * env + (1.0 - att) * a if a > env else rel * env + (1.0 - rel) * a
        gain = min(max_gain, target_rms / max(env, 0.040))
        out[i] = x[i] * gain
    return out


def make_ptt_open(sr: int, rng: np.random.Generator, urgent: bool = False) -> np.ndarray:
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [750.0 / nyq, min(3300.0, nyq * 0.92) / nyq], btype="band")
    sq_n = int(sr * (0.048 if urgent else 0.038))
    sq = signal.lfilter(b_st, a_st, rng.standard_normal(sq_n))
    sq = sq / (np.max(np.abs(sq)) + 1e-9) * np.hanning(sq_n) * (0.54 if urgent else 0.42)
    clk_n = int(sr * 0.014)
    t_c = np.arange(clk_n) / sr
    clk = (np.sin(2.0 * np.pi * 1760.0 * t_c) + 0.55 * np.sin(2.0 * np.pi * 920.0 * t_c)) * np.exp(-t_c / 0.0032) * 0.36
    # Subtle handset-grab bump when panicking
    if urgent:
        th = np.sin(2.0 * np.pi * 140.0 * t_c) * np.exp(-t_c / 0.005) * 0.45
        clk = clk + th
    return np.concatenate([sq, clk])


def make_ptt_close(sr: int, rng: np.random.Generator, with_roger: bool, harsh_cutoff: bool = False) -> np.ndarray:
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [700.0 / nyq, min(3400.0, nyq * 0.92) / nyq], btype="band")
    parts = []
    if harsh_cutoff:
        # Violent RF carrier burst when transmission dies abruptly under fire!
        cr_n = int(sr * 0.095)
        cr = signal.lfilter(b_st, a_st, rng.standard_normal(cr_n))
        cr = cr / (np.max(np.abs(cr)) + 1e-9) * np.exp(-np.linspace(0, 2.2, cr_n)) * 0.72
        parts.append(cr)
        return np.concatenate(parts)
    if with_roger:
        rb_n = int(sr * 0.048)
        t_rb = np.arange(rb_n) / sr
        parts.append(np.sin(2.0 * np.pi * 1340.0 * t_rb) * np.hanning(rb_n) * 0.25)
    sq_n = int(sr * 0.042)
    sq = signal.lfilter(b_st, a_st, rng.standard_normal(sq_n))
    sq = sq / (np.max(np.abs(sq)) + 1e-9) * np.hanning(sq_n) * 0.40
    parts.append(sq)
    return np.concatenate(parts)


def make_scene_background(n_samples: int, sr: int, scene_bg: int, rng: np.random.Generator) -> np.ndarray:
    """Builds realistic live in-compartment ambient chaos behind the radio speaker's mic!"""
    t = np.arange(n_samples) / sr
    nyq = sr * 0.5
    bg = np.zeros(n_samples, dtype=np.float64)

    if scene_bg == BG_PANIC_ALARM or scene_bg == BG_SINKING_CHAOS:
        # 1. Continuous wailing shipboard general-quarters / damage-control alarm UNDER the voices!
        period = 0.52 if scene_bg == BG_SINKING_CHAOS else 0.68
        cyc = (t % period) / period
        siren_on = (cyc < 0.58).astype(np.float64)
        b_env, a_env = signal.butter(2, 45.0 / nyq, btype="low")
        env_s = np.clip(signal.lfilter(b_env, a_env, siren_on), 0.0, 1.0)
        f_siren = (680.0 if scene_bg == BG_SINKING_CHAOS else 590.0) + 75.0 * np.sin(2.0 * np.pi * cyc)
        ph = 2.0 * np.pi * np.cumsum(f_siren) / sr
        siren = (np.sin(ph) + 0.62 * np.sin(2.0 * ph) + 0.28 * np.sin(3.0 * ph)) * env_s * (0.14 if scene_bg == BG_SINKING_CHAOS else 0.11)
        bg += siren

        # 2. Crackling compartment fire & muffled hull impact rumbles!
        b_fire, a_fire = signal.butter(2, [450.0 / nyq, 2400.0 / nyq], btype="band")
        fire = signal.lfilter(b_fire, a_fire, rng.standard_normal(n_samples))
        fire = fire / (np.std(fire) + 1e-9) * 0.055 * (0.7 + 0.3 * np.sin(2.0 * np.pi * 3.1 * t))
        bg += fire

        # 3. 1-2 muffled nearby shell/bulkhead impact thuds during panic!
        for th_t in [0.22, 1.45, 2.85]:
            if th_t < (n_samples / sr) - 0.15:
                i0 = int(th_t * sr)
                ln = min(int(0.42 * sr), n_samples - i0)
                tt = np.arange(ln) / sr
                b_th, a_th = signal.butter(2, [180.0 / nyq, 900.0 / nyq], btype="band")
                thud = signal.lfilter(b_th, a_th, rng.standard_normal(ln)) * np.exp(-tt * 7.5) * 0.24
                bg[i0:i0 + ln] += thud

        if scene_bg == BG_SINKING_CHAOS:
            # Metallic hull groan + rushing water roar inside sinking compartment
            groan_ph = 2.0 * np.pi * np.cumsum(430.0 - 70.0 * (t / max(t[-1], 0.5))) / sr
            bg += (np.sin(groan_ph) + 0.5 * np.sin(1.87 * groan_ph)) * 0.045 * (0.5 + 0.5 * np.sin(2.0 * np.pi * 0.9 * t))

    elif scene_bg == BG_COCKPIT_JET:
        # Jet cockpit turbine whine + rushing air/oxygen mask hiss
        b_air, a_air = signal.butter(2, [900.0 / nyq, 2700.0 / nyq], btype="band")
        air = signal.lfilter(b_air, a_air, rng.standard_normal(n_samples))
        air = air / (np.std(air) + 1e-9) * 0.045
        whine = np.sin(2.0 * np.pi * (1480.0 + 90.0 * np.sin(2.0 * np.pi * 0.45 * t)) * t) * 0.025
        bg += air + whine

    elif scene_bg == BG_SONAR_ROOM:
        # Subtle muted sonar ping echoing in background of CIC
        for p_t in [0.45, 2.05]:
            if p_t < (n_samples / sr) - 0.20:
                i0 = int(p_t * sr)
                ln = min(int(0.35 * sr), n_samples - i0)
                tt = np.arange(ln) / sr
                bg[i0:i0 + ln] += np.sin(2.0 * np.pi * 1280.0 * tt) * np.exp(-tt * 9.0) * 0.055

    else:
        # Subtle open-sea bridge wind & ship engine hum
        b_w, a_w = signal.butter(2, [450.0 / nyq, 1800.0 / nyq], btype="band")
        wind = signal.lfilter(b_w, a_w, rng.standard_normal(n_samples))
        bg += wind / (np.std(wind) + 1e-9) * 0.022

    return bg


def process_radio_turn(
    pcm_samples: np.ndarray,
    sr: int,
    seed: int,
    panic_lvl: float,
    is_male: bool,
    cutoff_abrupt: bool = False,
) -> np.ndarray:
    rng = np.random.default_rng(seed)
    x = pcm_samples.astype(np.float64)
    x = x - np.mean(x)

    peak_raw = np.max(np.abs(x)) + 1e-9
    idx = np.where(np.abs(x) > peak_raw * 0.016)[0]
    if len(idx) > int(sr * 0.08):
        start = max(0, idx[0] - int(sr * 0.014))
        end = min(len(x), idx[-1] + int(sr * 0.020))
        x = x[start:end]

    if cutoff_abrupt and len(x) > int(sr * 0.25):
        # Chop off the tail abruptly mid-word so it feels like mic/radio died under fire!
        x = x[:-int(sr * 0.075)]

    x = x / (np.max(np.abs(x)) + 1e-9) * 0.84

    # 1. Steel CIC / Cockpit micro-box reflections
    box = x.copy()
    for d_ms, g in [(6.5, 0.17), (14.5, 0.11), (25.0, 0.07)]:
        d = int(sr * d_ms / 1000.0)
        if d < len(box):
            box[d:] += x[:-d] * g
    x = box

    # 2. Steep 4th-order Military VHF Bandpass (tighter/harsher when shouting in panic!)
    nyq = sr * 0.5
    hp_hz = (420.0 if is_male else 490.0) + panic_lvl * 65.0
    lp_hz = 2580.0 - panic_lvl * 180.0
    b_hp, a_hp = signal.butter(4, hp_hz / nyq, btype="high")
    b_lp, a_lp = signal.butter(4, min(lp_hz, nyq * 0.90) / nyq, btype="low")
    x = signal.lfilter(b_lp, a_lp, signal.lfilter(b_hp, a_hp, x))

    # 3. Handset horn & shouting vocal-stress formants
    if is_male:
        x = biquad_peaking(x, sr, freq_hz=540.0, q=1.10, gain_db=2.0)
    x = biquad_peaking(x, sr, freq_hz=1280.0, q=1.35, gain_db=4.8 + panic_lvl * 2.4)
    x = biquad_peaking(x, sr, freq_hz=2320.0, q=1.55, gain_db=4.0 + panic_lvl * 3.4)

    # 4. Heavy Radio AGC Compressor (lifts shaky breaths, crushes shout peaks)
    x = apply_agc_compressor(x, sr, target_rms=0.31 + panic_lvl * 0.05, max_gain=4.4 + panic_lvl * 1.2)

    # 5. Asymmetric Carbon-Mic Shout Overdrive + Voice-Coupled VHF Fuzz
    x = x / (np.max(np.abs(x)) + 1e-9) * 0.94
    drive = 2.45 + panic_lvl * 2.25  # Up to 4.7x hard mic-clipping overdrive when screaming!
    driven = np.tanh(x * drive + (0.16 + panic_lvl * 0.14) * (x * x)) / math.tanh(drive)

    b_fuzz, a_fuzz = signal.butter(2, [800.0 / nyq, min(2950.0, nyq * 0.90) / nyq], btype="band")
    fuzz_noise = signal.lfilter(b_fuzz, a_fuzz, rng.standard_normal(len(driven)))
    fuzz_noise = fuzz_noise / (np.std(fuzz_noise) + 1e-9)
    driven = driven + fuzz_noise * np.abs(driven) * (0.085 + panic_lvl * 0.095)

    # 6. Subtle 9.2kHz tactical radio codec crunch
    step = max(2, int(round(sr / (9600.0 - panic_lvl * 1200.0))))
    crunched = np.repeat(driven[::step], step)[:len(driven)]
    crunched = signal.lfilter(b_lp, a_lp, crunched)
    speech = driven * (0.76 - panic_lvl * 0.10) + crunched * (0.24 + panic_lvl * 0.10)

    # 7. Adrenaline vocal tremor & RF breakup dropouts when panic_lvl is high!
    t_sp = np.arange(len(speech)) / sr
    tremor = 1.0 - (0.08 + panic_lvl * 0.16) * (0.5 + 0.5 * np.sin(2.0 * np.pi * (6.8 + (seed % 4) * 1.1) * t_sp + 0.4))
    speech = speech * tremor

    if panic_lvl > 0.70 and len(speech) > int(sr * 0.35):
        # 1-2 ultra-brief (18-32ms) RF signal breakup glitches mid-shout!
        for _ in range(1 + (seed % 2)):
            g0 = int(rng.uniform(0.18, 0.80) * len(speech))
            gn = min(int(rng.uniform(0.018, 0.032) * sr), len(speech) - g0)
            if gn > 8:
                speech[g0:g0 + gn] *= 0.18
                speech[g0:g0 + gn] += signal.lfilter(b_fuzz, a_fuzz, rng.standard_normal(gn)) * 0.25

    return speech


def mix_conversation_multitrack(
    turn_arrays: list,
    turn_specs: list,
    sr: int,
    seed: int,
    scene_bg: int,
    with_roger_beep: bool,
) -> np.ndarray:
    """
    True multi-track VHF mixer supporting:
      - Negative gap_ms (overlapping frantic talk-overs & interruptions!)
      - Continuous scene-matched compartment background chaos UNDER the entire conversation
      - Cohesive final VHF speaker band-limiting + static bed + crackles!
    """
    rng = np.random.default_rng(seed)
    is_panic_scene = (scene_bg in (BG_PANIC_ALARM, BG_SINKING_CHAOS))

    # Place each turn + PTT clicks onto a unified timeline (allowing real overlaps!)
    events = []  # (start_sample, audio_array)
    cursor = 0
    ptt0 = make_ptt_open(sr, rng, urgent=is_panic_scene)
    events.append((0, ptt0))
    cursor = len(ptt0)

    for i, (arr, tspec) in enumerate(zip(turn_arrays, turn_specs)):
        _, _, _, _, panic_lvl, gap_ms, cutoff_abrupt, _ = tspec
        if i > 0:
            gap_samples = int(sr * (gap_ms / 1000.0))
            if gap_samples < 0:
                # REAL OVERLAP! Speaker B keys their mic and cuts across Speaker A!
                start_pos = max(len(ptt0), cursor + gap_samples)
                ptt_cut = make_ptt_open(sr, rng, urgent=(panic_lvl > 0.55))
                events.append((max(0, start_pos - len(ptt_cut) // 2), ptt_cut * 0.85))
                events.append((start_pos, arr))
                cursor = max(cursor, start_pos + len(arr))
            else:
                # Speaker A releases mic -> natural human pause -> Speaker B keys mic!
                prev_cutoff = turn_specs[i - 1][6]
                ptt_rel = make_ptt_close(sr, rng, with_roger=False, harsh_cutoff=prev_cutoff)
                events.append((cursor, ptt_rel))
                cursor += len(ptt_rel) + gap_samples
                ptt_in = make_ptt_open(sr, rng, urgent=(panic_lvl > 0.55))
                events.append((cursor, ptt_in))
                cursor += len(ptt_in)
                events.append((cursor, arr))
                cursor += len(arr)
        else:
            events.append((cursor, arr))
            cursor += len(arr)

    last_cutoff = turn_specs[-1][6]
    ptt_end = make_ptt_close(sr, rng, with_roger=(with_roger_beep and not last_cutoff), harsh_cutoff=last_cutoff)
    events.append((cursor, ptt_end))
    total_len = cursor + len(ptt_end)

    mix = np.zeros(total_len, dtype=np.float64)
    for st, seg in events:
        end = min(total_len, st + len(seg))
        if end > st:
            mix[st:end] += seg[:end - st]

    # Add scene-matched in-compartment background chaos + VHF carrier static + crackles!
    nyq = sr * 0.5
    b_st, a_st = signal.butter(3, [650.0 / nyq, min(3200.0, nyq * 0.92) / nyq], btype="band")
    static_lvl = 0.068 if is_panic_scene else 0.044
    static_bed = signal.lfilter(b_st, a_st, rng.standard_normal(total_len))
    static_bed = static_bed / (np.std(static_bed) + 1e-9) * static_lvl

    crackle_prob = 0.0011 if is_panic_scene else 0.00055
    crackle_imp = (rng.random(total_len) < crackle_prob).astype(np.float64) * rng.choice([-1.0, 1.0], size=total_len)
    crackle = signal.lfilter(b_st, a_st, crackle_imp) * 0.44

    scene_bed = make_scene_background(total_len, sr, scene_bg, rng)
    combined = mix * 0.86 + scene_bed + static_bed + crackle

    # Cohesive final VHF speaker band-limit & radio limiter so voices + alarms + static live in ONE radio!
    b_fhp, a_fhp = signal.butter(2, 390.0 / nyq, btype="high")
    b_flp, a_flp = signal.butter(2, min(2880.0, nyq * 0.92) / nyq, btype="low")
    combined = signal.lfilter(b_flp, a_flp, signal.lfilter(b_fhp, a_fhp, combined))
    combined = np.tanh(combined * 1.45) / math.tanh(1.45)
    combined = combined / (np.max(np.abs(combined)) + 1e-9) * 0.91
    return np.clip(np.round(combined * 32767.0), -32768, 32767).astype(np.int16)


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
            if mp3_path.exists() and mp3_path.stat().st_size > 700:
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
    clip_id, scene_bg, with_roger, turns = spec
    async with sem:
        processed_turns = []
        for t_i, (voice, is_male, rate, pitch, panic_lvl, gap_ms, cutoff_abrupt, text) in enumerate(turns):
            raw = await synth_turn_wav(edge_tts, tmp_dir, f"{clip_id}_t{t_i}", voice, is_male, rate, pitch, text)
            proc = process_radio_turn(raw, SR, seed=202628 + idx * 19 + t_i, panic_lvl=panic_lvl, is_male=is_male, cutoff_abrupt=cutoff_abrupt)
            processed_turns.append(proc)

        mixed = mix_conversation_multitrack(processed_turns, turns, SR, seed=202699 + idx, scene_bg=scene_bg, with_roger_beep=with_roger)
        tmp_wav = tmp_dir / f"{clip_id}_final.wav"
        write_wav_mono(tmp_wav, mixed, SR)
        out_mp3 = OUT_DIR / f"{clip_id}.mp3"
        subprocess.run(
            ["ffmpeg", "-y", "-loglevel", "error", "-i", str(tmp_wav), "-c:a", "libmp3lame", "-b:a", "48k", "-ac", "1", "-ar", str(SR), str(out_mp3)],
            check=True,
        )
        dur = len(mixed) / SR
        print(f"  [OK] {out_mp3.name:24s} | {len(turns)}T | {dur:4.2f}s | {out_mp3.stat().st_size/1024:5.1f} KB")


async def main():
    import edge_tts
    sem = asyncio.Semaphore(4)
    with tempfile.TemporaryDirectory() as td:
        tmp_dir = Path(td)
        tasks = [build_one_conversation(edge_tts, sem, tmp_dir, idx, spec) for idx, spec in enumerate(CONVERSATIONS)]
        await asyncio.gather(*tasks)
    tot_kb = sum((OUT_DIR / f"{c[0]}.mp3").stat().st_size for c in CONVERSATIONS) / 1024.0
    print(f"Done! Generated {len(CONVERSATIONS)} V28 raw human & panicked radio conversations ({tot_kb:.1f} KB total) in {OUT_DIR}/")


if __name__ == "__main__":
    asyncio.run(main())
