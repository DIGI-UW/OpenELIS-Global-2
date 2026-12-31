package org.openelisglobal.unitofmeasure.service;

import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.Hibernate;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.LocaleChangeListener;
import org.openelisglobal.internationalization.GlobalLocaleResolver;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.unitofmeasure.dao.UnitOfMeasureDAO;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.openelisglobal.unitofmeasure.valueholder.UomTypeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.LocaleResolver;

@Service
@DependsOn({ "springContext" })
public class UnitOfMeasureServiceImpl extends AuditableBaseObjectServiceImpl<UnitOfMeasure, String>
        implements UnitOfMeasureService, LocaleChangeListener {

    private Map<String, String> unitOfMeasureIdToNameMap = null;

    @Autowired
    protected UnitOfMeasureDAO unitOfMeasureDAO;
    @Autowired
    private org.openelisglobal.unitofmeasure.dao.UomTypeMapDAO uomTypeMapDAO;
    @Autowired
    private LocaleResolver localeResolver;

    @PostConstruct
    private void initilaize() {
        if (localeResolver instanceof GlobalLocaleResolver) {
            ((GlobalLocaleResolver) localeResolver).addLocalChangeListener(this);
        }
    }

    @PostConstruct
    private void initializeGlobalVariables() {
        createTestIdToNameMap();
    }

    UnitOfMeasureServiceImpl() {
        super(UnitOfMeasure.class);
    }

    @Override
    protected UnitOfMeasureDAO getBaseObjectDAO() {
        return unitOfMeasureDAO;
    }

    @Override
    public void localeChanged(String locale) {
        testNamesChanged();
    }

    @Override
    public void refreshNames() {
        testNamesChanged();
    }

    public void testNamesChanged() {
        createTestIdToNameMap();
    }

    public synchronized String getUserLocalizedUnitOfMeasureName(String unitOfMeasureId) {
        String name = unitOfMeasureIdToNameMap.get(unitOfMeasureId);
        return name == null ? "" : name;
    }

    private synchronized void createTestIdToNameMap() {
        unitOfMeasureIdToNameMap = new HashMap<>();

        List<UnitOfMeasure> unitOfMeasures = unitOfMeasureDAO.getAll();

        for (UnitOfMeasure unitOfMeasure : unitOfMeasures) {
            unitOfMeasureIdToNameMap.put(unitOfMeasure.getId(),
                    buildUnitOfMeasureName(unitOfMeasure).replace("\n", " "));
        }
    }

    private String buildUnitOfMeasureName(UnitOfMeasure unitOfMeasure) {
        if (unitOfMeasure == null || unitOfMeasure.getUnitOfMeasureName() == null) {
            return "";
        }
        return unitOfMeasure.getUnitOfMeasureName();
    }

    @Override
    @Transactional(readOnly = true)
    public UnitOfMeasure getUnitOfMeasureById(String uomId) {
        return getBaseObjectDAO().getUnitOfMeasureById(uomId);
    }

    @Override
    @Transactional(readOnly = true)
    public UnitOfMeasure getUnitOfMeasureByName(UnitOfMeasure unitOfMeasure) {
        return getMatch("unitOfMeasureName", unitOfMeasure.getUnitOfMeasureName()).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UnitOfMeasure> getUnitOfMeasuresByType(String uomType) {
        return uomTypeMapDAO.getUnitOfMeasuresByType(uomType);
    }

    @Override
    @Transactional
    public void addType(String uomId, String uomType) {
        if (uomTypeMapDAO.getTypesForUom(uomId).contains(uomType)) {
            return;
        }
        UomTypeMap mapping = new UomTypeMap();
        mapping.setUnitOfMeasure(getUnitOfMeasureById(uomId));
        mapping.setUomType(uomType);
        uomTypeMapDAO.insert(mapping);
    }

    @Override
    public String insert(UnitOfMeasure unitOfMeasure) {
        if (getBaseObjectDAO().duplicateUnitOfMeasureExists(unitOfMeasure)) {
            throw new LIMSDuplicateRecordException(
                    "Duplicate record exists for " + unitOfMeasure.getUnitOfMeasureName());
        }
        String id = super.insert(unitOfMeasure);
        refreshNames();
        return id;
    }

    @Override
    public UnitOfMeasure save(UnitOfMeasure unitOfMeasure) {
        if (getBaseObjectDAO().duplicateUnitOfMeasureExists(unitOfMeasure)) {
            throw new LIMSDuplicateRecordException(
                    "Duplicate record exists for " + unitOfMeasure.getUnitOfMeasureName());
        }
        UnitOfMeasure saved = super.save(unitOfMeasure);
        refreshNames();
        return saved;
    }

    @Override
    public UnitOfMeasure update(UnitOfMeasure unitOfMeasure) {
        if (getBaseObjectDAO().duplicateUnitOfMeasureExists(unitOfMeasure)) {
            throw new LIMSDuplicateRecordException(
                    "Duplicate record exists for " + unitOfMeasure.getUnitOfMeasureName());
        }
        UnitOfMeasure updated = super.update(unitOfMeasure);
        refreshNames();
        return updated;
    }

    @Override
    public Localization getLocalizationForUnitOfMeasure(String id) {
        UnitOfMeasure unitOfMeasure = getUnitOfMeasureById(id);
        Localization localization = unitOfMeasure != null ? unitOfMeasure.getLocalization() : null;
        Hibernate.initialize(localization);
        return localization;
    }
}
