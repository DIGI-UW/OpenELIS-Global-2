import React, { useState, useEffect, useCallback, useRef } from "react";
import { useLocation } from "react-router-dom";
import {
  Grid,
  Column,
  Section,
  Heading,
  DataTable,
  TableContainer,
  Table,
  TableHeader,
  TableRow,
  TableCell,
  TableBody,
  TableHead,
  Pagination,
  Button,
  DatePickerInput,
  Dropdown,
  Tag,
  TextInput,
  Loading,
} from "@carbon/react";
import { DatePicker } from "../../common/DatePicker";
import { FormattedMessage, useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../utils/Utils";
import config from "../../../config.json";
import SearchPatientForm from "../../patient/SearchPatientForm";
import SearchableSelect from "../../common/SearchableSelect";
import "../../Style.css";

const PATIENT_ENTITY_NAME = "PATIENT";

const headersFor = (intl) => [
  {
    key: "timestamp",
    header: intl.formatMessage({ id: "systemAudit.table.heading.time" }),
  },
  {
    key: "entityType",
    header: intl.formatMessage({ id: "systemAudit.table.heading.entityType" }),
  },
  {
    key: "entityId",
    header: intl.formatMessage({ id: "systemAudit.table.heading.entityId" }),
  },
  {
    key: "action",
    header: intl.formatMessage({ id: "systemAudit.table.heading.action" }),
  },
  {
    key: "user",
    header: intl.formatMessage({ id: "systemAudit.table.heading.user" }),
  },
  {
    key: "changes",
    header: intl.formatMessage({ id: "systemAudit.table.heading.changes" }),
  },
];

/**
 * The system audit trail: changes to configuration records and users, with
 * filters. A link that names an entity type (for example Report Management's
 * History, ?entityType=site_information) opens with that filter set and its
 * events listed.
 */
const SystemAuditEvents = () => {
  const intl = useIntl();
  const location = useLocation();
  const linkedEntityType = useRef(
    new URLSearchParams(location.search).get("entityType") || "",
  );
  const headers = headersFor(intl);
  const [events, setEvents] = useState([]);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(25);
  const [totalItems, setTotalItems] = useState(0);
  const [isLoading, setIsLoading] = useState(false);
  const [entityTypes, setEntityTypes] = useState([]);
  const [users, setUsers] = useState([]);
  const [selectedEntityType, setSelectedEntityType] = useState(
    linkedEntityType.current,
  );
  const [selectedAction, setSelectedAction] = useState("");
  const [selectedUser, setSelectedUser] = useState("");
  const [searchText, setSearchText] = useState("");
  const [startDate, setStartDate] = useState("");
  const [endDate, setEndDate] = useState("");
  const [selectedPatient, setSelectedPatient] = useState(null);
  const [showPatientSearch, setShowPatientSearch] = useState(false);

  const isPatientEntity = selectedEntityType === PATIENT_ENTITY_NAME;

  const allLabel = intl.formatMessage({ id: "systemAudit.filter.all" });

  const actionOptions = [
    { id: "", text: allLabel },
    {
      id: "I",
      text: intl.formatMessage({ id: "systemAudit.action.insert" }),
    },
    {
      id: "U",
      text: intl.formatMessage({ id: "systemAudit.action.update" }),
    },
    {
      id: "D",
      text: intl.formatMessage({ id: "systemAudit.action.delete" }),
    },
  ];

  useEffect(() => {
    getFromOpenElisServer("/rest/systemAuditEvents/entityTypes", (data) => {
      if (data) {
        setEntityTypes(data.map((type) => ({ id: type.name, value: type.name })));
      }
    });
    getFromOpenElisServer("/rest/users", (data) => {
      if (data) {
        setUsers(data);
      }
    });
  }, []);

  const buildParams = useCallback(() => {
    const params = new URLSearchParams();
    if (startDate) params.set("startDate", startDate);
    if (endDate) params.set("endDate", endDate);
    if (selectedEntityType) params.set("entityType", selectedEntityType);
    if (selectedAction) params.set("action", selectedAction);
    if (selectedUser) params.set("userId", selectedUser);
    if (searchText) params.set("search", searchText);
    if (selectedPatient?.patientPK) {
      params.set("patientId", selectedPatient.patientPK);
    }
    return params;
  }, [
    startDate,
    endDate,
    selectedEntityType,
    selectedAction,
    selectedUser,
    searchText,
    selectedPatient,
  ]);

  // The filters of the last search. Turning a page keeps them, so filters
  // changed since then wait for the next search.
  const searchedFilters = useRef(new URLSearchParams());

  const fetchEvents = useCallback(
    (p, ps) => {
      setIsLoading(true);
      const params = new URLSearchParams(searchedFilters.current);
      params.set("page", p);
      params.set("pageSize", ps);

      getFromOpenElisServer(
        "/rest/systemAuditEvents?" + params.toString(),
        (data) => {
          if (data && data.events) {
            const formatted = data.events.map((e, idx) => {
              const changesObj = e.changes || {};
              const changesStr = Object.keys(changesObj).length > 0
                ? Object.entries(changesObj)
                    .map(([k, v]) => {
                      if (v && typeof v === "object") {
                        const oldVal = v.old ?? "";
                        const newVal = v.new ?? "";
                        if (!oldVal && !newVal) return null;
                        if (oldVal && newVal) return `${k}: ${oldVal} → ${newVal}`;
                        if (newVal) return `${k}: ${newVal}`;
                        return `${k}: ${oldVal}`;
                      }
                      if (!v) return null;
                      return `${k}: ${v}`;
                    })
                    .filter(Boolean)
                    .join(", ")
                : "";
              return {
                ...e,
                id: String((p - 1) * ps + idx + 1),
                entityId: e.entityLabel
                  ? `${e.entityId} (${e.entityLabel})`
                  : e.entityId,
                timestamp: e.timestamp
                  ? new Date(e.timestamp).toLocaleString(navigator.language, {
                      day: "2-digit",
                      month: "2-digit",
                      year: "numeric",
                      hour: "2-digit",
                      minute: "2-digit",
                      hour12: false,
                    })
                  : "",
                changes: changesStr,
              };
            });
            setEvents(formatted);
            setTotalItems(data.totalItems);
          } else {
            setEvents([]);
            setTotalItems(0);
          }
          setIsLoading(false);
        },
      );
    },
    [],
  );

  useEffect(() => {
    if (linkedEntityType.current) {
      searchedFilters.current = buildParams();
      fetchEvents(1, pageSize);
    }
  }, []);

  const handleSearch = () => {
    setPage(1);
    searchedFilters.current = buildParams();
    fetchEvents(1, pageSize);
  };

  const handlePageChange = (pageInfo) => {
    setPage(pageInfo.page);
    setPageSize(pageInfo.pageSize);
    fetchEvents(pageInfo.page, pageInfo.pageSize);
  };

  const handleExportCsv = () => {
    const params = buildParams();
    window.open(
      config.serverBaseUrl +
        "/rest/systemAuditEvents/export?" +
        params.toString(),
      "_blank",
    );
  };

  const handleExportPdf = () => {
    const params = buildParams();
    window.open(
      config.serverBaseUrl +
        "/rest/systemAuditEvents/exportPdf?" +
        params.toString(),
      "_blank",
    );
  };

  return (
    <>
      <br />
      <Grid fullWidth={true}>
        <Column lg={16}>
          <Section level={1}>
            <Heading className="page-heading-05">
              <FormattedMessage id="reports.systemAuditTrail" />
            </Heading>
          </Section>
        </Column>
      </Grid>
      <br />
      <Grid fullWidth={true}>
        <Column lg={4} md={4} sm={4}>
          <DatePicker
            datePickerType="single"
            dateFormat="Y-m-d"
            onChange={(dates, dateStr) => setStartDate(dateStr)}
          >
            <DatePickerInput
              id="startDate"
              placeholder="yyyy-mm-dd"
              labelText={intl.formatMessage({
                id: "systemAudit.filter.startDate",
              })}
            />
          </DatePicker>
        </Column>
        <Column lg={4} md={4} sm={4}>
          <DatePicker
            datePickerType="single"
            dateFormat="Y-m-d"
            onChange={(dates, dateStr) => setEndDate(dateStr)}
          >
            <DatePickerInput
              id="endDate"
              placeholder="yyyy-mm-dd"
              labelText={intl.formatMessage({
                id: "systemAudit.filter.endDate",
              })}
            />
          </DatePicker>
        </Column>
        <Column lg={4} md={4} sm={4}>
          <SearchableSelect
            id="entityType"
            labelText={intl.formatMessage({
              id: "systemAudit.filter.entityType",
            })}
            placeholder={allLabel}
            options={entityTypes}
            value={selectedEntityType}
            onChange={(newType) => {
              setSelectedEntityType(newType);
              if (newType !== PATIENT_ENTITY_NAME) {
                setSelectedPatient(null);
              }
            }}
          />
        </Column>
        <Column lg={4} md={4} sm={4}>
          <Dropdown
            id="action"
            titleText={intl.formatMessage({ id: "systemAudit.filter.action" })}
            items={actionOptions}
            itemToString={(item) => (item ? item.text : "")}
            onChange={({ selectedItem }) =>
              setSelectedAction(selectedItem ? selectedItem.id : "")
            }
            label={intl.formatMessage({ id: "systemAudit.filter.action" })}
          />
        </Column>
      </Grid>
      <br />
      <Grid fullWidth={true}>
        <Column lg={4} md={4} sm={4}>
          <SearchableSelect
            id="user"
            labelText={intl.formatMessage({ id: "systemAudit.filter.user" })}
            placeholder={allLabel}
            options={users}
            value={selectedUser}
            onChange={setSelectedUser}
          />
        </Column>
        <Column lg={4} md={4} sm={4}>
          <TextInput
            id="searchText"
            labelText={intl.formatMessage({
              id: "systemAudit.filter.searchText",
            })}
            placeholder={intl.formatMessage({
              id: "systemAudit.filter.searchText.placeholder",
            })}
            value={searchText}
            onChange={(e) => setSearchText(e.target.value)}
          />
        </Column>
      </Grid>
      {/* Patient picker — only relevant when filtering on the PATIENT entity.
          A specific patient must be selected before the audit trail can run.
          Wrapped in a bordered panel so it reads as a distinct sub-section,
          not as another filter input. */}
      {isPatientEntity && (
        <>
          <br />
          <Grid fullWidth={true}>
            <Column lg={16} md={8} sm={4}>
              <div className="bordered-section-panel">
                <div
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: "0.75rem",
                  }}
                >
                  <Tag type={selectedPatient?.patientPK ? "blue" : "gray"}>
                    <FormattedMessage
                      id="systemAudit.filter.selectedPatient"
                      defaultMessage="Selected Patient"
                    />
                    :{" "}
                    {selectedPatient?.patientPK
                      ? [selectedPatient.firstName, selectedPatient.lastName]
                          .filter(Boolean)
                          .join(" ") +
                        (selectedPatient.subjectNumber
                          ? ` (${selectedPatient.subjectNumber})`
                          : "")
                      : intl.formatMessage({
                          id: "systemAudit.filter.selectedPatient.none",
                          defaultMessage: "None",
                        })}
                  </Tag>
                  <Button
                    kind="ghost"
                    size="sm"
                    onClick={() => setShowPatientSearch((prev) => !prev)}
                  >
                    {selectedPatient?.patientPK ? (
                      <FormattedMessage
                        id="systemAudit.filter.selectAnotherPatient"
                        defaultMessage="Select Another Patient"
                      />
                    ) : (
                      <FormattedMessage
                        id="systemAudit.filter.selectPatient"
                        defaultMessage="Select Patient"
                      />
                    )}
                  </Button>
                  {selectedPatient?.patientPK && (
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() => {
                        setSelectedPatient(null);
                        setShowPatientSearch(false);
                      }}
                    >
                      <FormattedMessage
                        id="label.button.clear"
                        defaultMessage="Clear"
                      />
                    </Button>
                  )}
                </div>
                {showPatientSearch && (
                  <div style={{ marginTop: "1rem" }}>
                    <SearchPatientForm
                      getSelectedPatient={(patient) => {
                        setSelectedPatient(patient);
                        setShowPatientSearch(false);
                      }}
                    />
                  </div>
                )}
              </div>
            </Column>
          </Grid>
        </>
      )}
      <br />
      <Grid fullWidth={true}>
        <Column lg={16}>
          <Button onClick={handleSearch} style={{ marginRight: "1rem" }}>
            <FormattedMessage id="systemAudit.filter.search" />
            <Loading
              small={true}
              withOverlay={false}
              className={isLoading ? "show" : "hidden"}
            />
          </Button>
          <Button
            kind="secondary"
            onClick={handleExportCsv}
            style={{ marginRight: "1rem" }}
          >
            <FormattedMessage id="systemAudit.filter.export" />
          </Button>
          <Button kind="tertiary" onClick={handleExportPdf}>
            <FormattedMessage id="systemAudit.filter.exportPdf" />
          </Button>
        </Column>
      </Grid>
      <br />
      {events.length === 0 && !isLoading && (
        <Grid fullWidth={true}>
          <Column lg={16}>
            <p>
              <FormattedMessage id="systemAudit.noResults" />
            </p>
          </Column>
        </Grid>
      )}
      {events.length > 0 && (
        <Grid fullWidth={true}>
        <Column lg={16}>
          <DataTable rows={events} headers={headers} isSortable>
            {({ rows, headers, getHeaderProps, getTableProps }) => (
              <TableContainer>
                <Table {...getTableProps()}>
                  <TableHead>
                    <TableRow>
                      {headers.map((header) => (
                        <TableHeader
                          key={header.key}
                          {...getHeaderProps({ header })}
                        >
                          {header.header}
                        </TableHeader>
                      ))}
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {rows.map((row) => (
                      <TableRow key={row.id}>
                        {row.cells.map((cell) => (
                          <TableCell key={cell.id}>{cell.value}</TableCell>
                        ))}
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>
            )}
          </DataTable>
          <Pagination
            onChange={handlePageChange}
            page={page}
            pageSize={pageSize}
            pageSizes={[25, 50, 100]}
            totalItems={totalItems}
            forwardText={intl.formatMessage({ id: "pagination.forward" })}
            backwardText={intl.formatMessage({ id: "pagination.backward" })}
            itemRangeText={(min, max, total) =>
              intl.formatMessage(
                { id: "pagination.item-range" },
                { min, max, total },
              )
            }
            itemsPerPageText={intl.formatMessage({
              id: "pagination.items-per-page",
            })}
            itemText={(min, max) =>
              intl.formatMessage({ id: "pagination.item" }, { min, max })
            }
            pageNumberText={intl.formatMessage({
              id: "pagination.page-number",
            })}
            pageRangeText={(_current, total) =>
              intl.formatMessage({ id: "pagination.page-range" }, { total })
            }
            pageText={(page, pagesUnknown) =>
              intl.formatMessage(
                { id: "pagination.page" },
                { page: pagesUnknown ? "" : page },
              )
            }
          />
        </Column>
        </Grid>
      )}
    </>
  );
};

export default SystemAuditEvents;
