import React, { useLayoutEffect, useState } from "react";
import { useHistory, useLocation } from "react-router-dom";
import { useOrderContext } from "./OrderContext";
import {
  OrderEntryContext,
  requestsNewOrder,
  startsNewOrder,
} from "./useNewOrderReset";

/**
 * Hosts the Enter Order step of a workflow and decides, for each arrival,
 * whether it opens a new order or continues the one the form holds.
 *
 * A new order is reset before the step mounts, and the step mounts only once
 * the form holds the new order. Mounted any earlier, its sections took the
 * previous order's site, requester and provider from their first render and
 * kept them as selections the new order did not hold, so the form showed them
 * while the save left them out.
 *
 * A link that asks for a new order while the step is showing (the side
 * navigation's Enter Order on the Enter Order page) opens the step again the
 * same way. Otherwise the step stayed on the order it held, saved or not.
 *
 * @param {object} props
 * @param {string} props.workflowPrefix the workflow's path, e.g. /order/clinical
 * @param {React.ReactNode} props.children the workflow's Enter Order step
 */
const OrderEntryStep = ({ workflowPrefix, children }) => {
  const location = useLocation();
  const history = useHistory();
  const { orderSession, resetOrder } = useOrderContext();
  const [entry, setEntry] = useState(() => ({
    location,
    isNewOrder: startsNewOrder(location, workflowPrefix, orderSession),
    replaces: orderSession,
  }));

  if (entry.location !== location) {
    setEntry(
      requestsNewOrder(location, history.action, workflowPrefix, orderSession)
        ? { location, isNewOrder: true, replaces: orderSession }
        : { ...entry, location },
    );
  }

  const awaitingNewOrder = entry.isNewOrder && orderSession === entry.replaces;

  useLayoutEffect(() => {
    if (awaitingNewOrder) {
      resetOrder();
    }
  }, [awaitingNewOrder, entry.replaces, resetOrder]);

  if (awaitingNewOrder) {
    return null;
  }
  return (
    <OrderEntryContext.Provider value={entry.isNewOrder}>
      {children}
    </OrderEntryContext.Provider>
  );
};

export default OrderEntryStep;
