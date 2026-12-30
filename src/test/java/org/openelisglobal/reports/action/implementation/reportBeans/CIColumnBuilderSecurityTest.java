package org.openelisglobal.reports.action.implementation.reportBeans;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class CIColumnBuilderSecurityTest {

    @Test
    public void testBuild_NullOrBlankProjectStr_ReturnsEmpty() {
        assertEquals("", CIProjectFilter.build(null));
        assertEquals("", CIProjectFilter.build(""));
        assertEquals("", CIProjectFilter.build("   "));
    }

    @Test
    public void testBuild_ValidNumericProjectStr_ReturnsFilter() {
        assertEquals(" AND sp.proj_id = 42", CIProjectFilter.build("42"));
        assertEquals(" AND sp.proj_id = 42", CIProjectFilter.build("  42  "));
    }

    @Test
    public void testBuild_SqlInjectionProjectStr_Throws() {
        assertThrows(IllegalArgumentException.class, () -> CIProjectFilter.build("1 OR 1=1"));
        assertThrows(IllegalArgumentException.class, () -> CIProjectFilter.build("1; DROP TABLE sample"));
    }

    @Test
    public void testBuild_OtherNonNumericInputs_Throws() {
        assertThrows(IllegalArgumentException.class, () -> CIProjectFilter.build("-1"));
        assertThrows(IllegalArgumentException.class, () -> CIProjectFilter.build("1.5"));
        assertThrows(IllegalArgumentException.class, () -> CIProjectFilter.build("1--"));
    }
}