import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Button,
  InlineNotification,
  Select,
  SelectItem,
  TextInput,
} from "@carbon/react";
import { useIntl } from "react-intl";
import { profileAuthoringMessage } from "./profileAuthoringMessages";
import {
  getAnalyzerTypeDraft,
  getAnalyzerTypeTemplate,
  updateAnalyzerTypeDraft,
} from "../../../services/analyzerService";
import ControlRecognitionDraftEditor from "./ControlRecognitionDraftEditor";
import ProfileStringList from "./ProfileStringList";
import ProfileTestDefinitions from "./ProfileTestDefinitions";
import ProfileConnectionOptions from "./ProfileConnectionOptions";
import ProfileTransports from "./ProfileTransports";
import useFocusAfterChange from "./useFocusAfterChange";

// These choices describe the published Bridge v1 contract, never instrument defaults.
const FORMATS = ["CSV", "TSV", "XLS", "XLSX", "ODS", "XML"];
const COLUMN_FIELDS = [
  "sampleId",
  "testCode",
  "result",
  "units",
  "interpretation",
  "qcTask",
  "testDate",
  "ctValue",
  "position",
];
const failed = (response) =>
  !response ||
  Boolean(response.error) ||
  response.status >= 400 ||
  response.statusCode >= 400;
const encode = (value) => JSON.stringify(value);
const columnsOf = (profile) =>
  Object.entries(profile?.column_mapping || {}).map(([source, field]) => ({
    source,
    field,
  }));

// The parts of a result a profile can locate, in the order an author reads a record.
const RESULT_PARTS = {
  ASTM: [
    "testCode",
    "assayName",
    "assayVersion",
    "analyte",
    "complement",
    "call",
    "number",
    "unit",
    "range",
    "flag",
    "status",
    "operator",
    "started",
    "completed",
    "instrument",
    "note",
    "patientId",
    "patientName",
    "specimenDescriptor",
  ],
  HL7: [
    "testCode",
    "subIdentity",
    "value",
    "unit",
    "range",
    "flag",
    "status",
    "operator",
    "completed",
    "instrument",
    "note",
    "patientId",
    "patientName",
    "specimenDescriptor",
  ],
};

/**
 * A type's draft: its settings, then its control recognition, and one bar that
 * saves whichever has unsaved changes and then publishes. `closeAction` and
 * `publishAction` ({ label, onClick, busy }) and `notice` come from the page.
 */
