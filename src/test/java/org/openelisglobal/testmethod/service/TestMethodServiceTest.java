package org.openelisglobal.testmethod.service;

import static org.junit.Assert.assertEquals;

import java.sql.Date;
import java.util.List;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.testmethod.service.TestMethodService.InlineCreateData;
import org.openelisglobal.testmethod.service.TestMethodService.TestMethodDto;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public class TestMethodServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private TestMethodService testMethodService;

    @Autowired
    private MethodService methodService;

    @Autowired
    private DataSource dataSource;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/test_method.xml");
    }

    @Test
    public void findLinkById_shouldReturnExistingTestMethodLink() {
        TestMethod link = testMethodService.findLinkById("1000");

        assertEquals("1000", link.getId());
        assertEquals("10", link.getTestId());
        assertEquals("100", link.getMethodId());
        assertEquals(true, link.getIsDefaultMethod());
        assertEquals("2025-01-01", link.getEffectiveDate().toString());
        assertEquals("Y", link.getIsActive());
    }

    @Test
    public void findLinkById_shouldReturnNullWhenLinkDoesNotExist() {
        TestMethod link = testMethodService.findLinkById("non-existent-link-id");

        assertEquals(null, link);
    }

    @Test
    public void getActiveTestMethodsByTestId_shouldReturnOnlyActiveLinksForTest() {
        List<TestMethod> activeLinks = testMethodService.getActiveTestMethodsByTestId("10");

        assertEquals(2, activeLinks.size());

        TestMethod link1000 = activeLinks.get(0);
        assertEquals("1000", link1000.getId());
        assertEquals("10", link1000.getTestId());
        assertEquals("100", link1000.getMethodId());
        assertEquals(true, link1000.getIsDefaultMethod());
        assertEquals("Y", link1000.getIsActive());

        TestMethod link1001 = activeLinks.get(1);
        assertEquals("1001", link1001.getId());
        assertEquals("10", link1001.getTestId());
        assertEquals("200", link1001.getMethodId());
        assertEquals(false, link1001.getIsDefaultMethod());
        assertEquals("Y", link1001.getIsActive());
    }

    @Test
    public void testMethodLinkExists_shouldReturnTrueForExistingActiveLink() {
        boolean exists = testMethodService.testMethodLinkExists("10", "100");

        assertEquals(true, exists);
    }

    @Test
    public void testMethodLinkExists_shouldReturnFalseForNonExistentOrInactiveLink() {
        boolean nonExistent = testMethodService.testMethodLinkExists("10", "999");
        boolean inactive = testMethodService.testMethodLinkExists("10", "300");

        assertEquals(false, nonExistent);
        assertEquals(false, inactive);
    }

    @Test
    public void linkMethod_shouldInsertNewLinkAndClearExistingDefaultWhenNewIsDefault() {
        TestMethod newLink = new TestMethod();
        newLink.setTestId("10");
        newLink.setMethodId("300");
        newLink.setIsDefaultMethod(true);
        newLink.setEffectiveDate(Date.valueOf("2025-03-01"));
        newLink.setIsActive("Y");
        newLink.setSysUserId("1");

        TestMethod savedLink = testMethodService.linkMethod(newLink);

        assertEquals("10", savedLink.getTestId());
        assertEquals("300", savedLink.getMethodId());
        assertEquals(true, savedLink.getIsDefaultMethod());
        assertEquals("2025-03-01", savedLink.getEffectiveDate().toString());
        assertEquals("Y", savedLink.getIsActive());

        TestMethod reloaded = testMethodService.findLinkById(savedLink.getId());
        assertEquals("10", reloaded.getTestId());
        assertEquals("300", reloaded.getMethodId());
        assertEquals(true, reloaded.getIsDefaultMethod());
        assertEquals("2025-03-01", reloaded.getEffectiveDate().toString());

        TestMethod oldDefault = testMethodService.findLinkById("1000");
        assertEquals(false, oldDefault.getIsDefaultMethod());

        assertEquals("300", testMethodService.getDefaultMethodId("10"));
    }

    @Test
    public void updateLink_shouldUpdateDefaultAndEffectiveDateEnforcingSingleDefault() {
        TestMethod linkToUpdate = testMethodService.findLinkById("1001");
        linkToUpdate.setIsDefaultMethod(true);
        linkToUpdate.setEffectiveDate(Date.valueOf("2025-06-01"));

        TestMethod updated = testMethodService.updateLink(linkToUpdate);

        assertEquals("1001", updated.getId());
        assertEquals(true, updated.getIsDefaultMethod());
        assertEquals("2025-06-01", updated.getEffectiveDate().toString());

        TestMethod oldDefault = testMethodService.findLinkById("1000");
        assertEquals(false, oldDefault.getIsDefaultMethod());
        assertEquals("200", testMethodService.getDefaultMethodId("10"));
    }

    @Test
    public void removeLink_shouldDeactivateLink() {
        testMethodService.removeLink("1000", "1");

        TestMethod deactivated = testMethodService.findLinkById("1000");
        assertEquals("1000", deactivated.getId());
        assertEquals("N", deactivated.getIsActive());

        List<TestMethod> activeLinks = testMethodService.getActiveTestMethodsByTestId("10");
        assertEquals(1, activeLinks.size());
        assertEquals("1001", activeLinks.get(0).getId());
        assertEquals("200", activeLinks.get(0).getMethodId());
    }

    @Test
    public void getDefaultMethodId_shouldReturnDefaultMethodIdOrNull() {
        String defaultMethodId = testMethodService.getDefaultMethodId("10");
        assertEquals("100", defaultMethodId);

        String nullDefault = testMethodService.getDefaultMethodId("999");
        assertEquals(null, nullDefault);
    }

    @Test
    public void getMethodDisplayListForTest_shouldReturnIdValuePairsForActiveMethods() {
        List<IdValuePair> displayList = testMethodService.getMethodDisplayListForTest("10");

        assertEquals(2, displayList.size());
        assertEquals("100", displayList.get(0).getId());
        assertEquals("Microscopy", displayList.get(0).getValue());

        assertEquals("200", displayList.get(1).getId());
        assertEquals("PCR", displayList.get(1).getValue());
    }

    @Test
    public void getMethodDisplayListForTest_shouldReturnNullWhenNoActiveMethods() {
        List<IdValuePair> displayList = testMethodService.getMethodDisplayListForTest("999");

        assertEquals(null, displayList);
    }

    /**
     * OGC-1614: a result's Method list offers the test's linked methods that are
     * still active, A to Z.
     */
    @Test
    public void getMethodDisplayListForTest_shouldLeaveOutInactiveMethodsAndSortByName() {
        jdbcTemplate.update("UPDATE clinlims.test_method SET is_active = 'Y' WHERE id = '1002'");
        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id = 200");

        List<IdValuePair> displayList = testMethodService.getMethodDisplayListForTest("10");

        assertEquals(java.util.List.of("Culture", "Microscopy"),
                displayList.stream().map(IdValuePair::getValue).toList());
    }

    /**
     * OGC-1614: a test with no linked method offers every active method, A to Z.
     */
    @Test
    public void getMethodChoicesForTest_shouldOfferEveryActiveMethodByNameWhenNoneIsLinked() {
        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id = 200");

        List<IdValuePair> choices = testMethodService.getMethodChoicesForTest("999");

        List<String> names = choices.stream().map(IdValuePair::getValue).toList();
        assertEquals(names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList(), names);
        assertEquals(false, choices.stream().anyMatch(pair -> "200".equals(pair.getId())));
        assertEquals(true, names.contains("Microscopy"));
    }

    /**
     * OGC-1614: a test whose only linked method was deactivated offers every active
     * method and names no default.
     */
    @Test
    public void aTestWhoseLinkedMethodsAreAllInactiveFallsBackWithNoDefault() {
        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id = 200");

        assertEquals(null, testMethodService.getMethodDisplayListForTest("20"));
        assertEquals(null, testMethodService.getDefaultMethodId("20"));
        assertEquals(true, testMethodService.getMethodChoicesForTest("20").stream()
                .anyMatch(pair -> "Microscopy".equals(pair.getValue())));
    }

    /**
     * OGC-1614: a default method that was deactivated is not offered as the
     * default.
     */
    @Test
    public void getDefaultMethodId_shouldNotNameAnInactiveMethod() {
        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id = 100");

        assertEquals(null, testMethodService.getDefaultMethodId("10"));
    }

    @Test
    public void getLinkedMethodDtos_shouldReturnDtoListWithDetails() {
        List<TestMethodDto> dtos = testMethodService.getLinkedMethodDtos("10");

        assertEquals(2, dtos.size());

        assertEquals("1000", dtos.get(0).id);
        assertEquals("100", dtos.get(0).methodId);
        assertEquals("Microscopy", dtos.get(0).methodName);
        assertEquals("MIC", dtos.get(0).methodCode);
        assertEquals(true, dtos.get(0).isDefault);
        assertEquals("2025-01-01", dtos.get(0).effectiveDate);

        assertEquals("1001", dtos.get(1).id);
        assertEquals("200", dtos.get(1).methodId);
        assertEquals("PCR", dtos.get(1).methodName);
        assertEquals("PCR", dtos.get(1).methodCode);
        assertEquals(false, dtos.get(1).isDefault);
        assertEquals("2025-01-15", dtos.get(1).effectiveDate);
    }

    @Test
    public void linkMethodDto_shouldReturnDtoForLinkedMethod() {
        TestMethod tm = new TestMethod();
        tm.setTestId("20");
        tm.setMethodId("100");
        tm.setIsDefaultMethod(false);
        tm.setEffectiveDate(Date.valueOf("2025-02-15"));
        tm.setIsActive("Y");
        tm.setSysUserId("1");

        TestMethodDto dto = testMethodService.linkMethodDto(tm);

        assertEquals("100", dto.methodId);
        assertEquals("Microscopy", dto.methodName);
        assertEquals("MIC", dto.methodCode);
        assertEquals(false, dto.isDefault);
        assertEquals("2025-02-15", dto.effectiveDate);

        TestMethod persisted = testMethodService.findLinkById(dto.id);
        assertEquals("20", persisted.getTestId());
        assertEquals("100", persisted.getMethodId());
        assertEquals(false, persisted.getIsDefaultMethod());
    }

    @Test
    public void updateLinkDto_shouldReturnDtoForUpdatedLink() {
        TestMethod link = testMethodService.findLinkById("1001");
        link.setEffectiveDate(Date.valueOf("2025-05-01"));

        TestMethodDto dto = testMethodService.updateLinkDto(link);

        assertEquals("1001", dto.id);
        assertEquals("200", dto.methodId);
        assertEquals("PCR", dto.methodName);
        assertEquals("PCR", dto.methodCode);
        assertEquals("2025-05-01", dto.effectiveDate);

        TestMethod reloaded = testMethodService.findLinkById("1001");
        assertEquals("2025-05-01", reloaded.getEffectiveDate().toString());
    }

    @Test
    public void createAndLinkMethod_shouldCreateMethodLocalizationAndLinkToTest() {
        InlineCreateData data = new InlineCreateData();
        data.nameEnglish = "ELISA Assay";
        data.nameFrench = "Dosage ELISA";
        data.code = "elisa";
        data.isDefault = false;
        data.effectiveDate = Date.valueOf("2025-04-01");
        data.sysUserId = "1";

        TestMethodDto dto = testMethodService.createAndLinkMethod("10", data);

        assertEquals("ELISA Assay", dto.methodName);
        assertEquals("ELISA", dto.methodCode);
        assertEquals(false, dto.isDefault);
        assertEquals("2025-04-01", dto.effectiveDate);

        // Verify Method entity created in database
        Method createdMethod = methodService.findById(dto.methodId);
        assertEquals("ELISA Assay", createdMethod.getMethodName());
        assertEquals("ELISA", createdMethod.getCode());
        assertEquals("Y", createdMethod.getIsActive());

        // Verify active methods for test 10 increased to 3
        List<TestMethod> activeLinks = testMethodService.getActiveTestMethodsByTestId("10");
        assertEquals(3, activeLinks.size());
    }

    /**
     * A method added on Manage Methods starts inactive and becomes active once a
     * test uses it; linking it to a test is that moment.
     */
    @Test
    public void linkMethod_activatesAnInactiveMethod() {
        deactivate("300");

        TestMethod link = new TestMethod();
        link.setTestId("20");
        link.setMethodId("300");
        link.setIsDefaultMethod(false);
        link.setEffectiveDate(Date.valueOf("2025-03-01"));
        link.setIsActive("Y");
        link.setSysUserId("1");
        testMethodService.linkMethod(link);

        assertEquals("Y", methodService.get("300").getIsActive());
    }

    @Test
    public void copyMethodsFromTest_activatesAnInactiveMethodItCopies() {
        deactivate("100");

        testMethodService.copyMethodsFromTest("10", "20", "1");

        assertEquals("Y", methodService.get("100").getIsActive());
    }

    private void deactivate(String methodId) {
        new JdbcTemplate(dataSource).update(
                "UPDATE clinlims.method SET is_active = 'N', lastupdated = NOW() WHERE id = CAST(? AS numeric)",
                methodId);
        assertEquals("N", methodService.get(methodId).getIsActive());
    }

    @Test
    public void copyMethodsFromTest_shouldCopyNonDuplicateActiveMethodsFromSourceToTarget() {
        // Test 10 has active methods 100 and 200.
        // Test 20 already has method 200.
        // Copying from 10 to 20 should copy only method 100.

        testMethodService.copyMethodsFromTest("10", "20", "1");

        List<TestMethod> targetLinks = testMethodService.getActiveTestMethodsByTestId("20");
        assertEquals(2, targetLinks.size());

        TestMethod existingLink = targetLinks.stream().filter(l -> "200".equals(l.getMethodId())).findFirst()
                .orElseThrow(() -> new AssertionError("Expected link for method 200 not found"));
        TestMethod copiedLink = targetLinks.stream().filter(l -> "100".equals(l.getMethodId())).findFirst()
                .orElseThrow(() -> new AssertionError("Expected copied link for method 100 not found"));

        assertEquals("20", existingLink.getTestId());
        assertEquals("200", existingLink.getMethodId());
        assertEquals(true, existingLink.getIsDefaultMethod());

        assertEquals("20", copiedLink.getTestId());
        assertEquals("100", copiedLink.getMethodId());
        assertEquals(false, copiedLink.getIsDefaultMethod());
        assertEquals("Y", copiedLink.getIsActive());
    }

    /** #3481: a test with linked methods still offers the manual method, once. */
    @Test
    public void aTestWithLinkedMethodsStillOffersManual() {
        insertManual();
        assertEquals(java.util.List.of("MANUAL", "PCR"), choiceNames("20"));

        TestMethod link = new TestMethod();
        link.setTestId("20");
        link.setMethodId("400");
        link.setEffectiveDate(Date.valueOf("2025-03-01"));
        link.setSysUserId("1");
        testMethodService.linkMethod(link);
        assertEquals(java.util.List.of("MANUAL", "PCR"), choiceNames("20"));

        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id = 400");
        assertEquals(java.util.List.of("PCR"), choiceNames("20"));
    }

    /** #3481: links change through bulk updates; each change is still audited. */
    @Test
    public void linkChangesAreAudited() {
        int linkBefore = historyCount("1001");
        int oldDefaultBefore = historyCount("1000");

        TestMethod link = testMethodService.findLinkById("1001");
        link.setIsDefaultMethod(true);
        link.setSysUserId("1");
        testMethodService.updateLink(link);
        testMethodService.removeLink("1001", "1");

        // The fixture's ids are numeric, so history keeps them in reference_id.
        assertEquals("the new default, then its removal", 2, historyCount("1001") - linkBefore);
        assertEquals("the default it replaced", 1, historyCount("1000") - oldDefaultBefore);
    }

    private int historyCount(String linkId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.history h JOIN clinlims.reference_tables r ON r.id = h.reference_table"
                        + " WHERE r.name = 'TEST_METHOD' AND h.activity = 'U' AND h.reference_id = CAST(? AS numeric)",
                Integer.class, linkId);
    }

    private List<String> choiceNames(String testId) {
        return testMethodService.getMethodChoicesForTest(testId).stream().map(IdValuePair::getValue).toList();
    }

    private void insertManual() {
        jdbcTemplate.update("INSERT INTO clinlims.method (id, name, description, code, source, is_active, lastupdated)"
                + " VALUES (400, 'MANUAL', 'Manual', 'MANUAL', 'MANUAL', 'Y', now())");
    }
}
