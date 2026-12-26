package com.dworek.app.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

// Tests derived from ADR-2026-12-20-006 Verification block.
// Pure unit tests - no Android dependencies.

class NutritionSnapshotTest {

    // V4: GIVEN per-100g (200 kcal, 10P), WHEN logFood(grams=150),
    // THEN snapshot has kcal=300, protein_g=15 (150/100 * per100g).
    @Test
    fun `scalePer100g computes correct macros for 150g`() {
        val per100g = NutritionSnapshot(
            kcal = 200.0,
            proteinG = 10.0,
            carbsG = 20.0,
            fatG = 5.0,
            fiberG = 3.0
        )

        val result = NutritionSnapshot.scalePer100g(per100g, 150.0)

        assertEquals(300.0, result.kcal, 0.01)
        assertEquals(15.0, result.proteinG, 0.01)
        assertEquals(30.0, result.carbsG, 0.01)
        assertEquals(7.5, result.fatG, 0.01)
        assertEquals(4.5, result.fiberG, 0.01)
    }

    // V4 edge: scaling to 0g gives all zeros.
    @Test
    fun `scalePer100g with 0 grams gives zeros`() {
        val per100g = NutritionSnapshot(
            kcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 5.0, fiberG = 3.0
        )

        val result = NutritionSnapshot.scalePer100g(per100g, 0.0)

        assertEquals(0.0, result.kcal, 0.01)
        assertEquals(0.0, result.proteinG, 0.01)
    }

    // V4 edge: micros scale proportionally, null stays null.
    @Test
    fun `scalePer100g scales micros and preserves null`() {
        val per100g = NutritionSnapshot(
            kcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0, fiberG = 1.0,
            sodiumMg = 200.0,
            vitaminDUg = null
        )

        val result = NutritionSnapshot.scalePer100g(per100g, 50.0)

        assertEquals(100.0, result.sodiumMg!!, 0.01)
        assertNull(result.vitaminDUg)
    }

    // V9: GIVEN two entries where one has sodium=null,
    // WHEN day totals computed, THEN total sodium is null (no partial sum).
    @Test
    fun `sum with null micro gives null result`() {
        val a = NutritionSnapshot(
            kcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0, fiberG = 1.0,
            sodiumMg = 150.0
        )
        val b = NutritionSnapshot(
            kcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 4.0, fiberG = 2.0,
            sodiumMg = null
        )

        val result = NutritionSnapshot.sum(a, b)

        assertEquals(300.0, result.kcal, 0.01)
        assertNull("sodium should be null when either side is null", result.sodiumMg)
    }

    // V9 positive: both non-null micros sum correctly.
    @Test
    fun `sum with both micros present adds them`() {
        val a = NutritionSnapshot(
            kcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0, fiberG = 1.0,
            sodiumMg = 150.0, ironMg = 2.0
        )
        val b = NutritionSnapshot(
            kcal = 200.0, proteinG = 10.0, carbsG = 20.0, fatG = 4.0, fiberG = 2.0,
            sodiumMg = 250.0, ironMg = 3.0
        )

        val result = NutritionSnapshot.sum(a, b)

        assertEquals(400.0, result.sodiumMg!!, 0.01)
        assertEquals(5.0, result.ironMg!!, 0.01)
    }

    // Serialization round-trip: JSON preserves all fields including nulls.
    @Test
    fun `json round-trip preserves all fields`() {
        val original = NutritionSnapshot(
            kcal = 250.0,
            proteinG = 12.5,
            carbsG = 30.0,
            fatG = 8.0,
            fiberG = 3.0,
            sodiumMg = 150.0,
            potassiumMg = null,
            ironMg = 2.0,
            calciumMg = null,
            magnesiumMg = 50.0,
            zincMg = null,
            vitaminDUg = 1.5,
            vitaminB12Ug = null,
            folateUg = 40.0
        )

        val json = NutritionSnapshot.toJson(original)
        val restored = NutritionSnapshot.fromJson(json)

        assertEquals(original, restored)
    }

    // Serialization: null micros stay null after round-trip (not 0).
    @Test
    fun `json round-trip preserves null micros as null`() {
        val original = NutritionSnapshot(
            kcal = 100.0, proteinG = 5.0, carbsG = 10.0, fatG = 2.0, fiberG = 1.0
            // all micros default to null
        )

        val restored = NutritionSnapshot.fromJson(NutritionSnapshot.toJson(original))

        assertNull(restored.sodiumMg)
        assertNull(restored.vitaminDUg)
        assertNull(restored.folateUg)
    }

    // ADR-006 Specification: the snapshot JSON shape uses snake_case keys.
    // Executable spec for the format rule - the camelCase serialization
    // gap survived because no test asserted the key names. Values are the
    // ADR example values; null micros must still appear as explicit nulls.
    @Test
    fun `json keys match ADR-006 snapshot format`() {
        val snapshot = NutritionSnapshot(
            kcal = 250.0,
            proteinG = 12.5,
            carbsG = 30.0,
            fatG = 8.0,
            fiberG = 3.0,
            sodiumMg = 150.0,
            potassiumMg = 300.0,
            ironMg = 2.0,
            calciumMg = 100.0,
            magnesiumMg = 50.0,
            zincMg = 1.5,
            vitaminDUg = null,
            vitaminB12Ug = 1.0,
            folateUg = 40.0
        )

        val keys = Json.parseToJsonElement(NutritionSnapshot.toJson(snapshot)).jsonObject.keys

        assertEquals(
            setOf(
                "kcal", "protein_g", "carbs_g", "fat_g", "fiber_g",
                "sodium_mg", "potassium_mg", "iron_mg", "calcium_mg",
                "magnesium_mg", "zinc_mg", "vitamin_d_ug", "vitamin_b12_ug",
                "folate_ug"
            ),
            keys
        )
    }
}
