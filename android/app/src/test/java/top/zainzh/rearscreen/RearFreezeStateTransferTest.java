package top.zainzh.rearscreen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RearFreezeStateTransferTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private static RearFreezeState.Store store(AtomicReference<String> setting) {
        return new RearFreezeState.Store() {
            @Override public String read() { return setting.get(); }
            @Override public void write(String value) { setting.set(value); }
        };
    }

    @Test public void oneJournaledGuardCanAddAndRollbackOnlyTheSecondExactOwner() throws Exception {
        AtomicReference<String> setting = new AtomicReference<>("user.pkg, keep.pkg");
        try (RearFreezeState state = new RearFreezeState(store(setting), temp.newFolder())) {
            state.ensureAll(new String[]{"owner.a"});
            assertEquals("user.pkg, keep.pkg, owner.a", setting.get());
            state.ensureAll(new String[]{"owner.a", "owner.b"});
            assertEquals("user.pkg, keep.pkg, owner.a, owner.b", setting.get());
            state.ensureAll(new String[]{"owner.a"});
            assertEquals("user.pkg, keep.pkg, owner.a", setting.get());
            assertThrows(Exception.class, () -> state.ensureAll(new String[]{"owner.a", "owner.c", "owner.d"}));
            state.restore();
            assertEquals("user.pkg, keep.pkg", setting.get());
        }
    }

    @Test public void lockedCastHostStaysProtectedDuringHandoffAndIsReleasedWithItsLease() throws Exception {
        String host = BuildConfig.APPLICATION_ID;
        AtomicReference<String> setting = new AtomicReference<>("user.pkg");
        try (RearFreezeState state = new RearFreezeState(store(setting), temp.newFolder())) {
            state.ensureAll(new String[]{"owner.a", host});
            assertEquals("user.pkg, owner.a, " + host, setting.get());
            state.ensureAll(new String[]{"owner.a", host, "owner.b"});
            assertEquals("user.pkg, owner.a, " + host + ", owner.b", setting.get());
            state.ensureAll(new String[]{"owner.b", host});
            assertEquals("user.pkg, owner.b, " + host, setting.get());
            state.restore();
            assertEquals("user.pkg", setting.get());
        }
    }

    @Test public void transferringBackToPackagesAlreadyWhitelistedKeepsTheUsersEntries() throws Exception {
        String host = BuildConfig.APPLICATION_ID;
        String original = "user.pkg, " + host;
        File directory = temp.newFolder();
        AtomicReference<String> setting = new AtomicReference<>(original);
        try (RearFreezeState state = new RearFreezeState(store(setting), directory)) {
            state.ensureAll(new String[]{"owner.a", host});
            state.ensureAll(new String[]{"user.pkg", host});
            assertEquals(original, setting.get());
            state.ensureAll(new String[]{"user.pkg", host});
            state.restore();
            assertEquals(original, setting.get());
            assertFalse(new File(directory, "pending.properties").exists());
        }
    }
}
