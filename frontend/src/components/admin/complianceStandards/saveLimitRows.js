import {
  deleteFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";
import { thresholdRowError } from "./thresholdErrors";
import { deleteSucceeded } from "./deleteSucceeded";

const THRESHOLDS = "/rest/compliance/thresholds";

const post = (payload) =>
  new Promise((resolve) =>
    postToOpenElisServerJsonResponse(
      THRESHOLDS,
      JSON.stringify(payload),
      resolve,
    ),
  );

const put = (id, payload) =>
  new Promise((resolve) =>
    putToOpenElisServerFullResponse(
      `${THRESHOLDS}/${id}`,
      JSON.stringify(payload),
      (response) => {
        if (!response) {
          resolve({ ok: false, body: null });
          return;
        }
        Promise.resolve()
          .then(() => response.json())
          .then((body) => resolve({ ok: response.ok, body }))
          .catch(() => resolve({ ok: response.ok, body: null }));
      },
    ),
  );

const remove = (id) =>
  new Promise((resolve) =>
    deleteFromOpenElisServer(`${THRESHOLDS}/${id}`, resolve),
  );

const samePayload = (a, b) => JSON.stringify(a) === JSON.stringify(b);

/**
 * Forgets the stored rows that are no longer among the thresholds the screen
 * loaded, so a row removed elsewhere (unlinked, or deleted by Edit limits)
 * while the form stays open is posted again by the next Save instead of being
 * updated or skipped.
 */
export const forgetRemovedRows = (stored, thresholds) => {
  const present = new Set(
    (Array.isArray(thresholds) ? thresholds : []).map((t) => String(t.id)),
  );
  Object.keys(stored).forEach((type) => {
    if (!present.has(String(stored[type].row.id))) {
      delete stored[type];
    }
  });
};

/**
 * Saves the limits of a form that adds a test's thresholds to a parameter
 * group (OGC-1682). The form stays open when the server refuses a row, so the
 * next Save must not post the rows it already stored. {@code stored} maps a
 * limit type to the row the server stored and the payload it was saved from,
 * and is kept up to date here: a stored row is updated when its values
 * changed, left alone when they did not, and removed when it was unticked;
 * every other row is posted.
 *
 * @param stored limit type to { row, payload }, owned by the form
 * @param limits the ticked rows of the form
 * @param payloadFor builds the threshold sent for one row
 * @param messages { saveError, removeError } when the server gives no reason
 * @returns a promise of the reason for each row that was not saved
 */
export const saveLimitRows = (stored, limits, payloadFor, messages) => {
  const incoming = new Map(
    limits.map((limit) => [limit.type, payloadFor(limit)]),
  );
  const tasks = [];
  incoming.forEach((payload, type) => {
    const prior = stored[type];
    if (!prior) {
      tasks.push(
        post(payload).then((resp) => {
          if (resp && !resp.error && resp.id) {
            stored[type] = { row: resp, payload };
            return [type, null];
          }
          return [type, thresholdRowError(resp) || messages.saveError];
        }),
      );
    } else if (!samePayload(prior.payload, payload)) {
      tasks.push(
        put(prior.row.id, { ...prior.row, ...payload, id: prior.row.id }).then(
          ({ ok, body }) => {
            if (ok) {
              stored[type] = {
                row: body && body.id ? body : prior.row,
                payload,
              };
              return [type, null];
            }
            return [type, thresholdRowError(body) || messages.saveError];
          },
        ),
      );
    }
  });
  Object.keys(stored)
    .filter((type) => !incoming.has(type))
    .forEach((type) => {
      tasks.push(
        remove(stored[type].row.id).then((status) => {
          if (deleteSucceeded(status)) {
            delete stored[type];
            return [type, null];
          }
          return [type, messages.removeError];
        }),
      );
    });
  return Promise.all(tasks).then((results) =>
    Object.fromEntries(results.filter(([, reason]) => reason)),
  );
};
