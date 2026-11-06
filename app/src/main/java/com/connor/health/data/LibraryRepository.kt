package com.connor.health.data

import org.json.JSONObject
import java.util.UUID

/**
 * Reads/edits the food library in `lists-food_library`. The library is the
 * catalog of foods with per-serving nutrition; the daily log ([FoodLogRepository])
 * copies from it at log time.
 */
class LibraryRepository(private val couch: Couch) {

    suspend fun getAll(): List<LibraryFood> =
        couch.allDocs("lists-food_library").map { it.toLibraryFood() }
            .sortedBy { it.name.lowercase() }

    suspend fun get(id: String): LibraryFood? =
        couch.get("lists-food_library", id)?.toLibraryFood()

    /**
     * Create or update [food]. The catalog `_id` is a **UUID** (never derived
     * from the name); existing entries keep their UUID id. For a brand-new entry
     * (blank [LibraryFood.id]) a fresh UUID is minted — unless a same-named
     * entry already exists, in which case that one is updated instead of
     * duplicating (preserving the old slug-upsert behavior). Returns the saved
     * food with its id and new rev.
     */
    suspend fun save(food: LibraryFood): LibraryFood {
        var id = food.id
        if (id.isBlank()) {
            val match = getAll().firstOrNull { other ->
                other.id != food.id &&
                    other.name.trim().equals(food.name.trim(), ignoreCase = true)
            }
            id = match?.id ?: newUuid()
        }
        val existing = couch.get("lists-food_library", id)
        val doc = food.toJson().apply {
            // Carry the latest rev for updates; merge unknown fields from the
            // existing doc so an edit never drops nutrition keys the UI didn't show.
            if (existing != null) {
                put("_rev", food.rev.ifBlank { existing.optString("_rev") })
                mergePreserved(existing, this)
            }
            put("_id", id)
        }
        val rev = couch.put("lists-food_library", id, doc)
        return food.copy(id = id, rev = rev)
    }

    suspend fun delete(food: LibraryFood): Boolean {
        val id = food.id.ifBlank { return false }
        val rev = food.rev.ifBlank { couch.get("lists-food_library", id)?.optString("_rev") ?: return false }
        return couch.delete("lists-food_library", id, rev)
    }

    companion object {
        /** A fresh 32-char hex UUID, matching the catalog's existing `_id` format. */
        fun newUuid(): String = UUID.randomUUID().toString().replace("-", "")

        /**
         * Copy nutrition/field keys present in [existing] but absent in [edited]
         * so the editor (which only edits a fixed nutrient set) preserves any
         * extra nutrients the entry had. Only deep-merges `nutrition`.
         */
        private fun mergePreserved(existing: JSONObject, edited: JSONObject) {
            val exNut = existing.optJSONObject("nutrition") ?: return
            val edNut = edited.optJSONObject("nutrition") ?: JSONObject()
            val keys = exNut.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (!edNut.has(k)) edNut.put(k, exNut.get(k))
            }
            edited.put("nutrition", edNut)
        }
    }
}

/** Build the CouchDB JSON body for a [LibraryFood]. */
fun LibraryFood.toJson(): JSONObject = JSONObject().apply {
    put("name", name.trim())
    put("type", type)
    if (serving.isNotBlank()) put("serving", serving)
    if (description.isNotBlank()) put("description", description)
    if (aliases.isNotEmpty()) put("aliases", listOfStrings(aliases))
    if (nutrition.isNotEmpty()) put("nutrition", mapToObj(nutrition))
    if (nutritionSource.isNotBlank()) put("nutrition_source", nutritionSource)
    if (restaurant.isNotBlank()) put("restaurant", restaurant)
    if (ingredients.isNotEmpty()) put("ingredients", listOfStrings(ingredients))
    if (maxDosage.isNotBlank()) put("max_dosage", maxDosage)
    if (tags.isNotEmpty()) put("tags", listOfStrings(tags))
    if (notes.isNotBlank()) put("notes", notes)
}

/** Parse a lists-food_library doc into a [LibraryFood]. */
fun JSONObject.toLibraryFood(): LibraryFood = LibraryFood(
    id = optString("_id"),
    rev = optString("_rev"),
    name = optString("name"),
    type = optString("type", "food"),
    serving = optString("serving"),
    description = optString("description"),
    aliases = jsonArrayToStrings(optJSONArray("aliases")),
    nutrition = objToMap(optJSONObject("nutrition")),
    nutritionSource = optString("nutrition_source"),
    restaurant = optString("restaurant"),
    ingredients = jsonArrayToStrings(optJSONArray("ingredients")),
    maxDosage = optString("max_dosage"),
    tags = jsonArrayToStrings(optJSONArray("tags")),
    notes = optString("notes"),
)
