#!/bin/bash
# Signe l'interface et le pilote de CookLog avec la clé privée de Noë, puis les contrôle.
# À lancer dans Ubuntu (WSL), depuis le dossier du projet CookLog, après la compilation :
#   bash outils/signer.sh ~/cle-cooklog/cooklog.p12
# Résultat dans apk/, prêt pour « bash outils/installer.sh ». Le mot de passe est demandé, jamais affiché ni gardé.
set -euo pipefail
CLE=${1:?Usage : bash outils/signer.sh chemin/vers/cooklog.p12}
SDK=${ANDROID_HOME:-$HOME/android-sdk}
OUTILS="$SDK/build-tools/34.0.0"
# Empreinte de la clé publique de Camybrith : une appli qui la porte ne doit jamais aller sur le robot.
PUBLIQUE=$(keytool -list -v -keystore app/signature/toque.p12 -storetype PKCS12 -storepass toque-public 2>/dev/null | grep -m1 'SHA256:' | sed 's/.*SHA256: *//; s/://g' | tr 'A-F' 'a-f')
[ -n "$PUBLIQUE" ] || { echo "Clé publique d'origine introuvable : lance ce script depuis le dossier de CookLog."; exit 1; }
case "$(realpath "$CLE")" in "$(realpath .)"/*) echo "La clé est dans le dossier du projet : déplace-la ailleurs d'abord."; exit 1 ;; esac
P=pilote/build/outputs/apk/release/pilote-release.apk
I=app/build/outputs/apk/release/app-release.apk
for f in "$P" "$I"; do [ -s "$f" ] || { echo "Il manque $f : compile d'abord."; exit 1; }; done
read -rsp "Mot de passe de la clé : " COOKLOG_MDP; echo; export COOKLOG_MDP
mkdir -p apk
version() { "$OUTILS/aapt2" dump badging "$1" 2>/dev/null | sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p"; }
empreinte() { "$OUTILS/apksigner" verify --print-certs "$1" 2>/dev/null | sed -n 's/.*certificate SHA-256 digest: //p' | head -1; }
SP="apk/CookLog-pilote-$(version "$P").apk"
SI="apk/CookLog-$(version "$I").apk"
for paire in "$P|$SP" "$I|$SI"; do
  "$OUTILS/apksigner" sign --ks "$CLE" --ks-type PKCS12 --ks-pass env:COOKLOG_MDP --out "${paire#*|}" "${paire%|*}" 2>/dev/null \
    || { rm -f "$SP" "$SI"; echo "ÉCHEC : signature impossible. Vérifie le mot de passe et le fichier de la clé."; exit 1; }
  rm -f "${paire#*|}.idsig"
done
unset COOKLOG_MDP
A=$(empreinte "$SP"); B=$(empreinte "$SI")
if [ -z "$A" ] || [ "$A" != "$B" ] || [ "$A" = "$PUBLIQUE" ]; then rm -f "$SP" "$SI"; echo "ÉCHEC : signatures absentes, différentes ou publiques. Rien n'est gardé."; exit 1; fi
echo "OK : interface et pilote signés avec la même clé privée."
echo "Empreinte de la clé (pas secrète, à noter) : $A"
(cd apk && sha256sum "${SP#apk/}" "${SI#apk/}" | tee SHA256SUMS)
