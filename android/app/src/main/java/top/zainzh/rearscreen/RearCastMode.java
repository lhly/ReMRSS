package top.zainzh.rearscreen;

import android.content.Context;
import android.content.SharedPreferences;

/** A choice for the next cast. The running session always owns its own shutdown path. */
public final class RearCastMode {
    public static final String PREFS = "rear_cast_mode";
    public static final String VIRTUAL = "virtual_display";
    public static SharedPreferences preferences(Context context) { return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    public static boolean useVirtual(Context context) {
        return preferences(context).getBoolean(VIRTUAL, true);
    }
    public static void setVirtual(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(VIRTUAL, enabled).apply();
    }
}
