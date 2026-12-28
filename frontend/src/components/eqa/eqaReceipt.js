/**
 * A receipt marked not intact needs the note that says what was wrong with the
 * material. The order form holds Save on the same rule the receipt service
 * enforces, so an order the server would refuse is not offered for saving.
 */
export const eqaReceiptNoteMissing = (orderValues) => {
  const order = orderValues?.sampleOrderItems || {};
  return (
    !!order.isEQASample &&
    order.eqaIntegrityOk === false &&
    !(order.eqaIntegrityNotes || "").trim()
  );
};

/** The receipt fields an order carries, as they are when nothing is entered. */
export const EMPTY_EQA_RECEIPT = {
  eqaShippingBoxId: "",
  eqaReceivedTempC: "",
  eqaIntegrityOk: null,
  eqaIntegrityNotes: "",
};
