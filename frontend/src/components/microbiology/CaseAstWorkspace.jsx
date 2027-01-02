import ReagentLotPicker, { formatReagentLotConflict } from "./ReagentLotPicker";
import ReagentUsageHistory from "./ReagentUsageHistory";
import CaseAstRunQc from "./CaseAstRunQc";
import { useLabTimestamp } from "./MicrobiologyTime";
import ContainerLabelButton from "./ContainerLabelButton";
import PerformingLabFields, { performingLab } from "./PerformingLabFields";
import { useOnline } from "./OfflineNotice";
import { ReturnFocus } from "./returnFocus";
import React, { useContext, useEffect, useRef, useState } from "react";
import { useIntl } from "react-intl";
import MacroTextArea from "../common/textMacro/MacroTextArea";
import { RequiredMarker, requiredProps } from "../common/RequiredMarker";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { hasRole, Roles } from "../utils/Utils";
import {
  Accordion,
  AccordionItem,
  Button,
  Checkbox,
  FilterableMultiSelect,
  InlineLoading,
  InlineNotification,
  Modal,
  Select,
  SelectItem,
  Stack,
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
} from "@carbon/react";
import { AST_TECHNIQUES } from "./astTechniques";

const validationActions = [
  "review",
  "override",
  "revert",
  "select",
  "acknowledge",
  "qc-override",
];
const reasons = [
  "cancel",
  "entered-in-error",
  "override",
  "revert",
  "select",
  "repeat",
  "retest",
  "invalidate",
  "acknowledge",
  "qc-override",
  "resolve",
];
const panelsWithRuns = (isolate) =>
  new Set(
    (isolate?.runs || [])
      .filter(
        (run) =>
          !["CANCELLED", "INVALIDATED", "RERUN_REQUIRED"].includes(run.status),
      )
      .map((run) => run.panelId),
  );
const runEditable = (run) =>
  !["REVIEWED", "INVALIDATED", "CANCELLED", "RERUN_REQUIRED"].includes(
    run.status,
  );
