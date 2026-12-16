package com.nourtube.app.core.ui

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads a module's `values/` and `values-ar/` string resources straight off disk.
 *
 * These are plain JVM unit tests — no Robolectric, no instrumentation, so there is no `Resources`
 * to ask. Parsing the XML is what lets a unit test assert things about the *translations*: that
 * every English key has an Arabic one, that the format specifiers match, that a particular sentence
 * still says what it must. Deliberately simple: the working directory of an AGP unit test is the
 * module directory, so the paths below are all it needs.
 */
object StringsXml {

    /** All `name -> value` pairs in [dir]/strings.xml (e.g. `"values"`, `"values-ar"`). */
    fun read(module: String, qualifier: String): Map<String, String> =
        parse(File(resolveModuleDir(module), "src/main/res/$qualifier/strings.xml"))

    /** Every `name` in [qualifier]'s strings.xml, in file order, INCLUDING duplicates. */
    fun keysInOrder(module: String, qualifier: String): List<String> =
        parseKeys(File(resolveModuleDir(module), "src/main/res/$qualifier/strings.xml"))

    /** Whether [module] has resources at all (some modules have no `res/`). */
    fun hasResources(module: String): Boolean =
        File(resolveModuleDir(module), "src/main/res/values/strings.xml").isFile

    /** The English value of [key] in this module (`:core-ui`). Fails loudly if it is missing. */
    fun english(key: String): String =
        read("core-ui", "values")[key] ?: error("no such string resource: $key")

    /**
     * The repository-root-relative directory of [module].
     *
     * A unit test runs with the module directory as its working directory, so the repo root is one
     * level up — but the same helper is used from several modules, so it walks up until it finds
     * `settings.gradle.kts` rather than assuming a depth.
     */
    fun resolveModuleDir(module: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        val root = requireNotNull(dir) { "could not find the repository root from ${File(".").absolutePath}" }
        return File(root, module)
    }

    private fun parse(file: File): Map<String, String> {
        require(file.isFile) { "missing string resources: $file" }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return buildMap {
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as Element
                put(element.getAttribute("name"), element.textContent)
            }
        }
    }

    private fun parseKeys(file: File): List<String> {
        require(file.isFile) { "missing string resources: $file" }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return buildList {
            for (i in 0 until nodes.length) add((nodes.item(i) as Element).getAttribute("name"))
        }
    }
}
