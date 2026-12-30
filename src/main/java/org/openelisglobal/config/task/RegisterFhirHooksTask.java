package org.openelisglobal.config.task;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ca.uhn.fhir.util.HapiExtensions;
import jakarta.annotation.PostConstruct;
import java.net.URI;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.Bundle.BundleEntryRequestComponent;
import org.hl7.fhir.r4.model.Bundle.BundleType;
import org.hl7.fhir.r4.model.Bundle.HTTPVerb;
import org.hl7.fhir.r4.model.Narrative;
import org.hl7.fhir.r4.model.Narrative.NarrativeStatus;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.Subscription;
import org.hl7.fhir.r4.model.Subscription.SubscriptionChannelComponent;
import org.hl7.fhir.r4.model.Subscription.SubscriptionChannelType;
import org.hl7.fhir.r4.model.Subscription.SubscriptionStatus;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.itech.fhir.dataexport.core.model.DataExportTask;
import org.itech.fhir.dataexport.core.service.DataExportTaskService;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RegisterFhirHooksTask {

    @Value("${org.openelisglobal.fhir.subscriber}")
    private Optional<String> fhirSubscriber;

    @Value("${org.openelisglobal.fhir.subscriber.allowHTTP:false}")
    private Boolean allowHTTP;

    @Value("${org.openelisglobal.fhir.subscriber.resources}")
    private String[] fhirSubscriptionResources;

    @Value("${org.openelisglobal.fhirstore.uri}")
    private String localFhirStorePath;

    @Value("${org.openelisglobal.fhir.subscriber.backup.interval:5}")
    private Integer backupInterval;

    @Value("${org.openelisglobal.fhir.subscriber.backup.timeout:60}")
    private Integer backupTimeout;

    private static String fhirSubscriptionIdPrefix = "consolidatedServerSubscription";

    @Autowired
    FhirContext fhirContext;
    @Autowired
    private FhirUtil fhirUtil;

    @Autowired
    private DataExportTaskService dataExportTaskService;

    @PostConstruct
    public void startTask() {
        if (!fhirSubscriber.isPresent() || GenericValidator.isBlankOrNull(fhirSubscriber.get())) {
            return;
        }
        // Registration and the scheduled exporter consume the same configured URL.
        // Never rewrite it here: that would secure only the subscription path.
        URI subscriber;
        try {
            subscriber = URI.create(fhirSubscriber.get());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("FHIR subscriber must be an absolute HTTPS URL");
        }
        boolean https = "https".equalsIgnoreCase(subscriber.getScheme());
        boolean permittedHttp = Boolean.TRUE.equals(allowHTTP) && "http".equalsIgnoreCase(subscriber.getScheme());
        if ((!https && !permittedHttp) || subscriber.getHost() == null || subscriber.getUserInfo() != null
                || subscriber.getFragment() != null || subscriber.getQuery() != null) {
            throw new IllegalArgumentException(
                    "FHIR subscriber must be an absolute HTTPS URL without credentials, query or fragment. "
                            + "HTTP requires org.openelisglobal.fhir.subscriber.allowHTTP=true for isolated testing.");
        }
        if (GenericValidator.isBlankOrNull(localFhirStorePath)) {
            return;
        }

        try {
            registerSubscriptions();
        } catch (BaseServerResponseException | DataFormatException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "startTask",
                    "the FHIR subscriptions for " + fhirSubscriber.get() + " could not be registered on the local FHIR"
                            + " store " + localFhirStorePath + " (" + describe(e) + "). OpenELIS starts without them;"
                            + " the scheduled export to the subscriber still runs. Restart once the store answers.");
            LogEvent.logError(e);
        }

        DataExportTask dataExportTask = dataExportTaskService.getDAO().findByEndpoint(fhirSubscriber.get())
                .orElse(new DataExportTask());
        Map<String, String> headers = new HashMap<>();
        headers.put("Server-Name", ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName));
        headers.put("Server-Code", ConfigurationProperties.getInstance().getPropertyValue(Property.SiteCode));

        dataExportTask.setFhirResources(Arrays.asList(fhirSubscriptionResources).stream().map(ResourceType::fromCode)
                .collect(Collectors.toList()));
        dataExportTask.setHeaders(headers);
        dataExportTask.setMaxDataExportInterval(backupInterval); // minutes
        dataExportTask.setDataRequestAttemptTimeout(backupTimeout); // seconds // currently unused
        dataExportTask.setEndpoint(fhirSubscriber.get());
        dataExportTaskService.getDAO().save(dataExportTask);
    }

    /**
     * Replaces this server's subscriptions on the local FHIR store. A store that
     * answers an error or cannot be reached throws, and the caller logs it: the
     * subscriptions are a push optimisation over the scheduled export, so they must
     * never keep OpenELIS from starting.
     */
    private void registerSubscriptions() {
        IGenericClient fhirClient = fhirUtil.getFhirClient(localFhirStorePath);

        removeOldSubscription();

        Bundle subscriptionBundle = new Bundle();
        subscriptionBundle.setType(BundleType.TRANSACTION);

        for (String fhirSubscriptionResource : fhirSubscriptionResources) {
            ResourceType resourceType = ResourceType.fromCode(fhirSubscriptionResource);
            Subscription subscription = createSubscriptionForResource(resourceType);
            BundleEntryComponent bundleEntry = new BundleEntryComponent();
            bundleEntry.setResource(subscription);
            bundleEntry.setRequest(new BundleEntryRequestComponent().setMethod(HTTPVerb.PUT).setUrl(
                    ResourceType.Subscription.name() + "/" + createSubscriptionIdForResourceType(resourceType)));

            subscriptionBundle.addEntry(bundleEntry);
        }
        Bundle returnedBundle = fhirClient.transaction().withBundle(subscriptionBundle).encodedJson().execute();
        LogEvent.logDebug(this.getClass().getSimpleName(), "registerSubscriptions",
                "subscription bundle returned:\n" + fhirContext.newJsonParser().encodeResourceToString(returnedBundle));
    }

    private static String describe(RuntimeException e) {
        if (e instanceof BaseServerResponseException && ((BaseServerResponseException) e).getStatusCode() > 0) {
            return "HTTP " + ((BaseServerResponseException) e).getStatusCode() + ": " + e.getMessage();
        }
        return e.getMessage();
    }

    private void removeOldSubscription() {
        IGenericClient fhirClient = fhirUtil.getFhirClient(localFhirStorePath);

        Bundle deleteTransactionBundle = new Bundle();
        deleteTransactionBundle.setType(BundleType.TRANSACTION);
        for (ResourceType resourceType : ResourceType.values()) {
            Bundle responseBundle = (Bundle) fhirClient.search().forResource(Subscription.class)
                    .where(Subscription.RES_ID.exactly().code(createSubscriptionIdForResourceType(resourceType)))
                    .execute();
            if (responseBundle.hasEntry()) {
                BundleEntryComponent bundleEntry = new BundleEntryComponent();
                bundleEntry.setRequest(new BundleEntryRequestComponent().setMethod(HTTPVerb.DELETE).setUrl(
                        ResourceType.Subscription.name() + "/" + createSubscriptionIdForResourceType(resourceType)));

                deleteTransactionBundle.addEntry(bundleEntry);
            }
        }
        Bundle returnedBundle = fhirClient.transaction().withBundle(deleteTransactionBundle).encodedJson().execute();
        LogEvent.logTrace(this.getClass().getSimpleName(), "removeOldSubscription",
                "delete old bundle returned:\n" + fhirContext.newJsonParser().encodeResourceToString(returnedBundle));
    }

    private String createSubscriptionIdForResourceType(ResourceType resourceType) {
        return fhirSubscriptionIdPrefix + resourceType.toString();
    }

    /**
     * A rest-hook subscription forwarding every create and update of the resource
     * type to the subscriber. The store sends the latest version without its
     * version id: a PUT carrying the local version id reads as "update only if this
     * is your current version", and the subscriber numbers its own history, so
     * every update after the first was refused with 409 and only arrived with the
     * next scheduled export (OGC-1239: a validated result stayed preliminary at the
     * EMR until then). Taking the latest version also keeps a retried older version
     * from overwriting a newer one.
     */
    private Subscription createSubscriptionForResource(ResourceType resourceType) {
        Subscription subscription = new Subscription();
        subscription.setText(new Narrative().setStatus(NarrativeStatus.GENERATED).setDiv(new XhtmlNode(NodeType.Text)));
        subscription.setStatus(SubscriptionStatus.REQUESTED);
        subscription
                .setReason("bulk subscription to detect any Creates or Updates to resources of type " + resourceType);

        SubscriptionChannelComponent channel = new SubscriptionChannelComponent();
        channel.setType(SubscriptionChannelType.RESTHOOK).setEndpoint(fhirSubscriber.get());
        channel.addHeader("Server-Name: " + ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName));
        channel.addHeader("Server-Code: " + ConfigurationProperties.getInstance().getPropertyValue(Property.SiteCode));
        channel.setPayload("application/fhir+json");
        channel.addExtension(HapiExtensions.EXT_SUBSCRIPTION_RESTHOOK_STRIP_VERSION_IDS, new BooleanType(true));
        channel.addExtension(HapiExtensions.EXT_SUBSCRIPTION_RESTHOOK_DELIVER_LATEST_VERSION, new BooleanType(true));
        subscription.setChannel(channel);

        subscription.setCriteria(createCriteriaString(resourceType));
        return subscription;
    }

    private String createCriteriaString(ResourceType resourceType) {
        return resourceType.name() + "?";
    }
}
