package top.zainzh.rearscreen;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import rikka.shizuku.Shizuku;

/** Settings actions and lifecycle. All visual rendering belongs to Compose + Miuix. */
final class SettingsController {
    private final MainActivity activity;
    final NativePreferences preferences;
    private final FrameLayout root;
    private final MiuixSettingsUi composeUi;
    private final MiuixDialogUi modal;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final UpdateDialogController updateDialog;
    private final boolean automaticChecksEnabled;
    private final UriConflictMonitor uriConflicts;
    private java.util.List<String> uriConflictApps = Collections.emptyList();
    private boolean checkingUpdates;
    private boolean diagnosticsLoading;
    private String diagnosticsReport;
    private ReleaseUpdateChecker.Result updateResult;
    private int page;
    private boolean destroyed, resumed, restoringServices;
    private boolean checkingDisplay, displayRead, remoteBusy;
    private String lastStatus = "";
    private int currentDpi, rotation;
    private String connectionSummary = "connection_help", connectionAction = "open_shizuku";
    private AppPickerModel picker;
    private Bundle pickerState, homePickerState;
    private boolean homePicker;
    private final Runnable statusTick = new Runnable() {
        @Override public void run() {
            if (!resumed || destroyed) return;
            refreshStatus();
            updateDialog.offerAutomaticResultIfReady();
            handler.postDelayed(this, 2500);
        }
    };

    SettingsController(MainActivity activity, Bundle state) {
        this(activity, state, activity.createUpdateChecker(), true, false);
    }

    SettingsController(MainActivity activity, Bundle state, boolean automaticChecksEnabled) {
        this(activity, state, activity.createUpdateChecker(), automaticChecksEnabled, false);
    }

    SettingsController(MainActivity activity, Bundle state, ReleaseUpdateChecker updateChecker) {
        this(activity, state, updateChecker, false, true);
    }

    SettingsController(MainActivity activity, Bundle state, ReleaseUpdateChecker updateChecker,
            boolean automaticChecksEnabled) {
        this(activity, state, updateChecker, automaticChecksEnabled, true);
    }

