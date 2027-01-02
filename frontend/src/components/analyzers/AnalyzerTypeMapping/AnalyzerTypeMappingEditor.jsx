import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import {
  ActionableNotification,
  Button,
  Checkbox,
  Column,
  ComboBox,
  ContentSwitcher,
  Dropdown,
  Grid,
  InlineNotification,
  Link as CarbonLink,
  Loading,
  Modal,
  Pagination,
  Search,
  Switch,
  Tag,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
} from "@carbon/react";
import {
  ArrowLeft,
  CheckmarkFilled,
  CircleDash,
  Copy,
  Save,
  SubtractAlt,
  WarningAltFilled,
} from "@carbon/icons-react";
import { parsePath } from "history";
import { FormattedMessage, useIntl } from "react-intl";
import { Link, useHistory, useLocation, useParams } from "react-router-dom";
import { analyzerResultsPath } from "../../analyserResults/analyzerResultsRoutes.jsx";
import AnalyzerPageHeader from "../AnalyzerPageHeader";
import AffectedAnalyzerList from "../AnalyzerTypeManagement/AffectedAnalyzerList";
import {
  formatRecognitionCondition,
  formatRecognitionMode,
} from "../AnalyzerTypeManagement/recognitionText";
import { safeInternalPath } from "../../utils/UrlUtils";
import {
  adoptAnalyzerRevision,
  applyAnalyzerMapping,
  confirmAnalyzerMapping,
  getAnalyzer,
  getAnalyzerAdoption,
  getAnalyzerMapping,
  getAnalyzerMappingComponents,
  getAnalyzerMappingResultOptions,
  getAnalyzerMappingTests,
  getAnalyzerTypeCatalog,
  getAnalyzerTypeDefaults,
  getAnalyzerTypeRevision,
  saveAnalyzerMapping,
} from "../../../services/analyzerService";
import { includesComboBoxText } from "../comboBoxSearch";
import { analyzerErrorText } from "../analyzerErrors";
import { shipsWithoutCode } from "../profileTestCoding";
import "./AnalyzerTypeMappingEditor.scss";

const ReceivedValuesTable = ({ values, label }) => {
  const intl = useIntl();
  const [page, setPage] = useState(1);
  const currentPage = Math.min(
    page,
    Math.max(1, Math.ceil(values.length / 10)),
  );
  return (
    <section>
      <h3>
        <FormattedMessage id="analyzerType.mappingEditor.received.heading" />
      </h3>
      <Table
        size="sm"
        aria-label={intl.formatMessage(
          { id: "analyzerType.mappingEditor.received.label" },
          { code: label },
        )}
      >
        <TableHead>
          <TableRow>
            {["raw", "kind", "value", "unit"].map((field) => (
              <TableHeader key={field}>
                <FormattedMessage
                  id={`analyzerType.mappingEditor.received.${field}`}
                />
              </TableHeader>
            ))}
          </TableRow>
        </TableHead>
        <TableBody>
          {values
            .slice((currentPage - 1) * 10, currentPage * 10)
            .map((value, index) => (
              <TableRow key={index}>
                <TableCell>
                  <code>{value.rawValue}</code>
                </TableCell>
                <TableCell>
                  <FormattedMessage
                    id={`analyzerType.mappingEditor.received.kind.${value.kind}`}
                  />
                </TableCell>
                <TableCell>
                  <code>{value.value}</code>
                </TableCell>
                <TableCell>{value.unit}</TableCell>
              </TableRow>
            ))}
        </TableBody>
      </Table>
      <Pagination
        page={currentPage}
        pageSize={10}
        pageSizes={[10]}
        totalItems={values.length}
        onChange={({ page }) => setPage(page)}
        itemRangeText={(min, max, total) =>
          intl.formatMessage(
            { id: "pagination.item-range" },
            { min, max, total },
          )
        }
        itemText={(min, max) =>
          intl.formatMessage({ id: "pagination.item" }, { min, max })
        }
        pageRangeText={(_page, total) =>
          intl.formatMessage({ id: "pagination.page-range" }, { total })
        }
        pageText={(page) =>
          intl.formatMessage({ id: "pagination.page" }, { page })
        }
        pageSelectLabelText={() =>
          intl.formatMessage({ id: "pagination.page-number" })
        }
        backwardText={intl.formatMessage({ id: "pagination.previous" })}
        forwardText={intl.formatMessage({ id: "pagination.next" })}
        itemsPerPageText={intl.formatMessage({ id: "pagination.itemsPerPage" })}
      />
    </section>
  );
};

const LOINC_SYSTEM = "http://loinc.org";

const hasApiError = (response) =>
  !response || Boolean(response.error) || Number(response.status || 0) >= 400;

const cloneTests = (tests = []) =>
  tests.map((test) => ({
    ...test,
    requiresCallComponent: Boolean(
      test.callComponentCode || test.callComponentId,
    ),
    aliases: [...(test.aliases || [])],
    results: (test.results || []).map((result) => ({ ...result })),
  }));

// A test can report several records under one code; each is its own row,
// named by its code and the vendor's sub-identity.
const recordKey = (test) =>
  test.subIdentity
    ? `${test.sourceRowKey} ${test.subIdentity}`
    : test.sourceRowKey;

const recordLabel = (test) =>
  test.subIdentity ? `${test.rawCode} ${test.subIdentity}` : test.rawCode;

// A record lands on a component of its test; the main record of a test that
// reports a call sends the call to one.
const takesComponent = (test) =>
  Boolean(test.subIdentity || test.componentCode);

const takesCallComponent = (test) =>
  !test.subIdentity &&
  Boolean(
    test.requiresCallComponent ||
    test.callComponentCode ||
    test.callComponentId,
  );

const answerComponentId = (test) =>
  test.subIdentity ? test.componentId : test.callComponentId;

const componentWithCode = (components, code) => {
  const matches = code
    ? components.filter((component) => component.code === code)
    : [];
  return matches.length === 1 ? matches[0].id : null;
};

// Apply profile hints only after the operator changes tests. Never replace
// saved component choices when loading or reopening a mapping.
const placeOnTest = (test, components) => {
  if (!test.placeByCode || !components) return test;
  return {
    ...test,
    placeByCode: false,
    componentId: takesComponent(test)
      ? componentWithCode(components, test.componentCode)
      : null,
    callComponentId: takesCallComponent(test)
      ? componentWithCode(components, test.callComponentCode)
      : null,
  };
};

// The Bridge can send both a measurement and a call on the main record,
// even for an observed code with no profile entry. Never infer either from
// the raw text. A missing measurement target means the local primary.
const componentTargets = (test, components = []) => {
  if (test.mappingState !== "BOUND") return [];
  const received = (kind) => test.receivedValues?.some((v) => v.kind === kind);
  // After held readings clear, an undeclared main record can have only
  // its saved numeric destination left to identify the measurement.
  const savedNumber =
    !test.resultType &&
    !test.subIdentity &&
    components.some((c) => c.id === test.componentId && c.resultType === "N");
  const numeric =
    test.resultType === "quantitative" ||
    test.resultType === "N" ||
    received("NUMBER") ||
    savedNumber ||
    Boolean(test.componentId && test.callComponentId);
  const numbers = components.filter(
    (c) => !c.resultType || c.resultType === "N",
  );
  const calls = components.filter((c) => c.resultType !== "N");
  const primary = components.find((c) => c.primary);
  const targets = [];
  if (test.subIdentity) {
    const items = numeric ? numbers : received("TEXT") ? calls : components;
    targets.push({
      field: "componentId",
      title: "componentPicker",
      items,
      selected: items.find((c) => c.id === test.componentId),
      required: true,
    });
    return targets;
  }
  // A call-only delivery may be the first evidence for this code. Allow
  // configuring future numbers without requiring one for a call-only test.
  const mixed =
    components.some((c) => c.resultType === "N") && calls.length > 0;
  const offerNumber = numeric || (mixed && received("TEXT"));
  if (
    (offerNumber && components.length) ||
    test.componentCode ||
    test.componentId
  ) {
    const items = offerNumber ? numbers : components;
    const selected = test.componentId
      ? items.find((c) => c.id === test.componentId)
      : items.find((c) => c.primary);
    if (
      test.componentId ||
      test.componentCode ||
      !selected ||
      items.length > 1
    ) {
      targets.push({
        field: "componentId",
        title: offerNumber ? "numberComponentPicker" : "componentPicker",
        items,
        selected,
        required: Boolean(numeric || test.componentId || test.componentCode),
      });
    }
  }
  const needsCall =
    takesCallComponent(test) ||
    (received("TEXT") &&
      (received("NUMBER") ||
        (mixed &&
          (test.componentId || numeric || primary?.resultType === "N"))));
  if (needsCall || (mixed && offerNumber)) {
    targets.push({
      field: "callComponentId",
      title: "callComponentPicker",
      items: calls,
      selected: calls.find((c) => c.id === test.callComponentId),
      required: needsCall,
    });
  }
  return targets;
};

const missingTarget = (test, components) =>
  componentTargets(test, components).some(
    (target) => target.required && !target.selected,
  );

