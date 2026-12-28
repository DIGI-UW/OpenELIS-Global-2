/**
 * A QC sample (blank, field duplicate, control) points at its parent by the
 * parent's position in the order's sample list (qcMetadata.parentSampleIndex).
 */

const parentOf = (sample) => sample?.qcMetadata?.parentSampleIndex;

/**
 * The list without the sample at `index`. QC samples after it keep pointing at
 * the same parent, and the QC samples of the removed sample go with it: they
 * are listed under it and have nothing left to be compared with.
 */
export const withoutSample = (samples, index) =>
  samples
    .filter((sample, i) => i !== index && parentOf(sample) !== index)
    .map((sample) => {
      const parent = parentOf(sample);
      return parent != null && parent > index
        ? {
            ...sample,
            qcMetadata: { ...sample.qcMetadata, parentSampleIndex: parent - 1 },
          }
        : sample;
    });

/**
 * The parent's position among the samples the save sends, which are only the
 * ones with a sample type; null when the parent is not sent.
 */
export const sentParentIndex = (samples, parentIndex) => {
  if (parentIndex == null || !samples[parentIndex]?.sampleTypeId) {
    return null;
  }
  return samples.slice(0, parentIndex).filter((sample) => sample.sampleTypeId)
    .length;
};
