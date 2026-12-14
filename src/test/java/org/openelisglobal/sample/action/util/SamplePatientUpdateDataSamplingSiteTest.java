package org.openelisglobal.sample.action.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.vector.service.VectorSamplingSiteService;
import org.openelisglobal.vector.valueholder.VectorSamplingSite;
import org.springframework.test.util.ReflectionTestUtils;

/** Tests for {@code resolveOrCreateSamplingSiteId}. */
public class SamplePatientUpdateDataSamplingSiteTest extends BaseWebContextSensitiveTest {

    private static final String METHOD = "resolveOrCreateSamplingSiteId";

    private String invoke(String siteId, String siteName, String siteCode, String siteType) {
        SamplePatientUpdateData updateData = new SamplePatientUpdateData("1");
        return ReflectionTestUtils.invokeMethod(updateData, METHOD, siteId, siteName, siteCode, siteType);
    }

    @Test
    public void existingSiteId_returnedUnchanged_whenNoMatchingSiteRow() {
        String result = invoke("42", "Some Site", "SOME-CODE", "Water");

        assertEquals("an already-selected site's id must pass through unchanged", "42", result);
    }

    @Test
    public void existingSiteId_editedNameCodeType_persistedToTheSamplingSiteRow() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String originalCode = "EDIT-ORIG-" + System.identityHashCode(this);
        VectorSamplingSite existing = new VectorSamplingSite();
        existing.setCode(originalCode);
        existing.setName("Original Name");
        existing.setType("Water Source");
        existing.setActive(true);
        existing.setSource("LOCAL");
        existing.setSysUserId("1");
        Integer existingId = siteService.insert(existing);

        String newCode = "EDIT-NEW-" + System.identityHashCode(this);
        String result = invoke(String.valueOf(existingId), "Renamed Site", newCode, "Vector Trap");

