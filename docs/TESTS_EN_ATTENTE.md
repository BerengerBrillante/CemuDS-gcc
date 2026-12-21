# CemuDS-gcc — tests en attente

> Fait, installé sur les consoles, pas encore essayé par Bérenger.

- [ ] **B1 — General settings → GamePad position → « Stream out (another device) »** : le bloc réseau
  s'ouvre dessous (code, sans code, jouer sans Wi-Fi). L'option a disparu de Input → Controller N.
  Sur la console, l'écran GamePad n'est plus affiché.
- [ ] **B2 — GamePad partagé** : (a) contrôleur 1 de la console en Wii U GamePad → la console ET l'appareil
  qui reçoit pilotent le même GamePad ; (b) contrôleur 1 en Pro Controller, contrôleur 2 désactivé →
  l'appareil devient le GamePad (contrôleur 2), qui redevient désactivé quand il se déconnecte.

- [ ] **Code affiché en jeu** : tant qu'aucun appareil n'est connecté, la console affiche en haut
  « GamePad: waiting… · code 123456 ». L'appareil qui reçoit ne redemande plus un code déjà connu.
- [ ] **Plus de blocage (ANR) de la console** quand un appareil se connecte ou se déconnecte (avec ou sans code).
  Si ça bloque encore : `adb logcat -s GamePadWatchdog` donne l'endroit exact.
- [ ] **Coupures** : délais portés à 10 s, la console répond aux pings, débit 5 Mb/s au lieu de 8. Après une
  coupure, l'appareil qui reçoit se reconnecte tout seul (« Connecting… »).
- [ ] **Wi-Fi Direct refait** : la Retroid ne recevait pas la liste (permission de localisation exigée par son
  firmware) et l'invitation était refusée. Maintenant : liste demandée toutes les 2 s, et on rejoint le réseau
  par son nom et un mot de passe tiré du code (on tape le code une fois, il sert aussi à l'appairage).
  Le réseau s'appelle « DIRECT-CE-<nom de la console> ». Changer de code → recréer le réseau.
- [ ] **Gyro et vibration sur l'appareil qui reçoit** : pendant le stream, le « contrôleur appareil » de Cemu
  (gyro + moteur) passe sur le GamePad de l'appareil. Son gyro bouge le GamePad, la vibration du jeu part sur
  son moteur ; ceux de la console émettrice ne servent plus, et reviennent quand l'appareil se déconnecte.
  Si rien ne vibre : Input settings → Device → Rumble ne doit pas être à 0 sur la console émettrice.
- [ ] **Lenteur** : image du stream ramenée à 848 × 480 (le vrai GamePad fait 854 × 480) au lieu de 1280 × 720,
  3 Mb/s. À comparer, jeu avec et sans Stream out. Shaders manquants : à revoir après ce changement.
- [ ] **Première ligne** : « CemuDS », recherche à largeur fixe (ne bouge plus en tapant), GamePad + « Connect »,
  séparateur, affichage, tri, réglages. (Vérifié en capture sur la Thor.)
- [ ] **Tri** : favoris en premier (case), alphabétique / joué en dernier / ajouté récemment (date du fichier du jeu).
- [ ] **4 affichages** : grille, titre sur l'image, carrousel, liste à 2 colonnes avec détails. (Vérifiés en capture.)
- [ ] **Page Réglages façon Eden** : paramètres avancés, appareils émulés (Skylander, Infinity, Dimensions en
  interrupteurs ; Balance Board et Dolphin Bar grisés, pas dans Cemu Android), joueurs 1 à 8, manettes GCC,
  pilotes GPU (nom du pilote actif ; bouton « From GCC » qui ouvre le sélecteur dans GamingControlCenter/DRIVERs),
  Graphic packs, Title manager, partage du log, dossier Cemu, À propos.
- [ ] **Latence du stream** sur Thor → Odin, Thor → Retroid.

## Validés le 21/12
- ✓ Stream du second écran sur une autre console : « J'ai bien les deux ecrans comme il faut. »
