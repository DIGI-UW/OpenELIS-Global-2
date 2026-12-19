import { createIntl } from "react-intl";
import { afterEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import {
  deleteFromOpenElisServer,
  fetchFromOpenElisServer,
  getFromOpenElisServer,
  labNumberForSearch,
  parseIsoDate,
  postToOpenElisServerJsonResponse,
  putToOpenElisServer,
  putToOpenElisServerFullResponse,
  putToOpenElisServerJsonResponse,
  resolveApiErrorMessage,
} from "./Utils";

const settlePromiseChain = async () => {
  await new Promise((resolve) => setTimeout(resolve, 0));
};

describe("getFromOpenElisServer", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("silently ignores a failed fetch when its caller has already aborted it", async () => {
    let rejectFetch: (reason: Error) => void = () => undefined;
    const fetchPromise = new Promise<Response>((_resolve, reject) => {
      rejectFetch = reject;
    });
    const fetchMock = vi.fn().mockReturnValue(fetchPromise);
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => undefined);
    const callback = vi.fn();
    const controller = new AbortController();
    vi.stubGlobal("fetch", fetchMock);

    getFromOpenElisServer("/rest/analyzer-types", callback, controller.signal);
    controller.abort();
    rejectFetch(new TypeError("Failed to fetch"));
    await fetchPromise.catch(() => undefined);
    await settlePromiseChain();

    expect(fetchMock).toHaveBeenCalledWith(
      expect.stringContaining("/rest/analyzer-types"),
      expect.objectContaining({ signal: controller.signal }),
    );
    expect(consoleError).not.toHaveBeenCalled();
    expect(callback).not.toHaveBeenCalled();
  });

  it("treats an error status as a failure, not as data (OGC-1222)", async () => {
    // Spring answers a 500 with a JSON body. Passing that body to the caller
    // as if it were data is what turned a dead program id into a blank page.
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => undefined);
    const json = vi.fn();
    const callback = vi.fn();
    const fetchPromise = Promise.resolve({
      ok: false,
      status: 500,
      headers: { get: () => "application/json" },
      json,
    } as unknown as Response);
    vi.stubGlobal("fetch", vi.fn().mockReturnValue(fetchPromise));

    getFromOpenElisServer("/rest/user-programs", callback);
    await settlePromiseChain();

    expect(callback).toHaveBeenCalledWith(undefined);
    expect(json).not.toHaveBeenCalled();
    expect(consoleError).toHaveBeenCalled();
  });

  it("still reports a real network failure and completes with undefined", async () => {
    let rejectFetch: (reason: Error) => void = () => undefined;
    const fetchPromise = new Promise<Response>((_resolve, reject) => {
      rejectFetch = reject;
    });
    const error = new TypeError("Failed to fetch");
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => undefined);
    const callback = vi.fn();
    vi.stubGlobal("fetch", vi.fn().mockReturnValue(fetchPromise));

    getFromOpenElisServer("/rest/analyzer-types", callback);
    rejectFetch(error);
    await fetchPromise.catch(() => undefined);
    await settlePromiseChain();

    expect(consoleError).toHaveBeenCalledWith(error);
    expect(callback).toHaveBeenCalledOnce();
    expect(callback).toHaveBeenCalledWith(undefined);
  });
});

describe("fetchFromOpenElisServer", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("returns JSON and forwards the session, locale and cancellation signal", async () => {
    const controller = new AbortController();
    const payload = { activeTestList: [] };
    vi.spyOn(Storage.prototype, "getItem").mockImplementation((key) =>
      key === "locale" ? "fr" : null,
    );
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      headers: new Headers({
        "content-type": "application/json; charset=utf-8",
      }),
      json: async () => payload,
    });
    vi.stubGlobal("fetch", fetchMock);
    await expect(
      fetchFromOpenElisServer("/rest/TestActivation", controller.signal),
    ).resolves.toEqual(payload);
    expect(fetchMock).toHaveBeenCalledWith(
      expect.stringContaining("/rest/TestActivation"),
      expect.objectContaining({
        credentials: "include",
        method: "GET",
        signal: controller.signal,
        headers: { "Accept-Language": "fr" },
      }),
    );
  });

  it("rejects an HTML login page returned with HTTP 200", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: true,
        headers: new Headers({ "content-type": "text/html" }),
      }),
    );
    await expect(
      fetchFromOpenElisServer("/rest/TestActivation"),
    ).rejects.toThrow("Expected a JSON response");
  });

  it("rejects an HTTP error response even when it has a JSON body", async () => {
    const json = vi.fn();
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: false,
        status: 500,
        headers: new Headers({ "content-type": "application/json" }),
        json,
      }),
    );

    await expect(
      fetchFromOpenElisServer("/rest/TestActivation"),
    ).rejects.toThrow("Request failed (500): /rest/TestActivation");
    expect(json).not.toHaveBeenCalled();
  });

  it("names the HTTP status on the rejection, so a caller can read 404 as none on file", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: false,
        status: 404,
        headers: new Headers({ "content-type": "application/json" }),
      }),
    );

    await expect(
      fetchFromOpenElisServer("/rest/eqa/cycles/31/receipt"),
    ).rejects.toMatchObject({ status: 404 });
  });
});

