import React from "react";
import {
  Button,
  Checkbox,
  NumberInput,
  PasswordInput,
  Select,
  SelectItem,
  TextInput,
} from "@carbon/react";
import { useIntl } from "react-intl";
import isEqual from "lodash-es/isEqual";

const hasMessage = (intl, id) =>
  Boolean(id) && Object.prototype.hasOwnProperty.call(intl.messages, id);

const translated = (intl, id, fallbackId) =>
  intl.formatMessage({ id: hasMessage(intl, id) ? id : fallbackId });

const initialValue = (field) => {
  if (field.inputKind === "SECRET") {
    return "";
  }
  if (Object.prototype.hasOwnProperty.call(field, "currentValue")) {
    return field.currentValue;
  }
  if (field.defaultValue !== null && field.defaultValue !== undefined) {
    return field.defaultValue;
  }
  return field.inputKind === "BOOLEAN" ? false : "";
};

export const initializeConnectionValues = (fields = []) =>
  fields.reduce(
    (values, field) => ({ ...values, [field.key]: initialValue(field) }),
    {},
  );

const conditionIncludes = (expected, actual) =>
  Array.isArray(expected) && expected.some((value) => isEqual(value, actual));

export const isConnectionFieldVisible = (
  field,
  values,
  fields = [],
  visiting = new Set(),
) => {
  if (visiting.has(field.key)) {
    return false;
  }
  const condition = field.visibleWhen;
  if (!condition) {
    return true;
  }
  const nextVisiting = new Set(visiting);
  nextVisiting.add(field.key);
  const controllingField = fields.find(
    (candidate) => candidate.key === condition.fieldKey,
  );
  if (
    controllingField &&
    !isConnectionFieldVisible(controllingField, values, fields, nextVisiting)
  ) {
    return false;
  }
  const actual = values[condition.fieldKey];
  switch (condition.operator) {
    case "EQUALS":
      return isEqual(actual, condition.value);
    case "NOT_EQUALS":
      return !isEqual(actual, condition.value);
    case "IN":
      return conditionIncludes(condition.value, actual);
    case "NOT_IN":
      return (
        Array.isArray(condition.value) &&
        !conditionIncludes(condition.value, actual)
      );
    default:
      return false;
  }
};

const isMissing = (field, value, changedSecrets) => {
  if (!field.required) {
    return false;
  }
  if (field.inputKind === "SECRET") {
    return (
      !field.isSet &&
      (!changedSecrets.has(field.key) || String(value).trim() === "")
    );
  }
  return value === null || value === undefined || String(value).trim() === "";
};

const allowedRoots = (field) =>
  Array.isArray(field.allowedRoots) ? field.allowedRoots : [];

/** The path with "." and ".." resolved, or null when it is not absolute. */
const absolutePath = (value) => {
  // Compare Windows drive paths case-insensitively. Send the original text
  // to the Bridge, which validates it against its own filesystem.
  const drive = /^[a-z]:[\\/]/i.test(value);
  if (!drive && !value.startsWith("/")) {
    return null;
  }
  const root = drive ? value.slice(0, 2).toLowerCase() : "";
  const relative = drive
    ? value.slice(3).replaceAll("\\", "/").toLowerCase()
    : value.slice(1);
  const parts = [];
  relative.split("/").forEach((part) => {
    if (part === "..") {
      parts.pop();
    } else if (part !== "" && part !== ".") {
      parts.push(part);
    }
  });
  return `${root}/${parts.join("/")}`;
};

// The Bridge decides with links resolved; this catches what can be told from
// the text alone, so the step names the folders before a save is refused.
const isOutsideAllowedRoots = (field, value) => {
  const roots = allowedRoots(field);
  const text = value === null || value === undefined ? "" : String(value);
  if (roots.length === 0 || text.trim() === "") {
    return false;
  }
  const path = absolutePath(text.trim());
  return (
    path === null ||
    !roots.some((root) => {
      const base = absolutePath(root);
      return (
        base !== null &&
        (path === base ||
          path.startsWith(base.endsWith("/") ? base : `${base}/`))
      );
    })
  );
};

export const invalidConnectionFields = (
  fields = [],
  values = {},
  changedSecrets = new Set(),
) =>
  fields.filter(
    (field) =>
      isConnectionFieldVisible(field, values, fields) &&
      (isMissing(field, values[field.key], changedSecrets) ||
        isOutsideAllowedRoots(field, values[field.key])),
  );

export const serializeConnectionValues = (
  fields = [],
  values = {},
  changedSecrets = new Set(),
) => {
  const serialized = {};
  fields
    .filter((field) => isConnectionFieldVisible(field, values, fields))
    .forEach((field) => {
      const value = values[field.key];
      if (field.inputKind === "SECRET" && !changedSecrets.has(field.key)) {
        return;
      }
      // Omitted settings are preserved on update. Send an intentional clear of saved text.
      if (value === "" && field.inputKind === "TEXT" && field.currentValue) {
        serialized[field.key] = "";
        return;
      }
      if (value === null || value === undefined || value === "") {
        return;
      }
      if (field.inputKind === "NUMBER") {
        const number = Number(value);
        if (Number.isFinite(number)) {
          serialized[field.key] = number;
        }
        return;
      }
      serialized[field.key] =
        typeof value === "string" && field.inputKind !== "SELECT"
          ? value.trim()
          : value;
    });
  return serialized;
};

