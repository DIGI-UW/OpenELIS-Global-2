/**
 * A value for a single-quoted XML attribute in the sample XML an order sends:
 * the characters XML reserves there are escaped, so a collector named
 * N'Guessan or a note reading "prior <5" keeps the XML well-formed. The server
 * decodes the entities when it reads the XML, so the stored text is the text
 * typed. A missing value becomes an empty attribute.
 */
export const xmlAttribute = (value) =>
  String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/'/g, "&apos;");
