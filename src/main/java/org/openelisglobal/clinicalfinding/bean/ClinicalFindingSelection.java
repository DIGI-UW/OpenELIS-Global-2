package org.openelisglobal.clinicalfinding.bean;

import java.io.Serializable;

/**
 * OGC-1686: a clinical finding on an order as the order form holds it: the list
 * entry it was picked from, when there is one, and the code, code system and
 * display text it carries. A finding an incoming order sent that the list does
 * not hold has no list entry.
 */
public class ClinicalFindingSelection implements Serializable {

    private static final long serialVersionUID = 1L;

    private String dictionaryId;
    private String code;
    private String system;
    private String display;

    public ClinicalFindingSelection() {
    }

    public ClinicalFindingSelection(String dictionaryId, String code, String system, String display) {
        this.dictionaryId = dictionaryId;
        this.code = code;
        this.system = system;
        this.display = display;
    }

    public String getDictionaryId() {
        return dictionaryId;
    }

    public void setDictionaryId(String dictionaryId) {
        this.dictionaryId = dictionaryId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getSystem() {
        return system;
    }

    public void setSystem(String system) {
        this.system = system;
    }

    public String getDisplay() {
        return display;
    }

    public void setDisplay(String display) {
        this.display = display;
    }
}
