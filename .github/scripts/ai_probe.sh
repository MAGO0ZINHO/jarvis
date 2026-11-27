#!/bin/bash
# Testa os endereços da IA grátis direto da máquina do GitHub
Q='{"model":"MODEL","messages":[{"role":"system","content":"Responda em portugues em 1 frase."},{"role":"user","content":"o que e um buraco negro?"}]}'
for url in https://text.pollinations.ai/openai https://gen.pollinations.ai/v1/chat/completions; do
  for m in openai openai-fast mistral; do
    echo "== POST $url model=$m"
    curl -s -m 40 -o /tmp/r.txt -w "HTTP %{http_code} em %{time_total}s\n" -H "Content-Type: application/json" -d "${Q/MODEL/$m}" $url
    head -c 300 /tmp/r.txt; echo
    sleep 4
  done
done
for url in "https://text.pollinations.ai/o%20que%20e%20um%20buraco%20negro%3F?model=openai" "https://gen.pollinations.ai/text/o%20que%20e%20um%20buraco%20negro%3F"; do
  echo "== GET $url"
  curl -s -m 40 -o /tmp/r.txt -w "HTTP %{http_code} em %{time_total}s\n" "$url"; head -c 300 /tmp/r.txt; echo
  sleep 4
done
