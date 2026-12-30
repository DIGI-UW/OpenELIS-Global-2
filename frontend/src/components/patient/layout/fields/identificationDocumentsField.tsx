import React from "react";
import { useFormikContext } from "formik";
import IdentificationDocuments from "../../IdentificationDocuments";
import { usePatientFormContext } from "../PatientFormContext";
import type { FieldItem } from "../types";

type FieldProps = { item: FieldItem };

export function IdentificationDocumentsField(_: FieldProps) {
  const { values, setFieldValue } = useFormikContext<any>();
  const { selectedPatient, parentDisabled } = usePatientFormContext();
  return (
    <IdentificationDocuments
      patientId={selectedPatient?.patientPK || null}
      pendingDocuments={values.idDocuments || []}
      onDocumentsChange={(docs: unknown) => setFieldValue("idDocuments", docs)}
      disabled={parentDisabled}
    />
  );
}
