package com.connor.health.data

/** A food-library catalog entry (lists-food_library doc). */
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

/** One consumed/taken item in the daily log (lists-food_log doc). */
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

/** Rolled-up daily totals for a day's [LogEntry] list. */
data class DaySummary(
    val targetCalories: Int,
    val foods: List<LogEntry>,
    val medicines: List<LogEntry>,
) {
    val totalCalories: Double get() = foods.sumOf { it.calories }
    val remaining: Double get() = targetCalories - totalCalories
    val protein: Double get() = foods.sumOf { it.proteinG }
    val fat: Double get() = foods.sumOf { it.fatG }
    val carbs: Double get() = foods.sumOf { it.carbsG }
    val fiber: Double get() = foods.sumOf { it.fiberG }
    val sugar: Double get() = foods.sumOf { it.sugarG }
}

// -- attachments -----------------------------------------------------------

/** An attachment the user picked but hasn't sent yet. */
data class StagedAttachment(
    val uri: String,
    val name: String,
    val mimeType: String,
    val isImage: Boolean,
)

/** Raw bytes + metadata ready to upload via POST /agents/{a}/attach. */
data class UploadPart(val name: String, val mimeType: String, val bytes: ByteArray)

/** A server-side attachment returned by /attach. */
data class AttachmentRef(val id: String, val kind: String, val filename: String)
