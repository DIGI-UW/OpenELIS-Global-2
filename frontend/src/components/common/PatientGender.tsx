import React from "react";
import { FormattedMessage } from "react-intl";

interface PatientGenderProps {
  gender?: string | null;
}

/** A gender that was not recorded shows as "-", never as male or female. */
const PatientGender: React.FC<PatientGenderProps> = ({ gender }) => {
  if (gender === "M") {
    return (
      <>
        ♂ <FormattedMessage id="patient.male" />
      </>
    );
  }
  if (gender === "F") {
    return (
      <>
        ♀ <FormattedMessage id="patient.female" />
      </>
    );
  }
  return <>{gender || "-"}</>;
};

export default PatientGender;
