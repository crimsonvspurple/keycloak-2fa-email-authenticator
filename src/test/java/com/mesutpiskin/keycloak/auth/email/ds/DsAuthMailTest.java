package com.mesutpiskin.keycloak.auth.email.ds;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsAuthMailTest {

    @Test
    void mailUsesARealLinkInsteadOfSlackMarkup() {
        String link = "https://auth.dobbersports.com/realms/ds/login-actions/authenticate?session_code=abc&client_id=gp-web&tab_id=tab&magic=token";
        DsAuthCodes.Mail mail = DsAuthCodes.mail(
                "Use this code to sign in.",
                "123456",
                link);

        assertTrue(mail.text().contains("\n" + link + "\n"));
        assertFalse(mail.text().contains("|Sign in"));
        assertTrue(mail.html().contains("href=\"https://auth.dobbersports.com/realms/ds/login-actions/authenticate?session_code=abc&amp;client_id=gp-web&amp;tab_id=tab&amp;magic=token\""));
        assertTrue(mail.html().contains(">123456<"));
        assertFalse(mail.html().contains("|Sign in"));
        assertTrue(mail.html().contains(">" + DsAuthCodes.ACCOUNT_NAME + "<"));
        assertTrue(mail.html().contains("font-size:32px"));
        assertFalse(mail.html().contains("DobberSports"));
        assertFalse(mail.html().contains("Goalie Post"));
        assertFalse(mail.text().contains("DobberSports"));
        assertFalse(mail.text().contains("Goalie Post"));
    }

    @Test
    void signInCodeNamesDobberAccountAndKeepsTheCodeVisible() {
        String intro = DsEmailLoginAuthenticator.signInIntro();
        assertTrue(DsEmailLoginAuthenticator.signInSubject().contains(DsAuthCodes.ACCOUNT_NAME));
        assertTrue(intro.contains("formerly a Goalie Post or Dobbernomics account"));
        assertFalse(intro.contains("DobberSports"));
        assertFalse(DsEmailLoginAuthenticator.signInSubject().contains("Goalie Post"));

        DsAuthCodes.Mail mail = DsAuthCodes.mail(intro, "654321", "https://auth.example/login");
        int brand = mail.html().indexOf(">" + DsAuthCodes.ACCOUNT_NAME + "<");
        int code = mail.html().indexOf(">654321<");
        assertTrue(brand >= 0 && code > brand);
        assertTrue(mail.text().contains("Your code is 654321."));
        assertFalse(mail.html().contains("DobberSports"));
        assertFalse(mail.html().contains(">Goalie Post<"));
    }
}
