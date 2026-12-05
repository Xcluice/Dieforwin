# Dieforwin

Native Android 3D tactical shooter built in **Kotlin + OpenGL ES 3.0** (`minSdk 26`, Android 8.0+), blending Call of Duty tactical feel with Mini Militia arena combat and local Wi-Fi / Hotspot LAN multiplayer.

## Features
- **3 Playable 3D Arenas**: `OUTPOST` (2-story bunker, ramps, flank tunnel, sniper watchtower), `SHIPMENT` (tight shipping-container CQB), and `CATACOMBS` (underground pillars & catwalks)
- **Live 1P FPS / 3P OTS Camera**: Toggleable COD-style first-person 3D weapon viewmodel with recoil, ADS, reload tilt, and muzzle flash, or 3rd-person over-the-shoulder view
- **COD-Style Combat**: Auto sprint and slide, sprint-out and ADS timing, recoil and spread bloom, damage falloff, UAV (3 kills) and airstrike (5 kills) scorestreaks
- **Sprint Lock**: Push the stick fully forward and slide up onto the lock to keep sprinting; firing, aiming, crouching or touching the stick releases it
- **Rank-Matched Bots**: Bot skill follows your career rank, or can be fixed to Recruit, Veteran or Commando in Settings
- **Animated Menus**: Visual Settings screen and end-of-match screen with MVP, XP and scoreboard
- **Team Deathmatch**: First to 30 kills, team-side spawns and teammate name tags; airstrikes work for every LAN player
- **Jointed Operators & Textured Maps**: Procedurally built soldiers with two-bone IK animation, shader-textured ground, concrete, sandbags, containers and crates
- **Analytical Hitboxes & Real Firearm Audio**: Vertical cylinder body + tight head hitbox (1.75× headshot multiplier) and 13 recorded combat `.ogg` SFX via `SoundPool`
- **Smart Bot AI**: Recruit / Veteran / Commando bots with cover-seeking, burst fire, strafing, flanking, grenades, and melee
- **Jetstrike-Style LAN Multiplayer**: Framed TCP (`tcpNoDelay`, droppable snapshot queue, per-room `sessionToken` auth, anti-teleport validation) + per-interface subnet UDP discovery beacons with `WifiManager.MulticastLock`
- **Custom Tactical UI**: Borderless AAA HUD & menus rendered with bundled **Chakra Petch Bold**, floating vector SVG controls, Free Fire style top-right dual-slot gun switcher, fixed joystick, tap-only swipe protection, camera sensitivity slider, and drag-and-drop Customize Controls editor
- **In-App Updates**: Automatic GitHub Releases version check with changelog screen

## Build & Test
CI (`.github/workflows/release.yml`) bakes 3D models & SFX, runs JVM unit tests (`gradle testDebugUnitTest`), builds the signed release APK (`gradle assembleRelease`), and publishes to GitHub Releases.

```bash
python3 scripts/bake_models.py app/src/main/assets/models
gradle testDebugUnitTest --no-daemon
gradle assembleRelease --no-daemon
```

## Architecture
- `engine/` — OpenGL ES 3.0 renderer, shaders, `.dfm` mesh loader, `SoundPool` audio
- `game/` — `GameWorld`, analytical hitboxes, `TracerPool`, `KillFeedBuffer`, weapons, bots, 3D arenas
- `net/` — Jetstrike-style framed TCP + subnet UDP LAN host/client (`LanMultiplayer`)
- `ui/` — `HudView`, `GameFont` (Chakra Petch Bold), `UpdateChecker`, `VersionCompare`
