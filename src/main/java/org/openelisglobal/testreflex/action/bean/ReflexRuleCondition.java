package org.openelisglobal.testreflex.action.bean;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.io.IOException;

@Entity
@Table(name = "reflex_rule_condition")
public class ReflexRuleCondition {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "reflex_rule_condition_generator")
    @SequenceGenerator(name = "reflex_rule_condition_generator", sequenceName = "reflex_rule_condition_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "sample_id")
    private String sampleId;

    @Column(name = "test_name")
    private String testName;

    @Column(name = "test_id")
    private String testId;

    @Enumerated(EnumType.STRING)
    @Column(name = "relation")
    @JsonDeserialize(using = BlankToNullRelationDeserializer.class)
    private ReflexRuleOptions.NumericRelationOptions relation;

    @Column(name = "value")
    private String value;

    @Column(name = "value2")
    private String value2;

    @Column(name = "test_analyte_id")
    private Integer testAnalyteId;

    /**
     * The result component whose value this condition tests; null means the test's
     * primary component.
     */
    @Column(name = "component_id")
    private String componentId;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getSampleId() {
        return sampleId;
    }

    public void setSampleId(String sampleId) {
        this.sampleId = sampleId;
    }

    public String getTestName() {
        return testName;
    }

    public void setTestName(String testName) {
        this.testName = testName;
    }

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public ReflexRuleOptions.NumericRelationOptions getRelation() {
        return relation;
    }

    public void setRelation(ReflexRuleOptions.NumericRelationOptions relation) {
        this.relation = relation;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public String getValue2() {
        return value2;
    }

    public void setValue2(String value2) {
        this.value2 = value2;
    }

    public String getComponentId() {
        return componentId;
    }

    public void setComponentId(String componentId) {
        this.componentId = componentId;
    }

    public Integer getTestAnalyteId() {
        return testAnalyteId;
    }

    public void setTestAnalyteId(Integer testAnalyteId) {
        this.testAnalyteId = testAnalyteId;
    }

    /**
     * An unpicked relation in the reflex rule editor posts {@code ""}, which
     * Jackson otherwise rejects before {@code validateRule} can report
     * {@code reflex.error.conditionIncomplete}.
     */
    public static class BlankToNullRelationDeserializer
            extends JsonDeserializer<ReflexRuleOptions.NumericRelationOptions> {
        @Override
        public ReflexRuleOptions.NumericRelationOptions deserialize(JsonParser parser, DeserializationContext context)
                throws IOException {
            String raw = parser.getValueAsString();
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String trimmed = raw.trim();
            try {
                return ReflexRuleOptions.NumericRelationOptions.valueOf(trimmed);
            } catch (IllegalArgumentException e) {
                return (ReflexRuleOptions.NumericRelationOptions) context.handleWeirdStringValue(
                        ReflexRuleOptions.NumericRelationOptions.class, trimmed, "Unknown reflex relation");
            }
        }
    }
}
