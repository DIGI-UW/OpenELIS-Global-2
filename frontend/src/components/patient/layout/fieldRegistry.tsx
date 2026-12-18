import React from "react";
import type { FieldId, FieldItem } from "./types";
import {
  EcEmailField,
  EcFirstNameField,
  EcLastNameField,
  EcPhoneField,
} from "./fields/emergencyContactFields";
import {
  AgeDaysField,
  AgeMonthsField,
  AgeYearsField,
  AkaField,
  BirthDateField,
  EmailField,
  FirstNameField,
  GenderField,
  LastNameField,
  NationalIdField,
  PhotoField,
  PrimaryPhoneField,
  SubjectNumberField,
} from "./fields/identityFields";
import { IdentificationDocumentsField } from "./fields/identificationDocumentsField";
import {
  AddrCampField,
  AddrCityField,
  AddrStreetField,
  AddressHierarchyField,
  AddressSearchField,
  CustomNotesField,
  EducationField,
  GpsLatitudeField,
  GpsLongitudeField,
  HealthDistrictField,
  HealthRegionField,
  MaritalStatusField,
  NationalityField,
  OccupationField,
  OtherNationalityField,
  TargetDiseaseProgrammeField,
} from "./fields/additionalInfoFields";

export type FieldComponent = React.ComponentType<{ item: FieldItem }>;

// Partial: entries are added one section at a time (slice 1). The renderer
// throws on a missing key, so a layout item referencing an un-registered
// field surfaces loudly rather than vanishing from the page.
export const fieldComponents: Partial<Record<FieldId, FieldComponent>> = {
  // Identity
  photo: PhotoField,
  subjectNumber: SubjectNumberField,
  nationalId: NationalIdField,
  lastName: LastNameField,
  firstName: FirstNameField,
  aka: AkaField,
  primaryPhone: PrimaryPhoneField,
  email: EmailField,
  gender: GenderField,
  birthDate: BirthDateField,
  ageYears: AgeYearsField,
  ageMonths: AgeMonthsField,
  ageDays: AgeDaysField,
  // Emergency contact
  ecLastName: EcLastNameField,
  ecFirstName: EcFirstNameField,
  ecEmail: EcEmailField,
  ecPhone: EcPhoneField,
  // Additional info
  addrCity: AddrCityField,
  addrStreet: AddrStreetField,
  addrCamp: AddrCampField,
  addressSearch: AddressSearchField,
  addressHierarchy: AddressHierarchyField,
  healthRegion: HealthRegionField,
  healthDistrict: HealthDistrictField,
  gpsLatitude: GpsLatitudeField,
  gpsLongitude: GpsLongitudeField,
  education: EducationField,
  maritalStatus: MaritalStatusField,
  nationality: NationalityField,
  otherNationality: OtherNationalityField,
  occupation: OccupationField,
  targetDiseaseProgramme: TargetDiseaseProgrammeField,
  customNotes: CustomNotesField,
  // Identification documents
  identificationDocuments: IdentificationDocumentsField,
};
