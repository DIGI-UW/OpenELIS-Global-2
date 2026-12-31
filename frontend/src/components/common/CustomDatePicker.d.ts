import type { AriaAttributes, ReactElement, ReactNode } from "react";

export interface CustomDatePickerProps {
  id: string;
  labelText: ReactNode;
  value?: string;
  /** Called with the date in the site's format, or "" once it is cleared. */
  onChange: (date: string) => void;
  className?: string;
  /** Show `value` as it changes, not only the value first given. */
  updateStateValue?: boolean;
  disallowFutureDate?: boolean;
  disallowPastDate?: boolean;
  futureDateText?: string;
  pastDateText?: string;
  hideLabel?: boolean;
  helperText?: ReactNode;
  invalid?: boolean;
  invalidText?: ReactNode;
  disabled?: boolean;
  "aria-required"?: AriaAttributes["aria-required"];
  /** Passed by some forms; the picker does not read these. */
  name?: string;
  autofillDate?: boolean;
}

declare const CustomDatePicker: (props: CustomDatePickerProps) => ReactElement;
export default CustomDatePicker;
