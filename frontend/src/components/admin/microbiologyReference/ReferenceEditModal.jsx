import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  Checkbox,
  ComposedModal,
  InlineNotification,
  ModalBody,
  ModalFooter,
  ModalHeader,
  NumberInput,
  Select,
  SelectItem,
  TextArea,
  TextInput,
} from "@carbon/react";
import { useIntl } from "react-intl";
import { RequiredMarker } from "../../common/RequiredMarker";

const emptyValue = (fields) =>
  fields.reduce(
    (value, field) => ({
      ...value,
      [field.key]:
        field.type === "checkbox"
          ? true
          : field.type === "number"
            ? (field.defaultValue ?? null)
            : field.defaultValue || "",
    }),
    {},
  );

const ReferenceEditForm = ({ titleId, fields, value, onClose, onSave }) => {
  const intl = useIntl();
  const initialValue = useMemo(
    () => ({ ...emptyValue(fields), ...(value || {}) }),
    [fields, value],
  );
  const [draft, setDraft] = useState(initialValue);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [touched, setTouched] = useState(() => new Set());
  const mounted = useRef(true);

  useEffect(
    () => () => {
      mounted.current = false;
    },
    [],
  );

  const required = (field) =>
    typeof field.required === "function"
      ? field.required(value || {})
      : Boolean(field.required);

  const missing = (field) =>
    required(field) && !String(draft[field.key] ?? "").trim();

  const touch = (key) => setTouched((current) => new Set(current).add(key));

  const update = (key, next) => {
    touch(key);
    setDraft((current) => ({ ...current, [key]: next }));
  };

  const save = async () => {
    setSaving(true);
    setError("");
    try {
      await onSave(draft);
    } catch (requestError) {
      if (mounted.current) {
        setError(
          requestError.message ||
            intl.formatMessage({ id: "microbiology.admin.error.save" }),
        );
      }
    } finally {
      if (mounted.current) setSaving(false);
    }
  };

  return (
    <>
      <ModalHeader
        title={intl.formatMessage({ id: titleId })}
        closeModal={onClose}
      />
      <ModalBody>
        {error && (
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            title={intl.formatMessage({
              id: "microbiology.admin.error.title",
            })}
            subtitle={error}
          />
        )}
        <div className="microbiology-admin__form">
          {fields.map((field) => {
            const label = (
              <>
                {intl.formatMessage({ id: field.label })}
                <RequiredMarker required={required(field)} />
              </>
            );
            const validity =
              touched.has(field.key) && missing(field)
                ? {
                    invalid: true,
                    invalidText: intl.formatMessage({
                      id: "error.field.required",
                    }),
                  }
                : {};
            if (field.type === "dynamic-select") {
              return (
                <Select
                  key={field.key}
                  id={`microbiology-${field.key}`}
                  labelText={label}
                  {...validity}
                  onBlur={() => touch(field.key)}
                  value={draft[field.key] || ""}
                  disabled={field.disabledOnEdit && !!draft.id}
                  onChange={(event) => update(field.key, event.target.value)}
                >
                  <SelectItem value="" text="" />
                  {(field.options || []).map((option) => (
                    <SelectItem
                      key={option.id}
                      value={option.id}
                      text={
                        option.code
                          ? `${option.label} (${option.code})`
                          : option.label
                      }
                    />
                  ))}
                </Select>
              );
            }
            if (field.type === "select") {
              return (
                <Select
                  key={field.key}
                  id={`microbiology-${field.key}`}
                  labelText={label}
                  {...validity}
                  onBlur={() => touch(field.key)}
                  value={draft[field.key] || ""}
                  disabled={field.disabledOnEdit && !!draft.id}
                  onChange={(event) => update(field.key, event.target.value)}
                >
                  <SelectItem value="" text="" />
                  {field.options.map((option) => (
                    <SelectItem
                      key={option.value}
                      value={option.value}
                      text={intl.formatMessage({ id: option.label })}
                    />
                  ))}
                </Select>
              );
            }
            if (field.type === "textarea") {
              return (
                <TextArea
                  key={field.key}
                  id={`microbiology-${field.key}`}
                  labelText={label}
                  {...validity}
                  onBlur={() => touch(field.key)}
                  value={draft[field.key] || ""}
                  onChange={(event) => update(field.key, event.target.value)}
                />
              );
            }
            if (field.type === "number") {
              return (
                <NumberInput
                  key={field.key}
                  id={`microbiology-${field.key}`}
                  label={label}
                  {...validity}
                  onBlur={() => touch(field.key)}
                  value={draft[field.key] ?? ""}
                  min={field.min}
                  max={field.max}
                  step={field.step || 1}
                  allowEmpty
                  onChange={(event, state = {}) => {
                    const next = state.value ?? event.target.value;
                    update(field.key, next === "" ? null : Number(next));
                  }}
                />
              );
            }
            if (field.type === "checkbox") {
              return (
                <Checkbox
                  key={field.key}
                  id={`microbiology-${field.key}`}
                  labelText={label}
                  checked={!!draft[field.key]}
                  onChange={(_, detail) => update(field.key, detail.checked)}
                />
              );
            }
            return (
              <TextInput
                key={field.key}
                id={`microbiology-${field.key}`}
                labelText={label}
                {...validity}
                onBlur={() => touch(field.key)}
                value={draft[field.key] || ""}
                required={required(field)}
                disabled={field.disabledOnEdit && !!draft.id}
                onChange={(event) => update(field.key, event.target.value)}
              />
            );
          })}
        </div>
      </ModalBody>
      <ModalFooter
        primaryButtonText={intl.formatMessage({ id: "button.save" })}
        secondaryButtonText={intl.formatMessage({ id: "button.cancel" })}
        onRequestSubmit={save}
        onRequestClose={onClose}
        primaryButtonDisabled={saving || fields.some(missing)}
      />
    </>
  );
};

const ReferenceEditModal = ({ open, editorKey, onClose, ...formProps }) => (
  <ComposedModal open={open} onClose={onClose} size="sm">
    {open ? (
      <ReferenceEditForm key={editorKey} onClose={onClose} {...formProps} />
    ) : null}
  </ComposedModal>
);

export default ReferenceEditModal;
