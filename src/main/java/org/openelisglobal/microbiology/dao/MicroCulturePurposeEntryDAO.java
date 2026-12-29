package org.openelisglobal.microbiology.dao;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurposeEntry;

public interface MicroCulturePurposeEntryDAO extends BaseDAO<MicroCulturePurposeEntry, String> {
    List<MicroCulturePurposeEntry> getActive(boolean environmental);

    Optional<MicroCulturePurposeEntry> getByCode(String code);

    long countCases(String code);
}
