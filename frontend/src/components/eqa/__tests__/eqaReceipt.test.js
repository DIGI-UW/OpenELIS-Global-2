import { describe, expect, test } from "vitest";
import { EMPTY_EQA_RECEIPT, eqaReceiptNoteMissing } from "../eqaReceipt";

describe("eqaReceiptNoteMissing", () => {
  const order = (sampleOrderItems) => ({ sampleOrderItems });

  test("holds only an EQA receipt that says not intact with no note", () => {
    expect(
      eqaReceiptNoteMissing(
        order({ isEQASample: true, eqaIntegrityOk: false }),
      ),
    ).toBe(true);
    expect(
      eqaReceiptNoteMissing(
        order({
          isEQASample: true,
          eqaIntegrityOk: false,
          eqaIntegrityNotes: " ",
        }),
      ),
    ).toBe(true);
    expect(
      eqaReceiptNoteMissing(
        order({
          isEQASample: true,
          eqaIntegrityOk: false,
          eqaIntegrityNotes: "Cracked",
        }),
      ),
    ).toBe(false);
    expect(
      eqaReceiptNoteMissing(order({ isEQASample: true, eqaIntegrityOk: true })),
    ).toBe(false);
    expect(eqaReceiptNoteMissing(order({ isEQASample: true }))).toBe(false);
    expect(eqaReceiptNoteMissing(order({ eqaIntegrityOk: false }))).toBe(false);
    expect(eqaReceiptNoteMissing(undefined)).toBe(false);
  });

  test("an emptied receipt needs no note", () => {
    expect(
      eqaReceiptNoteMissing(order({ isEQASample: true, ...EMPTY_EQA_RECEIPT })),
    ).toBe(false);
  });
});
