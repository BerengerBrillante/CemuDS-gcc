# CemuDS-gcc — idées en attente

> Tout ce dont on a parlé et qui n'est pas encore décidé. Le décidé est dans `BACKLOG.md`.

## Liste des jeux
- **Nombre de colonnes au choix**, comme sur Eden.
- Jaquettes : Cemu n'expose pas le code produit des jeux, donc pas de GameTDB pour l'instant ; à creuser
  (lecture du `meta.xml` du jeu ?).

## Stream
- **Cadrans** : découper l'image en 2 (vertical / horizontal) ou 4, un flux par cadran (étape 5 du cahier des charges).
- **Choix de l'image découpée** : TV ou GamePad.
- **La console émettrice garde un cadran** pour elle.
- **Résolution et débit** réglables, mesures de latence sur Thor, Odin, Retroid (étape 6).
- **Chiffrement** du flux vidéo (aujourd'hui : authentifié, pas chiffré).

## Interface générale
- **Balance Board et Dolphin Bar** : listés dans Réglages → Appareils émulés mais grisés ; Cemu Android ne les gère pas (Wiimotes réelles à étudier).
- **Refaire les écrans de manettes sur le modèle d'Eden-gcc** (son retour : « toute la partie sur les
  contrôleurs [est] très mal faite »).
- **Traductions français et espagnol** de toute l'app (General Settings → Language n'a que English).
