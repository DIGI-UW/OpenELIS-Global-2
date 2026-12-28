import React, {
  useContext,
  useEffect,
  useReducer,
  useRef,
  useState,
} from "react";
import {
  Accordion,
  AccordionItem,
  Button,
  InlineNotification,
  Link as CarbonLink,
  Modal,
  OverflowMenu,
  OverflowMenuItem,
  Pagination,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextArea,
  TextInput,
} from "@carbon/react";
import {
  CheckmarkFilled,
  ChevronDown,
  ChevronUp,
  Copy,
  Reset,
  WarningAltFilled,
} from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import { Link as RouterLink, useHistory, useLocation } from "react-router-dom";
import { NotificationKinds } from "../common/CustomNotification";
import { postToOpenElisServerFullResponse } from "../utils/Utils";
import {
  hasServerPages,
  serverPageArrowsProps,
  serverPaginationProps,
} from "../utils/serverPaging";
import ServerPageArrows from "../common/ServerPageArrows";
import { NotificationContext } from "../layout/Layout";
import { ConfigurationContext } from "../layout/Layout";
import { convertAlphaNumLabNumForDisplay } from "../utils/Utils";
import ResultAlertModal, {
  acknowledgementRefusal,
} from "../resultPage/ResultAlertModal";
import PlacementNotice, {
  AnalysisChooser,
  PlacementStateTag,
} from "./PlacementNotice";
import InstrumentReported from "./InstrumentReported";
import ResultParts, {
  decisionKey,
  groupTestParts,
  reviewPriority,
} from "./ResultParts";
import DeliveryBundleModal from "./DeliveryBundleModal";
import RedirectControl from "./RedirectControl";
import { analyzerResultsPath } from "./analyzerResultsRoutes.jsx";
import "./AnalyserResults.css";

// Held for a decision the reviewer can make on the page, not for a mapping fix.
const REVIEWABLE_HOLDS = ["awaiting_specimen", "awaiting_placement"];

// The reasons a result can be held for; any other reason shows its code.
const HOLD_REASONS = [
  "arrived_under_other_revision",
  "assay_not_enabled",
  "conflicting_answer_mapping",
  "invalid_result_mapping",
  "qc_lot_missing",
  "qc_target_missing",
  "qc_value_unsupported",
  "reading_changed",
  "result_mapping_not_ready",
  "run_failed",
  "run_qc_failed",
  "run_qc_missing",
  "test_mapping_not_ready",
  "type_reading_changed",
  "unknown_analyzer_result_value",
  "unknown_analyzer_test",
];

// What a reviewer does next for a selected result the server kept in review.
const LEFT_IN_REVIEW_GUIDANCE = {
  awaiting_placement: "analyzer.results.save.leftInReview.placement",
  awaiting_specimen: "analyzer.results.save.leftInReview.specimen",
  unknown_analyzer_result_value:
    "analyzer.results.save.leftInReview.unknownValue",
};

const readJson = async (response) => {
  try {
    return await response.json();
  } catch {
    return null;
  }
};

const DECISION_FIELDS = {
  accept: "isAccepted",
  retest: "isRejected",
  ignore: "isDeleted",
};

/**
 * The edits a reread restores after a save. A read-only copy carries its
 * test's decision only while it is a copy; the save can release it as a
 * reading of its own (OGC-1667), which then loads undecided, as the server
 * sent it.
 */
export const editsToRestoreAfterSave = (edits, savedRows) => {
  const copies = new Set(
    savedRows.filter((row) => row.readOnly).map((row) => String(row.id)),
  );
  return Object.fromEntries(
    Object.entries(edits)
      .map(([id, fields]) => {
        const kept = { ...fields };
        if (copies.has(id)) {
          Object.values(DECISION_FIELDS).forEach((field) => delete kept[field]);
        }
        return [id, kept];
      })
      .filter(([, fields]) => Object.keys(fields).length > 0),
  );
};

const DECISION_LABELS = {
  accept: "analyzer.results.decision.accept",
  retest: "analyzer.results.decision.retest",
  ignore: "analyzer.results.decision.ignore",
};

// HL7 and ASTM flag a result within its reference range as N; only another
// flag needs the reviewer's eye.
const NORMAL_FLAGS = ["N", ""];

const instrumentCode = (row) =>
  [row.rawTestCode || row.testName, row.rawSubIdentity]
    .filter(Boolean)
    .join(" ");

export const buildHeldResultResolutionUrl = (row, analyzerId) => {
  const mappingIssues = [
    "assay_not_enabled",
    "unknown_analyzer_test",
    "test_mapping_not_ready",
    "unknown_analyzer_result_value",
    "result_mapping_not_ready",
    "invalid_result_mapping",
    "conflicting_answer_mapping",
    "reading_changed",
    "type_reading_changed",
    "arrived_under_other_revision",
  ];
  if (
    !mappingIssues.includes(row.importIssueReason) ||
    !row.sourceProfileId ||
    !row.sourceProfileRevision ||
    !row.rawTestCode ||
    !analyzerId
  ) {
    return null;
  }

  const query = new URLSearchParams({
    returnTo: analyzerResultsPath(analyzerId),
    focusTest: row.rawTestCode,
  });
  if (row.rawSubIdentity) {
    query.set("focusSubIdentity", row.rawSubIdentity);
  }
  if (row.rawResultValue) {
    query.set("focusValue", row.rawResultValue);
  }
  return `/analyzers/${encodeURIComponent(analyzerId)}/mapping?${query.toString()}`;
};

/**
 * The decisions a save acts on for a row. A result held for its specimen is
 * processed only once accepted, and one held for its placement once accepted
 * or sent for retest; neither is ever deleted by a save.
 */
export const decisionsFor = (row) =>
  row.importIssueReason === "awaiting_specimen"
    ? ["accept"]
    : row.importIssueReason === "awaiting_placement"
      ? ["accept", "retest"]
      : ["accept", "retest", "ignore"];

/** The decision a row carries: accept, retest, ignore or none. */
export const decisionOf = (row) =>
  Object.keys(DECISION_FIELDS).find((decision) =>
    Boolean(row[DECISION_FIELDS[decision]]),
  ) || "";

/** Held for a fix made elsewhere: the reviewer cannot decide it on this page. */
const heldElsewhere = (row) =>
  Boolean(row.importIssueReason) &&
  !REVIEWABLE_HOLDS.includes(row.importIssueReason);

/** A part's value as the lab reads it. */
const partValue = (part) =>
  part.dictionaryResultList?.find((option) => option.id == part.result)
    ?.displayValue ?? part.result;

/** What the patient check found for a row, as one comparable value. */
const patientCheck = (row) => {
  const patient = row.placement?.patient;
  return JSON.stringify([
    patient?.status,
    patient?.instrumentId,
    patient?.instrumentName,
    patient?.orderName,
  ]);
};

/** A mismatch the sample's header does not state, because its rows disagree. */
const patientMismatchOnRow = (row, group) =>
  !group.uniformPatient && row.placement?.patient?.status === "MISMATCH";

/** Where a row's result goes, as one comparable value: its state and tube. */
const placementStated = (row) =>
  JSON.stringify([
    row.placement?.state,
    row.placement?.proposedSampleItemId ?? null,
  ]);

/**
 * The rows of a page, one group per sample in the order the page lists them.
 * Each group splits into the rows the reviewer decides here and the rows held
 * for a fix made elsewhere, names the row that speaks for the sample (the one
 * the reviewer can act on first), the placement state its reviewable rows
 * share, when they share both the state and the tube it names, and whether
 * they agree on the patient check.
 */
