package org.openelisglobal.patient.merge.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Patient.LinkType;
import org.hl7.fhir.r4.model.Resource;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.patient.dao.PatientDAO;

/**
 * Unit tests for FhirPatientLinkServiceImpl. Tests FHIR Patient.link updates
 * during patient merge operations (FR-016, FR-017).
 */
@RunWith(MockitoJUnitRunner.class)
public class FhirPatientLinkServiceImplTest {

    @Mock
    private FhirPersistanceService fhirPersistanceService;

    @Mock
    private PatientDAO patientDAO;

    @InjectMocks
    private FhirPatientLinkServiceImpl fhirPatientLinkService;

    private Patient primaryFhirPatient;
    private Patient mergedFhirPatient;
    private org.openelisglobal.patient.valueholder.Patient primaryPatient;
    private org.openelisglobal.patient.valueholder.Patient mergedPatient;

    @Before
    public void setUp() {
        lenient().when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(true);
        lenient().when(fhirPersistanceService.storeReachable()).thenReturn(true);

        // Setup FHIR Patient resources
        primaryFhirPatient = new Patient();
        primaryFhirPatient.setId("primary-fhir-uuid");
        primaryFhirPatient.setActive(true);

        mergedFhirPatient = new Patient();
        mergedFhirPatient.setId("merged-fhir-uuid");
        mergedFhirPatient.setActive(true);

        // Setup OpenELIS Patient valueholders
        primaryPatient = new org.openelisglobal.patient.valueholder.Patient();
        primaryPatient.setId("1");
        primaryPatient.setFhirUuid(java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"));

        mergedPatient = new org.openelisglobal.patient.valueholder.Patient();
        mergedPatient.setId("2");
        mergedPatient.setFhirUuid(java.util.UUID.fromString("00000000-0000-0000-0000-000000000002"));
    }

    /**
     * Test: FR-016 - Primary patient should have link with type "replaces"
     * pointing to merged patient.
     */
    @Test
    public void testUpdatePatientLinks_PrimaryPatientLink_ShouldHaveReplacesType()
            throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid"))
                .thenReturn(Optional.of(mergedFhirPatient));

        // Act
        fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");

        // Assert
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Resource>> captor = ArgumentCaptor.forClass(Map.class);
        verify(fhirPersistanceService, times(1)).updateFhirResourcesInFhirStore(captor.capture());

        Map<String, Resource> updates = captor.getValue();
        assertEquals("Should contain both updated patient resources", 2, updates.size());
        Patient updatedPrimary = (Patient) updates.get("primary-fhir-uuid");
        assertTrue("Primary patient should have at least one link", updatedPrimary.hasLink());
        assertTrue("Primary patient should have link with type REPLACES",
                updatedPrimary.getLink().stream().anyMatch(link -> link.getType() == LinkType.REPLACES));
        assertTrue("Primary patient link should reference merged patient",
                updatedPrimary.getLink().stream()
                        .anyMatch(link -> link.getOther().getReference().contains("merged-fhir-uuid")));
    }

    /**
     * Test: FR-017 - Merged patient should have link with type "replaced-by"
     * pointing to primary patient AND active flag set to false.
     */
    @Test
    public void testUpdatePatientLinks_MergedPatientLink_ShouldHaveReplacedByTypeAndInactive()
            throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid"))
                .thenReturn(Optional.of(mergedFhirPatient));

        // Act
        fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");

        // Assert
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Resource>> captor = ArgumentCaptor.forClass(Map.class);
        verify(fhirPersistanceService, times(1)).updateFhirResourcesInFhirStore(captor.capture());

