import React, { useMemo, useState } from "react";
import { useIntl } from "react-intl";
import {
  Button,
  ComboBox,
  FilterableMultiSelect,
  InlineNotification,
  TextInput,
  Tile,
} from "@carbon/react";
import {
  createInstrument,
  updateInstrumentDetails,
} from "../../../services/analyzerService";
import { analyzerErrorText } from "../analyzerErrors";
import { includesComboBoxText } from "../comboBoxSearch";
import "./InstrumentDetailsForm.css";

const text = (value) => (value == null ? "" : String(value));

const refused = (response) =>
  !response || typeof response.status === "number" || Boolean(response.error);

/**
 * The inline form that adds an instrument which does not send results, or
 * edits any instrument's description (OGC-1015 FR-A2). A connected analyzer's
 * name, lab units and tests come from its setup, so only its kind and its
 * descriptive fields are edited here.
 *
 * @param {object} props
 * @param {object|null} props.instrument the listed instrument, or null to add one
 * @param {Array<{id:string,code:string,label:string,active:boolean}>} props.kinds
 * @param {Array<{id:string|number,name:string}>} props.labUnits
 * @param {Array<{id:string,value:string}>} props.testOptions
 * @param {(name:string) => void} props.onSaved called with the saved name
 * @param {() => void} props.onCancel
 */
