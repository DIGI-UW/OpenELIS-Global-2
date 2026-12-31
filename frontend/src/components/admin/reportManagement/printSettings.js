import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";

export const SETTING_API = "/rest/PrintedReportsConfiguration";
export const SETTINGS_LIST_API = "/rest/PrintedReportsConfigurationMenu";

export const PAPER_SIZE = "reportPaperSize";
export const PAGE_NUMBERS = "reportPageNumbers";
export const ENV_LAYOUT = "envReportResultsLayout";

/** The print defaults, in the order the tile shows and saves them. */
export const PRINT_DEFAULTS = [PAPER_SIZE, PAGE_NUMBERS, ENV_LAYOUT];

const getJson = (endPoint) =>
  new Promise((resolve) => getFromOpenElisServer(endPoint, resolve));

/**
 * The print defaults as stored: for each setting present on this server, its
 * id, value, version and, for a list setting, the values it takes.
 */
export const loadPrintDefaults = async () => {
  const list = await getJson(SETTINGS_LIST_API);
  if (!list) {
    throw new Error(SETTINGS_LIST_API);
  }
  const rows = (list.menuList || []).filter((row) =>
    PRINT_DEFAULTS.includes(row.name),
  );
  const settings = {};
  for (const row of rows) {
    const setting = {
      id: row.id,
      value: row.value,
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

/**
 * Saves one setting the way Printed Report Configuration does: the stored form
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
