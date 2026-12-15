import React, { useCallback, useEffect, useMemo, useState } from "react";
import { useIntl, FormattedMessage } from "react-intl";
import {
  Tile,
  DataTable,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  Tag,
  OperationalTag,
  InlineNotification,
  OverflowMenu,
  OverflowMenuItem,
} from "@carbon/react";
import { Checkmark } from "@carbon/icons-react";
import { getFromOpenElisServer } from "../../../utils/Utils";
import TestAssignmentModal from "./TestAssignmentModal";
import TestedElsewhereFields from "./TestedElsewhereFields";
import { sampleObject } from "../../OrderContext";
import { currentLocalTime, todayLocalIso } from "../../dateUtils";
import {
  listTestedElsewhere,
  markTestedElsewhere,
  unmarkTestedElsewhere,
} from "../../api/orderEntryCleanupApi";

const compatibilityMapKey = (id, isPanel) =>
  `${isPanel ? "panel" : "test"}-${id}`;

/**
 * The tests a panel runs on one sample type, read from that type's
 * sample-type-tests answer (whose panels list only the member tests the type
 * carries). Falls back to the panel's own test ids when the answer does not
 * list the panel, keeping only the tests the type carries.
 */
export const panelTestsForType = (response, panel) => {
  const typeTests = response?.tests || [];
  const typePanel = (response?.panels || []).find(
    (candidate) => String(candidate.id) === String(panel.id),
  );
  const ids = (typePanel?.testIds || panel.testIds || "")
    .split(",")
    .map((id) => id.trim())
    .filter(Boolean);
  const tests = [];
  ids.forEach((id) => {
    const test = typeTests.find((candidate) => String(candidate.id) === id);
    if (test && !tests.some((added) => added.id === test.id)) {
      tests.push({ id: test.id, name: test.name });
    }
  });
  return { testIds: tests.map((test) => test.id).join(","), tests };
};

export const getAssignableSamplesOfType = (samples = [], sampleTypeId) =>
  samples
    .map((sample, index) => ({ ...sample, index }))
    .filter(
      (sample) =>
        sample.sampleTypeId === sampleTypeId && !sample.sampleRejected,
    );

/**
 * RequestedTestsSection - Shows ordered tests/panels with sample type assignment
 *
 * Features:
 * - Displays tests and panels ordered in Step 1
 * - Shows compatible sample types as clickable tags
 * - Shows current sample assignments
 * - Opens modal to assign test to existing or new sample
 */

