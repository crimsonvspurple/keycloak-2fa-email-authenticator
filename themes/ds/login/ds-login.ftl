<#import "template.ftl" as layout>
<#if enableWebAuthnConditionalUI?has_content>
  <#import "passkeys.ftl" as passkeys>
</#if>
<@layout.registrationLayout displayMessage=false; section>
  <#if section = "header">
    <#if dsStep! == "code">
      Enter your code
    <#elseif dsStep! == "credential">
      Sign in
    <#else>
      Sign in<#if client?? && (client.name!"")?has_content> to ${(client.name!"")?remove_ending(" web")}</#if>
    </#if>
  <#elseif section = "summary">
    <#if dsStep! == "code">
      <p class="sub">We sent a code and a link for <span class="attempted">${dsEmail!}</span>. The link works in this browser. The code confirms this email.</p>
    <#elseif dsStep! == "credential">
      <p class="sub"><span class="attempted">${dsEmail!}</span></p>
      <#if !hasPassword!false>
        <p class="sub">This account has no password. A code signs you in, and you can set a password on that page.</p>
      </#if>
    </#if>
  <#elseif section = "socialProviders">
    <#if dsStep! == "email" && (((social.providers)?? && social.providers?has_content) || enableWebAuthnConditionalUI?has_content)>
      <p class="continue-with">Continue with</p>
      <div class="social">
        <#if (social.providers)??>
          <#list social.providers as p>
            <a class="social-btn idp-btn" id="social-${p.alias}" data-alias="${p.alias}" href="${p.loginUrl}">
              <#if p.alias == "google">
                <img class="social-mark" src="${url.resourcesPath}/img/google.svg?v=${properties.dsVersion}" alt="" width="18" height="18">
              <#elseif p.alias == "x">
                <svg class="social-mark" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
                  <path fill="currentColor" d="M18.244 2.25h3.308l-7.227 8.26 8.502 11.24H16.17l-4.714-6.231-5.401 6.231H2.744l7.727-8.835L1.254 2.25H8.08l4.253 5.622L18.244 2.25zm-1.161 17.52h1.833L7.084 4.126H5.117z"/>
                </svg>
              <#elseif p.alias == "linkedin">
                <img class="social-mark" src="${url.resourcesPath}/img/linkedin.svg?v=${properties.dsVersion}" alt="" width="18" height="18">
              <#elseif p.alias == "facebook">
                <img class="social-mark" src="${url.resourcesPath}/img/facebook.svg?v=${properties.dsVersion}" alt="" width="18" height="18">
              <#elseif p.alias == "apple">
                <svg class="social-mark" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
                  <path fill="currentColor" d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701"/>
                </svg>
              </#if>
              <span class="social-label">${p.displayName!}</span>
            </a>
          </#list>
        </#if>
        <#if enableWebAuthnConditionalUI?has_content>
          <@passkeys.conditionalUIData />
        </#if>
      </div>
    </#if>
  <#elseif section = "form">
    <#if message?? && message.summary?has_content && ((message.type!'') != 'warning' || !isAppInitiatedAction??)>
      <p class="alert alert-${message.type!'error'}" role="${((message.type!'') = 'error')?then('alert','status')}">
        ${kcSanitize(message.summary)?no_esc}
      </p>
    </#if>

    <#if dsStep! == "code">
      <form class="stack" id="kc-form-login" action="${url.loginAction}" method="post" novalidate>
        <@layout.dsOtpField />
        <button class="text-button" type="button" id="show-set-password">Set a password</button>
        <div id="set-password" hidden>
          <div class="field">
            <label class="micro" for="password-new">New password</label>
            <input id="password-new" name="password-new" type="password" autocomplete="new-password">
          </div>
          <div class="field">
            <label class="micro" for="password-confirm">Confirm password</label>
            <input id="password-confirm" name="password-confirm" type="password" autocomplete="new-password">
          </div>
        </div>
        <@layout.dsPasskeySwitch />
        <@layout.dsTurnstile "otp" "restart" />
        <button class="primary" name="login" type="submit">Continue</button>
        <@layout.dsResendButton />
        <button class="text-button" name="restart" type="submit" formnovalidate>Use a different email</button>
      </form>
    <#elseif dsStep! == "credential">
      <form class="stack" id="kc-form-login" action="${url.loginAction}" method="post" novalidate>
        <#if hasPassword!false>
        <div class="field">
          <label class="micro" for="password">Password</label>
          <div class="password-row">
            <input id="password" name="password" type="password" autocomplete="current-password" autofocus required>
            <button class="ghost" type="button" id="password-toggle" aria-label="Show password">Show</button>
          </div>
        </div>
        </#if>
        <@layout.dsTurnstile "email" "login,restart" />
        <#if hasPassword!false>
          <button class="primary" id="kc-login" name="login" type="submit">Sign in</button>
          <button class="secondary" name="email-code" type="submit" formnovalidate>Email me a code</button>
          <#if realm?? && realm.resetPasswordAllowed>
            <a class="text-button" href="${url.loginResetCredentialsUrl}">Forgot password</a>
          </#if>
        <#else>
          <button class="primary" name="email-code" type="submit">Email me a code</button>
        </#if>
        <@layout.dsPasskeySwitch />
        <button class="text-button" name="restart" type="submit" formnovalidate>Use a different email</button>
      </form>
    <#else>
      <form class="stack" id="kc-form-login" action="${url.loginAction}" method="post" novalidate>
        <#if ((social.providers)?? && social.providers?has_content) || enableWebAuthnConditionalUI?has_content>
          <p class="divider"><span>or</span></p>
        </#if>
        <div class="field">
          <label class="micro" for="username">Email</label>
          <#assign attempted = dsUsername!''>
          <#if !attempted?has_content && login??>
            <#assign attempted = login.username!''>
          </#if>
          <input id="username" name="username" type="email" autocomplete="${(enableWebAuthnConditionalUI?has_content)?then('username webauthn', 'username')}"
                 value="${attempted}" required>
        </div>
        <@layout.dsTurnstile "login" />
        <button class="primary" name="continue" type="submit">Continue</button>
        <#if realm?? && realm.resetPasswordAllowed>
          <a class="text-button" href="${url.loginResetCredentialsUrl}">Forgot password</a>
        </#if>
      </form>
    </#if>
    <script>
      (function () {
        var input = document.getElementById("password");
        var toggle = document.getElementById("password-toggle");
        if (input && toggle) {
          toggle.addEventListener("click", function () {
            var show = input.type === "password";
            input.type = show ? "text" : "password";
            toggle.textContent = show ? "Hide" : "Show";
            toggle.setAttribute("aria-label", show ? "Hide password" : "Show password");
          });
        }
        // Keycloak's login model has GUI order, not the IdP this browser last used.
        // This alias is stored only after a social button on this page is chosen.
        // Passkey is not a social IdP. An alias that is not on the page is ignored.
        var KEY = "ds-last-idp";
        var MAX_AGE = 60 * 60 * 24 * 400;
        function valid(value) {
          return value === "password" || /^[A-Za-z0-9][A-Za-z0-9._-]{0,40}$/.test(value);
        }
        function socialAlias(value) {
          return valid(value) && value !== "password" && value !== "passkey";
        }
        function readCookie() {
          var parts = document.cookie ? document.cookie.split("; ") : [];
          for (var i = 0; i < parts.length; i++) {
            if (parts[i].indexOf(KEY + "=") === 0) {
              try { return decodeURIComponent(parts[i].slice(KEY.length + 1)); }
              catch (e) { return ""; }
            }
          }
          return "";
        }
        function read() {
          var stored = "";
          try { stored = localStorage.getItem(KEY) || ""; } catch (e) {}
          if (!valid(stored)) stored = readCookie();
          return valid(stored) ? stored : "";
        }
        function write(value) {
          if (!valid(value)) return;
          try { localStorage.setItem(KEY, value); } catch (e) {}
          document.cookie = KEY + "=" + encodeURIComponent(value)
            + "; Max-Age=" + MAX_AGE + "; Path=/; Secure; SameSite=Lax";
        }
        function aliasOf(node) {
          var link = node && node.closest ? node.closest("a[data-alias]") : null;
          return link ? (link.getAttribute("data-alias") || "") : "";
        }
        var current = read();
        if (current) write(current);
        var social = document.querySelector(".social");
        var email = document.getElementById("username");
        var focusedLast = false;
        if (social && socialAlias(current)) {
          var last = document.getElementById("social-" + current);
          if (last && social.contains(last)) {
            last.classList.add("last-used");
            var tag = document.createElement("span");
            tag.className = "last-used-tag";
            tag.textContent = "Last used";
            last.appendChild(tag);
            if (last !== social.firstElementChild) social.insertBefore(last, social.firstElementChild);
            last.focus({ preventScroll: true });
            focusedLast = true;
          }
        }
        if (!focusedLast && email) email.focus({ preventScroll: true });
        function rememberSocial(event) {
          var alias = aliasOf(event.target);
          if (socialAlias(alias)) write(alias);
        }
        if (social) {
          social.addEventListener("click", rememberSocial);
          social.addEventListener("auxclick", function (event) {
            if (event.button === 1) rememberSocial(event);
          });
        }
        var signIn = document.getElementById("kc-login");
        if (signIn) signIn.addEventListener("click", function () { write("password"); });
        var showPassword = document.getElementById("show-set-password");
        var setPassword = document.getElementById("set-password");
        if (showPassword && setPassword) {
          showPassword.addEventListener("click", function () {
            setPassword.hidden = false;
            showPassword.hidden = true;
            var field = document.getElementById("password-new");
            if (field) field.focus();
          });
        }
      })();
    </script>
  </#if>
</@layout.registrationLayout>
