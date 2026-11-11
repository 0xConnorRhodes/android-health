package com.connor.health.data

import com.connor.health.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Minimal CouchDB REST client for `couch.example.com`. Used by the food
 * library ([LibraryRepository]), the daily log ([FoodLogRepository]), the
 * health metrics ([MetricsRepository]), and settings ([SettingsRepository]).
 *
 * Auth is HTTP Basic. All network calls are suspend and run on Dispatchers.IO.
 * Mirrors the plain CouchDB REST API the sibling clients use.
 */
class Couch(
    url: String = BuildConfig.COUCH_URL,
    private val user: String = BuildConfig.COUCH_USER,
    private val password: String = BuildConfig.COUCH_PASSWORD,
) {
    private val base = url.trimEnd('/')
    private val auth = Credentials.basic(user, password)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Mango `_find`. Returns the matching docs (full bodies). */
    suspend fun find(db: String, selector: JSONObject, limit: Int = 1000): List<JSONObject> =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("selector", selector).put("limit", limit).toString()
            val req = post("$base/$db/_find", body)
            client.newCall(req).execute().use { resp ->
                ensureOk(resp)
                val arr = JSONObject(resp.body!!.string()).getJSONArray("docs")
                (0 until arr.length()).map { arr.getJSONObject(it) }
            }
        }

    /** All non-design docs via `_all_docs?include_docs=true`. */
    suspend fun allDocs(db: String, limit: Int = 10000): List<JSONObject> =
        withContext(Dispatchers.IO) {
            val req = get("$base/$db/_all_docs?include_docs=true&limit=$limit")
            client.newCall(req).execute().use { resp ->
                ensureOk(resp)
                val rows = JSONObject(resp.body!!.string()).getJSONArray("rows")
                (0 until rows.length()).mapNotNull { i ->
                    val row = rows.getJSONObject(i)
                    if (row.isNull("doc") || !row.has("doc")) null
                    else row.getJSONObject("doc")
                }.filterNot { it.optString("_id").startsWith("_design") }
            }
        }

    /** Create [db] if it doesn't exist. No-op (412) if it already exists. */
    suspend fun ensureDb(db: String): Unit = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$base/${enc(db)}")
            .header("Authorization", auth)
            .header("Content-Type", JSON)
            .put("".toRequestBody(JSON_MT))
            .build()
        client.newCall(req).execute().use { resp ->
            // 201 created, 202 accepted (queued), 412 already exists
            check(resp.code == 201 || resp.code == 202 || resp.code == 412) {
                "couch ensureDb $db: HTTP ${resp.code}"
            }
        }
    }

    /** GET a doc by id. Returns null on 404. */
    suspend fun get(db: String, id: String): JSONObject? = withContext(Dispatchers.IO) {
        val req = get("$base/$db/${enc(id)}")
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext null
            ensureOk(resp)
            JSONObject(resp.body!!.string())
        }
    }

    /** Insert a new doc; returns the created (id, rev). CouchDB mints the _id. */
    suspend fun insert(db: String, doc: JSONObject): Pair<String, String> =
        withContext(Dispatchers.IO) {
            doc.remove("_id")
            doc.remove("_rev")
            val req = post("$base/$db", doc.toString())
            client.newCall(req).execute().use { resp ->
                ensureOk(resp)
                val r = JSONObject(resp.body!!.string())
                r.getString("id") to r.getString("rev")
            }
        }

    /**
     * PUT a full document to `db/id`. `_rev` must be present in [doc] for an
     * update; omit it (and use a fresh id) to create. Returns the new rev.
     */
    suspend fun put(db: String, id: String, doc: JSONObject): String =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$base/$db/${enc(id)}")
                .header("Authorization", auth)
                .header("Content-Type", JSON)
                .put(doc.toString().toRequestBody(JSON_MT))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 409) throw RevConflict(id)
                ensureOk(resp)
                JSONObject(resp.body!!.string()).getString("rev")
            }
        }

    /** Delete by id + rev. Returns true on success. */
    suspend fun delete(db: String, id: String, rev: String): Boolean =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$base/$db/${enc(id)}?rev=${enc(rev)}")
                .header("Authorization", auth)
                .delete()
                .build()
            client.newCall(req).execute().use { resp ->
                resp.code in 200..299
            }
        }

    // -- internals ---------------------------------------------------------

    private fun get(url: String): Request =
        Request.Builder().url(url).header("Authorization", auth)
            .header("Accept", "application/json").get().build()

    private fun post(url: String, body: String): Request =
        Request.Builder().url(url).header("Authorization", auth)
            .header("Content-Type", JSON).post(body.toRequestBody(JSON_MT)).build()

    private fun ensureOk(resp: okhttp3.Response) {
        check(resp.code in 200..299) { "couch ${resp.request.method} ${resp.request.url}: HTTP ${resp.code}" }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private val JSON = "application/json; charset=utf-8"
        private val JSON_MT = JSON.toMediaType()
    }
}

/** Thrown when a PUT loses the rev race (409). Callers re-GET and retry. */
class RevConflict(val id: String) : Exception("CouchDB 409 conflict for $id")

/** JSONArray helper that tolerates null. */
fun JSONArray?.orEmpty(): JSONArray = this ?: JSONArray()
