# CemuDS-gcc — façon de travailler

Les règles de fond sont celles de GCC : `R:\Android\gcc-build\docs\WAYS_OF_WORKING.md`.
Ce fichier ne garde que ce qui est propre à CemuDS-gcc.

## Les fichiers de suivi
| Fichier | Contenu | Règle |
|---|---|---|
| `IDEES.md` | Idées dont on a parlé, pas encore décidées | On n'efface pas, on déplace vers le backlog quand c'est décidé |
| `BACKLOG.md` | Ce qui est décidé et reste à faire, bugs compris | Ce qui est fait ET validé par Bérenger en sort |
| `TESTS_EN_ATTENTE.md` | Ce qui est fait mais pas encore essayé sur console | Sort quand Bérenger a testé (✓ → retiré, ✗ → retour au backlog) |
| `DECISIONS.md` | Ce que Bérenger a tranché, avec sa phrase | On ne revient pas dessus sans lui |
| `GCC_GAMEPAD_STREAM.md` | Protocole réseau du stream | Mis à jour à chaque changement de protocole |

## Cycle d'une version
1. On prend une entrée du backlog. Si elle touche l'interface, on décrit l'écran avant de coder.
2. On code, `compileDebugKotlin`, puis `assembleDebug` (recette : mémoire « CemuDS-gcc : construire l'APK »).
3. Installation sur Thor, Odin 2 et Retroid Pocket 5 (`adb install -r`).
4. L'entrée passe dans `TESTS_EN_ATTENTE.md` avec ce qu'il faut essayer.
5. Commit sur `android-port` (un sujet par commit, ligne Co-Authored-By Claude), push quand Bérenger le dit.

## Règles propres au fork
- **Simple d'abord.** Une option réseau ne doit pas demander de comprendre le réseau. (Son retour du 21/12 :
  « c'est un peu le bazar cette option ! C'est compliqué pour pas grand chose. »)
- **On ne casse pas Cemu en amont** : tout ce qui pourrait remonter vers CemuDS reste propre et sans GCC
  obligatoire. Une PR vers l'origine dit que le code a été écrit avec l'aide de Claude.
- **Aucun flux sans appairage**, sauf le mode sans code choisi exprès.
- **Noms des manettes** : si l'utilisateur a renommé quelque chose, on ne touche pas à son nom.
- Licence MPL-2.0 : en-tête MPL sur chaque nouveau fichier.
