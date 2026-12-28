import { labNow } from "../utils/labClock";
import React, {
  createContext,
  useState,
  useCallback,
  useContext,
  useEffect,
  useRef,
} from "react";
import { newClientKey, withClientKeys } from "./saveKeys";
import { useLocation } from "react-router-dom";
import { FormattedMessage } from "react-intl";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  putToOpenElisServer,
} from "../utils/Utils";
import { NotificationKinds } from "../common/CustomNotification";
import {
  toRequestedSampleTypes,
  getRequestsBySample,
  mergeCollectedAndPendingSamples,
} from "./api/sampleTypeRequestApi";
import { createSampleOrderFormValues } from "../formModel/innitialValues/OrderEntryFormValues";
import { ConfigurationContext, NotificationContext } from "../layout/Layout";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { getEnforcement } from "./api/sampleAcceptanceApi";
import { uploadOrderAttachments } from "./api/orderAttachmentsApi";
import {
  buildLoadedOrderData,
  buildSubmissionSampleOrderItems,
  withSavedProvider,
  withSavedSite,
} from "./orderDataUtils";
import {
  asksPatientMessages,
  choicesForSave,
  testsOfSamples,
} from "./patientMessageChoices";
import {
  currentLocalTime,
  formatIsoDateForBackend,
  normalizeDateForState,
  stampSampleTimes,
  todayLocalIso,
} from "./dateUtils";
import { restoreRemovedTests } from "./cancelReasons";
import { xmlAttribute } from "../utils/xmlAttribute";
import { sentParentIndex } from "./qcSampleLinks";

/**
 * OrderContext - Shared state for the decoupled sample collection workflow.
 *
 * This context provides order state that persists across the 4 independent steps:
 * - Enter Order (/order/enter)
 * - Collect Sample (/order/collect)
 * - Label & Store (/order/label)
 * - QA Review (/order/qa)
 *
 * Features:
 * - Auto-save every 30 seconds on dirty forms
 * - Save status indicator (Saved, Saving..., Unsaved changes)
 * - Read-only mode for barcode-loaded orders with Edit toggle
 * - Browser navigation warning for unsaved changes
 */

export const SaveStatus = {
  SAVED: "saved",
  SAVING: "saving",
  UNSAVED: "unsaved",
  ERROR: "error",
};

export const OrderContext = createContext({
  // Order identification
  orderId: null,
  labNumber: null,

  // Where the order stands in order entry, as the server records it
  progress: {
    status: null,
    complete: false,
  },
  acceptanceMode: "OPTIONAL",
  sampleCheckEnabled: true,

  // Order data (form values)
  orderData: null,

  // Samples associated with the order
  samples: [],

  // Read-only mode (when order is loaded via barcode scan)
  isReadOnly: false,

  // Edit mode (user clicked Edit to modify read-only order)
  isEditMode: false,

  // Current step index (0-3)
  currentStep: 0,

  // Loading and submission states
  isLoading: false,
  awaitingAddressedOrder: "",
  addressedOrderMissing: "",
  isSubmitting: false,

  // Save status for auto-save indicator
  saveStatus: SaveStatus.SAVED,

  // Dirty flag for unsaved changes
  isDirty: false,

  // Error state
  error: null,

  // The order Enter Order started in this form, kept while the user moves
  // between its steps; null until Enter Order starts one
  orderSession: null,

  // The electronic order this order was filled in from, kept for the order's
  // session so Enter Order shows it again after another step
  externalOrder: null,

  // Step progress tracking
  stepProgress: {
    enter: false,
    collect: false,
    label: false,
    qa: false,
  },

  // Test-to-sample assignments (Step 2: Collect)
  testSampleAssignments: {},
  rangeNotApplied: { labNumber: null, tests: [] },

  // Actions
  loadOrder: () => {},
  saveOrder: () => {},
  cancelReasonAsked: false,
  answerCancelReason: () => {},
  setCurrentStep: () => {},
  setOrderData: () => {},
  seedOrderData: () => {},
  seedSamples: () => {},
  setSamples: () => {},
  resetOrder: () => {},
  keepExternalOrder: () => {},
  enableEditMode: () => {},
  markStepComplete: () => {},
  // Test assignment actions (Step 2)
  assignTestToSample: () => {},
  removeTestFromSample: () => {},
  updateSampleCollectionDetails: () => {},
});

/** Order progress before the server has reported any. */
export const EMPTY_PROGRESS = {
  status: null,
  complete: false,
  enteredAt: null,
  preparedAt: null,
  readyAt: null,
  releaseNote: null,
  cancelledAt: null,
  cancelReason: null,
};

export const sampleObject = {
  index: 0,
  sampleItemId: "",
  sampleTypeRequestId: "",
  cultureSetNumber: "",
  container: "",
  bodySite: "",
  sampleRejected: false,
  rejectionReason: "",
  sampleTypeId: "",
  sampleTypeName: "",
  sampleXML: null,
  panels: [],
  tests: [],
  referralItems: [],
  quantity: "",
  quantityUnit: "",
  collectionConditions: "",
  collectionMethod: "",
  sampleTemperature: "",
  specimenOrigin: "",
  collectionDate: "",
  collectionTime: "",
  collectorId: "",
  labPerformedSampling: false,
  receivedDate: "",
  receivedTime: "",
  receivedBy: "",
  receivedById: "",
  arrivalCondition: "",
  arrivalTemperature: "",
  hasNCE: false,
  nceId: "",
  qcMetadata: null,
};

/**
 * Get current time formatted as HH:MM
 */
const getCurrentTime = () => {
  const now = labNow();
  const hours = String(now.getHours()).padStart(2, "0");
  const minutes = String(now.getMinutes()).padStart(2, "0");
  return `${hours}:${minutes}`;
};

/**
 * Flatten sampleXML manifest fields to top-level so manifest inputs are pre-populated.
 * Used after both loadOrder and saveOrder to normalise the samples array.
 */
const flattenSampleManifestFields = (
  samplesList,
  envFields = {},
  dateLocale = "en-US",
) =>
  samplesList.map((s) => {
    const xml = s.sampleXML || {};
    return {
      ...s,
      collectionDate: normalizeDateForState(
        s.collectionDate || xml.collectionDate || "",
        dateLocale,
      ),
      receivedDate: normalizeDateForState(
        s.receivedDate || xml.receivedDate || "",
        dateLocale,
      ),
      collectionTime: s.collectionTime || xml.collectionTime || "",
      collectionMethod: s.collectionMethod || xml.collectionMethod || "",
      sampleTemperature: s.sampleTemperature || xml.sampleTemperature || "",
      specimenOrigin: s.specimenOrigin || xml.specimenOrigin || "",
      container: s.container || xml.container || "",
      cultureSetNumber: s.cultureSetNumber ?? xml.cultureSetNumber ?? "",
      bodySite: s.bodySite || xml.bodySite || "",
      locationDetails: s.locationDetails || xml.locationDetails || "",
      collectionLocationId:
        s.collectionLocationId || xml.collectionLocationId || "",
      gpsLatitude: s.gpsLatitude || xml.gpsLatitude || "",
      gpsLongitude: s.gpsLongitude || xml.gpsLongitude || "",
      labPerformedSampling:
        s.labPerformedSampling === true || s.labPerformedSampling === "true",
      vectorFields: {
        vecLifecycleStage: envFields.vecLifecycleStage || "",
        vecTrapTypeId: envFields.vecTrapTypeId || "",
        vecTrapCount: envFields.vecTrapCount || "",
        vecTrapNights: envFields.vecTrapNights || "",
        collectionVolume: s.quantity || "",
      },
    };
  });

/**
 * Initialize order data with minimal defaults.
 * Date fields will be populated from API response.
 * @param {string} workflowType - Pre-seeded workflow type ("clinical" | "environmental" | "vector")
 */
export const getInitialOrderData = (workflowType = "clinical") => {
  const defaults = createSampleOrderFormValues();
  return {
    ...defaults,
    currentDate: "",
    sampleOrderItems: {
      ...defaults.sampleOrderItems,
      requestDate: "",
      receivedDateForDisplay: "",
      receivedTime: "",
      paymentOptionSelection: "",
      environmentalFields: {
        ...defaults.sampleOrderItems?.environmentalFields,
        workflowType,
      },
    },
  };
};

