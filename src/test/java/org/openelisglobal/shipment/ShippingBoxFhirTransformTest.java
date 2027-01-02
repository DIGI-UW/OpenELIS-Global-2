package org.openelisglobal.shipment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.SupplyDelivery;
import org.hl7.fhir.r4.model.SupplyDelivery.SupplyDeliveryStatus;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.shipment.fhir.ShippingBoxFhirTransform;
import org.openelisglobal.shipment.valueholder.BoxState;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Guards that SupplyDelivery.destination carries no Organization ref
 * (R4/HAPI-0931) — UUID goes in an extension.
 */
public class ShippingBoxFhirTransformTest extends BaseWebContextSensitiveTest {

    private static final String EXT_DESTINATION_ORG = "http://openelis.org/fhir/extension/shipment-destination-org";

    @Autowired
    private ShippingBoxFhirTransform shippingBoxFhirTransform;

    @Test
    public void transformToSupplyDelivery_omitsTypeAndPreservesSuppliedItem() {
        UUID orgUuid = UUID.fromString("11111111-2222-3333-4444-555555555555");
        Organization destination = new Organization();
        destination.setOrganizationName("Test Org");
        destination.setFhirUuid(orgUuid);

        ShippingBox box = new ShippingBox();
        box.setId(999997);
        box.setFhirUuid(UUID.randomUUID());
        box.setBoxId("BOX-TEST-0003");
        box.setState(BoxState.SENT);
        box.setDestinationFacility(destination);

        SupplyDelivery result = shippingBoxFhirTransform.transformToSupplyDelivery(box);

        assertFalse(result.hasType());
        assertEquals(SupplyDeliveryStatus.INPROGRESS, result.getStatus());
        assertEquals("BOX-TEST-0003", result.getIdentifierFirstRep().getValue());
        assertEquals("#destination-facility", result.getDestination().getReference());
        assertEquals(orgUuid.toString(), result.getExtensionByUrl(EXT_DESTINATION_ORG).getValue().primitiveValue());
        assertTrue(result.hasSuppliedItem());
        assertEquals(0, result.getSuppliedItem().getQuantity().getValue().intValue());
        assertTrue(result.getSuppliedItem().hasItem());
        assertTrue(result.getSuppliedItem().getItem() instanceof CodeableConcept);
        CodeableConcept containerType = (CodeableConcept) result.getSuppliedItem().getItem();
        assertEquals("http://snomed.info/sct", containerType.getCodingFirstRep().getSystem());
        assertEquals("434711009", containerType.getCodingFirstRep().getCode());
        assertEquals("Specimen container", containerType.getCodingFirstRep().getDisplay());
    }

    @Test
    public void transformToSupplyDelivery_carriesDestinationOrgInExtensionNotReference() {
        UUID orgUuid = UUID.fromString("11111111-2222-3333-4444-555555555555");
        Organization destination = new Organization();
        destination.setOrganizationName("Test Org");
        destination.setFhirUuid(orgUuid);

        ShippingBox box = new ShippingBox();
        box.setId(999999); // non-existent id → no box sample items, isolates destination logic
        box.setFhirUuid(UUID.randomUUID());
        box.setBoxId("BOX-TEST-0001");
        box.setState(BoxState.SENT);
        box.setDestinationFacility(destination);

        SupplyDelivery supplyDelivery = shippingBoxFhirTransform.transformToSupplyDelivery(box);

        assertEquals(SupplyDeliveryStatus.INPROGRESS, supplyDelivery.getStatus());
        assertEquals("BOX-TEST-0001", supplyDelivery.getIdentifierFirstRep().getValue());

        // Never an Organization reference: that is the HAPI-0931 regression. The
        // receiving laboratory travels as a contained Location instead, which is
        // what R4 types destination as.
        assertNotNull(supplyDelivery.getDestination());
        assertEquals("#destination-facility", supplyDelivery.getDestination().getReference());
        assertEquals("Test Org", supplyDelivery.getDestination().getDisplay());

        // org UUID lives in the extension
        Extension destOrgExt = supplyDelivery.getExtensionByUrl(EXT_DESTINATION_ORG);
        assertNotNull("destination-org extension must be present", destOrgExt);
        assertTrue(destOrgExt.getValue() instanceof StringType);
        assertEquals(orgUuid.toString(), ((StringType) destOrgExt.getValue()).getValue());
    }

    @Test
    public void transformToSupplyDelivery_noDestinationExtensionWhenOrgHasNoFhirUuid() {
        Organization destination = new Organization();
        destination.setOrganizationName("Unmatched Org");
        // no fhirUuid set

        ShippingBox box = new ShippingBox();
        box.setId(999998);
        box.setFhirUuid(UUID.randomUUID());
        box.setBoxId("BOX-TEST-0002");
        box.setState(BoxState.SENT);
        box.setDestinationFacility(destination);

        SupplyDelivery supplyDelivery = shippingBoxFhirTransform.transformToSupplyDelivery(box);

        assertEquals("#destination-facility", supplyDelivery.getDestination().getReference());
        assertEquals("Unmatched Org", supplyDelivery.getDestination().getDisplay());
        assertEquals("no UUID → no destination-org extension", null,
                supplyDelivery.getExtensionByUrl(EXT_DESTINATION_ORG));
    }
}
