package org.openelisglobal.microbiology.service;

import java.util.List;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurpose;
import org.springframework.stereotype.Service;

@Service
public class MicroCulturePurposeService {

    public List<String> options(boolean environmental) {
        return MicroCulturePurpose.options(environmental);
    }

    public String validate(String code, boolean environmental) {
        return MicroCulturePurpose.validate(code, environmental);
    }

    public String surveillanceUse(String code) {
        if (MicroCulturePurpose.options(true).contains(code))
            return "INCLUDE";
        return switch (code == null ? "" : code) {
        case "DIAGNOSTIC", "TREATMENT_FOLLOW_UP" -> "INCLUDE";
        case "SCREENING" -> "SCREENING";
        case "SURVEY_OR_STUDY" -> "SURVEY";
        default -> "EXCLUDE";
        };
    }
}
