package top.zainzh.rearscreen;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class AiRearWallpaperLaunchPolicyTest {
    @Test public void launcherExperimentIsScopedToTheTwoSeventeenProDevices() {
        assertTrue(AiRearWallpaperSupport.launcherSupportedDevice("popsicle"));
        assertTrue(AiRearWallpaperSupport.launcherSupportedDevice("pandora"));
        assertFalse(AiRearWallpaperSupport.launcherSupportedDevice("hongkong"));
        assertFalse(AiRearWallpaperSupport.launcherSupportedDevice("madrid"));
        assertFalse(AiRearWallpaperSupport.launcherSupportedDevice("unknown"));
    }

    @Test public void onlyShellAndRootCanHostThePrivilegedFeatures() {
        assertTrue(AiRearWallpaperSupport.supportedServiceUid(2000));
        assertTrue(AiRearWallpaperSupport.supportedServiceUid(0));
        assertFalse(AiRearWallpaperSupport.supportedServiceUid(1000));
        assertFalse(AiRearWallpaperSupport.supportedServiceUid(10123));
    }

    @Test public void lockedShortcutDoesNotDependOnUnlockedOptIn() {
        assertTrue(AiRearWallpaperSupport.allowsShortcut(true, false));
        assertTrue(AiRearWallpaperSupport.allowsShortcut(true, true));
    }

    @Test public void unlockedShortcutRequiresOptIn() {
        assertFalse(AiRearWallpaperSupport.allowsShortcut(false, false));
        assertTrue(AiRearWallpaperSupport.allowsShortcut(false, true));
    }
}
