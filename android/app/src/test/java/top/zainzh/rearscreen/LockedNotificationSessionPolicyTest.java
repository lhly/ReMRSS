package top.zainzh.rearscreen;

import android.view.Display;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LockedNotificationSessionPolicyTest {
    private static final int REAR_DISPLAY = 1;
    private final LockedNotificationSessionPolicy policy = new LockedNotificationSessionPolicy();

    @Test public void bothHostEntryPathsUseTheSameSessionScopedApproval() throws Exception {
        // Initial launch and capsule replacement each begin with their committed backend session.
        assertTrue(acceptSession("initial-session", request(true, true),
                receipt("initial-session", "running", "approved_source_home")));
        assertTrue(policy.isApprovedHome());

        assertFalse(acceptSession("capsule-replacement-session", request(true, true),
                receipt("initial-session", "running", "approved_source_home")));
        assertTrue("rejected candidate must not replace the current session policy", policy.isApprovedHome());
        assertTrue(acceptSession("capsule-replacement-session", request(true, true),
                receipt("capsule-replacement-session", "running", "approved_source_home")));
        assertTrue(policy.isApprovedHome());

        // A committed replacement without a notification request also retires the old authority.
        policy.beginSession("ordinary-replacement-session", (LockedNotificationSessionPolicy.SessionRequest) null);
        assertFalse(policy.isApprovedHome());
    }

    @Test public void ordinaryDetailAndUnconfirmedHomeKeepTheStrictLockedRule() {
        policy.beginSession("detail", request(true, false));
        assertTrue(exit(Display.STATE_ON, true, true, false, RearNotificationExitMode.MANUAL,
                true, false));
        assertTrue(exit(Display.STATE_OFF, true, true, false, RearNotificationExitMode.MANUAL,
                true, true));
        assertFalse(exit(Display.STATE_DOZE, true, true, false, RearNotificationExitMode.MANUAL,
                true, false));

        policy.beginSession("unconfirmed-home", request(true, true));
        assertFalse(exit(Display.STATE_OFF, true, true, false, RearNotificationExitMode.MANUAL,
                true, false));
        assertTrue(exit(Display.STATE_ON, true, true, false, RearNotificationExitMode.MANUAL,
                true, false));
        assertTrue(exit(Display.STATE_OFF, true, true, false, RearNotificationExitMode.MANUAL,
                true, true));
    }

    @Test public void approvedHomeModesDistinguishScreenWakeFromUnlock() throws Exception {
        assertTrue(acceptSession("approved", request(true, true),
                receipt("approved", "running", "approved_source_home")));

        assertFalse(exit(Display.STATE_ON, false, false, true, RearNotificationExitMode.MANUAL,
                true, false));
        assertFalse(exit(Display.STATE_ON, true, true, true, RearNotificationExitMode.MAIN_UNLOCK,
                true, false));
        assertTrue(exit(Display.STATE_ON, true, true, true, RearNotificationExitMode.MAIN_WAKE,
                true, false));
        assertTrue(exit(Display.STATE_OFF, true, true, true, RearNotificationExitMode.MAIN_UNLOCK,
                true, true));
        assertTrue(exit(Display.STATE_OFF, true, true, true, RearNotificationExitMode.MAIN_WAKE,
                true, true));
    }

    @Test public void revokedAuthorizationAndTapRouteCloseEvenManualApprovedHome() throws Exception {
        assertTrue(acceptSession("approved", request(true, true),
                receipt("approved", "running", "approved_source_home")));
        assertTrue(exit(Display.STATE_OFF, false, true, false, RearNotificationExitMode.MANUAL,
                false, false));
        assertTrue(exit(Display.STATE_OFF, true, false, true, RearNotificationExitMode.MANUAL,
                false, false));
    }

    @Test public void onlyAnApprovedHomeOnItsExactPhysicalRearCanRecover() {
        assertTrue(LockedNotificationSessionPolicy.isRearDisplayRecoverable(true, REAR_DISPLAY, REAR_DISPLAY));
        assertFalse(LockedNotificationSessionPolicy.isRearDisplayRecoverable(false, REAR_DISPLAY, REAR_DISPLAY));
        assertFalse(LockedNotificationSessionPolicy.isRearDisplayRecoverable(true, REAR_DISPLAY, Display.INVALID_DISPLAY));
        assertFalse(LockedNotificationSessionPolicy.isRearDisplayRecoverable(true, REAR_DISPLAY, 22));
    }

    @Test public void wakeWithoutUnlockThenRevocationAndOldReceiptStaySessionScoped() throws Exception {
        assertTrue(acceptSession("session-a", request(true, true),
                receipt("session-a", "running", "approved_source_home")));

        // The main display is on, but the keyguard remains secure: unlock mode keeps the cast.
        assertFalse(exit(Display.STATE_ON, true, true, true, RearNotificationExitMode.MAIN_UNLOCK,
                true, false));
        // A Surface recovery remains restricted to the exact physical rear.
        assertTrue(LockedNotificationSessionPolicy.isRearDisplayRecoverable(true, REAR_DISPLAY, REAR_DISPLAY));
        assertFalse(LockedNotificationSessionPolicy.isRearDisplayRecoverable(true, REAR_DISPLAY, 22));
        // Revoking the selected home or rear tap route ends it, even in manual mode.
        assertTrue(exit(Display.STATE_ON, true, true, true, RearNotificationExitMode.MANUAL,
                false, false));

        assertFalse(acceptSession("session-b", request(true, true),
                receipt("session-a", "running", "approved_source_home")));
        assertTrue("stale receipt must leave the current running session untouched", policy.isApprovedHome());
    }

    @Test public void committedReceiptMustStillPassTheAdmissionRuleBeforePublication() throws Exception {
        LockedNotificationSessionPolicy.SessionRequest approvedHome = request(true, true);
        JSONObject receipt = receipt("session", "running", "approved_source_home");
        assertTrue(publish(approvedHome, "session", receipt, true,
                RearNotificationExitMode.MAIN_UNLOCK, Display.STATE_ON, true, true));
        assertFalse(publish(approvedHome, "session", receipt, false,
                RearNotificationExitMode.MANUAL, Display.STATE_OFF, true, true));
        assertFalse(publish(approvedHome, "session", receipt("session", "starting", "approved_source_home"), true,
                RearNotificationExitMode.MANUAL, Display.STATE_OFF, true, true));
        assertFalse(publish(approvedHome, "new-session", receipt, true,
                RearNotificationExitMode.MANUAL, Display.STATE_OFF, true, true));

        // Main wake exits in wake mode; unlock mode waits until the keyguard actually clears.
        assertFalse(publish(approvedHome, "session", receipt, true,
                RearNotificationExitMode.MAIN_WAKE, Display.STATE_ON, true, true));
        assertFalse(publish(approvedHome, "session", receipt, true,
                RearNotificationExitMode.MAIN_UNLOCK, Display.STATE_ON, false, false));

        LockedNotificationSessionPolicy.SessionRequest detail = request(true, false);
        assertTrue(publish(detail, "detail", receipt("detail", "running", "source_detail"), true,
                RearNotificationExitMode.MANUAL, Display.STATE_OFF, true, true));
        assertFalse(publish(detail, "detail", receipt("detail", "running", "source_detail"), true,
                RearNotificationExitMode.MANUAL, Display.STATE_ON, true, true));

        LockedNotificationSessionPolicy.SessionRequest unlocked = request(false, false);
        assertFalse(LockedNotificationSessionPolicy.runningSessionMayBePublished(unlocked, "unlocked",
                receipt("unlocked", "running", "notification"), true, false,
                RearNotificationExitMode.MANUAL, Display.STATE_ON, false, false));
    }

    private boolean exit(int displayState, boolean keyguardLocked, boolean deviceLocked,
            boolean rearTapEnabled, RearNotificationExitMode mode,
            boolean authorizationCurrent, boolean userPresent) {
        return policy.shouldExitForState(displayState, keyguardLocked, deviceLocked,
                rearTapEnabled, authorizationCurrent, mode, userPresent);
    }

    private static LockedNotificationSessionPolicy.SessionRequest request(boolean locked, boolean homeOnly) {
        return new LockedNotificationSessionPolicy.SessionRequest(locked, homeOnly,
                "com.example.messages", REAR_DISPLAY);
    }

    private static JSONObject receipt(String id, String state, String route) throws Exception {
        return new JSONObject()
                .put("id", id)
                .put("state", state)
                .put("notificationRoute", route);
    }

    private boolean acceptSession(String id, LockedNotificationSessionPolicy.SessionRequest request,
            JSONObject receipt) {
        if (!LockedNotificationSessionPolicy.runningSessionMayBePublished(request, id, receipt, true, true,
                RearNotificationExitMode.MANUAL, Display.STATE_OFF, true, true)) return false;
        return policy.recordAcceptedSession(id, request, receipt);
    }

    private static boolean publish(LockedNotificationSessionPolicy.SessionRequest request,
            String session, JSONObject receipt, boolean authorized,
            RearNotificationExitMode mode, int primaryState, boolean keyguardLocked, boolean deviceLocked) {
        return LockedNotificationSessionPolicy.runningSessionMayBePublished(request, session, receipt,
                authorized, false, mode, primaryState, keyguardLocked, deviceLocked);
    }
}
