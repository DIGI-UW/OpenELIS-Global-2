import React from "react";
import { Tag } from "@carbon/react";
import { useIntl } from "react-intl";

/**
 * Says an order was taken without a patient, and why: "No patient (EQA)" for an
 * EQA panel, otherwise "No patient" with the reason the user recorded. Results
 * on such an order cannot be evaluated against a sex- or age-scoped range, so
 * the screens that show the order and its results say so (OGC-1239).
 *
 * A manual decision saved without a reason stores its reason code as the
 * reason; that code is not shown as if someone had typed it.
 */
const NoPatientTag = ({ reasonCode, reason, size = "md" }) => {
  const intl = useIntl();
  const isEqa = reasonCode === "EQA";
  const label = intl.formatMessage({
    id: isEqa ? "order.noPatient.badge.eqa" : "order.noPatient.badge",
  });
  const detail =
    !isEqa && reason && reason !== reasonCode ? String(reason).trim() : "";
  return (
    <Tag type="purple" size={size} data-testid="no-patient-tag">
      {detail ? `${label}: ${detail}` : label}
    </Tag>
  );
};

export default NoPatientTag;
