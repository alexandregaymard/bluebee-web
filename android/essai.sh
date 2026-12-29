#!/bin/bash
# Installe l'application sur l'émulateur, la lance et lance une recherche.
set -exE
out=$1
app=io.github.alexandregaymard.mesbalises
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
read -r w h < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
# « ! grep » n'arrête pas un script bash -e : d'où cette fonction.
absent() { if grep -q "$1" "$2"; then echo "Trouvé à tort : $1"; false; fi; }
bas() { adb shell input swipe $((w/2)) $((h*8/10)) $((w/2)) $((h/10)) 200; sleep 1; }
haut() { adb shell input swipe $((w/2)) $((h*3/10)) $((w/2)) $((h*9/10)) 200; sleep 1; }
adb shell am start -W -n $app/.MainActivity
sleep 4
adb exec-out screencap -p > "$out/accueil.png"
echec() {
  set +e
  timeout 20 adb logcat -b all -d > "$out/logcat.txt"
  timeout 20 adb exec-out screencap -p > "$out/echec.png"
  timeout 20 adb shell cat /sdcard/ui.xml > "$out/echec.xml"
  exit 1
}
trap echec ERR
tap() { # touche l'élément portant ce texte, en attendant qu'il s'affiche
  local point=
  for essai in 1 2 3 4 5 6; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null || true
    point=$(adb shell cat /sdcard/ui.xml | python3 -c "
import re,sys
m=re.search(r'text=\"'+re.escape(sys.argv[1])+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
if m:
    a,b,c,d=map(int,m.groups());print((a+c)//2,(b+d)//2)" "$1")
    [ -n "$point" ] && break
    sleep 2
  done
  [ -n "$point" ]
  adb shell input tap $point
}
tap 'Rechercher'
sleep 3
adb exec-out screencap -p > "$out/autorisation.png"
for p in BLUETOOTH_SCAN BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $app android.permission.$p; done
adb shell settings put secure location_mode 3
# La fenêtre d'autorisation doit être partie, sinon sa fermeture ramène à l'accueil.
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell am force-stop $app
sleep 2
adb shell am start -W -S -n $app/.MainActivity
sleep 2
tap 'Rechercher'
sleep 19
bas
tap 'Journal technique'
sleep 1
adb exec-out screencap -p > "$out/recherche.png"
adb logcat -d > "$out/logcat.txt"
adb shell pidof $app
absent "FATAL EXCEPTION" "$out/logcat.txt"

# Peu après le démarrage, les services Google de l'émulateur se relancent pour se mettre à jour. Si cela tombe
# pendant l'essai, Android tout entier peut se bloquer : on attend qu'ils soient stables depuis une minute.
stable=0 avant=
for i in $(seq 24); do
  gms=$(adb shell pidof com.google.android.gms.persistent || true)
  if [ -n "$gms" ] && [ "$gms" = "$avant" ]; then stable=$((stable+1)); else stable=0; fi
  avant=$gms
  [ $stable -ge 6 ] && break
  sleep 10
done

# Surveillance, position, carte et alerte, avec trois balises simulées à trois endroits.
photo() { adb exec-out screencap -p > "$out/$1.png"; }
essai() { adb shell am broadcast -n $app/.Essai "$@"; }
ici() { for i in 1 2 3 4; do adb emu geo fix "$1" "$2"; sleep 2; done; }
ouvrir() { adb shell am start -W -n $app/.MainActivity; sleep 2; }
adb shell cmd uimode night no
adb shell pm grant $app android.permission.POST_NOTIFICATIONS
adb shell am force-stop $app
essai --ez ajouter true
ici 2.2945 48.8584
ouvrir
bas; bas
tap 'Surveillance'
sleep 2
photo surveillance
essai --ei balise 2; ici 2.2945 48.8584; essai --ei balise 2
sleep 32
ici 2.2977 48.8557; essai --ei balise 1; sleep 3; essai --ei balise 1
sleep 32
ici 2.2920 48.8620; essai --ei balise 0; sleep 3; essai --ei balise 0
haut; haut
photo balise
tap 'Modifier'
sleep 1
photo modifier
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_BACK
ouvrir
tap 'Carte'
sleep 12
photo carte
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_HOME
adb shell cmd uimode night yes
ouvrir
sleep 1
photo balise-sombre
# Rouvrir l'application ne doit pas effacer une alerte en attente.
adb shell dumpsys notification --noredact | grep -q "Clés n'est plus à portée"
tap 'Carte'
sleep 12
photo carte-sombre
adb shell input keyevent KEYCODE_BACK
sleep 1
tap 'Guide'
sleep 3
photo guide-sombre
# Les trois balises se taisent en même temps, écran éteint : il faut trois alertes.
for n in 0 1 2; do essai --ei balise $n; done; sleep 21
for n in 0 1 2; do essai --ei balise $n; done
adb shell input keyevent KEYCODE_HOME
adb shell input keyevent KEYCODE_SLEEP
sleep 110
adb logcat -b events -d | grep notification_ > "$out/evenements.txt"
adb logcat -d > "$out/logcat.txt"
test "$(grep -c "Alerte envoyée" "$out/logcat.txt")" -ge 3
adb shell dumpsys notification --noredact > "$out/notifications.txt"
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 1
adb shell cmd statusbar expand-notifications
sleep 2
photo alerte-sombre
adb shell cmd uimode night no
sleep 3
photo alerte
adb shell cmd statusbar collapse
# Un appui a pu ouvrir une alerte affichée en haut de l'écran : retour à l'accueil de l'application.
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1
ouvrir
tap 'Guide'
sleep 3
photo guide
adb shell input keyevent KEYCODE_BACK
sleep 1
# « Localiser » : une seule balise, avec ses arrêts. Trois arrêts sont ajoutés à la première.
essai --ez arrets true
tap 'Localiser'
sleep 12
photo arrets
adb shell cmd uimode night yes; sleep 12
photo arrets-sombre
adb shell cmd uimode night no; sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 1
# Batterie : 15 % alerte, 80 % efface l'alerte.
essai --ei balise 1 --ei batterie 15
sleep 2
adb shell dumpsys notification --noredact | grep -q "Voiture : batterie faible (15 %)"
photo batterie
# Une balise qui revient repasse « À portée » ; les autres restent « Hors de portée » après les 15 s de recherche.
essai --ei balise 0; sleep 16
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb shell cat /sdcard/ui.xml > "$out/retour.xml"
grep -q 'text="À portée' "$out/retour.xml"
grep -q 'text="Hors de portée' "$out/retour.xml"
essai --ei balise 1 --ei batterie 80
sleep 2
adb shell dumpsys notification --noredact > "$out/notifications-batterie.txt"
absent "Voiture : batterie faible" "$out/notifications-batterie.txt"

# Maison : par l'adresse, puis à la position actuelle. Aucune alerte ne doit partir.
adb shell am start -W -n $app/.MainActivity
bas; bas; bas
tap 'Ne pas alerter à la maison'
sleep 2
photo reglages-vide
tap "Adresse, code postal, ville"
adb shell input text '5%sAvenue%sAnatole%sFrance%s75007%sParis'
adb shell input keyevent KEYCODE_BACK
sleep 1
tap "Chercher l'adresse"
sleep 8
photo adresses
adb shell uiautomator dump /sdcard/ui.xml >/dev/null || true
if adb shell cat /sdcard/ui.xml | grep -q 'text="Votre maison"'; then
  adb shell input tap $((w/2)) $((h/2))
  sleep 1
  photo reglages
  adb shell cmd uimode night yes; sleep 3
  photo reglages-sombre
  adb shell cmd uimode night no; sleep 3
  bas
  tap 'Voir sur la carte'
  sleep 10
  photo maison
  adb shell input keyevent KEYCODE_BACK
  sleep 1
  haut
fi
ici 2.2920 48.8620
tap 'Utiliser ma position actuelle'
sleep 1
photo reglages-ici
for n in 0 1 2; do essai --ei balise $n; done; sleep 21
for n in 0 1 2; do essai --ei balise $n; done
adb shell input keyevent KEYCODE_HOME
adb shell input keyevent KEYCODE_SLEEP
sleep 110
adb shell dumpsys notification --noredact > "$out/notifications-maison.txt"
adb logcat -d > "$out/logcat.txt"
absent "n'est plus à portée" "$out/notifications-maison.txt"
test "$(grep -c "Écoute de surveillance relancée" "$out/logcat.txt")" -ge 2
test "$(grep -c "Pas d'alerte : dernière position à la maison" "$out/logcat.txt")" -ge 3
adb shell run-as $app cat shared_prefs/positions.xml > "$out/positions.xml"
absent "FATAL EXCEPTION" "$out/logcat.txt"
test "$(grep -c '<string name="02:' "$out/positions.xml")" = 3
for nom in Vélo Voiture Clés; do grep -q "$nom n'est plus à portée" "$out/notifications.txt"; done
grep -q 'name="arrets:02:' "$out/positions.xml"

# À la maison et hors de portée : la fiche le dit.
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell am start -W -n $app/.MainActivity
sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1 # Quitte les réglages s'ils sont restés ouverts.
ouvrir
# Dès le retour, la dernière forme connue reste affichée pendant la vérification.
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb shell cat /sdcard/ui.xml > "$out/verification.xml"
photo verification
grep -q 'text="À la maison · vérification…' "$out/verification.xml"
sleep 20
photo maison-liste
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb shell cat /sdcard/ui.xml > "$out/maison-liste.xml"
grep -q 'text="À la maison' "$out/maison-liste.xml"

# Android tue l'application : la surveillance reprend seule ou propose de reprendre.
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell run-as $app kill -9 "$(adb shell pidof $app)"
repris=
for i in $(seq 25); do
  sleep 10
  if adb shell dumpsys notification --noredact | grep -q "Touchez pour reprendre la surveillance"; then repris=rappel; break; fi
  if adb shell dumpsys activity services $app | grep -q "isForeground=true"; then repris=seule; break; fi
done
echo "Reprise : $repris" | tee "$out/reprise.txt"
[ -n "$repris" ]
photo reprise
ouvrir
sleep 3
adb shell dumpsys activity services $app | grep -q "isForeground=true"
adb shell dumpsys notification --noredact > "$out/notifications-reprise.txt"
absent "Touchez pour reprendre la surveillance" "$out/notifications-reprise.txt"

# « Quitter » arrête tout, sans rappel ; la prochaine ouverture reprend la surveillance.
bas; bas; bas
photo bas
tap "Quitter l'application"
sleep 5
adb shell dumpsys activity services $app > "$out/services.txt"
absent "Veille" "$out/services.txt"
essai --ez reveil true
sleep 2
adb shell dumpsys notification --noredact > "$out/notifications-quitter.txt"
absent "Touchez pour reprendre la surveillance" "$out/notifications-quitter.txt"
ouvrir
sleep 3
adb shell dumpsys activity services $app | grep -q "isForeground=true"
adb logcat -d > "$out/logcat.txt"
absent "FATAL EXCEPTION" "$out/logcat.txt"
