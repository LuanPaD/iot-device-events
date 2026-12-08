# IoT Device Events

[![CI](https://github.com/LuanPaD/iot-device-events/actions/workflows/ci.yml/badge.svg)](https://github.com/LuanPaD/iot-device-events/actions/workflows/ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Java](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-4.4-231F20?logo=apachekafka&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-4169E1?logo=postgresql&logoColor=white)

Plataforma de ingestão e consulta de eventos de câmeras veiculares (dashcams) de frotas.
As câmeras enviam **eventos de segurança** (frenagem brusca, colisão, uso de celular,
sonolência...) e **relatórios de saúde** do equipamento (cartão SD, sinal, temperatura).
A API publica tudo no Kafka; um consumer valida, aplica as regras de saúde e grava no
PostgreSQL; os endpoints de consulta respondem perguntas da operação, como *"quais câmeras
estão com problema agora?"* e *"quais veículos tiveram a direção mais arriscada na semana?"*.

## Objetivo

Projeto de estudo para portfólio. Minha experiência é com Java/Spring Boot e PHP/Laravel;
aqui o objetivo foi aprender **Kotlin** e **Apache Kafka** na prática, num problema real de
telemetria IoT: câmeras que ficam sem sinal e enviam eventos atrasados, mensagens repetidas,
relatórios fora de ordem e mensagens inválidas, sem perder nem duplicar dados.

O que o projeto cobre:

- **Kafka de ponta a ponta**: producer idempotente com `acks=all`, chave por câmera para manter
  a ordem, consumer com retentativa exponencial e *dead-letter topic* (DLT).
- **Robustez de IoT**: o mesmo evento recebido duas vezes vira um registro só, relatórios fora
  de ordem não sobrescrevem o estado atual e mensagens inválidas vão para a DLT sem travar a partição.
- **SQL escrito à mão**: `COUNT(*) FILTER`, `unnest` com `LATERAL`, CTE e `RANK()` com
  `JdbcClient`, e migrações com Flyway.
- **Observabilidade**: métricas de negócio no Prometheus, trace que atravessa o Kafka (do POST
  até a gravação) e logs estruturados em JSON com correlação.
- **Testes**: unitários com JUnit 5 e MockK; integração com Testcontainers (Kafka e PostgreSQL
  reais), incluindo os cenários de falha.
- **Um comando para subir tudo**: `docker compose up` sobe Kafka, PostgreSQL, a aplicação,
  Kafka UI, Prometheus e um simulador de 12 câmeras.

## Arquitetura

```mermaid
flowchart LR
    cams["Câmeras<br/>(simulador)"]

    subgraph app["Aplicação Spring Boot"]
        api["API de ingestão<br/>valida e publica"]
        consumer["Consumer<br/>valida, avalia a saúde e grava"]
        queryApi["API de consulta<br/>SQL"]
    end

    topic[["Kafka: device-events<br/>3 partições, chave = deviceId"]]
    dlt[["Kafka: device-events.DLT"]]
    db[("PostgreSQL")]
    prom["Prometheus"]

    cams -->|"POST /api/v1/devices/{deviceId}/events"| api
    api -->|"acks=all"| topic
    topic --> consumer
    consumer -->|"INSERT idempotente"| db
    consumer -->|"erro permanente ou<br/>retentativas esgotadas"| dlt
    queryApi --> db
    prom -.->|"/actuator/prometheus"| app
```

Caminho de um evento:

1. A câmera faz `POST /api/v1/devices/{deviceId}/events`. A API valida o evento (campos, faixas
   de valores, horário) e publica no tópico `device-events` com o `deviceId` como chave: eventos
   da mesma câmera caem na mesma partição e são processados na ordem em que chegaram.
2. A API só responde `202 Accepted` depois da confirmação do broker. Se o Kafka estiver fora,
   responde `503` com `Retry-After`, e a câmera reenvia o mesmo `eventId` depois.
3. O consumer (uma thread por partição) valida de novo, calcula o status de saúde e grava numa
   transação. O offset só é confirmado no Kafka depois do commit no banco.
4. Falhas temporárias, como o banco fora do ar, são retentadas com backoff exponencial; falhas
   permanentes vão direto para o tópico `device-events.DLT`.
5. As consultas leem do PostgreSQL com SQL explícito.

## Stack

| | |
|---|---|
| Linguagem | Kotlin 2.4 na JVM 25 |
| Framework | Spring Boot 4.2: Spring MVC, Spring for Apache Kafka, JDBC, Validation, Actuator |
| Mensageria | Apache Kafka 4.4 em modo KRaft (sem ZooKeeper) |
| Banco | PostgreSQL 18, migrações com Flyway, acesso com `JdbcClient` |
| Observabilidade | Micrometer (Prometheus e Tracing com Brave), logs estruturados no formato ECS |
| Documentação da API | springdoc-openapi (Swagger UI) |
| Testes | JUnit 5, MockK, springmockk, Testcontainers, Awaitility |
| Infraestrutura | Docker (build multi-stage), Docker Compose, GitHub Actions |

## Como rodar

### Tudo com Docker (recomendado)

Pré-requisito: Docker com o Docker Compose.

```bash
docker compose up --build
```

| Serviço | Endereço |
|---|---|
| Swagger UI | http://localhost:8080/swagger-ui.html |
| Kafka UI | http://localhost:8081 |
| Prometheus | http://localhost:9090 |
| Actuator | http://localhost:8080/actuator |

O compose liga o simulador: uns 10 segundos depois da subida, 12 câmeras começam a enviar
eventos pela própria API. Cada câmera tem um perfil (motorista cuidadoso, médio ou arriscado;
cartão SD envelhecendo; área de sinal fraco; calor excessivo; sinal intermitente), então em
poucos minutos a frota tem câmeras saudáveis, degradadas, críticas e offline.

Com o ambiente no ar, este script confere o caminho todo (API → Kafka → banco → consulta):

```bash
./scripts/smoke-test.sh
```

Para parar: `docker compose down` (com `-v` apaga também os dados do banco).

### Aplicação fora do Docker

Pré-requisito: JDK 25.

```bash
docker compose up -d kafka postgres   # só a infraestrutura
./gradlew bootRun                     # aplicação em http://localhost:8080
```

Também dá para não usar o compose: o comando abaixo sobe Kafka e PostgreSQL em containers
automaticamente (Testcontainers) e a aplicação conectada a eles.

```bash
./gradlew bootTestRun
```

Para ligar o simulador fora do compose: `./gradlew bootRun --args='--app.simulator.enabled=true'`.

### Testes

```bash
./gradlew build
```

Roda os testes unitários e os de integração. Os de integração sobem Kafka e PostgreSQL reais
com Testcontainers e precisam do Docker: sem ele, aparecem como *skipped* e o resto do build
continua. No CI (GitHub Actions) eles rodam sempre, seguidos de um smoke test do `docker compose`.

## API

| Método | Caminho | O que faz |
|---|---|---|
| `POST` | `/api/v1/devices/{deviceId}/events` | Recebe um evento da câmera (`202`) |
| `GET` | `/api/v1/devices/{deviceId}/health` | Saúde atual e conexão (`ONLINE`/`OFFLINE`) |
| `GET` | `/api/v1/devices/{deviceId}/health/history` | Histórico de relatórios de saúde |
| `GET` | `/api/v1/devices/{deviceId}/safety-events` | Eventos de segurança da câmera |
| `GET` | `/api/v1/fleet/health/summary` | Resumo da frota: online/offline, status e problemas mais comuns |
| `GET` | `/api/v1/fleet/health` | Câmeras da frota, das críticas para as saudáveis |
| `GET` | `/api/v1/fleet/safety-ranking` | Ranking de risco de direção numa janela de tempo |

Filtros das consultas: `from` e `to` em ISO-8601 (padrão: últimos 7 dias; janela máxima de 90),
`status`, `category`, `minSeverity`, `connection`, `page` e `size` (até 100) e `limit` no ranking.
Os erros seguem o padrão Problem Details (RFC 9457), com mensagens em português. O Swagger UI
documenta todos os campos e respostas.

Enviando um evento de segurança:

```bash
curl -i http://localhost:8080/api/v1/devices/CAM-9001/events \
  -H 'Content-Type: application/json' \
  -d @- <<EOF
{
  "eventId": "$(uuidgen)",
  "occurredAt": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "vehicleId": "VH-9001",
  "data": {
    "type": "SAFETY",
    "category": "HARSH_BRAKING",
    "severity": "HIGH",
    "speedKmh": 72.5,
    "location": { "latitude": -23.5505, "longitude": -46.6333 },
    "videoClipId": "clip-0001"
  }
}
EOF
```

Resposta: `202 Accepted` com `{"eventId": "...", "status": "ACCEPTED"}`. Um relatório de saúde
muda só o `data`:

```json
"data": {
  "type": "HEALTH",
  "sdCard": { "status": "FAILED", "usedPercent": 40 },
  "connectivity": { "network": "LTE", "signalDbm": -80 },
  "temperatureCelsius": 45.0,
  "firmwareVersion": "2.8.1"
}
```

Algumas consultas com o simulador rodando:

```bash
curl -s http://localhost:8080/api/v1/fleet/health/summary
curl -s "http://localhost:8080/api/v1/fleet/health?status=DEGRADED"
curl -s http://localhost:8080/api/v1/devices/CAM-0005/health                       # cartão SD envelhecendo
curl -s "http://localhost:8080/api/v1/devices/CAM-0004/safety-events?minSeverity=HIGH"   # motorista arriscado
curl -s "http://localhost:8080/api/v1/fleet/safety-ranking?limit=5"
```

### Regras de saúde

Cada relatório gera uma lista de problemas; o status da câmera é o mais grave entre eles
(sem problemas, `HEALTHY`). Os limites ficam no `application.yml`.

| Problema | Quando | Status |
|---|---|---|
| `SD_CARD_MISSING` | cartão SD ausente | `CRITICAL` |
| `SD_CARD_FAILED` | cartão SD com falha | `CRITICAL` |
| `OVERHEATING` | temperatura a partir de 85 °C | `CRITICAL` |
| `SD_CARD_DEGRADED` | cartão SD degradado | `DEGRADED` |
| `SD_CARD_FULL` | cartão SD cheio ou com uso a partir de 95% | `DEGRADED` |
| `HIGH_TEMPERATURE` | temperatura a partir de 70 °C | `DEGRADED` |
| `NO_CONNECTIVITY` | sem rede | `DEGRADED` |
| `WEAK_SIGNAL` | sinal de -110 dBm ou pior | `DEGRADED` |

Uma câmera sem enviar nenhum evento há mais de 15 minutos aparece como `OFFLINE`.

O ranking de risco soma pesos por severidade (`LOW` 1, `MEDIUM` 2, `HIGH` 5, `CRITICAL` 10)
e usa `RANK()`, então câmeras empatadas dividem a mesma posição.

## Modelo de dados

```mermaid
erDiagram
    device ||--o{ safety_event : "gera"
    device ||--o{ health_report : "reporta"
    device |o--o| health_report : "saúde atual"

    device {
        varchar device_id PK
        varchar vehicle_id
        timestamptz first_seen_at
        timestamptz last_seen_at "último sinal de vida"
        uuid current_health_report_id FK
    }
    safety_event {
        uuid event_id PK "gerado pela câmera"
        varchar device_id FK
        varchar category
        varchar severity
        double speed_kmh
        timestamptz occurred_at
    }
    health_report {
        uuid event_id PK "gerado pela câmera"
        varchar device_id FK
        varchar status "calculado na gravação"
        text issues "TEXT[] com os problemas"
        varchar sd_card_status
        smallint signal_dbm
        timestamptz occurred_at
    }
```

- O `event_id` vem da câmera e é a chave primária: um reenvio cai no `ON CONFLICT DO NOTHING`.
- `device.current_health_report_id` aponta para o relatório mais recente e só muda quando chega
  um relatório com `occurred_at` maior.
- `status` e `issues` são gravados junto com o relatório, o que permite filtrar e agregar em SQL
  (`unnest(issues)` no resumo da frota).

## Tratamento de falhas

| Situação | O que acontece |
|---|---|
| A câmera reenvia o mesmo evento ou o Kafka entrega de novo | Grava uma vez só; contado como `outcome="duplicate"` |
| Relatório de saúde chega atrasado | Entra no histórico, mas não substitui o estado atual (`outcome="stored_out_of_order"`) |
| Kafka fora do ar na ingestão | A API responde `503` com `Retry-After: 5`; nada é aceito sem confirmação do broker |
| Banco fora do ar no consumer | Retentativa com backoff exponencial (0,5 s, 1 s, 2 s), segurando a partição para manter a ordem |
| Mensagem que não é JSON (*poison pill*) | O `ErrorHandlingDeserializer` captura o erro e a mensagem vai direto para a DLT, sem retentativa |
| Evento inválido produzido direto no tópico | Mesma validação da API; vai para a DLT sem retentativa |
| Retentativas esgotadas | Vai para a DLT |

A mensagem vai para a DLT na mesma partição de origem, com a exceção e o tópico original nos
headers, e conta na métrica `iot_events_dlt_total{reason}`. Para ver isso acontecer com o
ambiente no ar, produza uma mensagem quebrada direto no tópico:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:9092 --topic device-events \
  --property parse.key=true --property key.separator=:
```

Digite `CAM-0001:nao sou JSON`, tecle Enter e saia com Ctrl+C. A mensagem aparece no tópico
`device-events.DLT` no Kafka UI, e a partição continua andando normalmente:

```bash
curl -s http://localhost:8080/actuator/prometheus | grep iot_events_dlt_total
```

## Observabilidade

| Métrica no Prometheus | O que mede |
|---|---|
| `iot_events_received_total{type}` | Eventos aceitos pela API e publicados no Kafka |
| `iot_events_processed_total{type, outcome}` | Eventos consumidos: `stored`, `stored_out_of_order` ou `duplicate` |
| `iot_events_lag_seconds` (histograma) | Tempo entre o evento acontecer na câmera e ser gravado no banco |
| `iot_events_retries_total` | Retentativas no consumer |
| `iot_events_dlt_total{reason}` | Mensagens na DLT: `deserialization`, `validation`, `data_integrity` ou `retries_exhausted` |

Também ficam disponíveis as métricas padrão de HTTP (com histograma para p95/p99), dos clientes
Kafka, do pool de conexões e da JVM. Consultas para testar em http://localhost:9090:

```promql
sum by (outcome) (rate(iot_events_processed_total[1m]))
histogram_quantile(0.95, sum by (le) (rate(iot_events_lag_seconds_bucket[5m])))
sum by (reason) (iot_events_dlt_total)
```

**Trace pelo Kafka.** O trace da requisição HTTP segue nos headers da mensagem (`traceparent`)
e o consumer continua o mesmo trace: o `traceId` criado no POST aparece no log do processamento.
Cada linha de log traz `[traceId,spanId] [deviceId,eventId]`, o que permite seguir um evento do
POST até o banco. Não há exportador de traces configurado ainda (veja os próximos passos).

**Logs.** Em texto no desenvolvimento; no compose, em JSON no formato ECS, prontos para
Elasticsearch, Loki ou Datadog.

**Health checks.** `/actuator/health` (com o banco), `/actuator/health/liveness` e
`/actuator/health/readiness`; `/actuator/info` mostra versão, build e JVM.

## Decisões técnicas

- **Spring Boot 4.2 e Java 25.** O Spring Boot 4.2 é a versão estável mais recente e o Java 25,
  a LTS atual. O projeto já nasce no Spring Framework 7 e no Jackson 3.
- **`deviceId` como chave da mensagem.** Garante a ordem por câmera (mesma partição) e espalha a
  carga entre as partições. A ordem importa para o estado de saúde atual.
- **Retentativa bloqueante em vez de tópicos de retry.** Tópicos de retry não bloqueantes
  quebram a ordem da partição. Aqui a retentativa é curta (3,5 s no total) e vale só para falhas
  temporárias; erros permanentes vão direto para a DLT, então uma mensagem ruim não trava a câmera.
- **`202` só depois da confirmação do Kafka.** Com `acks=all` e producer idempotente, a resposta
  da API garante que o evento não se perde. A gravação no banco é assíncrona, e as consultas são
  eventualmente consistentes.
- **Validação nos dois lados do tópico.** A API rejeita cedo (`400`) e o consumer valida de novo,
  porque o tópico pode receber mensagens de outras fontes. A mesma classe serve aos dois.
- **JSON sem headers de tipo.** O contrato da mensagem não depende do nome das classes Kotlin
  (header `__TypeId__`); o tipo do evento vai no próprio JSON (`data.type`), o que facilita ter
  consumidores em outras linguagens.
- **`JdbcClient` e SQL explícito em vez de JPA.** As consultas são agregações (`FILTER`,
  `LATERAL unnest`, CTE, `RANK()`) que ficam mais claras em SQL, e a escrita idempotente usa
  `ON CONFLICT`. Filtros opcionais são trechos fixos de SQL com os valores sempre em parâmetros
  nomeados, sem concatenar entrada do usuário.
- **Status de saúde calculado na gravação.** O `HealthEvaluator` é uma função pura, fácil de
  testar, e o resultado fica salvo em colunas para o banco poder filtrar e agregar.
- **Pesos de severidade vindos do enum.** O `CASE` do ranking é gerado a partir do enum
  `Severity`: a regra fica num lugar só.
- **Janela de tempo obrigatória e paginação por offset.** Toda consulta de histórico tem uma
  janela (padrão de 7 dias, máximo de 90), o que limita o custo. Paginação por keyset fica para
  quando os históricos crescerem.
- **Virtual threads.** A ingestão espera a confirmação do Kafka de forma bloqueante; com virtual
  threads isso não ocupa threads de plataforma.
- **Testcontainers com `@ServiceConnection`.** Os testes de integração usam Kafka e PostgreSQL
  reais, sem mocks de infraestrutura, e a mesma configuração sobe o ambiente local com
  `./gradlew bootTestRun`.

## Testes

- **Unitários:** regras de domínio (validação e avaliação de saúde), classificação de erros para
  a DLT, processamento e listener com MockK, controllers com `@WebMvcTest` e `springmockk`, janela
  de tempo das consultas e o simulador.
- **Integração (Testcontainers):** o caminho completo para eventos de segurança e de saúde;
  duplicata gravada uma vez só; relatório atrasado sem sobrescrever o estado atual; poison pill
  na DLT sem travar a partição e sem retentativa; evento inválido na DLT; consultas SQL sobre um
  cenário montado (resumo da frota, filtros e ranking com empate); Actuator e métricas; e o
  simulador alimentando a frota pela API.

## Estrutura

```
src/main/kotlin/io/github/luanpad/iotdeviceevents
├── domain          modelo dos eventos, regras de saúde e validação
├── ingestion       API de ingestão e producer Kafka
├── processing      consumer, retentativa e DLT, gravação no banco
├── query           consultas em SQL e API de consulta
├── persistence     extensões para o JdbcClient
├── observability   métricas e contexto de log
├── simulator       frota de câmeras simuladas
├── config          Kafka, OpenAPI e propriedades da aplicação
└── web             tratamento de erros (Problem Details)
```

## Próximos passos

- Paginação por keyset nos históricos.
- Dashboard no Grafana e alertas (câmeras críticas, DLT crescendo, atraso alto).
- Schema Registry com Avro ou Protobuf para evoluir o contrato das mensagens.
- Exportar os traces via OTLP para Tempo ou Jaeger.
- Autenticação das câmeras (mTLS ou token por dispositivo).
- Reprocessamento da DLT depois de corrigida a causa.
- Particionamento das tabelas de eventos por tempo e política de retenção.
