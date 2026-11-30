package top.zainzh.rearscreen.platform.mods

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import top.zainzh.rearscreen.AppPageWindow
import top.zainzh.rearscreen.ComposeTestHostActivity
import top.zainzh.rearscreen.miuixContent
import java.security.KeyPairGenerator

/** Measure the actual installed inventory refresh from the UI thread against signed, locally installed Mods. */
class ModInventoryRefreshTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val target = instrument.targetContext

    @Test fun inventoryRefreshCanFindNewAndRemovedEntries() {
        val base = instrument.context.assets.open("platform/mods/no-script-info.zip").use { it.readBytes() }
        val author = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val installed = mutableListOf<String>()
        fun install(index: Int): String {
            val entries = readModTestEntries(base)
            val id = "audit.inventory.mod.$index"
            val manifest = JSONObject(entries.getValue("manifest.json").decodeToString())
                .put("id", id).put("name", "Inventory %03d".format(java.util.Locale.ROOT, index))
            val archive = signModTestArchive(manifest, entries, author)
            val pkg = ModPackageReader.read(archive.inputStream())
            ModPackageStore.install(target, archive,
                ModInstallDecision(pkg.authorFingerprint, pkg.requiredCapabilities.map { it.name }.toSet()))
            installed += id
            return id
        }
        try {
            repeat(80) { install(it) }
            ActivityScenario.launch(ComposeTestHostActivity::class.java).use { scenario ->
                lateinit var page: ModSettingsPage
                scenario.onActivity { activity ->
                    page = ModSettingsPage(activity, null, null, navigateBack = {}, openDetail = {})
                    page.setInventoryVisible(true)
                    activity.miuixContent { AppPageWindow { page.Content(active = true) } }
                }
                val list = compose.onNodeWithTag("mod_management_scroll")
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("mod_detail_entry_${installed.first()}").fetchSemanticsNodes().isNotEmpty()
                }
                val wall = mutableListOf<Double>()
                val cpu = mutableListOf<Double>()
                repeat(8) {
                    scenario.onActivity {
                        val start = SystemClock.elapsedRealtimeNanos()
                        val cpuStart = Debug.threadCpuTimeNanos()
                        page.reload()
                        cpu += (Debug.threadCpuTimeNanos() - cpuStart) / 1e6
                        wall += (SystemClock.elapsedRealtimeNanos() - start) / 1e6
                    }
                    compose.waitForIdle()
                }
                instrument.addResults(Bundle().apply {
                    putString("inventory-ui-wall-ms", wall.joinToString(","))
                    putString("inventory-ui-cpu-ms", cpu.joinToString(","))
                })
                val new = install(80)
                scenario.onActivity { page.reload() }
                compose.waitUntil(10_000) {
                    runCatching {
                        list.performScrollToNode(hasTestTag("mod_detail_entry_$new"))
                        true
                    }.getOrDefault(false)
                }
                compose.onNodeWithTag("mod_detail_entry_$new").assertIsDisplayed()
                ModPackageStore.uninstall(target, new)
                installed.remove(new)
                scenario.onActivity { page.reload() }
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("mod_detail_entry_$new").fetchSemanticsNodes().isEmpty()
                }
                list.performScrollToNode(hasTestTag("mod_detail_entry_${installed.last()}"))
                compose.onNodeWithTag("mod_detail_entry_${installed.last()}").assertIsDisplayed()
                scenario.onActivity { page.close() }
            }
        } finally {
            installed.asReversed().forEach { ModPackageStore.uninstall(target, it) }
        }
    }
}