export const groupBySample = (rows) => {
  const groups = new Map();
  rows.forEach((row) => {
    const key = String(row.sampleGroupingNumber ?? row.accessionNumber);
    if (!groups.has(key)) {
      groups.set(key, { key, rows: [] });
    }
    groups.get(key).rows.push(row);
  });
  return Array.from(groups.values()).map((group) => {
    const reviewRows = group.rows.filter((row) => !heldElsewhere(row));
    const heldRows = group.rows.filter(heldElsewhere);
    const representative = group.rows.reduce((best, row) =>
      reviewPriority(row) > reviewPriority(best) ? row : best,
    );
    const uniformState =
      reviewRows.length > 0 &&
      reviewRows[0].placement?.state &&
      new Set(reviewRows.map(placementStated)).size === 1
        ? reviewRows[0].placement.state
        : null;
    const uniformPatient = new Set(reviewRows.map(patientCheck)).size <= 1;
    return {
      ...group,
      reviewRows,
      heldRows,
      representative,
      uniformState,
      uniformPatient,
    };
  });
};

// "Accept all" on a sample takes only one whose every result has exactly one
// analysis waiting for it and a patient that matches the order or was not
// reported; anything else is decided result by result, with its placement
// in view.
export const sampleIsMatched = (group) =>
  group.reviewRows.length > 0 &&
  group.reviewRows.every(
    (result) =>
      result.placement?.state === "RESOLVED" &&
      ["NOT_REPORTED", "MATCH"].includes(
        result.placement?.patient?.status ?? "NOT_REPORTED",
      ),
  );

