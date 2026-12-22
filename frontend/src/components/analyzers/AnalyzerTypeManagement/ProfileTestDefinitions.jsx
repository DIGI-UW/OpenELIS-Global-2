import React from "react";
import { Button, Select, SelectItem, TextInput } from "@carbon/react";
import { useIntl } from "react-intl";
import { profileAuthoringMessage } from "./profileAuthoringMessages";
import ProfileStringList from "./ProfileStringList";
import useFocusAfterChange from "./useFocusAfterChange";

const ProfileTestDefinitions = ({ rows, onChange }) => {
  const intl = useIntl();
  // i18n-keys: analyzerType.editor.*
  const text = (key, values) => profileAuthoringMessage(intl, key, values);
  const focusAfterChange = useFocusAfterChange(rows);
  const update = (index, key, value) =>
    onChange(
      rows.map((row, current) => {
        if (current !== index) return row;
        const changed = { ...row };
        if (value === undefined) delete changed[key];
        else changed[key] = value;
        return changed;
      }),
    );
  return (
    <section aria-label={text("testDefinitions")}>
      <h4>{text("testDefinitions")}</h4>
      <p>{text("testDefinitionsHelp")}</p>
      {rows.map((row, index) => (
        <fieldset
          key={index}
          aria-label={text("testNumber", { number: index + 1 })}
          className="analyzer-type-modal__form"
        >
          <legend>{text("testNumber", { number: index + 1 })}</legend>
          {[
            ["test_code", "testCode"],
            ["test_name_hint", "testName"],
            ["loinc", "loinc"],
            ["unit", "testUnit"],
          ].map(([key, label]) => (
            <TextInput
              key={key}
              id={`profile-test-${index}-${key}`}
              labelText={text(label)}
              value={row[key] ?? ""}
              onChange={(event) =>
                update(
                  index,
                  key,
                  event.target.value === "" && key !== "unit"
                    ? undefined
                    : event.target.value,
                )
              }
            />
          ))}
          <Select
            id={`profile-test-${index}-result-type`}
            labelText={text("resultType")}
            aria-label={text("resultType")}
            value={row.result_type || ""}
            onChange={(event) =>
              update(index, "result_type", event.target.value || undefined)
            }
          >
            <SelectItem value="" text={text("choose")} />
            {["quantitative", "qualitative", "text"].map((value) => (
              <SelectItem
                key={value}
                value={value}
                text={text(`resultType.${value}`)}
              />
            ))}
          </Select>
          <ProfileStringList
            id={`test-${index}-aliases`}
            label={text("testAliases")}
            values={row.aliases || []}
            onChange={(values) =>
              update(index, "aliases", values.length ? values : undefined)
            }
          />
          {(row.result_type === "qualitative" || row.values) && (
            <ProfileStringList
              id={`test-${index}-values`}
              label={text("testValues")}
              values={row.values || []}
              onChange={(values) => {
                const hints = Object.fromEntries(
                  Object.entries(row.result_value_hints || {}).filter(([raw]) =>
                    values.includes(raw),
                  ),
                );
                const changed = { ...row, values };
                if (!values.length) delete changed.values;
                if (Object.keys(hints).length)
                  changed.result_value_hints = hints;
                else delete changed.result_value_hints;
                onChange(
                  rows.map((item, current) =>
                    current === index ? changed : item,
                  ),
                );
              }}
            />
          )}
          <Button
            kind="ghost"
            size="sm"
            onClick={() => {
              focusAfterChange(
                rows.length === 1
                  ? "profile-test-add"
                  : `profile-test-${Math.min(index, rows.length - 2)}-test_code`,
              );
              onChange(rows.filter((_, current) => current !== index));
            }}
          >
            {text("removeTest")}
          </Button>
        </fieldset>
      ))}
      <Button
        id="profile-test-add"
        kind="tertiary"
        size="sm"
        onClick={() => {
          focusAfterChange(`profile-test-${rows.length}-test_code`);
          onChange([...rows, {}]);
        }}
      >
        {text("addTest")}
      </Button>
    </section>
  );
};
export default ProfileTestDefinitions;
