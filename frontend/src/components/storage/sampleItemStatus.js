/**
 * How the storage pages show a sample item's status. The server sends one of
 * "active", "disposed", "cancelled" or "rejected" (SampleItemStorageStatus);
 * anything else reads as active.
 */
const STATUSES = {
  active: { tagType: "green", id: "label.active", defaultMessage: "Active" },
  disposed: {
    tagType: "red",
    id: "storage.status.disposed",
    defaultMessage: "Disposed",
  },
  cancelled: {
    tagType: "gray",
    id: "storage.status.cancelled",
    defaultMessage: "Cancelled",
  },
  rejected: {
    tagType: "magenta",
    id: "storage.status.rejected",
    defaultMessage: "Rejected",
  },
};

export const sampleItemStatus = (status) =>
  STATUSES[String(status || "").toLowerCase()] || STATUSES.active;

export const sampleItemStatusLabel = (status, intl) => {
  const { id, defaultMessage } = sampleItemStatus(status);
  return intl.formatMessage({ id, defaultMessage });
};
