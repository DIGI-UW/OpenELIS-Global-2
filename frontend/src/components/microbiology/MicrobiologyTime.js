import { useCallback } from "react";
import { useIntl } from "react-intl";
import { format } from "date-fns";
import useSiteDateFormat from "../common/useSiteDateFormat";
import {
  labDateTimeInput,
  labTimeToInstant,
  labTimeZone,
  labWallClock,
} from "../utils/labClock";
export { labDateTimeInput, labTimeZone };
export const labInputInstant = (value) =>
  value ? labTimeToInstant(new Date(value)).toISOString() : null;
const useLabFormat = (timeOfDay) => {
  const intl = useIntl();
  const { pattern } = useSiteDateFormat();
  return useCallback(
    (value) => {
      const date = new Date(value);
      if (value == null || Number.isNaN(date.getTime()))
        return intl.formatMessage({ id: "not.available" });
      const day = format(labWallClock(date), pattern);
      if (!timeOfDay) return day;
      const zone = intl
        .formatDateToParts(date, {
          timeZone: labTimeZone(),
          timeZoneName: "short",
        })
        .find((part) => part.type === "timeZoneName")?.value;
      return `${day} ${format(labWallClock(date), "HH:mm")} ${zone}`;
    },
    [intl, pattern, timeOfDay],
  );
};
export const useLabTimestamp = () => useLabFormat(true);
export const useLabDate = () => useLabFormat(false);
export const positivityDuration = (intl, hours) => {
  if (hours == null || !Number.isFinite(Number(hours)) || Number(hours) < 0)
    return intl.formatMessage({ id: "not.available" });
  const minutes = Math.floor(Number(hours) * 60);
  return intl.formatMessage(
    { id: "microbiology.culture.elapsed" },
    {
      days: Math.floor(minutes / 1440),
      hours: Math.floor((minutes % 1440) / 60),
      minutes: minutes % 60,
    },
  );
};
export const extendedEnd = (end, amount, unit) => {
  const scale = { HOURS: 3600000, DAYS: 86400000, WEEKS: 604800000 }[unit];
  const value = Number(amount);
  if (!end || !scale || !Number.isFinite(value) || value <= 0) return null;
  return new Date(new Date(end).getTime() + value * scale).toISOString();
};
