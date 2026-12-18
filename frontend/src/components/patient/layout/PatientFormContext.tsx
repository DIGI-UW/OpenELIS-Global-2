import React, { createContext, useContext } from "react";
import type { AddressHierarchyLevel, PatientRecord } from "../types";

// Everything a field component needs that is NOT already in Formik's own
// context. Fields pull Formik values/errors/setFieldValue from useFormikContext
// and config/lookups/handlers from here.

type ConfigurationItem = {
  id?: string;
  value?: string;
  name?: string;
  label?: string;
  [key: string]: unknown;
};

type PhoneStatus = { body: string; status: boolean };

export type PatientFormContextValue = {
  configurationProperties: Record<string, string | undefined>;
  selectedPatient?: PatientRecord;
  parentDisabled: boolean;
  isReadOnly: boolean;
  propError?: (key: string) => string | undefined;

  validationText: (message: unknown) => string;
  blockInvalidName: (
    regexSource: string | undefined,
    currentValue: string | undefined,
  ) => (event: { target: { value: string } }) => void;

  // Identity section
  aliasLabel: string;
  handleSubjectNoValidation: (
    numberType: string,
    fieldId: string,
    numberValue: string,
  ) => unknown;
  handlePhotoChange: (
    photo: unknown,
    setFieldValue: (field: string, value: unknown) => void,
  ) => void;

  // DOB / age trio coupling — the handlers need validateForm + current values
  // so they live in the parent and are called via context.
  handleDatePickerChange: (
    setFieldValue: (
      field: string,
      value: unknown,
      shouldValidate?: boolean,
    ) => void,
    date: string,
    values: Record<string, unknown>,
    validateForm?: (values?: unknown) => unknown,
  ) => void;
  handleAgePartChange: (
    field: "years" | "months" | "days",
    event: { stopPropagation: () => void; target: { value: string } },
    values: Record<string, unknown>,
    setFieldValue: (
      field: string,
      value: unknown,
      shouldValidate?: boolean,
    ) => void,
    validateForm?: (values?: unknown) => unknown,
  ) => void;

  // Phone validation (primary + contact share a single state bag)
  phoneValidation: {
    primaryPhone: PhoneStatus;
    contactPhone: PhoneStatus;
  };
  handlePhoneValidation: (event: {
    target: { id: string; value: string };
  }) => void;

  // Address — legacy
  healthRegions: ConfigurationItem[];
  healthDistricts: ConfigurationItem[];
  handleRegionSelection: (
    event: { target: { value: string } },
    values: Record<string, unknown>,
  ) => void;

  // Address — new hierarchy (CSV-configured)
  addressHierarchyLevels: AddressHierarchyLevel[];
  addressHierarchyValues: Record<string, AddressHierarchyLevel[]>;
  handleAddressHierarchySelection: (
    levelIndex: number,
    selectedId: string,
    setFieldValue: (field: string, value: unknown) => void,
  ) => void;
  handleAddressSearchSelect: (
    hierarchyLevels: unknown,
    setFieldValue: (field: string, value: unknown) => void,
  ) => void;
  getAddressLevelLabel: (level: AddressHierarchyLevel) => string;
  getAddressLevelIndex: (level: AddressHierarchyLevel) => number;
  getAddressRenderLevels: () => AddressHierarchyLevel[];

  // Additional-info lookups + defaults
  educationList: ConfigurationItem[];
  maritalStatuses: ConfigurationItem[];
  defaultNationality: string;
};

const PatientFormContext = createContext<PatientFormContextValue | null>(null);

export const PatientFormContextProvider = PatientFormContext.Provider;

export function usePatientFormContext(): PatientFormContextValue {
  const ctx = useContext(PatientFormContext);
  if (!ctx) {
    throw new Error(
      "usePatientFormContext must be used inside <PatientFormContextProvider>",
    );
  }
  return ctx;
}
