package com.sondurukedella.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

// Same loose check the frontend forms use (client and supplier dialogs). Blank passes because the
// field is optional; the services trim and store blanks as null.
public class OptionalEmailValidator implements ConstraintValidator<OptionalEmail, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        return EmailShape.withAnyAtSigns(value.strip());
    }
}
