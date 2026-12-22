package com.connor.health

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every component the manifest declares must resolve to a real class.
 *  A provider with a wrong class name crashes the process at start,
 *  before any UI, which is how a package mismatch shipped in v26:
 *  the manifest named .data.AdbImportProvider and
 *  .data.AdbImportActivity while the classes live in the root
 *  package. */
class ManifestComponentsTest {
    @Test
    fun manifestComponentsExist() {
        val manifest = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).first { it.exists() }.readText()
        val names = Regex("""android:name="(\.[A-Za-z0-9_.]+)"""")
            .findAll(manifest).map { it.groupValues[1] }.toList()
        assertTrue("no components parsed", names.isNotEmpty())
        for (name in names) {
            val fqcn = "com.connor.health" + name
            try {
                Class.forName(fqcn, false, javaClass.classLoader)
            } catch (e: ClassNotFoundException) {
                throw AssertionError("Manifest component $fqcn does not exist")
            }
        }
    }
}
