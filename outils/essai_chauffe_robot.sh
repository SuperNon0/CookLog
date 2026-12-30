#!/system/bin/sh
# Partie de l'essai de sécurité qui tourne SUR le robot, en root (envoyée par outils/essai_chauffe.sh).
#   couper  : fige le pilote, le dit, puis lance « suivre » détaché de l'ordinateur
#   suivre  : arrête Android et note chaque seconde ce qui tourne encore, 10 minutes au plus
D=${DOSSIER_ESSAI:-/data/local/tmp}
T=$D/cooklog_essai.txt
etat() { while read -r k v r; do [ "$k" = State: ] && { echo "$v"; return; }; done < "/proc/$1/status" 2>/dev/null; echo mort; }
note() { read -r u r < /proc/uptime; echo "$u $*" >> "$T"; sync; }

case "$1" in
couper)
  rm -f "$T"
  P=$(pidof app.toque.pilote)
  case "$P" in ''|*[!0-9]*) echo "REFUS pilote introuvable"; exit 1 ;; esac
  kill -STOP "$P" || { echo "REFUS impossible de figer"; exit 1; }
  # Un processus figé peut mettre un instant à changer d'état.
  for i in 1 2 3 4 5; do [ "$(etat "$P")" = T ] && break; sleep 0.1; done
  if [ "$(etat "$P")" != T ]; then kill -CONT "$P"; echo "REFUS le pilote n'est pas figé"; exit 1; fi
  note "FIGE $P"
  setsid sh "$0" suivre "$P" </dev/null >/dev/null 2>&1 &
  echo "FIGE $P"
  ;;
suivre)
  stop
  C=$?
  # L'interface ne parle pas à la base, mais on ferme ce qui en resterait : Android arrêté, rien ne la relance.
  for q in $(pidof app.toque); do kill -9 "$q"; done
  note "STOP code $C"
  n=0
  while [ $n -lt 600 ]; do
    V=
    for nom in app.toque.pilote app.toque com.tecpal.device.mc30 system_server; do
      for q in $(pidof $nom); do e=$(etat "$q"); [ "$e" = mort ] || V="$V $nom:$e"; done
    done
    note "VIVANTS$V"
    n=$((n + 1)); sleep 1
  done
  ;;
esac
