package org.openelisglobal.microbiology.form;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public class MicroAstReadingForm {

    public String id;
    public String astRunId;
    public String antibioticId;
    public String measurementType;
    /** @deprecated Use {@link #measurementType}. */
    @Deprecated
    public String method;
    public BigDecimal rawValue;
    public String rawText;
    public String interpretation;
    public String breakpointRuleId;
    public String breakpointSiteOfInfection;
    public String source;
    public String matchedBy;
    public String units;
    public String instrumentInterpretation;
    public String analyzerResultReference;
    public String overrideInterpretation;
    public String overrideReason;
    public String overrideRuleId;
    public Integer overrideRuleVersion;
    public Timestamp createdAt;
    public String createdBy;
    public Timestamp enteredInErrorAt;
    public String enteredInErrorBy;
    public String enteredInErrorByDisplay;
    public String enteredInErrorReason;
    public String historyStatus;
    public List<MicroAstOverrideEventForm> overrideHistory = new ArrayList<>();
}
