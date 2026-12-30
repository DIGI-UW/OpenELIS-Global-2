import React from "react";
import { Field, useFormikContext } from "formik";
import { useIntl } from "react-intl";
import { TextInput } from "@carbon/react";
import { usePatientFormContext } from "../PatientFormContext";
import { getPhoneFormatHint } from "../../phoneFormatHint";
import type { FieldItem } from "../types";

type FieldProps = { item: FieldItem };

export function EcLastNameField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  const { configurationProperties, blockInvalidName } = usePatientFormContext();
  return (
    <Field name="patientContact.person.lastName">
      {({ field }: any) => (
        <TextInput
          value={values.patientContact?.person?.lastName || ""}
          name={field.name}
          labelText={intl.formatMessage({
            id: "patientcontact.person.lastname",
          })}
          id={field.name}
          onChange={blockInvalidName(
            configurationProperties.LAST_NAME_REGEX,
            values.patientContact?.person?.lastName,
          )}
          placeholder={intl.formatMessage({
            id: "patient.emergency.lastname",
          })}
        />
      )}
    </Field>
  );
}

export function EcFirstNameField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  const { configurationProperties, blockInvalidName } = usePatientFormContext();
  return (
    <Field name="patientContact.person.firstName">
      {({ field }: any) => (
        <TextInput
          value={values.patientContact?.person?.firstName || ""}
          name={field.name}
          labelText={intl.formatMessage({
            id: "patientcontact.person.firstname",
          })}
          id={field.name}
          onChange={(e) =>
            blockInvalidName(
              configurationProperties.FIRST_NAME_REGEX,
              values.patientContact?.person?.firstName,
            )(e)
          }
          placeholder={intl.formatMessage({
            id: "patient.emergency.firstname",
          })}
        />
      )}
    </Field>
  );
}

export function EcEmailField(_: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched } = useFormikContext<any>();
  const { validationText } = usePatientFormContext();
  return (
    <Field name="patientContact.person.email">
      {({ field }: any) => (
        <TextInput
          value={values.patientContact?.person?.email || ""}
          name={field.name}
          labelText={intl.formatMessage({
            id: "patientcontact.person.email",
          })}
          id={field.name}
          placeholder={intl.formatMessage({
            id: "patient.emergency.email",
          })}
          invalid={Boolean(
            errors.patientContact?.person?.email &&
            touched.patientContact?.person?.email,
          )}
          invalidText={validationText(errors.patientContact?.person?.email)}
        />
      )}
    </Field>
  );
}

export function EcPhoneField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  const { configurationProperties, phoneValidation, handlePhoneValidation } =
    usePatientFormContext();
  return (
    <Field name="patientContact.person.primaryPhone">
      {({ field }: any) => (
        <TextInput
          value={values.patientContact?.person?.primaryPhone || ""}
          name={field.name}
          id="contactPhone"
          onBlur={(e) => {
            handlePhoneValidation(e);
          }}
          labelText={intl.formatMessage(
            {
              id: "patient.label.contactphone",
              defaultMessage: "Contact Phone: {PHONE_FORMAT}",
            },
            { PHONE_FORMAT: "" },
          )}
          helperText={getPhoneFormatHint(intl, configurationProperties)}
          invalid={!phoneValidation.contactPhone.status}
          invalidText={
            phoneValidation.contactPhone.status
              ? ""
              : phoneValidation.contactPhone.body
          }
          placeholder={intl.formatMessage({
            id: "patient.emergency.phone",
          })}
        />
      )}
    </Field>
  );
}
