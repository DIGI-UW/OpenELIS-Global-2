import React, { useState, useContext, useEffect, useRef } from "react";
import {
  Button,
  Checkbox,
  Column,
  DefinitionTooltip,
  Grid,
  InlineNotification,
  Modal,
  Pagination,
  Tag,
  TextArea,
  Toggle,
} from "@carbon/react";
import { Copy, Launch, WarningAltFilled } from "@carbon/icons-react";
import DataTable from "react-data-table-component";
import { displayRange } from "../common/rangeNotApplied";
import NoPatientTag from "../common/NoPatientTag";
import { FormattedMessage, useIntl } from "react-intl";
import { NotificationKinds } from "../common/CustomNotification";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../utils/Utils";
import { NotificationContext } from "../layout/Layout";
import { ConfigurationContext } from "../layout/Layout";
import { convertAlphaNumLabNumForDisplay } from "../utils/Utils";
import { jpSet } from "../utils/JsonPath";
import config from "../../config.json";
import {
  serverPageArrowsProps,
  serverPaginationProps,
} from "../utils/serverPaging";
import ServerPageArrows from "../common/ServerPageArrows";
import ESignatureButton, {
  SignatureMeaning,
} from "../esignature/ESignatureButton";
import { isEsigEnabled } from "../esignature/api";
import {
  FILTERS,
  LANE_CLEAR,
  bulkOutcomeKey,
  bulkReleaseRequest,
  bulkSuccessMessages,
  bulkUnavailableReasons,
  clearRows,
  countByFilter,
  earlierLevelClearRows,
  filterTriaged,
  nextLevelOf,
  reviewStateOf,
  scopeToSignable,
  signClearMessages,
  triageRows,
  waitingForOthers,
} from "./validationTriage";
import ValidationReviewPanel from "./ValidationReviewPanel";
import {
  isSingleLabNumber,
  parseLabNumberSearch,
  searchFromLocation,
} from "./validationSearch";
import { displayResult, flagFor } from "./validationReview";
import { FlagChip, accentClass } from "../resultPage/unified/flags";
import "../resultPage/unified/unified-results.scss";

/**
 * OGC-1608: a part validated on a test that stays open (another part still to
 * be resulted or validated) has its own message.
 */
const ROW_OUTCOME_MESSAGES = {
  accepted: "label.validation.review.success.partValidated",
};

