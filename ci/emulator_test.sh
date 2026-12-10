#!/usr/bin/env bash
# Test de démarrage de Swift Launcher sur un émulateur Android 13 réglé en 1024x600 (comme l'autoradio).
# Écrit out/verdict.txt : "ok" ou "fail". Sans fichier, le test lui-même n'a pas pu tourner.
set -u

PKG=lu.swift.launcher
ROOT="${GITHUB_WORKSPACE:-$(pwd)}"
APK="$ROOT/apk/swift-launcher.apk"
OUT="$ROOT/out"
mkdir -p "$OUT"
: > "$OUT/summary.txt"

note()    { echo "$*" | tee -a "$OUT/summary.txt"; }
verdict() { echo "$1" > "$OUT/verdict.txt"; }
shot()    { adb exec-out screencap -p > "$OUT/$1.png"; }
top()     { adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -2; }
alive()   { [ -n "$(adb shell pidof "$PKG" | tr -d '\r')" ]; }

crashed() {
  adb logcat -d > "$OUT/logcat.txt" 2>&1
  adb logcat -d -b crash > "$OUT/crash-buffer.txt" 2>&1
  grep -q "Process: $PKG" "$OUT/crash-buffer.txt" "$OUT/logcat.txt"
}

crash_excerpt() {
  grep -h -A22 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -B3 -A20 "Process: $PKG" | head -40
}

fail() {
  note "ÉCHEC : $1"
  if crashed; then crash_excerpt | tee -a "$OUT/summary.txt"; fi
  verdict fail
  exit 0
}

