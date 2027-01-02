import { useLabDate } from "./MicrobiologyTime";
import CultureWorklist from "./CultureWorklist";
import React, { useEffect, useState } from "react";
import { useHistory, useLocation } from "react-router-dom";
import { useIntl } from "react-intl";
import {
  Stack,
  Checkbox,
  Grid,
  Column,
  DataTable,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  Pagination,
  Search,
  Select,
  MultiSelect,
  SelectItem,
  TextInput,
  Button,
  InlineLoading,
  InlineNotification,
  Tag,
  Link,
} from "@carbon/react";
import serviceDefault from "./CaseWorkspaceService";
import CaseStatusTags from "./CaseStatusTags";
import "./CaseWorkspace.scss";
import { MICROBIOLOGY_CASE_PATH } from "./MicrobiologyRoutes";

export default function CaseWorklist({ service = serviceDefault }) {
  const intl = useIntl();
  const labDate = useLabDate();
  const history = useHistory();
  const location = useLocation();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const params = new URLSearchParams(location.search);
  const cultures = params.get("grain") === "bench";
  const [data, setData] = useState(null);
  const [error, setError] = useState(false);
  const [loading, setLoading] = useState(true);
  const [refresh, setRefresh] = useState(0);
  useEffect(() => {
    let live = true;
    setLoading(true);
    setError(false);
    service
      .searchCases(location.search.replace(/^\?/, ""))
      .then((d) => {
        if (live) setData(d);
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
  const change = (key, value) => {
    const next = new URLSearchParams(location.search);
    if (key === "grain" && value === "ast") {
      if (
        ["status", "caseStatus", "cultureFilter", "needsAttention"].some(
          (filter) => next.has(filter),
        )
      )
        next.set("scopeFiltersReset", "true");
      ["status", "caseStatus", "cultureFilter", "needsAttention"].forEach(
        (filter) => next.delete(filter),
      );
    }
    if (value) next.set(key, String(value));
    else next.delete(key);
    if (key !== "page") next.delete("page");
    history.push({ pathname: location.pathname, search: next.toString() });
  };
  const headers = [
    { key: "accessionNumber", header: t("common.labNumber") },
    { key: "subject", header: t("microbiology.case.subject") },
    { key: "labUnit", header: t("microbiology.case.labUnit") },
    { key: "specimenType", header: t("microbiology.worklist.column.specimen") },
    { key: "createdAt", header: t("microbiology.case.opened") },
  ];
  const rowsById = new Map((data?.rows || []).map((r) => [r.id, r]));
  // i18n-keys: microbiology.case.status.*, microbiology.case.tag.*
  return (
    <Grid fullWidth className="microbiology-case-workspace">
      <Column lg={16} md={8} sm={4}>
        <Stack gap={5}>
          <h1>{t("microbiology.worklist.title")}</h1>
          {params.get("scopeFiltersReset") === "true" && (
            <InlineNotification
              kind="info"
              hideCloseButton
              title={t("microbiology.worklist.scopeFiltersReset")}
            />
          )}
          <div className="microbiology-case-workspace__views">
            <Button kind="ghost" onClick={() => change("grain", "cultures")}>
              {t("microbiology.worklist.title")}
            </Button>
            <Button
              kind="tertiary"
              onClick={() => change("grain", cultures ? "cases" : "bench")}
            >
              {t(
                cultures
                  ? "microbiology.worklist.caseSearch"
                  : "microbiology.culture.title",
              )}
            </Button>
            <Button kind="ghost" onClick={() => change("grain", "ast")}>
              {t("microbiology.worklist.grain.ast")}
            </Button>
          </div>
          {cultures ? (
            <CultureWorklist service={service} />
          ) : (
            <>
              <Search
                id="case-search"
                labelText={t("microbiology.case.search")}
                placeholder={t("microbiology.case.search")}
                value={params.get("q") || ""}
                onChange={(e) => change("q", e.target.value)}
              />
              <Checkbox
                id="case-migration-review"
                labelText={t("microbiology.case.migrationReview")}
                checked={params.get("migrationReview") === "true"}
                onChange={(_, { checked }) =>
                  change("migrationReview", checked ? "true" : "")
                }
              />
              <Grid condensed>
                <Column lg={4} md={4} sm={4}>
                  <MultiSelect
                    id="case-unit"
                    titleText={t("microbiology.case.labUnit")}
                    label={t("microbiology.case.allUnits")}
                    items={data?.labUnits || []}
                    itemToString={(u) => u?.value || ""}
                    selectedItems={[
                      ...params.getAll("labUnitIds"),
                      params.get("labUnitId"),
                    ]
                      .filter(Boolean)
                      .map(
                        (id) =>
                          data?.labUnits?.find((u) => u.id === id) || {
                            id,
                            value: id,
                          },
                      )}
                    onChange={({ selectedItems }) => {
                      const next = new URLSearchParams(location.search);
                      next.delete("labUnitId");
                      next.delete("labUnitIds");
                      next.delete("page");
                      selectedItems.forEach((u) =>
                        next.append("labUnitIds", u.id),
                      );
                      history.push({
                        pathname: location.pathname,
                        search: next.toString(),
                      });
                    }}
                  />
                </Column>
                <Column lg={4} md={4} sm={4}>
                  <Select
                    id="case-status"
                    labelText={t("common.status")}
                    value={params.get("caseStatus") || ""}
                    onChange={(e) => change("caseStatus", e.target.value)}
                  >
                    <SelectItem
                      value=""
                      text={t("microbiology.case.allStatuses")}
                    />
                    {[
                      "IN_PROGRESS",
                      "PARTIAL",
                      "FINAL",
                      "AMENDED",
                      "REJECTED",
                      "LOST_SPECIMEN",
                      "LOST_SPECIMEN_POSITIVE",
                    ].map((s) => (
                      <SelectItem
                        key={s}
                        value={s}
                        text={t(`microbiology.case.status.${s}`)}
                      />
                    ))}
                    {["REFERRED", "REFERRAL_RETURNED", "AMENDMENT_OPEN"].map(
                      (s) => (
                        <SelectItem
                          key={s}
                          value={s}
                          text={t(`microbiology.case.tag.${s}`)}
                        />
                      ),
                    )}
                  </Select>
                </Column>
                <Column lg={4} md={4} sm={4}>
                  <Select
                    id="case-sort"
                    labelText={t("microbiology.case.sort")}
                    value={params.get("sort") || "newest"}
                    onChange={(e) => change("sort", e.target.value)}
                  >
                    <SelectItem
                      value="newest"
                      text={t("microbiology.case.newest")}
                    />
                    <SelectItem
                      value="accession"
                      text={t("common.labNumber")}
                    />
                  </Select>
                </Column>
                <Column lg={4} md={4} sm={4}>
                  <Button kind="ghost" onClick={() => setRefresh((n) => n + 1)}>
                    {t("common.refresh")}
                  </Button>
                </Column>
              </Grid>
              <Grid condensed>
                <Column lg={4} md={4} sm={4}>
                  <TextInput
                    type="date"
                    id="case-from"
                    labelText={t("microbiology.case.from")}
                    value={params.get("from") || ""}
                    onChange={(e) => change("from", e.target.value)}
                  />
                </Column>
                <Column lg={4} md={4} sm={4}>
                  <TextInput
                    type="date"
                    id="case-to"
                    labelText={t("microbiology.case.to")}
                    value={params.get("to") || ""}
                    onChange={(e) => change("to", e.target.value)}
                  />
                </Column>
              </Grid>
              {loading && <InlineLoading description={t("common.loading")} />}
              {error && (
                <InlineNotification
                  kind="error"
                  title={t("microbiology.case.loadError")}
                  hideCloseButton
                />
              )}
              {!loading && !error && data && (
                <>
                  <DataTable
                    rows={data.rows.map((row) => ({
                      ...row,
                      subject:
                        row.domain === "ENVIRONMENTAL"
                          ? [row.siteName, row.siteCode]
                              .filter(Boolean)
                              .join(" · ")
                          : row.patientName,
                    }))}
                    headers={headers}
                  >
                    {({
                      rows,
                      headers,
                      getHeaderProps,
                      getRowProps,
                      getTableProps,
                    }) => (
                      <Table
                        {...getTableProps()}
                        aria-label={t("microbiology.worklist.title")}
                      >
                        <TableHead>
                          <TableRow>
                            {headers.map((h) => (
                              <TableHeader
                                key={h.key}
                                {...getHeaderProps({ header: h })}
                              >
                                {h.header}
                              </TableHeader>
                            ))}
                          </TableRow>
                        </TableHead>
                        <TableBody>
                          {rows.map((row) => (
                            <TableRow key={row.id} {...getRowProps({ row })}>
                              {row.cells.map((cell) => (
                                <TableCell key={cell.id}>
                                  {cell.info.header === "accessionNumber" ? (
                                    <>
                                      <Link
                                        href={`${MICROBIOLOGY_CASE_PATH}/${encodeURIComponent(row.id)}${location.search}`}
                                        onClick={(e) => {
                                          e.preventDefault();
                                          history.push(
                                            `${MICROBIOLOGY_CASE_PATH}/${encodeURIComponent(row.id)}${location.search}`,
                                          );
                                        }}
                                      >
                                        {cell.value || row.id}
                                      </Link>
                                      <div>
                                        <CaseStatusTags
                                          caseStatus={
                                            rowsById.get(row.id)?.caseStatus
                                          }
                                          statusTags={
                                            rowsById.get(row.id)?.statusTags
                                          }
                                        />
                                        {rowsById.get(row.id)?.stat && (
                                          <Tag type="red">
                                            {t("microbiology.case.stat")}
                                          </Tag>
                                        )}
                                      </div>
                                    </>
                                  ) : cell.info.header === "createdAt" &&
                                    cell.value ? (
                                    labDate(cell.value)
                                  ) : (
                                    cell.value || t("not.available")
                                  )}
                                </TableCell>
                              ))}
                            </TableRow>
                          ))}
                        </TableBody>
                      </Table>
                    )}
                  </DataTable>
                  {data.rows.length === 0 && (
                    <p>{t("microbiology.case.noCases")}</p>
                  )}
                  <Pagination
                    page={data.page}
                    pageSize={data.pageSize}
                    pageSizes={[10, 20, 50, 100]}
                    totalItems={data.total}
                    backwardText={t("common.previous")}
                    forwardText={t("common.next")}
                    itemsPerPageText={t("microbiology.case.itemsPerPage")}
                    itemRangeText={(min, max, total) =>
                      t("microbiology.case.range", { min, max, total })
                    }
                    pageRangeText={(current, total) =>
                      t("microbiology.case.pages", { current, total })
                    }
                    onChange={({ page, pageSize }) => {
                      const next = new URLSearchParams(location.search);
                      next.set("page", String(page));
                      next.set("pageSize", String(pageSize));
                      history.push({
                        pathname: location.pathname,
                        search: next.toString(),
                      });
                    }}
                  />
                </>
              )}
            </>
          )}
        </Stack>
      </Column>
    </Grid>
  );
}
