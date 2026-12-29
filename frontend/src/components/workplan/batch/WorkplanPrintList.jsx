import React, { useEffect, useMemo, useState } from "react";
import { Button, InlineLoading, InlineNotification } from "@carbon/react";
import { ArrowLeft, Printer } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import { useHistory, useLocation } from "react-router-dom";
import { getFromOpenElisServer } from "../../utils/Utils";
import { labNow } from "../../utils/labClock";
import {
  BATCH_ENDPOINT,
  formatDateTime,
  loadPrintRows,
  printListQuery,
} from "./batchWorkplanUtils";
import WorkplanPrintTable, { WorkplanPrintLegend } from "./WorkplanPrintTable";
import "../wpStyle.css";

const fetchPendingPage = (params) =>
  new Promise((resolve) =>
    getFromOpenElisServer(
      `${BATCH_ENDPOINT}/pending-tests/page?${params.toString()}`,
      resolve,
    ),
  );

/**
 * A printed workplan with no batch (OGC-1807 FR-A1..A5): the tests chosen in
 * Pending Tests, or every test its filters keep, with no reagent lot or QC
 * step. The technician can take rows off before printing; the total counts
 * what goes on the paper. A printed list is not a run: results entered from it
 * are runs of one.
 */
export default function WorkplanPrintList() {
  const location = useLocation();
  const query = useMemo(
    () => printListQuery(location.search).toString(),
    [location.search],
  );
  const chosenIds = location.state?.analysisIds;
  const chosenKey = Array.isArray(chosenIds) ? chosenIds.join(",") : "";
  return (
    <PrintList
      key={`${query}|${chosenKey}`}
      query={query}
      chosenKey={chosenKey}
    />
  );
}

/** One printed list; a new address mounts a new one, rows and removals reset. */
function PrintList({ query, chosenKey }) {
  const intl = useIntl();
  const history = useHistory();
  const [rows, setRows] = useState(undefined);
  const [removed, setRemoved] = useState(() => new Set());
  const [printedAt] = useState(() => labNow());

  useEffect(() => {
    let current = true;
    loadPrintRows(
      query,
      chosenKey ? chosenKey.split(",") : [],
      fetchPendingPage,
      () => current,
    ).then((loaded) => {
      if (current) setRows(loaded);
    });
    return () => {
      current = false;
    };
  }, [query, chosenKey]);

  const setRemovedRow = (analysisId, isRemoved) =>
    setRemoved((previous) => {
      const next = new Set(previous);
      if (isRemoved) next.add(analysisId);
      else next.delete(analysisId);
      return next;
    });

  const back = () =>
    history.push({ pathname: "/Workplan", search: query ? `?${query}` : "" });

  const toPrint = rows
    ? rows.filter((row) => !removed.has(row.analysisId))
    : [];

  return (
    <div className="batch-workplan-print" data-testid="workplan-print-list">
      <div className="batch-workplan-print__actions workplan-print__toolbar">
        <Button kind="ghost" size="sm" renderIcon={ArrowLeft} onClick={back}>
          <FormattedMessage id="workplan.print.list.back" />
        </Button>
        <Button
          size="sm"
          renderIcon={Printer}
          disabled={toPrint.length === 0}
          onClick={() => window.print()}
        >
          <FormattedMessage id="workplan.batch.print" />
        </Button>
      </div>
      <h2>
        <FormattedMessage id="workplan.batch.print.title" />
      </h2>
      <dl className="batch-workplan-print__facts">
        <dt>
          <FormattedMessage id="workplan.batch.print.date" />
        </dt>
        <dd>{formatDateTime(intl, printedAt)}</dd>
      </dl>
      {rows === undefined && (
        <InlineLoading
          description={intl.formatMessage({ id: "loading.description" })}
        />
      )}
      {rows === null && (
        <InlineNotification
          kind="error"
          hideCloseButton
          title={intl.formatMessage({ id: "workplan.print.list.loadFailed" })}
        />
      )}
      {rows && rows.length === 0 && (
        <p className="batch-workplan__muted">
          <FormattedMessage id="workplan.print.list.empty" />
        </p>
      )}
      {rows && rows.length > 0 && (
        <>
          <WorkplanPrintLegend total={toPrint.length} />
          <WorkplanPrintTable
            rows={rows}
            removable
            removed={removed}
            onRemoveChange={setRemovedRow}
          />
        </>
      )}
    </div>
  );
}
