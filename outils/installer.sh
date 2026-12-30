#!/bin/bash
# Installe (ou met à jour) CookLog sur le robot : le pilote moteur puis l'interface.
#
#   bash outils/installer.sh              → version rapide (conseillée)
#   bash outils/installer.sh prudente     → version prudente, à utiliser si la rapide fait des bêtises
#   bash outils/installer.sh beta         → dernière bêta de test (ajouter prudente si besoin)
#   bash outils/installer.sh camybrith    → Camybrith Cooking d'origine, pour les premiers essais du robot
#
# Les APK sont pris dans le dossier apk/ à côté de ce dossier outils (téléchargés depuis la page
# « Releases » du projet, ou signés par outils/signer.sh) : CookLog-pilote-*.apk et CookLog-*-rapide.apk ou
# *-prudente.apk. Les versions publiées gardent pour l'instant le nom Camybrith-*, accepté aussi.
# Camybrith d'origine est pris dans apk/camybrith/ (bash outils/telecharger.sh camybrith).
# La bêta est prise dans apk/beta/ (bash outils/telecharger.sh beta).
# À lancer robot à l'arrêt, sans cuisson en cours.
set -u
. "$(dirname "$0")/commun.sh"
MODE=rapide
NOM=CookLog
D="$RACINE/apk"
TELE="bash outils/telecharger.sh"
for a in "$@"; do
  case "$a" in
    rapide|prudente) MODE=$a ;;
    beta|bêta) D="$RACINE/apk/beta"; TELE="bash outils/telecharger.sh beta" ;;
    camybrith) D="$RACINE/apk/camybrith"; TELE="bash outils/telecharger.sh camybrith"; NOM="Camybrith Cooking" ;;
    *) echo "Usage : bash $0 [rapide|prudente] [beta|camybrith]"; exit 1 ;;
  esac
done
[ "$D" != "$RACINE/apk/beta" ] || echo "Installation de la bêta : $(cat "$D/VERSION.txt" 2>/dev/null || echo 'version inconnue')"

PILOTE=$(ls -t "$D"/CookLog-pilote-*.apk "$D"/Camybrith-pilote-*.apk 2>/dev/null | head -1)
APP=$(ls -t "$D"/CookLog-*-"$MODE".apk "$D"/Camybrith-*-"$MODE".apk 2>/dev/null | head -1)
[ -n "$PILOTE" ] || { echo "Il manque le pilote (CookLog-pilote-….apk) dans le dossier ${D#"$RACINE"/}/ : lance d'abord $TELE."; exit 1; }
[ -n "$APP" ] || { echo "Il manque l'interface (CookLog-…-$MODE.apk) dans le dossier ${D#"$RACINE"/}/ : lance d'abord $TELE."; exit 1; }

# Fichiers signés sur cet ordinateur (outils/signer.sh) : on vérifie qu'ils n'ont pas changé depuis.
if [ -s "$D/SHA256SUMS" ]; then
  (cd "$D" && sha256sum -c --quiet SHA256SUMS) || { echo "Un fichier a changé depuis sa signature : relance outils/signer.sh. Rien n'a été installé."; exit 1; }
fi

connecter
exiger_root

# Magisk 31 n'affiche plus de fenêtre de demande : le root s'accorde d'avance, ici pour le pilote
# (port série de la carte moteur) et pour l'interface (couper l'appli Lidl du moteur, commandes Android).
accorder_root() {
  local pkg=$1 nom=$2 uid
  uid=$($A shell dumpsys package "$pkg" | tr -d '\r' | grep -o 'userId=[0-9]*' | head -1 | cut -d= -f2)
  [ -n "$uid" ] || return 1
  $A shell "su -c \"magisk --sqlite 'REPLACE INTO policies (uid,policy,until,logging,notification) VALUES($uid,2,0,1,0)'\"" >/dev/null 2>&1
  if $A shell "su -c \"magisk --sqlite 'SELECT policy FROM policies WHERE uid=$uid'\"" 2>/dev/null | tr -d '\r' | grep -q "policy=2"; then
    echo "     Root accordé à « $nom »."
  else
    echo "     Pas pu accorder le root d'ici. Dans Magisk, onglet Superutilisateur : active « $nom »."
  fi
}

