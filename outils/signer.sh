#!/bin/bash
# Signe l'interface et le pilote de CookLog avec ta clé privée, puis les contrôle.
# À lancer dans Ubuntu (WSL), depuis le dossier du projet CookLog, après la compilation (docs/SIGNATURE.md) :
#   bash outils/signer.sh ~/cle-cooklog/cooklog.p12
# Résultat dans apk/, avec SHA256SUMS : installer.sh n'installe que les fichiers de cette liste.
# Le mot de passe est demandé, jamais affiché ni gardé. En cas d'échec, les fichiers déjà signés restent.
set -euo pipefail
CLE=${1:?Usage : bash outils/signer.sh chemin/vers/cooklog.p12}
cd "$(dirname "$0")/.."
OUTILS="${ANDROID_HOME:-$HOME/android-sdk}/build-tools/34.0.0"
for x in apksigner aapt2; do
  [ -x "$OUTILS/$x" ] || { echo "Je ne trouve pas $OUTILS/$x. Installe les outils (docs/SIGNATURE.md, étape 1) ou corrige ANDROID_HOME."; exit 1; }
done
command -v keytool >/dev/null || { echo "La commande keytool manque : sudo apt install openjdk-17-jdk-headless"; exit 1; }
[ -s "$CLE" ] || { echo "Clé introuvable : $CLE"; exit 1; }
case "$(realpath "$CLE")" in "$(realpath .)"/*) echo "La clé est dans le dossier du projet : déplace-la ailleurs d'abord."; exit 1 ;; esac
# Empreinte de la clé publique de Camybrith : une appli qui la porte ne doit jamais aller sur le robot.
PUBLIQUE=$(sha256sum outils/cle_publique.cer | cut -d' ' -f1)
P=pilote/build/outputs/apk/release/pilote-release.apk
I=app/build/outputs/apk/release/app-release.apk
for f in "$P" "$I"; do [ -s "$f" ] || { echo "Il manque $f : compile d'abord."; exit 1; }; done
version() { "$OUTILS/aapt2" dump badging "$1" 2>/dev/null | sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p"; }
empreinte() { "$OUTILS/apksigner" verify --print-certs "$1" 2>/dev/null | sed -n 's/.*certificate SHA-256 digest: //p' | head -1; }
VP=$(version "$P"); VI=$(version "$I")
[ -n "$VP" ] && [ -n "$VI" ] || { echo "Numéro de version illisible : compile de nouveau."; exit 1; }
NP="CookLog-pilote-$VP.apk"; NI="CookLog-$VI.apk"

read -rsp "Mot de passe de la clé : " COOKLOG_MDP; echo; export COOKLOG_MDP
mkdir -p apk
TMP=$(mktemp -d apk/.signature.XXXXXX); trap 'rm -rf "$TMP"' EXIT
for paire in "$P|$NP" "$I|$NI"; do
  "$OUTILS/apksigner" sign --ks "$CLE" --ks-type PKCS12 --ks-pass env:COOKLOG_MDP --v4-signing-enabled false --out "$TMP/${paire#*|}" "${paire%|*}" 2>/dev/null \
    || { echo "ÉCHEC : signature impossible. Vérifie le mot de passe et le fichier de la clé. Rien n'a changé dans apk/."; exit 1; }
done
unset COOKLOG_MDP
A=$(empreinte "$TMP/$NP") || A=; B=$(empreinte "$TMP/$NI") || B=
if [ -z "$A" ] || [ "$A" != "$B" ] || [ "$A" = "$PUBLIQUE" ]; then echo "ÉCHEC : signatures absentes, différentes ou publiques. Rien n'a changé dans apk/."; exit 1; fi
# La liste garde l'autre variante (rapide ou prudente) si c'est la même version et si elle est intacte.
BASE=${VI%-rapide}; BASE=${BASE%-prudente}
for v in rapide prudente; do
  f="CookLog-$BASE-$v.apk"
  [ "$f" != "$NI" ] && [ -s apk/SHA256SUMS ] && [ -s "apk/$f" ] || continue
  if (cd apk && grep -F "  $f" SHA256SUMS | sha256sum -c --quiet - >/dev/null 2>&1) && [ "$(empreinte "apk/$f")" = "$A" ]; then
    (cd apk && sha256sum "$f") >> "$TMP/SHA256SUMS"
  fi
done
(cd "$TMP" && sha256sum "$NP" "$NI") >> "$TMP/SHA256SUMS"
mv -f "$TMP/$NP" "$TMP/$NI" "$TMP/SHA256SUMS" apk/
echo "OK : interface et pilote signés avec la même clé privée."
echo "Empreinte de la clé (pas secrète, à noter) : $A"
cat apk/SHA256SUMS
