package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IUpdate;
import ca.uhn.fhir.rest.gclient.IUpdateExecutable;
import ca.uhn.fhir.rest.gclient.IUpdateTyped;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Reference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.service.FhirFacilityOrganizationServiceImpl.FacilityState;
import org.openelisglobal.dataexchange.fhir.service.FhirFacilityOrganizationServiceImpl.SyncOutcome;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.ThisLaboratoryService;
import org.openelisglobal.security.DaemonContextExecutor;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class FhirFacilityOrganizationServiceImplTest {

    private FhirFacilityOrganizationServiceImpl service;
    private FhirConfig fhirConfig;
    private FhirUtil fhirUtil;
    private ThisLaboratoryService thisLaboratoryService;
    private OrganizationService organizationService;
    private DaemonContextExecutor daemonContextExecutor;
    private DefaultConfigurationProperties configurationProperties;
    private LocalizationService localizationService;
    private Object previousFactory;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        configurationProperties = mock(DefaultConfigurationProperties.class);
        when(configurationProperties.getPropertyValue(Property.BANNER_TEXT)).thenReturn("");
        when(mockFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);
        ReflectionTestUtils.setField(SpringContext.class, "factory", mockFactory);

        service = new FhirFacilityOrganizationServiceImpl();
        fhirConfig = mock(FhirConfig.class);
        fhirUtil = mock(FhirUtil.class);
        localizationService = mock(LocalizationService.class);
        thisLaboratoryService = mock(ThisLaboratoryService.class);
        organizationService = mock(OrganizationService.class);
        daemonContextExecutor = mock(DaemonContextExecutor.class);

        when(fhirConfig.getOeFhirSystem()).thenReturn("http://openelis-global.org");
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("");
        when(fhirConfig.getRemoteStorePaths()).thenReturn(new String[0]);

        doAnswer(invocation -> {
            Runnable action = invocation.getArgument(0);
            action.run();
            return null;
        }).when(daemonContextExecutor).executeAsDaemon(any(Runnable.class));

        when(organizationService.save(any(org.openelisglobal.organization.valueholder.Organization.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ReflectionTestUtils.setField(service, "fhirConfig", fhirConfig);
        ReflectionTestUtils.setField(service, "fhirUtil", fhirUtil);
        ReflectionTestUtils.setField(service, "localizationService", localizationService);
        ReflectionTestUtils.setField(service, "thisLaboratoryService", thisLaboratoryService);
        ReflectionTestUtils.setField(service, "organizationService", organizationService);
        ReflectionTestUtils.setField(service, "daemonContextExecutor", daemonContextExecutor);
        ReflectionTestUtils.setField(service, "configuredFacilityId", "FAC-001");
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    private FacilityState initializedState(String uuid, String id, String name) {
        Organization org = new Organization();
        org.setId(uuid);
        org.setName(name);
        Reference ref = new Reference("Organization/" + uuid);
        ref.setDisplay(name);
        return new FacilityState(org, uuid, id, ref);
    }

    private IGenericClient mockUpdateClient(RuntimeException failure) {
        IGenericClient client = mock(IGenericClient.class);
        IUpdate update = mock(IUpdate.class);
        IUpdateTyped typed = mock(IUpdateTyped.class);
        IUpdateExecutable executable = typed;

        when(client.update()).thenReturn(update);
        when(update.resource(any(Organization.class))).thenReturn(typed);
        if (failure != null) {
            when(executable.execute()).thenThrow(failure);
        }
        return client;
    }

    @Test
    public void generateFacilityOrganization_doesNotMutateCanonicalState() {
        UUID canonicalUuid = UUID.randomUUID();
        org.openelisglobal.organization.valueholder.Organization dbOrg = new org.openelisglobal.organization.valueholder.Organization();
        dbOrg.setId("1");
        dbOrg.setFhirUuid(canonicalUuid);
        when(thisLaboratoryService.find()).thenReturn(dbOrg);

        service.initialize();

        String beforeUuid = service.getFacilityUuid();
        String beforeId = service.getFacilityId();
        Reference beforeRef = service.getFacilityOrganizationReference();
        Organization beforeOrg = service.getFacilityOrganization().orElseThrow();

        Organization generated = service.generateFacilityOrganization();

        assertNotNull(generated);
        assertNotEquals(beforeUuid, generated.getIdElement().getIdPart());
        assertEquals(canonicalUuid.toString(), service.getFacilityUuid());
        assertEquals(beforeId, service.getFacilityId());
        assertEquals(beforeRef.getReference(), service.getFacilityOrganizationReference().getReference());
        assertEquals(beforeOrg, service.getFacilityOrganization().orElseThrow());
    }

    @Test
    public void getFacilityOrganizationReference_returnsDefensiveCopy() {
        UUID canonicalUuid = UUID.randomUUID();
        org.openelisglobal.organization.valueholder.Organization dbOrg = new org.openelisglobal.organization.valueholder.Organization();
        dbOrg.setId("1");
        dbOrg.setFhirUuid(canonicalUuid);
        when(thisLaboratoryService.find()).thenReturn(dbOrg);

        service.initialize();

        Reference ref = service.getFacilityOrganizationReference();
        ref.setReference("Organization/mutated");
        ref.setDisplay("Mutated");

        Reference fresh = service.getFacilityOrganizationReference();
        assertEquals("Organization/" + canonicalUuid, fresh.getReference());
        assertEquals("OpenELIS Global", fresh.getDisplay());
    }

    @Test
    public void syncToLocalFhirServer_reportsSkippedSyncedAndFailed() {
        assertEquals(SyncOutcome.SKIPPED, service.syncToLocalFhirServer(null));

        FacilityState state = initializedState(UUID.randomUUID().toString(), "FAC-001", "Lab");
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("");
        assertEquals(SyncOutcome.SKIPPED, service.syncToLocalFhirServer(state));

        when(fhirConfig.getLocalFhirStorePath()).thenReturn("http://local-fhir");
        IGenericClient okClient = mockUpdateClient(null);
        when(fhirUtil.getFhirClient("http://local-fhir")).thenReturn(okClient);
        assertEquals(SyncOutcome.SYNCED, service.syncToLocalFhirServer(state));

        IGenericClient failClient = mockUpdateClient(new RuntimeException("local down"));
        when(fhirUtil.getFhirClient("http://local-fhir")).thenReturn(failClient);
        assertEquals(SyncOutcome.FAILED, service.syncToLocalFhirServer(state));
    }

    @Test
    public void syncToRemoteFhirServers_reportsFailedOnPartialFailure() {
        FacilityState state = initializedState(UUID.randomUUID().toString(), "FAC-001", "Lab");
        when(fhirConfig.getRemoteStorePaths()).thenReturn(new String[0]);
        assertEquals(SyncOutcome.SKIPPED, service.syncToRemoteFhirServers(state));

        when(fhirConfig.getRemoteStorePaths()).thenReturn(new String[] { "  ", "" });
        assertEquals(SyncOutcome.SKIPPED, service.syncToRemoteFhirServers(state));

        IGenericClient r1Ok = mockUpdateClient(null);
        IGenericClient r2Fail = mockUpdateClient(new RuntimeException("remote down"));
        when(fhirConfig.getRemoteStorePaths()).thenReturn(new String[] { "http://r1", "http://r2" });
        when(fhirUtil.getFhirClient("http://r1")).thenReturn(r1Ok);
        when(fhirUtil.getFhirClient("http://r2")).thenReturn(r2Fail);
        assertEquals(SyncOutcome.FAILED, service.syncToRemoteFhirServers(state));

        IGenericClient r2Ok = mockUpdateClient(null);
        when(fhirUtil.getFhirClient("http://r2")).thenReturn(r2Ok);
        assertEquals(SyncOutcome.SYNCED, service.syncToRemoteFhirServers(state));
    }

    @Test
    public void syncToOpenElisDb_reportsSkippedSyncedAndFailed() {
        assertEquals(SyncOutcome.SKIPPED, service.syncToOpenElisDb(null));

        FacilityState state = initializedState(UUID.randomUUID().toString(), "FAC-001", "Lab");
        when(thisLaboratoryService.find()).thenReturn(null);
        assertEquals(SyncOutcome.SYNCED, service.syncToOpenElisDb(state));

        when(organizationService.save(any(org.openelisglobal.organization.valueholder.Organization.class)))
                .thenThrow(new RuntimeException("db down"));
        assertEquals(SyncOutcome.FAILED, service.syncToOpenElisDb(state));
    }

    @Test
    public void refreshName_returnsFalseWhenUninitializedOrUnchanged() {
        assertFalse(service.refreshName());

        UUID canonicalUuid = UUID.randomUUID();
        org.openelisglobal.organization.valueholder.Organization dbOrg = new org.openelisglobal.organization.valueholder.Organization();
        dbOrg.setId("1");
        dbOrg.setFhirUuid(canonicalUuid);
        when(thisLaboratoryService.find()).thenReturn(dbOrg);

        service.initialize();
        assertFalse(service.refreshName());
        assertTrue(service.getFacilityOrganization().isPresent());
        assertEquals(canonicalUuid.toString(), service.getFacilityUuid());

        when(configurationProperties.getPropertyValue(Property.BANNER_TEXT)).thenReturn("banner-1");
        when(localizationService.getLocalizedValueById("banner-1")).thenReturn("National Reference Lab");
        assertTrue(service.refreshName());
        assertEquals("National Reference Lab", service.getFacilityOrganization().orElseThrow().getName());
        assertEquals("National Reference Lab", service.getFacilityOrganizationReference().getDisplay());
        assertEquals(canonicalUuid.toString(), service.getFacilityUuid());
    }

    @Test
    public void concurrentReadersObserveConsistentSnapshotDuringInitialize() throws Exception {
        UUID canonicalUuid = UUID.randomUUID();
        org.openelisglobal.organization.valueholder.Organization dbOrg = new org.openelisglobal.organization.valueholder.Organization();
        dbOrg.setId("1");
        dbOrg.setFhirUuid(canonicalUuid);
        when(thisLaboratoryService.find()).thenReturn(dbOrg);

        service.initialize();

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean mismatch = new AtomicBoolean(false);
        try {
            Future<?> writer = pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < 200; i++) {
                        UUID nextUuid = UUID.randomUUID();
                        dbOrg.setFhirUuid(nextUuid);
                        service.initialize();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            Future<?> reader = pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < 500; i++) {
                        FacilityState state = ((java.util.concurrent.atomic.AtomicReference<FacilityState>) ReflectionTestUtils
                                .getField(service, "stateRef")).get();
                        if (state == null
                                || !state.uuid().equals(state.organization().getIdElement().getIdPart())
                                || !("Organization/" + state.uuid()).equals(state.reference().getReference())) {
                            mismatch.set(true);
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            start.countDown();
            writer.get();
            reader.get();
        } finally {
            pool.shutdownNow();
        }

        assertFalse("Concurrent reader observed mismatched FacilityState", mismatch.get());
    }
}
