import React from "react";
import { Field, useFormikContext } from "formik";
import { useIntl } from "react-intl";
import { Column, Select, SelectItem, TextArea, TextInput } from "@carbon/react";
import AddressSearch from "../../AddressSearch";
import { nationalityList } from "../../../data/countries";
import { usePatientFormContext } from "../PatientFormContext";
import type { FieldItem } from "../types";

type FieldProps = { item: FieldItem };

export function AddrCityField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  return (
    <Field name="city">
      {({ field }: any) => (
        <TextInput
          value={values.city || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.address.town" })}
          id={field.name}
          placeholder={intl.formatMessage({
            id: "patient.emergency.additional.town",
          })}
        />
      )}
    </Field>
  );
}

export function AddrStreetField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  return (
    <Field name="streetAddress">
      {({ field }: any) => (
        <TextInput
          value={values.streetAddress || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.address.street" })}
          id={field.name}
          placeholder={intl.formatMessage({
            id: "patient.emergency.additional.street",
          })}
        />
      )}
    </Field>
  );
}

export function AddrCampField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  return (
    <Field name="commune">
      {({ field }: any) => (
        <TextInput
          value={values.commune || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.address.camp" })}
          id={field.name}
          placeholder={intl.formatMessage({
            id: "patient.emergency.additional.camp",
          })}
        />
      )}
    </Field>
  );
}

export function AddressSearchField(_: FieldProps) {
  const { setFieldValue } = useFormikContext<any>();
  const { addressHierarchyLevels, handleAddressSearchSelect } =
    usePatientFormContext();
  // Mirrors the original visibility condition: hidden until the backend
  // confirms there are hierarchy levels configured.
  if (addressHierarchyLevels.length === 0) return null;
  return (
    <AddressSearch
      onAddressSelect={(levels: unknown) =>
        handleAddressSearchSelect(levels, setFieldValue)
      }
      addressHierarchyLevels={addressHierarchyLevels}
    />
  );
}

export function AddressHierarchyField(_: FieldProps) {
  const { values, setFieldValue } = useFormikContext<any>();
  const {
    addressHierarchyLevels,
    addressHierarchyValues,
    handleAddressHierarchySelection,
    handleRegionSelection,
    getAddressLevelIndex,
    getAddressLevelLabel,
    getAddressRenderLevels,
  } = usePatientFormContext();
  if (addressHierarchyLevels.length === 0) return null;
  return (
    <>
      {getAddressRenderLevels().map((level) => {
        const levelIndex = getAddressLevelIndex(level);
        const labelText = getAddressLevelLabel(level);
        if (level.inputType === "freetext") {
          const bindKey = level.bindKey;
          if (!bindKey) return null;
          return (
            <Column lg={8} md={4} sm={4} key={level.level}>
              <Field name={bindKey}>
                {({ field }: any) => (
                  <TextInput
                    id={bindKey}
                    name={field.name}
                    value={values[bindKey] || ""}
                    onChange={(e: any) =>
                      setFieldValue(bindKey, e.target.value)
                    }
                    labelText={labelText}
                  />
                )}
              </Field>
            </Column>
          );
        }
        // OGC-669: lg=5 so up to 3 dropdown levels fit one row (5*3=15, 1 col
        // gutter).
        return (
          <Column lg={5} md={4} sm={4} key={level.level}>
            <Field name={`addressHierarchy_${levelIndex}`}>
              {({ field }: any) => (
                <Select
                  id={`address_hierarchy_${levelIndex}`}
                  value={values[`addressHierarchy_${levelIndex}`] || ""}
                  name={field.name}
                  labelText={labelText}
                  disabled={
                    levelIndex > 0 &&
                    !values[`addressHierarchy_${levelIndex - 1}`]
                  }
                  onChange={(e: any) => {
                    setFieldValue(
                      `addressHierarchy_${levelIndex}`,
                      e.target.value,
                    );
                    handleAddressHierarchySelection(
                      levelIndex,
                      e.target.value,
                      setFieldValue,
                    );
                    // Keep legacy Region/District fields in sync for existing
                    // consumers.
                    if (level.typeName === "Health Region") {
                      setFieldValue("healthRegion", e.target.value);
                      handleRegionSelection(e, values);
                    } else if (level.typeName === "Health District") {
                      setFieldValue("healthDistrict", e.target.value);
                    }
                  }}
                >
                  <SelectItem text="" value="" />
                  {(addressHierarchyValues[levelIndex] || []).map(
                    (item: any, index: number) => (
                      <SelectItem
                        text={item.value}
                        value={item.id}
                        key={index}
                      />
                    ),
                  )}
                </Select>
              )}
            </Field>
          </Column>
        );
      })}
    </>
  );
}

export function HealthRegionField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  const { healthRegions, handleRegionSelection } = usePatientFormContext();
  return (
    <Field name="healthRegion">
      {({ field }: any) => (
        <Select
          id="health_region"
          value={values.healthRegion || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.address.healthregion" })}
          onChange={(e: any) => handleRegionSelection(e, values)}
          helperText={intl.formatMessage({
            id: "patient.emergency.additional.region",
          })}
        >
          <SelectItem text="" value="" />
          {healthRegions?.map((region: any, index: number) => (
            <SelectItem text={region.value} value={region.id} key={index} />
          ))}
        </Select>
      )}
    </Field>
  );
}