    private SettingsController(MainActivity activity, Bundle state, ReleaseUpdateChecker updateChecker,
            boolean automaticChecksEnabled, boolean injectedChecker) {
        this.activity = activity;
        this.automaticChecksEnabled = automaticChecksEnabled;
        updateDialog = new UpdateDialogController(activity, state, updateChecker, automaticChecksEnabled, injectedChecker,
                this::onUpdateCheckCompleted, this::automaticOfferAllowed, this::checkForUpdates);
        modal = new MiuixDialogUi(activity);
        preferences = new NativePreferences(activity);
        uriConflicts = new UriConflictMonitor(activity, this::updateUriConflicts);
        int restoredPage = state == null ? 0 : state.getInt("native_page", 0);
        // Legacy page 3 was the app picker; preserve it as the distinct picker route.
        int routeVersion = state == null ? 0 : state.getInt("native_route_version", 0);
        page = restorePage(restoredPage, routeVersion);
        boolean modListFromThemes = state != null
                && state.getInt("native_mod_management_parent") == NavigationMotionKt.WALLPAPER_THEMES_ROUTE;
        if (!activity.hasWallpaperEditor()) {
            if (NavigationMotionKt.isWallpaperRoute(page)) page = 0;
            else if (NavigationMotionKt.isModManagementRoute(page) && modListFromThemes) page = 2;
            else if (NavigationMotionKt.isModWallpaperRoute(page)) page = 2;
        }
        // An old Tab → ZIP Mod list is now the Tab itself. Theme-origin routes keep their parent.
        if (page == NavigationMotionKt.MOD_MANAGEMENT_ROUTE && !modListFromThemes) page = 2;
        currentDpi = state == null ? 0 : state.getInt("native_dpi", 0);
        rotation = state == null ? -1 : state.getInt("native_rotation", -1);
        homePicker = page == 100 && state != null && state.getBoolean("native_locked_home_picker", false)
                && AiRearWallpaperSupport.supported();
        if (homePicker) homePickerState = state;
        else pickerState = state;
        Bundle composeState = state == null ? null : new Bundle(state);
        if (composeState != null) {
            composeState.putInt("native_page", page);
            composeState.putInt("native_route_version", 2);
        }
        root = new FrameLayout(activity);
        composeUi = new MiuixSettingsUi(activity, composeState, new MiuixSettingsUi.Actions() {
            @Override public void navigate(int target) { SettingsController.this.navigate(target); }
            @Override public void settled(int target) { onPageSettled(target); }
            @Override public void privilege() { choosePrivilege(); }
            @Override public void connect() { SettingsController.this.connect(); }
            @Override public void details() { showDetails(); }
            @Override public void dpi() { if (!remoteBusy) showDpi(); }
            @Override public void rotation(int target) { setRotation(target); }
            @Override public void toggle(String key, String method, boolean enabled) { SettingsController.this.toggle(key, method, enabled); }
            @Override public void tutorial() { navigate(NavigationMotionKt.TUTORIAL_ROUTE); }
            @Override public void automation() { showUri(); }
            @Override public void apps() {
                homePicker = false;
                navigate(100);
            }
            @Override public void lockedHomeApps() {
                homePicker = true;
                navigate(100);
            }
            @Override public void lockedHomeExitMode() { showLockedHomeExitMode(); }
            @Override public void duration() { composeUi.showDurationSheet(preferences.getDuration(), preferences.isNotificationNeverAutoClose()); }
            @Override public void clickAction() { showNotificationClickAction(); }
            @Override public void saveDuration(int seconds, boolean neverAutoClose) { saveNotificationDuration(seconds, neverAutoClose); }
            @Override public void action(String method) { SettingsController.this.action(method); }
            @Override public void updates() { checkForUpdates(); }
            @Override public void showInRecents(boolean shown) { updateRecentsVisibility(shown); }
            @Override public void proxy(boolean enabled) { UpdateNetwork.setProxyEnabled(activity, enabled); updateResult = null; updateHome(); }
            @Override public void permissions() { navigate(NavigationMotionKt.PERMISSION_SETTINGS_ROUTE); }
        });
        root.addView(composeUi.getView(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(modal.getView(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(updateDialog.getView(), new FrameLayout.LayoutParams(-1, -1));
        configureWindow();
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) ViewCompat.requestApplyInsets(root);
        });
        if (page == 100) navigate(100);
        else { composeUi.showPage(page); refreshStatus(); }
        if (state != null && state.containsKey("compatibility_report")) {
            String restored = state.getString("compatibility_report");
            root.post(() -> { if (!destroyed) presentDiagnostics(restored); });
        }
        if (state != null && state.containsKey("native_number_kind")) {
            String kind = state.getString("native_number_kind");
            String draft = state.getString("native_number_draft", "");
            root.post(() -> {
                if (destroyed) return;
                if ("dpi".equals(kind)) { showDpi(); modal.restoreDraft(draft); }
                else if ("duration".equals(kind)) composeUi.showDurationSheet(preferences.getDuration(), preferences.isNotificationNeverAutoClose());
            });
        }
    }

    View getView() { return root; }
    void openNavigationTarget(int target) {
        // Wallpaper routes are entered from their own visible parent, not through a public MainActivity intent.
        if (!NavigationMotionKt.isWallpaperRoute(target) && !NavigationMotionKt.isModManagementRoute(target)) navigate(target);
    }
    String s(String key) { return NativeStrings.get(activity, key); }
    String count(String key, Object value) { return s(key).replace("{0}", String.valueOf(value)); }

    private void configureWindow() {
        Window window = activity.getWindow();
        View decor = window.getDecorView();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        WindowCompat.getInsetsController(window, decor).setAppearanceLightStatusBars((activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES);
        WindowCompat.getInsetsController(window, decor).setAppearanceLightNavigationBars((activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            composeUi.setInsets(bars.left, bars.top, bars.right, bars.bottom, keyboard.bottom);
            return insets;
        });
    }

    void onResume() {
        activity.setMainTaskShownInRecents(preferences.showInRecents());
        resumed = true;
        displayRead = false;
        uriConflicts.start();
        updateDialog.onResume(page == 3);
        updateDialog.resumeInterruptedCheck();
        if (automaticChecksEnabled) updateDialog.startAutomaticCheck();
        updateDialog.offerAutomaticResultIfReady();
        handler.removeCallbacks(statusTick);
        handler.post(statusTick);
        if (picker != null) picker.onResume();
        updateHome();
    }

    void onPause() { resumed = false; uriConflicts.stop(); updateDialog.onPause(); handler.removeCallbacks(statusTick); }
    void destroy() {
        destroyed = true;
        uriConflicts.close();
        updateDialog.destroy(activity.isChangingConfigurations());
        handler.removeCallbacksAndMessages(null);
        if (picker != null) picker.destroy();
        composeUi.closeOwnedPages();
        modal.dismiss();
    }

    void saveState(Bundle state) {
        updateDialog.saveState(state);
        composeUi.saveState(state);
        state.putInt("native_page", page);
        state.putInt("native_route_version", 2);
        state.putInt("native_dpi", currentDpi);
        state.putInt("native_rotation", rotation);
        state.putBoolean("native_locked_home_picker", homePicker && picker != null);
        if (picker != null) picker.saveState(state);
        modal.saveState(state);
        if (diagnosticsReport != null && modal.isShowing(s("diagnostics"))) state.putString("compatibility_report", diagnosticsReport);
    }

    int backTarget() {
        Integer parent = composeUi.parentRoute(page);
        if (parent != null) return parent;
        return page != 0 ? 0 : -1;
    }

    boolean navigateBack() {
        if (composeUi.consumeOwnedBack()) {
            composeUi.cancelBackPreview();
            return true;
        }
        int target = backTarget();
        if (target < 0) return false;
        navigate(target);
        return true;
    }

    void startBackPreview(float progress) {
        if (!composeUi.canPreviewBack()) return;
        int target = backTarget();
        if (target >= 0) composeUi.startBackPreview(target, progress);
    }

    void updateBackPreview(float progress, long frameTimeMillis) {
        composeUi.updateBackPreview(progress, frameTimeMillis);
    }

    void cancelBackPreview() {
        composeUi.cancelBackPreview();
    }

    private void navigate(int target) {
        if (destroyed) return;
        target = normalizePage(target);
        if (picker != null && target != 100) {
            Bundle savedPicker = new Bundle();
            picker.saveState(savedPicker);
            if (homePicker) homePickerState = savedPicker;
            else pickerState = savedPicker;
            composeUi.showPickerExitSnapshot(picker.snapshotForExit());
            picker.destroy();
            picker = null;
            composeUi.showPicker(null);
        }
        page = target;
        updateDialog.setManualFeedbackVisible(page == 3);
        hideKeyboard();
        if (target == 100 && picker == null) {
            picker = new AppPickerModel(activity, homePicker ? homePickerState : pickerState, this::closePicker,
                    homePicker, modal, () -> navigate(NavigationMotionKt.PERMISSION_SETTINGS_ROUTE));
            composeUi.showPicker(picker);
            if (resumed) picker.onResume();
        }
        composeUi.showPage(target);
        ViewCompat.requestApplyInsets(root);
        refreshStatus();
    }

    static int normalizePage(int route) {
        if (!BuildConfig.VIRTUAL_CAST_ENABLED && route == NavigationMotionKt.DENSITY_SETTINGS_ROUTE) return 10;
        return route;
    }

    static int restorePage(int savedRoute, int routeVersion) {
        int migrated = routeVersion >= 2 ? savedRoute
                : savedRoute == 3 ? 100 : savedRoute == 2 ? 3 : savedRoute;
        // A restored task from an older Debug build can still point at the removed module detail.
        return normalizePage(migrated == 30 ? 2 : migrated);
    }

    private void onPageSettled(int target) {
        if (destroyed || page >= 10 || page == 100 || page == target) return;
        page = target;
        updateDialog.setManualFeedbackVisible(page == 3);
        composeUi.syncSettledPage(target);
        refreshStatus();
    }

    private String updateSummaryText() {
        if (checkingUpdates || updateDialog.isChecking()) return s("checking_updates");
        if (updateResult == null) return s("updates_help");
        return UpdateDialogController.summary(activity, updateResult);
    }


    void checkForUpdates() {
        if (destroyed) return;
        checkingUpdates = true;
        updateHome();
        updateDialog.checkManually();
    }

    boolean isCheckingUpdates() { return updateDialog.isChecking(); }

    private void onUpdateCheckCompleted(ReleaseUpdateChecker.Result result, boolean manual) {
        if (destroyed) return;
        checkingUpdates = false;
        updateResult = result;
        updateHome();
        updateDialog.handleCheckCompleted(result, manual);
    }

    private boolean automaticOfferAllowed() {
        return !destroyed && page >= 0 && page <= 3 && (modal == null || !modal.isVisible());
    }


    private void updateHome() {
        Map<String, Boolean> values = new HashMap<>();
        for (String key : new String[]{"proximity_sensor_enabled", "keep_screen_on_enabled", "always_wakeup_enabled",
                "charging_animation_enabled", "charging_always_on_enabled", "notification_service_enabled",
                "notification_privacy_hide_title", "notification_privacy_hide_content", "notification_dark_mode",
                "notification_follow_dnd_mode", "notification_only_when_locked"}) values.put(key, preferences.getBoolean(key));
        values.put("privilege_root", TaskServiceManager.isRoot(activity));
        composeUi.updateHome(lastStatus.isEmpty() ? "check_shizuku" : lastStatus, connectionSummary, connectionAction,
                currentDpi, rotation, remoteBusy || checkingDisplay, values);
        int selected = activity.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
                .getStringSet("notification_selected_apps", Collections.emptySet()).size();
        NotificationTapAction clickAction = preferences.notificationClickAction();
        composeUi.updateSettings(selected, listenerGranted(), Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                preferences.getDuration(), updateSummaryText(), checkingUpdates, UpdateNetwork.proxyEnabled(activity),
                preferences.isNotificationNeverAutoClose(), clickAction.usesRear(), preferences.showInRecents(),
                activity.getString(RearNotificationExitMode.read(activity).label), activity.getString(clickAction.label),
                notificationClickStatus(clickAction));
    }

    private void updateRecentsVisibility(boolean shown) {
        if (activity.setMainTaskShownInRecents(shown)) {
            preferences.setShowInRecents(shown);
            updateHome();
        } else {
            toast(activity.getString(R.string.recents_update_unavailable));
        }
    }

    private void toggle(String key, String method, boolean enabled) {
        if (key.equals("charging_always_on_enabled") && enabled
                && !preferences.getBoolean("charging_animation_enabled")) {
            if (offerConnectionIfNeeded()) return;
            modal.show(s("charging_always_on"), activity.getString(R.string.ui_charging_enable_animation_confirm),
                    new String[]{s("confirm"), s("cancel")},
                    new Runnable[]{() -> {
                        if (offerConnectionIfNeeded()) return;
                        if (preferences.getBoolean("charging_animation_enabled")) {
                            applyToggle(key, method, true, null);
                        } else {
                            boolean previous = preferences.getBoolean(key);
                            // The newly started service reads the intended charging preference.
                            applyToggle("charging_animation_enabled", "toggleChargingService", true, null,
                                    () -> preferences.putBoolean(key, true),
                                    () -> preferences.putBoolean(key, previous));
                        }
                    }, null});
            return;
        }
        if (key.equals("charging_animation_enabled") && !enabled && preferences.getBoolean("charging_always_on_enabled")) {
            modal.show(s("charging_animation"), activity.getString(R.string.ui_charging_pause_always_confirm),
                    new String[]{s("confirm"), s("cancel")},
                    new Runnable[]{() -> applyToggle(key, method, false, null), null});
            return;
        }
        applyToggle(key, method, enabled, null);
    }

    private void applyToggle(String key, String method, boolean enabled, Runnable afterSuccess) {
        applyToggle(key, method, enabled, afterSuccess, null, null);
    }

    private void applyToggle(String key, String method, boolean enabled, Runnable afterSuccess,
            Runnable applyLinkedPreference, Runnable restoreLinkedPreference) {
        if (enabled && key.equals("notification_service_enabled") && !listenerGranted()) {
            updateHome();
            modal.show(s("permission_required"), s("notification_access_help"),
                    new String[]{s("go_to_settings"), s("cancel")}, new Runnable[]{() -> action("openNotificationListenerSettings"), null});
            return;
        }
        if (enabled && needsPrivilegeToEnable(method) && offerConnectionIfNeeded()) {
            updateHome();
            return;
        }
        boolean previous = preferences.getBoolean(key);
        String other = enabled && key.equals("keep_screen_on_enabled") ? "always_wakeup_enabled"
                : enabled && key.equals("always_wakeup_enabled") ? "keep_screen_on_enabled" : null;
        boolean otherPrevious = other != null && preferences.getBoolean(other);
        if (applyLinkedPreference != null) applyLinkedPreference.run();
        preferences.putBoolean(key, enabled);
        if (otherPrevious) {
            preferences.putBoolean(other, false);
            String otherMethod = other.equals("always_wakeup_enabled") ? "setAlwaysWakeUpEnabled" : "setKeepScreenOnEnabled";
            activity.runAction(otherMethod, argument("enabled", false), (v, error) -> { if (error != null) toast(error); });
        }
        updateHome();
        activity.runAction(method, argument("enabled", enabled), (value, error) -> {
            if (destroyed) return;
            if (error != null || Boolean.FALSE.equals(value)) {
                preferences.putBoolean(key, previous);
                if (restoreLinkedPreference != null) restoreLinkedPreference.run();
                if (otherPrevious) {
                    preferences.putBoolean(other, true);
                    activity.runAction(other.equals("always_wakeup_enabled") ? "setAlwaysWakeUpEnabled" : "setKeepScreenOnEnabled",
                            argument("enabled", true), null);
                }
                updateHome(); toast(error == null ? s("operation_failed") : error);
            } else if (afterSuccess != null) {
                afterSuccess.run();
            }
        });
    }

    boolean listenerGranted() {
        return PermissionChecks.listenerGranted(activity);
    }

    private static boolean needsPrivilegeToEnable(String method) {
        switch (method) {
            case "setAlwaysWakeUpEnabled":
            case "toggleChargingService":
            case "toggleNotificationService":
                return true;
            default:
                // Preferences for an existing session can be configured before starting it.
                return false;
        }
    }

    /** Called only by user actions that start a feature, not by restoration or cleanup. */
    private boolean offerConnectionIfNeeded() {
        if (TaskServiceManager.canConnect(activity)) return false;
        refreshStatus();
        if (TaskServiceManager.state(activity) == PrivilegeBackend.State.SWITCHING) {
            toast(s("privilege_switching"));
            return true;
        }
        modal.show(s("permission_required"), s(connectionSummary),
                new String[]{s(connectionAction), s("cancel")}, new Runnable[]{this::connect, null});
        return true;
    }

    void refreshStatus() {
        if (destroyed) return;
        boolean rootMode = TaskServiceManager.isRoot(activity);
        PrivilegeBackend.State privilege = TaskServiceManager.state(activity);
        boolean authorized = privilege == PrivilegeBackend.State.READY || privilege == PrivilegeBackend.State.BINDING;
        boolean ready = privilege == PrivilegeBackend.State.READY && activity.isTaskServiceReady();
        String status;
        if (privilege == PrivilegeBackend.State.SWITCHING) status = "privilege_switching";
        else if (rootMode) {
            switch (privilege) {
                case READY: status = ready ? "privilege_root_ready" : "connection_binding"; break;
                case BINDING: status = "connection_binding"; break;
                case AUTHORIZING: status = "privilege_root_authorizing"; break;
                case DENIED: status = "privilege_root_denied"; break;
                case UNAVAILABLE: status = "privilege_root_unavailable"; break;
                case ERROR: status = "privilege_root_failed"; break;
                default: status = "privilege_root_waiting";
            }
        } else status = ready ? "connection_ready" : authorized ? "connection_binding"
                : privilege == PrivilegeBackend.State.NEEDS_AUTHORIZATION ? "shizuku_permission_denied" : "shizuku_not_running";
        connectionSummary = rootMode ? ready ? "privilege_root_ok_help" : "privilege_root_help"
                : ready ? "connection_ok_help" : "connection_help";
        connectionAction = rootMode ? ready ? "refresh" : "privilege_root_connect"
                : ready || authorized ? "refresh" : privilege == PrivilegeBackend.State.NEEDS_AUTHORIZATION ? "grant_permission" : "open_shizuku";
        if (!ready) restoringServices = false;
        if (!status.equals(lastStatus)) {
            lastStatus = status;
            if (!ready) { displayRead = false; rotation = -1; }
        }
        if (ready && !displayRead && !checkingDisplay) readDisplay();
        if (ready && !restoringServices) {
            restoringServices = true;
            if (preferences.getBoolean("charging_animation_enabled")) actionQuiet("toggleChargingService", argument("enabled", true));
            if (preferences.getBoolean("always_wakeup_enabled")) actionQuiet("setAlwaysWakeUpEnabled", argument("enabled", true));
            if (preferences.getBoolean("notification_service_enabled") && listenerGranted()) actionQuiet("startNotificationService", null);
        }
        updateHome();
    }

    private void readDisplay() {
        checkingDisplay = true;
        updateHome();
        activity.runAction("getCurrentRearDpi", null, (value, error) -> {
            if (destroyed) return;
            if (value instanceof Number) currentDpi = ((Number) value).intValue();
            updateHome();
            activity.runAction("getDisplayRotation", argument("displayId", RearDisplay.id()), (angle, failure) -> {
                if (destroyed) return;
                checkingDisplay = false;
                // 本次读取已完成；未知状态保持未选中，重新进入/连接时再读取。
                displayRead = true;
                int actual = failure == null && angle instanceof Number ? ((Number) angle).intValue() : -1;
                rotation = actual >= 0 && actual <= 3 ? actual : -1;
                updateHome();
            });
        });
    }

    private void choosePrivilege() {
        modal.show(activity.getString(R.string.privilege_source), activity.getString(R.string.privilege_source_help),
                new String[]{"Shizuku", "Root", s("cancel")},
                new Runnable[]{() -> selectPrivilege(PrivilegeMode.SHIZUKU), () -> selectPrivilege(PrivilegeMode.ROOT), null});
    }
    private void selectPrivilege(PrivilegeMode mode) {
        TaskServiceManager.switchMode(activity, mode, error -> {
            if (destroyed) return;
            if (error != null) toast(activity.getString("busy".equals(error) ? R.string.privilege_switch_busy : R.string.privilege_switch_failed));
            else { displayRead = false; restoringServices = false; }
            refreshStatus();
        });
        refreshStatus();
    }

    private void connect() {
        if (TaskServiceManager.isRoot(activity)) {
            PrivilegeBackend.State current = TaskServiceManager.state(activity);
            if (current != PrivilegeBackend.State.AUTHORIZING && current != PrivilegeBackend.State.BINDING
                    && current != PrivilegeBackend.State.SWITCHING) TaskServiceManager.requestConnection(activity);
            displayRead = false; refreshStatus(); return;
        }
        try {
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) action("requestShizukuPermission");
                else { displayRead = false; actionQuiet("ensureTaskServiceConnected", null); refreshStatus(); }
            } else {
                Intent intent = activity.getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if (intent != null) activity.startActivity(intent);
                else modal.show("Shizuku", s("connection_help"), new String[]{s("confirm")}, new Runnable[]{null});
            }
        } catch (Exception error) { toast(error.getMessage()); }
    }

