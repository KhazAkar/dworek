package com.dworek.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Nutrition snapshot per ADR-2026-12-20-006.
// Macros are non-null. Micros are nullable: null = "no data" (D6), never 0.
// Stored as JSON text in Room (food_cache.per100gJson, diary_entries.nutritionSnapshot).

// JSON keys per ADR-2026-12-20-006 snapshot format (snake_case).
// SerialName changes the storage/wire format only; property names stay
// camelCase for Kotlin call sites.
@Serializable
data class NutritionSnapshot(
    val kcal: Double,
    @SerialName("protein_g") val proteinG: Double,
    @SerialName("carbs_g") val carbsG: Double,
    @SerialName("fat_g") val fatG: Double,
    @SerialName("fiber_g") val fiberG: Double,
    @SerialName("sodium_mg") val sodiumMg: Double? = null,
    @SerialName("potassium_mg") val potassiumMg: Double? = null,
    @SerialName("iron_mg") val ironMg: Double? = null,
    @SerialName("calcium_mg") val calciumMg: Double? = null,
    @SerialName("magnesium_mg") val magnesiumMg: Double? = null,
    @SerialName("zinc_mg") val zincMg: Double? = null,
    @SerialName("vitamin_d_ug") val vitaminDUg: Double? = null,
    @SerialName("vitamin_b12_ug") val vitaminB12Ug: Double? = null,
    @SerialName("folate_ug") val folateUg: Double? = null
) {
    companion object {
        // encodeDefaults = true: null micros are written as explicit nulls
        // ("vitamin_d_ug": null), matching the ADR-006 format example.
        // The kotlinx default omits default-valued keys from the output.
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun fromJson(text: String): NutritionSnapshot =
            json.decodeFromString<NutritionSnapshot>(text)

        fun toJson(snapshot: NutritionSnapshot): String =
            json.encodeToString(NutritionSnapshot.serializer(), snapshot)

        // Scale a per-100g snapshot to a consumed amount.
        // Used at log time to compute the immutable diary snapshot (D7).
        fun scalePer100g(per100g: NutritionSnapshot, grams: Double): NutritionSnapshot {
            val factor = grams / 100.0
            return NutritionSnapshot(
                kcal = per100g.kcal * factor,
                proteinG = per100g.proteinG * factor,
                carbsG = per100g.carbsG * factor,
                fatG = per100g.fatG * factor,
                fiberG = per100g.fiberG * factor,
                sodiumMg = per100g.sodiumMg?.times(factor),
                potassiumMg = per100g.potassiumMg?.times(factor),
                ironMg = per100g.ironMg?.times(factor),
                calciumMg = per100g.calciumMg?.times(factor),
                magnesiumMg = per100g.magnesiumMg?.times(factor),
                zincMg = per100g.zincMg?.times(factor),
                vitaminDUg = per100g.vitaminDUg?.times(factor),
                vitaminB12Ug = per100g.vitaminB12Ug?.times(factor),
                folateUg = per100g.folateUg?.times(factor)
            )
        }

        // Sum two snapshots. Micros: if either side is null, result is null
        // ("no data" - a partial sum would be misleading, D6).
        fun sum(a: NutritionSnapshot, b: NutritionSnapshot): NutritionSnapshot =
            NutritionSnapshot(
                kcal = a.kcal + b.kcal,
                proteinG = a.proteinG + b.proteinG,
                carbsG = a.carbsG + b.carbsG,
                fatG = a.fatG + b.fatG,
                fiberG = a.fiberG + b.fiberG,
                sodiumMg = sumNullable(a.sodiumMg, b.sodiumMg),
                potassiumMg = sumNullable(a.potassiumMg, b.potassiumMg),
                ironMg = sumNullable(a.ironMg, b.ironMg),
                calciumMg = sumNullable(a.calciumMg, b.calciumMg),
                magnesiumMg = sumNullable(a.magnesiumMg, b.magnesiumMg),
                zincMg = sumNullable(a.zincMg, b.zincMg),
                vitaminDUg = sumNullable(a.vitaminDUg, b.vitaminDUg),
                vitaminB12Ug = sumNullable(a.vitaminB12Ug, b.vitaminB12Ug),
                folateUg = sumNullable(a.folateUg, b.folateUg)
            )

        private fun sumNullable(a: Double?, b: Double?): Double? =
            if (a == null || b == null) null else a + b
    }
}

// Aggregated macros for one calendar day.
data class DayTotals(
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fiberG: Double = 0.0,
    val sodiumMg: Double? = null,
    val potassiumMg: Double? = null,
    val ironMg: Double? = null,
    val calciumMg: Double? = null,
    val magnesiumMg: Double? = null,
    val zincMg: Double? = null,
    val vitaminDUg: Double? = null,
    val vitaminB12Ug: Double? = null,
    val folateUg: Double? = null
)
