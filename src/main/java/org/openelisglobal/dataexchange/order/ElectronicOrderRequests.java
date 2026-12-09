package org.openelisglobal.dataexchange.order;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Specimen;
import org.hl7.fhir.r4.model.Task;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrderType;

/**
 * Finds the ServiceRequest behind an electronic order in the local FHIR store,
 * with its specimen. The order number is the sender's identifier for the
 * request, which is rarely its resource id: an EMR numbers its orders in its
 * own system (OGC-1239 R87: opening such an order gave a blank form behind a
 * NullPointerException, and Incoming Orders listed it as "FHIR resource not
 * found"). The request is looked up by that identifier in any system, then by
 * id for senders that use the same value for both, then through the Task the
 * order was imported from. When several requests carry the number, the one that
 * Task is based on wins. The searches run in that order and stop at the first
 * that finds a request: Incoming Orders looks every row up.
 */
public class ElectronicOrderRequests {

    /** The request an electronic order was placed with, and its specimen if any. */
    public record Found(ServiceRequest request, Specimen specimen) {
    }

    public Optional<Found> find(IGenericClient localFhirClient, String orderNumber, ElectronicOrder order) {
        List<String> basedOn = requestIdsOfImportedTask(order);
        List<Supplier<Bundle>> searches = new ArrayList<>();
        searches.add(() -> requestsWithIdentifier(localFhirClient, orderNumber));
        searches.add(() -> requestsWithId(localFhirClient, orderNumber));
        for (String requestId : basedOn) {
            searches.add(() -> requestsWithId(localFhirClient, requestId));
        }
        for (Supplier<Bundle> search : searches) {
            Bundle bundle = search.get();
            List<ServiceRequest> requests = resourcesOf(bundle, ServiceRequest.class);
            if (requests.isEmpty()) {
                continue;
            }
            ServiceRequest request = requests.stream()
                    .filter(candidate -> basedOn.contains(candidate.getIdElement().getIdPart())).findFirst()
                    .orElse(requests.get(requests.size() - 1));
            return Optional.of(new Found(request, specimenOf(request, requests, bundle)));
        }
        return Optional.empty();
    }

    protected Bundle requestsWithIdentifier(IGenericClient localFhirClient, String orderNumber) {
        return (Bundle) localFhirClient.search().forResource(ServiceRequest.class)
                .where(ServiceRequest.IDENTIFIER.exactly().code(orderNumber)).include(ServiceRequest.INCLUDE_SPECIMEN)
                .execute();
    }

    protected Bundle requestsWithId(IGenericClient localFhirClient, String requestId) {
        return (Bundle) localFhirClient.search().forResource(ServiceRequest.class)
                .where(ServiceRequest.RES_ID.exactly().code(requestId)).include(ServiceRequest.INCLUDE_SPECIMEN)
                .execute();
    }

    /**
     * The specimen the request points to. A specimen in the search result that no
     * request points to is still taken, as before, but never one that belongs to
     * another request carrying the same order number.
     */
    private static Specimen specimenOf(ServiceRequest request, List<ServiceRequest> requests, Bundle bundle) {
        Set<String> ownSpecimens = specimenIds(request);
        Set<String> otherSpecimens = new HashSet<>();
        for (ServiceRequest other : requests) {
            if (other != request) {
                otherSpecimens.addAll(specimenIds(other));
            }
        }
        Specimen unclaimed = null;
        for (Specimen candidate : resourcesOf(bundle, Specimen.class)) {
            String id = candidate.getIdElement().getIdPart();
            if (ownSpecimens.contains(id)) {
                return candidate;
            }
            if (!otherSpecimens.contains(id)) {
                unclaimed = candidate;
            }
        }
        return unclaimed;
    }

    private static Set<String> specimenIds(ServiceRequest request) {
        Set<String> ids = new HashSet<>();
        for (Reference reference : request.getSpecimen()) {
            String id = reference.getReferenceElement().getIdPart();
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static <T extends Resource> List<T> resourcesOf(Bundle bundle, Class<T> type) {
        List<T> resources = new ArrayList<>();
        if (bundle == null) {
            return resources;
        }
        for (BundleEntryComponent entry : bundle.getEntry()) {
            if (type.isInstance(entry.getResource())) {
                resources.add(type.cast(entry.getResource()));
            }
        }
        return resources;
    }

    private List<String> requestIdsOfImportedTask(ElectronicOrder order) {
        List<String> ids = new ArrayList<>();
        if (order == null || order.getType() != ElectronicOrderType.FHIR
                || GenericValidator.isBlankOrNull(order.getData())) {
            return ids;
        }
        try {
            Task imported = FhirContext.forR4Cached().newJsonParser().parseResource(Task.class, order.getData());
            for (Reference reference : imported.getBasedOn()) {
                String id = reference.getReferenceElement().getIdPart();
                if (!GenericValidator.isBlankOrNull(id) && ResourceType.ServiceRequest.name()
                        .equals(reference.getReferenceElement().getResourceType())) {
                    ids.add(id);
                }
            }
        } catch (DataFormatException | ClassCastException e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "requestIdsOfImportedTask",
                    "electronic order " + order.getExternalId() + " does not hold a readable Task");
        }
        return ids;
    }
}
