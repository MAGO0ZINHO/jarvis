#!/bin/bash
# Teste do app num celular Android virtual: abre, executa comandos e pareia com um PC de teste.
set -x
PKG=com.jarvis.assistant
UI="python3 .github/scripts/ui.py"

# PC de teste rodando na própria máquina do GitHub (o emulador enxerga como 10.0.2.2)
mkdir -p /tmp/pc && cp pc/jarvis_pc_server.py /tmp/pc/
(cd /tmp/pc && python3 jarvis_pc_server.py > /tmp/pc/log.txt 2>&1 &)
sleep 3
cat /tmp/pc/log.txt
PIN=$(python3 -c "import json;print(json.load(open('/tmp/pc/jarvis_config.json'))['pin'])")

adb install -r apk/app-debug.apk
adb shell pm grant $PKG android.permission.RECORD_AUDIO
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb logcat -c

echo "===== 1. ABRIR O APP ====="
adb shell am start -n $PKG/.MainActivity
sleep 12
$UI texts
adb shell dumpsys activity services $PKG | grep -E "ServiceRecord|isForeground" | head -5

echo "===== 2. COMANDO: abre settings ====="
adb shell "am start-foreground-service -n $PKG/.JarvisService -a com.jarvis.TEXT --es text 'abre settings'"
sleep 8
adb shell dumpsys activity activities | grep -E "topResumedActivity|ResumedActivity" | head -3

echo "===== 3. COMANDO: que horas sao ====="
adb shell "am start-foreground-service -n $PKG/.JarvisService -a com.jarvis.TEXT --es text 'que horas sao'"
sleep 4

echo "===== 4. COMANDO: liga a lanterna / timer ====="
adb shell "am start-foreground-service -n $PKG/.JarvisService -a com.jarvis.TEXT --es text 'timer de 5 minutos'"
sleep 5
adb shell dumpsys activity activities | grep -E "topResumedActivity|ResumedActivity" | head -3

echo "===== 5. TELA PC: PAREAR PELO IP ====="
adb shell am start -n $PKG/.MainActivity
sleep 4
$UI tap "PC"
sleep 5
$UI texts
$UI tap "IP do PC"
adb shell input text "10.0.2.2"
adb shell input keyevent 111
$UI tap "USAR ESTE IP"
$UI tap "PIN de 6 dígitos"
adb shell input text "$PIN"
adb shell input keyevent 111
$UI tap "PAREAR"
sleep 10
$UI texts

echo "===== 6. COMANDO POR VOZ PARA O PC (texto) ====="
adb shell "am start-foreground-service -n $PKG/.JarvisService -a com.jarvis.TEXT --es text 'abre o bloco de notas no pc'"
sleep 6

echo "===== 7. CONFIGURACOES ====="
$UI tap "Configurações"
sleep 4
$UI texts

echo "===== HISTORICO DO JARVIS (logcat) ====="
adb logcat -d -s Jarvis:I | tail -40
echo "===== ERROS ====="
adb logcat -d | grep -E -A25 "FATAL EXCEPTION" | head -80 || true
adb logcat -d -b crash | head -80 || true
echo "===== FIM ====="
