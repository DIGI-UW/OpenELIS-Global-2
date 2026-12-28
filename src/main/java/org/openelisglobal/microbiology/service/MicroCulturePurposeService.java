package org.openelisglobal.microbiology.service;

import java.util.List;
import org.openelisglobal.microbiology.dao.MicroCulturePurposeEntryDAO;
import org.openelisglobal.microbiology.form.MicroCulturePurposeOptionForm;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurposeEntry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroCulturePurposeService {

    public static final String CONFIRMATORY_TESTING = "CONFIRMATORY_TESTING";

    private final MicroCulturePurposeEntryDAO purposes;

    public MicroCulturePurposeService(MicroCulturePurposeEntryDAO purposes) {
        this.purposes = purposes;
    }

    @Transactional(readOnly = true)
    public List<String> options(boolean environmental) {
        return purposes.getActive(environmental).stream().map(MicroCulturePurposeEntry::getCode).toList();
    }

    @Transactional(readOnly = true)
    public List<MicroCulturePurposeOptionForm> choices(boolean environmental, String current) {
        var active = purposes.getActive(environmental);
        var choices = new java.util.ArrayList<>(active.stream().map(MicroCulturePurposeService::option).toList());
        if (current != null && active.stream().noneMatch(p -> p.getCode().equals(current))) {
            purposes.getByCode(current).map(MicroCulturePurposeService::option).ifPresent(choices::add);
        }
        return choices;
    }

    @Transactional(readOnly = true)
    public String validate(String code, boolean environmental) {
        if (code == null || !options(environmental).contains(code))
            throw new IllegalArgumentException("MICROBIOLOGY_CASE_PURPOSE_INVALID");
        return code;
    }

    @Transactional(readOnly = true)
    public String surveillanceUse(String code) {
        return code == null ? "EXCLUDE"
                : purposes.getByCode(code).map(MicroCulturePurposeEntry::getSurveillanceUse).orElse("EXCLUDE");
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, String> surveillanceUses() {
        return purposes.getAll().stream().collect(java.util.stream.Collectors.toMap(MicroCulturePurposeEntry::getCode,
                MicroCulturePurposeEntry::getSurveillanceUse));
    }

    private static MicroCulturePurposeOptionForm option(MicroCulturePurposeEntry purpose) {
        return new MicroCulturePurposeOptionForm(purpose.getCode(), purpose.getDisplayName(), purpose.getDisplayKey());
    }
}
