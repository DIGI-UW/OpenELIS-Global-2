import React, { useContext } from "react";
import {
  Checkbox,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import config from "../../../config.json";
import { ConfigurationContext } from "../../layout/Layout";
import { convertAlphaNumLabNumForDisplay } from "../../utils/Utils";
import EQABadge from "../../eqa/EQABadge";

export const NONCONFORMING_ICON = `${config.serverBaseUrl}/images/nonconforming.gif`;

const isOn = (value) => String(value).toLowerCase() === "true";

/** A lab number's hyphens would let it wrap; a printout keeps it whole. */
const NO_WRAP = "workplan-print__nowrap";

/**
 * The three Workplan print settings (OGC-1807 FR-A6): the subject number in
 * place of the patient's name, the next visit date, and a blank Result column
 * for handwritten results. Each is off unless the site turned it on.
 */
export const workplanPrintSettings = (configurationProperties = {}) => ({
  subjectNumber: isOn(configurationProperties.SUBJECT_ON_WORKPLAN),
  nextVisit: isOn(configurationProperties.NEXT_VISIT_DATE_ON_WORKPLAN),
  results: isOn(configurationProperties.RESULTS_ON_WORKPLAN),
});

/**
 * The tests of a printed workplan, shared by the printed list and the batch
 * printout (OGC-1807). A removable table offers a Remove box per row; a removed
 * row is greyed on screen and left off the paper.
 *
 * With showPlace, the batch printout's planned run (OGC-1200 FR-I2) leads each
 * row with its place: a test row carries `place`, and a blank, control or
 * duplicate place is a row with `qc` (the position line) and `qcLabel`, printed
 * as its own marked line.
 */
export default function WorkplanPrintTable({
  rows,
  removable = false,
  removed = new Set(),
  onRemoveChange,
  showPlace = false,
}) {
  const intl = useIntl();
  const { configurationProperties = {} } =
    useContext(ConfigurationContext) || {};
  const settings = workplanPrintSettings(configurationProperties);
  const nonconformingLabel = intl.formatMessage({
    id: "result.nonconforming.item",
  });

  return (
    <Table size="sm" data-testid="workplan-print-table">
      <TableHead>
        <TableRow>
          {removable && (
            <TableHeader className="workplan-print__screen-only">
              <FormattedMessage id="label.button.remove" />
            </TableHeader>
          )}
          {showPlace && (
            <TableHeader>
              <FormattedMessage id="run.positions.column.position" />
            </TableHeader>
          )}
          <TableHeader className="workplan-print__marker">
            <span className="cds--visually-hidden">{nonconformingLabel}</span>
          </TableHeader>
          <TableHeader>
            <FormattedMessage id="workplan.batch.column.labNumber" />
          </TableHeader>
          <TableHeader>
            {settings.subjectNumber ? (
              <FormattedMessage id="patient.subject.number" />
            ) : (
              <FormattedMessage id="workplan.batch.column.patient" />
            )}
          </TableHeader>
          {settings.nextVisit && (
            <TableHeader>
              <FormattedMessage id="sample.entry.nextVisit.date" />
            </TableHeader>
          )}
          <TableHeader>
            <FormattedMessage id="workplan.batch.column.test" />
          </TableHeader>
          <TableHeader>
            <FormattedMessage id="workplan.batch.column.sampleType" />
          </TableHeader>
          <TableHeader>
            <FormattedMessage id="workplan.batch.column.priority" />
          </TableHeader>
          {settings.results && (
            <TableHeader className="batch-workplan-print__blank">
              <FormattedMessage id="workplan.batch.print.result" />
            </TableHeader>
          )}
        </TableRow>
      </TableHead>
      <TableBody>
        {rows.map((row) => {
          if (row.qc) {
            return (
              <TableRow
                key={row.rowKey}
                className="batch-workplan-print__qc"
                data-testid={`bench-row-${row.place}`}
              >
                {removable && (
                  <TableCell className="workplan-print__screen-only" />
                )}
                {showPlace && <TableCell>{row.place}</TableCell>}
                <TableCell className="workplan-print__marker" />
                <TableCell colSpan={settings.nextVisit ? 3 : 2}>
                  <strong>{row.qcLabel}</strong>
                </TableCell>
                <TableCell>{row.qc.testName}</TableCell>
                <TableCell />
                <TableCell />
                {settings.results && (
                  <TableCell className="batch-workplan-print__blank" />
                )}
              </TableRow>
            );
          }
          const isRemoved = removable && removed.has(row.analysisId);
          const placed = row.place !== undefined && row.place !== null;
          return (
            <TableRow
              key={row.rowKey ?? row.analysisId}
              data-testid={
                placed
                  ? `bench-row-${row.place}`
                  : `workplan-print-row-${row.analysisId}`
              }
              className={isRemoved ? "workplan-print__removed" : undefined}
            >
              {removable && (
                <TableCell className="workplan-print__screen-only">
                  <Checkbox
                    id={`workplan-print-remove-${row.analysisId}`}
                    hideLabel
                    labelText={intl.formatMessage(
                      { id: "workplan.print.list.remove" },
                      {
                        accessionNumber: convertAlphaNumLabNumForDisplay(
                          row.accessionNumber,
                        ),
                        testName: row.testName,
                      },
                    )}
                    checked={isRemoved}
                    onChange={(_, { checked }) =>
                      onRemoveChange(row.analysisId, checked)
                    }
                  />
                </TableCell>
              )}
              {showPlace && <TableCell>{placed ? row.place : ""}</TableCell>}
              <TableCell className="workplan-print__marker">
                {row.nonconforming && (
                  <img src={NONCONFORMING_ICON} alt={nonconformingLabel} />
                )}
              </TableCell>
              <TableCell className={NO_WRAP}>
                {convertAlphaNumLabNumForDisplay(row.accessionNumber)}
                {row.eqaSample && <EQABadge priority={row.eqaPriority} />}
              </TableCell>
              <TableCell>
                {settings.subjectNumber ? row.subjectNumber : row.patientName}
              </TableCell>
              {settings.nextVisit && <TableCell>{row.nextVisitDate}</TableCell>}
              <TableCell>{row.testName}</TableCell>
              <TableCell>{row.sampleType}</TableCell>
              <TableCell>
                {row.priority && (
                  <FormattedMessage id={`sample.priority.${row.priority}`} />
                )}
              </TableCell>
              {settings.results && (
                <TableCell className="batch-workplan-print__blank" />
              )}
            </TableRow>
          );
        })}
      </TableBody>
    </Table>
  );
}

/**
 * What the nonconforming marker means, and the count of tests going on the
 * paper when one is given, as the legacy workplan showed above its table.
 */
export function WorkplanPrintLegend({ total }) {
  const intl = useIntl();
  const nonconformingLabel = intl.formatMessage({
    id: "result.nonconforming.item",
  });
  return (
    <p className="workplan-print__legend" data-testid="workplan-print-legend">
      {total !== undefined && (
        <span data-testid="workplan-print-total">
          <FormattedMessage id="label.total.tests" /> = {total}
        </span>
      )}
      <span>
        <img src={NONCONFORMING_ICON} alt="" /> = {nonconformingLabel}
      </span>
    </p>
  );
}
