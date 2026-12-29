export const safeInternalPath = (
  value: string | null | undefined,
  fallback: string | null = null,
): string | null => {
  if (!value || !value.startsWith("/")) {
    return fallback;
  }

  const internalOrigin = "https://openelis.invalid";
  try {
    const target = new URL(value, internalOrigin);
    return target.origin === internalOrigin
      ? `${target.pathname}${target.search}${target.hash}`
      : fallback;
  } catch {
    return fallback;
  }
};

/** Adds a query parameter to an address when the value is set. */
export const withQueryParam = (
  path: string,
  key: string,
  value: string | null | undefined,
): string =>
  value
    ? `${path}${path.includes("?") ? "&" : "?"}${encodeURIComponent(key)}=${encodeURIComponent(value)}`
    : path;
