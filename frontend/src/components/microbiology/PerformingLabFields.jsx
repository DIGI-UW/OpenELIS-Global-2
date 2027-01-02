import React from "react";
import { Select, SelectItem, TextInput } from "@carbon/react";
import { useIntl } from "react-intl";

export const performingLab = (value) => ({
  performingLabId: value?.performingLabId || "",
  referenceLabNumber: value?.referenceLabNumber || "",
});

export default function PerformingLabFields({
  id,
  labs = [],
  value,
  onChange,
}) {
  const intl = useIntl();
  const t = (id) => intl.formatMessage({ id });
  const labId = value?.performingLabId || "";
  return (
    <>
      <Select
        id={`${id}-performingLabId`}
        labelText={t("order.tests.testedElsewhere.lab")}
        value={labId}
        onChange={(e) =>
          onChange({ performingLabId: e.target.value, referenceLabNumber: "" })
        }
      >
        <SelectItem value="" text={t("label.locations.thisLab.title")} />
        {labId && !labs.some((lab) => lab.id === labId) && (
          <SelectItem
            value={labId}
            text={t("microbiology.performingLab.notListed")}
          />
        )}
        {labs.map((lab) => (
          <SelectItem key={lab.id} value={lab.id} text={lab.value} />
        ))}
      </Select>
      {labId && (
        <TextInput
          id={`${id}-referenceLabNumber`}
          labelText={t("microbiology.performingLab.number")}
          maxLength={80}
          value={value?.referenceLabNumber || ""}
          onChange={(e) =>
            onChange({
              performingLabId: labId,
              referenceLabNumber: e.target.value,
            })
          }
        />
      )}
    </>
  );
}
