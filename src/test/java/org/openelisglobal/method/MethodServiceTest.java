package org.openelisglobal.method;

import java.sql.Date;
import java.util.List;
import java.util.Map;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.method.service.MethodInUseException;
import org.openelisglobal.method.service.MethodReadOnlyException;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.springframework.beans.factory.annotation.Autowired;

public class MethodServiceTest extends BaseWebContextSensitiveTest {
    @Autowired
    MethodService mService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/method.xml");
    }

    @Test
    public void createMethodShouldReturnNewMethod() throws Exception {

        Date date = Date.valueOf("1992-12-12");

        Method method = new Method();
        method.setMethodName("Questionnaire");
        method.setDescription("asking questions");
        method.setActiveBeginDate(date);
        method.setIsActive("Y");
        method.setSysUserId("1");

        String methodId = mService.insert(method);
        Method createMethod = mService.get(methodId);

        Assert.assertEquals("Questionnaire", createMethod.getMethodName());
        Assert.assertEquals("asking questions", createMethod.getDescription());
    }

    @Test
    public void getAllActiveMethodsReturnAllActiveMethods() throws Exception {
        List<Method> methods = mService.getAllActiveMethods();

        Assert.assertEquals(3, methods.size());
        // getAllActiveMethods has no ORDER BY, so assert set membership rather
        // than positions (which relied on incidental insertion/PK order).
        java.util.Set<String> names = methods.stream().map(Method::getMethodName)
                .collect(java.util.stream.Collectors.toSet());
        Assert.assertTrue(names.contains("therapy"));
        Assert.assertTrue(names.contains("surgery"));
    }

    @Test
    public void getAllInActiveMethodsReturnAllInActiveMethods() throws Exception {

        List<Method> methods = mService.getAllInActiveMethods();

        Assert.assertEquals(1, methods.size());
        Assert.assertEquals("imagining", methods.get(0).getMethodName());
    }

    @Test
    public void refreshNamesRefreshNames() throws Exception {
        mService.refreshNames();

        Map<String, String> methodMap = mService.getMethodUnitIdToNameMap();

        Assert.assertEquals("therapy Method", methodMap.get("1"));
    }

    @Test
    public void getMethodsReturnAllFilteredMethods() throws Exception {
        List<Method> filteredMethods = mService.getMethods("t");
        Assert.assertEquals(1, filteredMethods.size());
        Assert.assertEquals("therapy", filteredMethods.get(0).getMethodName());
    }

    private Method newMethod(String name, String code) {
        Method method = new Method();
        method.setMethodName(name);
        method.setDescription(name);
        method.setCode(code);
        method.setIsActive("Y");
        method.setSysUserId(TEST_SYS_USER_ID);
        return method;
    }

    /** #3481: a method added by name only gets a code made from its name. */
    @Test
    public void insertWithoutACodeMakesOneFromTheName() {
        Assert.assertEquals("GENE-XPERT", mService.get(mService.insert(newMethod("Gene_Xpert", null))).getCode());
        Assert.assertEquals("GENE-XPERT-2", mService.get(mService.insert(newMethod("Gene Xpert", " "))).getCode());
        Assert.assertEquals("RAPID-BLOOD-TEST",
                mService.get(mService.insert(newMethod("Rapid (blood) test A", null))).getCode());
        Assert.assertEquals("METHOD", mService.get(mService.insert(newMethod("?", null))).getCode());
    }

    @Test
    public void insertRefusesABadCode() {
        for (String code : List.of("A", "ABCDEFGHIJKLMNOPQ", "abc", "A_B", "A B")) {
            Assert.assertThrows(code, IllegalArgumentException.class,
                    () -> mService.insert(newMethod("Bad code", code)));
        }
        Assert.assertEquals("AB-1", mService.get(mService.insert(newMethod("Good code", "AB-1"))).getCode());
    }

    @Test
    public void onlyAUserMethodCanBeDeletedOrTurnedOff() {
        jdbcTemplate.update("UPDATE clinlims.method SET source = 'MANUAL' WHERE id = 1");

        Assert.assertEquals("1", mService.getManualMethod().getId());
        Assert.assertThrows(MethodReadOnlyException.class, () -> mService.deleteUserMethod("1", TEST_SYS_USER_ID));
        Assert.assertThrows(MethodReadOnlyException.class,
                () -> mService.setUserMethodActive("1", false, TEST_SYS_USER_ID));
        Assert.assertEquals("Y", mService.get("1").getIsActive());
    }

    @Test
    public void aMethodInUseIsNotDeletedAndAnUnusedOneIs() {
        jdbcTemplate.update("INSERT INTO clinlims.test (id, name, description, is_active, guid, method_id, domain,"
                + " antimicrobial_resistance, orderable, lastupdated)"
                + " VALUES (96301, 'M3481', 'M3481', 'Y', 'guid-96301', 3, 'CLINICAL', false, true, now())");
        try {
            jdbcTemplate.update("INSERT INTO clinlims.test_method (id, test_id, method_id, effective_date, is_active)"
                    + " VALUES ('m3481-a', 96301, 3, '2026-01-01', 'Y'), ('m3481-b', 96301, 4, '2026-01-01', 'N')");

            MethodInUseException inUse = Assert.assertThrows(MethodInUseException.class,
                    () -> mService.deleteUserMethod("3", TEST_SYS_USER_ID));
            Assert.assertEquals("the test's own method and its link", 2, inUse.getUsageCount());
            Assert.assertNotNull(mService.findById("3"));

            // A link already removed from its test does not keep the method.
            mService.deleteUserMethod("4", TEST_SYS_USER_ID);
            Assert.assertNull(mService.findById("4"));
        } finally {
            jdbcTemplate.update("DELETE FROM clinlims.test_method WHERE test_id = 96301");
            jdbcTemplate.update("DELETE FROM clinlims.test WHERE id = 96301");
        }
    }
}