const AnalyserResults = (props) => {
  const componentMounted = useRef(false);
  const draftEdits = useRef({});
  const generation = useRef({ results: undefined, count: 0 });
  const removalLauncher = useRef(null);
  const history = useHistory();
  const location = useLocation();

  const { setNotificationVisible, addNotification } =
    useContext(NotificationContext);
  const { configurationProperties } = useContext(ConfigurationContext);

  const intl = useIntl();

  const [isSubmitting, setIsSubmitting] = useState(false);
  // OGC-1417: retyped values the server will not accept until the reviewer
  // acknowledges them as critical, or confirms them outside the valid range
  const [resultAlert, setResultAlert] = useState(null);
  const [bundleReceiptId, setBundleReceiptId] = useState(null);
  const [dismissingRunIds, setDismissingRunIds] = useState([]);
  const [removalCandidate, setRemovalCandidate] = useState(null);
  const [editingIds, setEditingIds] = useState(() => new Set());
  // The instrument's value of each result the reviewer opened for editing.
  const [instrumentValues, setInstrumentValues] = useState(() => ({
    ...props.restoredInstrumentValues,
  }));
  const [openDetailIds, setOpenDetailIds] = useState(() => new Set());
  const [selectedSampleKey, setSelectedSampleKey] = useState(null);
  // The sample whose "Accept all" waits for the reviewer to confirm it.
  const [confirmAcceptKey, setConfirmAcceptKey] = useState(null);
  // The rows are the server's objects, edited in place so one save posts them
  // all; an edit asks for a render so the controls show the row's new state.
  const [, rowsEdited] = useReducer((n) => n + 1, 0);

  useEffect(() => {
    componentMounted.current = true;
    return () => {
      componentMounted.current = false;
    };
  }, []);

  // Edits restored after a mapping visit stay unsaved drafts, so the next
  // visit carries them again.
  useEffect(() => {
    draftEdits.current = Object.fromEntries(
      Object.entries(props.restoredEdits ?? {}).map(([id, fields]) => [
        id,
        { ...fields },
      ]),
    );
  }, [props.results, props.restoredEdits]);
  // A restored retyped value stays open for editing, beside the instrument's
  // value it replaced, so reverting still puts that value back.
  const [restoredSeen, setRestoredSeen] = useState(props.restoredEdits);
  if (restoredSeen !== props.restoredEdits) {
    setRestoredSeen(props.restoredEdits);
    setEditingIds(
      new Set(
        Object.entries(props.restoredEdits ?? {})
          .filter(([, fields]) => "result" in fields)
          .map(([id]) => String(id)),
      ),
    );
    setInstrumentValues({ ...props.restoredInstrumentValues });
  }

  const rememberEdit = (rowId, field, value) => {
    const id = String(rowId);
    draftEdits.current[id] = { ...draftEdits.current[id], [field]: value };
  };

  const openMappingWithDraft = (event, resolutionUrl) => {
    if (
      event.button !== 0 ||
      event.metaKey ||
      event.ctrlKey ||
      event.shiftKey ||
      event.altKey
    ) {
      return;
    }
    event.preventDefault();
    const edits = Object.fromEntries(
      Object.entries(draftEdits.current).map(([id, fields]) => [
        id,
        { ...fields },
      ]),
    );
    const worklistDraft = {
      analyzerId: String(props.analyzerId),
      page: Number(props.results?.paging?.currentPage) || 1,
      edits,
    };
    history.replace({
      pathname: location.pathname,
      search: location.search,
      state: { ...location.state, worklistDraft },
    });
    history.push(resolutionUrl, { worklistDraft });
  };

  // A reread keeps the row ids, so the worklist is rebuilt from the reread
  // rows instead of keeping what was typed into the rows before it.
  if (generation.current.results !== props.results) {
    generation.current = {
      results: props.results,
      count: generation.current.count + 1,
    };
  }
  const resultsGeneration = generation.current.count;
  const allResults = props.results?.resultList ?? [];
  // Samples received during setup are evidence for the mapping, never results
  // to review.
  const setupResults = allResults.filter(
    (row) => row.importIssueReason === "setup_capture",
  );
  const routineResults = allResults.filter(
    (row) => row.importIssueReason !== "setup_capture",
  );
  const patientResults = routineResults.filter((r) => !r.isControl);
  // Accept, retest and ignore are decided per test: its first row carries the
  // decision, and the rows on its components show beneath its main result.
  const { decisionHeadIds, partsByHeadId, partIds } =
    groupTestParts(patientResults);
  const tableRows = patientResults.filter((row) => !partIds.has(row.id));
  const sampleGroups = groupBySample(tableRows);
  const decisionRows = tableRows.filter(
    (row) => !heldElsewhere(row) && decisionHeadIds.has(row.id),
  );
  // A later reading whose value, or that of one of its parts, is a new one.
  const hasDifferentReading = (row) =>
    [row, ...(partsByHeadId.get(row.id) || [])].some(
      (part) => part.differentReading,
    );
  const decidable = (group) =>
    group.reviewRows.filter((row) => decisionHeadIds.has(row.id));
  const decidedIn = (group) =>
    decidable(group).filter((row) => decisionOf(row)).length;
  // The sample in view: the one chosen, else the first with results to decide.
  const activeGroup =
    sampleGroups.find((group) => group.key === selectedSampleKey) ||
    sampleGroups.find((group) => decidedIn(group) < decidable(group).length) ||
    sampleGroups[0] ||
    null;
  // Once a sample is in view it stays there, deciding its last result included;
  // only its disappearance from the page moves the view on.
  const activeKey = activeGroup?.key ?? null;
  if (activeKey !== null && activeKey !== selectedSampleKey) {
    setSelectedSampleKey(activeKey);
  }
  const arrows = serverPageArrowsProps({
    paging: props.results?.paging,
    onPageRequest: (pageNumber) => props.loadPage?.(pageNumber),
  });
  const heldPatientResults = patientResults.filter(
    (result) => result.importIssueReason,
  );
  const needsPlacementDecision = heldPatientResults.some((result) =>
    REVIEWABLE_HOLDS.includes(result.importIssueReason),
  );
  const qcResults = routineResults.filter((r) => r.isControl);
  const hasQcFailures = qcResults.some(
    (r) =>
      r.result && (/failed/i.test(r.result) || /\binvalid\b/i.test(r.result)),
  );
  const formatLabNum = (accessionNumber) =>
    configurationProperties?.AccessionFormat === "ALPHANUM"
      ? convertAlphaNumLabNumForDisplay(accessionNumber)
      : accessionNumber;

  const handleSave = () => {
    if (isSubmitting) {
      return;
    }
    setIsSubmitting(true);
    postToOpenElisServerFullResponse(
      "/rest/AnalyzerResults",
      JSON.stringify(props.results),
      handleResponse,
    );
  };
  const describeLeftInReview = (rows) => {
    const described = new Map();
    rows.forEach((row) => {
      const name = [formatLabNum(row.accessionNumber), row.testName]
        .filter(Boolean)
        .join(" ");
      if (described.has(name)) return;
      const guidance = LEFT_IN_REVIEW_GUIDANCE[row.reason];
      described.set(
        name,
        guidance ? intl.formatMessage({ id: guidance }, { row: name }) : name,
      );
    });
    return [...described.values()].join("; ");
  };

  const handleResponse = async (response) => {
    let message = intl.formatMessage({ id: "validation.save.error" });
    let kind = NotificationKinds.error;
    let timeout;
    setIsSubmitting(false);
    if (response.status == 422) {
      const body = await response.json().catch(() => null);
      const refusal = acknowledgementRefusal(
        body ? { ...body, status: 422 } : null,
      );
      if (refusal) {
        setResultAlert(refusal);
        return;
      }
    }
    if (response.status == 200) {
      const leftInReview = (await readJson(response))?.leftInReview ?? [];
      if (leftInReview.length > 0) {
        message = intl.formatMessage(
          { id: "analyzer.results.save.leftInReview" },
          { rows: describeLeftInReview(leftInReview) },
        );
        kind = NotificationKinds.warning;
        timeout = 0;
      } else {
        message = intl.formatMessage({ id: "validation.save.success" });
        kind = NotificationKinds.success;
      }
      props.refreshResults?.(
        Number(props.results?.paging?.currentPage) || 1,
        editsToRestoreAfterSave(
          draftEdits.current,
          props.results?.resultList ?? [],
        ),
      );
    } else {
      const detail = await response.text().catch(() => "");
      if (detail) {
        message = message + ": " + detail.substring(0, 200);
      }
    }
    addNotification({
      kind: kind,
      title: intl.formatMessage({ id: "notification.title" }),
      message: message,
      timeout,
    });
    setNotificationVisible(true);
  };

  const confirmResultAlert = () => {
    const pending = resultAlert;
    setResultAlert(null);
    if (!pending) {
      return;
    }
    const rows = props.results?.resultList || [];
    pending.alerts.forEach((alert) => {
      const row = rows.find(
        (candidate) => String(candidate.id) === String(alert.rowId),
      );
      if (!row) {
        return;
      }
      if (alert.kind === "CRITICAL") {
        row.criticalAcknowledged = true;
      } else {
        row.invalidResultConfirmed = true;
      }
    });
    handleSave();
  };

  const findRow = (rowId) =>
    (props.results?.resultList || []).find(
      (candidate) => String(candidate.id) === String(rowId),
    );

  const handleFieldChange = (rowId, field, value) => {
    const row = findRow(rowId);
    if (!row) return;
    row[field] = value;
    rememberEdit(rowId, field, value);
    if (field === "result") {
      row.criticalAcknowledged = false;
      row.invalidResultConfirmed = false;
    }
    rowsEdited();
  };

  const startEditing = (row) => {
    const id = String(row.id);
    setInstrumentValues((values) =>
      id in values ? values : { ...values, [id]: row.result },
    );
    setEditingIds((ids) => new Set([...ids, id]));
  };

  // Puts the instrument's value back and closes the field.
  const revertEdit = (row) => {
    const id = String(row.id);
    if (id in instrumentValues) {
      row.result = instrumentValues[id];
      setInstrumentValues(({ [id]: _, ...rest }) => rest);
    }
    if (draftEdits.current[id]) {
      delete draftEdits.current[id].result;
    }
    row.criticalAcknowledged = false;
    row.invalidResultConfirmed = false;
    setEditingIds((ids) => {
      const next = new Set(ids);
      next.delete(id);
      return next;
    });
    rowsEdited();
  };

  const toggleDetails = (rowId) =>
    setOpenDetailIds((ids) => {
      const next = new Set(ids);
      const id = String(rowId);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });

  // A test is decided on its head row; its parts and duplicates carry the same
  // decision, so a tick they loaded with cannot outvote it on save. One
  // decision replaces another: a result is accepted, retested or ignored.
  const setDecision = (rowId, decision) => {
    const row = findRow(rowId);
    if (!row) return;
    const rows = props.results.resultList || [];
    rows
      .filter((other) => decisionKey(other) === decisionKey(row))
      .filter((other) => !decision || decisionsFor(other).includes(decision))
      .forEach((other) => {
        Object.entries(DECISION_FIELDS).forEach(([name, field]) => {
          const value = name === decision;
          if (Boolean(other[field]) !== value) {
            other[field] = value;
            rememberEdit(other.id, field, value);
          }
        });
      });
    rowsEdited();
  };

  const decideSample = (group, decision) =>
    decidable(group).forEach((row) => setDecision(row.id, decision));

  // A reviewer's decision on a held row: a failed run is recorded on the order's
  // waiting test, which stays open for the repeat; any held row can also be
  // removed from review, which the audit trail records.
  const decideHeldResult = (row, action, successKey, errorKey) => {
    setDismissingRunIds((ids) => [...ids, row.id]);
    postToOpenElisServerFullResponse(
      `/rest/analyzer/results/${encodeURIComponent(row.id)}/${action}`,
      JSON.stringify({}),
      // The response is undefined when the request never reached the server.
      async (response) => {
        setDismissingRunIds((ids) => ids.filter((id) => id !== row.id));
        const succeeded = response?.status == 200 || response?.status == 204;
        let message = intl.formatMessage({
          id: succeeded ? successKey : errorKey,
        });
        if (!succeeded) {
          const body = await response?.json?.().catch(() => null);
          if (body?.error) {
            message = message + ": " + body.error;
          }
        }
        addNotification({
          kind: succeeded ? NotificationKinds.success : NotificationKinds.error,
          title: intl.formatMessage({ id: "notification.title" }),
          message,
        });
        setNotificationVisible(true);
        if (succeeded) {
          props.refreshResults?.(
            Number(props.results?.paging?.currentPage) || 1,
            { ...draftEdits.current },
          );
        }
      },
    );
  };

  const dismissFailedRun = (row) =>
    decideHeldResult(
      row,
      "failed-run",
      "analyzer.results.failedRun.dismissed",
      "analyzer.results.failedRun.error",
    );

  const confirmHeldRemoval = () => {
    if (!removalCandidate) return;
    const row = removalCandidate;
    setRemovalCandidate(null);
    decideHeldResult(
      row,
      "dismiss",
      "analyzer.results.held.removed",
      "analyzer.results.held.removeError",
    );
  };

  /** Removing a held result from review asks first; it cannot be undone. */
  const renderRemoveFromReview = (row) => (
    <Button
      kind="ghost"
      size="sm"
      disabled={dismissingRunIds.includes(row.id)}
      onClick={(event) => {
        removalLauncher.current = event.currentTarget;
        setRemovalCandidate(row);
      }}
    >
      <FormattedMessage id="analyzer.results.held.remove" />
    </Button>
  );

  const heldReasonLabel = (reason) =>
    HOLD_REASONS.includes(reason)
      ? intl.formatMessage({ id: `analyzer.results.reason.${reason}` })
      : intl.formatMessage({ id: "analyzer.results.reason.other" }, { reason });

  /** What a held row says about itself beyond its reason. */
  const renderHeldExplanation = (row) => (
    <>
      {row.instrumentNote && (
        <div data-testid={`instrument-note-${row.id}`}>
          <FormattedMessage
            id="analyzer.results.held.instrumentNote"
            values={{ note: row.instrumentNote }}
          />
        </div>
      )}
      {row.importIssueReason === "assay_not_enabled" && (
        <div>
          <FormattedMessage id="analyzer.results.held.assayNotEnabled" />
        </div>
      )}
      {row.importIssueReason === "conflicting_answer_mapping" && (
        <div>
          <FormattedMessage id="analyzer.results.held.conflictingAnswerMapping" />
        </div>
      )}
      {row.importIssueReason === "qc_lot_missing" && (
        <div>
          <FormattedMessage id="analyzer.results.held.qcLotMissing" />
        </div>
      )}
      {(row.importIssueReason === "run_qc_failed" ||
        row.importIssueReason === "run_qc_missing") && (
        <div>
          <FormattedMessage
            id={
              row.importIssueReason === "run_qc_missing"
                ? "analyzer.results.held.qcMissing"
                : "analyzer.results.held.qcFailed"
            }
          />
        </div>
      )}
      {row.importIssueReason === "qc_value_unsupported" && (
        <div>
          <FormattedMessage id="analyzer.results.held.qcValueUnsupported" />
        </div>
      )}
      {row.importIssueReason === "qc_target_missing" && (
        <div>
          <FormattedMessage id="analyzer.results.held.qcTargetMissing" />
        </div>
      )}
    </>
  );

  /** What fixes a held row's reason, if the reviewer can fix it. */
  const renderHeldFix = (row) => {
    const resolutionUrl = buildHeldResultResolutionUrl(row, props.analyzerId);
    const mappingLink = resolutionUrl && (
      <CarbonLink
        as={RouterLink}
        to={resolutionUrl}
        onClick={(event) => openMappingWithDraft(event, resolutionUrl)}
      >
        <FormattedMessage id="analyzer.results.held.reviewMapping" />
      </CarbonLink>
    );
    if (row.importIssueReason === "assay_not_enabled" && props.analyzerId) {
      return (
        <>
          <CarbonLink
            as={RouterLink}
            to={`/analyzers?setup=assays&analyzerId=${encodeURIComponent(props.analyzerId)}`}
          >
            <FormattedMessage id="analyzer.results.held.enableAssay" />
          </CarbonLink>
          {mappingLink}
        </>
      );
    }
    if (mappingLink) {
      return mappingLink;
    }
    if (row.importIssueReason === "run_failed" && !row.isControl) {
      return (
        <Button
          kind="tertiary"
          size="sm"
          disabled={dismissingRunIds.includes(row.id)}
          onClick={() => dismissFailedRun(row)}
        >
          <FormattedMessage id="analyzer.results.failedRun.dismiss" />
        </Button>
      );
    }
    if (row.importIssueReason === "qc_lot_missing") {
      return (
        <>
          <CarbonLink as={RouterLink} to="/qa/qc/control-lots">
            <FormattedMessage id="analyzer.results.held.setQcLot" />
          </CarbonLink>
          {props.analyzerId && (
            <CarbonLink
              as={RouterLink}
              to={`/analyzers/${encodeURIComponent(props.analyzerId)}/mapping`}
            >
              <FormattedMessage id="analyzer.results.held.retryQcMapping" />
            </CarbonLink>
          )}
        </>
      );
    }
    if (
      (row.importIssueReason === "run_qc_failed" ||
        row.importIssueReason === "run_qc_missing") &&
      row.heldRunId
    ) {
      return (
        <CarbonLink as={RouterLink} to={`/Results?run=${row.heldRunId}`}>
          <FormattedMessage id="analyzer.results.held.openRun" />
        </CarbonLink>
      );
    }
    if (row.importIssueReason === "qc_target_missing" && row.testId) {
      return (
        <CarbonLink
          as={RouterLink}
          to={`/MasterListsPage/TestCatalogEditor/${encodeURIComponent(row.testId)}/qc-targets`}
        >
          <FormattedMessage id="analyzer.results.held.setQcTarget" />
        </CarbonLink>
      );
    }
    return null;
  };

  /** What the reviewer can do about a held row: fix its reason, or remove it from review. */
  // A result opens the bundle it arrived in, unless the sample's header
  // already opens that same bundle.
  const renderOwnBundle = (row, headerReceiptId) =>
    row.deliveryReceiptId &&
    row.deliveryReceiptId !== headerReceiptId && (
      <Button
        kind="ghost"
        size="sm"
        onClick={() => setBundleReceiptId(row.deliveryReceiptId)}
      >
        <FormattedMessage id="analyzer.placement.viewBundle" />
      </Button>
    );

  const renderHeldAction = (row, headerReceiptId) => (
    <span className="analyzerResults__heldActions">
      {renderHeldFix(row)}
      {renderOwnBundle(row, headerReceiptId)}
      {renderRemoveFromReview(row)}
    </span>
  );

  /**
   * Says a row is the analyzer's own probe or cycle reading, as the server
   * marked it on arrival (OGC-1791), so nobody takes it for the patient's result.
   */
  const renderReadingTag = (row) =>
    row.instrumentReading && (
      <Tag type="cool-gray" size="sm" className="analyzerResults__readingTag">
        <FormattedMessage id="analyzer.results.held.instrumentReading" />
      </Tag>
    );

  /**
   * Whether a reading is among the sample's results to decide: one the mapping
   * receives on a test whose own result is held, so it stands on its own.
   */
  const decidesReading = (group) =>
    group.reviewRows.some((row) => row.instrumentReading);

  const renderReadingHelp = () => (
    <p className="analyzerResults__secondary">
      <FormattedMessage id="analyzer.results.held.instrumentReadingHelp" />
    </p>
  );

  /** A held result on its own: beneath a test as one of its parts, or among the controls. */
  const renderHeldResult = (row, headerReceiptId) => (
    <div
      className="analyzerResults__heldInline"
      data-testid={`held-analyzer-result-${row.id}`}
    >
      <Tag type="warm-gray" size="sm">
        <FormattedMessage
          id={
            row.importIssueReason === "setup_capture"
              ? "analyzer.setup.reception.sample"
              : "analyzer.results.held.tag"
          }
        />
      </Tag>
      {renderReadingTag(row)}
      <div>
        <strong>{row.rawResultValue || row.result}</strong>
      </div>
      <div>
        <FormattedMessage
          id="analyzer.results.held.code"
          values={{ code: instrumentCode(row) }}
        />
      </div>
      <div>
        {row.importIssueReason === "setup_capture" ? (
          <FormattedMessage id="analyzer.setup.reception.sampleHelp" />
        ) : (
          heldReasonLabel(row.importIssueReason)
        )}
      </div>
      {renderHeldExplanation(row)}
      {renderHeldAction(row, headerReceiptId)}
    </div>
  );

  /**
   * The sample's held results, by reason, each code with its value and its one
   * next step. Under each reason the analyzer's own readings follow the
   * results, each marked, with one line saying what a reading is unless the
   * sample's results to decide already say it.
   */
  const renderHeldBlock = (group) => {
    const byReason = new Map();
    [
      ...group.heldRows.filter((row) => !row.instrumentReading),
      ...group.heldRows.filter((row) => row.instrumentReading),
    ].forEach((row) => {
      const reason = row.importIssueReason;
      byReason.set(reason, [...(byReason.get(reason) || []), row]);
    });
    const showsReading = group.heldRows.some((row) =>
      [row, ...(partsByHeadId.get(row.id) || [])].some(
        (shown) => shown.instrumentReading,
      ),
    );
    return (
      <section
        className="analyzerResults__held"
        data-testid={`sample-held-${group.key}`}
        aria-label={intl.formatMessage(
          { id: "analyzer.results.held.sectionTitle" },
          { count: group.heldRows.length },
        )}
      >
        <h4 className="analyzerResults__sectionTitle">
          <FormattedMessage
            id="analyzer.results.held.sectionTitle"
            values={{ count: group.heldRows.length }}
          />
        </h4>
        {showsReading && !decidesReading(group) && renderReadingHelp()}
        {Array.from(byReason.entries()).map(([reason, rows]) => (
          <div className="analyzerResults__heldGroup" key={reason}>
            <div className="analyzerResults__heldReason">
              <Tag type="warm-gray" size="sm">
                {heldReasonLabel(reason)}
              </Tag>
              <span className="analyzerResults__secondary">
                <FormattedMessage
                  id="analyzer.results.held.codes"
                  values={{ count: rows.length }}
                />
              </span>
            </div>
            <ul className="analyzerResults__heldList">
              {rows.map((row) => (
                <li
                  key={row.id}
                  className="analyzerResults__heldItem"
                  data-testid={`held-analyzer-result-${row.id}`}
                >
                  <span className="analyzerResults__heldCode">
                    {instrumentCode(row)}
                    {renderReadingTag(row)}
                  </span>
                  <span className="analyzerResults__heldValue">
                    {row.rawResultValue || row.result}
                  </span>
                  <span className="analyzerResults__heldStep">
                    {renderHeldExplanation(row)}
                    {renderHeldAction(
                      row,
                      group.representative.deliveryReceiptId,
                    )}
                  </span>
                  {(partsByHeadId.get(row.id) || []).length > 0 && (
                    <div className="analyzerResults__heldParts">
                      <ResultParts
                        headId={row.id}
                        parts={partsByHeadId.get(row.id)}
                        sameAs={row}
                        renderHeld={(part) =>
                          renderHeldResult(
                            part,
                            group.representative.deliveryReceiptId,
                          )
                        }
                      />
                    </div>
                  )}
                </li>
              ))}
            </ul>
          </div>
        ))}
      </section>
    );
  };

  const copyLabNumber = async (accessionNumber) => {
    if ("clipboard" in navigator) {
      return await navigator.clipboard.writeText(accessionNumber);
    }
    return document.execCommand("copy", true, accessionNumber);
  };

  /** The list of samples on the page; the reviewer works through it one at a time. */
  const renderSampleRail = () => (
    <nav
      className="analyzerResults__rail"
      aria-label={intl.formatMessage({ id: "analyzer.results.samples" })}
    >
      <ul className="analyzerResults__railList">
        {sampleGroups.map((group) => {
          const total = decidable(group).length;
          const done = decidedIn(group);
          const current = group === activeGroup;
          return (
            <li key={group.key}>
              <button
                type="button"
                className={`analyzerResults__railItem${current ? " analyzerResults__railItem--current" : ""}`}
                aria-current={current ? "true" : undefined}
                data-testid={`sample-tab-${group.key}`}
                onClick={() => setSelectedSampleKey(group.key)}
              >
                <span className="analyzerResults__railLabNumber">
                  {formatLabNum(group.representative.accessionNumber)}
                </span>
                <span className="analyzerResults__railMeta">
                  {group.uniformState && (
                    <PlacementStateTag
                      placement={group.representative.placement}
                      awaitingSpecimen={
                        group.representative.importIssueReason ===
                        "awaiting_specimen"
                      }
                    />
                  )}
                  {total > 0 && (
                    <span
                      className={
                        done === total ? "analyzerResults__railDone" : ""
                      }
                    >
                      {done === total && (
                        <CheckmarkFilled size={16} aria-hidden="true" />
                      )}
                      <FormattedMessage
                        id="analyzer.results.sample.decided"
                        values={{ decided: done, total }}
                      />
                    </span>
                  )}
                  {group.heldRows.length > 0 && (
                    <span>
                      <FormattedMessage
                        id="analyzer.results.sample.held"
                        values={{ count: group.heldRows.length }}
                      />
                    </span>
                  )}
                </span>
              </button>
            </li>
          );
        })}
      </ul>
    </nav>
  );

  /** The sample's header: identity, what the instrument said about it, where its results go, its actions. */
  const renderSampleHeader = (group) => {
    const row = group.representative;
    const total = decidable(group).length;
    const awaitingSpecimen = group.reviewRows.some(
      (r) => r.sampleTypeOptions && r.sampleTypeOptions.length > 0,
    );
    const runDates = new Set(group.reviewRows.map((r) => r.completeDate));
    const runDate =
      runDates.size === 1 ? group.reviewRows[0].completeDate : null;
    const sampleFlags = Array.from(
      new Set(group.rows.map((sampleRow) => sampleRow.instrumentSampleFlags)),
    ).filter(Boolean);
    return (
      <header className="analyzerResults__sampleHeader">
        <div className="analyzerResults__sampleTitle">
          <h3 className="analyzerResults__labNumber" data-testid="LabNo">
            {formatLabNum(row.accessionNumber)}
          </h3>
          <Button
            onClick={() => copyLabNumber(row.accessionNumber)}
            kind="ghost"
            size="sm"
            iconDescription={intl.formatMessage({
              id: "instructions.copy.labnum",
            })}
            hasIconOnly
            renderIcon={Copy}
          />
          {row.nonconforming && (
            <Tag type="red" size="sm" renderIcon={WarningAltFilled}>
              <FormattedMessage id="analyzer.results.nonconforming" />
            </Tag>
          )}
          <div className="analyzerResults__sampleActions">
            {row.placement && (
              <RedirectControl
                key={row.id}
                row={row}
                onChange={(field, value) =>
                  group.rows.forEach((sampleRow) =>
                    handleFieldChange(sampleRow.id, field, value),
                  )
                }
              />
            )}
            {row.deliveryReceiptId && (
              <Button
                kind="ghost"
                size="sm"
                onClick={() => setBundleReceiptId(row.deliveryReceiptId)}
              >
                <FormattedMessage id="analyzer.placement.viewBundle" />
              </Button>
            )}
            {total > 0 && (
              <Button
                kind="tertiary"
                size="sm"
                onClick={() =>
                  sampleIsMatched(group) &&
                  !group.reviewRows.some(hasDifferentReading)
                    ? decideSample(group, "accept")
                    : setConfirmAcceptKey(group.key)
                }
              >
                <FormattedMessage id="analyzer.results.sample.acceptAll" />
              </Button>
            )}
            {total > 0 && (
              <OverflowMenu
                size="sm"
                flipped
                aria-label={intl.formatMessage({
                  id: "analyzer.results.sample.moreDecisions",
                })}
                iconDescription={intl.formatMessage({
                  id: "analyzer.results.sample.moreDecisions",
                })}
              >
                <OverflowMenuItem
                  itemText={intl.formatMessage({
                    id: "analyzer.results.sample.retestAll",
                  })}
                  onClick={() => decideSample(group, "retest")}
                />
                <OverflowMenuItem
                  itemText={intl.formatMessage({
                    id: "analyzer.results.sample.ignoreAll",
                  })}
                  onClick={() => decideSample(group, "ignore")}
                />
                <OverflowMenuItem
                  itemText={intl.formatMessage({
                    id: "analyzer.results.sample.clearAll",
                  })}
                  onClick={() => decideSample(group, "")}
                />
              </OverflowMenu>
            )}
          </div>
        </div>
        <dl className="analyzerResults__sampleFacts">
          {runDate && (
            <div>
              <FormattedMessage
                id="analyzer.results.runDate"
                values={{ date: runDate }}
              />
            </div>
          )}
          {row.instrumentSpecimenId &&
            row.instrumentSpecimenId !== row.accessionNumber && (
              <div data-testid="InstrumentSpecimenId">
                <FormattedMessage
                  id="analyzer.placement.instrumentSpecimen"
                  values={{ id: row.instrumentSpecimenId }}
                />
              </div>
            )}
          {sampleFlags.length > 0 && (
            <div data-testid="InstrumentSampleFlags">
              <FormattedMessage
                id="analyzer.results.sampleFlags"
                values={{ flags: sampleFlags.join("; ") }}
              />
            </div>
          )}
        </dl>
        <PlacementNotice
          row={row}
          showChooser={false}
          showState={Boolean(group.uniformState)}
          showPatient={group.uniformPatient}
          showBundle={false}
        />
        {awaitingSpecimen && (
          <p className="analyzerResults__secondary">
            <FormattedMessage id="analyzer.placement.chooseSpecimen.help" />
          </p>
        )}
      </header>
    );
  };

  const renderValue = (row) => {
    const unit = row.units ? (
      <span className="analyzerResults__unit">{row.units}</span>
    ) : null;
    switch (row.testResultType) {
      case "M":
      case "C":
      case "D":
        return (
          <span className="analyzerResults__value">
            {/* A read-only row carries its answer's words instead of its id. */}
            {row.readOnly
              ? row.result
              : row.dictionaryResultList.find(
                  (result) => result.id == row.result,
                )?.displayValue}
          </span>
        );
      default:
        if (row.readOnly) {
          return (
            <span className="analyzerResults__value">
              {row.result}
              {unit}
            </span>
          );
        }
        if (editingIds.has(String(row.id))) {
          return (
            <span className="analyzerResults__valueEdit">
              <TextInput
                id={"resultList" + row.id + ".result"}
                size="sm"
                type="text"
                value={row.result ?? ""}
                labelText={intl.formatMessage({
                  id: "analyzer.results.column.result",
                })}
                hideLabel
                autoFocus
                onChange={(e) =>
                  handleFieldChange(row.id, "result", e.target.value)
                }
              />
              {unit}
              <Button
                kind="ghost"
                size="sm"
                hasIconOnly
                renderIcon={Reset}
                iconDescription={intl.formatMessage({
                  id: "analyzer.results.revert",
                })}
                onClick={() => revertEdit(row)}
              />
            </span>
          );
        }
        return (
          <button
            type="button"
            className="analyzerResults__value analyzerResults__value--editable"
            aria-label={intl.formatMessage(
              { id: "analyzer.results.edit" },
              { test: row.testName },
            )}
            title={intl.formatMessage(
              { id: "analyzer.results.edit" },
              { test: row.testName },
            )}
            onClick={() => startEditing(row)}
          >
            {row.result}
            {unit}
          </button>
        );
    }
  };

  const renderFlag = (row) => {
    const flag = (row.instrumentFlags || "").trim();
    if (NORMAL_FLAGS.includes(flag)) {
      return null;
    }
    return (
      <Tag type="magenta" size="sm">
        {flag}
      </Tag>
    );
  };

  const renderDecision = (row) => {
    if (!decisionHeadIds.has(row.id)) {
      return null;
    }
    // A row held for placement is saved by its review decision, which never
    // deletes a held row, so it is removed the way other held rows are.
    const awaitingReview = REVIEWABLE_HOLDS.includes(row.importIssueReason);
    return (
      <>
        <RadioButtonGroup
          name={"resultList" + row.id + ".decision"}
          orientation="horizontal"
          aria-label={intl.formatMessage(
            { id: "analyzer.results.decision.legend" },
            { test: row.testName },
          )}
          valueSelected={decisionOf(row)}
          onChange={(decision) => setDecision(row.id, decision)}
        >
          {decisionsFor(row).map((decision) => (
            <RadioButton
              key={decision}
              id={"resultList" + row.id + "." + DECISION_FIELDS[decision]}
              value={decision}
              labelText={intl.formatMessage({
                id: DECISION_LABELS[decision],
              })}
            />
          ))}
        </RadioButtonGroup>
        {awaitingReview && renderRemoveFromReview(row)}
      </>
    );
  };

  /** The test's components on one line, as the lab reads them. */
  const renderPartsLine = (parts) => (
    <span className="analyzerResults__partsLine">
      {parts.map((part) => (
        <span key={part.id} className="analyzerResults__part">
          <span className="analyzerResults__partLabel">
            {part.componentLabel || part.testName}
          </span>{" "}
          {part.importIssueReason &&
          !REVIEWABLE_HOLDS.includes(part.importIssueReason) ? (
            <Tag type="warm-gray" size="sm">
              <FormattedMessage id="analyzer.results.held.tag" />
            </Tag>
          ) : (
            <strong>{partValue(part)}</strong>
          )}
        </span>
      ))}
    </span>
  );

  const renderDetails = (row, group) => {
    const parts = partsByHeadId.get(row.id) || [];
    return (
      <div className="analyzerResults__details" id={`result-details-${row.id}`}>
        {(!group.uniformState || !group.uniformPatient) && row.placement && (
          <PlacementNotice
            row={row}
            showChooser={false}
            showState={!group.uniformState}
            showPatient={!group.uniformPatient}
            showBundle={false}
          />
        )}
        <div className="analyzerResults__detailFacts">
          <div className="analyzerResults__secondary">
            <FormattedMessage
              id="analyzer.results.runDate"
              values={{ date: row.completeDate }}
            />
          </div>
          <InstrumentReported row={row} />
          {renderOwnBundle(row, group.representative.deliveryReceiptId)}
        </div>
        {parts.length > 0 && (
          <ResultParts
            headId={row.id}
            parts={parts}
            sameAs={row}
            renderHeld={(part) =>
              renderHeldResult(part, group.representative.deliveryReceiptId)
            }
          />
        )}
        <TextArea
          id={"resultList" + row.id + ".note"}
          className="analyzerResults__note"
          labelText={intl.formatMessage({ id: "analyzer.results.note.label" })}
          rows={2}
          defaultValue={row.note || ""}
          onChange={(e) => handleFieldChange(row.id, "note", e.target.value)}
        />
      </div>
    );
  };

  const renderResultRow = (row, group) => {
    const parts = partsByHeadId.get(row.id) || [];
    const differentReading = hasDifferentReading(row);
    const open = openDetailIds.has(String(row.id));
    const edited =
      String(row.id) in instrumentValues &&
      instrumentValues[String(row.id)] !== row.result;
    return (
      <li
        key={row.id}
        className="analyzerResults__row"
        data-testid={`result-row-${row.id}`}
      >
        <div className="analyzerResults__rowMain">
          <div className="analyzerResults__rowTest" data-testid="sampleInfo">
            <span className="analyzerResults__testName">{row.testName}</span>
            {row.componentLabel && (
              <span className="analyzerResults__partLabel">
                {row.componentLabel}
              </span>
            )}
            {instrumentCode(row) !== row.testName ||
            row.importIssueReason ||
            row.instrumentReading ||
            (!group.uniformState && row.placement) ||
            patientMismatchOnRow(row, group) ||
            differentReading ||
            edited ||
            row.note ? (
              <span className="analyzerResults__rowTags">
                {instrumentCode(row) !== row.testName && (
                  <span className="analyzerResults__secondary">
                    {instrumentCode(row)}
                  </span>
                )}
                {row.importIssueReason && (
                  <Tag type="warm-gray" size="sm">
                    <FormattedMessage id="analyzer.results.held.tag" />
                  </Tag>
                )}
                {renderReadingTag(row)}
                {!group.uniformState && row.placement && (
                  <PlacementStateTag
                    placement={row.placement}
                    awaitingSpecimen={
                      row.importIssueReason === "awaiting_specimen"
                    }
                  />
                )}
                {patientMismatchOnRow(row, group) && (
                  <Tag type="red" size="sm">
                    <FormattedMessage id="analyzer.placement.patient.mismatch.tag" />
                  </Tag>
                )}
                {differentReading && (
                  <Tag type="red" size="sm">
                    <FormattedMessage id="analyzer.results.differentReading.tag" />
                  </Tag>
                )}
                {edited && (
                  <Tag type="blue" size="sm">
                    <FormattedMessage id="analyzer.results.edited" />
                  </Tag>
                )}
                {row.note && (
                  <Tag type="outline" size="sm">
                    <FormattedMessage id="analyzer.results.note.tag" />
                  </Tag>
                )}
              </span>
            ) : null}
            {differentReading && (
              <p className="analyzerResults__secondary">
                <FormattedMessage id="analyzer.results.differentReading.help" />
              </p>
            )}
            {row.placement?.state === "MULTI_TUBE" && (
              <AnalysisChooser
                row={row}
                onChooseAnalysis={(analysisId, rowId) =>
                  handleFieldChange(rowId, "chosenAnalysisId", analysisId)
                }
              />
            )}
            {/* OGC-1145 FR-8 — specimen-ambiguous row: the reviewer picks the
                sample type; accepting without a choice keeps the row staged
                (awaiting specimen) instead of guessing. */}
            {row.sampleTypeOptions && row.sampleTypeOptions.length > 0 && (
              <Select
                id={"resultList" + row.id + ".typeOfSampleId"}
                size="sm"
                labelText={intl.formatMessage({
                  id: "label.testCatalog.specimenType",
                })}
                aria-label={intl.formatMessage({
                  id: "label.testCatalog.specimenType",
                })}
                hideLabel
                defaultValue={row.typeOfSampleId || ""}
                onChange={(e) =>
                  handleFieldChange(row.id, "typeOfSampleId", e.target.value)
                }
              >
                <SelectItem
                  value=""
                  text={intl.formatMessage({
                    id: "label.testCatalog.specimenType",
                  })}
                />
                {row.sampleTypeOptions.map((option) => (
                  <SelectItem
                    key={option.id}
                    value={option.id}
                    text={option.value}
                  />
                ))}
              </Select>
            )}
          </div>
          <div className="analyzerResults__rowValue">
            {renderValue(row)}
            {renderFlag(row)}
          </div>
          <div className="analyzerResults__rowDecision">
            {renderDecision(row)}
          </div>
          <div className="analyzerResults__rowMore">
            <Button
              kind="ghost"
              size="sm"
              hasIconOnly
              renderIcon={open ? ChevronUp : ChevronDown}
              iconDescription={intl.formatMessage({
                id: "analyzer.results.details",
              })}
              aria-expanded={open}
              aria-controls={`result-details-${row.id}`}
              onClick={() => toggleDetails(row.id)}
            />
          </div>
        </div>
        {parts.length > 0 && (
          <div className="analyzerResults__rowParts">
            {renderPartsLine(parts)}
          </div>
        )}
        {open && renderDetails(row, group)}
      </li>
    );
  };

  const renderSampleDetail = (group) => (
    <section
      className="analyzerResults__sample"
      data-testid="sample-detail"
      aria-label={formatLabNum(group.representative.accessionNumber)}
    >
      {renderSampleHeader(group)}
      {group.reviewRows.length > 0 && (
        <div className="analyzerResults__results">
          <div className="analyzerResults__rowHead" aria-hidden="true">
            <span>
              <FormattedMessage id="analyzer.results.column.test" />
            </span>
            <span>
              <FormattedMessage id="analyzer.results.column.result" />
            </span>
            <span>
              <FormattedMessage id="analyzer.results.column.decision" />
            </span>
            <span />
          </div>
          <ul
            className="analyzerResults__rows"
            aria-label={intl.formatMessage(
              { id: "analyzer.results.sample.toDecide" },
              { count: decidable(group).length },
            )}
          >
            {group.reviewRows.map((row) => renderResultRow(row, group))}
          </ul>
          {decidesReading(group) && renderReadingHelp()}
        </div>
      )}
      {group.heldRows.length > 0 && renderHeldBlock(group)}
    </section>
  );

  const qcHeaders = [
    {
      key: "accessionNumber",
      header: intl.formatMessage({ id: "column.name.sampleInfo" }),
    },
    {
      key: "testName",
      header: intl.formatMessage({ id: "column.name.testName" }),
    },
    { key: "result", header: intl.formatMessage({ id: "column.name.result" }) },
  ];

  const decidedCount = decisionRows.filter((row) => decisionOf(row)).length;
  const confirmGroup =
    sampleGroups.find((group) => group.key === confirmAcceptKey) || null;

  return (
    <div className="analyzerResults">
      {allResults.length === 0 && (
        <div
          className="analyzerResults__empty"
          data-testid="analyzer-results-empty"
        >
          <h4>
            <FormattedMessage id="analyzer.results.empty.title" />
          </h4>
          <p>
            <FormattedMessage id="analyzer.results.empty.subtitle" />
          </p>
        </div>
      )}
      {heldPatientResults.length > 0 && (
        <InlineNotification
          kind="warning"
          title={intl.formatMessage(
            { id: "analyzer.results.held.title" },
            { count: heldPatientResults.length },
          )}
          subtitle={intl.formatMessage({
            id: needsPlacementDecision
              ? "analyzer.results.held.placementGuidance"
              : "analyzer.results.held.otherGuidance",
          })}
          lowContrast
          hideCloseButton
        />
      )}
      {hasQcFailures && (
        <InlineNotification
          kind="warning"
          title={intl.formatMessage({
            id: "analyzer.qc.batch.failure.title",
          })}
          subtitle={intl.formatMessage({
            id: "analyzer.qc.batch.failure.subtitle",
          })}
          lowContrast
          hideCloseButton
        />
      )}
      {(tableRows.length > 0 || arrows.show) && (
        <div className="analyzerResults__summary">
          {tableRows.length > 0 && (
            <span data-testid="analyzer-results-summary">
              <FormattedMessage
                id="analyzer.results.summary.samples"
                values={{ count: sampleGroups.length }}
              />
              {" · "}
              <FormattedMessage
                id="analyzer.results.summary.toDecide"
                values={{ count: decisionRows.length }}
              />
              {" · "}
              <FormattedMessage
                id="analyzer.results.summary.held"
                values={{ count: heldPatientResults.length }}
              />
            </span>
          )}
          {arrows.show && <ServerPageArrows {...arrows} />}
        </div>
      )}
      {activeGroup && (
        <div className="analyzerResults__worklist" key={resultsGeneration}>
          {renderSampleRail()}
          {renderSampleDetail(activeGroup)}
        </div>
      )}
      {hasServerPages(props.results?.paging) && (
        <Pagination
          {...serverPaginationProps({
            paging: props.results?.paging,
            rowsOnPage: allResults.length,
            pageSize: props.serverPageSize,
            onPageRequest: (pageNumber) => props.loadPage?.(pageNumber),
            intl,
          })}
          pageSizeInputDisabled
        />
      )}
      {setupResults.length > 0 && (
        <section data-testid="analyzer-setup-evidence">
          <Accordion className="analyzerResults__qc">
            <AccordionItem
              title={intl.formatMessage(
                { id: "analyzer.results.setupEvidence.title" },
                { count: setupResults.length },
              )}
            >
              <p className="analyzerResults__secondary">
                <FormattedMessage id="analyzer.results.setupEvidence.help" />
              </p>
              <Table size="md">
                <TableHead>
                  <TableRow>
                    {qcHeaders.map((header) => (
                      <TableHeader key={header.key}>
                        {header.header}
                      </TableHeader>
                    ))}
                  </TableRow>
                </TableHead>
                <TableBody>
                  {setupResults.map((row) => (
                    <TableRow key={row.id}>
                      <TableCell>
                        {row.accessionNumber}
                        {row.instrumentSampleFlags && (
                          <div data-testid="InstrumentSampleFlags">
                            <FormattedMessage
                              id="analyzer.results.sampleFlags"
                              values={{ flags: row.instrumentSampleFlags }}
                            />
                          </div>
                        )}
                      </TableCell>
                      <TableCell>{instrumentCode(row)}</TableCell>
                      <TableCell>
                        {renderHeldResult(row)}
                        <InstrumentReported row={row} />
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </AccordionItem>
          </Accordion>
        </section>
      )}
      {qcResults.length > 0 && (
        <Accordion className="analyzerResults__qc">
          <AccordionItem
            title={intl.formatMessage(
              { id: "analyzer.qc.controls.section.title" },
              { count: qcResults.length },
            )}
          >
            <Table size="md">
              <TableHead>
                <TableRow>
                  {qcHeaders.map((header) => (
                    <TableHeader key={header.key}>{header.header}</TableHeader>
                  ))}
                </TableRow>
              </TableHead>
              <TableBody>
                {qcResults.map((row) => (
                  <TableRow key={row.id}>
                    <TableCell>{row.accessionNumber}</TableCell>
                    <TableCell>
                      {row.rawSubIdentity ? instrumentCode(row) : row.testName}
                    </TableCell>
                    <TableCell>
                      {row.importIssueReason
                        ? renderHeldResult(row)
                        : row.result}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </AccordionItem>
        </Accordion>
      )}
      {decisionRows.length > 0 && (
        <div className="analyzerResults__footer">
          <Button
            type="button"
            onClick={handleSave}
            id="submit"
            data-testid="Save-btn"
            disabled={isSubmitting}
          >
            <FormattedMessage id="label.button.save" />
          </Button>
          <span className="analyzerResults__decided">
            <FormattedMessage
              id="analyzer.results.decided"
              values={{ decided: decidedCount, total: decisionRows.length }}
            />
          </span>
          {isSubmitting && (
            <span data-testid="analyzer-results-save-in-progress" />
          )}
        </div>
      )}
      <Modal
        open={Boolean(removalCandidate)}
        danger
        launcherButtonRef={
          removalLauncher.current ? removalLauncher : undefined
        }
        size="sm"
        modalHeading={intl.formatMessage({
          id: "analyzer.results.removeConfirm.heading",
        })}
        primaryButtonText={intl.formatMessage({
          id: "analyzer.results.removeConfirm.remove",
        })}
        secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
        onRequestClose={() => setRemovalCandidate(null)}
        onRequestSubmit={confirmHeldRemoval}
      >
        {removalCandidate && (
          <p>
            <FormattedMessage
              id="analyzer.results.removeConfirm.body"
              values={{
                test:
                  removalCandidate.componentLabel ||
                  (removalCandidate.rawSubIdentity
                    ? instrumentCode(removalCandidate)
                    : removalCandidate.testName ||
                      removalCandidate.rawTestCode),
                value:
                  removalCandidate.rawResultValue ||
                  removalCandidate.result ||
                  "—",
                accession: formatLabNum(removalCandidate.accessionNumber),
              }}
            />
          </p>
        )}
      </Modal>
      <ResultAlertModal
        open={Boolean(resultAlert)}
        alerts={resultAlert?.alerts || []}
        mode="save"
        customCriticalMessage={resultAlert?.customCriticalMessage}
        onConfirm={confirmResultAlert}
        onCorrect={() => setResultAlert(null)}
      />
      <DeliveryBundleModal
        receiptId={bundleReceiptId}
        onClose={() => setBundleReceiptId(null)}
      />
      {confirmGroup && (
        <Modal
          open
          size="sm"
          modalHeading={intl.formatMessage(
            { id: "analyzer.results.sample.acceptAll.title" },
            {
              count: decidable(confirmGroup).length,
              labNumber: formatLabNum(
                confirmGroup.representative.accessionNumber,
              ),
            },
          )}
          primaryButtonText={intl.formatMessage({
            id: "analyzer.results.sample.acceptAll",
          })}
          secondaryButtonText={intl.formatMessage({
            id: "label.button.cancel",
          })}
          onRequestSubmit={() => {
            decideSample(confirmGroup, "accept");
            setConfirmAcceptKey(null);
          }}
          onRequestClose={() => setConfirmAcceptKey(null)}
        >
          {confirmGroup.reviewRows.some(hasDifferentReading) && (
            <p className="analyzerResults__confirmBody">
              <FormattedMessage id="analyzer.results.sample.acceptAll.differentReading" />
            </p>
          )}
          {!sampleIsMatched(confirmGroup) && (
            <>
              <p className="analyzerResults__confirmBody">
                <FormattedMessage id="analyzer.results.sample.acceptAll.body" />
              </p>
              <PlacementNotice
                row={confirmGroup.representative}
                showChooser={false}
                showBundle={false}
              />
            </>
          )}
        </Modal>
      )}
    </div>
  );
};

export default AnalyserResults;
