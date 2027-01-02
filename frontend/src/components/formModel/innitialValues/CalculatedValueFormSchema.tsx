export interface CalculatedValueFormModel {
  id: number | undefined;
  name: string;
  operations: Array<OperationModel>;
  sampleId: number;
  testId: number;
  result: string;
  note: string;
  toggled: boolean;
  active: boolean;
  lastupdated?: number;
}
export type OperationType =
  | "TEST_RESULT"
  | "MATH_FUNCTION"
  | "INTEGER"
  | "PATIENT_ATTRIBUTE"
  | "ANSWER"
  | "";

export interface OperationModel {
  id: number;
  order: number;
  type: OperationType;
  value: string | number;
  sampleId: number;
  componentId?: string | number;
}

export const CalculatedValueFormValues: CalculatedValueFormModel = {
  id: null,
  name: null,
  sampleId: null,
  testId: null,
  result: "",
  note: "",
  toggled: true,
  active: true,
  operations: [
    {
      id: null,
      order: null,
      type: "TEST_RESULT",
      value: null,
      sampleId: null,
    },
  ],
};