echo "1/5  Pilote moteur : $(basename "$PILOTE")…"
OUT=$($A install -r "$PILOTE" 2>&1 | tail -1)
echo "     $OUT"
case "$OUT" in
  *Success*) ;;
  *UPDATE_INCOMPATIBLE*|*INCONSISTENT_CERTIFICATES*)
    echo "     L'appli déjà installée a une autre signature (par exemple Camybrith). Dans cette appli, fais d'abord Réglages, Machine, « Revenir à l'appli d'origine »,"
    echo "     puis désinstalle les deux (ses réglages seront perdus) :"
    echo "     $ADB -s $IP:5555 uninstall app.toque"
    echo "     $ADB -s $IP:5555 uninstall app.toque.pilote"
    exit 1 ;;
  *) echo "     Le pilote ne s'est pas installé : rien d'autre n'a été fait."; exit 1 ;;
esac
UID_P=$($A shell dumpsys package app.toque.pilote | tr -d '\r' | grep -o 'userId=[0-9]*' | head -1 | cut -d= -f2)
[ -n "$UID_P" ] || { echo "Le pilote ne s'est pas installé : rien d'autre n'a été fait."; exit 1; }
accorder_root app.toque.pilote "$NOM : pilote moteur"

echo "2/5  Interface : $(basename "$APP")…"
OUT=$($A install -r "$APP" 2>&1 | tail -1)
echo "     $OUT"
case "$OUT" in
  *VERSION_DOWNGRADE*)
    echo "     La version installée est plus récente (par exemple la prudente). Pour revenir à la rapide :"
    echo "     $ADB -s $IP:5555 uninstall app.toque   puis relance ce script (favoris et réglages seront perdus)."
    exit 1 ;;
  *Success*) ;;
  *) echo "     L'installation a échoué."; exit 1 ;;
esac

echo "3/5  Accès root de l'interface…"
accorder_root app.toque "$NOM"

$A shell cmd appops set app.toque.pilote START_FOREGROUND allow >/dev/null 2>&1 || true
$A shell cmd appops set app.toque.pilote RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
$A shell cmd appops set app.toque START_FOREGROUND allow >/dev/null 2>&1 || true
$A shell cmd appops set app.toque RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true

$A shell am force-stop app.toque
SDK=$($A shell getprop ro.build.version.sdk | tr -d '\r')
if [ "$MODE" = rapide ] && [ "${SDK:-0}" -lt 24 ] 2>/dev/null; then
  # Android 6 (Monsieur Cuisine Connect) compile déjà toute l'appli à l'installation.
  echo "4/5  Android ${SDK} : l'appli est déjà compilée à l'installation."
elif [ "$MODE" = rapide ]; then
  # Sur ce robot, la compilation « au fil de l'eau » d'Android (JIT) fait planter l'interface :
  # on la fait compiler entièrement avant la première ouverture.
  echo "4/5  Compilation de l'interface par Android (une à deux minutes, n'ouvre pas l'appli avant)…"
  $A shell cmd package compile -m speed -f app.toque | tr -d '\r' | tail -1 | sed 's/^/     /'
  $A shell am force-stop app.toque
else
  echo "4/5  Version prudente : pas de compilation."
fi

echo "5/5  Ouverture…"
$A shell am start -n app.toque/.ui.MainActivity >/dev/null
echo "     Interface : $($A shell dumpsys package app.toque | tr -d '\r' | grep -m1 -o 'versionName=.*')"
echo "     Pilote    : $($A shell dumpsys package app.toque.pilote | tr -d '\r' | grep -m1 -o 'versionName=.*')"
echo "C'est fini. Fais maintenant le premier essai décrit dans le guide (étape 9)."
