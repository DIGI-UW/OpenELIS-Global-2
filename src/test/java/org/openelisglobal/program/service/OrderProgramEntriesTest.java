package org.openelisglobal.program.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.program.valueholder.ProgramSample;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The Order Programs dashboard lists each order's program entry once. Referring
 * a pathology case to immunohistochemistry makes an IHC case on the same order,
 * program and questionnaire; that case is the pathology case's follow-up, read
 * on the Immunohistochemistry dashboard, and is not a second entry of the
 * order. An order entered under the Immunohistochemistry program is listed. The
 * deactivate confirmation in Programs admin counts each order under a program
 * once, for the same reason.
 */
public class OrderProgramEntriesTest extends BaseWebContextSensitiveTest {

    private static final int PATHOLOGY_CASE = 9801;
    private static final int REFERRAL_IHC_CASE = 9802;
    private static final int ORDERED_IHC_CASE = 9803;
    private static final int ROUTINE_ENTRY = 9804;

    @Autowired
    private ProgramSampleService programSampleService;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/order-program-entries.xml");
    }

    @Test
    public void theWholeList_leavesOutTheIhcCaseAReferralMade() {
        List<Integer> listed = ids(programSampleService.getOrderProgramEntries(null));

        assertTrue("the referred pathology case is listed", listed.contains(PATHOLOGY_CASE));
        assertFalse("the IHC case its referral made is not a second entry", listed.contains(REFERRAL_IHC_CASE));
        assertTrue("an order entered under Immunohistochemistry is listed", listed.contains(ORDERED_IHC_CASE));
        assertTrue("an entry with no bench is listed", listed.contains(ROUTINE_ENTRY));
    }

    @Test
    public void anEmptyFilter_isTheWholeList() {
        List<Integer> listed = ids(programSampleService.getOrderProgramEntries(""));

        assertTrue(listed.contains(PATHOLOGY_CASE));
        assertFalse(listed.contains(REFERRAL_IHC_CASE));
        assertTrue(listed.contains(ORDERED_IHC_CASE));
    }

    @Test
    public void searchingTheReferredOrdersLabNumber_listsItOnce() {
        assertEquals(List.of(PATHOLOGY_CASE), ids(programSampleService.getOrderProgramEntries("OPE26000001")));
    }

    @Test
    public void searchingTheProgramName_listsTheReferredOrderOnce() {
        assertEquals(List.of(PATHOLOGY_CASE),
                ids(programSampleService.getOrderProgramEntries("entries histopathology")));
    }

    @Test
    public void searchingAnOrderEnteredUnderImmunohistochemistry_listsIt() {
        assertEquals(List.of(ORDERED_IHC_CASE), ids(programSampleService.getOrderProgramEntries("OPE26000002")));
    }

    @Test
    public void theDeactivateCount_countsTheReferredOrderOnce() {
        assertEquals(1L, programSampleService.countByProgramId("901"));
    }

    @Test
    public void theDeactivateCount_countsEachOrderUnderAProgram() {
        assertEquals(2L, programSampleService.countByProgramId("902"));
    }

    private static List<Integer> ids(List<ProgramSample> entries) {
        return entries.stream().map(ProgramSample::getId).toList();
    }
}
