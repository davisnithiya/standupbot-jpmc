# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

**StandupBot** is an AI-powered agile standup assistant for JPMorgan Chase engineering teams. It automates three standup phases: pre-meeting briefing, live Q&A with real-time speech analysis, and post-meeting digest with JIRA-style tickets.

**Stack:** Java 17 · Spring Boot 3.2.3 · Apache Kafka (KRaft) · WebSocket (STOMP) · React 18 · Groq API (`llama-3.3-70b-versatile`)

---

## Commands

### Full Stack (Docker)
```bash
# Copy .env.example → .env and fill in GROQ_API_KEY, then:
docker-compose up --build
# frontend :3000 · backend :8080 · Kafka UI :8090
```

### Backend (local — requires Kafka)
```bash
cd standupbot-backend
./mvnw spring-boot:run

# Package only
./mvnw clean package -DskipTests
```

### Frontend (local)
```bash
cd standupbot-frontend
npm install
npm start        # proxies /api/* and /ws-standup to localhost:8080
npm run build
```

---

## Architecture

### Standup Lifecycle

`App.js` drives the UI through five phases via a `phase` state string:

| Phase | Component | Key action |
|-------|-----------|------------|
| `setup` | `SprintSetup` | `POST /api/standup/sprint` — registers sprint context |
| `submit` | `StandupForm` | `POST /api/standup/update` — member updates published to Kafka |
| `before` | `BriefingView` | Briefing arrives via WebSocket once Kafka consumer fires |
| `during` | `MeetingView` | `POST /api/standup/question`, `POST /api/meeting/analyze-speech` every ~8s |
| `after` | `DigestView` | `POST /api/meeting/end` → digest + tickets broadcast via WebSocket |

### Kafka-triggered briefing flow

1. `StandupService.submitUpdate()` publishes each update to the `standup.updates` topic
2. `StandupUpdateConsumer` maintains a per-sprint counter; when it reaches `teamSize`, it calls `StandupService.generateBriefing()`
3. `StandupService` calls `ClaudeService.generateBriefing()` (Groq API), stores the result, and broadcasts to `/topic/briefing/{sprintId}` via `SimpMessagingTemplate`

The consumer keeps its own `kafkaReceiveCount` map separate from `StandupService.updateStore` to remain stateless-safe across potential multi-instance deployments.

### AI integration (`ClaudeService.java`)

Despite the class name, this calls the **Groq API** at `https://api.groq.com/openai/v1/chat/completions` using `RestTemplate`. Four prompt builders:

- **`buildBriefingPrompt`** → markdown with 5 fixed sections (TEAM STATUS SUMMARY, BLOCKERS DETECTED, CROSS-DEPENDENCIES, SUGGESTED MEETING AGENDA, QUICK WINS)
- **`buildQuestionPrompt`** → plain text, max 3 sentences
- **`buildDigestPrompt`** → two parts split on `---TICKETS---`: markdown digest + raw JSON ticket array
- **`buildSpeechAnalysisPrompt`** → raw JSON array of `LiveActionItem`s

`parseDigestResponse` splits on `---TICKETS---` and deserializes the JSON half into `List<ActionTicket>`. `parseLiveItems` finds the first `[` to skip any model preamble before parsing.

### WebSocket

- STOMP endpoint: `/ws-standup` (SockJS fallback, `*` origins allowed)
- Clients subscribe to `/topic/{updates,briefing,digest,live-items}/{sprintId}`
- Frontend manages a single `stompClient` singleton in `websocket.js`; `App.js` sets up subscriptions when `sprintContext` is first set and tears them down on unmount

### Kafka topics

`KafkaConfig` declares topics with dots (`standup.updates`, `standup.tickets`, `standup.briefing`). However, `KafkaProducerService` publishes to hyphenated names (`standup-updates`, `action-tickets`). Kafka auto-create is on, so both sets exist at runtime — but `StandupUpdateConsumer` listens on `standup.updates`. Keep this discrepancy in mind when modifying producer or consumer topic names.

| Declared topic | Purpose |
|----------------|---------|
| `standup.updates` | Consumer threshold trigger for briefing |
| `standup.tickets` | Downstream ticket processing (no consumer in this repo) |
| `standup.briefing` | Declared but not currently used |

### Data storage

All sprint data is in `ConcurrentHashMap`s inside `StandupService`, keyed by `sprintId`. No database — all state is lost on restart. Intended upgrade path: JPA + PostgreSQL (noted in code comments).

### Ticket ID format

- Internal: `{sprintId}-{counter}` (e.g. `SPRINT-42-1`)
- JIRA display: `STAND-{NNN}` (e.g. `STAND-001`)

Blocker-type live items are immediately published to Kafka as `ActionTicket` with `HIGH` priority.

---

## Configuration

`GROQ_API_KEY` is required — the backend will fail to start without it.

| Variable | Default | Notes |
|----------|---------|-------|
| `GROQ_API_KEY` | — | **Required** |
| `GROQ_MODEL` | `llama-3.3-70b-versatile` | |
| `GROQ_MAX_TOKENS` | `1500` | |
| `STANDUP_TEAM_SIZE` | `5` | Briefing triggers when this many updates are received |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Use `kafka:29092` inside Docker Compose |

Copy `.env.example` to `.env` before running Docker Compose.

---

## REST API Reference

### `/api/standup`
| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/sprint` | Register sprint context |
| `GET` | `/sprint/{sprintId}` | Retrieve sprint context |
| `POST` | `/update` | Submit a member's standup update |
| `GET` | `/{sprintId}/updates` | List all updates |
| `GET` | `/{sprintId}/briefing` | Get pre-meeting briefing |
| `POST` | `/{sprintId}/briefing/generate` | Manually trigger briefing |
| `POST` | `/question` | Ask a question during the meeting |

### `/api/meeting`
| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/end` | End meeting, generate digest + tickets |
| `GET` | `/{sprintId}/digest` | Retrieve post-meeting digest |
| `POST` | `/analyze-speech` | Analyse a speech transcript fragment |
| `GET` | `/{sprintId}/live-items` | Get current live action item board |

### WebSocket topics (STOMP)
| Topic | Payload | Trigger |
|-------|---------|---------|
| `/topic/updates/{sprintId}` | `{ received, expected, allReceived }` | Each update submitted |
| `/topic/briefing/{sprintId}` | `BriefingResponse` | All updates in → briefing generated |
| `/topic/digest/{sprintId}` | `DigestResponse` | Meeting ended |
| `/topic/live-items/{sprintId}` | `List<LiveActionItem>` | Speech fragment analysed |
