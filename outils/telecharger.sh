#!/bin/bash
# Télécharge la dernière version publiée de CookLog (page « Releases » du projet) :
# les APK vont dans apk/, l'animation de démarrage dans modules/.
#
#   bash outils/telecharger.sh        → version publique
#   bash outils/telecharger.sh beta   → dernière bêta de test (branche beta), dans apk/beta/
#   bash outils/telecharger.sh camybrith → Camybrith Cooking 1.6.0 d'origine, dans apk/camybrith/
#
# La bêta est publiée en préversion : l'appli et la version publique de ce script ne la voient pas.
set -eu
RACINE=$(cd "$(dirname "$0")/.." && pwd)
DEPOT=${DEPOT:-SuperNon0/CookLog}
CANAL=${1:-publique}
command -v curl >/dev/null || { echo "La commande curl manque (sous Ubuntu : sudo apt install curl)."; exit 1; }
case "$CANAL" in
  publique|stable)
    URL="https://api.github.com/repos/$DEPOT/releases/latest"
    DAPK="$RACINE/apk"; SUITE="bash outils/installer.sh" ;;
  beta|bêta)
    URL="https://api.github.com/repos/$DEPOT/releases/tags/latest-beta"
    DAPK="$RACINE/apk/beta"; SUITE="docs/SIGNATURE.md (seules les applis signées avec ta clé s'installent)" ;;
  camybrith)
    # Version fixée : c'est celle dont CookLog est parti, pas la dernière de Camybrith.
    DEPOT=Tidusneo/camybrith-cooking
    URL="https://api.github.com/repos/$DEPOT/releases/tags/v1.6.0"
    DAPK="$RACINE/apk/camybrith"; SUITE="bash outils/installer.sh camybrith" ;;
  *) echo "Usage : bash $0 [beta|camybrith]"; exit 1 ;;
esac
mkdir -p "$DAPK" "$RACINE/modules"
if ! JSON=$(curl -fsSL "$URL" 2>/dev/null); then
  [ "$DAPK" != "$RACINE/apk/beta" ] && echo "Aucune version publiée sur $DEPOT (ou page des versions injoignable)." || echo "Aucune bêta publiée pour l'instant sur $DEPOT (ou page des versions injoignable)."
  exit 1
fi
TITRE=$(printf '%s' "$JSON" | grep -o '"name": *"[^"]*"' | head -1 | sed 's/.*"\([^"]*\)"$/\1/')
if [ "$DAPK" != "$RACINE/apk/beta" ]; then
  TAG=$(printf '%s' "$JSON" | grep -o '"tag_name": *"[^"]*"' | head -1 | sed 's/.*"\([^"]*\)"$/\1/')
  echo "Version publiée de $DEPOT : $TAG"
else
  # La bêta est reconstruite à chaque push sous les mêmes noms de fichiers : on repart à zéro.
  rm -f "$DAPK"/*.apk "$DAPK"/*.part
  echo "Bêta : $TITRE"
fi
n=0
for url in $(printf '%s' "$JSON" | grep -o '"browser_download_url": *"[^"]*"' | sed 's/.*"\(https[^"]*\)"$/\1/'); do
  f=$(basename "$url")
  case "$f" in
    *.apk) dest="$DAPK/$f" ;;
    *.zip) [ "$DAPK" = "$RACINE/apk" ] || continue; dest="$RACINE/modules/$f" ;;
    # La liste change à chaque version : toujours reprise. installer.sh n'installe que ses fichiers.
    SHA256SUMS) dest="$DAPK/$f"; rm -f "$dest" ;;
    *) continue ;;
  esac
  if [ -s "$dest" ]; then echo "  déjà là : $f"; continue; fi
  curl -fsSL -o "$dest.part" "$url" && mv "$dest.part" "$dest" && echo "  téléchargé : $f" && n=$((n + 1))
done
[ "$DAPK" != "$RACINE/apk/beta" ] || printf '%s\n' "$TITRE" > "$DAPK/VERSION.txt"
if [ "$CANAL" = camybrith ]; then
  (cd "$DAPK" && sha256sum -c --quiet "$RACINE/outils/camybrith-1.6.0.sha256") \
    || { echo "Un fichier de Camybrith n'est pas celui attendu : vide apk/camybrith/ et recommence. N'installe rien."; exit 1; }
  echo "Fichiers de Camybrith 1.6.0 vérifiés."
fi
echo "$n fichier(s) téléchargé(s). Étape suivante : $SUITE"
