package org.openelisglobal.common.rest.util;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.paging.PagingProperties;
import org.openelisglobal.common.provider.query.PatientSearchResults;
import org.openelisglobal.common.provider.query.PatientSearchResultsForm;
import org.openelisglobal.common.rest.provider.bean.OrderPrograms;
import org.openelisglobal.common.rest.provider.form.OrderProgramsDashboardForm;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;

public class PatientSearchResultsPagingTest {

    @Test
    public void orderProgramsDoesNotOverwritePatientSearchPageTwo() throws Exception {
        Object previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        PagingProperties properties = mock(PagingProperties.class);
        when(factory.getBean(PagingProperties.class)).thenReturn(properties);
        when(properties.getPatientsPageSize()).thenReturn(1);
        when(properties.getOrderProgramsPageSize()).thenReturn(1);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);
        try {
            MockHttpSession session = new MockHttpSession();
            MockHttpServletRequest patientRequest = new MockHttpServletRequest();
            patientRequest.setSession(session);
            MockHttpServletRequest ordersRequest = new MockHttpServletRequest();
            ordersRequest.setSession(session);

            PatientSearchResults first = patient("1");
            PatientSearchResults second = patient("2");
            PatientSearchResults last = patient("3");
            PatientSearchResultsForm firstPage = new PatientSearchResultsForm();
            new PatientSearchResultsPaging().setDatabaseResults(patientRequest, firstPage,
                    List.of(first, second, last));
            assertEquals("2", firstPage.getPaging().getTotalPages());

            OrderPrograms order = new OrderPrograms();
            order.setProgramSampleId("order-1");
            new OrderProgramsDashboardPaging().setDatabaseOrderPrograms(ordersRequest, new OrderProgramsDashboardForm(),
                    List.of(order));

            PatientSearchResultsForm secondPage = new PatientSearchResultsForm();
            new PatientSearchResultsPaging().page(patientRequest, secondPage, 2);

            assertEquals(List.of(last), secondPage.getPatientSearchResults());
            assertEquals("2", secondPage.getPaging().getCurrentPage());
            assertEquals("3", secondPage.getPaging().getSearchTermToPage().get(2).getId());
            assertEquals("2", secondPage.getPaging().getSearchTermToPage().get(2).getValue());
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        }
    }

    private static PatientSearchResults patient(String id) {
        PatientSearchResults result = new PatientSearchResults();
        result.setPatientID(id);
        return result;
    }
}
