import config from "../../../config.json";
import { getFromOpenElisServer } from "../../utils/Utils";

/**
 * Reads an electronic order through the LabOrderSearchProvider, as JSON.
 *
 * The query servlet answers only a request that carries the session's CSRF
 * token, GET included, so this does not go through getFromOpenElisServer.
 * Rejects when the server does not answer with JSON.
 */
export const fetchExternalOrder = async (externalOrderId) => {
  const response = await fetch(
    `${config.serverBaseUrl}/ajaxQueryXML?asJSON=true&provider=LabOrderSearchProvider&orderNumber=${encodeURIComponent(externalOrderId)}`,
    {
      credentials: "include",
      method: "GET",
      headers: {
        "X-CSRF-Token": localStorage.getItem("CSRF"),
        "Accept-Language":
          localStorage.getItem("locale") || navigator.language || "en",
      },
    },
  );
  if (!response.ok) {
    throw new Error(`HTTP ${response.status}`);
  }
  const contentType = response.headers.get("content-type") || "";
  if (!contentType.includes("application/json")) {
    throw new Error("Expected a JSON response");
  }
  return response.json();
};

const getJson = (endPoint) =>
  new Promise((resolve) => getFromOpenElisServer(endPoint, resolve));

/**
 * The patient an electronic order names, by the patient's guid, as the order
 * form holds a patient chosen from the search. Resolves null when no patient
 * of this lab has that guid.
 */
export const fetchPatientByGuid = async (guid) => {
  const found = await getJson(
    `/rest/patient-search-results?guid=${encodeURIComponent(guid)}`,
  );
  const results = Array.isArray(found?.patientSearchResults)
    ? found.patientSearchResults
    : [];
  const match =
    results.find((patient) => patient.dataSourceName === "OpenElis") ||
    results[0];
  if (!match?.patientID) {
    return null;
  }
  const details = await getJson(
    `/rest/patient-details?patientID=${encodeURIComponent(match.patientID)}`,
  );
  return details?.patientPK ? details : null;
};

/** The tests and panels the lab offers on a sample type. */
export const fetchSampleTypeTests = async (sampleTypeId) => {
  const response = await getJson(
    `/rest/sample-type-tests?sampleType=${encodeURIComponent(sampleTypeId)}`,
  );
  return {
    tests: Array.isArray(response?.tests) ? response.tests : [],
    panels: Array.isArray(response?.panels) ? response.panels : [],
  };
};
