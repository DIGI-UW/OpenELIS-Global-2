import React, { useCallback, useEffect, useState } from "react";
import {
  Button,
  DataTableSkeleton,
  DatePickerInput,
  Dropdown,
  Modal,
  Pagination,
  Search,
} from "@carbon/react";
import { DatePicker } from "../../common/DatePicker";
import { Download, DocumentPdf } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import config from "../../../config.json";
import {
  getFromOpenElisServer,
  toLocalIsoDate,
  toLocalIsoDateTime,
} from "../../utils/Utils";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import SearchableSelect from "../../common/SearchableSelect";
import QASimpleTable from "../common/QASimpleTable";
import QAEmptyState from "../common/QAEmptyState";
import { lastDays } from "../common/qaDates";
import { labTimeZone, labWallClock } from "../../utils/labClock";
import "../common/QAStyles.css";

/**
 * Electronic Signature Log (OGC-702) at /qa/qms/e-signature-log: filterable,
 * paginated read over the unified electronic_signature table. Read-only;
 * export is OGC-703.
 */

const breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "sideNav.label.qa", link: "" },
  { label: "sideNav.label.qa.qms", link: "" },
  { label: "sideNav.label.qa.qms.esigLog", link: "" },
];

const HEADERS = [
  { key: "signedAt", labelKey: "qa.qms.esigLog.column.signedAtInZone" },
  { key: "signer", labelKey: "qa.qms.esigLog.column.signer" },
  { key: "action", labelKey: "common.action" },
  { key: "subject", labelKey: "qa.qms.esigLog.column.subject" },
  { key: "reason", labelKey: "storage.audit.reason" },
];

const MEANINGS = [
  "AUTHORED",
  "MODIFIED",
  "REVIEWED",
  "VALIDATED_AND_RELEASED",
  "REJECTED",
];

const SEARCH_DELAY_MS = 300;

const RECORD_TYPES = [
  "RESULT",
  "RESULT_BATCH",
  "ANALYSIS",
  "VALIDATION",
  "VALIDATION_BATCH",
  "QC_RESULT",
  "REPORT",
];

function defaultFilters() {
  return {
    ...lastDays(30),
    signerId: "",
    meaning: "",
    recordType: "",
  };
}

