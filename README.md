# Dworek

Dworek ("little manor", the prince's place) is a personal household app: meal planning, gym logging and calorie/macro/micronutrient tracking for Damian and his wife, both on Android. It is the minimal, standalone spin-off of KNIAZ (gitlab.com/khazlabz/kniaz), sharing no code with it, only data assets (Polish food datasets and units).

Stack: Kotlin/Room/Health Connect app on each phone, a tiny Go sync server (N accounts per household, v1: 2), self-hosted Tandoor Recipes as the planning engine, OpenFoodFacts API v3 for packaged foods, and a local staples table for the rest.

Design rules from real household pain: the AI assistant is opt-in and setup-scoped only, never a proactive coach; meal decisions are one tap ("Shuffle" fills the day/week within macro goals); missing micronutrients show as "no data", never 0.

## Layout

    android/   Kotlin app (scaffold TODO)
    server/    Go sync server
    data/      staples seed: PL units, density table, micro shortlist
    ops/       docker-compose.yml: server + Tandoor + Postgres
    lode/      project memory: summary, practices, adr/, plan/, architecture/

## Spec

lode/adr/ADR-2026-12-14-001.md is the original spec (superseded by ADR-2026-12-20-002 for terminology).
Sync protocol: lode/adr/ADR-2026-12-20-001.md.
Plan: lode/plan/PLAN-2026-12-14-001.md (7 phases to PoC).

## Run (dev)

    docker compose -f ops/docker-compose.yml up --build

Server on :8080, Tandoor on :8090. Secrets via ops/.env (see compose file).

## Status

Scaffold only. License TBD (AGPLv3 if aligned with KNIAZ).
