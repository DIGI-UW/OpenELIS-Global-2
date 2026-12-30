import { describe, expect, it } from "vitest";
import { waitForNotificationRequest } from "./waitForNotificationRequest";

describe("waitForNotificationRequest", () => {
  it("waits for the server callback", async () => {
    let complete;
    const request = waitForNotificationRequest((done) => {
      complete = done;
    });
    complete(204);
    await expect(request).resolves.toBeUndefined();
  });

  it.each([0, 401, 500])("rejects status %i", async (status) => {
    await expect(
      waitForNotificationRequest((done) => done(status)),
    ).rejects.toThrow(`status ${status}`);
  });
});
