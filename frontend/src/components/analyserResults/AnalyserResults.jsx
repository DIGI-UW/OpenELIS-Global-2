import React, { useState, useContext, useEffect, useRef } from "react";
import { Field, Formik } from "formik";
import {
  Accordion,
  AccordionItem,
  Button,
  Checkbox,
  Column,
  Form,
  Grid,
  InlineNotification,
  Link as CarbonLink,
  Modal,
  Pagination,
  Select,
  SelectItem,
  Stack,
  Tag,
  TextArea,
  TextInput,
} from "@carbon/react";
import { Copy } from "@carbon/icons-react";
import DataTable from "react-data-table-component";
import { FormattedMessage, useIntl } from "react-intl";
import { Link as RouterLink, useHistory, useLocation } from "react-router-dom";
import ValidationSearchFormValues from "../formModel/innitialValues/ValidationSearchFormValues";
import { NotificationKinds } from "../common/CustomNotification";
import { postToOpenElisServerFullResponse } from "../utils/Utils";
import {
  serverPageArrowsProps,
  serverPaginationProps,
} from "../utils/serverPaging";
import ServerPageArrows from "../common/ServerPageArrows";
import { NotificationContext } from "../layout/Layout";
import { ConfigurationContext } from "../layout/Layout";
import { convertAlphaNumLabNumForDisplay } from "../utils/Utils";
import { jpSet } from "../utils/JsonPath";
import config from "../../config.json";
import ResultAlertModal, {
  acknowledgementRefusal,
} from "../resultPage/ResultAlertModal";
import PlacementNotice from "./PlacementNotice";
import InstrumentReported from "./InstrumentReported";
import ResultParts, { decisionKey, groupTestParts } from "./ResultParts";
import DeliveryBundleModal from "./DeliveryBundleModal";
import RedirectControl from "./RedirectControl";

// Held for a decision the reviewer can make on the page, not for a mapping fix.
const REVIEWABLE_HOLDS = ["awaiting_specimen", "awaiting_placement"];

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

const DECISION_FIELDS = ["isAccepted", "isRejected", "isDeleted"];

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
          DECISION_FIELDS.forEach((field) => delete kept[field]);
        }
        return [id, kept];
      })
      .filter(([, fields]) => Object.keys(fields).length > 0),
  );
};

export const buildAnalyzerResultsRedirectUrl = (analyzerId) => {
  if (!analyzerId) {
    return "/AnalyzerResults";
  }

  return `/AnalyzerResults?id=${encodeURIComponent(analyzerId)}`;
};

