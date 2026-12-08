package com.devil.phoenixproject.resources

import com.devil.phoenixproject.presentation.powerloss.PowerLossCopy
import com.devil.phoenixproject.presentation.powerloss.PowerLossEnglish
import com.devil.phoenixproject.testutil.findProjectRoot
import com.devil.phoenixproject.testutil.readProjectFile
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Issue #1392 — the power-loss copy keys, the shipped strings and the phone resolver agree.
 *
 * Shared presentation state carries [PowerLossCopy] keys; the phone UI resolves them through
 * `PowerLossTextResolver.kt` against `power_loss_*` strings in six locales. Shared tests assert
 * rendered English through [PowerLossEnglish], so that table must equal `values/strings.xml`.
 */
class PowerLossCopyResourceParityTest {

    private val localeDirs = listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-nl")

    /** `power_loss_*` strings used directly by a screen rather than through [PowerLossCopy]. */
    private val directlyUsedKeys = setOf("power_loss_export_saved")

    @Test
    fun theEnglishReferenceMatchesTheDefaultStrings() {
        val strings = strings("values")
        assertEquals(PowerLossCopy.entries.toSet(), PowerLossEnglish.templates.keys, "Every copy entry has a template")
        for (copy in PowerLossCopy.entries) {
            assertEquals(
                strings[copy.resourceKey],
                PowerLossEnglish.templates.getValue(copy),
                "${copy.name} differs from values/strings.xml ${copy.resourceKey}",
            )
        }
    }

    @Test
    fun everyLocaleHasEveryCopyKey() {
        val keys = PowerLossCopy.entries.map { it.resourceKey }.toSet()
        for (dir in localeDirs) {
            val strings = strings(dir)
            val missing = keys - strings.keys
            assertTrue(missing.isEmpty(), "$dir/strings.xml is missing $missing")
            val blank = keys.filter { strings.getValue(it).isBlank() }
            assertTrue(blank.isEmpty(), "$dir/strings.xml has blank $blank")
        }
    }

    @Test
    fun noPowerLossStringIsOrphaned() {
        val owned = PowerLossCopy.entries.map { it.resourceKey }.toSet() + directlyUsedKeys
        val shipped = strings("values").keys.filter { it.startsWith("power_loss_") }.toSet()
        assertEquals(emptySet(), shipped - owned, "power_loss_ strings without a copy entry")
    }

    @Test
    fun theResolverMapsEveryEntryToItsOwnKey() {
        val path = "src/phoneMain/kotlin/com/devil/phoenixproject/presentation/powerloss/PowerLossTextResolver.kt"
        val source = requireNotNull(readProjectFile(path)) { "Could not read $path" }
        for (copy in PowerLossCopy.entries) {
            val mapping = "PowerLossCopy.${copy.name} -> Res.string.${copy.resourceKey}\n"
            assertTrue(source.contains(mapping), "The resolver must map ${copy.name} to ${copy.resourceKey}")
        }
    }

    private fun strings(dir: String): Map<String, String> {
        val file = File(findProjectRoot(), "shared/src/commonMain/composeResources/$dir/strings.xml")
        require(file.isFile) { "Missing ${file.path}" }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            val element = nodes.item(i) as org.w3c.dom.Element
            element.getAttribute("name") to (element.textContent ?: "")
        }
    }
}
