import React, { useEffect, useState } from "react";
import {
  Button,
  Checkbox,
  Form,
  InlineNotification,
  Modal,
  MultiSelect,
  Select,
  SelectItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from "@carbon/react";
import { useIntl } from "react-intl";
import { useLabTimestamp } from "../../microbiology/MicrobiologyTime";
import config from "../../../config.json";
import OrganismPicker, {
  OrganismName,
} from "../../microbiology/OrganismPicker";
import {
  getInterpretationRules,
  getReferenceOptions,
  getReportingRuleHistory,
  getInterpretationRuleHistory,
  getReportingRules,
  getReportingRuleSettings,
  previewReportingRules,
  saveInterpretationRule,
  saveReportingRule,
  saveReportingRuleSettings,
} from "./api";

const emptyRule = {
  antibioticId: "",
  organismId: "",
  organismGroup: "",
  sampleTypeIds: [],
  locationIds: [],
  clinicalContext: "",
  reportBehavior: "ALWAYS",
  cascadeCondition: "",
  note: "",
  noteWhen: "ALWAYS",
  addAutomatically: false,
  active: true,
};

const behaviors = {
  ALWAYS: "behaviorAlways",
  SUPPRESS_UNLESS_RESISTANT: "behaviorSuppress",
  CASCADE: "behaviorCascade",
  DONT_REPORT: "behaviorDontReport",
};

const standards = {
  CLSI: "standardClsi",
  EUCAST: "standardEucast",
  LOCAL: "standardLocal",
};

const results = {
  SUSCEPTIBLE: "resultS",
  INTERMEDIATE: "resultI",
  RESISTANT: "resultR",
};

const noteWhens = {
  ALWAYS: "noteAlways",
  WHEN_R: "noteWhenR",
  WHEN_S: "noteWhenS",
};

const indications = {
  MENINGITIS: "MENINGITIS",
  ENDOCARDITIS: "ENDOCARDITIS",
  NON_MENINGITIS: "NON_MENINGITIS",
};

const historyFields = {
  antibioticId: "antibiotic",
  organismId: "organism",
  organismGroup: "organismGroup",
  interpretation: "then",
  source: "source",
  sampleTypeIds: "sampleTypes",
  locationIds: "locations",
  clinicalContext: "indication",
  reportBehavior: "reportDefault",
  cascadeCondition: "cascadeCondition",
  note: "note",
  noteWhen: "noteWhen",
  addAutomatically: "addAutomatically",
  active: "active",
};

const displayValue = (value) => {
  if (value === null || value === undefined) return "";
  if (Array.isArray(value)) return value.join(", ");
  return String(value);
};

export default function AstRulesPage() {
  const intl = useIntl();
  const labTimestamp = useLabTimestamp();
  const t = (key) =>
    intl.formatMessage({ id: `microbiology.admin.astRules.${key}` });
  const indication = (key) =>
    intl.formatMessage({ id: `microbiology.m6.clinicalContext.${key}` });
  const indicationItems = (
    <>
      <SelectItem value="" text={t("any")} />
      {Object.entries(indications).map(([value, key]) => (
        <SelectItem key={value} value={value} text={indication(key)} />
      ))}
    </>
  );
  const [rules, setRules] = useState([]);
  const [interpretationRules, setInterpretationRules] = useState([]);
  const [settings, setSettings] = useState({});
  const [options, setOptions] = useState({
    antibiotics: [],
    organismGroups: [],
    sampleTypes: [],
    locations: [],
  });
  const [draft, setDraft] = useState(null);
  const [interpretationDraft, setInterpretationDraft] = useState(null);
  const [history, setHistory] = useState(null);
  const [preview, setPreview] = useState({
    organismId: "",
    sampleTypeId: "",
    clinicalContext: "",
    locationId: "",
    readings: [],
  });
  const [previewResult, setPreviewResult] = useState(null);
  const [previewError, setPreviewError] = useState(false);
  const [error, setError] = useState(false);
  const [interpretationError, setInterpretationError] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    Promise.all([
      getReportingRules(controller.signal),
      getReportingRuleSettings(controller.signal),
      getInterpretationRules(controller.signal),
      getReferenceOptions("antibiotics", controller.signal),
      getReferenceOptions("lab-organism-groups", controller.signal),
      getReferenceOptions("specimen-types", controller.signal),
      getReferenceOptions("requesting-locations", controller.signal),
    ])
      .then(
        ([
          nextRules,
          nextSettings,
          nextInterpretationRules,
          antibiotics,
          organismGroups,
          sampleTypes,
          locations,
        ]) => {
          setRules(nextRules || []);
          setSettings(nextSettings || {});
          setInterpretationRules(nextInterpretationRules || []);
          setOptions({
            antibiotics: antibiotics || [],
            organismGroups: organismGroups || [],
            sampleTypes: sampleTypes || [],
            locations: locations || [],
          });
        },
      )
      .catch((requestError) => {
        if (requestError.name !== "AbortError") setError(true);
      });
    return () => controller.abort();
  }, []);

  const changeStandard = async (event) => {
    const writtenFor = event.target.value;
    setError(false);
    try {
      const next = await saveReportingRuleSettings({ writtenFor });
      setSettings(next || { ...settings, writtenFor });
    } catch {
      setError(true);
    }
  };

  const runPreview = async () => {
    setPreviewError(false);
    try {
      const result = await previewReportingRules(preview);
      setPreviewResult(result);
    } catch {
      setPreviewError(true);
      setPreviewResult(null);
    }
  };

  const changePreview = (next) => {
    setPreview(next);
    setPreviewResult(null);
  };

  const changePreviewReading = (index, field, value) =>
    changePreview({
      ...preview,
      readings: preview.readings.map((reading, position) =>
        position === index ? { ...reading, [field]: value } : reading,
      ),
    });

  const openHistory = async (rule, load = getReportingRuleHistory) => {
    setError(false);
    try {
      const entries = await load(rule.id);
      setHistory({ rule, entries: entries || [] });
    } catch {
      setError(true);
    }
  };

  const save = async () => {
    setBusy(true);
    setError(false);
    try {
      await saveReportingRule({
        ...draft,
        noteWhen: draft.noteWhen || "ALWAYS",
      });
      setRules((await getReportingRules()) || []);
      setDraft(null);
    } catch (requestError) {
      setError(requestError.message || true);
    } finally {
      setBusy(false);
    }
  };

  const saveInterpretation = async () => {
    setBusy(true);
    setInterpretationError(false);
    try {
      await saveInterpretationRule({
        id: interpretationDraft.id,
        antibioticId: interpretationDraft.antibioticId || "",
        organismId: interpretationDraft.organismId || "",
        organismGroup: interpretationDraft.organismGroup || "",
        interpretation: "RESISTANT",
        source: interpretationDraft.source || "",
        active: interpretationDraft.active !== false,
      });
      setInterpretationRules((await getInterpretationRules()) || []);
      setInterpretationDraft(null);
    } catch {
      setInterpretationError(true);
    } finally {
      setBusy(false);
    }
  };

  const selectorFor =
    (idPrefix, value, setValue) =>
    (field, label, items, blank, reset = {}) =>
      field === "organismId" ? (
        <OrganismPicker
          id={`${idPrefix}-${field}`}
          titleText={t(label)}
          placeholder={t(blank)}
          value={value?.[field] || ""}
          onChange={(organismId) =>
            setValue({ ...value, ...reset, organismId })
          }
          disabled={busy}
        />
      ) : (
        <Select
          id={`${idPrefix}-${field}`}
          labelText={t(label)}
          value={value?.[field] || ""}
          onChange={(event) =>
            setValue({
              ...value,
              ...reset,
              [field]: event.target.value,
            })
          }
          disabled={busy}
        >
          {blank && <SelectItem value="" text={t(blank)} />}
          {items.map((item) => (
            <SelectItem key={item.id} value={item.id} text={item.label} />
          ))}
        </Select>
      );

  const selector = selectorFor("reporting-rule", draft, setDraft);
  const interpretationSelector = selectorFor(
    "interpretation-rule",
    interpretationDraft,
    setInterpretationDraft,
  );

  const groups = [];
  const groupByKey = new Map();
  for (const rule of rules) {
    const key = rule.organismId
      ? `organism:${rule.organismId}`
      : rule.organismGroup
        ? `group:${rule.organismGroup}`
        : "any";
    if (!groupByKey.has(key)) {
      const group = {
        key,
        label: rule.organismName || rule.organismGroup || t("anyOrganism"),
        rules: [],
      };
      groupByKey.set(key, group);
      groups.push(group);
    }
    groupByKey.get(key).rules.push(rule);
  }

  const named = {
    antibioticId: options.antibiotics,
    sampleTypeIds: options.sampleTypes,
    locationIds: options.locations,
  };
  const coded = {
    reportBehavior: (value) => behaviors[value] && t(behaviors[value]),
    interpretation: (value) => value === "RESISTANT" && t("alwaysR"),
    noteWhen: (value) => noteWhens[value] && t(noteWhens[value]),
    clinicalContext: (value) =>
      indications[value] && indication(indications[value]),
    addAutomatically: (value) =>
      typeof value === "boolean" && t(value ? "yes" : "no"),
    active: (value) =>
      typeof value === "boolean" && t(value ? "active" : "inactive"),
  };
  const historyValue = (key, value) => {
    const codedLabel = coded[key]?.(value);
    if (codedLabel) return codedLabel;
    if (key === "organismId" && value)
      return <OrganismName id={value} fallback={value} />;
    const label = (id) =>
      named[key]?.find((item) => item.id === id)?.label ?? id;
    return displayValue(Array.isArray(value) ? value.map(label) : label(value));
  };
  const parseHistoryJson = (raw) => {
    if (raw === null || raw === undefined || raw === "") {
      return { ok: true, value: {} };
    }
    try {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
        return { ok: true, value: parsed };
      }
      return { ok: false, value: {} };
    } catch {
      return { ok: false, value: {} };
    }
  };
  const changes = (entry) => {
    const beforeResult = parseHistoryJson(entry?.before);
    const afterResult = parseHistoryJson(entry?.after);
    if (!beforeResult.ok || !afterResult.ok) {
      return [{ key: "unreadable", message: "This change can't be displayed" }];
    }
    const before = beforeResult.value;
    const after = afterResult.value;
    const keys = Array.from(
      new Set([...Object.keys(before), ...Object.keys(after)]),
    );
    return keys
      .filter((key) => displayValue(before[key]) !== displayValue(after[key]))
      .map((key) => ({
        key,
        message: intl.formatMessage(
          { id: "microbiology.admin.astRules.change" },
          {
            field: historyFields[key] ? t(historyFields[key]) : key,
            before: historyValue(key, before[key]),
            after: historyValue(key, after[key]),
          },
        ),
      }));
  };

  const savedRule = rules.find((rule) => draft && rule.id === draft.id);
  const locationItems = options.locations.concat(
    (savedRule?.locationIds || [])
      .map((id, index) => ({
        id,
        label: savedRule.locationNames?.[index] ?? id,
      }))
      .filter(
        (item) => !options.locations.some((option) => option.id === item.id),
      ),
  );

  return (
    <Stack gap={5}>
      <Select
        id="reporting-rules-written-for"
        labelText={t("writtenFor")}
        value={settings.writtenFor || ""}
        onChange={changeStandard}
      >
        <SelectItem value="" text={t("choose")} />
        <SelectItem value="CLSI" text={t("standardClsi")} />
        <SelectItem value="EUCAST" text={t("standardEucast")} />
        <SelectItem value="LOCAL" text={t("standardLocal")} />
      </Select>
      {settings.writtenFor &&
        settings.activeAuthority &&
        settings.writtenFor !== settings.activeAuthority && (
          <InlineNotification
            kind="warning"
            lowContrast
            hideCloseButton
            title={intl.formatMessage(
              { id: "microbiology.admin.astRules.standardWarning" },
              {
                writtenFor: t(standards[settings.writtenFor]),
                activeAuthority: settings.activeAuthority,
              },
            )}
          />
        )}
      {error && !draft && (
        <InlineNotification kind="error" title={t("error")} hideCloseButton />
      )}
      <Button onClick={() => setDraft({ ...emptyRule })}>{t("addRule")}</Button>
      <Button
        kind="tertiary"
        href={
          config.serverBaseUrl +
          "/rest/microbiology/admin/reporting-rules/export"
        }
      >
        {t("export")}
      </Button>
      <p>{t("exportWithoutLocations")}</p>
      <Table aria-label={t("rulesTable")}>
        <TableHead>
          <TableRow>
            {[
              "antibiotic",
              "sampleTypes",
              "locations",
              "indication",
              "reportDefault",
              "condition",
              "addAutomatically",
              "note",
              "actions",
            ].map((header) => (
              <TableHeader key={header}>{t(header)}</TableHeader>
            ))}
          </TableRow>
        </TableHead>
        <TableBody>
          {groups.map((group) => (
            <React.Fragment key={group.key}>
              <TableRow>
                <TableCell colSpan={9}>{group.label}</TableCell>
              </TableRow>
              {group.rules.map((rule) => (
                <TableRow key={rule.id}>
                  <TableCell>
                    {rule.antibioticName}
                    {rule.active === false ? ` ${t("inactive")}` : ""}
                  </TableCell>
                  <TableCell>
                    {rule.sampleTypeNames?.length
                      ? rule.sampleTypeNames.join(", ")
                      : t("anySampleType")}
                  </TableCell>
                  <TableCell>
                    {rule.locationNames?.length
                      ? rule.locationNames.join(", ")
                      : t("anyLocation")}
                  </TableCell>
                  <TableCell>
                    {rule.clinicalContext
                      ? indication(rule.clinicalContext)
                      : t("any")}
                  </TableCell>
                  <TableCell>{t(behaviors[rule.reportBehavior])}</TableCell>
                  <TableCell>{rule.cascadeCondition || ""}</TableCell>
                  <TableCell>
                    {rule.reportBehavior === "CASCADE"
                      ? rule.addAutomatically
                        ? t("yes")
                        : t("no")
                      : ""}
                  </TableCell>
                  <TableCell>
                    {rule.note
                      ? intl.formatMessage(
                          { id: "microbiology.admin.astRules.noteSummary" },
                          {
                            when: t(noteWhens[rule.noteWhen]),
                            note: rule.note,
                          },
                        )
                      : ""}
                  </TableCell>
                  <TableCell>
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() =>
                        setDraft({
                          ...rule,
                          sampleTypeIds: [...(rule.sampleTypeIds || [])],
                          locationIds: [...(rule.locationIds || [])],
                        })
                      }
                    >
                      {t("edit")}
                    </Button>
                    <Button
                      kind="ghost"
                      size="sm"
                      aria-label={intl.formatMessage(
                        { id: "microbiology.admin.astRules.historyFor" },
                        { antibiotic: rule.antibioticName },
                      )}
                      onClick={() => openHistory(rule)}
                    >
                      {t("history")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </React.Fragment>
          ))}
        </TableBody>
      </Table>
      <h2>{t("interpretationRules")}</h2>
      <Button onClick={() => setInterpretationDraft({ ...emptyRule })}>
        {t("addInterpretationRule")}
      </Button>
      <Table aria-label={t("interpretationRules")}>
        <TableHead>
          <TableRow>
            {[
              "organism",
              "antibiotic",
              "then",
              "source",
              "version",
              "status",
              "actions",
            ].map((header) => (
              <TableHeader key={header}>{t(header)}</TableHeader>
            ))}
          </TableRow>
        </TableHead>
        <TableBody>
          {interpretationRules.map((rule) => (
            <TableRow key={rule.id}>
              <TableCell>{rule.organismName || rule.organismGroup}</TableCell>
              <TableCell>{rule.antibioticName}</TableCell>
              <TableCell>
                {rule.interpretation === "RESISTANT" ? t("alwaysR") : ""}
              </TableCell>
              <TableCell>{rule.source || ""}</TableCell>
              <TableCell>{rule.version}</TableCell>
              <TableCell>
                {rule.active === false ? t("inactive") : t("active")}
              </TableCell>
              <TableCell>
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() =>
                    setInterpretationDraft({
                      ...rule,
                      source: rule.source || "",
                    })
                  }
                >
                  {t("edit")}
                </Button>
                <Button
                  kind="ghost"
                  size="sm"
                  aria-label={intl.formatMessage(
                    { id: "microbiology.admin.astRules.historyFor" },
                    { antibiotic: rule.antibioticName },
                  )}
                  onClick={() =>
                    openHistory(rule, getInterpretationRuleHistory)
                  }
                >
                  {t("history")}
                </Button>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      {interpretationDraft && (
        <Modal
          open
          modalHeading={t("interpretationRule")}
          primaryButtonText={t("save")}
          secondaryButtonText={t("cancel")}
          onRequestClose={() => {
            if (!busy) {
              setInterpretationDraft(null);
              setInterpretationError(false);
            }
          }}
          onRequestSubmit={saveInterpretation}
          primaryButtonDisabled={busy}
        >
          <Form>
            <Stack gap={5}>
              {interpretationError && (
                <InlineNotification
                  kind="error"
                  title={t("interpretationError")}
                  hideCloseButton
                />
              )}
              {interpretationSelector(
                "antibioticId",
                "antibiotic",
                options.antibiotics,
                "choose",
              )}
              {interpretationSelector(
                "organismId",
                "organism",
                [],
                "chooseOrganism",
                { organismGroup: "" },
              )}
              {interpretationSelector(
                "organismGroup",
                "organismGroup",
                options.organismGroups,
                "chooseGroup",
                { organismId: "" },
              )}
              <TextInput
                id="interpretation-rule-source"
                labelText={t("source")}
                value={interpretationDraft.source || ""}
                onChange={(event) =>
                  setInterpretationDraft({
                    ...interpretationDraft,
                    source: event.target.value,
                  })
                }
                disabled={busy}
              />
              <Checkbox
                id="interpretation-rule-active"
                labelText={t("active")}
                checked={interpretationDraft.active !== false}
                onChange={(_, { checked }) =>
                  setInterpretationDraft({
                    ...interpretationDraft,
                    active: checked,
                  })
                }
                disabled={busy}
              />
            </Stack>
          </Form>
        </Modal>
      )}
      {draft && (
        <Modal
          open
          modalHeading={draft.id ? t("editRule") : t("addRule")}
          primaryButtonText={t("save")}
          secondaryButtonText={t("cancel")}
          onRequestClose={(event) =>
            // Carbon's Modal takes Escape before an open list sees it, so close the list here.
            event?.target?.getAttribute?.("aria-expanded") === "true"
              ? event.target.click()
              : !busy && setDraft(null)
          }
          onRequestSubmit={save}
          primaryButtonDisabled={busy}
        >
          <Form>
            <Stack gap={5}>
              {error && (
                <InlineNotification
                  kind="error"
                  title={
                    intl.messages[`microbiology.admin.astRules.error.${error}`]
                      ? t(`error.${error}`)
                      : t("error")
                  }
                  hideCloseButton
                />
              )}
              {selector(
                "antibioticId",
                "antibiotic",
                options.antibiotics,
                "choose",
              )}
              {selector("organismId", "organism", [], "anyOrganism", {
                organismGroup: "",
              })}
              {selector(
                "organismGroup",
                "organismGroup",
                options.organismGroups,
                "anyGroup",
                { organismId: "" },
              )}
              <MultiSelect
                id="reporting-rule-sample-types"
                titleText={t("sampleTypes")}
                label={t("chooseSampleTypes")}
                items={options.sampleTypes}
                itemToString={(item) => item.label}
                selectedItems={options.sampleTypes.filter((item) =>
                  (draft.sampleTypeIds || []).includes(item.id),
                )}
                onChange={({ selectedItems }) =>
                  setDraft({
                    ...draft,
                    sampleTypeIds: selectedItems.map((item) => item.id),
                  })
                }
                disabled={busy}
              />
              <MultiSelect
                id="reporting-rule-locations"
                titleText={t("locations")}
                label={t("chooseLocations")}
                items={locationItems}
                itemToString={(item) => item.label}
                selectedItems={locationItems.filter((item) =>
                  (draft.locationIds || []).includes(item.id),
                )}
                onChange={({ selectedItems }) =>
                  setDraft({
                    ...draft,
                    locationIds: selectedItems.map((item) => item.id),
                  })
                }
                disabled={busy}
              />
              <Select
                id="reporting-rule-clinical-context"
                labelText={t("indication")}
                value={draft.clinicalContext || ""}
                onChange={(event) =>
                  setDraft({ ...draft, clinicalContext: event.target.value })
                }
                disabled={busy}
              >
                {indicationItems}
              </Select>
              <Select
                id="reporting-rule-report-behavior"
                labelText={t("reportDefault")}
                value={draft.reportBehavior || ""}
                onChange={(event) =>
                  setDraft({ ...draft, reportBehavior: event.target.value })
                }
                disabled={busy}
              >
                {Object.entries(behaviors).map(([value, label]) => (
                  <SelectItem key={value} value={value} text={t(label)} />
                ))}
              </Select>
              {draft.reportBehavior === "CASCADE" && (
                <>
                  <TextInput
                    id="reporting-rule-cascade-condition"
                    labelText={t("cascadeCondition")}
                    value={draft.cascadeCondition || ""}
                    onChange={(event) =>
                      setDraft({
                        ...draft,
                        cascadeCondition: event.target.value,
                      })
                    }
                    disabled={busy}
                  />
                  <Checkbox
                    id="reporting-rule-add-automatically"
                    labelText={t("addAutomatically")}
                    checked={Boolean(draft.addAutomatically)}
                    onChange={(_, { checked }) =>
                      setDraft({ ...draft, addAutomatically: checked })
                    }
                    disabled={busy}
                  />
                </>
              )}
              <TextInput
                id="reporting-rule-note"
                labelText={t("note")}
                maxCount={1000}
                enableCounter
                value={draft.note || ""}
                onChange={(event) =>
                  setDraft({ ...draft, note: event.target.value })
                }
                disabled={busy}
              />
              <Select
                id="reporting-rule-note-when"
                labelText={t("noteWhen")}
                value={draft.noteWhen || "ALWAYS"}
                onChange={(event) =>
                  setDraft({ ...draft, noteWhen: event.target.value })
                }
                disabled={busy}
              >
                {Object.entries(noteWhens).map(([value, label]) => (
                  <SelectItem key={value} value={value} text={t(label)} />
                ))}
              </Select>
              <Checkbox
                id="reporting-rule-active"
                labelText={t("active")}
                checked={draft.active !== false}
                onChange={(_, { checked }) =>
                  setDraft({ ...draft, active: checked })
                }
                disabled={busy}
              />
            </Stack>
          </Form>
        </Modal>
      )}
      {history && (
        <Modal
          open
          passiveModal
          modalHeading={t("historyTitle")}
          onRequestClose={() => setHistory(null)}
        >
          <Stack gap={5}>
            {history.entries.map((entry, index) => (
              <div key={entry.revision || index}>
                <p>
                  {intl.formatMessage(
                    { id: "microbiology.admin.astRules.historyVersion" },
                    { version: entry.revision },
                  )}
                </p>
                <p>{labTimestamp(entry.changedAt)}</p>
                <p>{entry.changedByName}</p>
                {changes(entry).map((change) => (
                  <p key={change.key}>{change.message}</p>
                ))}
              </div>
            ))}
          </Stack>
        </Modal>
      )}
      <h2>{t("preview")}</h2>
      <Stack gap={5}>
        <OrganismPicker
          id="reporting-rule-preview-organism"
          titleText={t("previewOrganism")}
          value={preview.organismId}
          onChange={(organismId) => changePreview({ ...preview, organismId })}
        />
        <Select
          id="reporting-rule-preview-sample-type"
          labelText={t("previewSampleType")}
          value={preview.sampleTypeId}
          onChange={(event) =>
            changePreview({ ...preview, sampleTypeId: event.target.value })
          }
        >
          <SelectItem value="" text={t("anySampleType")} />
          {options.sampleTypes.map((item) => (
            <SelectItem key={item.id} value={item.id} text={item.label} />
          ))}
        </Select>
        <Select
          id="reporting-rule-preview-clinical-context"
          labelText={t("previewIndication")}
          value={preview.clinicalContext}
          onChange={(event) =>
            changePreview({ ...preview, clinicalContext: event.target.value })
          }
        >
          {indicationItems}
        </Select>
        <Select
          id="reporting-rule-preview-location"
          labelText={t("previewLocation")}
          value={preview.locationId}
          onChange={(event) =>
            changePreview({ ...preview, locationId: event.target.value })
          }
        >
          <SelectItem value="" text={t("anyLocation")} />
          {options.locations.map((item) => (
            <SelectItem key={item.id} value={item.id} text={item.label} />
          ))}
        </Select>
        {preview.readings.map((reading, index) => (
          <div key={index}>
            <Select
              id={`reporting-rule-preview-antibiotic-${index}`}
              labelText={intl.formatMessage(
                { id: "microbiology.admin.astRules.previewAntibiotic" },
                { n: index + 1 },
              )}
              value={reading.antibioticId}
              onChange={(event) =>
                changePreviewReading(index, "antibioticId", event.target.value)
              }
            >
              <SelectItem value="" text={t("choose")} />
              {options.antibiotics.map((item) => (
                <SelectItem key={item.id} value={item.id} text={item.label} />
              ))}
            </Select>
            <Select
              id={`reporting-rule-preview-result-${index}`}
              labelText={intl.formatMessage(
                { id: "microbiology.admin.astRules.previewResult" },
                { n: index + 1 },
              )}
              value={reading.interpretation}
              onChange={(event) =>
                changePreviewReading(
                  index,
                  "interpretation",
                  event.target.value,
                )
              }
            >
              {Object.entries(results).map(([value, label]) => (
                <SelectItem key={value} value={value} text={t(label)} />
              ))}
            </Select>
          </div>
        ))}
        <Button
          kind="ghost"
          onClick={() =>
            changePreview({
              ...preview,
              readings: [
                ...preview.readings,
                { antibioticId: "", interpretation: "SUSCEPTIBLE" },
              ],
            })
          }
        >
          {t("addAntibiotic")}
        </Button>
        <Button onClick={runPreview} disabled={!preview.organismId}>
          {t("preview")}
        </Button>
        {previewError && (
          <InlineNotification
            kind="error"
            title={t("previewError")}
            hideCloseButton
          />
        )}
        {previewResult?.defaultPanelName && (
          <p>
            {intl.formatMessage(
              { id: "microbiology.admin.astRules.previewDefaultPanel" },
              { name: previewResult.defaultPanelName },
            )}
          </p>
        )}
        {previewResult && (
          <Table aria-label={t("previewResultTable")}>
            <TableHead>
              <TableRow>
                {[
                  "antibiotic",
                  "previewMeasured",
                  "previewInterpretedAs",
                  "previewReport",
                  "previewWhy",
                  "note",
                ].map((header) => (
                  <TableHeader key={header}>{t(header)}</TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {previewResult.rows.map((row, index) => (
                <TableRow key={index}>
                  <TableCell>{row.antibioticName}</TableCell>
                  <TableCell>{t(results[row.measured])}</TableCell>
                  <TableCell>
                    {t(results[row.interpretation])}
                    {row.expertRule && (
                      <div>
                        {intl.formatMessage(
                          { id: "microbiology.m6.expertRuleLine" },
                          {
                            organism: <OrganismName id={preview.organismId} />,
                            antibiotic: row.antibioticName,
                          },
                        )}
                      </div>
                    )}
                  </TableCell>
                  <TableCell>{row.reported ? t("yes") : t("no")}</TableCell>
                  <TableCell>
                    {intl.formatMessage(
                      {
                        id: row.reportRuleId
                          ? "microbiology.admin.astRules.previewRule"
                          : "microbiology.admin.astRules.previewPanelOrDefault",
                      },
                      { behavior: t(behaviors[row.reportBehavior]) },
                    )}
                  </TableCell>
                  <TableCell>{row.note || ""}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Stack>
    </Stack>
  );
}
