package org.openelisglobal.common.provider.validation;

import java.time.Clock;
import java.time.LocalDate;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.service.AccessionService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.util.AccessionNumberUtil;
import org.openelisglobal.spring.util.SpringContext;

/**
 * Lab numbers in the CUSTOM format: the shape is the template an administrator
 * set on Lab Number Management, such as {@code {PREFIX}-{YYYY}-{SEQ:5}}, and
 * {@code {PREFIX}} is the lab number prefix from the same page.
 *
 * <p>
 * The sequence is counted in {@code accession_number_info} under the template
 * filled in for the date (see {@link LabNumberTemplateEngine#sequenceKey}), so
 * a template with a year starts again from one each year.
 */
public class TemplateAccessionValidator implements IAccessionNumberGenerator {

    private final SampleService sampleService;
    private final AccessionService accessionService;
    private final Supplier<String> template;
    private final Supplier<String> prefix;
    private final BooleanSupplier strictValidation;
    private final Clock clock;

    public TemplateAccessionValidator() {
        this(SpringContext.getBean(SampleService.class), SpringContext.getBean(AccessionService.class),
                () -> ConfigurationProperties.getInstance().getPropertyValue(Property.LAB_NUMBER_TEMPLATE),
                () -> ConfigurationProperties.getInstance().getPropertyValue(Property.ALPHANUM_ACCESSION_PREFIX),
                () -> Boolean.valueOf(
                        ConfigurationProperties.getInstance().getPropertyValue(Property.ACCESSION_NUMBER_VALIDATE)),
                Clock.systemDefaultZone());
    }

    TemplateAccessionValidator(SampleService sampleService, AccessionService accessionService,
            Supplier<String> template, Supplier<String> prefix, BooleanSupplier strictValidation, Clock clock) {
        this.sampleService = sampleService;
        this.accessionService = accessionService;
        this.template = template;
        this.prefix = prefix;
        this.strictValidation = strictValidation;
        this.clock = clock;
    }

    @Override
    public boolean needProgramCode() {
        return false;
    }

    @Override
    public ValidationResults validFormat(String accessionNumber, boolean checkDate) {
        if (!strictValidation.getAsBoolean()) {
            return AccessionNumberUtil.containsBlackListCharacters(accessionNumber) ? ValidationResults.FORMAT_FAIL
                    : ValidationResults.SUCCESS;
        }
        if (accessionNumber == null) {
            return ValidationResults.FORMAT_FAIL;
        }
        if (accessionNumber.length() != getMaxAccessionLength()) {
            return ValidationResults.LENGTH_FAIL;
        }
        if (!LabNumberTemplateEngine.toRegex(template(), prefix()).matcher(accessionNumber).matches()) {
            return ValidationResults.FORMAT_FAIL;
        }
        if (checkDate
                && !LabNumberTemplateEngine.toRegex(template(), prefix(), today()).matcher(accessionNumber).matches()) {
            return ValidationResults.YEAR_FAIL;
        }
        return ValidationResults.SUCCESS;
    }

    @Override
    public String getInvalidMessage(ValidationResults results) {
        switch (results) {
        case LENGTH_FAIL:
            return MessageUtil.getMessage("sample.entry.invalid.accession.number.length");
        case USED_FAIL:
            return MessageUtil.getMessage("sample.entry.invalid.accession.number.suggestion") + " "
                    + getNextAvailableAccessionNumber(null, false);
        case YEAR_FAIL:
        case FORMAT_FAIL:
            return getInvalidFormatMessage(results);
        default:
            return MessageUtil.getMessage("sample.entry.invalid.accession.number");
        }
    }

    @Override
    public String getInvalidFormatMessage(ValidationResults results) {
        return MessageUtil.getMessage("sample.entry.invalid.accession.number.format.corrected",
                new String[] { template(), example() });
    }

    /**
     * The next number in the sequence for today. Reserving takes it from the
     * counter; otherwise the counter is left as it is and the first number not yet
     * used is returned.
     *
     * @throws IllegalArgumentException when the sequence has run past the digits
     *                                  the template gives it
     */
    @Override
    public String getNextAvailableAccessionNumber(String programCode, boolean reserve) {
        String key = LabNumberTemplateEngine.sequenceKey(template(), prefix(), today());
        String next;
        if (reserve) {
            do {
                next = format(accessionService.getNextNumberIncrement(key, AccessionFormat.CUSTOM));
            } while (accessionNumberIsUsed(next, null));
        } else {
            long seq = accessionService.getNextNumberNoIncrement(key, AccessionFormat.CUSTOM);
            next = format(seq);
            while (accessionNumberIsUsed(next, null)) {
                next = format(++seq);
            }
        }
        return next;
    }

    @Override
    public String getNextAccessionNumber(String programCode, boolean reserve) {
        return getNextAvailableAccessionNumber(programCode, reserve);
    }

    @Override
    public int getMaxAccessionLength() {
        return example().length();
    }

    @Override
    public int getMinAccessionLength() {
        return getMaxAccessionLength();
    }

    @Override
    public boolean accessionNumberIsUsed(String accessionNumber, String recordType) {
        return sampleService.getSampleByAccessionNumber(accessionNumber) != null;
    }

    @Override
    public ValidationResults checkAccessionNumberValidity(String accessionNumber, String recordType, String isRequired,
            String projectFormName) {
        ValidationResults results = validFormat(accessionNumber, true);
        if (results == ValidationResults.SUCCESS && accessionNumberIsUsed(accessionNumber, null)) {
            results = ValidationResults.USED_FAIL;
        }
        return results;
    }

    /**
     * No part of the number stays the same: the prefix can sit anywhere in the
     * template and the date parts change.
     */
    @Override
    public int getInvarientLength() {
        return 0;
    }

    @Override
    public int getChangeableLength() {
        return getMaxAccessionLength();
    }

    /**
     * There is no single leading prefix, as {@code {PREFIX}} can sit anywhere in
     * the template.
     */
    @Override
    public String getPrefix() {
        return null;
    }

    private String format(long seq) {
        return LabNumberTemplateEngine.generate(template(), seq, prefix(), today());
    }

    private String example() {
        return format(1);
    }

    /**
     * @throws IllegalStateException when the stored template is not valid
     */
    private String template() {
        String value = template.get();
        String error = LabNumberTemplateEngine.validateTemplate(value);
        if (error != null) {
            throw new IllegalStateException("The CUSTOM lab number template \"" + value + "\" is invalid: " + error);
        }
        return value;
    }

    private String prefix() {
        String value = prefix.get();
        return value == null ? "" : value;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
