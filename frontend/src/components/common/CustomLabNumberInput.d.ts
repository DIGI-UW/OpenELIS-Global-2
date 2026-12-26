import type { ChangeEvent, ComponentProps, ReactElement } from "react";
import type { TextInput } from "@carbon/react";

export interface CustomLabNumberInputProps extends Omit<
  ComponentProps<typeof TextInput>,
  "onChange" | "value"
> {
  value?: string;
  /** `rawValue` is passed only when the site uses alphanumeric lab numbers. */
  onChange?: (event: ChangeEvent<HTMLInputElement>, rawValue?: string) => void;
}

declare const CustomLabNumberInput: (
  props: CustomLabNumberInputProps,
) => ReactElement;
export default CustomLabNumberInput;
