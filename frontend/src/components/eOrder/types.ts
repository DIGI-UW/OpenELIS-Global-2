import type { ServerPaging } from "../utils/serverPaging";

/** One entry of `eOrders` in the `/rest/ElectronicOrders` response. */
export interface ElectronicOrderResponse {
  electronicOrderId: string;
  externalOrderId?: string;
  requestDateDisplay?: string;
  patientLastName?: string;
  patientFirstName?: string;
  patientNationalId?: string;
  requestingFacility?: string;
  priority?: string;
  status?: string;
  testName?: string;
  referringLabNumber?: string;
  passportNumber?: string;
  subjectNumber?: string;
  labNumber?: string;
}

/** An electronic order as listed: the table needs an `id` on each row. */
export interface ElectronicOrder extends ElectronicOrderResponse {
  id: string;
  /** The lab number typed or generated on this screen. */
  labNo?: string;
}

export interface ElectronicOrdersResponse {
  eOrders?: ElectronicOrderResponse[];
  paging?: ServerPaging;
}

export type PageLoader = (pageNumber: number) => void;
