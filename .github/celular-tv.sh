# Roda dentro de um emulador de Android TV: a versão final abre pelo menu da TV e anda só com o controle.
set -u
mkdir -p fotos
adb install -r celular/app/build/outputs/apk/release/app-release.apk
adb logcat -c
key() { adb shell input keyevent "$@"; sleep 3; }
photo() { timeout 60 adb exec-out screencap -p > "fotos/$1.png"; }
sees() { for i in 1 2 3 4 5 6 7 8; do adb shell uiautomator dump /sdcard/t.xml >/dev/null 2>&1; adb shell cat /sdcard/t.xml > fotos/tela.xml 2>/dev/null; grep -q "$1" fotos/tela.xml && { echo "ok: $1"; return 0; }; sleep 3; done; echo "FALTOU: $1"; photo falha; ruim=1; }
ruim=0
echo "Abre pelo menu da TV:"; adb shell cmd package resolve-activity --brief -c android.intent.category.LEANBACK_LAUNCHER app.nite | tail -1 | tee fotos/menu.txt; grep -q MainActivity fotos/menu.txt || ruim=1
timeout 60 adb shell monkey -p app.nite -c android.intent.category.LEANBACK_LAUNCHER 1; sleep 12
sees "Começar"; photo tv-1
key KEYCODE_DPAD_CENTER; sees "Capas e sinopses"; photo tv-2
key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_CENTER; sees "Para buscar legendas"
key KEYCODE_BACK; sees "Capas e sinopses"
adb logcat -d -b crash | tee fotos/quedas.txt | head -40
adb shell pidof app.nite || { echo "o app fechou sozinho"; ruim=1; }
exit $ruim
