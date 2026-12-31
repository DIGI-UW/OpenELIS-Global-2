package org.openelisglobal.method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.method.service.MethodCatalogService;
import org.openelisglobal.method.service.MethodReadOnlyException;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.springframework.beans.factory.annotation.Autowired;

/** #3481: the one method each analyzer model has. */
public class AnalyzerModelMethodTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MethodCatalogService catalog;

    @Autowired
    private MethodService methodService;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/test_method.xml");
    }

    private Method methodOf(String model) {
        return catalog.findOrCreateForModel(model, TEST_SYS_USER_ID);
    }

    private String ownMethod(String english, String french, String code, boolean active) {
        return catalog.createUserMethod(english, french, code, active, TEST_SYS_USER_ID).getId();
    }

    @Test
    public void aNewModelGetsOneReadOnlyMethodHoweverItIsWritten() {
        Method made = methodService.get(methodOf(" GeneXpert ").getId());

        assertEquals("PLUGIN", made.getSource());
        assertEquals("genexpert", made.getPluginId());
        assertEquals("GeneXpert", made.getMethodName());
        assertEquals("GeneXpert", made.getLocalizedValue());
        assertEquals("GENEXPERT", made.getCode());
        assertEquals("Y", made.getIsActive());
        assertEquals("a second analyzer of the model uses it too", made.getId(), methodOf("GENEXPERT").getId());
        assertThrows(MethodReadOnlyException.class,
                () -> catalog.updateUserMethod(made.getId(), "Mine", null, null, TEST_SYS_USER_ID));
        assertThrows(MethodReadOnlyException.class,
                () -> methodService.deleteUserMethod(made.getId(), TEST_SYS_USER_ID));
    }

    @Test
    public void theShippedModelsGetTheirAgreedCodes() {
        assertEquals("FLUOROCYCLER-XT", methodOf("FluoroCycler XT").getCode());
        assertEquals("RADIONE-KM010", methodOf("RADIONE KM010").getCode());
        assertEquals("BC-5380", methodOf("BC-5380").getCode());
        assertEquals("QS5-QS7", methodOf("QS5/QS7").getCode());
    }

    @Test
    public void aLongModelIsCutAndAnotherWithTheSameStartGetsANumber() {
        Method first = methodOf("XN-330/XN-350/XN-430/XN-450/XN-530/XN-550 rack");
        Method second = methodOf("XN-330/XN-350/XN-430/XN-450/XN-530/XN-550 tube");

        assertEquals("XN-330/XN-350/XN-430", first.getMethodName());
        assertEquals("XN-330-XN-350-XN", first.getCode());
        assertEquals("XN-330/XN-350/XN-4 2", second.getMethodName());
        assertEquals("XN-330-XN-350-2", second.getCode());
        assertEquals("XN-330/XN-350/XN-430/XN-450/XN-530/XN-550 tube", second.getDescription());
    }

    @Test
    public void aTakenCodeGetsANumberAndAModelWithoutLatinLettersStillGetsACode() {
        ownMethod("Other name", null, "BC-5380", true);

        assertEquals("BC-5380-2", methodOf("BC-5380").getCode());
        assertEquals("METHOD", methodOf("分析仪").getCode());
        assertEquals("a letter loses its accent", "CINETIQUE", methodOf("Cinétique").getCode());
    }

    @Test
    public void aLabsOwnMethodWithTheModelsNameIsUsedAndStaysTheLabs() {
        String own = ownMethod("genexpert", null, "GX", true);

        Method used = methodService.get(methodOf("GeneXpert").getId());

        assertEquals(own, used.getId());
        assertEquals("USER", used.getSource());
        assertEquals("GX", used.getCode());
        catalog.updateUserMethod(own, "Cepheid", "Cepheid", null, TEST_SYS_USER_ID);
        assertEquals("a rename does not split the model's results and ranges", own, methodOf("GeneXpert").getId());
        assertEquals("1",
                jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.history h"
                        + " JOIN clinlims.reference_tables t ON t.id = h.reference_table WHERE t.name ILIKE 'METHOD'"
                        + " AND h.reference_id = CAST(? AS numeric) AND h.activity = 'U'"
                        + " AND convert_from(h.changes, 'UTF8') ILIKE '%pluginId%'", String.class, own));
    }

    @Test
    public void aLabsOwnMethodIsFoundByAnyNameItShows() {
        String renamed = ownMethod("First name", null, "ONE", true);
        catalog.updateUserMethod(renamed, "GeneXpert", "Autre", null, TEST_SYS_USER_ID);
        String french = ownMethod("Reader", "BC-5380", "TWO", true);

        assertEquals(renamed, methodOf("GeneXpert").getId());
        assertEquals(french, methodOf("BC-5380").getId());
    }

    @Test
    public void aLabsOwnMethodThatIsOffStaysOff() {
        String own = ownMethod("GeneXpert", null, "GX", false);

        assertEquals(own, methodOf("GeneXpert").getId());
        assertEquals("N", methodService.get(own).getIsActive());
    }

    @Test
    public void theManualMethodIsNeverAnAnalyzers() {
        jdbcTemplate.update("UPDATE clinlims.method SET source = 'MANUAL', name = 'Manual' WHERE id = 300");

        Method made = methodOf("Manual");

        assertEquals("PLUGIN", made.getSource());
        assertEquals("Manual 2", made.getMethodName());
        assertNull(methodService.get("300").getPluginId());
    }

    @Test
    public void onlyAModelsMethodIsSwitchedWithItsLinks() {
        String made = methodOf("GeneXpert").getId();

        methodService.setPluginMethodActive(made, false, TEST_SYS_USER_ID);

        assertEquals("N", methodService.get(made).getIsActive());
        assertThrows(IllegalArgumentException.class,
                () -> methodService.setPluginMethodActive("100", false, TEST_SYS_USER_ID));
        assertThrows(IllegalArgumentException.class, () -> methodOf(" "));
    }
}
