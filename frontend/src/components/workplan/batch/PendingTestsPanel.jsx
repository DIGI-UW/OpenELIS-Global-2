import React, { useContext, useEffect, useMemo, useRef, useState } from "react";
import {
  Button,
  Checkbox,
  FilterableMultiSelect,
  InlineNotification,
  Pagination,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextInput,
} from "@carbon/react";
import { Add, Printer } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import { useHistory } from "react-router-dom";
import CustomDatePicker from "../../common/CustomDatePicker";
import QcLayoutSelect from "./QcLayoutSelect";
import { ConfigurationContext } from "../../layout/Layout";
import {
  convertAlphaNumLabNumForDisplay,
  getFromOpenElisServer,
} from "../../utils/Utils";
import EQABadge from "../../eqa/EQABadge";
import {
  BATCH_ENDPOINT,
  MAX_BATCH_NAME_LENGTH,
  displayDateToIso,
  isoDatePreset,
  isoTextToDisplayDate,
  priorityTagType,
} from "./batchWorkplanUtils";

const COLUMNS = [
  { key: "accessionNumber", label: "workplan.batch.column.labNumber" },
  { key: "patientName", label: "workplan.batch.column.patient" },
  { key: "testName", label: "workplan.batch.column.test" },
  { key: "panelName", label: "workplan.batch.column.panel" },
  { key: "testSectionName", label: "workplan.batch.column.unit" },
  { key: "priority", label: "workplan.batch.column.priority" },
  { key: "orderDate", label: "workplan.batch.column.orderDate" },
  { key: "sampleType", label: "workplan.batch.column.sampleType" },
];

const SEARCH_DELAY_MS = 300;

const EMPTY_PAGE = {
  items: [],
  total: 0,
  tests: [],
  panels: [],
  units: [],
  priorities: [],
};

const NO_SORT = { key: null, direction: "NONE" };

const nextSort = (current, key) => {
  if (current.key !== key) return { key, direction: "ASC" };
  if (current.direction === "ASC") return { key, direction: "DESC" };
  return NO_SORT;
};

/** A sort preset from the page address (OGC-1807), when the list knows it. */
const presetSort = (key, direction) =>
  COLUMNS.some((column) => column.key === key) &&
  (direction === "ASC" || direction === "DESC")
    ? { key, direction }
    : NO_SORT;

/** Carbon repeats the current selection when a filter's options refresh. */
const sameSelection = (next, current) =>
  next.length === current.length &&
  next.every((item, index) => item.id === current[index].id);

/** The order priorities the server knows (OrderPriority). */
const PRIORITIES = ["ROUTINE", "ASAP", "STAT", "TIMED", "FUTURE_STAT"];

const isNumericId = (value) => /^\d+$/.test(value);
const isPriority = (value) => PRIORITIES.includes(value);

/**
 * A filter preset from the page address (OGC-1807), kept by id until the
 * filter's options arrive with its name. A value the filter cannot hold is
 * dropped; an id no pending test has stays, and the list shows none.
 */
const presetItems = (values, accepts) =>
  Array.from(new Set((values || []).filter(accepts))).map((id) => ({
    id,
    name: id,
    preset: true,
  }));

/**
 * The date pickers keep what they were mounted with, so a preset date remounts
 * its picker once the site's date format is known.
 */
const datePickerKey = (name, typed, dateLocale) =>
  typed === null
    ? `${name}-preset-${dateLocale || ""}`
    : `${name}-${typed === "" ? "empty" : "set"}`;

/** A preset item shows as its option once the options name it. */
const withOptionNames = (selected, options) => {
  if (!selected.some((item) => item.preset)) return selected;
  return selected.map((item) => {
    if (!item.preset) return item;
    const option = options.find(
      (candidate) => String(candidate.id) === item.id,
    );
    return option || item;
  });
};

/**
 * Pending Tests (OGC-427 FR-WP-002..007, FR-BA-001/002): every pending test the
 * user may work, filtered by test, panel, lab unit, priority and order date,
 * searchable and sortable, and grouped into a batch from the selection. The
 * server pages, filters, searches and sorts (OGC-1588), so the whole pending
 * pool is reachable rather than the 500 oldest tests.
 */
