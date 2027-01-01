#!/bin/bash
# Signe les applis dans GitHub Actions (.github/workflows/release.yml), avec outils/signer.sh.
#   bash outils/signer_github.sh dist 1.9.0
# dist/ contient pilote.apk, rapide.apk et prudente.apk ; le résultat va dans apk/, avec SHA256SUMS.
# La clé (en base64) et son mot de passe viennent des secrets COOKLOG_CLE_P12 et COOKLOG_CLE_MDP.
# Le moindre doute arrête tout : secret absent, autre clé que outils/empreinte_cle.txt, clé publique.
set -euo pipefail
set +x
DIST=$(realpath "$1"); VERSION=$2
cd "$(dirname "$0")/.."
stop() { echo "ARRÊT, rien n'est publié : $1"; exit 1; }
[[ "$VERSION" =~ ^[0-9.]+$ ]] || stop "numéro de version refusé."
P12=${COOKLOG_CLE_P12:-}; MDP=${COOKLOG_CLE_MDP:-}
unset COOKLOG_CLE_P12 COOKLOG_CLE_MDP
[ -n "$P12" ] || stop "le secret COOKLOG_CLE_P12 manque (outils/cle_github.sh le met en place)."
[ -n "$MDP" ] || stop "le secret COOKLOG_CLE_MDP manque (outils/cle_github.sh le met en place)."
ATTENDUE=$(tr -d '[:space:]' < outils/empreinte_cle.txt)
[[ "$ATTENDUE" =~ ^[0-9a-f]{64}$ ]] || stop "empreinte attendue illisible."
[ "$ATTENDUE" != "$(sha256sum outils/cle_publique.cer | cut -d' ' -f1)" ] || stop "l'empreinte attendue est celle de la clé publique."
for f in pilote rapide prudente; do [ -s "$DIST/$f.apk" ] || stop "il manque $f.apk."; done

umask 077
SECRET=$(mktemp -d "${RUNNER_TEMP:-/tmp}/cle.XXXXXX"); trap 'rm -rf "$SECRET"' EXIT
printf '%s' "$P12" | base64 -d > "$SECRET/cle.p12" 2>/dev/null || stop "le secret COOKLOG_CLE_P12 est illisible."
unset P12
rm -rf apk; mkdir -p pilote/build/outputs/apk/release app/build/outputs/apk/release
cp "$DIST/pilote.apk" pilote/build/outputs/apk/release/pilote-release.apk
for v in rapide prudente; do
  cp "$DIST/$v.apk" app/build/outputs/apk/release/app-release.apk
  printf '%s\n' "$MDP" | bash outils/signer.sh "$SECRET/cle.p12" || stop "signature impossible."
done
unset MDP
rm -rf "$SECRET"

# Contrôle final, sur les fichiers qui seront publiés.
OUTILS="$ANDROID_HOME/build-tools/34.0.0"
[ "$(wc -l < apk/SHA256SUMS)" = 3 ] && [ "$(ls apk/*.apk | wc -l)" = 3 ] || stop "il faut trois applis signées."
(cd apk && sha256sum -c --quiet SHA256SUMS) || stop "un fichier a changé après la signature."
for n in rapide prudente; do [ -s "apk/CookLog-$VERSION-$n.apk" ] || stop "il manque CookLog-$VERSION-$n.apk."; done
for f in apk/*.apk; do
  E=$("$OUTILS/apksigner" verify --print-certs "$f" | sed -n 's/.*certificate SHA-256 digest: //p')
  [ "$E" = "$ATTENDUE" ] || stop "$(basename "$f") n'est pas signé avec la clé de CookLog."
done
chmod 644 apk/*
echo "Les trois applis portent la clé de CookLog."
