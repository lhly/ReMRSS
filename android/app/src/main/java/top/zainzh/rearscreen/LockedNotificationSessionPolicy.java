package top.zainzh.rearscreen;

import android.content.Context;
import android.content.SharedPreferences;
import android.app.KeyguardManager;
import android.view.Display;
import org.json.JSONObject;

/** Owns approval and exit decisions for one locked-notification host session. */
final class LockedNotificationSessionPolicy {
    static final class SessionRequest {
        final boolean locked;
        final boolean homeOnly;
        final String packageName;
        final int rearDisplay;

        SessionRequest(boolean locked, boolean homeOnly, String packageName, int rearDisplay) {
            this.locked = locked;
            this.homeOnly = homeOnly;
            this.packageName = packageName;
            this.rearDisplay = rearDisplay;
        }

        static SessionRequest from(RearNotificationCastRequest request) {
            return request == null ? null : new SessionRequest(
                    request.locked, request.homeOnly, request.packageName, request.rearDisplay);
        }
    }

    private String sessionId;
    private SessionRequest request;
    private boolean approvedHome;

    synchronized void beginSession(String id, RearNotificationCastRequest sessionRequest) {
        beginSession(id, SessionRequest.from(sessionRequest));
    }

    synchronized void beginSession(String id, SessionRequest sessionRequest) {
        if (id == null || id.isEmpty()) {
            sessionId = null;
            request = sessionRequest;
            approvedHome = false;
            return;
        }
        if (!id.equals(sessionId)) {
            sessionId = id;
            approvedHome = false;
        }
        request = sessionRequest;
    }

    synchronized boolean acceptRunningSession(String id, RearNotificationCastRequest notice,
            JSONObject receipt, Context context) {
        if (notice == null || !isExactRunningReceipt(id, receipt)) return false;
        SessionRequest incoming = SessionRequest.from(notice);
        boolean authorizationCurrent = notice.currentAuthorization(context);
        boolean powerAndLockUnchanged = authorizationCurrent && !notice.locked
                && notice.powerAndLockUnchanged(context);
        boolean approvedHomeReceipt = isApprovedHomeReceipt(id, incoming, receipt);
        RearNotificationExitMode exitMode = authorizationCurrent && approvedHomeReceipt
                ? RearNotificationExitMode.read(context) : RearNotificationExitMode.MANUAL;
        int primaryState = notice.locked
                ? RearNotificationCastRequest.primaryDisplayState(context) : Display.STATE_UNKNOWN;
        KeyguardManager keyguard = notice.locked ? context.getSystemService(KeyguardManager.class) : null;
        if (!runningSessionMayBePublished(incoming, id, receipt, authorizationCurrent,
                powerAndLockUnchanged, exitMode, primaryState,
                keyguard != null && keyguard.isKeyguardLocked(), keyguard != null && keyguard.isDeviceLocked())) return false;

        return recordAcceptedSession(id, incoming, receipt);
    }

    synchronized boolean recordAcceptedSession(String id, SessionRequest acceptedRequest, JSONObject receipt) {
        if (acceptedRequest == null || !isExactRunningReceipt(id, receipt)) return false;
        sessionId = id;
        request = acceptedRequest;
        approvedHome = isApprovedHomeReceipt(id, acceptedRequest, receipt);
        return true;
    }

    synchronized void clear() {
        sessionId = null;
        request = null;
        approvedHome = false;
    }

    synchronized boolean isApprovedHome() {
        return sessionId != null && request != null && request.homeOnly && approvedHome;
    }

    synchronized boolean shouldExit(Context context, boolean userPresent) {
        SessionRequest active = request;
        if (active == null || !active.locked) return false;
        int primaryState = RearNotificationCastRequest.primaryDisplayState(context);
        boolean confirmedHome = isApprovedHome();
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        boolean rearTapEnabled = false;
        boolean homeAuthorizationCurrent = false;
        RearNotificationExitMode exitMode = RearNotificationExitMode.MANUAL;
        if (confirmedHome) {
            SharedPreferences settings = context.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE);
            rearTapEnabled = NotificationTapAction.read(settings).usesRear();
            homeAuthorizationCurrent = RearNotificationCastRequest.isLockedHomeAuthorized(context, active.packageName);
            exitMode = RearNotificationExitMode.read(settings);
        }
        return shouldExitForState(primaryState, keyguard != null && keyguard.isKeyguardLocked(),
                keyguard != null && keyguard.isDeviceLocked(), rearTapEnabled,
                homeAuthorizationCurrent, exitMode, userPresent);
    }

    synchronized boolean shouldExitForState(int primaryState, boolean keyguardLocked, boolean deviceLocked,
            boolean rearTapEnabled, boolean homeAuthorizationCurrent,
            RearNotificationExitMode exitMode, boolean userPresent) {
        return shouldExitForInputs(request != null && request.locked, isApprovedHome(),
                rearTapEnabled, homeAuthorizationCurrent, exitMode, primaryState,
                keyguardLocked, deviceLocked, userPresent);
    }

    synchronized boolean mayRetainRearSession(Context context) {
        SessionRequest active = request;
        return active == null || !active.locked || (isApprovedHome() && !shouldExit(context, false));
    }

    synchronized boolean mayRecoverRearOutput(Context context, int hostDisplay) {
        SessionRequest active = request;
        if (active == null || !active.locked) return true;
        return isRearDisplayRecoverable(isApprovedHome(), active.rearDisplay, hostDisplay)
                && mayRetainRearSession(context);
    }

    static boolean shouldExitForInputs(boolean lockedNotification, boolean confirmedHome,
            boolean rearTapEnabled, boolean homeAuthorizationCurrent,
            RearNotificationExitMode exitMode, int primaryState,
            boolean keyguardLocked, boolean deviceLocked, boolean userPresent) {
        if (!lockedNotification) return false;

        if (!confirmedHome) {
            return userPresent || !RearNotificationCastRequest.mayPresentWhileLocked(
                    primaryState, keyguardLocked, deviceLocked);
        }
        if (!rearTapEnabled || !homeAuthorizationCurrent) return true;
        return !exitMode.keepsOutput(primaryState, keyguardLocked, deviceLocked, userPresent);
    }

    static boolean runningSessionMayBePublished(SessionRequest request, String expectedId,
            JSONObject receipt, boolean currentAuthorization, boolean powerAndLockUnchanged,
            RearNotificationExitMode exitMode, int primaryState,
            boolean keyguardLocked, boolean deviceLocked) {
        if (request == null || !isExactRunningReceipt(expectedId, receipt) || !currentAuthorization) return false;
        if (!request.locked) return powerAndLockUnchanged;
        boolean confirmedHome = isApprovedHomeReceipt(expectedId, request, receipt);
        return !shouldExitForInputs(true, confirmedHome, true, true, exitMode, primaryState,
                keyguardLocked, deviceLocked, false);
    }

    private static boolean isExactRunningReceipt(String expectedId, JSONObject receipt) {
        return expectedId != null && receipt != null
                && expectedId.equals(receipt.optString("id"))
                && "running".equals(receipt.optString("state"));
    }

    static boolean isApprovedHomeReceipt(String sessionId, SessionRequest request, JSONObject receipt) {
        return request != null && request.homeOnly && isExactRunningReceipt(sessionId, receipt)
                && "approved_source_home".equals(receipt.optString("notificationRoute"));
    }

    static boolean isRearDisplayRecoverable(boolean approvedHome, int expectedRear, int hostDisplay) {
        return approvedHome && expectedRear > Display.DEFAULT_DISPLAY && expectedRear == hostDisplay;
    }
}
