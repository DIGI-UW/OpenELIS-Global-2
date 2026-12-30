import React from "react";
import { Field, useFormikContext } from "formik";
import { useIntl } from "react-intl";
import { TextInput, RadioButton, RadioButtonGroup } from "@carbon/react";
import CustomDatePicker from "../../../common/CustomDatePicker";
import PatientImageSelector from "../../photoManagement/uploadPhoto/PatientImageSelector";
import { RequiredMarker, requiredProps } from "../../../common/RequiredMarker";
import { usePatientFormContext } from "../PatientFormContext";
import { getPhoneFormatHint } from "../../phoneFormatHint";
import type { FieldItem } from "../types";

type FieldProps = { item: FieldItem };

export function PhotoField(_: FieldProps) {
  const { values, setFieldValue } = useFormikContext<any>();
  const { parentDisabled, isReadOnly, handlePhotoChange } =
    usePatientFormContext();
  return (
    <PatientImageSelector
      value={values.photo}
      onChange={(photo: unknown) => handlePhotoChange(photo, setFieldValue)}
      required={false}
      disabled={parentDisabled || isReadOnly}
    />
  );
}

export function SubjectNumberField(_: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched } = useFormikContext<any>();
  const { handleSubjectNoValidation } = usePatientFormContext();
  return (
    <Field name="subjectNumber">
      {({ field }: any) => (
        <>
          <TextInput
            value={values.subjectNumber || ""}
            name={field.name}
            labelText={intl.formatMessage({ id: "patient.subject.number" })}
            id={field.name}
            invalid={errors.subjectNumber && touched.subjectNumber}
            invalidText={errors.subjectNumber}
            onMouseOut={() => {
              handleSubjectNoValidation(
                "subjectNumber",
                "subjectNumberID",
                values.subjectNumber,
              );
            }}
            placeholder={intl.formatMessage({
              id: "patient.information.healthid",
            })}
          />
        </>
      )}
    </Field>
  );
}

export function NationalIdField({ item }: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched } = useFormikContext<any>();
  const { handleSubjectNoValidation, validationText, propError } =
    usePatientFormContext();
  return (
    <Field name="nationalId">
      {({ field }: any) => (
        <TextInput
          value={values.nationalId || ""}
          name={field.name}
          labelText={
            <>
              {intl.formatMessage({ id: "patient.natioanalid" })}
              <RequiredMarker required={item.required} />
            </>
          }
          {...requiredProps(item.required)}
          id={field.name}
          invalid={Boolean(
            (errors.nationalId && touched.nationalId) ||
            propError?.("patientProperties.nationalId"),
          )}
          invalidText={validationText(
            errors.nationalId || propError?.("patientProperties.nationalId"),
          )}
          onMouseOut={() => {
            handleSubjectNoValidation(
              "nationalId",
              "nationalID",
              values.nationalId,
            );
          }}
          placeholder={intl.formatMessage({
            id: "patient.information.nationalid",
          })}
        />
      )}
    </Field>
  );
}

export function LastNameField(_: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched } = useFormikContext<any>();
  const { configurationProperties, blockInvalidName } = usePatientFormContext();
  return (
    <Field name="lastName">
      {({ field }: any) => (
        <TextInput
          value={values.lastName || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.last.name" })}
          id={field.name}
          invalid={errors.lastName && touched.lastName}
          invalidText={errors.lastName}
          placeholder={intl.formatMessage({
            id: "patient.information.lastname",
          })}
          onChange={blockInvalidName(
            configurationProperties.LAST_NAME_REGEX,
            values.lastName,
          )}
        />
      )}
    </Field>
  );
}

export function FirstNameField(_: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched } = useFormikContext<any>();
  const { configurationProperties, blockInvalidName } = usePatientFormContext();
  return (
    <Field name="firstName">
      {({ field }: any) => (
        <TextInput
          value={values.firstName || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.first.name" })}
          id={field.name}
          invalid={errors.firstName && touched.firstName}
          invalidText={errors.firstName}
          placeholder={intl.formatMessage({
            id: "patient.information.firstname",
          })}
          onChange={blockInvalidName(
            configurationProperties.FIRST_NAME_REGEX,
            values.firstName,
          )}
        />
      )}
    </Field>
  );
}

export function AkaField(_: FieldProps) {
  const { values } = useFormikContext<any>();
  const { aliasLabel } = usePatientFormContext();
  return (
    <Field name="aka">
      {({ field }: any) => (
        <TextInput
          value={values.aka || ""}
          name={field.name}
          labelText={aliasLabel}
          id={field.name}
        />
      )}
    </Field>
  );
}