export function HealthDistrictField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  const { healthDistricts } = usePatientFormContext();
  return (
    <Field name="healthDistrict">
      {({ field }: any) => (
        <Select
          id="health_district"
          value={values.healthDistrict || ""}
          name={field.name}
          labelText={intl.formatMessage({
            id: "patient.address.healthdistrict",
          })}
          onChange={(e: any) => setFieldValue("healthDistrict", e.target.value)}
          helperText={intl.formatMessage({
            id: "patient.emergency.additional.district",
          })}
        >
          <SelectItem text="" value="" />
          {healthDistricts?.map((district: any, index: number) => (
            <SelectItem
              text={district.value}
              value={district.value}
              key={index}
            />
          ))}
        </Select>
      )}
    </Field>
  );
}

export function GpsLatitudeField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  return (
    <Field name="gpsLatitude">
      {({ field }: any) => (
        <TextInput
          id="gpsLatitude"
          name={field.name}
          value={values.gpsLatitude || ""}
          onChange={(e: any) => setFieldValue("gpsLatitude", e.target.value)}
          labelText={intl.formatMessage({
            id: "patient.gps.latitude",
            defaultMessage: "GPS Latitude",
          })}
          placeholder={intl.formatMessage({
            id: "patient.gps.latitude.placeholder",
            defaultMessage: "e.g., -18.879190 (range -90 to 90)",
          })}
        />
      )}
    </Field>
  );
}

export function GpsLongitudeField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  return (
    <Field name="gpsLongitude">
      {({ field }: any) => (
        <TextInput
          id="gpsLongitude"
          name={field.name}
          value={values.gpsLongitude || ""}
          onChange={(e: any) => setFieldValue("gpsLongitude", e.target.value)}
          labelText={intl.formatMessage({
            id: "patient.gps.longitude",
            defaultMessage: "GPS Longitude",
          })}
          placeholder={intl.formatMessage({
            id: "patient.gps.longitude.placeholder",
            defaultMessage: "e.g., 47.507905 (range -180 to 180)",
          })}
        />
      )}
    </Field>
  );
}

export function EducationField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  const { educationList } = usePatientFormContext();
  return (
    <Field name="education">
      {({ field }: any) => (
        <Select
          id="education"
          value={values.education || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.eduction" })}
          onChange={(e: any) => setFieldValue("education", e.target.value)}
          helperText={intl.formatMessage({
            id: "patient.emergency.additional.education",
          })}
        >
          <SelectItem text="" value="" />
          {educationList.map((education: any, index: number) => (
            <SelectItem
              text={education.value}
              value={education.value}
              key={index}
            />
          ))}
        </Select>
      )}
    </Field>
  );
}

export function MaritalStatusField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  const { maritalStatuses } = usePatientFormContext();
  return (
    <Field name="maritialStatus">
      {({ field }: any) => (
        <Select
          id="maritialStatus"
          value={values.maritialStatus || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.maritalstatus" })}
          onChange={(e: any) => setFieldValue("maritialStatus", e.target.value)}
          helperText={intl.formatMessage({
            id: "patient.emergency.additional.maritalstatus",
          })}
        >
          <SelectItem text="" value="" />
          {maritalStatuses.map((status: any, index: number) => (
            <SelectItem text={status.value} value={status.value} key={index} />
          ))}
        </Select>
      )}
    </Field>
  );
}

export function NationalityField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  const { defaultNationality } = usePatientFormContext();
  return (
    <Field name="nationality">
      {({ field }: any) => (
        <Select
          id="nationality"
          value={values.nationality || defaultNationality || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.nationality" })}
          onChange={(e: any) => setFieldValue("nationality", e.target.value)}
          helperText={intl.formatMessage({
            id: "patient.emergency.additional.nationnality",
          })}
        >
          <SelectItem text="" value="" />
          {nationalityList.map((nationality: any, index: number) => (
            <SelectItem
              text={nationality.label}
              value={nationality.value}
              key={index}
            />
          ))}
        </Select>
      )}
    </Field>
  );
}

export function OtherNationalityField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  return (
    <Field name="otherNationality">
      {({ field }: any) => (
        <TextInput
          value={values.otherNationality || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.nationality.other" })}
          id={field.name}
          placeholder={intl.formatMessage({
            id: "patient.emergency.additional.othernationality",
          })}
        />
      )}
    </Field>
  );
}

export function OccupationField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  return (
    <Field name="occupation">
      {({ field }: any) => (
        <TextInput
          value={values.occupation || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.label.occupation" })}
          id={field.name}
        />
      )}
    </Field>
  );
}

export function TargetDiseaseProgrammeField(_: FieldProps) {
  const intl = useIntl();
  const { values, setFieldValue } = useFormikContext<any>();
  return (
    <Field name="targetDiseaseProgramme">
      {({ field }: any) => (
        <TextArea
          id="targetDiseaseProgramme"
          value={values.targetDiseaseProgramme || ""}
          name={field.name}
          onChange={(e: any) =>
            setFieldValue("targetDiseaseProgramme", e.target.value)
          }
          labelText={intl.formatMessage({
            id: "patient.label.diseaseProgramme",
          })}
          rows={3}
          maxCount={255}
          enableCounter
        />
      )}
    </Field>
  );
}

export function CustomNotesField(_: FieldProps) {
  const intl = useIntl();
  const { values } = useFormikContext<any>();
  return (
    <Field name="customNotes">
      {({ field }: any) => (
        <TextArea
          value={values.customNotes || ""}
          name={field.name}
          labelText={intl.formatMessage({ id: "patient.label.customNotes" })}
          id={field.name}
          rows={3}
          maxCount={255}
          enableCounter
        />
      )}
    </Field>
  );
}
