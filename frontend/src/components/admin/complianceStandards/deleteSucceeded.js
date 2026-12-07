/**
 * Whether a delete sent with deleteFromOpenElisServer succeeded (OGC-1682).
 * Its callback gets the HTTP status as a number, 0 when the request never
 * reached the server, so a 204 is a success and a 0 is not.
 */
export const deleteSucceeded = (status) =>
  typeof status === "number" && status >= 200 && status < 300;
