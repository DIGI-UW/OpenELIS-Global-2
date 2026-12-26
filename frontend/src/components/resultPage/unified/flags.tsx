import React from "react";
import { Tag } from "@carbon/react";
import { FormattedMessage } from "react-intl";
import {
  ArrowDown,
  ArrowUp,
  CheckmarkFilled,
  WarningAltFilled,
  WarningFilled,
  MisuseOutline,
} from "@carbon/icons-react";
// icon type for the range status map (#2895)
import type { CarbonIconType } from "@carbon/icons-react";
import { normalizeScientificNotation } from "../scientificNotation";

/**
 * OGC-1022 (R3, FR-L1) — result flags as leading icon + Carbon Tag + bold text
 * at WCAG 2.2 AA, never background tint alone. The flag itself is computed
 * server-side (TestResultItem.resultFlag) against the patient-conditional
 * result limit.
 */
export type ResultFlag = "NORMAL" | "ABNORMAL" | "CRITICAL" | "INVALID";

export const isResultFlag = (value: unknown): value is ResultFlag =>
  value === "NORMAL" ||
  value === "ABNORMAL" ||
  value === "CRITICAL" ||
  value === "INVALID";

const FLAG_META: Record<
  ResultFlag,
  { Icon: React.ComponentType<{ size?: number }>; labelKey: string }
> = {
  NORMAL: { Icon: CheckmarkFilled, labelKey: "label.results.flag.normal" },
  ABNORMAL: {
    Icon: WarningAltFilled,
    labelKey: "label.results.flag.abnormal",
  },
  CRITICAL: { Icon: WarningFilled, labelKey: "label.results.flag.critical" },
  INVALID: { Icon: MisuseOutline, labelKey: "label.results.flag.invalid" },
};

export const FlagChip: React.FC<{ flag?: unknown }> = ({ flag }) => {
  if (!isResultFlag(flag)) {
    return null;
  }
  const { Icon, labelKey } = FLAG_META[flag];
  return (
    <Tag
      size="sm"
      type="gray"
      className={`unifiedFlagTag unifiedFlagTag--${flag.toLowerCase()}`}
      data-testid={`flag-${flag}`}
    >
      <Icon size={12} />
      <FormattedMessage id={labelKey} />
    </Tag>
  );
};

/** css modifier for the value cell's left accent bar (FR-L1 scannability). */
export const accentClass = (flag?: unknown): string =>
  isResultFlag(flag)
    ? `unifiedValueAccent unifiedValueAccent--${flag.toLowerCase()}`
    : "unifiedValueAccent";

// range status (#2895): High/Low/Normal from the reference range, kept apart from the flag
export type RangeStatus = "HIGH" | "LOW" | "NORMAL";

// a blank or non-numeric bound is "missing", never zero
const toNumber = (value: unknown): number => {
  if (typeof value === "number") {
    return value;
  }
  if (typeof value !== "string" || !value.trim()) {
    return NaN;
  }
  return Number(value.trim());
};

// null means no status: not numeric, no usable range, or a qualified value that cannot be placed
export const rangeStatusFor = (
  row: Record<string, unknown>,
): RangeStatus | null => {
  if (row.resultType !== "N" || row.rangeNotAppliedReason) {
    return null;
  }
  const raw = String(row.resultValue ?? "").trim();
  const qualifier = (raw.match(/^(<=|>=|<|>)/) || [""])[0];
  const value = toNumber(
    normalizeScientificNotation(raw.slice(qualifier.length).trim()),
  );
  if (!Number.isFinite(value)) {
    return null;
  }
  const low = toNumber(row.lowerNormalRange);
  const high = toNumber(row.upperNormalRange);
  const hasLow = Number.isFinite(low);
  // the server sends an open bound as 0, so 5/0 has no upper bound (as in the result flag)
  const hasHigh = Number.isFinite(high) && !(high === 0 && hasLow && low > 0);
  // an unset range (no bounds, or equal bounds such as 0/0) says nothing
  if (!hasLow && !hasHigh) {
    return null;
  }
  if (hasLow && hasHigh && low >= high) {
    return null;
  }
  // ">x" is High only when x already reaches the upper bound; "<x" is Low only at or under the lower bound.
  // ">=x" and "<=x" may be x itself, so x must lie beyond the bound.
  if (qualifier === ">") {
    return hasHigh && value >= high ? "HIGH" : null;
  }
  if (qualifier === ">=") {
    return hasHigh && value > high ? "HIGH" : null;
  }
  if (qualifier === "<") {
    return hasLow && value <= low ? "LOW" : null;
  }
  if (qualifier === "<=") {
    return hasLow && value < low ? "LOW" : null;
  }
  if (hasLow && value < low) {
    return "LOW";
  }
  if (hasHigh && value > high) {
    return "HIGH";
  }
  return "NORMAL";
};

// range status (#2895): icon + text + colour, never colour alone
const RANGE_STATUS_META: Record<
  RangeStatus,
  {
    // Carbon's own icon type, so no new type errors (#2895)
    Icon: CarbonIconType;
    labelKey: string;
    type: "red" | "blue" | "green";
  }
> = {
  HIGH: {
    Icon: ArrowUp,
    labelKey: "label.results.rangeStatus.high",
    type: "red",
  },
  LOW: {
    Icon: ArrowDown,
    labelKey: "label.results.rangeStatus.low",
    type: "blue",
  },
  NORMAL: {
    Icon: CheckmarkFilled,
    labelKey: "label.results.rangeStatus.normal",
    type: "green",
  },
};

export const RangeStatusChip: React.FC<{ status?: RangeStatus | null }> = ({
  status,
}) => {
  if (!status) {
    return null;
  }
  const { Icon, labelKey, type } = RANGE_STATUS_META[status];
  return (
    <Tag size="sm" type={type} data-testid={`range-status-${status}`}>
      <Icon size={12} />
      <FormattedMessage id={labelKey} />
    </Tag>
  );
};