const RequestedTestsSection = ({
  samples,
  setSamples,
  testSampleAssignments: _testSampleAssignments,
  assignTestToSample,
  removeTestFromSample: _removeTestFromSample,
  sampleTypes,
  isReadOnly,
  labNumber = "",
  referringSite = null,
}) => {
  const intl = useIntl();

  // FR-B20: tests whose result another laboratory reported, by test id.
  const [testedElsewhere, setTestedElsewhere] = useState({});
  const [testedElsewhereError, setTestedElsewhereError] = useState("");

  useEffect(() => {
    if (!labNumber) {
      return undefined;
    }
    let active = true;
    listTestedElsewhere(labNumber)
      .then((marks) => {
        if (!active) return;
        const byTest = {};
        (marks || []).forEach((mark) => {
          byTest[String(mark.testId)] = mark;
        });
        setTestedElsewhere(byTest);
      })
      .catch(() => {
        if (active) setTestedElsewhere({});
      });
    return () => {
      active = false;
    };
  }, [labNumber]);

  const saveTestedElsewhere = useCallback(
    (testId, changes) => {
      const current = testedElsewhere[String(testId)] || {};
      const next = { ...current, ...changes };
      setTestedElsewhereError("");
      markTestedElsewhere({
        labNumber,
        testId,
        performingLabId: next.performingLabId,
        reportedValue: next.reportedValue,
      })
        .then((saved) =>
          setTestedElsewhere((previous) => ({
            ...previous,
            [String(testId)]: saved,
          })),
        )
        .catch((error) =>
          setTestedElsewhereError(
            intl.formatMessage(
              { id: "order.tests.testedElsewhere.saveFailed" },
              { reason: error.message },
            ),
          ),
        );
    },
    [intl, labNumber, testedElsewhere],
  );

  const markTest = useCallback(
    (testId) =>
      saveTestedElsewhere(testId, {
        performingLabId: referringSite?.id || "",
        performingLabName: referringSite?.name || "",
        reportedValue: "",
      }),
    [referringSite, saveTestedElsewhere],
  );

  const unmarkTest = useCallback(
    (testId) => {
      setTestedElsewhereError("");
      unmarkTestedElsewhere(labNumber, testId)
        .then(() =>
          setTestedElsewhere((previous) => {
            const next = { ...previous };
            delete next[String(testId)];
            return next;
          }),
        )
        .catch((error) =>
          setTestedElsewhereError(
            intl.formatMessage(
              { id: "order.tests.testedElsewhere.saveFailed" },
              { reason: error.message },
            ),
          ),
        );
    },
    [intl, labNumber],
  );

  // Modal state
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [selectedTest, setSelectedTest] = useState(null);
  const [selectedSampleType, setSelectedSampleType] = useState(null);

  // Test-to-sample-type compatibility cache
  const [testSampleTypeMap, setTestSampleTypeMap] = useState({});
  const [loadedCompatibilityIds, setLoadedCompatibilityIds] = useState("");

  const requestedItems = useMemo(() => {
    const tests = [];
    const panels = [];
    const seenTestIds = new Set();
    const seenPanelIds = new Set();

    samples.forEach((sample) => {
      if (sample.sampleRejected) return;
      (sample.tests || []).forEach((test) => {
        if (!seenTestIds.has(test.id)) {
          seenTestIds.add(test.id);
          tests.push(test);
        }
      });
      (sample.panels || []).forEach((panel) => {
        if (!seenPanelIds.has(panel.id)) {
          seenPanelIds.add(panel.id);
          panels.push(panel);
        }
      });
    });

    return [
      ...panels.map((panel) => ({ ...panel, isPanel: true })),
      ...tests.map((test) => ({ ...test, isPanel: false })),
    ];
  }, [samples]);
  const testIds = useMemo(
    () =>
      requestedItems
        .filter((item) => !item.isPanel)
        .map((test) => test.id)
        .join(","),
    [requestedItems],
  );
  const panelIds = useMemo(
    () =>
      requestedItems
        .filter((item) => item.isPanel)
        .map((panel) => panel.id)
        .join(","),
    [requestedItems],
  );
  const compatibilityKey = `${testIds}|${panelIds}`;
  const isLoadingCompatibility =
    Boolean(testIds || panelIds) && loadedCompatibilityIds !== compatibilityKey;

  useEffect(() => {
    if (!testIds && !panelIds) return;

    let current = true;
    getFromOpenElisServer(
      `/rest/test-sample-types?testIds=${testIds}&panelIds=${panelIds}`,
      (response) => {
        if (!current) return;
        const map = {};
        (response?.tests || []).forEach((t) => {
          map[compatibilityMapKey(t.testId, false)] =
            t.compatibleSampleTypes || [];
        });
        (response?.panels || []).forEach((p) => {
          map[compatibilityMapKey(p.panelId, true)] =
            p.compatibleSampleTypes || [];
        });
        setTestSampleTypeMap(map);
        setLoadedCompatibilityIds(compatibilityKey);
      },
    );

    return () => {
      current = false;
    };
  }, [testIds, panelIds]);

  const getCompatibleSampleTypes = useCallback(
    (id, isPanel) => testSampleTypeMap[compatibilityMapKey(id, isPanel)] || [],
    [testSampleTypeMap],
  );

  // Get sample assignments for a test
  const getSampleAssignments = useCallback(
    (testId, isPanel) => {
      const assignments = [];
      samples.forEach((sample, index) => {
        if (sample.sampleRejected) return;
        const hasTest = isPanel
          ? sample.panels?.some((panel) => panel.id === testId)
          : sample.tests?.some((test) => test.id === testId);
        if (hasTest) {
          const sampleTypeName =
            sample.sampleTypeName ||
            sampleTypes.find((type) => type.id === sample.sampleTypeId)
              ?.value ||
            `Sample ${index + 1}`;
          assignments.push({ sampleIndex: index, sampleTypeName });
        }
      });
      return assignments;
    },
    [sampleTypes, samples],
  );

  // Handle clicking a sample type tag
  const handleSampleTypeClick = useCallback(
    (test, sampleType) => {
      if (isReadOnly) return;
      setSelectedTest(test);
      setSelectedSampleType(sampleType);
      setIsModalOpen(true);
    },
    [isReadOnly],
  );

  const [assignError, setAssignError] = useState("");

  /**
   * Puts a requested test or panel on a sample. A panel goes on with the
   * tests it runs on that sample type, the same tests the Enter step adds
   * when the panel is ticked there; the panel alone orders nothing, so a
   * panel whose tests cannot be found for the type is not placed and the
   * user is told why.
   */
  const placeOnSample = (item, sampleType, sampleIndex, createNew, members) => {
    const panel = item.isPanel
      ? { id: item.id, name: item.name, testIds: members.testIds }
      : null;
    if (createNew) {
      setSamples((previous) => [
        ...previous,
        {
          ...sampleObject,
          index: previous.length,
          sampleTypeId: sampleType.id,
          sampleTypeName: sampleType.name,
          receivedDate: todayLocalIso(),
          receivedTime: currentLocalTime(),
          panels: panel ? [panel] : [],
          tests: panel ? members.tests : [{ id: item.id, name: item.name }],
        },
      ]);
    } else if (panel) {
      assignTestToSample(item.id, item.name, true, sampleIndex, {
        panel,
        tests: members.tests,
      });
    } else {
      assignTestToSample(item.id, item.name, false, sampleIndex);
    }
  };

  const handleAssign = (sampleIndex, createNew) => {
    const item = selectedTest;
    const sampleType = selectedSampleType;
    setIsModalOpen(false);
    setSelectedTest(null);
    setSelectedSampleType(null);
    setAssignError("");
    if (!item.isPanel) {
      placeOnSample(item, sampleType, sampleIndex, createNew);
      return;
    }
    getFromOpenElisServer(
      `/rest/sample-type-tests?sampleType=${sampleType.id}`,
      (response) => {
        const members = panelTestsForType(response, item);
        if (members.tests.length === 0) {
          setAssignError(
            intl.formatMessage(
              { id: "collect.assign.panelTestsUnavailable" },
              { panel: item.name, sampleType: sampleType.name },
            ),
          );
          return;
        }
        placeOnSample(item, sampleType, sampleIndex, createNew, members);
      },
    );
  };

  // Get existing samples of a specific sample type
  const getSamplesOfType = (sampleTypeId) => {
    return getAssignableSamplesOfType(samples, sampleTypeId);
  };

  // Table headers
  const headers = useMemo(
    () => [
      {
        key: "testPanel",
        header: intl.formatMessage({
          id: "collect.table.testPanel",
          defaultMessage: "Test / Panel",
        }),
      },
      {
        key: "compatibleTypes",
        header: intl.formatMessage({
          id: "collect.table.compatibleTypes",
          defaultMessage: "Compatible Sample Types",
        }),
      },
      {
        key: "sampleAssignments",
        header: intl.formatMessage({
          id: "collect.table.sampleAssignments",
          defaultMessage: "Sample Assignment(s)",
        }),
      },
      { key: "actions", header: "" },
    ],
    [intl],
  );

  // Build table rows
  const rows = useMemo(
    () =>
      requestedItems.map((item) => {
        const compatibleTypes = getCompatibleSampleTypes(item.id, item.isPanel);
        const assignments = getSampleAssignments(item.id, item.isPanel);
        const mark = item.isPanel ? null : testedElsewhere[String(item.id)];

        return {
          id: `${item.isPanel ? "panel" : "test"}-${item.id}`,
          testPanel: (
            <div className="test-panel-cell">
              {item.isPanel && (
                <Tag type="blue" size="sm" className="panel-indicator">
                  <FormattedMessage id="label.panel" defaultMessage="Panel" />
                </Tag>
              )}
              <span className={item.isPanel ? "panel-name" : "test-name"}>
                {item.name}
              </span>
              {item.isPanel && item.testIds && (
                <span className="panel-test-count">
                  (
                  <FormattedMessage
                    id="collect.panel.testCount"
                    values={{ count: item.testIds.split(",").length }}
                  />
                  )
                </span>
              )}
              {mark && (
                <Tag
                  type="purple"
                  size="sm"
                  data-testid={`tested-elsewhere-tag-${item.id}`}
                >
                  {mark.performingLabName ? (
                    <FormattedMessage
                      id="order.tests.testedElsewhereAt"
                      values={{ lab: mark.performingLabName }}
                    />
                  ) : (
                    <FormattedMessage id="order.tests.tag.testedElsewhere" />
                  )}
                </Tag>
              )}
              {mark && (
                <TestedElsewhereFields
                  key={`${item.id}-${mark.performingLabId || ""}`}
                  testId={item.id}
                  mark={mark}
                  onSave={(changes) => saveTestedElsewhere(item.id, changes)}
                  disabled={isReadOnly}
                />
              )}
            </div>
          ),
          compatibleTypes: (
            <div className="compatible-types-cell">
              {isLoadingCompatibility ? (
                <span className="loading-text">Loading...</span>
              ) : compatibleTypes.length > 0 ? (
                compatibleTypes.map((st) => (
                  <OperationalTag
                    key={st.id}
                    type="green"
                    size="sm"
                    className="sample-type-tag clickable"
                    text={`+ ${st.name}`}
                    onClick={() => handleSampleTypeClick(item, st)}
                  />
                ))
              ) : (
                <span
                  className="no-compatible-types"
                  data-testid={`no-compatible-types-${item.id}`}
                >
                  <FormattedMessage
                    id="collect.noCompatibleSampleTypes"
                    defaultMessage="No sample type is set up for this test in the test catalog"
                  />
                </span>
              )}
            </div>
          ),
          sampleAssignments: (
            <div className="sample-assignments-cell">
              {assignments.length > 0 ? (
                assignments.map((a, i) => (
                  <Tag
                    key={i}
                    type="purple"
                    size="sm"
                    className="assignment-tag"
                  >
                    <Checkmark size={12} className="checkmark-icon" />
                    {a.sampleTypeName} (Sample {a.sampleIndex + 1})
                  </Tag>
                ))
              ) : mark ? (
                <span className="tested-elsewhere-at">
                  <FormattedMessage
                    id="order.tests.testedElsewhereAt"
                    values={{
                      lab:
                        mark.performingLabName ||
                        intl.formatMessage({ id: "common.notRecorded" }),
                    }}
                  />
                </span>
              ) : (
                <span className="no-assignment">
                  <FormattedMessage
                    id="collect.noSampleYet"
                    defaultMessage="— No sample yet"
                  />
                </span>
              )}
            </div>
          ),
          actions:
            !item.isPanel && labNumber && !isReadOnly ? (
              <OverflowMenu
                size="sm"
                flipped
                aria-label={intl.formatMessage({ id: "common.moreActions" })}
                iconDescription={intl.formatMessage({
                  id: "common.moreActions",
                })}
                data-testid={`test-row-actions-${item.id}`}
              >
                {mark ? (
                  <OverflowMenuItem
                    itemText={intl.formatMessage({
                      id: "order.tests.action.unmarkTestedElsewhere",
                    })}
                    onClick={() => unmarkTest(item.id)}
                  />
                ) : (
                  <OverflowMenuItem
                    itemText={intl.formatMessage({
                      id: "order.tests.action.markTestedElsewhere",
                    })}
                    onClick={() => markTest(item.id)}
                  />
                )}
              </OverflowMenu>
            ) : null,
        };
      }),
    [
      getCompatibleSampleTypes,
      getSampleAssignments,
      handleSampleTypeClick,
      intl,
      isLoadingCompatibility,
      isReadOnly,
      labNumber,
      markTest,
      requestedItems,
      sampleTypes,
      saveTestedElsewhere,
      testedElsewhere,
      unmarkTest,
    ],
  );

  if (requestedItems.length === 0) {
    return (
      <Tile className="order-section requested-tests-section">
        <h4 className="section-title">
          <FormattedMessage
            id="collect.requestedTests.title"
            defaultMessage="Requested Tests"
          />
        </h4>
        <InlineNotification
          kind="info"
          title=""
          subtitle={intl.formatMessage({
            id: "collect.noTestsOrdered",
            defaultMessage:
              "No tests or panels have been ordered yet. Go back to Step 1 to add tests.",
          })}
          hideCloseButton
          lowContrast
        />
      </Tile>
    );
  }

  return (
    <Tile className="order-section requested-tests-section">
      <h4 className="section-title">
        <FormattedMessage
          id="collect.requestedTests.title"
          defaultMessage="Requested Tests"
        />
      </h4>

      <p className="section-description">
        <FormattedMessage
          id="collect.requestedTests.info"
          defaultMessage="Tests and panels ordered in Step 1. Click a sample type to assign. If a matching sample already exists, you choose whether to add to it or draw a new sample. If no match, a new sample is created directly. A test or panel can be assigned to multiple samples when needed."
        />
      </p>

      {testedElsewhereError && (
        <InlineNotification
          kind="error"
          lowContrast
          title=""
          subtitle={testedElsewhereError}
          onCloseButtonClick={() => setTestedElsewhereError("")}
          data-testid="tested-elsewhere-error"
        />
      )}
      {assignError && (
        <InlineNotification
          kind="error"
          lowContrast
          title=""
          subtitle={assignError}
          onCloseButtonClick={() => setAssignError("")}
          data-testid="assign-error"
        />
      )}
      <DataTable rows={rows} headers={headers} size="lg">
        {({ rows, headers, getTableProps, getHeaderProps, getRowProps }) => (
          <Table {...getTableProps()}>
            <TableHead>
              <TableRow>
                {headers.map((header) => (
                  <TableHeader key={header.key} {...getHeaderProps({ header })}>
                    {header.header}
                  </TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.map((row) => (
                <TableRow key={row.id} {...getRowProps({ row })}>
                  {row.cells.map((cell) => (
                    <TableCell key={cell.id}>{cell.value}</TableCell>
                  ))}
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </DataTable>

      {/* Assignment Modal */}
      <TestAssignmentModal
        isOpen={isModalOpen}
        onClose={() => {
          setIsModalOpen(false);
          setSelectedTest(null);
          setSelectedSampleType(null);
        }}
        test={selectedTest}
        sampleType={selectedSampleType}
        existingSamples={
          selectedSampleType ? getSamplesOfType(selectedSampleType.id) : []
        }
        onAssign={handleAssign}
      />
    </Tile>
  );
};

export default RequestedTestsSection;