    private void showDetails() {
        if (diagnosticsLoading) return;
        diagnosticsLoading = true;
        Toast collecting = Toast.makeText(activity, activity.getString(R.string.compat_collecting), Toast.LENGTH_SHORT);
        collecting.show();
        activity.runAction("getCompatibilityDiagnostics", null, (value, error) -> {
            collecting.cancel();
            diagnosticsLoading = false;
            if (destroyed) return;
            presentDiagnostics(String.valueOf(error == null ? value : error));
        });
    }

    private void presentDiagnostics(String report) {
            diagnosticsReport = report;
            String summary = report;
            try {
                org.json.JSONObject data = new org.json.JSONObject(report);
                org.json.JSONObject capabilities = data.optJSONObject("capabilities");
                org.json.JSONObject display = capabilities == null ? null : capabilities.optJSONObject("display");
                int id = display == null ? -1 : display.optInt("selectedId", -1);
                summary = activity.getString(R.string.compat_summary, data.optString("model"), data.optString("android"),
                        data.optInt("sdk"), data.optString("version"), id < 0 ? activity.getString(R.string.compat_not_detected) : Integer.toString(id),
                        data.optBoolean("virtualCasting") ? activity.getString(R.string.compat_virtual) : activity.getString(R.string.compat_direct));
                if (data.has("serviceError")) summary += "\n" + data.optString("serviceError");
            } catch (Exception ignored) { }
            String message = activity.getString(R.string.compat_diagnostics_help) + "\n\n" + summary;
            modal.showWithPinnedActions(s("diagnostics"), message,
                    new String[]{activity.getString(R.string.compat_share), activity.getString(R.string.compat_copy), s("license"), s("restart_app"), s("confirm")},
                    new Runnable[]{() -> shareDiagnostics(report), () -> {
                        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(ClipData.newPlainText(s("diagnostics"), report)); toast(s("copied"));
                    }, this::showLicense, this::restart, null});
    }

