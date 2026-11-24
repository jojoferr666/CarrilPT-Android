# Carril 🚆

App Android (Kotlin + Jetpack Compose) que junta **todas as funcionalidades do [trainstatus.pt](https://trainstatus.pt)** com a **localização dos comboios em tempo real do [comboios.live](https://comboios.live)** ([joaodcp/cp-rt-ui](https://github.com/joaodcp/cp-rt-ui)).

Podes pesquisar um comboio, ver todas as paragens com as horas previstas e, se estiver em circulação, **ver onde está no mapa e acompanhá-lo em tempo real**.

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

### Novo: tempo real (fusão com o comboios.live)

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

## Abrir no Android Studio

1. Instala o [Android Studio](https://developer.android.com/studio) (Ladybug 2024.2 ou mais recente).
2. **File → Open** e escolhe a pasta do projeto.
3. Espera pelo *Gradle sync* (descarrega as dependências na primeira vez).
4. Liga um telemóvel (com depuração USB) ou cria um emulador e carrega em **Run ▶**.

Requisitos: Android 8.0 (API 26) ou superior. JDK 17 (incluído no Android Studio).

Pela linha de comandos:

```bash
./gradlew assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
```

### GitHub Actions

O workflow `.github/workflows/android.yml` compila um APK a cada *push* para `main`.
Descarrega-o em **Actions → Build APK → Artifacts**.

### Antes de publicar

Edita `app/src/main/java/pt/carril/app/Config.kt`:

- `CONTACT_EMAIL` — o teu email (ecrã Contacto);
- `REPO_URL` — o endereço do teu repositório.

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
│   ├── local/      LocalStore (JSON: contribuições, histórico, pesquisas, favoritos), SettingsStore (DataStore)
│   └── repo/       LiveRepository (polling só enquanto há ecrãs visíveis), RailRepository
├── ui/
│   ├── theme/      cores planas, tipografia, formas
│   ├── components/ componentes reutilizáveis (cartões, badges, estados vazio/erro, seletores)
│   ├── map/        TrainMap (MapLibre + OpenFreeMap) e ecrã do mapa ao vivo
│   ├── home/ train/ station/ lists/ more/  ecrãs
│   └── navigation/ rotas e barra inferior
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
| comboios.live | `/api/vehicles`, `/api/stations`, `/api/stats`, `/api/stations/{código}/arrivals`, `/api/trips/{n}` | Rotas públicas do projeto open-source. Usa intervalos de atualização razoáveis. |
| trainstatus.pt | página inicial (HTML) | **Não existe API pública.** As ocorrências são lidas da página; as secções carregadas dinamicamente podem não aparecer — nesse caso a app mostra os dados do próprio dispositivo. |

- As **contribuições** e o **login de contribuidor** funcionam localmente (não são enviados ao trainstatus.pt, por não existir API). Se o autor do trainstatus.pt disponibilizar uma API, basta implementá-la em `data/remote/TrainStatusWeb.kt`.
- Comboios de **mercadorias** só aparecem se a IP os devolver no quadro da estação.
- O tempo real cobre **CP e Fertagus** (o que o comboios.live disponibiliza).
- **Pede autorização** aos autores do trainstatus.pt e do comboios.live antes de publicar a app numa loja.

## Licença

GPL-3.0 (a mesma do [cp-rt-ui](https://github.com/joaodcp/cp-rt-ui), de onde vêm algumas regras de formatação, como o número de frota das UQE). Ver `LICENSE`.

Mapa © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, tiles [OpenFreeMap](https://openfreemap.org).
Horários: Infraestruturas de Portugal. Tempo real: comboios.live. Ocorrências: trainstatus.pt.
