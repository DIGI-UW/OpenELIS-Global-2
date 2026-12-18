package org.openelisglobal.common.daoimpl;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.accreditation.valueholder.AccreditingBody;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Verifies that {@link BaseDAOImpl}'s multi-column ordering methods preserve
 * the caller's {@code orderProperties} precedence instead of losing it to a
 * {@link java.util.HashMap}.
 */
public class BaseDAOImplOrderByTest {

    private static class TestAccreditingBodyDAO extends BaseDAOImpl<AccreditingBody, Long> {
        TestAccreditingBodyDAO() {
            super(AccreditingBody.class);
        }
    }

    private TestAccreditingBodyDAO dao;
    private EntityManager entityManager;
    private CriteriaBuilder criteriaBuilder;
    private CriteriaQuery<AccreditingBody> criteriaQuery;
    private Root<AccreditingBody> root;
    private TypedQuery<AccreditingBody> typedQuery;
    private AutowireCapableBeanFactory previousFactory;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        dao = new TestAccreditingBodyDAO();
        entityManager = mock(EntityManager.class);
        criteriaBuilder = mock(CriteriaBuilder.class);
        criteriaQuery = mock(CriteriaQuery.class);
        root = mock(Root.class);
        typedQuery = mock(TypedQuery.class);

        when(entityManager.getCriteriaBuilder()).thenReturn(criteriaBuilder);
        when(criteriaBuilder.createQuery(AccreditingBody.class)).thenReturn(criteriaQuery);
        when(criteriaQuery.from(AccreditingBody.class)).thenReturn(root);
        when(entityManager.createQuery(criteriaQuery)).thenReturn(typedQuery);
        when(typedQuery.setFirstResult(any(Integer.class))).thenReturn(typedQuery);
        when(typedQuery.setMaxResults(any(Integer.class))).thenReturn(typedQuery);
        when(typedQuery.getResultList()).thenReturn(Collections.emptyList());

        ReflectionTestUtils.setField(dao, "entityManager", entityManager);

        previousFactory = (AutowireCapableBeanFactory) ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configProps);
        when(configProps.getPropertyValue("page.defaultPageSize")).thenReturn("20");
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void getAllMatchingOrdered_preservesOrderPropertiesPrecedenceWhenHashBucketsInvert() {
        Path<Object> displayOrderPath = mock(Path.class);
        Path<Object> codePath = mock(Path.class);
        Order displayOrderAsc = mock(Order.class);
        Order codeAsc = mock(Order.class);
        when(root.get("displayOrder")).thenReturn(displayOrderPath);
        when(root.get("code")).thenReturn(codePath);
        when(criteriaBuilder.asc(displayOrderPath)).thenReturn(displayOrderAsc);
        when(criteriaBuilder.asc(codePath)).thenReturn(codeAsc);

        // "code" hashes to an earlier HashMap bucket than "displayOrder";
        // LinkedHashMap must keep displayOrder first.
        dao.getAllMatchingOrdered(Collections.emptyMap(), List.of("displayOrder", "code"), false);

        assertEquals(List.of(displayOrderAsc, codeAsc), capturedOrderByList());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void getAllLikeOrdered_preservesOrderPropertiesPrecedenceDescending() {
        Path<Object> displayOrderPath = mock(Path.class);
        Path<Object> codePath = mock(Path.class);
        Order displayOrderDesc = mock(Order.class);
        Order codeDesc = mock(Order.class);
        when(root.get("displayOrder")).thenReturn(displayOrderPath);
        when(root.get("code")).thenReturn(codePath);
        when(criteriaBuilder.desc(displayOrderPath)).thenReturn(displayOrderDesc);
        when(criteriaBuilder.desc(codePath)).thenReturn(codeDesc);

        dao.getAllLikeOrdered(Collections.emptyMap(), List.of("displayOrder", "code"), true);

        assertEquals(List.of(displayOrderDesc, codeDesc), capturedOrderByList());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void getMatchingOrderedPage_preservesOrderPropertiesPrecedenceAndDeduplicatesFirstOccurrence() {
        Path<Object> displayOrderPath = mock(Path.class);
        Path<Object> codePath = mock(Path.class);
        Order displayOrderAsc = mock(Order.class);
        Order codeAsc = mock(Order.class);
        when(root.get("displayOrder")).thenReturn(displayOrderPath);
        when(root.get("code")).thenReturn(codePath);
        when(criteriaBuilder.asc(displayOrderPath)).thenReturn(displayOrderAsc);
        when(criteriaBuilder.asc(codePath)).thenReturn(codeAsc);

        dao.getMatchingOrderedPage(Collections.emptyMap(), List.of("displayOrder", "code", "displayOrder"), false, 1);

        assertEquals(List.of(displayOrderAsc, codeAsc), capturedOrderByList());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void getLikeOrderedPage_preservesJoinedAndDirectPropertyPrecedence() {
        Join<Object, Object> categoryJoin = mock(Join.class);
        Path<Object> categoryNamePath = mock(Path.class);
        Path<Object> dictEntryPath = mock(Path.class);
        Order categoryOrderAsc = mock(Order.class);
        Order dictEntryOrderAsc = mock(Order.class);

        when(root.join("dictionaryCategory", JoinType.LEFT)).thenReturn(categoryJoin);
        when(categoryJoin.get("categoryName")).thenReturn(categoryNamePath);
        when(root.get("dictEntry")).thenReturn(dictEntryPath);
        when(criteriaBuilder.asc(categoryNamePath)).thenReturn(categoryOrderAsc);
        when(criteriaBuilder.asc(dictEntryPath)).thenReturn(dictEntryOrderAsc);

        dao.getLikeOrderedPage(Collections.emptyMap(), List.of("dictionaryCategory.categoryName", "dictEntry"), false,
                1);

        assertEquals(List.of(categoryOrderAsc, dictEntryOrderAsc), capturedOrderByList());
    }

    @Test
    public void getAllMatchingOrdered_emptyOrderPropertiesProducesEmptyOrderByList() {
        dao.getAllMatchingOrdered(Collections.emptyMap(), Collections.emptyList(), false);

        assertEquals(Collections.emptyList(), capturedOrderByList());
    }

    @SuppressWarnings("unchecked")
    private List<Order> capturedOrderByList() {
        ArgumentCaptor<List<Order>> captor = ArgumentCaptor.forClass(List.class);
        verify(criteriaQuery).orderBy(captor.capture());
        return captor.getValue();
    }
}
