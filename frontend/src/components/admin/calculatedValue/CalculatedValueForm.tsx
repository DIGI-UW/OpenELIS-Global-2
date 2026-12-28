import React from "react";
import { useContext, useState, useEffect, useRef } from "react";
import {
  Form,
  Stack,
  TextInput,
  Select,
  SelectItem,
  Button,
  IconButton,
  Toggle,
  Loading,
  Checkbox,
  Grid,
  Column,
  Section,
  Heading,
  TextArea,
  Accordion,
  AccordionItem,
  Pagination,
  Search,
} from "@carbon/react";
import AutoComplete from "../../common/AutoComplete";
import {
  keepRowKey,
  placeOf,
  rowKey,
  withoutRow,
  withRowAt,
} from "../../utils/rowKey";
import { Add, Subtract, Save } from "@carbon/react/icons";
import { FormattedMessage, useIntl } from "react-intl";
import {
  CalculatedValueFormValues,
  CalculatedValueFormModel,
  OperationType,
  OperationModel,
} from "../../formModel/innitialValues/CalculatedValueFormSchema";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  resolveApiErrorMessage,
} from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import {
  AlertDialog,
  NotificationKinds,
} from "../../common/CustomNotification";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import "../ruleBuilderAccordion.css";

const breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
  {
    label: "sidenav.label.admin.testmgt.calculated",
    link: "/MasterListsPage/calculatedValue",
  },
];
interface CalculatedValueProps {}

type TestListField = "TEST_RESULT" | "FINAL_RESULT";
interface SampleTestListInterface {
  TEST_RESULT: { [key: number]: { [key: number]: Array<TestResponse> } };
  FINAL_RESULT: { [key: number]: Array<TestResponse> };
}

interface TestResponse {
  id: number;
  value: string;
  resultType: string;
  resultList: Array<IdValue>;
}

interface IdValue {
  id: number;
  value: string;
}
interface NotificationContextType {
  notificationVisible: boolean;
  setNotificationVisible: (visible: boolean) => void;
  addNotification: (body: NotificationBody) => void;
}

interface NotificationBody {
  kind: any;
  title: string | JSX.Element;
  message: string | JSX.Element;
}

const TestListObj: SampleTestListInterface = {
  TEST_RESULT: {},
  FINAL_RESULT: {},
};

const mathFunction: IdValue = {
  id: null,
  value: null,
};

const OPERAND_TYPES = ["N", "D"];

/** A component of a test, with what it reports and the values it offers. */
interface TestComponent {
  id: string;
  value: string;
  resultType?: string;
  resultList?: IdValue[];
  primary?: boolean;
}

const RULE_PAGE_SIZES = [10, 20, 50];

const sameText = (a, b) => String(a ?? "") === String(b ?? "");

const bodyOf = async (response) => {
  try {
    return await response.clone().json();
  } catch {
    return null;
  }
};

/**
 * Gives each operation on the page the id of its stored copy, paired by what
 * it says rather than by place. One the stored rule lacks keeps the id it had.
 */
const withStoredOperationIds = (operations, storedOperations) => {
  const unpaired = [...(storedOperations || [])];
  return (operations || []).map((operation) => {
    const at = unpaired.findIndex(
      (stored) =>
        ["type", "value", "sampleId"].every((field) =>
          sameText(operation[field], stored[field]),
        ) &&
        (!operation.componentId ||
          !stored.componentId ||
          sameText(operation.componentId, stored.componentId)),
    );
    if (at < 0) {
      return operation;
    }
    const [stored] = unpaired.splice(at, 1);
    return keepRowKey(operation, { ...operation, id: stored.id });
  });
};

/**
 * The rule on the page with what only the server knows taken from its stored
 * copy (OGC-1821): the id a new rule was given, the version a save or switch
 * must name, whether it is on, and the ids of its operations. What the page
 * edits stays as the page has it.
 */
const withStoredCopy = (calculation, stored) => ({
  ...calculation,
  id: stored.id,
  lastupdated: stored.lastupdated,
  active: stored.active,
  operations: withStoredOperationIds(calculation.operations, stored.operations),
});

