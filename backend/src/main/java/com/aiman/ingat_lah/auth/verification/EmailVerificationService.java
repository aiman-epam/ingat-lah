package com.aiman.ingat_lah.auth.verification;

import com.aiman.ingat_lah.user.UserResponse;

public interface EmailVerificationService {

    /** What a sign-up did to an account that was waiting for its link. */
    enum PendingOutcome {
        /** No account is waiting for this email: it is free, or taken and verified. */
        NONE,
        /** The name and password were replaced, the old link stopped working, and a new link was sent. */
        REPLACED,
        /** Five mails went to this address in the last hour. Nothing was changed: not the password, not the link. */
        CAPPED
    }

    /**
     * Gives the user a link and emails it, unless the mail cap or the gap since the last mail says no: then nothing
     * happens. The mail goes out on another thread, so the caller takes the same time whether or not there is a mail
     * to send. A failure to send is logged and never thrown: the answer to the caller must not depend on it.
     */
    void sendLink(UserResponse user);

    /**
     * A sign-up for an email that is waiting for its link. In one transaction, with the account locked: when the mail cap
     * allows, the name and password are replaced (the last registration wins), the old link is replaced by a new one, and
     * it is mailed. When the cap is reached, nothing is changed. The old link must die with the old password, or it
     * would verify an account with a password its owner did not set.
     */
    PendingOutcome replacePendingRegistration(String email, String fullName, String passwordHash);

    /**
     * Sends a new link to the account with this email if it exists and is not verified. Does nothing otherwise, and
     * says nothing about which case it was.
     */
    void resend(String email);

    /**
     * Uses the link: the email counts as verified, and the link is gone. The password must be the one the account holds
     * now, so a link mailed for someone else's sign-up cannot verify an account with their password.
     *
     * @throws com.aiman.ingat_lah.common.exception.ResourceNotFoundException (404) for a link that is unknown, expired
     *                                                                         or used, or a password that does not match, all the same
     */
    void verify(String token, String password);

    /** Deletes expired links. Returns how many. */
    int purgeExpired();
}