const sameTarget = (before, test) =>
  before.mappingState === test.mappingState &&
  (before.testId || null) === (test.testId || null) &&
  (before.componentId || null) === (test.componentId || null) &&
  (before.callComponentId || null) === (test.callComponentId || null);

// The server refuses a mapping while a declared record names no component.
const lacksDeclaredTarget = (test) =>
  test.subIdentity
    ? !test.componentId
    : Boolean(test.callComponentCode && !test.callComponentId);

// A row the operator changed is finished before it is saved. A row left as it
// was saved holds only its own results, so it never stops the others.
const stopsSave = (test, saved, components) =>
  missingTarget(test, components) &&
  (!saved || !sameTarget(saved, test) || lacksDeclaredTarget(test));

const unresolvedResults = (results) =>
  results.map((result) => ({
    ...result,
    mappingState: "UNRESOLVED",
    resultOptionId: null,
    selectedOption: null,
  }));

const testItemText = (test) => {
  if (!test) {
    return "";
  }
  const identity = [test.code, ...(test.codings || []).map((c) => c.code)]
    .filter(Boolean)
    .join(" · ");
  return identity ? `${test.name} · ${identity}` : test.name;
};

const resultItemText = (option) => option?.label || "";

const componentItemText = (component) =>
  component?.label || component?.code || "";

const stateMessageId = (state) =>
  `analyzerType.mappingEditor.state.${String(state || "UNRESOLVED").toLowerCase()}`;

// A record needs mapping while it or one of its values is unresolved.
const needsMapping = (test) =>
  test.mappingState === "UNRESOLVED" ||
  test.results.some((result) => result.mappingState === "UNRESOLVED");

// Answer lists longer than this get a searchable picker.
const LONG_LIST = 12;

const STATUS_ICONS = {
  success: CheckmarkFilled,
  warning: WarningAltFilled,
  excluded: SubtractAlt,
  none: CircleDash,
};

const StatusIcon = ({ kind }) => {
  const Icon = STATUS_ICONS[kind];
  return (
    <Icon
      aria-hidden="true"
      className={`analyzer-type-mapping__icon analyzer-type-mapping__icon--${kind}`}
    />
  );
};

const MappingState = ({ state }) => (
  <span className="analyzer-type-mapping__state">
    <StatusIcon
      kind={
        state === "BOUND"
          ? "success"
          : state === "EXCLUDED"
            ? "excluded"
            : "warning"
      }
    />
    <FormattedMessage id={stateMessageId(state)} />
  </span>
);

// Adoption shows rows by what adopting the newer revision does to them, the
// ones that need the operator first.
const ADOPTION_BUCKETS = ["BLOCKED", "NEEDS_MAPPING", "CHANGED", "UNCHANGED"];

const planRowKey = (planRow) =>
  planRow.key.subIdentity
    ? `${planRow.key.sourceRowKey} ${planRow.key.subIdentity}`
    : planRow.key.sourceRowKey;

// A record still bound to the test that is no longer active blocks adoption
// until the operator picks another.
const stillOnInactiveTest = (test, planRow) =>
  planRow.blockReason === "INACTIVE_TEST" &&
  test.mappingState === "BOUND" &&
  (test.testId || null) === (planRow.current?.test.testId || null);

/**
 * What the operator changed since the last save, row by row, so Save can show
 * the effect before it is written.
 */
// A mapped side is named by its target, so pointing a row at another test
// reads as a change of test rather than "Mapped to Mapped".
const changeSide = (state, targetName) => ({
  state,
  name: state === "BOUND" ? targetName || null : null,
});

const listChanges = (savedTests = [], draftTests = []) => {
  const saved = new Map(savedTests.map((test) => [recordKey(test), test]));
  const changes = [];
  draftTests.forEach((test) => {
    const before = saved.get(recordKey(test));
    if (before && !sameTarget(before, test)) {
      changes.push({
        key: recordKey(test),
        label: recordLabel(test),
        from: changeSide(before.mappingState, before.selectedTest?.name),
        to: changeSide(test.mappingState, test.selectedTest?.name),
      });
    }
    const savedResults = new Map(
      (before?.results || []).map((result) => [result.rawValue, result]),
    );
    test.results.forEach((result) => {
      const beforeResult = savedResults.get(result.rawValue);
      if (
        beforeResult &&
        (beforeResult.mappingState !== result.mappingState ||
          (beforeResult.resultOptionId || null) !==
            (result.resultOptionId || null))
      ) {
        changes.push({
          key: `${recordKey(test)}:${result.rawValue}`,
          label: `${recordLabel(test)} / ${result.rawValue}`,
          from: changeSide(
            beforeResult.mappingState,
            beforeResult.selectedOption?.label,
          ),
          to: changeSide(result.mappingState, result.selectedOption?.label),
        });
      }
    });
  });
  return changes;
};

// A worklist link identifies the analyzer, not its Bridge. Only offer a
// catalog correction once the saved owner is known.
const ReviewTypeLink = ({ analyzerId, bridgeId, displayName }) => {
  const [owner, setOwner] = useState(null);
  useEffect(() => {
    if (!analyzerId) return;
    const controller = new AbortController();
    getAnalyzer(
      analyzerId,
      (analyzer) => {
        if (
          !controller.signal.aborted &&
          String(analyzer?.id) === String(analyzerId)
        ) {
          setOwner(analyzer);
        }
      },
      controller.signal,
    );
    return () => controller.abort();
  }, [analyzerId]);
  if (analyzerId && String(owner?.id) !== String(analyzerId)) return null;
  const selected = analyzerId ? owner.bridgeId : bridgeId;
  const params = new URLSearchParams({
    q: displayName || "",
    ...(selected ? { bridgeId: selected } : {}),
  });
  return (
    <CarbonLink as={Link} to={`/analyzers/types?${params.toString()}`}>
      <FormattedMessage id="analyzerType.mappingEditor.received.reviewType" />
    </CarbonLink>
  );
};

/**
 * The mapping editor page. Embedded (in setup's Verify step) it edits the named
 * analyzer's mapping without page chrome, shows only the assays the instrument
 * runs, and reports the mapping and whether it has unsaved edits. There the
 * action bar's last step is the wizard's `nextAction`, and `statusText` states
 * what still blocks it.
 */