describe("labNumberForSearch", () => {
  it("drops a numeric analysis suffix and keeps every other accession whole", () => {
    expect(labNumberForSearch("DEV01260000000001-2")).toBe("DEV01260000000001");
    expect(labNumberForSearch(" DEV01260000000001 ")).toBe("DEV01260000000001");
    expect(labNumberForSearch("IH-2-01")).toBe("IH-2-01");
    expect(labNumberForSearch("HARN-QS7-2026-00001")).toBe(
      "HARN-QS7-2026-00001",
    );
    expect(labNumberForSearch(undefined)).toBe("");
  });

  it("keeps the dash of a dashed accession format such as YEARNUM_DASH_SEVEN", () => {
    expect(labNumberForSearch("26-0000001")).toBe("26-0000001");
    expect(labNumberForSearch("26-0000001-2")).toBe("26-0000001");
    expect(labNumberForSearch("26-0000001-12")).toBe("26-0000001");
  });
});

// Review of #4474: flatpickr's parser read a typed 10/20/2026 as 1 January of
// the current year, and that date was saved without a warning.
describe("parseIsoDate", () => {
  it("reads a real yyyy-MM-dd as that local date", () => {
    const date = parseIsoDate("2026-12-24");
    expect(date).toBeInstanceOf(Date);
    expect(
      date && [date.getFullYear(), date.getMonth(), date.getDate()],
    ).toEqual([2026, 11, 24]);
  });

  it("refuses text in any other shape", () => {
    ["10/20/2026", "2026-1-5", "24-12-2026", "", "tomorrow"].forEach((text) =>
      expect(parseIsoDate(text)).toBe(false),
    );
  });

  it("refuses a day the month does not have", () => {
    expect(parseIsoDate("2026-02-30")).toBe(false);
    expect(parseIsoDate("2026-13-01")).toBe(false);
  });
});

describe("a write answered by a login page is a failure, not a save (OGC-1461)", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  const answer = (over: Record<string, unknown>) =>
    vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      redirected: false,
      url: "https://lims/api/OpenELIS-Global/rest/thing",
      headers: { get: () => null },
      ...over,
    } as unknown as Response);

  const loginPage = () =>
    answer({ headers: { get: () => "text/html;charset=UTF-8" } });

  it("a status-only PUT reports a 200 login page as an ended session", async () => {
    vi.stubGlobal("fetch", loginPage());
    const callback = vi.fn();

    putToOpenElisServer("/rest/thing", "{}", callback);
    await settlePromiseChain();

    expect(callback).toHaveBeenCalledWith(401);
  });

  it("a PUT redirected to the login page is an ended session too", async () => {
    vi.stubGlobal(
      "fetch",
      answer({
        redirected: true,
        url: "https://lims/api/OpenELIS-Global/LoginPage",
      }),
    );
    const callback = vi.fn();

    putToOpenElisServer("/rest/thing", "{}", callback);
    await settlePromiseChain();

    expect(callback).toHaveBeenCalledWith(401);
  });

  it("a real save (JSON or empty body) still reports 200", async () => {
    vi.stubGlobal(
      "fetch",
      answer({ headers: { get: () => "application/json" } }),
    );
    const json = vi.fn();
    putToOpenElisServer("/rest/thing", "{}", json);
    await settlePromiseChain();
    expect(json).toHaveBeenCalledWith(200);

    vi.stubGlobal("fetch", answer({}));
    const empty = vi.fn();
    putToOpenElisServer("/rest/thing", "{}", empty);
    await settlePromiseChain();
    expect(empty).toHaveBeenCalledWith(200);
  });

  it("a DELETE answered by a login page is an ended session", async () => {
    vi.stubGlobal("fetch", loginPage());
    const callback = vi.fn();

    deleteFromOpenElisServer("/rest/thing", callback);
    await settlePromiseChain();

    expect(callback).toHaveBeenCalledWith(401);
  });

  it("a full-response PUT hands back a 401 response for a login page", async () => {
    vi.stubGlobal("fetch", loginPage());
    const callback = vi.fn();

    putToOpenElisServerFullResponse("/rest/thing", "{}", callback);
    await settlePromiseChain();

    const response = callback.mock.calls[0][0] as Response;
    expect(response.ok).toBe(false);
    expect(response.status).toBe(401);
  });
});

