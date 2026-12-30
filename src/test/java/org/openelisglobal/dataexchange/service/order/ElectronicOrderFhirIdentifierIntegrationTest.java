package org.openelisglobal.dataexchange.service.order;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ICriterion;
import ca.uhn.fhir.rest.gclient.ICriterionInternal;
import ca.uhn.fhir.rest.gclient.IQuery;
import ca.uhn.fhir.rest.gclient.IUntypedQuery;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.order.form.ElectronicOrderViewForm;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class ElectronicOrderFhirIdentifierIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private ElectronicOrderService electronicOrderService;
    @Autowired
    private FhirConfig fhirConfig;
    @Autowired
    private FhirUtil fhirUtil;

    @Before
    public void loadOrders() throws Exception {
        executeDataSetWithStateManagement("testdata/electronic-order.xml");
    }

    @After
    public void clearStoreStubs() {
        reset(fhirConfig, fhirUtil);
    }

    @Test
    public void identifierSearch_findsLocalOrderThroughItsFhirServiceRequest() {
        String store = "https://fhir.example.invalid/fhir";
        IGenericClient client = mock(IGenericClient.class);
        IUntypedQuery<?> search = mock(IUntypedQuery.class);
        IQuery<?> query = mock(IQuery.class);
        IQuery<Bundle> bundleQuery = mock(IQuery.class);
        ServiceRequest request = new ServiceRequest();
        request.setId("ServiceRequest/EXT654321");
        request.addIdentifier().setValue("REQ-3943");
        Bundle matches = new Bundle();
        matches.addEntry().setResource(request);
        when(fhirConfig.getLocalFhirStorePath()).thenReturn(store);
        when(fhirUtil.getFhirClient(store)).thenReturn(client);
        doReturn(search).when(client).search();
        doReturn(query).when(search).forResource(ServiceRequest.class);
        doReturn(query).when(query)
                .where(argThat((ICriterion<?> criterion) -> criterion instanceof ICriterionInternal parameter
                        && "identifier".equals(parameter.getParameterName())
                        && "REQ-3943".equals(parameter.getParameterValue(FhirContext.forR4Cached()))));
        doReturn(bundleQuery).when(query).returnBundle(Bundle.class);
        when(bundleQuery.execute()).thenReturn(matches);
        ElectronicOrderViewForm form = new ElectronicOrderViewForm();
        form.setSearchType(ElectronicOrderViewForm.SearchType.IDENTIFIER);
        form.setSearchValue("REQ-3943");

        List<ElectronicOrder> orders = electronicOrderService.searchForElectronicOrders(form);

        assertEquals(List.of("2"), orders.stream().map(ElectronicOrder::getId).toList());
    }
}
