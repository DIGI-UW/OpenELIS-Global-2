/**
 * The Basic Info save signal reaches only listeners of the saved test, and an
 * unsubscribed listener hears nothing.
 */
import { announceTestSaved, onTestSaved } from "./testSavedSignal";

describe("testSavedSignal", () => {
  it("calls the saved test's listeners until they unsubscribe", () => {
    const heard = [];
    const stopSeven = onTestSaved("7", () => heard.push("7"));
    const stopEight = onTestSaved(8, () => heard.push("8"));

    announceTestSaved(7);
    announceTestSaved("8");
    stopSeven();
    announceTestSaved("7");

    expect(heard).toEqual(["7", "8"]);
    stopEight();
  });
});
