package org.openelisglobal.dataexchange.order;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ICriterion;
import ca.uhn.fhir.rest.gclient.ICriterionInternal;
import ca.uhn.fhir.rest.gclient.IQuery;
import ca.uhn.fhir.rest.gclient.IUntypedQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Specimen;
import org.hl7.fhir.r4.model.Task;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.dataexchange.order.ElectronicOrderRequests.Found;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;

/**
 * The request behind an electronic order is found whatever the sender numbers
 * its orders with (OGC-1239 R87): an EMR's order number is its own identifier,
 * rarely the request's resource id.
 */
public class ElectronicOrderRequestsTest {

    private static final String EMR_ORDERS = "http://example-emr.org/lab-order";
    private static final String ORDER = "QA1239-R88B";

    @Test
    public void theSendersOrderNumberIsSearchedAsAnIdentifierInAnySystem() {
        IGenericClient client = mock(IGenericClient.class);
        @SuppressWarnings("unchecked")
        IUntypedQuery<IBaseBundle> search = mock(IUntypedQuery.class);
        @SuppressWarnings("unchecked")
        IQuery<IBaseBundle> where = mock(IQuery.class);
        when(client.search()).thenReturn(search);
        when(search.forResource(ServiceRequest.class)).thenReturn(where);
        when(where.where(any(ICriterion.class))).thenReturn(where);
        when(where.include(any())).thenReturn(where);
        when(where.execute()).thenReturn(new Bundle());
        ArgumentCaptor<ICriterion> criterion = ArgumentCaptor.forClass(ICriterion.class);

        new ElectronicOrderRequests().requestsWithIdentifier(client, ORDER);

        verify(where).where(criterion.capture());
        ICriterionInternal searched = (ICriterionInternal) criterion.getValue();
        assertEquals("identifier", searched.getParameterName());
        assertEquals("an EMR numbers orders in its own system, not the remote store's", ORDER,
                searched.getParameterValue(FhirContext.forR4Cached()));
    }

    @Test
    public void anOrderNumberThatIsNotTheRequestIdFindsTheRequestByItsIdentifier() {
        Found found = storeAnswering(
                Map.of(ORDER, bundle(request("83b064f2", ORDER, "ca98d3e7"), specimen("ca98d3e7"))), Map.of())
                .find(null, ORDER, importedFrom("83b064f2")).orElseThrow();

        assertEquals("83b064f2", found.request().getIdElement().getIdPart());
        assertEquals("ca98d3e7", found.specimen().getIdElement().getIdPart());
    }

    @Test
    public void aSenderUsingTheRequestIdAsOrderNumberIsStillFound() {
        Found found = storeAnswering(Map.of(),
                Map.of("QA1239-R87S", bundle(request("QA1239-R87S", "QA1239-R87S", null))))
                .find(null, "QA1239-R87S", importedFrom("QA1239-R87S")).orElseThrow();

        assertEquals("QA1239-R87S", found.request().getIdElement().getIdPart());
        assertNull(found.specimen());
    }

    @Test
    public void aRequestWithoutTheNumberIsFoundThroughTheTaskTheOrderCameFrom() {
        Found found = storeAnswering(Map.of(), Map.of("83b064f2", bundle(request("83b064f2", "OTHER-NUMBER", null))))
                .find(null, ORDER, importedFrom("83b064f2")).orElseThrow();

        assertEquals("83b064f2", found.request().getIdElement().getIdPart());
    }

    @Test
    public void twoRequestsWithTheSameNumberResolveToTheOneTheImportedTaskIsBasedOn() {
        Found found = storeAnswering(Map.of(ORDER,
                bundle(request("from-this-sender", ORDER, "s-1"), request("from-another-sender", ORDER, "s-2"),
                        specimen("s-1"), specimen("s-2"))),
                Map.of()).find(null, ORDER, importedFrom("from-this-sender")).orElseThrow();

        assertEquals("from-this-sender", found.request().getIdElement().getIdPart());
        assertEquals("s-1", found.specimen().getIdElement().getIdPart());
    }

    @Test
    public void theSearchStopsAtTheFirstThatFindsTheRequest() {
        List<String> searched = new ArrayList<>();
        ElectronicOrderRequests requests = new ElectronicOrderRequests() {
            @Override
            protected Bundle requestsWithIdentifier(IGenericClient client, String orderNumber) {
                searched.add("identifier " + orderNumber);
                return bundle(request("83b064f2", ORDER, null));
            }

            @Override
            protected Bundle requestsWithId(IGenericClient client, String requestId) {
                searched.add("id " + requestId);
                return new Bundle();
            }
        };

        requests.find(null, ORDER, importedFrom("83b064f2")).orElseThrow();

        assertEquals(List.of("identifier " + ORDER), searched);
    }

    @Test
    public void anOrderWhoseRequestIsNowhereFindsNothing() {
        Optional<Found> found = storeAnswering(Map.of(), Map.of()).find(null, ORDER, importedFrom("gone"));

        assertFalse(found.isPresent());
    }

    private static ElectronicOrderRequests storeAnswering(Map<String, Bundle> byIdentifier, Map<String, Bundle> byId) {
        return new ElectronicOrderRequests() {
            @Override
            protected Bundle requestsWithIdentifier(IGenericClient client, String orderNumber) {
                return byIdentifier.getOrDefault(orderNumber, new Bundle());
            }

            @Override
            protected Bundle requestsWithId(IGenericClient client, String requestId) {
                return byId.getOrDefault(requestId, new Bundle());
            }
        };
    }

    private static ServiceRequest request(String id, String orderNumber, String specimenId) {
        ServiceRequest request = new ServiceRequest();
        request.setId(id);
        request.addIdentifier(new Identifier().setSystem(EMR_ORDERS).setValue(orderNumber));
        if (specimenId != null) {
            request.addSpecimen(new Reference("Specimen/" + specimenId));
        }
        return request;
    }

    private static Specimen specimen(String id) {
        Specimen specimen = new Specimen();
        specimen.setId(id);
        return specimen;
    }

    private static Bundle bundle(Resource... resources) {
        Bundle bundle = new Bundle();
        for (Resource resource : resources) {
            bundle.addEntry().setResource(resource);
        }
        return bundle;
    }

    private static ElectronicOrder importedFrom(String... requestIds) {
        Task task = new Task();
        task.setId("d441d11f");
        for (String requestId : requestIds) {
            task.addBasedOn(new Reference("ServiceRequest/" + requestId));
        }
        ElectronicOrder order = new ElectronicOrder();
        order.setExternalId(ORDER);
        order.setType(ElectronicOrderType.FHIR);
        order.setData(FhirContext.forR4Cached().newJsonParser().encodeResourceToString(task));
        return order;
    }
}