export const buildHeldResultResolutionUrl = (row, analyzerId) => {
  const mappingIssues = [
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
    returnTo: buildAnalyzerResultsRedirectUrl(analyzerId),
    focusTest: row.rawTestCode,
  });
  if (row.rawResultValue) {
    query.set("focusValue", row.rawResultValue);
  }
  return `/analyzers/${encodeURIComponent(analyzerId)}/mapping?${query.toString()}`;
};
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
  const formatLabNum = configurationProperties.AccessionFormat === "ALPHANUM";

  const intl = useIntl();

  const [isSubmitting, setIsSubmitting] = useState(false);
  // OGC-1417: retyped values the server will not accept until the reviewer
  // acknowledges them as critical, or confirms them outside the valid range
  const [resultAlert, setResultAlert] = useState(null);
  const [bundleReceiptId, setBundleReceiptId] = useState(null);
  const [dismissingRunIds, setDismissingRunIds] = useState([]);
  const [removalCandidate, setRemovalCandidate] = useState(null);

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

  if (generation.current.results !== props.results) {
    generation.current = {
      results: props.results,
      count: generation.current.count + 1,
    };
  }
  const resultsGeneration = generation.current.count;
  const allResults = props.results?.resultList ?? [];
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
  const actionablePatientResults = patientResults.filter(
    (result) =>
      !result.importIssueReason ||
      REVIEWABLE_HOLDS.includes(result.importIssueReason),
  );
  // One tick saves a whole grouping, so "accept all" ticks only the groupings
  // whose every result has exactly one analysis waiting for it and a patient
  // that matches the order or was not reported.
  const groupIsMatched = (grouping) =>
    actionablePatientResults
      .filter((result) => result.sampleGroupingNumber === grouping)
      .every(
        (result) =>
          result.placement?.state === "RESOLVED" &&
          ["NOT_REPORTED", "MATCH"].includes(
            result.placement?.patient?.status ?? "NOT_REPORTED",
          ),
      );
  const qcResults = routineResults.filter((r) => r.isControl);
  const hasQcFailures = qcResults.some(
    (r) =>
      r.result && (/failed/i.test(r.result) || /\binvalid\b/i.test(r.result)),
  );

  const columns = [
    {
      id: "sampleInfo",
      name: intl.formatMessage({ id: "column.name.sampleInfo" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      selector: (row) => row.accessionNumber,
      sortable: true,
      width: "16rem",
    },
    {
      id: "testName",
      name: intl.formatMessage({ id: "column.name.testName" }),
      selector: (row) => row.testName,
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      sortable: true,
      width: "15rem",
    },
    {
      id: "result",
      name: intl.formatMessage({ id: "column.name.result" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "15rem",
    },
    {
      id: "completeDate",
      name: intl.formatMessage({ id: "column.name.testDate" }),
      selector: (row) => row.completeDate,
      sortable: true,
      width: "7rem",
    },
    {
      id: "save",
      name: intl.formatMessage({ id: "column.name.save" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "5rem",
    },
    {
      id: "retest",
      name: intl.formatMessage({ id: "column.name.retest" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "5rem",
    },
    {
      id: "ignore",
      name: intl.formatMessage({ id: "column.name.ignore" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: needsPlacementDecision ? "14rem" : "5rem",
    },
    {
      id: "notes",
      name: intl.formatMessage({ id: "column.name.notes" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "15rem",
    },
  ];

  const handleSave = (_values) => {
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
      const labNumber = formatLabNum
        ? convertAlphaNumLabNumForDisplay(row.accessionNumber)
        : row.accessionNumber;
      const name = [labNumber, row.testName].filter(Boolean).join(" ");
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

  const handleChange = (e, rowId) => {
    const { name, value } = e.target;
    let form = props.results;
    jpSet(form, name, value);
    const field = name.match(/\.(result|note)$/)?.[1];
    if (field) rememberEdit(rowId, field, value);
    const row = (form.resultList || []).find(
      (candidate) => String(candidate.id) === String(rowId),
    );
    // A row without a note has no note property for the path above to set.
    if (field === "note" && row) row.note = value;
    if (field === "result" && row) {
      row.criticalAcknowledged = false;
      row.invalidResultConfirmed = false;
    }
  };

  // A test is decided on its head row; its parts and duplicates carry the same
  // decision, so a tick they loaded with cannot outvote it on save.
  const handleCheckBox = (e, rowId, fieldName) => {
    const rows = props.results.resultList || [];
    const row = rows.find((result) => String(result.id) === String(rowId));
    if (row) {
      rows
        .filter((other) => decisionKey(other) === decisionKey(row))
        .forEach((other) => {
          other[fieldName] = e.target.checked;
          rememberEdit(other.id, fieldName, e.target.checked);
        });
    }
  };

  // OGC-1145 FR-8 — set the choice directly on the row: the field is absent
  // from the loaded JSON (nulls are stripped), and a jsonpath set cannot
  // create a missing terminal property.
  const handleSampleTypeChoice = (e, rowId) => {
    const row = (props.results.resultList || []).find((r) => r.id === rowId);
    if (row) {
      row.typeOfSampleId = e.target.value;
      rememberEdit(rowId, "typeOfSampleId", e.target.value);
    }
  };

  const handleAnalysisChoice = (analysisId, rowId) => {
    const row = (props.results.resultList || []).find(
      (r) => String(r.id) === String(rowId),
    );
    if (row) {
      row.chosenAnalysisId = analysisId;
      rememberEdit(rowId, "chosenAnalysisId", analysisId);
    }
  };

  const handleRedirect = (field, value, rowId) => {
    const row = (props.results.resultList || []).find(
      (r) => String(r.id) === String(rowId),
    );
    if (row) {
      row[field] = value;
      rememberEdit(rowId, field, value);
    }
  };

  const handleAutomatedCheck = (checked, rowId, fieldName) => {
    const row = (props.results.resultList || []).find(
      (result) => String(result.id) === String(rowId),
    );
    if (row) {
      row[fieldName] = checked;
      rememberEdit(rowId, fieldName, checked);
    }
  };

  const sampleGroupHasId = (id) => {
    return props.sampleGroup.some((item) => item.id === id);
  };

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

  const renderHeldResult = (row) => {
    const resolutionUrl = buildHeldResultResolutionUrl(row, props.analyzerId);
    return (
      <div data-testid={`held-analyzer-result-${row.id}`}>
        <Tag type="warm-gray" size="sm">
          <FormattedMessage
            id={
              row.importIssueReason === "setup_capture"
                ? "analyzer.setup.reception.sample"
                : "analyzer.results.held.tag"
            }
          />
        </Tag>
        {row.importIssueReason === "setup_capture" && (
          <p>
            <FormattedMessage id="analyzer.setup.reception.sampleHelp" />
          </p>
        )}
        <div>
          <strong>{row.rawResultValue || row.result}</strong>
        </div>
        <div>
          <FormattedMessage
            id="analyzer.results.held.code"
            values={{ code: row.rawTestCode || row.testName }}
          />
        </div>
        {resolutionUrl && (
          <CarbonLink
            as={RouterLink}
            to={resolutionUrl}
            onClick={(event) => openMappingWithDraft(event, resolutionUrl)}
          >
            <FormattedMessage id="analyzer.results.held.reviewMapping" />
          </CarbonLink>
        )}
        {row.instrumentNote && (
          <div data-testid={`instrument-note-${row.id}`}>
            <FormattedMessage
              id="analyzer.results.held.instrumentNote"
              values={{ note: row.instrumentNote }}
            />
          </div>
        )}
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
        {row.importIssueReason === "run_failed" && !row.isControl && (
          <Button
            kind="tertiary"
            size="sm"
            disabled={dismissingRunIds.includes(row.id)}
            onClick={() => dismissFailedRun(row)}
          >
            <FormattedMessage id="analyzer.results.failedRun.dismiss" />
          </Button>
        )}
        {row.importIssueReason === "assay_not_enabled" && (
          <>
            <div>
              <FormattedMessage id="analyzer.results.held.assayNotEnabled" />
            </div>
            {props.analyzerId && (
              <CarbonLink
                as={RouterLink}
                to={`/analyzers?setup=assays&analyzerId=${encodeURIComponent(props.analyzerId)}`}
              >
                <FormattedMessage id="analyzer.results.held.enableAssay" />
              </CarbonLink>
            )}
          </>
        )}

        {row.importIssueReason === "conflicting_answer_mapping" && (
          <div>
            <FormattedMessage id="analyzer.results.held.conflictingAnswerMapping" />
          </div>
        )}
        {row.importIssueReason === "qc_lot_missing" && (
          <>
            <div>
              <FormattedMessage id="analyzer.results.held.qcLotMissing" />
            </div>
            <div>
              <CarbonLink as={RouterLink} to="/qa/qc/control-lots">
                <FormattedMessage id="analyzer.results.held.setQcLot" />
              </CarbonLink>
            </div>
            {props.analyzerId && (
              <CarbonLink
                as={RouterLink}
                to={`/analyzers/${encodeURIComponent(props.analyzerId)}/mapping`}
              >
                <FormattedMessage id="analyzer.results.held.retryQcMapping" />
              </CarbonLink>
            )}
          </>
        )}
        {(row.importIssueReason === "run_qc_failed" ||
          row.importIssueReason === "run_qc_missing") && (
          <>
            <div>
              <FormattedMessage
                id={
                  row.importIssueReason === "run_qc_missing"
                    ? "analyzer.results.held.qcMissing"
                    : "analyzer.results.held.qcFailed"
                }
              />
            </div>
            {row.heldRunId && (
              <CarbonLink as={RouterLink} to={`/Results?run=${row.heldRunId}`}>
                <FormattedMessage id="analyzer.results.held.openRun" />
              </CarbonLink>
            )}
          </>
        )}
        {row.importIssueReason === "qc_value_unsupported" && (
          <div>
            <FormattedMessage id="analyzer.results.held.qcValueUnsupported" />
          </div>
        )}
        {row.importIssueReason === "qc_target_missing" && (
          <>
            <div>
              <FormattedMessage id="analyzer.results.held.qcTargetMissing" />
            </div>
            {row.testId && (
              <CarbonLink
                as={RouterLink}
                to={`/MasterListsPage/TestCatalogEditor/${encodeURIComponent(row.testId)}/qc-targets`}
              >
                <FormattedMessage id="analyzer.results.held.setQcTarget" />
              </CarbonLink>
            )}
          </>
        )}
      </div>
    );
  };

  /**
   * The inputs are uncontrolled: a reread keeps the row ids, so each cell is
   * rebuilt from the reread row instead of keeping the last row's typing.
   */
  const renderCell = (row, index, column, id) => (
    <React.Fragment key={resultsGeneration}>
      {renderCellContent(row, index, column, id)}
    </React.Fragment>
  );

  const renderCellContent = (row, index, column, _id) => {
    const held = Boolean(row.importIssueReason);
    const awaitingReview = REVIEWABLE_HOLDS.includes(row.importIssueReason);
    switch (column.id) {
      case "sampleInfo":
        // The table's cells break words anywhere, so the lab number gets a row
        // to itself: beside the redirect control it shrinks to one character a line.
        return sampleGroupHasId(row.id) ? (
          <Stack gap={3}>
            <Stack orientation="horizontal" gap={2}>
              <Button
                onClick={async () => {
                  if ("clipboard" in navigator) {
                    return await navigator.clipboard.writeText(
                      row.accessionNumber,
                    );
                  } else {
                    return document.execCommand(
                      "copy",
                      true,
                      row.accessionNumber,
                    );
                  }
                }}
                kind="ghost"
                iconDescription={intl.formatMessage({
                  id: "instructions.copy.labnum",
                })}
                hasIconOnly
                renderIcon={Copy}
              />
              <div className="sampleInfo" data-testid="LabNo">
                {formatLabNum
                  ? convertAlphaNumLabNumForDisplay(row.accessionNumber)
                  : row.accessionNumber}
                {row.instrumentSpecimenId &&
                  row.instrumentSpecimenId !== row.accessionNumber && (
                    <div data-testid="InstrumentSpecimenId">
                      <FormattedMessage
                        id="analyzer.placement.instrumentSpecimen"
                        values={{ id: row.instrumentSpecimenId }}
                      />
                    </div>
                  )}
              </div>
              {row.nonconforming && (
                <picture>
                  <img
                    src={config.serverBaseUrl + "/images/nonconforming.gif"}
                    alt="nonconforming"
                    width="20"
                    height="15"
                  />
                </picture>
              )}
            </Stack>
            {row.instrumentSampleFlags && (
              <div data-testid="InstrumentSampleFlags">
                <FormattedMessage
                  id="analyzer.results.sampleFlags"
                  values={{ flags: row.instrumentSampleFlags }}
                />
              </div>
            )}
            {row.placement && (
              <RedirectControl row={row} onChange={handleRedirect} />
            )}
          </Stack>
        ) : null;
      case "testName":
        return (
          <div className="sampleInfo" data-testid="sampleInfo">
            {row.testName}
            <PlacementNotice
              row={row}
              onChooseAnalysis={handleAnalysisChoice}
              onViewBundle={setBundleReceiptId}
            />
            {/* OGC-1145 FR-8 — specimen-ambiguous row: the reviewer picks the
                sample type; accepting without a choice keeps the row staged
                (awaiting specimen) instead of guessing. */}
            {row.sampleTypeOptions && row.sampleTypeOptions.length > 0 && (
              <Select
                id={"resultList" + row.id + ".typeOfSampleId"}
                name={"resultList[?(@.id == " + row.id + ")].typeOfSampleId"}
                labelText={intl.formatMessage({
                  id: "label.testCatalog.specimenType",
                })}
                aria-label={intl.formatMessage({
                  id: "label.testCatalog.specimenType",
                })}
                helperText={intl.formatMessage({
                  id: "analyzer.placement.chooseSpecimen.help",
                })}
                defaultValue={row.typeOfSampleId || ""}
                onChange={(e) => handleSampleTypeChoice(e, row.id)}
              >
                <SelectItem value="" text="--" />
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
        );

      case "save":
        if (held && !awaitingReview) {
          return null;
        }
        return (
          <>
            <div>
              {decisionHeadIds.has(row.id) && (
                <Field name="isAccepted">
                  {({ field: _field }) => (
                    <Checkbox
                      id={"resultList" + row.id + ".isAccepted"}
                      name={"resultList[?(@.id == " + row.id + ")].isAccepted"}
                      labelText=""
                      value={true}
                      defaultChecked={Boolean(row.isAccepted)}
                      onChange={(e) => handleCheckBox(e, row.id, "isAccepted")}
                    />
                  )}
                </Field>
              )}
            </div>
          </>
        );

      case "retest":
        if (held) {
          return null;
        }
        return (
          <>
            {decisionHeadIds.has(row.id) && (
              <Field name="isRejected">
                {({ field: _field }) => (
                  <Checkbox
                    id={"resultList" + row.id + ".isRejected"}
                    name={"resultList[?(@.id == " + row.id + ")].isRejected"}
                    labelText=""
                    value={true}
                    defaultChecked={Boolean(row.isRejected)}
                    onChange={(e) => handleCheckBox(e, row.id, "isRejected")}
                  />
                )}
              </Field>
            )}
          </>
        );

      case "ignore":
        // A row held for placement is saved by its review decision, which never
        // deletes a held row, so it is removed the way other held rows are.
        if (awaitingReview) {
          return (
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
        }
        if (held) {
          return null;
        }
        return (
          <>
            {decisionHeadIds.has(row.id) && (
              <Field name="isDeleted">
                {({ field: _field }) => (
                  <Checkbox
                    id={"resultList" + row.id + ".isDeleted"}
                    name={"resultList[?(@.id == " + row.id + ")].isDeleted"}
                    labelText=""
                    value={true}
                    defaultChecked={Boolean(row.isDeleted)}
                    onChange={(e) => handleCheckBox(e, row.id, "isDeleted")}
                  />
                )}
              </Field>
            )}
          </>
        );

      case "notes":
        if (held && !awaitingReview) {
          return null;
        }
        return (
          <>
            <div className="note">
              <TextArea
                id={"resultList" + row.id + ".note"}
                name={"resultList[?(@.id == " + row.id + ")].note"}
                disabled={false}
                type="text"
                labelText=""
                rows={2}
                defaultValue={row.note || ""}
                onChange={(e) => handleChange(e, row.id)}
              ></TextArea>
            </div>
          </>
        );

      case "result":
        return (
          <>
            {renderResultValue(row, held && !awaitingReview)}
            <InstrumentReported row={row} />
            <ResultParts
              headId={row.id}
              parts={partsByHeadId.get(row.id) || []}
              renderHeld={renderHeldResult}
            />
          </>
        );

      default:
    }
    return row.result;
  };

  const renderResultValue = (row, heldForMapping) => {
    if (heldForMapping) {
      return renderHeldResult(row);
    }
    switch (row.testResultType) {
      case "M":
      case "C":
      case "D":
        return (
          <>
            {
              row.dictionaryResultList.find((result) => result.id == row.result)
                ?.displayValue
            }
          </>
        );
      default:
        if (row.readOnly) {
          return row.result;
        } else {
          return (
            <>
              <div className="result">
                <TextInput
                  id={"resultList" + row.id + ".result"}
                  name={"resultList[?(@.id == " + row.id + ")].result"}
                  disabled={false}
                  type="text"
                  defaultValue={row.result}
                  labelText=""
                  size="lg"
                  onChange={(e) => handleChange(e, row.id)}
                ></TextInput>
              </div>
            </>
          );
        }
    }
  };

  return (
    <>
      {allResults.length === 0 && (
        <div
          className="orderLegendBody"
          data-testid="analyzer-results-empty"
          style={{ marginTop: "20px" }}
        >
          <FormattedMessage id="validation.no.records.display" />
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
          style={{ marginTop: "16px", marginBottom: "8px" }}
        />
      )}
      {hasQcFailures && (
        <InlineNotification
          kind="warning"
          title={intl.formatMessage({
            id: "analyzer.qc.batch.failure.title",
            defaultMessage: "QC Controls Failed",
          })}
          subtitle={intl.formatMessage({
            id: "analyzer.qc.batch.failure.subtitle",
            defaultMessage:
              "QC controls in this batch have failures. Review QC results below before accepting patient results.",
          })}
          lowContrast
          hideCloseButton
          style={{ marginTop: "16px", marginBottom: "8px" }}
        />
      )}
      {qcResults.length > 0 && (
        <Tag type={hasQcFailures ? "red" : "gray"} style={{ marginTop: "8px" }}>
          {qcResults.length}{" "}
          {intl.formatMessage({
            id: "analyzer.qc.controls.hidden",
            defaultMessage: "QC controls hidden from patient view",
          })}
        </Tag>
      )}
      {actionablePatientResults.length > 0 && (
        <Grid
          key={resultsGeneration}
          style={{ marginTop: "20px" }}
          className="gridBoundary"
        >
          <Column lg={7} md={8} sm={2}>
            <picture>
              <img
                src={config.serverBaseUrl + "/images/nonconforming.gif"}
                alt="nonconforming"
                width="25" // Set your desired width
                height="20" // Set your desired height
              />
            </picture>
            <b>
              {" "}
              <FormattedMessage id="validation.label.nonconform" />
            </b>
          </Column>
          <Column lg={3} md={2} sm={4}>
            <Checkbox
              id={"saveallresults"}
              name={"autochecks"}
              labelText={intl.formatMessage({ id: "validation.accept.all" })}
              onChange={(e) => {
                actionablePatientResults.forEach((result) => {
                  const checkbox = document.getElementById(
                    "resultList" + result.id + ".isAccepted",
                  );
                  if (!checkbox) return;
                  if (
                    e.target.checked &&
                    !groupIsMatched(result.sampleGroupingNumber)
                  ) {
                    return;
                  }
                  checkbox.checked = e.target.checked;
                  handleAutomatedCheck(
                    e.target.checked,
                    result.id,
                    "isAccepted",
                  );
                });
              }}
            />
          </Column>
          <Column lg={3} md={2} sm={4}>
            <Checkbox
              id={"retestalltests"}
              name={"autochecks"}
              labelText={intl.formatMessage({ id: "validation.reject.all" })}
              onChange={(e) => {
                actionablePatientResults.forEach((result) => {
                  const checkbox = document.getElementById(
                    "resultList" + result.id + ".isRejected",
                  );
                  if (!checkbox) return;
                  checkbox.checked = e.target.checked;
                  handleAutomatedCheck(
                    e.target.checked,
                    result.id,
                    "isRejected",
                  );
                });
              }}
            />
          </Column>
          <Column lg={3} md={2} sm={4}>
            <Checkbox
              id={"ignorealltests"}
              name={"autochecks"}
              labelText={intl.formatMessage({ id: "validation.ignore.all" })}
              onChange={(e) => {
                actionablePatientResults.forEach((result) => {
                  const checkbox = document.getElementById(
                    "resultList" + result.id + ".isDeleted",
                  );
                  if (!checkbox) return;
                  checkbox.checked = e.target.checked;
                  handleAutomatedCheck(
                    e.target.checked,
                    result.id,
                    "isDeleted",
                  );
                });
              }}
            />
          </Column>
        </Grid>
      )}
      <Formik
        initialValues={ValidationSearchFormValues}
        //validationSchema={}
        onSubmit
        onChange
      >
        {({ values, errors: _errors, touched: _touched, handleChange }) => (
          <Form onChange={handleChange}>
            {arrows.show && <ServerPageArrows {...arrows} />}
            {tableRows.length > 0 && (
              <DataTable data={tableRows} columns={columns} isSortable />
            )}
            <Pagination
              {...serverPaginationProps({
                paging: props.results?.paging,
                rowsOnPage: allResults.length,
                pageSize: props.serverPageSize,
                onPageRequest: (pageNumber) => props.loadPage?.(pageNumber),
                intl,
              })}
            />

            {actionablePatientResults.length > 0 && (
              <Button
                type="button"
                onClick={() => handleSave(values)}
                id="submit"
                style={{ marginTop: "16px" }}
                data-testid="Save-btn"
                disabled={isSubmitting}
              >
                <FormattedMessage id="label.button.save" />
              </Button>
            )}
            {isSubmitting && (
              <span data-testid="analyzer-results-save-in-progress" />
            )}
          </Form>
        )}
      </Formik>
      {setupResults.length > 0 && (
        <section data-testid="analyzer-setup-evidence">
          <Accordion>
            <AccordionItem
              title={intl.formatMessage(
                { id: "analyzer.results.setupEvidence.title" },
                { count: setupResults.length },
              )}
            >
              <p>
                {intl.formatMessage({
                  id: "analyzer.results.setupEvidence.help",
                })}
              </p>
              <DataTable
                data={setupResults}
                columns={[
                  {
                    name: intl.formatMessage({ id: "column.name.sampleInfo" }),
                    cell: (row) => (
                      <div>
                        {row.accessionNumber}
                        {row.instrumentSampleFlags && (
                          <div data-testid="InstrumentSampleFlags">
                            <FormattedMessage
                              id="analyzer.results.sampleFlags"
                              values={{ flags: row.instrumentSampleFlags }}
                            />
                          </div>
                        )}
                      </div>
                    ),
                  },
                  {
                    name: intl.formatMessage({ id: "column.name.testName" }),
                    selector: (row) => row.rawTestCode || row.testName,
                  },
                  {
                    name: intl.formatMessage({ id: "column.name.result" }),
                    cell: (row) => (
                      <div>
                        {renderHeldResult(row)}
                        <InstrumentReported row={row} />
                      </div>
                    ),
                  },
                ]}
              />
            </AccordionItem>
          </Accordion>
        </section>
      )}
      {qcResults.length > 0 && (
        <Accordion style={{ marginTop: "24px" }}>
          <AccordionItem
            title={intl.formatMessage(
              {
                id: "analyzer.qc.controls.section.title",
                defaultMessage: "QC Controls ({count})",
              },
              { count: qcResults.length },
            )}
          >
            <DataTable
              data={qcResults}
              columns={[
                {
                  id: "accessionNumber",
                  name: intl.formatMessage({
                    id: "column.name.sampleInfo",
                  }),
                  selector: (row) => row.accessionNumber,
                  width: "12rem",
                },
                {
                  id: "testName",
                  name: intl.formatMessage({ id: "column.name.testName" }),
                  selector: (row) => row.testName,
                  width: "12rem",
                },
                {
                  id: "result",
                  name: intl.formatMessage({ id: "column.name.result" }),
                  selector: (row) => row.result,
                  cell: (row) =>
                    row.importIssueReason ? renderHeldResult(row) : row.result,
                  width: "20rem",
                },
              ]}
            />
          </AccordionItem>
        </Accordion>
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
                  removalCandidate.testName ||
                  removalCandidate.rawTestCode,
                value:
                  removalCandidate.rawResultValue ||
                  removalCandidate.result ||
                  "—",
                accession: formatLabNum
                  ? convertAlphaNumLabNumForDisplay(
                      removalCandidate.accessionNumber,
                    )
                  : removalCandidate.accessionNumber,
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
    </>
  );
};

export default AnalyserResults;
