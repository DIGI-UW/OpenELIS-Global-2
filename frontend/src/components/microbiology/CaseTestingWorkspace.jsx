import CaseAttachmentNotes from "./CaseAttachmentNotes";
import { useLabTimestamp } from "./MicrobiologyTime";
import useSiteDateFormat from "../common/useSiteDateFormat";
import AmendmentHistoryPanel from "./AmendmentHistoryPanel";
import CriticalCommunicationPanel from "./CriticalCommunicationPanel";
import CaseNonconformancePanel from "./CaseNonconformancePanel";
import CaseHistory from "./CaseHistory";
import CaseIncomingWorkspace from "./CaseIncomingWorkspace";
import CaseAstWorkspace from "./CaseAstWorkspace";
import CaseReportWorkspace from "./CaseReportWorkspace";
import React, { useEffect, useLayoutEffect, useRef, useState } from "react";
import { useIntl } from "react-intl";
import MacroTextArea from "../common/textMacro/MacroTextArea";
import {
  Button,
  Accordion,
  AccordionItem,
  Stack,
  Tile,
  Select,
  SelectItem,
  Table,
  TableHead,
  TableBody,
  TableRow,
  TableHeader,
  TableCell,
  TableContainer,
  Tag,
  TextArea,
  TextInput,
  Checkbox,
  ComboBox,
  InlineLoading,
  InlineNotification,
} from "@carbon/react";
import CollectTestPickerSection from "../order/steps/sections/CollectTestPickerSection";
import PolymorphicResultCell from "../resultPage/unified/PolymorphicResultCell";
import ESignatureButton from "../esignature/ESignatureButton";
import ResultAlertModal, {
  acknowledgementRefusal,
} from "../resultPage/ResultAlertModal";
import { FlagChip } from "../resultPage/unified/flags";
import { normalizeScientificNotation } from "../resultPage/scientificNotation";
import { getFromOpenElisServer } from "../utils/Utils";
import { routedScope } from "./MicrobiologyRoutes";
import { useOnline } from "./OfflineNotice";

function valid(row) {
  if (!row.resultValue) return true;
  if (row.resultType === "N")
    return Number.isFinite(
      Number(
        normalizeScientificNotation(row.resultValue.replace(/^[<>]=?\s*/, "")),
      ),
    );
  if (row.resultType === "D")
    return (row.dictionaryResults || []).some(
      (option) => String(option.id) === row.resultValue,
    );
  return true;
}

function hasResult(row) {
  if (row.resultType === "M" || row.resultType === "C") {
    try {
      const groups = JSON.parse(row.multiSelectResultValues || "{}");
      return (
        groups !== null &&
        !Array.isArray(groups) &&
        typeof groups === "object" &&
        Object.values(groups).some(
          (group) =>
            typeof group === "string" &&
            group.split(",").some((id) => id.trim()),
        )
      );
    } catch {
      return false;
    }
  }
  return (
    Boolean(row.resultValue?.trim()) &&
    !(row.resultType === "D" && row.resultValue === "0")
  );
}

