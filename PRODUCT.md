# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Two audiences, served equally:
- **Passageiros do dia a dia** em Portugal: querem saber se o comboio vem a horas, de que linha parte e quando chega, muitas vezes de pé na plataforma ou já dentro do comboio.
- **Entusiastas ferroviários**: acompanham unidades e material circulante, cruzamentos, n.º de vias, velocidades máximas, estações técnicas, comboios de mercadorias e de serviço, e a fiabilidade dos comboios ao longo do tempo.

## Product Purpose

CarrilPT é uma app Android de comboios em Portugal (CP e Fertagus) que mostra em tempo real onde estão os comboios, os horários e atrasos por comboio e por estação, os comboios de mercadorias e de serviço, e a pontualidade histórica. Sucesso: o passageiro responde em segundos a "o meu comboio vem a horas e onde paro?", e o entusiasta encontra o detalhe que nenhuma outra app reúne.

## Positioning

Junta num só sítio fontes que hoje estão espalhadas: horários e quadros da IP, GTFS da CP e da Fertagus, posições do comboios.live, tempo real da Fertagus pelo LiveTagus e a unidade indicada no TrainStatus. Acrescenta detalhe de entusiasta (unidades, cruzamentos previstos com atrasos atuais, n.º de vias e velocidades da rede, estações técnicas), fiabilidade histórica recolhida pela própria app (Supabase) e contribuições próprias (unidade por serviço e ocorrências escritas pelo contribuidor CarrilPT).

## Operating Context

- Usada no telemóvel, muitas vezes ao ar livre na plataforma ou dentro do comboio, e também em casa para acompanhar comboios e consultar histórico.
- Fluxos principais: pesquisar comboio por número; abrir uma estação (partidas, chegadas, todos, serviços); seguir um comboio com notificações; ver o mapa em tempo real; consultar suprimidos, atrasados e fiabilidade; widgets no ecrã inicial.
- Comboios que passam a meia-noite pertencem ao dia em que partiram.

## Capabilities and Constraints

- Android nativo: Kotlin, Jetpack Compose, Material 3, MapLibre (mapas OpenFreeMap), minSdk 26, targetSdk 36. Navegação atual por barra inferior com Início, Comboios, Estações, Mapa e Mais.
- Dados: IP (horários, quadros, mercadorias/serviço, alertas, serviços das estações), Supabase (GTFS CP + Fertagus, recolha de tempo real, fiabilidade, contribuições), comboios.live (posições e ocupação CP), LiveTagus (Fertagus), TrainStatus (unidade indicada, ocorrências), OpenStreetMap/Overpass (rede, vias, velocidades).
- Fertagus não tem métricas de fiabilidade. Ocupação só existe enquanto o comboio circula.
- Destino de distribuição ainda não decidido (uso pessoal/GitHub ou Google Play).

## Brand Commitments

- Nome: CarrilPT. Pacote `pt.carril.app`.
- Pedido explícito do autor: design moderno e minimalista, **sem gradientes**.
- Textos em português de Portugal.

## Evidence on Hand

- Dados reais disponíveis por API (horários, posições, serviços das estações da IP). Não existem utilizadores, avaliações, testemunhos nem números de uso: não inventar.

## Product Principles

1. A resposta do passageiro vem primeiro; o detalhe do entusiasta está a um toque, nunca no caminho.
2. Dizer de onde vem cada dado quando a fonte importa (tempo real, estimado, horário, contribuição).
3. Tempo real honesto: distinguir o que é medido do que é previsto ou estimado.
4. Um comboio é do dia em que partiu, mesmo depois da meia-noite.

## Accessibility & Inclusion

Leitura ao sol e em movimento: texto grande o suficiente, contraste alto, alvos de toque de 48 dp, estados que não dependem só da cor (ex.: atraso com número, não só laranja).