const AnalyzerTypeMappingEditor = ({
  analyzerId: embeddedAnalyzerId,
  bridgeId: analyzerBridgeId,
  embedded = false,
  onMappingChange,
  nextAction,
  statusText,
} = {}) => {
  const intl = useIntl();
  const location = useLocation();
  const history = useHistory();
  const params = useParams();
  const profileId = params.profileId;
  const analyzerId = embeddedAnalyzerId || params.analyzerId;
  // On /analyzers/:id/adoption the editor reviews the analyzer's mapping on a
  // newer revision of its profile before saving it there.
  const adopting = /\/adoption$/.test(location.pathname);
  // With no analyzer the editor shows the defaults a new analyzer on the
  // profile revision would get. Each analyzer owns and edits its own mapping.
  const readOnly = !analyzerId;
  const query = useMemo(
    () => new URLSearchParams(location.search),
    [location.search],
  );
  // Embedded, the page's own query (setup's profile and revision) is not this
  // editor's: it always edits the analyzer's newest mapping.
  const revision = embedded ? null : Number(query.get("revision"));
  // The Bridge whose type this is: the analyzer's, or the one in the address.
  const bridgeId = embedded ? analyzerBridgeId : query.get("bridgeId") || null;
  const returnTo = safeInternalPath(
    query.get("returnTo"),
    readOnly ? "/analyzers/types" : "/analyzers",
  );
  const returnDestination = { ...parsePath(returnTo), state: location.state };
  const focusTest = query.get("focusTest");
  const focusSubIdentity = query.get("focusSubIdentity") || "";
  const isFocusedRecord = (test) =>
    test.rawCode === focusTest && (test.subIdentity || "") === focusSubIdentity;
  const focusValue = query.get("focusValue");
  const [mapping, setMapping] = useState(null);
  const [typeSummary, setTypeSummary] = useState(null);
  const [draftTests, setDraftTests] = useState([]);
  const [catalogTests, setCatalogTests] = useState([]);
  const [resultOptionsByTest, setResultOptionsByTest] = useState({});
  const [componentsByTest, setComponentsByTest] = useState({});
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(null);
  const [dirty, setDirty] = useState(false);
  const [saving, setSaving] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [applying, setApplying] = useState(false);
  const [reviewingSave, setReviewingSave] = useState(false);
  const [notification, setNotification] = useState(null);
  const [adoption, setAdoption] = useState(null);
  // null until the operator picks one: then the rows that need mapping show
  // first when there are any.
  const [filter, setFilter] = useState(null);
  const [search, setSearch] = useState("");
  const [valuesOpen, setValuesOpen] = useState({});
  const loadedResultOptions = useRef(new Set());
  const loadedComponents = useRef(new Set());
  const focusedResultRow = useRef(null);
  const focusedRecordTarget = useRef(null);
  const focusHandled = useRef(false);
  const routeIsValid =
    readOnly || adopting
      ? (readOnly ? Boolean(profileId) : true) &&
        Number.isInteger(revision) &&
        revision >= 1
      : true;
  // A type's defaults named without a revision open on its current one.
  const resolvingRevision = readOnly && Boolean(profileId) && !routeIsValid;
  const [revisionUnknown, setRevisionUnknown] = useState(false);
  const routeError =
    routeIsValid || (resolvingRevision && !revisionUnknown)
      ? null
      : intl.formatMessage({ id: "analyzerType.mappingEditor.error.route" });

  useEffect(() => {
    if (!resolvingRevision) {
      return;
    }
    getAnalyzerTypeCatalog(
      (catalog) => {
        const type = (catalog?.types || []).find(
          (candidate) => candidate.profileId === profileId,
        );
        if (!type) {
          setRevisionUnknown(true);
          return;
        }
        const params = new URLSearchParams(location.search);
        params.set("revision", String(type.revision));
        history.replace({
          pathname: location.pathname,
          search: `?${params.toString()}`,
          state: location.state,
        });
      },
      null,
      bridgeId,
    );
  }, [
    bridgeId,
    history,
    location.pathname,
    location.search,
    location.state,
    profileId,
    resolvingRevision,
  ]);

  const applyMapping = useCallback((nextMapping) => {
    setMapping(nextMapping);
    setDraftTests(cloneTests(nextMapping.tests));
    setDirty(false);
  }, []);

  const requestMapping = useCallback(() => {
    if (!routeIsValid) {
      return;
    }
    const load = readOnly
      ? (callback) =>
          getAnalyzerTypeDefaults(profileId, revision, callback, bridgeId)
      : adopting
        ? (callback) =>
            getAnalyzerAdoption(analyzerId, revision, (response) => {
              if (!hasApiError(response) && response?.proposal) {
                setAdoption(response);
                callback(response.proposal);
              } else {
                callback(response);
              }
            })
        : (callback) => getAnalyzerMapping(analyzerId, callback);
    load((response) => {
      setLoading(false);
      if (hasApiError(response) || !Array.isArray(response.tests)) {
        // The heading already says the mapping could not load; the line under it
        // names the cause when the server gave one.
        setLoadError({ cause: analyzerErrorText(intl, response, null) });
        return;
      }
      loadedResultOptions.current = new Set();
      loadedComponents.current = new Set();
      focusHandled.current = false;
      setResultOptionsByTest({});
      setComponentsByTest({});
      applyMapping(response);
    });
    if (readOnly) {
      getAnalyzerTypeRevision(
        profileId,
        revision,
        (response) => {
          if (!hasApiError(response)) {
            setTypeSummary(response);
          }
        },
        bridgeId,
      );
    }
    getAnalyzerMappingTests((response) => {
      if (Array.isArray(response)) {
        setCatalogTests(response);
      }
    });
  }, [
    adopting,
    applyMapping,
    bridgeId,
    intl,
    analyzerId,
    profileId,
    readOnly,
    revision,
    routeIsValid,
  ]);

  useEffect(() => {
    requestMapping();
  }, [requestMapping]);

  const retry = () => {
    if (!routeIsValid) {
      return;
    }
    setLoading(true);
    setLoadError(null);
    requestMapping();
  };

  useEffect(() => {
    const selectedTestIds = new Set(
      draftTests
        .filter((test) => test.mappingState === "BOUND" && test.testId)
        .map((test) => test.testId),
    );
    (adoption?.rows || [])
      .filter((planRow) => planRow.bucket === "CHANGED")
      .flatMap((planRow) => [planRow.current, planRow.newDefault])
      .filter((decision) => decision?.test.testId)
      .forEach((decision) => selectedTestIds.add(decision.test.testId));
    selectedTestIds.forEach((testId) => {
      if (loadedResultOptions.current.has(testId)) {
        return;
      }
      loadedResultOptions.current.add(testId);
      getAnalyzerMappingResultOptions(testId, (response) => {
        setResultOptionsByTest((current) => ({
          ...current,
          [testId]: Array.isArray(response) ? response : [],
        }));
      });
    });
  }, [draftTests, adoption]);

  // Every bound test's components: a record lands on one, and a main record with
  // no call target may take only answers on none or on the primary one.
  useEffect(() => {
    draftTests
      .filter((test) => test.mappingState === "BOUND" && test.testId)
      .forEach(({ testId }) => {
        if (loadedComponents.current.has(testId)) {
          return;
        }
        loadedComponents.current.add(testId);
        getAnalyzerMappingComponents(testId, (response) => {
          const components = Array.isArray(response) ? response : [];
          setComponentsByTest((current) => ({
            ...current,
            [testId]: components,
          }));
          setDraftTests((current) =>
            current.some((test) => test.testId === testId && test.placeByCode)
              ? current.map((test) =>
                  test.testId === testId ? placeOnTest(test, components) : test,
                )
              : current,
          );
        });
      });
  }, [draftTests]);

  /**
   * Opens the link's record where it can be fixed: the named value's answer
   * picker once the record's test is mapped, otherwise the record's test
   * picker. A value's picker shows only once the test's answers and
   * components have both loaded, in either order.
   */
  useEffect(() => {
    if (focusHandled.current || !focusTest) {
      return;
    }
    const record = draftTests.find((test) => isFocusedRecord(test));
    if (!record) {
      return;
    }
    const target =
      record.mappingState === "BOUND" &&
      Boolean(focusValue) &&
      record.results.some((result) => result.rawValue === focusValue)
        ? focusedResultRow.current
        : focusedRecordTarget.current;
    const control = target?.querySelector('[role="combobox"]');
    if (!control) {
      return;
    }
    target.scrollIntoView?.({ block: "center" });
    control.focus();
    focusHandled.current = true;
  }, [
    draftTests,
    focusTest,
    focusSubIdentity,
    focusValue,
    resultOptionsByTest,
    componentsByTest,
  ]);

  const updateTest = (key, transform) => {
    setDraftTests((current) =>
      current.map((test) => (recordKey(test) === key ? transform(test) : test)),
    );
    setDirty(true);
    setNotification(null);
  };

  const selectTest = (key, selectedTest) => {
    updateTest(key, (test) => {
      const changed = test.testId !== selectedTest?.id;
      const next = {
        ...test,
        mappingState: selectedTest ? "BOUND" : "UNRESOLVED",
        testId: selectedTest?.id || null,
        componentId: changed ? null : test.componentId || null,
        callComponentId: changed ? null : test.callComponentId || null,
        placeByCode: changed ? Boolean(selectedTest) : test.placeByCode,
        selectedTest: selectedTest || null,
        results: changed ? unresolvedResults(test.results) : test.results,
      };
      return placeOnTest(next, componentsByTest[next.testId]);
    });
  };

  // Answers belong to the component a record lands on, so moving the record
  // to another component clears them.
  const selectComponent = (key, field, component) => {
    updateTest(key, (test) => {
      const next = { ...test, [field]: component?.id || null };
      return answerComponentId(next) === answerComponentId(test)
        ? next
        : { ...next, results: unresolvedResults(test.results) };
    });
  };

  // Excluding keeps the row's selections and each result's own state, so that
  // un-excluding before Save restores them. A saved excluded row has no target.
  const excludeTest = (key, checked) => {
    updateTest(key, (test) => ({
      ...test,
      mappingState: checked ? "EXCLUDED" : test.testId ? "BOUND" : "UNRESOLVED",
      results: test.results.map(({ stateBeforeExclusion, ...result }) =>
        checked
          ? {
              ...result,
              stateBeforeExclusion: stateBeforeExclusion || result.mappingState,
              mappingState: "EXCLUDED",
            }
          : {
              ...result,
              mappingState:
                stateBeforeExclusion ||
                (result.resultOptionId ? "BOUND" : "UNRESOLVED"),
            },
      ),
    }));
  };

  const selectResult = (key, rawValue, selectedOption) => {
    updateTest(key, (test) => ({
      ...test,
      results: test.results.map((result) =>
        result.rawValue === rawValue
          ? {
              ...result,
              mappingState: selectedOption ? "BOUND" : "UNRESOLVED",
              resultOptionId: selectedOption?.id || null,
              selectedOption: selectedOption || null,
            }
          : result,
      ),
    }));
  };

  const excludeResult = (key, rawValue, checked) => {
    updateTest(key, (test) => ({
      ...test,
      results: test.results.map((result) =>
        result.rawValue === rawValue
          ? {
              ...result,
              mappingState: checked
                ? "EXCLUDED"
                : result.resultOptionId
                  ? "BOUND"
                  : "UNRESOLVED",
            }
          : result,
      ),
    }));
  };

  // Takes one side of a changed row: the operator's current decision or the
  // newer revision's default, answers included.
  const takeDecision = (key, decision) => {
    const options = resultOptionsByTest[decision.test.testId] || [];
    updateTest(key, (test) => ({
      ...test,
      mappingState: decision.test.mappingState,
      testId: decision.test.testId || null,
      componentId: decision.test.componentId || null,
      callComponentId: decision.test.callComponentId || null,
      placeByCode: false,
      selectedTest:
        catalogTests.find(
          (candidate) => candidate.id === decision.test.testId,
        ) || null,
      results: test.results.map((result) => {
        const taken = decision.results.find(
          (candidate) => candidate.rawValue === result.rawValue,
        );
        return {
          ...result,
          mappingState: taken?.mappingState || "UNRESOLVED",
          resultOptionId: taken?.testResultId || null,
          selectedOption:
            options.find((option) => option.id === taken?.testResultId) || null,
        };
      }),
    }));
  };

  const updatePayload = useMemo(
    () => ({
      baseMappingFingerprint: mapping?.mappingFingerprint || null,
      tests: draftTests.map((test) => ({
        sourceRowKey: test.sourceRowKey,
        subIdentity: test.subIdentity || "",
        mappingState: test.mappingState,
        testId: test.mappingState === "BOUND" ? test.testId : null,
        componentId:
          test.mappingState === "BOUND" ? test.componentId || null : null,
        callComponentId:
          test.mappingState === "BOUND" ? test.callComponentId || null : null,
      })),
      results: draftTests.flatMap((test) =>
        test.results.map((result) => ({
          sourceRowKey: test.sourceRowKey,
          subIdentity: test.subIdentity || "",
          rawValue: result.rawValue,
          mappingState: result.mappingState,
          testResultId:
            result.mappingState === "BOUND" ? result.resultOptionId : null,
        })),
      ),
    }),
    [draftTests, mapping?.mappingFingerprint],
  );

  const changes = useMemo(
    () => listChanges(mapping?.tests, draftTests),
    [mapping?.tests, draftTests],
  );

  const adoptionRows = useMemo(
    () =>
      new Map(
        (adoption?.rows || []).map((planRow) => [planRowKey(planRow), planRow]),
      ),
    [adoption],
  );

  // Adoption is refused while a dropped record has held results, or while a
  // record still points at a test that is no longer active.
  const adoptionBlocked = (adoption?.rows || []).some(
    (planRow) =>
      planRow.blockReason === "HELD_RESULTS" ||
      draftTests.some(
        (test) =>
          recordKey(test) === planRowKey(planRow) &&
          stillOnInactiveTest(test, planRow),
      ),
  );

  const visibleTests = useMemo(() => {
    if (!embedded) {
      return draftTests;
    }
    const enabledCodes = new Set(
      draftTests
        .filter((test) => !test.subIdentity && test.enabled !== false)
        .map((test) => test.sourceRowKey),
    );
    return draftTests.filter((test) => enabledCodes.has(test.sourceRowKey));
  }, [draftTests, embedded]);

  const savedByKey = useMemo(
    () =>
      new Map((mapping?.tests || []).map((test) => [recordKey(test), test])),
    [mapping],
  );
  const loadingTargets = visibleTests.some(
    (test) =>
      test.mappingState === "BOUND" &&
      test.testId &&
      !componentsByTest[test.testId],
  );
  const unfinishedTests = visibleTests.filter((test) =>
    stopsSave(
      test,
      savedByKey.get(recordKey(test)),
      componentsByTest[test.testId],
    ),
  );
  const saveBlocked = loadingTargets || unfinishedTests.length > 0;
  const confirmable = useMemo(
    () =>
      !saveBlocked &&
      draftTests.length > 0 &&
      draftTests.every(
        (test) =>
          (test.mappingState !== "BOUND" || Boolean(test.selectedTest)) &&
          test.results.every(
            (result) =>
              result.mappingState !== "BOUND" || Boolean(result.selectedOption),
          ),
      ),
    [draftTests, saveBlocked],
  );

  useEffect(() => {
    if (onMappingChange && mapping) {
      onMappingChange(mapping, dirty);
    }
  }, [mapping, dirty, onMappingChange]);

  const counts = useMemo(() => {
    const results = visibleTests.flatMap((test) => test.results);
    return {
      testsBound: visibleTests.filter((test) => test.mappingState === "BOUND")
        .length,
      testsTotal: visibleTests.length,
      unresolved:
        visibleTests.filter(
          (test) =>
            test.mappingState === "UNRESOLVED" ||
            missingTarget(test, componentsByTest[test.testId]),
        ).length +
        results.filter((result) => result.mappingState === "UNRESOLVED").length,
      resultsBound: results.filter((result) => result.mappingState === "BOUND")
        .length,
      resultsTotal: results.length,
    };
  }, [visibleTests, componentsByTest]);

  const save = () => {
    if (!dirty || saving) {
      return;
    }
    setSaving(true);
    saveAnalyzerMapping(analyzerId, updatePayload, (response) => {
      setSaving(false);
      setReviewingSave(false);
      if (hasApiError(response) || !Array.isArray(response.tests)) {
        setNotification({
          kind: "error",
          title: intl.formatMessage({
            id: "analyzerType.mappingEditor.error.save",
          }),
          subtitle: analyzerErrorText(intl, response, null),
        });
        return;
      }
      applyMapping(response);
      setNotification({
        kind: "success",
        title: intl.formatMessage({
          id: "analyzerType.mappingEditor.saved",
        }),
        subtitle: "",
      });
    });
  };

  const saveAdoption = () => {
    if (saving || adoptionBlocked) {
      return;
    }
    setSaving(true);
    adoptAnalyzerRevision(
      analyzerId,
      revision,
      {
        baseMappingFingerprint: adoption?.baseMappingFingerprint || null,
        tests: updatePayload.tests,
        results: updatePayload.results,
      },
      (response) => {
        setSaving(false);
        if (hasApiError(response) || !response?.mappingId) {
          setNotification({
            kind: "error",
            title: intl.formatMessage({
              id: "analyzerType.adoption.error.save",
            }),
            subtitle: analyzerErrorText(intl, response, null),
          });
          return;
        }
        history.push({
          pathname: `/analyzers/${analyzerId}/mapping`,
          state: { adoptedRevision: revision },
        });
      },
    );
  };

  const confirm = () => {
    if (
      readOnly ||
      !confirmable ||
      dirty ||
      confirming ||
      !mapping?.mappingFingerprint
    ) {
      return;
    }
    const confirmedRows = [];
    const excludedRows = [];
    draftTests.forEach((test) => {
      if (test.mappingState !== "UNRESOLVED") {
        const destination =
          test.mappingState === "BOUND" ? confirmedRows : excludedRows;
        destination.push({
          sourceRowKey: test.sourceRowKey,
          subIdentity: test.subIdentity || "",
          rawValue: null,
        });
      }
      test.results.forEach((result) => {
        if (result.mappingState === "UNRESOLVED") return;
        const resultDestination =
          result.mappingState === "BOUND" ? confirmedRows : excludedRows;
        resultDestination.push({
          sourceRowKey: test.sourceRowKey,
          subIdentity: test.subIdentity || "",
          rawValue: result.rawValue,
        });
      });
    });
    setConfirming(true);
    confirmAnalyzerMapping(
      analyzerId,
      {
        baseMappingFingerprint: mapping.mappingFingerprint,
        confirmedRows,
        excludedRows,
      },
      (response) => {
        setConfirming(false);
        if (hasApiError(response)) {
          setNotification({
            kind: "error",
            title: intl.formatMessage({
              id: "analyzerType.mappingEditor.error.confirm",
            }),
            subtitle: analyzerErrorText(intl, response, null),
          });
          return;
        }
        setMapping((current) => ({ ...current, confirmation: response }));
        setNotification({
          kind: "success",
          title: intl.formatMessage({
            id: "analyzerType.mappingEditor.confirmed",
          }),
          subtitle: "",
        });
      },
    );
  };

  const applyToAnalyzer = () => {
    if (
      readOnly ||
      saveBlocked ||
      dirty ||
      saving ||
      applying ||
      !mapping?.mappingId ||
      !mapping?.mappingFingerprint ||
      mapping?.confirmation?.state !== "CURRENT"
    ) {
      return;
    }
    setApplying(true);
    applyAnalyzerMapping(
      analyzerId,
      {
        mappingId: mapping.mappingId,
        revision: mapping.mappingRevision,
        mappingFingerprint: mapping.mappingFingerprint,
      },
      (response) => {
        setApplying(false);
        const applied =
          !hasApiError(response) && String(response?.id) === String(analyzerId);
        setNotification({
          kind: applied ? "success" : "error",
          title: intl.formatMessage({
            id: applied
              ? "analyzerType.mappingEditor.appliedToAnalyzer"
              : "analyzerType.mappingEditor.error.applyToAnalyzer",
          }),
          subtitle: applied ? "" : analyzerErrorText(intl, response, null),
        });
      },
    );
  };

  const mappingMatchesRoute = readOnly
    ? mapping?.profileId === profileId && mapping?.profileRevision === revision
    : String(mapping?.analyzerId) === String(analyzerId);
  const currentTypeSummary =
    readOnly &&
    typeSummary?.profileId === profileId &&
    typeSummary?.revision === revision
      ? typeSummary
      : null;

  if (
    !routeError &&
    (loading || resolvingRevision || (!loadError && !mappingMatchesRoute))
  ) {
    return (
      <div className="analyzer-type-mapping__loading">
        <Loading
          withOverlay={false}
          description={intl.formatMessage({
            id: "analyzerType.mappingEditor.loading",
          })}
        />
      </div>
    );
  }

  if (routeError || loadError || !mapping) {
    return (
      <Grid fullWidth className="analyzer-type-mapping">
        <Column lg={16} md={8} sm={4}>
          <ActionableNotification
            inline
            kind="error"
            lowContrast
            title={intl.formatMessage({
              id: "analyzerType.mappingEditor.error.load",
            })}
            subtitle={routeError || loadError?.cause || ""}
            actionButtonLabel={intl.formatMessage({
              id: routeError
                ? "analyzerType.mappingEditor.return"
                : "common.retry",
            })}
            onActionButtonClick={
              routeError ? () => history.push(returnDestination) : retry
            }
          />
        </Column>
      </Grid>
    );
  }

  const heading = intl.formatMessage(
    {
      id: adopting
        ? "analyzerType.adoption.title"
        : "analyzerType.mappingEditor.title",
    },
    { name: mapping.displayName, revision },
  );
  const currentUrl = `${location.pathname}${location.search}`;
  const duplicateParams = new URLSearchParams({
    action: "duplicate",
    profile: mapping.profileId,
    revision: String(mapping.profileRevision),
    ...(bridgeId ? { bridgeId } : {}),
    returnTo: currentUrl,
  });
  const confirmation = mapping.confirmation || { state: "UNCONFIRMED" };

  const decisionName = (decision) =>
    decision?.test.mappingState === "BOUND"
      ? catalogTests.find((candidate) => candidate.id === decision.test.testId)
          ?.name || decision.test.testId
      : intl.formatMessage({ id: stateMessageId(decision?.test.mappingState) });

  const decisionAnswers = (decision) =>
    decision.results
      .filter((result) => result.mappingState === "BOUND")
      .map(
        (result) =>
          `${result.rawValue} → ${
            (resultOptionsByTest[decision.test.testId] || []).find(
              (option) => option.id === result.testResultId,
            )?.label || result.testResultId
          }`,
      )
      .join(", ");

  const renderAdoptionDetail = (test, planRow) => {
    const key = recordKey(test);
    if (stillOnInactiveTest(test, planRow)) {
      return (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "analyzerType.adoption.blocked.inactiveTest",
          })}
        />
      );
    }
    if (planRow.bucket !== "CHANGED") {
      return null;
    }
    return (
      <div
        className="analyzer-type-mapping__adoption-comparison"
        data-testid={`adoption-comparison-${key}`}
      >
        {[
          ["current", planRow.current, "keepCurrent"],
          ["newDefault", planRow.newDefault, "useNewDefault"],
        ]
          .filter(([, decision]) => decision)
          .map(([side, decision, action]) => (
            <div key={side}>
              <strong>
                <FormattedMessage
                  id={`analyzerType.adoption.changed.${side}`}
                  values={{ name: decisionName(decision) }}
                />
              </strong>
              {decisionAnswers(decision) && (
                <span>{decisionAnswers(decision)}</span>
              )}
              <Button
                kind="ghost"
                size="sm"
                onClick={() => takeDecision(key, decision)}
              >
                <FormattedMessage id={`analyzerType.adoption.${action}`} />
              </Button>
            </div>
          ))}
      </div>
    );
  };

  const renderAdoptionSections = () => {
    const bucketOf = (test) =>
      adoptionRows.get(recordKey(test))?.bucket || "UNCHANGED";
    const outsideProposal = adoption.rows.filter(
      (planRow) =>
        !draftTests.some((test) => recordKey(test) === planRowKey(planRow)),
    );
    const held = outsideProposal.filter(
      (planRow) => planRow.blockReason === "HELD_RESULTS",
    );
    const retired = outsideProposal.filter(
      (planRow) => planRow.bucket === "RETIRED",
    );
    const bucketHeading = (bucket, id, values) => (
      <div className="analyzer-type-mapping__section-heading">
        <div>
          <h2 id={id}>
            <FormattedMessage id={`analyzerType.adoption.bucket.${bucket}`} />
          </h2>
          <p>
            <FormattedMessage
              id={`analyzerType.adoption.bucket.${bucket}.help`}
              values={values}
            />
          </p>
        </div>
      </div>
    );
    return (
      <>
        {ADOPTION_BUCKETS.map((bucket) => {
          const rows = draftTests.filter((test) => bucketOf(test) === bucket);
          const heldHere = bucket === "BLOCKED" ? held : [];
          if (rows.length === 0 && heldHere.length === 0) {
            return null;
          }
          const id = `adoption-bucket-${bucket.toLowerCase()}`;
          return (
            <section
              key={bucket}
              aria-labelledby={id}
              className="analyzer-type-mapping__bucket"
            >
              {bucketHeading(bucket.toLowerCase(), id)}
              {heldHere.map((planRow) => (
                <InlineNotification
                  key={planRowKey(planRow)}
                  kind="error"
                  lowContrast
                  hideCloseButton
                  title={intl.formatMessage(
                    { id: "analyzerType.adoption.blocked.heldResults" },
                    {
                      code: planRowKey(planRow),
                      revision: adoption.fromRevision,
                    },
                  )}
                />
              ))}
              {heldHere.length > 0 && (
                <CarbonLink as={Link} to={analyzerResultsPath(analyzerId)}>
                  <FormattedMessage id="analyzerType.adoption.blocked.reviewHeld" />
                </CarbonLink>
              )}
              {rows.length > 0 && renderRows(rows)}
            </section>
          );
        })}
        {retired.length > 0 && (
          <section
            aria-labelledby="adoption-bucket-retired"
            className="analyzer-type-mapping__bucket"
          >
            {bucketHeading("retired", "adoption-bucket-retired", {
              revision: adoption.toRevision,
            })}
            <ul className="analyzer-type-mapping__retired">
              {retired.map((planRow) => (
                <li key={planRowKey(planRow)}>
                  <strong>{planRowKey(planRow)}</strong>
                  <span>{decisionName(planRow.current)}</span>
                </li>
              ))}
            </ul>
          </section>
        )}
      </>
    );
  };

  // Embedded in setup, the page chrome and the way out belong to the wizard.
  const frame = (content) =>
    embedded ? (
      <div className="analyzer-type-mapping analyzer-type-mapping--embedded">
        <div className="analyzer-type-mapping__body">{content}</div>
      </div>
    ) : (
      <Grid fullWidth className="analyzer-type-mapping">
        <Column lg={16} md={8} sm={4}>
          <div className="analyzer-type-mapping__body">{content}</div>
        </Column>
      </Grid>
    );

  // The rows a filter shows are grouped by their saved state, so a row stays
  // where it is while the operator works on it and moves only when saved.
  const savedOf = (test) => savedByKey.get(recordKey(test)) || test;
  const groupOf = (test) => {
    const saved = savedOf(test);
    if (
      needsMapping(saved) ||
      missingTarget(saved, componentsByTest[saved.testId])
    ) {
      return "unresolved";
    }
    return saved.mappingState === "EXCLUDED" ? "excluded" : "bound";
  };
  const groupCounts = { unresolved: 0, bound: 0, excluded: 0 };
  visibleTests.forEach((test) => {
    groupCounts[groupOf(test)] += 1;
  });
  const activeFilter =
    filter ||
    (focusTest || groupCounts.unresolved === 0 ? "all" : "unresolved");
  const needle = search.trim().toLowerCase();
  const shownTests = visibleTests.filter(
    (test) =>
      (activeFilter === "all" || groupOf(test) === activeFilter) &&
      (!needle ||
        [
          recordLabel(test),
          test.testNameHint,
          test.loinc,
          ...(test.aliases || []),
          ...(test.codings || []).flatMap(({ code, display }) => [
            code,
            display,
          ]),
          testItemText(test.selectedTest),
        ]
          .filter(Boolean)
          .some((text) => text.toLowerCase().includes(needle))),
  );
  const filters = [
    ["unresolved", groupCounts.unresolved],
    ["bound", groupCounts.bound],
    ["excluded", groupCounts.excluded],
    ["all", visibleTests.length],
  ];

  // A record's values show when one needs mapping or the record has unsaved
  // edits; after that the operator opens and closes them.
  const valuesShown = (test) =>
    valuesOpen[recordKey(test)] ??
    (test.results.some((result) => result.mappingState === "UNRESOLVED") ||
      listChanges([savedOf(test)], [test]).length > 0 ||
      isFocusedRecord(test));

  const hiddenLabel = (text) => (
    <span className="cds--visually-hidden">{text}</span>
  );

  const renderValues = (test, key) => {
    const components = componentsByTest[test.testId] || [];
    const answerComponent = answerComponentId(test);
    // As the save checks it: an answer on the record's component, or with none
    // set an answer on no component or the primary one.
    const resultOptions = test.testId
      ? resultOptionsByTest[test.testId]?.filter((option) =>
          answerComponent
            ? option.componentId === answerComponent
            : !option.componentId ||
              components.some(
                (component) =>
                  component.id === option.componentId && component.primary,
              ),
        )
      : undefined;
    const targetComponent = components.find((component) =>
      answerComponent ? component.id === answerComponent : component.primary,
    );
    const numericAnswerTarget =
      !missingTarget(test, components) && targetComponent?.resultType === "N";
    if (test.mappingState !== "BOUND") {
      return (
        <p className="analyzer-type-mapping__values-hint">
          <FormattedMessage
            id="analyzerType.mappingEditor.values.testFirst"
            values={{ count: test.results.length }}
          />
        </p>
      );
    }
    if (numericAnswerTarget) {
      return (
        <div className="analyzer-type-mapping__catalog-action">
          <InlineNotification
            kind="warning"
            lowContrast
            hideCloseButton
            title={intl.formatMessage({
              id: "analyzerType.mappingEditor.received.numericMismatch",
            })}
            subtitle={intl.formatMessage({
              id: "analyzerType.mappingEditor.received.numericCorrection",
            })}
          />
          <ReviewTypeLink
            analyzerId={embedded ? null : analyzerId}
            bridgeId={bridgeId}
            displayName={mapping?.displayName}
          />
          {!readOnly && (
            <CarbonLink
              as={Link}
              to={`/analyzers?setup=connect&analyzerId=${encodeURIComponent(analyzerId)}&profile=${encodeURIComponent(mapping.profileId)}&revision=${mapping.profileRevision}`}
            >
              <FormattedMessage id="analyzerType.mappingEditor.received.reviewConnection" />
            </CarbonLink>
          )}
        </div>
      );
    }
    const mappedValues = test.results.filter(
      (result) => result.mappingState !== "UNRESOLVED",
    ).length;
    const shown = valuesShown(test);
    const valuesId = `analyzer-values-${key.replace(/[^a-z0-9]/gi, "-")}`;
    return (
      <>
        <div className="analyzer-type-mapping__values-toggle">
          <span>
            <FormattedMessage
              id="analyzerType.mappingEditor.values.summary"
              values={{ mapped: mappedValues, total: test.results.length }}
            />
          </span>
          <Button
            kind="ghost"
            size="sm"
            aria-expanded={shown}
            aria-controls={valuesId}
            onClick={() =>
              setValuesOpen((current) => ({ ...current, [key]: !shown }))
            }
          >
            <FormattedMessage
              id={
                shown
                  ? "analyzerType.mappingEditor.values.hide"
                  : "analyzerType.mappingEditor.values.show"
              }
            />
          </Button>
        </div>
        {shown && (
          <div id={valuesId} className="analyzer-type-mapping__values-list">
            {resultOptions === undefined ||
            componentsByTest[test.testId] === undefined ? (
              <Loading
                small
                withOverlay={false}
                description={intl.formatMessage({
                  id: "analyzerType.mappingEditor.results.loading",
                })}
              />
            ) : resultOptions.length === 0 ? (
              <div className="analyzer-type-mapping__catalog-action">
                <p>
                  {test.results.map((result) => (
                    <code key={result.rawValue}>{result.rawValue}</code>
                  ))}
                </p>
                <p>
                  <FormattedMessage id="analyzerType.mappingEditor.results.empty" />
                </p>
                <CarbonLink
                  as={Link}
                  to={`/MasterListsPage/TestCatalogEditor/${test.testId}/sample-results?returnTo=${encodeURIComponent(
                    currentUrl,
                  )}`}
                >
                  <FormattedMessage id="analyzerType.mappingEditor.results.openCatalog" />
                </CarbonLink>
              </div>
            ) : (
              <ul>
                {test.results.map((result) =>
                  renderValue(test, key, result, resultOptions),
                )}
              </ul>
            )}
          </div>
        )}
      </>
    );
  };

  const renderValue = (test, key, result, resultOptions) => {
    const selectedOption =
      resultOptions.find((option) => option.id === result.resultOptionId) ||
      result.selectedOption ||
      null;
    // The server suggests an answer of the test the row had when it loaded, so
    // the suggestion holds only while that answer is still on offer.
    const suggestedOption =
      !readOnly &&
      result.mappingState === "UNRESOLVED" &&
      result.suggestedOption
        ? resultOptions.find(
            (option) => option.id === result.suggestedOption.id,
          ) || null
        : null;
    const fieldId = `${key}-${result.rawValue.replace(/[^a-z0-9]/gi, "-")}`;
    const pickerProps = {
      id: `result-${fieldId}`,
      size: "sm",
      titleText: hiddenLabel(
        intl.formatMessage(
          { id: "analyzerType.mappingEditor.resultPicker" },
          { value: result.rawValue },
        ),
      ),
      items: resultOptions,
      itemToString: resultItemText,
      selectedItem:
        result.mappingState === "UNRESOLVED" ? null : selectedOption,
      disabled: readOnly || result.mappingState === "EXCLUDED",
      // Clearing a controlled ComboBox fires onChange(null), which must not
      // undo a saved exclusion.
      onChange: ({ selectedItem }) => {
        if (result.mappingState !== "EXCLUDED") {
          selectResult(key, result.rawValue, selectedItem);
        }
      },
    };
    return (
      <li
        className="analyzer-type-mapping__value"
        key={`${key}:${result.rawValue}`}
        ref={
          isFocusedRecord(test) && result.rawValue === focusValue
            ? focusedResultRow
            : null
        }
      >
        <div className="analyzer-type-mapping__value-source">
          <code>{result.rawValue}</code>
          {result.mappingState === "UNRESOLVED" && result.unresolvedReason && (
            <span>
              <FormattedMessage
                id={`analyzerType.mappingEditor.reason.result.${result.unresolvedReason.toLowerCase()}`}
              />
            </span>
          )}
          {(result.origin === "OVERRIDE" || result.observed) && (
            <span className="analyzer-type-mapping__tags">
              {result.origin === "OVERRIDE" && (
                <Tag type="cool-gray" size="sm">
                  <FormattedMessage id="analyzerType.mappingEditor.origin.override" />
                </Tag>
              )}
              {result.observed && (
                <Tag type="blue" size="sm">
                  <FormattedMessage id="analyzerType.mappingEditor.observed" />
                </Tag>
              )}
            </span>
          )}
        </div>
        <div className="analyzer-type-mapping__value-target">
          {readOnly ? (
            <p className="analyzer-type-mapping__target-text">
              {result.mappingState === "BOUND" ? selectedOption?.label : null}
            </p>
          ) : resultOptions.length > LONG_LIST ? (
            <ComboBox
              {...pickerProps}
              placeholder={intl.formatMessage({
                id: "analyzerType.mappingEditor.resultPicker.placeholder",
              })}
              shouldFilterItem={includesComboBoxText}
            />
          ) : (
            <Dropdown
              {...pickerProps}
              label={intl.formatMessage({
                id: "analyzerType.mappingEditor.resultPicker.placeholder",
              })}
            />
          )}
          {suggestedOption && (
            <div className="analyzer-type-mapping__suggestion">
              <span>
                <FormattedMessage
                  id="analyzerType.mappingEditor.suggestion"
                  values={{ name: resultItemText(suggestedOption) }}
                />
              </span>
              <Button
                kind="ghost"
                size="sm"
                onClick={() =>
                  selectResult(key, result.rawValue, suggestedOption)
                }
              >
                <FormattedMessage id="analyzerType.mappingEditor.useSuggestedAnswer" />
              </Button>
            </div>
          )}
        </div>
        {!readOnly && (
          <Checkbox
            id={`exclude-result-${fieldId}`}
            aria-label={intl.formatMessage(
              { id: "analyzerType.mappingEditor.excludeResult" },
              { value: result.rawValue },
            )}
            labelText={intl.formatMessage({
              id: "analyzerType.mappingEditor.excludeResult.short",
            })}
            checked={result.mappingState === "EXCLUDED"}
            onChange={(_, state) =>
              excludeResult(key, result.rawValue, state.checked)
            }
          />
        )}
      </li>
    );
  };

  const renderRow = (test) => {
    const selectedTest =
      catalogTests.find((candidate) => candidate.id === test.testId) ||
      test.selectedTest ||
      null;
    const components = componentsByTest[test.testId] || [];
    const key = recordKey(test);
    const label = recordLabel(test);
    const planRow = adopting ? adoptionRows.get(key) : null;
    const hasReceivedValues = test.receivedValues?.length > 0;
    const showAnswers =
      test.results.length > 0 && test.mappingState !== "EXCLUDED";
    const state =
      needsMapping(test) || missingTarget(test, components)
        ? "UNRESOLVED"
        : test.mappingState;
    const identity = [
      test.loinc && `LOINC ${test.loinc}`,
      ...(test.codings || [])
        .filter((coding) => coding.system !== LOINC_SYSTEM)
        .map((coding) => `${coding.system} ${coding.display || coding.code}`),
      ...(test.aliases || []).map((alias) =>
        intl.formatMessage(
          { id: "analyzerType.mappingEditor.alias" },
          { alias },
        ),
      ),
    ].filter(Boolean);
    return (
      <li
        key={key}
        className="analyzer-type-mapping__row"
        data-testid="analyzer-type-mapping-row"
      >
        {planRow && (
          <div className="analyzer-type-mapping__row-adoption">
            {renderAdoptionDetail(test, planRow)}
          </div>
        )}
        <div className="analyzer-type-mapping__row-code">
          <strong>{label}</strong>
          {test.testNameHint && <span>{test.testNameHint}</span>}
          {identity.length > 0 && (
            <span className="analyzer-type-mapping__identity">
              {identity.map((part) => (
                <span key={part}>{part}</span>
              ))}
            </span>
          )}
        </div>
        <div
          className="analyzer-type-mapping__row-target"
          ref={isFocusedRecord(test) ? focusedRecordTarget : null}
        >
          {readOnly ? (
            <p className="analyzer-type-mapping__target-text">
              {test.mappingState === "BOUND" && selectedTest
                ? testItemText(selectedTest)
                : null}
            </p>
          ) : (
            <ComboBox
              id={`analyzer-test-${key}`}
              size="sm"
              titleText={hiddenLabel(
                intl.formatMessage(
                  { id: "analyzerType.mappingEditor.testPicker" },
                  { code: label },
                ),
              )}
              placeholder={intl.formatMessage({
                id: "analyzerType.mappingEditor.testPicker.placeholder",
              })}
              items={catalogTests}
              itemToString={testItemText}
              shouldFilterItem={includesComboBoxText}
              // An excluded row keeps showing its prior choice: clearing a
              // controlled ComboBox fires onChange(null), which must not undo
              // the saved decision.
              selectedItem={
                test.mappingState === "UNRESOLVED" ? null : selectedTest
              }
              disabled={test.mappingState === "EXCLUDED"}
              onChange={({ selectedItem }) => {
                if (test.mappingState !== "EXCLUDED") {
                  selectTest(key, selectedItem);
                }
              }}
            />
          )}
          {test.mappingState === "UNRESOLVED" && test.unresolvedReason && (
            <p className="analyzer-type-mapping__reason">
              <FormattedMessage
                id={
                  shipsWithoutCode(test)
                    ? "analyzerType.mappingEditor.reason.test.no_coding"
                    : `analyzerType.mappingEditor.reason.test.${test.unresolvedReason.toLowerCase()}`
                }
              />
            </p>
          )}
          {!readOnly &&
            test.suggestedTest &&
            test.mappingState === "UNRESOLVED" && (
              <div className="analyzer-type-mapping__suggestion">
                <span>
                  <FormattedMessage
                    id="analyzerType.mappingEditor.suggestion"
                    values={{ name: test.suggestedTest.name }}
                  />
                </span>
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() => selectTest(key, test.suggestedTest)}
                >
                  <FormattedMessage id="analyzerType.mappingEditor.useSuggestion" />
                </Button>
              </div>
            )}
          {componentTargets(test, components).map(
            ({ field, title, items, selected, required }) =>
              !readOnly &&
              componentsByTest[test.testId] &&
              items.length === 0 ? (
                <p key={field} className="analyzer-type-mapping__reason">
                  {intl.formatMessage(
                    {
                      id:
                        field === "callComponentId"
                          ? "analyzerType.mappingEditor.noPlace.call"
                          : "analyzerType.mappingEditor.noPlace",
                    },
                    { test: selectedTest?.name, code: label },
                  )}
                </p>
              ) : readOnly ? (
                <p key={field} className="analyzer-type-mapping__target-detail">
                  {intl.formatMessage(
                    { id: `analyzerType.mappingEditor.${title}` },
                    { code: label },
                  )}{" "}
                  <strong>{componentItemText(selected)}</strong>
                </p>
              ) : (
                <Dropdown
                  key={field}
                  id={`analyzer-${field === "callComponentId" ? "call-" : ""}component-${key}`}
                  size="sm"
                  type="inline"
                  titleText={intl.formatMessage(
                    { id: `analyzerType.mappingEditor.${title}` },
                    { code: label },
                  )}
                  label={intl.formatMessage({
                    id: "analyzerType.mappingEditor.componentPicker.placeholder",
                  })}
                  items={items}
                  itemToString={componentItemText}
                  selectedItem={selected || null}
                  invalid={required && !selected}
                  invalidText={intl.formatMessage({
                    id: "analyzerType.mappingEditor.componentPicker.required",
                  })}
                  onChange={({ selectedItem }) =>
                    selectComponent(key, field, selectedItem)
                  }
                />
              ),
          )}
        </div>
        <div className="analyzer-type-mapping__row-receive">
          {!readOnly && (
            <Checkbox
              id={`exclude-test-${key}`}
              aria-label={intl.formatMessage(
                { id: "analyzerType.mappingEditor.excludeTest" },
                { code: label },
              )}
              labelText={intl.formatMessage({
                id: "analyzerType.mappingEditor.excludeResult.short",
              })}
              checked={test.mappingState === "EXCLUDED"}
              onChange={(_, checkState) => excludeTest(key, checkState.checked)}
            />
          )}
        </div>
        <div className="analyzer-type-mapping__row-state">
          <MappingState state={state} />
          {test.origin === "OVERRIDE" && (
            <Tag type="cool-gray" size="sm">
              <FormattedMessage id="analyzerType.mappingEditor.origin.override" />
            </Tag>
          )}
        </div>
        {(hasReceivedValues || showAnswers) && (
          <div className="analyzer-type-mapping__row-values">
            {hasReceivedValues && (
              <ReceivedValuesTable values={test.receivedValues} label={label} />
            )}
            {showAnswers && renderValues(test, key)}
          </div>
        )}
      </li>
    );
  };

  const renderRows = (rows) => (
    <>
      <div className="analyzer-type-mapping__columns" aria-hidden="true">
        <span>
          <FormattedMessage id="analyzerType.mappingEditor.sourceCode" />
        </span>
        <span>
          <FormattedMessage id="analyzerType.mappingEditor.column.test" />
        </span>
        <span />
        <span>
          <FormattedMessage id="analyzerType.mappingEditor.column.state" />
        </span>
      </div>
      <ul className="analyzer-type-mapping__rows">{rows.map(renderRow)}</ul>
    </>
  );

  // One action bar: Save, then Confirm, then Apply (or the step after Verify),
  // with only the next one primary.
  const final =
    nextAction ||
    (embedded
      ? null
      : {
          label: intl.formatMessage({
            id: "analyzerType.mappingEditor.applyToAnalyzer",
          }),
          onClick: applyToAnalyzer,
          disabled:
            dirty ||
            saving ||
            applying ||
            !mapping.mappingId ||
            !mapping.mappingFingerprint ||
            confirmation.state !== "CURRENT",
        });
  const nextStep = dirty
    ? "save"
    : confirmation.state !== "CURRENT"
      ? "confirm"
      : "final";
  const unfinishedText =
    unfinishedTests.length > 0
      ? intl.formatMessage(
          { id: "analyzerType.mappingEditor.unfinished" },
          { codes: intl.formatList(unfinishedTests.map(recordLabel)) },
        )
      : null;
  const barStatus = dirty
    ? "analyzerType.mappingEditor.unsaved"
    : !confirmable
      ? "analyzerType.mappingEditor.incomplete"
      : null;
  const unresolvedText =
    statusText ??
    (counts.unresolved > 0
      ? intl.formatMessage(
          { id: "analyzerType.mappingEditor.partial" },
          { count: counts.unresolved },
        )
      : null);

  const renderOverview = () => (
    <section
      className="analyzer-type-mapping__overview"
      aria-label={intl.formatMessage({
        id: "analyzerType.mappingEditor.summary",
      })}
    >
      <div className="analyzer-type-mapping__filters">
        <ContentSwitcher
          size="md"
          selectedIndex={filters.findIndex(([name]) => name === activeFilter)}
          onChange={({ name }) => setFilter(name)}
          className="analyzer-type-mapping__switcher"
        >
          {filters.map(([name, count]) => (
            <Switch
              key={name}
              name={name}
              text={intl.formatMessage(
                { id: `analyzerType.mappingEditor.filter.${name}` },
                { count },
              )}
            />
          ))}
        </ContentSwitcher>
        <Search
          id="analyzer-mapping-search"
          size="md"
          labelText={intl.formatMessage({
            id: "analyzerType.mappingEditor.search",
          })}
          placeholder={intl.formatMessage({
            id: "analyzerType.mappingEditor.search",
          })}
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
      </div>
      <ul className="analyzer-type-mapping__status">
        {!readOnly && (
          <li>
            <StatusIcon
              kind={
                confirmation.state === "CURRENT"
                  ? "success"
                  : confirmation.state === "STALE"
                    ? "warning"
                    : "none"
              }
            />
            {confirmation.state === "CURRENT"
              ? intl.formatMessage(
                  { id: "analyzerType.mappingEditor.confirmation.by" },
                  {
                    actor: confirmation.confirmedByDisplayName,
                    date: intl.formatDate(confirmation.confirmedAt, {
                      year: "numeric",
                      month: "short",
                      day: "numeric",
                      hour: "numeric",
                      minute: "2-digit",
                    }),
                  },
                )
              : intl.formatMessage({
                  id:
                    confirmation.state === "STALE"
                      ? "analyzerType.mappingEditor.confirmation.stale"
                      : "analyzerType.mappingEditor.confirmation.unconfirmed",
                })}
          </li>
        )}
        {counts.resultsTotal > 0 && (
          <li>
            <StatusIcon
              kind={
                counts.resultsBound === counts.resultsTotal ? "success" : "none"
              }
            />
            {intl.formatMessage(
              { id: "analyzerType.mappingEditor.values.total" },
              { mapped: counts.resultsBound, total: counts.resultsTotal },
            )}
          </li>
        )}
        {unresolvedText && (
          <li>
            <StatusIcon kind="warning" />
            {unresolvedText}
          </li>
        )}
      </ul>
    </section>
  );

  return frame(
    <>
      {!embedded && (
        <AnalyzerPageHeader
          breadcrumbs={
            readOnly
              ? [
                  { label: "home.label", link: "/" },
                  { label: "analyzer.page.hierarchy.root", link: "/analyzers" },
                  { label: "analyzerType.page.title", link: returnDestination },
                  { label: heading, isCurrentPage: true },
                ]
              : [
                  { label: "home.label", link: "/" },
                  { label: "analyzer.page.hierarchy.root", link: "/analyzers" },
                  { label: heading, isCurrentPage: true },
                ]
          }
          title={heading}
          subtitle={
            <>
              {intl.formatMessage(
                { id: "analyzerType.mappingEditor.subtitle" },
                {
                  protocol: mapping.protocol,
                  revision: mapping.profileRevision,
                },
              )}
              <br />
              {intl.formatMessage(
                {
                  id: readOnly
                    ? "analyzerType.mappingEditor.mode.defaults"
                    : adopting
                      ? "analyzerType.mappingEditor.mode.adoption"
                      : "analyzerType.mappingEditor.mode.own",
                },
                { from: adoption?.fromRevision, revision },
              )}
            </>
          }
          actions={
            <>
              <Button
                as={Link}
                kind="ghost"
                renderIcon={ArrowLeft}
                to={returnDestination}
              >
                <FormattedMessage id="analyzerType.mappingEditor.return" />
              </Button>
              {readOnly && (
                <Button
                  as={Link}
                  kind="secondary"
                  renderIcon={Copy}
                  to={`/analyzers/types?${duplicateParams.toString()}`}
                >
                  <FormattedMessage id="analyzerType.button.duplicate" />
                </Button>
              )}
            </>
          }
        />
      )}

      {!embedded && !adopting && location.state?.adoptedRevision && (
        <InlineNotification
          kind="success"
          lowContrast
          className="analyzer-type-mapping__notice"
          title={intl.formatMessage(
            { id: "analyzerType.adoption.adopted" },
            { revision: location.state.adoptedRevision },
          )}
        />
      )}
      {readOnly && (
        <AffectedAnalyzerList
          analyzers={currentTypeSummary?.affectedAnalyzers || []}
          revision={currentTypeSummary?.revision}
        />
      )}

      {adopting ? (
        renderAdoptionSections()
      ) : (
        <section aria-labelledby="analyzer-type-test-mappings">
          <h2
            id="analyzer-type-test-mappings"
            className="analyzer-type-mapping__section-title"
          >
            <FormattedMessage id="analyzerType.mappingEditor.tests.heading" />
          </h2>
          {draftTests.length === 0 ? (
            <InlineNotification
              kind="info"
              lowContrast
              hideCloseButton
              title={intl.formatMessage({
                id: "analyzerType.mappingEditor.tests.none",
              })}
            />
          ) : (
            <>
              {renderOverview()}
              {shownTests.length === 0 ? (
                <p className="analyzer-type-mapping__empty">
                  <FormattedMessage
                    id={
                      needle
                        ? "analyzerType.mappingEditor.filter.noMatch"
                        : `analyzerType.mappingEditor.filter.${activeFilter}.empty`
                    }
                  />
                </p>
              ) : (
                renderRows(shownTests)
              )}
            </>
          )}
        </section>
      )}

      {mapping.controlRecognition && (
        <section
          className="analyzer-type-mapping__recognition"
          aria-labelledby="analyzer-type-recognition"
        >
          <h2
            id="analyzer-type-recognition"
            className="analyzer-type-mapping__section-title"
          >
            <FormattedMessage id="analyzerType.mappingEditor.recognition.heading" />
          </h2>
          <p className="analyzer-type-mapping__recognition-mode">
            <strong>
              {formatRecognitionMode(
                intl,
                mapping.controlRecognition.mode,
                mapping.controlRecognition.conditions,
              )}
            </strong>
            {mapping.controlRecognition.mode === "NONE" ? (
              <span>
                {intl.formatMessage({
                  id: "analyzerType.mappingEditor.recognition.none",
                })}
              </span>
            ) : (
              mapping.controlRecognition.conditions.length === 0 && (
                <span>
                  {intl.formatMessage({
                    id: "analyzerType.recognition.mode.unconfigured",
                  })}
                </span>
              )
            )}
          </p>
          {mapping.controlRecognition.mode !== "NONE" &&
            mapping.controlRecognition.conditions.length > 0 && (
              <ul>
                {mapping.controlRecognition.conditions.map((condition) => (
                  <li key={condition.key}>
                    <strong>
                      {formatRecognitionCondition(intl, condition)}
                    </strong>
                    {(condition.controlLevel || condition.controlType) && (
                      <span>
                        {[condition.controlLevel, condition.controlType]
                          .filter(Boolean)
                          .join(" · ")}
                      </span>
                    )}
                  </li>
                ))}
              </ul>
            )}
        </section>
      )}

      {!readOnly && (
        <div
          className="analyzer-type-mapping__bar"
          data-testid="analyzer-mapping-actions"
        >
          {notification && (
            <InlineNotification
              kind={notification.kind}
              lowContrast
              className="analyzer-type-mapping__bar-notice"
              title={notification.title}
              subtitle={notification.subtitle}
              onCloseButtonClick={() => setNotification(null)}
            />
          )}
          <div className="analyzer-type-mapping__bar-row">
            <p className="analyzer-type-mapping__bar-status">
              {unfinishedText ||
                (adopting
                  ? adoptionBlocked && (
                      <FormattedMessage id="analyzerType.adoption.bucket.blocked.help" />
                    )
                  : barStatus && <FormattedMessage id={barStatus} />)}
            </p>
            <div className="analyzer-type-mapping__bar-buttons">
              {adopting ? (
                <Button
                  renderIcon={Save}
                  disabled={saving || adoptionBlocked || saveBlocked}
                  onClick={saveAdoption}
                >
                  <FormattedMessage
                    id="analyzerType.adoption.save"
                    values={{ revision }}
                  />
                </Button>
              ) : (
                <>
                  <Button
                    kind={nextStep === "save" ? "primary" : "secondary"}
                    renderIcon={Save}
                    disabled={!dirty || saving || saveBlocked}
                    onClick={() => setReviewingSave(true)}
                  >
                    <FormattedMessage id="analyzerType.mappingEditor.save" />
                  </Button>
                  <Button
                    kind={nextStep === "confirm" ? "primary" : "secondary"}
                    disabled={
                      !confirmable ||
                      dirty ||
                      confirming ||
                      !mapping.mappingFingerprint
                    }
                    onClick={confirm}
                  >
                    <FormattedMessage id="analyzerType.mappingEditor.confirm" />
                  </Button>
                  {final && (
                    <Button
                      kind={nextStep === "final" ? "primary" : "secondary"}
                      renderIcon={final.icon}
                      disabled={final.disabled || saveBlocked}
                      onClick={final.onClick}
                    >
                      {final.label}
                    </Button>
                  )}
                </>
              )}
            </div>
          </div>
        </div>
      )}
      <Modal
        open={reviewingSave}
        size="sm"
        modalHeading={intl.formatMessage({
          id: "analyzerType.mappingEditor.changes.heading",
        })}
        primaryButtonText={intl.formatMessage({
          id: "analyzerType.mappingEditor.changes.save",
        })}
        secondaryButtonText={intl.formatMessage({
          id: "label.button.cancel",
        })}
        primaryButtonDisabled={saving}
        onRequestSubmit={save}
        onRequestClose={() => setReviewingSave(false)}
      >
        {changes.length === 0 ? (
          <p>
            <FormattedMessage id="analyzerType.mappingEditor.changes.none" />
          </p>
        ) : (
          <ul data-testid="analyzer-mapping-changes">
            {changes.map((change) => (
              <li key={change.key}>
                <strong>{change.label}</strong>{" "}
                <FormattedMessage
                  id="analyzerType.mappingEditor.changes.row"
                  values={{
                    from:
                      change.from.name ||
                      intl.formatMessage({
                        id: stateMessageId(change.from.state),
                      }),
                    to:
                      change.to.name ||
                      intl.formatMessage({
                        id: stateMessageId(change.to.state),
                      }),
                  }}
                />
              </li>
            ))}
          </ul>
        )}
      </Modal>
    </>,
  );
};

export default AnalyzerTypeMappingEditor;