        assertEquals("the site id must pass through unchanged — this is an in-place edit, not a new site",
                String.valueOf(existingId), result);
        VectorSamplingSite updated = siteService.get(existingId);
        assertEquals("Renamed Site", updated.getName());
        assertEquals(newCode, updated.getCode());
        assertEquals("Vector Trap", updated.getType());
    }

    @Test
    public void existingSiteId_editedNameAndCode_keepTheLinkedOrganizationInStep() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String originalCode = "ORG-ORIG-" + (System.identityHashCode(this) % 10000);
        VectorSamplingSite existing = new VectorSamplingSite();
        existing.setCode(originalCode);
        existing.setName("Order Site");
        existing.setType("Water Source");
        existing.setActive(true);
        existing.setSource("LOCAL");
        existing.setSysUserId("1");
        Integer existingId = siteService.insert(existing);
        Integer organizationId = siteService.get(existingId).getOrganizationId();

        String newCode = "ORG-NEW-" + (System.identityHashCode(this) % 10000);
        invoke(String.valueOf(existingId), "Order Site Renamed", newCode, "Water Source");

        java.util.Map<String, Object> organization = jdbcTemplate
                .queryForMap("SELECT name, code, short_name FROM clinlims.organization WHERE id = ?", organizationId);
        assertEquals("Order Site Renamed", organization.get("name"));
        assertEquals(newCode, organization.get("code"));
        assertEquals("a short name that mirrored the code follows it", newCode, organization.get("short_name"));
    }

    @Test
    public void existingSiteId_givenTheCodeOfAnotherSite_isRefusedNamingThatSite() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        int stamp = System.identityHashCode(this) % 10000;
        Integer editedId = siteService.insert(site("TAKEN-A-" + stamp, "Edited Site"));
        siteService.insert(site("TAKEN-B-" + stamp, "Holder Site"));

        IllegalArgumentException refused = org.junit.Assert.assertThrows(IllegalArgumentException.class,
                () -> invoke(String.valueOf(editedId), "Edited Site", "TAKEN-B-" + stamp, "Water Source"));

        assertEquals("Site code TAKEN-B-" + stamp + " is already used by Holder Site.", refused.getMessage());
        assertEquals("TAKEN-A-" + stamp, siteService.get(editedId).getCode());
    }

    @Test
    public void anEditedCodeHeldByAnotherSite_isRefusedBeforeTheOrderWritesAnything() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        int stamp = System.identityHashCode(this) % 10000;
        Integer editedId = siteService.insert(site("HELD-A-" + stamp, "Picked Site"));
        siteService.insert(site("HELD-B-" + stamp, "Other Site"));

        org.springframework.validation.Errors taken = orderErrors("samplingSiteId", editedId, "samplingSiteCode",
                "HELD-B-" + stamp);
        org.springframework.validation.Errors ownCode = orderErrors("vecCollectionSiteId", editedId,
                "vecCollectionSiteCode", "HELD-A-" + stamp);

        assertEquals("order.site.code.taken", taken.getFieldError("sampleOrderItems").getCode());
        assertEquals("Site code HELD-B-" + stamp + " is already used by Other Site.",
                taken.getFieldError("sampleOrderItems").getDefaultMessage());
        assertEquals(0, ownCode.getErrorCount());
        assertEquals("HELD-A-" + stamp, siteService.get(editedId).getCode());
    }

    @Test
    public void aSiteCodeOrNameLongerThanTheSiteKeeps_isRefusedForANewSiteAndForAnEdit() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        Integer siteId = siteService.insert(site("LONG-" + (System.identityHashCode(this) % 10000), "Long Site"));
        String longCode = "X".repeat(21);
        String longName = "N".repeat(201);

        org.springframework.validation.Errors editedCode = validate(java.util.Map.of("samplingSiteId",
                String.valueOf(siteId), "samplingSiteCode", longCode, "samplingSiteName", "Long Site"));
        org.springframework.validation.Errors newSite = validate(
                java.util.Map.of("vecCollectionSiteCode", "OK-CODE", "vecCollectionSiteName", longName));
        org.springframework.validation.Errors fits = validate(
                java.util.Map.of("samplingSiteCode", "X".repeat(20), "samplingSiteName", "N".repeat(200)));

        assertEquals("order.site.code.tooLong", editedCode.getFieldError("sampleOrderItems").getCode());
        assertEquals("A site code can be at most 20 characters.",
                editedCode.getFieldError("sampleOrderItems").getDefaultMessage());
        assertEquals("order.site.name.tooLong", newSite.getFieldError("sampleOrderItems").getCode());
        assertEquals(0, fits.getErrorCount());
    }

    @Test
    public void aCodeAndNameTypedWithSurroundingSpaces_passAtTheLimitAndAreStoredTrimmed() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String code = ("TRIM-" + (System.identityHashCode(this) % 10000) + "-XXXXXXXXXXXXXXX").substring(0, 20);
        Integer siteId = siteService.insert(site("TRIM-ORIG-" + (System.identityHashCode(this) % 10000), "Trim"));

        org.springframework.validation.Errors errors = validate(java.util.Map.of("samplingSiteId",
                String.valueOf(siteId), "samplingSiteCode", code + " ", "samplingSiteName", " Trimmed Site "));
        invoke(String.valueOf(siteId), " Trimmed Site ", code + " ", "Water Source");

        assertEquals(0, errors.getErrorCount());
        VectorSamplingSite stored = siteService.get(siteId);
        assertEquals(code, stored.getCode());
        assertEquals("Trimmed Site", stored.getName());
    }

    private static org.springframework.validation.Errors orderErrors(String idKey, Integer siteId, String codeKey,
            String code) {
        return validate(java.util.Map.of(idKey, String.valueOf(siteId), codeKey, code));
    }

    private static org.springframework.validation.Errors validate(java.util.Map<String, Object> environmentalFields) {
        org.openelisglobal.sample.bean.SampleOrderItem order = new org.openelisglobal.sample.bean.SampleOrderItem();
        order.setEnvironmentalFields(new java.util.HashMap<>(environmentalFields));
        org.openelisglobal.sample.form.SamplePatientEntryForm form = new org.openelisglobal.sample.form.SamplePatientEntryForm();
        form.setSampleOrderItems(order);
        org.springframework.validation.Errors errors = new org.springframework.validation.BeanPropertyBindingResult(
                form, "form");
        SamplePatientUpdateData.rejectInvalidSamplingSiteFields(order, errors);
        return errors;
    }

    private static VectorSamplingSite site(String code, String name) {
        VectorSamplingSite site = new VectorSamplingSite();
        site.setCode(code);
        site.setName(name);
        site.setType("Water Source");
        site.setActive(true);
        site.setSource("LOCAL");
        site.setSysUserId("1");
        return site;
    }

    @Test
    public void existingSiteId_unchangedFields_doesNotIssueAnUpdate() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String code = "NOCHANGE-" + System.identityHashCode(this);
        VectorSamplingSite existing = new VectorSamplingSite();
        existing.setCode(code);
        existing.setName("Unchanged Site");
        existing.setType("Water Source");
        existing.setActive(true);
        existing.setSource("LOCAL");
        existing.setSysUserId("1");
        Integer existingId = siteService.insert(existing);

        String result = invoke(String.valueOf(existingId), "Unchanged Site", code, "Water Source");

        assertEquals(String.valueOf(existingId), result);
        VectorSamplingSite unchanged = siteService.get(existingId);
        assertEquals("Unchanged Site", unchanged.getName());
        assertEquals(code, unchanged.getCode());
        assertEquals("Water Source", unchanged.getType());
    }

    @Test
    public void newSite_noExistingCode_createsSiteAndReturnsNewId() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String code = "NEWSITE-" + System.identityHashCode(this);

        String result = invoke("", "Brand New Site", code, "Water Source");

        assertNotNull("a new site should be created and its id returned", result);
        VectorSamplingSite created = siteService.getByCode(code);
        assertNotNull("the deferred-create site must be persisted under the generated code", created);
        assertEquals(result, String.valueOf(created.getId()));
        assertEquals("Brand New Site", created.getName());
        assertEquals("Water Source", created.getType());
        assertEquals(Boolean.TRUE, created.getActive());
    }

    @Test
    public void newSite_existingCode_dedupsToExistingSiteInsteadOfCreatingDuplicate() {
        VectorSamplingSiteService siteService = SpringContext.getBean(VectorSamplingSiteService.class);
        String code = "DEDUP-" + System.identityHashCode(this);
        VectorSamplingSite existing = new VectorSamplingSite();
        existing.setCode(code);
        existing.setName("Already Exists");
        existing.setActive(true);
        existing.setSource("LOCAL");
        existing.setSysUserId("1");
        Integer existingId = siteService.insert(existing);

        String result = invoke("", "Typed Again With Same Code", code, "Water Source");

        assertEquals("resolving a new-site payload whose code already exists must reuse that site's id, "
                + "not create a duplicate", String.valueOf(existingId), result);
    }

    @Test
    public void blankSiteIdAndBlankCode_returnsSiteIdUnchanged() {
        String result = invoke("", "Name Only, No Code Yet", "", "Water");

        assertEquals("without a code there is nothing to dedup or create against; "
                + "the (blank) siteId must pass through unchanged", "", result);
    }
}