    private void shareDiagnostics(String report) {
        try {
            java.io.File directory = new java.io.File(activity.getCacheDir(), "diagnostics");
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create diagnostics directory");
            java.io.File file = new java.io.File(directory, "Yingqiao-compatibility.json");
            try (java.io.FileOutputStream output = new java.io.FileOutputStream(file)) { output.write(report.getBytes(StandardCharsets.UTF_8)); }
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(activity, activity.getPackageName() + ".updates", file);
            Intent share = new Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(ClipData.newRawUri(s("diagnostics"), uri));
            activity.startActivity(Intent.createChooser(share, activity.getString(R.string.compat_share)));
        } catch (Exception e) { toast(e.getMessage()); }
    }

    private void showDpi() {
        numberDialog("dpi", s("dpi_settings"), s("dpi_range"), currentDpi > 0 ? currentDpi : 300, 1, Integer.MAX_VALUE, value -> {
            if (remoteBusy || offerConnectionIfNeeded()) return;
            remoteBusy = true; updateHome(); toast(s("saving"));
            activity.runAction("setRearDpi", argument("dpi", value), (result, error) -> {
                remoteBusy = false;
                if (destroyed) return;
                updateHome();
                if (error == null && Boolean.TRUE.equals(result)) {
                    currentDpi = value; displayRead = false; toast(s("dpi_set_success").replace("%d", String.valueOf(value)));
                    refreshStatus();
                } else toast(error == null ? s("dpi_set_failed") : error);
            });
        }, () -> {
            if (remoteBusy || offerConnectionIfNeeded()) return;
            remoteBusy = true; updateHome(); toast(s("saving"));
            activity.runAction("resetRearDpi", null, (result, error) -> {
                remoteBusy = false;
                if (destroyed) return;
                updateHome();
                if (error == null && Boolean.TRUE.equals(result)) { displayRead = false; toast(s("dpi_reset_success")); refreshStatus(); }
                else toast(error == null ? s("dpi_reset_failed") : error);
            });
        });
    }

