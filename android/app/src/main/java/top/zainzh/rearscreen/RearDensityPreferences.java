package top.zainzh.rearscreen;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.BiConsumer;

/** App-owned preferences; the chosen value is explicitly passed to the shell session. */
public final class RearDensityPreferences {
    private static final String PREFS = "rear_density_compatibility";
    public static SharedPreferences preferences(Context context) { return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static String key(String packageName) { return "enabled:" + VirtualCastRequest.packageName(packageName); }
    static String dpiKey(String packageName) { return "dpi:" + VirtualCastRequest.packageName(packageName); }
    public static boolean enabled(Context context, String packageName) {
        return BuildConfig.VIRTUAL_CAST_ENABLED && preferences(context).getBoolean(key(packageName), false);
    }
    public static void setEnabled(Context context, String packageName, boolean enabled) {
        if (BuildConfig.VIRTUAL_CAST_ENABLED) preferences(context).edit().putBoolean(key(packageName), enabled).apply();
    }
    /** Updates only the explicitly supplied apps in one preferences transaction. */
    public static void setAllEnabled(Context context, Collection<String> packageNames, boolean enabled) {
        updateApps(context, packageNames, (editor, packageName) -> editor.putBoolean(key(packageName), enabled));
    }
    /** Restores the disabled switch and default density for the supplied apps only. */
    public static void resetAll(Context context, Collection<String> packageNames) {
        updateApps(context, packageNames, (editor, packageName) -> {
            editor.remove(key(packageName));
            editor.remove(dpiKey(packageName));
        });
    }
    private static void updateApps(Context context, Collection<String> packageNames,
                                   BiConsumer<SharedPreferences.Editor, String> update) {
        if (packageNames == null) throw new IllegalArgumentException("App package list is required");
        Set<String> normalized = new LinkedHashSet<>();
        for (String packageName : packageNames) normalized.add(VirtualCastRequest.packageName(packageName));
        if (!BuildConfig.VIRTUAL_CAST_ENABLED || normalized.isEmpty()) return;
        SharedPreferences.Editor editor = preferences(context).edit();
        for (String packageName : normalized) update.accept(editor, packageName);
        if (!editor.commit()) throw new IllegalStateException("Unable to save density compatibility choices");
    }
    public static int layoutDensity(Context context, String packageName) {
        String key = dpiKey(packageName);
        int value;
        try { value = preferences(context).getInt(key, 0); }
        catch (ClassCastException corrupt) { return 0; }
        return validLayoutDensity(value);
    }
    static int validLayoutDensity(int value) {
        return value >= 72 && value <= 640 ? value : 0;
    }
    public static void setLayoutDensity(Context context, String packageName, int value) {
        if (value != 0 && (value < 72 || value > 640)) throw new IllegalArgumentException("Invalid layout density");
        String key = dpiKey(packageName);
        if (!BuildConfig.VIRTUAL_CAST_ENABLED) return;
        SharedPreferences.Editor edit = preferences(context).edit();
        if (value == 0) edit.remove(key); else edit.putInt(key, value);
        edit.apply();
    }
}
