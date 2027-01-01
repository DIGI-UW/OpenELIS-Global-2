/** Escapes text so it matches itself inside a regular expression. */
export function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

/**
 * Matches a lab number the way the app shows it. A site with short
 * alphanumeric lab numbers sees them with dashes (2600082T is shown as
 * 26-000-82T by convertAlphaNumLabNumForDisplay), while long ones are shown
 * as stored, so a dash may sit between any two characters of the stored
 * number. Specs that compare a shown lab number with a seeded one use this,
 * so they pass on either kind of site.
 */
export function shownLabNo(accession: string): RegExp {
  return new RegExp(accession.split("").map(escapeRegExp).join("-?"));
}
