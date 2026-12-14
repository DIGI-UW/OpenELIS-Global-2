import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  forgetRequester,
  holdsRequester,
  readRememberedRequester,
  rememberRequester,
} from "./rememberedRequester";

describe("remembered site and requester", () => {
  beforeEach(() => {
    window.localStorage.clear();
  });

  it("carries only the site and requester fields that are set", () => {
    rememberRequester({
      referringSiteId: "7",
      referringSiteName: "Kisumu Clinic",
      providerPersonId: "31",
      providerEmail: "",
      labNo: "LAB-1",
      patientPK: "99",
    });

    expect(readRememberedRequester()).toEqual({
      referringSiteId: "7",
      referringSiteName: "Kisumu Clinic",
      providerPersonId: "31",
    });
  });

  it("carries the requestor of an environmental or vector order", () => {
    rememberRequester(
      {
        referringSiteId: "12",
        requestorPersonId: "55",
        requestorFirstName: "Amina",
        requestorLastName: "Wanjiru",
        requestorEmail: "amina@example.org",
        requestorPhone: "",
      },
      "environmental",
    );

    expect(readRememberedRequester("vector")).toEqual({
      referringSiteId: "12",
      requestorPersonId: "55",
      requestorFirstName: "Amina",
      requestorLastName: "Wanjiru",
      requestorEmail: "amina@example.org",
    });
  });

  it("gives each lane the requester its form shows, and keeps the other lane's", () => {
    rememberRequester(
      {
        referringSiteId: "7",
        providerPersonId: "31",
        providerLastName: "Okello",
      },
      "clinical",
    );
    rememberRequester(
      { referringSiteId: "12", requestorPersonId: "55" },
      "environmental",
    );

    expect(readRememberedRequester("clinical")).toEqual({
      referringSiteId: "12",
      providerPersonId: "31",
      providerLastName: "Okello",
    });
    expect(readRememberedRequester("environmental")).toEqual({
      referringSiteId: "12",
      requestorPersonId: "55",
    });
  });

  it("tells an order that names a site or its lane's requester from one that names none", () => {
    expect(holdsRequester({ requestorLastName: "Walkvector" }, "vector")).toBe(
      true,
    );
    expect(holdsRequester({ providerPersonId: "31" }, "clinical")).toBe(true);
    expect(holdsRequester({ referringSiteId: "7" }, "environmental")).toBe(
      true,
    );
    expect(holdsRequester({ providerPersonId: "31" }, "vector")).toBe(false);
    expect(
      holdsRequester({ providerFirstName: "", labNo: "LAB-1" }, "clinical"),
    ).toBe(false);
    expect(holdsRequester(undefined, "clinical")).toBe(false);
  });

  it("remembers nothing when no site or requester was chosen", () => {
    rememberRequester({ labNo: "LAB-1" });
    expect(readRememberedRequester()).toBeNull();
  });

  it("forgets on request", () => {
    rememberRequester({ referringSiteId: "7" });
    forgetRequester();
    expect(readRememberedRequester()).toBeNull();
  });

  it("survives a browser that refuses storage", () => {
    const getItem = vi
      .spyOn(Storage.prototype, "getItem")
      .mockImplementation(() => {
        throw new Error("denied");
      });
    const setItem = vi
      .spyOn(Storage.prototype, "setItem")
      .mockImplementation(() => {
        throw new Error("denied");
      });

    expect(() => rememberRequester({ referringSiteId: "7" })).not.toThrow();
    expect(readRememberedRequester()).toBeNull();

    getItem.mockRestore();
    setItem.mockRestore();
  });
});
