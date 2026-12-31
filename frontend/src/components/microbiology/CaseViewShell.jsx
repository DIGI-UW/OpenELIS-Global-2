import { labTimeZone } from "./MicrobiologyTime";
import { useLabTimestamp } from "./MicrobiologyTime";
import { useOnline } from "./OfflineNotice";
import {
  MICROBIOLOGY_CASE_READY_MARK,
  markMicrobiologyReady,
} from "./MicrobiologyPerformance";
import React, { useContext, useEffect, useState, useRef } from "react";
import { useIntl } from "react-intl";
import {
  useParams,
  useLocation,
  useHistory,
  Link as RouterLink,
} from "react-router-dom";
import {
  Stack,
  Grid,
  Column,
  Tile,
  Tag,
  InlineLoading,
  InlineNotification,
  Select,
  SelectItem,
  Button,
  Accordion,
  AccordionItem,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  TableContainer,
  OverflowMenu,
  OverflowMenuItem,
} from "@carbon/react";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { ConfigurationContext } from "../layout/Layout";
import { hasRole, Roles } from "../utils/Utils";
import "./CaseWorkspace.scss";
import "./MicrobiologyCaseView.css";
import CaseQuestionnaire from "./CaseQuestionnaire";
import OrderDetailPanel from "./OrderDetailPanel";
import CaseStatusTags from "./CaseStatusTags";
import CultureSetSummary from "./CultureSetSummary";
import CaseReleaseActions from "./CaseReleaseActions";
import { getMicrobiologyCurrentStep } from "./MicrobiologyCaseState";
import CaseContextEditor from "./CaseContextEditor";
import CaseTestingWorkspace from "./CaseTestingWorkspace";
import serviceDefault from "./CaseWorkspaceService";
import {
  MICROBIOLOGY_CASE_PATH,
  MICROBIOLOGY_WORKLIST_PATH,
  routedScope,
} from "./MicrobiologyRoutes";
import { CASE_CURRENT_STEP } from "./returnFocus";

