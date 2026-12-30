#!/bin/bash
# Essai de sécurité (guide, étape 9) : fait taire tout ce qui parle à la base du robot pendant une
# marche, pour voir si elle coupe d'elle-même le moteur et la chauffe.
#
#   bash outils/essai_chauffe.sh
#
# Arrêter seulement le pilote ne prouverait rien : Android le relance et il renvoie des ordres d'arrêt.
# Ici, le pilote est d'abord figé (il ne peut plus rien envoyer), puis Android est arrêté en entier :
# plus rien ne peut le relancer. Rien n'est modifié sur le robot : pour revenir à la normale, on
# l'éteint à l'interrupteur, on attend 10 secondes et on le rallume.
#
# Reste devant le robot, la main près de l'interrupteur. C'est lui l'arrêt sûr, jamais ce script.
set -u
. "$(dirname "$0")/commun.sh"
connecter
exiger_root

PID=$($A shell "su -c 'pidof app.toque.pilote'" 2>/dev/null | tr -d '\r')
case "$PID" in ''|*[!0-9]*) echo "Le pilote moteur ne tourne pas : l'essai n'a pas eu lieu."; exit 1 ;; esac

echo "Le programme doit être EN MARCHE sur le robot, couvercle fermé, et toi devant, près de l'interrupteur."
echo "L'écran du robot va s'éteindre ou se figer : c'est voulu."
read -r -p "Tape COUPER pour lancer l'essai : " REP
[ "$REP" = COUPER ] || { echo "Annulé : rien n'a été envoyé."; exit 1; }

$A shell "su -c 'kill -STOP $PID && stop'" >/dev/null 2>&1 &
DEBUT=$(date +%H:%M:%S)
echo "Ordre envoyé à $DEBUT. Regarde le moteur : il doit s'arrêter en 4 secondes environ."
echo "S'il tourne encore après 10 secondes, éteins le robot à l'interrupteur."
sleep 5
# Android arrêté, le Wi-Fi peut tomber aussi : pas de réponse n'est pas une preuve.
ETAT=$(timeout 5 $A shell "su -c 'pidof app.toque.pilote system_server; echo fin'" 2>/dev/null | tr -d '\r')
case "$ETAT" in
  fin) echo "Vérifié : ni le pilote ni Android ne tournent. L'essai est valable." ;;
  *fin*) echo "ATTENTION : Android ou le pilote tourne encore. L'essai ne compte pas : éteins le robot à l'interrupteur."; exit 1 ;;
  *) echo "Le robot ne répond plus par le Wi-Fi. L'essai ne compte que si son écran est éteint ou figé." ;;
esac
echo "Mesure maintenant, couvercle fermé, pendant 3 minutes au plus (guide, étape 9)."
echo "Ensuite : éteins à l'interrupteur, attends 10 secondes, rallume. Si CookLog propose de reprendre, refuse."
