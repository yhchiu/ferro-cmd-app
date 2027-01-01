package dev.ferro.commander

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class LocalizationGuardTest {
    private val projectRoot: File by lazy {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (!File(dir, "settings.gradle.kts").exists()) {
            dir = dir.parentFile ?: break
        }
        dir
    }

    private val mainJavaDir get() = File(projectRoot, "app/src/main/java/dev/ferro/commander")
    private val resDir get() = File(projectRoot, "app/src/main/res")

    // Files pending UI localization; shrinks to empty once localization completes.
    private val pendingUiFiles = setOf(
        "AndroidStorage.kt",
        "BatchRenameScreen.kt",
        "Browser.kt",
        "CommanderModel.kt",
        "ConflictDialog.kt",
        "Dialogs.kt",
        "DownloadDialog.kt",
        "FileListDialog.kt",
        "FileViewer.kt",
        "ImagePreview.kt",
        "KeystoreCredentials.kt",
        "MainActivity.kt",
        "RemoteDialog.kt",
        "RenameSettings.kt",
        "SelectionDialog.kt",
        "StreamFiles.kt",
        "TextEditor.kt",
    )

    @Test fun coreHasNoCjkStringsOrAndroidImports() {
        val coreDir = File(mainJavaDir, "core")
        assertTrue("core directory must exist", coreDir.isDirectory)
        val cjk = Regex("[\\u3400-\\u9FFF\\uF900-\\uFAFF]")
        val violations = mutableListOf<String>()
        coreDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                if (line.trimStart().startsWith("import android.")) {
                    violations += "${file.name}:${index + 1} imports android.*"
                }
                if (cjk.containsMatchIn(line)) {
                    violations += "${file.name}:${index + 1} contains CJK text: ${line.trim()}"
                }
            }
        }
        assertTrue("Core localization violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test fun appSourcesOutsideWhitelistHaveNoCjkLiterals() {
        val cjk = Regex("[\\u3400-\\u9FFF\\uF900-\\uFAFF]")
        val violations = mutableListOf<String>()
        mainJavaDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "kt" && it.name !in pendingUiFiles }
            .forEach { file ->
                file.readLines().forEachIndexed { index, line ->
                    val trimmed = line.trimStart()
                    if (!trimmed.startsWith("//") && !trimmed.startsWith("*") && cjk.containsMatchIn(line)) {
                        violations += "${file.name}:${index + 1} contains CJK text: $trimmed"
                    }
                }
            }
        assertTrue("Hardcoded CJK text violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    private data class StringResourceMap(
        val translatableStrings: Map<String, String>,
        val plurals: Map<String, Map<String, String>>,
    )

    private fun parseStringsXml(file: File): StringResourceMap {
        assertTrue("Missing resource file: $file", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val root = doc.documentElement
        val strings = linkedMapOf<String, String>()
        val plurals = linkedMapOf<String, Map<String, String>>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            when (node.tagName) {
                "string" -> {
                    if (node.getAttribute("translatable") == "false") continue
                    val name = node.getAttribute("name")
                    assertFalse("Duplicate string key $name in ${file.parentFile?.name}", name in strings)
                    strings[name] = node.textContent
                }
                "plurals" -> {
                    val name = node.getAttribute("name")
                    assertFalse("Duplicate plurals key $name in ${file.parentFile?.name}", name in plurals)
                    val items = linkedMapOf<String, String>()
                    val itemNodes = node.getElementsByTagName("item")
                    for (j in 0 until itemNodes.length) {
                        val item = itemNodes.item(j) as Element
                        items[item.getAttribute("quantity")] = item.textContent
                    }
                    plurals[name] = items
                }
            }
        }
        return StringResourceMap(strings, plurals)
    }

    private fun placeholders(text: String): List<String> =
        Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]").findAll(text).map { it.value }.sorted().toList()

    @Test fun allThreeLocalesHaveMatchingKeysAndFormatSpecifiers() {
        val en = parseStringsXml(File(resDir, "values/strings.xml"))
        val zhHant = parseStringsXml(File(resDir, "values-b+zh+Hant/strings.xml"))
        val zhHans = parseStringsXml(File(resDir, "values-b+zh+Hans/strings.xml"))

        for ((label, translated) in listOf("zh-Hant" to zhHant, "zh-Hans" to zhHans)) {
            val missingStrings = en.translatableStrings.keys - translated.translatableStrings.keys
            val extraStrings = translated.translatableStrings.keys - en.translatableStrings.keys
            assertTrue("$label missing strings: $missingStrings", missingStrings.isEmpty())
            assertTrue("$label extra strings: $extraStrings", extraStrings.isEmpty())

            for ((key, enValue) in en.translatableStrings) {
                val value = translated.translatableStrings.getValue(key)
                assertTrue("$label string $key must not be blank", value.isNotBlank())
                assertEquals(
                    "Placeholder mismatch for $key in $label",
                    placeholders(enValue),
                    placeholders(value),
                )
            }

            val missingPlurals = en.plurals.keys - translated.plurals.keys
            val extraPlurals = translated.plurals.keys - en.plurals.keys
            assertTrue("$label missing plurals: $missingPlurals", missingPlurals.isEmpty())
            assertTrue("$label extra plurals: $extraPlurals", extraPlurals.isEmpty())

            for ((key, enItems) in en.plurals) {
                val otherItems = translated.plurals.getValue(key)
                assertTrue("$label plurals $key must define 'other'", "other" in otherItems)
                val expectedPlaceholders = placeholders(enItems.getValue("other"))
                for ((qty, value) in otherItems) {
                    assertTrue("$label plurals $key[$qty] must not be blank", value.isNotBlank())
                    assertEquals(
                        "Placeholder mismatch for plurals $key[$qty] in $label",
                        expectedPlaceholders,
                        placeholders(value),
                    )
                }
            }
        }
    }
}
