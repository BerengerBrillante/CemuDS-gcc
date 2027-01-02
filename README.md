# CemuDS: Wii U on Android, made for two screens

CemuDS is a Wii U emulator for Android, based on [Cemu](https://github.com/cemu-project/Cemu). It is made for
consoles with two screens (AYN Thor, Odin 2 with its second screen) and for playing with several devices: another
console or a phone can become the Wii U GamePad, with its picture, sound, touch, motion and vibration.

It installs next to Cemu and does not replace it.

**[Download the latest version](https://github.com/BerengerBrillante/CemuDS-gcc/releases/latest)** ·
[Changelog](/CHANGELOG.md)

You need a 64-bit ARM device with Android 11 or later, and your own games.

<p align="center">
  <img src="docs/cemuds/gamepad-on-another-device.webp" width="420" alt="Rayman Legends on an AYN Thor, with the GamePad on another console"><br>
  <em>Rayman Legends on an AYN Thor, with the GamePad and its touch screen on another console, over Wi-Fi</em>
</p>

<p align="center">
  <img src="docs/cemuds/two-screens.jpg" width="560" alt="FAST Racing NEO on the two screens of an AYN Thor"><br>
  <em>FAST Racing NEO on the two screens of an AYN Thor</em>
</p>

| Settings | The eight players | A player's page |
|:---:|:---:|:---:|
| ![CemuDS settings, in two columns](docs/cemuds/settings.png) | ![The eight players and their controllers](docs/cemuds/controls.png) | ![Vibration and motion of a player](docs/cemuds/player.png) |

## What CemuDS adds

Compared with the Android version by SapphireRhodonite, **0.5.2** (July 2026), which CemuDS includes. Since 0.4.0,
CemuDS also has the engine work of its successor, **WatermelonU 0.0.1** (December 2026).

| | SapphireRhodonite 0.5.2 | CemuDS |
|---|:---:|:---:|
| **Screens** | | |
| GamePad on a second screen, screens swapped | ✓ | ✓ |
| The second screen is found and used by itself | | ✓ |
| Two-finger double tap to swap the screens | | ✓ |
| **The GamePad on another device** | | |
| Picture, touch, buttons, motion, vibration and sound over Wi-Fi | | ✓ |
| Wi-Fi Direct and phone hotspot, without a router | | ✓ |
| Several devices, one per player, each with its part of a split screen | | ✓ |
| The console that runs the game can also show only its player's part | | ✓ |
| Black bars, stretch or zoom on each device | | ✓ |
| Colours of the streamed GamePad adjustable on each device | | ✓ |
| 480p, 720p or 1080p | | ✓ |
| Touch controls on a phone without a controller | | ✓ |
| **Controllers** | | |
| Motion and vibration | ✓ | ✓ |
| Each controller keeps its own motion and vibration for its player | | ✓ |
| Motion centre, kept for each game, and motion sensitivity | | ✓ |
| Wii Remote: choose how it is held (Nunchuk, upright, sideways) | | ✓ |
| Controller type chosen from what the controller can do | | ✓ |
| Gaming Control Center controllers go to players 1 to 8 by themselves | | ✓ |
| Blow into the microphone | | ✓ |
| **Saves** | | |
| Choose where the saves are, with automatic sync | ✓ | ✓ |
| Export to and import from Gaming Control Center, most recent file kept | | ✓ |
| **Games** | | |
| Official Cemu changes up to 22 December 2026 | | ✓ |
| The Amazing Spider-Man 2: the GamePad screen is no longer black | | ✓ |
| Rayman Legends: no freeze in the videos, tilting works | | ✓ |
| The processor rests when the game has nothing to do: less heat | | ✓ |
| **Interface** | | |
| Boxes from ScreenScraper.fr in the games list | | ✓ |
| Settings redone, in two columns | | ✓ |

Some things work differently: the menu entries "External PAD screen" and "Replace TV with PAD" are gone, because the
second screen is found by itself, and motion is always on during a game.

This table was checked in the code of both versions on 26 December 2026.

## Thanks

CemuDS would not exist without:

- [Cemu](https://github.com/cemu-project/Cemu), the emulator itself, by Exzap, Petergov and its contributors;
- [SSimco](https://github.com/SSimco/Cemu), who brought Cemu to Android;
- [SapphireRhodonite](https://github.com/SapphireRhodonite/Cemu), for the second screen, the swapped screens, and the
  choice of the saves folder with its sync, and WatermelonU, with work by dfdx047 and LuismaSP89.

CemuDS features will hopefully be merged with SapphireRhodonite version.
The code that CemuDS adds is written with the help of Claude (Anthropic).

## Problems

CemuDS is not an official version of Cemu: please do not report its problems to the Cemu team.

## Build

The Android project is in `src/android`. For the desktop versions, see [BUILD.md](/BUILD.md).

## License

Cemu is licensed under [Mozilla Public License 2.0](/LICENSE.txt). Exempt from this are all files in the dependencies
directory for which the licenses of the original code apply as well as some individual files in the src folder, as
specified in those file headers respectively.
