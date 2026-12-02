import React from "react";
import { useIntl } from "react-intl";
import { Select, SelectItem, Stack, TextArea } from "@carbon/react";

const REASONS = ["NOT_REQUESTED", "REFERENCE_LAB", "REFERRED", "OTHER"];

export const astReasonComplete = (entry) =>
  !!entry?.reason &&
  (entry.reason !== "REFERENCE_LAB" || !!entry.organizationId) &&
  (entry.reason !== "OTHER" || !!entry.note?.trim());

export const astReasonPayload = (isolates, value) =>
  isolates.map(({ id }) => ({
    isolateId: id,
    reason: value[id].reason,
    organizationId:
      value[id].reason === "REFERENCE_LAB" ? value[id].organizationId : null,
    note: value[id].reason === "OTHER" ? value[id].note.trim() : null,
  }));

export default function ReleaseWithoutAstFields({
  isolates,
  labs,
  value,
  onChange,
}) {
  const intl = useIntl();
  const t = (id, values) =>
    intl.formatMessage(
      { id: `microbiology.release.astNotPerformed.${id}` },
      values,
    );
  const set = (id, patch) =>
    onChange({ ...value, [id]: { ...value[id], ...patch } });
  return (
    <Stack gap={5}>
      <h5>{t("heading")}</h5>
      {isolates.map((isolate) => {
        const entry = value[isolate.id] || {};
        return (
          <Stack gap={3} key={isolate.id}>
            <Select
              id={`ast-not-performed-${isolate.id}`}
              labelText={t("reason", { isolate: isolate.label })}
              value={entry.reason || ""}
              onChange={(e) => set(isolate.id, { reason: e.target.value })}
            >
              <SelectItem value="" text={t("choose")} />
              {REASONS.map((reason) => (
                <SelectItem
                  key={reason}
                  value={reason}
                  text={t(`reason.${reason}`)}
                />
              ))}
            </Select>
            {entry.reason === "REFERENCE_LAB" && (
              <Select
                id={`ast-not-performed-lab-${isolate.id}`}
                labelText={t("laboratory")}
                value={entry.organizationId || ""}
                onChange={(e) =>
                  set(isolate.id, { organizationId: e.target.value })
                }
              >
                <SelectItem value="" text={t("choose")} />
                {labs.map((lab) => (
                  <SelectItem key={lab.id} value={lab.id} text={lab.value} />
                ))}
              </Select>
            )}
            {entry.reason === "OTHER" && (
              <TextArea
                id={`ast-not-performed-note-${isolate.id}`}
                labelText={t("note")}
                maxCount={4000}
                enableCounter
                value={entry.note || ""}
                onChange={(e) => set(isolate.id, { note: e.target.value })}
              />
            )}
          </Stack>
        );
      })}
    </Stack>
  );
}
