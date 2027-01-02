package org.openelisglobal.microbiology.service;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.microbiology.daoimpl.MicroCulturePurposeEntryDAOImpl;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurposeEntry;

public class SeededCulturePurposeDAO extends MicroCulturePurposeEntryDAOImpl {
    private static final List<MicroCulturePurposeEntry> SEEDED = List.of(purpose("DIAGNOSTIC", false, "INCLUDE", 10),
            purpose("SCREENING", false, "SCREENING", 20), purpose("TREATMENT_FOLLOW_UP", false, "INCLUDE", 30),
            purpose("SURVEY_OR_STUDY", false, "SURVEY", 40), purpose("EQA_PROFICIENCY", false, "EXCLUDE", 50),
            purpose("CONFIRMATORY_TESTING", false, "INCLUDE_TAGGED", 60),
            purpose("ROUTINE_MONITORING", true, "INCLUDE", 10), purpose("POST_CLEANING_CHECK", true, "INCLUDE", 20),
            purpose("OUTBREAK_INVESTIGATION", true, "INCLUDE", 30), purpose("COMPLAINT", true, "INCLUDE", 40));

    public static MicroCulturePurposeService service() {
        return new MicroCulturePurposeService(new SeededCulturePurposeDAO());
    }

    @Override
    public List<MicroCulturePurposeEntry> getActive(boolean environmental) {
        return SEEDED.stream().filter(p -> p.isEnvironmental() == environmental).toList();
    }

    @Override
    public Optional<MicroCulturePurposeEntry> getByCode(String code) {
        return SEEDED.stream().filter(p -> p.getCode().equals(code)).findFirst();
    }

    @Override
    public List<MicroCulturePurposeEntry> getAll() {
        return SEEDED;
    }

    private static MicroCulturePurposeEntry purpose(String code, boolean environmental, String use, int order) {
        var purpose = new MicroCulturePurposeEntry();
        purpose.setCode(code);
        purpose.setDisplayName(code);
        purpose.setEnvironmental(environmental);
        purpose.setSurveillanceUse(use);
        purpose.setSortOrder(order);
        return purpose;
    }
}
