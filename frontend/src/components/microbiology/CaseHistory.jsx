import { useLabTimestamp } from "./MicrobiologyTime";
import React from "react";
import {
  Accordion,
  AccordionItem,
  Table,
  TableContainer,
  TableHead,
  TableBody,
  TableRow,
  TableHeader,
  TableCell,
} from "@carbon/react";
import { useIntl } from "react-intl";
import {
  culturePurposeLabel,
  formatMicrobiologyEnum,
} from "./MicrobiologyLabels";

export default function CaseHistory({ activities, purposes, open = false }) {
  const intl = useIntl();
  const labTimestamp = useLabTimestamp();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const performedAt = (lab) => {
    const name = lab?.performingLabName ?? lab?.performingLabId;
    if (!name) return null;
    return lab.referenceLabNumber
      ? t("microbiology.m6.performedAtNumber", {
          lab: name,
          number: lab.referenceLabNumber,
        })
      : t("microbiology.m6.performedAt", { lab: name });
  };
  const structured = (activity) => {
    try {
      return JSON.parse(activity.structuredData) ?? {};
    } catch {
      return {};
    }
  };
  const note = (activity) => {
    if (activity.activityType === "REFERRAL_DISCREPANCY") {
      const { isolateLabel, organism, agents } = JSON.parse(
        activity.structuredData,
      );
      const flags = agents.map(({ agent, grade }) =>
        t("microbiology.case.history.discrepancyAgent", {
          agent,
          grade: t(`microbiology.isolateWorkspace.grade.${grade}`),
        }),
      );
      if (organism)
        flags.unshift(
          t(`microbiology.isolateWorkspace.discrepancy.${organism}`),
        );
      return `${isolateLabel}: ${flags.join(", ")}`;
    }
    if (
      [
        "CULTURE_PURPOSE_CHANGED",
        "REPLICATES_CHANGED",
        "PROGRAM_CHANGED_REEXPORT_REQUIRED",
      ].includes(activity.activityType)
    ) {
      try {
        const data = JSON.parse(activity.structuredData || "{}");
        if (data.after !== undefined) {
          const purpose = activity.activityType === "CULTURE_PURPOSE_CHANGED";
          return t("microbiology.case.history.change", {
            before: purpose
              ? culturePurposeLabel(intl, data.before, purposes)
              : (data.before ?? t("not.available")),
            after: purpose
              ? culturePurposeLabel(intl, data.after, purposes)
              : (data.after ?? t("not.available")),
          });
        }
      } catch {
        return activity.note;
      }
    }
    const data = structured(activity);
    if (activity.activityType === "PERFORMING_LAB_CHANGED") {
      const { label, before, after } = data.data ?? data;
      const here = t("label.locations.thisLab.title");
      const change = t("microbiology.case.history.change", {
        before: performedAt(before) ?? here,
        after: performedAt(after) ?? here,
      });
      return label ? `${label}: ${change}` : change;
    }
    const lab = performedAt(data.data ?? data);
    return lab
      ? [activity.note, lab].filter(Boolean).join(" · ")
      : activity.note;
  };
  // i18n-keys: microbiology.case.purpose.*
  return (
    <Accordion>
      <AccordionItem open={open} title={t("microbiology.case.timeline")}>
        <TableContainer>
          <Table aria-label={t("microbiology.case.timeline")}>
            <TableHead>
              <TableRow>
                {["date", "author", "note"].map((key) => (
                  <TableHeader key={key}>
                    {t(`microbiology.testing.${key}`)}
                  </TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {activities.map((activity) => (
                <TableRow key={activity.id}>
                  <TableCell>{labTimestamp(activity.occurredAt)}</TableCell>
                  <TableCell>
                    {activity.performedByDisplay || t("not.available")}
                  </TableCell>
                  <TableCell>
                    {formatMicrobiologyEnum(activity.activityType, intl)}
                    {note(activity) ? `: ${note(activity)}` : ""}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      </AccordionItem>
    </Accordion>
  );
}
