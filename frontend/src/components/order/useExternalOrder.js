import { useCallback, useContext, useEffect, useRef, useState } from "react";
import { useHistory, useLocation } from "react-router-dom";
import { ConfigurationContext } from "../layout/Layout";
import { sampleObject, useOrderContext } from "./OrderContext";
import {
  externalOrderEntryPath,
  externalOrderParams,
  fileUnderSampleType,
  hasRequester,
  parseExternalOrder,
  requesterOrderItems,
} from "./externalOrder";
import {
  fetchExternalOrder,
  fetchPatientByGuid,
  fetchSampleTypeTests,
} from "./api/externalOrderApi";

export const EXTERNAL_ORDER_STATUS = {
  NONE: "none",
  LOADING: "loading",
  DISABLED: "disabled",
  FAILED: "failed",
  LOADED: "loaded",
};

const newSample = (index) => ({ ...sampleObject, index });

/**
 * Opens an electronic order (an order a referring system sent, listed under
 * Incoming Orders) as a new order in this lane, as the retired Add Order
 * screen did: the patient, the requester and site, the sample types with
 * their tests and panels, and the order's number, so that saving it realises
 * the electronic order. An order for another lane is opened in that lane.
 *
 * Nothing is saved here: the user checks the form and saves it. The form
 * waits (`holdsForm`) until the order is in, so a lab number is not generated
 * and the remembered site and requester are not put on it first.
 *
 * When the lab does not accept external orders, or the order cannot be read,
 * the form opens empty and the step says why.
 *
 * Once the order is saved the address names it (`?order=`), so reloading the
 * page opens the saved order instead of a second order from the same
 * electronic order.
 *
 * The order provider keeps a filled-in electronic order for the order's
 * session, so coming back to Enter Order from another step shows it again,
 * with the tests still waiting for a sample type.
 */
