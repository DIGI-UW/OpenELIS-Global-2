package org.openelisglobal.panel.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExpectedException;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.LocalizationValueService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.panelterminology.service.PanelTerminologyMappingService;
import org.openelisglobal.test.service.LegacyTestVariantFinder;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.typeofsample.service.TypeOfSamplePanelService;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;

/**
 * Unit tests for {@link PanelConfigurationHandler}, focused on the new {@code
 * loinc} column: a panel's LOINC must be written to {@code panel.loinc} and
 * bridged into the panel terminology mappings as a LOINC / SAME_AS entry,
 * exactly as the test loader does — and only when the column is present.
 *
 * <p>
 * The collaborators are Mockito mocks injected into the {@code @Autowired}
 * private fields by reflection, and the {@link DisplayListService} singleton
 * (refreshed once at the end of a load) is swapped for a mock so the real
 * {@code processConfiguration} can run without a Spring context or a database.
 */
public class PanelConfigurationHandlerTest {

    private PanelConfigurationHandler handler;

    private PanelService panelService;
    private PanelItemService panelItemService;
    private TestService testService;
    private LocalizationService localizationService;
    private LocalizationValueService localizationValueService;
    private TypeOfSampleService typeOfSampleService;
    private TypeOfSamplePanelService typeOfSamplePanelService;
    private PanelTerminologyMappingService panelTerminologyMappingService;
    private LegacyTestVariantFinder legacyVariantFinder;

    private DisplayListService previousDisplayListInstance;

    @Rule
    public ExpectedException thrown = ExpectedException.none();

    @Before
    public void setUp() throws Exception {
        handler = new PanelConfigurationHandler();

        panelService = mock(PanelService.class);
        panelItemService = mock(PanelItemService.class);
        testService = mock(TestService.class);
        localizationService = mock(LocalizationService.class);
        localizationValueService = mock(LocalizationValueService.class);
        typeOfSampleService = mock(TypeOfSampleService.class);
        typeOfSamplePanelService = mock(TypeOfSamplePanelService.class);
        panelTerminologyMappingService = mock(PanelTerminologyMappingService.class);
        legacyVariantFinder = mock(LegacyTestVariantFinder.class);

        inject("panelService", panelService);
        inject("panelItemService", panelItemService);
        inject("testService", testService);
        inject("localizationService", localizationService);
        inject("localizationValueService", localizationValueService);
        inject("typeOfSampleService", typeOfSampleService);
        inject("typeOfSamplePanelService", typeOfSamplePanelService);
        inject("panelTerminologyMappingService", panelTerminologyMappingService);
        inject("legacyVariantFinder", legacyVariantFinder);
        when(legacyVariantFinder.find(anyString())).thenReturn(Collections.emptyList());

        // New panel path, deterministic ids, empty reconcile lists.
        when(panelService.getPanelByName(anyString())).thenReturn(null);
        when(panelService.insert(any(Panel.class))).thenReturn("42");
        when(localizationService.insert(any())).thenReturn("loc1");
        when(panelItemService.getPanelItemsForPanel(anyString())).thenReturn(Collections.emptyList());
        when(typeOfSamplePanelService.getTypeOfSamplePanelsForPanel(anyString())).thenReturn(Collections.emptyList());

        // DisplayListService.getInstance() returns a private static field that is
        // null outside Spring; swap in a mock so refreshLists() is a no-op.
        previousDisplayListInstance = DisplayListService.getInstance();
        setDisplayListInstance(mock(DisplayListService.class));
    }

    @After
    public void tearDown() throws Exception {
        setDisplayListInstance(previousDisplayListInstance);
    }

    @Test
    public void loincColumn_setsPanelLoincAndSyncsSameAsMapping() throws Exception {
        String csv = "panelName,loinc\n" + "Lipid Panel,24331-1\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        ArgumentCaptor<Panel> panelCaptor = ArgumentCaptor.forClass(Panel.class);
        verify(panelService).insert(panelCaptor.capture());
        assertEquals("panel.loinc must carry the CSV LOINC", "24331-1", panelCaptor.getValue().getLoinc());

        verify(panelTerminologyMappingService).syncLegacyLoinc("42", "24331-1", "1");
    }