        Map<String, Resource> updates = captor.getValue();
        assertEquals("Should contain both updated patient resources", 2, updates.size());
        Patient updatedMerged = (Patient) updates.get("merged-fhir-uuid");
        assertTrue("Merged patient should have at least one link", updatedMerged.hasLink());
        assertTrue("Merged patient should have link with type REPLACEDBY",
                updatedMerged.getLink().stream().anyMatch(link -> link.getType() == LinkType.REPLACEDBY));
        assertTrue("Merged patient link should reference primary patient",
                updatedMerged.getLink().stream()
                        .anyMatch(link -> link.getOther().getReference().contains("primary-fhir-uuid")));
        assertFalse("Merged patient should be marked as inactive (active=false)", updatedMerged.getActive());
    }

    /**
     * Test: Should throw exception if primary patient FHIR resource not found.
     */
    @Test(expected = FhirLocalPersistingException.class)
    public void testUpdatePatientLinks_PrimaryPatientNotFound_ShouldThrowException()
            throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid")).thenReturn(Optional.empty());

        // Act
        fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");

        // Assert: Exception should be thrown
    }

    /**
     * Test: Should throw exception if merged patient FHIR resource not found.
     */
    @Test(expected = FhirLocalPersistingException.class)
    public void testUpdatePatientLinks_MergedPatientNotFound_ShouldThrowException() throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid")).thenReturn(Optional.empty());

        // Act
        fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");

        // Assert: Exception should be thrown
    }

    /**
     * Test: Should not persist any updates if primary FHIR resource retrieval fails.
     */
    @Test
    public void testUpdatePatientLinks_ResourceRetrievalFails_ShouldNotPersist() throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid")).thenReturn(Optional.empty());

        // Act
        try {
            fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");
        } catch (FhirLocalPersistingException e) {
            // Expected exception
        }

        // Assert
        verify(fhirPersistanceService, never()).updateFhirResourcesInFhirStore(anyMap());
        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any(Patient.class));
    }

    /**
     * Test: Should not persist any updates if merged FHIR resource retrieval fails.
     */
    @Test
    public void testUpdatePatientLinks_MergedResourceRetrievalFails_ShouldNotPersist()
            throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid")).thenReturn(Optional.empty());

        // Act
        try {
            fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");
        } catch (FhirLocalPersistingException e) {
            // Expected exception
        }

        // Assert
        verify(fhirPersistanceService, never()).updateFhirResourcesInFhirStore(anyMap());
        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any(Patient.class));
    }

    /**
     * Test: hasFhirResource() should return true when patient has FHIR UUID.
     */
    @Test
    public void testHasFhirResource_PatientWithFhirUuid_ShouldReturnTrue() {
        // Arrange
        when(patientDAO.getData("1")).thenReturn(primaryPatient);

        // Act
        boolean result = fhirPatientLinkService.hasFhirResource("1");

        // Assert
        assertTrue("Should return true when patient has FHIR UUID", result);
    }

    /**
     * Test: hasFhirResource() should return false when patient has no FHIR UUID.
     */
    @Test
    public void testHasFhirResource_PatientWithoutFhirUuid_ShouldReturnFalse() {
        // Arrange
        org.openelisglobal.patient.valueholder.Patient patientWithoutFhir = new org.openelisglobal.patient.valueholder.Patient();
        patientWithoutFhir.setId("3");
        patientWithoutFhir.setFhirUuid(null);
        when(patientDAO.getData("3")).thenReturn(patientWithoutFhir);

        // Act
        boolean result = fhirPatientLinkService.hasFhirResource("3");

        // Assert
        assertFalse("Should return false when patient has no FHIR UUID", result);
    }

    /**
     * Test: hasFhirResource() should return false when patient not found.
     */
    @Test
    public void testHasFhirResource_PatientNotFound_ShouldReturnFalse() {
        // Arrange
        when(patientDAO.getData(anyString())).thenReturn(null);

        // Act
        boolean result = fhirPatientLinkService.hasFhirResource("999");

        // Assert
        assertFalse("Should return false when patient not found", result);
    }

    /**
     * Test: Bidirectional links - both patients should reference each other.
     */
    @Test
    public void testUpdatePatientLinks_BidirectionalLinks_BothPatientsShouldReferenceEachOther()
            throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid"))
                .thenReturn(Optional.of(mergedFhirPatient));

        // Act
        fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");

        // Assert
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Resource>> captor = ArgumentCaptor.forClass(Map.class);
        verify(fhirPersistanceService, times(1)).updateFhirResourcesInFhirStore(captor.capture());

        Map<String, Resource> updates = captor.getValue();
        assertEquals("Should preserve primary-then-merged insertion order",
                List.of("primary-fhir-uuid", "merged-fhir-uuid"), new ArrayList<>(updates.keySet()));

        Patient updatedPrimary = (Patient) updates.get("primary-fhir-uuid");
        Patient updatedMerged = (Patient) updates.get("merged-fhir-uuid");

        // Verify bidirectional links
        String primaryLinkRef = updatedPrimary.getLinkFirstRep().getOther().getReference();
        String mergedLinkRef = updatedMerged.getLinkFirstRep().getOther().getReference();

        assertTrue("Primary patient should reference merged patient", primaryLinkRef.contains("merged-fhir-uuid"));
        assertTrue("Merged patient should reference primary patient", mergedLinkRef.contains("primary-fhir-uuid"));
        assertFalse("Merged patient should be marked as inactive", updatedMerged.getActive());
    }

    @Test
    public void testValidateFhirPatientResources_StoreNotConfigured_ShouldReturnNoErrors() {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(false);

        List<String> errors = fhirPatientLinkService.validateFhirPatientResources("primary-fhir-uuid",
                "merged-fhir-uuid");

        assertTrue("Should skip validation when no local FHIR store is configured", errors.isEmpty());
        verify(fhirPersistanceService, never()).storeReachable();
        verify(fhirPersistanceService, never()).getPatientByUuid(anyString());
    }

    @Test
    public void testValidateFhirPatientResources_StoreUnreachable_ShouldReturnError() {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(true);
        when(fhirPersistanceService.storeReachable()).thenReturn(false);

        List<String> errors = fhirPatientLinkService.validateFhirPatientResources("primary-fhir-uuid",
                "merged-fhir-uuid");

        assertEquals("Should return a single unreachable error", 1, errors.size());
        assertTrue("Error should mention unreachable store", errors.get(0).toLowerCase().contains("unreachable"));
        verify(fhirPersistanceService, never()).getPatientByUuid(anyString());
    }

    @Test
    public void testValidateFhirPatientResources_PrimaryMissing_ShouldReturnError() {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(true);
        when(fhirPersistanceService.storeReachable()).thenReturn(true);
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid")).thenReturn(Optional.empty());
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid"))
                .thenReturn(Optional.of(mergedFhirPatient));

        List<String> errors = fhirPatientLinkService.validateFhirPatientResources("primary-fhir-uuid",
                "merged-fhir-uuid");

        assertEquals("Should return error for missing primary resource", 1, errors.size());
        assertTrue("Error should identify missing primary FHIR Patient resource",
                errors.get(0).contains("Primary patient FHIR resource not found")
                        && errors.get(0).contains("primary-fhir-uuid"));
    }

    @Test
    public void testValidateFhirPatientResources_MergedMissing_ShouldReturnError() {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(true);
        when(fhirPersistanceService.storeReachable()).thenReturn(true);
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid")).thenReturn(Optional.empty());

        List<String> errors = fhirPatientLinkService.validateFhirPatientResources("primary-fhir-uuid",
                "merged-fhir-uuid");

        assertEquals("Should return error for missing merged resource", 1, errors.size());
        assertTrue("Error should identify missing merged FHIR Patient resource",
                errors.get(0).contains("Merged patient FHIR resource not found")
                        && errors.get(0).contains("merged-fhir-uuid"));
    }

    @Test
    public void testValidateFhirPatientResources_BothPresent_ShouldReturnNoErrors() {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(true);
        when(fhirPersistanceService.storeReachable()).thenReturn(true);
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid"))
                .thenReturn(Optional.of(mergedFhirPatient));

        List<String> errors = fhirPatientLinkService.validateFhirPatientResources("primary-fhir-uuid",
                "merged-fhir-uuid");

        assertTrue("Should return no errors when both FHIR resources exist", errors.isEmpty());
    }

    /**
     * Test: validateFhirResourcesExist() should succeed when both FHIR resources
     * exist.
     */
    @Test
    public void testValidateFhirResourcesExist_BothExist_ShouldPass() throws FhirLocalPersistingException {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid"))
                .thenReturn(Optional.of(mergedFhirPatient));

        // Act
        fhirPatientLinkService.validateFhirResourcesExist("primary-fhir-uuid", "merged-fhir-uuid");

        // Assert
        verify(fhirPersistanceService).getPatientByUuid("primary-fhir-uuid");
        verify(fhirPersistanceService).getPatientByUuid("merged-fhir-uuid");
        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any(Patient.class));
    }

    /**
     * Test: validateFhirResourcesExist() should throw when primary patient FHIR
     * resource is missing.
     */
    @Test
    public void testValidateFhirResourcesExist_PrimaryMissing_ShouldThrowException() {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid")).thenReturn(Optional.empty());

        // Act & Assert
        try {
            fhirPatientLinkService.validateFhirResourcesExist("primary-fhir-uuid", "merged-fhir-uuid");
            fail("Expected FhirLocalPersistingException for missing primary FHIR resource");
        } catch (FhirLocalPersistingException e) {
            assertTrue("Error message should indicate primary patient FHIR resource not found",
                    e.getMessage().contains("Primary patient FHIR resource not found"));
        }
    }

    /**
     * Test: validateFhirResourcesExist() should throw when merged patient FHIR
     * resource is missing.
     */
    @Test
    public void testValidateFhirResourcesExist_MergedMissing_ShouldThrowException() {
        // Arrange
        when(fhirPersistanceService.getPatientByUuid("primary-fhir-uuid"))
                .thenReturn(Optional.of(primaryFhirPatient));
        when(fhirPersistanceService.getPatientByUuid("merged-fhir-uuid")).thenReturn(Optional.empty());

        // Act & Assert
        try {
            fhirPatientLinkService.validateFhirResourcesExist("primary-fhir-uuid", "merged-fhir-uuid");
            fail("Expected FhirLocalPersistingException for missing merged FHIR resource");
        } catch (FhirLocalPersistingException e) {
            assertTrue("Error message should indicate merged patient FHIR resource not found",
                    e.getMessage().contains("Merged patient FHIR resource not found"));
        }
    }

    @Test
    public void testValidateFhirResourcesExist_StoreNotConfigured_ShouldSkipWithoutQuerying()
            throws FhirLocalPersistingException {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(false);

        fhirPatientLinkService.validateFhirResourcesExist("primary-fhir-uuid", "merged-fhir-uuid");

        verify(fhirPersistanceService, never()).storeReachable();
        verify(fhirPersistanceService, never()).getPatientByUuid(anyString());
    }

    @Test
    public void testValidateFhirResourcesExist_StoreUnreachable_ShouldThrowException() {
        when(fhirPersistanceService.storeReachable()).thenReturn(false);

        try {
            fhirPatientLinkService.validateFhirResourcesExist("primary-fhir-uuid", "merged-fhir-uuid");
            fail("Expected FhirLocalPersistingException when local FHIR store is unreachable");
        } catch (FhirLocalPersistingException e) {
            assertTrue("Error message should mention unreachable FHIR store",
                    e.getMessage().toLowerCase().contains("unreachable")
                            && e.getMessage().toLowerCase().contains("fhir"));
        }
        verify(fhirPersistanceService, never()).getPatientByUuid(anyString());
    }

    @Test
    public void testUpdatePatientLinks_StoreNotConfigured_ShouldNoOp() throws FhirLocalPersistingException {
        when(fhirPersistanceService.isFhirStoreConfigured()).thenReturn(false);

        fhirPatientLinkService.updatePatientLinks("1", "2", "primary-fhir-uuid", "merged-fhir-uuid");

        verify(fhirPersistanceService, never()).storeReachable();
        verify(fhirPersistanceService, never()).getPatientByUuid(anyString());
        verify(fhirPersistanceService, never()).updateFhirResourcesInFhirStore(anyMap());
        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any(Patient.class));
    }
}
