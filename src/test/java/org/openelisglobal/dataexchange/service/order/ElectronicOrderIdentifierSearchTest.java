package org.openelisglobal.dataexchange.service.order;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ICriterion;
import ca.uhn.fhir.rest.gclient.IQuery;
import ca.uhn.fhir.rest.gclient.IUntypedQuery;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.order.dao.ElectronicOrderDAO;
import org.openelisglobal.dataexchange.order.form.ElectronicOrderViewForm;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder.SortOrder;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * An identifier search matches the typed value against the electronic orders'
 * external ids and patients. With a FHIR store it also matches the ids of the
 * store's service requests carrying that identifier. Without one (a light
 * installation leaves {@code org.openelisglobal.fhirstore.uri} empty) it used
 * to build a FHIR client from an empty address and fail every search.
 */
@RunWith(MockitoJUnitRunner.class)
public class ElectronicOrderIdentifierSearchTest {

    private static final String STORE = "https://fhir.openelis.org:8443/fhir/";
    private static final String TYPED = "REQ-2026-17";

    @Mock
    private ElectronicOrderDAO electronicOrderDAO;
    @Mock
    private FhirUtil fhirUtil;
    @Mock
    private FhirConfig fhirConfig;

    private ElectronicOrderServiceImpl service;

    @Before
    public void setUp() {
        service = new ElectronicOrderServiceImpl();
        ReflectionTestUtils.setField(service, "baseObjectDAO", electronicOrderDAO);
        ReflectionTestUtils.setField(service, "fhirUtil", fhirUtil);
        ReflectionTestUtils.setField(service, "fhirConfig", fhirConfig);
    }

    @Test
    public void matchesOnlyTheTypedValueWithoutAStore() {
        for (String store : new String[] { "", " ", null }) {
            when(fhirConfig.getLocalFhirStorePath()).thenReturn(store);

            service.searchForElectronicOrders(search(TYPED));
            service.searchForStudyElectronicOrders(search(TYPED));
        }

        verify(fhirUtil, never()).getFhirClient(any());
        verify(fhirUtil, never()).getLocalFhirClient();
        verify(electronicOrderDAO, times(6)).getAllElectronicOrdersMatchingAnyValue(List.of(TYPED), TYPED,
                SortOrder.LAST_UPDATED_ASC);
    }

    @Test
    public void alsoMatchesTheStoresServiceRequestsWithAStore() {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn(STORE);
        IGenericClient client = mock(IGenericClient.class);
        IUntypedQuery<?> untyped = mock(IUntypedQuery.class);
        IQuery<?> query = mock(IQuery.class);
        IQuery<?> bundleQuery = mock(IQuery.class);
        when(fhirUtil.getFhirClient(STORE)).thenReturn(client);
        doReturn(untyped).when(client).search();
        doReturn(query).when(untyped).forResource(ServiceRequest.class);
        doReturn(query).when(query).where(any(ICriterion.class));
        doReturn(bundleQuery).when(query).returnBundle(Bundle.class);
        Bundle found = new Bundle();
        ServiceRequest request = new ServiceRequest();
        request.setId("ServiceRequest/sr-77");
        found.addEntry().setResource(request);
        doReturn(found).when(bundleQuery).execute();

        service.searchForElectronicOrders(search(TYPED));
        service.searchForStudyElectronicOrders(search(TYPED));

        verify(electronicOrderDAO, times(2)).getAllElectronicOrdersMatchingAnyValue(
                eq(List.of(TYPED, "sr-77")), eq(TYPED), eq(SortOrder.LAST_UPDATED_ASC));
    }

    private static ElectronicOrderViewForm search(String value) {
        ElectronicOrderViewForm form = new ElectronicOrderViewForm();
        form.setSearchType(ElectronicOrderViewForm.SearchType.IDENTIFIER);
        form.setSearchValue(value);
        return form;
    }
}
