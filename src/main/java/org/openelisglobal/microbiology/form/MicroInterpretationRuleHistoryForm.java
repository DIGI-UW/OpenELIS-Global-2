package org.openelisglobal.microbiology.form;

import java.sql.Timestamp;

public record MicroInterpretationRuleHistoryForm(int version, Timestamp changedAt, String changedBy, String beforeValue,
        String afterValue) {
}
