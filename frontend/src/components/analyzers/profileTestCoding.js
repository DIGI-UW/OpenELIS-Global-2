/**
 * Whether a profile test was left unmatched because the profile ships it with
 * no code at all, so each lab maps it by hand rather than no catalog test
 * carrying its code.
 */
export const shipsWithoutCode = (test) =>
  test.unresolvedReason === "NO_MATCH" &&
  Array.isArray(test.codings) &&
  test.codings.length === 0;
