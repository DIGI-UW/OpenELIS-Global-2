import type { IntlShape } from "react-intl";
import en from "../../../../languages/en.json";

const english: Record<string, string> = en;

/**
 * The name a configuration setting is shown under. Settings are stored by key
 * (pathology.identifier.partScheme), which reads as a raw key on the page; a
 * setting with a translation under siteInformation.name.<key> shows that
 * instead, and any other keeps its stored name (OGC-1547).
 */
export const settingName = (intl: IntlShape, name: string): string => {
  const id = `siteInformation.name.${name}`;
  return intl.messages[id] ? intl.formatMessage({ id }) : name;
};

/**
 * The description a setting is shown with: its translation under
 * siteInformation.description.<key> when there is one, otherwise the stored
 * description, which is in English.
 */
export const settingDescription = (
  intl: IntlShape,
  name: string,
  stored: string,
): string => {
  const id = `siteInformation.description.${name}`;
  return intl.messages[id] ? intl.formatMessage({ id }) : stored;
};

/**
 * The description a setting's edit page shows. The server sends it in the
 * reader's language where its own messages have it and says so
 * (`translated`); while the catalogue's entry is still the English (not yet
 * translated), that text wins over the catalogue's English. Otherwise the
 * catalogue's description is shown, as in the list (OGC-556).
 */
export const settingInstruction = (
  intl: IntlShape,
  name: string,
  fromServer: string,
  translated: boolean,
): string => {
  const id = `siteInformation.description.${name}`;
  const catalogueUntranslated = intl.messages[id] === english[id];
  return fromServer && translated && catalogueUntranslated
    ? fromServer
    : settingDescription(intl, name, fromServer);
};

/**
 * A setting's value as the table shows it: a yes/no setting reads True or
 * False in the reader's language rather than the stored true/false.
 */
export const settingValue = (
  intl: IntlShape,
  valueType: string,
  value: string,
): string => {
  if (valueType === "boolean" && (value === "true" || value === "false")) {
    return intl.formatMessage({ id: `${value}.label` });
  }
  return value;
};
