import React, { useContext, useState, useEffect, useRef } from "react";
import {
  Form,
  Stack,
  TextInput,
  TextArea,
  Select,
  SelectItem,
  Button,
  Checkbox,
  IconButton,
  Toggle,
  Loading,
  Grid,
  Column,
  Accordion,
  AccordionItem,
  Pagination,
  Search,
} from "@carbon/react";
import { Add, Subtract } from "@carbon/react/icons";
import AutoComplete from "../../common/AutoComplete";
import { keepRowKey, placeOf, rowKey, withoutRow } from "../../utils/rowKey";
import RuleBuilderFormValues from "../../formModel/innitialValues/RuleBuilderFormValues";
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
import { FormattedMessage, useIntl } from "react-intl";
import "./ReflexStyles.css";
import "../ruleBuilderAccordion.css";

const RULE_PAGE_SIZES = [10, 20, 50];

/**
 * Merges what the saved rules' tests give into a map kept per rule and per
 * condition or action place ({ruleIndex: {itemIndex: value}}). An entry
 * already there wins, since it was set by a pick made after the saved rules'
 * tests were asked for.
 */
const mergeKeepingCurrent = (current, incoming) => {
  const merged = { ...current };
  Object.keys(incoming).forEach((index) => {
    merged[index] = { ...incoming[index], ...(current[index] || {}) };
  });
  return merged;
};

const sameText = (a, b) => String(a ?? "") === String(b ?? "");

/**
 * Gives each condition or action on the page the ids of its stored copy,
 * paired by what it says rather than by place: the server returns them in its
 * own order. One the stored rule lacks keeps the ids it had.
 */
const withStoredIds = (items, storedItems, fields, ids) => {
  const unpaired = [...(storedItems || [])];
  return (items || []).map((item) => {
    const at = unpaired.findIndex(
      (stored) =>
        fields.every((field) => sameText(item[field], stored[field])) &&
        (!item.componentId ||
          !stored.componentId ||
          sameText(item.componentId, stored.componentId)),
    );
    if (at < 0) {
      return item;
    }
    const [stored] = unpaired.splice(at, 1);
    const paired = keepRowKey(item, { ...item });
    ids.forEach((id) => {
      paired[id] = stored[id];
    });
    return paired;
  });
};

const PAGE_OWNED = ["ruleName", "overall", "toggled", "conditions", "actions"];

/**
 * The rule on the page with what only the server knows taken from its stored
 * copy (OGC-1821): the id a new rule was given, the version a save must name,
 * whether it is on, and the ids of its conditions and actions. What the page
 * edits stays as the page has it.
 */
const withStoredCopy = (rule, stored) => {
  const serverOwned = { ...stored };
  PAGE_OWNED.forEach((field) => delete serverOwned[field]);
  return {
    ...rule,
    ...serverOwned,
    conditions: withStoredIds(
      rule.conditions,
      stored.conditions,
      ["sampleId", "testId", "relation", "value", "value2"],
      ["id", "testAnalyteId"],
    ),
    actions: withStoredIds(
      rule.actions,
      stored.actions,
      [
        "sampleId",
        "reflexTestId",
        "internalNote",
        "externalNote",
        "addNotification",
      ],
      ["id", "testReflexId"],
    ),
  };
};

const bodyOf = async (response) => {
  try {
    return await response.clone().json();
  } catch {
    return null;
  }
};

