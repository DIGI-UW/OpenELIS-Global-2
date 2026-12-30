import type { ComponentType, FocusEvent, ReactNode } from "react";

export interface SearchableSelectOption {
  id: string | number;
  value: string;
}

export interface SearchableSelectProps {
  id: string;
  labelText: ReactNode;
  options?: SearchableSelectOption[];
  value?: string | number | null;
  /** Receives the chosen id as a string, or "" when the choice is cleared. */
  onChange: (id: string) => void;
  placeholder?: string;
  helperText?: ReactNode;
  invalid?: boolean;
  invalidText?: ReactNode;
  disabled?: boolean;
  size?: "sm" | "md" | "lg";
  className?: string;
  required?: boolean;
  hideLabel?: boolean;
  onBlur?: (event: FocusEvent<HTMLInputElement>) => void;
}

declare const SearchableSelect: ComponentType<SearchableSelectProps>;
export default SearchableSelect;