    @Test
    public void noLoincColumn_neverTouchesLoincOrMappings() throws Exception {
        String csv = "panelName,isActive\n" + "Lipid Panel,Y\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        ArgumentCaptor<Panel> panelCaptor = ArgumentCaptor.forClass(Panel.class);
        verify(panelService).insert(panelCaptor.capture());
        assertNull("panel.loinc must stay untouched when no loinc column is present",
                panelCaptor.getValue().getLoinc());

        verify(panelTerminologyMappingService, never()).syncLegacyLoinc(anyString(), any(), anyString());
    }

    @Test
    public void loincColumnPresentButBlank_clearsMappingExplicitly() throws Exception {
        String csv = "panelName,loinc\n" + "Lipid Panel,\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        // A present-but-empty loinc cell is an explicit clear: the value flows
        // through and syncLegacyLoinc("") soft-deletes any existing LOINC mapping.
        verify(panelTerminologyMappingService).syncLegacyLoinc(eq("42"), eq(""), eq("1"));
    }

    @Test
    public void domainColumn_setsPanelDomainExplicitly() throws Exception {
        String csv = "panelName,domain\n" + "Vector Mosquito Panel,VECTOR\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        ArgumentCaptor<Panel> panelCaptor = ArgumentCaptor.forClass(Panel.class);
        verify(panelService).update(panelCaptor.capture());
        assertEquals("panel.domain must carry the CSV domain", "VECTOR", panelCaptor.getValue().getDomain());
    }

    @Test
    public void domainColumn_isCaseInsensitive() throws Exception {
        String csv = "panelName,domain\n" + "Groundwater Panel,environmental\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        ArgumentCaptor<Panel> panelCaptor = ArgumentCaptor.forClass(Panel.class);
        verify(panelService).update(panelCaptor.capture());
        assertEquals("ENVIRONMENTAL", panelCaptor.getValue().getDomain());
    }

    @Test
    public void noDomainColumn_leavesTheStoredDomainAlone() throws Exception {
        String csv = "panelName,isActive\n" + "Lipid Panel,Y\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        verify(panelService, never()).update(any(Panel.class));
    }

    @Test
    public void unknownDomain_skipsTheRowWithItsReason() throws Exception {
        String csv = "panelName,domain\n" + "Lipid Panel,MARINE\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        verify(panelService, never()).insert(any(Panel.class));
        verify(panelService, never()).update(any(Panel.class));
    }

    /**
     * OGC-1232 — the import holds the one rule the editor holds: a panel never mixes
     * domains. A row that would file a CLINICAL member under an ENVIRONMENTAL panel
     * is skipped, nothing of it is written, and the reason names the test.
     */
    @Test
    public void domainNotSharedByAMember_skipsTheRowNamingTheTest() throws Exception {
        when(testService.getTestByDescription("Glucose")).thenReturn(test("7", "Glucose", "CLINICAL"));
        String csv = "panelName,tests,domain\n" + "Water Panel,Glucose,ENVIRONMENTAL\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        verify(panelService, never()).insert(any(Panel.class));
        verify(panelService, never()).update(any(Panel.class));
        verify(panelItemService, never()).insert(any(PanelItem.class));
        CsvLoadSummary summary = handler.getLastSummary();
        assertEquals(1, summary.getSkipped());
        String reason = summary.getRows().get(0).reason();
        assertEquals("the reason names the domain and the offending test",
                "domain ENVIRONMENTAL is not the domain of every member test: Glucose (CLINICAL)", reason);
    }

