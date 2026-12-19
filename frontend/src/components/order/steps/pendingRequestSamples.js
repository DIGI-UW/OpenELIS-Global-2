/**
 * The samples Prepare Samples shows once the order's pending sample requests
 * have loaded. The requests are the source of truth for each sample's identity,
 * type and tests; the Step 2 fields the order already held carry over
 * (collector, conditions, received date and time), and the collection date and
 * time do not (the backend stores the order entry date there, so they are left
 * for the card to fill with today).
 *
 * The requests arrive after the page opens, and the user may already have typed
 * into a card by then. A field that differs from what the card showed when the
 * load started is the user's edit, and it wins: the load used to rebuild every
 * sample from the snapshot taken at mount and dropped a quantity or unit typed
 * in the meantime.
 *
 * The order's own load merges its collected samples with every request, so
 * once a sample there carries its sample item, that list is complete and is
 * kept. This load pairs requests with cards by position, and arriving after
 * that list it folded a pending request into the collected sample at its index:
 * an order with one sample prepared and another still requested showed one
 * sample and lost the other's tests (OGC-1239).
 */
export const samplesFromPendingRequests = (requestSamples, atLoad, current) => {
  if ((current || []).some((sample) => sample?.sampleItemId)) {
    return current;
  }
  return requestSamples.map((requestSample, index) => {
    const before = atLoad[index];
    const merged =
      before && before.sampleTypeId === requestSample.sampleTypeId
        ? {
            ...requestSample,
            collectorId: before.collectorId || requestSample.collectorId,
            collectionConditions:
              before.collectionConditions || requestSample.collectionConditions,
            receivedDate: before.receivedDate || requestSample.receivedDate,
            receivedTime: before.receivedTime || requestSample.receivedTime,
          }
        : requestSample;
    const now = current?.[index];
    if (!before || !now || now.sampleTypeId !== requestSample.sampleTypeId) {
      return merged;
    }
    const edited = Object.fromEntries(
      Object.entries(now).filter(([field, value]) => value !== before[field]),
    );
    return { ...merged, ...edited };
  });
};
