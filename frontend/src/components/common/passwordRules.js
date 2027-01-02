// The server's rules, picked by the site setting "passwordRequirements"
// (PasswordValidationFactory).

// HaitiPasswordValidation: 7+ letters, digits, _ or *$#!, with at least one
// of *$#!.
const HAITI = {
  minLength: 7,
  isAllowed: (value) => /^(?=.*[*$#!])[A-Za-z0-9_*$#!]+$/.test(value),
  minLengthMessage: "validation.password.minLength",
  notAllowedMessage: "validation.password.specialChar",
  instructions: [
    "login.complexity.message.1",
    "login.complexity.message.2",
    "login.complexity.message.3",
    "login.complexity.message.4",
  ],
};

// MinnPasswordValidation: 8+ letters, digits, _ or %$#!, from at least three of
// lower case, upper case, digits and %$#!.
const MINN = {
  minLength: 8,
  isAllowed: (value) =>
    /^[A-Za-z0-9_%$#!]+$/.test(value) &&
    [/[a-z]/, /[A-Z]/, /[0-9]/, /[%$#!]/].filter((type) => type.test(value))
      .length >= 3,
  minLengthMessage: "validation.password.minn.minLength",
  notAllowedMessage: "validation.password.minn.characterTypes",
  instructions: [
    "login.complexity.minn.message.1",
    "login.complexity.minn.message.2",
    "login.complexity.minn.message.3",
  ],
};

/**
 * The rule the server applies on this site. Like the server, any value other
 * than HAITI or CDI means MINN, a blank or null one included. Until the
 * site's setting has loaded, the shipped one (CDI, same rule as HAITI) is used.
 */
export const passwordRuleFor = (configurationProperties) => {
  const setting = configurationProperties?.PasswordRequirments;
  if (setting === undefined) {
    return HAITI;
  }
  return ["HAITI", "CDI"].includes((setting ?? "").toUpperCase())
    ? HAITI
    : MINN;
};

export const isPasswordValid = (rule, value) =>
  value.length >= rule.minLength && rule.isAllowed(value);
