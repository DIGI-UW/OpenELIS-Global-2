package org.openelisglobal.dataexchange.service.order;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.sql.Date;
import java.sql.Timestamp;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.StatusService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.dataexchange.order.dao.ElectronicOrderDAO;
import org.openelisglobal.dataexchange.order.form.ElectronicOrderViewForm;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class ElectronicOrderServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private ElectronicOrderService electronicOrderService;

    @Autowired
    private ElectronicOrderDAO electronicOrderDAO;

    private List<ElectronicOrder> electronicOrders;
    private static int NUMBER_OF_ELECTRONIC_ORDERS = 0;
    private Date START_DATE;
    private Date END_DATE;

    @Before
    public void setup() throws Exception {
        executeDataSetWithStateManagement("testdata/electronic-order.xml");

        START_DATE = convertDateFromUtilToSqlDate("2023-03-03 12:00:00");
        END_DATE = convertDateFromUtilToSqlDate("2025-12-03 12:00:00");
    }

    @Test
    public void getAllElectronicOrdersOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsSTATUS_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersOrderedBy(ElectronicOrder.SortOrder.STATUS_ID);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsEXTERNAL_ID() {
        electronicOrders = electronicOrderService
                .getAllElectronicOrdersOrderedBy(ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_ASC() {
        electronicOrders = electronicOrderService
                .getAllElectronicOrdersOrderedBy(ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_DESC() {
        electronicOrders = electronicOrderService
                .getAllElectronicOrdersOrderedBy(ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertEquals(3, electronicOrders.size());
        assertEquals("2", electronicOrders.get(0).getId());
    }

    @Test
    public void getElectronicOrdersByExternalId_ShouldReturnElectronicOrders_UsingExternalID() {
        electronicOrders = electronicOrderService.getElectronicOrdersByExternalId("EXT789012");
        assertNotNull(electronicOrders);
        assertEquals(1, electronicOrders.size());
        assertEquals("3", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersContainingValueOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsSTATUS_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValueOrderedBy("details",
                ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("3", electronicOrders.get(2).getId());
    }

    @Test
    public void getAllElectronicOrdersContainingValueOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_ASC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValueOrderedBy("details",
                ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertEquals(List.of("1", "2", "3"), electronicOrders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void getAllElectronicOrdersContainingValueOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_DESC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValueOrderedBy("details",
                ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertEquals(List.of("2", "1", "3"), electronicOrders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void getAllElectronicOrdersContainingValueOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_EXTERNAL_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValueOrderedBy("details",
                ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("3", electronicOrders.get(2).getId());
    }

    @Test
    public void sampleNumberSearch_findsParentOrderWhenFullNumberHasNoMatch() {
        String sampleNumber = "EXT789012.01";

        List<ElectronicOrder> orders = electronicOrderService
                .getAllElectronicOrdersContainingValueOrderedBy(sampleNumber, ElectronicOrder.SortOrder.EXTERNAL_ID);

        assertEquals(List.of("3"), orders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void sampleNumberSearch_returnsOnlyFullMatchesWhenDottedNumberExists() {
        String sampleNumber = "EXT123456.01";

        List<ElectronicOrder> orders = electronicOrderService
                .getAllElectronicOrdersContainingValueOrderedBy(sampleNumber, ElectronicOrder.SortOrder.EXTERNAL_ID);

        assertEquals(List.of("2"), orders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void getAllElectronicOrdersContainingValuesOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsSTATUS_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValuesOrderedBy("Order", "Kukki",
                "Faith", "M", ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(electronicOrders);
        assertEquals(1, electronicOrders.size());
        assertEquals("1003", electronicOrders.get(0).getPatient().getId());
    }

    @Test
    public void getAllElectronicOrdersContainingValuesOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_ASC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValuesOrderedBy("Order", "Kukki",
                "Faith", "M", ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertNotNull(electronicOrders);
        assertEquals(1, electronicOrders.size());
        assertEquals("1003", electronicOrders.get(0).getPatient().getId());
    }

    @Test
    public void getAllElectronicOrdersContainingValuesOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_DESC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValuesOrderedBy("Order", "Kukki",
                "Faith", "M", ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertNotNull(electronicOrders);
        assertEquals(1, electronicOrders.size());
        assertEquals("1003", electronicOrders.get(0).getPatient().getId());
    }

    @Test
    public void getAllElectronicOrdersContainingValuesOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsEXTERNAL_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersContainingValuesOrderedBy("Order", "Kukki",
                "Faith", "M", ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertNotNull(electronicOrders);
        assertEquals(1, electronicOrders.size());
        assertEquals("1003", electronicOrders.get(0).getPatient().getId());
    }

    @Test
    public void getElectronicOrdersContainingValueExludedByOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIs_STATUS_ID() {
        List<StatusService.ExternalOrderStatus> excludedStatuses = new ArrayList<>();
        electronicOrders = electronicOrderService.getElectronicOrdersContainingValueExludedByOrderedBy("details",
                excludedStatuses, ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getElectronicOrdersContainingValueExludedByOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_ASC() {
        List<StatusService.ExternalOrderStatus> excludedStatuses = new ArrayList<>();
        electronicOrders = electronicOrderService.getElectronicOrdersContainingValueExludedByOrderedBy("details",
                excludedStatuses, ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getElectronicOrdersContainingValueExludedByOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_DESC() {
        List<StatusService.ExternalOrderStatus> excludedStatuses = new ArrayList<>();
        electronicOrders = electronicOrderService.getElectronicOrdersContainingValueExludedByOrderedBy("details",
                excludedStatuses, ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("2", electronicOrders.get(0).getId());
    }

    @Test
    public void getElectronicOrdersContainingValueExludedByOrderedBy_ShouldReturnElectronicOrders_WhenSortOrderIsEXTERNAL_ID() {
        List<StatusService.ExternalOrderStatus> excludedStatuses = new ArrayList<>();
        electronicOrders = electronicOrderService.getElectronicOrdersContainingValueExludedByOrderedBy("details",
                excludedStatuses, ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersByDateAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsSTATUS_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByDateAndStatus(START_DATE, END_DATE, "1",
                ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersByDateAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_ASC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByDateAndStatus(START_DATE, END_DATE, "1",
                ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersByDateAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_DESC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByDateAndStatus(START_DATE, END_DATE, "1",
                ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("2", electronicOrders.get(0).getId());
    }

    @Test
    public void getAllElectronicOrdersByDateAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_EXTERNAL_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByDateAndStatus(START_DATE, END_DATE, "1",
                ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void getCountOfAllElectronicOrdersByDateAndStatus_ShouldReturnNumberOfElectronicOrders() {
        NUMBER_OF_ELECTRONIC_ORDERS = electronicOrderService.getCountOfAllElectronicOrdersByDateAndStatus(START_DATE,
                END_DATE, "1");
        assertEquals(2, NUMBER_OF_ELECTRONIC_ORDERS);
    }

    @Test
    public void getAllElectronicOrdersByTimestampAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsSTATUS_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByTimestampAndStatus(
                Timestamp.valueOf("2023-03-03 12:00:00"), Timestamp.valueOf("2025-12-03 12:00:00"), "1",
                ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("2", electronicOrders.get(1).getId());
    }

    @Test
    public void getAllElectronicOrdersByTimestampAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_ASC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByTimestampAndStatus(
                Timestamp.valueOf("2023-03-03 12:00:00"), Timestamp.valueOf("2025-12-03 12:00:00"), "1",
                ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("2", electronicOrders.get(1).getId());
    }

    @Test
    public void getAllElectronicOrdersByTimestampAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsLAST_UPDATED_DESC() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByTimestampAndStatus(
                Timestamp.valueOf("2023-03-03 12:00:00"), Timestamp.valueOf("2025-12-03 12:00:00"), "1",
                ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("1", electronicOrders.get(1).getId());
    }

    @Test
    public void getAllElectronicOrdersByTimestampAndStatus_ShouldReturnElectronicOrders_WhenSortOrderIsEXTERNAL_ID() {
        electronicOrders = electronicOrderService.getAllElectronicOrdersByTimestampAndStatus(
                Timestamp.valueOf("2023-03-03 12:00:00"), Timestamp.valueOf("2025-12-03 12:00:00"), "1",
                ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertNotNull(electronicOrders);
        assertEquals(2, electronicOrders.size());
        assertEquals("2", electronicOrders.get(1).getId());
    }

    @Test
    public void getCountOfElectronicOrdersByTimestampAndStatus_ShouldReturnNumberOfElectronicOrders() {
        NUMBER_OF_ELECTRONIC_ORDERS = electronicOrderService.getCountOfElectronicOrdersByTimestampAndStatus(
                Timestamp.valueOf("2024-01-03 12:00:00"), Timestamp.valueOf("2025-12-03 12:00:00"), "3");
        assertEquals(1, NUMBER_OF_ELECTRONIC_ORDERS);
    }

    @Test
    public void getCountOfElectronicOrdersByStatusList_ShouldReturnElectronicOrders_UsingListOfStatusIds() {
        List<String> statusIds = new ArrayList<>();
        statusIds.add("1");
        NUMBER_OF_ELECTRONIC_ORDERS = electronicOrderService.getCountOfElectronicOrdersByStatusList(statusIds);
        assertEquals(2, NUMBER_OF_ELECTRONIC_ORDERS);
    }

    @Test
    public void getAllElectronicOrdersByStatusList_ShouldReturnElectronicOrders_WhenOrderIsSTATUS_ID() {
        List<String> statusIds = new ArrayList<>();
        statusIds.add("1");
        statusIds.add("3");
        electronicOrders = electronicOrderService.getAllElectronicOrdersByStatusList(statusIds,
                ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("3", electronicOrders.get(2).getId());
    }

    @Test
    public void getAllElectronicOrdersByStatusList_ShouldReturnElectronicOrders_WhenOrderIsLAST_UPDATED_ASC() {
        List<String> statusIds = new ArrayList<>();
        statusIds.add("1");
        statusIds.add("3");
        electronicOrders = electronicOrderService.getAllElectronicOrdersByStatusList(statusIds,
                ElectronicOrder.SortOrder.LAST_UPDATED_ASC);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("2", electronicOrders.get(2).getId());
    }

    @Test
    public void getAllElectronicOrdersByStatusList_ShouldReturnElectronicOrders_WhenOrderIsLAST_UPDATED_DESC() {
        List<String> statusIds = new ArrayList<>();
        statusIds.add("1");
        statusIds.add("3");
        electronicOrders = electronicOrderService.getAllElectronicOrdersByStatusList(statusIds,
                ElectronicOrder.SortOrder.LAST_UPDATED_DESC);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(2).getId());
    }

    @Test
    public void getAllElectronicOrdersByStatusList_ShouldReturnElectronicOrders_WhenOrderIsEXTERNAL_ID() {
        List<String> statusIds = new ArrayList<>();
        statusIds.add("1");
        statusIds.add("3");
        electronicOrders = electronicOrderService.getAllElectronicOrdersByStatusList(statusIds,
                ElectronicOrder.SortOrder.EXTERNAL_ID);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("3", electronicOrders.get(2).getId());
    }

    @Test
    public void searchForElectronicOrders_ShouldReturnElectronicOrders() {
        ElectronicOrderViewForm orderViewForm = new ElectronicOrderViewForm();
        orderViewForm.setSearchType(ElectronicOrderViewForm.SearchType.DATE_STATUS);
        electronicOrders = electronicOrderService.searchForElectronicOrders(orderViewForm);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    @Test
    public void searchForElectronicOrders_returnsOnlyOrdersOnStartDateWhenEndDateIsAbsent() {
        ElectronicOrderViewForm form = new ElectronicOrderViewForm();
        form.setSearchType(ElectronicOrderViewForm.SearchType.DATE_STATUS);
        form.setStartDate(DateUtil.convertSqlDateToStringDate(Date.valueOf("2024-03-03")));

        List<ElectronicOrder> orders = electronicOrderService.searchForElectronicOrders(form);

        assertEquals(List.of("1"), orders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void searchForElectronicOrders_returnsOnlyOrdersOnEndDateWhenStartDateIsAbsent() {
        ElectronicOrderViewForm form = new ElectronicOrderViewForm();
        form.setSearchType(ElectronicOrderViewForm.SearchType.DATE_STATUS);
        form.setEndDate(DateUtil.convertSqlDateToStringDate(Date.valueOf("2024-03-03")));

        List<ElectronicOrder> orders = electronicOrderService.searchForElectronicOrders(form);

        assertEquals(List.of("1"), orders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void searchForStudyElectronicOrders_ShouldReturnElectronicOrders_WhenSearchTypeIsDATESTATUS() {
        ElectronicOrderViewForm orderViewForm = new ElectronicOrderViewForm();
        orderViewForm.setSearchType(ElectronicOrderViewForm.SearchType.DATE_STATUS);
        electronicOrders = electronicOrderService.searchForStudyElectronicOrders(orderViewForm);
        assertNotNull(electronicOrders);
        assertEquals(3, electronicOrders.size());
        assertEquals("1", electronicOrders.get(0).getId());
    }

    /**
     * The test installation, like a light one, has no FHIR store. An identifier
     * search answers from the OpenELIS database alone instead of failing.
     */
    @Test
    public void searchForElectronicOrders_findsAnOrderByIdentifierWithoutAFhirStore() {
        electronicOrders = electronicOrderService.searchForElectronicOrders(identifierSearch("EXT654321"));

        assertEquals(List.of("2"), electronicOrders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void searchForElectronicOrders_findsAnOrderByPatientNameWithoutAFhirStore() {
        electronicOrders = electronicOrderService.searchForElectronicOrders(identifierSearch("Kukki"));

        assertEquals(List.of("3"), electronicOrders.stream().map(ElectronicOrder::getId).toList());
    }

    @Test
    public void searchForStudyElectronicOrders_findsAnOrderByIdentifierWithoutAFhirStore() {
        electronicOrders = electronicOrderService.searchForStudyElectronicOrders(identifierSearch("EXT123456"));

        assertEquals(List.of("1"), electronicOrders.stream().map(ElectronicOrder::getId).toList());
    }

    private ElectronicOrderViewForm identifierSearch(String value) {
        ElectronicOrderViewForm form = new ElectronicOrderViewForm();
        form.setSearchType(ElectronicOrderViewForm.SearchType.IDENTIFIER);
        form.setSearchValue(value);
        return form;
    }

    @Test
    public void getAllElectronicOrdersMatchingAnyValue_shouldReturnMatchingOrders() {
        List<String> identifierValues = new ArrayList<>();
        identifierValues.add("ext123456");
        List<ElectronicOrder> orders = electronicOrderDAO.getAllElectronicOrdersMatchingAnyValue(identifierValues,
                "John", ElectronicOrder.SortOrder.STATUS_ID);
        assertNotNull(orders);
    }

    @Test
    public void getAllElectronicOrdersMatchingAnyValue_findsTheExternalIdInAnyCase() {
        for (String typed : List.of("EXT123456", "ext123456", "Ext123456")) {
            List<ElectronicOrder> orders = electronicOrderDAO.getAllElectronicOrdersMatchingAnyValue(List.of(typed),
                    "no such patient", ElectronicOrder.SortOrder.STATUS_ID);
            assertEquals(typed, List.of("1"), orders.stream().map(ElectronicOrder::getId).toList());
        }
    }

    private Date convertDateFromUtilToSqlDate(String dateString) throws ParseException {
        SimpleDateFormat dateFormater = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        java.util.Date utilDate = dateFormater.parse(dateString);
        return new Date(utilDate.getTime());
    }
}
