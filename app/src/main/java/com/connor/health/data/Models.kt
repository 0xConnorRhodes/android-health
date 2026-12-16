package com.connor.health.data

/** A food-library catalog entry (food-catalog doc). */
data class LibraryFood(
    val id: String,
    val rev: String,
    val name: String,
    val type: String,            // food | meal | ingredient | medicine
    val serving: String,
    val description: String,
    val aliases: List<String>,
    val nutrition: Map<String, Double>,
    val nutritionSource: String,
    val restaurant: String,
    val ingredients: List<String>,
    val maxDosage: String,
    val tags: List<String>,
    val notes: String,
) {
    val isMedicine get() = type == "medicine"

    /** Lowercased tokens used for search (name + aliases). */
    fun searchTokens(): List<String> = buildList {
        if (name.isNotBlank()) add(name.lowercase())
        addAll(aliases.map { it.lowercase() })
    }

    companion object {
        /** The standard nutrition keys editable in the UI, in display order. */
        val EDITABLE_NUTRIENTS = linkedSetOf(
            "calories", "protein_g", "fat_g", "carbs_g", "fiber_g", "sugar_g", "sodium_mg",
        )

        /** Pretty label for a nutrient key (protein_g -> "Protein"). */
        fun label(key: String): String = when (key) {
            "calories" -> "Calories"
            "protein_g" -> "Protein"
            "fat_g" -> "Fat"
            "carbs_g" -> "Carbs"
            "fiber_g" -> "Fiber"
            "sugar_g" -> "Sugar"
            "sodium_mg" -> "Sodium"
            "saturated_fat_g" -> "Sat. Fat"
            "trans_fat_g" -> "Trans Fat"
            "cholesterol_mg" -> "Cholesterol"
            "added_sugars_g" -> "Added Sugars"
            "vitamin_d_mcg" -> "Vitamin D"
            "calcium_mg" -> "Calcium"
            "iron_mg" -> "Iron"
            "potassium_mg" -> "Potassium"
            "vitamin_e_mg" -> "Vitamin E"
            else -> key.replace('_', ' ').trimEnd()
        }

        /** Unit suffix for display (protein_g -> "g"). */
        fun unit(key: String): String = when {
            key == "calories" -> ""
            key.endsWith("_g") -> "g"
            key.endsWith("_mg") -> "mg"
            key.endsWith("_mcg") -> "mcg"
            else -> ""
        }
    }
}

/** One consumed/taken item in the daily log (daily-log doc). */
data class LogEntry(
    val id: String,
    val rev: String,
    val name: String,
    val type: String,            // food | meal | medicine
    val amount: Double,
    val unit: String,
    val timestamp: String,       // ISO-8601 UTC with Z
    val nutrition: Map<String, Double>,
) {
    val isMedicine get() = type == "medicine"
    val calories get() = nutrition["calories"] ?: 0.0
    val proteinG get() = nutrition["protein_g"] ?: 0.0
    val fatG get() = nutrition["fat_g"] ?: 0.0
    val carbsG get() = nutrition["carbs_g"] ?: 0.0
    val fiberG get() = nutrition["fiber_g"] ?: 0.0
    val sugarG get() = nutrition["sugar_g"] ?: 0.0
}

/**
 * Daily nutrition targets (app-settings doc `targets`). Macro targets
 * are null when not set — the key is absent from the doc.
 */
data class Targets(
    val calories: Int,
    val proteinG: Double? = null,
    val fatG: Double? = null,
    val carbsG: Double? = null,
) {
    /** Target grams for a nutrient key, or null when that macro has no target. */
    fun forNutrient(key: String): Double? = when (key) {
        "protein_g" -> proteinG
        "fat_g" -> fatG
        "carbs_g" -> carbsG
        else -> null
    }
}

/** Rolled-up daily totals for a day's [LogEntry] list. */
data class DaySummary(
    val targets: Targets,
    val foods: List<LogEntry>,
    val medicines: List<LogEntry>,
) {
    val targetCalories: Int get() = targets.calories
    val totalCalories: Double get() = foods.sumOf { it.calories }
    val remaining: Double get() = targetCalories - totalCalories
    val protein: Double get() = foods.sumOf { it.proteinG }
    val fat: Double get() = foods.sumOf { it.fatG }
    val carbs: Double get() = foods.sumOf { it.carbsG }
    val fiber: Double get() = foods.sumOf { it.fiberG }
    val sugar: Double get() = foods.sumOf { it.sugarG }
}

// -- health metrics --------------------------------------------------------

/**
 * One reading in `metrics-db`. Values are atomic: a single-quantity type
 * (weight, waist, hips, temperature) carries [amount] + [unit]; blood_pressure
 * carries [systolic]/[diastolic] instead (mmHg implied by the key names).
 */
data class MetricReading(
    val id: String,
    val rev: String,
    val type: String,            // weight | waist | hips | temperature | blood_pressure | …
    val timestamp: String,       // ISO-8601 UTC with Z
    val amount: Double? = null,
    val unit: String? = null,
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val note: String = "",
) {
    /** Short value label, e.g. "165 lb", "120/80 mmHg", "34 in", "98.6 °F". */
    fun displayValue(): String = when (type) {
        "blood_pressure" -> "${systolic ?: "?"}${diastolic?.let { "/$it" } ?: ""} mmHg"
        else -> {
            val amt = amount?.let { formatMetricNum(it) } ?: "?"
            val suffix = when (unit) {
                "pounds" -> " lb"
                "inches" -> " in"
                "fahrenheit" -> " °F"
                null, "" -> ""
                else -> " $unit"
            }
            amt + suffix
        }
    }

    companion object {
        /** Types the add/edit form offers even before any reading exists. */
        val KNOWN_TYPES = listOf("weight", "waist", "hips", "temperature", "blood_pressure")

        /** The one fixed unit a single-quantity type is stored in. */
        fun fixedUnit(type: String): String? = when (type) {
            "weight" -> "pounds"
            "waist" -> "inches"
            "hips" -> "inches"
            "temperature" -> "fahrenheit"
            else -> null
        }

        /** Human label for a metric type ("blood_pressure" -> "Blood pressure"). */
        fun label(type: String): String = when (type) {
            "weight" -> "Weight"
            "waist" -> "Waist"
            "hips" -> "Hips"
            "temperature" -> "Temperature"
            "blood_pressure" -> "Blood pressure"
            else -> type.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }

        /** Trailing unit text for the amount field of a single-quantity type. */
        fun unitSuffix(type: String): String = when (fixedUnit(type)) {
            "pounds" -> "lb"
            "inches" -> "in"
            "fahrenheit" -> "°F"
            else -> ""
        }
    }
}

/** Trim a metric number for display: whole numbers without a decimal point. */
fun formatMetricNum(d: Double): String =
    if (d == d.toInt().toDouble()) d.toInt().toString()
    else "%.1f".format(d).trimEnd('0').trimEnd('.')
