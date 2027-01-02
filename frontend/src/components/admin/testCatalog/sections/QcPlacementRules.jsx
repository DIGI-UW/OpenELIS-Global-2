import React from "react";
import {
  Checkbox,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  Stack,
  TextInput,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { PREVIEW_BATCH_SIZE, placementPreview } from "./qcPlacement";

const LEVELS = ["LOW", "NORMAL", "HIGH"];

const toCount = (text) => (text === "" ? 0 : Number(text));
const toInterval = (text) => (text === "" ? null : Number(text));

/**
 * OGC-1200 FR-I1: where the next workplan batch of the test places its blanks,
 * controls and duplicates, with a line saying what a 40-sample batch comes to.
 * Every rule is optional; empty rules place nothing and the batch keeps its
 * sample order.
 */
const QcPlacementRules = ({ rules, onChange }) => {
  const intl = useIntl();
  const levelName = (level) =>
    intl.formatMessage({
      id: `admin.testCatalog.qcTargets.level.${level.toLowerCase()}`,
    });
  const set = (field, value) => onChange({ ...rules, [field]: value });
  const toggleLevel = (field, level, checked) =>
    set(
      field,
      LEVELS.filter((each) =>
        each === level ? checked : rules[field].includes(each),
      ),
    );
  const preview = placementPreview(rules, PREVIEW_BATCH_SIZE);
  const levelList = (levels) =>
    levels.length === 0
      ? intl.formatMessage({ id: "admin.testCatalog.qc.placement.none" })
      : levels.map(levelName).join(", ");

  return (
    <Stack gap={4} data-testid="qc-placement">
      <h4>
        <FormattedMessage id="admin.testCatalog.qc.placement.title" />
      </h4>
      <p>
        <FormattedMessage id="admin.testCatalog.qc.placement.help" />
      </p>

      <fieldset className="cds--fieldset">
        <legend className="cds--label">
          <FormattedMessage id="admin.testCatalog.qc.placement.blanks" />
        </legend>
        <Stack orientation="horizontal" gap={5}>
          <TextInput
            id="qc-placement-blanks-start"
            data-testid="qc-placement-blanks-start"
            type="number"
            min={0}
            labelText={intl.formatMessage({
              id: "admin.testCatalog.qc.placement.blanksAtStart",
            })}
            value={String(rules.blanksAtStart ?? 0)}
            onChange={(event) =>
              set("blanksAtStart", toCount(event.target.value))
            }
          />
          <TextInput
            id="qc-placement-blank-every"
            data-testid="qc-placement-blank-every"
            type="number"
            min={1}
            labelText={intl.formatMessage({
              id: "admin.testCatalog.qc.placement.blankEvery",
            })}
            helperText={intl.formatMessage({
              id: "admin.testCatalog.qc.placement.everyHelp",
            })}
            value={rules.blankEvery ?? ""}
            onChange={(event) =>
              set("blankEvery", toInterval(event.target.value))
            }
          />
        </Stack>
      </fieldset>

      <fieldset className="cds--fieldset">
        <legend className="cds--label">
          <FormattedMessage id="admin.testCatalog.qc.placement.controls" />
        </legend>
        <Stack gap={4}>
          {[
            ["controlsAtStart", "admin.testCatalog.qc.placement.atStart"],
            ["controlsAtEnd", "admin.testCatalog.qc.placement.atEnd"],
          ].map(([field, label]) => (
            <div key={field} data-testid={`qc-placement-${field}`}>
              <p className="cds--label">
                <FormattedMessage id={label} />
              </p>
              <Stack orientation="horizontal" gap={5}>
                {LEVELS.map((level) => (
                  <Checkbox
                    key={level}
                    id={`qc-placement-${field}-${level}`}
                    labelText={levelName(level)}
                    checked={rules[field].includes(level)}
                    onChange={(_, { checked }) =>
                      toggleLevel(field, level, checked)
                    }
                  />
                ))}
              </Stack>
            </div>
          ))}
          <Stack orientation="horizontal" gap={5}>
            <Select
              id="qc-placement-control-level"
              data-testid="qc-placement-control-level"
              labelText={intl.formatMessage({
                id: "admin.testCatalog.qc.placement.controlEveryLevel",
              })}
              value={rules.controlEveryLevel || ""}
              onChange={(event) =>
                set("controlEveryLevel", event.target.value || null)
              }
            >
              <SelectItem
                value=""
                text={intl.formatMessage({
                  id: "admin.testCatalog.qc.placement.none",
                })}
              />
              {LEVELS.map((level) => (
                <SelectItem key={level} value={level} text={levelName(level)} />
              ))}
            </Select>
            <TextInput
              id="qc-placement-control-every"
              data-testid="qc-placement-control-every"
              type="number"
              min={1}
              labelText={intl.formatMessage({
                id: "admin.testCatalog.qc.placement.controlEvery",
              })}
              helperText={intl.formatMessage({
                id: "admin.testCatalog.qc.placement.everyHelp",
              })}
              value={rules.controlEvery ?? ""}
              onChange={(event) =>
                set("controlEvery", toInterval(event.target.value))
              }
            />
          </Stack>
        </Stack>
      </fieldset>

      <fieldset className="cds--fieldset">
        <legend className="cds--label">
          <FormattedMessage id="admin.testCatalog.qc.placement.duplicates" />
        </legend>
        <Stack orientation="horizontal" gap={5}>
          <TextInput
            id="qc-placement-duplicate-every"
            data-testid="qc-placement-duplicate-every"
            type="number"
            min={1}
            labelText={intl.formatMessage({
              id: "admin.testCatalog.qc.placement.duplicateEvery",
            })}
            helperText={intl.formatMessage({
              id: "admin.testCatalog.qc.placement.everyHelp",
            })}
            value={rules.duplicateEvery ?? ""}
            onChange={(event) =>
              set("duplicateEvery", toInterval(event.target.value))
            }
          />
          <RadioButtonGroup
            legendText={intl.formatMessage({
              id: "admin.testCatalog.qc.placement.duplicatePick",
            })}
            name="qc-placement-duplicate-pick"
            valueSelected={rules.duplicatePick || "EVERY_NTH"}
            onChange={(value) => set("duplicatePick", value)}
          >
            <RadioButton
              id="qc-placement-pick-every"
              value="EVERY_NTH"
              labelText={intl.formatMessage({
                id: "admin.testCatalog.qc.placement.pickEvery",
              })}
            />
            <RadioButton
              id="qc-placement-pick-technician"
              value="TECHNICIAN"
              labelText={intl.formatMessage({
                id: "admin.testCatalog.qc.placement.pickTechnician",
              })}
            />
          </RadioButtonGroup>
        </Stack>
      </fieldset>

      <p className="cds--form__helper-text" data-testid="qc-placement-preview">
        {preview.positions === 0 ? (
          <FormattedMessage id="admin.testCatalog.qc.placement.previewNone" />
        ) : (
          <FormattedMessage
            id="admin.testCatalog.qc.placement.preview"
            values={{
              samples: PREVIEW_BATCH_SIZE,
              blanks: preview.blanks,
              start: levelList(rules.controlsAtStart),
              end: levelList(rules.controlsAtEnd),
              controls: preview.controls,
              duplicates: preview.duplicates,
              positions: preview.positions,
            }}
          />
        )}
      </p>
    </Stack>
  );
};

export default QcPlacementRules;