    private void setRotation(int target) {
        if (remoteBusy || checkingDisplay || offerConnectionIfNeeded()) return;
        remoteBusy = true; updateHome();
        Map<String, Object> arguments = argument("displayId", RearDisplay.id()); arguments.put("rotation", target);
        activity.runAction("setDisplayRotation", arguments, (value, error) -> {
            remoteBusy = false;
            if (destroyed) return;
            if (error == null && Boolean.TRUE.equals(value)) rotation = target;
            else {
                toast(error == null ? s("toast_rotation_failed") : error);
                // 回滚也可能受系统权限变化影响，重新读取实际状态。
                readDisplay();
            }
            updateHome();
        });
    }


    private void saveNotificationDuration(int seconds, boolean neverAutoClose) {
        if (seconds <= 0) {
            preferences.putBoolean("notification_never_auto_close", neverAutoClose);
            activity.sendBroadcast(new Intent(BuildConfig.APPLICATION_ID + ".RELOAD_NOTIFICATION_SETTINGS").setPackage(activity.getPackageName()));
            updateHome();
            return;
        }
        int old = preferences.getDuration();
        preferences.putDuration(seconds);
        activity.runAction("setNotificationDuration", argument("duration", seconds), (value, error) -> {
            if (error != null) {
                preferences.putDuration(old);
                if (!destroyed) toast(error);
            }
            else {
                preferences.putBoolean("notification_never_auto_close", neverAutoClose);
                activity.sendBroadcast(new Intent(BuildConfig.APPLICATION_ID + ".RELOAD_NOTIFICATION_SETTINGS").setPackage(activity.getPackageName()));
                if (!destroyed) toast(count("toast_duration_set", seconds));
            }
            if (!destroyed) updateHome();
        });
    }

