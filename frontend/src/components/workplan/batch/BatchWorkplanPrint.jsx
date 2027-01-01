import React, { useEffect, useState } from "react";
import {
  Button,
  InlineLoading,
  InlineNotification,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@carbon/react";
import { Printer } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import { useParams } from "react-router-dom";
import {
  convertAlphaNumLabNumForDisplay,
  getFromOpenElisServer,
} from "../../utils/Utils";
import { BATCH_ENDPOINT, formatDateTime } from "./batchWorkplanUtils";
import WorkplanPrintTable, { WorkplanPrintLegend } from "./WorkplanPrintTable";
import "../wpStyle.css";

/**
 * The printable workplan of a released batch (OGC-427 FR-WG-002): what it runs
 * with, the QC it was released on and the NCE an override raised, then the
 * tests to run, laid out by the Workplan print settings (OGC-1807).
 *
 * OGC-1200 FR-I2: when the batch's run has planned positions, the tests are
 * printed in that order, numbered, with each blank, control and duplicate
 * place on its own marked line; otherwise in the batch's order. The tests and
 * the Print button wait for the run's places, so a quick print never comes
 * out unnumbered; places that fail to load are said to have failed.
 */
export default function BatchWorkplanPrint() {
  const intl = useIntl();
  const { id } = useParams();
  const [batch, setBatch] = useState(undefined);
  const [positions, setPositions] = useState(undefined);
  const runId = batch?.runId;

  useEffect(() => {
    getFromOpenElisServer(`${BATCH_ENDPOINT}/batches/${id}`, (body) =>
      setBatch(body && body.id ? body : null),
    );
  }, [id]);

  useEffect(() => {
    if (!runId) {
      return;
    }
    getFromOpenElisServer(`/rest/result-runs/${runId}/positions`, (res) =>
      setPositions(Array.isArray(res) ? res : null),
    );
  }, [runId]);

  if (batch === undefined) {
    return (
      <InlineLoading
        description={intl.formatMessage({ id: "loading.description" })}
      />
    );
  }
  if (batch === null) {
    return (
      <InlineNotification
        kind="error"
        hideCloseButton
        title={intl.formatMessage({ id: "workplan.batch.print.notFound" })}
      />
    );
  }

  const latestRelease = (batch.releases || [])[0];
  const releasedAt = latestRelease?.releasedAt;
  const releaseRows = (batch.releases || []).filter(
    (release) => release.releasedAt === releasedAt,
  );
  const ruleCodes = (lotId) =>
    (batch.qc?.lots || []).find((lot) => lot.controlLotId === lotId)
      ?.ruleCodes || [];
  const nceNumber = releaseRows.find((release) => release.nceNumber)?.nceNumber;
  const overrideReason = releaseRows.find(
    (release) => release.overrideReason,
  )?.overrideReason;
  const released =
    batch.status === "ACTIVE" ||
    batch.status === "COMPLETED" ||
    (batch.status === "ARCHIVED" && Boolean(batch.generatedAt));
  const items = batch.items || [];
  const placesLoading = Boolean(runId) && positions === undefined;
  const placesFailed = Boolean(runId) && positions === null;
  const plan = Array.isArray(positions) ? positions : [];
  const planned = plan.length > 0;
  const itemOf = new Map(items.map((item) => [String(item.analysisId), item]));
  const placedIds = new Set(
    plan
      .filter((line) => line.kind === "SAMPLE")
      .map((line) => line.analysisId),
  );
  const sheetRows = planned
    ? [
        ...plan.map((line) =>
          line.kind === "SAMPLE"
            ? {
                key: `p${line.id}`,
                place: line.position,
                item: itemOf.get(line.analysisId) || {
                  accessionNumber: line.accession,
                  testName: line.testName,
                },
              }
            : { key: `p${line.id}`, place: line.position, qc: line },
        ),
        ...items
          .filter((item) => !placedIds.has(String(item.analysisId)))
          .map((item) => ({ key: `i${item.analysisId}`, item })),
      ]
    : items.map((item) => ({ key: `i${item.analysisId}`, item }));
  const qcLabel = (line) => {
    const kind = intl.formatMessage({ id: `run.positions.kind.${line.kind}` });
    if (line.kind === "CONTROL" && line.controlLevel) {
      return `${kind}: ${intl.formatMessage({
        id: `admin.testCatalog.qcTargets.level.${line.controlLevel.toLowerCase()}`,
      })}`;
    }
    if (line.kind === "DUPLICATE") {
      const duplicate = line.parentAccession
        ? intl.formatMessage(
            { id: "run.qc.item.duplicateOf" },
            {
              accession: convertAlphaNumLabNumForDisplay(line.parentAccession),
            },
          )
        : `${kind}: ${intl.formatMessage({ id: "run.positions.technicianPicks" })}`;
      return line.aliquotNumber
        ? `${duplicate}, ${intl.formatMessage(
            { id: "run.positions.aliquot" },
            { number: convertAlphaNumLabNumForDisplay(line.aliquotNumber) },
          )}`
        : duplicate;
    }
    return kind;
  };

  const printRows = sheetRows.map(({ key, place, item, qc }) =>
    qc
      ? { rowKey: key, place, qc, qcLabel: qcLabel(qc) }
      : { ...item, rowKey: key, place },
  );

  return (
    <div className="batch-workplan-print" data-testid="batch-workplan-print">
      <div className="batch-workplan-print__actions">
        <Button
          size="sm"
          renderIcon={Printer}
          disabled={placesLoading}
          onClick={() => window.print()}
        >
          <FormattedMessage id="workplan.batch.print" />
        </Button>
      </div>
      {!released && (
        <InlineNotification
          kind="warning"
          hideCloseButton
          lowContrast
          title={intl.formatMessage({ id: "workplan.batch.print.notReleased" })}
        />
      )}
      <h2>
        <FormattedMessage id="workplan.batch.print.title" />
        {`: ${batch.name}`}
      </h2>
      <dl className="batch-workplan-print__facts">
        <dt>
          <FormattedMessage id="workplan.batch.print.date" />
        </dt>
        <dd>{formatDateTime(intl, batch.generatedAt || releasedAt)}</dd>
        <dt>
          <FormattedMessage id="workplan.batch.reagent" />
        </dt>
        <dd>{batch.reagentName || "-"}</dd>
        <dt>
          <FormattedMessage id="workplan.batch.reagentLot" />
        </dt>
        <dd>{batch.reagentLotNumber || "-"}</dd>
        <dt>
          <FormattedMessage id="workplan.batch.instrument" />
        </dt>
        <dd>
          {batch.instrumentName ||
            intl.formatMessage({ id: "workplan.batch.instrument.bench" })}
        </dd>
        <dt>
          <FormattedMessage id="workplan.batch.print.generatedBy" />
        </dt>
        <dd>{batch.generatedBy || latestRelease?.releasedBy || "-"}</dd>
        {nceNumber && (
          <>
            <dt>
              <FormattedMessage id="workplan.batch.print.nce" />
            </dt>
            <dd>{nceNumber}</dd>
          </>
        )}
        {overrideReason && (
          <>
            <dt>
              <FormattedMessage id="workplan.batch.print.overrideReason" />
            </dt>
            <dd>{overrideReason}</dd>
          </>
        )}
      </dl>

      <h3>
        <FormattedMessage id="workplan.batch.print.qc" />
      </h3>
      {releaseRows.length === 0 ? (
        <p data-testid="bench-qc-none">
          <FormattedMessage id="workplan.batch.print.qcNone" />
        </p>
      ) : (
        <Table size="sm">
          <TableHead>
            <TableRow>
              <TableHeader>
                <FormattedMessage id="workplan.batch.column.test" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="workplan.batch.qc.controlLot" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="workplan.batch.qc.statusColumn" />
              </TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {releaseRows.map((release) => (
              <TableRow key={release.controlLotId}>
                <TableCell>{release.testName}</TableCell>
                <TableCell>{release.lotNumber}</TableCell>
                <TableCell>
                  <FormattedMessage
                    id={`workplan.batch.qc.status.${release.qcStatus}`}
                  />
                  {ruleCodes(release.controlLotId).length > 0 &&
                    ` (${ruleCodes(release.controlLotId).join(", ")})`}
                  {release.overridden && (
                    <>
                      {" - "}
                      <FormattedMessage id="workplan.batch.print.overridden" />
                    </>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}

      <h3>
        <FormattedMessage
          id="workplan.batch.testsInBatch"
          values={{ count: batch.itemCount }}
        />
      </h3>
      {placesFailed && (
        <InlineNotification
          kind="warning"
          hideCloseButton
          lowContrast
          title={intl.formatMessage({
            id: "workplan.batch.print.placesFailed",
          })}
        />
      )}
      <WorkplanPrintLegend />
      {placesLoading ? (
        <InlineLoading
          description={intl.formatMessage({ id: "loading.description" })}
        />
      ) : (
        <WorkplanPrintTable showPlace={planned} rows={printRows} />
      )}
    </div>
  );
}
