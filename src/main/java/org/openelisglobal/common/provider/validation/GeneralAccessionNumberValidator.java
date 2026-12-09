package org.openelisglobal.common.provider.validation;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.exception.LIMSInvalidConfigurationException;
import org.openelisglobal.sample.util.AccessionNumberUtil;

public class GeneralAccessionNumberValidator implements IAccessionNumberValidator {

    private List<IAccessionNumberValidator> activeValidators;

    public GeneralAccessionNumberValidator() throws LIMSInvalidConfigurationException {
        activeValidators = AccessionNumberUtil.getAllActiveAccessionNumberValidators();
    }

    @Override
    public boolean needProgramCode() {
        for (IAccessionNumberValidator activeValidator : activeValidators) {
            if (!activeValidator.needProgramCode()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ValidationResults validFormat(String accessionNumber, boolean checkDate) throws IllegalArgumentException {
        if (activeValidators.size() == 1) {
            return activeValidators.get(0).validFormat(accessionNumber, checkDate);
        }
        for (IAccessionNumberValidator activeValidator : activeValidators) {
            if (ValidationResults.SUCCESS.equals(activeValidator.validFormat(accessionNumber, checkDate))) {
                return ValidationResults.SUCCESS;
            }
        }
        return ValidationResults.GENERIC_FAIL;
    }

    @Override
    public String getInvalidMessage(ValidationResults results) {
        return joinMessages(activeValidators.stream().map(validator -> validator.getInvalidMessage(results))
                .collect(Collectors.toList()));
    }

    @Override
    public String getInvalidFormatMessage(ValidationResults results) {
        return joinMessages(activeValidators.stream().map(validator -> validator.getInvalidFormatMessage(results))
                .collect(Collectors.toList()));
    }

    /**
     * The explanations of the active numbering series, each said once. A series
     * whose explanation another series already gives in full (the generic "invalid
     * or in use" beside the main series' "... the next valid number is X") adds
     * nothing (OGC-1239).
     */
    static String joinMessages(List<String> messages) {
        List<String> said = messages.stream().filter(message -> !GenericValidator.isBlankOrNull(message)).distinct()
                .collect(Collectors.toList());
        StringBuilder totalMessage = new StringBuilder();
        for (String message : said) {
            boolean saidByAnother = said.stream().anyMatch(other -> !other.equals(message) && other.contains(message));
            if (!saidByAnother) {
                totalMessage.append(message);
                totalMessage.append("\n  \n");
            }
        }
        return totalMessage.toString();
    }

    @Override
    public int getMaxAccessionLength() {
        return Collections
                .max(activeValidators.stream().map(e -> e.getMaxAccessionLength()).collect(Collectors.toList()));
    }

    @Override
    public int getMinAccessionLength() {
        return Collections
                .min(activeValidators.stream().map(e -> e.getMinAccessionLength()).collect(Collectors.toList()));
    }

    @Override
    public boolean accessionNumberIsUsed(String accessionNumber, String recordType) {
        for (IAccessionNumberValidator activeValidator : activeValidators) {
            if (activeValidator.accessionNumberIsUsed(accessionNumber, recordType)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ValidationResults checkAccessionNumberValidity(String accessionNumber, String recordType, String isRequired,
            String projectFormName) {
        if (activeValidators.size() == 1) {
            return activeValidators.get(0).checkAccessionNumberValidity(accessionNumber, recordType, isRequired,
                    projectFormName);
        }
        for (IAccessionNumberValidator activeValidator : activeValidators) {
            if (ValidationResults.SUCCESS.equals(activeValidator.checkAccessionNumberValidity(accessionNumber,
                    recordType, isRequired, projectFormName))) {
                return ValidationResults.SUCCESS;
            }
        }
        return ValidationResults.GENERIC_FAIL;
    }

    @Override
    public int getInvarientLength() {
        if (activeValidators.size() == 1) {
            return activeValidators.get(0).getInvarientLength();
        }
        throw new UnsupportedOperationException(
                "GeneralAccessionNumberValidator cannot give an invariant length when multiple validators"
                        + " are active");
    }

    @Override
    public int getChangeableLength() {
        if (activeValidators.size() == 1) {
            return activeValidators.get(0).getChangeableLength();
        }
        throw new UnsupportedOperationException(
                "GeneralAccessionNumberValidator annot give a changeable length when multiple validators"
                        + " are active");
    }

    @Override
    public String getPrefix() {
        if (activeValidators.size() == 1) {
            return activeValidators.get(0).getPrefix();
        }
        throw new UnsupportedOperationException(
                "GeneralAccessionNumberValidator cannot give a prefix when multiple validators are active");
    }
}
