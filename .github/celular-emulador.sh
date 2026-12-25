# Roda dentro do emulador: o passeio completo e, depois, a versão final compactada.
set -u
marca() { echo "[$(date +%T)] $1"; }
# Sem placa de vídeo, o Android 15 em tela cheia leva segundos por quadro: mesma proporção, um quarto dos pontos.
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 35 ] && adb shell wm size 540x1200 && adb shell wm density 210
marca "instalando"
A=celular/app/build/outputs/apk; mkdir -p fotos
adb install -r -g $A/debug/app-debug.apk && adb install -r -g $A/androidTest/debug/app-debug-androidTest.apk
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -c; marca "passeio"
timeout 720 adb shell am instrument -w app.nite.test/androidx.test.runner.AndroidJUnitRunner | tee fotos/teste.txt
marca "fim do passeio"
timeout 60 adb pull /sdcard/Android/data/app.nite/files/. fotos/ || true
timeout 60 adb logcat -d > fotos/logcat.txt
grep -E " NITE |AndroidRuntime|ExoPlayerImplInternal|Playback error" fotos/logcat.txt | cut -c1-1100 | tail -40
grep -q "^OK (" fotos/teste.txt; ok=$?
marca "versao final"; adb uninstall app.nite; adb install $A/release/app-release.apk; adb logcat -c
timeout 60 adb shell monkey -p app.nite -c android.intent.category.LAUNCHER 1; sleep 12
timeout 60 adb exec-out screencap -p > fotos/versao-final.png
adb logcat -d -b crash | tee fotos/quedas.txt | head -40
adb shell pidof app.nite || { echo "a versao final fechou sozinha"; exit 1; }
exit $ok