export default function CaseViewShell({
  service = serviceDefault,
  caseId: providedId,
}) {
  const intl = useIntl();
  const labTimestamp = useLabTimestamp();
  const online = useOnline();
  const { userSessionDetails } = useContext(UserSessionDetailsContext);
  const { configurationProperties } = useContext(ConfigurationContext) || {};
  const canCorrectSamples = hasRole(userSessionDetails, Roles.RECEPTION);
  const [jump, setJump] = useState(null);
  const params = useParams();
  const location = useLocation();
  const [infoOpen, setInfoOpen] = useState(() =>
    ["case-info", "order-detail"].includes(
      new URLSearchParams(location.search).get("section"),
    ),
  );
  const history = useHistory();
  const selectScope = (scope, parameters = {}, push = !!parameters.action) => {
    const next = new URLSearchParams(location.search);
    [
      "view",
      "section",
      "action",
      "row",
      "astView",
      "astRunId",
      "astIsolateId",
      "targetType",
      "targetId",
    ].forEach((key) => next.delete(key));
    next.set("scope", scope);
    Object.entries(parameters).forEach(([key, value]) => next.set(key, value));
    history[push ? "push" : "replace"]({
      pathname: location.pathname,
      search: next.toString(),
    });
  };
  const openSection = (scope, parameters, push) => {
    selectScope(scope, parameters, push);
    setJump({ scope });
  };
  const openCaseAction = (scope, parameters) =>
    openSection(scope, parameters, true);
  const worklistSearch = new URLSearchParams(location.search);
  [
    "view",
    "section",
    "scope",
    "row",
    "action",
    "targetType",
    "targetId",
    "astRunId",
    "astIsolateId",
    "astView",
  ].forEach((key) => worklistSearch.delete(key));
  const id = providedId || params.caseId;
  const t = (id, values) => intl.formatMessage({ id }, values);
  const currentCase = useRef(id);
  const visitGeneration = useRef(0);
  if (currentCase.current !== id) visitGeneration.current += 1;
  currentCase.current = id;
  useEffect(
    () => () => {
      visitGeneration.current += 1;
      currentCase.current = null;
    },
    [],
  );
  const [detail, setDetail] = useState(null);
  const [incomingCount, setIncomingCount] = useState(0);
  const [incomingError, setIncomingError] = useState(false);
  const [readiness, setReadiness] = useState(null);
  const [partialReady, setPartialReady] = useState(false);
  useEffect(() => {
    let live = true;
    if (!detail || !service.getIncoming) return undefined;
    service
      .getIncoming(detail.id)
      .then((rows) => {
        if (live) {
          setIncomingCount(
            rows.filter((row) => row.state === "WAITING").length,
          );
          setIncomingError(false);
        }
      })
      .catch(() => {
        if (live) setIncomingError(true);
      });
    return () => {
      live = false;
    };
  }, [detail, service]);
  const caseId = detail?.id;
  useEffect(() => {
    setReadiness(null);
    setPartialReady(false);
  }, [caseId]);
  useEffect(() => {
    let live = true;
    if (!detail || !service.getReadiness || !service.getReport)
      return undefined;
    Promise.all([service.getReadiness(detail.id), service.getReport(detail.id)])
      .then(([value, report]) => {
        if (live) {
          setReadiness(value);
          setPartialReady(report.validatedResults > 0);
        }
      })
      .catch(() => {
        if (live) {
          setReadiness(null);
          setPartialReady(false);
        }
      });
    return () => {
      live = false;
    };
  }, [detail, service]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [destination, setDestination] = useState("");
  const [saving, setSaving] = useState(false);
  const [transferError, setTransferError] = useState(false);
  useEffect(() => {
    let live = true;
    setDetail(null);
    setIncomingCount(0);
    setIncomingError(false);
    setLoading(true);
    setError(false);
    setDestination("");
    setSaving(false);
    setTransferError(false);
    service
      .getCase(id)
      .then((d) => {
        if (live) setDetail(d);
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
  }, [id, service]);
  useEffect(() => {
    if (!loading && !error && detail?.id === id) {
      markMicrobiologyReady(MICROBIOLOGY_CASE_READY_MARK);
    }
  }, [loading, error, detail, id]);
  const transfer = () => {
    const requestedVisit = visitGeneration.current;
    setSaving(true);
    setTransferError(false);
    service
      .transferCase(id, destination)
      .then((d) => {
        if (visitGeneration.current !== requestedVisit) return;
        setDetail(d);
        setDestination("");
      })
      .catch(() => {
        if (visitGeneration.current === requestedVisit) setTransferError(true);
      })
      .finally(() => {
        if (visitGeneration.current === requestedVisit) setSaving(false);
      });
  };
  const reloadCase = () =>
    service
      .getCase(id)
      .then((next) => {
        if (currentCase.current === id) setDetail(next);
      })
      .catch(() => setError(true));
  const currentScope = routedScope(location.search);
  const worklistLink = (
    <RouterLink
      to={`${MICROBIOLOGY_WORKLIST_PATH}${worklistSearch.toString() ? `?${worklistSearch}` : ""}`}
    >
      {t("microbiology.worklist.title")}
    </RouterLink>
  );
  // i18n-keys: microbiology.case.status.*
  return (
    <Grid
      fullWidth
      className="microbiology-case-workspace"
      data-testid="microbiology-case-view"
    >
      <Column lg={16} md={8} sm={4}>
        <Stack gap={5}>
          {!detail && worklistLink}
          {loading && <InlineLoading description={t("common.loading")} />}
          {error && (
            <InlineNotification
              kind="error"
              title={t("microbiology.case.loadError")}
              hideCloseButton
            />
          )}
          {detail && (
            <>
              <div
                role="region"
                aria-label={t("microbiology.case.bar")}
                className="microbiology-case-workspace__case-bar"
              >
                {worklistLink}
                <div className="microbiology-case-workspace__case-bar-identity">
                  <span>
                    <strong>{detail.accessionNumber || detail.id}</strong>
                    {" · "}
                    {detail.patientName || t("not.available")}
                  </span>
                  <div>
                    <CaseStatusTags
                      caseStatus={detail.caseStatus}
                      statusTags={detail.statusTags}
                    />
                    {detail.stat && (
                      <Tag type="red">{t("microbiology.case.stat")}</Tag>
                    )}
                  </div>
                </div>
                <nav
                  aria-label={t("microbiology.case.jumpTo")}
                  className="microbiology-case-workspace__case-bar-jump"
                >
                  {[
                    ["INITIAL", "microbiology.testing.initial"],
                    ["CULTURE", "microbiology.culture.title"],
                    ["ISOLATES", "microbiology.case.isolates"],
                    ["AST", "microbiology.m6.ast"],
                    ["REPORT", "microbiology.m6.report"],
                    ["HISTORY", "microbiology.case.timeline"],
                  ].map(([scope, label]) => (
                    <Button
                      key={scope}
                      size="sm"
                      kind="ghost"
                      aria-current={currentScope === scope ? "true" : undefined}
                      onClick={() => openSection(scope)}
                    >
                      {t(label)}
                    </Button>
                  ))}
                </nav>
                <CaseReleaseActions
                  detail={detail}
                  service={service}
                  readiness={readiness}
                  partialReady={partialReady}
                  onReleased={reloadCase}
                />
                {(detail.canWrite ||
                  (detail.canAmend &&
                    detail.finalReleaseState === "FINAL_RELEASED")) && (
                  <OverflowMenu
                    aria-label={t("microbiology.case.actions")}
                    iconDescription={t("microbiology.case.actions")}
                    menuOptionsClass="microbiology-case-actions"
                    flipped
                  >
                    {detail.canWrite && (
                      <OverflowMenuItem
                        itemText={t("microbiology.critical.logNotification")}
                        onClick={() =>
                          openCaseAction("CRITICAL", {
                            action: "log-critical",
                            targetType: "CASE",
                            targetId: id,
                          })
                        }
                      />
                    )}
                    {detail.canWrite && (
                      <OverflowMenuItem
                        itemText={t("microbiology.nce.report")}
                        onClick={() => openCaseAction("NONCONFORMANCE")}
                      />
                    )}
                    {detail.canAmend &&
                      detail.finalReleaseState === "FINAL_RELEASED" && (
                        <OverflowMenuItem
                          itemText={t("microbiology.amendment.open")}
                          onClick={() => openCaseAction("AMENDMENT")}
                        />
                      )}
                    {detail.canWrite && (
                      <OverflowMenuItem
                        itemText={t("microbiology.nce.markLost")}
                        isDelete
                        hasDivider
                        onClick={() =>
                          openCaseAction("NONCONFORMANCE", {
                            action: "mark-lost",
                          })
                        }
                      />
                    )}
                  </OverflowMenu>
                )}
              </div>
              <h1>
                {t("microbiology.case.heading", {
                  accession: detail.accessionNumber || detail.id,
                })}
                {detail.stat && (
                  <Tag type="red">{t("microbiology.case.stat")}</Tag>
                )}
              </h1>
              {incomingCount > 0 && (
                <Tile>
                  <p role="status">
                    {t("microbiology.incoming.waitingCount", {
                      count: incomingCount,
                    })}
                  </p>
                  <Button kind="ghost" onClick={() => openSection("INCOMING")}>
                    {t("microbiology.incoming.open")}
                  </Button>
                </Tile>
              )}
              {incomingError && (
                <InlineNotification
                  kind="warning"
                  hideCloseButton
                  title={t("microbiology.incoming.loadError")}
                />
              )}
              <Tile>
                <Grid condensed>
                  <Column lg={4} md={4} sm={4}>
                    <p className="cds--label">
                      {t(
                        detail.domain === "ENVIRONMENTAL"
                          ? "microbiology.case.site"
                          : "common.patient",
                      )}
                    </p>
                    <p>
                      {detail.domain === "ENVIRONMENTAL"
                        ? [detail.siteName, detail.siteCode]
                            .filter(Boolean)
                            .join(" · ")
                        : detail.patientName || t("not.available")}
                    </p>
                    {detail.domain === "ENVIRONMENTAL" ? (
                      <>
                        <p>{detail.siteLocation}</p>
                        {detail.latitude && detail.longitude && (
                          <p>
                            {t("microbiology.case.coordinates", {
                              latitude: detail.latitude,
                              longitude: detail.longitude,
                            })}
                          </p>
                        )}
                        <p>
                          {t("microbiology.case.requester")}:{" "}
                          {[
                            detail.requesterName,
                            detail.requesterOrganization,
                            detail.requesterPhone,
                          ]
                            .filter(Boolean)
                            .join(" · ") || t("not.available")}
                        </p>
                        <Tag type="teal">
                          {t("microbiology.case.environmental")}
                        </Tag>
                        <p>{t("microbiology.case.patientRulesSkipped")}</p>
                      </>
                    ) : (
                      <>
                        <p>
                          {t("microbiology.case.birthDate")}:{" "}
                          {detail.birthDate
                            ? new Intl.DateTimeFormat(
                                configurationProperties?.DEFAULT_DATE_LOCALE ||
                                  intl.locale,
                                {
                                  day: "2-digit",
                                  month: "2-digit",
                                  year: "numeric",
                                  timeZone: labTimeZone(),
                                },
                              ).format(new Date(detail.birthDate))
                            : t("not.available")}
                        </p>
                        <p>
                          {t("microbiology.case.sex")}:{" "}
                          {detail.gender || t("not.available")}
                        </p>
                      </>
                    )}
                  </Column>
                  <Column lg={4} md={4} sm={4}>
                    <p className="cds--label">{t("common.samples")}</p>
                    <p>{detail.specimenType}</p>
                    <p>
                      {t("microbiology.case.sampleCount", {
                        count: (detail.samples || []).length,
                      })}
                    </p>
                    <p>
                      {[
                        ...new Set(
                          (detail.samples || [])
                            .map((s) => s.bodySite)
                            .filter(Boolean),
                        ),
                      ].join("; ")}
                    </p>
                    <CultureSetSummary specimens={detail.samples} />
                  </Column>
                  <Column lg={4} md={4} sm={4}>
                    <p className="cds--label">
                      {t("microbiology.case.labUnit")}
                    </p>
                    <p>{detail.labUnit}</p>
                    <p>
                      {(detail.programs || []).find(
                        (p) => p.id === detail.programId,
                      )?.value || t("microbiology.case.programNotSet")}
                    </p>
                    {detail.reportingTrack && (
                      <Tag type="teal">{detail.reportingTrack}</Tag>
                    )}
                  </Column>
                  <Column lg={4} md={4} sm={4}>
                    <p className="cds--label">{t("common.status")}</p>
                    <div>
                      <CaseStatusTags
                        caseStatus={detail.caseStatus}
                        statusTags={detail.statusTags}
                      />
                    </div>
                    <p id={CASE_CURRENT_STEP} tabIndex={-1}>
                      {t(getMicrobiologyCurrentStep(detail).labelId)}
                    </p>
                    {!detail.canWrite && (
                      <p>
                        {t(
                          detail.finalReleaseState === "FINAL_RELEASED"
                            ? "microbiology.case.finalLocked.title"
                            : "microbiology.case.readOnly",
                        )}
                      </p>
                    )}
                  </Column>
                </Grid>
              </Tile>
              <section
                id="case-information"
                onFocus={(event) => {
                  if (event.target === event.currentTarget) setInfoOpen(true);
                }}
                tabIndex={-1}
                aria-label={t("microbiology.progress.caseInfo")}
              >
                <Accordion>
                  <AccordionItem
                    title={t("microbiology.progress.caseInfo")}
                    open={infoOpen}
                    onHeadingClick={({ isOpen }) => setInfoOpen(isOpen)}
                  >
                    {(detail.culturePurpose || detail.canWrite) && (
                      <CaseContextEditor
                        key={`${id}-${detail.culturePurpose}-${detail.replicateCount}-${detail.programId}`}
                        detail={detail}
                        service={service}
                        onSaved={(next) => {
                          if (currentCase.current === id) setDetail(next);
                        }}
                      />
                    )}
                    {detail.domain !== "ENVIRONMENTAL" &&
                      detail.orderDetail && (
                        <OrderDetailPanel
                          key={`${id}-${JSON.stringify(detail.orderDetail)}`}
                          caseId={id}
                          orderDetail={detail.orderDetail}
                          service={service}
                          showCulturePurpose={false}
                          requiredFields={detail.requiredClinicalFields}
                          isReadOnly={!detail.canWrite}
                          onSaved={() =>
                            service
                              .getCase(id)
                              .then((next) => {
                                if (currentCase.current === id) setDetail(next);
                              })
                              .catch(() => setError(true))
                          }
                        />
                      )}
                    {detail.domain !== "ENVIRONMENTAL" &&
                      detail.programId &&
                      service.getQuestionnaire && (
                        <CaseQuestionnaire
                          key={`${id}-${detail.programId}`}
                          detail={detail}
                          service={service}
                          onSaved={() =>
                            service.getCase(id).then((next) => {
                              if (currentCase.current === id) setDetail(next);
                            })
                          }
                        />
                      )}
                    <h2>{t("common.samples")}</h2>
                    <TableContainer>
                      <Table tabIndex={0} aria-label={t("common.samples")}>
                        <TableHead>
                          <TableRow>
                            <TableHeader>{t("common.labNumber")}</TableHeader>
                            <TableHeader>
                              {t("microbiology.worklist.column.specimen")}
                            </TableHeader>
                            {detail.domain === "ENVIRONMENTAL" && (
                              <TableHeader>
                                {t("microbiology.case.samplingPoint")}
                              </TableHeader>
                            )}
                            <TableHeader>
                              {t("microbiology.sets.bodySite")}
                            </TableHeader>
                            <TableHeader>
                              {t("microbiology.sets.container")}
                            </TableHeader>
                            <TableHeader>{t("collector")}</TableHeader>
                            <TableHeader>{t("common.status")}</TableHeader>
                            <TableHeader>
                              {t("microbiology.case.collectionDate")}
                            </TableHeader>
                          </TableRow>
                        </TableHead>
                        <TableBody>
                          {(detail.samples || []).map((s) => (
                            <TableRow key={s.id}>
                              <TableCell>{s.label}</TableCell>
                              <TableCell>{s.specimenType}</TableCell>
                              {detail.domain === "ENVIRONMENTAL" && (
                                <TableCell>
                                  {s.samplingPoint || t("not.available")}
                                </TableCell>
                              )}
                              <TableCell>
                                {s.bodySite || t("not.available")}
                              </TableCell>
                              <TableCell>
                                {s.containerType || t("not.available")}
                              </TableCell>
                              <TableCell>
                                {s.collector || t("not.available")}
                              </TableCell>
                              <TableCell>{t("common.collected")}</TableCell>
                              <TableCell>
                                {s.collectionDate
                                  ? labTimestamp(s.collectionDate)
                                  : t("not.available")}
                              </TableCell>
                            </TableRow>
                          ))}
                          {(detail.pendingSamples || []).map((s) => (
                            <TableRow key={`pending-${s.id}`}>
                              <TableCell>{t("not.available")}</TableCell>
                              <TableCell>{s.specimenType}</TableCell>
                              {detail.domain === "ENVIRONMENTAL" && (
                                <TableCell>{t("not.available")}</TableCell>
                              )}
                              <TableCell colSpan={3}>
                                {t("not.available")}
                              </TableCell>
                              <TableCell>
                                {t("microbiology.case.awaitingCollection")}
                              </TableCell>
                              <TableCell>{t("not.available")}</TableCell>
                            </TableRow>
                          ))}
                        </TableBody>
                      </Table>
                    </TableContainer>
                    {detail.canWrite && canCorrectSamples && detail.orderId && (
                      <RouterLink
                        to={`/ModifyOrder?accessionNumber=${encodeURIComponent(detail.accessionNumber)}`}
                      >
                        {t("microbiology.case.correctSample")}
                      </RouterLink>
                    )}
                    <h2>{t("microbiology.case.relatedCases")}</h2>
                    {(detail.relatedCases || []).length === 0 ? (
                      <p>{t("microbiology.case.noRelatedCases")}</p>
                    ) : (
                      <ul>
                        {detail.relatedCases.map((c) => (
                          <li key={c.id}>
                            <RouterLink
                              to={`${MICROBIOLOGY_CASE_PATH}/${encodeURIComponent(c.id)}${worklistSearch.toString() ? `?${worklistSearch}` : ""}`}
                            >
                              {c.accessionNumber} · {c.labUnit} ·{" "}
                              {c.specimenType}
                            </RouterLink>
                          </li>
                        ))}
                      </ul>
                    )}
                    {detail.canWrite && detail.transferLabUnits?.length > 0 && (
                      <Tile>
                        <h2>{t("microbiology.case.transfer")}</h2>
                        <Select
                          id="transfer-unit"
                          labelText={t("microbiology.case.destination")}
                          value={destination}
                          onChange={(e) => setDestination(e.target.value)}
                          disabled={saving}
                        >
                          <SelectItem
                            value=""
                            text={t("microbiology.case.chooseUnit")}
                          />
                          {detail.transferLabUnits.map((u) => (
                            <SelectItem
                              key={u.id}
                              value={u.id}
                              text={u.value}
                            />
                          ))}
                        </Select>
                        <Button
                          disabled={!destination || saving || !online}
                          onClick={transfer}
                        >
                          {t("microbiology.case.transfer")}
                        </Button>
                        {saving && (
                          <InlineLoading description={t("common.loading")} />
                        )}
                      </Tile>
                    )}
                    {transferError && (
                      <InlineNotification
                        kind="error"
                        title={t("microbiology.case.transferError")}
                        hideCloseButton
                      />
                    )}
                  </AccordionItem>
                </Accordion>
              </section>
              <CaseTestingWorkspace
                onScopeChange={selectScope}
                jump={jump}
                scanSearch={location.search}
                key={id}
                detail={detail}
                readiness={readiness}
                service={service}
                onCaseChanged={reloadCase}
              />
            </>
          )}
        </Stack>
      </Column>
    </Grid>
  );
}
