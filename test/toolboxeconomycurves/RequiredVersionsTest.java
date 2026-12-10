package toolboxeconomycurves;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RequiredVersionsTest {

    @Test
    void theoryOfToolbox201OrNewerPasses() {
        assertTrue(RequiredVersions.atLeast("2.0.1", 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("2.0.2", 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("2.1", 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("2.1.0", 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("3.0.0", 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("2.0.10", 2, 0, 1));
    }

    @Test
    void olderTheoryOfToolboxFails() {
        assertFalse(RequiredVersions.atLeast("2.0.0", 2, 0, 1));
        assertFalse(RequiredVersions.atLeast("2.0", 2, 0, 1));
        assertFalse(RequiredVersions.atLeast("1.0.13", 2, 0, 1));
        assertFalse(RequiredVersions.atLeast("1.9.99", 2, 0, 1));
    }

    @Test
    void oddiszCommonsFromZeroTwo() {
        assertTrue(RequiredVersions.atLeast("0.2.0", 0, 2, 0));
        assertTrue(RequiredVersions.atLeast("0.2.1", 0, 2, 0));
        assertTrue(RequiredVersions.atLeast("1.1.3", 0, 2, 0));
        assertFalse(RequiredVersions.atLeast("0.1.9", 0, 2, 0));
    }

    @Test
    void unreadableVersionIsLetThrough() {
        assertTrue(RequiredVersions.atLeast(null, 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("dev", 2, 0, 1));
        assertTrue(RequiredVersions.atLeast("2.0.1a", 2, 0, 1));
        assertFalse(RequiredVersions.atLeast("2.0.0a", 2, 0, 1));
    }
}
