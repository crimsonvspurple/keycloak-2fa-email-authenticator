package com.mesutpiskin.keycloak.auth.email.ds;

import jakarta.ws.rs.core.Response;

import org.keycloak.authentication.AuthenticationFlowContext;
import org.keycloak.authentication.Authenticator;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;

import com.mesutpiskin.keycloak.auth.email.ds.login.DsLoginStats;

/**
 * Reset step after the email is known. Sends a code and a same-browser link, then the
 * built-in update-password page runs.
 */
public class DsResetCodeAuthenticator implements Authenticator {

    @Override
    public void authenticate(AuthenticationFlowContext context) {
        if (DsAuthCodes.magicMatches(context)) {
            context.success();
            return;
        }
        if (context.getAuthenticationSession().getAuthNote(DsAuthCodes.CODE_HASH) == null) {
            send(context);
            return;
        }
        context.challenge(form(context, null));
    }

    @Override
    public void action(AuthenticationFlowContext context) {
        // The link is a GET of the action URL, so Keycloak calls action(), not authenticate().
        if (DsAuthCodes.hasMagic(context)) {
            if (DsAuthCodes.magicMatches(context)) {
                context.success();
                return;
            }
            reportCodeRejected();
            context.challenge(form(context, "That link is no longer valid. Enter the code instead."));
            return;
        }
        if (!Turnstile.allows(
                context,
                DsAuthCodes.formValue(context, "cf-turnstile-response"),
                Turnstile.OTP)) {
            context.challenge(form(context, Turnstile.REJECTED));
            return;
        }
        if (DsAuthCodes.pressed(context, "resend")) {
            int wait = DsAuthCodes.resendWaitSeconds(context);
            if (wait > 0) {
                context.challenge(form(context, "You can email a new code in " + wait + " seconds."));
                return;
            }
            send(context);
            return;
        }
        String error = DsAuthCodes.rejectCode(context, DsAuthCodes.formValue(context, "code"));
        if (error == null) {
            DsAuthCodes.clear(context);
            context.success();
            return;
        }
        context.challenge(form(context, error));
    }

    private void send(AuthenticationFlowContext context) {
        boolean sent = DsAuthCodes.send(
                context,
                "password-reset",
                "Your " + DsAuthCodes.ACCOUNT_NAME + " password code",
                "Use this code to set a password on your " + DsAuthCodes.ACCOUNT_NAME
                        + ". If you did not ask for it, you can ignore this message.");
        context.challenge(form(context, sent ? null : "The code could not be sent. Try again in a moment."));
    }

    private Response form(AuthenticationFlowContext context, String error) {
        UserModel user = context.getUser();
        LoginFormsProvider provider = context.form()
                .setAttribute("dsEmail", user == null ? "" : user.getEmail())
                .setAttribute("dsResendWait", DsAuthCodes.resendWaitSeconds(context))
                .setAttribute("dsTurnstileSiteKey", Turnstile.siteKeyFor(context));
        if (error != null) {
            provider.setError(error);
        }
        return provider.createForm("ds-reset-code.ftl");
    }

    private static void reportCodeRejected() {
        try {
            DsLoginStats.emailCodeRejected();
        } catch (RuntimeException ignored) {
            // Stats must never change the reset page.
        }
    }

    @Override
    public boolean requiresUser() {
        return true;
    }

    @Override
    public boolean configuredFor(KeycloakSession session, RealmModel realm, UserModel user) {
        return user.getEmail() != null && !user.getEmail().isBlank();
    }

    @Override
    public void setRequiredActions(KeycloakSession session, RealmModel realm, UserModel user) {
    }

    @Override
    public void close() {
    }
}
