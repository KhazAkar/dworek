# Dworek - summary

Personal two-person household app (Damian + wife), both Android: meal planning, gym log, kcal/macro/micro tracking "where possible". Minimal standalone spin-off of KNIAZ (gitlab.com/khazlabz/kniaz); reuses only data assets (dietAIran PL datasets, PL units).

Architecture: Kotlin/Room/Health Connect app on each phone; tiny Go sync server on a VPS (exactly 2 accounts, one "Duo" household, poll sync, SQLite store); self-hosted Tandoor Recipes as source of truth for recipes/meal plan/shopping (OpenAPI + token); OpenFoodFacts API v3 for packaged foods; local staples seeded from dietAIran datasets, generic-food micros from USDA FoodData Central (free key).

Product rules: AI assistant opt-in and setup-scoped only (targets, weekly plan generation, Shuffle); never proactive coaching, never judges intake. Shuffle fills day/week within +/-10% kcal / +/-5 g protein per day. Missing micros = "no data", never 0. No gamification/decay, no photo/OCR in v1, no iOS, no push relay, no multi-household.
