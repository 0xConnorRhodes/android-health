package com.connor.health.data

/** What the repositories need from the app: a Couch client built from the
 *  current on-device settings, and the database name for a suffix (the
 *  user-entered prefix + the fixed suffix). Read per call, so changing the
 *  connection in Settings takes effect without a process restart. */
interface HealthDeps {
    fun couch(): Couch
    fun db(suffix: String): String
}
