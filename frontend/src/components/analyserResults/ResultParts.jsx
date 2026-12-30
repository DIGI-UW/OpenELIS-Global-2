import React from "react";
import { Tag } from "@carbon/react";
import { FormattedMessage } from "react-intl";
import InstrumentReported from "./InstrumentReported";

// One test on one tube; a row staged without a tube id counts as its accession's tube.
export const decisionKey = (row) =>
  row.testId
    ? `${row.sampleGroupingNumber}:${row.testId}:${row.instrumentSpecimenId || row.accessionNumber}`
    : `row:${row.id}`;

// Held for a decision the reviewer can make on the page, not for a mapping fix.
const reviewableHolds = ["awaiting_specimen", "awaiting_placement"];

// A read-only row that is not held is a copy waiting on the reading staged
// before it (OGC-1667); a decision on the test is that reading's, held or not.
export const reviewPriority = (row) =>
  !row.importIssueReason
    ? row.readOnly
      ? 0
      : 3
    : reviewableHolds.includes(row.importIssueReason)
      ? 2
      : 1;

// The row a message's other rows of a test show beneath: its row without a
// component, or, for a reading that carries only a call (not detected), its
// first row.
const mainRowsByMessage = (testRows) => {
  const mainRows = new Map();
  testRows.forEach((row) => {
    if (!row.deliveryReceiptId) {
      return;
    }
    const main = mainRows.get(row.deliveryReceiptId);
    if (!main || (!row.componentId && main.componentId)) {
      mainRows.set(row.deliveryReceiptId, row);
    }
  });
  return mainRows;
};

/**
 * Splits a page of staged results into tests. Each reading of a test is a row
 * of its own: a message's main row, with the components that message carried
 * beneath it. The reading the reviewer can act on first heads the test and
 * carries its decision, so a later reading waiting on it as a read-only copy
 * never takes the decision away, whichever of the two carries a number. A
 * component of no known message shows beneath the head.
 */
export const groupTestParts = (rows) => {
  const rowsByTest = new Map();
  rows.forEach((row) => {
    const key = decisionKey(row);
    rowsByTest.set(key, [...(rowsByTest.get(key) || []), row]);
  });
  const headIdByKey = new Map();
  const partsByHeadId = new Map();
  const partIds = new Set();
  rowsByTest.forEach((testRows, key) => {
    const mainRows = mainRowsByMessage(testRows);
    const readings = testRows.filter(
      (row) => !row.componentId || mainRows.get(row.deliveryReceiptId) === row,
    );
    const head = (readings.length ? readings : testRows).reduce((best, row) =>
      reviewPriority(row) > reviewPriority(best) ||
      (reviewPriority(row) === reviewPriority(best) &&
        !row.componentId &&
        best.componentId)
        ? row
        : best,
    );
    const readingOf = (part) => mainRows.get(part.deliveryReceiptId) ?? head;
    headIdByKey.set(key, head.id);
    partsByHeadId.set(head.id, []);
    testRows
      .filter((row) => row !== head && !readings.includes(row))
      .forEach((part) => {
        const owner = readingOf(part).id;
        partsByHeadId.set(owner, [...(partsByHeadId.get(owner) ?? []), part]);
        partIds.add(part.id);
      });
  });
  return {
    headIdByKey,
    decisionHeadIds: new Set(headIdByKey.values()),
    partsByHeadId,
    partIds,
  };
};

const partValue = (part) =>
  part.dictionaryResultList?.find((option) => option.id == part.result)
    ?.displayValue ?? part.result;

/**
 * A test's parts beneath its main result, read-only. A part held for a fix made
 * elsewhere shows through {@code renderHeld}, with the same actions as a held
 * row of its own. What the instrument reported about a part is left out when
 * it is what it reported about the test ({@code sameAs}).
 */
const sameInstrument = (part, head) =>
  Boolean(head) &&
  ["instrumentFlags", "assayName", "assayVersion", "instrumentOperator"].every(
    (field) => (part[field] || "") === (head[field] || ""),
  );

const ResultParts = ({ headId, parts, renderHeld, sameAs }) => {
  if (parts.length === 0) {
    return null;
  }
  return (
    <ul className="resultParts" data-testid={`result-parts-${headId}`}>
      {parts.map((part) => (
        <li key={part.id}>
          <span className="resultParts__label">
            {part.componentLabel || part.testName}
          </span>{" "}
          <div className="resultParts__value">
            {renderHeld &&
            part.importIssueReason &&
            !reviewableHolds.includes(part.importIssueReason) ? (
              renderHeld(part)
            ) : (
              <>
                <strong>{partValue(part)}</strong>
                {part.importIssueReason && (
                  <>
                    {" "}
                    <Tag type="warm-gray" size="sm">
                      <FormattedMessage id="analyzer.results.held.tag" />
                    </Tag>
                  </>
                )}
              </>
            )}
            {!sameInstrument(part, sameAs) && <InstrumentReported row={part} />}
          </div>
        </li>
      ))}
    </ul>
  );
};

export default ResultParts;