export default function PendingTestsPanel({
  refreshToken,
  loading,
  canCreate,
  onCreateBatch,
  draftBatches = [],
  onAddToBatch,
  presets = {},
}) {
  const intl = useIntl();
  const history = useHistory();
  const { configurationProperties = {} } =
    useContext(ConfigurationContext) || {};
  const dateLocale = configurationProperties.DEFAULT_DATE_LOCALE;

  const [selectedIds, setSelectedIds] = useState([]);
  const [search, setSearch] = useState(() => (presets.search || "").trim());
  const [searchTerm, setSearchTerm] = useState(() =>
    (presets.search || "").trim(),
  );
  const [testFilter, setTestFilter] = useState(() =>
    presetItems(presets.testId, isNumericId),
  );
  const [panelFilter, setPanelFilter] = useState(() =>
    presetItems(presets.panelId, isNumericId),
  );
  const [unitFilter, setUnitFilter] = useState(() =>
    presetItems(presets.testSectionId, isNumericId),
  );
  const [priorityFilter, setPriorityFilter] = useState(() =>
    presetItems(presets.priority, isPriority).map((item) => ({
      id: item.id,
      name: intl.formatMessage({ id: `sample.priority.${item.id}` }),
    })),
  );
  const [fromPreset] = useState(() => isoDatePreset(presets.fromDate));
  const [toPreset] = useState(() => isoDatePreset(presets.toDate));
  const [fromDate, setFromDate] = useState(null);
  const [toDate, setToDate] = useState(null);
  const [sort, setSort] = useState(() =>
    presetSort(presets.sort, presets.direction),
  );
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [batchName, setBatchName] = useState("");
  const [qcLayoutId, setQcLayoutId] = useState("");
  const rowsSeen = useRef(new Map());
  const [targetBatchId, setTargetBatchId] = useState("");
  const [pageData, setPageData] = useState(EMPTY_PAGE);
  const [fetching, setFetching] = useState(false);
  const [loadFailed, setLoadFailed] = useState(false);
  const latestRequest = useRef(0);

  useEffect(() => {
    const timer = setTimeout(() => {
      const term = search.trim();
      if (term === searchTerm) return;
      setSearchTerm(term);
      setPage(1);
    }, SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [search, searchTerm]);

  const fromText = fromDate ?? isoTextToDisplayDate(fromPreset, dateLocale);
  const toText = toDate ?? isoTextToDisplayDate(toPreset, dateLocale);
  const fromIso =
    fromDate === null ? fromPreset : displayDateToIso(fromDate, dateLocale);
  const toIso =
    toDate === null ? toPreset : displayDateToIso(toDate, dateLocale);

  const listQuery = useMemo(() => {
    const params = new URLSearchParams();
    if (searchTerm) params.set("search", searchTerm);
    testFilter.forEach((item) => params.append("testId", item.id));
    panelFilter.forEach((item) => params.append("panelId", item.id));
    unitFilter.forEach((item) => params.append("testSectionId", item.id));
    priorityFilter.forEach((item) => params.append("priority", item.id));
    if (fromIso) params.set("fromDate", fromIso);
    if (toIso) params.set("toDate", toIso);
    if (sort.key) {
      params.set("sort", sort.key);
      params.set("direction", sort.direction);
    }
    return params.toString();
  }, [
    searchTerm,
    testFilter,
    panelFilter,
    unitFilter,
    priorityFilter,
    fromIso,
    toIso,
    sort,
  ]);

  useEffect(() => {
    const params = new URLSearchParams();
    params.set("page", String(page));
    params.set("pageSize", String(pageSize));
    new URLSearchParams(listQuery).forEach((value, key) =>
      params.append(key, value),
    );
    const timer = setTimeout(() => {
      const request = latestRequest.current + 1;
      latestRequest.current = request;
      setFetching(true);
      getFromOpenElisServer(
        `${BATCH_ENDPOINT}/pending-tests/page?${params.toString()}`,
        (res) => {
          // An answer to a query the user has since changed is dropped.
          if (request !== latestRequest.current) return;
          setFetching(false);
          const answered = Boolean(res && Array.isArray(res.items));
          setLoadFailed(!answered);
          setPageData(answered ? { ...EMPTY_PAGE, ...res } : EMPTY_PAGE);
        },
      );
    }, 0);
    return () => clearTimeout(timer);
  }, [page, pageSize, listQuery, refreshToken]);

  // A refresh follows a batch being created, extended or cleared; tests chosen
  // before it may now sit in a batch, so the selection starts again.
  useEffect(() => {
    setSelectedIds([]);
  }, [refreshToken]);

  const testOptions = pageData.tests;
  const panelOptions = pageData.panels;
  const unitOptions = pageData.units;
  const shownTestFilter = useMemo(
    () => withOptionNames(testFilter, testOptions),
    [testFilter, testOptions],
  );
  const shownPanelFilter = useMemo(
    () => withOptionNames(panelFilter, panelOptions),
    [panelFilter, panelOptions],
  );
  const shownUnitFilter = useMemo(
    () => withOptionNames(unitFilter, unitOptions),
    [unitFilter, unitOptions],
  );
  const priorityOptions = useMemo(
    () =>
      pageData.priorities.map((priority) => ({
        id: priority,
        name: intl.formatMessage({ id: `sample.priority.${priority}` }),
      })),
    [pageData.priorities, intl],
  );

  const paged = pageData.items;
  paged.forEach((test) => rowsSeen.current.set(test.analysisId, test));

  // A list that shrinks under the current page (a filter, a created batch)
  // would otherwise leave the viewer on a page past the end.
  useEffect(() => {
    const lastPage = Math.max(1, Math.ceil(pageData.total / pageSize));
    if (page > lastPage) setPage(lastPage);
  }, [pageData.total, pageSize, page]);

  const selectedSet = useMemo(() => new Set(selectedIds), [selectedIds]);
  const pageSelected =
    paged.length > 0 && paged.every((test) => selectedSet.has(test.analysisId));

  const toggle = (analysisId, checked) =>
    setSelectedIds((current) =>
      checked
        ? current.includes(analysisId)
          ? current
          : [...current, analysisId]
        : current.filter((id) => id !== analysisId),
    );

  const togglePage = (checked) => {
    const visible = paged.map((test) => test.analysisId);
    setSelectedIds((current) =>
      checked
        ? Array.from(new Set([...current, ...visible]))
        : current.filter((id) => !visible.includes(id)),
    );
  };

  const nameTooLong = batchName.trim().length > MAX_BATCH_NAME_LENGTH;
  const selectedRows = selectedIds
    .map((analysisId) => rowsSeen.current.get(analysisId))
    .filter(Boolean);
  const oneTest =
    selectedRows.length === selectedIds.length &&
    selectedRows.length > 0 &&
    selectedRows.every(
      (row) =>
        row.testId === selectedRows[0].testId &&
        row.testSectionId === selectedRows[0].testSectionId,
    )
      ? selectedRows[0]
      : null;

  const create = () => {
    if (selectedIds.length === 0 || nameTooLong) return;
    onCreateBatch(
      batchName.trim(),
      selectedIds,
      () => {
        setSelectedIds([]);
        setBatchName("");
      },
      oneTest && qcLayoutId ? Number(qcLayoutId) : null,
    );
  };

  const addToBatch = () => {
    if (selectedIds.length === 0 || !targetBatchId) return;
    onAddToBatch(Number(targetBatchId), selectedIds, () => {
      setSelectedIds([]);
      setTargetBatchId("");
    });
  };

  /**
   * OGC-1807: a printed list of the chosen tests, or of every test the filters
   * keep, with no batch, reagent lot or QC step.
   */
  const printList = () =>
    history.push({
      pathname: "/Workplan/print",
      search: listQuery ? `?${listQuery}` : "",
      state: selectedIds.length > 0 ? { analysisIds: selectedIds } : undefined,
    });

  const clearFilters = () => {
    setTestFilter([]);
    setPanelFilter([]);
    setUnitFilter([]);
    setPriorityFilter([]);
    setFromDate("");
    setToDate("");
    setSearch("");
    setSearchTerm("");
    setPage(1);
  };

  const multiSelect = (id, labelId, items, selected, setSelected) => (
    <FilterableMultiSelect
      id={id}
      titleText={intl.formatMessage({ id: labelId })}
      placeholder={intl.formatMessage({ id: "workplan.batch.filter.any" })}
      items={items}
      selectedItems={selected}
      itemToString={(item) => item?.name || ""}
      onChange={({ selectedItems }) => {
        const next = selectedItems || [];
        if (sameSelection(next, selected)) return;
        setSelected(next);
        setPage(1);
      }}
      size="sm"
    />
  );

  return (
    <div className="batch-workplan__pending">
      <div className="batch-workplan__filters">
        {multiSelect(
          "batch-filter-test",
          "workplan.batch.filter.test",
          testOptions,
          shownTestFilter,
          setTestFilter,
        )}
        {multiSelect(
          "batch-filter-panel",
          "workplan.batch.filter.panel",
          panelOptions,
          shownPanelFilter,
          setPanelFilter,
        )}
        {multiSelect(
          "batch-filter-unit",
          "workplan.batch.filter.unit",
          unitOptions,
          shownUnitFilter,
          setUnitFilter,
        )}
        {multiSelect(
          "batch-filter-priority",
          "workplan.batch.filter.priority",
          priorityOptions,
          priorityFilter,
          setPriorityFilter,
        )}
        <CustomDatePicker
          id="batch-filter-from"
          key={datePickerKey("from", fromDate, dateLocale)}
          labelText={intl.formatMessage({ id: "workplan.batch.filter.from" })}
          value={fromText}
          onChange={(value) => {
            setFromDate(value);
            setPage(1);
          }}
        />
        <CustomDatePicker
          id="batch-filter-to"
          key={datePickerKey("to", toDate, dateLocale)}
          labelText={intl.formatMessage({ id: "workplan.batch.filter.to" })}
          value={toText}
          onChange={(value) => {
            setToDate(value);
            setPage(1);
          }}
        />
        <TextInput
          id="batch-filter-search"
          size="sm"
          labelText={intl.formatMessage({ id: "workplan.batch.search" })}
          placeholder={intl.formatMessage({
            id: "workplan.batch.search.placeholder",
          })}
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
        <Button kind="ghost" size="sm" onClick={clearFilters}>
          <FormattedMessage id="workplan.batch.filter.clear" />
        </Button>
      </div>

      <div className="batch-workplan__list-actions">
        <Button
          id="batch-workplan-print-list"
          kind="tertiary"
          size="sm"
          renderIcon={Printer}
          onClick={printList}
          disabled={selectedIds.length === 0 && pageData.total === 0}
        >
          {selectedIds.length > 0 ? (
            <FormattedMessage
              id="workplan.print.list.selected"
              values={{ count: selectedIds.length }}
            />
          ) : (
            <FormattedMessage
              id="workplan.print.list.filtered"
              values={{ count: pageData.total }}
            />
          )}
        </Button>
      </div>

      {canCreate && (
        <div className="batch-workplan__create">
          <TextInput
            id="batch-name"
            size="sm"
            labelText={intl.formatMessage({ id: "workplan.batch.name" })}
            placeholder={intl.formatMessage({
              id: "workplan.batch.name.placeholder",
            })}
            helperText={intl.formatMessage({
              id: "workplan.batch.name.oneUnit",
            })}
            value={batchName}
            invalid={nameTooLong}
            invalidText={intl.formatMessage(
              { id: "workplan.batch.name.tooLong" },
              { max: MAX_BATCH_NAME_LENGTH },
            )}
            onChange={(event) => setBatchName(event.target.value)}
          />
          <QcLayoutSelect
            id="batch-qc-layout"
            size="sm"
            testId={oneTest ? oneTest.testId : null}
            testSectionId={oneTest ? oneTest.testSectionId : null}
            value={qcLayoutId}
            onChange={setQcLayoutId}
          />
          <Button
            size="sm"
            renderIcon={Add}
            onClick={create}
            disabled={selectedIds.length === 0 || loading || nameTooLong}
          >
            <FormattedMessage
              id="workplan.batch.create"
              values={{ count: selectedIds.length }}
            />
          </Button>
          {draftBatches.length > 0 && (
            <>
              <Select
                id="batch-add-target"
                size="sm"
                labelText={intl.formatMessage({
                  id: "workplan.batch.addTo.label",
                })}
                value={targetBatchId}
                onChange={(event) => setTargetBatchId(event.target.value)}
              >
                <SelectItem
                  value=""
                  text={intl.formatMessage({
                    id: "workplan.batch.addTo.select",
                  })}
                />
                {draftBatches.map((batch) => (
                  <SelectItem
                    key={batch.id}
                    value={String(batch.id)}
                    text={batch.name}
                  />
                ))}
              </Select>
              <Button
                size="sm"
                kind="secondary"
                onClick={addToBatch}
                disabled={selectedIds.length === 0 || !targetBatchId || loading}
              >
                <FormattedMessage
                  id="workplan.batch.addTo"
                  values={{ count: selectedIds.length }}
                />
              </Button>
            </>
          )}
        </div>
      )}

      {loadFailed && !fetching && (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({ id: "workplan.batch.pending.loadError" })}
        />
      )}
      <Table size="sm" useZebraStyles>
        <TableHead>
          <TableRow>
            <TableHeader className="batch-workplan__select-col">
              <Checkbox
                id="batch-workplan-select-page"
                hideLabel
                labelText={intl.formatMessage({
                  id: "workplan.batch.selectPage",
                })}
                checked={pageSelected}
                onChange={(_, { checked }) => togglePage(checked)}
              />
            </TableHeader>
            {COLUMNS.map((column) => (
              <TableHeader
                key={column.key}
                isSortable
                sortDirection={
                  sort.key === column.key ? sort.direction : "NONE"
                }
                isSortHeader={sort.key === column.key}
                onClick={() => {
                  setSort((current) => nextSort(current, column.key));
                  setPage(1);
                }}
              >
                {intl.formatMessage({ id: column.label })}
              </TableHeader>
            ))}
            <TableHeader>
              <FormattedMessage id="workplan.batch.column.status" />
            </TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          {paged.map((test) => (
            <TableRow key={test.analysisId}>
              <TableCell>
                <Checkbox
                  id={`batch-workplan-${test.analysisId}`}
                  hideLabel
                  labelText={intl.formatMessage(
                    { id: "workplan.batch.selectTest" },
                    { accessionNumber: test.accessionNumber },
                  )}
                  checked={selectedSet.has(test.analysisId)}
                  onChange={(_, { checked }) =>
                    toggle(test.analysisId, checked)
                  }
                />
              </TableCell>
              <TableCell>
                <span>
                  {convertAlphaNumLabNumForDisplay(test.accessionNumber)}
                </span>
                {test.eqaSample && <EQABadge priority={test.eqaPriority} />}
              </TableCell>
              <TableCell>{test.patientName}</TableCell>
              <TableCell>{test.testName}</TableCell>
              <TableCell>{test.panelName}</TableCell>
              <TableCell>{test.testSectionName}</TableCell>
              <TableCell>
                {test.priority && (
                  <Tag type={priorityTagType(test.priority)} size="sm">
                    <FormattedMessage id={`sample.priority.${test.priority}`} />
                  </Tag>
                )}
              </TableCell>
              <TableCell>{test.orderDateForDisplay}</TableCell>
              <TableCell>{test.sampleType}</TableCell>
              <TableCell>
                <Tag type={test.nonconforming ? "red" : "gray"} size="sm">
                  {test.statusName}
                </Tag>
              </TableCell>
            </TableRow>
          ))}
          {paged.length === 0 && !fetching && !loadFailed && (
            <TableRow>
              <TableCell colSpan={COLUMNS.length + 2}>
                <FormattedMessage id="workplan.batch.pending.empty" />
              </TableCell>
            </TableRow>
          )}
        </TableBody>
      </Table>
      <Pagination
        key={`pending-page-size-${pageSize}`}
        onChange={({ page: nextPage, pageSize: nextSize }) => {
          setPage(nextPage);
          setPageSize(nextSize);
        }}
        page={page}
        pageSize={pageSize}
        pageSizes={[10, 20, 50, 100]}
        totalItems={pageData.total}
        forwardText={intl.formatMessage({ id: "pagination.forward" })}
        backwardText={intl.formatMessage({ id: "pagination.backward" })}
        itemsPerPageText={intl.formatMessage({
          id: "pagination.items-per-page",
        })}
        pageNumberText={intl.formatMessage({ id: "pagination.page-number" })}
      />
    </div>
  );
}