export const OrderProvider = ({ children, workflowType = "clinical" }) => {
  const { configurationProperties = {} } =
    useContext(ConfigurationContext) || {};
  const dateLocale = configurationProperties.DEFAULT_DATE_LOCALE || "en-US";
  const location = useLocation();
  const { userSessionDetails } = useContext(UserSessionDetailsContext) || {};
  const { addNotification, setNotificationVisible } =
    useContext(NotificationContext) || {};
  const signedIn = userSessionDetails
    ? userSessionDetails.authenticated === true
    : true;

  const [orderId, setOrderId] = useState(null);
  const [labNumber, setLabNumber] = useState(null);
  const [stagedAttachments, setStagedAttachments] = useState([]);
  const [attachmentsVersion, setAttachmentsVersion] = useState(0);

  // Attachments are keyed by lab number, so files chosen on a new order wait
  // here, outside the step, until a save gives the order an id.
  useEffect(() => {
    if (!orderId || !labNumber || stagedAttachments.length === 0) {
      return;
    }
    setStagedAttachments([]);
    uploadOrderAttachments(labNumber, stagedAttachments, (status) => {
      setAttachmentsVersion((version) => version + 1);
      if (status >= 200 && status < 300) {
        return;
      }
      addNotification?.({
        kind: NotificationKinds.warning,
        title: <FormattedMessage id="notification.title" />,
        message: <FormattedMessage id="order.attachment.staged.uploadFailed" />,
      });
      setNotificationVisible?.(true);
    });
  }, [orderId, labNumber, stagedAttachments]);
  const [orderData, setOrderDataState] = useState(() =>
    getInitialOrderData(workflowType),
  );
  const [samples, setSamplesState] = useState([sampleObject]);
  const [isReadOnly, setIsReadOnly] = useState(false);
  const [isEditMode, setIsEditMode] = useState(false);
  const [currentStep, setCurrentStep] = useState(0);
  const [isLoading, setIsLoading] = useState(false);
  const [attemptedUrlOrder, setAttemptedUrlOrder] = useState("");
  const [loadingUrlOrder, setLoadingUrlOrder] = useState("");
  const [failedUrlOrder, setFailedUrlOrder] = useState("");
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [saveStatus, setSaveStatus] = useState(SaveStatus.SAVED);
  const [isDirty, setIsDirty] = useState(false);
  const [error, setError] = useState(null);
  const [errorValues, setErrorValues] = useState(undefined);
  const [fieldErrors, setFieldErrors] = useState({});
  const [rangeNotApplied, setRangeNotApplied] = useState({
    labNumber: null,
    tests: [],
  });
  const [stepProgress, setStepProgress] = useState({
    enter: false,
    collect: false,
    label: false,
    qa: false,
  });

  // Storage assignment skipped flag (Label step)
  // Persisted to backend via /rest/order/storage-skipped endpoint
  const [storageSkipped, setStorageSkippedState] = useState(false);

  // Label quantities chosen in the Labels section (OGC-1422, FR-E5). They
  // travel with the step's save as labelPersistRequest and replace the order's
  // saved label requests; printing then reads the saved rows (FR-I6).
  const [labelPersistRequest, setLabelPersistRequest] = useState(null);

  // Where the order stands in order entry (OGC-1266 FR-F5), as the server
  // records it: the status, the time each step was completed, and whether
  // order entry is finished for this laboratory's Sample check setting.
  const [progress, setProgress] = useState(EMPTY_PROGRESS);

  // The laboratory's sample acceptance setting per domain. Off hides the
  // Sample check step (FR-F1), so every step needs to know it.
  const [acceptanceModes, setAcceptanceModes] = useState({});
  useEffect(() => {
    if (!signedIn) {
      return undefined;
    }
    let active = true;
    getEnforcement().then((modes) => {
      if (active) {
        setAcceptanceModes(modes || {});
      }
    });
    return () => {
      active = false;
    };
  }, [signedIn]);
  const acceptanceMode = (
    acceptanceModes?.[workflowType] || "OPTIONAL"
  ).toUpperCase();
  const sampleCheckEnabled = acceptanceMode !== "OFF";

  const adoptProgress = useCallback((response) => {
    if (!response?.progressStatus) {
      return;
    }
    setProgress({
      ...EMPTY_PROGRESS,
      ...(response.progress || {}),
      status: response.progressStatus,
      complete: Boolean(response.complete),
    });
  }, []);

  // Wrapper for setStorageSkipped - persists to backend
  const setStorageSkipped = useCallback(
    (value, labNumberOverride) => {
      setStorageSkippedState(value);

      const targetLabNumber = labNumberOverride || labNumber;
      if (targetLabNumber) {
        const endpoint = `/rest/order/storage-skipped?labNumber=${encodeURIComponent(targetLabNumber)}&storageSkipped=${value}`;
        putToOpenElisServer(endpoint, null, Function.prototype);
      }
    },
    [labNumber],
  );

  /**
   * Records the storage decision on the order so it is saved with the step's
   * next Save, as one transaction with the samples (FR-A5), instead of by a
   * call of its own the moment the box is ticked.
   */
  const stageStorageSkipped = useCallback((value) => {
    setStorageSkippedState(value);
    setOrderDataState((prev) => ({
      ...prev,
      sampleOrderItems: { ...prev.sampleOrderItems, storageSkipped: value },
    }));
    setIsDirty(true);
    setSaveStatus(SaveStatus.UNSAVED);
  }, []);

  // Test-to-sample assignments for Step 2
  // Structure: { [testId]: { testId, testName, isPanel, assignedToSamples: [sampleIndex, ...] } }
  const [testSampleAssignments, setTestSampleAssignments] = useState({});

  const lastSavedDataRef = useRef(null);
  const orderKeyRef = useRef(newClientKey());
  const [orderSession, setOrderSession] = useState(null);
  const [externalOrder, keepExternalOrder] = useState(null);
  const inFlightSaveRef = useRef(null);
  const cancelReasonRef = useRef(null);
  const cancelReasonAnswerRef = useRef(null);
  const [cancelReasonAsked, setCancelReasonAsked] = useState(false);
  const saveOrderRef = useRef(null);
  const saveOrderEntryRef = useRef(null);

  // Mirror of orderData read by loadOrder (which is memoised with []
  // deps) so it can preserve the reference-data lists ( sampleTypes,
  // referralOrganizations, etc.) already populated by the mount fetch.
  const orderDataRef = useRef(orderData);
  useEffect(() => {
    orderDataRef.current = orderData;
  }, [orderData]);

  /**
   * Wrapper for setOrderData that marks form as dirty
   */
  const setOrderData = useCallback((newData) => {
    setOrderDataState(newData);
    setIsDirty(true);
    setSaveStatus(SaveStatus.UNSAVED);
  }, []);

  /**
   * Applies a default the step sets on its own when it opens (the workflow
   * type, a pre-set from the link that opened it). The user has changed
   * nothing, so the order is not dirty: no "Unsaved changes", and no prompt
   * when they leave an untouched form.
   */
  const seedOrderData = useCallback((newData) => {
    setOrderDataState(newData);
  }, []);

  /**
   * Wrapper for setSamples that marks form as dirty
   */
  const setSamples = useCallback((newSamples) => {
    setSamplesState(newSamples);
    setIsDirty(true);
    setSaveStatus(SaveStatus.UNSAVED);
  }, []);

  /**
   * Fills the samples from what the server holds when a step opens (the
   * requested sample types merged with the collected ones). Nothing changed
   * by the user, so the order is not dirty.
   */
  const seedSamples = useCallback((newSamples) => {
    setSamplesState(newSamples);
  }, []);

  /**
   * Fill in values derived from what the order already holds (the sampling
   * site record looked up by its saved id, a default date on a blank sample)
   * without marking the form dirty, so opening a saved order does not report
   * unsaved changes or prompt before leaving the page.
   */
  const hydrateOrderData = useCallback((newData) => {
    setOrderDataState(newData);
  }, []);

  const hydrateSamples = useCallback((newSamples) => {
    setSamplesState(newSamples);
  }, []);

  /**
   * Load an existing order by lab number (accession number).
   * Used when user scans a barcode or enters a lab number.
   * Loads in read-only mode by default (user must click Edit to modify).
   */
  const loadOrder = useCallback(
    async (searchLabNumber, readOnly = true) => {
      setIsLoading(true);
      setError(null);
      setStagedAttachments([]);

      return new Promise((resolve, reject) => {
        getFromOpenElisServer(
          `/rest/order/search?labNumber=${encodeURIComponent(searchLabNumber)}`,
          (response) => {
            if (response && response.labNumber) {
              setLabNumber(response.labNumber);
              setOrderId(response.id);
              setFailedUrlOrder("");
              setIsLoading(false);

              const loadedOrderData = buildLoadedOrderData(
                response,
                orderDataRef.current,
              );

              setOrderDataState(loadedOrderData);

              const loadedEnvFields =
                loadedOrderData?.sampleOrderItems?.environmentalFields || {};
              const injectVectorFields = (samplesList) =>
                flattenSampleManifestFields(
                  samplesList,
                  loadedEnvFields,
                  dateLocale,
                );

              setIsReadOnly(
                readOnly || response.progressStatus === "CANCELLED",
              );
              setIsEditMode(false);
              setIsDirty(false);
              setSaveStatus(SaveStatus.SAVED);

              setStepProgress(
                response.stepProgress || {
                  enter: false,
                  collect: false,
                  label: false,
                  qa: false,
                },
              );

              // Load storageSkipped from backend response
              const savedStorageSkipped = response.storageSkipped === true;
              setStorageSkippedState(savedStorageSkipped);
              adoptProgress(response);

              setError(null);
              lastSavedDataRef.current = JSON.stringify({
                orderData: loadedOrderData,
                samples: response.samples,
              });

              if (response.id) {
                // Load sample type requests and resolve only after samples are set,
                // so callers that await loadOrder() see the full samples state.
                getRequestsBySample(response.id)
                  .then((requests) => {
                    setSamplesState(
                      injectVectorFields(
                        mergeCollectedAndPendingSamples(
                          response.samples,
                          requests,
                          [sampleObject],
                        ),
                      ),
                    );
                    resolve(response);
                  })
                  .catch(() => {
                    setSamplesState(
                      injectVectorFields(response.samples || [sampleObject]),
                    );
                    resolve(response);
                  });
              } else {
                setSamplesState(
                  injectVectorFields(response.samples || [sampleObject]),
                );
                resolve(response);
              }
            } else {
              setIsLoading(false);
              const errorMsg = "Order not found";
              setError(errorMsg);
              reject(new Error(errorMsg));
            }
          },
        );
      });
    },
    [dateLocale, adoptProgress],
  );

  /**
   * Convert samples array to XML format expected by backend
   * @param samplesArray - Array of sample objects
   * @param envFields - Optional environmentalFields from orderData (for GPS fallback)
   */
  const buildSampleXML = useCallback(
    (samplesArray, envFields = {}) => {
      if (!samplesArray || samplesArray.length === 0) {
        return "";
      }

      // Check if any sample has a sample type (required for saving)
      const hasSampleType = samplesArray.some((s) => s.sampleTypeId);
      if (!hasSampleType) {
        return "";
      }

      const orderRequiredBy = normalizeDateForState(
        orderData?.sampleOrderItems?.requiredBy || "",
        dateLocale,
      );
      let sampleXmlString = '<?xml version="1.0" encoding="utf-8"?>';
      sampleXmlString += `<samples requiredBy='${orderRequiredBy}'>`;

      let sampleIndex = 0;
      samplesArray.forEach((sampleItem) => {
        // Include sample if it has a sample type (tests are optional for collection step)
        if (sampleItem.sampleTypeId) {
          sampleIndex++;
          const tests =
            sampleItem.tests && sampleItem.tests.length > 0
              ? sampleItem.tests.map((t) => t.id).join(",")
              : "";
          const panels =
            sampleItem.panels && sampleItem.panels.length > 0
              ? sampleItem.panels.map((p) => p.id).join(",")
              : "";

          const sampleXMLData = sampleItem.sampleXML || {};
          const collectionDate = formatIsoDateForBackend(
            sampleItem.collectionDate || sampleXMLData.collectionDate || "",
            dateLocale,
          );
          const collectionTime =
            sampleItem.collectionTime || sampleXMLData.collectionTime || "";
          const collector =
            sampleItem.collectorId ?? sampleXMLData.collector ?? "";
          const collectionConditions =
            sampleItem.collectionConditions ||
            sampleXMLData.collectionConditions ||
            "";
          const collectionMethod =
            sampleItem.collectionMethod || sampleXMLData.collectionMethod || "";
          const sampleTemperature =
            sampleItem.sampleTemperature ||
            sampleXMLData.sampleTemperature ||
            "";
          const specimenOrigin =
            sampleItem.specimenOrigin || sampleXMLData.specimenOrigin || "";
          const quantity = sampleItem.quantity || sampleXMLData.quantity || "";
          const uom = sampleItem.quantityUnit || sampleXMLData.uom || "";
          const rejected = sampleItem.sampleRejected ? "true" : "false";
          const rejectReasonId = sampleItem.rejectionReason || "";

          const receivedDate = formatIsoDateForBackend(
            sampleItem.receivedDate || sampleXMLData.receivedDate || "",
            dateLocale,
          );
          const receivedTime =
            sampleItem.receivedTime || sampleXMLData.receivedTime || "";

          // Storage location data - check both top-level sample properties (from OrderLabel)
          // and nested sampleXML.storageLocation (legacy format)
          const storageLocation = sampleXMLData.storageLocation || {};
          const storageLocationId =
            sampleItem.storageLocationId || storageLocation.id || "";
          const storageLocationType =
            sampleItem.storageLocationType || storageLocation.type || "";
          const storagePositionCoordinate =
            sampleItem.storagePositionCoordinate ||
            storageLocation.positionCoordinate ||
            "";
          const storageNotes = xmlAttribute(
            sampleItem.storageNotes || storageLocation.notes || "",
          );

          // GPS data - per-sample fields take precedence; fall back to envFields for legacy
          const gpsLatitude =
            sampleItem.gpsLatitude ||
            sampleXMLData.gpsLatitude ||
            envFields.gpsLatitude ||
            "";
          const gpsLongitude =
            sampleItem.gpsLongitude ||
            sampleXMLData.gpsLongitude ||
            envFields.gpsLongitude ||
            "";
          const gpsAccuracy = sampleXMLData.gpsAccuracy || "";
          const gpsCaptureMethod = sampleXMLData.gpsCaptureMethod || "";

          // Environmental manifest fields
          const container =
            sampleItem.container || sampleXMLData.container || "";
          const locationDetails =
            sampleItem.locationDetails || sampleXMLData.locationDetails || "";
          const labPerformedSampling = sampleItem.labPerformedSampling
            ? "true"
            : "false";

          // Include sampleItemId for updates - this identifies which existing sample_item to update
          const sampleItemId = sampleItem.sampleItemId || "";

          // QC metadata (OGC-554)
          const qcType = sampleItem.qcMetadata?.qcType || "";
          // The server finds the parent among the samples sent, which skip
          // the ones without a sample type.
          const sentParent = sentParentIndex(
            samplesArray,
            sampleItem.qcMetadata?.parentSampleIndex,
          );
          const qcParentSampleIndex =
            sentParent != null ? String(sentParent) : "";
          const qcExpectedValue = sampleItem.qcMetadata?.expectedValue || "";

          // Vector collection site: stamp the order-level site onto the sample item so
          // the surveillance dashboard groups it by site from intake, not only after
          // deconvolution. Same VectorSamplingSite id space as collectionLocationId.
          const collectionLocationId =
            sampleItem.collectionLocationId ||
            envFields.samplingSiteId ||
            envFields.vecCollectionSiteId ||
            "";

          const containerTypeAttribute =
            sampleItem.containerTypeId === undefined
              ? ""
              : ` containerTypeId='${xmlAttribute(sampleItem.containerTypeId ?? "")}'`;
          sampleXmlString += `<sample sampleID='${sampleIndex}' typeId='${sampleItem.sampleTypeId}' sampleItemId='${sampleItemId}' sampleTypeRequestId='${xmlAttribute(sampleItem.sampleTypeRequestId || "")}' cultureSetNumber='${xmlAttribute(sampleItem.cultureSetNumber ?? "")}' bodySite='${xmlAttribute(sampleItem.bodySite || "")}' clientKey='${sampleItem.clientKey || ""}' date='${collectionDate}' time='${collectionTime}' collector='${xmlAttribute(collector)}' collectionConditions='${xmlAttribute(collectionConditions)}' collectionMethod='${xmlAttribute(collectionMethod)}' sampleTemperature='${xmlAttribute(sampleTemperature)}' specimenOrigin='${xmlAttribute(specimenOrigin)}' quantity='${xmlAttribute(quantity)}' uom='${xmlAttribute(uom)}' receivedDate='${receivedDate}' receivedTime='${receivedTime}' tests='${tests}' testSectionMap='' testSampleTypeMap='' panels='${panels}' rejected='${rejected}' rejectReasonId='${xmlAttribute(rejectReasonId)}' initialConditionIds='' storageLocationId='${storageLocationId}' storageLocationType='${storageLocationType}' storagePositionCoordinate='${storagePositionCoordinate}' storageNotes='${storageNotes}' gpsLatitude='${gpsLatitude}' gpsLongitude='${gpsLongitude}' gpsAccuracy='${gpsAccuracy}' gpsCaptureMethod='${xmlAttribute(gpsCaptureMethod)}' container='${xmlAttribute(container)}'${containerTypeAttribute} locationDetails='${xmlAttribute(locationDetails)}' labPerformedSampling='${labPerformedSampling}' receivedById='${xmlAttribute(sampleItem.receivedById || "")}' arrivalCondition='${xmlAttribute(sampleItem.arrivalCondition || "")}' arrivalTemperature='${xmlAttribute(sampleItem.arrivalTemperature ?? "")}' collectionLocationId='${collectionLocationId}' qcType='${qcType}' qcParentSampleIndex='${qcParentSampleIndex}' qcExpectedValue='${xmlAttribute(qcExpectedValue)}'/>`;
        }
      });

      sampleXmlString += "</samples>";
      return sampleXmlString;
    },
    [dateLocale, orderData?.sampleOrderItems?.requiredBy],
  );

  /**
   * Build referral items from samples for the SamplePatientEntry payload.
   *
   * The backend (ReferralSetServiceImpl) creates one Referral row per
   * ReferralItem and matches the analysis by exact testId equality. Each
   * sample-level referral in the UI is therefore expanded to one outbound
   * ReferralItem per test on that sample, sharing the same subcontract
   * metadata.
   *
   * Two shapes are accepted on `sample.referralItems[]`:
   *   - Sample-level (new, used by Step 3 Refer Out for env/vector):
   *     { referredInstituteId, referrer, referredSendDate, referralReasonId,
   *       agreementReference, handoffDatetime, expectedReturnDate,
   *       cocContactName, cocContactPhone, cocContactEmail, subcontractNotes }
   *   - Legacy (preserved for compatibility):
   *     { institute, sentDate, reasonForReferral, referrer }
   */
  const buildReferralItems = useCallback((samplesArray) => {
    const referralItems = [];

    samplesArray.forEach((sampleItem) => {
      if (!sampleItem.referralItems || sampleItem.referralItems.length === 0) {
        return;
      }
      const sampleTests = sampleItem.tests || [];
      sampleItem.referralItems.forEach((r) => {
        const referredInstituteId = r.referredInstituteId || r.institute || "";
        const referredSendDate = r.referredSendDate || r.sentDate || "";
        const referralReasonId =
          r.referralReasonId || r.reasonForReferral || "";
        const referrer = r.referrer || "";
        if (!referredInstituteId || sampleTests.length === 0) {
          return;
        }
        sampleTests.forEach((test) => {
          referralItems.push({
            referralId: r.referralId || "",
            referrer,
            referredInstituteId,
            referredTestId: test.id,
            referredSendDate,
            referralReasonId,
            // S-14 / OGC-624 subcontract metadata — same values for every
            // per-test referral on a given sample.
            agreementReference: r.agreementReference || "",
            handoffDatetime: r.handoffDatetime || "",
            expectedReturnDate: r.expectedReturnDate || "",
            cocContactName: r.cocContactName || "",
            cocContactPhone: r.cocContactPhone || "",
            cocContactEmail: r.cocContactEmail || "",
            subcontractNotes: r.subcontractNotes || "",
          });
        });
      });
    });

    return referralItems;
  }, []);

  /**
   * Reads a blocked save so the screen can show what to correct: the server's
   * message plus one entry per rejected field. A refusal that names a message
   * key (markup in a field, a label quantity out of bounds) is reported by its
   * key and arguments, so the screen shows it in the user's language rather
   * than the server's English (OGC-1239).
   */
  const readSaveFailure = async (response) => {
    let body;
    try {
      body = (await response.json()) || {};
    } catch {
      body = {};
    }
    const byField = {};
    (body.fieldErrors || []).forEach((fieldError) => {
      if (fieldError?.field && fieldError.defaultMessage) {
        byField[fieldError.field] = fieldError.defaultMessage;
      }
    });
    const globalMessages = (body.globalErrors || [])
      .map((globalError) =>
        typeof globalError === "string"
          ? globalError
          : globalError?.defaultMessage || "",
      )
      .filter(Boolean);
    const messageKey =
      typeof body.messageKey === "string" && body.messageKey
        ? body.messageKey
        : null;
    return {
      message:
        messageKey || body.error || globalMessages[0] || "Failed to save order",
      messageArgs:
        messageKey && body.messageArgs && typeof body.messageArgs === "object"
          ? body.messageArgs
          : undefined,
      fieldErrors: byField,
    };
  };

  /**
   * Save the current order state.
   * Can be called at any step to persist progress.
   *
   * @param {boolean} silent - If true, no loading indicator is shown
   * @param {boolean} orderEntryOnly - If true, samples are not required (decoupled workflow)
   * @param {boolean} skipReload - If true, skip the post-save /rest/order/search reload.
   *   Use when the caller has already applied an optimistic local update for an
   *   *edit* (i.e. all server-assigned IDs are already known) and would lose the
   *   user's typed values to a backend reload that races an async write — see
   *   the Refer Out edit flow in OrderReferOutSection.handleSaveReferral.
   */
  /**
   * The sample rows to save, each unsaved one carrying a client key; any key
   * just added is written back to state so a retry sends the same key.
   */
  const keepClientKeys = (samplesToSave) => {
    const keyed = withClientKeys(samplesToSave);
    if (keyed.changed) {
      setSamplesState((current) =>
        current.map((sample, index) => {
          const key = keyed.samples[index]?.clientKey;
          return key &&
            sample &&
            !sample.clientKey &&
            !sample.sampleItemId &&
            sample.sampleTypeId === keyed.samples[index].sampleTypeId
            ? { ...sample, clientKey: key }
            : sample;
        }),
      );
    }
    return keyed.samples;
  };

  /** An update carries the order id; a new order carries its order key. */
  const withOrderIdentity = (sampleOrderItems) =>
    orderId
      ? { ...sampleOrderItems, sampleId: orderId }
      : { ...sampleOrderItems, orderKey: orderKeyRef.current };

  /**
   * The id of the patient the save stored, from the server's echo of the form.
   * A save that added the patient answers with the id it was given.
   */
  const readSavedPatientPK = async (response) => {
    try {
      const body = await response.clone().json();
      return body?.patientProperties?.patientPK || "";
    } catch {
      return "";
    }
  };

  /**
   * Once the server holds the patient, every later save of this order refers
   * to it by id. Before this, a second Save of an order entered with a new
   * patient still said "add", and the server added the patient again.
   */
  const adoptSavedPatient = useCallback((patientPK) => {
    if (!patientPK) {
      return;
    }
    setOrderDataState((prev) => {
      const current = prev.patientProperties || {};
      if (
        current.patientPK === patientPK &&
        current.patientUpdateStatus === "NO_ACTION"
      ) {
        return prev;
      }
      return {
        ...prev,
        patientUpdateStatus: "NO_ACTION",
        patientProperties: {
          ...current,
          patientPK,
          patientUpdateStatus: "NO_ACTION",
        },
      };
    });
  }, []);

  const recordRangeNotApplied = useCallback(async (response, labNo) => {
    let tests;
    try {
      const body = await response.clone().json();
      tests = Array.isArray(body?.rangeNotAppliedTests)
        ? body.rangeNotAppliedTests
        : [];
    } catch {
      tests = [];
    }
    setRangeNotApplied({ labNumber: labNo || null, tests });
  }, []);

  const askCancelReason = () =>
    new Promise((resolve) => {
      cancelReasonAnswerRef.current = resolve;
      setCancelReasonAsked(true);
    });

  const answerCancelReason = useCallback((reason) => {
    const answer = cancelReasonAnswerRef.current;
    cancelReasonAnswerRef.current = null;
    setCancelReasonAsked(false);
    if (answer) {
      answer(reason || null);
    }
  }, []);

  /**
   * A save refused only because a removed test with results needs a reason:
   * ask for it and send the same save again with it. True when the retry took
   * over the save; otherwise the failure reads as a sentence, not a field name.
   */
  const retryWithCancelReason = async (failure, retry, resolve, reject) => {
    if (!failure.fieldErrors?.cancelReason || cancelReasonRef.current) {
      return false;
    }
    const reason = await askCancelReason();
    if (!reason) {
      let savedSamples = [];
      try {
        savedSamples = JSON.parse(lastSavedDataRef.current || "{}").samples;
      } catch {
        savedSamples = [];
      }
      setSamplesState((current) => restoreRemovedTests(current, savedSamples));
      failure.fieldErrors = {};
      failure.message = "order.removeTest.kept";
      return false;
    }
    cancelReasonRef.current = reason;
    inFlightSaveRef.current = null;
    retry()
      .then(resolve, reject)
      .finally(() => {
        cancelReasonRef.current = null;
      });
    return true;
  };

  const saveOrder = useCallback(
    async (
      silent = false,
      orderEntryOnly = false,
      samplesOverride = null,
      skipReload = false,
      progressStep = null,
    ) => {
      if (isReadOnly && !isEditMode) {
        return Promise.reject(new Error("Cannot save in read-only mode"));
      }
      if (inFlightSaveRef.current) {
        return inFlightSaveRef.current;
      }

      if (!silent) {
        setIsSubmitting(true);
      }
      setSaveStatus(SaveStatus.SAVING);
      setError(null);

      // Build sample XML and referral items
      // Pass environmentalFields for GPS fallback in environmental workflow
      const envFields = orderData?.sampleOrderItems?.environmentalFields || {};
      const effectiveSamples = keepClientKeys(samplesOverride || samples);
      // Only the decoupled entry step may legitimately persist no specimens;
      // every other save that carries a sample type must produce sample_items.
      const expectsSampleItems =
        !orderEntryOnly && effectiveSamples.some((s) => s.sampleTypeId);
      const sampleXML = buildSampleXML(effectiveSamples, envFields);
      const referralItems = buildReferralItems(effectiveSamples);
      const useReferral = referralItems.length > 0;

      // Prepare order data for submission in the format expected by SamplePatientEntry
      const submitData = {
        ...orderData,
        sampleXML: sampleXML,
        referralItems: referralItems,
        useReferral: useReferral,
        // Flag for decoupled workflow: samples not required when orderEntryOnly=true
        orderEntryOnly: orderEntryOnly,
        cancelReason: cancelReasonRef.current || orderData.cancelReason,
        // Clean up display lists that shouldn't be sent. The step the client
        // has completed travels with the save (FR-F5), as does the storage
        // decision staged on the order.
        sampleOrderItems: buildSubmissionSampleOrderItems({
          ...orderData.sampleOrderItems,
          progressStep: progressStep || "",
        }),
        initialSampleConditionList: [],
        testSectionList: [],
        patientMessageChoices: undefined,
        ...(labelPersistRequest ? { labelPersistRequest } : {}),
      };

      const save = new Promise((resolve, reject) => {
        // Always use SamplePatientEntry endpoint - the backend handles both insert and update
        // based on whether sampleOrderItems.sampleId is present
        const endpoint = "/rest/SamplePatientEntry";

        // Include sampleId in the payload for updates
        submitData.sampleOrderItems = withOrderIdentity(
          submitData.sampleOrderItems,
        );

        postToOpenElisServerFullResponse(
          endpoint,
          JSON.stringify(submitData),
          async (response) => {
            if (response && response.ok) {
              await recordRangeNotApplied(
                response,
                orderData?.sampleOrderItems?.labNo,
              );
              adoptSavedPatient(await readSavedPatientPK(response));
              setIsDirty(false);
              setSaveStatus(SaveStatus.SAVED);
              setError(null);
              setFieldErrors({});
              lastSavedDataRef.current = JSON.stringify({
                orderData,
                samples,
              });

              // Reload order to get created sampleItemIds and orderId for subsequent saves
              const labNo = orderData?.sampleOrderItems?.labNo;
              if (labNo && !skipReload) {
                getFromOpenElisServer(
                  `/rest/order/search?labNumber=${encodeURIComponent(labNo)}`,
                  (response) => {
                    if (response) {
                      // CRITICAL: Update orderId from the response - needed for Step 2 to work correctly
                      // The orderId is used to set sampleOrderItems.sampleId which tells the backend
                      // this is an UPDATE (not insert), so it loads the existing sample and skips
                      // accession number validation
                      if (response.id) {
                        setOrderId(response.id);
                      }
                      if (response.labNumber) {
                        setLabNumber(response.labNumber);
                      }
                      adoptProgress(response);
                      // Only replace samples state when the server returns actual
                      // sample_items (which carry all field values back). The
                      // sample_type_request DTO only carries typeOfSampleId/
                      // quantity/tests — per-sample fields like collectionDate,
                      // container, gpsLatitude, and labPerformedSampling are not
                      // stored there, so we keep the current samples state.
                      if (response.id) {
                        getRequestsBySample(response.id)
                          .then((requests) => {
                            const merged = mergeCollectedAndPendingSamples(
                              response.samples,
                              requests,
                              null,
                            );
                            if (merged) {
                              setSamplesState(
                                flattenSampleManifestFields(
                                  merged,
                                  envFields,
                                  dateLocale,
                                ),
                              );
                            }
                          })
                          .catch(() => {
                            if (
                              response.samples &&
                              response.samples.length > 0
                            ) {
                              setSamplesState(
                                flattenSampleManifestFields(
                                  response.samples,
                                  envFields,
                                  dateLocale,
                                ),
                              );
                            }
                          });
                      }
                      // No else: keep current samples state as-is when only
                      // sample_type_requests exist.
                      // CRITICAL: Update patientUpdateStatus to NO_ACTION after first save
                      // This prevents "stale state" errors when saving again (patient already exists)
                      setOrderDataState((prev) => ({
                        ...prev,
                        sampleOrderItems: withSavedSite(
                          withSavedProvider(
                            prev.sampleOrderItems,
                            response.sampleOrderItems,
                          ),
                          response.sampleOrderItems,
                        ),
                        patientProperties: {
                          ...prev.patientProperties,
                          patientUpdateStatus: "NO_ACTION",
                          // Also update patientPK if available
                          patientPK:
                            prev.patientProperties?.patientPK ||
                            response.patientProperties?.patientPK,
                        },
                      }));
                    }
                    // A 200 is not proof the specimens were written. When this
                    // save was meant to create sample_items, the reload has to
                    // show them; otherwise the screen would report success over
                    // an order that persisted nothing.
                    const reloadedSamples = response?.samples || [];
                    if (expectsSampleItems && reloadedSamples.length === 0) {
                      // A message bundle key — SaveFailureNotice resolves it,
                      // the same way it resolves the server's own keys.
                      setSaveStatus(SaveStatus.ERROR);
                      setError("order.save.notPersisted");
                      setIsDirty(true);
                      reject(new Error("order.save.notPersisted"));
                      return;
                    }
                    // Return the freshly-loaded samples (with sampleItemIds) so
                    // callers can immediately use them for downstream actions
                    // like storage assignment, without waiting for the next render.
                    resolve({
                      success: true,
                      samples: reloadedSamples,
                    });
                  },
                );
              } else {
                resolve({ success: true, samples: effectiveSamples });
              }
            } else {
              const failure = response
                ? await readSaveFailure(response)
                : { message: "Failed to save order", fieldErrors: {} };
              const retried = await retryWithCancelReason(
                failure,
                () =>
                  saveOrderRef.current(
                    silent,
                    orderEntryOnly,
                    samplesOverride,
                    skipReload,
                    progressStep,
                  ),
                resolve,
                reject,
              );
              if (retried) {
                return;
              }
              setSaveStatus(SaveStatus.ERROR);
              setFieldErrors(failure.fieldErrors);
              setError(failure.message);
              setErrorValues(failure.messageArgs);
              reject(
                Object.assign(new Error(failure.message), {
                  messageArgs: failure.messageArgs,
                }),
              );
            }
          },
        );
      });
      inFlightSaveRef.current = save;
      const settle = () => {
        inFlightSaveRef.current = null;
        if (!silent) {
          setIsSubmitting(false);
        }
      };
      save.then(settle, settle);
      return save;
    },
    [
      orderId,
      orderData,
      samples,
      stepProgress,
      isReadOnly,
      isEditMode,
      buildSampleXML,
      buildReferralItems,
      dateLocale,
      labelPersistRequest,
    ],
  );

  /**
   * Save order entry only (Step 1) - creates order metadata and sample_type_requests,
   * but NOT sample_item records. Sample items are created in Step 2 (Collect Sample).
   *
   * This enables the decoupled workflow where:
   * - Step 1: Order metadata + requested sample types
   * - Step 2: Physical sample collection (creates sample_item records)
   *
   * Only this save carries the patient's message choices (OGC-1506 FR-F1), one
   * per test of a clinical order with a patient, ticked or not. The later
   * steps' saves leave them out, so they never write back a copy that is out
   * of date.
   */
  const saveOrderEntry = useCallback(async () => {
    if (isReadOnly && !isEditMode) {
      return Promise.reject(new Error("Cannot save in read-only mode"));
    }
    if (inFlightSaveRef.current) {
      return inFlightSaveRef.current;
    }

    setIsSubmitting(true);
    setSaveStatus(SaveStatus.SAVING);
    setError(null);

    // For Step 1, we send empty sampleXML - sample types will be saved as requests
    const envFields = {
      ...(orderData?.sampleOrderItems?.environmentalFields || {}),
    };
    const workflowType = envFields.workflowType || "clinical";

    // For vector orders, stamp the lab clock on each sample and map per-sample vectorFields
    // (collectionVolume, vecLifecycleStage, vecTrapTypeId).
    let entrySampleXML = "";
    if (workflowType === "vector" && samples.some((s) => s.sampleTypeId)) {
      const todayIso = todayLocalIso();
      const currentTime = currentLocalTime();
      const providerFirst =
        orderData?.sampleOrderItems?.providerFirstName || "";
      const providerLast = orderData?.sampleOrderItems?.providerLastName || "";
      const providerName = `${providerFirst} ${providerLast}`.trim();

      const stampedSamples = keepClientKeys(samples).map((s) =>
        s.sampleTypeId
          ? {
              ...stampSampleTimes(s, todayIso, currentTime),
              quantity: s.vectorFields?.collectionVolume || s.quantity || "",
              collectorId: s.collectorId || providerName,
            }
          : s,
      );
      // Merge vector observation fields from first sample into environmentalFields
      const firstVectorFields =
        samples.find((s) => s.sampleTypeId)?.vectorFields || {};
      if (
        firstVectorFields.vecLifecycleStage ||
        firstVectorFields.vecTrapTypeId ||
        firstVectorFields.vecTrapCount ||
        firstVectorFields.vecTrapNights
      ) {
        envFields.vecLifecycleStage =
          firstVectorFields.vecLifecycleStage || envFields.vecLifecycleStage;
        envFields.vecTrapTypeId =
          firstVectorFields.vecTrapTypeId || envFields.vecTrapTypeId;
        envFields.vecTrapCount =
          firstVectorFields.vecTrapCount || envFields.vecTrapCount;
        envFields.vecTrapNights =
          firstVectorFields.vecTrapNights || envFields.vecTrapNights;
      }
      entrySampleXML = buildSampleXML(stampedSamples, envFields);
    }
    // Prepare order data WITHOUT sample items
    const submitData = {
      ...orderData,
      sampleXML: entrySampleXML,
      referralItems: [],
      useReferral: false,
      orderEntryOnly: true, // Flag for backend to skip sample validation
      cancelReason: cancelReasonRef.current || orderData.cancelReason,
      sampleOrderItems: buildSubmissionSampleOrderItems({
        ...orderData.sampleOrderItems,
        // Include per-sample vector observations merged above.
        environmentalFields: envFields,
      }),
      requestedSampleTypes: toRequestedSampleTypes(samples),
      patientMessageChoices: asksPatientMessages(orderData, workflowType)
        ? choicesForSave(
            testsOfSamples(samples),
            orderData.patientMessageChoices,
          )
        : undefined,
      initialSampleConditionList: [],
      testSectionList: [],
    };

    const save = new Promise((resolve, reject) => {
      const endpoint = "/rest/SamplePatientEntry";

      submitData.sampleOrderItems = withOrderIdentity(
        submitData.sampleOrderItems,
      );

      postToOpenElisServerFullResponse(
        endpoint,
        JSON.stringify(submitData),
        async (response) => {
          if (response && response.ok) {
            await recordRangeNotApplied(
              response,
              orderData?.sampleOrderItems?.labNo,
            );
            adoptSavedPatient(await readSavedPatientPK(response));
            setFieldErrors({});
            // Reload order to get the created sample ID
            const labNo = orderData?.sampleOrderItems?.labNo;
            if (labNo) {
              setLabNumber(labNo);
              getFromOpenElisServer(
                `/rest/order/search?labNumber=${encodeURIComponent(labNo)}`,
                async (response) => {
                  if (response) {
                    const sampleId = response.id;
                    // The entry step legitimately persists only
                    // sample_type_requests, but the order itself must exist.
                    // Without this the screen reported a saved order that the
                    // server never created.
                    if (!sampleId) {
                      setSaveStatus(SaveStatus.ERROR);
                      setError("order.save.notPersisted");
                      setIsDirty(true);
                      setIsSubmitting(false);
                      reject(new Error("order.save.notPersisted"));
                      return;
                    }
                    setOrderId(sampleId);
                    adoptProgress(response);

                    // Pull the persisted sample_items back into context so
                    // downstream steps (Label & Store, QA, Complete) see
                    // the post-fan-out organism rows instead of the user's
                    // original "pool of N" entry. Vector orders fan-out
                    // server-side: the placeholder is deleted and N
                    // organism siblings take its place; without this
                    // reload Step 2 would still render one Sample Label
                    // row instead of N.
                    // Only replace samples state when the server returns
                    // actual sample_items (which carry all field values back).
                    // When falling back to sample_type_requests, the request
                    // DTO only carries typeOfSampleId/quantity/tests — fields
                    // like collectionDate, container, gpsLatitude, and
                    // labPerformedSampling are not stored there, so we keep
                    // the current samples state to avoid resetting the form.
                    const hasSampleItems =
                      response.samples &&
                      response.samples.length > 0 &&
                      response.samples.some((s) => s.sampleItemId);
                    if (hasSampleItems) {
                      setSamplesState(
                        flattenSampleManifestFields(
                          response.samples,
                          envFields,
                          dateLocale,
                        ),
                      );
                    }
                    // No else: keep current samples state as-is when only
                    // sample_type_requests exist — all user-entered fields
                    // are already in the React state and don't need reloading.

                    // Update state
                    setIsDirty(false);
                    setSaveStatus(SaveStatus.SAVED);
                    setOrderDataState((prev) => ({
                      ...prev,
                      sampleOrderItems: withSavedSite(
                        withSavedProvider(
                          prev.sampleOrderItems,
                          response.sampleOrderItems,
                        ),
                        response.sampleOrderItems,
                      ),
                      patientProperties: {
                        ...prev.patientProperties,
                        patientUpdateStatus: "NO_ACTION",
                        patientPK:
                          prev.patientProperties?.patientPK ||
                          response.patientProperties?.patientPK,
                      },
                    }));

                    setIsSubmitting(false);
                    resolve({ success: true, sampleId });
                  } else {
                    setIsSubmitting(false);
                    resolve({ success: true });
                  }
                },
              );
            } else {
              setIsSubmitting(false);
              setIsDirty(false);
              setSaveStatus(SaveStatus.SAVED);
              resolve({ success: true });
            }
          } else {
            const failure = response
              ? await readSaveFailure(response)
              : { message: "Failed to save order", fieldErrors: {} };
            const retried = await retryWithCancelReason(
              failure,
              () => saveOrderEntryRef.current(),
              resolve,
              reject,
            );
            if (retried) {
              return;
            }
            setIsSubmitting(false);
            setSaveStatus(SaveStatus.ERROR);
            setFieldErrors(failure.fieldErrors);
            setError(failure.message);
            setErrorValues(failure.messageArgs);
            reject(
              Object.assign(new Error(failure.message), {
                messageArgs: failure.messageArgs,
              }),
            );
          }
        },
      );
    });
    inFlightSaveRef.current = save;
    const settle = () => {
      inFlightSaveRef.current = null;
      setIsSubmitting(false);
    };
    save.then(settle, settle);
    return save;
  }, [orderId, orderData, samples, isReadOnly, isEditMode, dateLocale]);
  saveOrderRef.current = saveOrder;
  saveOrderEntryRef.current = saveOrderEntry;

  /**
   * Enable edit mode for a read-only order
   */
  const enableEditMode = useCallback(() => {
    setIsEditMode(true);
  }, []);

  /**
   * Mark a step as complete
   */
  const markStepComplete = useCallback((step) => {
    setStepProgress((prev) => ({
      ...prev,
      [step]: true,
    }));
  }, []);

  /**
   * Assign a test to a sample (Step 2: Collect)
   * @param {string} testId - The test ID to assign
   * @param {string} testName - The test name
   * @param {boolean} isPanel - Whether this is a panel
   * @param {number} sampleIndex - The sample index to assign to
   * @param {{panel: {id: string, name: string, testIds: string},
   *   tests: Array<{id: string, name: string}>}} [panelPlacement] - For a
   *   panel, the panel and the member tests it runs on the sample's type. The
   *   panel joins the sample's panels and its tests the sample's tests; a
   *   panel id is never put among the tests, where it would order whichever
   *   test shares that id.
   */
  const assignTestToSample = useCallback(
    (testId, testName, isPanel, sampleIndex, panelPlacement) => {
      if (isPanel && !panelPlacement) {
        return;
      }
      // Update test assignments
      setTestSampleAssignments((prev) => {
        const existing = prev[testId] || {
          testId,
          testName,
          isPanel,
          assignedToSamples: [],
        };
        const assignedToSamples = existing.assignedToSamples.includes(
          sampleIndex,
        )
          ? existing.assignedToSamples
          : [...existing.assignedToSamples, sampleIndex];
        return {
          ...prev,
          [testId]: { ...existing, assignedToSamples },
        };
      });

      // Also add the test to the sample's tests array
      setSamplesState((prevSamples) => {
        const updated = [...prevSamples];
        const sample = updated[sampleIndex];
        if (sample && isPanel) {
          const existingPanels = sample.panels || [];
          const existingTests = sample.tests || [];
          updated[sampleIndex] = {
            ...sample,
            panels: existingPanels.some((p) => p.id === panelPlacement.panel.id)
              ? existingPanels
              : [...existingPanels, panelPlacement.panel],
            tests: [
              ...existingTests,
              ...panelPlacement.tests.filter(
                (member) => !existingTests.some((t) => t.id === member.id),
              ),
            ],
          };
        } else if (sample) {
          const existingTests = sample.tests || [];
          if (!existingTests.some((t) => t.id === testId)) {
            updated[sampleIndex] = {
              ...sample,
              tests: [...existingTests, { id: testId, name: testName }],
            };
          }
        }
        return updated;
      });

      setIsDirty(true);
      setSaveStatus(SaveStatus.UNSAVED);
    },
    [],
  );

  /**
   * Remove a test from a sample (Step 2: Collect)
   * @param {string} testId - The test ID to remove
   * @param {number} sampleIndex - The sample index to remove from
   */
  const removeTestFromSample = useCallback((testId, sampleIndex) => {
    // Update test assignments
    setTestSampleAssignments((prev) => {
      const existing = prev[testId];
      if (!existing) return prev;
      const assignedToSamples = existing.assignedToSamples.filter(
        (idx) => idx !== sampleIndex,
      );
      if (assignedToSamples.length === 0) {
        const rest = { ...prev };
        delete rest[testId];
        return rest;
      }
      return {
        ...prev,
        [testId]: { ...existing, assignedToSamples },
      };
    });

    // Also remove the test from the sample's tests array
    setSamplesState((prevSamples) => {
      const updated = [...prevSamples];
      const sample = updated[sampleIndex];
      if (sample && sample.tests) {
        updated[sampleIndex] = {
          ...sample,
          tests: sample.tests.filter((t) => t.id !== testId),
        };
      }
      return updated;
    });

    setIsDirty(true);
    setSaveStatus(SaveStatus.UNSAVED);
  }, []);

  /**
   * Update collection details for a sample (Step 2: Collect)
   * @param {number} sampleIndex - The sample index to update
   * @param {object} details - The collection details to update
   */
  const updateSampleCollectionDetails = useCallback((sampleIndex, details) => {
    setSamplesState((prevSamples) => {
      const updated = [...prevSamples];
      if (updated[sampleIndex]) {
        updated[sampleIndex] = {
          ...updated[sampleIndex],
          ...details,
        };
      }
      return updated;
    });

    setIsDirty(true);
    setSaveStatus(SaveStatus.UNSAVED);
  }, []);

  /**
   * Fills a sample's default collection and receipt date and time, which the
   * Prepare Samples step sets on its own for a sample not yet saved. The user
   * has changed nothing, so the order stays clean: no "Unsaved changes" on a
   * step that was just opened or saved (OGC-1443).
   */
  const fillSampleDefaults = useCallback((sampleIndex, details) => {
    setSamplesState((prevSamples) => {
      if (!prevSamples[sampleIndex]) {
        return prevSamples;
      }
      const updated = [...prevSamples];
      updated[sampleIndex] = { ...updated[sampleIndex], ...details };
      return updated;
    });
  }, []);

  /**
   * Reset the order context to initial state.
   * Used when starting a new order. The new order gets its own session, which
   * the steps carry when they move between each other (see useNewOrderReset).
   */
  const resetOrder = useCallback(() => {
    setOrderId(null);
    setLabNumber(null);
    setStagedAttachments([]);
    setOrderDataState(getInitialOrderData(workflowType));
    setSamplesState([sampleObject]);
    setIsReadOnly(false);
    setIsEditMode(false);
    setCurrentStep(0);
    setIsDirty(false);
    setSaveStatus(SaveStatus.SAVED);
    setError(null);
    setStepProgress({
      enter: false,
      collect: false,
      label: false,
      qa: false,
    });
    setStorageSkippedState(false);
    setProgress(EMPTY_PROGRESS);
    setRangeNotApplied({ labNumber: null, tests: [] });
    lastSavedDataRef.current = null;
    orderKeyRef.current = newClientKey();
    setOrderSession(newClientKey());

    // Re-fetch form defaults from API to get correct date format
    getFromOpenElisServer("/rest/SamplePatientEntry", (response) => {
      if (response && response.currentDate) {
        setOrderDataState((prev) => ({
          ...prev,
          currentDate: response.currentDate,
          sampleOrderItems: {
            ...prev.sampleOrderItems,
            requestDate:
              prev.sampleOrderItems?.requestDate || response.currentDate,
            receivedDateForDisplay:
              prev.sampleOrderItems?.receivedDateForDisplay ||
              response.currentDate,
            receivedTime:
              prev.sampleOrderItems?.receivedTime ||
              response.sampleOrderItems?.receivedTime ||
              getCurrentTime(),
            paymentOptions: response.sampleOrderItems?.paymentOptions || [],
            paymentOptionSelection:
              prev.sampleOrderItems?.paymentOptionSelection || "",
            referringSiteList:
              response.sampleOrderItems?.referringSiteList || [],
            providersList: response.sampleOrderItems?.providersList || [],
            testLocationCodeList:
              response.sampleOrderItems?.testLocationCodeList || [],
            otherTestLocationCodeId:
              response.sampleOrderItems?.otherTestLocationCodeId || "",
            priorityList: response.sampleOrderItems?.priorityList || [],
            programList: response.sampleOrderItems?.programList || [],
          },
          sampleTypes: response.sampleTypes || [],
          testSectionList: response.testSectionList || [],
          rejectReasonList: response.rejectReasonList || [],
          referralOrganizations: response.referralOrganizations || [],
          referralReasons: response.referralReasons || [],
        }));
      }
    });
  }, [workflowType]);

  /**
   * Initialize form defaults from API once signed in.
   * This ensures we get the correct date format from the server. The provider
   * mounts outside SecureRoute, possibly while the session check still waits
   * for an unreachable server (OGC-1442), so loading at mount could leave the
   * form without its lists; rendered without a session provider it loads at
   * mount as before.
   */
  useEffect(() => {
    if (!signedIn) {
      return;
    }
    getFromOpenElisServer("/rest/SamplePatientEntry", (response) => {
      if (response && response.currentDate) {
        setOrderDataState((prev) => ({
          ...prev,
          currentDate: response.currentDate,
          sampleOrderItems: {
            ...prev.sampleOrderItems,
            requestDate:
              prev.sampleOrderItems?.requestDate || response.currentDate,
            receivedDateForDisplay:
              prev.sampleOrderItems?.receivedDateForDisplay ||
              response.currentDate,
            receivedTime:
              prev.sampleOrderItems?.receivedTime ||
              response.sampleOrderItems?.receivedTime ||
              getCurrentTime(),
            // Use payment options from API if available
            paymentOptions: response.sampleOrderItems?.paymentOptions || [],
            // Keep paymentOptionSelection empty (not "free")
            paymentOptionSelection:
              prev.sampleOrderItems?.paymentOptionSelection || "",
            // Copy other reference data from API
            referringSiteList:
              response.sampleOrderItems?.referringSiteList || [],
            providersList: response.sampleOrderItems?.providersList || [],
            testLocationCodeList:
              response.sampleOrderItems?.testLocationCodeList || [],
            otherTestLocationCodeId:
              response.sampleOrderItems?.otherTestLocationCodeId || "",
            priorityList: response.sampleOrderItems?.priorityList || [],
            programList: response.sampleOrderItems?.programList || [],
          },
          // Copy other lists from API response
          sampleTypes: response.sampleTypes || [],
          testSectionList: response.testSectionList || [],
          rejectReasonList: response.rejectReasonList || [],
          referralOrganizations: response.referralOrganizations || [],
          referralReasons: response.referralReasons || [],
        }));
      }
    });
  }, [signedIn]);

  // On mount (and on refresh), if the URL addresses an order — ?order=<labNumber>,
  // or ?labNumber= as the dashboards push it — and the path prefix matches this
  // provider's workflowType, auto-load the order. The load waits for the site's
  // date locale, because backend dates are parsed with its day/month order;
  // loading before it arrives transposed day and month (OGC-1192). The layout
  // publishes the anonymous configuration first, which has no date locale, so a
  // non-empty configuration alone is not enough to go on.
  // After load, if the order's workflowType doesn't match this provider's
  // (e.g. a clinical ?order= carried into the environmental provider), strip
  // the param and reset so the form starts clean.
  // The address can also change while the provider stays mounted (Back to a
  // step page after the dashboard was reloaded, or after New Order), so the
  // order it names is loaded whenever it is not the one held, unless the one
  // held has unsaved edits. Each address is tried once (OGC-1657).
  const configurationReady =
    configurationProperties?.DEFAULT_DATE_LOCALE !== undefined;
  const urlOrderAttempt = useRef(null);
  useEffect(() => {
    if (!configurationReady) return;
    const params = new URLSearchParams(location.search);
    const orderParam = params.get("order") || params.get("labNumber");
    if (!orderParam) {
      urlOrderAttempt.current = null;
      return;
    }
    if (orderParam === labNumber) {
      urlOrderAttempt.current = orderParam;
      return;
    }
    if (isDirty || urlOrderAttempt.current === orderParam) {
      return;
    }

    const path = location.pathname;
    const pathWorkflow = path.startsWith("/order/vector")
      ? "vector"
      : path.startsWith("/order/environmental")
        ? "environmental"
        : "clinical";

    if (pathWorkflow !== workflowType) return;

    urlOrderAttempt.current = orderParam;
    setAttemptedUrlOrder(orderParam); // eslint-disable-line react-hooks/set-state-in-effect
    setLoadingUrlOrder(orderParam);
    loadOrder(orderParam, false)
      .catch(() => setFailedUrlOrder(orderParam))
      .finally(() =>
        setLoadingUrlOrder((current) =>
          current === orderParam ? "" : current,
        ),
      );
  }, [configurationReady, location.search, labNumber, isDirty]); // eslint-disable-line react-hooks/exhaustive-deps

  const addressedOrder = (() => {
    const params = new URLSearchParams(location.search);
    const addressed = params.get("order") || params.get("labNumber") || "";
    const path = location.pathname;
    const addressedWorkflow = path.startsWith("/order/vector")
      ? "vector"
      : path.startsWith("/order/environmental")
        ? "environmental"
        : "clinical";
    return addressedWorkflow === workflowType ? addressed : "";
  })();

  /**
   * The lab number of the order the address names while this provider waits
   * for it: from the first render (the load itself waits for the site's date
   * locale) until the order and its samples are in place, or the address turned
   * out to name no order. Empty otherwise. A step shows the order loading in
   * the meantime rather than a blank form, which the order would replace along
   * with anything typed into it (OGC-1239).
   */
  const awaitingAddressedOrder =
    loadingUrlOrder ||
    (addressedOrder &&
    addressedOrder !== labNumber &&
    !isDirty &&
    attemptedUrlOrder !== addressedOrder
      ? addressedOrder
      : "");

  /**
   * The lab number the address names when its order could not be loaded (none
   * has that number, or the server failed), until another order loads. Empty
   * otherwise. A step says so rather than show a blank order as if it were the
   * one asked for (OGC-1239).
   */
  const addressedOrderMissing =
    !loadingUrlOrder &&
    addressedOrder &&
    addressedOrder === failedUrlOrder &&
    addressedOrder !== labNumber
      ? addressedOrder
      : "";

  /**
   * Auto-save effect - saves every 30 seconds if form is dirty and has minimum required data.
   * A lab number alone is not sufficient — patient (clinical) or site (environmental) plus
   * Auto-save is disabled — user must explicitly save via the Save button.
   */

  /**
   * Browser navigation warning for unsaved changes
   */
  useEffect(() => {
    const handleBeforeUnload = (e) => {
      if (isDirty) {
        e.preventDefault();
        e.returnValue = "";
        return "";
      }
    };

    window.addEventListener("beforeunload", handleBeforeUnload);
    return () => {
      window.removeEventListener("beforeunload", handleBeforeUnload);
    };
  }, [isDirty]);

  const value = {
    cancelReasonAsked,
    answerCancelReason,
    // State
    orderId,
    labNumber,
    orderData,
    samples,
    isReadOnly,
    isEditMode,
    currentStep,
    isLoading,
    awaitingAddressedOrder,
    addressedOrderMissing,
    isSubmitting,
    setIsSubmitting,
    saveStatus,
    isDirty,
    orderSession,
    externalOrder,
    error,
    errorValues,
    fieldErrors,
    stepProgress,
    storageSkipped,
    labelPersistRequest,
    progress,
    acceptanceMode,
    sampleCheckEnabled,
    testSampleAssignments,
    rangeNotApplied,
    stagedAttachments,
    attachmentsVersion,

    // Actions
    loadOrder,
    setStagedAttachments,
    saveOrder,
    saveOrderEntry, // Step 1: saves order + creates sample_type_requests (no sample_items)
    setCurrentStep,
    setOrderData,
    seedOrderData,
    seedSamples,
    setSamples,
    hydrateOrderData,
    hydrateSamples,
    resetOrder,
    keepExternalOrder,
    enableEditMode,
    markStepComplete,
    setStorageSkipped,
    stageStorageSkipped,
    setLabelPersistRequest,
    adoptProgress,
    // Test assignment actions (Step 2)
    assignTestToSample,
    removeTestFromSample,
    updateSampleCollectionDetails,
    fillSampleDefaults,
  };

  return (
    <OrderContext.Provider value={value}>{children}</OrderContext.Provider>
  );
};

/**
 * Custom hook for accessing the OrderContext.
 * Throws an error if used outside of OrderProvider.
 */
export const useOrderContext = () => {
  const context = useContext(OrderContext);
  if (!context) {
    throw new Error("useOrderContext must be used within an OrderProvider");
  }
  return context;
};

/**
 * Hook that returns the URL prefix for the current workflow
 * ("/order/clinical" | "/order/environmental" | "/order/vector").
 * Use this instead of hardcoding "/order/<step>" in shared step components
 * so that Clinical, Environmental, and Vector each navigate within their
 * own route tree.
 */
export const useWorkflowPrefix = () => {
  const location = useLocation();
  const path = location.pathname;
  if (path.startsWith("/order/vector")) return "/order/vector";
  if (path.startsWith("/order/environmental")) return "/order/environmental";
  return "/order/clinical";
};

export default OrderContext;