    private void showLockedHomeExitMode() {
        RearNotificationExitMode[] modes = RearNotificationExitMode.values();
        String[] labels = new String[modes.length + 1];
        Runnable[] choices = new Runnable[labels.length];
        for (int i = 0; i < modes.length; i++) {
            RearNotificationExitMode mode = modes[i];
            labels[i] = activity.getString(mode.label);
            choices[i] = () -> { mode.save(activity); updateHome(); };
        }
        labels[modes.length] = s("cancel");
        modal.showChoice(activity.getString(R.string.ui_locked_home_exit_title),
                activity.getString(R.string.ui_locked_home_exit_help),
                labels, choices, RearNotificationExitMode.read(activity).ordinal());
    }

    private void showNotificationClickAction() {
        NotificationTapAction[] modes = {
                NotificationTapAction.MAIN, NotificationTapAction.REAR,
                NotificationTapAction.REAR_IDLE, NotificationTapAction.DISMISS
        };
        String[] labels = new String[modes.length + 1];
        Runnable[] choices = new Runnable[labels.length];
        NotificationTapAction saved = preferences.notificationClickAction();
        int selected = -1;
        for (int i = 0; i < modes.length; i++) {
            NotificationTapAction mode = modes[i];
            labels[i] = activity.getString(mode.label);
            choices[i] = () -> setNotificationClickAction(mode);
            if (mode == saved) selected = i;
        }
        labels[modes.length] = s("cancel");
        modal.showChoice(s("notification_click_action"), s("notification_click_action_help"), labels, choices, selected);
    }

