package com.connor.health.data

import org.json.JSONObject

/**
 * Reads the food library in `food-catalog`. The library is the catalog
 * of foods with per-serving nutrition; the daily log ([FoodLogRepository])
 * copies from it at log time.
 *
 * The catalog is **read-only** here: its source of truth is the org files in
 * the notes (`resources/food/`), synced one-way into this database. There are
 * deliberately no write methods — catalog changes happen in the org files.
 */
class LibraryRepository(private val deps: HealthDeps) {
    /** Per-call accessors: the connection and the database name follow the
     *  on-device settings, so a Settings change applies without a restart. */
    private val couch get() = deps.couch()
    private val DB get() = deps.db(DB_SUFFIX)

    suspend fun getAll(): List<LibraryFood> =
        couch.allDocs(DB).map { it.toLibraryFood() }
            .sortedBy { it.name.lowercase() }

    suspend fun get(id: String): LibraryFood? =
        couch.get(DB, id)?.toLibraryFood()

    companion object {
        const val DB_SUFFIX = "food-library"
    }
}

/** Parse a food-catalog doc into a [LibraryFood]. */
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
