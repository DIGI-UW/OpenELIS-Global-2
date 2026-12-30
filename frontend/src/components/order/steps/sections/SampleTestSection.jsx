import CultureBottleFields from "./CultureBottleFields";
import { RequiredMarker } from "../../../common/RequiredMarker";
import React, { useState, useEffect, useRef, useContext } from "react";
import { useIntl, FormattedMessage } from "react-intl";
import {
  Grid,
  Column,
  Tile,
  Select,
  SelectItem,
  TextInput,
  Button,
  Checkbox,
  Tag,
  DismissibleTag,
  Search,
  Link,
  TimePicker,
} from "@carbon/react";
import {
  Add,
  Copy,
  TrashCan,
  ChevronDown,
  ChevronUp,
} from "@carbon/icons-react";
import { getFromOpenElisServer } from "../../../utils/Utils";
import {
  formatHoldingMinutes,
  formatIsoDateForBackend,
  formatPickerDateForIso,
  holdingDeadline,
  isClockTime,
  shortestHoldingMinutes,
} from "../../dateUtils";
import SearchableSelect from "../../../common/SearchableSelect";
import CustomDatePicker from "../../../common/CustomDatePicker";
import { ConfigurationContext } from "../../../layout/Layout";
import { withoutSample } from "../../qcSampleLinks";

/**
 * An empty sample row as the manifest adds it, optionally of a sample type
 * already (OGC-768 quick add).
 */
export const newSampleRow = (index, sampleTypeId = "") => ({
  index,
  sampleRejected: false,
  rejectionReason: "",
  sampleTypeId,
  sampleXML: null,
  panels: [],
  tests: [],
  referralItems: [],
  container: "",
  gpsLatitude: "",
  gpsLongitude: "",
  locationDetails: "",
  qcMetadata: null,
});

/**
 * The length of the longest label, kept between `floor` and `cap`. A manifest
 * column is that many characters wide, so its longest choice shows whole; a
 * label past the cap shows whole in the box's tooltip.
 */
export const manifestColumnChars = (labels, floor, cap) =>
  Math.min(
    cap,
    Math.max(floor, ...labels.map((label) => String(label ?? "").length)),
  );

/** A sampling site as the manifest lists it. */
const siteLabel = (site) => `${site.name} (${site.code})`;

