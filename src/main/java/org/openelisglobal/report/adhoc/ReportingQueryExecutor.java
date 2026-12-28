package org.openelisglobal.report.adhoc;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Root;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.fhir.internals.FhirCriteriaContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.stereotype.Component;

@Component
public class ReportingQueryExecutor {

    private static final int MAX_LIMIT = 500;

    private final EntityManager entityManager;

    @Autowired
    public ReportingQueryExecutor(EntityManagerFactory entityManagerFactory) {
        this.entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
    }

    public ReportingResult execute(ReportingQueryPlan plan, ReportingQueryRequest request) {
        long started = System.nanoTime();
        int limit = request.limit() <= 0 ? 100 : Math.min(request.limit(), MAX_LIMIT);
        int offset = Math.max(request.offset(), 0);

        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<Object[]> query = builder.createQuery(Object[].class);
        Root<Analysis> root = query.from(Analysis.class);
        FhirCriteriaContext<Analysis, Object[]> context = new FhirCriteriaContext<>(entityManager, builder, query,
                root);

        Join<?, ?> testSection = context.addJoin("testSection", "testSection", JoinType.INNER);
        Join<?, ?> test = context.addJoin("test", "test", JoinType.INNER);

        query.multiselect(testSection.get("testSectionName"), test.get("name"), builder.countDistinct(root.get("id")));
        query.groupBy(testSection.get("testSectionName"), test.get("name"));

        context.addPredicate(
                builder.between(root.<Timestamp>get(plan.dateProperty()), plan.startDate(), plan.endDate()));
        if (!plan.unrestrictedScope() && plan.authorizedLaboratoryIds().isEmpty()) {
            context.addPredicate(builder.disjunction());
        } else if (!plan.unrestrictedScope()) {
            context.addPredicate(testSection.get("id").in(plan.authorizedLaboratoryIds()));
        }

        TypedQuery<Object[]> typedQuery = context.createQuery();
        typedQuery.setFirstResult(offset);
        typedQuery.setMaxResults(limit);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object[] values : typedQuery.getResultList()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("laboratory", values[0]);
            row.put("test", values[1]);
            row.put("numberOfTests", values[2]);
            rows.add(Map.copyOf(row));
        }

        long durationMillis = (System.nanoTime() - started) / 1_000_000;
        List<ReportingColumnDefinition> columns = List.of(new ReportingColumnDefinition("laboratory", "String"),
                new ReportingColumnDefinition("test", "String"),
                new ReportingColumnDefinition("numberOfTests", "Long"));
        return new ReportingResult(columns, rows, durationMillis, rows.size());
    }
}
