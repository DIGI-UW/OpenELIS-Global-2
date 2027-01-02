import React, {
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  useRef,
} from "react";
import {
  ActionableNotification,
  InlineNotification,
  Button,
  Checkbox,
  Column,
  DatePickerInput,
  Grid,
  Heading,
  Link,
  Loading,
  Pagination,
  Search,
  Section,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
} from "@carbon/react";
import { DatePicker } from "../../common/DatePicker";
import { FormattedMessage, useIntl } from "react-intl";
import {
  displayDateToIso,
  getFromOpenElisServer,
  parseIsoDate,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
import { requestFailed, serverMessage } from "../../utils/requestOutcome";
import ResultAlertModal, {
  acknowledgementRefusal,
  ResultAlert,
} from "../ResultAlertModal";
import { owedResultAlerts } from "./resultAlerts";
import type {
  ReagentSyncFailure,
  ReagentUsageEntryDraft,
} from "./ReagentFallbackPicker";
import {
  serverPageArrowsProps,
  serverPageSizeOf,
  serverPaginationProps,
} from "../../utils/serverPaging";
import ServerPageArrows from "../../common/ServerPageArrows";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import {
  AlertDialog,
  NotificationKinds,
} from "../../common/CustomNotification";
import ESignatureButton, {
  SignatureMeaning,
} from "../../esignature/ESignatureButton";
import ESignatureBatchButton from "../../esignature/ESignatureBatchButton";
import { useHistory } from "react-router-dom";
import PolymorphicResultCell, {
  ResultCellRow,
  worklistRowKey,
} from "./PolymorphicResultCell";
import {
  RowEditState,
  initialRowState,
  isModifyingSavedResult,
  writesResultValue,
  isRowEditable,
  nextRowState,
  showEdit,
  showSave,
} from "./editState";
import {
  ResultsDomain,
  formatDomainMessage,
  normalizeDomain,
} from "./domainIntl";
import { usePresence } from "./usePresence";
import ExpandedPanel, {
  AnalysisNote,
  DilutionDraft,
  IdValue,
  NoteDraft,
  PanelRow,
  RejectDraft,
} from "./ExpandedPanel";
import { ReferralDraft, datePlaceholderId } from "./ReferralAction";
import { NceDisposition, dispositionRequests } from "./nceDisposition";
import { SectionLayout, loadSectionLayout } from "./sectionLayout";
import { FlagChip, accentClass } from "./flags";
import { resultFlagFor } from "./resultFlagFor";
import Avatar from "./Avatar";
// eslint-disable-next-line @typescript-eslint/ban-ts-comment
// @ts-ignore
import PageBreadCrumb from "../../common/PageBreadCrumb";
import EQABadge from "../../eqa/EQABadge";
import { getMicrobiologyCaseUrl } from "../../microbiology/MicrobiologyRoutes";
import NoPatientTag from "../../common/NoPatientTag";
import config from "../../../config.json";
import SearchPatientForm from "../../patient/SearchPatientForm";
import SearchableSelect from "../../common/SearchableSelect";
import { PatientRecord } from "../../patient/types";
import "./unified-results.scss";
import RunsChip from "./runs/RunsChip";
import { clearMethodChoices, getDefaultMethodId } from "./methodChoices";
import WaitingTag, { WaitingRun } from "./runs/WaitingTag";
import { statusesById } from "./InstrumentStatusNotice";
import type { InstrumentStatus } from "./InstrumentStatusNotice";
import BatchTheseBar, { BatchPick } from "./runs/BatchTheseBar";
import { displayRange, rangeNotAppliedKey } from "../../common/rangeNotApplied";

const replaceResultsUrl = (urlState: URLSearchParams) => {
  const query = urlState.toString();
  window.history.replaceState(
    null,
    "",
    query ? `/Results?${query}` : "/Results",
  );
};

const patientDisplayName = (patient: PatientRecord) =>
  [patient.firstName, patient.lastName].filter(Boolean).join(" ") +
  (patient.subjectNumber ? ` (${patient.subjectNumber})` : "");

/**
 * Drops a row's draft once its save has stored it, unless the draft was
 * changed while the save was on its way: that change is not saved yet.
 */
const withoutSent =
  <T,>(key: string, sent: T | undefined) =>
  (current: Record<string, T>) => {
    if (!(key in current) || current[key] !== sent) {
      return current;
    }
    const next = { ...current };
    delete next[key];
    return next;
  };

/**
 * A row's place in a signing ceremony: its analysis, the meaning its save
 * carries, and how the ceremony lists it.
 */
const signedResult = (row: WorklistRow, state: RowEditState) => ({
  analysisId: Number(row.analysisId),
  meaning: isModifyingSavedResult(state)
    ? SignatureMeaning.MODIFIED
    : SignatureMeaning.AUTHORED,
  label: `${row.accessionNumber || ""} - ${row.testName || ""}`,
});

/**
 * OGC-1020 (R1 of OGC-811) — the /Results worklist, the one results-entry
 * page: one toolbar (search, Lab Unit, date, status chips), a polymorphic
 * result cell (FR-A1), a per-row
 * read-only→Edit→Save edit-state machine (FR-A2/A3), e-signature on Save
 * (FR-A4), per-analysis save scoping + optimistic version check + soft
 * presence (FR-O1–O3), and cross-domain rendering driven by the selected Lab
 * Unit (FR-M1–M4).
 */

const breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "sidenav.label.results", link: "/Results" },
];

interface LabUnit {
  id: string;
  value: string;
  domain?: string;
}

interface WorklistRow extends ResultCellRow, PanelRow {
  accessionNumber?: string;
  sequenceNumber?: string;
  testName?: string;
  patientInfo?: string;
  patientName?: string;
  sampleType?: string;
  normalRange?: string;
  rangeNotAppliedReason?: string | null;
  noPatientReasonCode?: string | null;
  noPatientReason?: string | null;
  analysisStatusId?: string;
  analysisLastupdated?: string;
  testResultComponentId?: string;
  testMethod?: string;
  analyzerId?: string;
  /** analysis-level non-conformity flag, computed server-side (QAService). */
  nonconforming?: boolean;
  /** OGC-1200 FR-D3: the run this pending test's analyzer value waits in. */
  waitingRun?: WaitingRun | null;
  microbiologyCaseId?: string | null;
  [key: string]: unknown;
}

interface StatusOption {
  id: string;
  value: string;
}

/**
 * The worklist load's response. An error body arrives through the same
 * callback as a good one, so the shape has to admit both (OGC-1170).
 */
interface WorklistResponse {
  testResult?: WorklistRow[];
  paging?: { currentPage?: string | number; totalPages?: string | number };
  status?: number;
  error?: string;
}

interface SaveResponse {
  status?: number;
  /** a save refused because the test's analyzer value waits in a run */
  waitingRun?: WaitingRun;
  error?: string;
  modifiedBy?: string;
  modifiedAt?: string;
  analysisLastupdated?: string;
  /** persisted result id — the saved row adopts it so re-saves UPDATE */
  resultId?: string;
  /** the analysis status the save moved the row to (Status column + counts) */
  analysisStatusId?: string;
  /** each part's status after the save, by component id (multi-part tests) */
  componentStatusIds?: Record<string, string>;
  /** the persisted value, as reported and as stored (OGC-1179) */
  resultValue?: string;
  rawResultValue?: string;
  reflex?: string[];
  calculated?: string[];
  analysisNotes?: AnalysisNote[];
  /**
   * the test is at a reference laboratory once the save is done, so every row
   * of it shows the referral and none offers to refer it again (OGC-1750)
   */
  referredOut?: boolean;
}

/**
 * How one row's save ended, for Save all: saved, or not saved with the reason
 * shown on the row (none when the row already shows its own, as a lost race
 * does).
 */
interface SaveOutcome {
  ok: boolean;
  message?: string;
  triggered?: string[];
}

/** A row Save all has checked and will save under the signature at its place. */
interface SaveAllRow {
  key: string;
  row: WorklistRow;
  /** The row and its drafts as the user confirmed them for Save all. */
  confirmed: string;
}

/** What a signing ceremony gives one result: the grant its save presents. */
interface SigningGrant {
  signingGrant?: string;
}

/**
 * Embedded in another screen (the Notebook's results modal, an
 * Immunohistochemistry case), the worklist shows one order's rows and
 * nothing else: no breadcrumb, heading or toolbar, and the address is left
 * alone. {@code includeFinished} also lists finalized results.
 */
/**
 * OGC-1200 FR-E10: a run row opened for acceptance. The worklist shows only the
 * pending row it names, prefilled with the analyzer's value, and saving it
 * accepts the value from the run.
 */
export interface RunEntry {
  runId: number;
  /**
   * The staged analyzer value being accepted; absent for a workplan batch's row,
   * which has no analyzer value and records into its run when saved (FR-D5).
   */
  runRowId?: string | null;
  testId?: string | null;
  componentId?: string | null;
  /** The value the row is prefilled with: for a dictionary test, the choice's id. */
  value?: string | null;
  /** What the instrument sent, shown once the value is edited. */
  reported?: string | null;
  units?: string | null;
  /** The run's instrument, recorded on the result like any analyzer value. */
  analyzerId?: string | null;
  onAccepted?: () => void;
}

export const isRunEntryRow = (
  row: {
    testId?: unknown;
    testResultComponentId?: string;
    resultValue?: string;
    multiSelectResultValues?: string;
  },
  entry: RunEntry,
): boolean =>
  String(row.testId ?? "") === String(entry.testId ?? "") &&
  (row.testResultComponentId || null) === (entry.componentId || null) &&
  !row.resultValue &&
  (!row.multiSelectResultValues || row.multiSelectResultValues === "{}");

/**
 * OGC-1200 FR-D5: a row batched in a workplan run is entered here and records
 * into its run, so only a held batch, or a value waiting in an analyzer run,
 * keeps the row from being entered.
 */
export const isBatchedRun = (run?: WaitingRun | null): boolean =>
  run?.source === "WORKPLAN";

export const blocksEntry = (run?: WaitingRun | null): boolean =>
  Boolean(run) && (!isBatchedRun(run) || Boolean(run?.held));

/** FR-E10: the unit check, made only when both sides name a unit. */
export const unitsDiffer = (
  analyzerUnits?: string | null,
  testUnits?: unknown,
): boolean =>
  Boolean(analyzerUnits && analyzerUnits.trim()) &&
  typeof testUnits === "string" &&
  Boolean(testUnits.trim()) &&
  analyzerUnits!.trim().toLowerCase() !== testUnits.trim().toLowerCase();

export interface UnifiedResultsProps {
  accessionNumber?: string;
  /**
   * Shown inside another page (a run, a notebook, a case), which shows the
   * notifications, so an embedded worklist does not show them a second time.
   */
  embedded?: boolean;
  includeFinished?: boolean;
  /** Opens a run on /Results (OGC-1200); absent where runs are not offered. */
  onOpenRun?: (runId: number) => void;
  runEntry?: RunEntry;
}

