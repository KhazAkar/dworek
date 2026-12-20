# Dworek - system architecture

One-household system: two Android phones, a VPS sync server, Tandoor Recipes as planning engine, external food databases. Bound by ADR-2026-12-14-001.

## Model

```mermaid
flowchart TB
    subgraph phones["Two Android phones"]
        appA["App A<br/>Kotlin/Room/Health Connect"]
        appB["App B<br/>Kotlin/Room/Health Connect"]
    end
    subgraph vps["VPS (docker compose)"]
        server["dworek-server<br/>Go + SQLite"]
        tandoor["Tandoor Recipes"]
        pg["Postgres"]
        ai["Multi-AI router<br/>Bielik default"]
    end
    subgraph ext["External APIs"]
        off["OpenFoodFacts v3"]
        fdc["USDA FoodData Central"]
    end
    appA -->|"poll ?since= every 15min"| server
    appB -->|"poll ?since= every 15min"| server
    server -->|"OpenAPI + token"| tandoor
    tandoor --> pg
    server -->|"AI setup/shuffle"| ai
    appA -->|"barcode + search"| off
    appB -->|"barcode + search"| off
    server -->|"generic micros"| fdc
    appA -->|"steps/calories/sessions"| hc["Health Connect"]
    appB -->|"steps/calories/sessions"| hc
```

## Components

- **App** (android/): Kotlin, Room local-first, Health Connect reads. Five screens: Today, Plan, Workout, Duo, Setup. Per-set workout data stays local; session summary goes to Health Connect.
- **Server** (server/): Go, stdlib net/http, SQLite via modernc.org/sqlite. Exactly 2 accounts, one Duo household. Poll sync: push changes, pull ?since=cursor. No third-party tokens stored.
- **Tandoor** (ops/docker-compose.yml): Self-hosted Recipes instance. Source of truth for recipes, meal plan, shopping list. Accessed via OpenAPI + token.
- **Postgres**: Tandoor's backing database. Not accessed directly by app or server.
- **Multi-AI router**: VPS-hosted, Bielik default. Opt-in setup-scoped AI: targets, weekly plan, Shuffle variant. Never proactive.

## Data flow

1. Tandoor holds the meal plan. Both phones pull it via the server.
2. Diary entries are created on the phone (one-tap from plan, barcode, quick-add, custom). Each stores an immutable nutrition snapshot.
3. Changes sync via poll: push local changes, pull ?since=cursor. Append-only per-user entities merge by id.
4. Shuffle runs server-side (or via AI router), writes the result to Tandoor, both phones see it after sync.
5. Food data: OFF for packaged (barcode/search), dietAIran staples bundled locally, USDA FDC for generic micros via server.
