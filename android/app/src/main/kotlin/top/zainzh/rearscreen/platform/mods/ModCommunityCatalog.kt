package top.zainzh.rearscreen.platform.mods

import android.content.Context
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import top.zainzh.rearscreen.BuildConfig
import top.zainzh.rearscreen.UpdateNetwork
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.security.PublicKey
import javax.net.ssl.HttpsURLConnection

internal data class CommunityMod(
    val id: String,
    val name: String,
    val summary: String,
    val author: String,
    val authorFingerprint: String,
    val version: String,
    val versionCode: Int,
    val minimumAndroidApi: Int,
    val minimumHostVersionCode: Int,
    val url: URI,
    val sha256: String,
    val size: Int,
) {
    fun availability(installed: InstalledMod?, androidApi: Int = Build.VERSION.SDK_INT,
        hostVersion: Int = BuildConfig.VERSION_CODE): CommunityAvailability = when {
        installed != null && installed.authorFingerprint != authorFingerprint -> CommunityAvailability.OTHER_AUTHOR
        installed != null && installed.versionCode >= versionCode -> CommunityAvailability.INSTALLED
        androidApi < minimumAndroidApi || hostVersion < minimumHostVersionCode -> CommunityAvailability.INCOMPATIBLE
        installed == null -> CommunityAvailability.INSTALL
        else -> CommunityAvailability.UPDATE
    }
}

internal enum class CommunityAvailability { INSTALL, UPDATE, INSTALLED, INCOMPATIBLE, OTHER_AUTHOR }

internal class ModCommunityCatalog(
    private val catalogKey: PublicKey,
    private val acceptSequence: (Long) -> Unit = {},
    private val transfer: (URI, Int, Boolean) -> ByteArray,
) {
    constructor(
        context: Context,
        catalogKey: PublicKey = ModCommunitySignature.publicKey,
        connections: (URI) -> HttpsURLConnection = { it.toURL().openConnection() as HttpsURLConnection },
    ) : this(
        catalogKey,
        { sequence -> recordSequence(context.applicationContext, sequence) },
        { upstream, limit, release ->
            fetch(upstream, limit, release, UpdateNetwork.proxyEnabled(context), connections)
        },
    )

    fun list(): List<CommunityMod> {
        val signed = ModCommunitySignature.verify(transfer(indexUrl, ModCommunitySignature.MAX_SIGNED_BYTES, false), catalogKey)
        val entries = decode(signed.payload)
        acceptSequence(signed.sequence)
        return entries
    }

    /** Both the reviewed artifact and the author-signed metadata must match before showing consent. */
    suspend fun review(entry: CommunityMod): Pair<ByteArray, VerifiedModPackage> {
        requireReleaseUrl(entry.url)
        val bytes = try {
            transfer(entry.url, entry.size, true)
        } catch (_: SocketTimeoutException) {
            // Retry the same Release once, unless the caller has already cancelled.
            currentCoroutineContext().ensureActive()
            transfer(entry.url, entry.size, true)
        }
        require(bytes.size == entry.size)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(digest == entry.sha256)
        val candidate = ModPackageReader.read(bytes.inputStream())
        require(candidate.id == entry.id && candidate.name == entry.name && candidate.authorName == entry.author &&
            candidate.authorFingerprint == entry.authorFingerprint && candidate.version == entry.version &&
            candidate.versionCode == entry.versionCode && candidate.minimumAndroidApi == entry.minimumAndroidApi)
        return bytes to candidate
    }

    companion object {
        private const val MAX_ITEMS = 200
        internal val indexUrl = URI("https://raw.githubusercontent.com/lhly/ReMRSS-Mods/main/index.signed.json")
        const val SUBMIT_URL = "https://github.com/lhly/ReMRSS-Mods#submit"
        private val hex = Regex("[a-f0-9]{64}")
        private val idPattern = Regex("[a-z0-9][a-z0-9_.-]{2,63}")
        private val releasePath = Regex("/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases/download/[A-Za-z0-9_.+-]+/[A-Za-z0-9_.+-]+\\.zip")
        private val assetHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

        internal fun decode(bytes: ByteArray): List<CommunityMod> {
            require(bytes.size in 1..ModCommunitySignature.MAX_INDEX_BYTES)
            val root = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
            require(root.get("schemaVersion") == 1)
            val items = root.getJSONArray("mods")
            require(items.length() <= MAX_ITEMS)
            val ids = mutableSetOf<String>()
            return List(items.length()) { index ->
                val item = items.getJSONObject(index)
                val id = item.text("id", 64)
                require(idPattern.matches(id) && ids.add(id))
                val fingerprint = item.text("authorFingerprint", 64).also { require(hex.matches(it)) }
                val digest = item.text("sha256", 64).also { require(hex.matches(it)) }
                val url = URI(item.text("downloadUrl", 512)).also(::requireReleaseUrl)
                CommunityMod(id, item.text("name", 80), item.text("summary", 160), item.text("author", 80),
                    fingerprint, item.text("version", 80), item.number("versionCode"),
                    item.number("minimumAndroidApi"), item.number("minimumHostVersionCode"),
                    url, digest, item.number("size", ModPackageReader.MAX_ZIP_BYTES)).takeUnless {
                    val withdrawn = item.opt("withdrawn")
                    require(withdrawn == null || withdrawn is Boolean)
                    withdrawn == true
                }
            }.filterNotNull()
        }

        private fun JSONObject.text(key: String, length: Int): String =
            (get(key) as String).also { value ->
                require(value.isNotBlank() && value == value.trim() && value.length <= length && value.none(Char::isISOControl))
            }

        private fun JSONObject.number(key: String, max: Int = Int.MAX_VALUE): Int =
            (get(key) as Int).also { require(it in 1..max) }

        private fun https(uri: URI): Boolean =
            uri.scheme == "https" && uri.host != null && uri.port == -1 && uri.userInfo == null && uri.fragment == null

        private fun requireReleaseUrl(uri: URI) {
            require(https(uri) && uri.host == "github.com" && uri.rawQuery == null)
            val path = requireNotNull(uri.rawPath)
            require(releasePath.matches(path) && path.split('/').none { it == "." || it == ".." })
            val tag = path.split('/')[5]
            require(!tag.equals("latest", ignoreCase = true))
        }

        @Synchronized
        private fun recordSequence(context: Context, sequence: Long) {
            val store = context.getSharedPreferences("mod_community", Context.MODE_PRIVATE)
            val previous = store.getLong("catalog_sequence", 0)
            require(sequence >= previous) { "Community catalogue is older than the last verified version" }
            if (sequence > previous) check(store.edit().putLong("catalog_sequence", sequence).commit())
        }

        private fun fetch(initial: URI, limit: Int, release: Boolean, mirror: Boolean,
            connections: (URI) -> HttpsURLConnection): ByteArray {
            var current = initial
            repeat(4) {
                val connection = connections(UpdateNetwork.route(current, mirror))
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                try {
                    when (val response = connection.responseCode) {
                        200 -> {
                            require(connection.contentLengthLong <= limit)
                            return connection.inputStream.use { input ->
                                val output = ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    require(output.size() + count <= limit)
                                    output.write(buffer, 0, count)
                                }
                                output.toByteArray()
                            }
                        }
                        301, 302, 303, 307, 308 -> {
                            require(release)
                            current = UpdateNetwork.redirect(current, requireNotNull(connection.getHeaderField("Location")), mirror)
                            require(https(current) && current.host in assetHosts)
                        }
                        else -> error("HTTP $response")
                    }
                } finally {
                    connection.disconnect()
                }
            }
            error("Too many release asset redirects")
        }
    }
}