const notTestedReasons = [
  "NOT_REPORTED_BY_REFERENCE_LAB",
  "NOT_PERFORMED",
  "INSUFFICIENT_GROWTH",
  "CONTAMINATED",
  "OTHER",
];
const techniques = Object.keys(AST_TECHNIQUES);
export default function CaseAstWorkspace({
  detail,
  service,
  onChanged,
  renderNotes,
  readOnly = false,
  entryAction,
  selectedRunId,
  onEntryActionConsumed,
}) {
  const intl = useIntl();
  const labTimestamp = useLabTimestamp();
  const online = useOnline();
  const { userSessionDetails } = useContext(UserSessionDetailsContext);
  const canListAnalyzers = [
    Roles.ANALYSER_IMPORT,
    Roles.GLOBAL_ADMIN,
    "Admin",
  ].some((role) => hasRole(userSessionDetails, role));
  const t = (key) => intl.formatMessage({ id: `microbiology.m6.${key}` });
  const [data, setData] = useState(null),
    [error, setError] = useState(false),
    [busy, setBusy] = useState(false),
    [draft, setDraft] = useState(null);
  const [lots, setLots] = useState({ requirements: [], usages: [] });
  const [lotsFailed, setLotsFailed] = useState(false);
  const [selectedLots, setSelectedLots] = useState({});
  const [analyzers, setAnalyzers] = useState([]);
  const [antibiotics, setAntibiotics] = useState([]);
  useEffect(() => {
    if (draft?.action !== "start" || !draft.adjustPanel) return;
    let live = true;
    service
      .getAntibiotics()
      .then((rows) => {
        if (live)
          setAntibiotics(
            rows.map((a) => ({ id: a.id, label: a.name || a.label })),
          );
      })
      .catch(() => {
        if (live) setError("load");
      });
    return () => {
      live = false;
    };
  }, [draft?.action, draft?.adjustPanel, service]);
  const [panelAgentIds, setPanelAgentIds] = useState(null);
  useEffect(() => {
    setPanelAgentIds(null);
    if (draft?.action !== "start" || !draft.adjustPanel || !draft.panelId)
      return;
    let live = true;
    service
      .getAstPanelAntibiotics(draft.panelId)
      .then((rows) => {
        if (live) setPanelAgentIds((rows || []).map((row) => row.antibioticId));
      })
      .catch(() => {});
    return () => {
      live = false;
    };
  }, [draft?.action, draft?.adjustPanel, draft?.panelId, service]);
  useEffect(() => {
    setDraft(null);
  }, [detail.id, readOnly]);
  const current = useRef(detail);
  const dialog = useRef(null);
  current.current = detail;
  useEffect(() => {
    let live = true;
    service
      .getAstWorkspace(detail.id)
      .then((value) => {
        if (live) {
          setData(value);
          setError(false);
        }
      })
      .catch(() => {
        if (live) setError("load");
      });
    return () => {
      live = false;
    };
  }, [detail.id, detail.canWrite, detail.canValidate, service]);
  const [labs, setLabs] = useState(null);
  useEffect(() => {
    let live = true;
    Promise.all([
      service.getReagentLotOverview?.(detail.id),
      canListAnalyzers ? service.getAnalyzers?.() : Promise.resolve([]),
    ])
      .then(([overview, instruments]) => {
        if (live) {
          setLots({
            requirements: (overview?.requirements || []).filter(
              (requirement) => requirement.astReagent,
            ),
            usages: overview?.usages || [],
          });
          setAnalyzers(instruments || []);
          setLotsFailed(false);
        }
      })
      .catch(() => {
        if (live) {
          setLotsFailed(true);
          setError("load");
        }
      });
    return () => {
      live = false;
    };
  }, [detail.id, data, service, canListAnalyzers]);
  const canEnter = !readOnly && detail.canWrite && data?.canEnter;
  const canValidate = !readOnly && detail.canValidate && data?.canValidate;
  const actionLabel = (action, run) =>
    action === "acknowledge" &&
    run?.intrinsicContradiction &&
    !run?.analyzerExpertFlags
      ? "confirmIdentification"
      : action;
  const open = (action, isolate, run, reading, antibioticId) => {
    const defaultPanel =
      isolate?.defaultPanelId || isolate?.assignments?.[0]?.panelId || "";
    setError(false);
    setSelectedLots({});
    if (["start", "repeat", "retest", "invalidate"].includes(action) && !labs)
      service
        .getIsolateOptions(detail.id)
        .then((config) => setLabs(config.referralOrganizations || []))
        .catch(() => setLabs([]));
    setDraft({
      action,
      label: actionLabel(action, run),
      isolateId: isolate?.id,
      runId: run?.id,
      readingId: reading?.id,
      antibioticId: antibioticId || reading?.antibioticId,
      panelId:
        (action === "start" && panelsWithRuns(isolate).has(defaultPanel)) ||
        (action === "assign" &&
          isolate?.assignments?.some((a) => a.panelId === defaultPanel))
          ? ""
          : defaultPanel,
      breakpointStandardId: data.defaultStandard?.configured
        ? data.defaultStandard.available
          ? data.defaultStandard.standardId
          : ""
        : data.standards?.length === 1
          ? data.standards[0].id
          : "",
      technique: run?.technique || "",
      clinicalContext: run?.clinicalContext || "",
      rawValue: "",
      orderedAntibioticIds: null,
      adjustPanel: false,
      analyzerInstrumentId: run?.analyzerInstrumentId,
      analyzerCardId: "",
      awaitAnalyzerResults: false,
      interpretation: "",
      reason: "",
      note: "",
      ...(action === "start"
        ? performingLab(isolate?.performingLab)
        : ["repeat", "retest", "invalidate"].includes(action)
          ? performingLab(run)
          : {}),
    });
  };
  const consumedEntry = useRef(null);
  useEffect(() => {
    if (entryAction !== "new-ast-attempt") {
      consumedEntry.current = null;
      return;
    }
    if (!data) return;
    const key = `${detail.id}:${selectedRunId}`;
    if (consumedEntry.current === key) return;
    consumedEntry.current = key;
    const isolate = data.isolates.find((item) =>
      item.runs.some((run) => run.id === selectedRunId),
    );
    const run = isolate?.runs.find((item) => item.id === selectedRunId);
    if (canEnter && run?.status === "REVIEWED") open("repeat", isolate, run);
    onEntryActionConsumed?.();
  }, [
    entryAction,
    selectedRunId,
    detail.id,
    data,
    canEnter,
    onEntryActionConsumed,
  ]);
  const submit = async () => {
    if (readOnly || !draft) return;
    const validating =
      validationActions.includes(draft.action) || draft.action === "resolve";
    if (!(validating ? current.current.canValidate : current.current.canWrite))
      return;
    setBusy(true);
    setError(false);
    try {
      const { adjustPanel, label, panelId, ...request } = draft;
      if (draft.action === "resolve") {
        const { antibioticId, evidenceFingerprint, interpretation, reason } =
          draft;
        await service.resolveDst(detail.id, {
          antibioticId,
          evidenceFingerprint,
          interpretation,
          reason,
        });
        setData(await service.getAstWorkspace(detail.id));
      } else
        setData(
          await service.astAction(
            detail.id,
            {
              ...request,
              ...(samePanelAgents ? { orderedAntibioticIds: null } : {}),
              clinicalContext:
                draft.clinicalContext === "NOT_STATED"
                  ? ""
                  : draft.clinicalContext,
              ...(["start", "assign"].includes(draft.action)
                ? { panelId }
                : {}),
              lotSelections: Object.values(selectedLots),
              rawValue:
                draft.action === "reading" ? Number(draft.rawValue) : null,
            },
            validating,
          ),
        );
      setDraft(null);
      onChanged?.();
    } catch (failure) {
      const lotError = formatReagentLotConflict(
        failure.response,
        lots.requirements,
        selectedLots,
        intl,
      );
      setError(
        lotError
          ? { localized: lotError }
          : failure.response?.message || failure.response?.error || true,
      );
      setTimeout(() =>
        dialog.current?.querySelector(".cds--btn--secondary")?.focus(),
      );
    } finally {
      setBusy(false);
    }
  };
  const reportAction = async (body) => {
    setBusy(true);
    setError(false);
    try {
      setData(await service.astAction(detail.id, body, !canEnter));
      onChanged?.();
    } catch (failure) {
      setError(failure.response?.message || failure.response?.error || true);
    } finally {
      setBusy(false);
    }
  };
  // i18n-keys: microbiology.m6.action.*
  const button = (action, isolate, run, reading, antibioticId) => (
    <Button
      key={action}
      size="sm"
      kind="ghost"
      onClick={() => open(action, isolate, run, reading, antibioticId)}
    >
      {t(`action.${actionLabel(action, run)}`)}
    </Button>
  );
  // i18n-keys: microbiology.m6.notTestedReason.*
  const notTestedReason = (item) =>
    t(`notTestedReason.${item.notTestedReason}`) +
    (item.notTestedNote ? `: ${item.notTestedNote}` : "");
  const activeIsolate = data?.isolates?.find((i) => i.id === draft?.isolateId);
  const draftRun = activeIsolate?.runs.find((run) => run.id === draft?.runId);
  const draftReading = draftRun?.readings.find(
    (reading) => reading.id === draft?.readingId,
  );
  const takenPanels = panelsWithRuns(activeIsolate);
  const samePanelAgents =
    draft?.adjustPanel &&
    !!panelAgentIds &&
    panelAgentIds.length === draft.orderedAntibioticIds?.length &&
    panelAgentIds.every((id) => draft.orderedAntibioticIds.includes(id));
  const panelChanged =
    draft?.action === "start" &&
    ((draft.adjustPanel && !samePanelAgents) ||
      (!!draft.panelId && draft.panelId !== activeIsolate?.defaultPanelId));
  const needsReason = draft && (reasons.includes(draft.action) || panelChanged);
  const invalid =
    draft &&
    ((draft.adjustPanel && !draft.orderedAntibioticIds?.length) ||
      (needsReason && !draft.reason.trim()) ||
      (["override", "resolve"].includes(draft.action) &&
        !draft.interpretation) ||
      (draft.action === "reading" &&
        (draft.rawValue === "" ||
          !Number.isFinite(Number(draft.rawValue)) ||
          Number(draft.rawValue) < 0)) ||
      (["start", "repeat", "retest"].includes(draft.action) &&
        !techniques.includes(draft.technique)) ||
      (draft.action === "start" &&
        (!draft.panelId ||
          !draft.breakpointStandardId ||
          !draft.clinicalContext)) ||
      (draft.action === "assign" && !draft.panelId) ||
      (draft.action === "not-tested" &&
        (!!draft.readingId ||
          !draft.reason ||
          (draft.reason === "OTHER" && !draft.note.trim()))) ||
      (draft.action === "invalidate" &&
        draft.analyzerInstrumentId &&
        !draft.performingLabId &&
        !draft.analyzerCardId.trim()));
  const errorKey =
    // i18n-keys: microbiology.m6.error.*
    typeof error === "string" ? `microbiology.m6.error.${error}` : "";
  const errorMessage =
    error === "load"
      ? intl.formatMessage({ id: "microbiology.case.loadError" })
      : errorKey && intl.messages[errorKey]
        ? intl.formatMessage({ id: errorKey })
        : error?.localized || t("saveError");
  return (
    <Stack gap={5}>
      <h3>{t("ast")}</h3>
      {error && !draft && (
        <InlineNotification kind="error" title={errorMessage} hideCloseButton />
      )}
      {data?.defaultStandard?.configured && !data.defaultStandard.available && (
        <InlineNotification
          kind="warning"
          hideCloseButton
          title={t("error.AST_BREAKPOINT_DEFAULT_NOT_AVAILABLE")}
        />
      )}
      {!data && !error && <InlineLoading description={t("loading")} />}
      {data?.isolates?.length === 0 && <p>{t("identifyFirst")}</p>}
      {data?.isolates?.map((isolate) => (
        <Tile
          key={isolate.id}
          data-testid={`ast-isolate-${isolate.id}`}
          tabIndex={-1}
        >
          <Stack gap={4}>
            <h4>
              {isolate.label}: {isolate.organism}
            </h4>
            {isolate.protocol === "NTM" && (
              <InlineNotification
                kind="info"
                title={t("ntm")}
                hideCloseButton
              />
            )}
            <p>
              {t("assignedPanels")}:{" "}
              {isolate.assignments.map((a) => a.label).join(", ") || t("none")}
            </p>
            {canEnter && (
              <div>
                {button("assign", isolate)}
                {button("start", isolate)}
              </div>
            )}
            <Accordion>
              {isolate.runs.map((run, index) => (
                <AccordionItem
                  key={run.id}
                  data-testid={`ast-run-${run.id}`}
                  title={`${isolate.runs.length > 1 ? `${intl.formatMessage({ id: "microbiology.ast.attemptNumber" }, { number: index + 1 })} · ` : ""}${t(`run.${run.status}`)} · ${t(`technique.${run.technique}`)} · ${labTimestamp(run.startedAt)}`}
                  open
                >
                  <Stack gap={4}>
                    {run.panelLabel && (
                      <p>
                        {t("panel")}: {run.panelLabel}
                      </p>
                    )}
                    <p>
                      {t("clinicalContext")}:{" "}
                      {t(
                        `clinicalContext.${run.clinicalContext || "notStated"}`,
                      )}
                    </p>
                    <ContainerLabelButton
                      detail={detail}
                      kind="AST"
                      rowId={run.id}
                      service={service}
                    />
                    {run.analyzerInstrumentId && (
                      <Stack gap={2}>
                        <strong>
                          {analyzers.find(
                            (a) => a.id === run.analyzerInstrumentId,
                          )?.name || run.analyzerInstrumentId}
                        </strong>
                        <p>
                          {intl.formatMessage(
                            { id: "microbiology.ast.analyzerProvenance" },
                            {
                              card: run.analyzerCardId || t("none"),
                              version: run.analyzerSoftwareVersion || t("none"),
                            },
                          )}
                        </p>
                      </Stack>
                    )}
                    <CaseAstRunQc
                      caseId={detail.id}
                      runId={run.id}
                      service={service}
                      reloadKey={data}
                      onRecorded={() =>
                        service
                          .getAstWorkspace(detail.id)
                          .then(setData)
                          .catch(() => setError("load"))
                      }
                    />
                    {run.status === "QC_FAILED" && (
                      <InlineNotification
                        kind="error"
                        title={intl.formatMessage({
                          id: "microbiology.ast.qcFailed",
                        })}
                        subtitle={intl.formatMessage(
                          { id: "microbiology.ast.qcFailedDetail" },
                          {
                            reference: run.instrumentQcReference || t("none"),
                          },
                        )}
                        hideCloseButton
                      />
                    )}
                    {run.status === "RESULTS_IN" && (
                      <InlineNotification
                        kind="info"
                        title={intl.formatMessage({
                          id: "microbiology.ast.resultsReady",
                        })}
                        subtitle={intl.formatMessage({
                          id: "microbiology.ast.resultsReadyDetail",
                        })}
                        hideCloseButton
                      />
                    )}
                    {run.intrinsicContradiction &&
                      !run.analyzerFlagsAcknowledgedAt && (
                        <InlineNotification
                          kind="warning"
                          lowContrast
                          title={t("intrinsicContradiction")}
                          hideCloseButton
                        />
                      )}
                    <TableContainer>
                      <Table
                        size="sm"
                        aria-label={`${isolate.label} ${t("ast")}`}
                      >
                        <TableHead>
                          <TableRow>
                            {[
                              "agent",
                              "raw",
                              "interpretation",
                              "selected",
                              "reportTick",
                              "actions",
                            ].map((key) => (
                              <TableHeader key={key}>{t(key)}</TableHeader>
                            ))}
                          </TableRow>
                        </TableHead>
                        <TableBody>
                          {run.orderedAntibiotics.map((agent) => {
                            const entries = run.readings.filter(
                              (r) => r.antibioticId === agent.antibioticId,
                            );
                            const reading = entries[entries.length - 1];
                            const selected =
                              reading &&
                              isolate.choices.some(
                                (c) => c.readingId === reading.id,
                              );
                            const choice = isolate.choices.find(
                              (c) => c.antibioticId === agent.antibioticId,
                            );
                            const reportedAttempt =
                              choice &&
                              isolate.runs.findIndex((other) =>
                                other.readings.some(
                                  (r) => r.id === choice.readingId,
                                ),
                              ) + 1;
                            const newestAttempt = isolate.runs
                              .filter((other) => other.status === "REVIEWED")
                              .map((other) =>
                                other.orderedAntibiotics.find(
                                  (a) => a.antibioticId === agent.antibioticId,
                                ),
                              )
                              .filter(Boolean)
                              .pop();
                            const showTick =
                              selected ||
                              (!choice &&
                                !agent.notTestedReason &&
                                !newestAttempt?.notTestedReason);
                            const editable = runEditable(run);
                            return (
                              <TableRow key={agent.antibioticId}>
                                <TableCell>
                                  {agent.antibioticName}
                                  {reading && renderNotes?.("DRUG", reading.id)}
                                </TableCell>
                                <TableCell>
                                  {reading
                                    ? `${reading.rawText ?? reading.rawValue ?? ""} ${reading.units || ""}`
                                    : agent.notTestedReason
                                      ? t("notTested")
                                      : t("none")}
                                </TableCell>
                                <TableCell>
                                  {reading ? (
                                    <>
                                      {t(
                                        `interpretation.${reading.overrideInterpretation || reading.interpretation}`,
                                      )}
                                      {!reading.overrideInterpretation &&
                                        reading.breakpointSiteOfInfection &&
                                        ` (${reading.breakpointSiteOfInfection})`}
                                      {reading.instrumentInterpretation && (
                                        <p>
                                          {intl.formatMessage(
                                            {
                                              id: "microbiology.ast.instrumentInterpretation",
                                            },
                                            {
                                              interpretation: t(
                                                `interpretation.${reading.instrumentInterpretation}`,
                                              ),
                                            },
                                          )}
                                        </p>
                                      )}
                                      {reading.overrideRuleId ? (
                                        <>
                                          <Tag type="teal">
                                            {reading.overrideRuleVersion
                                              ? intl.formatMessage(
                                                  {
                                                    id: "microbiology.m6.expertRuleVersion",
                                                  },
                                                  {
                                                    version:
                                                      reading.overrideRuleVersion,
                                                  },
                                                )
                                              : t("expertRule")}
                                          </Tag>
                                          <p>
                                            {intl.formatMessage(
                                              {
                                                id: "microbiology.m6.expertRuleLine",
                                              },
                                              {
                                                organism: isolate.organism,
                                                antibiotic:
                                                  agent.antibioticName,
                                              },
                                            )}
                                          </p>
                                        </>
                                      ) : (
                                        reading.overrideInterpretation && (
                                          <Tag type="purple">{t("manual")}</Tag>
                                        )
                                      )}
                                      <br />
                                      {t("breakpoint")}:{" "}
                                      {run.breakpointAuthority}{" "}
                                      {run.breakpointVersion}{" "}
                                      {reading.matchedBy &&
                                        t(`match.${reading.matchedBy}`)}
                                    </>
                                  ) : agent.notTestedReason ? (
                                    notTestedReason(agent)
                                  ) : (
                                    t("none")
                                  )}
                                </TableCell>
                                <TableCell>
                                  {selected ? (
                                    <Tag type="green">{t("selected")}</Tag>
                                  ) : reportedAttempt ? (
                                    intl.formatMessage(
                                      { id: "microbiology.ast.attemptNumber" },
                                      { number: reportedAttempt },
                                    )
                                  ) : (
                                    t("none")
                                  )}
                                </TableCell>
                                <TableCell>
                                  {showTick && (
                                    <>
                                      <Checkbox
                                        id={`report-${run.id}-${agent.antibioticId}`}
                                        labelText={intl.formatMessage(
                                          { id: "microbiology.m6.reportAgent" },
                                          { agent: agent.antibioticName },
                                        )}
                                        aria-label={intl.formatMessage(
                                          { id: "microbiology.m6.reportAgent" },
                                          { agent: agent.antibioticName },
                                        )}
                                        hideLabel
                                        checked={!!agent.reported}
                                        disabled={
                                          !(canEnter || canValidate) ||
                                          busy ||
                                          !online ||
                                          [
                                            "INVALIDATED",
                                            "CANCELLED",
                                            "RERUN_REQUIRED",
                                          ].includes(run.status)
                                        }
                                        onChange={(_, { checked }) =>
                                          reportAction({
                                            action: "report",
                                            isolateId: isolate.id,
                                            runId: run.id,
                                            antibioticId: agent.antibioticId,
                                            reported: checked,
                                          })
                                        }
                                      />
                                      {agent.reportManual ? (
                                        <p>{t("reportReason.manual")}</p>
                                      ) : (
                                        agent.reportBehavior !== "ALWAYS" && (
                                          <p>
                                            {t(
                                              `reportReason.${agent.reportBehavior}`,
                                            )}
                                          </p>
                                        )
                                      )}
                                    </>
                                  )}
                                  {agent.ruleNote && (
                                    <>
                                      <Tag size="sm" type="teal">
                                        {t("fromRule")}
                                      </Tag>
                                      <p>{agent.ruleNote}</p>
                                    </>
                                  )}
                                </TableCell>
                                <TableCell>
                                  {canEnter &&
                                    editable &&
                                    button(
                                      "reading",
                                      isolate,
                                      run,
                                      reading,
                                      agent.antibioticId,
                                    )}
                                  {canEnter &&
                                    editable &&
                                    !agent.notTestedReason &&
                                    button(
                                      "not-tested",
                                      isolate,
                                      run,
                                      reading,
                                      agent.antibioticId,
                                    )}
                                  {canEnter &&
                                    reading?.source === "MANUAL_ENTRY" &&
                                    editable &&
                                    button(
                                      "entered-in-error",
                                      isolate,
                                      run,
                                      reading,
                                    )}
                                  {canValidate &&
                                    reading &&
                                    editable &&
                                    button("override", isolate, run, reading)}
                                  {canValidate &&
                                    reading?.overrideInterpretation &&
                                    editable &&
                                    button("revert", isolate, run, reading)}
                                  {canValidate &&
                                    reading &&
                                    run.status === "REVIEWED" &&
                                    !selected &&
                                    button("select", isolate, run, reading)}
                                  {canValidate &&
                                    agent.notTestedReason &&
                                    run.status === "REVIEWED" &&
                                    choice &&
                                    button(
                                      "select",
                                      isolate,
                                      run,
                                      null,
                                      agent.antibioticId,
                                    )}
                                </TableCell>
                              </TableRow>
                            );
                          })}
                        </TableBody>
                      </Table>
                    </TableContainer>
                    <div>
                      {canValidate &&
                        ["IN_PROGRESS", "RESULTS_IN"].includes(run.status) &&
                        button("review", isolate, run)}
                      {canEnter && run.status === "REVIEWED" && (
                        <>
                          {button("repeat", isolate, run)}
                          {button("retest", isolate, run)}
                        </>
                      )}
                      {canEnter &&
                        ["QC_FAILED", "RESULTS_IN"].includes(run.status) &&
                        button("invalidate", isolate, run)}
                      {canEnter &&
                        ["IN_PROGRESS", "AWAITING_RESULTS"].includes(
                          run.status,
                        ) &&
                        button("cancel", isolate, run)}
                      {canValidate &&
                        run.status === "QC_FAILED" &&
                        button("qc-override", isolate, run)}
                      {canValidate &&
                        (run.analyzerExpertFlags ||
                          run.intrinsicContradiction) &&
                        !run.analyzerFlagsAcknowledgedAt &&
                        button("acknowledge", isolate, run)}
                    </div>
                    <Accordion>
                      <AccordionItem title={t("history")}>
                        <p>
                          {intl.formatMessage(
                            { id: "microbiology.ast.attemptNumber" },
                            { number: isolate.runs.indexOf(run) + 1 },
                          )}
                        </p>
                        {run.attemptReason && <p>{run.attemptReason}</p>}
                        {(run.history || []).map((reading) => {
                          const value = (
                            <>
                              {
                                run.orderedAntibiotics.find(
                                  (a) =>
                                    a.antibioticId === reading.antibioticId,
                                )?.antibioticName
                              }
                              : {reading.rawText ?? reading.rawValue}{" "}
                              {reading.units}
                            </>
                          );
                          const superseded = ["REPLACED", "VOIDED"].includes(
                            reading.historyStatus,
                          );
                          const Interpretation = superseded ? "small" : "span";
                          return reading.enteredInErrorAt ? (
                            <p key={reading.id}>
                              <s>{value}</s> · {labTimestamp(reading.createdAt)}{" "}
                              · {t("enteredInError")}:{" "}
                              {reading.enteredInErrorReason} ·{" "}
                              {reading.enteredInErrorByDisplay} ·{" "}
                              {labTimestamp(reading.enteredInErrorAt)}
                            </p>
                          ) : (
                            <div key={reading.id}>
                              <p>
                                {superseded && (
                                  <>
                                    <strong>
                                      {t(
                                        `historyStatus.${reading.historyStatus}`,
                                      )}
                                    </strong>{" "}
                                    ·{" "}
                                  </>
                                )}
                                {value} ·{" "}
                                <Interpretation>
                                  {t(
                                    `interpretation.${reading.interpretation}`,
                                  )}
                                </Interpretation>{" "}
                                · {labTimestamp(reading.createdAt)}
                              </p>
                              {reading.overrideHistory.map((event) => (
                                <p key={event.id}>
                                  {event.performedByDisplay} ·{" "}
                                  {t(
                                    `interpretation.${event.fromInterpretation}`,
                                  )}{" "}
                                  →{" "}
                                  {t(
                                    `interpretation.${event.toInterpretation}`,
                                  )}
                                  : {event.reason}
                                </p>
                              ))}
                              {canEnter &&
                                reading.source === "MANUAL_ENTRY" &&
                                runEditable(run) &&
                                button(
                                  "entered-in-error",
                                  isolate,
                                  run,
                                  reading,
                                )}
                            </div>
                          );
                        })}
                      </AccordionItem>
                    </Accordion>
                  </Stack>
                </AccordionItem>
              ))}
            </Accordion>
            {(canEnter || canValidate) &&
              isolate.runs.some((run) =>
                run.orderedAntibiotics.some((agent) => agent.reportManual),
              ) && (
                <div>
                  <Button
                    size="sm"
                    kind="ghost"
                    disabled={busy || !online}
                    onClick={() =>
                      reportAction({
                        action: "report-reset",
                        isolateId: isolate.id,
                      })
                    }
                  >
                    {t("action.report-reset")}
                  </Button>
                </div>
              )}
          </Stack>
        </Tile>
      ))}
      {data?.dst && data.dst.classification !== "NOT_APPLICABLE" && (
        <Tile>
          <h4>
            {t("dst")}: {t(`classification.${data.dst.classification}`)}
          </h4>
          {data.dst.drugs.map((drug) => (
            <Stack gap={3} key={drug.antibioticId}>
              <p>
                {drug.label}:{" "}
                {drug.notTestedReason
                  ? `${t("notTested")} (${notTestedReason(drug)})`
                  : t(`interpretation.${drug.interpretation}`)}
              </p>
              {drug.evidence.map((item) => (
                <p key={`${item.source}-${item.sourceId}`}>
                  {t(`source.${item.source}`)}:{" "}
                  {t(`interpretation.${item.interpretation}`)}
                </p>
              ))}
              {drug.resolutionReason && (
                <p>
                  {t("resolution")}: {drug.resolutionReason}
                </p>
              )}
              {canValidate && drug.discordant && !drug.resolutionReason && (
                <Button
                  kind="tertiary"
                  size="sm"
                  onClick={() => {
                    setError(false);
                    setDraft({
                      action: "resolve",
                      antibioticId: drug.antibioticId,
                      evidenceFingerprint: drug.evidenceFingerprint,
                      interpretation: "",
                      reason: "",
                    });
                  }}
                >
                  {t("action.resolve")}
                </Button>
              )}
            </Stack>
          ))}
        </Tile>
      )}
      <ReagentUsageHistory usages={lots.usages} />
      {draft && <ReturnFocus />}
      {draft && (
        <Modal
          open
          ref={dialog}
          modalHeading={t(`action.${draft.label || draft.action}`)}
          primaryButtonText={t(
            draft.action === "cancel" ? "action.cancel" : "save",
          )}
          secondaryButtonText={t(
            draft.action === "cancel" ? "keepRun" : "cancel",
          )}
          primaryButtonDisabled={
            busy ||
            !online ||
            invalid ||
            (draft.action === "start" &&
              draft.awaitAnalyzerResults &&
              (!draft.analyzerInstrumentId || !draft.analyzerCardId.trim())) ||
            (validationActions.includes(draft.action) ||
            draft.action === "resolve"
              ? !canValidate
              : !canEnter)
          }
          onRequestClose={() => {
            if (!busy) {
              setDraft(null);
              setError(false);
            }
          }}
          onRequestSubmit={submit}
        >
          <Stack gap={4}>
            {draft.action === "start" && (
              <>
                <Select
                  id="ast-entry-mode"
                  labelText={intl.formatMessage({
                    id: "microbiology.ast.entryMode",
                  })}
                  value={draft.awaitAnalyzerResults ? "ANALYZER" : "MANUAL"}
                  onChange={(e) =>
                    setDraft({
                      ...draft,
                      awaitAnalyzerResults: e.target.value === "ANALYZER",
                    })
                  }
                >
                  <SelectItem
                    value="MANUAL"
                    text={intl.formatMessage({
                      id: "microbiology.ast.entryMode.manual",
                    })}
                  />
                  {canListAnalyzers && !draft.performingLabId && (
                    <SelectItem
                      value="ANALYZER"
                      text={intl.formatMessage({
                        id: "microbiology.ast.entryMode.analyzer",
                      })}
                    />
                  )}
                </Select>
                {draft.awaitAnalyzerResults && (
                  <>
                    <Select
                      id="ast-instrument"
                      labelText={intl.formatMessage({
                        id: "microbiology.ast.analyzer",
                      })}
                      value={draft.analyzerInstrumentId || ""}
                      onChange={(e) =>
                        setDraft({
                          ...draft,
                          analyzerInstrumentId: e.target.value,
                        })
                      }
                    >
                      <SelectItem value="" text={t("choose")} />
                      {analyzers.map((a) => (
                        <SelectItem key={a.id} value={a.id} text={a.name} />
                      ))}
                    </Select>
                    <TextInput
                      id="ast-card-id"
                      labelText={intl.formatMessage({
                        id: "microbiology.ast.cardId",
                      })}
                      value={draft.analyzerCardId}
                      onChange={(e) =>
                        setDraft({ ...draft, analyzerCardId: e.target.value })
                      }
                    />
                  </>
                )}
                <Select
                  id="ast-clinical-context"
                  {...requiredProps()}
                  labelText={
                    <>
                      {t("clinicalContext")}
                      <RequiredMarker />
                    </>
                  }
                  helperText={t("clinicalContext.choiceHelp")}
                  value={draft.clinicalContext}
                  onChange={(event) =>
                    setDraft({ ...draft, clinicalContext: event.target.value })
                  }
                >
                  <SelectItem value="" text={t("choose")} />
                  <SelectItem
                    value="MENINGITIS"
                    text={t("clinicalContext.MENINGITIS")}
                  />
                  <SelectItem
                    value="ENDOCARDITIS"
                    text={t("clinicalContext.ENDOCARDITIS")}
                  />
                  <SelectItem
                    value="NON_MENINGITIS"
                    text={t("clinicalContext.NON_MENINGITIS")}
                  />
                  <SelectItem
                    value="NOT_STATED"
                    text={t("clinicalContext.notStated")}
                  />
                </Select>
                <PerformingLabFields
                  id="case-ast"
                  labs={labs || []}
                  value={draft}
                  onChange={(lab) =>
                    setDraft({
                      ...draft,
                      ...lab,
                      awaitAnalyzerResults: false,
                      analyzerInstrumentId: "",
                      analyzerCardId: "",
                    })
                  }
                />
                {lotsFailed ? (
                  <InlineNotification
                    kind="error"
                    lowContrast
                    hideCloseButton
                    title={intl.formatMessage({
                      id: "microbiology.case.loadError",
                    })}
                  />
                ) : (
                  <ReagentLotPicker
                    id="case-ast-lots"
                    requirements={lots.requirements}
                    selectedLots={selectedLots}
                    disabled={busy}
                    onChange={(lot) =>
                      setSelectedLots((previous) => ({
                        ...previous,
                        [`${lot.analysisId}:${lot.testReagentLinkId}`]: lot,
                      }))
                    }
                  />
                )}
              </>
            )}
            {["start", "assign"].includes(draft.action) && (
              <Select
                id="ast-panel"
                {...requiredProps()}
                labelText={
                  <>
                    {t("panel")}
                    <RequiredMarker />
                  </>
                }
                value={draft.panelId}
                onChange={(e) =>
                  setDraft({ ...draft, panelId: e.target.value })
                }
              >
                <SelectItem value="" text={t("choose")} />
                {activeIsolate.panels.map((p) => {
                  const taken =
                    draft.action === "start" && takenPanels.has(p.id);
                  const assigned =
                    draft.action === "assign" &&
                    activeIsolate.assignments.some((a) => a.panelId === p.id);
                  return (
                    <SelectItem
                      key={p.id}
                      value={p.id}
                      disabled={taken || assigned}
                      text={
                        taken || assigned
                          ? intl.formatMessage(
                              {
                                id: taken
                                  ? "microbiology.ast.panelHasRun"
                                  : "microbiology.ast.panelAssigned",
                              },
                              { panel: p.label },
                            )
                          : p.label
                      }
                    />
                  );
                })}
              </Select>
            )}
            {draft.action === "start" && (
              <>
                <Checkbox
                  id="ast-adjust-panel"
                  labelText={intl.formatMessage({
                    id: "microbiology.ast.adjustPanel",
                  })}
                  checked={draft.adjustPanel}
                  onChange={(_, { checked }) =>
                    setDraft({
                      ...draft,
                      adjustPanel: checked,
                      orderedAntibioticIds: checked ? [] : null,
                    })
                  }
                />
                {draft.adjustPanel && (
                  <FilterableMultiSelect
                    id="ast-ordered-agents"
                    titleText={intl.formatMessage({
                      id: "microbiology.ast.orderedAntibiotics",
                    })}
                    items={antibiotics}
                    itemToString={(a) => a?.label || ""}
                    selectedItems={antibiotics.filter((a) =>
                      draft.orderedAntibioticIds?.includes(a.id),
                    )}
                    onChange={({ selectedItems }) =>
                      setDraft({
                        ...draft,
                        orderedAntibioticIds: selectedItems.map((a) => a.id),
                      })
                    }
                  />
                )}
              </>
            )}
            {["repeat", "retest"].includes(draft.action) && (
              <>
                <Select
                  id="ast-attempt-type"
                  labelText={intl.formatMessage({
                    id: "microbiology.ast.attemptType",
                  })}
                  value={draft.action}
                  onChange={(event) =>
                    setDraft({ ...draft, action: event.target.value })
                  }
                >
                  <SelectItem value="repeat" text={t("action.repeat")} />
                  <SelectItem value="retest" text={t("action.retest")} />
                </Select>
                <Select
                  id="ast-repeat-agent"
                  labelText={intl.formatMessage({
                    id: "microbiology.ast.attemptScope",
                  })}
                  value={draft.orderedAntibioticIds?.[0] || ""}
                  onChange={(e) =>
                    setDraft({
                      ...draft,
                      orderedAntibioticIds: e.target.value
                        ? [e.target.value]
                        : null,
                    })
                  }
                >
                  <SelectItem
                    value=""
                    text={intl.formatMessage({
                      id: "microbiology.ast.wholePanel",
                    })}
                  />
                  {activeIsolate.runs
                    .find((r) => r.id === draft.runId)
                    ?.orderedAntibiotics.map((a) => (
                      <SelectItem
                        key={a.antibioticId}
                        value={a.antibioticId}
                        text={a.antibioticName}
                      />
                    ))}
                </Select>
                <PerformingLabFields
                  id="case-repeat"
                  labs={labs || []}
                  value={draft}
                  onChange={(lab) => setDraft({ ...draft, ...lab })}
                />
                {lotsFailed ? (
                  <InlineNotification
                    kind="error"
                    lowContrast
                    hideCloseButton
                    title={intl.formatMessage({
                      id: "microbiology.case.loadError",
                    })}
                  />
                ) : (
                  <ReagentLotPicker
                    id="case-repeat-lots"
                    requirements={lots.requirements}
                    selectedLots={selectedLots}
                    disabled={busy}
                    onChange={(lot) =>
                      setSelectedLots((previous) => ({
                        ...previous,
                        [`${lot.analysisId}:${lot.testReagentLinkId}`]: lot,
                      }))
                    }
                  />
                )}
              </>
            )}
            {["start", "repeat", "retest"].includes(draft.action) && (
              <Select
                id="ast-technique"
                {...requiredProps()}
                labelText={
                  <>
                    {t("technique")}
                    <RequiredMarker />
                  </>
                }
                value={draft.technique}
                onChange={(e) =>
                  setDraft({ ...draft, technique: e.target.value })
                }
              >
                <SelectItem value="" text={t("choose")} />
                {techniques.map((value) => (
                  <SelectItem
                    key={value}
                    value={value}
                    text={t(`technique.${value}`)}
                  />
                ))}
              </Select>
            )}
            {draft.action === "start" && (
              <Select
                id="ast-standard"
                {...requiredProps()}
                labelText={
                  <>
                    {t("breakpoint")}
                    <RequiredMarker />
                  </>
                }
                value={draft.breakpointStandardId}
                onChange={(e) =>
                  setDraft({ ...draft, breakpointStandardId: e.target.value })
                }
              >
                <SelectItem value="" text={t("choose")} />
                {data.standards.map((p) => (
                  <SelectItem key={p.id} value={p.id} text={p.label} />
                ))}
              </Select>
            )}
            {draft.action === "invalidate" &&
              draft.analyzerInstrumentId &&
              !draft.performingLabId && (
                <TextInput
                  id="ast-replacement-card"
                  labelText={t("replacementCard")}
                  value={draft.analyzerCardId}
                  onChange={(e) =>
                    setDraft({ ...draft, analyzerCardId: e.target.value })
                  }
                />
              )}
            {draft.action === "invalidate" && (
              <PerformingLabFields
                id="case-invalidate"
                labs={labs || []}
                value={draft}
                onChange={(lab) => setDraft({ ...draft, ...lab })}
              />
            )}
            {draft.action === "reading" && (
              <TextInput
                id="ast-raw"
                type="number"
                min="0"
                step="any"
                labelText={t("raw")}
                value={draft.rawValue}
                onChange={(e) =>
                  setDraft({ ...draft, rawValue: e.target.value })
                }
              />
            )}
            {["override", "resolve"].includes(draft.action) && (
              <Select
                id="ast-interpretation"
                {...requiredProps()}
                labelText={
                  <>
                    {t("interpretation")}
                    <RequiredMarker />
                  </>
                }
                value={draft.interpretation}
                onChange={(e) =>
                  setDraft({ ...draft, interpretation: e.target.value })
                }
              >
                <SelectItem value="" text={t("choose")} />
                {(draft.action === "resolve"
                  ? ["SUSCEPTIBLE", "RESISTANT"]
                  : ["SUSCEPTIBLE", "INTERMEDIATE", "RESISTANT"]
                ).map((value) => (
                  <SelectItem
                    key={value}
                    value={value}
                    text={t(`interpretation.${value}`)}
                  />
                ))}
              </Select>
            )}
            {draft.action === "not-tested" &&
              (draft.readingId ? (
                <>
                  <InlineNotification
                    kind="info"
                    lowContrast
                    hideCloseButton
                    title={t("notTestedHasReading")}
                  />
                  {draftReading?.source === "MANUAL_ENTRY" && (
                    <Button
                      kind="tertiary"
                      size="sm"
                      onClick={() =>
                        open(
                          "entered-in-error",
                          activeIsolate,
                          draftRun,
                          draftReading,
                        )
                      }
                    >
                      {t("action.entered-in-error")}
                    </Button>
                  )}
                </>
              ) : (
                <>
                  <Select
                    id="ast-not-tested-reason"
                    {...requiredProps()}
                    labelText={
                      <>
                        {t("reason")}
                        <RequiredMarker />
                      </>
                    }
                    value={draft.reason}
                    onChange={(e) =>
                      setDraft({ ...draft, reason: e.target.value })
                    }
                  >
                    <SelectItem value="" text={t("choose")} />
                    {notTestedReasons.map((value) => (
                      <SelectItem
                        key={value}
                        value={value}
                        text={t(`notTestedReason.${value}`)}
                      />
                    ))}
                  </Select>
                  <TextInput
                    id="ast-not-tested-note"
                    {...requiredProps(draft.reason === "OTHER")}
                    labelText={
                      <>
                        {t("notTestedNote")}
                        <RequiredMarker required={draft.reason === "OTHER"} />
                      </>
                    }
                    value={draft.note}
                    maxLength={4000}
                    onChange={(e) =>
                      setDraft({ ...draft, note: e.target.value })
                    }
                  />
                </>
              ))}
            {needsReason && (
              <MacroTextArea
                id="ast-reason"
                context="MICROBIOLOGY_OVERRIDE_REASON"
                {...requiredProps()}
                labelText={
                  <>
                    {panelChanged
                      ? intl.formatMessage({
                          id: "microbiology.ast.panelAdjustmentReason",
                        })
                      : t("reason")}
                    <RequiredMarker />
                  </>
                }
                value={draft.reason}
                maxLength={4000}
                onChange={(e) => setDraft({ ...draft, reason: e.target.value })}
              />
            )}
            {error && (
              <InlineNotification
                kind="error"
                title={errorMessage}
                hideCloseButton
              />
            )}
          </Stack>
        </Modal>
      )}
    </Stack>
  );
}