    @Test
    public void domainSharedByEveryMember_loadsTheRowAndItsMembers() throws Exception {
        when(testService.getTestByDescription("Coliforms")).thenReturn(test("8", "Coliforms", "ENVIRONMENTAL"));
        String csv = "panelName,tests,domain\n" + "Water Panel,Coliforms,ENVIRONMENTAL\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        ArgumentCaptor<Panel> panelCaptor = ArgumentCaptor.forClass(Panel.class);
        verify(panelService).update(panelCaptor.capture());
        assertEquals("ENVIRONMENTAL", panelCaptor.getValue().getDomain());
        ArgumentCaptor<PanelItem> itemCaptor = ArgumentCaptor.forClass(PanelItem.class);
        verify(panelItemService).insert(itemCaptor.capture());
        assertEquals("8", itemCaptor.getValue().getTest().getId());
        assertEquals(1, handler.getLastSummary().getCreated());
    }

    /**
     * Without a domain column the panel keeps its stored domain, and a member from
     * another domain is refused against THAT domain, exactly as the editor's Tests
     * write refuses it.
     */
    @Test
    public void existingPanelWithoutADomainColumn_refusesAMemberOutsideItsStoredDomain() throws Exception {
        Panel existing = new Panel();
        existing.setId("9");
        existing.setPanelName("Vector Mosquito Panel");
        existing.setDomain("VECTOR");
        when(panelService.getPanelByName("Vector Mosquito Panel")).thenReturn(existing);
        when(testService.getTestByDescription("Glucose")).thenReturn(test("7", "Glucose", "CLINICAL"));
        String csv = "panelName,tests\n" + "Vector Mosquito Panel,Glucose\n";

        handler.processConfiguration(stream(csv), "panels.csv");

        verify(panelService, never()).update(any(Panel.class));
        verify(panelItemService, never()).insert(any(PanelItem.class));
        assertEquals("domain VECTOR is not the domain of every member test: Glucose (CLINICAL)",
                handler.getLastSummary().getRows().get(0).reason());
    }

