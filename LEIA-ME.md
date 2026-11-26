# J.A.R.V.I.S. para Android

Diga **"Jarvis"**, faça o pedido em voz alta e ele executa no celular ou no PC.
Exemplos: "Jarvis, liga o PC e abre o Spotify", "Jarvis, aumenta o volume do PC",
"Jarvis, desliga o computador", "Jarvis, liga a lanterna", "Jarvis, me acorda às 7".

```
[celular] "Jarvis" (Picovoice, offline) -> voz em texto (Android) -> Claude decide as ações
     |-- Wake-on-LAN  --> liga o PC
     |-- HTTP + token --> jarvis_pc_server.py (abre programas, volume, desliga...)
     |-- ações no celular (apps, lanterna, alarme, timer, sites)
```

## 1. Preparar o PC (uma vez)

1. **BIOS/UEFI:** ative *Wake on LAN* / *Power On by PCI-E* e desative *ErP*.
2. **Windows:** Gerenciador de Dispositivos → placa de rede (com cabo) → Propriedades:
   - *Gerenciamento de energia*: marque "Permitir que este dispositivo ative o computador".
   - *Avançado*: "Wake on Magic Packet" = Ativado.
3. **Desative a Inicialização Rápida:** Painel de Controle → Opções de Energia → Escolher a função dos botões.
4. Instale o **Python 3** (marque "Add to PATH") e rode `python jarvis_pc_server.py` na pasta `pc`.
   - Ele mostra o **IP**, a **porta** e o **token**.
   - Quando o Firewall perguntar, permita em **Redes privadas**.
5. Pegue o **MAC**: rode `ipconfig /all` e copie o "Endereço Físico" da placa Ethernet.
6. **Iniciar com o Windows:** aperte Win+R, digite `shell:startup` e coloque ali um atalho para `iniciar_jarvis.bat`.
7. **IP fixo (recomendado):** reserve o IP do PC no roteador (DHCP reservation).

Para adicionar programas, edite `"apps"` no `jarvis_config.json` (nome falado → comando ou caminho do .exe)
e reinicie o servidor. Exemplo: `"valorant": "C:\\Riot Games\\Riot Client\\RiotClientServices.exe"`.

## 2. Chaves

- **Claude:** crie a chave em https://console.anthropic.com (é cobrada por uso, mas o custo é baixo com o modelo Haiku).
- **Picovoice:** crie uma conta grátis em https://console.picovoice.ai e copie o *AccessKey*.
  A palavra "Jarvis" já vem pronta.

## 3. Compilar o app

1. Instale o **Android Studio** e abra a pasta `android`.
2. Espere o Gradle sincronizar. Se ele pedir para atualizar o Gradle ou o AGP, aceite.
3. Ative a Depuração USB no celular, conecte o cabo e clique em ▶ Run.

## 4. Configurar no celular

1. Preencha as chaves, o MAC, o IP, a porta e o token, e toque em **Salvar**.
2. Toque em **Permitir abrir apps** e ative "Sobrepor a outros apps". Sem isso, o Jarvis não consegue abrir apps nem criar alarmes.
3. Toque em **Testar ligar PC** com o PC desligado para conferir o Wake-on-LAN.
4. Toque em **Iniciar Jarvis**, diga "Jarvis", espere o bipe e fale o pedido.
5. Tire o Jarvis da otimização de bateria (Configurações → Apps → Jarvis → Bateria → Sem restrições),
   senão o Android pode encerrá-lo em segundo plano.

## Ligar o PC fora de casa

O Wake-on-LAN só funciona na mesma rede. Para usar de longe:
- Instale o **Tailscale** no celular e no PC. Os comandos no PC funcionam usando o IP do Tailscale.
- Para **ligar** o PC de longe, é preciso um aparelho sempre ligado em casa (Raspberry Pi, TV box ou celular antigo)
  que receba o pedido e envie o pacote mágico na rede local.

## Criar novas tarefas

- **No celular:** adicione a ferramenta em `TOOLS_JSON` e trate o nome dela em `execute()` no arquivo `Tools.kt`.
- **No PC:** adicione um `if action == "..."` em `handle()` no `jarvis_pc_server.py` e inclua a ação no enum de `comando_pc`.

## Problemas comuns

- **Não liga o PC:** use cabo de rede, confira a BIOS e desative a Inicialização Rápida. Alguns PCs só acordam se forem desligados pelo Windows, e não se a energia cair.
- **"PC desligado" com o PC ligado:** confira o IP e o token, se o servidor está rodando e se a rede do Windows está como **Privada**.
- **Erro na palavra de ativação:** a chave Picovoice está errada ou faltando.
- **"Não entendi (erro 7)":** você não falou nada a tempo. Os erros 8 e 9 são de microfone ou permissão.
