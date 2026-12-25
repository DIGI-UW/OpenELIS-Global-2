package org.openelisglobal.reports.action.implementation.reportBeans;

import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.AGE_MONTHS;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.AGE_WEEKS;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.AGE_YEARS;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.DATE;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.DATE_TIME;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.GENDER;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.NONE;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.PROJECT;
import static org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy.SAMPLE_STATUS;

import java.sql.Date;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.services.StatusService;
import org.openelisglobal.reports.action.implementation.Report.DateRange;

/**
 * If we had a big resultSet with various columns for CSV export, we need a few
 * things defined so we can translate to a useable CSV file values. This class
 * builds the SQL for the one row per CSV output and maps everything to the
 * output including looking up resource names. This class also can print out
 * just the XML needed for the Jasper report which helps make the CSV file (see
 * the call to generateJasperXML).
 *
 * @author Paul A. Hill (pahill@uw.edu)
 * @since Jan 28, 2011
 */
public abstract class CIColumnBuilder extends CSVColumnBuilder {

    /**
     * The basic SQL SELECT to get start on finding a sample, sample_item, patient
     * and organization
     */
    protected static final String SELECT_SAMPLE_PATIENT_ORGANIZATION = "SELECT DISTINCT s.id as sample_id, s.accession_number, s.entered_date, s.received_date,"
            + " s.collection_date, s.status_id \n"
            + ", pat.national_id, pat.external_id, pat.birth_date, per.first_name, per.last_name," + " pat.gender \n"
            + ", o.short_name as organization_code, o.name AS organization_name, sp.proj_id as" + " project_id \n"
            + ", o.datim_org_code, o.datim_org_name \n" + " ";
    /**
     * The column select which puts all demographic and result columns in the result
     * set.
     */
    protected static final String SELECT_ALL_DEMOGRAPHIC_AND_RESULTS = "\n, demo.*, result.*" + "\n ";
    /**
     * the basic SQL FROM clause for the selection from basic lab tables for sample,
     * sample_item, patient & organization
     */
    protected static final String FROM_SAMPLE_PATIENT_ORGANIZATION = " FROM sample as s, patient as pat, person as per, sample_human as sh, sample_projects AS sp,"
            + " sample_organization AS so, organization AS o \n" + " ";

    protected DateRange dateRange;
    protected String projectStr;

    /** */
    public CIColumnBuilder(DateRange dateRange, String projectStr) {
        super(StatusService.AnalysisStatus.Finalized);
        this.dateRange = dateRange;
        this.projectStr = projectStr;
        defineAllObservationHistoryTypes();
        defineAllTestsAndResults();
        defineAllProjectTags();
        defineAllReportColumns();
    }

    protected abstract void defineAllReportColumns();

    @Override
    public abstract void makeSQL();

    /**
     * Useful when building the SQL String
     *
     * @param lowDatePostgres
     * @param highDatePostgres
     * @return String starting "WHERE ..." joining patient, sample, organization
     */
    protected String buildWhereSamplePatienOrgSQL(Date lowDate, Date highDate) {
        String projectFilter = "";
        if (!GenericValidator.isBlankOrNull(projectStr)) {
            if (!projectStr.trim().matches("\\d+")) {
                throw new IllegalArgumentException("Invalid project ID: must be numeric");
            }
            projectFilter = " AND sp.proj_id = " + projectStr.trim();
        }
        String WHERE_SAMPLE_PATIENT_ORG = " WHERE " + "\n pat.id = sh.patient_id " + "\n AND sh.samp_id = s.id "
                + "\n AND s.collection_date >= '" + formatDateForDatabaseSql(lowDate) + "'"
                + "\n AND s.collection_date <= '" + formatDateForDatabaseSql(highDate) + "'"
                + "\n AND s.id = sp.samp_id " + "\n AND pat.person_id = per.id " + "\n AND so.samp_id = s.id "
                + projectFilter + "\n AND o.id = so.org_id ";
        return WHERE_SAMPLE_PATIENT_ORG;
    }

    protected void appendRepeatingObservation(SQLConstant aOhTypeName, int maxCols, Date lowDate, Date highDate) {
        appendCrosstabPreamble(aOhTypeName);

        query.append(" crosstab( ' SELECT s.id as s_id, type, value FROM Sample AS s  LEFT JOIN ( SELECT"
                + " DISTINCT s.id as s_id , oh.observation_history_type_id AS type, oh.value AS value,"
                + " oh.id  FROM Sample as s, Observation_History AS oh WHERE oh.sample_id = s.id AND"
                + " s.collection_date >= date(''" + formatDateForDatabaseSql(lowDate) + "'') "
                + " AND s.collection_date <= date(''" + formatDateForDatabaseSql(highDate)
                + "'') AND oh.observation_history_type_id = (select id FROM observation_history_type"
                + " WHERE type_name = ''" + aOhTypeName + "'')  ORDER by 1,2, oh.id desc ) AS repeatCols"
                + " ON s.id = repeatCols.s_id" + " WHERE s.collection_date >= date(''"
                + formatDateForDatabaseSql(lowDate) + "'') " + " AND s.collection_date <= date(''"
                + formatDateForDatabaseSql(highDate) + "'')" + "' )" + " AS " + aOhTypeName + " ( s_id NUMERIC(10) ");
        for (int col = 1; col <= maxCols; col++) {
            query.append(", \"").append(aOhTypeName).append(col).append("\" VARCHAR(100)");
        }
        query.append(" )\n ");
        appendCrosstabPostfix(lowDate, highDate, aOhTypeName);
    }

