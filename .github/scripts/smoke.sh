#!/bin/bash
# Teste do app num celular Android virtual, usando a tela como uma pessoa usaria.
set -x
PKG=com.jarvis.assistant
UI="python3 .github/scripts/ui.py"

pip install --quiet pillow || pip install --quiet --break-system-packages pillow
mkdir -p /tmp/pc && cp pc/jarvis_pc_server.py /tmp/pc/
(cd /tmp/pc && exec python3 -u jarvis_pc_server.py > /tmp/pc/log.txt 2>&1) &
SERVER_PID=$!
sleep 3
cat /tmp/pc/log.txt
PIN=$(python3 -c "import json;print(json.load(open('/tmp/pc/jarvis_config.json'))['pin'])")

adb install -r apk/app-debug.apk
adb shell pm grant $PKG android.permission.RECORD_AUDIO
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb logcat -c
$UI size

comando() {
  echo "===== COMANDO: $1 ====="
  adb shell am start -n $PKG/.MainActivity > /dev/null
  sleep 2
  $UI tap "Texto"
  $UI tap "Digite um comando"
  $UI type "$1"
  $UI tap "ENVIAR"
  sleep ${2:-6}
  adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -1
  $UI texts
}

echo "===== 1. ABRIR O APP ====="
adb shell am start -n $PKG/.MainActivity
sleep 20
$UI texts
$UI shot home
sleep 1
$UI shot home2
adb shell dumpsys activity services $PKG | grep -E "isForeground" | head -2

comando "que horas sao" 4
comando "abre settings" 6
comando "timer de 5 minutos" 6
comando "abre o youtube" 6

echo "===== PAREAR COM O PC DE TESTE ====="
adb shell am start -n $PKG/.MainActivity > /dev/null
sleep 2
$UI tap "PC"
sleep 4
$UI tap "IP do PC"
$UI type "10.0.2.2"
$UI tap "USAR ESTE IP"
$UI tap "PIN de 6 dígitos"
$UI type "$PIN"
$UI tap "PAREAR"
sleep 10
$UI texts
$UI shot pc

comando "abre o bloco de notas no pc" 8
comando "liga o pc" 8

comando "o que e um buraco negro?" 70
$UI shot resposta

adb shell am start -n $PKG/.MainActivity > /dev/null
$UI tap "Configurações"
sleep 3
$UI shot config
$UI tap "Texto"
sleep 2
$UI shot texto
$UI tap "Configurar"
sleep 3
$UI shot setup

echo "===== HISTORICO DO JARVIS ====="
adb logcat -d -s Jarvis:I | tail -40
echo "===== VOZ ====="
adb logcat -d | grep -i -E "AudioTrack|TextToSpeech|tts" | grep -i -E "error|fail" | tail -10
echo "===== VOSK ====="
adb logcat -d | grep -i -E "vosk|VoskAPI|missing in vocabulary" | tail -15
echo "===== PC DE TESTE ====="
cat /tmp/pc/log.txt
echo "===== ERROS ====="
adb logcat -d | grep -E -A25 "FATAL EXCEPTION" | head -80 || true
kill $SERVER_PID 2>/dev/null; pkill -f jarvis_pc_server || true
echo "===== FIM ====="
