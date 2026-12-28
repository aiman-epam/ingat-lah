package com.aiman.ingat_lah.auth.verification;

import com.aiman.ingat_lah.user.UserResponse;

public interface EmailVerificationService {

    /**
     * Gives the user a new link and emails it, unless one was sent within the cooldown. The mail goes out on another
     * thread, so the caller takes the same time whether or not there is a mail to send. A failure to send is logged
     * and never thrown: the answer to the caller must not depend on it.
     */
    void sendLink(UserResponse user);

    /**
     * Like {@link #sendLink}, for an account whose registration was just replaced (new password): the old link is
     * deleted and a new one is always sent, even inside the cooldown. Otherwise the link mailed for the first
     * registration would still verify an account that now holds someone else's password.
     */
    void sendReplacementLink(UserResponse user);

    /**
     * Sends a new link to the account with this email if it exists and is not verified. Does nothing otherwise, and
     * says nothing about which case it was.
     */
    void resend(String email);

    /**
     * Uses the link: the email counts as verified, and the link is gone.
     *
     * @throws com.aiman.ingat_lah.common.exception.ResourceNotFoundException (404) for a link that is unknown, expired
     *                                                                         or used, all the same
     */
    void verify(String token);

    /** Deletes expired links. Returns how many. */
    int purgeExpired();
}
