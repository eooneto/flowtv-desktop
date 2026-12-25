# Roda dentro do emulador: o passeio completo e, depois, a versão final compactada.
set -u
A=celular/app/build/outputs/apk; mkdir -p fotos
adb install -r -g $A/debug/app-debug.apk && adb install -r -g $A/androidTest/debug/app-debug-androidTest.apk
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -c
timeout 420 adb shell am instrument -w app.nite.test/androidx.test.runner.AndroidJUnitRunner | tee fotos/teste.txt
adb pull /sdcard/Android/data/app.nite/files/. fotos/ || true
adb logcat -d > fotos/logcat.txt
grep -E " NITE |AndroidRuntime|ExoPlayerImplInternal|Playback error" fotos/logcat.txt | cut -c1-1100 | tail -40
grep -q "^OK (" fotos/teste.txt; ok=$?
adb uninstall app.nite; adb install $A/release/app-release.apk; adb logcat -c
timeout 60 adb shell monkey -p app.nite -c android.intent.category.LAUNCHER 1; sleep 12
timeout 60 adb exec-out screencap -p > fotos/versao-final.png
adb logcat -d -b crash | tee fotos/quedas.txt | head -40
adb shell pidof app.nite || { echo "a versao final fechou sozinha"; exit 1; }
exit $ok