const CalculatedValue: React.FC<CalculatedValueProps> = () => {
  const componentMounted = useRef(true);
  const [calculationList, setCalculationList] = useState([
    CalculatedValueFormValues,
  ]);
  const [sampleList, setSampleList] = useState([]);
  const [sampleTestList, setSampleTestList] = useState(TestListObj);
  const [loading, setLoading] = useState(true);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const { notificationVisible, setNotificationVisible, addNotification } =
    useContext<NotificationContextType>(NotificationContext);
  const [mathFunctions, setMathFunctions] = useState([mathFunction]);
  const [ruleSearch, setRuleSearch] = useState("");
  const [searchMatches, setSearchMatches] = useState<number[] | null>(null);
  const ruleSearchRef = useRef("");
  const calculationListRef = useRef(calculationList);
  const sampleTestListRef = useRef(sampleTestList);
  const [rulePage, setRulePage] = useState(1);
  const [rulePageSize, setRulePageSize] = useState(RULE_PAGE_SIZES[1]);
  const intl = useIntl();

  useEffect(() => {
    calculationListRef.current = calculationList;
  }, [calculationList]);

  useEffect(() => {
    sampleTestListRef.current = sampleTestList;
  }, [sampleTestList]);

  useEffect(() => {
    getFromOpenElisServer("/rest/displayList/SAMPLE_TYPE_ACTIVE", fetchSamples);
    // A link from the Test Editor names one calculation, so fetch just that one
    // instead of the whole collection.
    const selectedCalculationId = new URLSearchParams(
      window.location.search,
    ).get("id");
    getFromOpenElisServer(
      selectedCalculationId
        ? `/rest/test-calculations?id=${encodeURIComponent(selectedCalculationId)}`
        : "/rest/test-calculations",
      loadCalculationList,
    );
    getFromOpenElisServer("/rest/math-functions", loadMathFunctions);

    return () => {
      // This code runs when component is unmounted
      componentMounted.current = false;
    };
  }, []);

  const loadCalculationList = (calculations) => {
    if (componentMounted.current) {
      // console.log(JSON.stringify(reflexRuleList))
      const sampleList = [];
      if (calculations.length > 0) {
        calculationListRef.current = calculations;
        setCalculationList(calculations);

        calculations.forEach((calculation, _index) => {
          if (calculation.sampleId) {
            sampleList.push(calculation.sampleId);
          }

          calculation.operations.forEach((operation, _operationIndex) => {
            if (operation.sampleId) {
              sampleList.push(operation.sampleId);
            }
          });
        });
        getFromOpenElisServer(
          "/rest/test-display-beans-map?samplesTypes=" +
            [...new Set(sampleList)].join(","),
          (resp) => buildSampleTests(resp, calculations),
        );
      }
      setLoading(false);
    }
  };

  /**
   * Gives every saved rule the tests of its sample types in one update
   * (OGC-1787): one update per rule and operand redrew the page each time, so
   * about 1,500 rules froze the tab for about 70 s. The search is matched
   * again against the list as it is now, so a rule added while the tests
   * loaded stays in it.
   *
   * <p>Rows are edited in place, so each one names its sample type as it is
   * when the answer comes. A row whose sample type the answer does not cover
   * was changed meanwhile and keeps the tests it was given for it, and each
   * operation's tests are merged with the others' (OGC-1821): the answer wrote
   * an empty list over them, and the operation offered no tests.
   */
  const buildSampleTests = (sampleTestsMap, calculations) => {
    if (!componentMounted.current || calculations.length === 0) {
      return;
    }
    const testsOf = (sampleId) =>
      sampleId ? sampleTestsMap?.[sampleId] : undefined;
    const finalTests = {};
    const operandTests = {};
    calculations.forEach((calculation, index) => {
      const tests = testsOf(calculation.sampleId);
      if (tests) {
        finalTests[index] = tests;
      }
      calculation.operations.forEach((operation, operationIndex) => {
        const operandList = testsOf(operation.sampleId);
        if (operandList) {
          operandTests[index] = operandTests[index] || {};
          operandTests[index][operationIndex] =
            operandList.filter(hasOperandComponent);
        }
      });
    });
    setSampleTestList((current) => {
      const merged = { ...current.TEST_RESULT };
      Object.keys(operandTests).forEach((index) => {
        merged[index] = {
          ...(current.TEST_RESULT[index] || {}),
          ...operandTests[index],
        };
      });
      return {
        ...current,
        FINAL_RESULT: { ...current.FINAL_RESULT, ...finalTests },
        TEST_RESULT: merged,
      };
    });
    setSearchMatches(
      rulesMatching(ruleSearchRef.current, calculationListRef.current, {
        ...sampleTestListRef.current.FINAL_RESULT,
        ...finalTests,
      }),
    );
  };

  const loadMathFunctions = (functions) => {
    setMathFunctions(functions);
  };

  const fetchSamples = (sampleList) => {
    if (componentMounted.current) {
      setSampleList(sampleList);
    }
  };

  const CalculatedValueObj: CalculatedValueFormModel = {
    id: null,
    name: null,
    sampleId: null,
    testId: null,
    result: null,
    note: null,
    toggled: true,
    active: true,
    operations: [
      {
        id: null,
        order: null,
        type: "TEST_RESULT",
        componentId: null,
        value: null,
        sampleId: null,
      },
    ],
  };

  /** A new rule goes last, so the search is cleared and its page opened. */
  const handleRuleAdd = () => {
    setCalculationList([...calculationList, CalculatedValueObj]);
    ruleSearchRef.current = "";
    setRuleSearch("");
    setSearchMatches(null);
    setRulePage(Math.ceil((calculationList.length + 1) / rulePageSize));
  };

  const finalTestName = (calculation, tests): string =>
    (tests || []).find((test) => String(test.id) === String(calculation.testId))
      ?.value || "";

  /**
   * The places in the whole list, which every handler is keyed on, of the
   * rules a search names by rule name or final result test; null when nothing
   * is searched. The match is taken when the search is typed, and again when
   * the rules' tests arrive, so a rule being edited stays on screen even once
   * its new name no longer fits the search.
   */
  const rulesMatching = (
    search: string,
    calculations,
    finalTests,
  ): number[] | null => {
    const wanted = search.trim().toLowerCase();
    if (!wanted) {
      return null;
    }
    return calculations.flatMap((calculation, index) =>
      (calculation.name || "").toLowerCase().includes(wanted) ||
      finalTestName(calculation, finalTests[index])
        .toLowerCase()
        .includes(wanted)
        ? [index]
        : [],
    );
  };

  const matchingRules = (
    searchMatches ?? calculationList.map((_calculation, index) => index)
  ).map((index) => ({ calculation: calculationList[index], index }));
  const rulesOnPage = matchingRules.slice(
    (rulePage - 1) * rulePageSize,
    rulePage * rulePageSize,
  );

  const addOperation = (index: number, type: OperationType) => {
    const list = [...calculationList];
    const operation: OperationModel = {
      id: null,
      order: null,
      type: type,
      value: null,
      sampleId: null,
    };

    list[index]["operations"].push(operation);
    setCalculationList(list);
  };

  const insertOperation = (
    index: number,
    operationIndex: number,
    type: OperationType,
  ) => {
    const operation: OperationModel = {
      id: null,
      order: null,
      type: type,
      value: null,
      sampleId: null,
    };
    const list = [...calculationList];
    //list[index]['operations'].push(operation);
    list[index]["operations"].splice(operationIndex + 1, 0, operation);
    setCalculationList(list);
    shiftOperandTests(index, (tests) => withRowAt(tests, operationIndex + 1));
  };

  /**
   * Takes out an operation, moving the operand tests of the ones after it up
   * with them (OGC-1821).
   */
  const removeOperation = (index: number, operationIndex: number) => {
    const list = [...calculationList];
    list[index]["operations"].splice(operationIndex, 1);
    setCalculationList(list);
    shiftOperandTests(index, (tests) => withoutRow(tests, operationIndex));
  };

  /**
   * Moves one calculation's operand tests, kept per operation place, as its
   * operations move, so each operation keeps the tests of its own sample type.
   */
  const shiftOperandTests = (index: number, shift: (tests: any) => any) => {
    setSampleTestList((current) => ({
      ...current,
      TEST_RESULT: {
        ...current.TEST_RESULT,
        [index]: shift(current.TEST_RESULT[index]),
      },
    }));
  };

  /**
   * Asks for the tests of the sample type just picked for a calculation or one
   * of its operations. An operation's answer goes to that operation wherever it
   * is when the answer comes (OGC-1821): an operation inserted or removed above
   * it meanwhile sent its tests to its old place.
   */
  const handleSampleSelected = (
    e: any,
    field: TestListField,
    index: number,
    item_index: number,
  ) => {
    const { value } = e.target;
    const operation =
      field === "TEST_RESULT"
        ? calculationList[index]?.operations?.[item_index]
        : undefined;
    const key = operation ? rowKey(operation) : null;
    getFromOpenElisServer(
      "/rest/test-display-beans?sampleType=" + value,
      (resp) => fetchTests(resp, field, index, item_index, key, value),
    );
  };

  const loadSampleTestList = (
    field: TestListField,
    index: number,
    item_index: number,
    resultList: any,
  ) => {
    setSampleTestList((current) => ({
      ...current,
      [field]: {
        ...current[field],
        [index]:
          field === "TEST_RESULT"
            ? {
                ...(current[field][index] || {}),
                [item_index]: resultList.filter(hasOperandComponent),
              }
            : resultList,
      },
    }));
  };

  /**
   * Writes a sample type's tests for the calculation, or for the operation at
   * the place it holds now. An answer for an operation since removed, or for a
   * sample type the calculation or the operation no longer names, is dropped:
   * the final result offered the tests of a sample type picked before the one
   * it names when that answer came last.
   */
  const fetchTests = (
    testList: any,
    field: TestListField,
    index: number,
    item_index: number,
    key: string | null,
    sampleType: string,
  ) => {
    if (!componentMounted.current) {
      return;
    }
    if (field !== "TEST_RESULT") {
      const calculation = calculationListRef.current[index];
      if (!calculation || String(calculation.sampleId) !== String(sampleType)) {
        return;
      }
      loadSampleTestList(field, index, item_index, testList);
      return;
    }
    const operations = calculationListRef.current[index]?.operations;
    const place = placeOf(operations, key);
    if (
      place < 0 ||
      String(operations[place].sampleId) !== String(sampleType)
    ) {
      return;
    }
    loadSampleTestList(field, index, place, testList);
  };

  function handleTestSelection(id: number, index: number) {
    const list = [...calculationList];
    list[index].testId = id;
    // A new resulting test invalidates the component chosen under the old one,
    // and with it the result type and the options that were read off it.
    list[index].componentId = null;
    list[index].result = null;
    list[index].componentPending = true;
    setCalculationList(list);
  }

  // The test's own result type is only its primary component's.
  const hasOperandComponent = (test: any) =>
    Array.isArray(test?.resultTypes) && test.resultTypes.length
      ? test.resultTypes.some((type: string) => OPERAND_TYPES.includes(type))
      : OPERAND_TYPES.includes(test?.resultType);

  const operandComponents = (test: any) =>
    allComponents(test).filter((c) => OPERAND_TYPES.includes(c.resultType));

  /**
   * Every component of a test, each carrying what it reports and the options it
   * offers.
   */
  const allComponents = (test: any): TestComponent[] =>
    (test?.components || []).map((c: any) => ({
      id: c.id,
      value: c.value,
      resultType: c.resultType || test?.resultType,
      resultList: c.resultList || [],
      primary: c.primary,
    }));

  function handleOperationTestSelection(
    id: number,
    index: number,
    operationIndex: number,
  ) {
    const list = [...calculationList];
    list[index].operations[operationIndex].value = id;
    // Changing the test invalidates the component chosen under the old one.
    list[index].operations[operationIndex].componentId = null;
    clearAnswersAfter(list[index].operations, operationIndex);
    setCalculationList(list);
  }

  // An answer belongs to the operand before it; a new operand voids it.
  const clearAnswersAfter = (operations: any[], operandIndex: number) => {
    for (let i = operandIndex + 1; i < operations.length; i++) {
      if (operations[i].type === "TEST_RESULT") {
        break;
      }
      if (operations[i].type === "ANSWER") {
        operations[i].value = "";
      }
    }
  };

  /**
   * The components the final result may be written to, read from the test the
   * search already returned. Deriving it here means an existing calculation
   * resolves its component on load too, rather than only after the user re-picks
   * a test.
   *
   * <p>Every component, not just the numeric ones: a calculation may set a coded
   * interpretation.
   */
  const destinationComponentsFor = (index: number) => {
    const tests = sampleTestList["FINAL_RESULT"][index] || [];
    const calculation = calculationList[index];
    const test = tests.find(
      (t: any) => String(t.id) === String(calculation?.testId),
    );
    return allComponents(test);
  };

  /**
   * The component the final result is bound to, or undefined while the user has
   * yet to choose one. A test carries components that report different things,
   * so until one is named there is no result type to render against - only the
   * component answers that.
   */
  const finalComponentFor = (index: number): TestComponent | undefined => {
    const calculation = calculationList[index];
    const components = destinationComponentsFor(index);
    // Only a test that reports more than one thing leaves the question open.
    // Where there is a single component, resolving it is not a guess.
    if (calculation?.componentPending && components.length > 1) {
      return undefined;
    }
    return calculation?.componentId
      ? components.find((c) => String(c.id) === String(calculation.componentId))
      : components.find((c) => c.primary) || components[0];
  };

  const operandComponentsFor = (index: number, operationIndex: number) => {
    const tests =
      (sampleTestList["TEST_RESULT"][index] &&
        sampleTestList["TEST_RESULT"][index][operationIndex]) ||
      [];
    const operand = calculationList[index]?.operations?.[operationIndex];
    const test = tests.find(
      (t: any) => String(t.id) === String(operand?.value),
    );
    return operandComponents(test);
  };

  const answersFor = (index: number, operationIndex: number): IdValue[] => {
    const operations = calculationList[index]?.operations || [];
    const operandIndex = operations
      .slice(0, operationIndex)
      .map((operation) => operation.type)
      .lastIndexOf("TEST_RESULT");
    if (operandIndex < 0) {
      return [];
    }
    const components = operandComponentsFor(index, operandIndex);
    const chosen = operations[operandIndex].componentId;
    const component =
      components.find((c) => String(c.id) === String(chosen)) || components[0];
    return component?.resultList || [];
  };

  const componentSuffix = (
    index: number,
    operationIndex: number,
    componentId: any,
  ) => {
    const component = operandComponentsFor(index, operationIndex).find(
      (c) => String(c.id) === String(componentId),
    );
    return component ? " / " + component.value : "";
  };

  /**
   * The quoted name of a test operation's test and component for the preview,
   * or nothing while the operation names no test its list offers (OGC-1821):
   * the preview read "undefined" then.
   */
  const operandLabel = (
    index: number,
    operationIndex: number,
    operation: any,
  ) => {
    const test = (
      sampleTestList["TEST_RESULT"][index]?.[operationIndex] || []
    ).find((t: any) => String(t.id) === String(operation.value));
    return test
      ? "'" +
          test.value +
          componentSuffix(index, operationIndex, operation.componentId) +
          "'"
      : "";
  };

  /** The quoted name of the final result's test for the preview, or nothing. */
  const finalResultLabel = (index: number, calculation: any) => {
    const test = (sampleTestList["FINAL_RESULT"][index] || []).find(
      (t: any) => String(t.id) === String(calculation.testId),
    );
    return test ? "'" + test.value + "'" : "";
  };

  const answerLabel = (index: number, operationIndex: number, value: any) =>
    answersFor(index, operationIndex).find(
      (answer) => String(answer.id) === String(value),
    )?.value ?? value;

  /**
   * Changes one field of a calculation. A new sample type clears the final
   * result's test, component and value, and the tests the old sample type
   * offered (OGC-1821): they belonged to the old sample type, the preview read
   * "undefined" for a test the new one does not offer, and one of the old
   * tests could be picked while the new sample type's tests loaded.
   */
  const handleCalculationFieldChange = (e: any, index: number) => {
    const { name, value } = e.target;
    const list = [...calculationList];
    list[index][name] = value;
    if (name === "sampleId") {
      list[index].testId = null;
      list[index].componentId = null;
      list[index].result = null;
      list[index].componentPending = false;
      loadSampleTestList("FINAL_RESULT", index, 0, []);
    }
    if (name === "componentId") {
      // The new component reports its own type and offers its own options, so a
      // value picked from the previous one no longer means anything here.
      list[index].result = null;
      list[index].componentPending = false;
    }
    setCalculationList(list);
  };

  /**
   * Changes one field of an operation. A new sample type clears the
   * operation's test and component, the answers read off them and the tests
   * the old sample type offered (OGC-1821): the operation kept a test its new
   * sample type does not offer. The test search boxes of operations and of the
   * final result are keyed on the sample type, so they are drawn afresh and
   * empty: the shared box keeps the text of the test it was first given.
   */
  const handleOperationFieldChange = (
    e: any,
    index: number,
    operationIndex: number,
  ) => {
    const { name, value } = e.target;
    const list = [...calculationList];
    list[index]["operations"][operationIndex][name] = value;
    if (name === "sampleId") {
      list[index].operations[operationIndex].value = null;
      list[index].operations[operationIndex].componentId = null;
      clearAnswersAfter(list[index].operations, operationIndex);
      loadSampleTestList("TEST_RESULT", index, operationIndex, []);
    }
    if (name === "componentId") {
      clearAnswersAfter(list[index].operations, operationIndex);
    }
    setCalculationList(list);
  };

  const refusalMessage = async (
    response: Response | undefined,
    fallbackId: string,
  ): Promise<string> => {
    const body = await response
      ?.clone()
      .json()
      .catch(() => null);
    return resolveApiErrorMessage(intl, body, fallbackId);
  };

  /**
   * Takes the stored copy of a rule after a save or a switch (OGC-1821), so
   * the rule can be switched and saved again without reloading the page: a
   * rule made here kept no id, so its switch sent nothing, and every rule kept
   * the version it was loaded with, so its next save failed as stale and
   * Submit was turned off after a save to hide it.
   */
  const takeStoredCopy = (index: number, id, done = () => {}) => {
    if (id == null) {
      done();
      return;
    }
    getFromOpenElisServer(
      `/rest/test-calculations?id=${encodeURIComponent(id)}`,
      (stored) => {
        if (componentMounted.current && Array.isArray(stored) && stored[0]) {
          setCalculationList((current) =>
            current.map((calculation, place) =>
              place === index
                ? withStoredCopy(calculation, stored[0])
                : calculation,
            ),
          );
        }
        done();
      },
    );
  };

  const releaseSubmit = () => {
    if (componentMounted.current) {
      setIsSubmitting(false);
    }
  };

  /**
   * Tells how a save went. A new rule takes the id the save answered at once,
   * so its switch works even when the stored copy cannot be read, and Submit
   * and the switches wait until the stored copy is in, so the next save or
   * switch names the rule as stored.
   */
  const handleCalculationSubmited = async (
    response: Response | undefined,
    index: number,
  ) => {
    if (response?.status === 200) {
      const saved = await bodyOf(response);
      const id = saved?.id ?? calculationListRef.current[index]?.id;
      if (id != null && componentMounted.current) {
        setCalculationList((current) =>
          current.map((calculation, place) =>
            place === index && calculation.id == null
              ? { ...calculation, id }
              : calculation,
          ),
        );
      }
      takeStoredCopy(index, id, releaseSubmit);
      setNotificationVisible(true);
      addNotification({
        kind: NotificationKinds.success,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "save.success" }),
      });
    } else {
      const message = await refusalMessage(
        response,
        "error.duplicate.calculationname",
      );
      setIsSubmitting(false);
      setNotificationVisible(true);
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message,
      });
    }
  };

  const handleSubmit = (event: any, index: number) => {
    event.preventDefault();
    if (isSubmitting) {
      return;
    }
    setIsSubmitting(true);
    calculationList[index]["operations"].forEach(
      (operation, operationIndex) => {
        operation.order = operationIndex;
      },
    );
    try {
      // Same as the reflex builder: the pickers display a default component,
      // and the calculation has to carry the one it is displaying rather than
      // save against none.
      // componentPending only says whether this row is waiting on a choice;
      // it describes the editor, not the calculation.
      const currentCalculation = { ...calculationList[index] } as any;
      delete currentCalculation.componentPending;
      const calculation = {
        ...currentCalculation,
        componentId:
          calculationList[index].componentId ||
          finalComponentFor(index)?.id ||
          null,
        operations: (calculationList[index].operations || []).map(
          (operation: any, operationIndex: number) =>
            operation.type === "TEST_RESULT"
              ? {
                  ...operation,
                  componentId:
                    operation.componentId ||
                    operandComponentsFor(index, operationIndex)[0]?.id ||
                    null,
                }
              : operation,
        ),
      };
      postToOpenElisServerFullResponse(
        "/rest/test-calculation",
        JSON.stringify(calculation),
        (response) => handleCalculationSubmited(response, index),
      );
    } catch {
      setIsSubmitting(false);
      setNotificationVisible(true);
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "error.invalid.calculation.logic" }),
      });
    }
  };
  function getOperationInputByType(
    index: number,
    operationIndex: number,
    type: OperationType,
    operation: OperationModel,
  ) {
    switch (type) {
      case "TEST_RESULT": {
        return (
          <>
            <Column lg={4} md={2} sm={1}>
              <Select
                data-cy="add-sample"
                id={index + "_" + operationIndex + "_sample"}
                name="sampleId"
                labelText={
                  <FormattedMessage id="rulebuilder.label.selectSample" />
                }
                value={operation.sampleId ?? ""}
                onChange={(e) => {
                  handleOperationFieldChange(
                    e,
                    index,
                    operationIndex,
                  ); /*resetOperationValue(index, operationIndex, operation)*/
                  handleSampleSelected(e, "TEST_RESULT", index, operationIndex);
                }}
                required
              >
                <SelectItem text="" value="" />
                {sampleList.map((sample, sample_index) => (
                  <SelectItem
                    text={sample.value}
                    value={sample.id}
                    key={sample_index}
                  />
                ))}
              </Select>
            </Column>
            <Column lg={3} md={2} sm={1}>
              <AutoComplete
                key={`sample-${operation.sampleId}`}
                id={index + "_" + operationIndex + "_testresult"}
                label={<FormattedMessage id="rulebuilder.label.searchTest" />}
                name="operationtestName"
                value={operation.value}
                onSelect={(id) =>
                  handleOperationTestSelection(id, index, operationIndex)
                }
                required
                suggestions={
                  sampleTestList["TEST_RESULT"][index]
                    ? sampleTestList["TEST_RESULT"][index][operationIndex]
                    : []
                }
              ></AutoComplete>
            </Column>
            <Column lg={3} md={2} sm={1}>
              <Select
                id={index + "_" + operationIndex + "_component"}
                name="componentId"
                labelText={
                  <FormattedMessage id="testcalculation.label.selectComponent" />
                }
                value={
                  operation.componentId ||
                  operandComponentsFor(index, operationIndex)[0]?.id ||
                  ""
                }
                disabled={
                  operandComponentsFor(index, operationIndex).length === 0
                }
                onChange={(e) =>
                  handleOperationFieldChange(e, index, operationIndex)
                }
              >
                <SelectItem text="" value="" />
                {operandComponentsFor(index, operationIndex).map(
                  (component: any, c_index: number) => (
                    <SelectItem
                      text={component.value}
                      value={component.id}
                      key={c_index}
                    />
                  ),
                )}
              </Select>
            </Column>
          </>
        );
      }
      case "MATH_FUNCTION":
        return (
          <>
            <Column lg={5}>
              <Select
                id={index + "_" + operationIndex + "_mathfunction"}
                name="value"
                labelText={
                  <FormattedMessage id="testcalculation.label.mathFucntion" />
                }
                value={operation.value ?? ""}
                onChange={(e) => {
                  handleOperationFieldChange(e, index, operationIndex);
                }}
                required
              >
                <SelectItem text="" value="" />
                {mathFunctions.map((fn, fn_index) => (
                  <SelectItem text={fn.value} value={fn.id} key={fn_index} />
                ))}
              </Select>
            </Column>
            <Column lg={5}> </Column>
          </>
        );
      case "INTEGER":
        return (
          <>
            <Column lg={5}>
              <TextInput
                name="value"
                type="number"
                id={index + "_" + operationIndex + "_integer"}
                step="any"
                labelText={
                  <FormattedMessage id="testcalculation.label.integer" />
                }
                value={operation.value ?? ""}
                onChange={(e) => {
                  handleOperationFieldChange(e, index, operationIndex);
                }}
              />
            </Column>
            <Column lg={5}> </Column>
          </>
        );
      case "ANSWER":
        return (
          <>
            <Column lg={5}>
              <Select
                id={index + "_" + operationIndex + "_answer"}
                name="value"
                labelText={
                  <FormattedMessage id="testcalculation.label.answer" />
                }
                value={operation.value ?? ""}
                onChange={(e) => {
                  handleOperationFieldChange(e, index, operationIndex);
                }}
                required
              >
                <SelectItem text="" value="" />
                {answersFor(index, operationIndex).map((answer, a_index) => (
                  <SelectItem
                    text={answer.value}
                    value={answer.id}
                    key={a_index}
                  />
                ))}
              </Select>
            </Column>
            <Column lg={5}> </Column>
          </>
        );
      case "PATIENT_ATTRIBUTE":
        return (
          <>
            <Column lg={5}>
              <Select
                id={index + "_" + operationIndex + "_patientattribute"}
                name="value"
                labelText={
                  <FormattedMessage id="testcalculation.label.patientAttribute" />
                }
                value={operation.value ?? ""}
                onChange={(e) => {
                  handleOperationFieldChange(e, index, operationIndex);
                }}
                required
              >
                <SelectItem text="" value="" />
                <SelectItem
                  text={intl.formatMessage({
                    id: "testcalculation.label.patientAgeYears",
                  })}
                  value="AGE"
                />
              </Select>
            </Column>
            <Column lg={5}> </Column>
          </>
        );
    }
  }

  /**
   * The control the final result is entered with, chosen by what the selected
   * component reports and offering that component's own options.
   *
   * <p>Reading the type off the test instead named the primary component's, and
   * reading the options off the test offered every component's merged together,
   * so two coded components of one test were indistinguishable here. A numeric
   * component takes no control - the formula produces its value.
   */
  function getResultInputForComponent(
    component: TestComponent | undefined,
    index: number,
    calculation: CalculatedValueFormModel,
  ) {
    if (!component) {
      return null;
    }
    switch (component.resultType) {
      case "D":
        return (
          <div>
            <Select
              id={index + "_resultdictionary"}
              name="result"
              labelText={
                <FormattedMessage id="testcalculation.label.selectDictionaryValue" />
              }
              value={calculation.result || ""}
              className="inputSelect"
              onChange={(e) => {
                handleCalculationFieldChange(e, index);
              }}
              required
            >
              <SelectItem text="" value="" />
              {(component.resultList || []).map(
                (result: IdValue, result_index: number) => (
                  <SelectItem
                    text={result.value}
                    value={result.id}
                    key={result_index}
                  />
                ),
              )}
            </Select>
          </div>
        );

      case "A":
      case "R":
        return (
          <div>
            <TextInput
              name="result"
              className="inputText"
              id={index + "_resultfreetext"}
              labelText={
                <FormattedMessage id="testcalculation.label.textValue" />
              }
              value={calculation.result || ""}
              onChange={(e) => {
                handleCalculationFieldChange(e, index);
              }}
            />
          </div>
        );
    }
  }
  const addOperationBySelect = (
    e: any,
    index: number,
    operationIndex: number,
  ) => {
    const { value } = e.target;
    insertOperation(index, operationIndex, value);
  };

  /**
   * Switches one rule. The switch names the version the page read, so a rule
   * changed elsewhere since is refused with the reason rather than switched,
   * and saves and switches wait until the switched rule's stored copy is in,
   * so none of them names the version the switch replaced (OGC-1821). A
   * refused switch turns back only that rule.
   */
  const toggleCalculation = (e, index) => {
    const calculation = calculationList[index];
    const setActive = (active) =>
      setCalculationList((current) =>
        current.map((rule, place) =>
          place === index ? { ...rule, active } : rule,
        ),
      );
    setActive(e);

    if (calculation.id != null) {
      setIsSubmitting(true);
      const endpoint = e
        ? "/rest/activate-test-calculation/" + calculation.id
        : "/rest/deactivate-test-calculation/" + calculation.id;
      postToOpenElisServerFullResponse(
        endpoint,
        JSON.stringify({ lastupdated: calculation.lastupdated }),
        async (response) => {
          if (response?.status === 200) {
            takeStoredCopy(index, calculation.id, releaseSubmit);
            return;
          }
          const message = await refusalMessage(response, "save.error.msg");
          releaseSubmit();
          setActive(!e);
          setNotificationVisible(true);
          addNotification({
            kind: NotificationKinds.error,
            title: intl.formatMessage({ id: "notification.title" }),
            message,
          });
        },
      );
    }
  };

  return (
    <div className="adminPageContent">
      <PageBreadCrumb breadcrumbs={breadcrumbs} />
      <Grid fullWidth={true}>
        <Column lg={16}>
          <Section>
            <Heading>
              <FormattedMessage id="sidenav.label.admin.testmgt.calculated" />
            </Heading>
          </Section>
        </Column>
      </Grid>
      {notificationVisible === true ? <AlertDialog /> : ""}
      {loading && <Loading></Loading>}
      <div style={{ margin: "1rem 30px", maxWidth: "40rem" }}>
        <Search
          id="calculation-rule-search"
          size="lg"
          labelText={intl.formatMessage({ id: "testcalculation.search.label" })}
          placeholder={intl.formatMessage({
            id: "testcalculation.search.placeholder",
          })}
          value={ruleSearch}
          onChange={(e) => {
            ruleSearchRef.current = e.target.value;
            setRuleSearch(e.target.value);
            setSearchMatches(
              rulesMatching(
                e.target.value,
                calculationList,
                sampleTestList["FINAL_RESULT"],
              ),
            );
            setRulePage(1);
          }}
        />
      </div>
      {rulesOnPage.map(({ calculation, index }) => (
        <div key={index} className="rules">
          <div className="first-division">
            <Form onSubmit={(e) => handleSubmit(e, index)}>
              <Stack gap={7}>
                <div className="ruleBody">
                  <div className="inlineDiv">
                    <div>
                      <TextInput
                        required
                        name="name"
                        className="reflexInputText"
                        type="text"
                        id={index + "_name"}
                        labelText={
                          <FormattedMessage id="testcalculation.label.name" />
                        }
                        value={calculation.name ?? ""}
                        onChange={(e) => handleCalculationFieldChange(e, index)}
                      />
                    </div>
                    <div>&nbsp; &nbsp;</div>
                    <div>
                      <Toggle
                        toggled={!!calculation.active}
                        disabled={isSubmitting}
                        aria-label={intl.formatMessage({
                          id: "rulebuilder.label.toggleRule",
                        })}
                        id={index + "_toggle"}
                        labelText={intl.formatMessage({
                          id: "rulebuilder.label.toggleRule",
                        })}
                        onToggle={(e) => toggleCalculation(e, index)}
                      />
                    </div>
                    <div>&nbsp; &nbsp; &nbsp; &nbsp; &nbsp; &nbsp;</div>
                    <div>
                      <Checkbox
                        labelText={intl.formatMessage(
                          { id: "rulebuilder.label.activeState" },
                          {
                            state: intl.formatMessage({
                              id: calculation.active
                                ? "true.label"
                                : "false.label",
                            }),
                          },
                        )}
                        name="active"
                        id={index + "_active"}
                        checked={!!calculation.active}
                        disabled
                        readOnly
                      />
                    </div>
                  </div>
                  <div style={{ marginTop: "1rem" }}>
                    <Accordion className="ruleBuilderAccordion">
                      <AccordionItem
                        title={
                          <FormattedMessage
                            id="rulebuilder.label.ruleDetails"
                            defaultMessage="Rule details"
                          />
                        }
                      >
                        <div
                          className="inlineDiv"
                          style={{
                            display: "flex",
                            flexDirection:
                              window.innerWidth < 768 ? "column" : "row",
                          }}
                        >
                          <FormattedMessage id="label.button.add" /> &nbsp;
                          &nbsp;
                          <div>
                            <Button
                              style={{
                                marginTop: window.innerWidth < 768 && "0.5rem",
                                marginLeft:
                                  window.innerWidth > 500 &&
                                  window.innerWidth < 1800
                                    ? "0.3rem"
                                    : "0.5rem",
                                marginRight:
                                  window.innerWidth < 768 ? "0.3rem" : "0.5rem",
                              }}
                              renderIcon={Add}
                              id={index + "_testresult"}
                              kind="tertiary"
                              size="sm"
                              onClick={() => addOperation(index, "TEST_RESULT")}
                            >
                              <FormattedMessage id="testcalculation.label.testResult" />
                            </Button>
                          </div>
                          <div>&nbsp; &nbsp;</div>
                          <div>
                            <Button
                              style={{
                                marginLeft:
                                  window.innerWidth > 500 &&
                                  window.innerWidth < 1800
                                    ? "0.3rem"
                                    : "0.5rem",
                                marginRight:
                                  window.innerWidth < 768 ? "0.3rem" : "0.5rem",
                              }}
                              renderIcon={Add}
                              id={index + "_mathfunction"}
                              kind="tertiary"
                              size="sm"
                              onClick={() =>
                                addOperation(index, "MATH_FUNCTION")
                              }
                            >
                              <FormattedMessage id="testcalculation.label.mathFucntion" />
                            </Button>
                          </div>
                          <div>&nbsp; &nbsp;</div>
                          <div>
                            <Button
                              style={{
                                marginLeft:
                                  window.innerWidth > 500 &&
                                  window.innerWidth < 1800
                                    ? "0.3rem"
                                    : "0.5rem",
                                marginRight:
                                  window.innerWidth < 768 ? "0.3rem" : "0.5rem",
                              }}
                              renderIcon={Add}
                              id={index + "_integer"}
                              kind="tertiary"
                              size="sm"
                              onClick={() => addOperation(index, "INTEGER")}
                            >
                              <FormattedMessage id="testcalculation.label.integer" />
                            </Button>
                          </div>
                          <div>&nbsp; &nbsp;</div>
                          <div>
                            <Button
                              style={{
                                marginLeft:
                                  window.innerWidth > 500 &&
                                  window.innerWidth < 1800
                                    ? "0.3rem"
                                    : "0.5rem",
                                marginRight:
                                  window.innerWidth < 768 ? "0.3rem" : "0.5rem",
                              }}
                              renderIcon={Add}
                              id={index + "_answer"}
                              kind="tertiary"
                              size="sm"
                              onClick={() => addOperation(index, "ANSWER")}
                            >
                              <FormattedMessage id="testcalculation.label.answer" />
                            </Button>
                          </div>
                          <div>&nbsp; &nbsp;</div>
                          <div>
                            <Button
                              style={{
                                marginLeft:
                                  window.innerWidth > 500 &&
                                  window.innerWidth < 1800
                                    ? "0.3rem"
                                    : "0.5rem",
                                marginRight:
                                  window.innerWidth < 768 ? "0.3rem" : "0.5rem",
                                width: window.innerWidth < 1200 && "7rem",
                              }}
                              renderIcon={Add}
                              id={index + "_patientattribute"}
                              kind="tertiary"
                              size="sm"
                              onClick={() =>
                                addOperation(index, "PATIENT_ATTRIBUTE")
                              }
                            >
                              <FormattedMessage id="testcalculation.label.patientAttribute" />
                            </Button>
                          </div>
                        </div>
                        <div className="section">
                          <div className="inlineDiv">
                            <h5>
                              <FormattedMessage id="testcalculation.label.calculation" />
                            </h5>
                          </div>
                          <div className="section">
                            <div className="inlineDiv">
                              &nbsp;{" "}
                              {calculation.operations.map(
                                (operation, operationIndex) => (
                                  <div key={rowKey(operation)}>
                                    {operation.type === "TEST_RESULT"
                                      ? operandLabel(
                                          index,
                                          operationIndex,
                                          operation,
                                        )
                                      : operation.type === "ANSWER"
                                        ? answerLabel(
                                            index,
                                            operationIndex,
                                            operation.value,
                                          )
                                        : operation.value}{" "}
                                    &nbsp;
                                  </div>
                                ),
                              )}{" "}
                              {<b style={{ color: "red" }}>{" ⟶ "}</b>} &nbsp;{" "}
                              {finalResultLabel(index, calculation)}
                            </div>
                          </div>
                          <Grid>
                            <Column lg={16} md={8} sm={4}>
                              {" "}
                              &nbsp; &nbsp; &nbsp; &nbsp; &nbsp; &nbsp;
                              &nbsp;{" "}
                            </Column>
                            <Column lg={16}>
                              {" "}
                              &nbsp; &nbsp; &nbsp; &nbsp; &nbsp; &nbsp;
                              &nbsp;{" "}
                            </Column>
                          </Grid>
                          {calculation.operations.map(
                            (operation, operation_index) => (
                              <Grid key={rowKey(operation)}>
                                {getOperationInputByType(
                                  index,
                                  operation_index,
                                  operation.type,
                                  operation,
                                )}
                                <Column lg={2}>
                                  {operation.type !== "" && (
                                    <IconButton
                                      renderIcon={Subtract}
                                      id={index + "_removeoperation"}
                                      kind="ghost"
                                      label={intl.formatMessage({
                                        id: "label.button.remove",
                                      })}
                                      size="sm"
                                      onClick={() =>
                                        removeOperation(index, operation_index)
                                      }
                                    />
                                  )}
                                </Column>
                                <Column lg={4} md={2} sm={1}>
                                  <Select
                                    id={
                                      index +
                                      "_" +
                                      operation_index +
                                      "_addoperation"
                                    }
                                    name="addoperation"
                                    labelText={
                                      <FormattedMessage id="testcalculation.label.insertOperation" />
                                    }
                                    value={calculation.sampleId ?? ""}
                                    className="inputSelect"
                                    onChange={(e) => {
                                      addOperationBySelect(
                                        e,
                                        index,
                                        operation_index,
                                      );
                                    }}
                                  >
                                    <SelectItem text="" value="" />
                                    <SelectItem
                                      text={intl.formatMessage({
                                        id: "testcalculation.label.testResult",
                                      })}
                                      value="TEST_RESULT"
                                    />
                                    <SelectItem
                                      text={intl.formatMessage({
                                        id: "testcalculation.label.mathFucntion",
                                      })}
                                      value="MATH_FUNCTION"
                                    />
                                    <SelectItem
                                      text={intl.formatMessage({
                                        id: "testcalculation.label.integer",
                                      })}
                                      value="INTEGER"
                                    />
                                    <SelectItem
                                      text={intl.formatMessage({
                                        id: "testcalculation.label.answer",
                                      })}
                                      value="ANSWER"
                                    />
                                    <SelectItem
                                      text={intl.formatMessage({
                                        id: "testcalculation.label.patientAttribute",
                                      })}
                                      value="PATIENT_ATTRIBUTE"
                                    />
                                  </Select>
                                  {/* )} */}
                                </Column>
                                <Column lg={16} md={8} sm={4}>
                                  {" "}
                                  &nbsp; &nbsp; &nbsp; &nbsp; &nbsp; &nbsp;
                                  &nbsp;{" "}
                                </Column>
                                <Column lg={16} md={8} sm={4}>
                                  {" "}
                                  &nbsp; &nbsp; &nbsp; &nbsp; &nbsp; &nbsp;
                                  &nbsp;{" "}
                                </Column>
                              </Grid>
                            ),
                          )}
                        </div>
                        <div className="section">
                          <Grid>
                            <Column lg={16}>
                              <h6>
                                <FormattedMessage id="testcalculation.label.finalresult" />
                              </h6>
                            </Column>
                            <Column lg={3} md={2} sm={4}>
                              <Select
                                data-cy="calc-sample"
                                id={index + "_sample"}
                                name="sampleId"
                                labelText={
                                  <FormattedMessage id="rulebuilder.label.selectSample" />
                                }
                                value={calculation.sampleId ?? ""}
                                className="inputSelect"
                                onChange={(e) => {
                                  handleCalculationFieldChange(
                                    e,
                                    index,
                                  ); /*resetCalculationValue(index, calculation)*/
                                  handleSampleSelected(
                                    e,
                                    "FINAL_RESULT",
                                    index,
                                    0,
                                  );
                                }}
                                required
                              >
                                <SelectItem text="" value="" />
                                {sampleList.map((sample, sample_index) => (
                                  <SelectItem
                                    text={sample.value}
                                    value={sample.id}
                                    key={sample_index}
                                  />
                                ))}
                              </Select>
                            </Column>
                            <Column lg={4} md={2} sm={4}>
                              <AutoComplete
                                key={`sample-${calculation.sampleId}`}
                                id={index + "_finalresult"}
                                class="inputText"
                                label={
                                  <FormattedMessage id="testcalculation.label.finalresult" />
                                }
                                name="testName"
                                onSelect={(id) =>
                                  handleTestSelection(id, index)
                                }
                                value={calculation.testId ?? ""}
                                suggestions={
                                  sampleTestList["FINAL_RESULT"][index]
                                    ? sampleTestList["FINAL_RESULT"][index]
                                    : []
                                }
                                required
                              ></AutoComplete>
                            </Column>
                            <Column lg={3} md={2} sm={4}>
                              <Select
                                id={index + "_finalcomponent"}
                                name="componentId"
                                labelText={
                                  <FormattedMessage id="testcalculation.label.finalComponent" />
                                }
                                value={finalComponentFor(index)?.id || ""}
                                disabled={
                                  destinationComponentsFor(index).length === 0
                                }
                                onChange={(e) =>
                                  handleCalculationFieldChange(e, index)
                                }
                                required
                              >
                                {!finalComponentFor(index) && (
                                  <SelectItem text="" value="" />
                                )}
                                {destinationComponentsFor(index).map(
                                  (component: any, c_index: number) => (
                                    <SelectItem
                                      text={component.value}
                                      value={component.id}
                                      key={c_index}
                                    />
                                  ),
                                )}
                              </Select>
                            </Column>
                            <Column lg={3} md={1} sm={4}>
                              {getResultInputForComponent(
                                finalComponentFor(index),
                                index,
                                calculation,
                              )}
                            </Column>
                            <Column lg={3} md={1} sm={4}>
                              <TextArea
                                name="note"
                                id={index + "_note"}
                                rows={1}
                                labelText={
                                  <FormattedMessage id="rulebuilder.label.addExternalNote" />
                                }
                                value={calculation.note ?? ""}
                                onChange={(e) => {
                                  handleCalculationFieldChange(e, index);
                                }}
                              />
                            </Column>
                          </Grid>
                        </div>
                        <Button
                          renderIcon={Save}
                          id={"submit_" + index}
                          type="submit"
                          kind="primary"
                          size="sm"
                          disabled={isSubmitting}
                        >
                          <FormattedMessage id="label.button.submit" />
                        </Button>
                      </AccordionItem>
                    </Accordion>
                  </div>
                </div>
              </Stack>
            </Form>
          </div>
        </div>
      ))}
      {ruleSearch.trim() && matchingRules.length === 0 && (
        <p style={{ margin: "1rem 30px" }}>
          <FormattedMessage
            id="testcalculation.search.noMatch"
            values={{ search: ruleSearch.trim() }}
          />
        </p>
      )}
      {matchingRules.length > 0 && (
        <div style={{ margin: "1rem 30px" }}>
          <Pagination
            page={rulePage}
            pageSize={rulePageSize}
            pageSizes={RULE_PAGE_SIZES}
            totalItems={matchingRules.length}
            onChange={({ page, pageSize }) => {
              setRulePage(page);
              setRulePageSize(pageSize);
            }}
            forwardText={intl.formatMessage({ id: "pagination.forward" })}
            backwardText={intl.formatMessage({ id: "pagination.backward" })}
            itemsPerPageText={intl.formatMessage({
              id: "pagination.items-per-page",
            })}
            itemRangeText={(min, max, total) =>
              intl.formatMessage(
                { id: "pagination.item-range" },
                { min, max, total },
              )
            }
            pageRangeText={(_current, total) =>
              intl.formatMessage({ id: "pagination.page-range" }, { total })
            }
          />
        </div>
      )}
      <Button
        data-cy="calcRule"
        onClick={handleRuleAdd}
        size="lg"
        kind="tertiary"
        renderIcon={Add}
        style={{ marginLeft: "30px", marginTop: "1rem" }}
      >
        <FormattedMessage id="rulebuilder.label.addRule" />
      </Button>
    </div>
  );
};

export default CalculatedValue;