describe("a JSON write answered by a 2xx with no body is a success (OGC-1640)", () => {
  // A 201 or 204 from `.build()` has no body; parsing it as JSON used to fail
  // and reach the caller as { error, status: 0 }, the network-error shape.
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  const answer = (status: number, body: string) =>
    vi.fn().mockResolvedValue({
      ok: status < 400,
      status,
      statusText: "",
      redirected: false,
      url: "https://lims/api/OpenELIS-Global/rest/thing",
      headers: { get: () => "application/json" },
      text: () => Promise.resolve(body),
      json: () =>
        body
          ? Promise.resolve(JSON.parse(body))
          : Promise.reject(new SyntaxError("empty")),
    } as unknown as Response);

  it("an empty 201 answers an empty object from a POST", async () => {
    vi.stubGlobal("fetch", answer(201, ""));
    const callback = vi.fn();
    postToOpenElisServerJsonResponse("/rest/thing", "{}", callback);
    await settlePromiseChain();
    expect(callback).toHaveBeenCalledWith({}, undefined);
  });

  it("an empty 204 answers an empty object from a PUT, and a refusal keeps its status", async () => {
    vi.stubGlobal("fetch", answer(204, ""));
    const saved = vi.fn();
    putToOpenElisServerJsonResponse("/rest/thing", "{}", saved);
    await settlePromiseChain();
    expect(saved).toHaveBeenCalledWith({}, undefined);

    vi.stubGlobal("fetch", answer(409, ""));
    const refused = vi.fn();
    putToOpenElisServerJsonResponse("/rest/thing", "{}", refused);
    await settlePromiseChain();
    expect(refused.mock.calls[0][0]).toMatchObject({
      status: 409,
      statusCode: 409,
    });
  });

  it("a body is still parsed", async () => {
    vi.stubGlobal("fetch", answer(200, '{"id":"7"}'));
    const callback = vi.fn();
    postToOpenElisServerJsonResponse("/rest/thing", "{}", callback);
    await settlePromiseChain();
    expect(callback).toHaveBeenCalledWith({ id: "7" }, undefined);
  });
});

describe("resolveApiErrorMessage", () => {
  const intl = createIntl({ locale: "en", messages });

  it("shows a refused label quantity from its translation key, not the server's English text", () => {
    const totalRefusal = resolveApiErrorMessage(
      intl,
      {
        error: "Print job exceeds the total limit of 1000 labels",
        messageKey: "barcode.label.error.batch.limit",
        messageArgs: { max: 1000 },
      },
      "server.error.msg",
    );
    const singleRefusal = resolveApiErrorMessage(
      intl,
      {
        error: "Label quantity exceeds the request safety limit of 100",
        messageKey: "barcode.label.error.quantity.limit",
        messageArgs: { max: 100 },
      },
      "server.error.msg",
    );

    expect(totalRefusal).toBe(
      "This print job has more than 1000 labels. Print fewer labels at a time.",
    );
    expect(singleRefusal).toBe("Each label quantity can be at most 100.");
  });

  it("shows a request refused for markup in a field as a sentence, not its key (#2492)", () => {
    expect(
      resolveApiErrorMessage(
        intl,
        {
          error: "The request contains markup that is not allowed in a field.",
          messageKey: "error.request.markupNotAllowed",
        },
        "server.error.msg",
      ),
    ).toBe(
      "Nothing was saved: a field contains HTML or script markup, which is not allowed. Remove it and try again.",
    );
  });
});
