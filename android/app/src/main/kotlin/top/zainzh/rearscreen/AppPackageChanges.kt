package top.zainzh.rearscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/** Observe the package changes that can change the contents or labels of an app catalog. */
internal fun observeAppPackageChanges(context: Context, onChange: (String?) -> Unit): BroadcastReceiver {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // A replacement also delivers PACKAGE_REPLACED. Don't publish an intermediate removal.
            if (intent.action in setOf(Intent.ACTION_PACKAGE_REMOVED, Intent.ACTION_PACKAGE_ADDED)
                && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            onChange(intent.data?.schemeSpecificPart)
        }
    }
    ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addAction(Intent.ACTION_PACKAGE_CHANGED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
    }, ContextCompat.RECEIVER_NOT_EXPORTED)
    return receiver
}