const SampleTestSection = ({
  samples,
  setSamples,
  isReadOnly,
  workflowType,
  orderData,
  renderSampleNote,
  planTestIds,
  regulationDriven,
}) => {
  const intl = useIntl();
  const componentMounted = useRef(true);
  const { configurationProperties } = useContext(ConfigurationContext) || {};
  const dateLocale = configurationProperties?.DEFAULT_DATE_LOCALE || "en-US";

  const [samplingSites, setSamplingSites] = useState([]);
  useEffect(() => {
    if (workflowType !== "environmental") return;
    let current = true;
    getFromOpenElisServer("/rest/admin/vector/sampling-sites", (sites) => {
      if (current && Array.isArray(sites)) setSamplingSites(sites);
    });
    return () => {
      current = false;
    };
  }, [workflowType]);

  const [sampleTypes, setSampleTypes] = useState([]);
  const [testsPerSample, setTestsPerSample] = useState({});
  const [panelsPerSample, setPanelsPerSample] = useState({});
  const [testSearchTerms, setTestSearchTerms] = useState({});
  const [panelSearchTerms, setPanelSearchTerms] = useState({});
  const [lifecycleStagesPerSample, setLifecycleStagesPerSample] = useState({});
  const [trapTypesPerSample, setTrapTypesPerSample] = useState({});
  const [, setIsLoading] = useState(true);
  const [loadingPerSample, setLoadingPerSample] = useState({});
  const [loadFailedPerSample, setLoadFailedPerSample] = useState({});

  const cloneSamples = () =>
    samples.map((sample) => ({
      ...sample,
      panels: [...(sample.panels || [])],
      tests: [...(sample.tests || [])],
    }));

  // Shared container catalog used by environmental samples and culture bottles.
  const [containerTypes, setContainerTypes] = useState([]);

  // Per-row expanded state for test/panel picker (environmental manifest)
  const [expandedRows, setExpandedRows] = useState({});

  useEffect(() => {
    componentMounted.current = true;
    return () => {
      componentMounted.current = false;
    };
  }, []);

  useEffect(() => {
    let cancelled = false;
    setIsLoading(true);
    const sampleTypesUrl =
      workflowType === "vector"
        ? "/rest/vector-sample-types"
        : workflowType === "environmental"
          ? "/rest/environmental-sample-types"
          : "/rest/user-sample-types";
    getFromOpenElisServer(sampleTypesUrl, (response) => {
      if (!cancelled && response) {
        setSampleTypes(response);
        setIsLoading(false);
      }
    });
    return () => {
      cancelled = true;
    };
  }, [workflowType]);

  // Fetch the shared container catalog once.
  useEffect(() => {
    getFromOpenElisServer(
      "/rest/vector/dictionary/sample-containers",
      (data) => {
        if (componentMounted.current) setContainerTypes(data || []);
      },
    );
  }, []);

  const fetchedSampleTypesRef = useRef({});
  const testsRequestRef = useRef({});

  useEffect(() => {
    samples.forEach((sample, index) => {
      const sampleTypeId = sample?.sampleTypeId;
      if (
        sampleTypeId &&
        fetchedSampleTypesRef.current[index] !== sampleTypeId
      ) {
        fetchedSampleTypesRef.current[index] = sampleTypeId;
        fetchTestsForSampleType(index, sampleTypeId);
      }
    });
  }, [samples]);

  const fetchTestsForSampleType = (sampleIndex, sampleTypeId) => {
    // A search term left over from the previous sample type would filter the
    // freshly-fetched lists against text that no longer applies, hiding
    // everything for no visible reason. Clear both on every (re)fetch.
    setTestSearchTerms((prev) => ({ ...prev, [sampleIndex]: "" }));
    setPanelSearchTerms((prev) => ({ ...prev, [sampleIndex]: "" }));
    if (!sampleTypeId) {
      setTestsPerSample((prev) => ({ ...prev, [sampleIndex]: [] }));
      setPanelsPerSample((prev) => ({ ...prev, [sampleIndex]: [] }));
      setTrapTypesPerSample((prev) => ({ ...prev, [sampleIndex]: [] }));
      setLifecycleStagesPerSample((prev) => ({ ...prev, [sampleIndex]: [] }));
      return;
    }
    testsRequestRef.current[sampleIndex]?.abort();
    const request = new AbortController();
    testsRequestRef.current[sampleIndex] = request;
    const isCurrent = () =>
      componentMounted.current &&
      testsRequestRef.current[sampleIndex] === request;
    setTestsPerSample((prev) => ({ ...prev, [sampleIndex]: [] }));
    setPanelsPerSample((prev) => ({ ...prev, [sampleIndex]: [] }));
    setLoadFailedPerSample((prev) => ({ ...prev, [sampleIndex]: false }));
    setLoadingPerSample((prev) => ({ ...prev, [sampleIndex]: true }));
    getFromOpenElisServer(
      `/rest/sample-type-tests?sampleType=${sampleTypeId}`,
      (response) => {
        if (!isCurrent()) {
          return;
        }
        setPanelsPerSample((prev) => ({
          ...prev,
          [sampleIndex]: response?.panels || [],
        }));
        setTestsPerSample((prev) => ({
          ...prev,
          [sampleIndex]: response?.tests || [],
        }));
        setLoadFailedPerSample((prev) => ({
          ...prev,
          [sampleIndex]: !response,
        }));
        setLoadingPerSample((prev) => ({ ...prev, [sampleIndex]: false }));
      },
      request.signal,
    );
    if (workflowType === "vector") {
      getFromOpenElisServer(
        `/rest/admin/vector/trap-types?sampleTypeId=${sampleTypeId}`,
        (response) => {
          if (isCurrent()) {
            setTrapTypesPerSample((prev) => ({
              ...prev,
              [sampleIndex]: Array.isArray(response) ? response : [],
            }));
          }
        },
        request.signal,
      );
      getFromOpenElisServer(
        `/rest/vector/dictionary/lifecycle-stages?sampleTypeId=${sampleTypeId}`,
        (response) => {
          if (isCurrent()) {
            setLifecycleStagesPerSample((prev) => ({
              ...prev,
              [sampleIndex]: Array.isArray(response) ? response : [],
            }));
          }
        },
        request.signal,
      );
    }
  };

  const testsUnavailable = (sampleIndex, emptyMessage, reportsFailure) => {
    if (loadFailedPerSample[sampleIndex]) {
      return reportsFailure ? (
        <div className="no-items-message" role="alert">
          <FormattedMessage
            id="sample.testsLoadFailed"
            defaultMessage="The tests for this sample type could not be loaded."
          />
          <Button
            kind="ghost"
            size="sm"
            onClick={() =>
              fetchTestsForSampleType(
                sampleIndex,
                samples[sampleIndex]?.sampleTypeId,
              )
            }
          >
            <FormattedMessage id="common.retry" defaultMessage="Retry" />
          </Button>
        </div>
      ) : (
        <p className="no-items-message">
          <FormattedMessage
            id="sample.testsLoadFailed"
            defaultMessage="The tests for this sample type could not be loaded."
          />
        </p>
      );
    }
    return (
      <p className="no-items-message">
        {loadingPerSample[sampleIndex] ? (
          <FormattedMessage id="label.loading" defaultMessage="Loading..." />
        ) : (
          emptyMessage
        )}
      </p>
    );
  };

  // Get filtered tests for a sample
  const getFilteredTests = (sampleIndex) => {
    const tests = testsPerSample[sampleIndex] || [];
    const term = (testSearchTerms[sampleIndex] || "").toLowerCase();
    return term
      ? tests.filter((t) => t.name?.toLowerCase().includes(term))
      : tests;
  };

  const getFilteredPanels = (sampleIndex) => {
    const panels = panelsPerSample[sampleIndex] || [];
    const term = (panelSearchTerms[sampleIndex] || "").toLowerCase();
    return term
      ? panels.filter((p) => p.name?.toLowerCase().includes(term))
      : panels;
  };

  // Whether this sample type has ANY tests/panels, regardless of the search
  // term. The render guards must key off these rather than the filtered
  // length: gating on the filtered count unmounts the search input along with
  // the list, leaving no way to clear a term that matched nothing.
  const hasAnyTests = (sampleIndex) =>
    (testsPerSample[sampleIndex] || []).length > 0;

  const hasAnyPanels = (sampleIndex) =>
    (panelsPerSample[sampleIndex] || []).length > 0;

  // AP: holding time is already on the per-test payload but was never shown
  // at order time, so the limit only surfaced on Results — and there it is
  // measured from collection rather than from lab receipt.
  const renderHoldingLimit = (sample) => {
    const minutes = shortestHoldingMinutes(sample.tests);
    if (!minutes) {
      return null;
    }
    const deadline = holdingDeadline(sample, sample.tests);
    return (
      <p className="sample-holding-limit">
        <FormattedMessage
          id="sample.holdingLimit"
          defaultMessage="Holding time: {limit}"
          values={{ limit: formatHoldingMinutes(minutes, intl) }}
        />
        {deadline && (
          <>
            {" — "}
            <FormattedMessage
              id="sample.holdingLimit.testBy"
              defaultMessage="test by {deadline}"
              values={{ deadline: deadline.toLocaleString() }}
            />
          </>
        )}
      </p>
    );
  };

  const handleAddSample = () => {
    setSamples([...samples, newSampleRow(samples.length)]);
  };

  /**
   * OGC-768: the regulation-driven test plan starts each row with the plan tests
   * its sample type runs. A row that already has tests when the plan first sees
   * it (a reopened order, or tests picked before any standard) keeps its
   * selection; only tests a standard adds later are ticked. A test the plan
   * ticked is ticked once: taken off, it stays off. One dropped from the plan
   * comes off only the rows the plan ticked it on. An order that turns ad-hoc
   * keeps its tests as the user's own, so a later plan never takes them off.
   */
  const planAppliedRef = useRef({});
  const planKey = planTestIds ? planTestIds.map(String).join(",") : null;
  const sampleTypesKey = samples
    .map((sample) => sample?.sampleTypeId || "")
    .join(",");
  useEffect(() => {
    if (!regulationDriven) {
      planAppliedRef.current = {};
    }
  }, [regulationDriven]);
  useEffect(() => {
    if (!planTestIds || isReadOnly) {
      return;
    }
    const plan = new Set(planTestIds.map(String));
    let changed = false;
    const updated = samples.map((sample, index) => {
      if (!sample?.sampleTypeId || !testsPerSample[index]) {
        return sample;
      }
      const key = `${index}:${sample.sampleTypeId}`;
      let state = planAppliedRef.current[key];
      if (!state) {
        state = { added: new Set(), declined: new Set() };
        if ((sample.tests || []).length > 0) {
          plan.forEach((id) => state.declined.add(id));
        }
        planAppliedRef.current[key] = state;
      }
      let tests = sample.tests || [];
      const dropped = tests.filter(
        (test) =>
          state.added.has(String(test.id)) && !plan.has(String(test.id)),
      );
      if (dropped.length > 0) {
        tests = tests.filter((test) => !dropped.includes(test));
        dropped.forEach((test) => state.added.delete(String(test.id)));
        changed = true;
      }
      const toAdd = testsPerSample[index].filter(
        (test) =>
          plan.has(String(test.id)) &&
          !state.added.has(String(test.id)) &&
          !state.declined.has(String(test.id)) &&
          !tests.some((chosen) => String(chosen.id) === String(test.id)),
      );
      if (toAdd.length > 0) {
        toAdd.forEach((test) => state.added.add(String(test.id)));
        tests = [...tests, ...toAdd];
        changed = true;
      }
      return tests === (sample.tests || []) ? sample : { ...sample, tests };
    });
    if (changed) {
      applySamples(updated);
    }
  }, [planKey, testsPerSample, sampleTypesKey]);

  const hasSetTest = (sample, index) =>
    (sample.tests || []).some((selected) => {
      const catalog = (testsPerSample[index] || []).find(
        (test) => String(test.id) === String(selected.id || selected),
      );
      return (catalog || selected).collectedInSets === true;
    });

  const applySamples = (updated) => {
    const next = updated.map((sample, index) => {
      if (
        hasSetTest(sample, index) &&
        !hasSetTest(samples[index] || {}, index) &&
        !sample.cultureSetNumber
      ) {
        const previous = updated.slice(0, index).filter(hasSetTest).pop();
        return { ...sample, cultureSetNumber: previous?.cultureSetNumber || 1 };
      }
      return sample;
    });
    setSamples(next);
  };

  /**
   * Adds a copy of a sample (an environmental row, or a culture bottle) with
   * its own catalogue request. Copying the source's lists instead showed "No
   * tests available" for good when the source's request had failed or was
   * still loading (OGC-1449).
   */
  const handleDuplicateSample = (sourceIndex) => {
    const source = samples[sourceIndex];
    const newIndex = samples.length;
    const duplicate = {
      ...source,
      index: newIndex,
      sampleItemId: "",
      sampleTypeRequestId: "",
      clientKey: "",
      sampleXML: null,
      cultureSetNumber: hasSetTest(source, sourceIndex)
        ? samples.filter(hasSetTest).pop()?.cultureSetNumber || 1
        : "",
    };
    setSamples([...samples, duplicate]);
    fetchedSampleTypesRef.current[newIndex] = source.sampleTypeId;
    fetchTestsForSampleType(newIndex, source.sampleTypeId);
  };

  // Add QC sample linked to a specific parent sample.
  // Inherits the parent's collected fields at creation time; not auto-synced if
  // the parent changes later.
  const handleAddQcSample = (qcType, parentIndex) => {
    const parent = samples[parentIndex] || {};
    const newSample = {
      index: samples.length,
      sampleRejected: false,
      rejectionReason: "",
      sampleTypeId: parent.sampleTypeId || "",
      sampleTypeName: parent.sampleTypeName || "",
      sampleXML: null,
      panels: [...(parent.panels || [])],
      tests: [...(parent.tests || [])],
      referralItems: [],
      container: parent.container || "",
      gpsLatitude: parent.gpsLatitude || "",
      gpsLongitude: parent.gpsLongitude || "",
      locationDetails: parent.locationDetails || "",
      collectionLocationId: parent.collectionLocationId || "",
      collectionDate: parent.collectionDate || "",
      collectionTime: parent.collectionTime || "",
      qcMetadata: {
        qcType,
        parentSampleIndex: parentIndex,
        expectedValue: null,
      },
    };
    setSamples([...samples, newSample]);
  };

  const updateQcExpected = (qcIndex, value) => {
    const updated = [...samples];
    updated[qcIndex] = {
      ...updated[qcIndex],
      qcMetadata: {
        ...updated[qcIndex].qcMetadata,
        expectedValue: value,
      },
    };
    setSamples(updated);
  };

  const qcTagType = (qcType) => {
    if (qcType === "BLANK") return "blue";
    if (qcType === "DUPLICATE") return "teal";
    return "purple";
  };

  /**
   * A sample already saved on the order is kept by the server when a save
   * leaves it out, so removing it here would only hide it until the next load.
   */
  const isSavedSample = (sample) => Boolean(sample?.sampleItemId);

  const removeSampleLabel = (sample) =>
    isSavedSample(sample)
      ? intl.formatMessage({
          id: "sample.remove.savedSample",
          defaultMessage:
            "This sample is saved on the order and cannot be removed here",
        })
      : intl.formatMessage({
          id: "sample.remove.action",
          defaultMessage: "Remove Sample",
        });

  /**
   * A disabled control gets no hover, so its Carbon tooltip never shows; the
   * browser's own title tooltip still tells the user why Remove is off.
   */
  const savedSampleTitle = (sample) =>
    isSavedSample(sample) ? removeSampleLabel(sample) : undefined;

  const handleRemoveSample = (index) => {
    // Keep each surviving row's plan history when its array index shifts.
    const remaining = {};
    Object.entries(planAppliedRef.current).forEach(([key, state]) => {
      const [row, type] = key.split(":");
      const rowIndex = Number(row);
      if (rowIndex !== index) {
        remaining[`${rowIndex > index ? rowIndex - 1 : rowIndex}:${type}`] =
          state;
      }
    });
    planAppliedRef.current = remaining;
    setSamples(withoutSample(samples, index));
  };

  const handleSampleTypeChange = (sampleIndex, sampleTypeId) => {
    const updated = cloneSamples();
    const currentSampleType = updated[sampleIndex]?.sampleTypeId;
    if (currentSampleType !== sampleTypeId) {
      delete planAppliedRef.current[`${sampleIndex}:${currentSampleType}`];
    }
    const shouldClearSelections =
      currentSampleType && currentSampleType !== sampleTypeId;
    const selectedType = sampleTypes.find(
      (type) => String(type.id) === String(sampleTypeId),
    );
    updated[sampleIndex] = {
      ...updated[sampleIndex],
      sampleTypeId,
      sampleTypeName: selectedType?.value || "",
      ...(shouldClearSelections ? { panels: [], tests: [] } : {}),
    };
    setSamples(updated);
    if (sampleTypeId !== fetchedSampleTypesRef.current[sampleIndex]) {
      fetchedSampleTypesRef.current[sampleIndex] = sampleTypeId;
      fetchTestsForSampleType(sampleIndex, sampleTypeId);
    }
  };

  const handleEnvFieldChange = (sampleIndex, field, value) => {
    if ((samples[sampleIndex]?.[field] ?? "") === value) return;
    const updated = cloneSamples();
    updated[sampleIndex] = { ...updated[sampleIndex], [field]: value };
    setSamples(updated);
  };

  const handlePanelToggle = (sampleIndex, panel, isSelected) => {
    const updated = cloneSamples();
    const currentPanels = updated[sampleIndex].panels || [];
    const currentTests = updated[sampleIndex].tests || [];
    const availableTests = testsPerSample[sampleIndex] || [];
    const panelTestIds = panel.testIds
      ? panel.testIds.split(",").map((id) => id.trim())
      : [];
    if (isSelected) {
      updated[sampleIndex].panels = [
        ...currentPanels,
        { id: panel.id, name: panel.name, testIds: panel.testIds },
      ];
      const testsToAdd = panelTestIds
        .filter(
          (testId) =>
            availableTests.some((t) => t.id === testId) &&
            !currentTests.some((t) => t.id === testId),
        )
        .map((testId) => {
          const test = availableTests.find((t) => t.id === testId);
          return test || { id: testId, name: testId };
        });
      updated[sampleIndex].tests = [...currentTests, ...testsToAdd];
    } else {
      updated[sampleIndex].panels = currentPanels.filter(
        (p) => p.id !== panel.id,
      );
      const otherPanelTestIds = new Set();
      updated[sampleIndex].panels.forEach((p) => {
        if (p.testIds)
          p.testIds
            .split(",")
            .forEach((id) => otherPanelTestIds.add(id.trim()));
      });
      updated[sampleIndex].tests = currentTests.filter(
        (t) => !panelTestIds.includes(t.id) || otherPanelTestIds.has(t.id),
      );
    }
    applySamples(updated);
  };

  const handleTestToggle = (sampleIndex, test, isSelected) => {
    const updated = cloneSamples();
    const currentTests = updated[sampleIndex].tests || [];
    updated[sampleIndex].tests = isSelected
      ? [...currentTests, test]
      : currentTests.filter((t) => t.id !== test.id);
    applySamples(updated);
  };

  const handleRemovePanel = (sampleIndex, panelId) => {
    const updated = cloneSamples();
    const currentPanels = updated[sampleIndex].panels || [];
    const currentTests = updated[sampleIndex].tests || [];
    const panelToRemove = currentPanels.find((p) => p.id === panelId);
    const panelTestIds = panelToRemove?.testIds
      ? panelToRemove.testIds.split(",").map((id) => id.trim())
      : [];
    updated[sampleIndex].panels = currentPanels.filter((p) => p.id !== panelId);
    const remainingPanelTestIds = new Set();
    updated[sampleIndex].panels.forEach((p) => {
      if (p.testIds)
        p.testIds
          .split(",")
          .forEach((id) => remainingPanelTestIds.add(id.trim()));
    });
    updated[sampleIndex].tests = currentTests.filter(
      (t) => !panelTestIds.includes(t.id) || remainingPanelTestIds.has(t.id),
    );
    applySamples(updated);
  };

  const handleRemoveTest = (sampleIndex, testId) => {
    const updated = cloneSamples();
    updated[sampleIndex].tests = updated[sampleIndex].tests.filter(
      (t) => t.id !== testId,
    );
    applySamples(updated);
  };

  const handleVectorFieldChange = (sampleIndex, field, value) => {
    const updated = [...samples];
    updated[sampleIndex] = {
      ...updated[sampleIndex],
      vectorFields: { ...updated[sampleIndex].vectorFields, [field]: value },
    };
    setSamples(updated);
  };

  const isPanelSelected = (sampleIndex, panelId) =>
    samples[sampleIndex]?.panels?.some((p) => p.id === panelId) || false;

  const isTestSelected = (sampleIndex, testId) =>
    samples[sampleIndex]?.tests?.some((t) => t.id === testId) || false;

  const toggleRowExpanded = (sampleIndex) => {
    setExpandedRows((prev) => ({ ...prev, [sampleIndex]: !prev[sampleIndex] }));
  };

  const getSelectionCount = (sampleIndex) => {
    const panelCount = samples[sampleIndex]?.panels?.length || 0;
    const testCount = samples[sampleIndex]?.tests?.length || 0;
    return panelCount + testCount;
  };

  // Carbon labels a tag's close button from title, and falls back to
  // dismissTooltipLabel only once the tag's own text has been ellipsised, so
  // both have to be given or the button reads Carbon's English "Dismiss".
  const removeLabel = (name) =>
    intl.formatMessage(
      { id: "common.removeSelection", defaultMessage: "Remove {name}" },
      { name },
    );

  // Shared test/panel picker — rendered below a row when expanded
  const renderTestPanelPicker = (sampleIndex) => {
    const sample = samples[sampleIndex];
    if (!sample?.sampleTypeId) return null;
    return (
      <div className="env-manifest-test-picker">
        <div className="env-manifest-test-picker-columns">
          {/* Panels */}
          <div className="env-manifest-picker-col">
            <h6>
              <FormattedMessage
                id="sample.orderPanels"
                defaultMessage="Order Panels"
              />
            </h6>
            <div className="selected-tags">
              {sample.panels?.map((panel) => (
                <DismissibleTag
                  key={panel.id}
                  type="blue"
                  text={panel.name}
                  onClose={() => handleRemovePanel(sampleIndex, panel.id)}
                  disabled={isReadOnly}
                  title={removeLabel(panel.name)}
                  dismissTooltipLabel={removeLabel(panel.name)}
                />
              ))}
            </div>
            {hasAnyPanels(sampleIndex) ? (
              <>
                <Search
                  id={`panelSearch-${sampleIndex}`}
                  labelText=""
                  placeholder={intl.formatMessage({
                    id: "panel.search.placeholder",
                    defaultMessage: "Search panels...",
                  })}
                  value={panelSearchTerms[sampleIndex] || ""}
                  onChange={(e) =>
                    setPanelSearchTerms((prev) => ({
                      ...prev,
                      [sampleIndex]: e.target.value,
                    }))
                  }
                  disabled={isReadOnly}
                  size="sm"
                />
                <div className="checkbox-list">
                  {getFilteredPanels(sampleIndex).length > 0 ? (
                    getFilteredPanels(sampleIndex).map((panel) => (
                      <Checkbox
                        key={panel.id}
                        id={`panel-${sampleIndex}-${panel.id}`}
                        labelText={panel.name}
                        checked={isPanelSelected(sampleIndex, panel.id)}
                        onChange={(_, { checked }) =>
                          handlePanelToggle(sampleIndex, panel, checked)
                        }
                        disabled={isReadOnly}
                      />
                    ))
                  ) : (
                    <p className="no-items-message">
                      <FormattedMessage
                        id="sample.noPanelsMatchSearch"
                        defaultMessage="No panels match your search"
                      />
                    </p>
                  )}
                </div>
              </>
            ) : (
              testsUnavailable(
                sampleIndex,
                <FormattedMessage
                  id="sample.noPanels"
                  defaultMessage="No panels available for this sample type"
                />,
                false,
              )
            )}
          </div>

          {/* Tests */}
          <div className="env-manifest-picker-col">
            <h6>
              <FormattedMessage
                id="sample.orderTests"
                defaultMessage="Order Tests"
              />
              <RequiredMarker />
            </h6>
            <div className="selected-tags">
              {sample.tests?.map((test) => (
                <DismissibleTag
                  key={test.id}
                  type="teal"
                  text={test.name}
                  onClose={() => handleRemoveTest(sampleIndex, test.id)}
                  disabled={isReadOnly}
                  title={removeLabel(test.name)}
                  dismissTooltipLabel={removeLabel(test.name)}
                />
              ))}
            </div>
            {renderHoldingLimit(sample)}
            {hasAnyTests(sampleIndex) ? (
              <>
                <Search
                  id={`testSearch-${sampleIndex}`}
                  labelText=""
                  placeholder={intl.formatMessage({
                    id: "test.search.placeholder",
                    defaultMessage: "Search tests...",
                  })}
                  value={testSearchTerms[sampleIndex] || ""}
                  onChange={(e) =>
                    setTestSearchTerms((prev) => ({
                      ...prev,
                      [sampleIndex]: e.target.value,
                    }))
                  }
                  disabled={isReadOnly}
                  size="sm"
                />
                <div className="checkbox-list checkbox-list-scrollable">
                  {getFilteredTests(sampleIndex).length > 0 ? (
                    getFilteredTests(sampleIndex).map((test) => (
                      <Checkbox
                        key={test.id}
                        id={`test-${sampleIndex}-${test.id}`}
                        labelText={test.name}
                        checked={isTestSelected(sampleIndex, test.id)}
                        onChange={(_, { checked }) =>
                          handleTestToggle(sampleIndex, test, checked)
                        }
                        disabled={isReadOnly}
                      />
                    ))
                  ) : (
                    <p className="no-items-message">
                      <FormattedMessage
                        id="sample.noTestsMatchSearch"
                        defaultMessage="No tests match your search"
                      />
                    </p>
                  )}
                </div>
                <span className="test-count-info">
                  <FormattedMessage
                    id="sample.testsCount"
                    defaultMessage="{count} tests available"
                    values={{ count: getFilteredTests(sampleIndex).length }}
                  />
                </span>
              </>
            ) : (
              testsUnavailable(
                sampleIndex,
                <FormattedMessage
                  id="sample.noTests"
                  defaultMessage="No tests available for this sample type"
                />,
                true,
              )
            )}
          </div>
        </div>

        {(workflowType === "environmental" || workflowType === "vector") &&
          (() => {
            const childQcTypes = samples
              .filter(
                (s) =>
                  s.qcMetadata?.qcType &&
                  s.qcMetadata?.parentSampleIndex === sampleIndex,
              )
              .map((s) => s.qcMetadata.qcType);
            const hasTests = sample.tests && sample.tests.length > 0;
            const hasBlank = childQcTypes.includes("BLANK");
            const hasDuplicate = childQcTypes.includes("DUPLICATE");
            const hasControl = childQcTypes.includes("CONTROL");

            // Threshold-existence comes from the sample-type-tests catalog
            // response. We can only enable QC if every selected test has a
            // configured threshold row (otherwise QC pass/fail can't be
            // evaluated).
            const availableTests = testsPerSample[sampleIndex] || [];
            const testsMissingThreshold = (sample.tests || []).filter((t) => {
              const def = availableTests.find((at) => at.id === t.id);
              return !def?.hasQcThreshold;
            });
            const allHaveThresholds =
              hasTests && testsMissingThreshold.length === 0;
            // QC engine (OGC-554) is numeric-only for the MVP; coded results
            // (M/C/D) have no arithmetic threshold to evaluate against.
            const hasAnyNumericTest = (sample.tests || []).some((t) => {
              const def = availableTests.find((at) => at.id === t.id);
              return def?.resultType === "N";
            });
            const qcDisabledBase =
              isReadOnly ||
              !hasTests ||
              !allHaveThresholds ||
              !hasAnyNumericTest;

            return (
              <div className="env-manifest-qc-buttons">
                <span className="env-manifest-qc-label">
                  <FormattedMessage
                    id="qc.samples.label"
                    defaultMessage="QC samples:"
                  />
                </span>
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() => handleAddQcSample("BLANK", sampleIndex)}
                  disabled={qcDisabledBase || hasBlank}
                >
                  <FormattedMessage
                    id="qc.add.blank"
                    defaultMessage="+ Blank QC"
                  />
                </Button>
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() => handleAddQcSample("DUPLICATE", sampleIndex)}
                  disabled={qcDisabledBase || hasDuplicate}
                >
                  <FormattedMessage
                    id="qc.add.duplicate"
                    defaultMessage="+ Duplicate QC"
                  />
                </Button>
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() => handleAddQcSample("CONTROL", sampleIndex)}
                  disabled={qcDisabledBase || hasControl}
                >
                  <FormattedMessage
                    id="qc.add.control"
                    defaultMessage="+ Control QC"
                  />
                </Button>
                {hasTests && testsMissingThreshold.length > 0 && (
                  <p className="env-manifest-qc-helper">
                    <FormattedMessage
                      id="qc.samples.thresholdsMissing"
                      defaultMessage="Configure QC thresholds for {tests} in Administration → Test Configuration before adding QC samples."
                      values={{
                        tests: testsMissingThreshold
                          .map((t) => t.name)
                          .join(", "),
                      }}
                    />
                  </p>
                )}
                {hasTests && !hasAnyNumericTest && (
                  <p className="env-manifest-qc-helper">
                    <FormattedMessage
                      id="qc.samples.numericOnly"
                      defaultMessage="QC is currently supported only for tests with numeric results. The selected tests are coded — pick a numeric test to attach QC."
                    />
                  </p>
                )}
              </div>
            );
          })()}
      </div>
    );
  };

  // Environmental manifest table layout
  if (workflowType === "environmental") {
    const orderSiteLabel = intl.formatMessage(
      { id: "env.sample.useOrderSite" },
      {
        site:
          orderData?.sampleOrderItems?.environmentalFields?.samplingSiteName ||
          "",
      },
    );
    const siteTitle = (locationId) => {
      if (!locationId) {
        return orderSiteLabel;
      }
      const chosen = samplingSites.find(
        (site) => String(site.id) === String(locationId),
      );
      return chosen ? siteLabel(chosen) : undefined;
    };
    const manifestWidths = {
      "--env-sample-type-chars": manifestColumnChars(
        sampleTypes.map((type) => type.value),
        16,
        40,
      ),
      "--env-container-chars": manifestColumnChars(
        containerTypes.map((container) => container.dictEntry),
        12,
        40,
      ),
      "--env-site-chars": manifestColumnChars(
        [orderSiteLabel, ...samplingSites.map(siteLabel)],
        20,
        56,
      ),
    };
    return (
      <Tile className="order-section sample-test-section">
        <div className="env-manifest-header">
          <h4 className="section-title">
            <FormattedMessage
              id="env.sample.manifest.title"
              defaultMessage="B. Per-Sample Manifest"
            />
          </h4>
          <span className="env-manifest-subtitle">
            <FormattedMessage
              id="env.sample.manifest.subtitle"
              defaultMessage="one row = one physical sample"
            />
          </span>
        </div>

        <div className="env-manifest-table-wrap">
          <table className="env-manifest-table" style={manifestWidths}>
            <thead>
              <tr>
                <th>#</th>
                <th>
                  <FormattedMessage
                    id="sample.type"
                    defaultMessage="Sample Type"
                  />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.container"
                    defaultMessage="Container"
                  />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.gpsLat"
                    defaultMessage="GPS Lat"
                  />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.gpsLng"
                    defaultMessage="GPS Lng"
                  />
                </th>
                <th>
                  <FormattedMessage id="env.sample.samplingSite" />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.locationDetails"
                    defaultMessage="Location Details"
                  />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.collected"
                    defaultMessage="Collected"
                  />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.receivedAtLab"
                    defaultMessage="Received at Lab"
                  />
                </th>
                <th>
                  <FormattedMessage
                    id="env.sample.testsAndPanels"
                    defaultMessage="Tests & Panels"
                  />
                </th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {samples.map((sample, sampleIndex) => {
                // Skip QC summaries and rejected/resampled specimens (the latter are
                // read-only in the QA intake-acceptance table, not re-entered here).
                if (sample.qcMetadata?.qcType || sample.sampleRejected)
                  return null;
                const selectionCount = getSelectionCount(sampleIndex);
                const isExpanded = expandedRows[sampleIndex] || false;
                const childQcRows = samples
                  .map((s, i) => ({ s, i }))
                  .filter(
                    ({ s }) =>
                      s.qcMetadata?.qcType &&
                      s.qcMetadata?.parentSampleIndex === sampleIndex,
                  );
                return (
                  <React.Fragment key={sampleIndex}>
                    <tr className="env-manifest-row">
                      <td className="env-manifest-cell env-manifest-cell--num">
                        {sampleIndex + 1}
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--sample-type">
                        <SearchableSelect
                          id={`sampleType-${sampleIndex}`}
                          hideLabel
                          autoAlign
                          labelText={intl.formatMessage({
                            id: "sample.type",
                            defaultMessage: "Sample Type",
                          })}
                          options={sampleTypes}
                          value={sample.sampleTypeId || ""}
                          onChange={(id) =>
                            handleSampleTypeChange(sampleIndex, id)
                          }
                          disabled={isReadOnly}
                        />
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--container">
                        <Select
                          id={`container-${sampleIndex}`}
                          labelText=""
                          hideLabel
                          title={sample.container || undefined}
                          value={sample.container || ""}
                          onChange={(e) =>
                            handleEnvFieldChange(
                              sampleIndex,
                              "container",
                              e.target.value,
                            )
                          }
                          disabled={isReadOnly}
                        >
                          <SelectItem value="" text="" />
                          {containerTypes.map((c) => (
                            <SelectItem
                              key={c.id}
                              value={c.dictEntry}
                              text={c.dictEntry}
                            />
                          ))}
                        </Select>
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--gps">
                        <TextInput
                          id={`gpsLat-${sampleIndex}`}
                          labelText=""
                          hideLabel
                          placeholder={intl.formatMessage({
                            id: "env.sample.gpsLat.placeholder",
                            defaultMessage: "e.g. -6.2088",
                          })}
                          value={sample.gpsLatitude || ""}
                          onChange={(e) =>
                            handleEnvFieldChange(
                              sampleIndex,
                              "gpsLatitude",
                              e.target.value,
                            )
                          }
                          disabled={isReadOnly}
                        />
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--gps">
                        <TextInput
                          id={`gpsLng-${sampleIndex}`}
                          labelText=""
                          hideLabel
                          placeholder={intl.formatMessage({
                            id: "env.sample.gpsLng.placeholder",
                            defaultMessage: "e.g. 106.8456",
                          })}
                          value={sample.gpsLongitude || ""}
                          onChange={(e) =>
                            handleEnvFieldChange(
                              sampleIndex,
                              "gpsLongitude",
                              e.target.value,
                            )
                          }
                          disabled={isReadOnly}
                        />
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--site">
                        <Select
                          id={`sample-site-${sampleIndex}`}
                          labelText={intl.formatMessage({
                            id: "env.sample.samplingSite",
                          })}
                          hideLabel
                          title={siteTitle(sample.collectionLocationId)}
                          value={sample.collectionLocationId || ""}
                          onChange={(event) =>
                            handleEnvFieldChange(
                              sampleIndex,
                              "collectionLocationId",
                              event.target.value,
                            )
                          }
                          disabled={isReadOnly}
                        >
                          <SelectItem value="" text={orderSiteLabel} />
                          {samplingSites
                            .filter(
                              (site) =>
                                site.active !== false ||
                                String(site.id) === sample.collectionLocationId,
                            )
                            .map((site) => (
                              <SelectItem
                                key={site.id}
                                value={String(site.id)}
                                text={siteLabel(site)}
                              />
                            ))}
                        </Select>
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--location">
                        <TextInput
                          id={`locationDetails-${sampleIndex}`}
                          labelText=""
                          hideLabel
                          placeholder={intl.formatMessage({
                            id: "env.sample.locationDetails.placeholder",
                            defaultMessage: "e.g., Inlet, Bank...",
                          })}
                          value={sample.locationDetails || ""}
                          onChange={(e) =>
                            handleEnvFieldChange(
                              sampleIndex,
                              "locationDetails",
                              e.target.value,
                            )
                          }
                          disabled={isReadOnly}
                        />
                      </td>
                      <td className="env-manifest-cell">
                        <div className="env-manifest-when">
                          <CustomDatePicker
                            id={`collected-${sampleIndex}`}
                            labelText={intl.formatMessage({
                              id: "collect.sample.collectionDate",
                              defaultMessage: "Collection Date",
                            })}
                            hideLabel
                            value={formatIsoDateForBackend(
                              sample.collectionDate || "",
                              dateLocale,
                            )}
                            updateStateValue
                            disallowFutureDate
                            onChange={(value) =>
                              handleEnvFieldChange(
                                sampleIndex,
                                "collectionDate",
                                formatPickerDateForIso(value, dateLocale),
                              )
                            }
                            disabled={isReadOnly}
                          />
                          <TimePicker
                            id={`collectedTime-${sampleIndex}`}
                            labelText={intl.formatMessage({
                              id: "collect.sample.collectionTime",
                              defaultMessage: "Collection Time",
                            })}
                            hideLabel
                            value={sample.collectionTime || ""}
                            invalid={!isClockTime(sample.collectionTime)}
                            invalidText={intl.formatMessage({
                              id: "sample.time.invalid",
                            })}
                            onChange={(e) =>
                              handleEnvFieldChange(
                                sampleIndex,
                                "collectionTime",
                                e.target.value,
                              )
                            }
                            disabled={isReadOnly}
                          />
                        </div>
                        <Checkbox
                          id={`labPerformedSampling-${sampleIndex}`}
                          labelText={intl.formatMessage({
                            id: "collect.sample.labPerformedSampling",
                            defaultMessage: "Lab performed sampling",
                          })}
                          checked={!!sample.labPerformedSampling}
                          onChange={(_, { checked }) =>
                            handleEnvFieldChange(
                              sampleIndex,
                              "labPerformedSampling",
                              checked,
                            )
                          }
                          disabled={isReadOnly}
                        />
                      </td>
                      {/* Receipt at the lab was stamped silently at save time,
                          which recorded the order-entry moment rather than
                          when the specimen actually arrived. Capturing it
                          here makes it correctable and back-datable. */}
                      <td className="env-manifest-cell">
                        <div className="env-manifest-when">
                          <CustomDatePicker
                            id={`receivedAtLab-${sampleIndex}`}
                            labelText={intl.formatMessage({
                              id: "collect.sample.receivedDate",
                              defaultMessage: "Received Date",
                            })}
                            hideLabel
                            value={formatIsoDateForBackend(
                              sample.receivedDate || "",
                              dateLocale,
                            )}
                            updateStateValue
                            disallowFutureDate
                            onChange={(value) =>
                              handleEnvFieldChange(
                                sampleIndex,
                                "receivedDate",
                                formatPickerDateForIso(value, dateLocale),
                              )
                            }
                            disabled={isReadOnly}
                          />
                          <TimePicker
                            id={`receivedAtLabTime-${sampleIndex}`}
                            labelText={intl.formatMessage({
                              id: "collect.sample.receivedTime",
                              defaultMessage: "Received Time",
                            })}
                            hideLabel
                            value={sample.receivedTime || ""}
                            invalid={!isClockTime(sample.receivedTime)}
                            invalidText={intl.formatMessage({
                              id: "sample.time.invalid",
                            })}
                            onChange={(e) =>
                              handleEnvFieldChange(
                                sampleIndex,
                                "receivedTime",
                                e.target.value,
                              )
                            }
                            disabled={isReadOnly}
                          />
                        </div>
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--toggle">
                        <Button
                          kind={
                            sample.sampleTypeId && selectionCount === 0
                              ? "danger--ghost"
                              : "ghost"
                          }
                          size="sm"
                          renderIcon={isExpanded ? ChevronUp : ChevronDown}
                          onClick={() => toggleRowExpanded(sampleIndex)}
                          className="env-manifest-toggle-btn"
                          disabled={!sample.sampleTypeId || isReadOnly}
                        >
                          <FormattedMessage
                            id="env.sample.testsAndPanels"
                            defaultMessage="Tests & Panels"
                          />
                          {selectionCount > 0
                            ? ` (${selectionCount})`
                            : sample.sampleTypeId
                              ? ` — ${intl.formatMessage({ id: "env.sample.tests.required", defaultMessage: "required" })}`
                              : ""}
                        </Button>
                      </td>
                      <td className="env-manifest-cell env-manifest-cell--actions">
                        <Button
                          kind="ghost"
                          size="sm"
                          hasIconOnly
                          iconDescription={intl.formatMessage({
                            id: "env.sample.duplicate",
                            defaultMessage: "Duplicate sample",
                          })}
                          renderIcon={Copy}
                          onClick={() => handleDuplicateSample(sampleIndex)}
                          disabled={isReadOnly}
                        />
                        <Button
                          kind="ghost"
                          size="sm"
                          hasIconOnly
                          iconDescription={removeSampleLabel(sample)}
                          renderIcon={TrashCan}
                          onClick={() => handleRemoveSample(sampleIndex)}
                          disabled={isReadOnly || isSavedSample(sample)}
                          title={savedSampleTitle(sample)}
                        />
                      </td>
                    </tr>
                    {isExpanded && sample.sampleTypeId && (
                      <tr className="env-manifest-row--expanded">
                        <td colSpan={12}>
                          {renderTestPanelPicker(sampleIndex)}
                        </td>
                      </tr>
                    )}
                    {childQcRows.map(
                      ({ s: qcSample, i: qcIndex }, childIdx) => (
                        <tr
                          key={`qc-${qcIndex}`}
                          className={`env-manifest-row env-manifest-row--qc env-manifest-row--qc-${qcSample.qcMetadata.qcType.toLowerCase()}`}
                        >
                          <td className="env-manifest-cell env-manifest-cell--num env-manifest-cell--qc-num">
                            {sampleIndex + 1}.
                            {String.fromCharCode(97 + childIdx)}
                          </td>
                          <td className="env-manifest-cell" colSpan={2}>
                            <div className="env-manifest-qc-row-label">
                              <Tag type={qcTagType(qcSample.qcMetadata.qcType)}>
                                <FormattedMessage
                                  id={`qc.type.${qcSample.qcMetadata.qcType.toLowerCase()}`}
                                  defaultMessage={`QC: ${qcSample.qcMetadata.qcType}`}
                                />
                              </Tag>
                              <span className="env-manifest-qc-tests">
                                {qcSample.tests?.map((t) => t.name).join(", ")}
                              </span>
                            </div>
                          </td>
                          <td
                            className="env-manifest-cell env-manifest-cell--inherited"
                            colSpan={6}
                          >
                            <em>
                              <FormattedMessage
                                id="qc.collect.inheritsFromParent"
                                defaultMessage="Collection details inherited from parent sample"
                              />
                            </em>
                          </td>
                          <td className="env-manifest-cell">
                            {qcSample.qcMetadata.qcType === "CONTROL" && (
                              <TextInput
                                id={`qc-expected-${qcIndex}`}
                                labelText=""
                                hideLabel
                                size="sm"
                                placeholder={intl.formatMessage({
                                  id: "qc.expectedValue.placeholder",
                                  defaultMessage: "e.g. 50.0",
                                })}
                                value={qcSample.qcMetadata.expectedValue || ""}
                                onChange={(e) =>
                                  updateQcExpected(qcIndex, e.target.value)
                                }
                                disabled={isReadOnly}
                              />
                            )}
                          </td>
                          <td className="env-manifest-cell env-manifest-cell--actions">
                            <Button
                              kind="ghost"
                              size="sm"
                              hasIconOnly
                              iconDescription={removeSampleLabel(qcSample)}
                              renderIcon={TrashCan}
                              onClick={() => handleRemoveSample(qcIndex)}
                              disabled={isReadOnly || isSavedSample(qcSample)}
                              title={savedSampleTitle(qcSample)}
                            />
                          </td>
                        </tr>
                      ),
                    )}
                  </React.Fragment>
                );
              })}
            </tbody>
          </table>
        </div>

        <div className="env-manifest-footer">
          <Button
            kind="ghost"
            size="sm"
            onClick={handleAddSample}
            disabled={isReadOnly}
          >
            <FormattedMessage
              id="env.sample.addRow"
              defaultMessage="+ Add sample row"
            />
          </Button>
          <span className="env-manifest-count">
            <FormattedMessage
              id="env.sample.total"
              defaultMessage="Total: {count} {count, plural, one {sample} other {samples}} in this batch"
              values={{ count: samples.length }}
            />
          </span>
        </div>
      </Tile>
    );
  }

  // Vector workflow, post-fan-out: group by pool instead of showing individual organisms.
  const isPostFanOut =
    workflowType === "vector" && samples.some((s) => s.vectorPoolId);
  if (isPostFanOut) {
    const poolMap = new Map();
    samples.forEach((s) => {
      const key = s.vectorPoolId || s.sampleTypeId || "unknown";
      if (!poolMap.has(key)) {
        poolMap.set(key, {
          name: s.sampleTypeName || s.name || "—",
          members: [],
          panels: s.panels || [],
          tests: s.tests || [],
        });
      }
      const g = poolMap.get(key);
      g.members.push(s);
      // Panels and tests live on the pool, not per-member — merge once.
      if (s.panels && s.panels.length > 0 && g.panels.length === 0) {
        g.panels = s.panels;
      }
      if (s.tests && s.tests.length > 0 && g.tests.length === 0) {
        g.tests = s.tests;
      }
    });
    return (
      <Tile className="order-section sample-test-section">
        <h4 className="section-title">
          <FormattedMessage id="label.button.sample" defaultMessage="Sample" />
        </h4>
        {Array.from(poolMap.entries()).map(([poolId, pool], idx) => {
          const panelTestIds = new Set(
            (pool.panels || []).flatMap((p) =>
              p.testIds ? p.testIds.split(",").map((id) => id.trim()) : [],
            ),
          );
          const standaloneTests = (pool.tests || []).filter(
            (t) => !panelTestIds.has(String(t.id)),
          );
          return (
            <div key={poolId || idx} className="sample-card">
              <div className="sample-card-header">
                <h5>
                  <FormattedMessage
                    id="vector.pool.summary"
                    defaultMessage="Pool of {count} {animal}"
                    values={{ count: pool.members.length, animal: pool.name }}
                  />
                </h5>
              </div>
              <div style={{ padding: "0.5rem 0" }}>
                {pool.panels.map((p) => {
                  const memberIdSet = new Set(
                    p.testIds
                      ? p.testIds
                          .split(",")
                          .map((id) => id.trim())
                          .filter(Boolean)
                      : [],
                  );
                  const memberTests = (pool.tests || []).filter((t) =>
                    memberIdSet.has(String(t.id)),
                  );
                  return (
                    <div key={p.id} style={{ marginBottom: "0.25rem" }}>
                      <Tag type="blue" size="sm" style={{ marginRight: 4 }}>
                        {p.name}
                      </Tag>
                      {memberTests.map((t) => (
                        <Tag
                          key={t.id}
                          type="gray"
                          size="sm"
                          style={{ marginRight: 4, opacity: 0.8 }}
                        >
                          {t.name}
                        </Tag>
                      ))}
                    </div>
                  );
                })}
                {standaloneTests.map((t) => (
                  <Tag
                    key={t.id}
                    type="gray"
                    size="sm"
                    style={{ marginRight: 4 }}
                  >
                    {t.name}
                  </Tag>
                ))}
                {pool.panels.length === 0 && standaloneTests.length === 0 && (
                  <span
                    style={{
                      color: "var(--cds-text-placeholder, #8d8d8d)",
                      fontSize: "0.8125rem",
                    }}
                  >
                    <FormattedMessage
                      id="vector.pool.noTests"
                      defaultMessage="No tests recorded"
                    />
                  </span>
                )}
              </div>
            </div>
          );
        })}
      </Tile>
    );
  }

  // Non-environmental: original card layout (vector + clinical unchanged)
  return (
    <Tile
      className="order-section sample-test-section"
      data-testid="order-sample-test-section"
    >
      <h4 className="section-title">
        <FormattedMessage id="label.button.sample" defaultMessage="Sample" />
      </h4>
      {/* Only the clinical lane has a Collect step to defer this to; telling an
          environmental or vector user they can specify it "later during
          collection" points at a step their workflow does not have. */}
      {workflowType === "clinical" && (
        <p className="helper-text">
          <FormattedMessage
            id="sample.optional.info"
            defaultMessage="Tests can wait: Save and exit keeps the order without them. Save and next needs at least one test on every sample."
          />
        </p>
      )}

      {/* Sample Cards — only render regular (non-QC), non-rejected samples at top
          level. Rejected/resampled specimens are read-only in the QA intake-
          acceptance table, not re-entered here. */}
      {samples.map((sample, sampleIndex) =>
        sample.qcMetadata?.qcType || sample.sampleRejected ? null : (
          <div key={sampleIndex} className="sample-card">
            <div className="sample-card-header">
              <h5>
                {workflowType === "vector" ? (
                  <>
                    <FormattedMessage
                      id="vector.animalOrganism"
                      defaultMessage="Animal/Organism"
                    />{" "}
                    {sampleIndex + 1}
                  </>
                ) : (
                  <>
                    <FormattedMessage
                      id="label.button.sample"
                      defaultMessage="Sample"
                    />{" "}
                    {sampleIndex + 1}
                  </>
                )}
              </h5>
              {hasSetTest(sample, sampleIndex) && (
                <Button
                  kind="ghost"
                  size="sm"
                  renderIcon={Copy}
                  disabled={isReadOnly}
                  onClick={() => handleDuplicateSample(sampleIndex)}
                >
                  {intl.formatMessage({ id: "order.cultureBottle.duplicate" })}
                </Button>
              )}
              <Link
                onClick={() => handleRemoveSample(sampleIndex)}
                disabled={isReadOnly || isSavedSample(sample)}
                title={savedSampleTitle(sample)}
              >
                {workflowType === "vector" ? (
                  <FormattedMessage
                    id="vector.animalOrganism.remove"
                    defaultMessage="Remove Animal/Organism"
                  />
                ) : (
                  <FormattedMessage
                    id="sample.remove.action"
                    defaultMessage="Remove Sample"
                  />
                )}
              </Link>
            </div>

            <Grid>
              <Column lg={8} md={4} sm={4}>
                <SearchableSelect
                  id={`sampleType-${sampleIndex}`}
                  required
                  labelText={intl.formatMessage({
                    id: "sample.type",
                    defaultMessage: "Sample Type",
                  })}
                  options={sampleTypes}
                  value={sample.sampleTypeId || ""}
                  onChange={(id) => handleSampleTypeChange(sampleIndex, id)}
                  helperText={intl.formatMessage({
                    id: "sample.type.helper",
                    defaultMessage:
                      "Select a specimen type — available panels and tests update after selection.",
                  })}
                  disabled={isReadOnly}
                />
              </Column>

              {hasSetTest(sample, sampleIndex) && (
                <CultureBottleFields
                  sample={sample}
                  sampleIndex={sampleIndex}
                  isReadOnly={isReadOnly}
                  containers={containerTypes}
                  includeCollectionTime
                  onChange={(field, value) =>
                    handleEnvFieldChange(sampleIndex, field, value)
                  }
                />
              )}

              {workflowType === "vector" && (
                <>
                  <Column lg={8} md={4} sm={4}>
                    <Select
                      id={`lifecycleStage-${sampleIndex}`}
                      labelText={intl.formatMessage({
                        id: "vector.lifecycleStage",
                        defaultMessage: "Lifecycle Stage",
                      })}
                      value={sample.vectorFields?.vecLifecycleStage || ""}
                      onChange={(e) =>
                        handleVectorFieldChange(
                          sampleIndex,
                          "vecLifecycleStage",
                          e.target.value,
                        )
                      }
                      helperText={intl.formatMessage({
                        id: "vector.lifecycleStage.helper",
                        defaultMessage:
                          "Developmental stage of the collected organism.",
                      })}
                      disabled={isReadOnly}
                    >
                      <SelectItem value="" text="" />
                      {(lifecycleStagesPerSample[sampleIndex] || []).map(
                        (stage) => (
                          <SelectItem
                            key={stage.id}
                            value={stage.id}
                            text={stage.localizedName || stage.dictEntry}
                          />
                        ),
                      )}
                    </Select>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <Select
                      id={`trapType-${sampleIndex}`}
                      labelText={intl.formatMessage({
                        id: "vector.trapType",
                        defaultMessage: "Trap Type",
                      })}
                      value={sample.vectorFields?.vecTrapTypeId || ""}
                      onChange={(e) =>
                        handleVectorFieldChange(
                          sampleIndex,
                          "vecTrapTypeId",
                          e.target.value,
                        )
                      }
                      helperText={intl.formatMessage({
                        id: "vector.trapType.helper",
                        defaultMessage:
                          "Capture method or device used — select a sample type first.",
                      })}
                      disabled={isReadOnly || !sample.sampleTypeId}
                    >
                      <SelectItem value="" text="" />
                      {(trapTypesPerSample[sampleIndex] || []).map((tt) => (
                        <SelectItem
                          key={tt.id}
                          value={String(tt.id)}
                          text={tt.name}
                        />
                      ))}
                    </Select>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id={`collectedVolume-${sampleIndex}`}
                      type="number"
                      labelText={intl.formatMessage({
                        id: "vector.collectedVolume",
                        defaultMessage: "Quantity in Pool",
                      })}
                      helperText={intl.formatMessage({
                        id: "vector.collectedVolume.helper",
                        defaultMessage:
                          "Number of organisms in this pool, e.g., number of mosquitoes.",
                      })}
                      value={sample.vectorFields?.collectionVolume || ""}
                      onChange={(e) =>
                        handleVectorFieldChange(
                          sampleIndex,
                          "collectionVolume",
                          e.target.value,
                        )
                      }
                      disabled={isReadOnly}
                    />
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id={`trapCount-${sampleIndex}`}
                      type="number"
                      min={1}
                      step={1}
                      labelText={intl.formatMessage({
                        id: "vector.trapCount",
                        defaultMessage: "Traps Deployed",
                      })}
                      helperText={intl.formatMessage({
                        id: "vector.trapCount.helper",
                        defaultMessage:
                          "Number of traps deployed — used with nights to compute density per trap-night.",
                      })}
                      value={sample.vectorFields?.vecTrapCount || ""}
                      onChange={(e) =>
                        handleVectorFieldChange(
                          sampleIndex,
                          "vecTrapCount",
                          e.target.value,
                        )
                      }
                      disabled={isReadOnly}
                    />
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id={`trapNights-${sampleIndex}`}
                      type="number"
                      min={1}
                      step={1}
                      labelText={intl.formatMessage({
                        id: "vector.trapNights",
                        defaultMessage: "Nights Deployed",
                      })}
                      helperText={intl.formatMessage({
                        id: "vector.trapNights.helper",
                        defaultMessage:
                          "Number of nights the traps were active. Leave blank if effort was not recorded.",
                      })}
                      value={sample.vectorFields?.vecTrapNights || ""}
                      onChange={(e) =>
                        handleVectorFieldChange(
                          sampleIndex,
                          "vecTrapNights",
                          e.target.value,
                        )
                      }
                      disabled={isReadOnly}
                    />
                  </Column>
                </>
              )}

              {sample.sampleTypeId ? (
                <Column lg={16} md={8} sm={4}>
                  <div className="panels-section">
                    <h6>
                      <FormattedMessage
                        id="sample.orderPanels"
                        defaultMessage="Order Panels"
                      />
                    </h6>
                    <div className="selected-tags">
                      {sample.panels?.map((panel) => (
                        <DismissibleTag
                          key={panel.id}
                          type="blue"
                          text={panel.name}
                          onClose={() =>
                            handleRemovePanel(sampleIndex, panel.id)
                          }
                          disabled={isReadOnly}
                          title={removeLabel(panel.name)}
                          dismissTooltipLabel={removeLabel(panel.name)}
                        />
                      ))}
                    </div>
                    {hasAnyPanels(sampleIndex) ? (
                      <>
                        <Search
                          id={`panelSearch-${sampleIndex}`}
                          labelText=""
                          placeholder={intl.formatMessage({
                            id: "panel.search.placeholder",
                            defaultMessage: "Search panels...",
                          })}
                          value={panelSearchTerms[sampleIndex] || ""}
                          onChange={(e) =>
                            setPanelSearchTerms((prev) => ({
                              ...prev,
                              [sampleIndex]: e.target.value,
                            }))
                          }
                          disabled={isReadOnly}
                          size="sm"
                        />
                        <div className="checkbox-list">
                          {getFilteredPanels(sampleIndex).length > 0 ? (
                            getFilteredPanels(sampleIndex).map((panel) => (
                              <Checkbox
                                key={panel.id}
                                id={`panel-${sampleIndex}-${panel.id}`}
                                labelText={panel.name}
                                checked={isPanelSelected(sampleIndex, panel.id)}
                                onChange={(_, { checked }) =>
                                  handlePanelToggle(sampleIndex, panel, checked)
                                }
                                disabled={isReadOnly}
                              />
                            ))
                          ) : (
                            <p className="no-items-message">
                              <FormattedMessage
                                id="sample.noPanelsMatchSearch"
                                defaultMessage="No panels match your search"
                              />
                            </p>
                          )}
                        </div>
                      </>
                    ) : (
                      testsUnavailable(
                        sampleIndex,
                        <FormattedMessage
                          id="sample.noPanels"
                          defaultMessage="No panels available for this sample type"
                        />,
                        false,
                      )
                    )}
                  </div>
                </Column>
              ) : null}

              {sample.sampleTypeId ? (
                <Column lg={16} md={8} sm={4}>
                  <div className="tests-section">
                    <h6>
                      <FormattedMessage
                        id="sample.orderTests"
                        defaultMessage="Order Tests"
                      />
                      <RequiredMarker />
                    </h6>
                    <div className="selected-tags">
                      {sample.tests?.map((test) => (
                        <DismissibleTag
                          key={test.id}
                          type="teal"
                          text={test.name}
                          onClose={() => handleRemoveTest(sampleIndex, test.id)}
                          disabled={isReadOnly}
                          title={removeLabel(test.name)}
                          dismissTooltipLabel={removeLabel(test.name)}
                        />
                      ))}
                    </div>
                    {renderHoldingLimit(sample)}
                    {hasAnyTests(sampleIndex) ? (
                      <>
                        <Search
                          id={`testSearch-${sampleIndex}`}
                          labelText=""
                          placeholder={intl.formatMessage({
                            id: "test.search.placeholder",
                            defaultMessage: "Search tests...",
                          })}
                          value={testSearchTerms[sampleIndex] || ""}
                          onChange={(e) =>
                            setTestSearchTerms((prev) => ({
                              ...prev,
                              [sampleIndex]: e.target.value,
                            }))
                          }
                          disabled={isReadOnly}
                          size="sm"
                        />
                        <div className="checkbox-list checkbox-list-scrollable">
                          {getFilteredTests(sampleIndex).length > 0 ? (
                            getFilteredTests(sampleIndex).map((test) => (
                              <Checkbox
                                key={test.id}
                                id={`test-${sampleIndex}-${test.id}`}
                                labelText={
                                  test.opensMicrobiologyCase ? (
                                    <>
                                      {test.name}{" "}
                                      <Tag
                                        type="cool-gray"
                                        size="sm"
                                        className="micro-test-tag"
                                      >
                                        {intl.formatMessage({
                                          id: "microbiology.case.title",
                                          defaultMessage: "Microbiology case",
                                        })}
                                      </Tag>
                                    </>
                                  ) : (
                                    test.name
                                  )
                                }
                                checked={isTestSelected(sampleIndex, test.id)}
                                onChange={(_, { checked }) =>
                                  handleTestToggle(sampleIndex, test, checked)
                                }
                                disabled={isReadOnly}
                              />
                            ))
                          ) : (
                            <p className="no-items-message">
                              <FormattedMessage
                                id="sample.noTestsMatchSearch"
                                defaultMessage="No tests match your search"
                              />
                            </p>
                          )}
                        </div>
                        <span className="test-count-info">
                          <FormattedMessage
                            id="sample.testsCount"
                            defaultMessage="{count} tests available"
                            values={{
                              count: getFilteredTests(sampleIndex).length,
                            }}
                          />
                        </span>
                      </>
                    ) : (
                      testsUnavailable(
                        sampleIndex,
                        <FormattedMessage
                          id="sample.noTests"
                          defaultMessage="No tests available for this sample type"
                        />,
                        true,
                      )
                    )}
                  </div>
                </Column>
              ) : (
                <Column lg={16} md={8} sm={4}>
                  <p className="select-sample-type-message">
                    <FormattedMessage
                      id="sample.selectType.first"
                      defaultMessage="Select a sample type above to see available panels and tests"
                    />
                  </p>
                </Column>
              )}
            </Grid>
            {renderSampleNote?.(sampleIndex)}
          </div>
        ),
      )}

      <Button
        kind="tertiary"
        size="md"
        onClick={handleAddSample}
        disabled={isReadOnly}
        renderIcon={Add}
      >
        {workflowType === "vector" ? (
          <FormattedMessage
            id="vector.animalOrganism.add"
            defaultMessage="Add Animal/Organism"
          />
        ) : (
          <FormattedMessage
            id="sample.add.action"
            defaultMessage="Add Sample"
          />
        )}
      </Button>
    </Tile>
  );
};

export default SampleTestSection;
