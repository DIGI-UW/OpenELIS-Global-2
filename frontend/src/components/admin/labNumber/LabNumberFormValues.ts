export interface LabNumberFormValues {
  labNumberType: "ALPHANUM" | "SITEYEARNUM" | "CUSTOM";
  usePrefix: boolean;
  alphanumPrefix: string;
  labNumberTemplate: string;
}

export const DEFAULT_LAB_NUMBER_TEMPLATE = "{PREFIX}-{YYYY}-{SEQ:5}";

export default {
  labNumberType: "ALPHANUM",
  usePrefix: false,
  alphanumPrefix: "",
  labNumberTemplate: DEFAULT_LAB_NUMBER_TEMPLATE,
} as LabNumberFormValues;
