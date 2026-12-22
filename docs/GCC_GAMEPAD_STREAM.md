# Écran du GamePad vers un appareil GCC — protocole

> CemuDS-gcc, 21/12/2026. Ce texte décrit ce que fait le code (`gccstream/`). S'il ne dit pas la
> même chose que le code, c'est le code qui fait foi. Les deux côtés sont dans CemuDS-gcc : GCC
> n'est pas nécessaire.

## Rôles

- **La console qui émet** fait tourner CemuDS-gcc. L'option est dans Settings → Input settings →
  Controller N, quand le contrôleur est un « Wii U GamePad » : « Show the second screen on it ».
  Elle affiche aussi le **code d'appairage** de CemuDS. Ce n'est pas celui de GCC, que les autres
  apps ne peuvent pas lire.
- **L'appareil qui reçoit** fait aussi tourner CemuDS-gcc. Dans sa liste de jeux, les entrées
  « WiiU GamePad Player 1 » à « Player 4 » ouvrent la réception pour ce joueur
  (`GamePadReceiverActivity`). Il affiche le flux et renvoie son tactile **et sa manette**.
- Sur la console qui émet, la manette du joueur n s'appelle `gcc-stream-pn`
  (« GamePad stream Pn »). Le joueur n la reçoit avec le mapping par défaut **seulement s'il n'a
  encore aucun mapping**. On peut la remapper dans Controller n comme une autre manette.

## Découverte (UDP 27016)

L'appareil envoie `GCCV?` (5 octets ASCII), en diffusion. La console répond
`GCCV!` ‖ version (1) ‖ mode (1 = avec code, 0 = sans) ‖ nom (UTF-8, 40 octets au plus).
Comme le PONG de GCC, le nom est « Cemu » en mode avec code, et le modèle de la console sans code.

## Session (TCP 27016)

Chaque message est une longueur (4 octets, petit-boutiste) suivie du corps. Le premier octet du
corps donne le type. La console refuse un message entrant de plus de 1024 octets.

| type | sens | corps après le type |
|---|---|---|
| 1 HELLO | app → console | `GCCV` ‖ version 1 ‖ options (bit 0 = joue le son du GamePad) ‖ joueur (0 à 7) |
| 2 PAKE_B | console → app | pB (32) |
| 3 PAKE_A | app → console | pA (32) ‖ cA (16) |
| 4 WELCOME | console → app | mode (1/0) ‖ cB (16, des zéros sans code) ‖ largeur (2) ‖ hauteur (2) |
| 5 VIDEO | console → app | compteur (4) ‖ drapeaux (1 : bit 0 = config SPS/PPS, bit 1 = image clé) ‖ pts µs (8) ‖ H.264 Annex B ‖ MAC (8) |
| 6 TOUCH | app → console | compteur (4) ‖ action (0 appui, 1 glisse, 2 lâche) ‖ x (2) ‖ y (2) ‖ MAC (8) |
| 7 KEYFRAME | app → console | compteur (4) ‖ MAC (8) : demande une image clé |
| 8 PING | app → console | rien : garde la session (silence de plus de 3 s = fin) |
| 9 BYE | app → console | rien |
| 10 INPUT | app → console | compteur (4) ‖ boutons (4) ‖ 8 axes (2 chacun, −32767…32767) ‖ MAC (8) |

- **Appairage** : SPAKE2, avec exactement les calculs de `docs/PAIRING_PROTOCOL.md` de GCC (même `w`, mêmes M
  et N, même dérivation). La seule différence est l'octet de but, **2** (« flux GamePad »). Une clé
  de flux ne peut donc pas servir de clé de manette, ni l'inverse. L'app est le rôle A, la console
  le rôle B. En mode sans code, la console répond WELCOME tout de suite.
- **Signatures** : `MAC = HMAC-SHA256(clé, corps sans le MAC)[:8]`. La clé de l'image est
  `HMAC(kmac, "video")`, celle du tactile et des demandes est `HMAC(kmac, "touch")`. Le compteur est
  strictement croissant dans chaque sens. Sans code, le MAC vaut des zéros et n'est pas vérifié.
- **Limite d'essais** : 5 preuves fausses bloquent l'adresse 60 s (16 adresses suivies au plus).
- **Un appareil par joueur** : pour un même joueur, le dernier appairé prend la place, ce qui laisse
  revenir sans attendre un appareil qui a perdu le WiFi. Tant que les cadrans n'existent pas, tous
  reçoivent l'image entière.