function ReflexRule() {
  const componentMounted = useRef(false);

  const intl = useIntl();

  const FIELD = {
    conditions: "conditions",
    actions: "actions",
  };
  const conditionsObj = {
    id: null,
    sampleId: "",
    componentId: "",
    testName: "",
    testId: "",
    relation: "",
    value: "0",
    value2: "0",
    testAnalyteId: null,
  };
  const actionObj = {
    id: null,
    sampleId: "",
    reflexTestName: "",
    reflexTestId: "",
    internalNote: "",
    externalNote: "",
    addNotification: "Y",
    testReflexId: null,
  };

  const ruleObj = {
    id: null,
    ruleName: "",
    overall: "",
    toggled: true,
    active: true,
    analyteId: null,
    conditions: [conditionsObj],
    actions: [actionObj],
  };

  const [ruleList, setRuleList] = useState(() => [
    JSON.parse(JSON.stringify(RuleBuilderFormValues)),
  ]);
  const [sampleList, setSampleList] = useState([]);
  const [generalRelationOptions, setGeneralRelationOptions] = useState([]);
  const [numericRelationOptions, setNumericRelationOptions] = useState([]);
  const [overallOptions, setOverallOptions] = useState([]);
  const [testResultList, setTestResultList] = useState({}); //{index :{field_index:{type : "T" ,list : []}}}
  const [sampleTestList, setSampleTestList] = useState({
    conditions: {},
    actions: {},
  }); //{field :{index :{field_index:[]}}}
  const [loading, setLoading] = useState(true);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [errors, setErrors] = useState({});
  const { notificationVisible, setNotificationVisible, addNotification } =
    useContext(NotificationContext);
  const [ruleSearch, setRuleSearch] = useState("");
  const [searchMatches, setSearchMatches] = useState(null);
  const [rulePage, setRulePage] = useState(1);
  const [rulePageSize, setRulePageSize] = useState(RULE_PAGE_SIZES[1]);
  const ruleSearchRef = useRef("");
  const ruleListRef = useRef(ruleList);
  const sampleTestListRef = useRef(sampleTestList);

  useEffect(() => {
    ruleListRef.current = ruleList;
  }, [ruleList]);

  useEffect(() => {
    sampleTestListRef.current = sampleTestList;
  }, [sampleTestList]);

  useEffect(() => {
    componentMounted.current = true;
    getFromOpenElisServer("/rest/displayList/SAMPLE_TYPE_ACTIVE", fetchSamples);
    getFromOpenElisServer("/rest/reflexrule-options", fetchRuleOptions);
    // A link from the Test Editor names one rule, so fetch just that rule instead
    // of the whole collection.
    const selectedRuleId = new URLSearchParams(window.location.search).get(
      "id",
    );
    getFromOpenElisServer(
      selectedRuleId
        ? `/rest/reflexrules?id=${encodeURIComponent(selectedRuleId)}`
        : "/rest/reflexrules",
      fetchReflexRules,
    );

    return () => {
      // This code runs when component is unmounted
      componentMounted.current = false;
    };
  }, []);

  /**
   * Asks once for the tests of every sample type the saved rules name, each
   * named once (OGC-1821): the request repeated a sample type for every
   * condition and action, 1,000 entries at 500 rules. The spinner ends when
   * the tests arrive, or at once when no rule names a sample type; it used to
   * spin for ever then.
   */
  const loadDefaultTestResultList = (rules) => {
    const sampleTypes = new Set();
    rules.forEach((rule) => {
      [...(rule.conditions || []), ...(rule.actions || [])].forEach((item) => {
        if (item.sampleId) {
          sampleTypes.add(item.sampleId);
        }
      });
    });
    if (sampleTypes.size === 0) {
      setLoading(false);
      return;
    }
    getFromOpenElisServer(
      "/rest/test-display-beans-map?samplesTypes=" + [...sampleTypes].join(","),
      (resp) => buildSampleTests(resp || {}, rules),
    );
  };

  /**
   * Gives every saved rule the tests of its sample types, and each condition
   * the results of its test, in one update (OGC-1821). A test or sample type
   * picked while the tests were on their way is kept. The search is matched
   * again against the list as it is now, so a rule found by a test shows once
   * the tests are known and a rule added meanwhile is found; a rule already
   * shown stays, even one renamed so that it no longer fits the search.
   */
  const buildSampleTests = (sampleTestsMap, rules) => {
    if (!componentMounted.current) {
      return;
    }
    const conditionTests = {};
    const actionTests = {};
    const results = {};
    rules.forEach((rule, index) => {
      (rule.conditions || []).forEach((condition, conditionIndex) => {
        if (!condition.sampleId) {
          return;
        }
        const tests = sampleTestsMap[condition.sampleId] || [];
        conditionTests[index] = conditionTests[index] || {};
        conditionTests[index][conditionIndex] = tests;
        const test = condition.value
          ? tests.find(
              (t) => String(t.id).trim() === String(condition.testId).trim(),
            )
          : undefined;
        if (test) {
          results[index] = results[index] || {};
          results[index][conditionIndex] = {
            list: test.resultList,
            type: test.resultType,
          };
        }
      });
      (rule.actions || []).forEach((action, actionIndex) => {
        if (!action.sampleId) {
          return;
        }
        actionTests[index] = actionTests[index] || {};
        actionTests[index][actionIndex] = sampleTestsMap[action.sampleId] || [];
      });
    });
    const current = sampleTestListRef.current;
    const merged = {
      conditions: mergeKeepingCurrent(current.conditions, conditionTests),
      actions: mergeKeepingCurrent(current.actions, actionTests),
    };
    sampleTestListRef.current = merged;
    setSampleTestList(merged);
    setTestResultList((currentResults) =>
      mergeKeepingCurrent(currentResults, results),
    );
    const found = rulesMatching(
      ruleSearchRef.current,
      ruleListRef.current,
      merged,
    );
    setSearchMatches((shown) =>
      found && shown
        ? [...new Set([...shown, ...found])].sort((a, b) => a - b)
        : found,
    );
    setLoading(false);
  };

  const addError = (errorObj) => {
    const error = { ...errors };
    error[errorObj.name] = errorObj.error;
    setErrors(error);
  };

  const clearError = (field) => {
    const error = { ...errors };
    delete error[field];
    setErrors(error);
  };

  const handleRuleFieldChange = (e, index) => {
    const { name, value } = e.target;
    const list = [...ruleList];
    list[index][name] = value;
    setRuleList(list);
  };

  /**
   * Changes one field of a condition or action. A new sample type clears the
   * row's test and what was read off it (OGC-1821): the row kept a test its
   * new sample type does not offer, showed that test's raw id in its search
   * box and saved it under the new sample type. The search box is keyed on
   * the sample type, so it is drawn afresh and empty: the shared box keeps
   * the text of the test it was first given.
   */
  const handleRuleFieldItemChange = (e, index, itemIndex, field) => {
    const { name, value } = e.target;
    const list = [...ruleList];
    list[index][field][itemIndex][name] = value;
    if (name === "sampleId") {
      clearRowTest(list[index][field][itemIndex], index, itemIndex, field);
    }
    if (name === "componentId") {
      // The new component reports its own type and offers its own options, so a
      // value picked from the previous one no longer means anything here.
      list[index][field][itemIndex].value = "0";
      list[index][field][itemIndex].componentPending = false;
    }
    setRuleList(list);
  };

  /**
   * Takes a condition's or an action's test off it, with the component, value
   * and result list a condition read off that test, and the tests its old
   * sample type offered: one of those could be picked while the new sample
   * type's tests loaded, and was saved under a sample type that does not
   * offer it.
   */
  const clearRowTest = (row, index, itemIndex, field) => {
    loadSampleTestList(field, index, itemIndex, []);
    if (field === FIELD.actions) {
      row.reflexTestId = "";
      row.reflexTestName = "";
      return;
    }
    row.testId = "";
    row.testName = "";
    row.componentId = "";
    row.componentPending = false;
    row.value = "0";
    setTestResultList((current) => {
      if (!current[index]?.[itemIndex]) {
        return current;
      }
      const rows = { ...current[index] };
      delete rows[itemIndex];
      return { ...current, [index]: rows };
    });
  };

  const handleAutoCompleteRuleFieldItemChange = (
    value,
    name,
    index,
    itemIndex,
    field,
  ) => {
    const list = [...ruleList];
    list[index][field][itemIndex][name] = value;
    setRuleList(list);
  };

  const handleTestSelected = (id, index, item_index, field) => {
    var testDetails = { resultList: [], resultType: "N" };
    if (sampleTestList[field]) {
      testDetails = sampleTestList[field][index][item_index].find(
        (test) => test.id == id,
      );
    }

    setTestResultList((current) => ({
      ...current,
      [index]: {
        ...(current[index] || {}),
        [item_index]: {
          list: testDetails?.resultList,
          type: testDetails?.resultType,
        },
      },
    }));

    // A new test invalidates the component chosen under the old one, and with
    // it the type and the options that were read off that component.
    const rules = [...ruleList];
    const condition = rules[index]?.[field]?.[item_index];
    if (condition) {
      condition.componentId = "";
      condition.value = "0";
      condition.componentPending = true;
      setRuleList(rules);
    }
  };

  /**
   * The components of a condition's test, read from the test the search
   * already returned. Deriving it means an existing rule shows the component
   * it is bound to on load, not only after the test is re-picked.
   */
  const componentsFor = (index, item_index) => {
    const tests =
      (sampleTestList[FIELD.conditions][index] &&
        sampleTestList[FIELD.conditions][index][item_index]) ||
      [];
    const condition = ruleList[index]?.conditions?.[item_index];
    const test = tests.find((t) => String(t.id) === String(condition?.testId));
    return (test?.components || []).map((c) => ({
      id: c.id,
      value: c.value,
      resultType: c.resultType || test?.resultType,
      resultList: c.resultList || [],
      primary: c.primary,
    }));
  };

  /**
   * The options the chosen component offers, falling back to the ones fetched
   * for its test.
   *
   * <p>The test-level list is every component's merged together, so it offers
   * the whole test's vocabulary whichever component a condition names - two
   * coded components with different option sets read identically there. The
   * fallback still matters: a test whose components carry no options of their
   * own reports through the test, which is what a single-component test has
   * always done, and an existing rule renders once before its lists arrive.
   */
  const dictionaryResultsFor = (index, item_index) => {
    const component = selectedComponentFor(index, item_index);
    if (component?.resultList?.length) {
      return component.resultList;
    }
    return testResultList[index]?.[item_index]?.["list"];
  };

  /**
   * The type the condition editor works against: the chosen component's, not
   * the test's. A numeric condition under a coded primary was being offered
   * the dictionary editor and could never match.
   */
  /**
   * The component a condition should show when it names none yet: its test's
   * primary. Legacy rules arrive without one and must not appear unset.
   */
  const defaultComponentFor = (index, item_index) => {
    const list = componentsFor(index, item_index);
    const primary = list.find((c) => c.primary);
    return (primary || list[0])?.id;
  };

  /**
   * Whether the condition is still waiting for the user to name a component.
   *
   * <p>Only a test that reports more than one thing leaves the question open.
   * Where a test has a single component there is nothing to choose between -
   * resolving it is not a guess, it is the only answer - so the editor carries
   * on as it always has rather than demanding a pick that says nothing.
   */
  const awaitingComponentChoice = (index, item_index) => {
    const condition = ruleList[index]?.conditions?.[item_index];
    return (
      Boolean(condition?.componentPending) &&
      componentsFor(index, item_index).length > 1
    );
  };

  /**
   * The component a condition reads, or undefined while the user has yet to
   * choose between the several its test reports.
   */
  const selectedComponentFor = (index, item_index) => {
    if (awaitingComponentChoice(index, item_index)) {
      return undefined;
    }
    const condition = ruleList[index]?.conditions?.[item_index];
    const effectiveId =
      condition?.componentId || defaultComponentFor(index, item_index);
    return componentsFor(index, item_index).find((c) => c.id === effectiveId);
  };

  const conditionResultType = (index, item_index) => {
    if (awaitingComponentChoice(index, item_index)) {
      return undefined;
    }
    const component = selectedComponentFor(index, item_index);
    if (component?.resultType) {
      return component.resultType;
    }
    return testResultList[index]?.[item_index]?.type;
  };

  /**
   * Gives one condition or action the tests of the sample type just picked,
   * merged into the lists as they are when the answer comes, so it neither
   * loses nor overwrites the saved rules' tests whichever answer is first.
   */
  const loadSampleTestList = (field, index, item_index, resulList) => {
    const current = sampleTestListRef.current;
    const updated = {
      ...current,
      [field]: {
        ...current[field],
        [index]: { ...(current[field][index] || {}), [item_index]: resulList },
      },
    };
    sampleTestListRef.current = updated;
    setSampleTestList(updated);
  };

  /**
   * Asks for the tests of the sample type just picked for one condition or
   * action. The answer goes to that row wherever it is when the answer comes
   * (OGC-1821): a row removed above it meanwhile moved it up, and its tests
   * went to its old place, so it offered none and the next row added there
   * started with them.
   */
  const handleSampleSelected = (e, index, item_index, field) => {
    const { value } = e.target;
    const row = ruleList[index]?.[field]?.[item_index];
    const key = row ? rowKey(row) : null;
    getFromOpenElisServer(
      "/rest/test-display-beans?sampleType=" + value,
      (resp) => fetchTests(resp, index, key, value, field),
    );
  };

  /** A new rule goes last, so the search is cleared and its page opened. */
  const handleRuleAdd = () => {
    setRuleList((current) => [...current, ruleObj]);
    ruleSearchRef.current = "";
    setRuleSearch("");
    setSearchMatches(null);
    setRulePage(Math.ceil((ruleList.length + 1) / rulePageSize));
  };

  const testNameOf = (tests, testId) =>
    (tests || []).find((test) => String(test.id) === String(testId))?.value ||
    "";

  /**
   * The places in the whole list, which every handler is keyed on, of the
   * rules a search names by rule name or by a test a condition reads or an
   * action orders; null when nothing is searched. The match is taken when the
   * search is typed and again when the rules' tests arrive, so a rule being
   * edited stays on screen once its new name no longer fits the search.
   */
  const rulesMatching = (search, rules, tests) => {
    const wanted = search.trim().toLowerCase();
    if (!wanted) {
      return null;
    }
    const fits = (text) => text.toLowerCase().includes(wanted);
    return rules.flatMap((rule, index) =>
      fits(rule.ruleName || "") ||
      (rule.conditions || []).some((condition, conditionIndex) =>
        fits(
          testNameOf(
            tests.conditions[index]?.[conditionIndex],
            condition.testId,
          ),
        ),
      ) ||
      (rule.actions || []).some((action, actionIndex) =>
        fits(
          testNameOf(tests.actions[index]?.[actionIndex], action.reflexTestId),
        ),
      )
        ? [index]
        : [],
    );
  };

  const matchingRules = (searchMatches ?? ruleList.map((_rule, index) => index))
    .filter((index) => index < ruleList.length)
    .map((index) => ({ rule: ruleList[index], index }));
  const rulesOnPage = matchingRules.slice(
    (rulePage - 1) * rulePageSize,
    rulePage * rulePageSize,
  );

  /**
   * Takes the stored copy of a rule after a save or a switch (OGC-1821), so
   * the rule can be switched and saved again without reloading the page: a
   * rule made here kept no id, so its switch sent nothing, and every rule kept
   * the version it was loaded with, so its next save was refused as stale.
   */
  const takeStoredCopy = (index, id, done = () => {}) => {
    if (id == null) {
      done();
      return;
    }
    getFromOpenElisServer(
      `/rest/reflexrules?id=${encodeURIComponent(id)}`,
      (stored) => {
        if (componentMounted.current && Array.isArray(stored) && stored[0]) {
          setRuleList((current) =>
            current.map((rule, place) =>
              place === index ? withStoredCopy(rule, stored[0]) : rule,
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
   * Switches one rule. A switch the server refuses turns back only that rule,
   * as the list is when the answer comes; it wrote back the whole list as it
   * was at the click, losing a rule added while the request was out. Saves
   * and switches wait until the switched rule's stored copy is in, so none
   * of them names the version the switch replaced. The switch names the
   * version the page read, so a rule changed elsewhere since is refused with
   * the reason rather than switched: taking the newer version for the page's
   * older conditions would let the next save overwrite that change.
   */
  const toggleRule = (e, index) => {
    const rule = ruleList[index];
    const setActive = (active) =>
      setRuleList((current) =>
        current.map((r, place) => (place === index ? { ...r, active } : r)),
      );
    setActive(e);

    if (rule.id != null) {
      setIsSubmitting(true);
      const endpoint = e
        ? "/rest/activate-reflexrule/" + rule.id
        : "/rest/deactivate-reflexrule/" + rule.id;
      postToOpenElisServerFullResponse(
        endpoint,
        JSON.stringify({ lastupdated: rule.lastupdated }),
        async (response) => {
          if (response?.status === 200) {
            takeStoredCopy(index, rule.id, releaseSubmit);
          } else {
            const body = await bodyOf(response);
            releaseSubmit();
            setActive(!e);
            setNotificationVisible(true);
            addNotification({
              kind: NotificationKinds.error,
              title: intl.formatMessage({ id: "notification.title" }),
              message: resolveApiErrorMessage(intl, body, "save.error.msg"),
            });
          }
        },
      );
    }
  };

  const handleRuleFieldItemAdd = (index, field, fieldObj) => {
    const list = [...ruleList];
    list[index][field].push(fieldObj);
    setRuleList(list);
  };

  /**
   * Takes one condition or action off a rule. The tests and results the page
   * keeps for each row are keyed by the row's place, so the rows after the
   * removed one move up with their own lists (OGC-1821). The row that took the
   * removed row's place read the removed row's tests: a condition on another
   * sample type lost its test, component, relation and value, and its rule
   * could not be saved.
   */
  const handleRuleFieldItemRemove = (index, itemIndex, field) => {
    const list = [...ruleList];
    list[index][field].splice(itemIndex, 1);
    setRuleList(list);
    const current = sampleTestListRef.current;
    const updated = {
      ...current,
      [field]: {
        ...current[field],
        [index]: withoutRow(current[field][index], itemIndex),
      },
    };
    sampleTestListRef.current = updated;
    setSampleTestList(updated);
    if (field === FIELD.conditions) {
      setTestResultList((results) => ({
        ...results,
        [index]: withoutRow(results[index], itemIndex),
      }));
    }
  };

  /**
   * Tells how a save went. A saved rule whose card is off the page when the
   * answer comes still says it was saved, and takes its stored copy before
   * Submit and the switches are offered again, so the next save or switch
   * names the rule as stored. A new rule takes the id the save answered at
   * once, so its switch works even when the stored copy cannot be read. A
   * refusal says what the server gave as the reason (a duplicate or
   * switched-off name, a condition left unfinished, a rule changed since the
   * page loaded it); every refusal read "Duplicate Calculation Name or Error
   * while saving".
   */
  const handleSubmited = async (response, index) => {
    if (response?.status === 200) {
      const saved = await bodyOf(response);
      const id = saved?.id ?? ruleListRef.current[index]?.id;
      if (id != null && componentMounted.current) {
        setRuleList((current) =>
          current.map((rule, place) =>
            place === index && rule.id == null ? { ...rule, id } : rule,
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
      const body = await bodyOf(response);
      setIsSubmitting(false);
      setNotificationVisible(true);
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: resolveApiErrorMessage(intl, body, "save.error.msg"),
      });
    }
  };

  const handleSubmit = (event, index) => {
    event.preventDefault();
    if (isSubmitting) {
      return;
    }
    setIsSubmitting(true);
    // The picker shows the primary component for a condition that names none,
    // but showing it is not choosing it - the rule has to carry the component
    // it is displaying, or it saves against no component at all.
    const rule = {
      ...ruleList[index],
      conditions: (ruleList[index].conditions || []).map(
        (condition, condition_index) => {
          // componentPending only says whether this condition is waiting on a
          // choice; it describes the editor, not the rule.
          const saved = { ...condition };
          delete saved.componentPending;
          return {
            ...saved,
            componentId:
              condition.componentId ||
              selectedComponentFor(index, condition_index)?.id ||
              null,
          };
        },
      ),
    };
    console.debug(JSON.stringify(rule));
    postToOpenElisServerFullResponse(
      "/rest/reflexrule",
      JSON.stringify(rule),
      (response) => handleSubmited(response, index),
    );
  };

  /**
   * Writes a sample type's tests at the place the row holds now. An answer for
   * a row since removed, or for a sample type the row no longer names, is
   * dropped.
   */
  const fetchTests = (testList, index, key, sampleType, field) => {
    if (!componentMounted.current) {
      return;
    }
    const rows = ruleListRef.current[index]?.[field];
    const place = placeOf(rows, key);
    if (place < 0 || String(rows[place].sampleId) !== String(sampleType)) {
      return;
    }
    loadSampleTestList(field, index, place, testList);
  };

  const fetchSamples = (sampleList) => {
    if (componentMounted.current) {
      setSampleList(sampleList);
    }
  };

  const fetchReflexRules = (reflexRuleList) => {
    if (componentMounted.current) {
      if (reflexRuleList && reflexRuleList.length > 0) {
        ruleListRef.current = reflexRuleList;
        setRuleList(reflexRuleList);
        loadDefaultTestResultList(reflexRuleList);
      } else {
        setLoading(false);
      }
    }
  };

  const fetchRuleOptions = (options) => {
    if (componentMounted.current) {
      console.debug(JSON.stringify(options));
      if (options) {
        setGeneralRelationOptions(options.generalRelationOptions);
        setNumericRelationOptions(options.numericRelationOptions);
        setOverallOptions(options.overallOptions);
      }
    }
  };

  const validateTextInPut = (value, type) => {
    if (type === "N") {
      if (value.match(/^-?\d+$/)) {
        //valid integer (positive or negative)
        return false;
      } else if (value.match(/^\d+\.\d+$/)) {
        //valid float
        return false;
      } else {
        console.error("invalid value");
        return true;
      }
    }
  };

  const addTextInPutError = (value, type, fieldName) => {
    if (type === "N") {
      if (value.match(/^-?\d+$/)) {
        //valid integer (positive or negative)
        clearError(fieldName);
      } else if (value.match(/^\d+\.\d+$/)) {
        //valid float
        clearError(fieldName);
      } else {
        console.error("invalid value");
        addError({ name: fieldName, error: "Invaid Numeric Value" });
      }
    }
  };

  const normalRangeSelected = (relation) => {
    if (
      relation === "OUTSIDE_NORMAL_RANGE" ||
      relation === "INSIDE_NORMAL_RANGE"
    ) {
      return true;
    }
    return false;
  };

  return (
    <>
      {notificationVisible === true ? <AlertDialog /> : ""}
      {loading && <Loading></Loading>}
      <div style={{ margin: "1rem 30px", maxWidth: "40rem" }}>
        <Search
          id="reflex-rule-search"
          size="lg"
          labelText={intl.formatMessage({ id: "reflex.search.label" })}
          placeholder={intl.formatMessage({ id: "reflex.search.placeholder" })}
          value={ruleSearch}
          onChange={(e) => {
            ruleSearchRef.current = e.target.value;
            setRuleSearch(e.target.value);
            setSearchMatches(
              rulesMatching(e.target.value, ruleList, sampleTestList),
            );
            setRulePage(1);
          }}
        />
      </div>
      {rulesOnPage.map(({ rule, index }) => (
        <div key={index} className="rules">
          <div className="first-division">
            <Form onSubmit={(e) => handleSubmit(e, index)}>
              <Stack gap={7}>
                <div className="ruleBody">
                  <Grid>
                    <Column lg={16} md={8} sm={4}>
                      <Grid>
                        <Column lg={3} md={2} sm={4}>
                          <div>
                            <TextInput
                              name="ruleName"
                              className="reflexInputText"
                              type="text"
                              id={index + "_rulename"}
                              labelText={
                                <FormattedMessage id="rulebuilder.label.ruleName" />
                              }
                              value={rule.ruleName}
                              onChange={(e) => handleRuleFieldChange(e, index)}
                              required
                            />
                          </div>
                        </Column>

                        <Column lg={4} md={3} sm={4}>
                          <div style={{ whiteSpace: "nowrap" }}>
                            <Toggle
                              toggled={!!rule.active}
                              aria-label={intl.formatMessage({
                                id: "rulebuilder.label.toggleRule",
                              })}
                              id={index + "_toggle"}
                              disabled={isSubmitting}
                              labelText={intl.formatMessage({
                                id: "rulebuilder.label.toggleRule",
                              })}
                              onToggle={(e) => toggleRule(e, index)}
                            />
                          </div>
                        </Column>
                        <div>&nbsp; &nbsp; &nbsp; &nbsp;</div>
                        <Column lg={5} md={2} sm={4}>
                          <div>
                            <Checkbox
                              labelText={intl.formatMessage(
                                { id: "rulebuilder.label.activeState" },
                                {
                                  state: intl.formatMessage({
                                    id: rule.active
                                      ? "true.label"
                                      : "false.label",
                                  }),
                                },
                              )}
                              name="active"
                              id={index + "_active"}
                              checked={!!rule.active}
                              disabled
                              readOnly
                            />
                          </div>
                        </Column>
                      </Grid>
                    </Column>
                  </Grid>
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
                        <div className="section">
                          <Grid>
                            <Column lg={16} sm={3}>
                              <h5>
                                <FormattedMessage id="rulebuilder.label.addRuleConditions" />
                              </h5>
                            </Column>

                            <Column lg={16} sm={3}>
                              {" "}
                              &nbsp; &nbsp; &nbsp; &nbsp; &nbsp; &nbsp;
                              &nbsp;{" "}
                            </Column>
                            <Column lg={16} sm={3}>
                              <Select
                                value={rule.overall}
                                id={index + "_overall"}
                                name="overall"
                                labelText={
                                  <FormattedMessage id="rulebuilder.label.overallOptions" />
                                }
                                className="reflexInputSelect"
                                onChange={(e) =>
                                  handleRuleFieldChange(e, index)
                                }
                                required
                              >
                                <SelectItem text="" value="" />
                                {overallOptions.map(
                                  (overall, overall_index) => (
                                    <SelectItem
                                      text={overall.label}
                                      value={overall.value}
                                      key={overall_index}
                                    />
                                  ),
                                )}
                              </Select>
                            </Column>
                            <Column lg={16}>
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
                          {rule.conditions.map((condition, condition_index) => {
                            return (
                              <Grid key={rowKey(condition)}>
                                <Column lg={2} md={2} sm={4}>
                                  <Select
                                    data-cy="addSample"
                                    id={
                                      index +
                                      "_" +
                                      condition_index +
                                      "_conditionSample"
                                    }
                                    name="sampleId"
                                    labelText={
                                      <FormattedMessage id="rulebuilder.label.selectSample" />
                                    }
                                    value={condition.sampleId}
                                    onChange={(e) => {
                                      handleRuleFieldItemChange(
                                        e,
                                        index,
                                        condition_index,
                                        FIELD.conditions,
                                      );
                                      handleSampleSelected(
                                        e,
                                        index,
                                        condition_index,
                                        FIELD.conditions,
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

                                <Column lg={4} md={1} sm={4}>
                                  <AutoComplete
                                    key={`sample-${condition.sampleId}`}
                                    id={
                                      index +
                                      "_" +
                                      condition_index +
                                      "_conditionTestId"
                                    }
                                    value={condition.testId}
                                    onSelect={(id) => {
                                      handleAutoCompleteRuleFieldItemChange(
                                        id,
                                        "testId",
                                        index,
                                        condition_index,
                                        FIELD.conditions,
                                      );
                                      handleTestSelected(
                                        id,
                                        index,
                                        condition_index,
                                        FIELD.conditions,
                                      );
                                    }}
                                    name="testName"
                                    label={
                                      <FormattedMessage id="rulebuilder.label.searchTest" />
                                    }
                                    suggestions={
                                      sampleTestList[FIELD.conditions][index]
                                        ? sampleTestList[FIELD.conditions][
                                            index
                                          ][condition_index]
                                        : []
                                    }
                                    required
                                  />
                                </Column>

                                <Column lg={3} md={1} sm={4}>
                                  <Select
                                    id={
                                      index +
                                      "_" +
                                      condition_index +
                                      "_component"
                                    }
                                    name="componentId"
                                    labelText={
                                      <FormattedMessage id="rulebuilder.label.selectComponent" />
                                    }
                                    value={
                                      selectedComponentFor(
                                        index,
                                        condition_index,
                                      )?.id || ""
                                    }
                                    onChange={(e) =>
                                      handleRuleFieldItemChange(
                                        e,
                                        index,
                                        condition_index,
                                        FIELD.conditions,
                                      )
                                    }
                                    required
                                  >
                                    {!selectedComponentFor(
                                      index,
                                      condition_index,
                                    ) && <SelectItem text="" value="" />}
                                    {componentsFor(index, condition_index).map(
                                      (component, c_index) => (
                                        <SelectItem
                                          text={component.value}
                                          value={component.id}
                                          key={c_index}
                                        />
                                      ),
                                    )}
                                  </Select>
                                </Column>
                                <Column lg={2} md={1} sm={4}>
                                  <Select
                                    value={condition.relation}
                                    id={
                                      index +
                                      "_" +
                                      condition_index +
                                      "_relation"
                                    }
                                    name="relation"
                                    labelText={
                                      <FormattedMessage id="rulebuilder.label.relation" />
                                    }
                                    onChange={(e) =>
                                      handleRuleFieldItemChange(
                                        e,
                                        index,
                                        condition_index,
                                        FIELD.conditions,
                                      )
                                    }
                                    required
                                  >
                                    <SelectItem text="" value="" />
                                    {conditionResultType(
                                      index,
                                      condition_index,
                                    ) && (
                                      <>
                                        {conditionResultType(
                                          index,
                                          condition_index,
                                        ) === "N" ? (
                                          <>
                                            {numericRelationOptions.map(
                                              (relation, relation_index) => (
                                                <SelectItem
                                                  text={relation.label}
                                                  value={relation.value}
                                                  key={relation_index}
                                                />
                                              ),
                                            )}
                                          </>
                                        ) : (
                                          <>
                                            {generalRelationOptions.map(
                                              (relation, relation_index) => (
                                                <SelectItem
                                                  text={relation.label}
                                                  value={relation.value}
                                                  key={relation_index}
                                                />
                                              ),
                                            )}
                                          </>
                                        )}
                                      </>
                                    )}
                                  </Select>
                                </Column>
                                <Column lg={3} md={1} sm={4}>
                                  {conditionResultType(
                                    index,
                                    condition_index,
                                  ) ? (
                                    <>
                                      {conditionResultType(
                                        index,
                                        condition_index,
                                      ) === "D" ? (
                                        <Select
                                          value={condition.value}
                                          id={
                                            index +
                                            "_" +
                                            condition_index +
                                            "_value"
                                          }
                                          name="value"
                                          labelText={
                                            <FormattedMessage id="rulebuilder.label.dictValue" />
                                          }
                                          onChange={(e) =>
                                            handleRuleFieldItemChange(
                                              e,
                                              index,
                                              condition_index,
                                              FIELD.conditions,
                                            )
                                          }
                                          disabled={normalRangeSelected(
                                            condition.relation,
                                          )}
                                          required
                                        >
                                          <SelectItem text="" value="" />
                                          <>
                                            {dictionaryResultsFor(
                                              index,
                                              condition_index,
                                            ) && (
                                              <>
                                                {dictionaryResultsFor(
                                                  index,
                                                  condition_index,
                                                ).map(
                                                  (
                                                    result,
                                                    condition_value_index,
                                                  ) => (
                                                    <SelectItem
                                                      text={result.value}
                                                      value={result.id}
                                                      key={
                                                        condition_value_index
                                                      }
                                                    />
                                                  ),
                                                )}
                                              </>
                                            )}
                                          </>
                                        </Select>
                                      ) : (
                                        <>
                                          <TextInput
                                            name="value"
                                            type={
                                              conditionResultType(
                                                index,
                                                condition_index,
                                              ) === "N"
                                                ? "number"
                                                : "text"
                                            }
                                            id={
                                              index +
                                              "_" +
                                              condition_index +
                                              "_value"
                                            }
                                            labelText={
                                              conditionResultType(
                                                index,
                                                condition_index,
                                              ) === "N" ? (
                                                <FormattedMessage id="rulebuilder.label.numericValue" />
                                              ) : (
                                                <FormattedMessage id="rulebuilder.label.textValue" />
                                              )
                                            }
                                            value={condition.value}
                                            onChange={(e) => {
                                              handleRuleFieldItemChange(
                                                e,
                                                index,
                                                condition_index,
                                                FIELD.conditions,
                                              );
                                              addTextInPutError(
                                                condition.value,
                                                conditionResultType(
                                                  index,
                                                  condition_index,
                                                ),
                                                "condition-value_" +
                                                  index +
                                                  "_" +
                                                  condition_index,
                                              );
                                            }}
                                            invalid={validateTextInPut(
                                              condition.value,
                                              conditionResultType(
                                                index,
                                                condition_index,
                                              ),
                                            )}
                                            invalidText={
                                              <FormattedMessage id="rulebuilder.error.invalidNumeric" />
                                            }
                                            disabled={normalRangeSelected(
                                              condition.relation,
                                            )}
                                            required
                                          />
                                        </>
                                      )}
                                    </>
                                  ) : (
                                    <>
                                      <TextInput
                                        name="value"
                                        type="text"
                                        id={
                                          index +
                                          "_" +
                                          condition_index +
                                          "_value"
                                        }
                                        labelText={
                                          <FormattedMessage id="rulebuilder.label.numericValue" />
                                        }
                                        value={condition.value}
                                        onChange={(e) =>
                                          handleRuleFieldItemChange(
                                            e,
                                            index,
                                            condition_index,
                                            FIELD.conditions,
                                          )
                                        }
                                        required
                                      />
                                    </>
                                  )}
                                </Column>
                                {condition.relation === "BETWEEN" && (
                                  <Column lg={2} md={1} sm={4}>
                                    {conditionResultType(
                                      index,
                                      condition_index,
                                    ) && (
                                      <>
                                        {conditionResultType(
                                          index,
                                          condition_index,
                                        ) === "N" &&
                                          condition.relation === "BETWEEN" && (
                                            <TextInput
                                              name="value2"
                                              type="text"
                                              id={
                                                index +
                                                "_" +
                                                condition_index +
                                                "_value"
                                              }
                                              labelText={
                                                <FormattedMessage id="rulebuilder.label.numericValue2" />
                                              }
                                              value={condition.value2}
                                              onChange={(e) => {
                                                handleRuleFieldItemChange(
                                                  e,
                                                  index,
                                                  condition_index,
                                                  FIELD.conditions,
                                                );
                                                addTextInPutError(
                                                  condition.value2,
                                                  conditionResultType(
                                                    index,
                                                    condition_index,
                                                  ),
                                                  "condition-value2_" +
                                                    index +
                                                    "_" +
                                                    condition_index,
                                                );
                                              }}
                                              invalid={validateTextInPut(
                                                condition.value2,
                                                conditionResultType(
                                                  index,
                                                  condition_index,
                                                ),
                                              )}
                                              invalidText={
                                                <FormattedMessage id="rulebuilder.error.invalidNumeric" />
                                              }
                                              required
                                            />
                                          )}
                                      </>
                                    )}
                                  </Column>
                                )}
                                <Column
                                  lg={2}
                                  md={1}
                                  sm={4}
                                  className="ruleRowActions"
                                >
                                  {rule.conditions.length !== 1 && (
                                    <IconButton
                                      label={
                                        <FormattedMessage id="rulebuilder.label.removeCondition" />
                                      }
                                      className="ruleFieldButton"
                                      onClick={() =>
                                        handleRuleFieldItemRemove(
                                          index,
                                          condition_index,
                                          FIELD.conditions,
                                        )
                                      }
                                      kind="danger"
                                      size="sm"
                                    >
                                      {" "}
                                      <Subtract size={18} />
                                    </IconButton>
                                  )}
                                  {rule.conditions.length - 1 ===
                                    condition_index && (
                                    <IconButton
                                      label={
                                        <FormattedMessage id="rulebuilder.label.addCondition" />
                                      }
                                      className="ruleFieldButton"
                                      onClick={() =>
                                        handleRuleFieldItemAdd(
                                          index,
                                          FIELD.conditions,
                                          conditionsObj,
                                        )
                                      }
                                      kind="tertiary"
                                      size="sm"
                                    >
                                      {" "}
                                      <Add size={18} />
                                    </IconButton>
                                  )}
                                </Column>
                                <Column lg={16}>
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
                            );
                          })}
                        </div>
                        <div className="section">
                          <div className="inlineDiv">
                            <div>
                              <h5>
                                <FormattedMessage id="rulebuilder.label.perfomActions" />
                              </h5>
                            </div>
                          </div>
                          {rule.actions.map((action, action_index) => (
                            <Grid key={rowKey(action)}>
                              <Column lg={3} sm={4}>
                                <Select
                                  data-cy="selectSample"
                                  id={
                                    index + "_" + action_index + "_reflexSample"
                                  }
                                  name="sampleId"
                                  labelText={
                                    <FormattedMessage id="rulebuilder.label.selectSample" />
                                  }
                                  value={action.sampleId}
                                  onChange={(e) => {
                                    handleRuleFieldItemChange(
                                      e,
                                      index,
                                      action_index,
                                      FIELD.actions,
                                    );
                                    handleSampleSelected(
                                      e,
                                      index,
                                      action_index,
                                      FIELD.actions,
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
                              <Column lg={3} sm={4}>
                                <AutoComplete
                                  key={`sample-${action.sampleId}`}
                                  id={
                                    index + "_" + action_index + "_reflexTestId"
                                  }
                                  onSelect={(id) => {
                                    handleAutoCompleteRuleFieldItemChange(
                                      id,
                                      "reflexTestId",
                                      index,
                                      action_index,
                                      FIELD.actions,
                                    );
                                  }}
                                  label={
                                    <FormattedMessage id="rulebuilder.label.searchTest" />
                                  }
                                  name="reflexTestName"
                                  value={action.reflexTestId}
                                  suggestions={
                                    sampleTestList[FIELD.actions][index]
                                      ? sampleTestList[FIELD.actions][index][
                                          action_index
                                        ]
                                      : []
                                  }
                                  required
                                />
                              </Column>
                              <Column lg={4} sm={4}>
                                <TextArea
                                  style={{
                                    width: "100%",
                                    height: "1px",
                                  }}
                                  name="internalNote"
                                  type="text"
                                  id={index + "_" + action_index + "_inote"}
                                  labelText={
                                    <FormattedMessage id="rulebuilder.label.addInternalNote" />
                                  }
                                  value={action.internalNote}
                                  onChange={(e) =>
                                    handleRuleFieldItemChange(
                                      e,
                                      index,
                                      action_index,
                                      FIELD.actions,
                                    )
                                  }
                                />
                              </Column>
                              <Column lg={4} sm={4}>
                                <TextArea
                                  name="externalNote"
                                  style={{
                                    width: "100%",
                                    height: "1px",
                                  }}
                                  type="text"
                                  id={index + "_" + action_index + "_xnote"}
                                  labelText={
                                    <FormattedMessage id="rulebuilder.label.addExternalNote" />
                                  }
                                  value={action.externalNote}
                                  onChange={(e) =>
                                    handleRuleFieldItemChange(
                                      e,
                                      index,
                                      action_index,
                                      FIELD.actions,
                                    )
                                  }
                                />
                              </Column>
                              {/* <div>&nbsp; &nbsp;</div>
                            <div>
                              <RadioButtonGroup
                                valueSelected={action.addNotification}
                                legendText={
                                  <FormattedMessage id="rulebuilder.label.addPopup" />
                                }
                                name={
                                  index +
                                  "_" +
                                  action_index +
                                  "_add_notofocation"
                                }
                                id={index + "_" + action_index + "_popup"}
                                onChange={(value) =>
                                  handleAddNotificationChange(
                                    value,
                                    index,
                                    action_index,
                                    FIELD.actions,
                                  )
                                }
                              >
                                <RadioButton
                                  id={index + "_" + action_index + "_no"}
                                  labelText="Yes"
                                  value="Y"
                                />
                                <RadioButton
                                  id={index + "_" + action_index + "_yes"}
                                  labelText="No"
                                  value="N"
                                />
                              </RadioButtonGroup>
                            </div> */}
                              <Column lg={1} sm={4}>
                                {rule.actions.length !== 1 && (
                                  <IconButton
                                    label={
                                      <FormattedMessage id="rulebuilder.label.removeAction" />
                                    }
                                    className="ruleFieldButton"
                                    kind="danger"
                                    onClick={() =>
                                      handleRuleFieldItemRemove(
                                        index,
                                        action_index,
                                        FIELD.actions,
                                      )
                                    }
                                    size="sm"
                                  >
                                    {" "}
                                    <Subtract size={18} />
                                  </IconButton>
                                )}
                              </Column>
                              <Column lg={1}>
                                {rule.actions.length - 1 === action_index && (
                                  <IconButton
                                    label={
                                      <FormattedMessage id="rulebuilder.label.addAction" />
                                    }
                                    className="ruleFieldButton"
                                    onClick={() =>
                                      handleRuleFieldItemAdd(
                                        index,
                                        FIELD.actions,
                                        actionObj,
                                      )
                                    }
                                    kind="tertiary"
                                    size="sm"
                                  >
                                    {" "}
                                    <Add size={18} />
                                  </IconButton>
                                )}
                              </Column>
                              <Column lg={16}>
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
                          ))}
                        </div>
                        <Button
                          id={"submit_" + index}
                          disabled={isSubmitting}
                          type="submit"
                          kind="tertiary"
                          size="sm"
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
            id="reflex.search.noMatch"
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
        data-cy="rule"
        onClick={handleRuleAdd}
        size="lg"
        kind="tertiary"
        renderIcon={Add}
        style={{ marginLeft: "30px", marginTop: "1rem" }}
      >
        <FormattedMessage id="rulebuilder.label.addRule" />
      </Button>
    </>
  );
}

export default ReflexRule;
