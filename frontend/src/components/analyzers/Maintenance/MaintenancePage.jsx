import React, {
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { useIntl } from "react-intl";
import { useLocation } from "react-router-dom";
import {
  Button,
  Column,
  DataTable,
  DatePickerInput,
  DismissibleTag,
  Dropdown,
  FilterableMultiSelect,
  Grid,
  InlineNotification,
  Link,
  Pagination,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextInput,
  Tile,
  Toggle,
} from "@carbon/react";
import { DatePicker } from "../../common/DatePicker";
import { Add, DocumentPdf } from "@carbon/icons-react";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import { Roles } from "../../utils/Utils";
import AnalyzerPageHeader from "../AnalyzerPageHeader";
import MaintenanceEventForm from "./MaintenanceEventForm";
import MaintenanceEventDetail from "./MaintenanceEventDetail";
import ServiceStatusPanel from "./ServiceStatusPanel";
import {
  archiveMaintenanceEvent,
  getMaintenanceEventTypes,
  getMaintenanceInstruments,
  getMaintenanceLog,
  isRefusal,
  maintenanceCertificateUrl,
  unarchiveMaintenanceEvent,
  verifyMaintenanceEvent,
} from "../../../services/analyzerMaintenanceService";
import {
  ISO_DATE,
  MAINTENANCE_OUTCOMES,
  OUTCOME_TAG_TYPE,
  refusalText,
  toIsoDate,
} from "./maintenanceText";
import "./MaintenancePage.css";

const ALL = "";
const PAGE_SIZES = [20, 50, 100];

/**
 * The instruments' maintenance log, /analyzers/maintenance (OGC-1015 FR-B1 to
 * FR-B8): events for every instrument or the ones picked, the summary counts,
 * the filters, Log new event as an inline row, and the expanded row with
 * Verify and Archive. Due states come from the server's one rule; the page
 * never works them out from dates.
 */
const MaintenancePage = () => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const location = useLocation();
  const { userSessionDetails = {} } =
    useContext(UserSessionDetailsContext) || {};
  const roles = userSessionDetails.roles || [];
  const isAdmin = roles.includes(Roles.GLOBAL_ADMIN);
  const canLog = isAdmin || roles.includes(Roles.RESULTS);
  const canVerify = isAdmin || roles.includes(Roles.VALIDATION);
  const canSetStatus = isAdmin || roles.includes(Roles.VALIDATION);

  const [instruments, setInstruments] = useState([]);
  const [types, setTypes] = useState([]);
  const [scope, setScope] = useState(() =>
    new URLSearchParams(location.search).getAll("analyzerId"),
  );
  const [showArchived, setShowArchived] = useState(false);
  const [log, setLog] = useState(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [reload, setReload] = useState(0);
  const [typeFilter, setTypeFilter] = useState(ALL);
  const [outcomeFilter, setOutcomeFilter] = useState(ALL);
  const [vendorSearch, setVendorSearch] = useState("");
  const [dateRange, setDateRange] = useState(["", ""]);
  const [hasCertificate, setHasCertificate] = useState(false);
  const [filtersCleared, setFiltersCleared] = useState(0);
  const [form, setForm] = useState(null);
  const [expandedId, setExpandedId] = useState(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState(null);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(PAGE_SIZES[0]);
  const [pendingOpenId, setPendingOpenId] = useState(null);
  const sortedIds = useRef([]);

  useEffect(() => {
    const controller = new AbortController();
    getMaintenanceEventTypes(setTypes, controller.signal);
    return () => controller.abort();
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    getMaintenanceInstruments(setInstruments, controller.signal);
    return () => controller.abort();
  }, [reload]);

  useEffect(() => {
    const controller = new AbortController();
    getMaintenanceLog(
      { analyzerIds: scope, showArchived },
      (response) => {
        setLoadFailed(response === null);
        setLog(response);
      },
      controller.signal,
    );
    return () => controller.abort();
  }, [scope, showArchived, reload]);

  const refresh = useCallback(() => setReload((count) => count + 1), []);
  const firstPage =
    (setter) =>
    (...args) => {
      setter(...args);
      setPage(1);
    };
  const changeScope = firstPage(setScope);
  const changeArchived = firstPage(setShowArchived);
  const changeType = firstPage(setTypeFilter);
  const changeOutcome = firstPage(setOutcomeFilter);
  const changeVendor = firstPage(setVendorSearch);
  const changeDates = firstPage(setDateRange);
  const changeHasCertificate = firstPage(setHasCertificate);
  const changeDateEnd = (index, value) =>
    changeDates((current) =>
      index === 0 ? [value, current[1]] : [current[0], value],
    );
  const dateFilter = (index, id, labelId) => (
    <DatePicker
      key={`${id}-${filtersCleared}`}
      datePickerType="single"
      dateFormat="Y-m-d"
      onChange={(dates) =>
        changeDateEnd(index, dates && dates[0] ? toIsoDate(dates[0]) : "")
      }
    >
      <DatePickerInput
        id={id}
        data-testid={id}
        size="sm"
        labelText={t(labelId)}
        placeholder="yyyy-mm-dd"
        onChange={(event) => {
          const text = event.target.value.trim();
          if (!text || ISO_DATE.test(text)) {
            changeDateEnd(index, text);
          }
        }}
      />
    </DatePicker>
  );
  const scopeItems = useMemo(
    () =>
      instruments.map((instrument) => ({
        id: instrument.id,
        text: instrument.retired
          ? intl.formatMessage(
              { id: "analyzer.maintenance.scope.retiredName" },
              { name: instrument.name },
            )
          : instrument.name,
      })),
    [instruments, intl],
  );
  const retiredIds = useMemo(
    () =>
      new Set(
        instruments
          .filter((instrument) => instrument.retired)
          .map((instrument) => instrument.id),
      ),
    [instruments],
  );
  const selectedScope = scopeItems.filter((item) => scope.includes(item.id));
  const single = scope.length === 1;
  const statusInstrument = single
    ? instruments.find(
        (instrument) => instrument.id === scope[0] && !instrument.retired,
      )
    : null;
  const events = log?.events || [];
  const shown = useMemo(
    () =>
      events.filter((event) => {
        if (typeFilter && event.eventTypeId !== typeFilter) return false;
        if (outcomeFilter && event.outcome !== outcomeFilter) return false;
        if (
          hasCertificate &&
          !event.certificateNumber &&
          !event.certificateFileName
        )
          return false;
        if (
          vendorSearch.trim() &&
          !(event.vendor || "")
            .toLowerCase()
            .includes(vendorSearch.trim().toLowerCase())
        )
          return false;
        if (dateRange[0] && event.performedDate < dateRange[0]) return false;
        if (dateRange[1] && event.performedDate > dateRange[1]) return false;
        return true;
      }),
    [
      events,
      typeFilter,
      outcomeFilter,
      hasCertificate,
      vendorSearch,
      dateRange,
    ],
  );
  const lastPage = Math.max(1, Math.ceil(shown.length / pageSize));
  useEffect(() => {
    if (page > lastPage) {
      setPage(lastPage);
    }
  }, [page, lastPage]);
  const byId = useMemo(
    () => Object.fromEntries(events.map((event) => [event.id, event])),
    [events],
  );

  const headers = [
    ...(single
      ? []
      : [
          {
            key: "instrument",
            header: t("label.analyzer.maintenance.column.analyzer"),
          },
        ]),
    { key: "date", header: t("label.analyzer.maintenance.column.date") },
    { key: "type", header: t("label.analyzer.maintenance.column.type") },
    { key: "outcome", header: t("label.analyzer.maintenance.column.outcome") },
    { key: "certificate", header: t("analyzer.maintenance.certificate") },
    { key: "nextDue", header: t("analyzer.maintenance.validUntilOrNextDue") },
    { key: "edit", header: "", isSortable: false },
  ];
  const rows = shown.map((event) => ({
    id: event.id,
    instrument: event.analyzerName || "",
    date: event.performedDate || "",
    type: event.eventType || "",
    outcome: t(`analyzer.maintenance.outcome.${event.outcome}`),
    certificate: event.certificateNumber || "",
    nextDue: event.nextDueDate || "",
    edit: "",
  }));

  const answer = (successKey) => (response) => {
    setBusy(false);
    if (isRefusal(response)) {
      setNotice({ kind: "error", text: refusalText(intl, response) });
      if (
        response?.messageKey === "analyzer.maintenance.error.changedSinceOpened"
      ) {
        refresh();
      }
      return;
    }
    setNotice({ kind: "success", text: t(successKey) });
    refresh();
  };
  const run = (action, event, successKey) => {
    setBusy(true);
    setNotice(null);
    action(event.id, answer(successKey));
  };

  const openForm = (mode, initial) => {
    setNotice(null);
    setForm({ mode, initial, key: Date.now() });
  };

  const cell = (event, key) => {
    switch (key) {
      case "instrument":
        return (
          <>
            <strong>{event.analyzerName}</strong>
            {event.analyzerKind && (
              <span className="maintenance-secondary">
                {event.analyzerKind}
              </span>
            )}
          </>
        );
      case "date":
        return <span className="maintenance-date">{event.performedDate}</span>;
      case "type":
        return event.eventType;
      case "outcome":
        return (
          <>
            <Tag size="sm" type={OUTCOME_TAG_TYPE[event.outcome] || "gray"}>
              {t(`analyzer.maintenance.outcome.${event.outcome}`)}
            </Tag>
            {event.verifiedByUserId && (
              <Tag
                size="sm"
                type="teal"
                data-testid={`maintenance-verified-tag-${event.id}`}
              >
                {t("analyzer.maintenance.tag.verified")}
              </Tag>
            )}
            {event.archived && (
              <Tag
                size="sm"
                type="gray"
                data-testid={`maintenance-archived-tag-${event.id}`}
              >
                {t("label.analyzer.maintenance.tag.archivedShort")}
              </Tag>
            )}
          </>
        );
      case "certificate":
        return (
          <span className="maintenance-certificate">
            {event.certificateNumber}
            {event.certificateFileName && (
              <Link
                href={maintenanceCertificateUrl(event.id)}
                target="_blank"
                rel="noopener noreferrer"
                className="maintenance-pdf-link"
                aria-label={t("analyzer.maintenance.viewCertificate")}
                title={t("analyzer.maintenance.viewCertificate")}
                data-testid={`maintenance-pdf-${event.id}`}
              >
                <DocumentPdf />
              </Link>
            )}
          </span>
        );
      case "nextDue":
        return (
          <>
            <span className="maintenance-date">{event.nextDueDate}</span>
            {event.dueState === "OVERDUE" && (
              <Tag
                size="sm"
                type="red"
                data-testid={`maintenance-due-${event.id}`}
              >
                {t("analyzer.maintenance.due.overdue")}
              </Tag>
            )}
            {event.dueState === "DUE_SOON" && (
              <Tag
                size="sm"
                type="warm-gray"
                data-testid={`maintenance-due-${event.id}`}
              >
                {t("analyzer.maintenance.due.soon")}
              </Tag>
            )}
          </>
        );
      case "edit":
        return (
          <Button
            kind="ghost"
            size="sm"
            onClick={() =>
              setExpandedId(expandedId === event.id ? null : event.id)
            }
            aria-expanded={expandedId === event.id}
            data-testid={`maintenance-row-edit-${event.id}`}
          >
            {t("analyzer.maintenance.row.edit")}
          </Button>
        );
      default:
        return null;
    }
  };

  /**
   * Opens an event named by the status panel. An event the filters hide is
   * shown by clearing them, with a notice saying so: the click otherwise
   * changed nothing on screen. The date filters are remounted to clear the
   * text they show. The page is chosen after the next render, from the rows
   * in the order the table sorts them, so a sorted column still lands on the
   * page that shows the event.
   */
  const openEvent = (eventId) => {
    const hidden =
      !shown.some((event) => event.id === eventId) &&
      events.some((event) => event.id === eventId);
    if (hidden) {
      setTypeFilter(ALL);
      setOutcomeFilter(ALL);
      setVendorSearch("");
      setDateRange(["", ""]);
      setHasCertificate(false);
      setFiltersCleared((count) => count + 1);
      setNotice({
        kind: "info",
        text: t("analyzer.maintenance.filtersClearedToOpen"),
      });
    }
    setPendingOpenId(eventId);
    setExpandedId(eventId);
  };
  useEffect(() => {
    if (pendingOpenId === null) {
      return;
    }
    const index = sortedIds.current.indexOf(pendingOpenId);
    if (index >= 0) {
      setPage(Math.floor(index / pageSize) + 1);
    }
    setPendingOpenId(null);
  }, [pendingOpenId, pageSize]);
  const typeItems = [
    { id: ALL, text: t("analyzer.maintenance.filter.allTypes") },
    ...types.map((type) => ({ id: type.id, text: type.label })),
  ];
  const outcomeItems = [
    { id: ALL, text: t("analyzer.maintenance.filter.allOutcomes") },
    ...MAINTENANCE_OUTCOMES.map((outcome) => ({
      id: outcome,
      text: t(`analyzer.maintenance.outcome.${outcome}`),
    })),
  ];

  return (
    <div className="maintenance-page" data-testid="maintenance-page">
      <AnalyzerPageHeader
        testId="maintenance-header"
        breadcrumbs={[
          { label: "home.label", link: "/" },
          { label: "analyzer.page.hierarchy.root", link: "/analyzers" },
          {
            label: "analyzer.navigation.maintenance",
            link: "/analyzers/maintenance",
            isCurrentPage: true,
          },
        ]}
        title={t("label.analyzer.maintenance.title")}
        subtitle={t("analyzer.maintenance.subtitle")}
        actions={
          canLog && (
            <Button
              kind="primary"
              renderIcon={Add}
              disabled={!!form}
              onClick={() =>
                openForm(
                  "new",
                  single && !retiredIds.has(scope[0])
                    ? { analyzerId: scope[0] }
                    : null,
                )
              }
              data-testid="maintenance-log-new"
            >
              {t("label.analyzer.maintenance.button.logNew")}
            </Button>
          )
        }
      />
      <Grid fullWidth>
        <Column lg={16} md={8} sm={4}>
          <div className="maintenance-scope">
            <FilterableMultiSelect
              id="maintenance-scope"
              data-testid="maintenance-scope"
              titleText={t("label.analyzers.maintenance.scope.label")}
              placeholder={t("label.analyzers.maintenance.scope.allAnalyzers")}
              items={scopeItems}
              itemToString={(item) => (item ? item.text : "")}
              selectedItems={selectedScope}
              onChange={({ selectedItems }) =>
                changeScope(selectedItems.map((item) => item.id))
              }
            />
            <div className="maintenance-scope__chips">
              {selectedScope.map((item) => (
                <DismissibleTag
                  key={item.id}
                  type="blue"
                  text={item.text}
                  title={t("analyzer.maintenance.scope.remove")}
                  dismissTooltipLabel={t("analyzer.maintenance.scope.remove")}
                  onClose={() =>
                    changeScope(scope.filter((id) => id !== item.id))
                  }
                  data-testid={`maintenance-scope-chip-${item.id}`}
                />
              ))}
            </div>
          </div>
          {statusInstrument && (
            <ServiceStatusPanel
              key={scope[0]}
              analyzerId={scope[0]}
              types={types}
              canSetStatus={canSetStatus}
              canManage={isAdmin}
              reloadToken={reload}
              onChanged={refresh}
              onOpenEvent={openEvent}
            />
          )}
          {log && !statusInstrument && (
            <Tile
              className="maintenance-summary"
              data-testid="maintenance-summary"
            >
              <span data-testid="maintenance-summary-shown">
                {t("label.analyzers.maintenance.summary.shown", {
                  count: shown.length,
                })}
              </span>
              <span
                className={
                  log.overdue > 0 ? "maintenance-summary__alert" : undefined
                }
                data-testid="maintenance-summary-overdue"
              >
                {t("label.analyzer.maintenance.summary.overdue", {
                  count: log.overdue,
                })}
              </span>
              <span data-testid="maintenance-summary-due30">
                {t("label.analyzer.maintenance.summary.due30", {
                  count: log.dueIn30Days,
                })}
              </span>
              <span
                className={
                  log.outOfService > 0
                    ? "maintenance-summary__alert"
                    : undefined
                }
                data-testid="maintenance-summary-out-of-service"
              >
                {t("label.analyzer.maintenance.summary.outOfService", {
                  count: log.outOfService || 0,
                })}
              </span>
            </Tile>
          )}
          <div className="maintenance-toolbar">
            <Dropdown
              id="maintenance-filter-type"
              data-testid="maintenance-filter-type"
              size="sm"
              titleText={t("label.analyzer.maintenance.column.type")}
              label={t("analyzer.maintenance.filter.allTypes")}
              items={typeItems}
              itemToString={(item) => (item ? item.text : "")}
              selectedItem={typeItems.find((item) => item.id === typeFilter)}
              onChange={({ selectedItem }) =>
                changeType(selectedItem ? selectedItem.id : ALL)
              }
            />
            <Dropdown
              id="maintenance-filter-outcome"
              data-testid="maintenance-filter-outcome"
              size="sm"
              titleText={t("label.analyzer.maintenance.column.outcome")}
              label={t("analyzer.maintenance.filter.allOutcomes")}
              items={outcomeItems}
              itemToString={(item) => (item ? item.text : "")}
              selectedItem={outcomeItems.find(
                (item) => item.id === outcomeFilter,
              )}
              onChange={({ selectedItem }) =>
                changeOutcome(selectedItem ? selectedItem.id : ALL)
              }
            />
            {dateFilter(
              0,
              "maintenance-filter-from",
              "analyzer.maintenance.filter.from",
            )}
            {dateFilter(
              1,
              "maintenance-filter-to",
              "analyzer.maintenance.filter.to",
            )}
            <TextInput
              id="maintenance-filter-vendor"
              data-testid="maintenance-filter-vendor"
              size="sm"
              labelText={t("analyzer.maintenance.filter.vendor")}
              value={vendorSearch}
              onChange={(event) => changeVendor(event.target.value)}
            />
            <Toggle
              id="maintenance-has-certificate"
              data-testid="maintenance-has-certificate"
              size="sm"
              labelText={t("analyzer.maintenance.filter.hasCertificate")}
              toggled={hasCertificate}
              onToggle={(value) => changeHasCertificate(value)}
            />
            <Toggle
              id="maintenance-show-archived"
              data-testid="maintenance-show-archived"
              size="sm"
              labelText={t("label.analyzer.maintenance.toolbar.showArchived")}
              toggled={showArchived}
              onToggle={(value) => changeArchived(value)}
            />
          </div>
          {notice && (
            <InlineNotification
              kind={notice.kind}
              lowContrast
              title={notice.text}
              onCloseButtonClick={() => setNotice(null)}
              data-testid={`maintenance-notice-${notice.kind}`}
            />
          )}
          {loadFailed && (
            <InlineNotification
              kind="error"
              lowContrast
              hideCloseButton
              title={t("analyzer.maintenance.error.loadFailed")}
              data-testid="maintenance-load-failed"
            />
          )}
          <DataTable rows={rows} headers={headers} isSortable size="sm">
            {({
              rows: sortedRows,
              headers: tableHeaders,
              getHeaderProps,
              getTableProps,
            }) => {
              sortedIds.current = sortedRows.map((row) => row.id);
              const start = (page - 1) * pageSize;
              const pageRows = sortedRows.slice(start, start + pageSize);
              return (
                <TableContainer>
                  <Table {...getTableProps()} data-testid="maintenance-table">
                    <TableHead>
                      <TableRow>
                        {tableHeaders.map((header) => {
                          const { key, ...headerProps } = getHeaderProps({
                            header,
                            isSortable: header.isSortable !== false,
                          });
                          return (
                            <TableHeader
                              key={key || header.key}
                              {...headerProps}
                            >
                              {header.header}
                            </TableHeader>
                          );
                        })}
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {form && (
                        <TableRow data-testid="maintenance-form-row">
                          <TableCell colSpan={tableHeaders.length}>
                            <MaintenanceEventForm
                              key={form.key}
                              instruments={instruments}
                              types={types}
                              initial={form.initial}
                              mode={form.mode}
                              onCancel={() => setForm(null)}
                              onStale={refresh}
                              onSaved={(saved, options) => {
                                if (!options?.keepOpen) {
                                  setForm(null);
                                }
                                setExpandedId(saved?.id || null);
                                setNotice({
                                  kind: "success",
                                  text: t(
                                    options?.updated
                                      ? "analyzer.maintenance.saved.updated"
                                      : "analyzer.maintenance.saved.logged",
                                  ),
                                });
                                refresh();
                              }}
                            />
                          </TableCell>
                        </TableRow>
                      )}
                      {pageRows.map((row) => {
                        const event = byId[row.id];
                        if (!event) return null;
                        return (
                          <React.Fragment key={row.id}>
                            <TableRow
                              className={
                                event.archived
                                  ? "maintenance-row--archived"
                                  : undefined
                              }
                              data-testid={`maintenance-row-${row.id}`}
                            >
                              {tableHeaders.map((header) => (
                                <TableCell key={header.key}>
                                  {cell(event, header.key)}
                                </TableCell>
                              ))}
                            </TableRow>
                            {expandedId === row.id && (
                              <TableRow>
                                <TableCell colSpan={tableHeaders.length}>
                                  <MaintenanceEventDetail
                                    event={event}
                                    correctsDate={
                                      byId[event.correctsEventId]?.performedDate
                                    }
                                    currentUserId={userSessionDetails.userId}
                                    canLog={canLog}
                                    canVerify={canVerify}
                                    instrumentRetired={retiredIds.has(
                                      event.analyzerId,
                                    )}
                                    busy={busy}
                                    onVerify={(target) => {
                                      setBusy(true);
                                      setNotice(null);
                                      verifyMaintenanceEvent(
                                        target.id,
                                        target.version,
                                        answer(
                                          "analyzer.maintenance.saved.verified",
                                        ),
                                      );
                                    }}
                                    onArchive={(target) =>
                                      run(
                                        archiveMaintenanceEvent,
                                        target,
                                        "analyzer.maintenance.saved.archived",
                                      )
                                    }
                                    onUnarchive={(target) =>
                                      run(
                                        unarchiveMaintenanceEvent,
                                        target,
                                        "analyzer.maintenance.saved.unarchived",
                                      )
                                    }
                                    onEdit={(target) =>
                                      openForm("edit", target)
                                    }
                                    onCorrect={(target) =>
                                      openForm("correction", {
                                        ...target,
                                        correctsEventId: target.id,
                                        correctsDate: target.performedDate,
                                      })
                                    }
                                  />
                                </TableCell>
                              </TableRow>
                            )}
                          </React.Fragment>
                        );
                      })}
                      {log && pageRows.length === 0 && !form && (
                        <TableRow>
                          <TableCell
                            colSpan={tableHeaders.length}
                            data-testid="maintenance-empty"
                          >
                            {t("analyzer.maintenance.empty")}
                          </TableCell>
                        </TableRow>
                      )}
                    </TableBody>
                  </Table>
                </TableContainer>
              );
            }}
          </DataTable>
          {shown.length > PAGE_SIZES[0] && (
            <Pagination
              page={page}
              pageSize={pageSize}
              pageSizes={PAGE_SIZES}
              totalItems={shown.length}
              onChange={({ page: nextPage, pageSize: nextSize }) => {
                setPage(nextPage);
                setPageSize(nextSize);
              }}
            />
          )}
        </Column>
      </Grid>
    </div>
  );
};

export default MaintenancePage;
