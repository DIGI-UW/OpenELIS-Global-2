package org.openelisglobal.sample.validator;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.dom4j.DocumentHelper;
import org.dom4j.Element;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.form.SampleEditForm;
import org.openelisglobal.sample.form.SamplePatientEntryForm;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;

/**
 * A sample's quantity and unit are checked before the save stores them: "mL"
 * sent as the unit (Prepare Samples' "Create new sample" did) and a quantity
 * that is no number failed with a bare HTTP 500, and a unit id naming no unit
 * was dropped without a word (OGC-1745).
 */
public class SampleItemMeasureValidatorTest {

    private SampleItemMeasureValidator measures;
    private UnitOfMeasureService unitOfMeasureService;

    @Before
    public void setUp() {
        unitOfMeasureService = mock(UnitOfMeasureService.class);
        when(unitOfMeasureService.getUnitOfMeasureById("3")).thenReturn(new UnitOfMeasure());
        measures = new SampleItemMeasureValidator();
        ReflectionTestUtils.setField(measures, "unitOfMeasureService", unitOfMeasureService);
    }

    private static Element sample(String quantity, String unit) throws Exception {
        return DocumentHelper.parseText("<samples><sample sampleID='1' tests='' panels='' date='' time='' quantity='"
                + quantity + "' uom='" + unit + "'/></samples>").getRootElement().element("sample");
    }

    private BeanPropertyBindingResult check(String quantity, String unit) throws Exception {
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new SamplePatientEntryForm(), "form");
        measures.validate(sample(quantity, unit), errors);
        return errors;
    }

    @Test
    public void noQuantityAndNoUnitPass() throws Exception {
        assertFalse(check("", "").hasErrors());
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new SamplePatientEntryForm(), "form");
        measures.validate(DocumentHelper.parseText("<samples><sample sampleID='1'/></samples>").getRootElement()
                .element("sample"), errors);
        assertFalse(errors.hasErrors());
    }

    @Test
    public void aNumberAndAKnownUnitPass() throws Exception {
        for (String quantity : new String[] { "2", "2.5", ".5", " 3 " }) {
            assertFalse(quantity, check(quantity, "3").hasErrors());
        }
    }

    @Test
    public void aUnitNameIsRefusedNamingItWithoutALookup() throws Exception {
        FieldError error = check("", "mL").getFieldError("sampleXML");

        assertNotNull(error);
        assertEquals("error.sample.unit.invalid", error.getCode());
        assertArrayEquals(new Object[] { "mL" }, error.getArguments());
        verify(unitOfMeasureService, never()).getUnitOfMeasureById(anyString());
    }

    @Test
    public void aUnitIdNamingNoUnitIsRefused() throws Exception {
        FieldError error = check("", "999").getFieldError("sampleXML");

        assertNotNull(error);
        assertEquals("error.sample.unit.invalid", error.getCode());
    }

    @Test
    public void aQuantityThatIsNoNumberIsRefusedNamingIt() throws Exception {
        for (String quantity : new String[] { "abc", "1,5", "-1", "NaN", "1e3" }) {
            FieldError error = check(quantity, "3").getFieldError("sampleXML");
            assertNotNull(quantity + " must be refused", error);
            assertEquals("error.sample.quantity.invalid", error.getCode());
            assertArrayEquals(new Object[] { quantity }, error.getArguments());
        }
    }

    @Test
    public void orderEntryChecksTheUnit() {
        SamplePatientEntryFormValidator validator = new SamplePatientEntryFormValidator();
        ReflectionTestUtils.setField(validator, "orderPartiesValidator", mock(SampleOrderPartiesValidator.class));
        ReflectionTestUtils.setField(validator, "sampleItemMeasureValidator", measures);
        SamplePatientEntryForm form = new SamplePatientEntryForm();
        form.setSampleOrderItems(new SampleOrderItem());
        form.setSampleXML("<?xml version='1.0' encoding='utf-8'?><samples><sample sampleID='1' tests='7' panels=''"
                + " date='' time='' quantity='' uom='mL'/></samples>");
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(form, "form");

        validator.validate(form, errors);

        FieldError error = errors.getFieldError("sampleXML");
        assertNotNull(error);
        assertEquals("error.sample.unit.invalid", error.getCode());
    }

    @Test
    public void modifyOrderChecksTheUnit() {
        SampleEditFormValidator validator = new SampleEditFormValidator();
        ReflectionTestUtils.setField(validator, "sampleItemMeasureValidator", measures);
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new SampleEditForm(), "form");

        ReflectionTestUtils.invokeMethod(validator, "validateSampleXML",
                "<?xml version='1.0' encoding='utf-8'?><samples><sample sampleID='1' tests='7' panels=''"
                        + " date='' time='' quantity='' uom='mL'/></samples>",
                errors);

        FieldError error = errors.getFieldError("sampleXML");
        assertNotNull(error);
        assertEquals("error.sample.unit.invalid", error.getCode());
    }

    /**
     * Modify Order's own checks bind errors before the samples are read (and the
     * save goes on in spite of them), which stopped every sample check here.
     */
    @Test
    public void modifyOrderChecksTheUnitWhenOtherErrorsAreAlreadyBound() {
        SampleEditFormValidator validator = new SampleEditFormValidator();
        ReflectionTestUtils.setField(validator, "sampleItemMeasureValidator", measures);
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new SampleEditForm(), "form");
        errors.rejectValue("maxAccessionNumber", "error.field.accession.format");

        ReflectionTestUtils.invokeMethod(validator, "validateSampleXML",
                "<?xml version='1.0' encoding='utf-8'?><samples><sample sampleID='1' tests='7' panels=''"
                        + " date='' time='' quantity='' uom='mL'/></samples>",
                errors);

        FieldError error = errors.getFieldError("sampleXML");
        assertNotNull("the unit must still be checked", error);
        assertEquals("error.sample.unit.invalid", error.getCode());
    }

    @Test
    public void modifyOrderReadsASampleWithoutOptionalAttributes() {
        SampleEditFormValidator validator = new SampleEditFormValidator();
        ReflectionTestUtils.setField(validator, "sampleItemMeasureValidator", measures);
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(new SampleEditForm(), "form");

        ReflectionTestUtils.invokeMethod(validator, "validateSampleXML",
                "<?xml version='1.0' encoding='utf-8'?><samples><sample sampleID='1'/></samples>", errors);

        assertFalse(errors.getAllErrors().toString(), errors.hasErrors());
    }

    @Test
    public void measureErrorsAreTheUnitAndQuantityRefusalsOnly() throws Exception {
        BeanPropertyBindingResult errors = check("abc", "");
        errors.rejectValue("sampleXML", "error.field.time.invalid");
        errors.reject("batchentry.error.sampleXML.invalid");

        assertEquals(1, SampleItemMeasureValidator.measureErrors(errors).size());
        assertEquals("error.sample.quantity.invalid",
                SampleItemMeasureValidator.measureErrors(errors).get(0).getCode());
    }
}