# ------------------------------------------------------------------ Démarrage de l'émulateur
adb wait-for-device
for _ in $(seq 1 80); do
  [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break
  sleep 3
done
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
adb shell wm size 1024x600
adb shell wm density 160
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb logcat -c
sleep 3

# ------------------------------------------------------------------ Installation
if ! adb install -r -g "$APK" > "$OUT/install.txt" 2>&1; then
  fail "installation refusée : $(tr '\n' ' ' < "$OUT/install.txt" | head -c 400)"
fi
note "Installation : $(tr '\n' ' ' < "$OUT/install.txt" | head -c 120)"

# ------------------------------------------------------------------ Mise en accueil par défaut
adb shell cmd package set-home-activity "$PKG/.MainActivity" > "$OUT/home.txt" 2>&1
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME >> "$OUT/home.txt" 2>&1
adb shell input keyevent KEYCODE_HOME
sleep 8
if ! top | grep -q "$PKG"; then
  note "Swift Launcher n'est pas l'accueil par défaut sur l'émulateur, ouverture directe."
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
  sleep 8
fi
shot 01-accueil
alive || fail "l'appli ne tourne plus après l'ouverture"
crashed && fail "plantage à l'ouverture"
note "Accueil : $(top | head -1 | tr -s ' ')"

# ------------------------------------------------------------------ Positions des boutons (via l'arbre d'accessibilité)
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
COORDS=$(python3 - "$OUT/ui.xml" <<'PY' 2>/dev/null
import re, sys
bright = (48, 80); toggle = (48, 544)   # valeurs de secours
try:
    xml = open(sys.argv[1], encoding="utf-8").read()
    boxes = [tuple(map(int, m.groups())) for m in re.finditer(
        r'<node [^>]*clickable="true"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)]
    bar = sorted([b for b in boxes if b[2] <= 110], key=lambda b: b[1])
    if len(bar) >= 4:
        c = lambda b: ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
        bright, toggle = c(bar[0]), c(bar[-1])
except Exception:
    pass
print(bright[0], bright[1], toggle[0], toggle[1])
PY
)
read -r BX BY TX TY <<< "${COORDS:-48 80 48 544}"
note "Boutons : luminosité ($BX,$BY) applications ($TX,$TY)"

# ------------------------------------------------------------------ Parcours
clickables() {
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb pull /sdcard/u.xml "$OUT/u.xml" >/dev/null 2>&1
  grep -o 'clickable="true"' "$OUT/u.xml" 2>/dev/null | wc -l
}

# Un appui à côté d'un réglage ouvert doit le refermer (on touche la carte de vitesse, sans bouton).
# $2 : un texte qui n'existe que dans le réglage ouvert ; sans texte, on compte les éléments cliquables.
closes_on_outside_tap() {
  local name="$1" probe="${2:-}" before after
  count() {
    if [ -n "$probe" ]; then grep -o "text=\"$probe\"" "$OUT/u.xml" 2>/dev/null | wc -l
    else grep -o 'clickable="true"' "$OUT/u.xml" 2>/dev/null | wc -l; fi
  }
  clickables >/dev/null; before=$(count)
  adb shell input tap 800 450; sleep 2
  clickables >/dev/null; after=$(count)
  note "$name : $before repère(s) ouvert, $after après un appui à côté."
  if [ "$before" -gt 0 ] && [ "$after" -ge "$before" ]; then
    fail "le réglage « $name » ne se ferme pas quand on touche à côté"
  fi
}

adb shell input tap "$TX" "$TY";  sleep 2; shot 02-applications
alive || fail "plantage en ouvrant la page des applications"
adb shell input tap "$TX" "$TY";  sleep 2
adb shell input tap "$BX" "$BY";  sleep 2; shot 04-luminosite
alive || fail "plantage en ouvrant le réglage de la luminosité"
closes_on_outside_tap "luminosité" "Nuit"; shot 04b-luminosite-ferme
alive || fail "plantage en refermant le réglage de la luminosité"
adb shell input swipe 800 300 300 300 250; sleep 2; shot 05-glisser
adb shell input keyevent KEYCODE_HOME; sleep 2

alive || fail "l'appli ne tourne plus à la fin du parcours"
crashed && fail "plantage pendant le parcours"
note "Parcours : accueil, applications, luminosité (fermée d'un appui à côté), glissement : aucun plantage."

# ------------------------------------------------------------------ Voiture 3D
# La voiture est dessinée avec Filament (rendu logiciel sur l'émulateur : lent, mais il doit sortir une image).
# Glisser à un doigt dans la carte de la voiture : la vue tourne et la page ne change pas.
# Glisser ailleurs : la page change.
# Toucher la voiture : elle s'ouvre en page entière (bouton « Fermer la voiture »), où les portières et les sièges se touchent.
page_is_apps() {
  adb shell uiautomator dump /sdcard/p.xml >/dev/null 2>&1
  adb pull /sdcard/p.xml "$OUT/p.xml" >/dev/null 2>&1
  grep -q 'text="Mise à jour"' "$OUT/p.xml" 2>/dev/null
}
# Retour à l'accueil par l'intention « accueil » (la touche Accueil ouvrirait le choix du lanceur sur l'émulateur).
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
sleep 4
if page_is_apps; then adb shell input tap "$TX" "$TY"; sleep 3; fi
shot 06-voiture-3d-0
# La 3D démarre après l'affichage de l'accueil, en plusieurs étapes ; le rendu logiciel de l'émulateur est très lent
# (une trentaine de secondes avant la première image) : on attend que l'appli dise que la voiture est à l'écran.
car3d_log() { adb logcat -d 2>/dev/null | grep -a "Car3D"; }
SHOWN=0
for _ in $(seq 1 40); do
  if car3d_log | grep -q "voiture affichée"; then SHOWN=1; break; fi
  if car3d_log | grep -q "n'apparaît pas"; then break; fi
  sleep 3
done
sleep 4
shot 06-voiture-3d-a
if [ "$SHOWN" = 1 ]; then
  note "Voiture 3D : la voiture est à l'écran ($(car3d_log | grep -ao 'voiture affichée.*' | tail -1))."
else
  note "Voiture 3D : la voiture n'est pas apparue à l'écran dans le temps imparti."
fi
car3d_log > "$OUT/car3d-log.txt" 2>&1
note "Voiture 3D, journal : $(grep -ao 'Car3D.*' "$OUT/car3d-log.txt" | grep -av 'image [0-9]' | head -8 | tr '\n' ' ' | head -c 900)"
if grep -q " E Car3D" "$OUT/car3d-log.txt"; then
  note "Voiture 3D : la 3D n'a pas pu démarrer, le dessin reste."
else
  note "Voiture 3D : aucun message d'erreur du moteur 3D."
fi
adb shell input swipe 220 250 480 250 700; sleep 12
shot 06-voiture-3d-b
if page_is_apps; then
  note "Voiture 3D : ÉCHEC, un glissement sur la voiture a changé de page."
  adb shell input tap "$TX" "$TY"; sleep 3
else
  note "Voiture 3D : un glissement sur la voiture ne change pas de page."
fi
if cmp -s "$OUT/06-voiture-3d-a.png" "$OUT/06-voiture-3d-b.png"; then
  note "Voiture 3D : l'image n'a pas changé après le glissement (la 3D n'est pas affichée, ou elle ne tourne pas)."
else
  note "Voiture 3D : l'image a changé après le glissement."
fi
adb shell input swipe 220 480 480 200 700; sleep 12
shot 06-voiture-3d-c
if page_is_apps; then
  note "Voiture 3D : ÉCHEC, un glissement en diagonale sur la voiture a changé de page."
  adb shell input tap "$TX" "$TY"; sleep 3
else
  note "Voiture 3D : un glissement en diagonale ne change pas de page."
fi
adb shell input swipe 800 300 300 300 250; sleep 3
if page_is_apps; then
  note "Voiture 3D : un glissement hors de la carte change bien de page."
  adb shell input tap "$TX" "$TY"; sleep 3
else
  note "Voiture 3D : un glissement hors de la carte ne change pas de page (anormal)."
fi
alive || fail "plantage pendant l'essai de la voiture 3D"
crashed && fail "plantage pendant l'essai de la voiture 3D"

# ------------------------------------------------------------------ Voiture en page entière
# Un appui sur la voiture l'ouvre en page entière ; Retour la referme.
# Les portières et les sièges sont aussi commandés par l'intention de test (extra car3d), faute de pouvoir
# poser deux doigts avec adb. (Informatif : seul un plantage fait échouer le test.)
car_page() {
  adb shell uiautomator dump /sdcard/c.xml >/dev/null 2>&1
  adb pull /sdcard/c.xml "$OUT/c.xml" >/dev/null 2>&1
  grep -q 'content-desc="Fermer la voiture"\|content-desc="Sortir de la voiture"' "$OUT/c.xml" 2>/dev/null
}
car_seated() {
  grep -q 'content-desc="Sortir de la voiture"' "$OUT/c.xml" 2>/dev/null
}
car_demo() {  # commandes séparées par des virgules, envoyées à l'appli déjà ouverte
  adb shell am start -n "$PKG/.MainActivity" --es car3d "$1" >/dev/null 2>&1
}

adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
sleep 4
if page_is_apps; then adb shell input tap "$TX" "$TY"; sleep 3; fi
adb shell input tap 300 280; sleep 4
if car_page; then
  note "Voiture 3D : un appui sur la voiture l'ouvre en page entière."
else
  note "Voiture 3D : un appui sur la voiture n'ouvre pas la page entière (la 3D n'est peut-être pas prête sur l'émulateur)."
  car_demo page; sleep 4
  if car_page; then note "Voiture 3D : la page entière s'ouvre par la commande de test."; else note "Voiture 3D : la page entière ne s'ouvre pas, même par la commande de test."; fi
fi
shot 13-voiture-page
alive || fail "plantage en ouvrant la voiture en page entière"

if car_page; then
  adb shell input swipe 300 300 700 300 700; sleep 6
  shot 13b-voiture-page-tournee
  if page_is_apps; then note "Voiture 3D : ÉCHEC, un glissement dans la page entière a changé de page."; else note "Voiture 3D : un glissement dans la page entière ne change pas de page."; fi

  car_demo doorL; sleep 8; shot 14-porte-gauche
  car_demo doorR; sleep 8; shot 14b-portes-ouvertes
  alive || fail "plantage en ouvrant les portières"

  car_demo seatL; sleep 10
  car_page; shot 15-siege-conducteur
  if car_seated; then note "Voiture 3D : assis côté conducteur, le bouton devient « Sortir de la voiture »."; else note "Voiture 3D : le bouton « Sortir de la voiture » n'apparaît pas côté conducteur."; fi
  adb shell input swipe 300 300 600 300 700; sleep 5
  shot 15b-siege-conducteur-tete-tournee
  adb shell input swipe 500 200 500 420 700; sleep 5
  shot 15c-siege-conducteur-tete-levee
  alive || fail "plantage assis côté conducteur"

  adb shell input keyevent KEYCODE_BACK; sleep 5
  car_page; shot 16-sorti-du-siege
  if car_page && ! car_seated; then note "Voiture 3D : Retour fait sortir du siège sans fermer la page."; else note "Voiture 3D : après Retour, la page n'est pas dans l'état attendu (sortie du siège, page ouverte)."; fi

  car_demo seatR; sleep 10
  shot 17-siege-passager
  alive || fail "plantage assis côté passager"
  adb shell input keyevent KEYCODE_BACK; sleep 4
  adb shell input keyevent KEYCODE_BACK; sleep 4
  shot 18-page-fermee
  if car_page; then note "Voiture 3D : la page entière ne se ferme pas avec Retour."; else note "Voiture 3D : Retour referme la page entière."; fi
fi
alive || fail "plantage pendant l'essai de la page entière de la voiture"
crashed && fail "plantage pendant l'essai de la page entière de la voiture"
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
sleep 3

# ------------------------------------------------------------------ Glisser-déposer (informatif)
# Appui long puis glissement : changer deux applis de place, en poser une dans la barre, la ressortir.
# Le résultat est noté dans le résumé ; seul un plantage fait échouer le test.
probe() { python3 "$ROOT/ci/ui_probe.py" "$OUT/u.xml" "$1" 2>/dev/null; }

adb shell input tap "$TX" "$TY"; sleep 2
clickables >/dev/null
read -r AX AY <<< "$(probe first)"
if [ -z "${AX:-}" ]; then
  # On était peut-être déjà sur la page des applis et le bouton nous a ramenés à l'accueil : on réessaie.
  adb shell input tap "$TX" "$TY"; sleep 2
  clickables >/dev/null
  read -r AX AY <<< "$(probe first)"
fi
shot 08-avant-glisser
probe debug | head -14 >> "$OUT/summary.txt"
read -r SX SY <<< "$(probe second)"
LAB1=$(probe labels)
BAR1=$(probe bar)
if [ -z "${AX:-}" ] || [ -z "${SX:-}" ]; then
  note "Glisser-déposer : non testé (les applis n'ont pas été repérées)."
else
  adb shell input draganddrop "$AX" "$AY" "$SX" "$SY" 1500; sleep 2
  clickables >/dev/null
  LAB2=$(probe labels)
  if [ -n "$LAB1" ] && [ "$LAB1" != "$LAB2" ]; then
    note "Glisser-déposer : les applis ont changé de place ($LAB1 → $LAB2)."
  else
    note "Glisser-déposer : changement de place non constaté ($LAB1 → $LAB2)."
  fi
  alive || fail "plantage pendant le glissement d'une appli dans la grille"

  read -r AX AY <<< "$(probe first)"
  adb shell input draganddrop "$AX" "$AY" 48 300 1500; sleep 2
  clickables >/dev/null
  BAR2=$(probe bar)
  shot 08-barre
  if [ -n "$BAR1" ] && [ -n "$BAR2" ] && [ "$BAR2" -gt "$BAR1" ]; then
    note "Glisser-déposer : une appli déposée dans la barre ($BAR1 → $BAR2 boutons)."
    adb shell input draganddrop 48 300 600 300 1500; sleep 2
    clickables >/dev/null
    BAR3=$(probe bar)
    note "Glisser-déposer : raccourci ressorti de la barre ($BAR2 → $BAR3 boutons)."
  else
    note "Glisser-déposer : ajout dans la barre non constaté ($BAR1 → $BAR2 boutons)."
  fi
  alive || fail "plantage pendant le glissement d'une appli vers la barre"
fi
crashed && fail "plantage pendant le test du glisser-déposer"
adb shell input keyevent KEYCODE_HOME; sleep 2

# ------------------------------------------------------------------ Bouton Accueil (garde)
# L'autoradio ouvre son propre accueil quand on touche le bouton Accueil. Avec les deux autorisations données,
# Swift Launcher doit reprendre la place tout seul. (Informatif : seul un plantage fait échouer le test.)
GOLD=$(adb shell pm query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME \
      | tr -d '\r' | grep '/' | grep -v "$PKG" | head -1)
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
adb shell appops set "$PKG" GET_USAGE_STATS allow
if [ -z "$GOLD" ]; then
  note "Bouton Accueil : non testé (pas d'autre accueil)."
else
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$GOLD" >/dev/null
  sleep 3
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
  sleep 4
  adb shell dumpsys activity services "$PKG" > "$OUT/services.txt" 2>&1
  if grep -q "GuardService" "$OUT/services.txt"; then note "Bouton Accueil : la garde tourne."; else note "Bouton Accueil : la garde ne tourne pas."; fi
  T0=$(date +%s%N)
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$GOLD" >/dev/null
  for _ in $(seq 1 40); do
    top | grep -q "$PKG/" && break
    sleep 0.1
  done
  T1=$(date +%s%N)
  if top | grep -q "$PKG/"; then
    note "Bouton Accueil : Swift Launcher a repris la place de l'autre accueil, sans qu'on lui demande (environ $(( (T1 - T0) / 1000000 )) ms, mesure grossière, adb compris)."
  else
    note "Bouton Accueil : l'autre accueil est resté devant ($(top | head -1 | tr -s ' '))."
  fi
  shot 09-bouton-accueil

  # Rafale : l'autre accueil est relancé trente fois de suite en quinze secondes, Swift Launcher doit finir devant
  # (aucune limite ni pause : l'ancienne garde soufflait après trop de relances).
  for _ in $(seq 1 30); do
    adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$GOLD" >/dev/null
    sleep 0.5
  done
  sleep 3
  if top | grep -q "$PKG/"; then note "Bouton Accueil : après trente relances de l'autre accueil en quinze secondes, Swift Launcher est devant."
  else note "Bouton Accueil : après la rafale de trente relances, l'autre accueil est resté devant ($(top | head -1 | tr -s ' '))."; fi

  # Ancien accueil : la seule exception. Ouvert exprès, il reste devant, sans minuteur, jusqu'au retour dans Swift Launcher ;
  # ensuite la garde reprend aussitôt. (Informatif : seul un plantage fait échouer le test.)
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
  sleep 3
  if ! page_is_apps; then adb shell input tap "$TX" "$TY"; sleep 3; fi
  adb shell uiautomator dump /sdcard/o.xml >/dev/null 2>&1
  adb pull /sdcard/o.xml "$OUT/o.xml" >/dev/null 2>&1
  OLDXY=$(python3 - "$OUT/o.xml" <<'PY' 2>/dev/null
import re, sys
xml = open(sys.argv[1], encoding="utf-8").read()
for tag in re.findall(r"<node [^>]*>", xml):
    a = dict(re.findall(r'([\w-]+)="([^"]*)"', tag))
    if "Ancien accueil" in (a.get("text", "") + a.get("content-desc", "")):
        m = re.search(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", a.get("bounds", ""))
        if m:
            l, t, r, b = map(int, m.groups())
            print((l + r) // 2, (t + b) // 2)
            break
PY
)
  if [ -z "$OLDXY" ]; then
    note "Ancien accueil : tuile non repérée, exception non testée."
  else
    read -r OX OY <<< "$OLDXY"
    adb shell input tap "$OX" "$OY"; sleep 6
    shot 09b-ancien-accueil
    if top | grep -q "$PKG/"; then
      note "Ancien accueil : Swift Launcher est resté devant après l'ouverture de l'ancien accueil (anormal)."
    else
      sleep 30
      if top | grep -q "$PKG/"; then note "Ancien accueil : Swift Launcher a repris la place de l'ancien accueil ouvert exprès (anormal)."
      else note "Ancien accueil : ouvert exprès, il reste devant (30 s plus tard, sans minuteur)."; fi
    fi
    # Un appui sur Home depuis l'ancien accueil ramène Swift Launcher, sans repasser par les applications.
    adb shell input keyevent KEYCODE_HOME
    for _ in $(seq 1 40); do
      top | grep -q "$PKG/" && break
      sleep 0.2
    done
    if top | grep -q "$PKG/"; then note "Ancien accueil : un appui sur Home (touche) ramène Swift Launcher."
    else note "Ancien accueil : un appui sur Home (touche) ne ramène pas Swift Launcher (la touche n'est pas annoncée sur l'émulateur ?)."; fi
    shot 09c-home-depuis-ancien
    # Variante : on quitte l'ancien accueil pour une autre appli, puis Home rouvre l'ancien accueil.
    adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
    sleep 3
    if ! page_is_apps; then adb shell input tap "$TX" "$TY"; sleep 3; fi
    adb shell input tap "$OX" "$OY"; sleep 7
    adb shell am start -n com.android.settings/.Settings >/dev/null 2>&1; sleep 4
    adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$GOLD" >/dev/null
    for _ in $(seq 1 40); do
      top | grep -q "$PKG/" && break
      sleep 0.2
    done
    if top | grep -q "$PKG/"; then note "Ancien accueil : après une autre appli, l'ancien accueil qui repasse devant ramène Swift Launcher."
    else note "Ancien accueil : après une autre appli, l'ancien accueil qui repasse devant ne ramène pas Swift Launcher ($(top | head -1 | tr -s ' '))."; fi
    # Retour dans Swift Launcher : la garde reprend tout de suite.
    adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
    sleep 4
    adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$GOLD" >/dev/null
    for _ in $(seq 1 40); do
      top | grep -q "$PKG/" && break
      sleep 0.2
    done
    if top | grep -q "$PKG/"; then note "Ancien accueil : après le retour dans Swift Launcher, la garde a repris."
    else note "Ancien accueil : après le retour dans Swift Launcher, la garde n'a pas repris ($(top | head -1 | tr -s ' '))."; fi
  fi

  # Arrêt brutal du processus : le système ou le réveil doit relancer la garde, qui remet Swift Launcher devant.
  if adb root 2>&1 | grep -qi "cannot run as root"; then
    note "Bouton Accueil : arrêt brutal non testé (adb root indisponible)."
  else
    sleep 3
    adb wait-for-device
    PID=$(adb shell pidof "$PKG" | tr -d '\r')
    if [ -n "$PID" ]; then
      adb shell kill -9 "$PID"
      sleep 1
      T0=$(date +%s)
      adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$GOLD" >/dev/null
      for _ in $(seq 1 90); do
        top | grep -q "$PKG/" && break
        sleep 0.5
      done
      T1=$(date +%s)
      if top | grep -q "$PKG/"; then note "Bouton Accueil : après un arrêt brutal, la garde est repartie et Swift Launcher est revenu devant en $((T1 - T0)) s."
      else note "Bouton Accueil : après un arrêt brutal, la garde n'est pas repartie ($(top | head -1 | tr -s ' '))."; fi
    else
      note "Bouton Accueil : arrêt brutal non testé (processus introuvable)."
    fi
  fi
fi
# La garde s'arrête d'elle-même quand l'accès aux données d'utilisation est retiré ; le test suivant a besoin que l'autre accueil reste devant.
adb shell appops set "$PKG" GET_USAGE_STATS deny
sleep 2
alive || fail "plantage pendant le test de la garde du bouton Accueil"
crashed && fail "plantage pendant le test de la garde du bouton Accueil"

# ------------------------------------------------------------------ Démarrage automatique
# On met l'autre accueil devant, on simule le démarrage de l'autoradio, et Swift Launcher doit revenir devant.
OLD=$(adb shell pm query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME \
      | tr -d '\r' | grep '/' | grep -v "$PKG" | head -1)
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
ROOTOUT=$(adb root 2>&1)
if [ -z "$OLD" ] || echo "$ROOTOUT" | grep -qi "cannot run as root"; then
  note "Démarrage auto : non testé (pas d'autre accueil, ou adb root indisponible)."
else
  sleep 4
  adb wait-for-device
  adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$OLD" >/dev/null
  sleep 3
  if top | grep -q "$PKG/"; then
    note "Démarrage auto : impossible de mettre l'autre accueil devant pour le test ($(top | head -1 | tr -s ' '))."
  else
    adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -n "$PKG/.BootReceiver" >/dev/null
    sleep 5
    shot 07-demarrage-auto
    top | grep -q "$PKG/" || fail "au démarrage, Swift Launcher ne revient pas devant l'autre accueil ($(top | head -1 | tr -s ' '))"
    note "Démarrage auto : Swift Launcher revient devant l'autre accueil dès le démarrage."
  fi
fi
alive || fail "plantage pendant le test du démarrage automatique"
crashed && fail "plantage pendant le test du démarrage automatique"

# ------------------------------------------------------------------ Musique
# Un lecteur annonce son titre par diffusion (sans accès aux notifications) : la carte doit l'afficher.
# (Informatif : seul un plantage fait échouer le test.)
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
sleep 4
adb shell am broadcast -a com.android.music.metachanged --es track TitreCI --es artist ArtisteCI --ez playing true > "$OUT/broadcast.txt" 2>&1
sleep 2
clickables >/dev/null
shot 10-musique
if grep -q "TitreCI" "$OUT/u.xml" && grep -q "ArtisteCI" "$OUT/u.xml"; then
  note "Musique : le titre et l'artiste annoncés par un lecteur s'affichent sur la carte."
else
  note "Musique : le titre annoncé n'apparaît pas sur la carte (diffusion : $(tr '\n' ' ' < "$OUT/broadcast.txt" | head -c 160)). Textes vus : $(grep -o 'text="[^"]\+"' "$OUT/u.xml" | head -12 | tr '\n' ' ')"
fi
# Les boutons envoient les touches multimédia : sans lecteur actif, rien ne doit planter.
adb shell input keyevent KEYCODE_MEDIA_PLAY_PAUSE
adb shell input keyevent KEYCODE_MEDIA_NEXT
alive || fail "plantage pendant le test de la musique"
crashed && fail "plantage pendant le test de la musique"

# ------------------------------------------------------------------ Trajets
# Faux GPS de l'émulateur : une voiture qui roule vers le nord à environ 60 km/h pendant une trentaine de secondes.
# Le trajet doit apparaître « En cours » dans l'écran Trajets, et survivre à un arrêt de l'appli.
# (Informatif : seul un plantage fait échouer le test.)
adb shell cmd location set-location-enabled true >/dev/null 2>&1 || true
adb shell settings put secure location_mode 3 >/dev/null 2>&1 || true
adb shell pm grant "$PKG" android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1 || true
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
sleep 4
adb shell dumpsys activity services "$PKG" > "$OUT/services-trips.txt" 2>&1
if grep -q "TripService" "$OUT/services-trips.txt"; then note "Trajets : le service d'enregistrement tourne."; else note "Trajets : le service d'enregistrement ne tourne pas."; fi

geo() {  # longitude latitude altitude vitesse(en nœuds)
  local r
  r=$(adb emu geo fix "$1" "$2" "$3" 10 "$4" 2>&1 | tr -d '\r' | tr '\n' ' ')
  case "$r" in *KO*) r=$(adb emu geo fix "$1" "$2" "$3" 2>&1 | tr -d '\r' | tr '\n' ' ');; esac
  echo "$r"
}
GEO1=""
for i in $(seq 1 32); do
  LAT=$(awk -v i="$i" 'BEGIN { printf "%.6f", 49.610000 + i * 0.00015 }')
  ALT=$(awk -v i="$i" 'BEGIN { printf "%.1f", 300 + i * 0.4 }')
  R=$(geo 6.130000 "$LAT" "$ALT" 32)
  [ -z "$GEO1" ] && GEO1="$R" && note "Trajets : réponse de l'émulateur au faux GPS : ${R:-vide}"
  sleep 0.7
done
sleep 2
adb shell input tap 800 480; sleep 3
clickables >/dev/null
shot 11-trajets
TXT=$(grep -o 'text="[^"]\+"' "$OUT/u.xml" | head -30 | tr '\n' ' ')
if grep -q "Historique" "$OUT/u.xml"; then
  if grep -q "En cours" "$OUT/u.xml"; then
    note "Trajets : l'écran s'ouvre et le trajet simulé apparaît « En cours ». Textes vus : $TXT"
  else
    note "Trajets : l'écran s'ouvre mais aucun trajet en cours n'apparaît. Textes vus : $TXT"
  fi
else
  note "Trajets : l'écran ne s'ouvre pas en touchant la carte de vitesse. Textes vus : $TXT"
fi
alive || fail "plantage pendant le test des trajets"

# Arrêt de l'appli : au prochain lancement, le trajet ouvert doit être repris, pas perdu.
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$PKG/.MainActivity" >/dev/null
sleep 5
adb shell input tap 800 480; sleep 3
clickables >/dev/null
shot 12-trajets-apres-arret
if grep -q "En cours" "$OUT/u.xml"; then
  note "Trajets : après un arrêt de l'appli, le trajet ouvert est repris."
else
  note "Trajets : après un arrêt de l'appli, le trajet ouvert n'apparaît plus. Textes vus : $(grep -o 'text="[^"]\+"' "$OUT/u.xml" | head -20 | tr '\n' ' ')"
fi
adb shell input keyevent KEYCODE_HOME; sleep 2
alive || fail "plantage pendant le test de reprise des trajets"
crashed && fail "plantage pendant le test des trajets"

# ------------------------------------------------------------------ Mode de secours
# On repart d'un processus arrêté, puis trois lancements à froid coupés net avant d'être « sains » :
# le troisième doit rouvrir l'ancien accueil.
adb shell am force-stop "$PKG"
sleep 2
for i in 1 2 3; do
  adb shell am start -n "$PKG/.MainActivity" >/dev/null
  sleep 3
  [ "$i" -lt 3 ] && adb shell am force-stop "$PKG"
done
sleep 4
shot 06-secours
if top | grep -q "$PKG/"; then
  note "Mode de secours : l'ancien accueil ne s'est PAS rouvert ($(top | head -1 | tr -s ' '))"
  fail "le mode de secours ne s'est pas déclenché"
fi
note "Mode de secours : l'ancien accueil s'est rouvert ($(top | head -1 | tr -s ' '))."

crashed && fail "plantage pendant le test du mode de secours"
verdict ok
note "Test réussi."
exit 0
