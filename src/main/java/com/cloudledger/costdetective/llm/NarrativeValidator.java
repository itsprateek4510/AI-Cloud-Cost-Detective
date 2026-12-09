package com.cloudledger.costdetective.llm;

import java.util.regex.Pattern;

/**
 * Rejects generated prose that contains numeric claims, currency or resource
 * identifiers. All figures are owned by the application, never by the model.
 */
public final class NarrativeValidator {

    private static final Pattern ALLOWED_SERVICES = Pattern.compile("\\b(?:EC2|S3|IPv4)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER_WORDS = Pattern.compile(
            "\\b(zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|"
                    + "seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|"
                    + "thousand|million|billion|trillion|dozen|first|second|third|half|quarter|dollars?|cents?|usd|"
                    + "eur|gbp|euros?|rupees?|yen|percent)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESOURCE_REFERENCE = Pattern.compile(
            "\\b(?:arn:|vol-|i-|eipalloc-|nat-|snap-|subnet-|vpc-|sg-|ami-|https?://)", Pattern.CASE_INSENSITIVE);

    private NarrativeValidator() {
    }

    public static String requireNarrative(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Prose is required");
        }
        String stripped = value.strip();
        if (stripped.isEmpty() || value.length() > 2000) {
            throw new IllegalArgumentException("Prose must be between 1 and 2000 characters");
        }
        String withoutServices = ALLOWED_SERVICES.matcher(value).replaceAll("");
        for (int index = 0; index < withoutServices.length(); ) {
            int codePoint = withoutServices.codePointAt(index);
            int type = Character.getType(codePoint);
            if (Character.isDigit(codePoint) || type == Character.DECIMAL_DIGIT_NUMBER
                    || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER
                    || type == Character.CURRENCY_SYMBOL) {
                throw new IllegalArgumentException(
                        "Prose must not contain numeric claims, currency amounts or resource identifiers");
            }
            index += Character.charCount(codePoint);
        }
        if (NUMBER_WORDS.matcher(withoutServices).find() || RESOURCE_REFERENCE.matcher(value).find()) {
            throw new IllegalArgumentException(
                    "Prose must not contain numeric claims, currency amounts or resource identifiers");
        }
        return stripped;
    }
}
