package top.zainzh.rearscreen.platform.mods

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import top.zainzh.rearscreen.AppPageWindow
import top.zainzh.rearscreen.ComposeTestHostActivity
import top.zainzh.rearscreen.R
import top.zainzh.rearscreen.UpdateNetwork
import top.zainzh.rearscreen.miuixContent
import java.io.ByteArrayOutputStream
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import javax.net.ssl.HttpsURLConnection
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ModCommunityComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComposeTestHostActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val host get() = compose.activity

    @Test fun twoExistingModsInstallAndUpgradeOnlyAfterReview() {
        val fresh = fixture("no-script-info")
        val counter = fixture("generic-counter")
        val author = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        fun counterRelease(new: Boolean): ByteArray {
            val files = readModTestEntries(counter)
            val manifest = JSONObject(files.getValue("manifest.json").decodeToString())
                .put("id", "community.fixture.counter")
            val optional = manifest.getJSONObject("capabilities").getJSONArray("optional")
            optional.put(JSONObject().put("name", "data.battery").put("minimumVersion", 1))
            if (new) {
                manifest.put("version", "0.2.0").put("versionCode", 2)
                optional.put(JSONObject().put("name", "rear.notification").put("minimumVersion", 1))
            } else {
                optional.put(JSONObject().put("name", "rear.info").put("minimumVersion", 1))
            }
            return signModTestArchive(manifest, files, author)
        }

        val v1 = counterRelease(false)
        val v2 = counterRelease(true)
        val firstEntry = catalogueEntry(fresh, "info")
        val updateEntry = catalogueEntry(v2, "counter")
        val publisher = newCatalogueSigner()
        val entries = signedIndex(JSONObject().put("schemaVersion", 1)
            .put("mods", JSONArray().put(firstEntry).put(updateEntry)), publisher)
        val corruptUpdate = AtomicBoolean(false)
        val timeoutNextUpdate = AtomicBoolean(false)
        val updateRequests = AtomicInteger(0)
        val catalog = ModCommunityCatalog(publisher.public) { uri, _, asset ->
            when {
                !asset -> entries
                uri == URI(firstEntry.getString("downloadUrl")) -> fresh
                uri == URI(updateEntry.getString("downloadUrl")) -> {
                    updateRequests.incrementAndGet()
                    if (timeoutNextUpdate.getAndSet(false)) throw SocketTimeoutException("Release asset response timed out")
                    if (corruptUpdate.get()) v2.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
                    else v2
                }
                else -> error("unexpected fixture URL")
            }
        }
        val firstId = firstEntry.getString("id")
        val updateId = updateEntry.getString("id")
        val firstAuthor = firstEntry.getString("authorFingerprint")
        val updateAuthor = updateEntry.getString("authorFingerprint")
        assertNull(ModPackageStore.installed(host, firstId))
        assertNull(ModPackageStore.installed(host, updateId))
        var page: ModSettingsPage? = null
        try {
            val existing = ModPackageStore.install(host, v1, ModInstallDecision(updateAuthor, setOf("data.battery", "rear.info")))
            ModPackageStore.setEnabled(host, existing.id, true)
            val model = requireNotNull(ModPackageStore.model(host, existing.id))
            ModPackageStore.commitModel(host, existing.id, model.revision, JSONObject().put("count", 37), model.config)

            page = mount(catalog)
            compose.onNodeWithTag("mod_import_zip").assertIsDisplayed()
            compose.onNodeWithTag("mod_community_entry").performClick()
            waitFor("mod_community_$firstId")
            capture("browse")
            val firstRow = compose.onNodeWithTag("mod_community_$firstId")
            firstRow.assertTextContains(text(R.string.community_install)).performClick()
            awaitReview()
            assertNull(ModPackageStore.installed(host, firstId))
            compose.onNodeWithText(host.getString(R.string.mod_review_install_title, firstEntry.getString("name"))).assertIsDisplayed()
            compose.onNodeWithTag("mod_review_details").assertDoesNotExist()
            capture("first-install-review")
            compose.onNodeWithTag("mod_review_details_toggle").performScrollTo().performClick()
            compose.onNodeWithText(host.getString(R.string.mod_review_fingerprint, firstAuthor)).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("mod_review_details_toggle").performScrollTo().performClick()
            compose.onNodeWithTag("mod_review_confirm").performClick()
            compose.waitUntil(10_000) { ModPackageStore.installed(host, firstId) != null }
            assertFalse(requireNotNull(ModPackageStore.installed(host, firstId)).enabled)
            compose.onNodeWithTag("mod_community_status_$firstId").assertTextContains(text(R.string.community_installed))

            val upgrade = compose.onNodeWithTag("mod_community_$updateId")
            corruptUpdate.set(true)
            upgrade.assertTextContains(text(R.string.community_update)).performClick()
            waitFor("mod_community_download_error")
            compose.onNodeWithTag("mod_install_review").assertDoesNotExist()
            assertEquals(1, ModPackageStore.installed(host, updateId)?.versionCode)
            assertEquals(1, updateRequests.get())

            corruptUpdate.set(false)
            timeoutNextUpdate.set(true)
            upgrade.assertIsEnabled().performClick()
            compose.waitUntil(10_000) { updateRequests.get() == 3 }
            awaitReview()
            assertEquals(3, updateRequests.get())
            val newGrant = compose.onNodeWithTag("mod_review_grant_rear.notification")
            val retained = compose.onNodeWithTag("mod_review_retained_data.battery")
            compose.onNodeWithText(host.getString(R.string.mod_review_versions, "0.1.0", "0.2.0")).assertIsDisplayed()
            newGrant.performScrollTo().assertIsOff()
            retained.assertDoesNotExist()
            compose.onNodeWithText(host.getString(R.string.mod_review_revoked, text(R.string.mod_review_rear_info))).performScrollTo().assertIsDisplayed()
            capture("upgrade-review")
            compose.onNodeWithTag("mod_review_details_toggle").performScrollTo().performClick()
            retained.performScrollTo().assertIsOn()
            compose.onNodeWithTag("mod_review_cancel").performClick()
            assertEquals(1, ModPackageStore.installed(host, updateId)?.versionCode)
            assertEquals(setOf("data.battery", "rear.info"), ModPackageStore.installed(host, updateId)?.grantedCapabilities)
            assertEquals(37, ModPackageStore.model(host, updateId)?.state?.getInt("count"))

            upgrade.performClick()
            awaitReview()
            newGrant.performScrollTo().assertIsOff().performClick()
            compose.onNodeWithTag("mod_review_confirm").performClick()
            compose.waitUntil(10_000) { ModPackageStore.installed(host, updateId)?.versionCode == 2 }
            val updated = requireNotNull(ModPackageStore.installed(host, updateId))
            assertTrue(updated.enabled)
            assertEquals(existing.logicalSessionId, updated.logicalSessionId)
            assertEquals(setOf("data.battery", "rear.notification"), updated.grantedCapabilities)
            assertEquals(37, ModPackageStore.model(host, updateId)?.state?.getInt("count"))
            compose.onNodeWithTag("mod_community_status_$updateId").assertTextContains(text(R.string.community_installed))

            compose.onNodeWithTag("mod_installed_tab").performClick()
            compose.onNodeWithTag("mod_import_zip").assertIsDisplayed()
        } finally {
            page?.let { mounted -> compose.runOnIdle { mounted.close() } }
            ModPackageStore.uninstall(host, firstId)
            ModPackageStore.uninstall(host, updateId)
        }
    }

    @Test fun unavailableDirectoryCanRetryAndReturnToLocalImport() {
        val offline = AtomicBoolean(true)
        val entry = catalogueEntry(fixture("no-script-info"), "info").put("summary",
            "A small rear-screen battery panel that shows the current level. Enable it only after reading the listed capabilities.")
        val publisher = newCatalogueSigner()
        val index = signedIndex(JSONObject().put("schemaVersion", 1).put("mods", JSONArray().put(entry)), publisher)
        val catalog = ModCommunityCatalog(publisher.public) { _, _, asset ->
            check(!asset)
            if (offline.get()) error("offline")
            index
        }
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val night = shell("cmd uimode night").substringAfterLast(' ')
        val font = shell("settings get system font_scale")
        val auto = shell("settings get system accelerometer_rotation")
        val rotation = shell("settings get system user_rotation").toIntOrNull() ?: 0
        var page: ModSettingsPage? = null
        try {
            shell("cmd uimode night yes")
            shell("settings put system font_scale 1.6")
            shell("wm user-rotation -d 0 lock 1")
            compose.waitUntil(10_000) {
                val config = host.resources.configuration
                config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.fontScale == 1.6f &&
                    config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            page = mount(catalog)
            compose.onNodeWithTag("mod_community_entry").performClick()
            waitFor("setting_recovery_link")
            compose.onNodeWithText(text(R.string.community_list_error)).assertIsDisplayed()
            offline.set(false)
            compose.onNodeWithTag("setting_recovery_link").performClick()
            val id = entry.getString("id")
            waitFor("mod_community_$id")
            compose.onNodeWithTag("mod_community_$id").assertIsDisplayed().assertTextContains(text(R.string.community_install))
            capture("browse-landscape")
            compose.onNodeWithTag("mod_installed_tab").performClick()
            compose.onNodeWithTag("mod_import_zip").assertIsDisplayed()
        } finally {
            page?.let { mounted -> compose.runOnIdle { mounted.close() } }
            shell("cmd uimode night $night")
            shell(if (font == "null") "settings delete system font_scale" else "settings put system font_scale $font")
            shell(if (auto == "1") "wm user-rotation -d 0 free" else "wm user-rotation -d 0 lock $rotation")
        }
    }

    @Test fun narrowCommunityKeepsLongMetadataAndStatusReachableAtCatalogLimit() {
        val name = "背屏智能日程与会议提醒、专注计时、天气及电量信息面板（支持离线工作、跨屏同步、通勤模式、多账户日历与不同时间区域的个性化显示设置以及多设备独立通知提醒策略）"
        val author = "North Atlantic Open Source Mobile Accessibility and Ambient Displays Collective"
        val summary = "Displays calendar events, transit reminders, weather, device battery levels and focus timers. All personal data stays on the device even when offline."
        val version = "4.0.0-rc.1.20261130.mobile-ambient-display-accessibility"
        check(name.length <= 80 && author.length <= 80 && summary.length <= 160 && version.length <= 80)
        val common = catalogueEntry(fixture("no-script-info"), "info")
        val longEntry = JSONObject(common.toString())
            .put("id", "audit.community.long").put("name", name)
            .put("author", author).put("summary", summary).put("version", version)
        val publisher = newCatalogueSigner()
        fun payload(count: Int): ByteArray {
            val entries = JSONArray()
            if (count > 0) entries.put(longEntry)
            for (index in 1 until count) {
                entries.put(JSONObject(common.toString()).put("id", "audit.community.$index")
                    .put("name", "Community module $index"))
            }
            return signedIndex(JSONObject().put("schemaVersion", 1).put("mods", entries), publisher, count.toLong() + 1)
        }
        val response = AtomicReference(payload(0))
        val catalog = ModCommunityCatalog(publisher.public) { _, _, asset ->
            check(!asset)
            response.get()
        }
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val oldFont = shell("settings get system font_scale")
        val oldNight = shell("cmd uimode night").substringAfterLast(' ')
        var page: ModSettingsPage? = null
        try {
            shell("settings put system font_scale 2.0")
            shell("cmd uimode night yes")
            compose.waitUntil(10_000) { host.resources.configuration.fontScale >= 1.99f }
            page = mount(catalog, width = 320.dp)
            compose.onNodeWithTag("mod_community_entry").performClick()
            val tab = compose.onNodeWithText(text(R.string.mod_tab_community), useUnmergedTree = true)
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            tab.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            capture("narrow-tabs")
            val tabLayout = layouts.single()
            assertTrue("community label must fit on one complete line: lines=${tabLayout.lineCount}, size=${tabLayout.size}",
                tabLayout.lineCount == 1 && !tabLayout.isLineEllipsized(0))
            compose.waitUntil(10_000) { compose.onAllNodesWithText(text(R.string.community_empty)).fetchSemanticsNodes().isNotEmpty() }
            fun refresh(count: Int) {
                response.set(payload(count))
                compose.onNodeWithTag("mod_installed_tab").performClick()
                compose.onNodeWithTag("mod_community_entry").performClick()
            }
            refresh(1)
            val rowTag = "mod_community_audit.community.long"
            val statusTag = "mod_community_status_audit.community.long"
            waitFor(rowTag)
            val row = compose.onNodeWithTag(rowTag).assertHasClickAction()
            row.assertTextContains(name).assertTextContains(summary)
                .assertTextContains(host.getString(R.string.mod_review_install_identity, author, version))
            val list = compose.onNodeWithTag("mod_community_list")
            list.performScrollToKey("audit.community.long")
            compose.onNodeWithTag(statusTag, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            capture("narrow-long-status")
            refresh(200)
            compose.waitUntil(10_000) {
                runCatching {
                    list.performScrollToKey("audit.community.199")
                    true
                }.getOrDefault(false)
            }
            compose.onNodeWithTag("mod_community_audit.community.199").assertIsDisplayed().assertHasClickAction()
            compose.onNodeWithTag("mod_community_status_audit.community.199", useUnmergedTree = true).performScrollTo()
                .assertIsDisplayed()
        } finally {
            page?.let { mounted -> compose.runOnIdle { mounted.close() } }
            shell("cmd uimode night $oldNight")
            shell(if (oldFont == "null") "settings delete system font_scale" else "settings put system font_scale $oldFont")
        }
    }

    @Test fun existingMirrorWorksWhenDirectGitHubIsBlockedAndRejectsUntrustedDirectories() {
        val files = readModTestEntries(fixture("no-script-info"))
        val manifest = JSONObject(files.getValue("manifest.json").decodeToString())
            .put("id", "community.fixture.mirror-battery")
        val author = newCatalogueSigner()
        val oldPackage = signModTestArchive(manifest, files, author)
        manifest.put("version", "0.2.0").put("versionCode", 2)
        manifest.getJSONObject("capabilities").getJSONArray("optional")
            .put(JSONObject().put("name", "rear.scene").put("minimumVersion", 1))
        val battery = signModTestArchive(manifest, files, author)
        val entry = catalogueEntry(battery, "info")
        val index = JSONObject().put("schemaVersion", 1).put("mods", JSONArray().put(entry))
        val publisher = newCatalogueSigner()
        val current = signedIndex(index, publisher, 2)
        val response = AtomicReference(current)
        val asset = URI(entry.getString("downloadUrl"))
        val cdn = URI("https://release-assets.githubusercontent.com/reviewed/mod.zip")
        val requests = java.util.concurrent.CopyOnWriteArrayList<URI>()
        val priorProxy = UpdateNetwork.proxyEnabled(host)
        val id = entry.getString("id")
        val fingerprint = entry.getString("authorFingerprint")
        val catalog = ModCommunityCatalog(host, publisher.public) { request ->
            requests.add(request)
            if (request.host != "gh-proxy.com") throw UnknownHostException("Direct GitHub denied by test")
            when (request) {
                UpdateNetwork.route(ModCommunityCatalog.indexUrl, true) -> responseFrom(request, response.get())
                UpdateNetwork.route(asset, true) -> responseFrom(request, byteArrayOf(), cdn.toString())
                UpdateNetwork.route(cdn, true) -> responseFrom(request, battery)
                else -> error("unexpected mirror request")
            }
        }
        var page: ModSettingsPage? = null
        try {
            check(ModPackageStore.installed(host, id) == null)
            val original = setOf("data.battery")
            val previous = ModPackageStore.install(host, oldPackage, ModInstallDecision(fingerprint, original))
            ModPackageStore.setEnabled(host, id, true)
            UpdateNetwork.setProxyEnabled(host, false)
            page = mount(catalog)
            compose.onNodeWithTag("mod_community_entry").performClick()
            waitFor("setting_recovery_link")
            assertEquals(listOf(ModCommunityCatalog.indexUrl), requests.toList())

            UpdateNetwork.setProxyEnabled(host, true)
            compose.onNodeWithTag("setting_recovery_link").performClick()
            waitFor("mod_community_$id")
            compose.onNodeWithTag("mod_community_$id").assertTextContains(text(R.string.community_update)).performClick()
            awaitReview()
            assertEquals(listOf(UpdateNetwork.route(asset, true), UpdateNetwork.route(cdn, true)), requests.takeLast(2))
            compose.onNodeWithTag("mod_review_grant_rear.scene").assertIsOff()
            compose.onNodeWithTag("mod_review_confirm").performClick()
            compose.waitUntil(10_000) { ModPackageStore.installed(host, id)?.versionCode == 2 }
            val updated = requireNotNull(ModPackageStore.installed(host, id))
            assertTrue(updated.enabled)
            assertEquals(original, updated.grantedCapabilities)
            assertEquals(previous.logicalSessionId, updated.logicalSessionId)

            fun rejectDirectory(bytes: ByteArray) {
                response.set(bytes)
                compose.onNodeWithTag("mod_installed_tab").performClick()
                compose.onNodeWithTag("mod_community_entry").performClick()
                waitFor("setting_recovery_link")
                compose.onNodeWithTag("mod_community_$id").assertDoesNotExist()
            }
            rejectDirectory(index.toString().toByteArray())
            rejectDirectory(signedIndex(index, newCatalogueSigner(), 3))
            rejectDirectory(JSONObject(current.decodeToString()).put("sequence", 3).toString().toByteArray())
            rejectDirectory(signedIndex(index, publisher, 1))
        } finally {
            page?.let { mounted -> compose.runOnIdle { mounted.close() } }
            UpdateNetwork.setProxyEnabled(host, priorProxy)
            ModPackageStore.uninstall(host, id)
        }
    }

    private fun responseFrom(request: URI, content: ByteArray, location: String? = null) =
        object : HttpsURLConnection(request.toURL()) {
            override fun getResponseCode() = if (location == null) 200 else 302
            override fun getHeaderField(name: String?) = if (name == "Location") location else null
            override fun getContentLengthLong() = content.size.toLong()
            override fun getInputStream() = content.inputStream()
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getCipherSuite() = "fixture"
            override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
            override fun getServerCertificates(): Array<java.security.cert.Certificate>? = null
        }

    private fun newCatalogueSigner(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun signedIndex(index: JSONObject, key: KeyPair, sequence: Long = 1): ByteArray {
        val payload = index.toString().toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(ModCommunitySignature.signingPrefix(sequence))
            update(payload)
            sign()
        }
        return JSONObject().put("format", "remrss.community.index.v1").put("sequence", sequence)
            .put("payload", Base64.encodeToString(payload, Base64.NO_WRAP))
            .put("signature", Base64.encodeToString(signature, Base64.NO_WRAP)).toString().toByteArray()
    }

    private fun mount(catalog: ModCommunityCatalog, width: Dp? = null): ModSettingsPage {
        lateinit var page: ModSettingsPage
        compose.activityRule.scenario.onActivity { context ->
            page = ModSettingsPage(context, null, null, navigateBack = {}, openDetail = {},
                communityCatalog = catalog)
            page.setInventoryVisible(true)
            context.miuixContent {
                AppPageWindow {
                    if (width == null) {
                        page.TabContent(Modifier.fillMaxSize(), rememberLazyListState(), 24.dp, true) {}
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.width(width).fillMaxHeight()) {
                                page.TabContent(Modifier.fillMaxSize(), rememberLazyListState(), 24.dp, true) {}
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        return page
    }

    private fun fixture(name: String) =
        instrumentation.context.assets.open("platform/mods/$name.zip").use { it.readBytes() }

    private fun catalogueEntry(zip: ByteArray, asset: String): JSONObject {
        val pkg = ModPackageReader.read(zip.inputStream())
        return JSONObject().put("id", pkg.id).put("name", pkg.name).put("summary", "Existing ReMRSS sample")
            .put("author", pkg.authorName).put("authorFingerprint", pkg.authorFingerprint)
            .put("version", pkg.version).put("versionCode", pkg.versionCode)
            .put("minimumAndroidApi", pkg.minimumAndroidApi).put("minimumHostVersionCode", 2027)
            .put("downloadUrl", "https://github.com/test-owner/test-mods/releases/download/v${pkg.version}/$asset.zip")
            .put("sha256", manifestDigest(zip)).put("size", zip.size)
    }

    private fun text(resource: Int) = host.getString(resource)
    private fun waitFor(tag: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
    private fun awaitReview() = compose.waitUntil(10_000) {
        compose.onAllNodesWithTag("mod_install_review").fetchSemanticsNodes().isNotEmpty()
    }

    private fun capture(name: String) {
        val full = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val width = if (full.width > full.height) 660 else 420
        val bitmap = Bitmap.createScaledBitmap(full, width, full.height * width / full.width, true)
        try {
            val bytes = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes))
            instrumentation.addResults(Bundle().apply {
                putString("community-$name", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
            })
        } finally {
            if (bitmap !== full) bitmap.recycle()
            full.recycle()
        }
    }
}
