package top.zainzh.rearscreen;

import android.content.Context;

/** The preview channel includes both previews and newer stable releases. */
enum UpdateChannel {
    STABLE("stable", R.string.ui_update_channel_stable, ProjectInfo.VERSION_MANIFEST),
    PREVIEW("preview", R.string.ui_update_channel_preview, ProjectInfo.PREVIEW_MANIFEST);

    private static final String PREFERENCE = "update_channel";
    final String value;
    final int label;
    final String manifestUrl;

    UpdateChannel(String value, int label, String manifestUrl) {
        this.value = value;
        this.label = label;
        this.manifestUrl = manifestUrl;
    }

    static UpdateChannel defaultForTag(String tag) {
        ReleaseUpdateChecker.Version version = ReleaseUpdateChecker.Version.parse(tag);
        return version != null && version.isPrerelease() ? PREVIEW : STABLE;
    }

    static UpdateChannel resolve(String saved, String installedTag) {
        for (UpdateChannel channel : values()) {
            if (channel.value.equals(saved)) return channel;
        }
        return defaultForTag(installedTag);
    }

    static UpdateChannel read(Context context) {
        String saved = context.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE).getString(PREFERENCE, null);
        UpdateChannel channel = resolve(saved, BuildConfig.SOURCE_TAG);
        if (saved == null) channel.save(context);
        return channel;
    }

    void save(Context context) {
        context.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE).edit().putString(PREFERENCE, value).apply();
    }
}
