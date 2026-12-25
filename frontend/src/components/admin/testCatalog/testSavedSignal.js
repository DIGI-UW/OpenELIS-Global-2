/**
 * A Basic Info save can rename a test and change its sample types, and the
 * test catalog editor heading and the admin side navigation both show that
 * name. Each reads the test once per id, so a save announces itself here and
 * they read the test again.
 */
const EVENT = "openelis:testCatalogTestSaved";

export const announceTestSaved = (testId) => {
  window.dispatchEvent(
    new CustomEvent(EVENT, { detail: { testId: String(testId) } }),
  );
};

/** Calls listener after each save of testId; returns the unsubscribe. */
export const onTestSaved = (testId, listener) => {
  const handler = (event) => {
    if (event.detail && event.detail.testId === String(testId)) {
      listener();
    }
  };
  window.addEventListener(EVENT, handler);
  return () => window.removeEventListener(EVENT, handler);
};
