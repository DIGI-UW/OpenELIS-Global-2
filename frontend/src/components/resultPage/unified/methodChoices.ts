import { useEffect, useState } from "react";
import { getFromOpenElisServer } from "../../utils/Utils";

export interface MethodChoice {
  id: string;
  value: string;
}

export interface TestMethodChoices {
  choices: MethodChoice[] | null;
  defaultMethodId: string | null;
}

const choicesByTest = new Map<string, TestMethodChoices>();

/**
 * Forgets what was loaded, so a catalog change is read again: the Results page
 * calls it when it opens, and the catalog after a link or unlink.
 */
export const clearMethodChoices = (): void => choicesByTest.clear();

const EMPTY_CHOICES: TestMethodChoices = {
  choices: null,
  defaultMethodId: null,
};

/**
 * OGC-1614 — the methods a result of this test may record: the test's linked
 * active methods and the manual method, A to Z, or every active method when none
 * is linked, as the server answers for the test, plus the test's
 * defaultMethodId (if any). Loaded once per test while the Results page is
 * open; a failed request is not kept, so the row offers every method and the
 * next expand asks again.
 */
export const useTestMethodChoices = (
  testId: string | undefined,
): TestMethodChoices => {
  const [data, setData] = useState<TestMethodChoices>(
    testId ? choicesByTest.get(testId) || EMPTY_CHOICES : EMPTY_CHOICES,
  );
  useEffect(() => {
    if (!testId) {
      setData(EMPTY_CHOICES);
      return;
    }
    const known = choicesByTest.get(testId);
    if (known) {
      setData(known);
      return;
    }
    let current = true;
    getFromOpenElisServer(
      `/rest/methods-for-test/${encodeURIComponent(testId)}`,
      (
        response:
          | { methods?: MethodChoice[]; defaultMethodId?: string | null }
          | undefined,
      ) => {
        if (!Array.isArray(response?.methods)) {
          if (current) {
            setData(EMPTY_CHOICES);
          }
          return;
        }
        const loaded: TestMethodChoices = {
          choices: response.methods,
          defaultMethodId: response.defaultMethodId || null,
        };
        choicesByTest.set(testId, loaded);
        if (current) {
          setData(loaded);
        }
      },
    );
    return () => {
      current = false;
    };
  }, [testId]);
  return data;
};

export const useMethodChoices = (
  testId: string | undefined,
): MethodChoice[] | null => useTestMethodChoices(testId).choices;

/**
 * The options a row's Method list shows: the test's choices, plus the method
 * the row already records when it is not one of them, so a saved value never
 * disappears from its own list. Until the choices load, every method is offered.
 */
export const methodOptions = (
  choices: MethodChoice[] | null,
  allMethods: MethodChoice[],
  current: string | undefined,
): MethodChoice[] => {
  if (!choices) {
    return allMethods;
  }
  if (!current || choices.some((m) => m.id === current)) {
    return choices;
  }
  const recorded = allMethods.find((m) => m.id === current);
  return recorded ? [recorded, ...choices] : choices;
};
export const getDefaultMethodId = (
  testId: string | undefined,
): string | null =>
  testId ? (choicesByTest.get(testId)?.defaultMethodId ?? null) : null;
