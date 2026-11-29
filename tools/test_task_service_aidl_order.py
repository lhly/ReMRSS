"""Freeze the private Shizuku AIDL slots before appending new methods."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
AIDL = ROOT / "android/app/src/main/aidl/top/zainzh/rearscreen/ITaskService.aidl"
EXPECTED_LEGACY = [
    ('void destroy()', 16777114),
    ('String getCurrentForegroundApp()', 1),
    ('int getTaskIdByPackage(String packageName)', 2),
    ('boolean moveTaskToDisplay(int taskId, int displayId)', 3),
    ('boolean launchWakeActivity(int displayId)', 4),
    ('boolean forceStatusBarToMainDisplay()', 5),
    ('boolean disableSubScreenLauncher()', 6),
    ('boolean enableSubScreenLauncher()', 7),
    ('boolean isLauncherProcessRunning()', 8),
    ('boolean killLauncherProcess()', 9),
    ('boolean collapseStatusBar()', 11),
    ('int getCurrentRearDpi()', 12),
    ('boolean setRearDpi(int dpi)', 13),
    ('boolean resetRearDpi()', 14),
    ('boolean takeRearScreenshot()', 15),
    ('boolean isTaskOnDisplay(int taskId, int displayId)', 16),
    ('String getForegroundAppOnDisplay(int displayId)', 17),
    ('boolean setDisplayRotation(int displayId, int rotation)', 18),
    ('int getDisplayRotation(int displayId)', 19),
    ('boolean executeShellCommand(String cmd)', 20),
    ('String executeShellCommandWithResult(String cmd)', 21),
    ('String startRearInputProxy(String readerPath, int taskId, IBinder owner)', 22),
    ('String getRearInputProxyStatus()', 23),
    ('boolean renewRearInputProxyLease(String sessionId)', 24),
    ('void stopRearInputProxy(String sessionId)', 25),
    ('String startRearVirtualCast(in Surface surface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport)', 26),
    ('String getRearVirtualCastStatus()', 27),
    ('boolean renewRearVirtualCastLease(String sessionId)', 28),
    ('void stopRearVirtualCast(String sessionId)', 29),
    ('boolean updateRearVirtualCastSurface(String sessionId, in Surface surface)', 30),
    ('String getRearCastViewport()', 31),
    ('void dismissRearCastMenu(String sessionId)', 32),
    ('String rotateRearVirtualCast(String sessionId, int direction)', 33),
    ('String beginRearCastViewport(String sessionId, boolean full)', 34),
    ('String finishRearCastViewport(String sessionId, in Surface surface)', 35),
    ('String getRearCastRenderPlan(int taskId, String component, int density, boolean densityCompatibility, boolean fullViewport)', 36),
    ('ParcelFileDescriptor captureRearScreenshot(out int[] metadata)', 37),
    ('boolean saveRearScreenshotLegacy(in ParcelFileDescriptor source)', 38),
    ('String readSystemMetrics()', 39),
    ('String getRearDisplayState()', 40),
    ('String getCompatibilityDiagnostics()', 41),
    ('String getRearPhysicalDisplayId()', 42),
    ('String readSystemWeather()', 43),
    ('boolean setRearCastNotificationBounds(String sessionId, long token, int left, int top, int right, int bottom)', 44),
    ('int launchSceneActivity(String component, int displayId, String launchTicket)', 45),
    ('boolean verifySceneActivity(int taskId, String component, int displayId)', 46),
    ('boolean finishSceneActivityTask(int taskId, String component, int displayId)', 47),
    ('String getPackageNameFromTaskId(int taskId)', 48),
    ('String inspectSceneActivityTask(int taskId, String component, int displayId)', 49),
    ('boolean wakeRearDisplayForScene(int displayId)', 50),
    ('String presentSceneActivityTask(int taskId, String component, int displayId, ISceneTaskActionGate actionGate)', 51),
    ('String getOfficialThemeStatus()', 52),
    ('String installOfficialTheme(String registration, int systemId, String title, in byte[] compiledResource)', 53),
    ('String removeOfficialTheme(String registration)', 54),
    ('void prepareOfficialThemeHost(int hostTaskId, String component, IBinder owner)', 55),
    ('void cancelOfficialThemeHost(IBinder owner)', 56),
    ('String recoverRearVirtualCastHost(String sessionId, int hostTaskId, int rearDisplayId, int action, ISceneTaskActionGate actionGate)', 57),
    ('String setRearVirtualCastOutputAvailable(String sessionId, boolean available, in Surface replacement, ISceneTaskActionGate actionGate)', 58),
    ('String getDisplayCastOccupancy(int displayId)', 59),
]
EXPECTED_ADDITIONAL = [
    ('boolean reportOwnedNotificationActivity(int displayId, long notificationSessionId, long expiresAtElapsedRealtimeMs, long drawEventUptime, ISceneTaskActionGate currentGate)', 60),
    ('boolean restoreSubScreenLauncherOnly()', 61),
    ('String prepareRearVirtualCastReplacement(String previousSessionId, long previousGeneration, long previousOwnerGeneration, String previousOwnerIdentity, int previousTaskId, int previousHostTaskId, String previousInputSessionId, String previousBaseComponent, String expectedRearIdentity, String expectedCandidateBaseComponent, int rearDisplayId, String operationId, long ownerGeneration, String ownerIdentity, in Surface candidateSurface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport)', 62),
    ('boolean reportRearVirtualCastReplacementOutputFrame(String candidateToken)', 63),
    ('boolean beginRearVirtualCastReplacementHandoff(String candidateToken, ISceneTaskActionGate actionGate)', 64),
    ('boolean bindRearVirtualCastReplacementInput(String candidateToken, ISceneTaskActionGate actionGate)', 65),
    ('String finishRearVirtualCastReplacement(String candidateToken, boolean commit, ISceneTaskActionGate actionGate)', 66),
    ('boolean abortRearVirtualCastReplacement(String candidateToken)', 67),
    ('String getTaskBaseComponent(int taskId, int displayId)', 68),
    ('int launchSceneActivityWithPlacement(String component, int displayId, String launchTicket, boolean fullRegion, int contentRotation, boolean explicitRotation)', 69),
    ('String startControlledRearVirtualCast(in Surface surface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport, String expectedBaseComponent, int expectedRearDisplayId, String expectedRearIdentity, String operationId, long ownerGeneration, String ownerIdentity)', 70),
    ('int wakeRearDisplayForControlledCast(int displayId, String expectedRearIdentity, ISceneTaskActionGate actionGate)', 71),
    ('String prepareRearVirtualCastReplacementWithTargetGate(String previousSessionId, long previousGeneration, long previousOwnerGeneration, String previousOwnerIdentity, int previousTaskId, int previousHostTaskId, String previousInputSessionId, String previousBaseComponent, String expectedRearIdentity, String expectedCandidateBaseComponent, int rearDisplayId, String operationId, long ownerGeneration, String ownerIdentity, in Surface candidateSurface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport, ISceneTaskActionGate targetActionGate)', 79),
    ('String startControlledRearVirtualCastWithGate(in Surface surface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport, String expectedBaseComponent, int expectedRearDisplayId, String expectedRearIdentity, String operationId, long ownerGeneration, String ownerIdentity, ISceneTaskActionGate actionGate)', 72),
    ('int focusExactMainTask(int taskId, String expectedBaseComponent, String expectedTopComponent, ITaskFocusActionGate actionGate)', 73),
    ('String moveControlledPhysicalTask(int taskId, String packageName, String baseComponent, int sourceDisplayId, int targetDisplayId, String expectedRearIdentity)', 74),
    ('String queryExactTaskPlacement(int taskId)', 75),
    ('String queryExactPhysicalPresentation(int taskId, String packageName, String baseComponent, int displayId, String expectedRearIdentity)', 76),
    ('String startControlledRearVirtualCastForPhysicalReplacement(in Surface surface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport, String expectedBaseComponent, int expectedRearDisplayId, String expectedRearIdentity, String operationId, long ownerGeneration, String ownerIdentity, ISceneTaskActionGate actionGate, IPhysicalCastReaderLifecycle readerLifecycle)', 77),
    ('boolean restoreSubScreenLauncherForControlledReplacement(int displayId, String expectedRearIdentity)', 78),
    ('String startControlledRearVirtualCastForPhysicalReplacementWithA(in Surface surface, String readerPath, int taskId, int hostTaskId, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean densityCompatibility, int contentRotation, boolean fullViewport, String expectedBaseComponent, int expectedRearDisplayId, String expectedRearIdentity, String operationId, long ownerGeneration, String ownerIdentity, ISceneTaskActionGate actionGate, int expectedOldTaskId, String expectedOldPackage, String expectedOldBaseComponent, IPhysicalCastReaderLifecycle readerLifecycle)', 80),
    ('boolean isControlledCastPickerStillOnMain(int pickerTaskId, int targetTaskId, String expectedBaseComponent, String expectedTopComponent, int hostTaskId, int rearDisplayId, String rearIdentity)', 81),
    ('String returnPhysicalAForVirtualReplacement(int oldTaskId, String oldPackage, String oldBase, int rearDisplayId, String rearIdentity, String operationId, long ownerGeneration, String ownerIdentity, String sessionId, long sessionGeneration, int newTaskId, String newBase, String readerId, long readerGeneration, ISceneTaskActionGate actionGate)', 82),
    ('String returnPhysicalAAfterVirtualRollback(int oldTaskId, String oldPackage, String oldBase, int rearDisplayId, String rearIdentity, int newTaskId, String newPackage, String newBase, ISceneTaskActionGate actionGate)', 83),
    ('String returnPhysicalAForPhysicalReplacement(int oldTaskId, String oldPackage, String oldBase, int rearDisplayId, String rearIdentity, String operationId, long oldGeneration, int newTaskId, String newPackage, String newBase, long newGeneration, long newCoordinatorGeneration, String newOwnerIdentity, IPhysicalReplacementMoveGate actionGate)', 84),
    ('String restorePhysicalAForPhysicalReplacement(int oldTaskId, String oldPackage, String oldBase, int rearDisplayId, String rearIdentity, String operationId, long oldGeneration, int newTaskId, String newPackage, String newBase, long newGeneration, long newCoordinatorGeneration, String newOwnerIdentity, IPhysicalReplacementMoveGate actionGate)', 85),
    ('String moveRc5PhysicalFixtureBToRearBottom(int aTaskId, long aGeneration, int bTaskId, int aProcessPid, int bProcessPid, int rearDisplayId, String expectedRearIdentity, String operationId, ITaskFocusActionGate actionGate)', 86),
    ('String focusRc5PhysicalFixtureBOnRear(int aTaskId, long aGeneration, int bTaskId, int aProcessPid, int bProcessPid, int rearDisplayId, String expectedRearIdentity, String operationId, ITaskFocusActionGate actionGate)', 87),
    ('boolean clearRc5PhysicalFixtureBottomBinding(int aTaskId, long aGeneration, int bTaskId, int rearDisplayId, String expectedRearIdentity, String operationId)', 88),
    ('String moveControlledPhysicalReplacementBWithBottomFocus(int oldTaskId, String oldPackage, String oldBase, long oldGeneration, int newTaskId, String newPackage, String newBase, long newGeneration, long newCoordinatorGeneration, String newOwnerIdentity, int rearDisplayId, String rearIdentity, String operationId, IPhysicalReplacementMoveGate bottomGate, IPhysicalReplacementMoveGate focusGate)', 89),
    ('boolean restoreSubScreenLauncherAfterNormalControlledClose(int displayId, String expectedRearIdentity)', 90),
    ('String listAiRearWallpapers(String languageTag)', 91),
    ('String copyAiRearWallpaper(String id, boolean thumbnail, in ParcelFileDescriptor destination)', 92),
    ('void replaceAiRearWallpaper(String id, in ParcelFileDescriptor original, in ParcelFileDescriptor replacement)', 93),
    ('boolean restoreAiRearWallpaper(String id, in ParcelFileDescriptor applied, in ParcelFileDescriptor original)', 94),
    ('String startParkedWallpaperCast(in Surface surface, String readerPath, int host, int density, String component, IBinder owner, IRearGestureListener gestures, String viewport, boolean compatibility, int rotation, boolean full, ISceneTaskActionGate launchGate)', 95),
    ('void stopParkedWallpaperCast(String sessionId, IRearWallpaperOutputReleased receipt)', 96),
    ('String getRearNotificationRenderPlan(String packageName, int density, boolean compatibility, boolean full)', 97),
    ('String startRearNotificationCast(in Surface surface, String readerPath, int host, int density, String packageName, IBinder owner, IRearGestureListener gestures, String viewport, boolean compatibility, int rotation, boolean full, IRearNotificationTarget target)', 98),
    ('boolean stageLockedRearNotificationHost(int rearDisplayId, int notificationTaskId, String ticket, ISceneTaskActionGate gate)', 99),
    ('String startLockedRearNotificationCast(in Surface surface, String readerPath, int host, int density, String packageName, IBinder owner, IRearGestureListener gestures, String viewport, boolean compatibility, int rotation, boolean full, IRearNotificationTarget target)', 100),
    ('String startLockedRearNotificationHomeCast(in Surface surface, String readerPath, int host, int density, String packageName, IBinder owner, IRearGestureListener gestures, String viewport, boolean compatibility, int rotation, boolean full, IRearNotificationTarget target)', 101),
    ('String inspectAiRearWallpaperReplacement(String id, in @nullable ParcelFileDescriptor originalDestination)', 102),
    ('String adoptAiRearWallpaper(String id, String ticket, in ParcelFileDescriptor original, in ParcelFileDescriptor replacement)', 103),
    ('String prepareRearNotificationReplacement(String previousSessionId, long previousGeneration, in Surface surface, String readerPath, int host, int density, String packageName, IBinder owner, IRearGestureListener gestures, String viewport, boolean compatibility, int rotation, boolean full, IRearNotificationTarget target, boolean locked, boolean homeOnly, ISceneTaskActionGate ownerGate)', 104),
]

def methods(source):
    source = re.sub(r"/\*.*?\*/|//[^\n]*", "", source, flags=re.S)
    pattern = re.compile(r"(?m)^\s*([\w.<>, \[\]\n]+?\s+\w+\s*\([^;]*?\))\s*=\s*(\d+)\s*;", re.S)
    return [(re.sub(r"\s+", " ", signature.strip()), int(slot)) for signature, slot in pattern.findall(source)]

class TaskServiceAidlOrderTests(unittest.TestCase):
    def test_all_signatures_and_slots_are_unchanged(self):
        actual = methods(AIDL.read_text(encoding="utf-8"))
        self.assertEqual(EXPECTED_LEGACY + EXPECTED_ADDITIONAL, actual)
        self.assertEqual(len({slot for _, slot in actual}), len(actual))

if __name__ == "__main__":
    unittest.main()