const InstrumentDetailsForm = ({
  instrument,
  kinds,
  labUnits,
  testOptions,
  onSaved,
  onCancel,
}) => {
  const intl = useIntl();
  const editing = Boolean(instrument);
  const whole = !editing || instrument.sendsResults === false;
  const [name, setName] = useState(text(instrument?.name));
  const [kindId, setKindId] = useState(text(instrument?.kindId));
  const [makeModel, setMakeModel] = useState(text(instrument?.makeModel));
  const [serialNumber, setSerialNumber] = useState(
    text(instrument?.serialNumber),
  );
  const [assetTag, setAssetTag] = useState(text(instrument?.assetTag));
  const [location, setLocation] = useState(text(instrument?.location));
  const [labUnitIds, setLabUnitIds] = useState(
    (instrument?.testUnitIds || []).map(String),
  );
  const [usedForTestIds, setUsedForTestIds] = useState(
    (instrument?.usedForTestIds || []).map(String),
  );
  const [submitAttempted, setSubmitAttempted] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  const kindItems = useMemo(
    () => kinds.filter((kind) => kind.active || kind.id === kindId),
    [kinds, kindId],
  );
  const selectedKind = kinds.find((kind) => kind.id === kindId) || null;
  const unitItems = useMemo(
    () => labUnits.map((unit) => ({ id: String(unit.id), text: unit.name })),
    [labUnits],
  );
  const testItems = useMemo(() => {
    const items = testOptions.map((test) => ({
      id: String(test.id),
      text: test.value,
    }));
    const known = new Set(items.map((item) => item.id));
    usedForTestIds
      .filter((id) => !known.has(id))
      .forEach((id) => items.push({ id, text: id }));
    return items;
  }, [testOptions, usedForTestIds]);
  const selectedUnits = unitItems.filter((unit) =>
    labUnitIds.includes(unit.id),
  );
  const selectedTests = testItems.filter((test) =>
    usedForTestIds.includes(test.id),
  );

  const missingName = whole && !name.trim();
  const missingKind = !kindId;
  const missingTests = whole && usedForTestIds.length === 0;

  const save = () => {
    setSubmitAttempted(true);
    setError("");
    if (missingName || missingKind || missingTests) {
      return;
    }
    const payload = {
      kindId,
      makeModel,
      serialNumber,
      assetTag,
      location,
      ...(whole ? { name, labUnitIds, usedForTestIds } : {}),
    };
    const done = (response) => {
      setSaving(false);
      if (refused(response)) {
        setError(
          analyzerErrorText(
            intl,
            response,
            "analyzer.instrument.error.generic",
          ),
        );
        return;
      }
      onSaved(response.name || name);
    };
    setSaving(true);
    if (editing) {
      updateInstrumentDetails(String(instrument.id), payload, done);
    } else {
      createInstrument(payload, done);
    }
  };

  return (
    <Tile className="instrument-details-form" data-testid="instrument-form">
      <h2 className="instrument-details-form__title">
        {editing
          ? intl.formatMessage(
              { id: "analyzer.instrument.form.titleEdit" },
              { name: instrument.name },
            )
          : intl.formatMessage({ id: "analyzer.instrument.form.titleNew" })}
      </h2>
      <p className="instrument-details-form__hint">
        {intl.formatMessage({
          id: whole
            ? "analyzer.instrument.form.hint"
            : "analyzer.instrument.form.connectedHint",
        })}
      </p>
      <div className="instrument-details-form__fields">
        <TextInput
          id="instrument-name"
          labelText={intl.formatMessage({
            id: whole ? "analyzer.field.nameRequired" : "analyzer.field.name",
          })}
          value={name}
          maxLength={100}
          readOnly={!whole}
          onChange={(event) => setName(event.target.value)}
          invalid={submitAttempted && missingName}
          invalidText={intl.formatMessage({
            id: "analyzer.instrument.error.nameRequired",
          })}
        />
        <ComboBox
          id="instrument-kind"
          titleText={intl.formatMessage({ id: "analyzer.field.kindRequired" })}
          placeholder={intl.formatMessage({
            id: "analyzer.field.kind.placeholder",
          })}
          items={kindItems}
          selectedItem={selectedKind}
          itemToString={(kind) => kind?.label || ""}
          shouldFilterItem={includesComboBoxText}
          onChange={({ selectedItem }) => setKindId(selectedItem?.id || "")}
          invalid={submitAttempted && missingKind}
          invalidText={intl.formatMessage({
            id: "analyzer.instrument.error.kindRequired",
          })}
        />
        <TextInput
          id="instrument-make-model"
          labelText={intl.formatMessage({ id: "analyzer.field.makeModel" })}
          value={makeModel}
          maxLength={200}
          onChange={(event) => setMakeModel(event.target.value)}
        />
        <TextInput
          id="instrument-serial-number"
          labelText={intl.formatMessage({ id: "analyzer.field.serialNumber" })}
          value={serialNumber}
          maxLength={100}
          onChange={(event) => setSerialNumber(event.target.value)}
        />
        <TextInput
          id="instrument-asset-tag"
          labelText={intl.formatMessage({ id: "analyzer.field.assetTag" })}
          value={assetTag}
          maxLength={100}
          onChange={(event) => setAssetTag(event.target.value)}
        />
        <TextInput
          id="instrument-location"
          labelText={intl.formatMessage({ id: "analyzer.field.location" })}
          value={location}
          maxLength={200}
          onChange={(event) => setLocation(event.target.value)}
        />
        {whole && (
          <FilterableMultiSelect
            id="instrument-lab-units"
            titleText={intl.formatMessage({ id: "analyzer.field.labUnits" })}
            placeholder={intl.formatMessage({
              id: "analyzer.field.labUnits.placeholder",
            })}
            items={unitItems}
            initialSelectedItems={selectedUnits}
            itemToString={(item) => item?.text || ""}
            onChange={({ selectedItems }) =>
              setLabUnitIds((selectedItems || []).map((item) => item.id))
            }
          />
        )}
        {whole && (
          <FilterableMultiSelect
            id="instrument-used-for"
            titleText={intl.formatMessage({ id: "analyzer.field.usedFor" })}
            placeholder={intl.formatMessage({
              id: "analyzer.field.usedFor.placeholder",
            })}
            helperText={intl.formatMessage({
              id: "analyzer.field.usedForHelp",
            })}
            items={testItems}
            initialSelectedItems={selectedTests}
            itemToString={(item) => item?.text || ""}
            onChange={({ selectedItems }) =>
              setUsedForTestIds((selectedItems || []).map((item) => item.id))
            }
            invalid={submitAttempted && missingTests}
            invalidText={intl.formatMessage({
              id: "analyzer.instrument.error.usedForRequired",
            })}
          />
        )}
      </div>
      {error && (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={error}
          data-testid="instrument-form-error"
        />
      )}
      <div className="instrument-details-form__actions">
        <Button
          kind="primary"
          size="md"
          disabled={saving}
          onClick={save}
          data-testid="instrument-form-save"
        >
          {intl.formatMessage({ id: "label.button.save" })}
        </Button>
        <Button
          kind="ghost"
          size="md"
          disabled={saving}
          onClick={onCancel}
          data-testid="instrument-form-cancel"
        >
          {intl.formatMessage({ id: "label.button.cancel" })}
        </Button>
      </div>
    </Tile>
  );
};

export default InstrumentDetailsForm;
