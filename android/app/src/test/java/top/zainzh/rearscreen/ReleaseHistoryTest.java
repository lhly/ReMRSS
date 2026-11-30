package top.zainzh.rearscreen;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class ReleaseHistoryTest {
    private static final String LATEST = "v3.6.2";
    private static final int LATEST_CODE = 2021;

    private static JSONObject notes(String... added) throws org.json.JSONException {
        return new JSONObject().put("added", new JSONArray(added))
                .put("improved", new JSONArray()).put("fixed", new JSONArray());
    }

    private static JSONObject entry(String tag, JSONObject notes) throws org.json.JSONException {
        return new JSONObject().put("tag", tag).put("releaseNotes", notes);
    }

    private static JSONObject latestNotes() throws org.json.JSONException {
        return notes("Latest feature", "Repeated")
                .put("improved", new JSONArray().put("Latest optimization"))
                .put("fixed", new JSONArray().put("Latest repair"));
    }

    private static JSONArray history() throws org.json.JSONException {
        return new JSONArray()
                .put(entry("v3.3.3", notes("Old feature")))
                .put(entry("v3.5.0", notes("Installed feature")))
                .put(entry("v3.6.0", notes("Earlier feature", "Repeated")
                        .put("fixed", new JSONArray().put("Earlier repair"))))
                .put(entry("v3.6.1", notes("Middle feature")
                        .put("improved", new JSONArray().put("Middle optimization"))))
                .put(entry(LATEST, latestNotes()));
    }

    private static JSONObject manifest() throws org.json.JSONException {
        return new JSONObject(new UpdatePackage(LATEST, "3.6.2", LATEST_CODE,
                ProjectInfo.RELEASES + "/download/" + LATEST + "/ReMRSS-" + LATEST + ".apk",
                "a".repeat(64), 128, ProjectInfo.RELEASE_PACKAGE).toJson())
                .put("releaseNotes", latestNotes()).put("releaseHistory", history());
    }

    private static ReleaseUpdateChecker.Result evaluate(JSONObject manifest, String installed, int code) {
        return ReleaseUpdateChecker.evaluate(new ReleaseUpdateChecker.Response(200, manifest.toString()),
                installed, code);
    }

    @Test public void combinesOnlySubsequentStableReleasesNewestFirstAndDeduplicates() throws org.json.JSONException {
        ReleaseUpdateChecker.Result result = evaluate(manifest(), "v3.5.0", 2018);
        assertEquals(ReleaseUpdateChecker.Status.AVAILABLE, result.status);
        assertEquals(3, result.notesVersionCount);
        assertArrayEquals(new String[]{"Latest feature", "Repeated", "Middle feature", "Earlier feature"},
                result.notes.getAdded());
        assertArrayEquals(new String[]{"Latest optimization", "Middle optimization"}, result.notes.getImproved());
        assertArrayEquals(new String[]{"Latest repair", "Earlier repair"}, result.notes.getFixed());
        assertEquals(LATEST, result.apk.tag);
    }

    @Test public void adjacentUpdateAndPreviewToStableExcludeUnneededVersions() throws org.json.JSONException {
        for (String installed : new String[]{"v3.6.1", "v3.6.2-rc.1"}) {
            ReleaseUpdateChecker.Result result = evaluate(manifest(), installed, 2020);
            assertEquals(1, result.notesVersionCount);
            assertArrayEquals(new String[]{"Latest feature", "Repeated"}, result.notes.getAdded());
        }
        assertEquals(ReleaseUpdateChecker.Status.CURRENT, evaluate(manifest(), LATEST, LATEST_CODE).status);
        assertEquals(ReleaseUpdateChecker.Status.LOCAL_NEWER, evaluate(manifest(), "v4.0.0-rc.1", 2022).status);
    }

    @Test public void invalidOrUncoveredHistoryFallsBackWithoutChangingUpdateAvailability() throws org.json.JSONException {
        JSONObject missing = manifest();
        missing.remove("releaseHistory");
        JSONObject duplicate = manifest().put("releaseHistory", history().put(entry(LATEST, latestNotes())));
        JSONObject wrongLatest = manifest().put("releaseNotes", notes("Different"));
        JSONArray malformedEntries = history();
        malformedEntries.getJSONObject(2).put("releaseNotes", notes("x".repeat(501)));
        JSONObject malformed = manifest().put("releaseHistory", malformedEntries);
        JSONArray previewEntries = history();
        previewEntries.getJSONObject(2).put("tag", "v3.6.0-rc.1");
        JSONObject preview = manifest().put("releaseHistory", previewEntries);
        for (JSONObject candidate : new JSONObject[]{missing, duplicate, wrongLatest, malformed, preview}) {
            ReleaseUpdateChecker.Result result = evaluate(candidate, "v3.5.0", 2018);
            assertEquals(ReleaseUpdateChecker.Status.AVAILABLE, result.status);
            assertEquals(0, result.notesVersionCount);
            assertArrayEquals(ReleaseNotes.parseOptional(candidate).getAdded(), result.notes.getAdded());
        }
        assertEquals(0, evaluate(manifest(), "v3.5.1", 2018).notesVersionCount);
        assertEquals(0, evaluate(manifest(), "v3.3.2", 2014).notesVersionCount);
    }

    @Test public void restorationRetainsHistoryEvenWhenCombinedGroupExceedsSingleReleaseLimit() throws org.json.JSONException {
        JSONArray entries = history();
        for (int i = 2; i < 4; i++) {
            JSONArray group = new JSONArray();
            for (int j = 0; j < 12; j++) group.put("Feature " + i + "-" + j);
            entries.getJSONObject(i).getJSONObject("releaseNotes").put("added", group);
        }
        ReleaseUpdateChecker.Result original = evaluate(manifest().put("releaseHistory", entries), "v3.5.0", 2018);
        assertEquals(26, original.notes.getAdded().length);
        JSONObject saved = new JSONObject(original.toManifestJson());
        assertEquals(2, saved.getJSONObject("releaseNotes").getJSONArray("added").length());
        ReleaseUpdateChecker.Result restored = evaluate(saved, "v3.5.0", 2018);
        assertEquals(original.notesVersionCount, restored.notesVersionCount);
        assertArrayEquals(original.notes.getAdded(), restored.notes.getAdded());
        assertArrayEquals(original.notes.getImproved(), restored.notes.getImproved());
        assertArrayEquals(original.notes.getFixed(), restored.notes.getFixed());
    }
}
