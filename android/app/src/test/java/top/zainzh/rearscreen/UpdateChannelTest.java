package top.zainzh.rearscreen;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class UpdateChannelTest {
    private static JSONObject notes(String item) throws JSONException {
        return new JSONObject().put("added", new JSONArray().put(item))
                .put("improved", new JSONArray()).put("fixed", new JSONArray());
    }

    private static JSONObject entry(String tag, String item) throws JSONException {
        return new JSONObject().put("tag", tag).put("releaseNotes", notes(item));
    }

    private static JSONObject manifest(String tag, int code, int minimum) throws JSONException {
        JSONObject result = new JSONObject(new UpdatePackage(tag, tag.substring(1), code,
                ProjectInfo.RELEASES + "/download/" + tag + "/ReMRSS-" + tag + ".apk", "a".repeat(64),
                128, ProjectInfo.RELEASE_PACKAGE, minimum).toJson());
        return result.put("releaseNotes", notes(tag));
    }

    private static ReleaseUpdateChecker.Result evaluate(JSONObject manifest, String installed, int code,
                                                        UpdateChannel channel, int sdk) {
        return ReleaseUpdateChecker.evaluate(new ReleaseUpdateChecker.Response(200, manifest.toString()),
                installed, code, channel, sdk);
    }

    @Test public void installationKindDefaultsAndExplicitPreferencePersists() {
        assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve(null, "v3.6.2"));
        assertEquals(UpdateChannel.PREVIEW, UpdateChannel.resolve(null, "v4.0.0-rc.6"));
        assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve("stable", "v4.0.0-rc.6"));
        assertEquals(UpdateChannel.PREVIEW, UpdateChannel.resolve("preview", "v4.0.0"));
    }

    @Test public void routesExactlyOneRequestToTheSelectedFeedIncludingProxy() throws Exception {
        AtomicReference<URL> requested = new AtomicReference<>();
        ReleaseUpdateChecker.RawManifestFetcher fetch = new ReleaseUpdateChecker.RawManifestFetcher(
                () -> false, url -> {
            requested.set(url);
            return new HttpURLConnection(url) {
                @Override public void connect() {}
                @Override public void disconnect() {}
                @Override public boolean usingProxy() { return false; }
                @Override public int getResponseCode() { return 404; }
            };
        });
        fetch.fetch(UpdateChannel.STABLE);
        assertEquals(ProjectInfo.VERSION_MANIFEST, requested.get().toString());
        fetch.fetch(UpdateChannel.PREVIEW);
        assertEquals(ProjectInfo.PREVIEW_MANIFEST, requested.get().toString());
        ReleaseUpdateChecker.RawManifestFetcher proxied = new ReleaseUpdateChecker.RawManifestFetcher(
                () -> true, url -> {
            requested.set(url);
            return new HttpURLConnection(url) {
                @Override public void connect() {}
                @Override public void disconnect() {}
                @Override public boolean usingProxy() { return false; }
                @Override public int getResponseCode() { return 404; }
            };
        });
        proxied.fetch(UpdateChannel.PREVIEW);
        assertEquals(UpdateNetwork.PROXY + ProjectInfo.PREVIEW_MANIFEST, requested.get().toString());
    }

    @Test public void channelsNeverDowngradeAndPreviewAcceptsFinalStable() throws JSONException {
        JSONObject preview = manifest("v4.0.0-rc.10", 2031, 36);
        assertEquals(ReleaseUpdateChecker.Status.INVALID_RESPONSE,
                evaluate(preview, "v3.6.2", 2021, UpdateChannel.STABLE, 36).status);
        assertEquals(ReleaseUpdateChecker.Status.AVAILABLE,
                evaluate(preview, "v4.0.0-rc.6", 2027, UpdateChannel.PREVIEW, 36).status);
        assertEquals(ReleaseUpdateChecker.Status.LOCAL_NEWER,
                evaluate(preview, "v4.0.0-rc.6", 2032, UpdateChannel.PREVIEW, 36).status);
        assertEquals(ReleaseUpdateChecker.Status.LOCAL_NEWER,
                evaluate(manifest("v3.6.2", 2021, 24), "v4.0.0-rc.6", 2027, UpdateChannel.STABLE, 36).status);
        for (UpdateChannel channel : UpdateChannel.values()) {
            assertEquals(ReleaseUpdateChecker.Status.AVAILABLE,
                    evaluate(manifest("v4.0.0", 2032, 36), "v4.0.0-rc.10", 2031, channel, 36).status);
        }
    }

    @Test public void unsupportedSdkNeverOffersDownloadAndMetadataSurvivesRestoration() throws JSONException {
        JSONObject preview = manifest("v4.0.0-rc.6", 2027, 36);
        ReleaseUpdateChecker.Result result = evaluate(preview, "v3.6.2", 2021, UpdateChannel.PREVIEW, 35);
        assertEquals(ReleaseUpdateChecker.Status.INCOMPATIBLE, result.status);
        assertEquals(36, result.apk.minSdk);
        assertEquals(36, new JSONObject(result.toManifestJson()).getInt("minSdk"));
        preview.remove("minSdk");
        assertEquals(ReleaseUpdateChecker.Status.INVALID_RESPONSE,
                evaluate(preview, "v3.6.2", 2021, UpdateChannel.PREVIEW, 36).status);
        preview.put("minSdk", "36");
        assertEquals(ReleaseUpdateChecker.Status.INVALID_RESPONSE,
                evaluate(preview, "v3.6.2", 2021, UpdateChannel.PREVIEW, 36).status);
    }

    @Test public void previewHistoryUsesOnlyLaterEntriesAndRestoresSameRange() throws JSONException {
        String target = "v4.0.0-rc.6";
        JSONObject preview = manifest(target, 2027, 36).put("releaseHistory", new JSONArray()
                .put(entry("v3.3.3", "old"))
                .put(entry("v3.6.2", "stable"))
                .put(entry("v4.0.0-rc.1", "first"))
                .put(entry("v4.0.0-rc.2", "second"))
                .put(entry("v4.0.0-rc.3", "third"))
                .put(entry(target, target)));
        ReleaseUpdateChecker.Result result = evaluate(preview, "v4.0.0-rc.2", 2023, UpdateChannel.PREVIEW, 36);
        assertEquals(2, result.notesVersionCount);
        assertArrayEquals(new String[]{target, "third"}, result.notes.getAdded());
        assertEquals(4, evaluate(preview, "v3.6.2", 2021, UpdateChannel.PREVIEW, 36).notesVersionCount);
        ReleaseUpdateChecker.Result restored = evaluate(new JSONObject(result.toManifestJson()),
                "v4.0.0-rc.2", 2023, UpdateChannel.PREVIEW, 36);
        assertArrayEquals(result.notes.getAdded(), restored.notes.getAdded());
        assertEquals(0, evaluate(preview, "v4.0.0-rc.4", 2025, UpdateChannel.PREVIEW, 36).notesVersionCount);
    }
}
