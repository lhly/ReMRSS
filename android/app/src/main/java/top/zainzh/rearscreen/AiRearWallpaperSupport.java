package top.zainzh.rearscreen;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Build;

/** Keep shared verified capabilities separate from the guarded experimental wallpaper launcher. */
final class AiRearWallpaperSupport {
    private static final String ALLOW_UNLOCKED = "allow_unlocked_launch";

    private AiRearWallpaperSupport() {}

    static boolean supported() {
        return "popsicle".equals(Build.DEVICE);
    }

    /** The wallpaper launcher is validated for popsicle and is open for guarded pandora experiments. */
    static boolean launcherSupported() {
        return launcherSupportedDevice(Build.DEVICE);
    }

    static boolean launcherSupportedDevice(String device) {
        return "popsicle".equals(device) || "pandora".equals(device);
    }

    static boolean ready(Context context) {
        return supported() && TaskServiceManager.hasAuthorizedService(context);
    }

    static boolean launcherReady(Context context) {
        return launcherSupported() && TaskServiceManager.hasAuthorizedService(context);
    }

    static boolean supportedServiceUid(int uid) {
        return uid == 2000 || uid == 0;
    }

    static boolean unlockedLaunchEnabled(Context context) {
        return context.getSharedPreferences(AiRearWallpaperBinding.PREFS, Context.MODE_PRIVATE)
                .getBoolean(ALLOW_UNLOCKED, false);
    }

    static void setUnlockedLaunchEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(AiRearWallpaperBinding.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(ALLOW_UNLOCKED, enabled).apply();
    }

    static boolean allowsShortcut(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && allowsShortcut(keyguard.isDeviceLocked(), unlockedLaunchEnabled(context));
    }

    static boolean allowsShortcut(boolean deviceLocked, boolean allowUnlocked) {
        return deviceLocked || allowUnlocked;
    }
}
