package top.zainzh.rearscreen;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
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
    interface NotificationGateSignals {
        boolean listenerGranted();
        boolean taskServiceReady();
        boolean lockedHomeSupported();
        boolean lockedHomeReady();
    }

    private final MainActivity activity;
    private final NotificationGateSignals notificationGate;
    final NativePreferences preferences;
    private final FrameLayout root;
    private final MiuixSettingsUi composeUi;
    private final MiuixDialogUi modal;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final UpdateDialogController updateDialog;
    private final UriConflictMonitor uriConflicts;
    private boolean diagnosticsLoading;
    private String diagnosticsReport;
    private int page;
    private boolean destroyed, resumed, restoringServices;
    private boolean checkingDisplay, displayRead, remoteBusy;
    private String lastStatus = "";
    private int currentDpi, rotation;
    private String connectionSummary = "connection_help", connectionAction = "open_shizuku";
    private AppPickerModel picker;
    private Bundle pickerState;
    private Runnable listenerContinuation, connectionContinuation;
    private int listenerContinuationPage = -1, connectionContinuationPage = -1;
    private boolean connectionRequiresLockedHome;
    private long connectionDeadline;
    private long notificationPageGeneration;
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

    SettingsController(MainActivity activity, Bundle state, ReleaseUpdateChecker updateChecker,
            boolean automaticChecksEnabled, NotificationGateSignals notificationGate) {
        this(activity, state, updateChecker, automaticChecksEnabled, true, notificationGate);
    }

    private SettingsController(MainActivity activity, Bundle state, ReleaseUpdateChecker updateChecker,
            boolean automaticChecksEnabled, boolean injectedChecker) {
        this(activity, state, updateChecker, automaticChecksEnabled, injectedChecker, null);
    }

    private SettingsController(MainActivity activity, Bundle state, ReleaseUpdateChecker updateChecker,
            boolean automaticChecksEnabled, boolean injectedChecker, NotificationGateSignals notificationGate) {
        this.activity = activity;
        this.notificationGate = notificationGate == null ? liveNotificationGate(activity) : notificationGate;
        updateDialog = new UpdateDialogController(activity, state, updateChecker, automaticChecksEnabled, injectedChecker,
                this::updateHome, this::automaticOfferAllowed);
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
        pickerState = state;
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
            @Override public void openNotificationAccess() { requestNotificationAccess(null); }
            @Override public void recoverVirtualCast() {
                modal.showGuideToggle(activity.getString(R.string.setting_enable_virtual),
                        activity.getString(R.string.rear_cast_mode_next), activity.getString(R.string.rear_cast_mode_title),
                        RearCastMode.useVirtual(activity), () -> RearCastMode.setVirtual(activity, true));
            }
            @Override public void recoverCharging() { openChargingPrerequisite(false); }
            @Override public void apps() { navigate(100); }
            @Override public void lockedHomeExitMode() { showLockedHomeExitMode(); }
            @Override public void duration() { composeUi.showDurationSheet(preferences.getDuration(), preferences.isNotificationNeverAutoClose()); }
            @Override public void clickAction() { showNotificationClickAction(); }
            @Override public void saveDuration(int seconds, boolean neverAutoClose) { saveNotificationDuration(seconds, neverAutoClose); }
            @Override public void action(String method) { SettingsController.this.action(method); }
            @Override public void updates() { checkForUpdates(); }
            @Override public void updateChannel() { chooseUpdateChannel(); }
            @Override public void showInRecents(boolean shown) { updateRecentsVisibility(shown); }
            @Override public void proxy(boolean enabled) { updateDialog.setProxyEnabled(enabled); }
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
        else {
            if (page == 1) prepareNotificationPicker();
            composeUi.showPage(page);
            refreshStatus();
        }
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

    private static NotificationGateSignals liveNotificationGate(MainActivity activity) {
        return new NotificationGateSignals() {
            @Override public boolean listenerGranted() { return PermissionChecks.listenerGranted(activity); }
            @Override public boolean taskServiceReady() { return activity.isTaskServiceReady(); }
            @Override public boolean lockedHomeSupported() { return AiRearWallpaperSupport.supported(); }
            @Override public boolean lockedHomeReady() { return AiRearWallpaperSupport.ready(activity); }
        };
    }

    private void configureWindow() {
        Window window = activity.getWindow();
        View decor = window.getDecorView();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setNavigationBarContrastEnforced(false);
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
        handler.removeCallbacks(statusTick);
        handler.post(statusTick);
        if (picker != null) picker.onResume();
        updateHome();
        Runnable next = listenerContinuation;
        int origin = listenerContinuationPage;
        listenerContinuation = null;
        listenerContinuationPage = -1;
        if (next != null && origin == page && listenerGranted()) handler.post(() -> {
            if (resumed && !destroyed && page == origin && !modal.isVisible()) next.run();
        });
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
        if (picker != null) picker.saveState(state);
        else if (pickerState != null) AppPickerModel.copySavedState(pickerState, state);
        modal.saveState(state);
        if (diagnosticsReport != null && modal.isShowing(s("diagnostics"))) state.putString("compatibility_report", diagnosticsReport);
    }

    int backTarget() {
        Integer parent = composeUi.parentRoute(page);
        if (parent != null) return parent;
        return page != 0 ? 0 : -1;
    }

    boolean navigateBack() {
        if (modal.isVisible()) { modal.dismiss(); cancelBackPreview(); return true; }
        if (composeUi.consumeOwnedBack()) {
            composeUi.cancelBackPreview();
            return true;
        }
        if (page == 100 && picker != null && picker.consumeSearchBack()) {
            hideKeyboard();
            return true;
        }
        int target = backTarget();
        if (target < 0) return false;
        navigate(target);
        return true;
    }

    void startBackPreview(float progress) {
        if (modal.isVisible() || !composeUi.canPreviewBack() || (page == 100 && picker != null && picker.hasOpenSearch())) return;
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
        int previous = page;
        if (previous != target) {
            notificationPageGeneration++;
            if (previous == 100 && picker != null) picker.invalidateLockedHomeConfirmations();
            listenerContinuation = null;
            listenerContinuationPage = -1;
            connectionContinuation = null;
            connectionContinuationPage = -1;
        }
        page = target;
        if (page == 1 || page == 100) prepareNotificationPicker();
        updateDialog.setManualFeedbackVisible(page == 3);
        if (previous != 1 || target != 100) hideKeyboard();
        composeUi.showPage(target);
        if (previous == 1 && target == 100 || previous == 100 && target == 1) {
            // This is a local page swap. Insets still follow the keyboard/window and the
            // controller continues refreshing connection state on its existing schedule.
            if (target == 1) composeUi.updateNotificationSelectionCount(picker.selectionCount());
        } else {
            ViewCompat.requestApplyInsets(root);
            refreshStatus();
        }
    }

    private void prepareNotificationPicker() {
        if (picker != null) return;
        picker = new AppPickerModel(activity, pickerState, this::closePicker,
                modal, () -> navigate(NavigationMotionKt.PERMISSION_SETTINGS_ROUTE),
                notificationGate.lockedHomeSupported(), notificationGate::lockedHomeReady);
        pickerState = null;
        picker.setLockedHomeGuidance(this::guideLockedHome);
        picker.setLockedHomeConfirmation(this::confirmLockedHomeSelection);
        composeUi.showPicker(picker);
    }

    static int normalizePage(int route) {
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
        listenerContinuation = null;
        listenerContinuationPage = -1;
        connectionContinuation = null;
        connectionContinuationPage = -1;
        page = target;
        if (page == 1) prepareNotificationPicker();
        updateDialog.setManualFeedbackVisible(page == 3);
        composeUi.syncSettledPage(target);
        refreshStatus();
    }

    private void chooseUpdateChannel() {
        if (!updateDialog.canSwitchChannel()) return;
        UpdateChannel selected = UpdateChannel.read(activity);
        modal.showGuideChoices(activity.getString(R.string.ui_update_channel),
                activity.getString(R.string.ui_update_channel_help),
                new String[]{activity.getString(UpdateChannel.STABLE.label), activity.getString(UpdateChannel.PREVIEW.label)},
                new Runnable[]{() -> updateDialog.switchChannel(UpdateChannel.STABLE), () -> updateDialog.switchChannel(UpdateChannel.PREVIEW)},
                selected.ordinal());
    }

    void checkForUpdates() {
        if (!destroyed) updateDialog.checkManually();
    }

    boolean isCheckingUpdates() { return updateDialog.isChecking(); }

    private boolean automaticOfferAllowed() {
        return !destroyed && page >= 0 && page <= 3 && (modal == null || !modal.isVisible())
                && (composeUi == null || !composeUi.isAutomationOpen());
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
        composeUi.updateSettings(selected, listenerGranted(), preferences.getDuration(), updateDialog.summaryText(), updateDialog.isManualCheckInProgress(), UpdateNetwork.proxyEnabled(activity),
                preferences.isNotificationNeverAutoClose(), clickAction.usesRear(), preferences.showInRecents(),
                activity.getString(RearNotificationExitMode.read(activity).label), activity.getString(clickAction.label),
                notificationClickRecovery(false), notificationClickRecovery(true),
                activity.getString(UpdateChannel.read(activity).label), updateDialog.canSwitchChannel());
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
        // A new explicit intent supersedes any pending connection retry.
        connectionContinuation = null;
        connectionContinuationPage = -1;
        if (key.equals("charging_always_on_enabled") && enabled
                && !preferences.getBoolean("charging_animation_enabled")) {
            openChargingPrerequisite(true);
            return;
        }
        if (key.equals("charging_animation_enabled") && !enabled && preferences.getBoolean("charging_always_on_enabled")) {
            modal.showGuide(s("charging_animation"), activity.getString(R.string.ui_charging_pause_always_confirm),
                    activity.getString(R.string.setting_close_anyway), () -> applyToggle(key, method, false, null));
            return;
        }
        applyToggle(key, method, enabled, null);
    }

    private void openChargingPrerequisite(boolean enableAlwaysOn) {
        modal.showGuideToggle(enableAlwaysOn ? s("charging_always_on") : s("charging_animation"),
                activity.getString(enableAlwaysOn ? R.string.setting_enable_charging_with_always
                        : R.string.ui_charging_always_paused),
                s("charging_animation"), preferences.getBoolean("charging_animation_enabled"), () -> {
                    if (enableAlwaysOn) {
                        boolean previous = preferences.getBoolean("charging_always_on_enabled");
                        applyToggle("charging_animation_enabled", "toggleChargingService", true, null,
                                () -> preferences.putBoolean("charging_always_on_enabled", true),
                                () -> preferences.putBoolean("charging_always_on_enabled", previous));
                    } else applyToggle("charging_animation_enabled", "toggleChargingService", true, null);
                });
    }

    private void requestNotificationAccess(Runnable continuation) {
        listenerContinuation = continuation;
        listenerContinuationPage = continuation == null ? -1 : page;
        if (!PermissionChecks.openSettings(activity, PermissionChecks.Item.LISTENER)) {
            listenerContinuation = null;
            listenerContinuationPage = -1;
            toast(activity.getString(R.string.ui_permission_settings_unavailable));
        }
    }

    private void guideNotificationAccess(String title, Runnable continuation) {
        modal.showGuide(title, activity.getString(R.string.ui_notification_listener_missing),
                activity.getString(R.string.ui_notification_open_listener), () -> requestNotificationAccess(continuation));
    }

    private void guideConnection(String title, Runnable continuation) {
        modal.showGuide(title, activity.getString(R.string.ui_notification_connection_missing),
                activity.getString(R.string.setting_connect), () -> {
                    waitForConnection(continuation, false);
                    connect();
                });
    }

    private void waitForConnection(Runnable continuation, boolean requiresLockedHome) {
        connectionContinuation = continuation;
        connectionContinuationPage = continuation == null ? -1 : page;
        connectionRequiresLockedHome = requiresLockedHome;
        connectionDeadline = android.os.SystemClock.uptimeMillis() + 30_000;
    }

    private void resumeWhenConnected(boolean ready) {
        if (connectionContinuation == null) return;
        if (android.os.SystemClock.uptimeMillis() > connectionDeadline) {
            connectionContinuation = null;
            connectionContinuationPage = -1;
            return;
        }
        if (connectionContinuationPage != page || !ready || !resumed || modal.isVisible()
                || (connectionRequiresLockedHome && !notificationGate.lockedHomeReady())) return;
        Runnable next = connectionContinuation;
        connectionContinuation = null;
        connectionContinuationPage = -1;
        next.run();
    }

    private void applyToggle(String key, String method, boolean enabled, Runnable afterSuccess) {
        applyToggle(key, method, enabled, afterSuccess, null, null);
    }

    private void applyToggle(String key, String method, boolean enabled, Runnable afterSuccess,
            Runnable applyLinkedPreference, Runnable restoreLinkedPreference) {
        Runnable retry = () -> applyToggle(key, method, enabled, afterSuccess, applyLinkedPreference, restoreLinkedPreference);
        if (enabled && key.equals("notification_service_enabled") && !listenerGranted()) {
            updateHome();
            guideNotificationAccess(s("notification_service"), retry);
            return;
        }
        if (enabled && needsPrivilegeToEnable(method) && !activity.isTaskServiceReady()) {
            updateHome();
            String title = key.equals("charging_animation_enabled") ? s("charging_animation")
                    : key.equals("always_wakeup_enabled") ? s("always_wake_up") : s("notification_service");
            guideConnection(title, retry);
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
        return notificationGate.listenerGranted();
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
        resumeWhenConnected(ready);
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
        modal.showGuideChoices(activity.getString(R.string.privilege_source), activity.getString(R.string.privilege_source_help),
                new String[]{"Shizuku", "Root"},
                new Runnable[]{() -> selectPrivilege(PrivilegeMode.SHIZUKU), () -> selectPrivilege(PrivilegeMode.ROOT)},
                TaskServiceManager.isRoot(activity) ? 1 : 0);
    }
    private void selectPrivilege(PrivilegeMode mode) { selectPrivilege(mode, null); }

    private void selectPrivilege(PrivilegeMode mode, Runnable after) {
        int origin = page;
        TaskServiceManager.switchMode(activity, mode, error -> {
            if (destroyed) return;
            if (error != null) {
                connectionContinuation = null;
                connectionContinuationPage = -1;
                toast(activity.getString("busy".equals(error) ? R.string.privilege_switch_busy : R.string.privilege_switch_failed));
            } else {
                displayRead = false;
                restoringServices = false;
                if (after != null && resumed && page == origin && !activity.isTaskServiceReady()) after.run();
            }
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

    private void showNotificationClickAction() { showNotificationClickAction(false, null); }

    private void showNotificationClickAction(boolean rearOnly, Runnable after) {
        NotificationTapAction[] modes = rearOnly
                ? new NotificationTapAction[]{NotificationTapAction.REAR, NotificationTapAction.REAR_IDLE}
                : new NotificationTapAction[]{NotificationTapAction.MAIN, NotificationTapAction.REAR,
                    NotificationTapAction.REAR_IDLE, NotificationTapAction.DISMISS};
        String[] labels = new String[modes.length];
        Runnable[] choices = new Runnable[modes.length];
        NotificationTapAction saved = preferences.notificationClickAction();
        int selected = -1;
        for (int i = 0; i < modes.length; i++) {
            NotificationTapAction mode = modes[i];
            labels[i] = activity.getString(mode.label);
            choices[i] = () -> setNotificationClickAction(mode, after);
            if (mode == saved) selected = i;
        }
        modal.showGuideChoices(activity.getString(R.string.setting_notification_action),
                rearOnly ? activity.getString(R.string.setting_notification_global_action) : s("notification_click_action_help"),
                labels, choices, selected);
    }

    private void setNotificationClickAction(NotificationTapAction mode, Runnable after) {
        Runnable save = () -> {
            saveNotificationClickAction(mode);
            if (after != null) after.run();
        };
        if (mode == NotificationTapAction.DISMISS) { save.run(); return; }
        Runnable retry = () -> setNotificationClickAction(mode, after);
        String title = activity.getString(R.string.setting_notification_action);
        SettingRecovery recovery = notificationClickRecovery(false, retry,
                activity.getString(R.string.setting_enable_notifications_with_choice, activity.getString(mode.label)));
        if (recovery == null) {
            save.run();
        } else if (recovery.getAction() != null) {
            if (recovery.getOpensControl()) recovery.getAction().run();
            else modal.showGuide(title, recovery.getReason(), recovery.getLabel(), recovery.getAction());
        }
    }


    private void guideLockedHome(String pkg) {
        AppPickerModel current = picker;
        if (page != 100 || current == null || !current.isLockedHomeCandidate(pkg)) return;
        long origin = notificationPageGeneration;
        Runnable next = () -> {
            if (page == 100 && picker == current && notificationPageGeneration == origin) guideLockedHome(pkg);
        };
        SettingRecovery recovery = notificationClickRecovery(true, next);
        if (recovery == null) {
            current.confirmLockedHome(pkg);
        } else if (recovery.getAction() != null) {
            if (recovery.getOpensControl()) {
                recovery.getAction().run();
            } else {
                modal.showGuide(s("notification_apps"), recovery.getReason(), recovery.getLabel(), recovery.getAction());
            }
        }
    }

    private void confirmLockedHomeSelection(String pkg, Runnable commit) {
        AppPickerModel current = picker;
        if (page != 100 || current == null || !current.isLockedHomeCandidate(pkg)
                || !notificationGate.lockedHomeSupported()) return;
        long origin = notificationPageGeneration;
        Runnable retry = () -> {
            if (page == 100 && picker == current && notificationPageGeneration == origin) guideLockedHome(pkg);
        };
        SettingRecovery recovery = notificationClickRecovery(true, retry);
        if (recovery == null) {
            if (page == 100 && picker == current && notificationPageGeneration == origin
                    && current.isLockedHomeCandidate(pkg)) commit.run();
        } else if (recovery.getAction() != null) {
            if (recovery.getOpensControl()) recovery.getAction().run();
            else modal.showGuide(s("notification_apps"), recovery.getReason(), recovery.getLabel(), recovery.getAction());
        }
    }

    private SettingRecovery notificationClickRecovery(boolean locked) { return notificationClickRecovery(locked, null); }

    private SettingRecovery notificationClickRecovery(boolean locked, Runnable after) {
        return notificationClickRecovery(locked, after, null);
    }

    private SettingRecovery notificationClickRecovery(boolean locked, Runnable after, String pausedServiceReason) {
        final String title = activity.getString(R.string.setting_notification_action);
        if (locked && !notificationGate.lockedHomeSupported()) return null;
        if (!listenerGranted()) return new SettingRecovery(activity.getString(R.string.ui_notification_listener_missing),
                activity.getString(R.string.ui_notification_open_listener), () -> requestNotificationAccess(after));
        if (!notificationGate.taskServiceReady() || (locked && !notificationGate.lockedHomeReady()))
            return new SettingRecovery(activity.getString(R.string.ui_notification_connection_missing),
                    activity.getString(R.string.setting_connect), () -> {
                        waitForConnection(after, locked);
                        connect();
                    });
        if (!preferences.getBoolean("notification_service_enabled")) {
            String reason = pausedServiceReason == null ? s("notification_click_paused_service") : pausedServiceReason;
            return new SettingRecovery(reason, activity.getString(R.string.setting_enable_service),
                    () -> showNotificationServicePrerequisite(title, reason, after), true);
        }
        if (locked && !preferences.notificationClickAction().usesRear())
            return new SettingRecovery(activity.getString(R.string.setting_locked_needs_rear), activity.getString(R.string.setting_change_notification_action),
                    () -> showNotificationClickAction(true, after), true);
        return null;
    }

    private void showNotificationServicePrerequisite(String title, Runnable after) {
        showNotificationServicePrerequisite(title, activity.getString(R.string.ui_notification_click_paused_service), after);
    }

    private void showNotificationServicePrerequisite(String title, String reason, Runnable after) {
        modal.showGuideToggle(title, reason,
                s("notification_service"), preferences.getBoolean("notification_service_enabled"),
                () -> applyToggle("notification_service_enabled", "toggleNotificationService", true, after));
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
        composeUi.showAutomationSheet();
    }

    private void updateUriConflicts(java.util.List<String> apps) {
        if (destroyed) return;
        composeUi.updateUriConflict(apps.isEmpty() ? "" : s("uri_conflict_title") + "\n" + s("uri_conflict_details")
                .replace("{0}", s("uri_conflict_help").replace("{0}", BuildConfig.URI_SCHEME + "://"))
                .replace("{1}", android.text.TextUtils.join("\n", apps)).replace("{2}", activity.getPackageName()));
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
