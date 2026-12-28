import MicrobiologyService from "./MicrobiologyService";
import {
  getFromOpenElisServer,
  postToOpenElisServerForBlob,
  postToOpenElisServerJsonResponse,
} from "../utils/Utils";
const read = (url) =>
  new Promise((resolve, reject) =>
    getFromOpenElisServer(url, (data) =>
      data && typeof data.status !== "number" && !data.error
        ? resolve(data)
        : reject(new Error("request failed")),
    ),
  );
export const searchCases = (query) =>
  read(`/rest/microbiology/cases/search?${query}`);
export const getCase = (id) =>
  read(`/rest/microbiology/cases/${encodeURIComponent(id)}/shell`);
export const transferCase = (id, labUnitId) =>
  new Promise((resolve, reject) =>
    postToOpenElisServerJsonResponse(
      `/rest/microbiology/cases/${encodeURIComponent(id)}/transfer`,
      JSON.stringify({ labUnitId }),
      (data) =>
        data && typeof data.status !== "number" && !data.error
          ? resolve(data)
          : reject(new Error("request failed")),
    ),
  );
const caseUrl = (id) => `/rest/microbiology/cases/${encodeURIComponent(id)}`;
const mutate = (url, body) =>
  new Promise((resolve, reject) =>
    postToOpenElisServerJsonResponse(url, JSON.stringify(body), (data) =>
      data && typeof data.status !== "number" && !data.error
        ? resolve(data)
        : reject(
            Object.assign(new Error("request failed"), { response: data }),
          ),
    ),
  );
export const getQuestionnaire = (id) => read(`${caseUrl(id)}/questionnaire`);
export const saveQuestionnaire = (id, body) =>
  mutate(`${caseUrl(id)}/questionnaire`, body);
export const saveContext = (id, body) => mutate(`${caseUrl(id)}/context`, body);
export const getTests = (id) => read(`${caseUrl(id)}/analyses`);
export const addTests = (id, body) => mutate(`${caseUrl(id)}/analyses`, body);
export const saveResults = (id, analysisId, body) =>
  mutate(
    `${caseUrl(id)}/analyses/${encodeURIComponent(analysisId)}/results`,
    body,
  );
export const setTestedElsewhere = (id, analysisId, body) =>
  mutate(
    `${caseUrl(id)}/analyses/${encodeURIComponent(analysisId)}/tested-elsewhere`,
    body,
  );
export const validateResult = (id, analysisId, version) =>
  mutate(`${caseUrl(id)}/analyses/${encodeURIComponent(analysisId)}/validate`, {
    version,
  });
export const getTimeline = (id) => read(`${caseUrl(id)}/timeline`);
export const addNote = (
  id,
  text,
  sendWithResult = false,
  targetType,
  targetId,
) =>
  mutate(`${caseUrl(id)}/notes`, {
    text,
    sendWithResult,
    targetType,
    targetId,
  });
export const getCultures = (id) => read(`${caseUrl(id)}/cultures`);
export const getCultureOptions = (id) =>
  read(`${caseUrl(id)}/cultures/options`);
export const inoculateCulture = (id, body) =>
  mutate(`${caseUrl(id)}/cultures`, body);
export const cultureAction = (id, rowId, action, body) =>
  mutate(
    `${caseUrl(id)}/cultures/${encodeURIComponent(rowId)}/${encodeURIComponent(action)}`,
    body,
  );
export const getIsolates = (id) => read(`${caseUrl(id)}/isolates`);
export const getIsolateOptions = (id) =>
  read(`${caseUrl(id)}/isolates/options`);
export const pickIsolate = (id, body) =>
  mutate(`${caseUrl(id)}/isolates`, body);
export const referSpecimen = (id, body) =>
  mutate(`${caseUrl(id)}/isolates/referrals`, body);
export const isolateAction = (id, isolateId, action, body) =>
  mutate(
    `${caseUrl(id)}/isolates/${encodeURIComponent(isolateId)}/${encodeURIComponent(action)}`,
    body,
  );
export const getAstWorkspace = (id) => read(`${caseUrl(id)}/ast`);
export const getAstQc = (id, runId) =>
  read(`${caseUrl(id)}/ast/runs/${encodeURIComponent(runId)}/qc`);
