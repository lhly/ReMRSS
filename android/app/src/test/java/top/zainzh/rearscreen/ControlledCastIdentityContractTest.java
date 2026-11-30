package top.zainzh.rearscreen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class ControlledCastIdentityContractTest {
    public static final class FakeComponent {
        private final String value;
        FakeComponent(String value) { this.value = value; }
        public String flattenToString() { return value; }
    }
    public static final class FakeTaskRow {
        public final int taskId, displayId;
        public final Object baseActivity;
        FakeTaskRow(int task, int display, String base) {
            taskId = task; displayId = display; baseActivity = new FakeComponent(base);
        }
    }

    @Test public void fullCandidateComparisonIgnoresRenderDensityButNotSafeAreaInsets() {
        RearCastViewport safe = RearCastViewport.safe(720, 1280, 0, 440, 10, 20, 10, 30);
        RearCastViewport fullAtOtherDensity = safe.full().buffered(1080, 1920);
        assertTrue(safe.samePhysicalArea(safe));
        assertFalse("A's safe baseline must not be compared as though it were FULL", safe.samePhysicalArea(fullAtOtherDensity));
        assertTrue("B FULL may render with a different buffer/density while retaining the physical full area",
                safe.full().samePhysicalArea(fullAtOtherDensity));
    }

    @Test public void exactTaskBaseRequiresOneMatchingTypedRowAndPreservesFlattenedIdentity() {
        List<Object> rows = new ArrayList<>();
        rows.add(new FakeTaskRow(31, 7, "test.a/.Main"));
        rows.add(new FakeTaskRow(31, 0, "test.a/.Other"));
        assertEquals("test.a/test.a.Main", RearDisplayCastOccupancyReader.exactTaskBaseComponent(rows, 31, 7));
        assertEquals(null, RearDisplayCastOccupancyReader.exactTaskBaseComponent(rows, 31, 8));
        rows.add(new FakeTaskRow(31, 7, "test.a/.Main"));
        assertEquals(null, RearDisplayCastOccupancyReader.exactTaskBaseComponent(rows, 31, 7));
    }

}
