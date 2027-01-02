import { useLabTimestamp } from "./MicrobiologyTime";
import React, { useEffect, useState } from "react";
import { useIntl } from "react-intl";
import { useHistory, useLocation } from "react-router-dom";
import {
  Stack,
  Grid,
  Column,
  TableContainer,
  DataTable,
  Table,
  TableHead,
  TableHeader,
  TableBody,
  TableRow,
  TableCell,
  TableSelectAll,
  TableSelectRow,
  Button,
  Select,
  SelectItem,
  Checkbox,
  TextInput,
  TextArea,
  MultiSelect,
  InlineNotification,
  InlineLoading,
  Pagination,
  Tag,
} from "@carbon/react";
import config from "../../config.json";
import { MICROBIOLOGY_CASE_PATH } from "./MicrobiologyRoutes";
import { RequiredMarker, requiredProps } from "../common/RequiredMarker";
export default function CultureWorklist({ service }) {
  const intl = useIntl(),
    history = useHistory(),
    location = useLocation(),
    t = (id) => intl.formatMessage({ id });
  const labTimestamp = useLabTimestamp();
  const [data, setData] = useState(null),
    [error, setError] = useState(false),
    [loading, setLoading] = useState(true),
    [refresh, setRefresh] = useState(0),
    [action, setAction] = useState(null),
    [selection, setSelection] = useState([]),
    [outcome, setOutcome] = useState([]),
    [saving, setSaving] = useState(false),
    [options, setOptions] = useState(null),
    [input, setInput] = useState({}),
    [sheet, setSheet] = useState(null);
  const params = new URLSearchParams(location.search);
  const filter = params.get("cultureFilter") || "";
  const attention = params.get("needsAttention") === "true";
  const unitIds = [
    ...new Set(
      [...params.getAll("labUnitIds"), params.get("labUnitId")].filter(Boolean),
    ),
  ];
  const search = params.get("q") || "";
  const page = Number(params.get("page")) || 1;
  const size = Number(params.get("pageSize")) || 20;
  const change = (changes) => {
    const next = new URLSearchParams(location.search);
    next.delete("page");
    Object.entries(changes).forEach(([key, value]) => {
      next.delete(key);
      (Array.isArray(value) ? value : [value])
        .filter((v) => v !== "" && v != null)
        .forEach((v) => next.append(key, String(v)));
    });
    history.push({ pathname: location.pathname, search: next.toString() });
  };
  useEffect(() => {
    let live = true;
    setLoading(true);
    const q = new URLSearchParams({
      cultureFilter: filter,
      needsAttention: attention,
      q: search,
      page,
      pageSize: size,
    });
    unitIds.forEach((id) => q.append("labUnitIds", id));
    ["from", "to", "patientId", "status"].forEach((key) => {
      if (params.get(key)) q.set(key, params.get(key));
    });
    service
      .searchBench(q.toString())
      .then((d) => {
        if (live) {
          setData(d);
          setError(false);
        }
      })
      .catch(() => {
        if (live) setError(true);
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [service, location.search, refresh]);
  const inoculationTests = (items) => {
    if (
      !items.length ||
      !items[0]?.sampleTypeId ||
      items.some((item) => item?.sampleTypeId !== items[0].sampleTypeId)
    )
      return [];
    return (items[0].cultureTests || []).filter((test) =>
      items.every((item) =>
        item.cultureTests?.some((candidate) => candidate.id === test.id),
      ),
    );
  };
  const selectedItems = (selected) =>
    selected.map((row) => data.rows.find((item) => item.id === row.id));
  const caseSearch = (item) => {
    const next = new URLSearchParams(location.search);
    next.set("scope", "CULTURE");
    if (item.cultureId) next.set("row", item.cultureId);
    return next.toString();
  };
  const begin = async (kind, selected) => {
    const selectedRows = selected.map((r) =>
      data.rows.find((item) => item.id === r.id),
    );
    setSelection(selectedRows);
    setAction(kind);
    setInput({
      // This input represents an instant in the browser zone, converted back to UTC on save.
      inoculatedAt: new Date(
        Date.now() - new Date().getTimezoneOffset() * 60000,
      )
        .toISOString()
        .slice(0, 16),
      duration: "24",
      durationUnit: "HOURS",
    });
    setError(false);
    try {
      setOptions(await service.getCultureOptions(selectedRows[0].caseId));
    } catch {
      setError(true);
    }
  };
  const save = async () => {
    if (
      action === "INOCULATE" &&
      !inoculationTests(selection).some(
        (test) => test.id === input.cultureTestId,
      )
    )
      return;
    setSaving(true);
    setError(false);
    const grouped = new Map();
    selection.forEach((row) => {
      if (!grouped.has(row.caseId))
        grouped.set(row.caseId, {
          caseId: row.caseId,
          sampleItemId: row.sampleItemId,
          cultureIds: [],
        });
      if (row.cultureId) grouped.get(row.caseId).cultureIds.push(row.cultureId);
    });
    try {
      const { cultureTestId, ...cultureInput } = input;
      const result = await service.benchAction({
        action,
        cases: [...grouped.values()],
        sampleTypeId: selection[0].sampleTypeId,
        cultureTestId,
        culture: {
          ...cultureInput,
          mediumItemId: input.mediumItemId ? Number(input.mediumItemId) : null,
          lotId: input.lotId ? Number(input.lotId) : null,
          inoculatedAt: input.inoculatedAt
            ? new Date(input.inoculatedAt).toISOString()
            : null,
        },
      });
      setOutcome(result);
      setAction(null);
      setRefresh((n) => n + 1);
    } catch {
      setError(true);
    } finally {
      setSaving(false);
    }
  };
  const print = async (selected) => {
    setError(false);
    const selectedRows = selected.map((r) =>
      data.rows.find((item) => item.id === r.id),
    );
    try {
      const s = await service.printBench({
        labUnitId: selectedRows[0].labUnitId,
        caseIds: [...new Set(selectedRows.map((r) => r.caseId))],
        cultureIds: selectedRows.map((r) => r.cultureId).filter(Boolean),
        awaitingInoculation: filter === "AWAITING_INOCULATION",
      });
      setSheet(s);
    } catch {
      setError(true);
    }
  };
  const field = (name, label, type = "text") => (
    <TextInput
      id={`bench-${name}`}
      type={type}
      labelText={t(label)}
      value={input[name] || ""}
      onChange={(e) => setInput({ ...input, [name]: e.target.value })}
    />
  );
  const choice = (name, label, items) => (
    <Select
      id={`bench-${name}`}
      labelText={t(label)}
      value={input[name] || ""}
      onChange={(e) => setInput({ ...input, [name]: e.target.value })}
    >
      <SelectItem value="" text={t("common.select")} />
      {(items || []).map((item) => (
        <SelectItem
          key={item.id}
          value={String(item.id)}
          text={item.value || item.name || item.lotNumber}
        />
      ))}
    </Select>
  );
  const noteRequired =
    action === "EXTEND" &&
    !!input.reasonId &&
    input.reasonId === options?.extendReasonOtherId;
  // i18n-keys: microbiology.bench.attention.*, microbiology.bench.filter.*, microbiology.bench.action.*
  return (
    <Stack gap={5}>
      <TextInput
        id="bench-search"
        labelText={t("microbiology.case.search")}
        value={search}
        onChange={(e) => {
          change({ q: e.target.value });
        }}
      />
      <MultiSelect
        id="bench-units"
        titleText={t("microbiology.case.labUnit")}
        label={t("microbiology.case.allUnits")}
        items={data?.labUnits || []}
        selectedItems={unitIds.map(
          (id) =>
            data?.labUnits?.find((unit) => unit.id === id) || { id, value: id },
        )}
        itemToString={(u) => u?.value || ""}
        onChange={({ selectedItems }) => {
          change({
            labUnitId: "",
            labUnitIds: selectedItems.map((item) => item.id),
          });
        }}
      />
      <Select
        id="bench-filter"
        labelText={t("microbiology.culture.title")}
        value={filter}
        onChange={(e) => {
          change({ cultureFilter: e.target.value });
        }}
      >
        {["", "AWAITING_INOCULATION", "CHECK_DUE", "FINAL_READ_DUE"].map(
          (f) => (
            <SelectItem
              key={f}
              value={f}
              text={t(`microbiology.bench.filter.${f || "ALL"}`)}
            />
          ),
        )}
      </Select>
      <Checkbox
        id="bench-attention"
        labelText={t("microbiology.bench.attentionOnly")}
        checked={attention}
        onChange={(_, { checked }) => {
          change({ needsAttention: checked ? "true" : "" });
        }}
      />
      {loading && <InlineLoading description={t("common.loading")} />}
      {error && (
        <InlineNotification
          kind="error"
          title={t("microbiology.bench.error")}
          hideCloseButton
        />
      )}
      <DataTable
        key={`${filter}-${refresh}-${(data?.rows || []).map((row) => row.id).join(",")}`}
        rows={(loading || error ? [] : data?.rows || []).map((r) => ({
          ...r,
          disabled: false,
        }))}
        headers={[
          { key: "accessionNumber", header: t("common.labNumber") },
          { key: "patientName", header: t("microbiology.case.subject") },
          { key: "cultureId", header: t("microbiology.culture.title") },
          { key: "attention", header: t("microbiology.bench.attentionOnly") },
          { key: "dueAt", header: t("microbiology.bench.due") },
        ]}
      >
        {({
          rows,
          headers,
          getHeaderProps,
          getSelectionProps,
          selectedRows,
        }) => (
          <TableContainer>
            <Stack gap={3}>
              <Grid fullWidth condensed>
                {["NO_GROWTH", "INOCULATE", "EXTEND"].map((kind) => (
                  <Column key={kind} lg={4} md={4} sm={4}>
                    <Button
                      size="sm"
                      disabled={
                        !selectedRows.length ||
                        selectedRows.some(
                          (r) =>
                            !data.rows.find((item) => item.id === r.id)
                              ?.canWrite,
                        ) ||
                        navigator.onLine === false ||
                        (kind === "INOCULATE"
                          ? filter !== "AWAITING_INOCULATION" ||
                            !inoculationTests(selectedItems(selectedRows))
                              .length
                          : !filter || filter === "AWAITING_INOCULATION")
                      }
                      onClick={() => begin(kind, selectedRows)}
                    >
                      {t(`microbiology.bench.action.${kind}`)}
                    </Button>
                  </Column>
                ))}
                <Column lg={4} md={4} sm={4}>
                  <Button
                    kind="tertiary"
                    disabled={
                      !selectedRows.length ||
                      new Set(
                        selectedRows.map(
                          (r) =>
                            data.rows.find((item) => item.id === r.id)
                              ?.labUnitId,
                        ),
                      ).size > 1
                    }
                    onClick={() => print(selectedRows)}
                  >
                    {t("microbiology.bench.print")}
                  </Button>
                </Column>
              </Grid>
              {filter === "AWAITING_INOCULATION" &&
                selectedRows.length > 0 &&
                !inoculationTests(selectedItems(selectedRows)).length && (
                  <InlineNotification
                    kind="info"
                    lowContrast
                    hideCloseButton
                    title={t("microbiology.bench.inoculationPairRequired")}
                  />
                )}
              <Table aria-label={t("microbiology.worklist.title")}>
                <TableHead>
                  <TableRow>
                    <TableSelectAll
                      {...getSelectionProps()}
                      disabled={loading || error || !rows.length}
                    />
                    {headers.map((h) => (
                      <TableHeader
                        {...getHeaderProps({ header: h })}
                        key={h.key}
                      >
                        {h.header}
                      </TableHeader>
                    ))}
                  </TableRow>
                </TableHead>
                <TableBody>
                  {rows.map((row) => {
                    const item = data.rows.find((r) => r.id === row.id);
                    return (
                      <TableRow key={row.id}>
                        <TableSelectRow {...getSelectionProps({ row })} />
                        <TableCell>
                          <Button
                            kind="ghost"
                            onClick={() =>
                              history.push(
                                `${MICROBIOLOGY_CASE_PATH}/${item.caseId}?${caseSearch(item)}`,
                              )
                            }
                          >
                            {item.accessionNumber}
                          </Button>
                        </TableCell>
                        <TableCell>{item.patientName}</TableCell>
                        <TableCell>
                          {item.culture?.containerIdentifier ||
                            item.specimenType}
                          {item.specimenLabel && (
                            <div>{item.specimenLabel}</div>
                          )}
                        </TableCell>
                        <TableCell>
                          {item.attention.map((a) => (
                            <Tag key={a}>
                              {t(`microbiology.bench.attention.${a}`)}
                            </Tag>
                          ))}
                        </TableCell>
                        <TableCell>
                          {item.dueAt ? labTimestamp(item.dueAt) : ""}
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </Stack>
          </TableContainer>
        )}
      </DataTable>
      <Pagination
        page={page}
        pageSize={size}
        pageSizes={[20, 50, 100]}
        totalItems={data?.total || 0}
        backwardText={t("common.previous")}
        forwardText={t("common.next")}
        itemsPerPageText={t("microbiology.case.itemsPerPage")}
        itemRangeText={(min, max, total) =>
          intl.formatMessage(
            { id: "microbiology.case.range" },
            { min, max, total },
          )
        }
        pageRangeText={(current, total) =>
          intl.formatMessage(
            { id: "microbiology.case.pages" },
            { current, total },
          )
        }
        onChange={({ page, pageSize }) => {
          change({ page, pageSize });
        }}
      />
      {action && options && (
        <Stack gap={3}>
          <h3>{t(`microbiology.bench.action.${action}`)}</h3>
          {action === "INOCULATE" && (
            <>
              {selection.some((item) => item.specimenLabel) && (
                <div className="microbiology-case-workspace__bench-specimens">
                  <p className="cds--label">
                    {t("microbiology.culture.sourceSampleItemId")}
                  </p>
                  {selection
                    .filter((item) => item.specimenLabel)
                    .map((item) => (
                      <p key={item.id}>{item.specimenLabel}</p>
                    ))}
                </div>
              )}
              {choice(
                "cultureTestId",
                "test.name",
                inoculationTests(selection),
              )}
              {choice(
                "mediumItemId",
                "microbiology.bench.medium",
                options.media,
              )}
              {choice(
                "lotId",
                "microbiology.bench.lot",
                options.media.find((m) => String(m.id) === input.mediumItemId)
                  ?.lots,
              )}
              <Checkbox
                id="bench-not-tracked"
                labelText={t("microbiology.bench.notTracked")}
                checked={Boolean(input.notTracked)}
                onChange={(_, { checked }) =>
                  setInput({ ...input, notTracked: checked, lotId: "" })
                }
              />
              {choice(
                "atmosphereId",
                "microbiology.bench.atmosphere",
                options.atmospheres,
              )}
              {field("temperature", "microbiology.bench.temperature", "number")}
              {field("duration", "microbiology.bench.duration", "number")}
              {field(
                "inoculatedAt",
                "microbiology.bench.inoculated",
                "datetime-local",
              )}
            </>
          )}
          {action === "EXTEND" &&
            choice(
              "reasonId",
              "microbiology.bench.reason",
              options.extensionReasons,
            )}
          <TextArea
            id="bench-note"
            {...requiredProps(noteRequired)}
            labelText={
              <>
                {t("microbiology.bench.note")}
                <RequiredMarker required={noteRequired} />
              </>
            }
            value={input.note || ""}
            onChange={(e) => setInput({ ...input, note: e.target.value })}
          />
          <Button
            disabled={
              saving ||
              navigator.onLine === false ||
              (action === "INOCULATE" &&
                !inoculationTests(selection).some(
                  (test) => test.id === input.cultureTestId,
                )) ||
              (noteRequired && !input.note?.trim())
            }
            onClick={save}
          >
            {t("common.save")}
          </Button>
          <Button kind="secondary" onClick={() => setAction(null)}>
            {t("common.cancel")}
          </Button>
        </Stack>
      )}
      {outcome.map((r) => (
        <Stack key={r.caseId} gap={2}>
          <p>
            {selection.find((s) => s.caseId === r.caseId)?.accessionNumber ||
              r.caseId}
            :{" "}
            {r.error
              ? t("microbiology.bench.error")
              : t("microbiology.bench.saved")}
          </p>
          {r.skipped?.map((s) => (
            <p key={s.cultureId}>
              {s.container}:{" "}
              {intl.formatMessage(
                { id: "microbiology.bench.skipped" },
                { reason: t(`microbiology.bench.skip.${s.reason}`) },
              )}
            </p>
          ))}
          {r.actionId && !r.error && (
            <Button
              kind="ghost"
              onClick={async () => {
                try {
                  await service.undoBench(r.caseId, r.actionId);
                  setOutcome((previous) =>
                    previous.filter((x) => x.actionId !== r.actionId),
                  );
                  setRefresh((n) => n + 1);
                } catch {
                  setError(true);
                }
              }}
            >
              {t("microbiology.bench.undo")}
            </Button>
          )}
        </Stack>
      ))}
      {sheet && (
        <a
          target="_blank"
          rel="noreferrer"
          href={`${config.serverBaseUrl}/rest/microbiology/bench/sheets/${encodeURIComponent(sheet.id)}`}
        >
          {t("microbiology.bench.openSheet")} {sheet.id}
        </a>
      )}
    </Stack>
  );
}
