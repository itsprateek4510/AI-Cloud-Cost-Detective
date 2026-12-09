package com.cloudledger.costdetective.rules;

import software.amazon.awssdk.awscore.exception.AwsServiceException;

import java.util.Set;

public final class AwsErrors {

    private static final Set<String> ACCESS_DENIED_CODES = Set.of(
            "AccessDenied", "AccessDeniedException", "UnauthorizedOperation", "AuthorizationError");

    private AwsErrors() {
    }

    public static boolean isAccessDenied(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof AwsServiceException serviceException) {
                if (serviceException.statusCode() == 403) {
                    return true;
                }
                String code = serviceException.awsErrorDetails() == null
                        ? null : serviceException.awsErrorDetails().errorCode();
                if (code != null && ACCESS_DENIED_CODES.contains(code)) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    public static SkippedCheck toSkip(String ruleId, String region, String resourceId, Throwable error) {
        boolean denied = isAccessDenied(error);
        return new SkippedCheck(ruleId, region, resourceId,
                denied ? SkippedCheck.ACCESS_DENIED : SkippedCheck.AWS_ERROR,
                denied ? "AWS denied this check." : "AWS could not complete this check.");
    }
}