const UnifiedResults: React.FC<UnifiedResultsProps> = ({
  accessionNumber: embeddedAccession,
  embedded = false,
  includeFinished = false,
  onOpenRun,
  runEntry,
}) => {
  const intl = useIntl();
  const runEntryRef = useRef<RunEntry | undefined>(runEntry);
  runEntryRef.current = runEntry;
  const syncUrl = (urlState: URLSearchParams) => {
    if (!embedded) {
      replaceResultsUrl(urlState);
    }
  };
  const { addNotification, setNotificationVisible } =
    useContext(NotificationContext);

  const [labUnits, setLabUnits] = useState<LabUnit[]>([]);
  const [selectedLabUnit, setSelectedLabUnit] = useState<string>("");
  const [statusOptions, setStatusOptions] = useState<StatusOption[]>([]);
  const [searchText, setSearchText] = useState<string>("");
  const [collectionDate, setCollectionDate] = useState<string>("");
  // set by the URL restore when there is no lab unit to trigger the load
  const [restorePending, setRestorePending] = useState<boolean>(false);
  const [selectedPatient, setSelectedPatient] = useState<PatientRecord | null>(
    null,
  );
  const [showPatientSearch, setShowPatientSearch] = useState<boolean>(false);
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [showHeld, setShowHeld] = useState(true);
  const [rows, setRows] = useState<WorklistRow[]>([]);
  const [rowStates, setRowStates] = useState<Record<string, RowEditState>>({});
  const [batchPicks, setBatchPicks] = useState<Record<string, BatchPick>>({});
  const [staleInfo, setStaleInfo] = useState<
    Record<string, { modifiedBy?: string; modifiedAt?: string }>
  >({});
  const [editingAnalysisId, setEditingAnalysisId] = useState<string | null>(
    null,
  );
  // The server's page announcement for the worklist shown, and the rows a full
  // server page holds; Carbon's items per page is pinned to the latter so
  // Carbon's page is the server's page.
  const [paging, setPaging] = useState<{
    currentPage?: string | number;
    totalPages?: string | number;
  }>();
  const [serverPageSize, setServerPageSize] = useState<number | undefined>();
  // The worklist request last sent, so a page of it can be asked for.
  const worklistUrl = useRef<string>("");
  // Each worklist request is numbered, and only the answer to the latest one
  // is shown: a slower answer to an earlier request (a lab unit's whole list
  // arriving after a lab-number search) would otherwise replace the table.
  const worklistRequest = useRef(0);
  const [loading, setLoading] = useState<boolean>(false);
  const [loadError, setLoadError] = useState<boolean>(false);
  const [loadedOnce, setLoadedOnce] = useState<boolean>(false);
  // ---- R2 (OGC-1021) panel state ----
  const [expandedRowKey, setExpandedRowKey] = useState<string | null>(null);
  const [methods, setMethods] = useState<IdValue[]>([]);
  const [analyzers, setAnalyzers] = useState<IdValue[]>([]);
  const [analyzerStatuses, setAnalyzerStatuses] = useState<
    Record<string, InstrumentStatus>
  >({});
  const [noteDrafts, setNoteDrafts] = useState<Record<string, NoteDraft>>({});
  const [dilutionDrafts, setDilutionDrafts] = useState<
    Record<string, DilutionDraft>
  >({});
  // analyzerId as loaded — the provenance snapshot for FR-B2
  const [loadedAnalyzers, setLoadedAnalyzers] = useState<
    Record<string, string>
  >({});
  const [sectionLayout, setSectionLayout] = useState<SectionLayout>(() =>
    loadSectionLayout(),
  );
  // ---- R4 (OGC-1023) NCE / referral / rejection state ----
  const { configurationProperties } = useContext(ConfigurationContext) as {
    configurationProperties?: Record<string, string>;
  };
  const dayFirst = configurationProperties?.DEFAULT_DATE_LOCALE === "fr-FR";
  const parseFilterDate = (text: string): Date | false =>
    parseIsoDate(displayDateToIso(text.trim(), dayFirst ? "fr-FR" : "en-US"));
  const commitFilterDate = (date: Date | false) => {
    if (!date) {
      setCollectionDate("");
      return;
    }
    const dd = String(date.getDate()).padStart(2, "0");
    const mm = String(date.getMonth() + 1).padStart(2, "0");
    setCollectionDate(
      dayFirst
        ? `${dd}/${mm}/${date.getFullYear()}`
        : `${mm}/${dd}/${date.getFullYear()}`,
    );
  };
  const allowResultRejection =
    configurationProperties?.allowResultRejection === "true";
  const alertInvalidResults =
    configurationProperties?.ALERT_FOR_INVALID_RESULTS === "true";
  // OGC-1417: the value a row's modal is asking about, and per row the value
  // its user already confirmed or acknowledged
  const [resultAlert, setResultAlert] = useState<{
    key: string;
    row: WorklistRow;
    alerts: ResultAlert[];
    phase: "entry" | "beforeSign" | "refusal";
    customCriticalMessage?: string;
    signingGrant?: string | null;
  } | null>(null);
  const resultAlertRef = useRef(resultAlert);
  resultAlertRef.current = resultAlert;
  const otherChangesRef = useRef<Set<string>>(new Set());
  /**
   * #2891: the rows whose Method the user set or cleared. The worklist sends
   * every row's method, "" when none is recorded, so the row's value alone
   * cannot tell an untouched method from a cleared one; only an untouched
   * one takes the test's default on save.
   */
  const methodSetRef = useRef<Set<string>>(new Set());
  const confirmedRef = useRef<
    Record<string, { value: string; kinds: string[] }>
  >({});
  const decisionRef = useRef<{
    resolve: () => void;
    reject: (reason: Error) => void;
  } | null>(null);
  const [saveAllIssues, setSaveAllIssues] = useState<Record<string, string>>(
    {},
  );
  const [savingAll, setSavingAll] = useState(false);
  const [phrasesPending, setPhrasesPending] = useState<Record<string, true>>(
    {},
  );
  const saveAllRef = useRef<{
    rows: SaveAllRow[];
    issues: Record<string, string>;
  } | null>(null);
  const [nceOpenKey, setNceOpenKey] = useState<string | null>(null);
  const [referralOrganizations, setReferralOrganizations] = useState<IdValue[]>(
    [],
  );
  const [referralReasons, setReferralReasons] = useState<IdValue[]>([]);
  const [rejectReasons, setRejectReasons] = useState<IdValue[]>([]);
  const [referralDrafts, setReferralDrafts] = useState<
    Record<string, ReferralDraft>
  >({});
  const [rejectDrafts, setRejectDrafts] = useState<Record<string, RejectDraft>>(
    {},
  );
  // The date the reference laboratory reported a result that is being typed in
  // here, per referred row.
  const [referenceLabReportDates, setReferenceLabReportDates] = useState<
    Record<string, string>
  >({});
  const [interpretationDrafts, setInterpretationDrafts] = useState<
    Record<string, string>
  >({});
  const [reagentDrafts, setReagentDrafts] = useState<
    Record<string, ReagentUsageEntryDraft[]>
  >({});
  const [reagentHadSavedUsage, setReagentHadSavedUsage] = useState<
    Record<string, boolean>
  >({});
  const [reagentValidationErrors, setReagentValidationErrors] = useState<
    Record<string, string | null>
  >({});
  const [reagentSyncFailures, setReagentSyncFailures] = useState<
    Record<string, ReagentSyncFailure[]>
  >({});
  const [reagentReloadVersions, setReagentReloadVersions] = useState<
    Record<string, number>
  >({});
  const draftsRef = useRef({
    noteDrafts,
    dilutionDrafts,
    referralDrafts,
    referenceLabReportDates,
    rejectDrafts,
    interpretationDrafts,
  });
  draftsRef.current = {
    noteDrafts,
    dilutionDrafts,
    referralDrafts,
    referenceLabReportDates,
    rejectDrafts,
    interpretationDrafts,
  };
  const [nceDisposition, setNceDisposition] = useState<NceDisposition>("NONE");
  const [nceRejectReasonId, setNceRejectReasonId] = useState<string>("");

  const domain: ResultsDomain = useMemo(() => {
    const unit = labUnits.find((u) => u.id === selectedLabUnit);
    return normalizeDomain(unit?.domain);
  }, [labUnits, selectedLabUnit]);

  useEffect(() => {
    clearMethodChoices();
    getFromOpenElisServer("/rest/results-entry/lab-units", (list: LabUnit[]) =>
      setLabUnits(list || []),
    );
    getFromOpenElisServer(
      "/rest/analysis-status-types",
      (list: StatusOption[]) =>
        setStatusOptions((list || []).filter((s) => s.id !== "0")),
    );
    // R2 (FR-B1): Method and Analyzer are separate fields with their own lists
    getFromOpenElisServer("/rest/displayList/METHODS", (list: IdValue[]) =>
      setMethods(list || []),
    );
    getFromOpenElisServer(
      "/rest/displayList/ANALYZER_LIST",
      (list: IdValue[]) => setAnalyzers(list || []),
    );
    // OGC-1015 FR-F2: each instrument's service status for the Analyzer field
    getFromOpenElisServer("/rest/analyzer/service-status", (list: unknown) =>
      setAnalyzerStatuses(statusesById(list)),
    );
    // R4 (FR-F2/E3): referral target + reason lists, rejection reasons
    getFromOpenElisServer(
      "/rest/displayList/REFERRAL_ORGANIZATIONS",
      (list: IdValue[]) => setReferralOrganizations(list || []),
    );
    getFromOpenElisServer(
      "/rest/displayList/REFERRAL_REASONS",
      (list: IdValue[]) => setReferralReasons(list || []),
    );
    getFromOpenElisServer(
      "/rest/displayList/REJECTION_REASONS",
      (list: IdValue[]) => setRejectReasons(list || []),
    );
  }, []);

  const mountedRef = useRef(true);
  useEffect(
    () => () => {
      mountedRef.current = false;
    },
    [],
  );

  const rowsRef = useRef<WorklistRow[]>(rows);
  rowsRef.current = rows;
  const rowStatesRef = useRef(rowStates);
  rowStatesRef.current = rowStates;

  /**
   * Puts loaded rows on the page. With savedRowKey given, every row still
   * offering Save keeps its edits and drafts, except the row that save just
   * stored, which takes the server's; null keeps every such row.
   */
  const applyLoadedRows = useCallback(
    (results: WorklistResponse | undefined, savedRowKey?: string | null) => {
      const keepUnsaved = savedRowKey !== undefined;
      // A worklist that failed to load and a worklist with nothing in it look
      // the same once the rows are empty, and the page said nothing either
      // way: a technician was shown an empty queue with no sign the request
      // had failed, while the work sat there undone (OGC-1170).
      //
      // getFromOpenElisServer hands the callback whatever JSON came back,
      // error bodies included, so the response is checked the same way the
      // save path on this page checks its own.
      if (!results || (results.status && results.status >= 400)) {
        setLoadError(true);
        setRows([]);
        setRowStates({});
        setLoading(false);
        return;
      }
      setLoadError(false);
      setLoadedOnce(true);
      let loaded = (results?.testResult || []).filter((r) => r.analysisId);
      const entry = runEntryRef.current;
      if (entry) {
        loaded = loaded
          .filter((row) => isRunEntryRow(row, entry))
          .slice(0, 1)
          .map((row) => ({
            ...row,
            resultValue: entry.value ?? row.resultValue,
            analyzerId: entry.analyzerId || row.analyzerId,
          }));
      }
      const unsaved: Record<string, WorklistRow> = {};
      if (keepUnsaved) {
        for (const row of rowsRef.current) {
          const key = worklistRowKey(row);
          if (
            key !== savedRowKey &&
            showSave(rowStatesRef.current[key] || "EMPTY")
          ) {
            unsaved[key] = row;
          }
        }
        loaded = loaded.map((row) => {
          const edited = unsaved[worklistRowKey(row)];
          return edited
            ? {
                ...row,
                resultValue: edited.resultValue,
                multiSelectResultValues: edited.multiSelectResultValues,
                testMethod: edited.testMethod,
                analyzerId: edited.analyzerId,
              }
            : row;
        });
      }
      setRows(loaded);
      setPaging(results?.paging);
      setServerPageSize((previous) =>
        serverPageSizeOf(results?.paging, loaded.length, previous),
      );
      const states: Record<string, RowEditState> = {};
      for (const row of loaded) {
        // one analysis may render N component rows (FR-A′1) — each row keeps
        // its own edit state under its composite key
        states[worklistRowKey(row)] = initialRowState(
          Boolean(row.resultValue) ||
            Boolean(
              row.multiSelectResultValues &&
              row.multiSelectResultValues !== "{}",
            ),
          blocksEntry(row.waitingRun),
          Boolean(row.waitingRun?.held),
          Boolean(row.microbiologyCaseId),
        );
        if (unsaved[worklistRowKey(row)]) {
          states[worklistRowKey(row)] =
            rowStatesRef.current[worklistRowKey(row)];
        }
        if (entry) {
          states[worklistRowKey(row)] = "DIRTY";
        }
      }
      setRowStates(states);
      const loadedByKey: Record<string, string> = {};
      for (const row of loaded) {
        if (row.analyzerId) {
          loadedByKey[worklistRowKey(row)] = row.analyzerId;
        }
      }
      setLoadedAnalyzers(loadedByKey);
      if (!keepUnsaved) {
        otherChangesRef.current = new Set();
        setNoteDrafts({});
        setDilutionDrafts({});
        setReferralDrafts({});
        setRejectDrafts({});
        setInterpretationDrafts({});
        setNceOpenKey(null);
        setExpandedRowKey(
          entry && loaded.length ? worklistRowKey(loaded[0]) : null,
        );
        setStaleInfo({});
        setSaveAllIssues({});
        setEditingAnalysisId(null);
      }
      setLoading(false);
    },
    [],
  );

  /** One server page of the worklist last requested, asked for by Carbon's pagination. */
  const loadWorklistPage = useCallback(
    (pageNumber: number) => {
      if (!worklistUrl.current) {
        return;
      }
      setLoading(true);
      const request = ++worklistRequest.current;
      getFromOpenElisServer(
        worklistUrl.current + "&page=" + pageNumber,
        (results?: WorklistResponse) => {
          if (request === worklistRequest.current) {
            applyLoadedRows(results);
          }
        },
      );
    },
    [applyLoadedRows],
  );

  /**
   * Loads the worklist for the current filters, or for one patient. A patient
   * search sends only {@code patientPK}: /rest/LogbookResults treats a lab
   * unit or date sent alongside as the primary criterion and never reaches
   * its patient branch. {@code patientOverride} {@code null} forces the filter
   * mode while the state still holds a patient (the Clear button).
   */
  const loadWorklist = useCallback(
    (
      labNumberOverride?: string,
      patientOverride?: PatientRecord | null,
      savedRowKey?: string | null,
    ) => {
      setLoading(true);
      const params = new URLSearchParams();
      // guard: when wired directly to onClick the argument is the click
      // event — only a string counts as an override
      const labNumber =
        typeof labNumberOverride === "string" ? labNumberOverride : searchText;
      const patient =
        patientOverride === undefined ? selectedPatient : patientOverride;
      const patientPK = patient?.patientPK || "";
      if (patientPK) {
        params.set("patientPK", patientPK);
      } else {
        if (labNumber) {
          params.set("labNumber", labNumber);
        }
        if (selectedLabUnit) {
          params.set("testSectionId", selectedLabUnit);
        }
        if (collectionDate) {
          params.set("collectionDate", collectionDate);
        }
      }
      params.set("doRange", "false");
      params.set("finished", includeFinished ? "true" : "false");
      worklistUrl.current = "/rest/LogbookResults?" + params.toString();
      const request = ++worklistRequest.current;
      getFromOpenElisServer(
        worklistUrl.current,
        (results?: WorklistResponse) => {
          if (mountedRef.current && request === worklistRequest.current) {
            applyLoadedRows(results, savedRowKey);
          }
        },
      );
      // FRS: the selected Lab Unit (and filters) are the page's primary
      // state — keep them in the URL so refresh and share links reproduce
      // the same worklist
      const urlState = new URLSearchParams(window.location.search);
      const setOrDrop = (key: string, value: string) =>
        value ? urlState.set(key, value) : urlState.delete(key);
      setOrDrop("patientId", patientPK);
      setOrDrop("accessionNumber", patientPK ? "" : labNumber);
      setOrDrop("testSectionId", patientPK ? "" : selectedLabUnit);
      setOrDrop("collectionDate", patientPK ? "" : collectionDate);
      syncUrl(urlState);
    },
    [
      searchText,
      selectedLabUnit,
      collectionDate,
      selectedPatient,
      applyLoadedRows,
      embedded,
      includeFinished,
    ],
  );

  const unsavedRows = useMemo(
    () =>
      rows.filter((row) => showSave(rowStates[worklistRowKey(row)] || "EMPTY")),
    [rows, rowStates],
  );

  /**
   * Asks before a list the user asked for replaces results changed on this
   * page and not yet saved, other than the row named by {@code reloading}
   * (one the user is reloading on purpose). True when nothing would be lost,
   * or when the user agrees to lose it.
   */
  const confirmReplacingChanges = (reloading?: string) => {
    const lost = unsavedRows.filter(
      (row) => worklistRowKey(row) !== reloading,
    ).length;
    return (
      Boolean(runEntry) ||
      !lost ||
      window.confirm(
        intl.formatMessage(
          { id: "label.results.saveAll.replaceWarning" },
          { count: lost },
        ),
      )
    );
  };
  const [labUnitResets, setLabUnitResets] = useState(0);

  /** The patient form auto-selects any ?patientId= it finds on mount, so the parameter goes before the form opens. */
  const openPatientSearch = () => {
    const urlState = new URLSearchParams(window.location.search);
    urlState.delete("patientId");
    syncUrl(urlState);
    setShowPatientSearch(true);
  };

  const selectPatient = (patient: PatientRecord) => {
    if (!confirmReplacingChanges()) {
      return;
    }
    setSelectedPatient(patient);
    setShowPatientSearch(false);
    loadWorklist(undefined, patient);
  };

  const clearPatient = () => {
    if (!confirmReplacingChanges()) {
      return;
    }
    setSelectedPatient(null);
    setShowPatientSearch(false);
    if (selectedLabUnit || searchText || collectionDate) {
      loadWorklist(undefined, null);
      return;
    }
    // a patient worklist still loading must not fill the cleared table
    worklistRequest.current++;
    setRows([]);
    setRowStates({});
    const urlState = new URLSearchParams(window.location.search);
    urlState.delete("patientId");
    syncUrl(urlState);
  };

  useEffect(() => {
    if (selectedLabUnit) {
      loadWorklist();
    }
  }, [selectedLabUnit]);

  // Restore the worklist from the URL: deep links from the in-progress
  // dashboard (?accessionNumber=) and refreshes of a loaded page
  // (?testSectionId=&collectionDate=&status=) reproduce the same view
  useEffect(() => {
    if (embedded) {
      if (embeddedAccession) {
        setSearchText(embeddedAccession);
        loadWorklist(embeddedAccession);
      }
      return;
    }
    const urlState = new URLSearchParams(window.location.search);
    const accession = urlState.get("accessionNumber");
    const unit = urlState.get("testSectionId");
    const date = urlState.get("collectionDate");
    const status = urlState.get("status");
    const patientId = urlState.get("patientId");
    if (status) {
      setStatusFilter(status);
    }
    if (patientId) {
      getFromOpenElisServer(
        "/rest/patient-details?patientID=" + encodeURIComponent(patientId),
        (details: PatientRecord | undefined) => {
          if (details?.patientPK) {
            setSelectedPatient(details);
            loadWorklist(undefined, details);
          }
        },
      );
      return;
    }
    if (date) {
      setCollectionDate(date);
    }
    if (accession) {
      setSearchText(accession);
    }
    if (unit) {
      setSelectedLabUnit(unit); // triggers the worklist load effect
    } else if (accession || date) {
      // loadWorklist here still sees the empty filters of the first render;
      // load once the restored accession and date are in state
      setRestorePending(true);
    }
  }, []);

  useEffect(() => {
    if (restorePending) {
      setRestorePending(false);
      loadWorklist();
    }
  }, [restorePending]);

  // Keep the status chip in the URL too (client-side filter, no refetch)
  useEffect(() => {
    if (embedded) {
      return;
    }
    const urlState = new URLSearchParams(window.location.search);
    if (statusFilter === "ALL") {
      urlState.delete("status");
    } else {
      urlState.set("status", statusFilter);
    }
    const query = urlState.toString();
    window.history.replaceState(
      null,
      "",
      query ? `/Results?${query}` : "/Results",
    );
  }, [statusFilter]);

  const statusCounts = useMemo(() => {
    const counts: Record<string, number> = {};
    for (const row of rows) {
      const key = row.analysisStatusId || "";
      counts[key] = (counts[key] || 0) + 1;
    }
    return counts;
  }, [rows]);

  const heldCount = useMemo(
    () => rows.filter((row) => row.waitingRun?.held).length,
    [rows],
  );
  const filteredRows = useMemo(
    () =>
      (statusFilter === "ALL"
        ? rows
        : rows.filter((row) => row.analysisStatusId === statusFilter)
      ).filter((row) => showHeld || !row.waitingRun?.held),
    [rows, statusFilter, showHeld],
  );

  const pagedRows = filteredRows;

  const history = useHistory();
  const leaveWarning =
    !runEntry && unsavedRows.length > 0
      ? intl.formatMessage(
          { id: "label.results.saveAll.leaveWarning" },
          { count: unsavedRows.length },
        )
      : "";
  useEffect(() => {
    if (!leaveWarning || embedded || !history) {
      return undefined;
    }
    return history.block(leaveWarning);
  }, [leaveWarning, embedded, history]);
  useEffect(() => {
    if (!leaveWarning) {
      return undefined;
    }
    const warn = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = leaveWarning;
      return leaveWarning;
    };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [leaveWarning]);

  // OGC-1200 FR-B4: pending rows of one test can be picked and batched into a
  // run, on the worklist itself, never inside a run or an embedded entry. Picks
  // outlive a search or a page change, so rows found one lab number at a time
  // can be batched together; the server refuses any that stopped being pending.
  const canBatch = !runEntry && !embedded && Boolean(onOpenRun);
  const batchable = (row: WorklistRow, state: RowEditState) =>
    canBatch &&
    state === "EMPTY" &&
    !row.waitingRun &&
    !row.referredOut &&
    Boolean(row.analysisId) &&
    Boolean(row.testId);
  const toggleBatchPick = (row: WorklistRow, picked: boolean) => {
    const analysisId = String(row.analysisId);
    setBatchPicks((current) => {
      const next = { ...current };
      if (picked) {
        next[analysisId] = {
          testId: String(row.testId),
          label: [row.accessionNumber, row.testName].filter(Boolean).join(" "),
        };
      } else {
        delete next[analysisId];
      }
      return next;
    });
  };
  const fullWidth = canBatch ? 12 : 11;
  const [pagerResets, setPagerResets] = useState(0);
  /**
   * Another server page replaces the rows on screen, so it asks first like a
   * new search; a page change the user takes back leaves the pager on the
   * page still shown.
   */
  const requestPage = (pageNumber: number) => {
    if (confirmReplacingChanges()) {
      loadWorklistPage(pageNumber);
    } else {
      setPagerResets((count) => count + 1);
    }
  };
  const arrows = serverPageArrowsProps({
    paging,
    onPageRequest: requestPage,
  });
  const pager = serverPaginationProps({
    paging,
    rowsOnPage: filteredRows.length,
    pageSize: serverPageSize,
    onPageRequest: requestPage,
    intl,
  });

  const visibleAnalysisIds = useMemo(
    () => pagedRows.map((row) => row.analysisId),
    [pagedRows],
  );

  const presence = usePresence(editingAnalysisId, visibleAnalysisIds);

  const handleValueChange = useCallback(
    (
      target: WorklistRow,
      field: "resultValue" | "multiSelectResultValues",
      value: string,
    ) => {
      // FR-A′3: a multi-component analysis renders one row per component —
      // update ONLY the edited row (keyed by analysisId + componentId), never
      // its sibling component rows
      const key = worklistRowKey(target);
      const edited = { ...target, [field]: value };
      const cleared =
        !runEntryRef.current &&
        !String(edited.resultValue ?? "").trim() &&
        (!edited.multiSelectResultValues ||
          edited.multiSelectResultValues === "{}") &&
        !otherChangesRef.current.has(key);
      setRows((current) =>
        current.map((row) =>
          worklistRowKey(row) === key ? { ...row, [field]: value } : row,
        ),
      );
      setRowStates((current) => ({
        ...current,
        [key]: nextRowState(current[key] || "EMPTY", {
          type: cleared ? "VALUE_CLEARED" : "VALUE_CHANGED",
        }),
      }));
      // FR-O3: entering a fresh result counts as having the analysis "open
      // in Edit" — colleagues should see the presence hint for this row too
      setEditingAnalysisId(target.analysisId);
    },
    [],
  );

  // R2 (FR-B1): method/analyzer edits are part of the analysis record — they
  // participate in the same edit-state machine as the value itself
  const handleFieldChange = useCallback(
    (
      target: WorklistRow,
      field: "testMethod" | "analyzerId" | "eqaAnalystId",
      value: string,
    ) => {
      const key = worklistRowKey(target);
      otherChangesRef.current.add(key);
      if (field === "testMethod") {
        methodSetRef.current.add(key);
      }
      setRows((current) =>
        current.map((row) =>
          worklistRowKey(row) === key ? { ...row, [field]: value } : row,
        ),
      );
      setRowStates((current) => ({
        ...current,
        [key]: nextRowState(current[key] || "EMPTY", {
          type: "VALUE_CHANGED",
        }),
      }));
      setEditingAnalysisId(target.analysisId);
    },
    [],
  );

  // R4: a referral or rejection is part of the analysis record — setting a
  // draft dirties the row so it goes through the same Save (e-signature)
  const markRowDirty = useCallback((target: WorklistRow) => {
    const key = worklistRowKey(target);
    otherChangesRef.current.add(key);
    setRowStates((current) => ({
      ...current,
      [key]: nextRowState(current[key] || "EMPTY", { type: "VALUE_CHANGED" }),
    }));
    setEditingAnalysisId(target.analysisId);
  }, []);

  const handleReferralDraftChange = useCallback(
    (target: WorklistRow, draft: ReferralDraft | null) => {
      const key = worklistRowKey(target);
      if (draft) {
        otherChangesRef.current.add(key);
      }
      setReferralDrafts((current) => {
        const next = { ...current };
        if (draft) {
          next[key] = draft;
        } else {
          delete next[key];
        }
        return next;
      });
      // Referring a test out is not a change to its result, so it makes an
      // already saved row savable without unlocking the value or recording the
      // save as a revision. Without this a confirmation referral, which is raised
      // precisely when a result already exists, could not be saved at all.
      // Withdrawing the referral again takes the row back to plain saved.
      setRowStates((current) => ({
        ...current,
        [key]: nextRowState(current[key] || "EMPTY", {
          type: draft ? "DISPOSITION_CHANGED" : "DISPOSITION_CLEARED",
        }),
      }));
      if (draft) {
        setEditingAnalysisId(target.analysisId);
      }
    },
    [],
  );

  /**
   * The reference laboratory's own report date belongs to the referral, so
   * recording it makes an already-saved row savable without unlocking the
   * result or counting the save as a revision of it.
   */
  const handleReferenceLabReportDateChange = useCallback(
    (target: WorklistRow, value: string) => {
      const key = worklistRowKey(target);
      if (value.trim()) {
        otherChangesRef.current.add(key);
      }
      setReferenceLabReportDates((current) => ({ ...current, [key]: value }));
      setRowStates((current) => ({
        ...current,
        [key]: nextRowState(current[key] || "EMPTY", {
          type: value.trim() ? "DISPOSITION_CHANGED" : "DISPOSITION_CLEARED",
        }),
      }));
    },
    [],
  );

  const handleRejectDraftChange = useCallback(
    (target: WorklistRow, draft: RejectDraft | null) => {
      const key = worklistRowKey(target);
      setRejectDrafts((current) => {
        const next = { ...current };
        if (draft) {
          next[key] = draft;
        } else {
          delete next[key];
        }
        return next;
      });
      if (draft) {
        markRowDirty(target);
      }
    },
    [markRowDirty],
  );

  const handleInterpretationDraftChange = useCallback(
    (target: WorklistRow, draft: string | null) => {
      const key = worklistRowKey(target);
      setInterpretationDrafts((current) => {
        const next = { ...current };
        if (draft !== null) {
          next[key] = draft;
        } else {
          delete next[key];
        }
        return next;
      });
      if (draft !== null) {
        markRowDirty(target);
      }
    },
    [markRowDirty],
  );

  /**
   * OGC-1684: a phrase code typed in a row's note or interpretation before the
   * phrases loaded waits for them; the row's Save and Save all wait with it,
   * so a save never sends the code instead of the phrase.
   */
  const handlePhrasePendingChange = useCallback(
    (key: string, field: string, pending: boolean) => {
      const id = `${key}|${field}`;
      setPhrasesPending((current) => {
        if (Boolean(current[id]) === pending) return current;
        const next = { ...current };
        if (pending) {
          next[id] = true;
        } else {
          delete next[id];
        }
        return next;
      });
    },
    [],
  );

  // FR-E3: the disposition chosen alongside an NCE applies once the NCE is
  // filed. Cancel/Retest call their shipped endpoints; Reject arms the legacy
  // rejection on the row so the e-signature Save applies it (FR-A4). The rows
  // reload once Cancel/Retest is applied, keeping every other row's unsaved edit;
  // a refusal shows the server's reason and claims nothing was done.
  const handleNceApplyDisposition = useCallback(
    (target: WorklistRow, disposition: NceDisposition, reasonId: string) => {
      // the NCE itself is filed by this point (this runs on submit success);
      // surface the analysis-level flag immediately — a full reload recomputes
      // it server-side (QAService)
      setRows((current) =>
        current.map((row) =>
          row.analysisId === target.analysisId
            ? { ...row, nonconforming: true }
            : row,
        ),
      );
      if (disposition === "REJECT") {
        if (reasonId) {
          handleRejectDraftChange(target, { rejectReasonId: reasonId });
          addNotification({
            kind: NotificationKinds.info,
            title: intl.formatMessage({ id: "label.results.nce.report" }),
            message: intl.formatMessage({
              id: "label.results.nce.disposition.rejectArmed",
            }),
          });
          setNotificationVisible(true);
        }
        return;
      }
      const requests = dispositionRequests(disposition, target);
      if (requests.length === 0) {
        return;
      }
      const runNext = (index: number) => {
        if (index >= requests.length) {
          addNotification({
            kind: NotificationKinds.success,
            title: intl.formatMessage({ id: "label.results.nce.report" }),
            message: intl.formatMessage({
              id:
                disposition === "CANCEL"
                  ? "label.results.nce.disposition.cancelled"
                  : "label.results.nce.disposition.retested",
            }),
          });
          setNotificationVisible(true);
          loadWorklist(undefined, undefined, worklistRowKey(target));
          return;
        }
        postToOpenElisServerJsonResponse<{
          success?: boolean;
          message?: string;
        }>(
          requests[index].url,
          JSON.stringify(requests[index].body),
          (response) => {
            if (response?.success === true) {
              runNext(index + 1);
              return;
            }
            addNotification({
              kind: NotificationKinds.error,
              title: intl.formatMessage({ id: "label.results.nce.report" }),
              message: intl.formatMessage(
                { id: "label.results.nce.disposition.failed" },
                { reason: response?.message || "" },
              ),
            });
            setNotificationVisible(true);
          },
        );
      };
      runNext(0);
    },
    [
      handleRejectDraftChange,
      addNotification,
      setNotificationVisible,
      intl,
      loadWorklist,
    ],
  );

  const handleEdit = useCallback((target: WorklistRow) => {
    const key = worklistRowKey(target);
    // Edit the value that is stored, not the one that is reported. They differ
    // whenever reporting formats — a numeric result on a test configured for no
    // decimal places reports 23.7 as "23" — and an editor seeded from the
    // reported value writes it back over the stored one, truncating the
    // patient's result and booking the loss to the technician (OGC-1179).
    setRows((current) =>
      current.map((row) =>
        worklistRowKey(row) === key && typeof row.rawResultValue === "string"
          ? { ...row, resultValue: row.rawResultValue }
          : row,
      ),
    );
    setRowStates((current) => ({
      ...current,
      [key]: nextRowState(current[key] || "SAVED", {
        type: "EDIT_CLICKED",
      }),
    }));
    setEditingAnalysisId(target.analysisId);
  }, []);

  /**
   * OGC-1200 FR-C4: a control recorded on a row in its run of one holds the
   * test's rows when it fails, and releases them once the run no longer holds
   * the test, without a reload.
   */
  const handleRowHoldChange = useCallback(
    (target: WorklistRow, waitingRun: WaitingRun | null) => {
      const sameAnalysis = rowsRef.current.filter(
        (row) => row.analysisId === target.analysisId,
      );
      setRows((current) =>
        current.map((row) =>
          row.analysisId === target.analysisId
            ? { ...row, waitingRun: waitingRun ?? undefined }
            : row,
        ),
      );
      setRowStates((current) => {
        const next = { ...current };
        for (const row of sameAnalysis) {
          next[worklistRowKey(row)] = initialRowState(
            Boolean(row.resultValue) ||
              Boolean(
                row.multiSelectResultValues &&
                row.multiSelectResultValues !== "{}",
              ),
            blocksEntry(waitingRun),
            Boolean(waitingRun?.held),
            Boolean(row.microbiologyCaseId),
          );
        }
        return next;
      });
    },
    [],
  );

  const handleSaveResponse = useCallback(
    (
      target: WorklistRow,
      response: SaveResponse | undefined,
      savedInterpretation?: string,
      quiet = false,
      changedOnTheWay = false,
    ): SaveOutcome => {
      const key = worklistRowKey(target);
      if (response && response.status === 409 && response.waitingRun) {
        // OGC-1200 FR-D3: an analyzer value reached a run after the worklist
        // loaded. The row becomes the run's, and nothing typed here is kept.
        const waitingRun = response.waitingRun;
        setRows((current) =>
          current.map((row) =>
            row.analysisId === target.analysisId
              ? { ...row, waitingRun, resultValue: "" }
              : row,
          ),
        );
        setRowStates((current) => {
          const next = { ...current, [key]: "WAITING" as RowEditState };
          for (const sibling of rowsRef.current) {
            if (sibling.analysisId === target.analysisId) {
              next[worklistRowKey(sibling)] = "WAITING";
            }
          }
          return next;
        });
        const waitingMessage =
          serverMessage(response) ||
          intl.formatMessage(
            { id: "run.tag.waiting" },
            { runId: waitingRun.label },
          );
        if (!quiet) {
          addNotification({
            title: intl.formatMessage({ id: "notification.title" }),
            message: waitingMessage,
            kind: NotificationKinds.error,
          });
          setNotificationVisible(true);
        }
        return { ok: false, message: waitingMessage };
      }
      if (
        response &&
        response.status === 409 &&
        runEntryRef.current &&
        !response.analysisLastupdated
      ) {
        const notInRunMessage =
          serverMessage(response) ||
          intl.formatMessage({ id: "run.entry.notInRun" });
        if (!quiet) {
          addNotification({
            title: intl.formatMessage({ id: "notification.title" }),
            message: notInRunMessage,
            kind: NotificationKinds.error,
          });
          setNotificationVisible(true);
        }
        return { ok: false, message: notInRunMessage };
      }
      if (response && response.status === 409) {
        // FR-O2: the stale editor loses — nothing merged, refresh offered.
        setStaleInfo((current) => ({
          ...current,
          [key]: {
            modifiedBy: response.modifiedBy,
            modifiedAt: response.modifiedAt,
          },
        }));
        setRowStates((current) => ({
          ...current,
          [key]: nextRowState(current[key] || "EDITING", {
            type: "SAVE_REJECTED_STALE",
          }),
        }));
        return { ok: false };
      }
      if (!response || requestFailed(response)) {
        const failureMessage =
          serverMessage(response) ||
          intl.formatMessage({
            id:
              !response || response.status === 0
                ? "error.results.save.noResponse"
                : "error.save.msg",
          });
        if (!quiet) {
          addNotification({
            title: intl.formatMessage({ id: "notification.title" }),
            message: failureMessage,
            kind: NotificationKinds.error,
          });
          setNotificationVisible(true);
        }
        return { ok: false, message: failureMessage };
      }
      setRowStates((current) => ({
        ...current,
        [key]: nextRowState(current[key] || "EDITING", {
          type: "SAVE_SUCCEEDED",
          changedSince: changedOnTheWay,
        }),
      }));
      // the version token is per ANALYSIS — refresh it on every component row
      // of this analysis so a sibling save isn't falsely rejected. The status
      // follows the save too, so the Status column and the filter counts
      // describe the worklist as the save left it (OGC-1179); a component row
      // carries its own part's status, which the save reports per part.
      // The SAVED row must also adopt the persisted resultId: a row saved
      // from the blank placeholder state would otherwise keep resultId null
      // and every later save would INSERT a duplicate result for the
      // component instead of updating it. It adopts the persisted value in
      // both forms too, so a row edited twice without a reload edits what is
      // stored the second time as well.
      setRows((current) =>
        current.map((row) => {
          if (row.analysisId !== target.analysisId) {
            return row;
          }
          const updated = { ...row };
          if (response.analysisLastupdated) {
            updated.analysisLastupdated = response.analysisLastupdated;
          }
          const componentStatusId =
            row.testResultComponentId &&
            response.componentStatusIds?.[row.testResultComponentId];
          if (componentStatusId) {
            updated.analysisStatusId = componentStatusId;
          } else if (
            response.analysisStatusId &&
            (!row.testResultComponentId || worklistRowKey(row) === key)
          ) {
            updated.analysisStatusId = response.analysisStatusId;
          }
          if (response.referredOut) {
            updated.referredOut = true;
          }
          if (response.analysisNotes) {
            updated.analysisNotes = response.analysisNotes;
          } else if (
            savedInterpretation &&
            savedInterpretation.trim() &&
            worklistRowKey(row) === key
          ) {
            const existing = updated.analysisNotes || [];
            updated.analysisNotes = [
              ...existing,
              {
                text: savedInterpretation.trim(),
                subject: "Interpretation",
                noteType: "E",
                testResultComponentId: row.testResultComponentId as
                  | string
                  | undefined,
              },
            ];
          }
          if (worklistRowKey(row) === key) {
            if (response.resultId && !updated.resultId) {
              updated.resultId = response.resultId;
            }
            if (typeof response.rawResultValue === "string") {
              updated.rawResultValue = response.rawResultValue;
            }
            if (typeof response.resultValue === "string" && !changedOnTheWay) {
              updated.resultValue = response.resultValue;
            }
          }
          return updated;
        }),
      );
      setStaleInfo((current) => {
        const next = { ...current };
        delete next[key];
        return next;
      });
      setSaveAllIssues((current) => {
        if (!(key in current)) {
          return current;
        }
        const next = { ...current };
        delete next[key];
        return next;
      });
      if (!changedOnTheWay) {
        setEditingAnalysisId((current) =>
          current === target.analysisId ? null : current,
        );
      }
      const triggered = [
        ...(response.reflex || []),
        ...(response.calculated || []),
      ];
      const outcome: SaveOutcome = { ok: true, triggered };
      if (quiet) {
        return outcome;
      }
      addNotification({
        title: intl.formatMessage({ id: "notification.title" }),
        message:
          intl.formatMessage({ id: "success.save.msg" }) +
          (triggered.length
            ? " " +
              intl.formatMessage({ id: "label.results.reflexTriggered" }) +
              " " +
              triggered.join(", ")
            : ""),
        kind: NotificationKinds.success,
      });
      setNotificationVisible(true);
      // A reflex or calculation adds analyses to this order that the save
      // response only names. Naming them in a toast and leaving the worklist
      // as it was asks the user to refresh to see the work they just caused,
      // so the rows are re-read when — and only when — some were generated,
      // keeping every other row's unsaved edit rather than discarding it.
      if (triggered.length) {
        loadWorklist(undefined, undefined, changedOnTheWay ? null : key);
      }
      return outcome;
    },
    [addNotification, intl, setNotificationVisible, loadWorklist],
  );

  const latestRow = (key: string) =>
    rowsRef.current.find((candidate) => worklistRowKey(candidate) === key);

  const stillUnsaved = (key: string) =>
    showSave(rowStatesRef.current[key] || "EMPTY");

  /**
   * A row and its drafts as they stand, leaving out what a save of another
   * part of the same analysis updates (its version, status, notes and
   * referral), so only the user's own edits count as a change.
   */
  const editsOf = (key: string, row: WorklistRow) => {
    const {
      analysisLastupdated: _version,
      analysisStatusId: _status,
      analysisNotes: _notes,
      referredOut: _referred,
      ...edited
    } = row;
    const drafts = draftsRef.current;
    return JSON.stringify([
      edited,
      drafts.noteDrafts[key] ?? null,
      drafts.dilutionDrafts[key] ?? null,
      drafts.referralDrafts[key] ?? null,
      drafts.referenceLabReportDates[key] ?? null,
      drafts.rejectDrafts[key] ?? null,
      drafts.interpretationDrafts[key] ?? null,
    ]);
  };

  /**
   * A referral the user opened rides the save only when it names the reference
   * laboratory and the reason. One missing either is refused rather than
   * dropped, so a save never reads as having referred a test it did not: this
   * returns the refusal, or "" when the row has no incomplete referral.
   */
  const incompleteReferral = useCallback(
    (key: string) => {
      const draft = draftsRef.current.referralDrafts[key];
      return draft && (!draft.referredInstituteId || !draft.referralReasonId)
        ? intl.formatMessage({ id: "label.results.referral.incomplete" })
        : "";
    },
    [intl],
  );

  const saveRow = useCallback(
    (
      row: WorklistRow,
      acknowledged: { critical: boolean; invalid: boolean } = {
        critical: false,
        invalid: false,
      },
      signingGrant: string | null = null,
      onOutcome?: (outcome: SaveOutcome) => void,
    ) => {
      // FR-O1: the payload names and carries exactly this analysis — never
      // the page. Untouched rows cannot be re-submitted or defaulted.
      const item: Record<string, unknown> = { ...row, isModified: true };
      item.criticalAcknowledged = acknowledged.critical;
      item.invalidResultConfirmed = acknowledged.invalid;
      // A referral saved against an already-saved result must leave that result
      // exactly as stored. The row carries the value the test reports, which is
      // rounded, so posting it back would quietly rewrite the stored one.
      if (!writesResultValue(rowStates[worklistRowKey(row)] || "EMPTY")) {
        item.resultValue = row.rawResultValue ?? row.resultValue;
      } else {
        item.rawResultValue = row.resultValue;
      }
      delete item.result;
      delete item.analysisNotes;
      // attachments live in order_attachment now (OGC-811); round-tripping
      // the legacy inline resultFile would clone a result_file row per save
      delete item.resultFile;
      // TestResultItem serializes reportable as "Y"/"N" but deserializes it
      // as boolean — same normalization the legacy page applies before POST
      item.reportable = item.reportable !== "N";
      // If the user didn't explicitly pick or clear a method, persist the test's
      // defaultMethodId (matching what ExpandedPanel visually pre-selected)
      if (
        !item.testMethod &&
        !methodSetRef.current.has(worklistRowKey(row)) &&
        writesResultValue(rowStates[worklistRowKey(row)] || "EMPTY")
      ) {
        const defaultMethodId = getDefaultMethodId(
          row.testId as string | undefined,
        );
        if (defaultMethodId) {
          item.testMethod = defaultMethodId;
        }
      }
      const key = worklistRowKey(row);
      const incomplete = incompleteReferral(key);
      if (incomplete) {
        if (onOutcome) {
          onOutcome({ ok: false, message: incomplete });
          return;
        }
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message: incomplete,
          kind: NotificationKinds.error,
        });
        setNotificationVisible(true);
        return;
      }
      const sent = draftsRef.current;
      const sentEdits = editsOf(key, row);
      // R2 (FR-J1/J2): the dual-axis note — visibility chosen, context auto-set
      // from the edit-state machine (Modification when editing a saved result)
      const noteDraft = sent.noteDrafts[key];
      if (noteDraft && noteDraft.text.trim()) {
        item.note = noteDraft.text.trim();
        item.noteVisibility = noteDraft.visibility;
        item.noteContext = isModifyingSavedResult(rowStates[key] || "EMPTY")
          ? "MODIFICATION"
          : "ENTRY";
      }
      // R2 (FR-D5): dilution provenance — the reported value is already in
      // resultValue; factor + measured value ride along for the audit note
      const dilution = sent.dilutionDrafts[key];
      if (dilution && dilution.factor.trim()) {
        item.dilutionFactor = dilution.factor.trim();
        item.measuredValue = dilution.measuredValue.trim();
      }
      // R4 (FR-F2/F3): the referral rides the row's save — legacy
      // handleReferrals path; the referred test is this row's own test (no
      // test-to-perform field per FRS)
      const referral = sent.referralDrafts[key];
      if (
        referral &&
        referral.referredInstituteId &&
        referral.referralReasonId
      ) {
        item.refer = true;
        item.referredOut = true;
        item.referralItem = {
          referralReasonId: referral.referralReasonId,
          referredInstituteId: referral.referredInstituteId,
          referredSendDate: referral.referredSendDate,
          referredTestId: row.testId,
        };
      }
      // A result typed in for a test already at a reference laboratory: carry
      // that laboratory's own report date so the referral records it.
      const reportedOn = sent.referenceLabReportDates[key];
      if (row.referredOut && reportedOn && reportedOn.trim()) {
        item.referralItem = {
          ...(item.referralItem || {}),
          referredReportDate: reportedOn.trim(),
        };
      }
      // R4 (FR-E3): reject disposition — legacy shadowRejected mechanics
      // (clears the value, writes the rejection-reason note, TechnicalRejected)
      const reject = sent.rejectDrafts[key];
      if (reject && reject.rejectReasonId) {
        item.rejected = true;
        item.shadowRejected = true;
        item.rejectReasonId = reject.rejectReasonId;
      }
      // R7 (FR-G1): interpretation rides the save as a report-visible note
      const interpretation = sent.interpretationDrafts[key];
      if (interpretation && interpretation.trim()) {
        item.interpretation = interpretation.trim();
      }
      const entry = runEntryRef.current;
      const payload: Record<string, unknown> = { testResult: item };
      if (entry?.runRowId) {
        payload.runRowId = entry.runRowId;
      }
      if (signingGrant) {
        payload.signingGrant = signingGrant;
      }
      postToOpenElisServerJsonResponse(
        `/rest/results-entry/analysis/${row.analysisId}/result`,
        JSON.stringify(payload),
        (response: SaveResponse | undefined) => {
          const refusal = acknowledgementRefusal(response);
          if (!mountedRef.current) {
            if (!refusal && !requestFailed(response)) {
              entry?.onAccepted?.();
              onOutcome?.({ ok: true });
              return;
            }
            addNotification({
              title: intl.formatMessage({ id: "notification.title" }),
              message: intl.formatMessage(
                { id: "error.results.save.closedRow" },
                {
                  accession: row.accessionNumber,
                  reason:
                    serverMessage(response) ||
                    intl.formatMessage({
                      id: refusal
                        ? "error.results.save.closedRowAlert"
                        : "error.results.save.noResponse",
                    }),
                },
              ),
              kind: NotificationKinds.error,
            });
            setNotificationVisible(true);
            onOutcome?.({ ok: false });
            return;
          }
          if (refusal) {
            if (onOutcome) {
              onOutcome({
                ok: false,
                message: intl.formatMessage({
                  id: "label.results.saveAll.alertOwed",
                }),
              });
              return;
            }
            setResultAlert({
              key,
              row,
              alerts: refusal.alerts,
              phase: "refusal",
              customCriticalMessage: refusal.customCriticalMessage,
              signingGrant,
            });
            return;
          }
          const current = latestRow(key);
          const changedOnTheWay =
            current !== undefined && editsOf(key, current) !== sentEdits;
          const outcome = handleSaveResponse(
            row,
            response,
            interpretation,
            Boolean(onOutcome),
            changedOnTheWay,
          );
          if (!requestFailed(response)) {
            // #3530: reconcile fallback reagent entries after result save succeeds
            const pendingReagents = reagentDrafts[key];
            if (pendingReagents && !reject?.rejectReasonId) {
              const resolvedEntries = pendingReagents
                .filter(
                  (entry) =>
                    entry.state === "resolved" &&
                    entry.lotId &&
                    Number(entry.quantityUsed) > 0,
                )
                .map((entry) => ({
                  reagentLotId: entry.lotId,
                  quantityUsed: Number(entry.quantityUsed),
                  unit: entry.unit || null,
                }));
              const hadPriorUsage =
                Boolean(reagentHadSavedUsage[key]) ||
                pendingReagents.some((entry) => (entry.savedQuantity ?? 0) > 0);
              if (resolvedEntries.length > 0 || hadPriorUsage) {
                const persistedResultId =
                  (response as { resultId?: string | number } | undefined)
                    ?.resultId ?? row.resultId;
                postToOpenElisServerJsonResponse(
                  "/rest/inventory/reagent-consumption-events/reconcile-result",
                  JSON.stringify({
                    analysisId: Number(row.analysisId),
                    testResultId: persistedResultId
                      ? Number(persistedResultId)
                      : null,
                    testId: row.testId || null,
                    entries: resolvedEntries,
                  }),
                  (reconcileResp?: {
                    errors?: ReagentSyncFailure[];
                    error?: string;
                    message?: string;
                    status?: number;
                  }) => {
                    const failures = Array.isArray(reconcileResp?.errors)
                      ? reconcileResp.errors
                      : [];
                    const transportOrServerError =
                      !reconcileResp ||
                      Boolean(reconcileResp.error) ||
                      (typeof reconcileResp.status === "number" &&
                        reconcileResp.status >= 400);
                    if (failures.length > 0) {
                      setReagentSyncFailures((current) => ({
                        ...current,
                        [key]: failures,
                      }));
                      addNotification({
                        title: intl.formatMessage({
                          id: "label.results.reagents.reconcileTitle",
                        }),
                        message: intl.formatMessage(
                          { id: "label.results.reagents.reconcileDetail" },
                          {
                            0:
                              failures[0].lotNumber ||
                              String(failures[0].lotId || ""),
                            1: failures[0].message || failures[0].code || "",
                          },
                        ),
                        kind: NotificationKinds.error,
                      });
                      setNotificationVisible(true);
                    } else if (transportOrServerError) {
                      const errorMessage =
                        reconcileResp?.error ||
                        reconcileResp?.message ||
                        String(reconcileResp?.status ?? "error");
                      setReagentSyncFailures((current) => ({
                        ...current,
                        [key]: [{ message: errorMessage }],
                      }));
                      addNotification({
                        title: intl.formatMessage({
                          id: "label.results.reagents.reconcileTitle",
                        }),
                        message: intl.formatMessage(
                          {
                            id: "label.results.reagents.reconcileGenericError",
                          },
                          { 0: errorMessage },
                        ),
                        kind: NotificationKinds.error,
                      });
                      setNotificationVisible(true);
                    } else {
                      setReagentSyncFailures((current) => {
                        const next = { ...current };
                        delete next[key];
                        return next;
                      });
                    }
                    setReagentReloadVersions((current) => ({
                      ...current,
                      [key]: (current[key] || 0) + 1,
                    }));
                  },
                );
              }
            } else if (reject?.rejectReasonId) {
              setReagentReloadVersions((current) => ({
                ...current,
                [key]: (current[key] || 0) + 1,
              }));
            }
            // Only what this save sent is cleared: a draft changed while it was
            // on its way is not saved yet, so it stays. The referral now holds
            // the report date, so the row must not carry it into its next save.
            setNoteDrafts(withoutSent(key, sent.noteDrafts[key]));
            setDilutionDrafts(withoutSent(key, sent.dilutionDrafts[key]));
            setReferralDrafts(withoutSent(key, sent.referralDrafts[key]));
            setReferenceLabReportDates(
              withoutSent(key, sent.referenceLabReportDates[key]),
            );
            setRejectDrafts(withoutSent(key, sent.rejectDrafts[key]));
            setInterpretationDrafts(
              withoutSent(key, sent.interpretationDrafts[key]),
            );
            entry?.onAccepted?.();
          }
          onOutcome?.(outcome);
        },
      );
    },
    [
      handleSaveResponse,
      noteDrafts,
      dilutionDrafts,
      referralDrafts,
      referenceLabReportDates,
      rejectDrafts,
      interpretationDrafts,
      reagentDrafts,
      reagentHadSavedUsage,
      incompleteReferral,
      rowStates,
      addNotification,
      setNotificationVisible,
      intl,
    ],
  );

  const owedAlerts = useCallback(
    (row: WorklistRow) =>
      owedResultAlerts(row, {
        alertInvalidResults,
        writesValue: writesResultValue(
          rowStates[worklistRowKey(row)] || "EMPTY",
        ),
      }),
    [alertInvalidResults, rowStates],
  );

  const isConfirmed = (key: string, alert: ResultAlert) => {
    const confirmed = confirmedRef.current[key];
    return Boolean(
      confirmed &&
      confirmed.value === alert.value &&
      confirmed.kinds.includes(alert.kind),
    );
  };

  const markConfirmed = (key: string, alerts: ResultAlert[]) => {
    if (!alerts.length) {
      return;
    }
    const previous = confirmedRef.current[key];
    const kinds =
      previous && previous.value === alerts[0].value ? previous.kinds : [];
    confirmedRef.current = {
      ...confirmedRef.current,
      [key]: {
        value: alerts[0].value,
        kinds: [...kinds, ...alerts.map((alert) => alert.kind)],
      },
    };
  };

  // OGC-1417: a value outside the valid range is questioned as soon as the
  // field is left, keeping what was typed so it can be corrected. Leaving it
  // for a button (Save) is not leaving it: Save asks before signing.
  const handleValueBlur = useCallback(
    (row: WorklistRow, nextFocus?: EventTarget | null) => {
      if (nextFocus instanceof HTMLElement && nextFocus.closest("button")) {
        return;
      }
      const key = worklistRowKey(row);
      const alerts = owedAlerts(row).filter(
        (alert) => alert.kind === "INVALID" && !isConfirmed(key, alert),
      );
      if (alerts.length) {
        setResultAlert({ key, row, alerts, phase: "entry" });
      }
    },
    [owedAlerts],
  );

  /**
   * The checks a row's save makes before anything is signed for it. A row its
   * save would refuse (an EQA result with no analyst, a result of a test that
   * records its instrument with none named, an incomplete referral) is refused
   * here, so no signature is recorded for a save that cannot happen. A value
   * accepted from a run names the run's instrument already. Then (OGC-1417) a
   * critical value is acknowledged, and a value
   * outside the valid range confirmed: the pop-up comes first and the
   * signature only once the user has answered it. Quiet refusals leave the
   * message to the caller (Save all shows it on the row).
   */
  const beforeSign = useCallback(
    (row: WorklistRow, quiet = false) =>
      new Promise<void>((resolve, reject) => {
        const key = worklistRowKey(row);
        const answered = Boolean(
          row.resultValue || row.multiSelectResultValues,
        );
        const refusal =
          row.eqaPerAnalyst && !row.eqaAnalystId && answered
            ? intl.formatMessage({ id: "eqa.result.analystRequired" })
            : row.instrumentRequired && !row.analyzerId && answered
              ? intl.formatMessage({
                  id: "analyzer.picker.instrumentRequired",
                })
              : incompleteReferral(key);
        if (refusal) {
          if (!quiet) {
            addNotification({
              title: intl.formatMessage({ id: "notification.title" }),
              message: refusal,
              kind: NotificationKinds.error,
            });
            setNotificationVisible(true);
          }
          reject(new Error(refusal));
          return;
        }
        const reagentError = reagentValidationErrors[key];
        if (reagentError) {
          if (!quiet) {
            addNotification({
              title: intl.formatMessage({ id: "notification.title" }),
              message: reagentError,
              kind: NotificationKinds.error,
            });
            setNotificationVisible(true);
          }
          reject(new Error(reagentError));
          return;
        }
        const alerts = owedAlerts(row).filter(
          (alert) => !isConfirmed(key, alert),
        );
        if (!alerts.length) {
          resolve();
          return;
        }
        decisionRef.current = { resolve, reject };
        setResultAlert({
          key,
          row,
          alerts,
          phase: "beforeSign",
          customCriticalMessage: configurationProperties?.customCriticalMessage,
        });
      }),
    [
      owedAlerts,
      reagentValidationErrors,
      incompleteReferral,
      configurationProperties,
      addNotification,
      intl,
      setNotificationVisible,
    ],
  );

  const acknowledgedFor = useCallback(
    (row: WorklistRow) => {
      const key = worklistRowKey(row);
      const confirmed = owedAlerts(row).filter((alert) =>
        isConfirmed(key, alert),
      );
      return {
        critical: confirmed.some((alert) => alert.kind === "CRITICAL"),
        invalid: confirmed.some((alert) => alert.kind === "INVALID"),
      };
    },
    [owedAlerts],
  );

  /**
   * The row's own Save, with the grant its ceremony gave it (none with
   * electronic signatures off): the server records the row's signature with
   * this save, and only if the save commits.
   */
  const handleSave = useCallback(
    (row: WorklistRow, signed?: SigningGrant[] | object | null) => {
      const grant = Array.isArray(signed) ? signed[0]?.signingGrant : null;
      saveRow(row, acknowledgedFor(row), grant ?? null);
    },
    [acknowledgedFor, saveRow],
  );

  /**
   * Ends a Save all run: each row it left unsaved shows why, and one summary
   * says how many saved and how many need attention.
   */
  const finishSaveAll = (
    saved: number,
    attention: number,
    issues: Record<string, string>,
    triggered: string[],
  ) => {
    if (mountedRef.current) {
      setSaveAllIssues(issues);
      setSavingAll(false);
    }
    addNotification({
      title: intl.formatMessage({ id: "notification.title" }),
      message:
        intl.formatMessage(
          { id: "label.results.saveAll.summary" },
          { saved, attention },
        ) +
        (triggered.length
          ? " " +
            intl.formatMessage({ id: "label.results.reflexTriggered" }) +
            " " +
            triggered.join(", ")
          : ""),
      kind: attention ? NotificationKinds.warning : NotificationKinds.success,
    });
    setNotificationVisible(true);
  };

  /**
   * Save all, first step: puts every changed row through the checks its own
   * Save makes before signing, one row at a time, and returns the rows that
   * passed for the signature ceremony, each with the meaning its own Save
   * would sign.
   */
  const prepareSaveAll = async () => {
    setSavingAll(true);
    setSaveAllIssues({});
    const issues: Record<string, string> = {};
    const checked: SaveAllRow[] = [];
    for (const listed of unsavedRows) {
      const key = worklistRowKey(listed);
      const row = latestRow(key);
      if (!row || !stillUnsaved(key)) {
        continue;
      }
      try {
        await beforeSign(row, true);
        const confirmed = latestRow(key) || row;
        checked.push({
          key,
          row: confirmed,
          confirmed: editsOf(key, confirmed),
        });
      } catch (reason) {
        issues[key] =
          reason instanceof Error &&
          reason.message &&
          reason.message !== "corrected"
            ? reason.message
            : intl.formatMessage({ id: "label.results.saveAll.corrected" });
      }
    }
    if (!checked.length) {
      finishSaveAll(0, Object.keys(issues).length, issues, []);
      return [];
    }
    saveAllRef.current = { rows: checked, issues };
    return checked.map(({ key, row }) =>
      signedResult(row, rowStatesRef.current[key] || "EMPTY"),
    );
  };

  /**
   * Save all, second step: saves the checked rows one after another, each
   * with its own signing grant (none with electronic signatures off). Each row
   * is read as it stands after the saves before it, so a second part of an
   * analysis carries the version the first part's save returned. A row
   * changed since the user confirmed Save all is not saved under that
   * confirmation; it keeps its change and, like every row the run cannot
   * save, says why. Rows not sent because the page was left count as needing
   * attention.
   */
  const saveAll = async (grants: SigningGrant[] | null) => {
    const batch = saveAllRef.current;
    saveAllRef.current = null;
    if (!batch) {
      setSavingAll(false);
      return;
    }
    const issues = { ...batch.issues };
    let attention = Object.keys(issues).length;
    let saved = 0;
    let lastSavedKey: string | undefined;
    const triggered: string[] = [];
    for (let index = 0; index < batch.rows.length; index++) {
      const { key, confirmed } = batch.rows[index];
      if (!mountedRef.current) {
        attention += batch.rows.length - index;
        break;
      }
      const row = latestRow(key);
      if (!row || !stillUnsaved(key) || editsOf(key, row) !== confirmed) {
        issues[key] = intl.formatMessage({
          id: "label.results.saveAll.changed",
        });
        attention++;
        continue;
      }
      const outcome = await new Promise<SaveOutcome>((resolve) =>
        saveRow(
          row,
          acknowledgedFor(row),
          grants?.[index]?.signingGrant ?? null,
          resolve,
        ),
      );
      if (outcome.ok) {
        saved++;
        lastSavedKey = key;
        triggered.push(...(outcome.triggered || []));
      } else {
        attention++;
        if (outcome.message) {
          issues[key] = outcome.message;
        }
      }
    }
    finishSaveAll(saved, attention, issues, triggered);
    if (triggered.length && mountedRef.current) {
      loadWorklist(undefined, undefined, lastSavedKey);
    }
  };

  const cancelSaveAll = () => {
    const batch = saveAllRef.current;
    saveAllRef.current = null;
    setSaveAllIssues(batch?.issues || {});
    setSavingAll(false);
  };

  const saveAllLabel = intl.formatMessage(
    { id: runEntry ? "label.results.acceptAll" : "label.results.saveAll" },
    { count: unsavedRows.length },
  );

  const confirmResultAlert = () => {
    if (!resultAlert) {
      return;
    }
    const { key, alerts, phase } = resultAlert;
    setResultAlert(null);
    markConfirmed(key, alerts);
    if (phase === "beforeSign") {
      decisionRef.current?.resolve();
      decisionRef.current = null;
    } else if (phase === "refusal") {
      const latest =
        rows.find((candidate) => worklistRowKey(candidate) === key) ||
        resultAlert.row;
      saveRow(
        latest,
        {
          critical: alerts.some((alert) => alert.kind === "CRITICAL"),
          invalid: alerts.some((alert) => alert.kind === "INVALID"),
        },
        resultAlert.signingGrant ?? null,
      );
    }
  };

  const correctResultAlert = () => {
    if (!resultAlert) {
      return;
    }
    const inputId = `unifiedResultValue-${resultAlert.key}`;
    setResultAlert(null);
    decisionRef.current?.reject(new Error("corrected"));
    decisionRef.current = null;
    window.setTimeout(() => {
      if (!resultAlertRef.current) {
        document.getElementById(inputId)?.focus();
      }
    }, 0);
  };

  // Gallery parity: accession leads (mono accent), identity as a sub-line, a
  // patient initials avatar on clinical rows (FR-M2/M3: no patient identity
  // outside CLINICAL — sample context replaces it)
  const subjectCell = (row: WorklistRow): React.ReactNode => {
    const accession = row.accessionNumber || "";
    const subline =
      domain === "CLINICAL"
        ? [row.patientName, row.patientInfo].filter(Boolean).join(" · ")
        : row.sampleType || "";
    return (
      <div className="unifiedSubjectCell">
        {domain === "CLINICAL" && (
          <Avatar name={row.patientName} id={row.patientId as string} />
        )}
        <div>
          <div className="unifiedAccession">
            {accession}
            {Boolean(row.eqaSample) && <EQABadge priority={row.eqaPriority} />}
          </div>
          {subline && <div className="unifiedSubjectSub">{subline}</div>}
          {row.noPatientReasonCode && (
            <div className="unifiedSubjectSub">
              <NoPatientTag
                size="sm"
                reasonCode={row.noPatientReasonCode}
                reason={row.noPatientReason}
              />
            </div>
          )}
          {/* the old Results page's non-conformity indicator, reproduced
              under the sample/patient identity — analysis-level, shared by
              every component row */}
          {row.nonconforming && (
            <picture>
              <img
                src={config.serverBaseUrl + "/images/nonconforming.gif"}
                alt="nonconforming"
                width="20"
                height="15"
                data-testid={`nonconforming-${worklistRowKey(row)}`}
              />
            </picture>
          )}
        </div>
      </div>
    );
  };

  const statusName = (statusId?: string): string =>
    statusOptions.find((s) => s.id === statusId)?.value || statusId || "";

  const finalizedStatusId = statusOptions.find((s) =>
    s.value.toLowerCase().includes("final"),
  )?.id;

  const isRowFinalized = (row: WorklistRow): boolean => {
    if (!row.analysisStatusId) return false;
    if (finalizedStatusId) {
      return row.analysisStatusId === finalizedStatusId;
    }
    return String(row.analysisStatusId) === "6";
  };

  /** Carbon tag color per status name — never conveys status by color alone. */
  const statusTagType = (statusId?: string): string => {
    const name = statusName(statusId).toLowerCase();
    if (name.includes("final")) return "green";
    if (name.includes("reject") || name.includes("cancel")) return "red";
    if (name.includes("acceptance")) return "teal";
    if (name.includes("not tested") || name.includes("pending")) return "gray";
    return "cool-gray";
  };

  return (
    <>
      {!embedded && <AlertDialog />}
      {!embedded && <PageBreadCrumb breadcrumbs={breadcrumbs} />}
      {loading && (
        <Loading
          description={intl.formatMessage({ id: "label.results.loading" })}
          withOverlay={!embedded}
        />
      )}
      <Grid
        fullWidth
        className={`unifiedResultsPage${embedded ? " unifiedResultsEmbedded" : ""}`}
        data-testid={embedded ? "unified-results-embedded" : undefined}
      >
        {!embedded && (
          <Column lg={16} md={8} sm={4}>
            <Section>
              <Heading>
                <FormattedMessage id="sidenav.label.results" />
                {domain !== "CLINICAL" && (
                  <Tag type="cyan" className="unifiedResultsDomainTag">
                    {formatDomainMessage(intl, "label.results.domain", domain)}
                  </Tag>
                )}
              </Heading>
            </Section>
          </Column>
        )}

        {/* Toolbar: search + Lab Unit + date + patient (FR worklist toolbar) */}
        {!embedded && (
          <>
            <Column
              lg={3}
              md={4}
              sm={4}
              className="unifiedResultsToolbarColumn"
            >
              {/* Carbon Search's labelText is visually hidden; render an explicit
              label so the toolbar fields align on one horizontal level */}
              <div className="cds--label">
                <FormattedMessage id="label.button.search" />
              </div>
              <Search
                id="unifiedResultsSearch"
                labelText={intl.formatMessage({ id: "label.results.search" })}
                placeholder={intl.formatMessage({ id: "label.results.search" })}
                value={searchText}
                disabled={Boolean(selectedPatient)}
                onChange={(e: React.ChangeEvent<HTMLInputElement>) =>
                  setSearchText(e.target.value)
                }
                onKeyDown={(e: React.KeyboardEvent) => {
                  if (e.key === "Enter" && confirmReplacingChanges()) {
                    loadWorklist();
                  }
                }}
              />
            </Column>
            <Column
              lg={4}
              md={4}
              sm={4}
              className="unifiedResultsToolbarColumn"
            >
              <SearchableSelect
                id="unifiedResultsLabUnit"
                labelText={intl.formatMessage({ id: "label.results.labUnit" })}
                options={labUnits}
                value={selectedLabUnit}
                disabled={Boolean(selectedPatient)}
                key={`lab-unit-${labUnitResets}`}
                onChange={(id: string) => {
                  if (confirmReplacingChanges()) {
                    setSelectedLabUnit(id);
                  } else {
                    setLabUnitResets((count) => count + 1);
                  }
                }}
              />
            </Column>
            <Column
              lg={3}
              md={4}
              sm={4}
              className="unifiedResultsToolbarColumn"
            >
              <DatePicker
                key={dayFirst ? "day-first" : "month-first"}
                datePickerType="single"
                dateFormat={dayFirst ? "d/m/Y" : "m/d/Y"}
                parseDate={parseFilterDate}
                // shows a date restored from the URL, so leaving the field
                // does not clear it
                value={collectionDate}
                onChange={(dates: Date[]) =>
                  commitFilterDate(dates && dates.length ? dates[0] : false)
                }
              >
                <DatePickerInput
                  id="unifiedResultsDate"
                  labelText={intl.formatMessage({ id: "label.results.date" })}
                  placeholder={intl.formatMessage({
                    id: datePlaceholderId(
                      configurationProperties?.DEFAULT_DATE_LOCALE,
                    ),
                  })}
                  disabled={Boolean(selectedPatient)}
                  onBlur={(event: React.FocusEvent<HTMLInputElement>) => {
                    const typed = event.target.value.trim();
                    commitFilterDate(typed ? parseFilterDate(typed) : false);
                  }}
                />
              </DatePicker>
            </Column>
            <Column
              lg={3}
              md={2}
              sm={4}
              className="unifiedResultsToolbarColumn unifiedResultsPatientColumn"
            >
              <div className="cds--label">&nbsp;</div>
              <Button
                kind="tertiary"
                size="md"
                data-testid="search-by-patient"
                onClick={() =>
                  showPatientSearch
                    ? setShowPatientSearch(false)
                    : openPatientSearch()
                }
                disabled={loading}
              >
                <FormattedMessage id="label.results.searchByPatient" />
              </Button>
            </Column>
            <Column
              lg={3}
              md={2}
              sm={4}
              className="unifiedResultsToolbarColumn unifiedResultsLoadColumn"
            >
              {/* spacer keeps the button on the same level as the labeled fields */}
              <div className="cds--label">&nbsp;</div>
              <Button
                size="md"
                onClick={() => {
                  if (confirmReplacingChanges()) {
                    loadWorklist();
                  }
                }}
                disabled={loading}
              >
                <FormattedMessage id="label.results.load" />
              </Button>
            </Column>
          </>
        )}

        {!embedded && (showPatientSearch || selectedPatient) && (
          <Column lg={16} md={8} sm={4}>
            <div
              className="bordered-section-panel unifiedResultsPatientPanel"
              data-testid="patient-search-panel"
            >
              <div className="unifiedResultsPatientPanelHeader">
                <Tag
                  type={selectedPatient?.patientPK ? "blue" : "gray"}
                  data-testid="selected-patient"
                >
                  <FormattedMessage id="label.results.selectedPatient" />:{" "}
                  {selectedPatient?.patientPK
                    ? patientDisplayName(selectedPatient)
                    : intl.formatMessage({
                        id: "label.results.selectedPatient.none",
                      })}
                </Tag>
                {selectedPatient?.patientPK && (
                  <>
                    <Button
                      kind="ghost"
                      size="sm"
                      data-testid="select-another-patient"
                      onClick={() =>
                        showPatientSearch
                          ? setShowPatientSearch(false)
                          : openPatientSearch()
                      }
                    >
                      <FormattedMessage id="label.results.selectAnotherPatient" />
                    </Button>
                    <Button
                      kind="ghost"
                      size="sm"
                      data-testid="clear-patient"
                      onClick={clearPatient}
                    >
                      <FormattedMessage id="label.button.clear" />
                    </Button>
                  </>
                )}
              </div>
              {showPatientSearch && (
                <div className="unifiedResultsPatientSearch">
                  <SearchPatientForm getSelectedPatient={selectPatient} />
                </div>
              )}
            </div>
          </Column>
        )}

        {/* Status filter chips with counts */}
        {!runEntry && (
          <Column lg={16} md={8} sm={4} className="unifiedResultsChips">
            {!embedded && onOpenRun && (
              <RunsChip testSectionId={selectedLabUnit} onOpenRun={onOpenRun} />
            )}
            <Tag
              type={statusFilter === "ALL" ? "blue" : "gray"}
              onClick={() => setStatusFilter("ALL")}
              className="unifiedResultsChip"
            >
              <FormattedMessage id="label.results.status.all" /> ({rows.length})
            </Tag>
            {statusOptions
              .filter((status) => statusCounts[status.id])
              .map((status) => (
                <Tag
                  key={status.id}
                  type={statusFilter === status.id ? "blue" : "gray"}
                  onClick={() => setStatusFilter(status.id)}
                  className="unifiedResultsChip"
                >
                  {status.value} ({statusCounts[status.id]})
                </Tag>
              ))}
            {(heldCount > 0 || !showHeld) && (
              <Tag
                type={showHeld ? "blue" : "gray"}
                onClick={() => setShowHeld((shown) => !shown)}
                className="unifiedResultsChip"
                data-testid="held-chip"
                aria-pressed={showHeld}
              >
                <FormattedMessage id="run.filter.held" /> ({heldCount})
              </Tag>
            )}
          </Column>
        )}

        {loadError && (
          <Column lg={16} md={8} sm={4}>
            {/* An empty table is how "nothing to do here" looks, so a load
                that failed has to say so itself — otherwise the two are the
                same picture and the work goes undone (OGC-1170). Same
                surface the stale-save rejection uses. */}
            <ActionableNotification
              kind="error"
              inline
              lowContrast
              hideCloseButton
              title={intl.formatMessage({ id: "error.results.loadFailed" })}
              subtitle={intl.formatMessage({
                id: "error.results.loadFailed.detail",
              })}
              actionButtonLabel={intl.formatMessage({
                id: "label.results.retry",
              })}
              onActionButtonClick={() => loadWorklist()}
              statusIconDescription={intl.formatMessage({
                id: "notification.title",
              })}
            />
          </Column>
        )}

        {runEntry && loadedOnce && !loading && !loadError && !rows.length && (
          <Column lg={16} md={8} sm={4}>
            <InlineNotification
              kind="info"
              lowContrast
              hideCloseButton
              title={intl.formatMessage({ id: "run.entry.noPendingRow" })}
            />
          </Column>
        )}

        <Column
          lg={16}
          md={8}
          sm={4}
          style={runEntry && !rows.length ? { display: "none" } : undefined}
        >
          {arrows.show && <ServerPageArrows {...arrows} />}
          {canBatch && onOpenRun && (
            <BatchTheseBar
              picks={batchPicks}
              onRemove={(analysisId) =>
                setBatchPicks((current) => {
                  const next = { ...current };
                  delete next[analysisId];
                  return next;
                })
              }
              onClear={() => setBatchPicks({})}
              onOpenRun={onOpenRun}
            />
          )}
          <div className="unifiedSaveAllBar">
            <ESignatureBatchButton
              data-testid="save-all"
              size="md"
              disabled={
                !unsavedRows.length ||
                savingAll ||
                Object.keys(phrasesPending).length > 0
              }
              context={saveAllLabel}
              prepare={prepareSaveAll}
              onSign={saveAll}
              onCancel={cancelSaveAll}
            >
              {saveAllLabel}
            </ESignatureBatchButton>
          </div>
          <TableContainer>
            {/* The expanded panel renders a second table (History) inside this
                one, so naming the outer table is what tells a screen-reader
                user which of the two they are in (OGC-1179). */}
            <Table
              size="lg"
              aria-label={intl.formatMessage({
                id: "label.results.table.caption",
              })}
            >
              <TableHead>
                <TableRow>
                  <TableHeader className="unifiedExpandHeader" />
                  {canBatch && (
                    <TableHeader className="unifiedSelectHeader">
                      <span className="cds--visually-hidden">
                        <FormattedMessage id="run.batch.column" />
                      </span>
                    </TableHeader>
                  )}
                  <TableHeader>
                    {formatDomainMessage(intl, "label.results.subject", domain)}
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.test" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.method" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.analyzer" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.sample" />
                  </TableHeader>
                  <TableHeader>
                    {formatDomainMessage(intl, "label.results.range", domain)}
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.result" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.status" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.flag" />
                  </TableHeader>
                  <TableHeader>
                    <FormattedMessage id="label.results.actions" />
                  </TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {pagedRows.map((row) => {
                  const key = worklistRowKey(row);
                  const state = rowStates[key] || "EMPTY";
                  const phrasePending = Object.keys(phrasesPending).some((id) =>
                    id.startsWith(`${key}|`),
                  );
                  const stale = staleInfo[key];
                  const reviewer = presence[row.analysisId];
                  const isExpanded = expandedRowKey === key;
                  const flag = resultFlagFor({
                    ...row,
                    resultValue: isRowEditable(state)
                      ? row.resultValue
                      : (row.rawResultValue ?? row.resultValue),
                  });
                  return (
                    <React.Fragment key={key}>
                      <TableRow>
                        <TableCell className="unifiedExpandCell">
                          <Button
                            kind="ghost"
                            size="sm"
                            aria-expanded={isExpanded}
                            aria-label={intl.formatMessage({
                              id: isExpanded
                                ? "label.results.collapseRow"
                                : "label.results.expandRow",
                            })}
                            className="unifiedExpandButton"
                            onClick={() =>
                              setExpandedRowKey(isExpanded ? null : key)
                            }
                          >
                            {isExpanded ? "▼" : "▶"}
                          </Button>
                        </TableCell>
                        {canBatch && (
                          <TableCell className="unifiedSelectCell">
                            {batchable(row, state) && (
                              <Checkbox
                                id={`batch-pick-${key}`}
                                data-testid={`batch-pick-${row.analysisId}`}
                                labelText={intl.formatMessage(
                                  { id: "run.batch.selectRow" },
                                  {
                                    accession: row.accessionNumber || "",
                                    test: row.testName || "",
                                  },
                                )}
                                hideLabel
                                checked={Boolean(
                                  batchPicks[String(row.analysisId)],
                                )}
                                onChange={(
                                  _event: React.ChangeEvent<HTMLInputElement>,
                                  { checked }: { checked: boolean },
                                ) => toggleBatchPick(row, checked)}
                              />
                            )}
                          </TableCell>
                        )}
                        <TableCell>
                          {subjectCell(row)}
                          {reviewer && (
                            <Tag type="purple" className="unifiedResultsChip">
                              <FormattedMessage
                                id="label.results.inReviewBy"
                                values={{ 0: reviewer }}
                              />
                            </Tag>
                          )}
                        </TableCell>
                        <TableCell className="unifiedTestCell">
                          {row.testName}
                          {/* Whoever types in a value phoned through by the
                              reference laboratory reads this row, not the
                              expanded panel, so the tag belongs here too. */}
                          {row.referredOut && (
                            <Tag type="cyan" size="sm">
                              <FormattedMessage id="label.results.referredOut" />
                            </Tag>
                          )}
                          {row.microbiologyCaseId && (
                            <Link
                              size="sm"
                              href={getMicrobiologyCaseUrl(
                                row.microbiologyCaseId,
                              )}
                            >
                              <FormattedMessage id="label.results.resultedInMicrobiologyCase" />
                            </Link>
                          )}
                          {row.waitingRun &&
                            (state === "WAITING" ||
                              isBatchedRun(row.waitingRun)) && (
                              <WaitingTag
                                run={row.waitingRun}
                                onOpenRun={onOpenRun}
                              />
                            )}
                        </TableCell>
                        <TableCell className="unifiedResultsSmallCell">
                          {methods.find((m) => m.id === row.testMethod)
                            ?.value ||
                            row.testMethod ||
                            "—"}
                          {loadedAnalyzers[key] && (
                            <Tag
                              type="cool-gray"
                              size="sm"
                              className="unifiedProvenance"
                            >
                              <FormattedMessage id="label.results.fromAnalyzer" />
                            </Tag>
                          )}
                        </TableCell>
                        <TableCell className="unifiedResultsSmallCell">
                          {analyzers.find((a) => a.id === row.analyzerId)
                            ?.value ||
                            row.analyzerId ||
                            "—"}
                        </TableCell>
                        <TableCell className="unifiedResultsSmallCell">
                          {row.sampleType || "—"}
                        </TableCell>
                        <TableCell>
                          {displayRange(intl, row)}{" "}
                          {row.unitsOfMeasure && !rangeNotAppliedKey(row)
                            ? row.unitsOfMeasure
                            : ""}
                        </TableCell>
                        <TableCell className="unifiedResultsValueCell">
                          <span className={accentClass(flag)}>
                            <PolymorphicResultCell
                              row={row}
                              editable={isRowEditable(state)}
                              onValueChange={(field, value) =>
                                handleValueChange(row, field, value)
                              }
                              onValueBlur={(nextFocus) =>
                                handleValueBlur(row, nextFocus)
                              }
                            />
                          </span>
                          {runEntry?.runRowId &&
                            showSave(state) &&
                            (row.resultValue === runEntry.value ? (
                              <Tag
                                type="teal"
                                size="sm"
                                data-testid="run-entry-analyzer-reported"
                              >
                                <FormattedMessage id="run.entry.analyzerReported" />
                              </Tag>
                            ) : (
                              <Tag
                                type="warm-gray"
                                size="sm"
                                data-testid="run-entry-edited"
                              >
                                <FormattedMessage
                                  id="run.entry.edited"
                                  values={{
                                    value: runEntry.reported || runEntry.value,
                                  }}
                                />
                              </Tag>
                            ))}
                          {runEntry?.runRowId &&
                            showSave(state) &&
                            unitsDiffer(runEntry.units, row.unitsOfMeasure) && (
                              <Tag
                                type="red"
                                size="sm"
                                data-testid="run-entry-units-differ"
                              >
                                <FormattedMessage
                                  id="run.entry.unitsDiffer"
                                  values={{
                                    analyzer: runEntry.units,
                                    test: row.unitsOfMeasure,
                                  }}
                                />
                              </Tag>
                            )}
                        </TableCell>
                        <TableCell>
                          {statusName(row.analysisStatusId) ? (
                            <Tag
                              size="sm"
                              type={statusTagType(row.analysisStatusId)}
                            >
                              {statusName(row.analysisStatusId)}
                            </Tag>
                          ) : (
                            "—"
                          )}
                        </TableCell>
                        <TableCell>
                          <FlagChip flag={flag} />
                        </TableCell>
                        <TableCell>
                          {showEdit(state) && (
                            <Button
                              kind="tertiary"
                              size="sm"
                              onClick={() => handleEdit(row)}
                            >
                              <FormattedMessage id="label.results.edit" />
                            </Button>
                          )}
                          {showSave(state) && (
                            <ESignatureButton
                              meaning={
                                isModifyingSavedResult(state)
                                  ? SignatureMeaning.MODIFIED
                                  : SignatureMeaning.AUTHORED
                              }
                              context={`${intl.formatMessage({
                                id: runEntry
                                  ? "run.action.accept"
                                  : "label.results.save",
                              })} ${row.accessionNumber} - ${row.testName}`}
                              recordType="RESULT"
                              recordId={row.analysisId}
                              results={[signedResult(row, state)]}
                              onBeforeSign={() => beforeSign(row)}
                              onSign={(signature) => handleSave(row, signature)}
                              disabled={phrasePending}
                              size="sm"
                            >
                              <FormattedMessage
                                id={
                                  runEntry
                                    ? "run.action.accept"
                                    : "label.results.save"
                                }
                              />
                            </ESignatureButton>
                          )}
                        </TableCell>
                      </TableRow>
                      {isExpanded && (
                        <TableRow className="unifiedExpandedRow">
                          <TableCell colSpan={fullWidth}>
                            <ExpandedPanel
                              row={row}
                              domain={domain}
                              editable={isRowEditable(state)}
                              attachmentsEditable={!isRowFinalized(row)}
                              editing={isModifyingSavedResult(state)}
                              inRun={state === "WAITING"}
                              testSectionId={selectedLabUnit || undefined}
                              loadedAnalyzerId={loadedAnalyzers[key]}
                              methods={methods}
                              analyzers={analyzers}
                              analyzerStatuses={analyzerStatuses}
                              noteDraft={
                                noteDrafts[key] || {
                                  text: "",
                                  visibility: "I",
                                }
                              }
                              dilutionDraft={
                                dilutionDrafts[key] || {
                                  measuredValue: "",
                                  factor: "",
                                }
                              }
                              sectionLayout={sectionLayout}
                              onSectionLayoutChange={setSectionLayout}
                              onFieldChange={(field, value) =>
                                handleFieldChange(row, field, value)
                              }
                              methodCleared={
                                methodSetRef.current.has(key) && !row.testMethod
                              }
                              onValueChange={(field, value) =>
                                handleValueChange(row, field, value)
                              }
                              onNoteDraftChange={(draft) => {
                                setNoteDrafts((current) => ({
                                  ...current,
                                  [key]: draft,
                                }));
                                // A note is a change worth saving — the row it
                                // belongs to has to offer Save for it, now that
                                // opening Edit no longer does on its own.
                                markRowDirty(row);
                              }}
                              onDilutionDraftChange={(draft) => {
                                setDilutionDrafts((current) => ({
                                  ...current,
                                  [key]: draft,
                                }));
                                markRowDirty(row);
                              }}
                              allowResultRejection={allowResultRejection}
                              nceOpen={nceOpenKey === key}
                              onNceOpenChange={(open) => {
                                setNceOpenKey(open ? key : null);
                                setNceDisposition("NONE");
                                setNceRejectReasonId("");
                              }}
                              referralOrganizations={referralOrganizations}
                              referralReasons={referralReasons}
                              referralDraft={referralDrafts[key] || null}
                              onReferralDraftChange={(draft) =>
                                handleReferralDraftChange(row, draft)
                              }
                              referenceLabReportDate={
                                referenceLabReportDates[key] || ""
                              }
                              onReferenceLabReportDateChange={(value) =>
                                handleReferenceLabReportDateChange(row, value)
                              }
                              rejectReasons={rejectReasons}
                              rejectDraft={rejectDrafts[key] || null}
                              onRejectDraftChange={(draft) =>
                                handleRejectDraftChange(row, draft)
                              }
                              interpretationDraft={
                                interpretationDrafts[key] ?? null
                              }
                              onInterpretationDraftChange={(draft) =>
                                handleInterpretationDraftChange(row, draft)
                              }
                              nceDisposition={nceDisposition}
                              onNceDispositionChange={setNceDisposition}
                              nceRejectReasonId={nceRejectReasonId}
                              onNceRejectReasonChange={setNceRejectReasonId}
                              onNceApplyDisposition={(disposition, reasonId) =>
                                handleNceApplyDisposition(
                                  row,
                                  disposition,
                                  reasonId,
                                )
                              }
                              onPhrasePendingChange={(field, pending) =>
                                handlePhrasePendingChange(key, field, pending)
                              }
                              onRowHoldChange={(waitingRun) =>
                                handleRowHoldChange(row, waitingRun)
                              }
                              reagentEntries={reagentDrafts[key]}
                              onReagentEntriesChange={(
                                entries,
                                validationError,
                                isUserEdit,
                                hasSavedUsage,
                              ) => {
                                setReagentDrafts((current) => ({
                                  ...current,
                                  [key]: entries,
                                }));
                                setReagentValidationErrors((current) => ({
                                  ...current,
                                  [key]: validationError,
                                }));
                                if (typeof hasSavedUsage === "boolean") {
                                  setReagentHadSavedUsage((current) => ({
                                    ...current,
                                    [key]: hasSavedUsage,
                                  }));
                                }
                                if (isUserEdit) {
                                  markRowDirty(row);
                                }
                              }}
                              reagentSyncFailures={reagentSyncFailures[key]}
                              reagentReloadVersion={
                                reagentReloadVersions[key] || 0
                              }
                              actions={
                                <>
                                  {showEdit(state) && (
                                    <Button
                                      kind="tertiary"
                                      size="sm"
                                      onClick={() => handleEdit(row)}
                                    >
                                      <FormattedMessage id="label.results.edit" />
                                    </Button>
                                  )}
                                  {showSave(state) && (
                                    <ESignatureButton
                                      meaning={
                                        isModifyingSavedResult(state)
                                          ? SignatureMeaning.MODIFIED
                                          : SignatureMeaning.AUTHORED
                                      }
                                      context={`${intl.formatMessage({
                                        id: runEntry
                                          ? "run.action.accept"
                                          : "label.results.save",
                                      })} ${row.accessionNumber} - ${row.testName}`}
                                      recordType="RESULT"
                                      recordId={row.analysisId}
                                      results={[signedResult(row, state)]}
                                      onBeforeSign={() => beforeSign(row)}
                                      onSign={(signature) =>
                                        handleSave(row, signature)
                                      }
                                      disabled={phrasePending}
                                      size="sm"
                                    >
                                      <FormattedMessage
                                        id={
                                          runEntry
                                            ? "run.action.accept"
                                            : "label.results.save"
                                        }
                                      />
                                    </ESignatureButton>
                                  )}
                                </>
                              }
                            />
                          </TableCell>
                        </TableRow>
                      )}
                      {stale && (
                        <TableRow>
                          <TableCell colSpan={fullWidth}>
                            {/* FR-O2 asks for a refresh ACTION, not only the
                                word: InlineNotification has no `actions` prop,
                                so the button handed to it was dropped and the
                                user was told to refresh with nothing to press
                                (OGC-1179). ActionableNotification is the
                                Carbon idiom, and it dismisses. */}
                            <ActionableNotification
                              kind="error"
                              inline
                              lowContrast
                              title={intl.formatMessage(
                                { id: "error.results.staleSave" },
                                {
                                  0:
                                    stale.modifiedBy ||
                                    intl.formatMessage({
                                      id: "label.results.anotherUser",
                                    }),
                                  1: stale.modifiedAt || "",
                                },
                              )}
                              actionButtonLabel={intl.formatMessage({
                                id: "label.results.refresh",
                              })}
                              onActionButtonClick={() => {
                                if (confirmReplacingChanges(key)) {
                                  loadWorklist();
                                }
                              }}
                              onClose={() => {
                                setStaleInfo((current) => {
                                  const next = { ...current };
                                  delete next[key];
                                  return next;
                                });
                                return true;
                              }}
                              statusIconDescription={intl.formatMessage({
                                id: "notification.title",
                              })}
                            />
                          </TableCell>
                        </TableRow>
                      )}
                      {saveAllIssues[key] && (
                        <TableRow>
                          <TableCell colSpan={fullWidth}>
                            <InlineNotification
                              kind="warning"
                              lowContrast
                              data-testid={`save-all-issue-${key}`}
                              title={saveAllIssues[key]}
                              onClose={() => {
                                setSaveAllIssues((current) => {
                                  const next = { ...current };
                                  delete next[key];
                                  return next;
                                });
                                return true;
                              }}
                            />
                          </TableCell>
                        </TableRow>
                      )}
                    </React.Fragment>
                  );
                })}
              </TableBody>
            </Table>
          </TableContainer>
          {!runEntry && (
            <Pagination {...pager} key={`${pager.key}-${pagerResets}`} />
          )}
        </Column>
      </Grid>
      <ResultAlertModal
        open={Boolean(resultAlert)}
        alerts={resultAlert?.alerts || []}
        mode={resultAlert?.phase === "entry" ? "entry" : "save"}
        customCriticalMessage={resultAlert?.customCriticalMessage}
        onConfirm={confirmResultAlert}
        onCorrect={correctResultAlert}
      />
    </>
  );
};

export default UnifiedResults;
