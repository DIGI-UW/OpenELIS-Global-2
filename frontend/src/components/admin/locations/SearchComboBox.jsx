import React, { useEffect, useRef, useState } from "react";
import { ComboBox } from "@carbon/react";

/**
 * A typeahead over server records: after two typed characters, `search(text)`
 * resolves to the options, each `{id, text, sub}`, shown as the text and a
 * muted line telling records of one name apart, which runs on after the text
 * so that its start (a code) stays in view when the end is cut. A search that finds more than
 * it returns resolves to `{options, more: true}` instead, and the list ends
 * with `moreText`, in the muted style of the second lines, which cannot be
 * picked. The chosen record is kept among the
 * options, so it stays selected while the user types another search. Shared by
 * the area picker (LocationComboBox) and the supervising facility picker
 * (FacilityComboBox).
 */
const MORE_ID = "search-combo-box-more";

const SearchComboBox = ({
  id,
  titleText,
  placeholder,
  helperText,
  invalid,
  invalidText,
  selected,
  onChange,
  disabled,
  search,
  moreText,
}) => {
  const [found, setFound] = useState([]);
  const timer = useRef(null);
  const items =
    selected && !found.some((item) => item.id === selected.id)
      ? [selected, ...found]
      : found;

  useEffect(
    () => () => {
      if (timer.current) {
        clearTimeout(timer.current);
      }
    },
    [],
  );

  const onInputChange = (text) => {
    if (timer.current) {
      clearTimeout(timer.current);
    }
    if (!text || text.trim().length < 2) {
      return;
    }
    timer.current = setTimeout(() => {
      search(text)
        .then((result) => {
          const options = Array.isArray(result)
            ? result
            : (result && result.options) || [];
          setFound(
            result && result.more
              ? [...options, { id: MORE_ID, text: moreText, disabled: true }]
              : options,
          );
        })
        .catch(() => setFound([]));
    }, 300);
  };

  return (
    <ComboBox
      id={id}
      titleText={titleText}
      placeholder={placeholder}
      helperText={helperText}
      invalid={invalid}
      invalidText={invalidText}
      disabled={disabled}
      items={items}
      itemToString={(item) => (item ? item.text || item.name : "")}
      itemToElement={(item) =>
        item && item.id === MORE_ID ? (
          <span className="cds--label locationsSearchMore">{item.text}</span>
        ) : item ? (
          <span>
            {item.text || item.name}
            {item.sub ? (
              <span className="cds--label locationsSearchSub">
                {" "}
                · {item.sub}
              </span>
            ) : null}
          </span>
        ) : null
      }
      selectedItem={
        selected
          ? items.find((item) => item.id === selected.id) || selected
          : null
      }
      onInputChange={onInputChange}
      onChange={({ selectedItem }) => onChange(selectedItem || null)}
    />
  );
};

export default SearchComboBox;
