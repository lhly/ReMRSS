package top.zainzh.rearscreen

import android.content.BroadcastReceiver
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.util.Locale
import java.util.concurrent.Executors

/** One notification app directory per settings host, shared by visits to the picker. */
class NotificationAppCatalog(private val activity: MainActivity) {
    internal data class Snapshot(
        val apps: List<AppPickerModel.App>,
        val duplicateLabels: Map<String, Int>,
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val icons = LruCache<String, ImageBitmap>(64)
    private val listeners = mutableSetOf<() -> Unit>()
    private var packageChanges: BroadcastReceiver? = null
    private var closed = false
    private var generation = 0
    internal var snapshot by mutableStateOf(Snapshot(emptyList(), emptyMap()))
        private set
    internal var loading by mutableStateOf(false)
        private set
    internal var failure by mutableStateOf<String?>(null)
        private set
    internal var granted by mutableStateOf(queryGranted())
        private set

    fun prepare() {
        if (packageChanges == null) {
            packageChanges = observeAppPackageChanges(activity) { pkg ->
                pkg?.let { icons.remove(it) }
                refresh()
            }
            refresh()
        } else {
            val allowed = queryGranted()
            if (allowed != granted) {
                granted = allowed
                // A permission change can shrink visibility as well as expand it.
                snapshot = Snapshot(emptyList(), emptyMap())
                icons.evictAll()
                listeners.forEach { it() }
                refresh()
            }
        }
    }

    internal fun addListener(listener: () -> Unit) { listeners.add(listener) }
    internal fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    internal fun refresh() {
        if (closed) return
        val request = ++generation
        loading = true
        executor.execute {
            val result = runCatching {
                val manager = activity.packageManager
                val apps = manager.getInstalledApplications(0).asSequence()
                    .filter { it.packageName != activity.packageName }
                    .map {
                        AppPickerModel.App(it, manager.getApplicationLabel(it).toString(),
                            it.flags and ApplicationInfo.FLAG_SYSTEM != 0 ||
                                it.packageName.startsWith("com.android.") || it.packageName.startsWith("com.google.android.") ||
                                it.packageName.startsWith("android"))
                    }.toList()
                val sorted = appLetterGroups(apps, { it.name }, { it.info.packageName }).flatMap { it.apps }
                Snapshot(sorted, apps.groupingBy { it.name.lowercase(Locale.ROOT) }.eachCount())
            }
            activity.runOnUiThread {
                if (closed || request != generation) return@runOnUiThread
                result.getOrNull()?.let { snapshot = it }
                loading = false
                failure = result.exceptionOrNull()?.message
                listeners.forEach { it() }
            }
        }
    }

    internal fun icon(packageName: String): ImageBitmap? = icons.get(packageName)
    internal fun rememberIcon(packageName: String, icon: ImageBitmap) { icons.put(packageName, icon) }
    internal fun loadIcon(info: ApplicationInfo): ImageBitmap? =
        runCatching { activity.packageManager.getApplicationIcon(info).toBitmap(80, 80).asImageBitmap() }.getOrNull()

    fun close() {
        closed = true
        packageChanges?.let(activity::unregisterReceiver)
        packageChanges = null
        listeners.clear()
        executor.shutdownNow()
        icons.evictAll()
    }

    private fun queryGranted() =
        activity.checkSelfPermission("android.permission.QUERY_ALL_PACKAGES") == PackageManager.PERMISSION_GRANTED
}
