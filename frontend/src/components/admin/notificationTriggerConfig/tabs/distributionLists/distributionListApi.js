import {
  postToOpenElisServerFullResponse,
  putToOpenElisServerFullResponse,
} from "../../../../utils/Utils";

export const LISTS_URL = "/rest/notification/distribution-lists";

/**
 * Sends a JSON body and hands back the status and the parsed answer, so a
 * refusal's field and message key reach the form that must show them.
 */
export const sendJson = (method, url, body, onDone) => {
  const send =
    method === "POST"
      ? postToOpenElisServerFullResponse
      : putToOpenElisServerFullResponse;
  send(url, JSON.stringify(body), async (response) => {
    const status = response ? response.status : 0;
    let parsed = null;
    if (response) {
      try {
        parsed = await response.json();
      } catch {
        parsed = null;
      }
    }
    onDone(status, parsed);
  });
};

/**
 * The field and text a refused save names: a 400 with a message key, or the
 * 409 for a name another list has. Anything else is not a field's fault.
 */
export const fieldRefusal = (status, body, intl) => {
  if (!body || !body.messageKey || !body.field) {
    return null;
  }
  if (status !== 400 && !(status === 409 && body.conflict === "nameTaken")) {
    return null;
  }
  return {
    field: body.field,
    text: intl.formatMessage({ id: body.messageKey }, body.messageArgs || {}),
  };
};

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE_CHARACTERS = /^\+?[0-9 ()-]+$/;

export const isEmail = (value) => EMAIL.test(value);

/** Mirrors the server: 6 to 15 digits, optionally +, spaces, brackets, dashes. */
export const isPhone = (value) => {
  const digits = value.replace(/\D/g, "").length;
  return PHONE_CHARACTERS.test(value) && digits >= 6 && digits <= 15;
};

/** The full body of a list, as PUT replaces it, with any changes applied. */
export const listBody = (list, changes = {}) => ({
  version: list.version,
  name: list.name,
  description: list.description || "",
  mayReceiveIdentifiers: !!list.mayReceiveIdentifiers,
  active: !!list.active,
  ...changes,
});

/** The full body of a member, as PUT replaces it, with any changes applied. */
export const memberBody = (member, changes = {}) => ({
  version: member.version,
  name: member.name,
  email: member.email || "",
  phone: member.phone || "",
  active: !!member.active,
  ...changes,
});