    private void setNotificationClickAction(NotificationTapAction mode) {
        if (mode == NotificationTapAction.DISMISS) {
            saveNotificationClickAction(mode);
            return;
        }
        if (mode.usesRear() && !supportsRearNotificationClick()) {
            modal.show(s("notification_click_action"),
                    activity.getString(R.string.ui_notification_click_rear_unsupported),
                    new String[]{s("confirm")}, new Runnable[]{null});
            return;
        }
        if (!checkNotificationClickAccess()) return;
        if (preferences.getBoolean("notification_service_enabled")) {
            saveNotificationClickAction(mode);
            return;
        }
        modal.show(s("notification_click_action"), activity.getString(R.string.ui_notification_click_enable_service_confirm),
                new String[]{s("confirm"), s("cancel")}, new Runnable[]{() -> {
                    if (!checkNotificationClickAccess()) return;
                    applyToggle("notification_service_enabled", "toggleNotificationService", true,
                            () -> saveNotificationClickAction(mode));
                }, null});
    }

    private boolean checkNotificationClickAccess() {
        if (!listenerGranted()) {
            modal.show(s("permission_required"), s("notification_access_help"),
                    new String[]{s("go_to_settings"), s("cancel")},
                    new Runnable[]{() -> action("openNotificationListenerSettings"), null});
            return false;
        }
        if (offerConnectionIfNeeded()) return false;
        if (!activity.isTaskServiceReady()) {
            toast(activity.getString(R.string.ui_notification_click_paused_connection));
            return false;
        }
        return true;
    }

