package org.openelisglobal.report.adhoc;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        int limit = plan.limit() <= 0 ? 100 : Math.min(plan.limit(), MAX_LIMIT);
        int offset = Math.max(plan.offset(), 0);
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<Object> query = builder.createQuery(Object.class);
        @SuppressWarnings("unchecked")
        Root<Object> root = (Root<Object>) query.from(plan.rootType());
        FhirCriteriaContext<Object, Object> context = new FhirCriteriaContext<>(entityManager, builder, query, root);
        Map<String, From<?, ?>> joins = createJoins(context, plan, root);

        List<Selection<?>> selections = new ArrayList<>();
        List<Expression<?>> grouping = new ArrayList<>();
        for (ReportingSelectionPlan selection : plan.selections()) {
            Expression<?> expression = resolveExpression(root, joins, selection.fieldPath());
            selections.add(aggregate(builder, expression, selection.aggregation()).alias(selection.alias()));
        }
        for (String fieldPath : plan.grouping()) {
            grouping.add(resolveExpression(root, joins, fieldPath));
        }
        query.multiselect(selections.toArray(Selection<?>[]::new));
        if (!grouping.isEmpty()) {
            query.groupBy(grouping.toArray(Expression<?>[]::new));
        }
        addFilters(context, plan, root, joins);
        query.orderBy(createOrdering(builder, plan, root, joins, grouping));

        TypedQuery<Object> typedQuery = context.createQuery();
        typedQuery.setFirstResult(offset);
        typedQuery.setMaxResults(limit);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object rawValues : typedQuery.getResultList()) {
            Object[] values = rawValues instanceof Object[] array ? array : new Object[] { rawValues };
            Map<String, Object> row = new LinkedHashMap<>();
            for (int index = 0; index < plan.selections().size(); index++) {
                row.put(plan.selections().get(index).alias(), values[index]);
            }
            rows.add(Map.copyOf(row));
        }
        List<ReportingColumnDefinition> columns = plan.selections().stream()
                .map(selection -> new ReportingColumnDefinition(selection.alias(),
                        selection.aggregation() == ReportingAggregation.NONE ? "String" : "Long"))
                .toList();
        long durationMillis = (System.nanoTime() - started) / 1_000_000;
        return new ReportingResult(columns, rows, durationMillis, countTotalRows(builder, plan));
    }

    private Map<String, From<?, ?>> createJoins(FhirCriteriaContext<Object, ?> context, ReportingQueryPlan plan,
            Root<Object> root) {
        Map<String, From<?, ?>> registry = new LinkedHashMap<>();
        for (ReportingJoinPlan joinPlan : plan.joins()) {
            From<?, ?> parent = joinPlan.parentPath().isEmpty() ? root : registry.get(joinPlan.parentPath());
            if (parent == null) {
                throw new IllegalArgumentException("Unresolved parent join path: " + joinPlan.parentPath());
            }
            Join<?, ?> join = context.addJoin(parent, joinPlan.relationshipAttribute(), joinPlan.joinId(),
                    joinPlan.joinType());
            registry.put(joinPlan.resolvedPath(), join);
        }
        return registry;
    }

    private Expression<?> resolveExpression(Root<Object> root, Map<String, From<?, ?>> joins, String fieldPath) {
        String[] segments = fieldPath.split("\\.");
        From<?, ?> parent = root;
        String prefix = "";
        for (int index = 0; index < segments.length - 1; index++) {
            prefix = prefix.isEmpty() ? segments[index] : prefix + "." + segments[index];
            From<?, ?> join = joins.get(prefix);
            if (join == null) {
                throw new IllegalArgumentException("Unresolved planned join: " + prefix);
            }
            parent = join;
        }
        return parent.get(segments[segments.length - 1]);
    }

    private Expression<?> aggregate(CriteriaBuilder builder, Expression<?> expression,
            ReportingAggregation aggregation) {
        return switch (aggregation) {
        case NONE -> expression;
        case COUNT -> builder.count(expression);
        case COUNT_DISTINCT -> builder.countDistinct(expression);
        case SUM -> builder.sum((Expression<? extends Number>) expression);
        case AVG -> builder.avg((Expression<? extends Number>) expression);
        case MIN -> builder.least((Expression<? extends Comparable>) expression);
        case MAX -> builder.greatest((Expression<? extends Comparable>) expression);
        };
    }

    private void addFilters(FhirCriteriaContext<Object, ?> context, ReportingQueryPlan plan, Root<Object> root,
            Map<String, From<?, ?>> joins) {
        CriteriaBuilder builder = context.getCriteriaBuilder();
        for (ReportingFilterPlan filter : plan.filters()) {
            Expression<?> expression = resolveExpression(root, joins, filter.fieldPath());
            Predicate predicate = switch (filter.operator()) {
            case EQUALS -> builder.equal(expression, filter.value());
            case NOT_EQUALS -> builder.notEqual(expression, filter.value());
            case GREATER_THAN ->
                builder.greaterThan((Expression<? extends Comparable>) expression, (Comparable) filter.value());
            case GREATER_THAN_OR_EQUAL -> builder.greaterThanOrEqualTo((Expression<? extends Comparable>) expression,
                    (Comparable) filter.value());
            case LESS_THAN ->
                builder.lessThan((Expression<? extends Comparable>) expression, (Comparable) filter.value());
            case LESS_THAN_OR_EQUAL ->
                builder.lessThanOrEqualTo((Expression<? extends Comparable>) expression, (Comparable) filter.value());
            case IN -> inPredicate(builder, expression, filter.value());
            case NOT_IN -> builder.not(inPredicate(builder, expression, filter.value()));
            };
            context.addPredicate(predicate);
        }
    }

    private Predicate inPredicate(CriteriaBuilder builder, Expression<?> expression, Object value) {
        if (!(value instanceof Collection<?> collection)) {
            throw new IllegalArgumentException("IN filter value must be a collection");
        }
        if (collection.isEmpty()) {
            return builder.disjunction();
        }
        return expression.in(collection);
    }

    private List<Order> createOrdering(CriteriaBuilder builder, ReportingQueryPlan plan, Root<Object> root,
            Map<String, From<?, ?>> joins, List<Expression<?>> grouping) {
        List<Order> ordering = new ArrayList<>();
        for (ReportingOrderPlan order : plan.ordering()) {
            Expression<?> expression = resolveExpression(root, joins, order.fieldPath());
            ordering.add(order.direction() == ReportingSortDirection.ASC ? builder.asc(expression)
                    : builder.desc(expression));
        }
        for (Expression<?> expression : grouping) {
            if (ordering.stream().noneMatch(order -> order.getExpression().equals(expression))) {
                ordering.add(builder.asc(expression));
            }
        }
        if (ordering.isEmpty()) {
            ordering.add(builder.asc(resolveExpression(root, joins, plan.tieBreakerField())));
        } else if (grouping.isEmpty() && ordering.stream().noneMatch(
                order -> order.getExpression().equals(resolveExpression(root, joins, plan.tieBreakerField())))) {
            ordering.add(builder.asc(resolveExpression(root, joins, plan.tieBreakerField())));
        }
        return ordering;
    }

    private int countTotalRows(CriteriaBuilder builder, ReportingQueryPlan plan) {
        CriteriaQuery<Long> countQuery = builder.createQuery(Long.class);
        @SuppressWarnings("unchecked")
        Root<Object> countRoot = (Root<Object>) countQuery.from(plan.rootType());
        FhirCriteriaContext<Object, Long> countContext = new FhirCriteriaContext<>(entityManager, builder, countQuery,
                countRoot);
        Map<String, From<?, ?>> countJoins = createJoins(countContext, plan, countRoot);
        addFilters(countContext, plan, countRoot, countJoins);
        if (plan.grouping().isEmpty()) {
            countQuery.select(builder.count(countRoot.get(plan.tieBreakerField())));
            return countContext.createQuery().getSingleResult().intValue();
        } else {
            List<Expression<?>> grouping = new ArrayList<>();
            for (String field : plan.grouping()) {
                grouping.add(resolveExpression(countRoot, countJoins, field));
            }
            countQuery.select(builder.count(countRoot.get(plan.tieBreakerField())));
            countQuery.groupBy(grouping.toArray(Expression<?>[]::new));
            return countContext.createQuery().getResultList().size();
        }
    }
}
