# CemuDS-gcc — backlog

> Format : `- [ ] **Bx — titre** — description`. Ce qui est fait ET validé sort du fichier.
> Ce qui est fait mais pas testé va dans `TESTS_EN_ATTENTE.md`.

## 🐛 Bugs connus
- [ ] **B0 — L'option GamePad dans Input est « le bordel »** — son retour du 21/12. Remplacée par B1.

## 🎮 Stream (priorité 1)
- [ ] **B1 — « Stream Out » dans General settings → GamePad Position** — ajouter une 5e valeur à
  Above / Below / Left / Right. Quand elle est choisie, le bloc réseau s'ouvre juste en dessous
  (code d'appairage, sans code, jouer sans Wi-Fi). On retire l'option de Input → Controller N.
  Avec une aide courte : « Configurez vos manettes comme vous voulez. » Voir B2 pour ce que ça change aux contrôles.
- [ ] **B2 — Qui pilote le GamePad en Stream Out** — à trancher avec Bérenger. Proposition : l'appareil
  qui reçoit devient la manette « Wii U GamePad » (joueur 1 si aucun contrôleur local n'est réglé en GamePad,
  sinon il partage ce GamePad : ses boutons et son tactile s'ajoutent à ceux de la console). Les contrôleurs
  locaux ne changent pas.
- [ ] **B3 — Menu du joueur qui reçoit** — swipe / bouton Retour sur l'appareil récepteur : quelques options
  (quitter, renvoyer une image clé, plein écran / garder les proportions, boutons à l'écran, gyro…). Liste à valider.
- [ ] **B4 — Boutons à l'écran et gyro sur l'appareil récepteur** (pour un téléphone sans manette).

## 🕹️ Manettes
- [ ] **B5 — Gyro et accéléromètre activés pour toutes les manettes connectées**, pas seulement le Wii U GamePad.
- [ ] **B6 — Vibrations activées pour toutes les manettes connectées.**
- [ ] **B7 — Refaire l'écran des manettes sur le modèle d'Eden-gcc** (gros chantier, après B1–B6).

## 📚 Liste des jeux
- [ ] **B8 — Un seul GamePad à recevoir**, plus quatre : une seule personne par manette et par app.
- [ ] **B9 — Barre de recherche plus étroite**, l'icône GamePad sur la même ligne.
- [ ] **B10 — Titres des jeux centrés.**
- [ ] **B11 — Bouton « options d'affichage »** dans la barre : avec / sans titres. C'est là qu'iront
  ensuite le carrousel et le nombre de colonnes (voir IDEES).

## 🌍 Plus tard
- [ ] **B12 — Traductions français et espagnol.**
