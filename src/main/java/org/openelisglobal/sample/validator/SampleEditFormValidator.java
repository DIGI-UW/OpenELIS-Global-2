package org.openelisglobal.sample.validator;

import java.util.Iterator;
import org.apache.commons.validator.GenericValidator;
import org.dom4j.Document;
import org.dom4j.DocumentException;
import org.dom4j.DocumentHelper;
import org.dom4j.Element;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator.ValidationResults;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.validator.CustomDateValidator.DateRelation;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.sample.form.SampleEditForm;
import org.openelisglobal.sample.util.AccessionNumberUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

@Component
public class SampleEditFormValidator implements Validator {

    @Autowired
    private SampleOrderPartiesValidator orderPartiesValidator;

    @Autowired
    private SampleItemMeasureValidator sampleItemMeasureValidator;

    @Override
    public boolean supports(Class<?> clazz) {
        return SampleEditForm.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        SampleEditForm form = (SampleEditForm) target;

        orderPartiesValidator.validate(form.getSampleOrderItems(), errors);

        // maxAccessionNumber is <accession>-<sample item number>. Split at the last
        // dash: the accession may contain one itself (YEARNUM_DASH_SEVEN: 26-0000001).
        String maxAccessionNumber = form.getMaxAccessionNumber();
        int lastDash = maxAccessionNumber == null ? -1 : maxAccessionNumber.lastIndexOf('-');
        if (lastDash <= 0 || !ValidationResults.SUCCESS
                .equals(AccessionNumberUtil.correctFormat(maxAccessionNumber.substring(0, lastDash), false))) {
            errors.rejectValue("maxAccessionNumber", "error.field.accession.format");
        } else if (!GenericValidator.isInt(maxAccessionNumber.substring(lastDash + 1))) {
            errors.rejectValue("maxAccessionNumber", "error.field.accession.format");
        }

        validateSampleXML(form.getSampleXML(), errors);

        ValidationHelper.validateOptionField(form.getIdSeparator(), "idSeperator", errors,
                new String[] { ConfigurationProperties.getInstance().getPropertyValue("default.idSeparator") });

        ValidationHelper.validateOptionField(form.getAccessionFormat(), "accessionFormat", errors,
                new String[] { ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat) });

        int changeableLength = AccessionNumberUtil.getChangeableLength();
        ValidationHelper.validateFieldMinMax(form.getEditableAccession(), "editableAccession", errors, changeableLength,
                changeableLength);

        int invariantLength = AccessionNumberUtil.getInvarientLength();
        ValidationHelper.validateFieldMinMax(form.getNonEditableAccession(), "nonEditableAccession", errors,
                invariantLength, invariantLength);

        ValidationHelper.validateFieldMinMax(form.getMaxAccessionLength(), "maxAccessionLength", errors,
                changeableLength + invariantLength, changeableLength + invariantLength);
    }

    @SuppressWarnings("unchecked")
    private void validateSampleXML(String sampleXML, Errors errors) {
        try {
            Document sampleDom = DocumentHelper.parseText(sampleXML);
            int known = errors.getErrorCount();
            for (Iterator<Element> iter = sampleDom.getRootElement().elementIterator("sample"); iter.hasNext();) {
                Element sampleItem = iter.next();
                validateSampleItem(sampleItem, errors);
                if (errors.getErrorCount() > known) {
                    return;
                }
            }
        } catch (DocumentException e) {
            errors.reject("batchentry.error.sampleXML.invalid");
        }
    }

    /**
     * Checks one sample element against the errors it adds itself: the form's other
     * checks run first and bind errors of their own (Modify Order saves in spite of
     * those), which made every sample check here stop before it ran.
     */
    private void validateSampleItem(Element sampleItem, Errors errors) {
        int known = errors.getErrorCount();
        // validate test ids
        String[] testIDs = trimmed(sampleItem.attributeValue("tests")).split(",");
        for (int j = 0; j < testIDs.length; ++j) {
            ValidationHelper.validateIdField(testIDs[j], "sampleXML", "sampleXML tests", errors, false);
            if (errors.getErrorCount() > known) {
                return;
            }
        } // validate panel ids
        String[] panelIDs = trimmed(sampleItem.attributeValue("panels")).split(",");
        for (int j = 0; j < panelIDs.length; ++j) {
            ValidationHelper.validateIdField(panelIDs[j], "sampleXML", "sampleXML panels", errors, false);
            if (errors.getErrorCount() > known) {
                return;
            }
        }
        // validate date not required
        String collectionDate = trimmed(sampleItem.attributeValue("date"));
        ValidationHelper.validateDateField(collectionDate, "sampleXML", "sampleXML date", errors, DateRelation.ANY,
                false);
        if (errors.getErrorCount() > known) {
            return;
        }

        // validate time
        String collectionTime = trimmed(sampleItem.attributeValue("time"));
        ValidationHelper.validateTimeField(collectionTime, "sampleXML", "sampleXML time", errors, false);
        if (errors.getErrorCount() > known) {
            return;
        }

        sampleItemMeasureValidator.validate(sampleItem, errors);
        if (errors.getErrorCount() > known) {
            return;
        }

        // validate sample id
        String sampleId = sampleItem.attributeValue("sampleID");
        ValidationHelper.validateIdField(sampleId, "sampleXML", "sampleXML sampleID", errors, true);
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
