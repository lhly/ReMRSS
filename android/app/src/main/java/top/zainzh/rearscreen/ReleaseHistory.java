package top.zainzh.rearscreen;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Optional selected-release history carried alongside the unchanged latest-release notes. */
final class ReleaseHistory {
    static final int MAX_HISTORY_BYTES = 192 * 1024;
    private static final String FIRST_TAG = "v3.3.3";

    private final List<Entry> entries;

    private static final class Entry {
        final String tag;
        final ReleaseUpdateChecker.Version version;
        final ReleaseNotes notes;

        Entry(String tag, ReleaseUpdateChecker.Version version, ReleaseNotes notes) {
            this.tag = tag;
            this.version = version;
            this.notes = notes;
        }
    }

    static final class Selection {
        final ReleaseNotes notes;
        final int count;

        Selection(ReleaseNotes notes, int count) {
            this.notes = notes;
            this.count = count;
        }
    }

    private ReleaseHistory(List<Entry> entries) { this.entries = entries; }

    static ReleaseHistory parseOptional(JSONObject manifest, String latestTag, ReleaseNotes latestNotes) {
        Object raw = manifest.opt("releaseHistory");
        if (!(raw instanceof JSONArray) || latestNotes.isEmpty()) return null;
        JSONArray array = (JSONArray) raw;
        if (array.length() == 0 || array.toString().getBytes(StandardCharsets.UTF_8).length > MAX_HISTORY_BYTES) {
            return null;
        }
        List<Entry> entries = new ArrayList<>();
        ReleaseUpdateChecker.Version latest = ReleaseUpdateChecker.Version.parse(latestTag);
        if (latest == null) return null;
        ReleaseUpdateChecker.Version previous = null;
        try {
            for (int index = 0; index < array.length(); index++) {
                JSONObject entry = array.getJSONObject(index);
                Object value = entry.get("tag");
                if (!(value instanceof String)) return null;
                String tag = (String) value;
                ReleaseUpdateChecker.Version version = ReleaseUpdateChecker.Version.parse(tag);
                if (version == null || !ReleaseUpdateChecker.Version.isPublishedTag(tag)
                        || version.compareTo(latest) > 0
                        || (version.isPrerelease() && (!latest.isPrerelease() || !version.sameCore(latest)))
                        || (previous != null && version.compareTo(previous) <= 0)) return null;
                ReleaseNotes notes = ReleaseNotes.parseOptional(entry);
                if (notes.isEmpty()) return null;
                entries.add(new Entry(tag, version, notes));
                previous = version;
            }
        } catch (JSONException malformed) {
            return null;
        }
        Entry last = entries.get(entries.size() - 1);
        if (!FIRST_TAG.equals(entries.get(0).tag) || !latestTag.equals(last.tag)
                || !latestNotes.sameContent(last.notes)) return null;
        return new ReleaseHistory(entries);
    }

    /** Finalized release cycles use the stable summary; active cycles require the installed preview tag. */
    Selection select(ReleaseUpdateChecker.Version installed, ReleaseNotes latestNotes) {
        boolean covered = false;
        boolean targetPreview = entries.get(entries.size() - 1).version.isPrerelease();
        if (!targetPreview && installed.isPrerelease() && installed.compareTo(entries.get(0).version) >= 0) {
            covered = true;
        }
        List<ReleaseNotes> selected = new ArrayList<>();
        // Newest first, while keeping each version's original bullet ordering.
        for (int index = entries.size() - 1; index >= 0; index--) {
            Entry entry = entries.get(index);
            int order = entry.version.compareTo(installed);
            if (order == 0 || (installed.isPrerelease() && !entry.version.isPrerelease()
                    && entry.version.sameCore(installed))) covered = true;
            if (order > 0) selected.add(entry.notes);
        }
        if (!covered || selected.isEmpty()) return new Selection(latestNotes, 0);
        return new Selection(ReleaseNotes.combine(selected), selected.size());
    }

    JSONArray toJson() throws JSONException {
        JSONArray array = new JSONArray();
        for (Entry entry : entries) {
            array.put(new JSONObject().put("tag", entry.tag).put("releaseNotes", entry.notes.toJson()));
        }
        return array;
    }
}