- **Manette (INPUT)** : c'est un état complet, envoyé à chaque changement. Bit i des boutons =
  A, B, X, Y, L1, R1, Start, Select, L3, R3 (dans cet ordre). Les axes : stick gauche X, Y ; stick
  droit X, Y ; gâchettes gauche, droite (0…1) ; croix X, Y. Le récepteur ramène sa manette à ce
  format : RX/RY deviennent le stick droit, BRAKE/GAS et les boutons L2/R2 les gâchettes, les
  touches de la croix la croix. La console ne transmet à Cemu que ce qui a changé, et relâche
  tout quand l'appareil part.
- **Coordonnées du tactile** : de 0 à 65535 sur l'image du flux. La console les ramène sur l'écran
  du GamePad.
- **Wi-Fi trop lent** : quand la file d'envoi est pleine, la console jette les images jusqu'à la
  prochaine image clé, et en demande une. Le retard ne s'accumule pas.

## Image

L'encodeur H.264 matériel (`MediaCodec`) reçoit une `Surface`, que Cemu prend pour la fenêtre du
GamePad : le moteur Vulkan dessine directement dans le flux. La taille est de 1280 × 720, à 8 Mbit/s
et 60 images/s. L'étape 6 rendra ces valeurs réglables. Pendant le flux, la vue « Show PAD » n'est
pas affichée sur la console.

## Pas encore fait

- Les cadrans (étape 5) et le choix de l'image TV (cahier des charges, 2.3).
- Le chiffrement. Comme pour la manette de GCC, l'image est signée mais pas chiffrée.
- Les boutons à l'écran sur l'appareil qui reçoit. Pour l'instant, il faut une manette physique ;
  sans elle, seul le tactile marche.
- Le mouvement (gyroscope) de l'appareil qui reçoit.

## Sans WiFi (Wi-Fi Direct)

- **Sur la console qui émet**, dans les réglages du contrôleur, le bouton « Create a network to play »
  crée un groupe Wi-Fi Direct (`WifiDirect.kt`). Il affiche le nom du réseau, son mot de passe, un QR code
  et les adresses de la console.
- **Sur l'appareil qui reçoit**, « Look for consoles nearby » liste les appareils Wi-Fi Direct
  proches. Un appui rejoint la console, et Android peut demander une confirmation. Pas besoin de caméra
  ni de mot de passe.
- **La recherche** demande aussi directement à 192.168.49.1 (la console qui a fait le groupe), aux
  passerelles des réseaux en cours (la console qui fait un point d'accès) et à une adresse tapée à la
  main. Certains points d'accès ne laissent pas passer le message envoyé à tout le réseau.
- **Les permissions** demandées sont `NEARBY_WIFI_DEVICES` (Android 13 et plus, sans localisation) ou
  `ACCESS_FINE_LOCATION` (Android 12 et avant), seulement au moment d'utiliser Wi-Fi Direct.


## Mouvement et vibration (ajout du 21/12)
- **11 MOTION** (appareil → console) : compteur ‖ 6 float32 LE (gyro x, y, z en rad/s, accéléromètre x, y, z en g,
  déjà tournés comme l'écran) ‖ MAC (clé « touch », même compteur que TOUCH/INPUT). La console les donne au
  « contrôleur appareil » de Cemu, horodatés avec sa propre horloge.
- **12 RUMBLE** (console → appareil) : compteur ‖ durée ms int32 ‖ amplitude u8 (0 = arrêt) ‖ MAC (clé « video »,
  même compteur que VIDEO).
- La console renvoie chaque **PING** (les deux côtés savent que l'autre est vivant ; délai de silence : 10 s).

## Son du GamePad (ajout du 22/12)
- **17 PLAYER** (console → appareil) : compteur ‖ joueur (1 octet, 0-7) ‖ MAC. Le joueur donné, si celui
  demandé dans HELLO est déjà pris par un autre appareil.
- **14 AUDIO** (console → appareil) : compteur ‖ 12 ms de son (48 kHz, stéréo, 16 bits LE, 2304 octets) ‖ MAC
  (clé « video », compteur **à part** : le son ne fait pas la queue derrière les images).
- Envoyé seulement aux appareils qui l'ont demandé dans HELLO (options, bit 0). Tant qu'il y en a un, la console
  ne joue plus ce son elle-même. Rien n'est envoyé pendant les silences.
- Le volume se règle sur l'appareil qui reçoit.
