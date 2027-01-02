# CemuDS — changelog

CemuDS is a fork of the Android port of [Cemu](https://github.com/cemu-project/Cemu) by
[SSimco](https://github.com/SSimco/Cemu). It also contains work by
[SapphireRhodonite](https://github.com/SapphireRhodonite/Cemu). The code of this fork is written
with the help of Claude (Anthropic).

## 0.4.2 (in progress)

- Split screen games: the console that runs the game can now show only its player's part of the TV,
  as the devices it streams to already could. A quarter or a half, chosen in the in-game menu
  ("Game screen") and kept for each game. The other devices keep their own view.
- "Automatic" gives every device its player's part, from the number of players: the first two above the
  third and the fourth, or a half each for two. A view chosen on a device is kept. The console that runs
  the game starts with the whole screen.
- A double tap with three fingers switches between this part and the whole screen, for the menus.
- The streamed image is no longer darkened while its display or its colours are being set, and the
  touch controls are hidden while the colours are being set.

## 0.4.1 (27 December 2026)

- Colours of the streamed GamePad: they are now sent as those of an HD image. Red and pink no longer
  turn towards orange on the other device.
- "Colours" in the Display menu of the device that receives the GamePad: strength, temperature and
  tint, to make up for the differences between two screens. Each device keeps its own.

## 0.4.0 (27 December 2026)

- The engine work of [WatermelonU 0.0.1](https://github.com/SapphireRhodonite/Cemu/releases) by
  SapphireRhodonite is merged: per-game fixes, Adreno and Turnip fixes, recompiler and Vulkan fixes.
  It includes work by dfdx047 and LuismaSP89.
- Scan an amiibo from the in-game menu, from a file or with the NFC reader of the device.
- The GamePad screen has its own scaling setting: black bars, stretch or zoom. It is in the graphics settings, in
  Wii U GamePad, in the in-game menu, and in the menu of the device that receives the GamePad.
- Emulated devices has a page to import, rename and delete amiibo figures.
- Controllers that send their triggers as BRAKE and GAS now work.
- "Rotate external screen left" is gone: it never turned the image, it only flattened it.

## 0.3.3 (26 December 2026)

- Carousel: the game in the middle is bigger, its neighbours a little less, and only its name is written. Its picture, blurred, fills the background (can be turned off in the Display menu). L1 and R1 go from one game to the next.

## 0.3.2 (26 December 2026)

- Less heat for the same speed: the main emulated core now rests briefly when it has nothing to do, instead of checking non-stop. On an AYN Thor its load went from 100 % to about 30 % in Donkey Kong Country: Tropical Freeze and 73 % in FAST Racing NEO, still at 60 frames per second.
- Your own controller settings come back when Gaming Control Center is stopped, even in the middle of a game. What you change while it runs is kept apart, for the next time. A player 1 who never had settings of their own plays with the console's buttons.

## 0.3.1 (25 December 2026)

- A real Wii Remote without its Nunchuk is recognised even when Gaming Control Center hides it from Android: its D-pad and tilt keep the right directions.
- Player 1 can be a Wiimote or a Pro Controller again: a player without any controller gives up their place.
- A real Wii Remote that shares player 1 with the console: its tilt is used, not the console's motion.
- Wiimote: how it is held is asked right under the controller type.
- The motion of a controller no longer stops when the console announces it again.

## 0.3.0 (25 December 2026)

- External GamePad: touch controls on a device without a controller (a phone). Buttons, sticks and D-pad over the image,
  hidden as soon as a controller is connected; the rest of the screen still is the GamePad's touch screen.
- Wi-Fi Direct: the same network name on both devices, and the code is only asked when the console has one. A network
  already made follows a change of code. Printers and televisions are no longer listed.
- The search page shows this device's address, to see at once when the two devices are not on the same network.
- "Automatic" controller type, from what the controller can do and not its brand: the Wii U GamePad for player 1, Wiimote
  for a real Wii Remote (with the Nunchuk when it is plugged in), Pro Controller for the others. A type chosen by hand
  is never changed.
- Wii U GamePad on another device, on a phone's hotspot: the consoles are now also looked for on the hotspot this device
  makes and on a Wi-Fi without Internet, and an address typed by hand is tried by a direct connection.
- When it does not connect, the screen says why: wrong address, no game streaming, or a network that keeps its devices
  apart.
- Wi-Fi Direct: a device that still had an old network of its own could not join the console's. It now leaves it first.
  Such a forgotten network no longer shows its useless address (192.168.49.1), and can be stopped from the settings.
- A player's page: a line for the console and one for the controller, each with its vibration, its motion sensitivity
  (new for controllers) and a switch for its motors and motion. The switches are automatic: the controller's own, and
  the console's for what the controller lacks. The controller shown is the one the player really uses.
- GamePad vibration is much stronger on recent controllers and consoles: games pulse the motor, and the short pauses
  between the pulses no longer stop it.

## 0.2.9 (24 December 2026)

- Each controller keeps its motion for its own player, as it already does for vibration. The console's sensor goes
  only to the player who holds the console: player 1 as a Wii Remote had none when another player was a GamePad.
- The Controls pages say, in their top bar, to put the Wii U GamePad first and the types without motion (Pro, Classic)
  last, and why the GamePad is greyed out: only two players can have it.
- A controller's motor stops when the game asks. On the AYN Thor it could keep running for seconds after each shock.
- Known problem: a real Wii Remote through Gaming Control Center does not steer yet without its Nunchuk.
- Changing a player's type or controller always sets its buttons, even when Android has just announced it again.

## 0.2.8 (24 December 2026)

- Vibration was weak, above all on the Odin 2: the motor was restarted on every frame and never reached its strength. It now starts once and keeps running until the game stops it.
- The vibration setting of the console was ignored when its own buttons are a pad without a motor (Odin 2): the game
  always vibrated at 50 %.
- A controller that disappears in the middle of a move no longer leaves its direction pressed, and a vibration the
  controller is slow to accept no longer freezes the game's controls.
- Wii Remote: left and right were swapped in the motion of every controller but a real Wii Remote. Its page now
  has "Wii Remote held": upright with the Nunchuk (the default, for its stick), upright alone, or sideways like a
  wheel. The motion, D-pad and stick follow; without the Nunchuk the stick works as the D-pad.
- Each controller vibrates with its own motor. The console no longer vibrates for another player's controller, nor
  on top of the first player's own.
- Changing a player's type or controller left them without any button until the game was restarted. The controller
  gets them at once.

## 0.2.7 (23 December 2026)

### Added
- With a second screen (AYN Thor, Odin 2 with its screen, HDMI), the GamePad goes there by itself. A double tap with
  two fingers swaps the two screens, and the in-game menu no longer shows the options this makes useless.
  "GamePad on the second screen" turns it off, to watch a video there.
- Motion centre of the console itself, in the in-game menu and kept per game, for a sensor that leans to one side.
  Until now only the streamed GamePad had one.
- Motion sensitivity, 50 to 200 %: in the controller's page and the in-game menu for the console, and in the menu of
  the device for the streamed GamePad.

### Fixed
- With Gaming Control Center sending the console's motion to Virtual-P1, games got that copy, whose axes are those of
  the panel: on an AYN Thor leaning back and forth steered, and the motion centre and sensitivity did nothing. The
  console's sensor is now used directly. A real controller's motion still wins.
- A button held on a Gaming Control Center pad no longer lets go by itself: on consoles that shift their picture against
  screen burn-in (AYN Thor), Android cancelled the held buttons every few seconds.
- The console's motion follows the screen when it is turned upside down during a game. The console's centres have to be
  taken again.
- With a motion centre, leaning the console back and forth no longer steers a little sideways too.
- The console's motion and vibration could stay on a player using a Pro controller while another player was the
  GamePad: games then got no motion.

### Changed
- Merged the official Cemu up to c9f3f1b4 (22 December 2026): about 170 changes since the end of June, with fixes
  for graphics, sound, the CPU recompiler on ARM and stability.

## 0.2.6 (never published on its own, included in 0.2.7)

### Fixed
- Rayman Legends could freeze for good during its intro videos: when a video fell behind, the game restarted
  the video decoder, which then forgot the format of the video. Taken from the official Cemu
  (commits 0e1c927d, 02b5f211 and a53cf0ec by Exzap and Crementif).
- Rayman Legends: with the resolution graphic pack set above 854x480 for the GamePad, the GamePad image
  was cut off and parts of the scene were missing.
- Motion of the console and of the streamed GamePad: the axes were a quarter turn off. Turning the device
  like a wheel stopped at the angle it was held at, and the rest position was upright
  instead of flat. Motion centres saved with an older version are forgotten.
- Rayman Legends: platforms turned by tilting the GamePad like a wheel now follow it past a quarter turn.
- Video playback in Call of Duty: Ghosts, also from the official Cemu (8e4eb1e5). Not tested here.

## 0.2.5 (22 December 2026)

### Changed
- Motion is always on during a game: its switch in the side menu is gone.

### Fixed
- Two devices set to the same player threw each other out again and again. The second one now gets
  the first free player, and says so.
- Every device drove the first player. Each one is now its own player: the first is the Wii U GamePad,
  the others are Pro Controllers while they are connected, and each gets its own vibration. The
  controllers you set up are not changed.
- A player without their own "Virtual-Pn" no longer shows the console's controller, which Gaming Control
  Center holds.
- A device could fail to join while another one was already playing with sound.

## 0.2.4 (22 December 2026)

### Added
- **Split screen on several devices**: each device can show its player's part of the TV, a quarter or a
  half (with black bars, or zoomed to fill the screen). Every device now has its own image, size and
  bit rate: a slow one no longer slows down the others.
  The quarter can follow the player's number, and the choice is kept for each game.
- **Resolution of the streamed GamePad**: 480p, 720p or 1080p, in its menu. The bit rate follows.

### Changed
- The streamed GamePad's menu is sorted in pages: display, sound, controller.
- Each device keeps its player number for the next connection.
- "Wii U Home button" is greyed in the menus: Cemu does not have the Wii U's Home menu.

### Fixed
- A device that left and came back at once could get a black image or lose its controller.

## 0.2.3 (22 December 2026)

### Added
- **Boxes in the games list**: game icon, box or 3D box, in the Display menu. They come from
  ScreenScraper.fr and are downloaded once, only after you choose to show them.
- **Italian, German, Chinese and Russian** complete, and **Finnish** added.
- **The whole game's sound on the streamed GamePad**, or only that of the screen it shows. The sound
  follows the image when the screens are swapped.
- **Swap the screens from the streamed GamePad**: in its menu, or with a two-finger double tap.

### Changed
- **"Create a WiiU Gamepad"** screen redone: without code and Wi-Fi Direct on the left, code and
  address on the right, a back button, no player number to choose. Same layout in Settings,
  Emulated devices, Wii U GamePad.
- **Smoother streamed GamePad**: less compression (8 Mbit/s instead of 3; 4, 8 or 15 to choose from),
  Wi-Fi kept awake, each image shown as soon as it is decoded, images of a steadier size.
- Boxes no longer in sight are removed from the memory.

### Fixed
- A controller that Android calls "Virtual-P2 Touchpad" or "Virtual-P2 Motion Sensors" is recognised
  as player 2's; Gaming Control Center's internal keyboards are no longer offered as controllers.
- **Quitting a game is immediate**: the saves are copied after it is closed. It could take more than ten
  seconds, up to "not responding".
- The copy to Gaming Control Center made a new folder each time ("cemuds (1)", "cemuds (2)"...) when a
  "CemuDS" folder was already there.
- CemuDS froze ("not responding") when controllers reconnected at the start of a game.
- Streamed GamePad: controls no longer fall behind on a slow Wi-Fi (old stick and motion positions are
  skipped, and the image lowers its bit rate by itself instead of arriving late).
- Streamed GamePad: a vibration could make the device refuse an image; a full queue could leave the
  image damaged; a thread stayed after each connection.

### Security
- Guesses of the pairing code: counted before they are checked, and limited for all addresses
  together. Changing address or connecting many times at once gave more guesses.
- A console that announces a code can no longer let a device in without it (false console).
- Archives (GPU drivers, graphic packs) can no longer write outside of their folder.
- An app that was given one CemuDS folder can no longer leave it.
- Saves imported from another app's folder: names that are paths are refused.
- The pairing codes are left out of Android's backup.
- Sizes and values received from the network and from ScreenScraper are checked.

## v0.2.2 — 2026-12-22

### Added
- **The GamePad's sound** on the device that receives the stream, with its own volume.
- **Controllers during a game**, from the in-game menu.
- **French and Spanish** translations. The app starts in the console's language.

### Changed
- Data storage: simpler left column.
- Stream out can be turned on and off during a game.

### Fixed
- "Setup all inputs" did not show or map the buttons on the Odin 2.
- The save sync froze the start, and failed with some folders.
- Consoles that do not answer a search sent to the whole network are found.

## v0.2.1 — 2026-12-22

### Added
- Streamed GamePad: the gyroscope's centre can be set, and is kept for each game.

### Changed
- The receiving device's menu opens on the left.

### Fixed
- The receiving device's gyroscope comes before the other controllers' one.

## v0.2 — 2026-12-22

First public version, based on SSimco's `android` branch.

### Added
- **The GamePad on another device**: the second screen, touch, buttons, gyroscope and vibration
  over Wi-Fi, or over Wi-Fi Direct when there is no network. Pairing code (SPAKE2), or a mode
  without code. The device has its own menu: Home, player, vibration, sound, image quality,
  connection, touch lock.
- **Gaming Control Center**: its Virtual-P1 to P8 controllers go to players 1 to 8 and keep their
  mapping; its GPU drivers folder; automatic export of the saves to it, and import (the most recent
  file is kept).
- **Second display**: external screen, swapped screens (SapphireRhodonite).
- **Data storage**: choose where the saves are, with automatic sync (SapphireRhodonite).
- Two-finger double tap to switch between the TV and the GamePad; blowing into the microphone;
  Wii U Home button in the in-game menu.
- Day, night and black themes.

### Changed
- Settings redone: one menu, a screen for each entry, two columns, a frame around each setting.
- Games list: grid, title on the picture, carousel or list; sorting and favourites; wider search.
- Controller page: controller chosen in the page, "Setup all inputs" in one press, D-pad and
  sticks laid out like arrow keys, motion and vibration on by default, vibration test.
- Its own name, icon and package (`info.cemu.cemuds`): it installs next to Cemu.

### Fixed
- The Amazing Spider-Man 2: the GamePad screen stayed black.
- Touch was shifted when the screens were swapped.
