package org.openelisglobal.test.validator;

import org.apache.commons.lang3.ObjectUtils;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.ParseException;
import org.openelisglobal.common.JSONUtils;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.test.form.BatchTestReassignmentForm;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

@Component
public class BatchTestReassignmentFormValidator implements Validator {

    private static final String[] ARRAY_FIELDS = { "replace", "changeNotStarted", "noChangeNotStarted",
            "changeTechReject", "noChangeTechReject", "changeBioReject", "noChangeBioReject", "changeNotValidated",
            "noChangeNotValidated" };

    @Override
    public boolean supports(Class<?> clazz) {
        return BatchTestReassignmentForm.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        BatchTestReassignmentForm form = (BatchTestReassignmentForm) target;

        try {
            JSONObject batchTest = JSONUtils.getAsObject(form.getJsonWad());
            if (batchTest != null && !JSONUtils.isEmpty(batchTest)) {
                for (String field : ARRAY_FIELDS) {
                    JSONArray values = JSONUtils.getAsArray(batchTest.get(field));
                    if (ObjectUtils.isNotEmpty(values)) {
                        for (int i = 0; i < values.size(); ++i) {
                            ValidationHelper.validateIdField(StringUtil.nullSafeToString(values.get(i)), "JsonWad",
                                    field + "[" + i + "]", errors, true);
                        }
                    }
                }
            }
        } catch (ParseException | ClassCastException e) {
            errors.rejectValue("jsonWad", "error.field.json.format.invalid");
        }
    }
}