    private boolean supportsRearNotificationClick() {
        return BuildConfig.VIRTUAL_CAST_ENABLED && Build.VERSION.SDK_INT >= 33;
    }

    private String notificationClickStatus(NotificationTapAction mode) {
        if (!listenerGranted()) return activity.getString(R.string.ui_notification_click_paused_access);
        if (!preferences.getBoolean("notification_service_enabled"))
            return activity.getString(R.string.ui_notification_click_paused_service);
        if (!activity.isTaskServiceReady()) return activity.getString(R.string.ui_notification_click_paused_connection);
        if (mode.usesRear() && !supportsRearNotificationClick())
            return activity.getString(R.string.ui_notification_click_rear_unsupported);
        return "";
    }

    private void saveNotificationClickAction(NotificationTapAction action) {
        preferences.setNotificationClickAction(action);
        activity.sendBroadcast(new Intent(BuildConfig.APPLICATION_ID + ".RELOAD_NOTIFICATION_SETTINGS").setPackage(activity.getPackageName()));
        updateHome();
    }

    private void numberDialog(String kind, String title, String help, int value, int min, int max,
            java.util.function.IntConsumer save, Runnable reset) {
        modal.number(kind, title, help, value, min, max, save, reset);
    }

    private void restart() {
        activity.runAction("returnRearAppAndRestart", null, (value, error) -> {
            if (error != null) toast(error);
            else if (!destroyed) activity.recreate();
        });
    }

    private void showLicense() {
        try {
            String text = readLegalAsset("NOTICE") + "\n\n" + readLegalAsset("MIUIX-LICENSE.txt") + "\n\n" + readLegalAsset("MATERIALKOLOR-LICENSE.txt") + "\n\n" + readLegalAsset("LICENSE");
            modal.show(s("license"), text,
                    new String[]{activity.getString(R.string.ui_license_source), s("confirm")},
                    new Runnable[]{() -> action("openVersionSource"), null});
        } catch (IOException error) {
            toast(s("license_load_failed"));
        }
    }

    private String readLegalAsset(String name) throws IOException {
        try (InputStream input = activity.getAssets().open(name);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int size;
            while ((size = input.read(buffer)) != -1) output.write(buffer, 0, size);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void showUri() {
        uriConflicts.refresh();
        String uri = BuildConfig.URI_SCHEME + "://switch?current=1";
        modal.show(s("uri_title"), uriMessage(), new String[]{s("uri_copy"), s("cancel")}, new Runnable[]{() -> {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText(s("uri_title"), uri)); toast(s("copied"));
        }, null});
    }

    private String uriMessage() {
        String warning = uriConflictApps.isEmpty() ? "" : s("uri_conflict_title") + "\n" + s("uri_conflict_details")
                .replace("{0}", s("uri_conflict_help").replace("{0}", BuildConfig.URI_SCHEME + "://"))
                .replace("{1}", android.text.TextUtils.join("\n", uriConflictApps)).replace("{2}", activity.getPackageName()) + "\n\n";
        return warning + BuildConfig.URI_SCHEME + "://switch?current=1\n" + BuildConfig.URI_SCHEME + "://return?current=1\n"
                + BuildConfig.URI_SCHEME + "://screenshot\n" + BuildConfig.URI_SCHEME + "://config?dpi=300&rotation=0";
    }

    private void updateUriConflicts(java.util.List<String> apps) {
        if (destroyed) return;
        uriConflictApps = apps;
        composeUi.updateUriConflict(!apps.isEmpty());
        modal.updateMessage(s("uri_title"), uriMessage());
    }

    void action(String method) {
        activity.runAction(method, null, (value, error) -> { if (!destroyed && error != null) toast(error); });
    }
    private void actionQuiet(String method, Object arguments) {
        activity.runAction(method, arguments, (value, error) -> { if (!destroyed && error != null) toast(error); });
    }
    void toast(String message) { Toast.makeText(activity, message == null ? s("operation_failed") : message, Toast.LENGTH_SHORT).show(); }
    void closePicker() { navigate(1); }
    private void hideKeyboard() {
        InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }
    static Map<String, Object> argument(String key, Object value) {
        Map<String, Object> arguments = new HashMap<>(); arguments.put(key, value); return arguments;
    }
}