    // ----------------------------

    protected void appendRepeatingObservation(SQLConstant aOhTypeName, int maxCols, Date lowDate, Date highDate,
            Date byDate) {
        appendCrosstabPreamble(aOhTypeName);

        query.append(" crosstab( ' SELECT s.id as s_id, type, value FROM Sample AS s  LEFT JOIN ( SELECT"
                + " DISTINCT s.id as s_id , oh.observation_history_type_id AS type, oh.value AS value,"
                + " oh.id  FROM Sample as s, Observation_History AS oh, document_track as dt WHERE"
                + " oh.sample_id = s.id AND dt.row_id = s.id AND " + formatDateForDatabaseSql(byDate) + " >= date(''"
                + formatDateForDatabaseSql(lowDate) + "'') " + " AND " + formatDateForDatabaseSql(byDate)
                + " <= date(''" + formatDateForDatabaseSql(highDate)
                + "'') AND oh.observation_history_type_id = (select id FROM observation_history_type"
                + " WHERE type_name = ''" + aOhTypeName + "'')  ORDER by 1,2, oh.id desc ) AS repeatCols"
                + " ON s.id = repeatCols.s_id" + " WHERE " + formatDateForDatabaseSql(byDate) + " >= date(''"
                + formatDateForDatabaseSql(lowDate) + "'') " + " AND " + formatDateForDatabaseSql(byDate)
                + " <= date(''" + formatDateForDatabaseSql(highDate) + "'')" + "' )" + " AS " + aOhTypeName
                + " ( s_id NUMERIC(10) ");
        for (int col = 1; col <= maxCols; col++) {
            query.append(", \"").append(aOhTypeName).append(col).append("\" VARCHAR(100)");
        }
        query.append(" )\n ");
        appendCrosstabPostfix(lowDate, highDate, aOhTypeName);
    }

    // ------------------------------------

    protected void appendOtherDiseaseCrosstab(Date lowDate, Date highDate, SQLConstant diseaseListName,
            SQLConstant otherColumnName) {
        appendCrosstabPreamble(otherColumnName);
        query.append(" crosstab( "
                + " 'SELECT DISTINCT s.id, oh.observation_history_type_id AS ohType, oh.value AS value "
                + " FROM  Sample as s, Observation_History AS oh, Observation_history_type as oht "
                + " WHERE s.collection_date >= ''" + formatDateForDatabaseSql(lowDate) + "''"
                + "   AND s.collection_date <= ''" + formatDateForDatabaseSql(highDate)
                + "''   AND s.id = oh.sample_id    AND oh.observation_history_type_id = oht.id    AND"
                + " oh.observation_history_type_id = (select id FROM observation_history_type WHERE" + " type_name = ''"
                + diseaseListName + "'') " + "   AND oh.value !~ ''^[0-9]+$'' " + " ORDER by 1,2,3' ) AS "
                + otherColumnName + " ( s_id NUMERIC(10), " + otherColumnName + " varChar(100) ) " + "\n");
        appendCrosstabPostfix(lowDate, highDate, otherColumnName);
    }

    protected void defineBasicColumns() {
        add("accession_number", "Lab No", NONE);
        add("status_id", "Sample Status", SAMPLE_STATUS);
        add("national_id", "Subject Number", NONE);
        add("project_id", "Study", PROJECT);
        add("external_id", "Subject ID", NONE);
        add("received_date", "Date Received", DATE_TIME);
        add("collection_date", "Date Collected", DATE_TIME);
        add("organization_code", "Site Code", NONE);
        add("organization_name", "Site Name", NONE);
        add("datim_org_code", "DATIM Site Code", NONE);
        add("datim_org_name", "DATIM Site Name", NONE);
        add("gender", "Sex", GENDER);
        add("birth_date", "Birth Date", DATE);
        add("collection_date", "Age (Years)", AGE_YEARS);
        add("collection_date", "Age (Months)", AGE_MONTHS);
        add("collection_date", "Age (Weeks)", AGE_WEEKS);
    }

    @Override
    protected void addAllResultsColumns() {
        super.addAllResultsColumns();
        addViralLoadLogColumn();
    }
}
