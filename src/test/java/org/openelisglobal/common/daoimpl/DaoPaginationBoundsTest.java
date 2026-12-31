package org.openelisglobal.common.daoimpl;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.organization.daoimpl.OrganizationDAOImpl;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.sample.daoimpl.SampleDAOImpl;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class DaoPaginationBoundsTest {

    private static final String PAGE_SIZE = "20";

    private Object previousFactory;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties props = mock(DefaultConfigurationProperties.class);
        when(props.getPropertyValue("page.defaultPageSize")).thenReturn(PAGE_SIZE);
        when(mockFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(props);
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @SuppressWarnings("unchecked")
    private OrganizationDAOImpl createOrganizationDao(TypedQuery<Organization> query) {
        OrganizationDAOImpl dao = new OrganizationDAOImpl();
        EntityManager em = mock(EntityManager.class);
        when(em.createQuery(anyString(), eq(Organization.class))).thenReturn(query);
        ReflectionTestUtils.setField(dao, "entityManager", em);
        return dao;
    }

    @SuppressWarnings("unchecked")
    private SampleDAOImpl createSampleDao(Query<Sample> query) {
        SampleDAOImpl dao = new SampleDAOImpl();
        EntityManager em = mock(EntityManager.class);
        Session session = mock(Session.class);
        when(em.unwrap(Session.class)).thenReturn(session);
        when(session.createQuery(anyString(), eq(Sample.class))).thenReturn(query);
        ReflectionTestUtils.setField(dao, "entityManager", em);
        return dao;
    }

    @Test
    public void organizationGetPageOfOrganizations_usesPageSizePlusOne() {
        assertOrganizationPageBounds(1, 0, 21);
        assertOrganizationPageBounds(21, 20, 21);
        assertOrganizationPageBounds(181, 180, 21);
        assertOrganizationPageBounds(0, 0, 21);
    }

    @SuppressWarnings("unchecked")
    private void assertOrganizationPageBounds(int startingRecNo, int expectedFirst, int expectedMax) {
        TypedQuery<Organization> query = mock(TypedQuery.class);
        when(query.getResultList()).thenReturn(List.of());
        OrganizationDAOImpl dao = createOrganizationDao(query);

        dao.getPageOfOrganizations(startingRecNo);

        verify(query).setFirstResult(expectedFirst);
        verify(query).setMaxResults(expectedMax);
    }

    @Test
    public void organizationGetPagesOfSearchedOrganizations_usesPageSizePlusOne() {
        assertSearchedOrganizationPageBounds(1, "clinic*", 0, 21);
        assertSearchedOrganizationPageBounds(21, "clinic*", 20, 21);
        assertSearchedOrganizationPageBounds(181, "Main Lab", 180, 21);
    }

    @SuppressWarnings("unchecked")
    private void assertSearchedOrganizationPageBounds(int startingRecNo, String search, int expectedFirst,
            int expectedMax) {
        TypedQuery<Organization> query = mock(TypedQuery.class);
        when(query.setParameter(anyString(), anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());
        OrganizationDAOImpl dao = createOrganizationDao(query);

        dao.getPagesOfSearchedOrganizations(startingRecNo, search);

        verify(query).setFirstResult(expectedFirst);
        verify(query).setMaxResults(expectedMax);
    }

    @Test
    public void sampleGetPageOfSamples_usesPageSizePlusOne() {
        assertSamplePageBounds(1, 0, 21);
        assertSamplePageBounds(21, 20, 21);
        assertSamplePageBounds(181, 180, 21);
        assertSamplePageBounds(-5, 0, 21);
    }

    @SuppressWarnings("unchecked")
    private void assertSamplePageBounds(int startingRecNo, int expectedFirst, int expectedMax) {
        Query<Sample> query = mock(Query.class);
        when(query.list()).thenReturn(List.of());
        SampleDAOImpl dao = createSampleDao(query);

        dao.getPageOfSamples(startingRecNo);

        verify(query).setFirstResult(expectedFirst);
        verify(query).setMaxResults(expectedMax);
    }
}
