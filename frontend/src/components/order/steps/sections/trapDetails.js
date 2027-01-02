import { isClockTime } from "../../dateUtils";

/**
 * A trap's deployment start or end, as the vector order keeps it: the date
 * (yyyy-MM-dd), and the time after a "T" when one is known (OGC-777).
 */
const DEPLOYMENT = /^(\d{4}-\d{2}-\d{2})(?:T(\d{2}:\d{2}))?$/;

/** The usual storage range of a vector catch, in degrees Celsius. */
export const STORAGE_TEMPERATURE_RANGE = { min: -80, max: 40 };

/** The date and the time of a kept deployment value, each "" when absent. */
export const deploymentParts = (value) => {
  const text = String(value ?? "");
  const match = DEPLOYMENT.exec(text);
  if (match) {
    return { date: match[1], time: match[2] || "" };
  }
  const [date = "", time = ""] = text.split("T");
  return { date, time };
};

/**
 * The value kept for a date and a typed time. A valid time is written with two
 * hour digits; one that does not read as a time is kept as typed, so the form
 * can show it and hold the save until it is corrected.
 */
export const deploymentValue = (date, time) => {
  if (!date) {
    return "";
  }
  const typed = String(time ?? "").trim();
  if (!typed) {
    return date;
  }
  return `${date}T${isClockTime(typed) ? typed.padStart(5, "0") : typed}`;
};

/** Whether a kept deployment value is empty, a date, or a date and time. */
export const isDeploymentValue = (value) => {
  const text = String(value ?? "");
  if (!text) {
    return true;
  }
  const match = DEPLOYMENT.exec(text);
  return Boolean(match) && (!match[2] || isClockTime(match[2]));
};

/**
 * Whether the deployment ends before it starts. With a time on both ends the
 * moments are compared; otherwise the dates are.
 */
export const deploymentReversed = (start, end) => {
  if (!start || !end) {
    return false;
  }
  const from = deploymentParts(start);
  const to = deploymentParts(end);
  if (from.time && to.time) {
    return end < start;
  }
  return to.date < from.date;
};

/** Whether only one end of the deployment is known. */
export const deploymentHalfKnown = (start, end) =>
  Boolean(start) !== Boolean(end);

/** Whether a storage temperature is a number outside the usual range. */
export const temperatureOutsideRange = (value) => {
  const text = String(value ?? "").trim();
  if (!text) {
    return false;
  }
  const degrees = Number(text);
  return (
    Number.isFinite(degrees) &&
    (degrees < STORAGE_TEMPERATURE_RANGE.min ||
      degrees > STORAGE_TEMPERATURE_RANGE.max)
  );
};

/** Whether the trap details the order holds can be saved as they are. */
export const trapDetailsValid = (environmentalFields = {}) =>
  isDeploymentValue(environmentalFields.vecDeploymentStart) &&
  isDeploymentValue(environmentalFields.vecDeploymentEnd);
