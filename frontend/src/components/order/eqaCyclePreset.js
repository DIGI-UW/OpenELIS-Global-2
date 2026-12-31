import { getFromOpenElisServer } from "../utils/Utils";
import { formatIsoDateForBackend } from "./dateUtils";

const getList = (endPoint) =>
  new Promise((resolve) =>
    getFromOpenElisServer(endPoint, (data) =>
      resolve(Array.isArray(data) ? data : []),
    ),
  );

/**
 * The EQA order fields for a cycle named by the link that opened the order
 * (My Cycles, "Receive panel"): the active scheme enrollment whose open
 * cycles include it, the cycle, and its deadline. Resolves null when no
 * active enrollment has that cycle open, so the user chooses as usual.
 */
export const eqaFieldsForCycle = async (cycleId, dateLocale) => {
  if (!cycleId) {
    return null;
  }
  const enrollments = await getList("/rest/eqa/my-programs?active=true");
  for (const enrollment of enrollments) {
    const cycles = await getList(
      `/rest/eqa/my-programs/${encodeURIComponent(enrollment.id)}/open-cycles`,
    );
    const cycle = cycles.find(
      (candidate) => String(candidate.id) === String(cycleId),
    );
    if (cycle) {
      return {
        eqaProgramId: String(enrollment.id),
        eqaCycleId: String(cycle.id),
        ...(cycle.deadline
          ? { eqaDeadline: formatIsoDateForBackend(cycle.deadline, dateLocale) }
          : {}),
      };
    }
  }
  return null;
};
