import { beforeEach, describe, expect, it, vi } from "vitest";
import { getFromOpenElisServer } from "../../utils/Utils";
import { fetchPatientData } from "./searchService";

vi.mock("../../utils/Utils", () => ({ getFromOpenElisServer: vi.fn() }));

/** The parameters of every search request, read the way the server reads them. */
const requestedParams = () =>
  vi
    .mocked(getFromOpenElisServer)
    .mock.calls.map(([url]) =>
      Object.fromEntries(new URL(url, "http://localhost").searchParams),
    );

describe("fetchPatientData", () => {
  beforeEach(() => {
    vi.mocked(getFromOpenElisServer).mockReset();
    vi.mocked(getFromOpenElisServer).mockImplementation((_url, callback) =>
      callback(undefined),
    );
  });

  it.each(["TEST-002&x", "TEST-002#x", "TEST-002%41", "TEST+002"])(
    "searches for %s exactly as it was typed (#6145)",
    async (term) => {
      await fetchPatientData(term, vi.fn());

      expect(requestedParams()).toEqual([
        { firstName: term },
        { lastName: term },
        { dateOfBirth: term },
        { nationalID: term },
        { subjectNumber: term },
      ]);
    },
  );

  it("keeps the special characters of a first and a last name", async () => {
    await fetchPatientData("A&B C#D", vi.fn());

    expect(requestedParams()).toContainEqual({
      firstName: "A&B",
      lastName: "C#D",
    });
  });
});
