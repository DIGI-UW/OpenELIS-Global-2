import {
  createContext,
  useContext,
  useEffect,
  useLayoutEffect,
  useState,
} from "react";
import { useHistory, useLocation } from "react-router-dom";
import { useOrderContext } from "./OrderContext";

/**
 * Set by OrderEntryStep around the step it hosts: true when the step opened as
 * a new order, which OrderEntryStep has already reset, false when it continues
 * an order. Undefined outside OrderEntryStep.
 */
export const OrderEntryContext = createContext(undefined);

/**
 * True when the URL addresses an existing order belonging to this workflow.
 *
 * Every navigation that opens an order carries the lab number as a query
 * parameter — the stepper and the dashboard's continue/accept/fix actions use
 * `?order=`, the barcode scanner uses `?labNumber=`. Only "New Order" and the
 * side navigation arrive without one, so the parameter is what distinguishes
 * "continue this order" from "start a new one".
 */
export const addressesExistingOrder = (location, workflowPrefix) => {
  const params = new URLSearchParams(location.search || "");
  const orderParam = params.get("order") || params.get("labNumber");
  return Boolean(orderParam) && location.pathname.startsWith(workflowPrefix);
};

/**
 * True when the navigation returns to the order this form holds and has not
 * saved yet: a step change made with {@link orderStepLocation}, or the browser
 * going back to a page Enter Order marked. An order is saved only at the end
 * of Enter Order, so such a navigation has no lab number to carry.
 */
export const continuesOrder = (location, orderSession) =>
  Boolean(orderSession) && location.state?.orderSession === orderSession;

/**
 * True when Enter Order opened at this address starts a new order: the address
 * names no order of this workflow and does not carry the one the form holds.
 */
export const startsNewOrder = (location, workflowPrefix, orderSession) =>
  !addressesExistingOrder(location, workflowPrefix) &&
  !continuesOrder(location, orderSession);

/**
 * True when a navigation asks this workflow for a new order: a link that
 * neither addresses an order nor continues the one the form holds, which is
 * what the side navigation and New Order make.
 *
 * A link to the page already shown replaces it instead of adding a history
 * entry (react-router does that for a duplicate navigation), so a replacement
 * carrying no order of this form counts too. The form's own replacements
 * always carry its order, and the browser moving through its history never
 * counts.
 */
export const requestsNewOrder = (
  location,
  action,
  workflowPrefix,
  orderSession,
) => {
  if (!startsNewOrder(location, workflowPrefix, orderSession)) {
    return false;
  }
  if (action === "PUSH") {
    return true;
  }
  return action === "REPLACE" && !location.state?.orderSession;
};

/**
 * Where a move between the steps of one order goes: the step, the saved order
 * by its lab number, and the order this form holds, so that Enter Order keeps
 * an order that is not saved yet instead of starting a new one.
 */
export const orderStepLocation = (path, labNumber, orderSession) => ({
  pathname: path,
  search: labNumber ? `?order=${encodeURIComponent(labNumber)}` : "",
  state: { orderSession },
});

/**
 * Clears the order context on mount unless the URL addresses an order in this
 * workflow or the navigation continues the order the form holds, and reports
 * whether this mount is a new order.
 *
 * The reset is decided by where the user navigated, never by context state.
 * Keying it on `isEditMode` left the previous order's lab number and patient on
 * the form whenever a user pressed Edit and then re-entered the step from the
 * side navigation, because edit mode outlives the step that set it.
 *
 * The reset runs as a layout effect, ahead of every section's mount effects:
 * the step mounts after its sections, so a plain effect cleared what they put
 * on the new order, such as the remembered site and requester (OGC-1239).
 *
 * The page is then marked with the order it holds, so the browser's Back
 * button from a later step returns to the same order rather than a new one.
 * A saved order the form holds at an address that names no order (Forward to
 * a new order's page after Back loaded a saved one) gets its lab number in the
 * address, so the address always names the saved order shown.
 *
 * Inside OrderEntryStep the decision and the reset are already made, before
 * the step mounts, so this hook only reports them (see OrderEntryContext).
 */
export const useNewOrderReset = (workflowPrefix) => {
  const location = useLocation();
  const history = useHistory();
  const { resetOrder, orderSession, orderId, labNumber } = useOrderContext();
  const hosted = useContext(OrderEntryContext);
  // Frozen at mount: later edits to the URL (the context strips a foreign
  // ?order= after loading it) must not turn a continued order into a new one.
  const [isNewOrder] = useState(() =>
    hosted !== undefined
      ? hosted
      : startsNewOrder(location, workflowPrefix, orderSession),
  );

  useLayoutEffect(() => {
    if (isNewOrder && hosted === undefined) {
      resetOrder();
    }
  }, []);

  useEffect(() => {
    const unnamedSavedOrder =
      Boolean(orderId && labNumber) &&
      !addressesExistingOrder(location, workflowPrefix);
    if (
      !orderSession ||
      (continuesOrder(location, orderSession) && !unnamedSavedOrder)
    ) {
      return;
    }
    history.replace({
      pathname: location.pathname,
      search: unnamedSavedOrder
        ? `?order=${encodeURIComponent(labNumber)}`
        : location.search,
      hash: location.hash,
      state: { ...(location.state || {}), orderSession },
    });
  }, [orderSession, orderId, labNumber, location, history]);

  return isNewOrder;
};

export default useNewOrderReset;
