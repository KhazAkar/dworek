# Dworek - terminology

- Household: the shared living group (N users; v1 deployment: exactly 2). Shared: meal plan, shopping list, partner "today" view (on by default, per-person hide). Individual: targets, diary, workouts, weight. Formerly "Duo" (ADR-2026-12-20-002).
- Shuffle: one-tap fill of day/week from Tandoor recipes within macro tolerance (+/-10% kcal, +/-5 g protein/day), with reroll.
- Diary entry: one logged food/recipe/custom item with grams plus an immutable nutrition snapshot. Supports create, edit (new version with new snapshot), and delete (tombstone).
- Staples: local food table seeded from dietAIran datasets (PL foods, PL units).
- Snapshot: nutrition values frozen at log time. Each diary entry version carries its own snapshot.
- Tandoor: self-hosted planning engine; source of truth for recipes, plan, shopping.
- OFF: OpenFoodFacts API v3 (keyless, ODbL).
- PL units: dag (10 g), szklanka (250 ml), lyzka (15 ml), lyzeczka (5 ml), sztuka (piece-weight table).
