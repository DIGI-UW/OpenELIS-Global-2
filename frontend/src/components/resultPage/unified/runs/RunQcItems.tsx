import React from "react";
import { Tag } from "@carbon/react";
import { useIntl } from "react-intl";
import { runVerdictTagType } from "./runFormat";

export interface RunQcItemLine {
  id: number;
  kind: "BLANK" | "DUPLICATE";
  observed?: string | null;
  parentAccession?: string | null;
  evaluation: "PASS" | "FAIL" | "NOT_EVALUATED" | "BELOW_LOQ";
  detail?: string | null;
  operator?: string | null;
  recordedAt?: string | null;
  /** LAB: recorded on the run; FIELD: made at environmental order entry. */
  scope?: "LAB" | "FIELD" | null;
  /** The order a field item came with. */
  orderNumber?: string | null;
}

const FIELD_KIND_KEYS = {
  BLANK: "run.qc.kind.fieldBlank",
  DUPLICATE: "run.qc.kind.fieldDuplicate",
};

interface RunQcItemsProps {
  items?: RunQcItemLine[] | null;
  testIdPrefix?: string;
}

/**
 * OGC-1200 FR-C10, FR-C11: the blanks and duplicates a run recorded for a
 * test, each with what it came to, the same on the run, on the row and in
 * Validation. FR-C13: a field blank or duplicate whose result landed in the
 * run follows them, labelled with its order; it holds nothing on the run.
 */
const RunQcItems: React.FC<RunQcItemsProps> = ({
  items,
  testIdPrefix = "run-qc-item",
}) => {
  const intl = useIntl();
  if (!items || items.length === 0) {
    return null;
  }
  const labelOf = (item: RunQcItemLine) => {
    if (item.scope === "FIELD") {
      const kind = intl.formatMessage({ id: FIELD_KIND_KEYS[item.kind] });
      return item.orderNumber
        ? intl.formatMessage(
            { id: "run.qc.fromOrder" },
            { kind, orderNo: item.orderNumber },
          )
        : kind;
    }
    return item.kind === "DUPLICATE" && item.parentAccession
      ? intl.formatMessage(
          { id: "run.qc.item.duplicateOf" },
          { accession: item.parentAccession },
        )
      : intl.formatMessage({ id: `run.qc.item.${item.kind}` });
  };
  const keyOf = (item: RunQcItemLine) =>
    item.scope === "FIELD" ? `field-${item.id}` : `${item.id}`;
  return (
    <ul className="runQcControls">
      {items.map((item) => (
        <li key={keyOf(item)} data-testid={`${testIdPrefix}-${keyOf(item)}`}>
          <Tag
            type={runVerdictTagType(
              item.evaluation === "PASS" || item.evaluation === "FAIL"
                ? item.evaluation
                : null,
            )}
            size="sm"
          >
            {intl.formatMessage({
              id: `run.qc.item.evaluation.${item.evaluation}`,
            })}
          </Tag>{" "}
          {[labelOf(item), item.observed, item.detail, item.operator]
            .filter(Boolean)
            .join(" · ")}
        </li>
      ))}
    </ul>
  );
};

export default RunQcItems;