const REQUIRED = "analyzer.connection.validation.required";

const fieldError = (intl, field, value, submitAttempted, changedSecrets) => {
  if (submitAttempted && isMissing(field, value, changedSecrets)) {
    return intl.formatMessage({ id: REQUIRED });
  }
  if (submitAttempted && isOutsideAllowedRoots(field, value)) {
    return intl.formatMessage(
      { id: "analyzer.connection.validation.outsideAllowedRoots" },
      {
        folders: intl.formatList(allowedRoots(field), { type: "disjunction" }),
      },
    );
  }
  // The Bridge judged the saved value. Whether the field is filled in is
  // judged above from what is typed now, and an edited value has no verdict yet.
  const errorKey = field.validationErrors?.find((key) => key !== REQUIRED);
  const edited =
    field.inputKind === "SECRET"
      ? changedSecrets.has(field.key)
      : !isEqual(value, initialValue(field));
  if (!errorKey || edited) {
    return null;
  }
  return translated(intl, errorKey, "analyzer.connection.validation.invalid");
};

const AnalyzerConnectionFields = ({
  fields,
  values,
  changedSecrets,
  submitAttempted,
  onChange,
  suggestions = {},
}) => {
  const intl = useIntl();

  return (
    <div className="analyzer-setup__connect-fields">
      {fields
        .filter((field) => isConnectionFieldVisible(field, values, fields))
        .map((field) => {
          const id = `analyzer-connection-${field.key}`;
          const label = translated(
            intl,
            field.labelKey,
            "analyzer.connection.field.unavailable",
          );
          const helperText =
            allowedRoots(field).length > 0
              ? intl.formatMessage(
                  { id: "analyzer.connection.field.allowedRoots.help" },
                  {
                    folders: intl.formatList(allowedRoots(field), {
                      type: "disjunction",
                    }),
                  },
                )
              : hasMessage(intl, field.helpTextKey)
                ? intl.formatMessage({ id: field.helpTextKey })
                : undefined;
          const error = fieldError(
            intl,
            field,
            values[field.key],
            submitAttempted,
            changedSecrets,
          );
          const common = {
            id,
            invalid: Boolean(error),
            invalidText: error || "",
          };

          if (field.inputKind === "SELECT") {
            const choices = field.choices || [];
            const selectedIndex = choices.findIndex((choice) =>
              isEqual(choice.value, values[field.key]),
            );
            // DOM option values are strings; indexes preserve the profile's JSON
            // values, including distinct choices such as false and "false".
            return (
              <Select
                {...common}
                key={field.key}
                labelText={label}
                helperText={helperText}
                value={selectedIndex < 0 ? "" : String(selectedIndex)}
                onChange={(event) => {
                  const choice = choices[Number(event.target.value)];
                  if (event.target.value !== "" && choice) {
                    onChange(field, choice.value);
                  }
                }}
              >
                {selectedIndex < 0 && (
                  <SelectItem
                    disabled
                    value=""
                    text={intl.formatMessage({
                      id: "analyzer.connection.choice.select",
                    })}
                  />
                )}
                {choices.map((choice, index) => (
                  <SelectItem
                    key={index}
                    value={String(index)}
                    text={
                      hasMessage(intl, choice.labelKey)
                        ? intl.formatMessage({ id: choice.labelKey })
                        : String(choice.value)
                    }
                  />
                ))}
              </Select>
            );
          }

          if (field.inputKind === "NUMBER") {
            return (
              <NumberInput
                {...common}
                key={field.key}
                label={label}
                helperText={helperText}
                value={values[field.key] ?? ""}
                allowEmpty
                onChange={(event, data) =>
                  onChange(field, data?.value ?? event.target.value)
                }
              />
            );
          }

          if (field.inputKind === "BOOLEAN") {
            return (
              <Checkbox
                id={id}
                key={field.key}
                labelText={label}
                checked={Boolean(values[field.key])}
                onChange={(_, { checked }) => onChange(field, checked)}
              />
            );
          }

          if (field.inputKind === "SECRET") {
            return (
              <PasswordInput
                {...common}
                key={field.key}
                labelText={label}
                helperText={helperText}
                value={values[field.key] ?? ""}
                placeholder={field.isSet ? field.maskedValue : undefined}
                autoComplete="new-password"
                onChange={(event) => onChange(field, event.target.value)}
              />
            );
          }

          const offered = suggestions[field.key] || [];
          return (
            <div key={field.key}>
              <TextInput
                {...common}
                labelText={label}
                helperText={helperText}
                value={values[field.key] ?? ""}
                onChange={(event) => onChange(field, event.target.value)}
              />
              {offered.length > 0 && (
                <div
                  className="analyzer-setup__connect-suggestions"
                  data-testid={`analyzer-connection-${field.key}-received`}
                >
                  <span>
                    {intl.formatMessage({
                      id: "analyzer.connection.field.received",
                    })}
                  </span>
                  {offered.map((value) => (
                    <Button
                      key={value}
                      kind="ghost"
                      size="sm"
                      onClick={() => onChange(field, value)}
                    >
                      {value}
                    </Button>
                  ))}
                </div>
              )}
            </div>
          );
        })}
    </div>
  );
};

export default AnalyzerConnectionFields;
