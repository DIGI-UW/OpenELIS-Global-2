package org.openelisglobal.report.adhoc;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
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

        Map<String, Join<?, ?>> joins = addJoins(context, plan);
        List<Selection<?>> selections = new ArrayList<>();
        List<jakarta.persistence.criteria.Expression<?>> grouping = new ArrayList<>();
        List<Order> ordering = new ArrayList<>();
        for (String field : plan.fields()) {
            if ("laboratory".equals(field)) {
                Expression<?> expression = joins.get("testSection").get("testSectionName");
                selections.add(expression);
                grouping.add(expression);
                ordering.add(builder.asc(expression));
            } else if ("test".equals(field)) {
                Expression<?> expression = joins.get("test").get("name");
                selections.add(expression);
                grouping.add(expression);
                ordering.add(builder.asc(expression));
            } else if ("numberOfTests".equals(field)) {
                selections.add(builder.countDistinct(root.get("id")));
            }
        }
        query.multiselect(selections.toArray(Selection<?>[]::new));
        if (!grouping.isEmpty()) {
            query.groupBy(grouping.toArray(jakarta.persistence.criteria.Expression<?>[]::new));
        }
        if (!ordering.isEmpty()) {
            query.orderBy(ordering);
        }

        addPredicates(context, plan, root, joins);

        TypedQuery<Object[]> typedQuery = context.createQuery();
        typedQuery.setFirstResult(offset);
        typedQuery.setMaxResults(limit);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object[] values : typedQuery.getResultList()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (int index = 0; index < plan.fields().size(); index++) {
                row.put(plan.fields().get(index), values[index]);
            }
            rows.add(Map.copyOf(row));
        }

        long durationMillis = (System.nanoTime() - started) / 1_000_000;
        List<ReportingColumnDefinition> columns = plan.fields().stream()
                .map(field -> new ReportingColumnDefinition(field, "numberOfTests".equals(field) ? "Long" : "String"))
                .toList();
        int totalReturnedRows = countTotalRows(builder, plan);
        return new ReportingResult(columns, rows, durationMillis, totalReturnedRows);
    }

    private int countTotalRows(CriteriaBuilder builder, ReportingQueryPlan plan) {
        CriteriaQuery<Long> countQuery = builder.createQuery(Long.class);
        Root<Analysis> countRoot = countQuery.from(Analysis.class);
        FhirCriteriaContext<Analysis, Long> countContext = new FhirCriteriaContext<>(entityManager, builder, countQuery,
                countRoot);
        Map<String, Join<?, ?>> countJoins = addJoins(countContext, plan);
        countQuery.select(builder.count(countRoot.get("id")));
        List<jakarta.persistence.criteria.Expression<?>> grouping = new ArrayList<>();
        if (plan.fields().contains("laboratory")) {
            grouping.add(countJoins.get("testSection").get("testSectionName"));
        }
        if (plan.fields().contains("test")) {
            grouping.add(countJoins.get("test").get("name"));
        }
        if (!grouping.isEmpty()) {
            countQuery.groupBy(grouping.toArray(jakarta.persistence.criteria.Expression<?>[]::new));
        }
        addPredicates(countContext, plan, countRoot, countJoins);
        return countContext.createQuery().getResultList().size();
    }

    private Map<String, Join<?, ?>> addJoins(FhirCriteriaContext<Analysis, ?> context, ReportingQueryPlan plan) {
        Map<String, Join<?, ?>> joins = new HashMap<>();
        if (plan.fields().contains("laboratory") || !plan.unrestrictedScope()) {
            ReportingJoinPlan testSection = resolveJoin(plan, "TestSection");
            joins.put("testSection", context.addJoin(testSection.property(), testSection.property(), JoinType.INNER));
        }
        if (plan.fields().contains("test")) {
            ReportingJoinPlan test = resolveJoin(plan, "Test");
            joins.put("test", context.addJoin(test.property(), test.property(), JoinType.INNER));
        }
        return joins;
    }

    private ReportingJoinPlan resolveJoin(ReportingQueryPlan plan, String targetEntity) {
        List<ReportingJoinPlan> matches = plan.joins().stream().filter(join -> targetEntity.equals(join.targetEntity()))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalArgumentException("Ambiguous or unsupported reporting join for " + targetEntity);
        }
        return matches.get(0);
    }

    private void addPredicates(FhirCriteriaContext<Analysis, ?> context, ReportingQueryPlan plan, Root<Analysis> root,
            Map<String, Join<?, ?>> joins) {
        context.addPredicate(
                builderFor(context).greaterThanOrEqualTo(root.<Timestamp>get(plan.dateProperty()), plan.startDate()));
        context.addPredicate(builderFor(context).lessThan(root.<Timestamp>get(plan.dateProperty()), plan.endDate()));
        if (!plan.unrestrictedScope() && plan.authorizedLaboratoryIds().isEmpty()) {
            context.addPredicate(builderFor(context).disjunction());
        } else if (!plan.unrestrictedScope()) {
            context.addPredicate(joins.get("testSection").get("id").in(plan.authorizedLaboratoryIds()));
        }
    }

    private CriteriaBuilder builderFor(FhirCriteriaContext<Analysis, ?> context) {
        return context.getCriteriaBuilder();
    }
}
