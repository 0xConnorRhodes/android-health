package com.connor.health.data

import org.json.JSONArray
import org.json.JSONObject

/** Map a CouchDB sub-object of nutrient -> number into a [Map]. */
fun objToMap(o: JSONObject?): Map<String, Double> {
    if (o == null) return emptyMap()
    val out = LinkedHashMap<String, Double>()
    val keys = o.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        val v = o.opt(k)
        val d = when (v) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull()
            else -> null
        }
        if (d != null) out[k] = d
    }
    return out
}

/** A Map<String,Double> back into a JSONObject. */
fun mapToObj(m: Map<String, Double>): JSONObject {
    val o = JSONObject()
    for ((k, v) in m) o.put(k, v)
    return o
}

/** JSONArray -> List<String>, tolerating non-string members (toString'd). */
fun jsonArrayToStrings(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    val out = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) {
        val item = arr.opt(i) ?: continue
        if (item is String) out.add(item) else out.add(item.toString())
    }
    return out
}

fun listOfStrings(values: List<String>): JSONArray =
    JSONArray().apply { values.forEach { put(it) } }
