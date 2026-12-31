import {
  getFromOpenElisServer,
  postToOpenElisServerFormDataJsonResponse,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";

export const SETTING_API = "/rest/PrintedReportsConfiguration";
export const SETTINGS_LIST_API = "/rest/PrintedReportsConfigurationMenu";
export const IMAGE_API = "/rest/logoUpload";

export const PAPER_SIZE = "reportPaperSize";
export const PAGE_NUMBERS = "reportPageNumbers";
export const ENV_LAYOUT = "envReportResultsLayout";

/** The print defaults, in the order the tile shows and saves them. */
export const PRINT_DEFAULTS = [PAPER_SIZE, PAGE_NUMBERS, ENV_LAYOUT];

export const SITE_NAME = "SiteName";
export const DIRECTOR_NAME = "labDirectorName";
export const DIRECTOR_TITLE = "labDirectorTitle";
export const OTHER_REPORTS_DIRECTOR = "lab director";
export const SITE_INFO = "additional site info";

/** The patient report's header lines, in the order the row shows and saves them. */
export const HEADER_LINES = [
  SITE_NAME,
  DIRECTOR_NAME,
  DIRECTOR_TITLE,
  OTHER_REPORTS_DIRECTOR,
  SITE_INFO,
];

export const LEFT_LOGO = "headerLeftImage";
export const RIGHT_LOGO = "headerRightImage";
export const SIGNATURE = "labDirectorSignature";

/** The report's images, each kept in its own setting. */
export const IMAGES = [LEFT_LOGO, RIGHT_LOGO, SIGNATURE];

/** The longest value a setting holds (site_information.value). */
export const MAX_VALUE_LENGTH = 200;

/** The largest image the server takes (LogoUploadServiceImpl). */
export const MAX_IMAGE_BYTES = 500 * 1024;

export const IMAGE_TYPES = ["image/png", "image/jpeg"];

const getJson = (endPoint) =>
  new Promise((resolve) => getFromOpenElisServer(endPoint, resolve));

/**
 * The named settings as stored: for each one present on this server, its id,
 * value, version and, for a list setting, the values it takes.
 */
export const loadSettings = async (names) => {
  const list = await getJson(SETTINGS_LIST_API);
  if (!list) {
    throw new Error(SETTINGS_LIST_API);
  }
  const rows = (list.menuList || []).filter((row) => names.includes(row.name));
  const settings = {};
  for (const row of rows) {
    const setting = {
      id: row.id,
      value: row.value ?? "",
      lastupdated: row.lastupdated,
    };
    if (row.valueType === "dictionary") {
      const detail = await getJson(`${SETTING_API}?ID=${row.id}`);
      if (!detail) {
        throw new Error(row.name);
      }
      setting.options = detail.dictionaryValues || [];
    }
    settings[row.name] = setting;
  }
  return settings;
};

export const loadPrintDefaults = () => loadSettings(PRINT_DEFAULTS);

/**
 * Saves one setting the way Printed Report Configuration did: the stored form
 * with the new value and the version the page loaded, so a change someone else
 * made in between is refused (409) rather than overwritten. Rejects with the
 * status and, for a refused value, the reason the server gives.
 */
export const saveSetting = (setting, value) =>
  new Promise((resolve, reject) => {
    getFromOpenElisServer(`${SETTING_API}?ID=${setting.id}`, (stored) => {
      if (!stored) {
        reject({ status: 0 });
        return;
      }
      postToOpenElisServerFullResponse(
        `${SETTING_API}?ID=${setting.id}`,
        JSON.stringify({
          ...stored,
          value,
          lastupdated: setting.lastupdated ?? stored.lastupdated,
        }),
        (response) => {
          if (response?.status === 200) {
            resolve();
            return;
          }
          const status = response?.status ?? 0;
          if (!response || status === 409) {
            reject({ status });
            return;
          }
          response
            .json()
            .then((answer) => reject({ status, reason: answer?.error }))
            .catch(() => reject({ status }));
        },
      );
    });
  });

/**
 * Saves the named settings one after the other and stops at the first one the
 * server refuses. Resolves with the settings saved, each with the value it
 * took, and the refusal, if any: the setting, the status and the reason.
 */
export const saveInOrder = async (names, stored, valueOf) => {
  const saved = [];
  for (const name of names) {
    const value = valueOf(name);
    try {
      await saveSetting(stored[name], value);
    } catch (failure) {
      return {
        saved,
        failure: { name, status: failure.status, reason: failure.reason },
      };
    }
    saved.push({ name, value });
  }
  return { saved, failure: null };
};

/**
 * The draft less the settings saved with the value still in it, and less the
 * one someone else changed meanwhile, which the stored value replaces.
 */
export const withoutSaved = (draft, saved, replaced) => {
  const rest = { ...draft };
  saved.forEach(({ name, value }) => {
    if (rest[name] === value) {
      delete rest[name];
    }
  });
  if (replaced) {
    delete rest[replaced];
  }
  return rest;
};

/** The message for a refused setting, alone and after others were saved. */
const FAILURE_MESSAGES = {
  stale: ["resultSettings.stale", "resultSettings.stalePartial"],
  refused: ["resultSettings.refused", "resultSettings.refusedPartial"],
  failed: ["resultSettings.saveFailed", "resultSettings.savePartial"],
};

/**
 * The stale messages of a form that keeps the value typed and shows the one
 * saved meanwhile beside it, rather than replacing it.
 */
export const KEEPS_YOURS = [
  "admin.reports.patient.stale",
  "admin.reports.patient.stalePartial",
];

/**
 * Names the refused setting, why, and the ones saved before it. A form that
 * keeps the typed value on a conflict passes its own stale messages.
 */
export const failureText = (
  intl,
  failure,
  saved,
  labelOf,
  staleMessages = FAILURE_MESSAGES.stale,
) => {
  const [alone, partial] =
    failure.status === 409
      ? staleMessages
      : FAILURE_MESSAGES[failure.reason ? "refused" : "failed"];
  return intl.formatMessage(
    { id: saved.length > 0 ? partial : alone },
    {
      saved: saved.map((entry) => labelOf(entry.name)).join(", "),
      setting: labelOf(failure.name),
      reason: failure.reason,
    },
  );
};

/**
 * The stored image as a data URL, or "" when there is none. Rejects when the
 * server does not answer, so a stored image that failed to load is not shown
 * as no image.
 */
export const loadImage = (name) =>
  getJson(`/dbImage/siteInformation/${encodeURIComponent(name)}`).then(
    (answer) => {
      if (!answer) {
        throw new Error(name);
      }
      return answer.value || "";
    },
  );

const postImage = (formData) =>
  new Promise((resolve, reject) => {
    postToOpenElisServerFormDataJsonResponse(IMAGE_API, formData, (answer) => {
      if (answer && !answer.status) {
        resolve();
        return;
      }
      reject({
        status: answer?.status ?? 0,
        reason: answer?.message,
      });
    });
  });

/**
 * Replaces the image kept in the named setting. Rejects with the status and,
 * for a file the server refuses, its reason.
 */
export const uploadImage = (name, file) => {
  const formData = new FormData();
  formData.append("logoFile", file);
  formData.append("logoName", name);
  formData.append("removeImage", "false");
  return postImage(formData);
};

/** Removes the image kept in the named setting. */
export const removeImage = (name) => {
  const formData = new FormData();
  formData.append("logoName", name);
  formData.append("removeImage", "true");
  return postImage(formData);
};