const ESignatureLog = () => {
  const intl = useIntl();
  const [draft, setDraft] = useState(defaultFilters);
  const [applied, setApplied] = useState(defaultFilters);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(25);
  const [search, setSearch] = useState("");
  const [text, setText] = useState("");
  const [users, setUsers] = useState([]);
  // "csv" | "pdf" while the empty-filter export confirm is open
  const [pendingExport, setPendingExport] = useState(null);
  // undefined = loading, null = fetch yielded no data
  const [data, setData] = useState();

  const allLabel = intl.formatMessage({ id: "common.all" });

  useEffect(() => {
    getFromOpenElisServer("/rest/users", (response) => {
      if (Array.isArray(response)) {
        setUsers(response);
      }
    });
  }, []);

  useEffect(() => {
    const typed = search.trim();
    if (typed === text) {
      return undefined;
    }
    const timer = setTimeout(() => {
      setPage(0);
      setText(typed);
    }, SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [search, text]);

  const buildFilterParams = useCallback(
    () =>
      new URLSearchParams(
        Object.entries({ ...applied, text }).filter(
          ([, value]) => value !== "",
        ),
      ),
    [applied, text],
  );

  const fetchLog = useCallback(() => {
    setData(undefined);
    const params = buildFilterParams();
    params.set("page", page);
    params.set("pageSize", pageSize);
    getFromOpenElisServer(`/rest/esig/log?${params}`, (res) =>
      setData(res ?? null),
    );
  }, [buildFilterParams, page, pageSize]);

  useEffect(() => {
    fetchLog();
  }, [fetchLog]);

  const handleDates = (dates) => {
    if (dates.length === 2) {
      setDraft({
        ...draft,
        fromDate: toLocalIsoDate(dates[0]),
        toDate: toLocalIsoDate(dates[1]),
      });
    }
  };

  const applyFilters = () => {
    setPage(0);
    setApplied(draft);
  };

  const clearFilters = () => {
    const defaults = defaultFilters();
    setDraft(defaults);
    setPage(0);
    setApplied(defaults);
    setSearch("");
    setText("");
  };

  const openExport = (format) => {
    const endpoint = format === "pdf" ? "exportPdf" : "export";
    window.open(
      `${config.serverBaseUrl}/rest/esig/log/${endpoint}?${buildFilterParams()}`,
      "_blank",
    );
  };

  // Empty-filter export warns first (OGC-703): only the date range is set,
  // so the export may cover everything up to the 10,000-row cap.
  const handleExport = (format) => {
    if (applied.signerId || applied.meaning || applied.recordType || text) {
      openExport(format);
    } else {
      setPendingExport(format);
    }
  };

  const meaningLabel = (meaning) =>
    intl.formatMessage({ id: `qa.qms.esigLog.meaning.${meaning}` });

  const meaningItems = [
    { id: "", label: allLabel },
    ...MEANINGS.map((m) => ({ id: m, label: meaningLabel(m) })),
  ];
  const recordTypeLabel = (type) =>
    intl.formatMessage({ id: `qa.qms.esigLog.recordType.${type}` });
  const recordTypeItems = [
    { id: "", label: allLabel },
    ...RECORD_TYPES.map((t) => ({ id: t, label: recordTypeLabel(t) })),
  ];
  const userOptions = users.map((u) => ({ id: String(u.id), value: u.value }));

  const headers = HEADERS.map((header) =>
    header.key === "signedAt"
      ? { ...header, labelValues: { zone: labTimeZone() } }
      : header,
  );
  const rows = (data?.items || []).map((item) => ({
    id: String(item.signatureId),
    signedAt: item.signedAt
      ? toLocalIsoDateTime(labWallClock(item.signedAt))
      : "—",
    signer: item.signerNamePrinted || "—",
    action: item.signatureMeaning ? meaningLabel(item.signatureMeaning) : "—",
    subject:
      item.subject ||
      (item.recordType
        ? `${recordTypeLabel(item.recordType)} ${item.recordId}`
        : "—"),
    reason: item.rejectionReason || "—",
  }));

  return (
    <div className="pageContent">
      <PageBreadCrumb breadcrumbs={breadcrumbs} />
      <h2>
        <FormattedMessage id="sideNav.label.qa.qms.esigLog" />
      </h2>
      <p className="qi-dashboard__subtitle">
        <FormattedMessage id="qa.qms.esigLog.subtitle" />
      </p>
      <Search
        id="esig-log-search"
        size="lg"
        labelText={intl.formatMessage({ id: "qa.qms.esigLog.search" })}
        placeholder={intl.formatMessage({ id: "qa.qms.esigLog.search" })}
        value={search}
        onChange={(event) => setSearch(event.target.value)}
      />
      <div className="qi-dashboard__controls" data-testid="esig-log-filters">
        <DatePicker
          datePickerType="range"
          dateFormat="Y-m-d"
          value={[draft.fromDate, draft.toDate]}
          onChange={handleDates}
        >
          <DatePickerInput
            id="esig-log-from"
            labelText={intl.formatMessage({ id: "reports.tat.dateRangeFrom" })}
            placeholder="yyyy-mm-dd"
          />
          <DatePickerInput
            id="esig-log-to"
            labelText={intl.formatMessage({ id: "reports.tat.dateRangeTo" })}
            placeholder="yyyy-mm-dd"
          />
        </DatePicker>
        <Dropdown
          id="esig-log-meaning"
          className="qi-dashboard__filter"
          titleText={intl.formatMessage({
            id: "common.action",
          })}
          label={allLabel}
          items={meaningItems}
          itemToString={(item) => item?.label || ""}
          selectedItem={meaningItems.find((i) => i.id === draft.meaning)}
          onChange={({ selectedItem }) =>
            setDraft({ ...draft, meaning: selectedItem?.id || "" })
          }
        />
        <Dropdown
          id="esig-log-record-type"
          className="qi-dashboard__filter"
          titleText={intl.formatMessage({
            id: "qa.qms.esigLog.filter.subjectType",
          })}
          label={allLabel}
          items={recordTypeItems}
          itemToString={(item) => item?.label || ""}
          selectedItem={recordTypeItems.find((i) => i.id === draft.recordType)}
          onChange={({ selectedItem }) =>
            setDraft({ ...draft, recordType: selectedItem?.id || "" })
          }
        />
        <SearchableSelect
          id="esig-log-user"
          className="qi-dashboard__filter"
          labelText={intl.formatMessage({ id: "common.user" })}
          placeholder={allLabel}
          options={userOptions}
          value={draft.signerId}
          onChange={(signerId) => setDraft({ ...draft, signerId })}
        />
        <Button
          size="md"
          onClick={applyFilters}
          data-testid="esig-log-apply-filters"
        >
          {intl.formatMessage({ id: "qa.qms.esigLog.filter.apply" })}
        </Button>
        <Button
          kind="ghost"
          size="md"
          onClick={clearFilters}
          data-testid="esig-log-clear-filters"
        >
          {intl.formatMessage({ id: "label.clear" })}
        </Button>
        <Button
          kind="ghost"
          size="md"
          renderIcon={Download}
          onClick={() => handleExport("csv")}
          data-testid="esig-log-export-csv"
        >
          {intl.formatMessage({ id: "reports.tat.exportCsv" })}
        </Button>
        <Button
          kind="ghost"
          size="md"
          renderIcon={DocumentPdf}
          onClick={() => handleExport("pdf")}
          data-testid="esig-log-export-pdf"
        >
          {intl.formatMessage({ id: "common.exportPdf" })}
        </Button>
      </div>
      <Modal
        open={!!pendingExport}
        size="sm"
        modalHeading={intl.formatMessage({
          id: "qa.qms.esigLog.export.confirm.title",
        })}
        primaryButtonText={intl.formatMessage({
          id: "reports.export",
        })}
        secondaryButtonText={intl.formatMessage({
          id: "common.cancel",
        })}
        onRequestSubmit={() => {
          openExport(pendingExport);
          setPendingExport(null);
        }}
        onRequestClose={() => setPendingExport(null)}
      >
        <FormattedMessage id="qa.qms.esigLog.export.confirm.body" />
      </Modal>
      {data === undefined ? (
        <DataTableSkeleton columnCount={HEADERS.length} rowCount={5} />
      ) : data === null ? (
        <p className="qi-tile__message">
          <FormattedMessage id="qa.qms.esigLog.error" />
        </p>
      ) : rows.length === 0 ? (
        <QAEmptyState
          titleKey={text ? "searchableList.noMatch" : "qa.empty.esigLog.title"}
          subheadKey="qa.empty.esigLog.subhead"
          values={{ query: text }}
        />
      ) : (
        <>
          <QASimpleTable rows={rows} headers={headers} />
          <Pagination
            page={page + 1}
            pageSize={pageSize}
            pageSizes={[25, 50, 100]}
            totalItems={data.totalCount}
            onChange={({ page: newPage, pageSize: newPageSize }) => {
              setPage(newPage - 1);
              setPageSize(newPageSize);
            }}
          />
        </>
      )}
    </div>
  );
};

export default ESignatureLog;