export const useExternalOrder = ({ workflowType, isNewOrder }) => {
  const location = useLocation();
  const history = useHistory();
  const { configurationProperties = {} } =
    useContext(ConfigurationContext) || {};
  const {
    setOrderData,
    setSamples,
    orderId,
    labNumber,
    orderData,
    orderSession,
    externalOrder: kept,
    keepExternalOrder,
  } = useOrderContext();
  const [resumed] = useState(() =>
    !isNewOrder &&
    Boolean(kept) &&
    kept.orderSession === orderSession &&
    kept.externalOrderId === orderData?.sampleOrderItems?.externalOrderNumber
      ? kept
      : null,
  );
  const [{ externalOrderId, labNo }] = useState(() =>
    resumed
      ? { externalOrderId: resumed.externalOrderId, labNo: resumed.labNo }
      : externalOrderParams(location.search),
  );
  const requested = Boolean(externalOrderId) && isNewOrder;
  const accepting = configurationProperties.ACCEPT_EXTERNAL_ORDERS;
  const dateLocale = configurationProperties.DEFAULT_DATE_LOCALE;
  const settingKnown = accepting !== undefined && dateLocale !== undefined;
  const refused =
    requested && settingKnown && String(accepting).toLowerCase() !== "true";
  const [state, setState] = useState(() =>
    resumed
      ? resumed.state
      : {
          status: requested
            ? EXTERNAL_ORDER_STATUS.LOADING
            : EXTERNAL_ORDER_STATUS.NONE,
          message: "",
          alert: "",
          patientNotFound: false,
          awaitingSpecimen: [],
        },
  );
  const started = useRef(false);
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    if (!requested || !settingKnown || refused || started.current) {
      return;
    }
    started.current = true;
    const fail = (message = "") => {
      if (mounted.current) {
        setState((prev) => ({
          ...prev,
          status: EXTERNAL_ORDER_STATUS.FAILED,
          message,
        }));
      }
    };
    const load = async () => {
      let order;
      try {
        order = parseExternalOrder(
          await fetchExternalOrder(externalOrderId),
          dateLocale,
        );
      } catch (error) {
        console.error(error);
        fail();
        return;
      }
      if (!mounted.current) {
        return;
      }
      if (!order.valid) {
        fail(order.message);
        return;
      }
      if (order.lane !== workflowType) {
        history.replace(
          externalOrderEntryPath(externalOrderId, labNo, order.lane),
        );
        return;
      }
      const patient =
        workflowType === "clinical" && order.patientGuid
          ? await fetchPatientByGuid(order.patientGuid).catch(() => null)
          : null;
      if (!mounted.current) {
        return;
      }
      setOrderData((prev) => ({
        ...prev,
        ...(patient
          ? {
              patientUpdateStatus: "UPDATE",
              patientProperties: { ...patient, patientUpdateStatus: "UPDATE" },
            }
          : {}),
        sampleOrderItems: {
          ...prev.sampleOrderItems,
          externalOrderNumber: externalOrderId,
          ...(labNo ? { labNo } : {}),
          ...(hasRequester(order.requester)
            ? requesterOrderItems(order.requester)
            : {}),
          ...(order.site.id
            ? {
                referringSiteId: order.site.id,
                referringSiteName: order.site.name,
                referringSiteDepartmentId: "",
              }
            : {}),
          ...(order.clinicalFindings.length > 0
            ? { clinicalFindings: order.clinicalFindings }
            : {}),
        },
      }));
      setSamples(
        order.samples.length > 0
          ? order.samples.map((sample, index) => ({
              ...newSample(index),
              ...sample,
            }))
          : [newSample(0)],
      );
      setState({
        status: EXTERNAL_ORDER_STATUS.LOADED,
        message: "",
        alert: order.alert,
        patientNotFound:
          workflowType === "clinical" && Boolean(order.patientGuid) && !patient,
        awaitingSpecimen: order.awaitingSpecimen,
      });
    };
    load();
  }, [requested, settingKnown, refused]);

  const loaded = state.status === EXTERNAL_ORDER_STATUS.LOADED;

  useEffect(() => {
    if (loaded) {
      keepExternalOrder({ orderSession, externalOrderId, labNo, state });
    }
  }, [state]);

  useEffect(() => {
    if (
      loaded &&
      orderId &&
      labNumber &&
      new URLSearchParams(location.search).get("order") !== labNumber
    ) {
      history.replace(
        `${location.pathname}?order=${encodeURIComponent(labNumber)}`,
      );
    }
  }, [loaded, orderId, labNumber]);

  const chooseSampleType = useCallback(async (item, sampleTypeId) => {
    const choice = item.choices.find(
      (option) => String(option.sampleTypeId) === String(sampleTypeId),
    );
    if (!choice) {
      return;
    }
    let panelContents = { testIds: "", tests: [] };
    if (item.kind === "panel") {
      const offered = await fetchSampleTypeTests(choice.sampleTypeId);
      const panel = offered.panels.find(
        (candidate) => String(candidate.id) === String(item.id),
      );
      const testIds = panel?.testIds
        ? panel.testIds.split(",").map((id) => id.trim())
        : [];
      panelContents = {
        testIds: panel?.testIds || "",
        tests: offered.tests
          .filter((test) => testIds.includes(String(test.id)))
          .map((test) => ({ id: String(test.id), name: test.name })),
      };
    }
    if (!mounted.current) {
      return;
    }
    setSamples((current) =>
      fileUnderSampleType(current, item, choice, newSample, panelContents),
    );
    setState((prev) => ({
      ...prev,
      awaitingSpecimen: prev.awaitingSpecimen.filter(
        (awaiting) => awaiting !== item,
      ),
    }));
  }, []);

  return {
    ...state,
    status: refused ? EXTERNAL_ORDER_STATUS.DISABLED : state.status,
    externalOrderId,
    labNo: loaded ? labNo : "",
    holdsForm: !refused && state.status === EXTERNAL_ORDER_STATUS.LOADING,
    loaded,
    chooseSampleType,
  };
};

export default useExternalOrder;