    /**
     * OGC-1794: the Compliance Report lists a panel's tests by their place in the
     * panel. A reloaded file that reorders the panel's tests moves the members the
     * panel already has; a member the file does not list keeps its place.
     */
    @Test
    public void reloadedTestsColumn_movesExistingMembersToTheirPlaceInTheFile() throws Exception {
        Panel water = existingPanel("9", "Water Panel", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test ph = test("1", "pH", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test turbidity = test("2", "Turbidity", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test coli = test("3", "E. coli", "ENVIRONMENTAL");
        PanelItem phItem = member(water, ph, "1");
        PanelItem turbidityItem = member(water, turbidity, "2");
        PanelItem coliItem = member(water, coli, "3");
        when(panelItemService.getPanelItemsForPanel("9")).thenReturn(List.of(phItem, turbidityItem, coliItem));
        when(testService.getTestByDescription("pH")).thenReturn(ph);
        when(testService.getTestByDescription("Turbidity")).thenReturn(turbidity);

        handler.processConfiguration(stream("panelName,tests\nWater Panel,Turbidity|pH\n"), "panels.csv");

        assertEquals("Turbidity is first in the file", "1", turbidityItem.getSortOrder());
        assertEquals("pH is second in the file", "2", phItem.getSortOrder());
        assertEquals("a member the file does not list keeps its place", "3", coliItem.getSortOrder());
        verify(panelItemService).update(turbidityItem);
        verify(panelItemService).update(phItem);
        verify(panelItemService, never()).update(coliItem);
        verify(panelItemService, never()).insert(any(PanelItem.class));
    }

    @Test
    public void reloadedTestsColumn_leavesAMemberAlreadyInPlaceUntouched() throws Exception {
        Panel water = existingPanel("9", "Water Panel", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test ph = test("1", "pH", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test turbidity = test("2", "Turbidity", "ENVIRONMENTAL");
        PanelItem phItem = member(water, ph, "1");
        when(panelItemService.getPanelItemsForPanel("9")).thenReturn(List.of(phItem));
        when(testService.getTestByDescription("pH")).thenReturn(ph);
        when(testService.getTestByDescription("Turbidity")).thenReturn(turbidity);
        when(testService.getTestByDescription("Acidity")).thenReturn(ph);

        handler.processConfiguration(stream("panelName,tests\nWater Panel,pH|Turbidity|Acidity\n"), "panels.csv");

        assertEquals("a test named twice keeps its first place", "1", phItem.getSortOrder());
        verify(panelItemService, never()).update(any(PanelItem.class));
        ArgumentCaptor<PanelItem> added = ArgumentCaptor.forClass(PanelItem.class);
        verify(panelItemService).insert(added.capture());
        assertEquals("2", added.getValue().getTest().getId());
        assertEquals("the new member takes its place in the file", "2", added.getValue().getSortOrder());
    }

    /**
     * A panel that already holds a test twice cannot move that member: the panel
     * item service refuses the update as a duplicate. The member stays where it is
     * and the rest of the row (the panel's own fields, the other members) loads.
     */
    @Test
    public void reloadedTestsColumn_leavesAMemberThePanelHoldsTwiceWhereItIs() throws Exception {
        Panel water = existingPanel("9", "Water Panel", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test ph = test("1", "pH", "ENVIRONMENTAL");
        org.openelisglobal.test.valueholder.Test turbidity = test("2", "Turbidity", "ENVIRONMENTAL");
        PanelItem phItem = member(water, ph, "1");
        PanelItem turbidityItem = member(water, turbidity, "2");
        when(panelItemService.getPanelItemsForPanel("9")).thenReturn(List.of(phItem, turbidityItem));
        when(panelItemService.duplicatePanelItemExists(phItem)).thenReturn(true);
        when(testService.getTestByDescription("pH")).thenReturn(ph);
        when(testService.getTestByDescription("Turbidity")).thenReturn(turbidity);

        handler.processConfiguration(stream("panelName,tests,sortOrder\nWater Panel,Turbidity|pH,7\n"), "panels.csv");

        assertEquals("the member held twice keeps its place", "1", phItem.getSortOrder());
        verify(panelItemService, never()).update(phItem);
        assertEquals("the other member still moves", "1", turbidityItem.getSortOrder());
        verify(panelItemService).update(turbidityItem);
        assertEquals("the panel's own sort order still loads", 7, water.getSortOrderInt());
        assertEquals(1, handler.getLastSummary().getUpdated());
    }

    private Panel existingPanel(String id, String name, String domain) {
        Panel panel = new Panel();
        panel.setId(id);
        panel.setPanelName(name);
        panel.setDomain(domain);
        when(panelService.getPanelByName(name)).thenReturn(panel);
        return panel;
    }

    private static PanelItem member(Panel panel, org.openelisglobal.test.valueholder.Test test, String place) {
        PanelItem item = new PanelItem();
        item.setPanel(panel);
        item.setTest(test);
        item.setSortOrder(place);
        return item;
    }

    private static org.openelisglobal.test.valueholder.Test test(String id, String description, String domain) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(id);
        test.setDescription(description);
        test.setDomain(domain);
        return test;
    }

    @Test
    public void getDomainName_isPanels() {
        assertEquals("panels", handler.getDomainName());
    }

    @Test
    public void getLoadOrder_isAfterTests() {
        assertEquals(300, handler.getLoadOrder());
    }

    @Test
    public void emptyFile_throws() throws Exception {
        thrown.expect(IllegalArgumentException.class);
        thrown.expectMessage("Panel configuration file panels.csv is empty");
        handler.processConfiguration(stream(""), "panels.csv");
    }

    @Test
    public void missingPanelNameColumn_throws() throws Exception {
        thrown.expect(IllegalArgumentException.class);
        thrown.expectMessage("must have a 'panelName' column");
        handler.processConfiguration(stream("sampleTypes,tests\nBlood,CBC\n"), "panels.csv");
    }

    private InputStream stream(String csv) {
        return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
    }

    private void inject(String fieldName, Object value) throws Exception {
        Field field = PanelConfigurationHandler.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(handler, value);
    }

    private void setDisplayListInstance(DisplayListService value) throws Exception {
        Field field = DisplayListService.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, value);
    }
}