function ResultEditor({ test, service, caseId, onSaved, onCancel }) {
  const intl = useIntl();
  const online = useOnline();
  const t = (id) => intl.formatMessage({ id });
  const mounted = useRef(true);
  useLayoutEffect(
    () => () => {
      mounted.current = false;
    },
    [],
  );
  const [rows, setRows] = useState(() =>
    test.components.map((row) => ({
      ...row,
      resultValue: row.rawResultValue ?? row.resultValue,
    })),
  );
  const [external, setExternal] = useState(test.testedElsewhere);
  const [performerType, setPerformerType] = useState(
    test.testedElsewhere && test.performingUserId ? "user" : "lab",
  );
  const [performer, setPerformer] = useState(() =>
    test.testedElsewhere && (test.performingLabId || test.performingUserId)
      ? {
          id: test.performingLabId || test.performingUserId,
          value: test.performedByDisplay,
        }
      : null,
  );
  const [performers, setPerformers] = useState([]);
  const [search, setSearch] = useState("");
  const [date, setDate] = useState(test.performedAt || "");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(false);
  const [alerts, setAlerts] = useState(null);
  const [resultNote, setResultNote] = useState("");
  useEffect(() => {
    if (!external) return undefined;
    let live = true;
    const url =
      performerType === "lab"
        ? `/rest/organization/search?search=${encodeURIComponent(search)}&type=referralLab`
        : "/rest/users";
    if (performerType === "lab" && search.trim().length < 2) return undefined;
    getFromOpenElisServer(url, (data) => {
      if (!live) return;
      setPerformers(
        performerType === "lab"
          ? (data?.organizations || []).map((o) => ({
              id: String(o.id),
              value: o.organizationName,
            }))
          : Array.isArray(data)
            ? data
            : [],
      );
    });
    return () => {
      live = false;
    };
  }, [external, performerType, search]);
  const submit = async (provenance, confirmedAlerts = []) => {
    setSaving(true);
    setError(false);
    try {
      const data = provenance
        ? await service.setTestedElsewhere(caseId, test.analysisId, {
            version: test.version,
            testedElsewhere: external,
            performingLabId:
              external && performerType === "lab" ? performer?.id : null,
            performingUserId:
              external && performerType === "user" ? performer?.id : null,
            performedAt: date,
          })
        : await service.saveResults(caseId, test.analysisId, {
            version: test.version,
            note: resultNote,
            components: rows.map((row) => ({
              componentId: row.testResultComponentId,
              value: row.resultValue || "",
              multiSelectResultValues: row.multiSelectResultValues,
              criticalAcknowledged: confirmedAlerts.some(
                (a) =>
                  a.kind === "CRITICAL" &&
                  (!a.componentId ||
                    a.componentId === row.testResultComponentId),
              ),
              invalidResultConfirmed: confirmedAlerts.some(
                (a) =>
                  a.kind === "INVALID" &&
                  (!a.componentId ||
                    a.componentId === row.testResultComponentId),
              ),
            })),
          });
      if (mounted.current) onSaved(data, !provenance);
    } catch (failure) {
      if (!mounted.current) return;
      const refusal = acknowledgementRefusal(failure.response);
      if (refusal) setAlerts(refusal);
      else setError(true);
    } finally {
      if (mounted.current) setSaving(false);
    }
  };
  return (
    <Stack gap={4}>
      {alerts && (
        <ResultAlertModal
          open
          alerts={alerts.alerts}
          customCriticalMessage={alerts.customCriticalMessage}
          mode="save"
          onCorrect={() => setAlerts(null)}
          onConfirm={() => {
            const confirmed = alerts.alerts;
            setAlerts(null);
            submit(false, confirmed);
          }}
        />
      )}
      <TextArea
        id={`result-note-${test.analysisId}`}
        labelText={t("microbiology.testing.resultNote")}
        value={resultNote}
        maxLength={4000}
        disabled={saving}
        onChange={(event) => setResultNote(event.target.value)}
      />
      {rows.map((row) => (
        <div key={row.testResultComponentId || row.analysisId}>
          <p>{row.testName}</p>
          <PolymorphicResultCell
            row={row}
            editable={!saving}
            onValueChange={(field, value) =>
              setRows((previous) =>
                previous.map((r) =>
                  r.testResultComponentId === row.testResultComponentId
                    ? { ...r, [field]: value }
                    : r,
                ),
              )
            }
          />
          {!valid(row) && (
            <InlineNotification
              kind="error"
              title={t("microbiology.testing.invalidValue")}
              hideCloseButton
            />
          )}
        </div>
      ))}
      <Button
        disabled={
          saving ||
          !online ||
          external !== test.testedElsewhere ||
          (external &&
            (performer?.id !==
              (test.performingLabId || test.performingUserId) ||
              date !== test.performedAt)) ||
          rows.length === 0 ||
          !rows.every(valid) ||
          !rows.some(hasResult)
        }
        onClick={() => submit(false)}
      >
        {t("microbiology.testing.saveResults")}
      </Button>
      <Checkbox
        id={`external-${test.analysisId}`}
        labelText={t("microbiology.testing.testedElsewhere")}
        checked={external}
        disabled={saving}
        onChange={(_, { checked }) => setExternal(checked)}
      />
      {external && (
        <>
          <Select
            id={`performer-type-${test.analysisId}`}
            labelText={t("microbiology.testing.performerType")}
            value={performerType}
            disabled={saving}
            onChange={(e) => {
              setPerformerType(e.target.value);
              setPerformer(null);
              setPerformers([]);
            }}
          >
            <SelectItem
              value="lab"
              text={t("microbiology.testing.laboratory")}
            />
            <SelectItem value="user" text={t("microbiology.testing.person")} />
          </Select>
          <ComboBox
            id={`performer-${test.analysisId}`}
            titleText={t("microbiology.testing.performedBy")}
            helperText={t("microbiology.testing.performerHelp")}
            items={performers}
            selectedItem={performer}
            itemToString={(item) => item?.value || ""}
            onInputChange={setSearch}
            onChange={({ selectedItem }) => setPerformer(selectedItem)}
            disabled={saving}
          />
          <TextInput
            id={`performed-date-${test.analysisId}`}
            type="date"
            labelText={t("microbiology.testing.performedDate")}
            value={date}
            onChange={(e) => setDate(e.target.value)}
            disabled={saving}
          />
        </>
      )}
      <Button
        kind="secondary"
        disabled={saving || !online || (external && (!performer || !date))}
        onClick={() => submit(true)}
      >
        {t("microbiology.testing.saveProvenance")}
      </Button>
      <Button kind="ghost" onClick={onCancel} disabled={saving}>
        {t("button.cancel")}
      </Button>
      {saving && <InlineLoading description={t("common.loading")} />}
      {error && (
        <InlineNotification
          kind="error"
          title={t("microbiology.testing.saveError")}
          subtitle={t("microbiology.testing.preservedDraft")}
          hideCloseButton
        />
      )}
    </Stack>
  );
}