export function PrimaryPhoneField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  const { configurationProperties, phoneValidation, handlePhoneValidation } =
    usePatientFormContext();
  return (
    <Field name="primaryPhone">
      {({ field }: any) => (
        <TextInput
          value={values.primaryPhone || ""}
          name={field.name}
          onBlur={(e: any) => {
            handlePhoneValidation(e);
          }}
          id="primaryPhone"
          labelText={intl.formatMessage(
            {
              id: "patient.label.primaryphone",
              defaultMessage: "Phone: {PHONE_FORMAT}",
            },
            { PHONE_FORMAT: "" },
          )}
          helperText={getPhoneFormatHint(intl, configurationProperties)}
          invalid={!phoneValidation.primaryPhone.status}
          invalidText={
            phoneValidation.primaryPhone.status
              ? ""
              : phoneValidation.primaryPhone.body
          }
          placeholder={intl.formatMessage({
            id: "patient.information.primaryphone",
          })}
        />
      )}
    </Field>
  );
}

export function EmailField(_: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched } = useFormikContext<any>();
  const { validationText } = usePatientFormContext();
  return (
    <Field name="email">
      {({ field }: any) => (
        <TextInput
          value={values.email || ""}
          name={field.name}
          id="email"
          labelText={intl.formatMessage({ id: "patient.label.email" })}
          placeholder={intl.formatMessage({ id: "patient.information.email" })}
          invalid={Boolean(errors.email && touched.email)}
          invalidText={validationText(errors.email)}
        />
      )}
    </Field>
  );
}

export function GenderField({ item }: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched, setFieldValue } = useFormikContext<any>();
  const { validationText, propError } = usePatientFormContext();
  return (
    <Field name="gender">
      {({ field }: any) => (
        <RadioButtonGroup
          valueSelected={values.gender}
          legendText={
            <>
              {intl.formatMessage({ id: "patient.gender" })}
              <RequiredMarker required={item.required} announce />
            </>
          }
          name={field.name}
          onChange={(value: string) => setFieldValue("gender", value)}
          invalid={Boolean(
            (errors.gender && touched.gender) ||
            propError?.("patientProperties.gender"),
          )}
          invalidText={validationText(
            errors.gender || propError?.("patientProperties.gender"),
          )}
          id="create_patient_gender"
        >
          <RadioButton
            id="radio-1"
            labelText={intl.formatMessage({ id: "patient.male" })}
            value="M"
          />
          <RadioButton
            id="radio-2"
            labelText={intl.formatMessage({ id: "patient.female" })}
            value="F"
          />
        </RadioButtonGroup>
      )}
    </Field>
  );
}

export function BirthDateField({ item }: FieldProps) {
  const intl = useIntl();
  const { values, errors, touched, setFieldValue, validateForm } =
    useFormikContext<any>();
  const { validationText, propError, handleDatePickerChange } =
    usePatientFormContext();
  return (
    <Field name="birthDateForDisplay">
      {({ field }: any) => (
        <CustomDatePicker
          id={"date-picker-default-id"}
          labelText={
            <>
              {intl.formatMessage({ id: "patient.dob" })}
              <RequiredMarker required={item.required} />
            </>
          }
          {...requiredProps(item.required)}
          autofillDate={true}
          value={values.birthDateForDisplay || ""}
          onChange={(date: string) =>
            handleDatePickerChange(setFieldValue, date, values, validateForm)
          }
          invalid={Boolean(
            (errors.birthDateForDisplay && touched.birthDateForDisplay) ||
            propError?.("patientProperties.birthDateForDisplay"),
          )}
          invalidText={validationText(
            errors.birthDateForDisplay ||
              propError?.("patientProperties.birthDateForDisplay"),
          )}
          name={field.name}
          disallowFutureDate={true}
          futureDateText={intl.formatMessage({ id: "patient.dob.future" })}
          updateStateValue={true}
        />
      )}
    </Field>
  );
}

export function AgeYearsField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue, validateForm } = useFormikContext<any>();
  const { handleAgePartChange } = usePatientFormContext();
  return (
    <TextInput
      value={values.years ?? ""}
      name="years"
      labelText={intl.formatMessage({ id: "patient.age.years" })}
      id="years"
      type="number"
      min="0"
      onChange={(e: any) =>
        handleAgePartChange("years", e, values, setFieldValue, validateForm)
      }
      placeholder={intl.formatMessage({ id: "patient.information.age" })}
    />
  );
}

export function AgeMonthsField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue, validateForm } = useFormikContext<any>();
  const { handleAgePartChange } = usePatientFormContext();
  return (
    <TextInput
      value={values.months ?? ""}
      name="months"
      labelText={intl.formatMessage({ id: "patient.age.months" })}
      type="number"
      min="0"
      onChange={(e: any) =>
        handleAgePartChange("months", e, values, setFieldValue, validateForm)
      }
      id="months"
      placeholder={intl.formatMessage({ id: "patient.information.months" })}
    />
  );
}

export function AgeDaysField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue, validateForm } = useFormikContext<any>();
  const { handleAgePartChange } = usePatientFormContext();
  return (
    <TextInput
      value={values.days ?? ""}
      name="days"
      type="number"
      min="0"
      onChange={(e: any) =>
        handleAgePartChange("days", e, values, setFieldValue, validateForm)
      }
      labelText={intl.formatMessage({ id: "patient.age.days" })}
      id="days"
      placeholder={intl.formatMessage({ id: "patient.information.days" })}
    />
  );
}
