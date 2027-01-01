#!/bin/bash
# Met la clé de signature de CookLog dans les secrets du dépôt GitHub, une seule fois.
# À lancer sur la machine qui a la clé (Ubuntu) :
#   bash outils/cle_github.sh [~/cle-cooklog/cooklog.p12]
# Les secrets vont dans l'environnement « publication », que GitHub n'ouvre qu'à la branche main.
# La clé et le mot de passe ne sont jamais affichés. La connexion à GitHub est oubliée à la fin,
# mais l'autorisation reste ouverte chez GitHub tant qu'elle n'est pas révoquée (lien affiché à la fin).
set -euo pipefail
set +x
CLE=${1:-$HOME/cle-cooklog/cooklog.p12}
DEPOT=SuperNon0/CookLog
LIEU=publication
ATTENDUE=93b329925de6bdfd7318160aa01779939f91f4dcecc5e332edc3fa1a0939f966
stop() { echo; echo "ARRÊT : $1"; exit 1; }
[ -s "$CLE" ] || stop "clé introuvable : $CLE"
command -v keytool >/dev/null || stop "la commande keytool manque."

# 1. La bonne clé, le bon mot de passe : vérifiés ici, avant tout envoi.
read -rsp "Mot de passe de la clé (rien ne s'affiche) : " MDP; echo
[ -n "$MDP" ] || stop "mot de passe vide."
EMPREINTE=$(MDP="$MDP" keytool -exportcert -keystore "$CLE" -storetype PKCS12 -storepass:env MDP -alias cooklog 2>/dev/null | sha256sum | cut -d' ' -f1) \
  || stop "mot de passe refusé, ou clé illisible. Rien n'a été envoyé."
[ "$EMPREINTE" = "$ATTENDUE" ] || stop "ce n'est pas la clé de CookLog. Rien n'a été envoyé."
echo "OK : clé et mot de passe vérifiés."

# 2. Connexion à GitHub, gardée dans un dossier effacé à la fin.
if ! command -v gh >/dev/null; then
  echo "Installation de l'outil gh…"
  S=; [ "$(id -u)" = 0 ] || S=sudo
  { $S apt-get update -qq && $S apt-get install -y -qq gh; } >/dev/null || stop "installation de gh impossible."
fi
unset GH_TOKEN GITHUB_TOKEN
umask 077
GH_CONFIG_DIR=$(mktemp -d); export GH_CONFIG_DIR
trap 'rm -rf "$GH_CONFIG_DIR"' EXIT
echo
echo "Un code va s'afficher. Ouvre https://github.com/login/device sur ton PC ou ton téléphone,"
echo "connecte-toi, tape le code et accepte. La suite se fait toute seule ici."
echo
# GH_PROMPT_DISABLED : gh affiche le code et attend, sans poser d'autres questions (clé SSH, git).
GH_PROMPT_DISABLED=1 gh auth login --hostname github.com --git-protocol https --web --insecure-storage || stop "connexion à GitHub impossible."
[ "$(gh api "repos/$DEPOT" --jq .permissions.admin)" = true ] || stop "ce compte GitHub n'administre pas $DEPOT."

# 3. Environnement réservé à main, et validé par toi à chaque utilisation : contrôlé avant d'y mettre quoi que ce soit.
MOI=$(gh api user --jq .id)
[[ "$MOI" =~ ^[0-9]+$ ]] || stop "compte GitHub illisible."
echo '{"reviewers":[{"type":"User","id":'"$MOI"'}],"prevent_self_review":false,"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true}}' |
  gh api -X PUT "repos/$DEPOT/environments/$LIEU" --input - >/dev/null || stop "environnement impossible à créer."
REGLES="repos/$DEPOT/environments/$LIEU/deployment-branch-policies"
branches() { gh api "$REGLES" --jq '[.branch_policies[].name] | join(",")'; }
[ "$(branches)" = main ] || gh api -X POST "$REGLES" -f name=main -f type=branch >/dev/null || stop "règle de branche impossible à créer."
[ "$(branches)" = main ] || stop "l'environnement $LIEU n'est pas réservé à main. Aucun secret n'a été envoyé."

VALIDEURS=$(gh api "repos/$DEPOT/environments/$LIEU" --jq '[.protection_rules[] | select(.type == "required_reviewers") | .reviewers[].reviewer.id] | join(",")')
[ "$VALIDEURS" = "$MOI" ] || stop "ta validation n'est pas exigée dans l'environnement $LIEU. Aucun secret n'a été envoyé."

# 4. Les deux secrets, chiffrés par gh avant l'envoi.
base64 -w0 "$CLE" | gh secret set COOKLOG_CLE_P12 --repo "$DEPOT" --env "$LIEU" || stop "envoi de la clé impossible."
printf '%s' "$MDP" | gh secret set COOKLOG_CLE_MDP --repo "$DEPOT" --env "$LIEU" || stop "envoi du mot de passe impossible."
unset MDP
NOMS=$(gh secret list --repo "$DEPOT" --env "$LIEU" | cut -f1 | sort | paste -sd,)
[ "$NOMS" = COOKLOG_CLE_MDP,COOKLOG_CLE_P12 ] || stop "secrets inattendus dans $LIEU : $NOMS"
gh auth logout --hostname github.com >/dev/null 2>&1 || true
echo
echo "C'EST FAIT : les deux secrets sont chez GitHub, réservés à la branche main et à ta validation."
echo
echo "DERNIÈRE ÉTAPE, OBLIGATOIRE : retire l'autorisation que tu viens de donner."
echo "https://github.com/settings/applications, « GitHub CLI », Revoke."
