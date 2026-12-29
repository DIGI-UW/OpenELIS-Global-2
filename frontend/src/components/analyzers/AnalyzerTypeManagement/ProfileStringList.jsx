import React, { useEffect, useRef } from "react";
import { Button, Select, SelectItem, TextInput } from "@carbon/react";
import { useIntl } from "react-intl";
import { profileAuthoringMessage } from "./profileAuthoringMessages";

const ProfileStringList = ({ id, label, values, choices, onChange }) => {
  const intl = useIntl();
  const text = (key) => profileAuthoringMessage(intl, key);
  // A keyboard user loses their place when the button they pressed disappears,
  // so the value (or button) that should take focus is remembered here.
  const inputs = useRef([]);
  const addButton = useRef(null);
  const focusAfterChange = useRef(null);
  useEffect(() => {
    const target = focusAfterChange.current;
    if (target === null) return;
    focusAfterChange.current = null;
    (target === "add" ? addButton.current : inputs.current[target])?.focus();
  }, [values]);
  return (
    <fieldset aria-label={label}>
      <legend>{label}</legend>
      {values.map((value, index) => (
        <div key={index}>
          {choices ? (
            <Select
              id={`profile-list-${id}-${index}`}
              ref={(element) => {
                inputs.current[index] = element;
              }}
              labelText={`${label} ${index + 1}`}
              value={value}
              onChange={(event) =>
                onChange(
                  values.map((item, current) =>
                    current === index ? event.target.value : item,
                  ),
                )
              }
            >
              <SelectItem value="" text={text("choose")} />
              {choices.map((choice) => (
                <SelectItem
                  key={choice}
                  value={choice}
                  text={text(`semantic.${choice}`)}
                />
              ))}
            </Select>
          ) : (
            <TextInput
              id={`profile-list-${id}-${index}`}
              ref={(element) => {
                inputs.current[index] = element;
              }}
              labelText={`${label} ${index + 1}`}
              value={value}
              onChange={(event) =>
                onChange(
                  values.map((item, current) =>
                    current === index ? event.target.value : item,
                  ),
                )
              }
            />
          )}
          <Button
            kind="ghost"
            size="sm"
            onClick={() => {
              // The next value moves up into this slot; after the last value
              // focus goes to the previous one, or to "Add value".
              focusAfterChange.current =
                values.length === 1
                  ? "add"
                  : Math.min(index, values.length - 2);
              onChange(values.filter((_, current) => current !== index));
            }}
          >
            {text("remove")}
          </Button>
        </div>
      ))}
      <Button
        ref={addButton}
        kind="tertiary"
        size="sm"
        onClick={() => {
          focusAfterChange.current = values.length;
          onChange([...values, ""]);
        }}
      >
        {text("add")}
      </Button>
    </fieldset>
  );
};

export default ProfileStringList;
