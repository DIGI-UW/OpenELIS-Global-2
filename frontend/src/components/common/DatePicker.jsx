import React, {
  Children,
  cloneElement,
  forwardRef,
  isValidElement,
  useMemo,
  useRef,
} from "react";
import { DatePicker as CarbonDatePicker } from "@carbon/react";
import useTypedDateCommit from "./useTypedDateCommit";

let pickers = 0;

const ISO_DAY = /^(\d{4})-(\d{2})-(\d{2})$/;

/**
 * A `yyyy-MM-dd` value as that local day. Carbon's range plugin writes both
 * fields from `new Date(value)`, which reads such a string as midnight UTC: a
 * browser west of UTC showed the day before the one the page held (OGC-1496).
 * A single picker parses through flatpickr, which keeps the local day.
 */
const localDay = (value) => {
  const match = typeof value === "string" ? ISO_DAY.exec(value.trim()) : null;
  if (!match) {
    return value;
  }
  const [year, month, day] = match.slice(1).map(Number);
  const date = new Date(year, month - 1, day);
  return date.getMonth() === month - 1 && date.getDate() === day ? date : value;
};

const localDays = (value) =>
  Array.isArray(value) ? value.map(localDay) : localDay(value);

/**
 * Carbon's DatePicker with typed dates committed (OGC-1635): a date typed into
 * the field reaches onChange when the user clicks elsewhere, tabs or presses
 * Enter, and text that is not a date stays in the field, marked, while the date
 * is cleared. Use it in place of the Carbon DatePicker; the props are the same.
 * It attaches on focus, and on a click or key press too: a field that had focus
 * from the start (autoFocus) got it before Carbon made the calendar.
 */
export const DatePicker = forwardRef(function DatePicker(
  { children, invalid, value, ...props },
  ref,
) {
  const range = props.datePickerType === "range";
  const localValue = useMemo(
    () => (range ? localDays(value) : value),
    [range, value],
  );
  const key = useRef(null);
  if (key.current === null) {
    pickers += 1;
    key.current = `date-picker-${pickers}`;
  }
  const typedDate = useTypedDateCommit();
  const typedInput = typedDate.input(key.current);
  let first = true;
  const inputs = Children.map(children, (child) => {
    if (!isValidElement(child)) {
      return child;
    }
    const message = first ? typedInput.invalidText : undefined;
    first = false;
    return cloneElement(child, {
      onFocus: (event) => {
        typedInput.onFocus(event);
        child.props.onFocus?.(event);
      },
      onMouseDown: (event) => {
        typedInput.onFocus(event);
        child.props.onMouseDown?.(event);
      },
      onKeyDown: (event) => {
        typedInput.onFocus(event);
        child.props.onKeyDown?.(event);
      },
      invalidText: message || child.props.invalidText,
    });
  });
  return (
    <CarbonDatePicker
      ref={ref}
      {...props}
      {...(value === undefined ? {} : { value: localValue })}
      invalid={Boolean(invalid) || typedDate.picker(key.current).invalid}
    >
      {inputs}
    </CarbonDatePicker>
  );
});

export default DatePicker;
