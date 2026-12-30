import React, { useCallback, useEffect, useState } from "react";
import {
  Button,
  InlineLoading,
  InlineNotification,
  RadioButton,
  RadioButtonGroup,
  Stack,
  Tile,
  Toggle,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  ENV_LAYOUT,
  PAGE_NUMBERS,
  PAPER_SIZE,
  PRINT_DEFAULTS,
  loadPrintDefaults,
  saveSetting,
} from "./printSettings";

const PAPER_LABELS = {
  Letter: "admin.reports.defaults.paperSize.letter",
  A4: "admin.reports.defaults.paperSize.a4",
};

const LAYOUT_LABELS = {
  Table: "admin.reports.defaults.envLayout.table",
  List: "admin.reports.defaults.envLayout.list",
};

const SETTING_LABELS = {
  [PAPER_SIZE]: "admin.reports.defaults.paperSize",
  [PAGE_NUMBERS]: "admin.reports.defaults.pageNumbers",
  [ENV_LAYOUT]: "admin.reports.defaults.envLayout",
};

/** The message for a refused default, alone and after others were saved. */
const FAILURE_MESSAGES = {
  stale: ["resultSettings.stale", "resultSettings.stalePartial"],
  refused: ["resultSettings.refused", "resultSettings.refusedPartial"],
  failed: ["resultSettings.saveFailed", "resultSettings.savePartial"],
};

/**
 * The draft less the defaults saved with the value still in it, and less the
 * one someone else changed meanwhile, which the stored value replaces.
 */
const withoutSaved = (draft, saved, replaced) => {
  const rest = { ...draft };
  saved.forEach(({ name, value }) => {
    if (rest[name] === value) {
      delete rest[name];
    }
  });
  if (replaced) {
    delete rest[replaced];
  }
  return rest;
};

/**
 * The Print defaults tile of Report Management (RM-1 to RM-3, RM-2a): the
 * settings every printed report follows, saved together and read back. The
 * controls are locked while a save runs, and a refused default is named with
 * the ones saved before it.
 */
export default function PrintDefaults() {
  const intl = useIntl();
  const [stored, setStored] = useState(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [draft, setDraft] = useState({});
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState(null);

  const reload = useCallback(
    () =>
      loadPrintDefaults()
        .then((settings) => {
          setStored(settings);
          setLoadFailed(false);
          return settings;
        })
        .catch(() => {
          setLoadFailed(true);
          return null;
        }),
    [],
  );

  useEffect(() => {
    reload();
  }, [reload]);

  const valueOf = (name) =>
    Object.prototype.hasOwnProperty.call(draft, name)
      ? draft[name]
      : stored?.[name]?.value;

  const changed = PRINT_DEFAULTS.filter(
    (name) => stored?.[name] && valueOf(name) !== stored[name].value,
  );

  const edit = (name, value) => {
    setNotice(null);
    setDraft((previous) => ({ ...previous, [name]: value }));
  };

  const labelOf = (name) => intl.formatMessage({ id: SETTING_LABELS[name] });

  const save = async () => {
    setSaving(true);
    setNotice(null);
    const saved = [];
    try {
      for (const name of changed) {
        const value = valueOf(name);
        try {
          await saveSetting(stored[name], value);
        } catch (failure) {
          const stale = failure.status === 409;
          setDraft((previous) =>
            withoutSaved(previous, saved, stale ? name : null),
          );
          await reload();
          const [alone, partial] =
            FAILURE_MESSAGES[
              stale ? "stale" : failure.reason ? "refused" : "failed"
            ];
          setNotice({
            kind: "error",
            text: intl.formatMessage(
              { id: saved.length > 0 ? partial : alone },
              {
                saved: saved.map((entry) => labelOf(entry.name)).join(", "),
                setting: labelOf(name),
                reason: failure.reason,
              },
            ),
          });
          return;
        }
        saved.push({ name, value });
      }
      setDraft((previous) => withoutSaved(previous, saved));
      await reload();
      setNotice({
        kind: "success",
        text: intl.formatMessage({ id: "admin.reports.defaults.saved" }),
      });
    } finally {
      setSaving(false);
    }
  };

  const optionLabel = (labels, value) =>
    labels[value] ? intl.formatMessage({ id: labels[value] }) : value;

  return (
    <Tile className="reportManagement__defaults" data-testid="print-defaults">
      <Stack gap={6}>
        <h4>
          <FormattedMessage id="admin.reports.defaults.title" />
        </h4>
        {!stored && !loadFailed && (
          <InlineLoading
            description={intl.formatMessage({ id: "loading.description" })}
          />
        )}
        {loadFailed && (
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            title={intl.formatMessage({
              id: "admin.reports.defaults.loadFailed",
            })}
          />
        )}
        {stored?.[PAPER_SIZE] && (
          <RadioButtonGroup
            legendText={intl.formatMessage({
              id: "admin.reports.defaults.paperSize",
            })}
            name="report-paper-size"
            disabled={saving}
            valueSelected={valueOf(PAPER_SIZE)}
            onChange={(value) => edit(PAPER_SIZE, value)}
            helperText={intl.formatMessage({
              id: "admin.reports.defaults.paperSize.help",
            })}
          >
            {stored[PAPER_SIZE].options.map((option) => (
              <RadioButton
                key={option}
                id={`report-paper-size-${option}`}
                value={option}
                labelText={optionLabel(PAPER_LABELS, option)}
              />
            ))}
          </RadioButtonGroup>
        )}
        {stored?.[PAGE_NUMBERS] && (
          <div>
            <Toggle
              id="report-page-numbers"
              size="sm"
              labelText={intl.formatMessage({
                id: "admin.reports.defaults.pageNumbers",
              })}
              labelA={intl.formatMessage({ id: "admin.reports.defaults.off" })}
              labelB={intl.formatMessage({ id: "admin.reports.defaults.on" })}
              disabled={saving}
              toggled={valueOf(PAGE_NUMBERS) === "true"}
              onToggle={(on) => edit(PAGE_NUMBERS, on ? "true" : "false")}
            />
            <div className="cds--form__helper-text">
              <FormattedMessage id="admin.reports.defaults.pageNumbers.help" />
            </div>
          </div>
        )}
        {stored?.[ENV_LAYOUT] && (
          <RadioButtonGroup
            legendText={intl.formatMessage({
              id: "admin.reports.defaults.envLayout",
            })}
            name="report-env-layout"
            disabled={saving}
            valueSelected={valueOf(ENV_LAYOUT)}
            onChange={(value) => edit(ENV_LAYOUT, value)}
            helperText={intl.formatMessage({
              id: "admin.reports.defaults.envLayout.help",
            })}
          >
            {stored[ENV_LAYOUT].options.map((option) => (
              <RadioButton
                key={option}
                id={`report-env-layout-${option}`}
                value={option}
                labelText={optionLabel(LAYOUT_LABELS, option)}
              />
            ))}
          </RadioButtonGroup>
        )}
        {notice && (
          <InlineNotification
            kind={notice.kind}
            lowContrast
            role={notice.kind === "error" ? "alert" : "status"}
            title={notice.text}
            onClose={() => setNotice(null)}
          />
        )}
        {stored && (
          <div>
            <Button
              size="sm"
              kind="primary"
              disabled={changed.length === 0 || saving}
              onClick={save}
            >
              {saving ? (
                <InlineLoading
                  description={intl.formatMessage({ id: "common.save" })}
                />
              ) : (
                <FormattedMessage id="common.save" />
              )}
            </Button>
          </div>
        )}
      </Stack>
    </Tile>
  );
}
