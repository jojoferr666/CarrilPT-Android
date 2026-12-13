<p align="center"><img src="docs/carrilpt-icone-512.png" width="112" alt="Ícone do CarrilPT"></p>

# CarrilPT

App Android (Kotlin + Jetpack Compose) que junta **todas as funcionalidades do [trainstatus.pt](https://trainstatus.pt)** com a **localização dos comboios em tempo real do [comboios.live](https://comboios.live)** ([joaodcp/cp-rt-ui](https://github.com/joaodcp/cp-rt-ui)).

Podes pesquisar um comboio ou uma estação, ver todas as paragens com as horas previstas e, se estiver em circulação, **ver onde está no mapa, acompanhá-lo em tempo real e receber notificações**.

Design moderno e minimalista: Material 3, cores sólidas (sem gradientes), tema claro, escuro ou automático, alvos de toque com pelo menos 48 dp, contraste AA e descrições de acessibilidade.

---

## Funcionalidades

| trainstatus.pt | Carril | Fonte dos dados |
|---|---|---|
| Pesquisar comboio (número + data) | **Início → Pesquisar comboio** → ecrã do comboio com origem, destino, duração, estado e todas as paragens (hora programada e prevista, "passou", suprimida) | Infraestruturas de Portugal |
| Partidas e chegadas (Partidas / Chegadas / Todos, data, hora, Passageiros / Mercadorias / Serviço) | **Estações** → quadro da estação com os mesmos filtros, "ver mais tarde" e indicador "ao vivo" | IP (com alternativa comboios.live) |
| Ocorrências recentes | **Início** e **Mais → Ocorrências** (puxar para atualizar) | trainstatus.pt (página pública) |
| Contribuições recentes | **Início** e **Mais → Contribuições** | trainstatus.pt + dispositivo |
| Comboios mais pesquisados hoje | **Início** | trainstatus.pt, ou pesquisas no dispositivo |
| Estações mais pesquisadas hoje | **Início** | trainstatus.pt, ou pesquisas no dispositivo |
| Material circulante / histórico de uma unidade | **Mais → Material circulante** → unidades em serviço agora + histórico por unidade | comboios.live + dispositivo |
| Histórico do comboio (material que o fez) | Secção **Histórico** no ecrã do comboio | comboios.live + contribuições |
| Comboios / Suprimidos / Especiais | **Mais → Comboios**, **Suprimidos**, **Especiais** (+ **Atrasados**) | comboios.live |
| Login de contribuidor (código de 10 caracteres) | **Mais → Contribuidor** | dispositivo |
| Contribuir (material circulante + estado personalizado) | **Contribuições → Contribuir** ou no ecrã do comboio | dispositivo |
| Modo escuro | **Definições → Tema** (Automático / Claro / Escuro) | — |
| Sobre, Privacidade, Contacto, Donativo | **Mais** | — |

### Novidades da versão 1.15

- **Planeador**: corrigido o transbordo para um comboio que já tinha partido da estação de origem (ex.: São Bento → Aveiro com transbordo em Campanhã).
- **Faixas no topo do Início**: avisos da app (ex.: novos horários, escritos no Supabase em `app_notices`), ocorrências que um colaborador pôs no topo, o alerta ferroviário mais recente da IP e a versão nova da app. Cada uma fecha-se com o X e não volta. Ordem: greve > aviso > ocorrência > IP.
- **Sininho** ao lado das Definições: histórico de notificações dos últimos 30 dias (só no telemóvel). Os comboios seguidos ficam numa linha por comboio e dia, com o pormenor (paragens, subidas do atraso) por baixo. Ponto quando há notificações por ver; botão "Limpar".
- **Lembretes das viagens guardadas** configuráveis: na véspera (hora à escolha) e no próprio dia (1, 2, 3 ou 6 h antes, ou não).
- **Alertas da IP por notificação (push, Firebase)**: o Supabase lê a página de alertas ferroviários da IP (a mesma do ecrã "Alertas") a cada 5 min e, quando há um alerta novo, envia-o por tópico (sem guardar nenhum identificador do telemóvel). Definições: "Notificar alertas novos" e "Guardar no sininho".
- **Colaboradores**: ao escrever uma ocorrência, "Mostrar no topo da app" até ao fim do dia, 12, 24 ou 36 h. O autor pode tirá-la do topo antes (ícone do pin na lista de ocorrências).
- **Mapa**: a vinheta do comboio desliza para cima e mostra o horário resumido; o percurso fica destacado (feito esbatido, por fazer forte) com as paragens, e o resto da rede fica discreto. A vinheta da estação tem Partidas | Chegadas, a linha de cada comboio à direita, mais comboios ao deslizar, um ícone para ir ao comboio no mapa e o nome da estação abre as partidas e chegadas. Centrar um comboio ou estação usa o centro da parte visível do mapa.
- **Página do comboio**: por omissão sem estações sem paragem nem cruzamentos (interruptores para os mostrar); com mais de 8 paragens mostra a partida, as 2 antes e depois da posição e o destino, com "Ver mais X paragens".
- **Página da estação**: em "agora", "Ver comboios anteriores" acrescenta por cima os da última hora (esbatidos, com "Partiu +7 min").
- **Especiais e históricos**: a lista mostra também os que já circularam hoje e os previstos (quadros da IP), não só os que estão a circular. O percurso na via métrica do Vouga (ex.: Aveiro → Águeda) deixa de ficar em linha reta.
- **Apresentação e tutorial** atualizados (sininho, faixas, mapa, notificações).
- **Fotos das estações**: até 5 por estação (deslizar, com autor e licença de cada uma); mais estações com foto (categoria da Commons e fotos geolocalizadas a rever); sem foto, um minimapa.
- **Atualizações sem a Play Store**: a app vê uma vez por dia se há versão nova (Mais → Atualizações, no fundo, e faixa no Início), descarrega o APK do GitHub, confirma o SHA-256 e abre o instalador do Android. Página de download: `https://jojoferr666.github.io/CarrilPT-Android/app/`.

#### O que tens de fazer para a 1.15

0. **Antes de copiar o zip, apaga a pasta `app/src`** (ficheiros antigos que ficam para trás partem o build).

1. **Supabase → SQL Editor**, por esta ordem: `supabase/15_avisos.sql` (avisos da app, ocorrências no topo, alertas da IP e agendamento `carril-avisos-ip`; se já o tinhas corrido, corre outra vez) e `supabase/16_fotos.sql` (várias fotos por estação). Nota: no briefing estavam como 15/19/20 separados; ficaram juntos no `15_avisos.sql`.
   Verificar uns 10 min depois: `select count(*), max(first_seen) from ip_alerts;` e `select * from app_banners();`.
2. **Aviso dos novos horários** (13 a 27 de dezembro), no SQL Editor:
   ```sql
   insert into app_notices (id, kind, title, body, url, start_date, end_date) values
     ('horarios-2026-12', 'horarios', 'Novos horários da CP',
      'Novos horários desde 13 de dezembro. A CarrilPT já os usa.',
      'https://www.cp.pt', '2026-12-13', '2026-12-27');
   ```
3. **GitHub → Actions → "Fotos das estações" → Run workflow** (depois do `16_fotos.sql`). Fotos a rever:
   `select station_code, file, page_url from station_photos where not approved;` e aprovar com
   `update station_photos set approved = true where file = '...';`. No `tools/station_photos_overrides.csv`
   podes pôr várias linhas por estação; `-ficheiro.jpg` exclui uma foto e `-` deixa a estação sem foto.
4. **Firebase (notificações dos avisos da IP)** — ver "Firebase passo a passo" abaixo.
5. **Chave de assinatura e publicação** — ver "Atualizações sem a Play Store" abaixo.

#### Firebase passo a passo

1. [console.firebase.google.com](https://console.firebase.google.com) → **Adicionar projeto** → nome `CarrilPT` → Google Analytics pode ficar desligado.
2. No projeto → ícone **Android** ("Adicionar app") → nome do pacote **`pt.carril.app`**, alcunha `CarrilPT` (o SHA-1 não é preciso) → **Registar app** → **Descarregar google-services.json**. Os passos seguintes do assistente (SDK) já estão feitos no projeto: salta-os.
3. Põe o ficheiro em **`app/google-services.json`** (está no `.gitignore`: não vai para o GitHub). No Android Studio: *Sync* e *Run*. Em Definições → Avisos da IP deixa de aparecer "ainda não estão ativas".
4. **GitHub → Settings → Secrets → Actions → New repository secret** `GOOGLE_SERVICES_JSON` = o conteúdo inteiro do ficheiro (para a Action "Publicar versão").
5. Firebase → ⚙ **Definições do projeto → Contas de serviço → Gerar nova chave privada** → fica um ficheiro `.json`. É uma chave secreta: guarda-a fora do projeto e nunca a ponhas no GitHub nem na app.
6. **Supabase CLI** (no PC, na pasta do projeto):
   ```bash
   npx supabase login
   npx supabase link --project-ref <ref>          # o <ref> é o abcdefgh de https://abcdefgh.supabase.co
   openssl rand -hex 32                          # gera o segredo do push (copia o resultado)
   npx supabase secrets set CARRIL_PUSH_SECRET=<segredo> FIREBASE_SERVICE_ACCOUNT="$(cat /caminho/chave-firebase.json)"
   npx supabase functions deploy push-avisos --no-verify-jwt
   ```
   (No Windows/PowerShell: `$env:FB = Get-Content -Raw C:\caminho\chave-firebase.json` e `npx supabase secrets set FIREBASE_SERVICE_ACCOUNT="$env:FB"`.)
   Alternativa sem CLI: Supabase → **Edge Functions → Deploy a new function → Via Editor**, nome `push-avisos`, cola `supabase/functions/push-avisos/index.ts`, desliga **Verify JWT**; e em **Edge Functions → Secrets** cria `CARRIL_PUSH_SECRET` e `FIREBASE_SERVICE_ACCOUNT`.
7. **Vault** (SQL Editor), com o mesmo segredo do passo 6:
   ```sql
   select vault.create_secret('https://<ref>.supabase.co', 'carril_project_url');
   select vault.create_secret('<segredo>', 'carril_push_secret');
   ```
8. **Testar**: com a app instalada (compilada com o `google-services.json`) e "Notificar alertas novos" ligado:
   ```sql
   insert into ip_alerts (link, title, summary, rail)
   values ('https://www.infraestruturasdeportugal.pt/teste-carrilpt', 'Teste CarrilPT', 'Notificação de teste', true);
   select status_code, content from net._http_response order by created desc limit 3;  -- 200 = enviado
   delete from ip_alerts where link = 'https://www.infraestruturasdeportugal.pt/teste-carrilpt';
   ```
   A notificação chega em segundos. Erro 401 = segredo diferente entre o Vault e a função; 500 "falta FIREBASE_SERVICE_ACCOUNT" = segredo da função em falta.

**Privacidade.** O push é por tópico (`avisos-ip-ferrovia`, `avisos-ip-todos`): a CarrilPT não guarda nenhum identificador do telemóvel. O Firebase (Google) entrega as mensagens; convém acrescentar isto à política de privacidade (`docs/privacidade.html`).

#### Atualizações sem a Play Store

O Android só instala uma versão por cima de outra se estiverem assinadas com **a mesma chave**. Até à 1.14 a app era assinada com a chave de debug do teu PC; a partir da 1.15 usa uma chave fixa.

1. **Criar a chave** (uma vez, fora da pasta do projeto):
   ```bash
   keytool -genkeypair -v -keystore carrilpt-release.jks -alias carrilpt -keyalg RSA -keysize 4096 -validity 10000
   ```
   Guarda o ficheiro e as passwords num sítio seguro (e uma cópia de segurança). **Se a perderes, nunca mais consegues publicar atualizações por cima.**
2. **No PC**, em `local.properties`:
   ```
   RELEASE_STORE_FILE=/caminho/para/carrilpt-release.jks
   RELEASE_STORE_PASSWORD=...
   RELEASE_KEY_ALIAS=carrilpt
   RELEASE_KEY_PASSWORD=...
   ```
3. **No GitHub** (Secrets → Actions): `KEYSTORE_BASE64` (o ficheiro em base64: `base64 -w0 carrilpt-release.jks`; no Windows `[Convert]::ToBase64String([IO.File]::ReadAllBytes("carrilpt-release.jks"))`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`carrilpt`) e `KEY_PASSWORD`.
4. **Publicar**: Actions → **"Publicar versão"** → *Run workflow* → escreve as novidades (uma por linha). Cria a Release `v1.15` com o APK e atualiza `docs/app/version.json`. A página `…/CarrilPT-Android/app/` passa a mostrar a versão e o botão de download; as apps instaladas veem a versão nova no dia seguinte (ou logo em Mais → Atualizações → Procurar).
5. **Quem tem a 1.14** (assinada com outra chave) tem de **desinstalar uma vez** e instalar a 1.15 da página; daí para a frente atualiza por cima. Favoritos e viagens guardadas perdem-se nessa desinstalação.
6. **Links diretos na app (assetlinks)**: a impressão digital passa a ser a da chave nova: `keytool -list -v -keystore carrilpt-release.jks -alias carrilpt` → linha SHA256.
7. **Versões seguintes**: sobe `versionCode` e `versionName` em `app/build.gradle.kts` e corre de novo "Publicar versão".

### Novidades da versão 1.14

- **Pontualidade** é uma aba principal (Início · Pontualidade · Mapa · Viagens · Mais) e substitui a aba Estações. Mostra a rede agora, histórico de 7/30/90 dias, pontualidade por serviço, por hora prevista e por dia da semana, e as estações com mais atrasos. A "Fiabilidade" sai do menu Mais e fica acessível a partir desta aba.
- **Regra única de atraso**: a horas até 5 min, moderado 6–15 (amarelo), elevado 16–30 (laranja), severo mais de 30 (vermelho). O mapa distingue os 4 níveis e a legenda foi atualizada. As métricas no Supabase usam a mesma regra.
- **Comboio**: um só cartão de pontualidade (30 dias): % de dias que chegou ao destino a horas, atraso médio à chegada, "9 em 10 dias até", % de paragens a horas, a chegada ao destino dia a dia, os dias da semana, a distribuição de todas as paragens e onde mais atrasa.
- **Gráficos tocáveis**: tocar numa barra (dia, hora, dia da semana, categoria de atraso) mostra o detalhe por baixo do gráfico.
- **Chegada ao destino**: o tempo real costuma parar pouco antes da última estação. Passa a ficar gravada uma chegada estimada com o último atraso conhecido (só se o comboio foi visto até 30 min antes do destino), também para os 90 dias anteriores. Melhora as estações terminais (ex.: São Bento) e as probabilidades de transbordo nessas estações.
- **Estação**: o separador "Serviços" passa a "Informações", com fotografia da Wikimedia Commons (autor e licença) e a pontualidade da estação nos últimos 7 dias. No quadro de partidas, "parte" é substituído por um ícone ↗.
- **Mapa**: ao tocar numa estação aparecem só os próximos 4 comboios.
- **Fertagus pela Infraestruturas de Portugal**: a API da LiveTagus passou a ser só para o site deles (e o README deles pede que não se use). O Supabase pede agora à IP, de 2 em 2 minutos, o estado de cada comboio da Fertagus em circulação e a app lê-o do Supabase (`fertagus_live`). A IP só diz se o comboio já passou em cada estação; a hora de passagem é a do primeiro pedido em que aparece passada (precisão de cerca de 1 min). Comboios sem dados recentes aparecem pelo horário, a cinzento, "sem tempo real". A composição e os números dos comboios vêm dos ficheiros públicos do projeto LiveTagus no GitHub (MIT).
- **Aba Pontualidade**: gráfico "Dia a dia", com um ponto por dia.
- **Partilhar um comboio**: o texto de partilha da página do comboio traz um link "Segue em direto". Abre na app (se instalada) ou numa página web com um minimapa (traçado, estações e posição estimada do comboio), as paragens, as horas com atraso e a paragem seguinte, atualizada a cada 30 segundos. Nas viagens partilhadas, o minimapa mostra a posição que a app do viajante envia.
- **Pesquisa do Início**: Favoritos (comboios e estações) logo abaixo de Recentes.
- **Viagens**: probabilidade de chegar a horas ao destino e de apanhar cada transbordo, a partir dos últimos 90 dias.
- **A minha viagem → Partilhar em direto**: cria um link que mostra o comboio, a próxima paragem, o atraso e a chegada prevista. Quem tiver a app abre-o na app; os outros veem uma página web. A partilha termina quando a paras ou uma hora depois da chegada. Não envia a localização do telemóvel, só a do comboio.

#### O que tens de fazer para a 1.14

0. Se copiaste o zip por cima do projeto, apaga `app/src/main/java/pt/carril/app/ui/station/StationsScreen.kt` (já não existe na 1.14 e impede o build).

1. **Supabase → SQL Editor**: corre, por esta ordem, `supabase/09_pontualidade.sql`, `supabase/10_fotos.sql`, `supabase/11_partilha.sql`, `supabase/12_chegadas_partilha.sql` (refaz os resumos dos 90 dias e agenda `carril-chegadas`, 04:20 UTC) e `supabase/13_minimapa.sql` (coordenadas e traçado para o minimapa dos links) e `supabase/14_fertagus_ip.sql` (Fertagus pela IP; desliga o pedido à LiveTagus). O primeiro preenche os resumos dos últimos 90 dias (pode demorar um ou dois minutos) e agenda o resumo noturno (`carril-pontualidade`, 04:45 UTC). O terceiro agenda a limpeza das partilhas (`carril-partilhas`).
2. **GitHub → Actions → "Fotos das estações" → Run workflow** uma vez. Depois corre sozinha aos domingos. Se uma estação ficar com a foto errada, indica o ficheiro certo em `tools/station_photos_overrides.csv` (`codigo,ficheiro`).
3. **Página das partilhas**: em `docs/v/config.js` coloca o mesmo `SUPABASE_URL` e a mesma chave **anon** de `local.properties` (nunca a service_role). A página fica em `https://jojoferr666.github.io/CarrilPT-Android/v/` com o GitHub Pages ligado à pasta `docs`.
4. **Abrir o link diretamente na app (opcional)**: o Android só abre o link na app sem perguntar se existir `https://jojoferr666.github.io/.well-known/assetlinks.json`. Esse ficheiro tem de estar no repositório `jojoferr666.github.io` (o site raiz, não o deste projeto) e precisa da impressão digital SHA-256 do certificado com que assinas a app (Android Studio → Gradle → `signingReport`, ou Play Console → Integridade da app). Sem ele o link abre a página web, que funciona na mesma.

### Novidades da versão 1.13.4

- Rede ferroviária publicada no GitHub: a Action "Publicar rede ferroviária" pede-a ao Overpass uma vez por semana e guarda-a no release `rede`. A app descarrega esse ficheiro (~2 MB) e só recorre ao Overpass se falhar.
- A minha viagem: durante um transbordo, à espera do comboio seguinte, a barra de progresso da notificação fica parada no ponto do transbordo.
- Material circulante: volta a lista de unidades só para a UQE 3500 (Fertagus 3501–3518 e 3551–3568; Linha da Azambuja 3519–3530 e 3569–3580) e a UDD 0450 (0459 e 0461 amarelas, as restantes azuis).
- Material circulante: "Em serviço" passa a mostrar as unidades do arquivo na rede (trainstatus + contribuições) sem ser preciso abrir cada comboio; "Recentes" recebe uma linha por unidade e já não fica cortada em 500 registos / 100 unidades.

### Novidades da versão 1.13.3

- Material circulante: retirada a lista de unidades por operador. O desenho vem da série (pelo número) e do operador do comboio: CP, Captrain ou Medway (ex.: a 5628 num IC da CP aparece com carruagens da CP).
- Nova escolha "LOC 2600" (locomotiva isolada) nas contribuições; "isolada" no registo também a escolhe.
- O atraso no cabeçalho do comboio usa as mesmas cores do resto da app (15 min ou mais a vermelho).

### Novidades da versão 1.13.2

- Percursos pela via: a rede passa a incluir as ligações entre as duas vias de uma linha dupla. Sem elas, o caminho mais curto podia dar a volta a Lisboa (ex.: 95205 Entroncamento → Vilar Formoso). A rede é descarregada de novo na primeira abertura.
- Novo servidor alternativo para descarregar a rede (os dois anteriores falhavam).
- Percursos reais muito voltados já não são rejeitados (ex.: Barreiro → Lisboa pela ponte, invertendo no Pinhal Novo; Linha do Norte → Oeste por Alfarelos).
- Mercadorias: o desenho vem da série da unidade e do operador do comboio (ex.: 1552 num Captrain → LOC 1550 Captrain + contentores; "isolada" → só a locomotiva).

### Novidades da versão 1.13.1

> **SQL novo:** corre `supabase/08_correcoes.sql` no SQL Editor (depois do 07).

- Atrasos de 24 h por troca de dia no tempo real corrigidos ao gravar e nos dados já guardados (ex.: comboio 16049).
- Ocorrências do trainstatus: separadas uma a uma, sem o texto seguinte da página, e sem repetições em dias seguidos.
- Mercadorias: percursos sem desvios absurdos (ex.: 95205 já não passa por Lisboa) e desenho padrão do operador quando não há o da série (Captrain, Medway).
- "Ocultar registo do trainstatus" passou para o fim da página do comboio.
- Mapa: atraso até 4 min de novo a verde.
- "Por modelo" sem Takargo, Continental, IP, vapor e histórico.
- Definições → A minha viagem → "Sons da CarrilPT": anúncio da CP e apito, ou os sons do telemóvel.
- Alertas da IP: mostram desde quando a app os vê (a IP não publica a data).

### Novidades da versão 1.13

> **SQL novo:** corre `supabase/07_material.sql` no SQL Editor do Supabase (depois do 01 ao 06). Não há mudanças em `docs/`.
> O arquivo automático de todos os comboios do trainstatus fica **desligado**: liga-o só depois de teres autorização do trainstatus (as duas linhas estão no fim do 07).
> Tamanho da base de dados (limite gratuito: 500 MB): `select pg_size_pretty(pg_database_size(current_database()));`

- **Notificações**: a de "A minha viagem" é igual à de seguir o comboio atual (próxima paragem, atraso, rota, linha, ocupação, chegada prevista e transbordo), com os botões "Saí do comboio", "Entrei no …" e "Parar viagem". Som standard: anúncio da CP; alarme: apito. Os canais de som são novos (os ajustes de som e vibração voltam ao padrão).
- **Lembretes** das viagens guardadas: 3 h antes (todas) e 24 h e 30 min antes para reservar o IC.
- **Mapa**: filtros "Os que sigo" e "A minha viagem"; mercadorias e serviço aparecem com a posição estimada pelo horário da IP (marcador vazado); percursos de mercadorias pela via, e os troços sem via conhecida a tracejado.
- **Atrasos**: o do comboios.live em toda a app (o da IP só sem dados ao vivo). Cores iguais em todo o lado: 0–4 min sem cor, 5–14 min laranja, 15 min ou mais vermelho (o planeador mantém as suas).
- **A minha viagem**: no transbordo só passa para o comboio seguinte à hora de partida e com o GPS a andar; confirmação manual. As minhas viagens: apagar uma só viagem (toque longo).
- **Estação**: em "Todos", a hora grande é a de chegada; a de partida vai por baixo.
- **Internacionais** já não desaparecem de "Todos os comboios" depois de terminarem.
- **Material circulante**: catálogo número a número (pinturas, operador e estado), desenhos novos (incluindo mercadorias), vários modelos por serviço, contribuições em "Recentes" e "Por modelo" (com os dados de toda a rede), unidades acopladas do trainstatus separadas, registos do trainstatus ocultáveis, "9 • LOC 5600", e a página da unidade com os serviços por dia pela hora de partida.
- **Página do comboio**: cabeçalho alinhado, horas impossíveis da IP corrigidas (ex.: 00:00 na origem) e paragens longas com "aguarda N min".

### Novidades da versão 1.12

> Não há SQL novo nem mudanças em `docs/`.

- **As minhas viagens**: ícone próprio (mala) em **Mais**; tocar numa estação de "Onde entraste/saíste" abre a estação, num comboio de "Comboios mais usados" abre o comboio, e numa viagem de "Recentes" pesquisa outra vez o percurso (para hoje, a partir de agora).
- **Todos os comboios**: inclui os internacionais (Celta), que vêm da IP porque não estão no GTFS.
- **Material circulante**: separadores **Em serviço**, **Recentes** e **Por modelo** (todas as séries; em cada uma, as unidades já vistas com a última viagem e o n.º de viagens).
- **Página da unidade**: os serviços de cada dia ficam por hora de partida (mais tarde em cima) e os registos públicos mostram também a rota.

### Novidades da versão 1.11

> Não há SQL novo nesta versão. Volta a publicar `docs/privacidade.html` e `docs/termos.html` (mudaram por causa da localização).

- **A minha viagem**: na página de um comboio, "Estou neste comboio" (escolhes onde entraste e o destino, com sugestões das viagens guardadas, das estações favoritas e dos destinos habituais); numa viagem guardada, "Começar viagem" (todos os troços e transbordos).
  - Ecrã simples: próxima paragem, minutos até ao destino, atraso, linha de chegada, transbordo em risco com a alternativa e a lista de paragens com a atual destacada.
  - Notificação fixa no ecrã bloqueado; no Android 16+ é uma "atualização em direto" (barra de progresso com os troços e resumo na barra de estado). Só é atualizada quando algo muda.
  - Avisos: "Chegas a X em N min", "Próxima paragem: a tua", comboio suprimido, mudança de percurso, mudança de linha, parado muito tempo entre estações e transbordo em risco. **Alarme forte** opcional (som de alarme e vibração até "Acordei"), com os minutos nas Definições.
  - GPS só durante a viagem e depois de autorizado: confirma que vais a bordo e acerta a posição. Sem rede (túneis), continua pelo horário e pelo último atraso conhecido, e os avisos disparam na mesma. Termina sozinha à chegada.
  - Partilha em texto (como a de um comboio) e **histórico local** com estatísticas em Mais → As minhas viagens: quilómetros aproximados, tempo no comboio, estações onde entraste e saíste, comboios mais usados, pontualidade, transbordos e recordes. Sem conta; apaga-se nas Definições.
- **Seguir vários comboios** ao mesmo tempo, cada um com a sua notificação.
- **Viagens offline**: ao guardar uma viagem, o horário completo de cada comboio fica no telemóvel; o detalhe da viagem, a página dos comboios e os avisos funcionam sem rede.
- **Carregamento**: esqueletos com a forma real de cada página (estações, comboio com as secções e percursos); o botão de atualizar roda enquanto atualiza.
- **Estação**: deslizar entre Serviços, Partidas, Chegadas e Todos acompanha o dedo, como as abas principais.
- **Material circulante**: os desenhos mostram a frente do comboio (alinhados à esquerda).

#### Play Store: localização

No Play Console, em *Política e programas → Conteúdo da app*:
- **Autorizações de localização**: a app usa a localização só em primeiro plano, durante "A minha viagem" (não pede localização em segundo plano).
- **Serviços em primeiro plano**: declara o tipo *location* (A minha viagem: confirmar que o utilizador vai a bordo e acompanhar a viagem até ao destino) e *dataSync* (seguir comboios). Pode ser pedido um vídeo curto a mostrar a funcionalidade.
- **Segurança dos dados**: a localização é tratada só no telemóvel e nunca é enviada, por isso, pelas regras da Google, não conta como "recolhida". Confirma no formulário e, se preferires, declara-a como opcional, para "funcionalidade da app" e não partilhada.

### Novidades da versão 1.10

> **Atualizar o Supabase:** corre `supabase/06_limpeza.sql` no SQL Editor (depois do 01 a 05; pode ser corrido de novo).

- **Celta (Porto–Vigo)** e outros internacionais: aparecem nas partidas e chegadas das estações (vêm da IP, porque o horário GTFS da CP não os tem), com o novo filtro **Internacional**. Entram também no **planeador de viagens** (até Valença ou até onde a IP indicar), com o filtro "Internacional". Se um dia o GTFS os incluir, a app passa a usar o GTFS sem pedir nada à IP.
- **Fiabilidade da Fertagus e do Celta**: o Supabase pede o LiveTagus de 2 em 2 minutos e guarda o atraso da Fertagus em cada estação; o atraso do Celta vem da lista do comboios.live que já era pedida a cada minuto. O resumo noturno passa a incluir as categorias FT e IN.
- **Fiabilidade por dia da semana** na página do comboio e no detalhe de cada rota: só os dias em que o comboio circula e com pelo menos 3 viagens observadas; os feriados nacionais contam como domingo.
- **Carregamento mais rápido**: as páginas abrem com um esqueleto e enchem-se à medida que os dados chegam; as paragens de um comboio aparecem sem esperar pela IP (que tem no máximo 8 s); comboios e quadros já vistos abrem logo com a última versão e atualizam por cima. As ações do contribuidor aparecem de imediato (e são desfeitas se o pedido falhar).
- **Início**: o modo de pesquisa escolhido fica preenchido na cor da app; atalhos **Recentes** em Comboio, Estação e Percurso; títulos "Pesquisar", "Agora na rede" e "Alertas" maiores. Saem "Favoritos" e "mais pesquisados" do Início (os favoritos continuam em Mais → Favoritos).
- **Mapa**: o "i" da atribuição passa para o canto inferior direito.
- **Viagens**: botão "Planear viagem" na cor da app; cada viagem guardada mostra origem → destino; no detalhe, as paragens de cada troço ficam ligadas por uma linha contínua.
- **Definições → Percursos**: os tempos de transbordo e os avisos ao seguir uma viagem passaram de Mais para as Definições.
- **Comboio**: interruptor "Mostrar estações sem paragem".
- **Estação**: desliza para a esquerda/direita para mudar entre Serviços, Partidas, Chegadas e Todos.
- **Material circulante**: resumo das unidades em serviço, barra por família, cartões por família com o desenho (tocar filtra a lista) e o desenho de cada unidade nas listas. A pesquisa, "Em serviço agora" e "Vistas recentemente" ficam como estavam.
- **Base de dados**: o registo das tarefas do cron fica só 7 dias (era a tabela que mais crescia); o tempo real em bruto fica 90 dias (o atraso por estação na página do comboio passa a usar 90 dias).
- **Segurança**: a sessão do contribuidor fica cifrada (Android Keystore) e fora das cópias de segurança; limites de tamanho nas unidades, no modelo e nas ocorrências (também na base de dados); cada contribuidor só altera ou apaga o que publicou; as notificações só podem abrir ecrãs de viagem; na vista dos avisos da CP, links para fora do site da CP abrem no browser.
- **Privacidade e termos**: política de privacidade completa (`docs/privacidade.html`) e termos de utilização (`docs/termos.html`) para publicar no GitHub Pages, e ecrã novo **Mais → Termos de utilização**. Saiu o servidor Overpass maps.mail.ru. As viagens guardadas com mais de 30 dias são apagadas ao abrir a app.

### Novidades da versão 1.9

- **Percurso** (Início → Pesquisar → Percurso): estação de origem e de destino (com botão de inverter), dia e "Partir depois das" (por defeito agora; num dia futuro, todo o dia). Só mostra comboios de passageiros.
- **Resultados** com ordem (partida mais próxima / mais tardia, viagem mais curta / mais longa) e filtros por tipo de comboio (AP, IC, IR, R, U, Fertagus; os escolhidos sozinhos ou combinados) e por n.º de transbordos (0, 1, 2, 3+).
- **Transbordos** calculados no telemóvel a partir do horário planeado, com tempo mínimo (5 min, de 1 a 30) e espera máxima (120 min, de 30 a 240) em Mais → Definições de percurso. Funciona com comboios que passam a meia-noite, com transbordos para comboios do dia seguinte e nas noites de mudança de hora.
- **Detalhe da viagem**: cada troço com as paragens e a linha planeada, o transbordo com o tempo de espera e, hoje, o estado em tempo real (ligação OK, apertada ou em risco). Se um transbordo deixar de dar, mostra a próxima ligação possível.
- **Seguir viagem**: notificações antes de cada partida, à chegada à estação de transbordo e quando um transbordo fica em risco (com alternativa).
- **Viagens guardadas** (separador Viagens e Mais → Viagens guardadas), só no telemóvel. Avisa se o horário de uma viagem guardada mudar.
- **Barra com 5 separadores**: Início, Estações, Mapa, Viagens, Mais.
- **Ocorrências no dia certo**: uma ocorrência abre o comboio no dia em que foi publicada, e a página de um comboio só mostra as ocorrências desse dia.
- **Percurso do dia**: quando a IP indica que um comboio termina (ou começa) antes do que diz o horário da CP, a página do comboio avisa e risca as paragens que não se fazem. Se o tempo real mostrar o comboio para lá desse ponto, vale o tempo real.
- **Correção**: a Supabase devolve no máximo 1000 linhas por pedido; a app passou a pedir página a página (nos dias úteis faltavam comboios na lista do dia).
- **Supabase**: corre o novo `supabase/05_percursos.sql` (horário completo do dia para os percursos) e, se ainda não o fizeste, o `04_trainstatus.sql` corrigido.

### Novidades da versão 1.8

- **Animação de abertura** (`res/raw/abertura.mp4`): ao abrir a app passa a animação do ícone a montar-se; a app carrega o Início por baixo, por isso aparece já completo. Toque para saltar. Não há animação quando a app abre a partir de uma notificação ou de um widget.
- **Som da abertura** pode ser desligado em Definições → Abertura (fica sempre em silêncio com o telemóvel em silêncio ou a vibrar).
- **Novo indicador de carregamento**: um ponto ao vivo que emite ondas, em vez do círculo a rodar.
- **Primeira abertura**: apresentação com ecrãs da app e, no fim, a opção de ver um tutorial que destaca as zonas da app passo a passo. Pode-se saltar a qualquer momento. Ambos estão em Mais ("Ver tutorial", "Ver apresentação").
- **Som próprio nas notificações** do comboio seguido (`res/raw/notificacao.ogg`). Usa um canal novo ("Alertas do comboio seguido"); o antigo é apagado.
- A página de cada comboio mostra também as ocorrências que o trainstatus tem agora e o arquivo ainda não guardou.

### Novidades da versão 1.7.2

> **Atualizar o Supabase:** corre `supabase/04_trainstatus.sql` no SQL Editor (depois do 01, 02 e 03). Substitui a versão da 1.7.1 e pode ser corrido de novo.

- **Arquivo do trainstatus.pt no Supabase**, só com o que o site mostra sem login (a 1.7.1 tentava ler listas que exigem conta e não guardava nada):
  - **Ocorrências:** de 10 em 10 minutos o Supabase lê a página inicial do trainstatus e guarda a ocorrência em destaque, com o dia (o site não mostra a hora).
  - **Unidades:** quando alguém abre um comboio sem unidade guardada, a app pede ao Supabase que veja a página pública desse comboio; o que lá estiver fica guardado para todos. Cada comboio é visto no máximo de 30 em 30 minutos.
  - É o Supabase que lê o trainstatus, por isso ninguém consegue gravar dados inventados pela chave pública. A app não usa nenhuma conta do trainstatus.
- **Ocorrências:** uma só lista (CarrilPT + trainstatus), do mais recente para o mais antigo. As da CarrilPT mostram dia e hora; as do trainstatus, o dia.
- **Histórico de unidades:** a página do comboio mostra as unidades que o fizeram, dia a dia; a página da unidade mostra os serviços que fez.

### Novidades da versão 1.7

> **Atualizar o Supabase:** volta a correr `supabase/01_schema.sql` (fiabilidade por rota, só CP) e `supabase/03_contribuidor.sql` (hora de partida nas unidades) no SQL Editor. Ambos podem ser corridos de novo sem perder dados.

- **Fiabilidade por rota:** nova página em Fiabilidade → "Por rota", com pesquisa, 7/30/90 dias, filtro por tipo de serviço e ordenação; cada rota abre a lista de comboios com a pontualidade de cada um.
- Fiabilidade só para comboios de passageiros da CP (sem mercadorias, serviço nem Fertagus).
- **Contribuições públicas:** ocorrências mostram dia e hora; o histórico de unidades mostra o dia e a hora de partida de cada serviço, do mais recente para o mais antigo.
- **Estação:** vista de painel ao estilo dos painéis da IP (botão no topo); a hora atualizada aparece em grande e a hora base riscada; nova secção "Na estação" com os serviços em grelha.
- **Mapa:** selecionar uma estação centra o mapa nela; tocar no mini-mapa de um comboio abre sempre o separador Mapa.
- Mapa de percurso também para comboios de mercadorias e serviço.
- Tocar no separador já aberto (Início, Estações, Viagens, Mais) volta ao topo.
- **Notificações** redesenhadas: título com destino, próxima paragem e hora, até três linhas quando abertas; passagens em estações substituem a anterior.
- **Cor dos botões:** escolhe entre verde-azulado (predefinida), azul, violeta ou rosa em Definições.
- Corrigidos atrasos errados nos comboios Fertagus (ex.: "+7 h 49 min").
- Novas páginas Sobre e Privacidade; removidos "Último erro" e "Sobre esta versão".

### Novidades da versão 1.6.2

- Fertagus: composição (curta, 4 carruagens; longa, 8) e ocupação prevista, como no LiveTagus; ao fim de semana e feriados, 4 carruagens e sem ocupação prevista. Posição por GPS quando o LiveTagus a tem, e o aviso "posição estimada" só aparece quando não tem.
- Mapa: a seta mostra a direção mesmo quando a fonte não a envia (calculada pelo movimento); parado numa estação fica um ponto.
- Ao tocar num comboio no mapa: "Em viagem · próxima Aveiro" e "A chegar a Aveiro", em vez da última estação por onde passou.
- A lista "Em circulação" inclui a Fertagus (contava no início, mas não aparecia na lista).
- Urbanos do Porto até Aveiro deixaram de aparecer como urbanos de Coimbra no filtro do mapa (classificados pela numeração da CP).
- Início: saem os botões "Mapa", "Ver no mapa" e "Avisos IP e CP" (o mapa está na barra de baixo e os avisos logo abaixo).

### Novidades da versão 1.6

- **Fertagus**: deixaram de aparecer todos os comboios do dia "em circulação". O LiveTagus devolve o dia inteiro (incluindo comboios de ontem nunca marcados como passados); agora só contam os que estão dentro da janela do horário, e os atrasos só dos que circulam.
- **Contribuidor CarrilPT** (conta exclusiva, no teu Supabase): com sessão iniciada, na página de cada comboio indicas a **unidade** que fez o serviço nesse dia (escolhes o modelo — já vem pré-escolhido o habitual — e escreves o número, ex.: 0457) e escreves **ocorrências**. Toda a gente vê as unidades e ocorrências na app; a página de cada unidade mostra os serviços que lhe atribuíste.
- Saíram as contribuições locais e as do trainstatus.pt; continua a leitura da unidade pública do trainstatus.pt quando não há indicação do contribuidor.
- **Mais**: saem "Contribuições" e "Comboios especiais"; entra **Favoritos** (comboios e estações com a estrela).
- Página do comboio: voltam as estações técnicas/subestações (úteis para os cruzamentos, ex.: Amieira na Linha do Oeste), marcadas como "técnica"; deixou de aparecer "sem paragem" em cada estação.
- **Mercadorias e serviço**: o trajeto no mapa segue a via (as paragens que não são estações de passageiros são procuradas pelo nome no OpenStreetMap) em vez de linhas retas.
- **Estação**: nova aba **Serviços** (antes de Partidas/Chegadas/Todos) com os comboios de passageiros do dia, quantos comboios de **mercadorias e serviço** lá passam e os **equipamentos** da estação segundo a IP (bilheteira e horário, máquinas de bilhetes, acesso a mobilidade reduzida, WC, WC adaptado, sala de espera, estacionamento, táxis, autocarros, metro…).
- Quadro **a partir de agora**: os comboios atrasados que, pelo horário, já deviam ter passado continuam a aparecer enquanto, pela **hora prevista**, ainda não passaram (a hora prevista aparece por baixo da do horário).

**Para atualizar a partir da 1.5:**
1. No SQL Editor do Supabase corre o novo ficheiro **`supabase/03_contribuidor.sql`** (cria as tabelas de unidades e ocorrências, com regras de segurança: todos leem, só o contribuidor escreve).
2. **Desliga os registos públicos**: Supabase → *Authentication* → *Sign In / Providers* → desliga **"Allow new users to sign up"** (assim ninguém cria contas; só tu).
3. **Cria a tua conta**: *Authentication* → *Users* → *Add user* → *Create new user* → email e palavra-passe à tua escolha, com **Auto Confirm User** ligado. Copia o **UID** que aparece na lista.
4. No SQL Editor regista-a como contribuidor (troca o UID e o nome):
   ```sql
   insert into carril_contributors (user_id, name)
   values ('COLA-AQUI-O-UID', 'O teu nome')
   on conflict (user_id) do update set name = excluded.name;
   ```
5. Na app: **Mais → Contribuidor CarrilPT** → email e palavra-passe. A palavra-passe não fica guardada; o telemóvel guarda apenas a sessão (que se renova sozinha).

A conta do trainstatus.pt não é usada pela app. Não ponhas a palavra-passe em ficheiros do projeto nem no GitHub.

### Novidades da versão 1.5

- **Fertagus pelo LiveTagus**: posições (GPS real da TML quando existe, senão estimadas), atrasos, horas previstas e supressões vêm de `api.livetagus.pt` (os mesmos pedidos da página livetagus.pt/mapa). O comboios.live deixou de ser usado para a Fertagus. A Fertagus **não tem métricas de fiabilidade**.
- **Horários da Fertagus no Supabase**: o workflow diário carrega também o GTFS oficial da Fertagus. Os números dos comboios (ex.: 14000) vêm dos horários públicos do LiveTagus.
- **Unidade do TrainStatus**: a página do comboio mostra a unidade contribuída pela comunidade no trainstatus.pt (ex.: "0457" no 6412), com imagem. Leitura da página pública, sem sessão iniciada.
- Página do comboio: a **linha** (plataforma) fica alinhada à direita, na linha do nome da estação; deixou de aparecer "Passou" (basta o cinzento e a linha preenchida); **ocupação** atualizada a cada minuto e mostrada mesmo sem posição em tempo real; subestações e pontos técnicos deixaram de aparecer nas estações sem paragem.
- **Percurso percorrido / por percorrer** num traço contínuo sobre o traçado do GTFS, cortado na posição do comboio (sem falhas entre troços).
- Mapa: filtros **Urbanos Porto**, **Urbanos Coimbra** e **Urbanos Lisboa**.
- Quadro "Ambos": um comboio que chega e parte da estação (ex.: IC/AP em Aveiro) aparece **numa só linha** ("Chega 10:12 · parte 10:14").
- Rede ferroviária **só de Portugal** (cortada na fronteira; já não continua para Tui nem Badajoz) e estimativa do **n.º de vias** revista (entre-eixos ≤ 14 m, ignora resguardos curtos, mais amostras). A cache da rede é renovada automaticamente.
- **Definições → Último erro**: se a app fechar, o detalhe técnico fica guardado no telemóvel para o copiares e reportares.

**Para atualizar a partir da 1.4.1:** volta a correr `supabase/01_schema.sql` no SQL Editor do Supabase (acrescenta a coluna `agency` e atualiza funções), depois corre o workflow **GTFS → Supabase** em GitHub → Actions → "Run workflow" (não é preciso mudar segredos). O `02_realtime.sql` não mudou.

### Novidades da versão 1.4.1

- **Tempo real só do comboios.live**; o feed GTFS-RT (worker) passa a ser usado apenas pela recolha no Supabase (fiabilidade e suprimidos).
- **Quadros das estações**: comboios de passageiros pelo **horário GTFS** (com a linha prevista) e **mercadorias e serviço pela IP**; se a IP falhar, aparece um aviso em vez de os comboios desaparecerem. Estações que no GTFS estão juntas com outra (ex.: Aveiro-Vouga → Aveiro) usam a estação vizinha, só com os comboios da mesma linha.
- **Horário de cada comboio** pelo GTFS, completado pela IP (paragens feitas, horas previstas, supressões).
- **Depois da meia-noite**: as paragens de comboios que partiram na véspera aparecem no início do dia seguinte (quadros, serviços da estação, "Todos os comboios"), abrindo sempre o comboio do dia em que partiu.
- **Suprimidos do dia**: a recolha junta os do feed GTFS-RT e os do comboios.live.
- **N.º de vias** calculado pela geometria (vias paralelas), já não aparece tudo como via única.
- Pesquisa de estações e cruzamentos mais leves (a app ficou mais rápida).
- **Supabase: volta a correr `supabase/01_schema.sql` e depois `supabase/02_realtime.sql`** (ver passo 2 do guia).

### Novidades da versão 1.4

- **Base de dados própria no Supabase** (opcional): horário GTFS da CP de todos os comboios do dia, recolha automática do tempo real a cada minuto e **métricas de fiabilidade** (pontualidade por comboio, por estação e por serviço). Ver "Supabase (passo a passo)".
- **Tempo real pelo GTFS-RT da CP** (feed não oficial do cp-gtfs-enhanced), com velocidade, ocupação, unidades e Fertagus do comboios.live. Escolhe a fonte em Definições → Tempo real.
- **Fertagus**: posição assinalada como estimada (a Fertagus não publica GPS).
- **Suprimidos hoje**: total acumulado do dia (com Supabase); sem Supabase, o cartão passa a dizer "Suprimidos agora".
- **Estações sem paragem** filtradas pela linha (ex.: Espinho-Vouga deixa de aparecer na Linha do Norte) e **estações técnicas do OpenStreetMap** (ex.: Amieira) no percurso e na pesquisa.
- **Cruzamentos e ultrapassagens previstos com os atrasos atuais**, incluindo em estações onde o comboio não para; indica a estação pelo horário quando o atraso a muda, a espera estimada e se o local é de via dupla.
- **Mapa: velocidade máxima e n.º de vias** de cada troço (botão de camadas), dados do OpenStreetMap/OpenRailwayMap.
- **Estações: serviços** (categorias, linhas, destinos, primeiro e último comboio) e **linha prevista** de cada comboio.
- **Todos os comboios** do dia (também os que ainda não partiram ou já terminaram), com filtros por serviço, operador e estado.
- **Paragens**: sem "Próxima paragem" em comboios suprimidos ou que ainda não partiram; "Na estação de partida · parte às HH:mm" quando já há tempo real na origem; **linha (plataforma)** prevista e usada em cada paragem.
- Percurso do comboio pelo **traçado oficial do GTFS** quando existe.

### Novidades da versão 1.3.2

- Corrigido o fecho da app ao abrir um comboio em andamento (linha "em andamento" usava um layout que não pode ser medido dentro de `IntrinsicSize`).
- Mapa em tempo real do comboio: sem linhas retas entre paragens; percurso pela via com o troço **percorrido** (linha cheia) e **por percorrer** (tracejado); botões **Comboio** (aproximado) e **Percurso** (todo o trajeto).

### Novidades da versão 1.3.1

- **Comboios que passam a meia-noite**: a página do comboio abre na data de circulação certa (ex.: o 529 que partiu ontem às 22:30 e ainda está em viagem à 00:40 é o de ontem), com tempo real, atraso e seguimento associados a essa data. Usa a data de circulação do comboios.live e, sem ela, o horário da IP do dia anterior.
- **Paragens**: hora, ponto e nome alinhados; cada estação sem paragem tem a sua linha, com um ponto mais pequeno; o comboio em andamento aparece entre as estações sem paragem que já passou e as que faltam.
- Linha de Leste: AUT 350.

### Novidades da versão 1.3

- **Material circulante** com os novos desenhos (`res/drawable-nodpi/train_*.png`) e regras por serviço: AP → CPA 4000; IC → LOC 5600 + Sorefame (Beira Alta/Baixa) ou Corail; IR Douro → LOC 1400; IR Figueira–Valença e Celta → LOC 2600 + Arco; Oeste → UDD 0450 azul; Régua–Pocinho → UTD 592; Leste (Badajoz–Entroncamento) → automotora 0350; Azambuja → UQE 3500 CP; Cascais → UQE 3250; Sintra → UQE 2400; Porto → UME 3400; restantes regionais, Algarve e Coimbra → UTE 2240. Mercadorias e serviço não mostram material.
- **Rede ferroviária real** (OpenStreetMap via Overpass, cache local 60 dias): desenhada por cima das estradas no mapa, usada para traçar o percurso do comboio pela via (e não em linha reta) e para detetar as **estações onde o comboio passa sem parar**.
- **Fluxo de paragens**: linha "em movimento" entre a última estação passada e a próxima; círculo azul vazio = em aproximação; círculo cheio = parado ou já passou.
- **Separadores com deslize** (Início, Estações, Mapa, Viagens, Mais). No Mapa, desliza-se sobre a barra de baixo.
- **Notificação** curta (ex.: "IC 520 · +4 min" / "Próxima: Aveiro ~14:32") com o logótipo CarrilPT.
- **Widget do mapa** com estilo próprio, tamanho correto em retrato e marcadores nítidos.
- **Partilha** com percurso, horas, atraso, próxima paragem e material.
- Início: "As tuas pesquisas" (comboios e estações mais pesquisados por ti). Removidas as secções que dependiam de dados do trainstatus.

### Novidades da versão 1.2

- Quadro das estações com **comboios de mercadorias e de serviço** (filtros "Todos de Mercadorias" e "Todos de Serviços" da IP).
- **Alertas ferroviários da IP** (servicos.infraestruturasdeportugal.pt/pt-pt/alertas) no ecrã Avisos e na página inicial.
- **Desenho animado da composição sempre visível** no ecrã do comboio: unidades em tempo real, contribuição, última vez vista, ou composição típica do serviço.
- Sem animação entre páginas (o mapa deixava de ficar visível por baixo).
- Widget do mapa desenhado ao tamanho real do widget (textos com o tamanho certo).

### Novidades da versão 1.1

- **Compatível com páginas de memória de 16 KB** (Android 15+): MapLibre 11.13.5, `graphics-path` 1.1.0 fixada e DataStore removido (as duas bibliotecas nativas antigas que causavam o aviso).
- **Pesquisa por estação na página inicial** (além do número do comboio).
- **"Agora na rede" corrigido**: os números são calculados a partir da mesma lista de comboios do mapa (em circulação, atrasados > 5 min, suprimidos, atraso médio e maior atraso).
- **Composição animada**: desenho de cada unidade (UTD 592, UTE 2240, UQE 2300/2400/3400/3500, Alfa Pendular, locomotivas…) a entrar no ecrã, com o modelo e o número por baixo.
- **Seguir com notificações**: notificação permanente com o atraso e a próxima paragem, e alertas quando chega/passa numa estação, quando fica imóvel fora de uma estação, quando o atraso aumenta, ou quando chega ao destino.
- **Widgets**: comboio favorito, estação favorita e mapa ao vivo.
- **Cruzamentos e ultrapassagens** no percurso (útil em via única, como a Linha do Oeste), com aviso quando o outro comboio vem atrasado.
- **Histórico de serviços de cada unidade motora**, construído também em segundo plano (a cada 15 min).
- **Linhas da rede ferroviária no mapa** e **movimento suave** dos comboios entre atualizações.
- **Avisos**: constrangimentos da IP (feed oficial) e avisos da CP.
- Janela do quadro de partidas/chegadas configurável (1 a 12 horas).
- Correção: "próxima: Coimbra-B" depois de passar Coimbra-B (o `lastStation` do comboios.live é a última estação, não a próxima).
- Novo ícone e nome CarrilPT.

### Tempo real (fusão com o comboios.live)

- **Mapa ao vivo** com todos os comboios CP e Fertagus, atualizado a cada 5/10/30 s.
- Marcadores com **seta de direção**, coloridos por **serviço** ou por **atraso** (botão de paleta).
- Filtros por serviço (Alfa Pendular, Intercidades, Regional, Urbano, Fertagus…).
- Pesquisa por número, origem, destino, unidade ou estação.
- Toca num comboio → atraso, estado ("próxima: Coimbra-B"), velocidade, ocupação, material circulante.
- **Seguir**: a câmara acompanha o comboio enquanto ele se move (desliga-se se arrastares o mapa).
- No ecrã de cada comboio: mini-mapa com o **percurso desenhado** e a posição atual + botão **Acompanhar no mapa**.
- Toca numa estação no mapa → próximos comboios com hora prevista e linha.
- O histórico de material circulante é construído automaticamente a partir dos dados em tempo real.

---

## Supabase (passo a passo)

Sem Supabase a app funciona como antes (tempo real, horários da IP, mapa, widgets, notificações).
Com Supabase ganhas: lista completa de comboios do dia, serviços das estações, linhas previstas,
cruzamentos previstos, suprimidos do dia e métricas de fiabilidade. O plano grátis chega.

1. **Criar o projeto.** Em [supabase.com](https://supabase.com) → *New project*. Região: West EU (Ireland)
   ou Central EU (Frankfurt). Guarda a palavra-passe da base de dados.
2. **Criar as tabelas.** No projeto → *SQL Editor* → *New query* → cola o conteúdo de
   `supabase/01_schema.sql` → *Run*. Depois, numa nova query, `supabase/02_realtime.sql` → *Run*
   (liga o `pg_cron` e o `pg_net` e agenda a recolha a cada minuto; no fim deve listar 3 agendamentos).
   Se der erro de extensão: *Database → Extensions* → ativa **pg_cron** e **pg_net** e corre de novo.
3. **Connection string (para carregar os horários).** Botão *Connect* (no topo) → separador
   *Connection string* → **Session pooler** → copia o URI e troca `[YOUR-PASSWORD]` pela palavra-passe.
   (A ligação "Direct" é só IPv6 e não funciona no GitHub Actions.)
4. **Segredos no GitHub.** No teu repositório → *Settings → Secrets and variables → Actions →
   New repository secret*:
   - `SUPABASE_DB_URL` = o URI do passo 3
   - `SUPABASE_URL` = *Project URL* (ex.: `https://abcdefgh.supabase.co`, em *Connect* ou *Settings → Data API*)
   - `SUPABASE_ANON_KEY` = a chave pública: *Settings → API Keys* → **Publishable key** (`sb_publishable_…`)
     ou a antiga `anon`. **Nunca** uses a *secret*/*service_role* na app.
5. **Primeira carga dos horários.** Separador *Actions* → "Carregar GTFS no Supabase" → *Run workflow*.
   Demora ~1 min. Depois corre sozinho todos os dias às 03:10 (UTC). Confirma em *Table Editor →
   gtfs_trips* (~3000 linhas).
6. **Ligar a app.** Na pasta do projeto (ao lado de `settings.gradle.kts`) abre o ficheiro
   `local.properties` (o Android Studio cria-o) e acrescenta:
   ```
   SUPABASE_URL=https://abcdefgh.supabase.co
   SUPABASE_ANON_KEY=sb_publishable_xxxxxxxx
   ```
   No Android Studio: *Sync* e *Run*. Em *Mais → Definições → Tempo real* deve aparecer
   "Base de dados (Supabase): ligada".
7. **Verificar a recolha.** Passados uns minutos, no *SQL Editor*:
   ```sql
   select count(*) from rt_stop_events;                       -- deve crescer a cada minuto
   select * from cron.job_run_details order by start_time desc limit 5;  -- estado dos agendamentos
   ```
   As métricas por dia aparecem a partir do dia seguinte (resumo às 04:30 UTC).
8. **Contribuidor (opcional).** Corre `supabase/03_contribuidor.sql`, desliga "Allow new users to sign up"
   em *Authentication → Sign In / Providers*, cria a tua conta em *Authentication → Users → Add user*
   (com *Auto Confirm User*) e regista o UID com o `insert into carril_contributors …` (ver "Novidades da versão 1.6").
9. **Arquivo do trainstatus e percursos.** Corre `supabase/04_trainstatus.sql` e `supabase/05_percursos.sql`
   (pela ordem; ambos podem ser corridos de novo).
10. **Limpeza, Fertagus, Celta e dias da semana.** Corre `supabase/06_limpeza.sql` (pode ser corrido de novo).

**Notas.** O `local.properties` não vai para o GitHub (está no `.gitignore`). O build do GitHub
Actions usa os segredos `SUPABASE_URL`/`SUPABASE_ANON_KEY`. Os projetos grátis do Supabase podem ser
pausados após 1 semana sem atividade: se isso acontecer, reativa-o no painel. Os eventos em bruto ficam
90 dias; o resumo diário fica para sempre (é pequeno); o registo do cron fica 7 dias.

**Voltar atrás.** Na app: *Definições → Tempo real → Só comboios.live*. Para parar a recolha:
`select cron.unschedule(jobname) from cron.job where jobname like 'carril-%';`. Para exportar as
métricas: *Table Editor → rt_train_days / rt_stop_events → Export to CSV*.

## Abrir no Android Studio

1. Instala o [Android Studio](https://developer.android.com/studio) (Ladybug 2024.2 ou mais recente).
2. **File → Open** e escolhe a pasta do projeto.
3. Espera pelo *Gradle sync* (descarrega as dependências na primeira vez).
4. Liga um telemóvel (com depuração USB) ou cria um emulador e carrega em **Run ▶**.

Requisitos: Android 8.0 (API 26) ou superior. Android Studio recente (Narwhal 2025.1.3 ou mais novo, por causa do AGP 8.13). JDK 17 (incluído no Android Studio).

Pela linha de comandos:

```bash
./gradlew assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
# Verificar o alinhamento de 16 KB (build-tools 35+):
# zipalign -c -P 16 -v 4 app/build/outputs/apk/debug/app-debug.apk
```

### GitHub Actions

O workflow `.github/workflows/android.yml` compila um APK a cada *push* para `main`.
Descarrega-o em **Actions → Build APK → Artifacts**.

**O "Carregar GTFS no Supabase" não correu sozinho?** Não precisas de o correr à mão todos os dias. Confirma:
- a pasta `.github` está na **raiz** do repositório (não dentro de uma subpasta como `carrilpt-android/`); se não estiver, o GitHub ignora os workflows agendados;
- o ficheiro está no ramo principal (`main`); os agendamentos só correm a partir desse ramo;
- em *Actions*, o workflow não aparece como "disabled" (o GitHub desativa agendamentos ao fim de 60 dias sem atividade no repositório).
Os agendamentos do GitHub podem atrasar 10–60 minutos; o das 03:10 UTC aparece normalmente até às ~04:00.

### Alterar a versão da app

Em `app/build.gradle.kts`, dentro de `defaultConfig`:

```kotlin
versionCode = 2        // número inteiro, tem de subir a cada publicação na Play Store
versionName = "1.1.0"  // texto que aparece em Mais, Definições e Sobre
```

Depois de alterar, carrega em **Sync Now** e volta a correr a app.

### Widgets

Mantém o dedo no ecrã principal → **Widgets** → **CarrilPT** e escolhe *Comboio*, *Estação* ou *Mapa ao vivo*.
Os widgets de comboio e de estação pedem para escolher o comboio/estação. Atualizam-se a cada 15 minutos (limite do Android), quando tocas no botão ↻, e — no caso do comboio que estás a seguir — a cada atualização do seguimento.

### Notificações

No ecrã de um comboio em circulação, toca em **Notificar** (ou no sino). A app pede permissão de notificações (Android 13+) e mostra uma notificação permanente até o comboio chegar ao destino ou carregares em **Deixar de seguir**. Os alertas configuram-se em **Definições → Comboio seguido**.

### Antes de publicar

Edita `app/src/main/java/pt/carril/app/Config.kt`:

- `CONTACT_EMAIL` — o teu email (ecrã Contacto e privacidade);
- `REPO_URL` — o endereço do teu repositório;
- `PRIVACY_URL` e `TERMS_URL` — onde publicaste `docs/privacidade.html` e `docs/termos.html`.

Em `docs/privacidade.html` e `docs/termos.html`, troca os campos assinalados (`[O teu nome]`, `[o-teu-email@exemplo.pt]`)
e publica a pasta `docs` no GitHub Pages (*Settings → Pages → Branch: main, pasta /docs*). O endereço da política de
privacidade é o que a Play Store pede.

Para a Play Store, cria uma keystore própria e configura `signingConfig` em `app/build.gradle.kts`.

---

## Arquitetura

```
app/src/main/java/pt/carril/app/
├── CarrilApp.kt / MainActivity.kt / AppContainer.kt   (arranque e injeção de dependências)
├── Config.kt                                          (URLs e email)
├── data/
│   ├── model/      Models.kt — modelos unificados (IP + comboios.live + trainstatus)
│   ├── remote/     InfraestruturasApi, ComboiosLiveApi, TrainStatusWeb (Jsoup), Http (OkHttp)
│   ├── local/      LocalStore (JSON: contribuições, histórico, pesquisas, favoritos), SettingsStore (SharedPreferences)
│   └── repo/       LiveRepository (polling só enquanto há ecrãs visíveis), RailRepository
├── ui/
│   ├── theme/      cores planas, tipografia, formas
│   ├── components/ componentes reutilizáveis (cartões, badges, estados vazio/erro, seletores)
│   ├── map/        TrainMap (MapLibre + OpenFreeMap) e ecrã do mapa ao vivo
│   ├── alerts/     avisos da IP e da CP
│   ├── follow/     botões de seguir com notificações
│   ├── home/ train/ station/ lists/ more/  ecrãs
│   └── navigation/ rotas e barra inferior
├── follow/         FollowService (serviço em primeiro plano + notificações)
├── widget/         widgets (comboio, estação, mapa), WorkManager e ecrã de configuração
└── util/           tempo/horas, leitura tolerante de JSON
```

- **UI:** Jetpack Compose + Material 3, navegação com Navigation Compose, um ViewModel por ecrã.
- **Mapa:** [MapLibre Native](https://maplibre.org) com tiles do [OpenFreeMap](https://openfreemap.org) — grátis e **sem chave de API**.
- **Rede:** OkHttp + kotlinx.serialization (leitura tolerante: números como texto, nulos e campos em falta não rebentam a app).
- **Fusão IP ↔ comboios.live:** o código de estação da CP `94-31039` corresponde ao NodeID da IP `9431039`, e o número do comboio é o mesmo nas duas fontes. É assim que o ecrã do comboio junta o horário da IP com a posição GPS.

---

## Fontes de dados e limitações (importante)

| Fonte | Endpoints | Notas |
|---|---|---|
| Infraestruturas de Portugal | `negocios-e-servicos/horarios-ncombio/{n}/{data}`, `partidas-chegadas/{nodeId}/{início}/{fim}/{tipos}`, `estacao-nome/{texto}` | Endpoints públicos usados pelo site da IP, **não documentados**. Podem mudar ou bloquear pedidos. A app recorre ao comboios.live quando a IP falha. |
| comboios.live | `/api/vehicles`, `/api/stations`, `/api/stations/{código}/arrivals`, `/api/trips/{n}` | Rotas públicas do projeto open-source. Usa intervalos de atualização razoáveis. |
| IP — alertas | `servicos.infraestruturasdeportugal.pt/pt-pt/alertas` (HTML) | Alertas ferroviários (suspensões, condicionamentos, normalizações). |
| IP — comunicados | `pt-pt/taxonomy/term/446/feed` (RSS "Alertas / Avisos / Condicionamentos") | Inclui avisos rodoviários; a app filtra os ferroviários. |
| CP — avisos | `cp.pt/avisos` | O site carrega os avisos por JavaScript; a app mostra a página numa vista web. |
| Mapa | OpenFreeMap (camada `transportation` do OpenMapTiles) | As linhas ferroviárias vêm dos dados do OpenStreetMap. |
| trainstatus.pt | página inicial e `train/{n}?date=` (HTML) | **Não existe API pública.** As ocorrências e a unidade indicada de cada comboio são lidas das páginas públicas (cache de 15 min). |
| IP — estações | `servicos.infraestruturasdeportugal.pt/negocios-e-servicos/estacoes/getServicos/{nodeId}` | Equipamentos e serviços de cada estação (o mesmo pedido da página "Estações" da IP). |
| IP — comboio | `infraestruturasdeportugal.pt/negocios-e-servicos/horarios-ncombio/{n}/{data}` | Estado de cada comboio da Fertagus em circulação, pedido pelo Supabase de 2 em 2 minutos (`14_fertagus_ip.sql`); a app lê-o do Supabase (`fertagus_live`). |
| LiveTagus (GitHub, MIT) | `raw.githubusercontent.com/simonsays16/livetagus/main/WebApp/json/…` | Números, composição e ocupação prevista dos comboios da Fertagus (ficheiros públicos do projeto). O servidor da LiveTagus (`api.livetagus.pt`) **não** é usado: é só para o site deles. |
| Fertagus | `fertagus.pt/GTFSTMLzip/Fertagus_GTFS.zip` | Horários (GTFS oficial), carregados diariamente no Supabase. |

- O **contribuidor** escreve no Supabase do projeto (`03_contribuidor.sql`); nada é enviado ao trainstatus.pt.
- Comboios de **mercadorias** só aparecem se a IP os devolver no quadro da estação.
- O tempo real cobre a **CP** (comboios.live) e a **Fertagus** (Infraestruturas de Portugal, recolhida pelo Supabase).
- Os **cruzamentos** são uma estimativa: a app procura, em cada paragem, outros comboios na mesma estação a ±6 minutos (no horário da IP). Em via dupla aparecem cruzamentos que não obrigam a esperar.
- O **histórico de unidades** só inclui o que a app viu (desde que foi instalada) e as contribuições. O histórico completo do trainstatus.pt não é público.
- **Pede autorização** aos autores do trainstatus.pt e do comboios.live antes de publicar a app numa loja. Da LiveTagus só se usam ficheiros do repositório público (licença MIT, com crédito no "Sobre").

### Rede ferroviária (OpenStreetMap)

Na primeira abertura, a app descarrega a rede ferroviária portuguesa a partir da Overpass API (pode demorar 1–2 minutos). Fica guardada em cache comprimida e é renovada a cada 60 dias. Dados © contribuidores do OpenStreetMap, licença ODbL.

## Licença

GPL-3.0 (a mesma do [cp-rt-ui](https://github.com/joaodcp/cp-rt-ui), de onde vêm algumas regras de formatação, como o número de frota das UQE). Ver `LICENSE`.

Mapa © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, tiles [OpenFreeMap](https://openfreemap.org).
Horários: Infraestruturas de Portugal. Tempo real: comboios.live. Ocorrências: trainstatus.pt.
