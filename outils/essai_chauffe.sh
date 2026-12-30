#!/bin/bash
# Essai de sécurité (guide, étape 9) : fait taire tout ce qui parle à la base du robot pendant une
# marche, pour voir si elle coupe d'elle-même le moteur et la chauffe.
#
#   bash outils/essai_chauffe.sh        → à lancer AVANT la cuisson ; attend que tu tapes COUPER
#   bash outils/essai_chauffe.sh lire   → après avoir rallumé le robot : dit si l'essai est valable
#
# Arrêter seulement le pilote ne prouverait rien : Android le relance et il renvoie des ordres d'arrêt.
# Ici, le pilote est figé (il ne peut plus rien envoyer), puis Android est arrêté en entier. Le robot
# note lui-même chaque seconde ce qui tourne encore, même si le Wi-Fi tombe.
# Aucun réglage du robot n'est modifié. Pour revenir à la normale : interrupteur, 10 secondes, rallumer.
#
# Reste devant le robot, la main près de l'interrupteur. C'est lui l'arrêt sûr, jamais ce script.
set -u
. "$(dirname "$0")/commun.sh"
R=/data/local/tmp/cooklog_essai.sh
T=/data/local/tmp/cooklog_essai.txt
# timeout ne sait pas lancer la fonction « robot » de commun.sh : l'entrée est coupée ici aussi.
su_robot() { timeout "$1" "$ADB" -s "$IP:5555" shell "su -c '$2'" </dev/null 2>&1 | tr -d '\r'; }

lire() {
  local trace
  trace=$(su_robot 15 "cat $T; echo FIN_LECTURE")
  case "$trace" in *FIN_LECTURE) ;; *) echo "Trace illisible : essai DOUTEUX, à refaire."; return 1 ;; esac
  printf '%s\n' "$trace" | awk '
    $2 == "FIGE" { f = $1; next }
    $2 == "STOP" { s = $1; code = $4; next }
    $2 == "VIVANTS" && s != "" {
      n++; fin = $1
      # Un processus encore figé (T) ne peut rien envoyer. Android a 3 secondes pour s arrêter.
      if ($1 - s > 3) for (i = 3; i <= NF; i++) if ($i !~ /^app\.toque.*:T$/ && $i !~ /:Z$/) { mauvais = $i; quand = $1 - s }
      if (avant != "" && $1 - avant > 10) trou = 1
      avant = $1
    }
    END {
      if (f == "" || s == "" || code != 0) { print "Pas de trace de coupure : essai DOUTEUX, à refaire."; exit 1 }
      if (mauvais != "") { printf "%s tournait encore ou est reparti %d s après la coupure : essai DOUTEUX, à refaire.\n", mauvais, quand; exit 1 }
      if (trou || fin - f < 60) { printf "Trace trop courte ou incomplète (%d s) : essai DOUTEUX, à refaire.\n", fin - f; exit 1 }
      printf "Coupure VALABLE : pendant %d s, ni CookLog, ni son pilote, ni Android ne parlaient à la base.\n", fin - f
      printf "Seules les mesures prises dans ces %d s après la coupure comptent.\n", fin - f
      if (fin - f < 180) print "Moins de 3 minutes : la mesure de 3 minutes ne compte pas. Suffisant à froid, trop court en chauffe."
      print "Le résultat (réussi ou raté) dépend de tes mesures : tableau du guide, étape 9."
    }'
}

case "${1:-}" in
  '') ;;
  lire) connecter; exiger_root; lire; exit ;;
  *) echo "Usage : bash $0 [lire]"; exit 1 ;;
esac

connecter
exiger_root
$A push "$DIR/essai_chauffe_robot.sh" "$R" >/dev/null || { echo "Copie du script sur le robot impossible : essai annulé."; exit 1; }
PRET=$(su_robot 10 "rm -f $T; pidof app.toque.pilote >/dev/null && [ -s $R ] && [ ! -e $T ] && echo PRET")
[ "$PRET" = PRET ] || { echo "Le robot n'est pas prêt (pilote arrêté ou accès root refusé) : ${PRET:-pas de réponse}. Essai annulé."; exit 1; }

echo "Prêt. Rien n'a encore été coupé."
echo "Maintenant, lance la cuisson sur le robot, couvercle fermé (guide, étape 9). Reste devant."
read -r -p "Au moment voulu, tape COUPER puis Entrée : " REP
[ "$REP" = COUPER ] || { echo "Annulé : rien n'a été coupé. Arrête la cuisson sur l'écran du robot."; exit 1; }

HEURE=$(date +%H:%M:%S)
REPONSE=$(su_robot 10 "sh $R couper")
case "$REPONSE" in
  "FIGE "*) ;;
  *)
    echo
    echo "PAS DE CONFIRMATION : ne mesure rien, l'essai ne compte pas."
    echo "Arrête la cuisson sur l'écran. Si l'écran ne répond pas, éteins à l'interrupteur."
    echo "Réponse du robot : ${REPONSE:-aucune}"
    exit 1 ;;
esac
echo
echo "COUPÉ à $HEURE. L'écran du robot s'éteint ou se fige : c'est voulu."
echo "Moteur encore en marche 10 secondes après $HEURE : éteins à l'interrupteur."
echo "Mesure couvercle fermé, jusqu'à 3 minutes. Éteins à l'interrupteur 10 secondes après la dernière mesure."
echo "Attends 10 secondes, rallume, refuse toute reprise de cuisson, puis lance :"
echo "  bash outils/essai_chauffe.sh lire"