export const recordAstQc = (id, runId, body) =>
  mutate(`${caseUrl(id)}/ast/runs/${encodeURIComponent(runId)}/qc`, body);
export const astAction = (id, body, validation = false) =>
  mutate(`${caseUrl(id)}/ast/${validation ? "validation" : "entry"}`, body);
export const resolveDst = (id, body) =>
  mutate(`${caseUrl(id)}/dst/resolve`, body);
export const downloadEnvironmentalCertificate = (orderId, labNumber) =>
  new Promise((resolve, reject) =>
    postToOpenElisServerForBlob(
      "/rest/complianceReport/exportPdf",
      JSON.stringify({ sampleId: Number(orderId) }),
      (blob) => {
        if (!blob || blob.type?.includes("json"))
          return reject(new Error("certificate unavailable"));
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = `LH-${String(labNumber || orderId).replace(/[^a-zA-Z0-9-]/g, "")}.pdf`;
        link.click();
        URL.revokeObjectURL(url);
        resolve();
      },
      reject,
    ),
  );
export const getReport = (id) => read(`${caseUrl(id)}/report`);
export const getReportVersions = (id) => read(`${caseUrl(id)}/report/versions`);
export const getReadiness = (id) => read(`${caseUrl(id)}/readiness`);
export const selectReportResult = (id, analysisId, selected) =>
  mutate(
    `${caseUrl(id)}/analyses/${encodeURIComponent(analysisId)}/report-selection`,
    { selected },
  );
export const releaseReport = (
  id,
  type,
  confirmedIncomingIds = [],
  confirmedNewerReadingIds = [],
  astNotPerformed = [],
  signatureId = null,
) =>
  mutate(`${caseUrl(id)}/release/${encodeURIComponent(type)}`, {
    confirmedIncomingIds,
    confirmedNewerReadingIds,
    astNotPerformed,
    signatureId,
  });
export const getIncoming = (id) => read(`${caseUrl(id)}/incoming`);
export const placeIncoming = (id, item, body) =>
  mutate(`${caseUrl(id)}/incoming/${encodeURIComponent(item)}/place`, body);
export const resolveContainer = (code) =>
  read(
    `/rest/microbiology/containers/resolve?code=${encodeURIComponent(code)}`,
  );
export const failIncoming = (id, item, reason) =>
  mutate(`${caseUrl(id)}/incoming/${encodeURIComponent(item)}/fail`, {
    reason,
  });
export const searchBench = (query) => read(`/rest/microbiology/bench?${query}`);
export const benchAction = (body) => mutate(`/rest/microbiology/bench`, body);
export const undoBench = (id, action) =>
  mutate(
    `/rest/microbiology/bench/${encodeURIComponent(id)}/${encodeURIComponent(action)}/undo`,
    {},
  );
export const printBench = (body) =>
  mutate(`/rest/microbiology/bench/sheets`, body);
export const getContainerPresets = () =>
  read("/rest/microbiology/containers/presets");
export const printContainer = (body) =>
  new Promise((resolve, reject) =>
    postToOpenElisServerForBlob(
      "/rest/microbiology/containers/labels",
      JSON.stringify(body),
      resolve,
      reject,
    ),
  );
export default {
  ...MicrobiologyService,
  getQuestionnaire,
  saveQuestionnaire,
  downloadEnvironmentalCertificate,
  saveContext,
  getContainerPresets,
  printContainer,
  getIncoming,
  placeIncoming,
  resolveContainer,
  searchBench,
  failIncoming,
  benchAction,
  undoBench,
  printBench,
  getAstWorkspace,
  getAstQc,
  recordAstQc,
  astAction,
  resolveDst,
  getReport,
  getReportVersions,
  getReadiness,
  selectReportResult,
  releaseReport,
  getIsolates,
  getIsolateOptions,
  pickIsolate,
  referSpecimen,
  isolateAction,
  getCultures,
  getCultureOptions,
  inoculateCulture,
  cultureAction,
  searchCases,
  getCase,
  transferCase,
  getTests,
  addTests,
  saveResults,
  setTestedElsewhere,
  validateResult,
  getTimeline,
  addNote,
};
