/**
 * Whether a profile test was left unmatched because the profile ships it with
 * no code at all, so each lab maps it by hand rather than no catalog test
 * carrying its code. A code the profile does not declare (one the analyzer
 * sent, or a saved row the profile no longer has) also has no codings, but the
 * profile says nothing about it, so it is not one of these.
 */
export const shipsWithoutCode = (test) =>
  test.declared === true &&
  test.unresolvedReason === "NO_MATCH" &&
  Array.isArray(test.codings) &&
  test.codings.length === 0;