import CaseCultureWorkspace from "./CaseCultureWorkspace";
import CaseIsolateWorkspace from "./CaseIsolateWorkspace";

export default function CaseTestingWorkspace({
  detail,
  readiness,
  service,
  onCaseChanged,
  onScopeChange,
  jump,
  scanSearch = "",
}) {
  const mounted = useRef(true);
  useLayoutEffect(
    () => () => {
      mounted.current = false;
    },
    [],
  );
  const intl = useIntl();
  const labTimestamp = useLabTimestamp();
  const { formatIsoDate } = useSiteDateFormat();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const online = useOnline();
  const [tests, setTests] = useState([]);
  const [timeline, setTimeline] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [cultureId, setCultureId] = useState("");
  const [cultureLabel, setCultureLabel] = useState("");
  const [pickCultureId, setPickCultureId] = useState("");
  const [cultureSource, setCultureSource] = useState(null);
  const scanParams = new URLSearchParams(scanSearch);
  const scanRow = scanParams.get("row") || scanParams.get("astRunId");
  const routed = routedScope(scanSearch);
  const scanTarget = scanRow
    ? `${routed === "CULTURE" ? "culture-row" : routed === "ISOLATES" ? "isolate" : "ast-run"}-${scanRow}`
    : routed === "AST" && scanParams.get("astIsolateId")
      ? `ast-isolate-${scanParams.get("astIsolateId")}`
      : null;
  const [placement, setPlacement] = useState(routed);
  useEffect(() => {
    setPlacement(routed);
    if (routed === "HISTORY") document.getElementById("case-history")?.focus();
    if (["case-info", "order-detail"].includes(scanParams.get("section"))) {
      document.getElementById("case-information")?.focus();
    }
  }, [routed, scanRow, scanSearch]);
  const landingJump = useRef(
    !scanTarget &&
      (scanParams.has("scope") ||
        scanParams.has("grain") ||
        routed !== "INITIAL")
      ? { scope: routed }
      : null,
  );
  const handledJump = useRef(null);
  useEffect(() => {
    const target = jump || landingJump.current;
    if (!target || handledJump.current === target) return;
    if (placement !== target.scope) {
      setPlacement(target.scope);
      return;
    }
    handledJump.current = target;
    const heading = document.querySelector(
      target.scope === "HISTORY"
        ? "#case-history button"
        : `#case-scope-${target.scope} button`,
    );
    heading?.scrollIntoView?.({ block: "center" });
    heading?.focus({ preventScroll: true });
  }, [jump, placement]);
  useEffect(() => {
    if (!scanTarget || placement !== routed) return undefined;
    const scroll = () => {
      const target = document.querySelector(
        `[data-testid="${CSS.escape(scanTarget)}"]`,
      );
      if (!target) return false;
      target.scrollIntoView?.({ block: "center" });
      target.focus({ preventScroll: true });
      return true;
    };
    if (scroll()) return undefined;
    const observer = new MutationObserver(() => {
      if (scroll()) observer.disconnect();
    });
    observer.observe(document.body, { childList: true, subtree: true });
    return () => observer.disconnect();
  }, [scanTarget, routed, placement]);
  const [auxiliaryIsolates, setAuxiliaryIsolates] = useState([]);
  useEffect(() => {
    if (
      !["CRITICAL", "NONCONFORMANCE"].includes(placement) ||
      !service.getIsolates
    )
      return undefined;
    let live = true;
    service
      .getIsolates(detail.id)
      .then((data) => {
        if (live) {
          setAuxiliaryIsolates(
            data.isolates.map((i) => ({ ...i, isolateLabel: i.label })),
          );
          setError((current) => (current === "isolates" ? false : current));
        }
      })
      .catch(() => {
        if (live) setError("isolates");
      });
    return () => {
      live = false;
    };
  }, [detail.id, placement, service]);
  const [editor, setEditor] = useState(null);
  const [selection, setSelection] = useState([]);
  const [adding, setAdding] = useState(false);
  const [note, setNote] = useState("");
  const [sendWithResult, setSendWithResult] = useState(false);
  const [noting, setNoting] = useState(false);
  const severalSpecimens = detail.samples?.length > 1;
  const specimenLabel = (test) =>
    severalSpecimens &&
    detail.samples.find((s) => s.sampleItemId === test.sampleItemId)?.label;
  useEffect(() => {
    let live = true;
    setSelection(
      (detail.samples || []).map((s) => ({
        sampleItemId: s.sampleItemId,
        sampleRejected: s.sampleRejected,
        sampleTypeId: s.sampleTypeId,
        sampleTypeName: severalSpecimens
          ? t("microbiology.testing.specimenWithLabel", {
              type: s.specimenType,
              label: s.label,
            })
          : s.specimenType,
        tests: [],
        panels: [],
      })),
    );
    Promise.all([service.getTests(detail.id), service.getTimeline(detail.id)])
      .then(([data, history]) => {
        if (live) {
          setTests(data);
          setTimeline(history);
          setError((current) => (current === "tests" ? false : current));
        }
      })
      .catch(() => {
        if (live) setError("tests");
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [detail.id, service]);
  // A transfer removes editing rights immediately, including any open editor.
  useEffect(() => {
    if (!detail.canWrite) setEditor(null);
  }, [detail.canWrite]);
  const renderNotes = (targetType, targetId) => (
    <CaseAttachmentNotes
      detail={detail}
      service={service}
      timeline={timeline}
      targetType={targetType}
      targetId={targetId}
      onSaved={(saved) => setTimeline((previous) => [...previous, saved])}
    />
  );
  const refreshTesting = () => {
    onCaseChanged?.();
    Promise.all([service.getTests(detail.id), service.getTimeline(detail.id)])
      .then(([data, history]) => {
        if (!mounted.current) return;
        setTests(data);
        setTimeline(history);
        setError((current) => (current === "tests" ? false : current));
      })
      .catch(() => {
        if (mounted.current) setError("tests");
      });
  };
  const addTests = async () => {
    setAdding(true);
    setError(false);
    try {
      for (const s of (placement === "CULTURE"
        ? [cultureSource].filter(Boolean)
        : selection
      ).filter((s) => s.tests.length || s.panels.length)) {
        const data = await service.addTests(detail.id, {
          placement,
          cultureId: placement === "CULTURE" ? cultureId : undefined,
          sampleItemId: s.sampleItemId,
          testIds: s.tests.map((t) => String(t.id)),
          panelIds: s.panels.map((p) => String(p.id)),
        });
        if (!mounted.current) return;
        setTests(data);
        if (placement === "CULTURE")
          setCultureSource((previous) =>
            previous ? { ...previous, tests: [], panels: [] } : null,
          );
        else
          setSelection((previous) =>
            previous.map((sample) =>
              sample.sampleItemId === s.sampleItemId
                ? { ...sample, tests: [], panels: [] }
                : sample,
            ),
          );
      }
    } catch {
      if (mounted.current) setError(true);
    } finally {
      if (mounted.current) setAdding(false);
    }
  };
  const addGramStain = async (row, gramTest) => {
    setAdding(true);
    setError(false);
    try {
      const before = new Set(tests.map((test) => test.analysisId));
      const data = await service.addTests(detail.id, {
        placement: "CULTURE",
        cultureId: row.id,
        sampleItemId: row.source?.sampleItemId,
        testIds: [String(gramTest.id)],
        panelIds: [],
      });
      if (!mounted.current) return;
      setTests(data);
      const added = data.find(
        (test) => test.cultureId === row.id && !before.has(test.analysisId),
      );
      setEditor(added?.analysisId || null);
    } catch {
      if (mounted.current) setError(true);
    } finally {
      if (mounted.current) setAdding(false);
    }
  };
  const addNote = async () => {
    setNoting(true);
    setError(false);
    try {
      const saved = await service.addNote(detail.id, note, sendWithResult);
      if (!mounted.current) return;
      setTimeline((previous) => [...previous, saved]);
      setNote("");
      setSendWithResult(false);
    } catch {
      if (mounted.current) setError(true);
    } finally {
      if (mounted.current) setNoting(false);
    }
  };
  const validate = async (test) => {
    setError(false);
    try {
      const saved = await service.validateResult(
        detail.id,
        test.analysisId,
        test.version,
      );
      if (!mounted.current) return;
      setTests(saved);
      onCaseChanged?.();
    } catch {
      if (mounted.current) setError(true);
    }
  };
  const renderTests = (targetCultureId) => (
    <TableContainer>
      <Table aria-label={t("microbiology.testing.title")}>
        <TableHead>
          <TableRow>
            {[
              "test",
              ...(severalSpecimens ? ["specimen"] : []),
              "result",
              "flag",
              "performedBy",
              "status",
              "actions",
              "notes",
            ].map((key) => (
              <TableHeader key={key}>
                {t(
                  key === "specimen"
                    ? "microbiology.worklist.column.specimen"
                    : `microbiology.testing.${key}`,
                )}
              </TableHeader>
            ))}
          </TableRow>
        </TableHead>
        <TableBody>
          {tests
            .filter(
              (test) =>
                test.placement === placement &&
                (placement !== "CULTURE" || test.cultureId === targetCultureId),
            )
            .map((test) => (
              <React.Fragment key={test.analysisId}>
                <TableRow>
                  <TableCell>
                    {test.testName}
                    {test.testedElsewhere && (
                      <Tag type="purple">
                        {t("microbiology.testing.external")}
                      </Tag>
                    )}
                  </TableCell>
                  {severalSpecimens && (
                    <TableCell style={{ whiteSpace: "nowrap" }}>
                      {specimenLabel(test)}
                    </TableCell>
                  )}
                  <TableCell>
                    <Stack gap={2}>
                      {test.components.map((row) => (
                        <div key={row.testResultComponentId || row.analysisId}>
                          <span>{row.testName}: </span>
                          <PolymorphicResultCell
                            row={row}
                            editable={false}
                            onValueChange={() => {}}
                          />
                        </div>
                      ))}
                    </Stack>
                  </TableCell>
                  <TableCell>
                    {test.components.map((row) => (
                      <FlagChip
                        key={row.testResultComponentId || row.analysisId}
                        flag={row.resultFlag}
                      />
                    ))}
                  </TableCell>
                  <TableCell>
                    {test.performedByDisplay || t("not.available")}
                    {test.performedAt && (
                      <p>{formatIsoDate(test.performedAt)}</p>
                    )}
                  </TableCell>
                  <TableCell>
                    <Tag>{t(`microbiology.testing.status.${test.status}`)}</Tag>
                  </TableCell>
                  <TableCell>
                    {detail.canWrite && test.canEdit && (
                      <Button
                        kind="ghost"
                        size="sm"
                        onClick={() => setEditor(test.analysisId)}
                      >
                        {t("microbiology.testing.enterEdit")}
                      </Button>
                    )}
                    {detail.canValidate &&
                      (test.canValidate ||
                        (test.selfValidationBlocked &&
                          test.status === "TechnicalAcceptance")) && (
                        <ESignatureButton
                          size="sm"
                          kind="ghost"
                          meaning="VALIDATED_AND_RELEASED"
                          recordType="VALIDATION"
                          recordId={Number(test.analysisId)}
                          context={t("microbiology.testing.validateContext", {
                            test: test.testName,
                          })}
                          disabled={
                            test.selfValidationBlocked ||
                            !test.canValidate ||
                            !online
                          }
                          ariaDescribedBy={
                            test.selfValidationBlocked
                              ? `self-validation-${test.analysisId}`
                              : undefined
                          }
                          onSign={() => validate(test)}
                          label={t("microbiology.testing.validate")}
                        />
                      )}
                    {test.selfValidationBlocked && (
                      <p id={`self-validation-${test.analysisId}`}>
                        {t("microbiology.testing.selfValidationBlocked")}
                      </p>
                    )}
                  </TableCell>
                  <TableCell>
                    {renderNotes("RESULT", test.analysisId)}
                  </TableCell>
                </TableRow>
                {editor === test.analysisId &&
                  detail.canWrite &&
                  test.canEdit && (
                    <TableRow>
                      <TableCell colSpan={severalSpecimens ? 8 : 7}>
                        <ResultEditor
                          test={test}
                          caseId={detail.id}
                          service={service}
                          onCancel={() => setEditor(null)}
                          onSaved={(data, close) => {
                            setTests(data);
                            if (close) setEditor(null);
                            onCaseChanged?.();
                          }}
                        />
                      </TableCell>
                    </TableRow>
                  )}
              </React.Fragment>
            ))}
        </TableBody>
      </Table>
    </TableContainer>
  );
  // i18n-keys: microbiology.testing.status.*
  return (
    <Stack gap={5}>
      <h2>{t("microbiology.testing.title")}</h2>
      {loading && <InlineLoading description={t("common.loading")} />}
      {error && (
        <InlineNotification
          kind="error"
          title={t(
            ["isolates", "tests"].includes(error)
              ? "microbiology.case.loadError"
              : "microbiology.testing.saveError",
          )}
          hideCloseButton
        />
      )}
      <Accordion>
        {[
          ["INITIAL", "microbiology.testing.initial"],
          ["CULTURE", "microbiology.culture.title"],
          ["ISOLATES", "microbiology.case.isolates"],
          ["AST", "microbiology.m6.ast"],
          ["ADDITIONAL", "microbiology.testing.additional"],
          ["INCOMING", "microbiology.incoming.title"],
          ["CRITICAL", "microbiology.critical.title"],
          ...(detail.canWrite
            ? [["NONCONFORMANCE", "microbiology.nce.sectionTitle"]]
            : []),
          ["REPORT", "microbiology.m6.report"],
          ["AMENDMENT", "microbiology.amendment.title"],
        ].map(([scope, label]) => (
          <AccordionItem
            key={scope}
            id={`case-scope-${scope}`}
            title={t(label)}
            open={placement === scope}
            onHeadingClick={({ isOpen }) => {
              if (isOpen) {
                setPlacement(scope);
                onScopeChange?.(scope);
                setEditor(null);
              } else {
                setPlacement("");
              }
            }}
          >
            {placement === scope && (
              <Stack gap={5}>
                {placement === "AMENDMENT" && (
                  <AmendmentHistoryPanel
                    caseId={detail.id}
                    finalReleaseState={detail.finalReleaseState}
                    detail={detail}
                    readiness={readiness}
                    service={service}
                    canAmend={detail.canAmend}
                    onCaseUpdated={refreshTesting}
                  />
                )}
                {placement === "CRITICAL" && (
                  <CriticalCommunicationPanel
                    key={`${detail.id}-${scanParams.get("action")}-${scanParams.get("targetType")}-${scanParams.get("targetId")}`}
                    onEntryComplete={() => onScopeChange?.("CRITICAL")}
                    caseId={detail.id}
                    sampleItemId={detail.sampleItemId}
                    specimens={(detail.samples || []).map((s) => ({
                      id: s.sampleItemId,
                      label: s.label,
                    }))}
                    isolates={auxiliaryIsolates}
                    projectedResults={tests.flatMap((test) =>
                      test.components
                        .filter((component) => component.resultId)
                        .map((component) => ({
                          id: component.resultId,
                          label: specimenLabel(test)
                            ? t("microbiology.testing.specimenWithLabel", {
                                type: component.testName,
                                label: specimenLabel(test),
                              })
                            : component.testName,
                        })),
                    )}
                    entryTargetType={
                      scanParams.get("action") === "log-critical"
                        ? scanParams.get("targetType")
                        : ""
                    }
                    entryTargetId={
                      scanParams.get("action") === "log-critical"
                        ? scanParams.get("targetId")
                        : ""
                    }
                    service={service}
                    isReadOnly={!detail.canLogCritical}
                    onCaseUpdated={onCaseChanged}
                  />
                )}
                {placement === "NONCONFORMANCE" && detail.canWrite && (
                  <CaseNonconformancePanel
                    key={scanParams.get("action")}
                    mode={
                      scanParams.get("action") === "mark-lost"
                        ? "mark-lost"
                        : "report-nce"
                    }
                    isolates={auxiliaryIsolates}
                    caseId={detail.id}
                    service={service}
                    onComplete={() => {
                      refreshTesting();
                      onCaseChanged?.();
                      onScopeChange?.("HISTORY");
                      setPlacement("HISTORY");
                    }}
                    onCancel={() => {
                      onScopeChange?.("HISTORY");
                      setPlacement("HISTORY");
                    }}
                  />
                )}
                {placement === "INCOMING" && (
                  <CaseIncomingWorkspace
                    detail={detail}
                    service={service}
                    onChanged={refreshTesting}
                  />
                )}
                {placement === "AST" && (
                  <CaseAstWorkspace
                    entryAction={scanParams.get("action")}
                    selectedRunId={scanRow}
                    onEntryActionConsumed={() =>
                      onScopeChange?.("AST", {
                        ...(scanRow ? { row: scanRow } : {}),
                        ...(scanParams.get("astView")
                          ? { astView: scanParams.get("astView") }
                          : {}),
                      })
                    }
                    readOnly={scanParams.get("astView") === "reviewed"}
                    renderNotes={renderNotes}
                    detail={detail}
                    service={service}
                    onChanged={refreshTesting}
                  />
                )}
                {placement === "REPORT" && (
                  <CaseReportWorkspace
                    detail={detail}
                    service={service}
                    onChanged={refreshTesting}
                  />
                )}
                {placement === "CULTURE" && (
                  <CaseCultureWorkspace
                    entryAction={scanParams.get("action")}
                    onEntryActionConsumed={() => onScopeChange?.("CULTURE")}
                    onChanged={refreshTesting}
                    renderNotes={renderNotes}
                    detail={detail}
                    service={service}
                    selectedId={(routed === "CULTURE" && scanRow) || cultureId}
                    renderTests={renderTests}
                    onPickIsolate={(row) => {
                      setPickCultureId(row.id);
                      setPlacement("ISOLATES");
                      onScopeChange?.("ISOLATES");
                    }}
                    onSelect={(row) => {
                      setCultureId(row.id);
                      setCultureLabel(row.containerIdentifier);
                      setCultureSource({
                        ...row.source,
                        sampleTypeName: row.source?.specimenType,
                        tests: [],
                        panels: [],
                      });
                      setEditor(null);
                    }}
                    onChooseTests={(row, gramTest) => {
                      setCultureId(row.id);
                      setCultureLabel(row.containerIdentifier);
                      if (gramTest) {
                        addGramStain(row, gramTest);
                        return;
                      }
                      setEditor(null);
                      setCultureSource({
                        ...row.source,
                        sampleTypeName: row.source?.specimenType,
                        tests: [],
                        panels: [],
                      });
                      document
                        .getElementById("culture-test-chooser")
                        ?.scrollIntoView?.({ block: "center" });
                    }}
                  />
                )}
                {placement === "ISOLATES" && (
                  <CaseIsolateWorkspace
                    renderNotes={renderNotes}
                    onLogCritical={(isolate) =>
                      onScopeChange?.("CRITICAL", {
                        action: "log-critical",
                        targetType: "ISOLATE",
                        targetId: isolate.id,
                      })
                    }
                    key={detail.id}
                    detail={detail}
                    service={service}
                    initialCultureId={pickCultureId}
                    onClosePick={() => setPickCultureId("")}
                    onChanged={refreshTesting}
                  />
                )}
                {["INITIAL", "ADDITIONAL"].includes(placement) &&
                  renderTests(null)}
                {["INITIAL", "ADDITIONAL", "CULTURE"].includes(placement) &&
                  !loading &&
                  !tests.some((test) => test.placement === placement) && (
                    <p>{t("microbiology.testing.noTests")}</p>
                  )}
                {detail.canWrite &&
                  ["INITIAL", "ADDITIONAL", "CULTURE"].includes(placement) &&
                  selection.length > 0 &&
                  (placement !== "CULTURE" || cultureId) && (
                    <>
                      <section id="culture-test-chooser">
                        <CollectTestPickerSection
                          samples={
                            placement === "CULTURE"
                              ? [cultureSource].filter(Boolean)
                              : selection
                          }
                          setSamples={
                            placement === "CULTURE"
                              ? (update) => {
                                  const current = [cultureSource].filter(
                                    Boolean,
                                  );
                                  const next =
                                    typeof update === "function"
                                      ? update(current)
                                      : update;
                                  setCultureSource(next[0] || null);
                                }
                              : setSelection
                          }
                          isReadOnly={adding}
                          titleId={
                            placement === "CULTURE"
                              ? "microbiology.testing.addTestsToCulture"
                              : "microbiology.testing.addTests"
                          }
                          titleValues={{ culture: cultureLabel }}
                          helperId="microbiology.testing.chooserHelp"
                          cataloguePath={`/rest/microbiology/cases/${detail.id}/analyses/catalog`}
                          excludedTestIdsBySample={tests
                            .filter(
                              (test) =>
                                (test.cultureId || "") ===
                                (placement === "CULTURE" ? cultureId : ""),
                            )
                            .reduce(
                              (bySample, test) => {
                                (bySample[test.sampleItemId] ||= []).push(
                                  String(test.testId),
                                );
                                return bySample;
                              },
                              placement === "CULTURE"
                                ? {}
                                : Object.fromEntries(
                                    (detail.samples || []).map((s) => [
                                      s.sampleItemId,
                                      [...(s.cultureOrderTestIds || [])],
                                    ]),
                                  ),
                            )}
                        />
                        <Button
                          onClick={addTests}
                          disabled={
                            adding ||
                            !online ||
                            !(
                              placement === "CULTURE"
                                ? [cultureSource].filter(Boolean)
                                : selection
                            ).some((s) => s.tests.length || s.panels.length)
                          }
                        >
                          {t("microbiology.testing.addSelected")}
                        </Button>
                      </section>
                    </>
                  )}
              </Stack>
            )}
          </AccordionItem>
        ))}
      </Accordion>
      <section
        id="case-history"
        tabIndex={-1}
        aria-label={t("microbiology.case.timeline")}
      >
        <CaseHistory
          activities={timeline}
          purposes={detail.purposes}
          open={placement === "HISTORY"}
        />
      </section>
      <Tile>
        <Stack gap={4}>
          <h2>{t("microbiology.testing.notes")}</h2>
          <TableContainer>
            <Table aria-label={t("microbiology.testing.notes")}>
              <TableHead>
                <TableRow>
                  {["date", "author", "noteType", "note"].map((key) => (
                    <TableHeader key={key}>
                      {t(`microbiology.testing.${key}`)}
                    </TableHeader>
                  ))}
                </TableRow>
              </TableHead>
              <TableBody>
                {timeline
                  .filter(
                    (item) =>
                      item.activityType === "MANUAL_NOTE" && !item.targetType,
                  )
                  .sort(
                    (a, b) => new Date(a.occurredAt) - new Date(b.occurredAt),
                  )
                  .map((item) => (
                    <TableRow key={item.id}>
                      <TableCell>{labTimestamp(item.occurredAt)}</TableCell>
                      <TableCell>{item.performedByDisplay}</TableCell>
                      <TableCell>
                        {t(
                          item.structuredData === "SEND_RESULT"
                            ? "microbiology.m6.sendWithResult"
                            : "microbiology.testing.internalNote",
                        )}
                      </TableCell>
                      <TableCell>
                        {item.note}
                        {item.structuredData === "SEND_RESULT" && (
                          <Tag type="blue">
                            {t("microbiology.m6.sendWithResult")}
                          </Tag>
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
              </TableBody>
            </Table>
          </TableContainer>
          {detail.canWrite && (
            <>
              <MacroTextArea
                id="case-note-text"
                context="MICROBIOLOGY_CASE_NOTE"
                labelText={t("microbiology.testing.newNote")}
                value={note}
                maxLength={4000}
                disabled={noting}
                onChange={(e) => setNote(e.target.value)}
              />
              <Checkbox
                id="case-note-send"
                labelText={t("microbiology.m6.sendWithResult")}
                checked={sendWithResult}
                onChange={(_, { checked }) => setSendWithResult(checked)}
              />
              <Button
                disabled={noting || !note.trim() || !online}
                onClick={addNote}
              >
                {t("microbiology.testing.saveNote")}
              </Button>
            </>
          )}
        </Stack>
      </Tile>
    </Stack>
  );
}
