/**
 * The server's reason for refusing a threshold row (OGC-1682): its error, the
 * messages of the fields it refused, or its message. Null when it gave none.
 */
export const thresholdRowError = (response) => {
  if (!response || typeof response !== "object") {
    return null;
  }
  if (typeof response.error === "string" && response.error.trim()) {
    return response.error;
  }
  const fieldMessages =
    response.errors && typeof response.errors === "object"
      ? Object.values(response.errors).filter(
          (message) => typeof message === "string" && message.trim(),
        )
      : [];
  if (fieldMessages.length > 0) {
    return fieldMessages.join(" ");
  }
  if (typeof response.message === "string" && response.message.trim()) {
    return response.message;
  }
  return null;
};