const ProfileDraftEditor = ({
  draft: initialDraft,
  bridgeId = null,
  onStateChange,
  closeAction,
  publishAction,
  notice,
}) => {
  const intl = useIntl();
  const text = (key, values) => profileAuthoringMessage(intl, key, values);
  const [draft, setDraft] = useState(initialDraft);
  const [profile, setProfile] = useState(initialDraft.profile || {});
  const [columns, setColumns] = useState(columnsOf(initialDraft.profile));
  const [invalidValues, setInvalidValues] = useState(new Set());
  const onValueValidity = useCallback((id, valid) => {
    setInvalidValues((previous) => {
      if (previous.has(id) === !valid) return previous;
      const next = new Set(previous);
      if (valid) next.delete(id);
      else next.add(id);
      return next;
    });
  }, []);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);
  const [conflict, setConflict] = useState(false);
  const [saved, setSaved] = useState(false);
  const [pendingProtocol, setPendingProtocol] = useState(null);
  const [recognition, setRecognition] = useState(null);
  const [recognitionVersion, setRecognitionVersion] = useState(0);
  const recognitionEditor = useRef(null);
  // After a failed save the user is taken to the message (or to Reload when the
  // draft changed), and back into the editor once the draft is reloaded.
  const editorHeading = useRef(null);
  const errorRegion = useRef(null);
  const reloadButton = useRef(null);
  useEffect(() => {
    if (!error) return;
    (conflict ? reloadButton.current : errorRegion.current)?.focus();
  }, [error, conflict]);
  const draftId = initialDraft.draftId;
  const columnsChanged = encode(columns) !== encode(columnsOf(draft.profile));
  const dirty =
    encode(profile) !== encode(draft.profile || {}) ||
    columnsChanged ||
    invalidValues.size > 0 ||
    Boolean(pendingProtocol);
  const columnKeys = columns.map((row) => row.source.trim());
  // Keyboard users lose their place when the button they pressed disappears,
  // so the row (or button) that should take focus is remembered here.
  const columnNameInputs = useRef([]);
  const addColumnButton = useRef(null);
  const focusAfterColumnChange = useRef(null);
  useEffect(() => {
    const target = focusAfterColumnChange.current;
    if (target === null) return;
    focusAfterColumnChange.current = null;
    (target === "add"
      ? addColumnButton.current
      : columnNameInputs.current[target]
    )?.focus();
  }, [columns]);
  // Only the later repeat of a name is at fault, never its first occurrence.
  const columnRepeated = (row, index) =>
    Boolean(row.source.trim()) && columnKeys.indexOf(row.source.trim()) < index;
  const columnsValid =
    columns.every((row) => row.source.trim() && row.field) &&
    new Set(columnKeys).size === columnKeys.length;
  const fieldsLocked =
    saving || conflict || Boolean(recognition?.dirty || recognition?.saving);
  const publishable =
    !dirty &&
    !saving &&
    !error &&
    !conflict &&
    recognition?.publishable === true;

  useEffect(() => {
    onStateChange?.({
      loaded: true,
      dirty,
      publishable,
      validationIssues:
        recognition?.validationIssues || draft.validationIssues || [],
    });
  }, [dirty, draft.validationIssues, onStateChange, publishable, recognition]);

  const validationIssues =
    recognition?.validationIssues || draft.validationIssues || [];

  const accept = useCallback((response) => {
    setDraft(response);
    setProfile(response.profile);
    setColumns(columnsOf(response.profile));
    setRecognition(null);
    setRecognitionVersion((value) => value + 1);
  }, []);

  const loadDraft = (callback) =>
    getAnalyzerTypeDraft(draftId, callback, bridgeId);
  const saveDraft = (profile, callback) =>
    updateAnalyzerTypeDraft(draftId, profile, callback, bridgeId);

  /**
   * Reads the saved draft again. Only the Reload button after a conflict takes
   * the user back to the top of the editor; a reload after the control
   * recognition is saved leaves focus where it is.
   */
  const reload = ({ returnToEditor = false } = {}) => {
    setError(null);
    setSaving(true);
    loadDraft((response) => {
      setSaving(false);
      if (
        failed(response) ||
        response.draftId !== draftId ||
        !response.profile
      ) {
        setError(response?.error || text("loadError"));
        setConflict(true);
        return;
      }
      if (returnToEditor) {
        editorHeading.current?.focus();
      }
      accept(response);
      setError(null);
      setConflict(false);
    });
  };

  const change = (path, value) => {
    setSaved(false);
    setError(null);
    setProfile((current) => {
      const next = JSON.parse(encode(current));
      let target = next;
      path.slice(0, -1).forEach((key) => {
        target = target[key] ||= {};
      });
      const key = path[path.length - 1];
      if (value === undefined) delete target[key];
      else target[key] = value;
      return next;
    });
  };
  const changeColumns = (next) => {
    setSaved(false);
    setError(null);
    setColumns(next);
  };
  const chooseProtocol = (name) => {
    setSaved(false);
    setError(null);
    setPendingProtocol(null);
    setColumns([]);
    setProfile((current) => {
      const next = {
        ...current,
        protocol: { name },
        configDefaults: {},
        connectionFields: [],
      };
      for (const key of [
        "transport",
        "transport_config",
        "communication",
        "supported_extensions",
        "column_mapping",
        "result_value_order",
        "sheet_detection",
        "controlResultRecognition",
      ])
        delete next[key];
      if (name !== "FILE" && !next.default_test_mappings)
        next.default_test_mappings = [];
      return next;
    });
    if (!RESULT_PARTS[name]) return;
    setSaving(true);
    getAnalyzerTypeTemplate(
      name,
      (starter) => {
        setSaving(false);
        const reading = starter?.configDefaults?.extractionOverrides;
        if (!reading?.resultParts) {
          setError(text("starterProfileUnavailable"));
          return;
        }
        setProfile((current) => ({
          ...current,
          configDefaults: {
            ...current.configDefaults,
            extractionOverrides: structuredClone(reading),
          },
        }));
      },
      bridgeId,
    );
  };
  const valueAt = (path) => path.reduce((value, key) => value?.[key], profile);
  const input = (path, label, kind = "text") => (
    <TextInput
      key={path.join(".")}
      id={`profile-${path.join("-")}`}
      labelText={text(label)}
      type={kind}
      value={valueAt(path) ?? ""}
      onChange={(event) => {
        const value = event.target.value;
        change(
          path,
          value === "" ? undefined : kind === "number" ? Number(value) : value,
        );
      }}
    />
  );
  const select = (path, label, choices, disabled = false) => (
    <Select
      key={path.join(".")}
      disabled={disabled}
      id={`profile-${path.join("-")}`}
      labelText={text(label)}
      aria-label={text(label)}
      value={String(valueAt(path) ?? "")}
      onChange={(event) => change(path, event.target.value || undefined)}
    >
      <SelectItem value="" text={text("choose")} />
      {choices.map((value) => (
        <SelectItem key={value} value={value} text={value} />
      ))}
    </Select>
  );
  const boolean = (path, label) => (
    <Select
      key={path.join(".")}
      id={`profile-${path.join("-")}`}
      labelText={text(label)}
      aria-label={text(label)}
      value={String(valueAt(path) ?? "")}
      onChange={(event) =>
        change(
          path,
          event.target.value === "" ? undefined : event.target.value === "true",
        )
      }
    >
      <SelectItem value="" text={text("choose")} />
      <SelectItem value="true" text={text("yes")} />
      <SelectItem value="false" text={text("no")} />
    </Select>
  );

  const canSaveSettings =
    dirty &&
    columnsValid &&
    invalidValues.size === 0 &&
    !pendingProtocol &&
    !fieldsLocked;
  const recognitionDirty = !dirty && Boolean(recognition?.dirty);
  const canSaveRecognition =
    recognitionDirty && Boolean(recognition?.valid) && !recognition?.saving;

  const save = () => {
    if (!canSaveSettings) return;
    setSaving(true);
    setError(null);
    setSaved(false);
    // Detect changes already saved by another editor before replacement.
    // Atomic protection for simultaneous writes still requires a Bridge revision precondition.
    loadDraft((latest) => {
      if (failed(latest) || latest.draftId !== draftId || !latest.profile) {
        setSaving(false);
        setError(latest?.error || text("loadError"));
        return;
      }
      if (encode(latest.profile) !== encode(draft.profile)) {
        setSaving(false);
        setConflict(true);
        setError(text("conflict"));
        return;
      }
      const updated = columnsChanged
        ? {
            ...profile,
            column_mapping: Object.fromEntries(
              columns.map(({ source, field }) => [source, field]),
            ),
          }
        : profile;
      saveDraft(updated, (response) => {
        setSaving(false);
        if (
          failed(response) ||
          response.draftId !== draftId ||
          !response.profile
        ) {
          setError(response?.error || text("saveError"));
          return;
        }
        accept(response);
        setSaved(true);
      });
    });
  };

  const protocol = profile.protocol?.name;
  const file = protocol === "FILE";
  const socket = protocol === "ASTM" || protocol === "HL7";
  const connectionFields = profile.connectionFields || [];
  const focusAfterFieldChange = useFocusAfterChange(connectionFields);
  const updateField = (index, key, value) =>
    change(
      ["connectionFields"],
      connectionFields.map((field, current) =>
        current === index
          ? Object.fromEntries(
              Object.entries({ ...field, [key]: value }).filter(
                ([, entry]) => entry !== undefined,
              ),
            )
          : field,
      ),
    );

  return (
    <section
      className="analyzer-type-profile-editor"
      aria-label={text("heading")}
    >
      {!draft.profile?.protocol?.name && <p>{text("newProtocolHelp")}</p>}
      <fieldset disabled={fieldsLocked} className="analyzer-type-modal__form">
        <legend ref={editorHeading} tabIndex={-1}>
          {text("heading")}
        </legend>
        {input(["profileMeta", "displayName"], "name")}
        {input(["profileMeta", "version"], "version")}
        {select(["profileMeta", "confidence"], "confidence", [
          "VALIDATED",
          "HIGH",
          "MEDIUM_HIGH",
          "MEDIUM",
          "ESTIMATED",
          "LOW",
          "NA",
        ])}
        {input(["manufacturer"], "manufacturer")}
        {input(["model"], "model")}
        {select(["category"], "category", [
          "HEMATOLOGY",
          "CHEMISTRY",
          "IMMUNOLOGY",
          "MICROBIOLOGY",
          "MOLECULAR",
          "COAGULATION",
        ])}
        <Select
          id="profile-protocol-name"
          labelText={text("protocol")}
          aria-label={text("protocol")}
          disabled={Boolean(draft.profile?.protocol?.name)}
          value={protocol || ""}
          onChange={(event) => {
            const name = event.target.value;
            if (name === protocol) return;
            if (protocol) setPendingProtocol(name);
            else chooseProtocol(name);
          }}
        >
          <SelectItem value="" text={text("choose")} disabled />
          {["FILE", "ASTM", "HL7"].map((name) => (
            <SelectItem key={name} value={name} text={name} />
          ))}
        </Select>
        {pendingProtocol && (
          <div role="group" aria-label={text("switchProtocol")}>
            <p>{text("switchProtocolHelp", { protocol: pendingProtocol })}</p>
            <Button
              kind="danger"
              size="sm"
              onClick={() => chooseProtocol(pendingProtocol)}
            >
              {text("switchProtocol")}
            </Button>
            <Button
              kind="secondary"
              size="sm"
              onClick={() => setPendingProtocol(null)}
            >
              {text("keepProtocol")}
            </Button>
          </div>
        )}
        {boolean(["capabilities", "outboundOrders"], "outboundOrders")}
        {file && (
          <>
            <h4>{text("fileHeading")}</h4>
            {select(["protocol", "format"], "fileFormat", FORMATS)}
            {select(
              ["configDefaults", "fileFormat"],
              "defaultFileFormat",
              FORMATS,
            )}
            {input(["configDefaults", "filePattern"], "filePattern")}
            {input(["configDefaults", "delimiter"], "delimiter")}
            {input(["configDefaults", "skipRows"], "skipRows", "number")}
            <ProfileStringList
              id="extensions"
              label={text("extensions")}
              values={profile.supported_extensions || []}
              onChange={(value) => change(["supported_extensions"], value)}
            />
            <h4>{text("columns")}</h4>
            <p>{text("columnsHelp")}</p>
            {columns.map((row, index) => (
              <div
                key={index}
                role="group"
                aria-label={text("columnNumber", { number: index + 1 })}
              >
                <TextInput
                  id={`profile-column-${index}`}
                  ref={(element) => {
                    columnNameInputs.current[index] = element;
                  }}
                  labelText={text("columnName")}
                  invalid={columnRepeated(row, index)}
                  invalidText={text("columnRepeated")}
                  value={row.source}
                  onChange={(event) =>
                    changeColumns(
                      columns.map((item, current) =>
                        current === index
                          ? { ...item, source: event.target.value }
                          : item,
                      ),
                    )
                  }
                />
                <Select
                  id={`profile-column-field-${index}`}
                  labelText={text("columnField")}
                  value={row.field}
                  onChange={(event) =>
                    changeColumns(
                      columns.map((item, current) =>
                        current === index
                          ? { ...item, field: event.target.value }
                          : item,
                      ),
                    )
                  }
                >
                  <SelectItem value="" text={text("choose")} />
                  {COLUMN_FIELDS.map((value) => (
                    <SelectItem
                      key={value}
                      value={value}
                      text={text(`semantic.${value}`)}
                    />
                  ))}
                </Select>
                <Button
                  kind="ghost"
                  size="sm"
                  onClick={() => {
                    // The next row moves up into this slot; after the last row
                    // focus goes to the previous one, or to "Add column".
                    focusAfterColumnChange.current =
                      columns.length === 1
                        ? "add"
                        : Math.min(index, columns.length - 2);
                    changeColumns(
                      columns.filter((_, current) => current !== index),
                    );
                  }}
                >
                  {text("removeColumn")}
                </Button>
              </div>
            ))}
            {!columnsValid && <p role="alert">{text("columnsInvalid")}</p>}
            <Button
              ref={addColumnButton}
              kind="tertiary"
              size="sm"
              onClick={() => {
                focusAfterColumnChange.current = columns.length;
                changeColumns([...columns, { source: "", field: "" }]);
              }}
            >
              {text("addColumn")}
            </Button>
            <ProfileStringList
              id="result-order"
              label={text("resultOrder")}
              values={profile.result_value_order || []}
              choices={["result", "ctValue", "interpretation"]}
              onChange={(value) => change(["result_value_order"], value)}
            />
          </>
        )}
        {socket && (
          <>
            <h4>{text("communicationHeading")}</h4>
            {input(["identifier_pattern"], "identifierPattern")}
            {input(["protocol", "version"], "protocolVersion")}
            {protocol === "ASTM" &&
              select(["protocol", "lowerLayerVersion"], "lowerLayerVersion", [
                "LIS01_A",
                "E1381_95",
              ])}
            <ProfileTransports
              profile={profile}
              input={input}
              select={select}
              boolean={boolean}
              onChange={(transport, transport_config) => {
                setSaved(false);
                setError(null);
                setProfile((current) => ({
                  ...current,
                  transport,
                  transport_config,
                }));
              }}
            />
            {protocol === "ASTM" && (
              <>
                <Select
                  id="profile-result-record-mode"
                  labelText={text("resultRecords")}
                  value={
                    profile.configDefaults?.extractionOverrides
                      ?.resultRecordSelection?.mode || ""
                  }
                  onChange={(event) =>
                    change(
                      [
                        "configDefaults",
                        "extractionOverrides",
                        "resultRecordSelection",
                      ],
                      event.target.value
                        ? {
                            mode: event.target.value,
                            ...(event.target.value === "FIELD_NON_BLANK"
                              ? {
                                  targetField:
                                    profile.configDefaults?.extractionOverrides
                                      ?.resultRecordSelection?.targetField ||
                                    "",
                                }
                              : {}),
                          }
                        : undefined,
                    )
                  }
                >
                  <SelectItem value="" text={text("choose")} />
                  <SelectItem value="ALL" text={text("resultRecords.ALL")} />
                  <SelectItem
                    value="FIELD_NON_BLANK"
                    text={text("resultRecords.FIELD_NON_BLANK")}
                  />
                </Select>
                {profile.configDefaults?.extractionOverrides
                  ?.resultRecordSelection?.mode === "FIELD_NON_BLANK" &&
                  input(
                    [
                      "configDefaults",
                      "extractionOverrides",
                      "resultRecordSelection",
                      "targetField",
                    ],
                    "resultRecordField",
                  )}
              </>
            )}
            {protocol === "HL7" &&
              select(
                ["configDefaults", "extractionOverrides", "specimenPosition"],
                "specimenPosition",
                ["PRECEDING", "FOLLOWING_OBX"],
              )}
            <fieldset aria-label={text("resultParts")}>
              <legend>{text("resultParts")}</legend>
              <p>{text("resultPartsHelp")}</p>
              {(RESULT_PARTS[protocol] || []).map((part) =>
                input(
                  [
                    "configDefaults",
                    "extractionOverrides",
                    "resultParts",
                    part,
                  ],
                  `part.${part}`,
                ),
              )}
            </fieldset>
            {select(["configDefaults", "dataFlow"], "dataFlow", [
              "RESULTS_ONLY",
              "TWO_WAY",
            ])}
            {select(
              ["configDefaults", "outboundPortMode"],
              "outboundPortMode",
              ["DEFAULT", "OVERRIDE"],
            )}

            {select(["communication", "mode"], "communicationMode", [
              "ANALYZER_INITIATED",
              "LIS_INITIATED",
              "BOTH",
            ])}
            {boolean(
              ["communication", "supports_lis_initiated"],
              "lisInitiated",
            )}
            {select(["configDefaults", "connectionRole"], "connectionRole", [
              "SERVER",
              "CLIENT",
            ])}
            {select(
              ["configDefaults", "transport"],
              "transport",
              profile.transport || [],
            )}
            {profile.configDefaults?.port !== undefined &&
              input(["configDefaults", "port"], "clientProfilePort", "number")}
          </>
        )}
        <ProfileTestDefinitions
          rows={profile.default_test_mappings || []}
          onChange={(rows) => change(["default_test_mappings"], rows)}
        />
        <h4>{text("connectionFields")}</h4>
        <p>{text("connectionFieldsHelp")}</p>
        {connectionFields.map((field, index) => (
          <div
            key={index}
            role="group"
            aria-label={text("connectionFieldNumber", { number: index + 1 })}
          >
            <TextInput
              id={`profile-connection-key-${index}`}
              labelText={text("fieldKey")}
              value={field.key || ""}
              onChange={(event) =>
                updateField(index, "key", event.target.value)
              }
            />
            <TextInput
              id={`profile-connection-label-${index}`}
              labelText={text("fieldLabel")}
              value={field.labelKey || ""}
              onChange={(event) =>
                updateField(index, "labelKey", event.target.value)
              }
            />
            <Select
              id={`profile-connection-kind-${index}`}
              labelText={text("inputKind")}
              value={field.inputKind || ""}
              onChange={(event) =>
                updateField(index, "inputKind", event.target.value)
              }
            >
              <SelectItem value="" text={text("choose")} />
              {[
                "TEXT",
                "NUMBER",
                "SELECT",
                "BOOLEAN",
                "SECRET",
                "FILE_PATH",
              ].map((value) => (
                <SelectItem
                  key={value}
                  value={value}
                  text={text(`inputKind.${value}`)}
                />
              ))}
            </Select>
            <Select
              id={`profile-connection-required-${index}`}
              labelText={text("required")}
              value={String(field.required ?? "")}
              onChange={(event) =>
                updateField(
                  index,
                  "required",
                  event.target.value === ""
                    ? undefined
                    : event.target.value === "true",
                )
              }
            >
              <SelectItem value="" text={text("choose")} />
              <SelectItem value="true" text={text("yes")} />
              <SelectItem value="false" text={text("no")} />
            </Select>
            <ProfileConnectionOptions
              field={field}
              index={index}
              fields={connectionFields}
              onChange={(key, value) => updateField(index, key, value)}
              onValidityChange={onValueValidity}
            />
            <Button
              kind="ghost"
              size="sm"
              onClick={() => {
                // The next field moves up into this slot; after the last one
                // focus goes to the previous field, or to "Add connection field".
                focusAfterFieldChange(
                  connectionFields.length === 1
                    ? "profile-connection-add"
                    : `profile-connection-key-${Math.min(
                        index,
                        connectionFields.length - 2,
                      )}`,
                );
                change(
                  ["connectionFields"],
                  connectionFields.filter((_, current) => current !== index),
                );
              }}
            >
              {text("removeField")}
            </Button>
          </div>
        ))}
        <Button
          id="profile-connection-add"
          kind="tertiary"
          size="sm"
          onClick={() => {
            focusAfterFieldChange(
              `profile-connection-key-${connectionFields.length}`,
            );
            change(
              ["connectionFields"],
              [
                ...connectionFields,
                { key: "", labelKey: "", inputKind: "", choices: [] },
              ],
            );
          }}
        >
          {text("addField")}
        </Button>
      </fieldset>
      {error && (
        <div ref={errorRegion} role="alert" tabIndex={-1}>
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            title={text("error")}
            subtitle={error}
          />
        </div>
      )}
      {conflict && (
        <Button
          ref={reloadButton}
          kind="tertiary"
          onClick={() => reload({ returnToEditor: true })}
          disabled={saving}
        >
          {text("reload")}
        </Button>
      )}
      {saved && (
        <InlineNotification
          kind="success"
          lowContrast
          hideCloseButton
          title={text("saved")}
        />
      )}
      {dirty ? (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={text("saveBeforeRecognition")}
        />
      ) : (
        <>
          <ControlRecognitionDraftEditor
            ref={recognitionEditor}
            key={`${draftId}-${recognitionVersion}`}
            draftId={draftId}
            bridgeId={bridgeId}
            onStateChange={setRecognition}
            onSaved={reload}
          />
        </>
      )}
      {!dirty &&
        !recognition?.dirty &&
        !recognition?.saving &&
        validationIssues.length > 0 && (
          <InlineNotification
            kind="warning"
            lowContrast
            hideCloseButton
            title={text("validation")}
          >
            <ul>
              {validationIssues.map((issue, index) => (
                <li key={`${index}-${issue}`}>{issue}</li>
              ))}
            </ul>
          </InlineNotification>
        )}
      <div
        className="analyzer-type-draft-page__bar"
        data-testid="analyzer-type-draft-actions"
      >
        {notice}
        <div className="analyzer-type-draft-page__bar-row">
          <p className="analyzer-type-draft-page__bar-status">
            {intl.formatMessage({
              id: dirty
                ? "analyzerType.draft.status.unsavedSettings"
                : recognitionDirty
                  ? "analyzerType.draft.status.unsavedRecognition"
                  : publishable
                    ? "analyzerType.draft.publish.ready.title"
                    : "analyzerType.draft.publish.review.title",
            })}
          </p>
          <div className="analyzer-type-draft-page__bar-buttons">
            {closeAction && (
              <Button kind="ghost" onClick={closeAction.onClick}>
                {closeAction.label}
              </Button>
            )}
            {/* One save: the settings, or the recognition once they are saved. */}
            <Button
              kind={dirty || recognitionDirty ? "primary" : "secondary"}
              disabled={
                recognitionDirty ? !canSaveRecognition : !canSaveSettings
              }
              onClick={
                recognitionDirty
                  ? () => recognitionEditor.current?.save()
                  : save
              }
            >
              {recognitionDirty
                ? intl.formatMessage({ id: "analyzerType.recognition.save" })
                : text("save")}
            </Button>
            {publishAction && (
              <Button
                kind={dirty || recognitionDirty ? "secondary" : "primary"}
                disabled={!publishable || publishAction.busy}
                onClick={publishAction.onClick}
              >
                {publishAction.label}
              </Button>
            )}
          </div>
        </div>
      </div>
    </section>
  );
};

export default ProfileDraftEditor;
