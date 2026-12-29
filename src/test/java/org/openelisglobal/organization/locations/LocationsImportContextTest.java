package org.openelisglobal.organization.locations;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * OGC-1805: the flag that lets a save skip what an import does once for the
 * whole file holds only while the import writes its rows, so a save made after
 * the import, or after one that failed, rebuilds the pick lists again.
 */
public class LocationsImportContextTest {

    @Test
    public void theFlagHoldsWhileTheRowsAreWritten_andNotAfter() {
        assertFalse(LocationsImportContext.writingRows());
        String result = LocationsImportContext.writingRows(() -> {
            assertTrue(LocationsImportContext.writingRows());
            return "written";
        });
        assertEquals("written", result);
        assertFalse(LocationsImportContext.writingRows());
    }

    @Test
    public void anImportThatFails_leavesTheFlagOff() {
        try {
            LocationsImportContext.writingRows(() -> {
                throw new IllegalStateException("row 3 failed");
            });
            fail("the failure reaches the caller");
        } catch (IllegalStateException expected) {
            assertEquals("row 3 failed", expected.getMessage());
        }
        assertFalse(LocationsImportContext.writingRows());
    }

    @Test
    public void anImportInsideAnother_keepsTheOuterFlagWhenItEnds() {
        LocationsImportContext.writingRows(() -> {
            LocationsImportContext.writingRows(() -> null);
            assertTrue(LocationsImportContext.writingRows());
            return null;
        });
        assertFalse(LocationsImportContext.writingRows());
    }
}