const Validation = (props) => {
  const componentMounted = useRef(false);

  const { setNotificationVisible, addNotification } =
    useContext(NotificationContext);
  const { configurationProperties } = useContext(ConfigurationContext);

  const intl = useIntl();

  const parseDisplayDate = (dateStr) => {
    if (!dateStr) return NaN;
    const isFrench = configurationProperties?.DEFAULT_DATE_LOCALE === "fr-FR";
    const [datePart, timePart] = dateStr.trim().split(/\s+/);
    const dateParts = datePart ? datePart.split("/") : [];
    if (dateParts.length !== 3) return NaN;
    const [a, b, year] = dateParts.map(Number);
    const month = isFrench ? b : a;
    const day = isFrench ? a : b;
    const [hours, minutes] = timePart
      ? timePart.split(":").map(Number)
      : [0, 0];
    return new Date(year, month - 1, day, hours || 0, minutes || 0).getTime();
  };

  const HOLDING_STATUS_STYLE = {
    "on-time": { outline: "2px solid #24a148", borderRadius: "4px" },
    approaching: { outline: "2px solid #8d8d8d", borderRadius: "4px" },
    imminent: { outline: "2px solid #ee538b", borderRadius: "4px" },
    exceeded: { outline: "2px solid #FF6B00", borderRadius: "4px" },
  };

  const getHoldingStatus = (row) => {
    if (!row.timeHolding || !row.collectionDate) return null;
    const holdingMinutes = parseFloat(row.timeHolding);
    if (!holdingMinutes || holdingMinutes <= 0) return null;
    const resultMs = parseDisplayDate(row.resultDate);
    const collectionMs = parseDisplayDate(row.collectionDate);
    if (isNaN(resultMs) || isNaN(collectionMs)) return null;
    const holdingMs = holdingMinutes * 60 * 1000;
    const elapsedMs = resultMs - collectionMs;
    const fraction = elapsedMs / holdingMs;
    if (fraction > 1) return "exceeded";
    if (fraction > 0.75) return "imminent";
    if (fraction > 0.5) return "approaching";
    return "on-time";
  };

  const [qcAckChecked, setQcAckChecked] = useState(false);
  const [qcJustification, setQcJustification] = useState("");
  const [activeFilter, setActiveFilter] = useState("all");
  const [bulkOpen, setBulkOpen] = useState(false);
  const [bulkMode, setBulkMode] = useState("release");
  const [showWaiting, setShowWaiting] = useState(false);
  const [bulkBusy, setBulkBusy] = useState(false);
  const [notePendingRowIds, setNotePendingRowIds] = useState([]);
  const [bulkEsigEnabled, setBulkEsigEnabled] = useState(false);
  const [expandedRowIds, setExpandedRowIds] = useState([]);
  // OGC-1030 (FR-A4): auto-validated rows live behind a toggle, read-only.
  const [includeAutoValidated, setIncludeAutoValidated] = useState(false);
  const [autoValidatedRows, setAutoValidatedRows] = useState(null);

  // S-08 FR-04: failed QC samples in the current batch, populated by the GET.
  // The acknowledgment is only required when there's a release pending — if the
  // validation queue is empty (e.g. the client analysis was already released in a
  // prior session), the failure record still exists on the result but there's
  // nothing to gate, so the panel stays hidden.
  const qcFailures = props.results?.qcFailureList || [];
  const qcFailureLabNumbers = [
    ...new Set(qcFailures.map((f) => f.accessionNumber).filter(Boolean)),
  ];
  const qcFailuresAllNamed = qcFailures.every((f) => f.accessionNumber);
  const hasPendingResults = (props.results?.resultList?.length ?? 0) > 0;
  const qcAckRequired = qcFailures.length > 0 && hasPendingResults;
  const qcAckGiven = qcAckChecked && qcJustification.trim().length > 0;
  const qcAckSatisfied = !qcAckRequired || qcAckGiven;
  const qcAckRequiredFor = (rows) =>
    qcAckRequired &&
    (!qcFailuresAllNamed ||
      (rows || []).some((r) =>
        qcFailureLabNumbers.includes(r.accessionNumber),
      ));
  const qcFailureKey = qcFailures.map((f) => f.analysisId).join(",");
  const [qcAckKey, setQcAckKey] = useState(qcFailureKey);
  if (qcAckKey !== qcFailureKey) {
    setQcAckKey(qcFailureKey);
    setQcAckChecked(false);
    setQcJustification("");
  }

  const allTriaged = triageRows(props.results?.resultList);
  const waitingCount = allTriaged.filter((item) =>
    waitingForOthers(item.row),
  ).length;
  // OGC-1364 v2: the queue shows what this person can sign; the rest on request.
  const triaged = scopeToSignable(allTriaged, showWaiting);
  const filterCounts = countByFilter(triaged);
  const visibleRows = filterTriaged(triaged, activeFilter).map(
    (item) => item.row,
  );
  const arrows = serverPageArrowsProps({
    paging: props.results?.paging,
    onPageRequest: (pageNumber) => props.loadPage?.(pageNumber),
  });
  const triageByRowId = new Map(allTriaged.map((item) => [item.row.id, item]));
  const clearLaneCount = triaged.filter(
    (item) => item.lane === LANE_CLEAR,
  ).length;
  const clearLaneRows = clearRows(allTriaged);
  const earlierRows = earlierLevelClearRows(allTriaged);
  const earlierLevel = nextLevelOf(earlierRows);
  const bulkRows = bulkMode === "sign" ? earlierRows : clearLaneRows;
  const bulkQcAckSatisfied = !qcAckRequiredFor(bulkRows) || qcAckGiven;
  // OGC-1029 (FR-B4): the whole bulk capability is an admin switch.
  const bulkAllowed =
    configurationProperties?.ALLOW_BULK_RELEASE_CLEAR === "true";
  // OGC-1226 (FR-13): a disabled bulk button always says why, next to itself.
  const bulkReasons = bulkUnavailableReasons(allTriaged, { bulkAllowed });

  const signalName = (key) =>
    intl.formatMessage({
      id:
        key === "abnormal"
          ? "label.validation.filter.abnormal"
          : `label.validation.signal.${key}`,
    });

  const bulkReasonText = (reason) => {
    switch (reason.key) {
      case "bulkDisabled":
        return intl.formatMessage({ id: "label.validation.bulk.disabled" });
      case "queueEmpty":
        return intl.formatMessage({
          id: "label.validation.emptyState.queueEmpty",
        });
      case "rangeNotApplied":
        return intl.formatMessage(
          { id: "label.validation.emptyState.rangeNotApplied" },
          { count: reason.count },
        );
      case "noPatient":
        return intl.formatMessage(
          { id: "label.validation.emptyState.noPatient" },
          { count: reason.count },
        );
      case "noReference":
        return `${intl.formatMessage(
          { id: "label.validation.emptyState.noReference" },
          { count: reason.count },
        )} ${intl.formatMessage({
          id: "label.validation.emptyState.noReferenceHint",
        })}`;
      case "signals":
      default: {
        const lead = intl.formatMessage(
          { id: "label.validation.emptyState.signals" },
          { count: reason.count },
        );
        if (!reason.dominant || reason.dominant.length === 0) {
          return lead;
        }
        return `${lead} ${intl.formatMessage(
          { id: "label.validation.emptyState.signalsDetail" },
          { signals: reason.dominant.map(signalName).join(", ") },
        )}`;
      }
    }
  };

  useEffect(() => {
    componentMounted.current = true;
    return () => {
      componentMounted.current = false;
    };
  }, []);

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
      id: "normalRange",
      name: intl.formatMessage({ id: "column.name.normalRange" }),
      selector: (row) => displayRange(intl, row),
      sortable: true,
      wrap: true,
      width: "8rem",
    },
    {
      id: "result",
      name: intl.formatMessage({ id: "column.name.result" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "8rem",
    },
    {
      id: "uncertainty",
      name: intl.formatMessage({ id: "column.name.uncertainty" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "8rem",
    },
    {
      id: "checkBeforeRelease",
      name: intl.formatMessage({ id: "label.validation.checkBeforeRelease" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "14rem",
    },
    {
      id: "pastNotes",
      name: intl.formatMessage({ id: "column.name.pastNotes" }),
      cell: (row, index, column, id) => {
        return renderCell(row, index, column, id);
      },
      width: "28rem",
    },
  ];

  /**
   * Re-runs the search behind the queue. The row state cleared here belongs to
   * the rows that were just acted on: paging over a queue that has shrunk,
   * panels opened on rows that may be gone, and an acknowledgment scoped to the
   * batch that has now been released.
   */
  const refreshQueue = () => {
    setExpandedRowIds([]);
    setQcAckChecked(false);
    setQcJustification("");
    props.refreshResults?.(Number(props.results?.paging?.currentPage) || 1);
  };

  const notifyAndRefresh = (kind, message) => {
    addNotification({
      kind,
      title: intl.formatMessage({ id: "notification.title" }),
      message,
    });
    setNotificationVisible(true);
    refreshQueue();
  };

  /**
   * OGC-1030 (FR-J1) — another validator acted on the row since this page
   * loaded: say who and when, then refresh so nobody works from a stale queue.
   */
  const handleStale = (response) =>
    notifyAndRefresh(
      NotificationKinds.warning,
      intl.formatMessage(
        { id: "label.validation.review.error.stale" },
        {
          who: response?.modifiedBy || "",
          when: response?.modifiedAt || "",
        },
      ),
    );

  const handleQcHold = () =>
    notifyAndRefresh(
      NotificationKinds.error,
      intl.formatMessage({ id: "label.validation.review.error.qcHeldQc" }),
    );

  /**
   * OGC-1028 — a per-row action (release / modify / retest / reject) succeeded:
   * refresh the queue so the row's new state is served fresh.
   */
  const handleRowActionDone = (outcome) =>
    notifyAndRefresh(
      NotificationKinds.success,
      intl.formatMessage({
        id:
          ROW_OUTCOME_MESSAGES[outcome] ||
          `label.validation.review.success.${outcome}`,
      }),
    );

  /**
   * Posts the validator's QC failure acknowledgment for the failures the panel
   * lists, by analysis id under their lab numbers, so a failure recorded after
   * the page loaded is not covered by it. Resolves on 2xx, rejects otherwise; resolves without posting
   * when there is nothing to acknowledge or the validator has not given the
   * acknowledgment (a signature that does not release needs none). Called via
   * ESignatureButton.onBeforeSign so the ack persists before any E-Sign
   * ceremony opens.
   */
  const postQcAcknowledgment = () => {
    if (!qcAckRequired || !qcAckGiven) {
      return Promise.resolve();
    }
    return fetch(
      config.serverBaseUrl + "/rest/AccessionValidation/qc-acknowledgment",
      {
        credentials: "include",
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF"),
        },
        body: JSON.stringify({
          accessionNumbers: qcFailureLabNumbers,
          analysisIds: qcFailures.map((f) => f.analysisId).filter(Boolean),
          justification: qcJustification.trim(),
        }),
      },
    ).then((response) => {
      if (!response.ok) {
        throw new Error("QC acknowledgment failed: " + response.status);
      }
    });
  };

  const handleBeforeSign = async () => {
    try {
      await postQcAcknowledgment();
    } catch (error) {
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "error.validation.qc.ackFailed" }),
      });
      setNotificationVisible(true);
      // Re-throw so ESignatureButton aborts the ceremony.
      throw error;
    }
  };

  /**
   * OGC-1030 (FR-A4) — the accession's auto-validated results, fetched only when
   * the validator asks for them; an accession search is the only scope served.
   */
  const currentSearch = searchFromLocation("/validation", props.params);
  const autoValidatedAccession = isSingleLabNumber(currentSearch)
    ? props.results?.accessionNumber ||
      parseLabNumberSearch(currentSearch.labNumber).labNumberFrom
    : "";
  useEffect(() => {
    if (!includeAutoValidated || !autoValidatedAccession) {
      return;
    }
    // A late answer for the accession searched before must not replace these.
    let current = true;
    setAutoValidatedRows(null);
    getFromOpenElisServer(
      `/rest/AccessionValidation/auto-validated?accessionNumber=${encodeURIComponent(
        autoValidatedAccession,
      )}`,
      (rows) => {
        if (current) {
          setAutoValidatedRows(Array.isArray(rows) ? rows : []);
        }
      },
    );
    return () => {
      current = false;
    };
  }, [includeAutoValidated, autoValidatedAccession]);

  /**
   * OGC-1361 — the bulk dialog promises an e-signature only when the site
   * actually asks for one.
   */
  useEffect(() => {
    if (!bulkOpen) {
      return undefined;
    }
    let active = true;
    Promise.resolve(isEsigEnabled())
      .then(
        (response) => active && setBulkEsigEnabled(response?.enabled === true),
      )
      .catch(() => active && setBulkEsigEnabled(false));
    return () => {
      active = false;
    };
  }, [bulkOpen]);

  /**
   * OGC-1028 — the review panel's composer is the single note input for a row.
   * It writes the note, its visibility and the Validation context onto the row
   * so the bulk release carries it too.
   */
  const handleRowNoteChange = (rowId, note, noteVisibility) => {
    let form = props.results;
    jpSet(form, "resultList[" + rowId + "].note", note);
    jpSet(form, "resultList[" + rowId + "].noteVisibility", noteVisibility);
    jpSet(form, "resultList[" + rowId + "].noteContext", "VALIDATION");
  };

  /**
   * OGC-1684: a row whose note holds a phrase code waiting for the phrases
   * keeps the bulk release waiting, so it never sends the code.
   */
  const handleRowNotePendingChange = (rowId, pending) => {
    setNotePendingRowIds((ids) =>
      pending
        ? ids.includes(rowId)
          ? ids
          : [...ids, rowId]
        : ids.filter((id) => id !== rowId),
    );
  };

  const toggleExpanded = (rowId) => {
    setExpandedRowIds((ids) =>
      ids.includes(rowId) ? ids.filter((id) => id !== rowId) : [...ids, rowId],
    );
  };

  /**
   * OGC-1029 (FR-B2) — the guarded bulk release: only the Clear lane is sent,
   * and the server re-derives the lane before releasing anything. Skipped rows
   * (no longer clear) are reported, never released. Whenever the server says
   * what it released, even nothing, the dialog closes and the queue reloads, so
   * a lane that went stale is never offered again.
   */
  const handleReleaseAllClear = (signature) => {
    if (bulkBusy) {
      return;
    }
    setBulkBusy(true);
    postToOpenElisServerJsonResponse(
      "/rest/AccessionValidation/release-clear",
      JSON.stringify({
        ...bulkReleaseRequest(props.results, props.params, clearLaneRows),
        signatureId: signature?.signatureId ?? null,
      }),
      (response) => {
        setBulkBusy(false);
        const released = response?.released?.length || 0;
        const accepted = response?.accepted?.length || 0;
        if (response?.error || (released === 0 && accepted === 0)) {
          const outcomeKey = bulkOutcomeKey(response);
          addNotification({
            kind: NotificationKinds.error,
            title: intl.formatMessage({ id: "notification.title" }),
            message: intl.formatMessage({ id: outcomeKey }),
          });
          setNotificationVisible(true);
          if (!response?.error && Array.isArray(response?.released)) {
            setBulkOpen(false);
            refreshQueue();
          }
          return;
        }
        addNotification({
          kind: NotificationKinds.success,
          title: intl.formatMessage({ id: "notification.title" }),
          message: bulkSuccessMessages(response)
            .map((part) => intl.formatMessage({ id: part.id }, part.values))
            .join(" "),
        });
        setNotificationVisible(true);
        setBulkOpen(false);
        refreshQueue();
      },
    );
  };
  /**
   * OGC-1364 v2 — signs the next review level of the clear rows at an earlier
   * level, under one e-signature meaning Reviewed. The server re-derives the
   * lane and each row's level, and reports what it skipped; once it has said
   * what it signed, even nothing, the dialog closes and the queue reloads.
   */
  const handleSignAllClear = (signature) => {
    if (bulkBusy) {
      return;
    }
    setBulkBusy(true);
    postToOpenElisServerJsonResponse(
      "/rest/AccessionValidation/sign-clear",
      JSON.stringify({
        ...bulkReleaseRequest(props.results, props.params, earlierRows),
        signatureId: signature?.signatureId ?? null,
      }),
      (response) => {
        setBulkBusy(false);
        const outcome = signClearMessages(response);
        const signed = response?.signed?.length || 0;
        addNotification({
          kind:
            signed > 0 ? NotificationKinds.success : NotificationKinds.error,
          title: intl.formatMessage({ id: "notification.title" }),
          message: intl.formatMessage({ id: outcome.id }, outcome.values),
        });
        setNotificationVisible(true);
        if (!response?.error && Array.isArray(response?.signed)) {
          setBulkOpen(false);
          refreshQueue();
        }
      },
    );
  };

  const signAllClearLabel = () =>
    earlierLevel
      ? intl.formatMessage(
          { id: "label.validation.bulk.signLevelAllClear" },
          { level: earlierLevel, count: earlierRows.length },
        )
      : intl.formatMessage(
          { id: "label.validation.bulk.signNextLevelAllClear" },
          { count: earlierRows.length },
        );

  const openBulk = (mode) => {
    setBulkMode(mode);
    setBulkOpen(true);
  };

  const renderCell = (row, index, column, _id) => {
    let formatLabNum = configurationProperties.AccessionFormat === "ALPHANUM";
    const fullTestName = row.testName;
    const splitIndex = fullTestName.lastIndexOf("(");
    const testName = fullTestName.substring(0, splitIndex);
    const sampleType = fullTestName.substring(splitIndex);
    switch (column.id) {
      case "sampleInfo":
        return (
          <>
            <div
              style={{
                display: "flex",
                flexDirection: "column",
                alignItems: "flex-start",
              }}
            >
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
              <Button
                kind="ghost"
                hasIconOnly
                renderIcon={Launch}
                iconDescription={intl.formatMessage({
                  id: "order.label.modify",
                })}
                tooltipPosition="right"
                tooltipAlignment="center"
                href={`/ModifyOrder?accessionNumber=${encodeURIComponent(
                  row.accessionNumber,
                )}`}
                target="_blank"
                rel="noopener noreferrer"
                as="a"
              />
            </div>
            <div className="sampleInfo" data-testid="LabNo">
              <br></br>
              {formatLabNum
                ? convertAlphaNumLabNumForDisplay(row.accessionNumber)
                : row.accessionNumber}
              <br></br>
              {row.vectorPoolId && row.vectorPoolMemberCount > 0 ? (
                <Tag type="teal" size="sm" style={{ marginTop: 2 }}>
                  {intl.formatMessage(
                    {
                      id: "result.vectorPool.label",
                      defaultMessage: "Pool of {count} {animal}",
                    },
                    {
                      count: row.vectorPoolMemberCount,
                      animal: row.sampleType || "",
                    },
                  )}
                </Tag>
              ) : (
                <>
                  {row.patientName} <br></br>
                  {row.patientInfo}
                  {row.noPatientReasonCode && (
                    <NoPatientTag
                      size="sm"
                      reasonCode={row.noPatientReasonCode}
                      reason={row.noPatientReason}
                    />
                  )}
                </>
              )}
              <br></br>
              <br></br>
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
            {/* OGC-1147: a control covering this result failed. A tag rather
                than another icon — the reason has to be readable, or a tech clears
                the hold out of confusion and the safety argument evaporates.
                DefinitionTooltip, not a title prop: Carbon's Tag swallows title
                and renders its own wrapper, so the reason never showed. */}
            {row.qcHold && (
              <DefinitionTooltip
                definition={intl.formatMessage({
                  id: "validation.qcHeld.tooltip",
                })}
                align="bottom"
                openOnHover
              >
                <Tag type="red" size="sm">
                  <FormattedMessage id="label.validation.review.qc.FAIL" />
                </Tag>
              </DefinitionTooltip>
            )}
            {row.priorityAlert && (
              <DefinitionTooltip
                definition={intl.formatMessage({
                  id: "label.delivery.validation.priorityTag.tooltip",
                })}
                align="bottom"
                openOnHover
              >
                <Tag type="magenta" size="sm" data-testid="priority-alert-tag">
                  <FormattedMessage id="label.delivery.validation.priorityTag" />
                </Tag>
              </DefinitionTooltip>
            )}
          </>
        );
      case "testName": {
        const unitsOnly = row.units ? row.units.split(" (")[0].trim() : "";
        return (
          <div className="sampleInfo" data-testid="sampleInfo">
            <br></br>
            {testName}
            {/* Releasing a reference laboratory's result is a different
                decision from releasing this laboratory's own bench work. */}
            {row.referredOut && (
              <Tag type="cyan" size="sm">
                <FormattedMessage id="label.results.referredOut" />
              </Tag>
            )}
            {unitsOnly && (
              <>
                <br></br>
                {unitsOnly}
              </>
            )}
            <br></br>
            {sampleType}
          </div>
        );
      }

      case "checkBeforeRelease": {
        const triage = triageByRowId.get(row.id);
        if (!triage) {
          return null;
        }
        const review = reviewStateOf(row);
        const needsReview =
          !review.blockedReason &&
          row.selfValidationBlocked !== true &&
          (triage.lane !== LANE_CLEAR || review.levels > 1);
        if (triage.chips.length === 0 && !needsReview && review.levels < 2) {
          return null;
        }
        return (
          <div
            style={{
              display: "flex",
              flexDirection: "column",
              alignItems: "flex-start",
              gap: "0.25rem",
            }}
          >
            {triage.chips.length > 0 && (
              <div
                data-testid={`check-before-release-${row.id}`}
                style={{ display: "flex", flexWrap: "wrap", gap: "0.25rem" }}
              >
                {triage.chips.map((chip) => (
                  <Tag
                    key={chip}
                    type="red"
                    size="sm"
                    renderIcon={WarningAltFilled}
                  >
                    <strong>
                      {intl.formatMessage({
                        id: `label.validation.signal.${chip}`,
                      })}
                    </strong>
                  </Tag>
                ))}
              </div>
            )}
            {review.levels > 1 && (
              <Tag
                type={review.finalLevel ? "purple" : "blue"}
                size="sm"
                data-testid={`review-level-${row.id}`}
              >
                <FormattedMessage
                  id="label.validation.review.level.tag"
                  values={{ level: review.level, levels: review.levels }}
                />
              </Tag>
            )}
            {needsReview && (
              <Button
                kind="ghost"
                size="sm"
                data-testid={`review-row-${row.id}`}
                aria-expanded={expandedRowIds.includes(row.id)}
                onClick={() => toggleExpanded(row.id)}
              >
                <FormattedMessage id="label.validation.review.action.review" />
              </Button>
            )}
          </div>
        );
      }

      case "pastNotes":
        return (
          <>
            <div className="note" style={{ whiteSpace: "pre-wrap" }}>
              {row.pastNotes?.replace(/<br\s*\/?>/gi, "\n")}
            </div>
          </>
        );

      case "uncertainty": {
        const uVal = row.expandedUncertainty;
        if (!uVal) return null;
        return (
          <span style={{ fontVariantNumeric: "tabular-nums" }}>
            <span
              style={{
                color: "var(--cds-text-secondary, #525252)",
                marginRight: "0.125rem",
              }}
            >
              {intl.formatMessage({ id: "results.uncertainty.value.prefix" })}
            </span>
            {uVal}
          </span>
        );
      }

      case "result": {
        const holdingStatus = getHoldingStatus(row);
        const holdingStyle = holdingStatus
          ? HOLDING_STATUS_STYLE[holdingStatus]
          : {};
        switch (row.resultType) {
          case "M":
          case "C": {
            const labelFor = (dictId) =>
              row.dictionaryResults?.find((result) => result.id == dictId)
                ?.value || dictId;
            let groups;
            try {
              groups = JSON.parse(row.multiSelectResultValues || "{}");
            } catch {
              groups = {};
            }
            const lines = Object.keys(groups)
              .sort((a, b) => Number(a) - Number(b))
              .map((k) =>
                groups[k].split(",").filter(Boolean).map(labelFor).join(", "),
              )
              .filter(Boolean);
            return (
              <div style={{ display: "flex", flexDirection: "column" }}>
                {lines.map((line, index) => (
                  <div key={index}>
                    {row.resultType === "C" ? `[ ${line} ]` : line}
                  </div>
                ))}
              </div>
            );
          }
          case "D":
            return (
              <div style={{ padding: "2px", ...holdingStyle }}>
                {
                  row.dictionaryResults.find(
                    (result) => result.id == row.result,
                  )?.value
                }
              </div>
            );
          default: {
            // OGC-1121: the row itself says whether the value is abnormal or
            // critical, not just the expanded review panel.
            const flag = flagFor(row, triageByRowId.get(row.id)?.signals);
            return (
              <div
                className={accentClass(flag)}
                style={{ padding: "2px", ...holdingStyle }}
                data-testid={`validation-result-${row.id}`}
              >
                <span
                  style={{ whiteSpace: "nowrap" }}
                  data-testid={`validation-result-value-${row.id}`}
                >
                  {row.displayResult ?? row.result}
                </span>
                <FlagChip flag={flag === "NORMAL" ? undefined : flag} />
              </div>
            );
          }
        }
      }

      default:
    }
    return row.result;
  };

  const hasRows = props.results?.resultList?.length > 0;
  // OGC-1226 (FR-13, FR-14c): after a search the bulk button stays on screen even
  // over an empty queue, disabled, so its explanation has somewhere to attach.
  const showBulkBar = hasRows || props.results?.searched === true;

  return (
    <>
      {showBulkBar && (
        <Grid style={{ marginTop: "20px" }} className="gridBoundary">
          <Column lg={7} md={8} sm={2}>
            {hasRows && (
              <>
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
                <Tag type="red" size="sm" style={{ marginLeft: "1rem" }}>
                  <FormattedMessage id="label.validation.review.qc.FAIL" />
                </Tag>
                <b>
                  {" "}
                  <FormattedMessage id="validation.legend.qcHeld" />
                </b>
              </>
            )}
          </Column>
          <Column
            lg={9}
            md={8}
            sm={4}
            style={{
              display: "flex",
              flexDirection: "column",
              alignItems: "flex-end",
              gap: "0.25rem",
            }}
          >
            <Button
              size="sm"
              data-testid="release-all-clear"
              disabled={!bulkAllowed || clearLaneRows.length === 0 || bulkBusy}
              onClick={() => openBulk("release")}
            >
              {intl.formatMessage(
                { id: "label.validation.bulk.releaseAllClear" },
                { count: clearLaneRows.length },
              )}
            </Button>
            {bulkAllowed && earlierRows.length > 0 && (
              <Button
                size="sm"
                kind="secondary"
                data-testid="sign-all-clear"
                disabled={bulkBusy}
                onClick={() => openBulk("sign")}
              >
                {signAllClearLabel()}
              </Button>
            )}
            {bulkReasons.length > 0 && (
              <div
                className="cds--label"
                data-testid="release-all-clear-why"
                style={{ textAlign: "right", maxWidth: "40rem" }}
              >
                {bulkReasons.map((reason) => (
                  <div
                    key={reason.key}
                    data-testid={`release-all-clear-why-${reason.key}`}
                  >
                    {bulkReasonText(reason)}
                  </div>
                ))}
              </div>
            )}
          </Column>
        </Grid>
      )}
      {bulkOpen && (
        <Modal
          open
          passiveModal
          size="lg"
          modalHeading={intl.formatMessage({
            id:
              bulkMode === "sign"
                ? "label.validation.bulk.headingSign"
                : "label.validation.bulk.heading",
          })}
          onRequestClose={() => setBulkOpen(false)}
        >
          <div data-testid="release-all-clear-modal">
            <p data-testid="release-all-clear-body">
              {intl.formatMessage(
                {
                  id:
                    bulkMode === "sign"
                      ? "label.validation.bulk.bodySign"
                      : "label.validation.bulk.bodyClear",
                },
                { count: bulkRows.length },
              )}
              {bulkEsigEnabled && (
                <>
                  {" "}
                  <span data-testid="release-all-clear-esig">
                    {intl.formatMessage({
                      id: "label.validation.bulk.bodyEsig",
                    })}
                  </span>
                </>
              )}
            </p>
            <p data-testid="release-all-clear-scope">
              {intl.formatMessage({ id: "label.validation.release.scope" })}
            </p>
            <table
              className="cds--data-table cds--data-table--sm"
              style={{ width: "100%", margin: "1rem 0" }}
              data-testid="release-all-clear-list"
            >
              <thead>
                <tr>
                  <th>
                    <FormattedMessage id="label.validation.bulk.column.accession" />
                  </th>
                  <th>
                    <FormattedMessage id="column.name.testName" />
                  </th>
                  <th>
                    <FormattedMessage id="column.name.result" />
                  </th>
                  <th>
                    <FormattedMessage id="column.name.normalRange" />
                  </th>
                </tr>
              </thead>
              <tbody>
                {bulkRows.map((row) => (
                  <tr
                    key={row.id}
                    data-testid={`release-all-clear-row-${row.id}`}
                  >
                    <td>
                      {configurationProperties.AccessionFormat === "ALPHANUM"
                        ? convertAlphaNumLabNumForDisplay(row.accessionNumber)
                        : row.accessionNumber}
                    </td>
                    <td>{row.testName}</td>
                    <td>{displayResult(row)}</td>
                    <td>{row.normalRange}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {bulkMode === "release" && !bulkQcAckSatisfied && (
              <p data-testid="release-all-clear-qc-hint">
                <FormattedMessage id="label.validation.review.release.qcAckFirst" />
              </p>
            )}
            <div style={{ display: "flex", gap: "0.5rem", marginTop: "1rem" }}>
              <span data-testid="release-all-clear-sign">
                <ESignatureButton
                  meaning={
                    bulkMode === "sign"
                      ? SignatureMeaning.REVIEWED
                      : SignatureMeaning.VALIDATED_AND_RELEASED
                  }
                  context={intl.formatMessage(
                    {
                      id:
                        bulkMode === "sign"
                          ? "esig.context.signAllClear"
                          : "esig.context.releaseAllClear",
                    },
                    {
                      count: bulkRows.length,
                      accession:
                        props.results?.accessionNumber ||
                        bulkRows[0]?.accessionNumber ||
                        "",
                    },
                  )}
                  recordType="VALIDATION_BATCH"
                  recordId={Number(bulkRows[0]?.analysisId) || 0}
                  onBeforeSign={handleBeforeSign}
                  onSign={
                    bulkMode === "sign"
                      ? handleSignAllClear
                      : handleReleaseAllClear
                  }
                  disabled={
                    bulkBusy ||
                    notePendingRowIds.length > 0 ||
                    bulkRows.length === 0 ||
                    (bulkMode === "release" && !bulkQcAckSatisfied)
                  }
                  size="sm"
                >
                  {bulkMode === "sign"
                    ? signAllClearLabel()
                    : intl.formatMessage(
                        { id: "label.validation.bulk.releaseAllClear" },
                        { count: clearLaneRows.length },
                      )}
                </ESignatureButton>
              </span>
              <Button
                kind="secondary"
                size="sm"
                onClick={() => setBulkOpen(false)}
                data-testid="release-all-clear-cancel"
              >
                <FormattedMessage id="label.validation.review.action.cancel" />
              </Button>
            </div>
          </div>
        </Modal>
      )}
      {triaged.length > 0 && (
        <div
          data-testid="validation-triage-filters"
          role="group"
          aria-label={intl.formatMessage({
            id: "label.validation.triage.filterLabel",
          })}
          style={{
            display: "flex",
            flexWrap: "wrap",
            gap: "0.5rem",
            alignItems: "center",
            margin: "1rem 0",
          }}
        >
          {FILTERS.map((filter) => (
            <Button
              key={filter}
              size="sm"
              kind={activeFilter === filter ? "primary" : "tertiary"}
              aria-pressed={activeFilter === filter}
              data-testid={`triage-filter-${filter}`}
              onClick={() => setActiveFilter(filter)}
            >
              {intl.formatMessage({ id: `label.validation.filter.${filter}` })}{" "}
              ({filterCounts[filter]})
            </Button>
          ))}
          <span
            data-testid="validation-lane-summary"
            style={{ marginLeft: "auto", display: "flex", gap: "0.25rem" }}
          >
            <Tag type="green" size="sm">
              {intl.formatMessage({ id: "label.validation.lane.clear" })}:{" "}
              {clearLaneCount}
            </Tag>
            <Tag type="gray" size="sm">
              {intl.formatMessage({ id: "label.validation.lane.needsReview" })}:{" "}
              {triaged.length - clearLaneCount}
            </Tag>
          </span>
        </div>
      )}
      {waitingCount > 0 && (
        <div
          data-testid="show-waiting-toggle"
          style={{ margin: "0 0 0.5rem 0" }}
        >
          <Toggle
            id="show-waiting-for-others"
            size="sm"
            labelText={intl.formatMessage(
              { id: "label.validation.review.showWaiting" },
              { count: waitingCount },
            )}
            hideLabel
            labelA={intl.formatMessage(
              { id: "label.validation.review.showWaiting" },
              { count: waitingCount },
            )}
            labelB={intl.formatMessage(
              { id: "label.validation.review.showWaiting" },
              { count: waitingCount },
            )}
            toggled={showWaiting}
            onToggle={(checked) => setShowWaiting(checked)}
          />
        </div>
      )}
      {showBulkBar && autoValidatedAccession && (
        <div
          data-testid="auto-validated-toggle"
          style={{ margin: "0 0 0.5rem 0" }}
        >
          <Toggle
            id="include-auto-validated"
            size="sm"
            hideLabel
            labelText={intl.formatMessage({
              id: "label.validation.autoValidated.toggle",
            })}
            labelA={intl.formatMessage({
              id: "label.validation.autoValidated.toggle",
            })}
            labelB={intl.formatMessage({
              id: "label.validation.autoValidated.toggle",
            })}
            toggled={includeAutoValidated}
            onToggle={(checked) => setIncludeAutoValidated(checked)}
          />
        </div>
      )}
      <>
        <>
          <>
            {arrows.show && <ServerPageArrows {...arrows} />}
            <DataTable
              data={visibleRows}
              columns={columns}
              isSortable
              expandableRows
              expandableRowExpanded={(row) => expandedRowIds.includes(row.id)}
              onRowExpandToggled={(expanded, row) =>
                setExpandedRowIds((ids) =>
                  expanded
                    ? ids.includes(row.id)
                      ? ids
                      : [...ids, row.id]
                    : ids.filter((id) => id !== row.id),
                )
              }
              expandableRowsComponent={ValidationReviewPanel}
              expandableRowsComponentProps={{
                rows: props.results?.resultList || [],
                triageByRowId,
                configurationProperties,
                qcAck: {
                  required: qcAckRequired,
                  labNumbers: qcFailuresAllNamed
                    ? qcFailureLabNumbers
                    : undefined,
                  satisfied: qcAckSatisfied,
                  beforeSign: handleBeforeSign,
                },
                onActionDone: handleRowActionDone,
                onNoteChange: handleRowNoteChange,
                onNotePendingChange: handleRowNotePendingChange,
                onStale: handleStale,
                onQcHold: handleQcHold,
              }}
            ></DataTable>
            <Pagination
              {...serverPaginationProps({
                paging: props.results?.paging,
                rowsOnPage: visibleRows.length,
                pageSize: props.serverPageSize,
                onPageRequest: (pageNumber) => props.loadPage?.(pageNumber),
                intl,
              })}
            />

            {qcAckRequired && (
              <div
                style={{
                  marginTop: "16px",
                  padding: "16px",
                  borderLeft: "4px solid #f1c21b",
                  background: "#fcf4d6",
                }}
              >
                <InlineNotification
                  kind="warning"
                  hideCloseButton
                  lowContrast
                  title={intl.formatMessage(
                    { id: "label.validation.qc.banner.title" },
                    { count: qcFailures.length },
                  )}
                  subtitle={intl.formatMessage({
                    id: "label.validation.qc.banner.subtitle",
                  })}
                />
                <h5 style={{ marginTop: "16px", marginBottom: "8px" }}>
                  <FormattedMessage id="label.validation.qc.failedSamples" />
                </h5>
                <table
                  className="cds--data-table cds--data-table--sm"
                  style={{ marginBottom: "16px", width: "100%" }}
                >
                  <thead>
                    <tr>
                      <th>
                        <FormattedMessage id="column.qc.accession" />
                      </th>
                      <th>
                        <FormattedMessage id="column.qc.type" />
                      </th>
                      <th>
                        <FormattedMessage id="column.qc.test" />
                      </th>
                      <th>
                        <FormattedMessage id="column.qc.result" />
                      </th>
                      <th>
                        <FormattedMessage id="column.qc.detail" />
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {qcFailures.map((f) => (
                      <tr key={f.analysisId}>
                        <td>
                          {configurationProperties.AccessionFormat ===
                          "ALPHANUM"
                            ? convertAlphaNumLabNumForDisplay(f.accessionNumber)
                            : f.accessionNumber}
                        </td>
                        <td>
                          <Tag size="sm" type="warm-gray">
                            {f.qcType}
                          </Tag>
                        </td>
                        <td>{f.testName}</td>
                        <td>{f.resultValue}</td>
                        <td>{f.qcEvaluationDetail}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                <h5 style={{ marginTop: "8px", marginBottom: "8px" }}>
                  <FormattedMessage id="label.validation.qc.ack.heading" />
                </h5>
                <Checkbox
                  id="qc-ack-checkbox"
                  labelText={intl.formatMessage({
                    id: "label.validation.qc.ack.checkbox",
                  })}
                  checked={qcAckChecked}
                  onChange={(_, { checked }) => setQcAckChecked(checked)}
                />
                <TextArea
                  id="qc-ack-justification"
                  labelText={intl.formatMessage({
                    id: "label.validation.qc.justification",
                  })}
                  placeholder={intl.formatMessage({
                    id: "placeholder.validation.qc.justification",
                  })}
                  value={qcJustification}
                  onChange={(e) => setQcJustification(e.target.value)}
                  maxLength={500}
                  rows={3}
                  style={{ marginTop: "8px" }}
                />
              </div>
            )}

            {includeAutoValidated && autoValidatedAccession && (
              <div
                data-testid="auto-validated-section"
                style={{ marginTop: "1rem" }}
              >
                <h5 style={{ marginBottom: "0.5rem" }}>
                  {intl.formatMessage(
                    { id: "label.validation.autoValidated.heading" },
                    { count: autoValidatedRows ? autoValidatedRows.length : 0 },
                  )}
                </h5>
                <span className="cds--label">
                  <FormattedMessage id="label.validation.autoValidated.hint" />
                </span>
                {autoValidatedRows && autoValidatedRows.length === 0 && (
                  <p data-testid="auto-validated-empty">
                    <FormattedMessage id="label.validation.autoValidated.empty" />
                  </p>
                )}
                {autoValidatedRows && autoValidatedRows.length > 0 && (
                  <table
                    className="cds--data-table cds--data-table--sm"
                    style={{ width: "100%" }}
                    data-testid="auto-validated-table"
                  >
                    <thead>
                      <tr>
                        <th>
                          <FormattedMessage id="label.validation.bulk.column.accession" />
                        </th>
                        <th>
                          <FormattedMessage id="column.name.testName" />
                        </th>
                        <th>
                          <FormattedMessage id="column.name.result" />
                        </th>
                        <th>
                          <FormattedMessage id="column.name.normalRange" />
                        </th>
                        <th>
                          <FormattedMessage id="label.validation.autoValidated.releasedOn" />
                        </th>
                        <th>
                          <FormattedMessage id="label.validation.autoValidated.savedBy" />
                        </th>
                        <th>
                          <FormattedMessage id="label.validation.autoValidated.rule" />
                        </th>
                        <th></th>
                      </tr>
                    </thead>
                    <tbody>
                      {autoValidatedRows.map((row, index) => (
                        <tr
                          key={`${row.analysisId}-${index}`}
                          data-testid={`auto-validated-row-${row.analysisId}`}
                        >
                          <td>
                            {configurationProperties.AccessionFormat ===
                            "ALPHANUM"
                              ? convertAlphaNumLabNumForDisplay(
                                  row.accessionNumber,
                                )
                              : row.accessionNumber}
                          </td>
                          <td>{row.testName}</td>
                          <td>{displayResult(row)}</td>
                          <td>{row.normalRange}</td>
                          <td>{row.autoReleasedAt || row.resultDate}</td>
                          <td>{row.autoReleasedBy}</td>
                          <td
                            data-testid={`auto-validated-rule-${row.analysisId}`}
                          >
                            {row.autoReleaseRule || (
                              <FormattedMessage id="label.validation.autoValidated.notRecorded" />
                            )}
                          </td>
                          <td>
                            <Tag size="sm" type="gray">
                              <FormattedMessage id="label.validation.autoValidated.tag" />
                            </Tag>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            )}
          </>
        </>
      </>
    </>
  );
};

export default Validation;
