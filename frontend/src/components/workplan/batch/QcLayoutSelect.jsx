import React, { useEffect, useState } from "react";
import { InlineNotification, Select, SelectItem } from "@carbon/react";
import { useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../utils/Utils";

export const qcLayoutOptionsUrl = (testId, testSectionId) => {
  if (!testId) return null;
  const params = new URLSearchParams({ testId });
  if (testSectionId) params.set("testSectionId", testSectionId);
  return `/rest/batch-workplans/qc-layouts?${params.toString()}`;
};

/**
 * OGC-1200 FR-I6: the QC layout a new batch of one test is laid out by. The
 * test's default layout is chosen until the technician picks another or none;
 * nothing renders when the test has no active layout. The value is the layout
 * id, or "" for the test's placement rules; {@code onChange} must be stable
 * (a state setter), since a new one reads the options again.
 */
export default function QcLayoutSelect({
  id,
  testId,
  testSectionId,
  value,
  onChange,
  size,
}) {
  const intl = useIntl();
  const url = qcLayoutOptionsUrl(testId, testSectionId);
  const [loaded, setLoaded] = useState({ url: null, options: [] });

  useEffect(() => {
    if (!url) {
      setLoaded({ url: null, options: [] });
      onChange("");
      return undefined;
    }
    let current = true;
    getFromOpenElisServer(url, (data) => {
      if (!current) return;
      const options = Array.isArray(data) ? data : [];
      setLoaded({ url, options });
      const preferred = options.find((option) => option.isDefault);
      onChange(preferred ? String(preferred.id) : "");
    });
    return () => {
      current = false;
    };
  }, [url, onChange]);

  const options = loaded.url === url ? loaded.options : [];

  if (options.length === 0) {
    return null;
  }
  const chosen = options.find((option) => String(option.id) === value);
  const missing = chosen ? chosen.missingRequired || [] : [];

  return (
    <div className="qcLayoutSelect" data-testid={`${id}-wrapper`}>
      <Select
        id={id}
        size={size}
        labelText={intl.formatMessage({ id: "workplan.batch.qcLayout.label" })}
        helperText={
          chosen
            ? intl.formatMessage(
                { id: "workplan.batch.qcLayout.helper" },
                { places: chosen.samplePlaces },
              )
            : undefined
        }
        value={value}
        onChange={(event) => onChange(event.target.value)}
      >
        <SelectItem
          value=""
          text={intl.formatMessage({ id: "workplan.batch.qcLayout.none" })}
        />
        {options.map((option) => (
          <SelectItem
            key={option.id}
            value={String(option.id)}
            text={intl.formatMessage(
              {
                id: option.isDefault
                  ? "workplan.batch.qcLayout.optionDefault"
                  : "workplan.batch.qcLayout.option",
              },
              {
                name: option.name,
                places: option.samplePlaces,
                capacity: option.capacity,
              },
            )}
          />
        ))}
      </Select>
      {missing.length > 0 && (
        <InlineNotification
          kind="warning"
          lowContrast
          hideCloseButton
          data-testid={`${id}-missing`}
          title={intl.formatMessage(
            { id: "workplan.batch.qcLayout.missing" },
            {
              kinds: missing
                .map((kind) =>
                  intl.formatMessage({
                    id: `workplan.batch.qcLayout.kind.${kind}`,
                  }),
                )
                .join(", "),
            },
          )}
        />
      )}
    </div>
  );
}
