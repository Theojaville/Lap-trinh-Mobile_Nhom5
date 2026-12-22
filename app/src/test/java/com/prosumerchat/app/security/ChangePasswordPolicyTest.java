package com.prosumerchat.app.security;

import static org.junit.Assert.assertEquals;

import com.prosumerchat.app.security.ChangePasswordPolicy.FailureReason;
import com.prosumerchat.app.security.ChangePasswordPolicy.InputError;

import org.junit.Test;

public class ChangePasswordPolicyTest {

    private static final String CURRENT = "OldPass#1";
    private static final String STRONG = "NewPass#2";

    @Test
    public void validate_acceptsStrongDifferentMatchingPassword() {
        assertEquals(InputError.NONE, ChangePasswordPolicy.validate(CURRENT, STRONG, STRONG));
    }

    @Test
    public void validate_requiresCurrentPassword() {
        assertEquals(InputError.CURRENT_EMPTY, ChangePasswordPolicy.validate("", STRONG, STRONG));
        assertEquals(InputError.CURRENT_EMPTY, ChangePasswordPolicy.validate(null, STRONG, STRONG));
    }

    @Test
    public void validate_rejectsWeakNewPassword() {
        assertEquals(InputError.NEW_INVALID, ChangePasswordPolicy.validate(CURRENT, "Sh1!", "Sh1!"));
        assertEquals(InputError.NEW_INVALID, ChangePasswordPolicy.validate(CURRENT, "alllowercase1!", "alllowercase1!"));
        assertEquals(InputError.NEW_INVALID, ChangePasswordPolicy.validate(CURRENT, "NoDigits!!", "NoDigits!!"));
        assertEquals(InputError.NEW_INVALID, ChangePasswordPolicy.validate(CURRENT, null, null));
    }

    @Test
    public void validate_rejectsSameAsCurrentBeforeMismatch() {
        assertEquals(InputError.SAME_AS_CURRENT, ChangePasswordPolicy.validate(CURRENT, CURRENT, "other"));
    }

    @Test
    public void validate_rejectsConfirmMismatch() {
        assertEquals(InputError.CONFIRM_MISMATCH, ChangePasswordPolicy.validate(CURRENT, STRONG, STRONG + "x"));
        assertEquals(InputError.CONFIRM_MISMATCH, ChangePasswordPolicy.validate(CURRENT, STRONG, null));
    }

    @Test
    public void classify_mapsFirebaseCodes() {
        assertEquals(FailureReason.WRONG_CURRENT_PASSWORD,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_WRONG_PASSWORD", false));
        assertEquals(FailureReason.WRONG_CURRENT_PASSWORD,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_INVALID_CREDENTIAL", false));
        assertEquals(FailureReason.TOO_MANY_REQUESTS,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_TOO_MANY_REQUESTS", false));
        assertEquals(FailureReason.WEAK_PASSWORD,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_WEAK_PASSWORD", false));
        assertEquals(FailureReason.REQUIRES_RECENT_LOGIN,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_REQUIRES_RECENT_LOGIN", false));
        assertEquals(FailureReason.NETWORK,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_NETWORK_REQUEST_FAILED", false));
        assertEquals(FailureReason.UNKNOWN,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_SOMETHING_NEW", false));
        assertEquals(FailureReason.UNKNOWN,
                ChangePasswordPolicy.classifyFirebaseError(null, false));
    }

    @Test
    public void classify_networkFlagWins() {
        assertEquals(FailureReason.NETWORK,
                ChangePasswordPolicy.classifyFirebaseError("ERROR_WRONG_PASSWORD", true));
    }

    @Test
    public void parseReason_roundTripsAndFallsBack() {
        for (FailureReason reason : FailureReason.values()) {
            assertEquals(reason, ChangePasswordPolicy.parseReason(reason.name()));
        }
        assertEquals(FailureReason.UNKNOWN, ChangePasswordPolicy.parseReason("REAUTH_FAILED"));
        assertEquals(FailureReason.UNKNOWN, ChangePasswordPolicy.parseReason(null));
    }
}
