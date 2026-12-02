<#function dsSiteName>
  <#if !client??>
    <#return "">
  </#if>
  <#local raw = (client.name!"")?trim>
  <#if raw?ends_with(" web")>
    <#local raw = raw?substring(0, raw?length - 4)>
  </#if>
  <#local id = (client.clientId!"")>
  <#if id == "account" || id == "account-console">
    <#return "your account">
  </#if>
  <#-- Built-in clients store an unresolved message key in the name. -->
  <#if raw?starts_with("${") && raw?ends_with("}")>
    <#local raw = "">
  </#if>
  <#if raw?has_content && raw != id>
    <#return raw>
  </#if>
  <#if id == "gp-web"><#return "Goaliepost"></#if>
  <#if id == "dn-web"><#return "Dobbernomics"></#if>
  <#if id == "geek-web"><#return "Geek"></#if>
  <#return raw>
</#function>
<#function dsSiteId>
  <#if !client??>
    <#return "">
  </#if>
  <#local id = (client.clientId!"")>
  <#if id == "gp-web"><#return "gp"></#if>
  <#if id == "dn-web"><#return "dn"></#if>
  <#if id == "geek-web"><#return "geek"></#if>
  <#return "">
</#function>
<#function dsSiteUrl>
  <#if !client??>
    <#return "">
  </#if>
  <#local base = (client.baseUrl!"")?trim>
  <#if base?has_content && base != "/">
    <#return base?remove_ending("/")>
  </#if>
  <#local id = (client.clientId!"")>
  <#if id == "gp-web"><#return "https://new.goaliepost.com"></#if>
  <#if id == "dn-web"><#return "https://new.dobbernomics.com"></#if>
  <#if id == "geek-web"><#return "https://new-geek.dobbersports.com"></#if>
  <#if id == "account" || id == "account-console"><#return "/realms/ds/account"></#if>
  <#return "">
</#function>
<#macro dsTurnstile action skips="">
  <#if dsTurnstileSiteKey?has_content>
    <div class="cf-turnstile" data-sitekey="${dsTurnstileSiteKey}" data-action="${action}" data-appearance="always" data-size="flexible" data-callback="dsTurnstileDone" data-error-callback="dsTurnstileFailed"></div>
    <script>
      window.dsTurnstilePending = null;
      window.dsTurnstileDone = function () {
        var note = document.querySelector(".ds-turnstile-wait");
        if (note) note.remove();
        var button = window.dsTurnstilePending;
        window.dsTurnstilePending = null;
        if (button) button.click();
      };
      window.dsTurnstileFailed = function () {
        window.dsTurnstilePending = null;
        var box = document.querySelector(".cf-turnstile");
        if (!box) return;
        var note = document.querySelector(".ds-turnstile-wait");
        if (!note) {
          note = document.createElement("p");
          note.className = "field-error ds-turnstile-wait";
          note.setAttribute("role", "alert");
          box.insertAdjacentElement("afterend", note);
        }
        note.textContent = "The browser check failed. Refresh the page, close developer tools, and allow challenges.cloudflare.com.";
      };
    </script>
    <script src="https://challenges.cloudflare.com/turnstile/v0/api.js" async defer></script>
    <script>
      (function () {
        var script = document.currentScript;
        var box = script ? script.previousElementSibling : null;
        while (box && !(box.classList && box.classList.contains("cf-turnstile"))) box = box.previousElementSibling;
        var form = box && box.closest ? box.closest("form") : null;
        if (!form) return;
        var skips = "${skips}".split(",");
        form.addEventListener("submit", function (event) {
          var name = event.submitter && event.submitter.name;
          if (name && skips.indexOf(name) !== -1) return;
          var field = form.querySelector("[name='cf-turnstile-response']");
          if (field && field.value) {
            window.dsTurnstilePending = null;
            return;
          }
          event.preventDefault();
          window.dsTurnstilePending = event.submitter || null;
          var note = form.querySelector(".ds-turnstile-wait");
          if (!note) {
            note = document.createElement("p");
            note.className = "field-error ds-turnstile-wait";
            note.setAttribute("role", "alert");
            box.insertAdjacentElement("afterend", note);
          }
          note.textContent = "Complete the check above. This continues when it finishes. Close developer tools if the page is paused.";
        });
      })();
    </script>
  </#if>
</#macro>
<#macro dsPasskeySwitch>
  <label class="switch">
    <span class="switch-control">
      <input name="create-passkey" type="checkbox" value="on" role="switch"<#if dsPasskey!false> checked</#if>>
      <span class="switch-track" aria-hidden="true"></span>
    </span>
    <span class="switch-copy">Create a passkey on this device</span>
  </label>
</#macro>
<#macro dsResendButton>
  <#assign wait = (dsResendWait!0)?number>
  <button class="secondary" id="resend-code" name="resend" type="submit" formnovalidate
          data-wait="${wait?c}"<#if wait gt 0> disabled</#if>>Email me a new code<#if wait gt 0> (${(wait / 60)?int}:${(wait % 60)?string("00")})</#if></button>
</#macro>

<#macro dsOtpField>
  <div class="field otp-field">
    <label class="micro" for="code">Code</label>
    <div class="otp">
      <#list 1..6 as _digit>
        <span class="otp-cell" aria-hidden="true"><span class="otp-digit"></span></span>
      </#list>
      <input id="code" class="otp-input" name="code" type="text" inputmode="numeric"
             autocomplete="one-time-code" enterkeyhint="done"
             autocapitalize="off" autocorrect="off" spellcheck="false"
             pattern="[0-9]{6}" maxlength="8" autofocus required
             aria-label="6-digit code">
    </div>
  </div>
</#macro>
<#macro registrationLayout bodyClass="" displayInfo=false displayMessage=true displayRequiredFields=false pageTitle="Sign in">
<!DOCTYPE html>
<html lang="${lang}" data-theme="light"<#if dsSiteId()?has_content> data-site="${dsSiteId()}"</#if>>
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="color-scheme" content="light dark">
  <title>${pageTitle} · Dobber Account</title>
  <script>
    (function () {
      var stored = null;
      try { stored = localStorage.getItem("ds-theme"); } catch (e) {}
      var theme = stored === "light" || stored === "dark"
        ? stored
        : (window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");
      document.documentElement.setAttribute("data-theme", theme);
    })();
  </script>
  <#if url??>
  <link rel="stylesheet" href="${url.resourcesPath}/css/ds.css?v=${(properties.dsVersion)!'dev'}">
  </#if>
  <#if url??>
  <script type="importmap">
    {
      "imports": {
        "rfc4648": "${url.resourcesCommonPath}/vendor/rfc4648/rfc4648.js"
      }
    }
  </script>
  </#if>
  <#if scripts??>
    <#list scripts as script>
      <script src="${script}" type="text/javascript"></script>
    </#list>
  </#if>
</head>
<body class="${bodyClass}">
  <button type="button" class="theme-toggle" id="ds-theme-toggle" aria-label="Switch color theme">
    <span class="theme-toggle-icon" aria-hidden="true"></span>
    <span class="theme-toggle-text">Theme</span>
  </button>
  <main class="wrap">
    <section class="card">
      <#if url??>
      <img class="logo" src="${url.resourcesPath}/img/logo.png?v=${(properties.dsVersion)!'dev'}" alt="Fantasy Dobber Sports Network" width="571" height="90">
      </#if>
      <h1 class="title"><#nested "header"></h1>
      <#nested "summary">

      <#if displayRequiredFields>
        <p class="sub"><span class="req" aria-hidden="true">*</span> ${msg("requiredFields")}</p>
      </#if>

      <#if auth?has_content && auth.showUsername() && !auth.showResetCredentials() && !dsEmail?has_content>
        <#nested "show-username">
        <#if auth.attemptedUsername?has_content>
          <p class="attempted">${auth.attemptedUsername}</p>
        </#if>
      </#if>

      <#if displayMessage && message?? && message.summary?has_content && ((message.type!'') != 'warning' || !isAppInitiatedAction??)>
        <p class="alert alert-${message.type!'error'}" role="${((message.type!'') = 'error')?then('alert','status')}">
          ${kcSanitize(message.summary)?no_esc}
        </p>
      </#if>

      <#nested "socialProviders">
      <#nested "form">

      <#if auth?has_content && auth.showTryAnotherWayLink()>
        <form class="stack" action="${url.loginAction}" method="post">
          <input type="hidden" name="tryAnotherWay" value="on">
          <button class="text-button" type="submit">${msg("doTryAnotherWay")}</button>
        </form>
      </#if>

      <#if displayInfo>
        <div class="info"><#nested "info"></div>
      </#if>
    </section>
    <#if .globals.dsAccountLink!false>
      <button class="back-link" type="submit" form="kc-link-idp" name="cancel-aia">Cancel and go back to your account</button>
    <#elseif dsSiteUrl()?has_content>
      <a class="back-link" href="${dsSiteUrl()}">Cancel and go back to ${dsSiteName()}</a>
    </#if>
  </main>
  <script>
    (function () {
      var key = "ds-theme";
      var root = document.documentElement;
      var button = document.getElementById("ds-theme-toggle");
      function apply(theme) {
        root.setAttribute("data-theme", theme);
        if (!button) return;
        var next = theme === "dark" ? "light" : "dark";
        button.setAttribute("aria-label", "Switch to " + next + " theme");
        var text = button.querySelector(".theme-toggle-text");
        if (text) text.textContent = theme === "dark" ? "Light" : "Dark";
      }
      apply(root.getAttribute("data-theme") || "light");
      if (!button) return;
      button.addEventListener("click", function () {
        var next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
        try { localStorage.setItem(key, next); } catch (e) {}
        apply(next);
      });
    })();
  </script>
  <#if url??>
  <script type="module">
    <#-- Paste of a full code still submits on its own. Continue, Enter, and that timer share one lock. -->
    <#outputformat "JavaScript">
    import { bindOtpSubmit } from "${url.resourcesPath}/js/otpSubmit.js?v=${(properties.dsVersion)!'dev'}";
    if (bindOtpSubmit(document)) document.documentElement.setAttribute("data-otp-bound", "");
    </#outputformat>
  </script>
  <script>
    <#-- If otpSubmit.js fails to load, or modules are unsupported, still draw the typed digits. Continue posts the code. -->
    (function () {
      function fallback() {
        if (document.documentElement.hasAttribute("data-otp-bound")) return;
        var input = document.getElementById("code");
        if (!input || !input.classList.contains("otp-input")) return;
        var root = input.parentNode;
        var cells = root.querySelectorAll(".otp-cell");
        function paint() {
          var code = String(input.value || "").replace(/\D/g, "").slice(0, 6);
          if (input.value !== code) input.value = code;
          var active = code.length < 6 ? code.length : -1;
          for (var i = 0; i < cells.length; i++) {
            var digit = cells[i].querySelector(".otp-digit");
            if (digit) digit.textContent = code.charAt(i);
            cells[i].classList.toggle("filled", i < code.length);
            cells[i].classList.toggle("active", i === active);
          }
        }
        input.addEventListener("input", paint);
        input.addEventListener("change", paint);
        input.addEventListener("focus", function () { root.classList.add("is-focus"); paint(); });
        input.addEventListener("blur", function () { root.classList.remove("is-focus"); });
        if (document.activeElement === input) root.classList.add("is-focus");
        paint();
      }
      <#-- Module scripts run, or fail, before the load event. -->
      if (document.readyState === "complete") fallback();
      else window.addEventListener("load", fallback);
    })();
  </script>
  </#if>
  <script>
    (function () {
      var button = document.getElementById("resend-code");
      if (!button) return;
      var left = parseInt(button.getAttribute("data-wait") || "0", 10);
      if (!left) return;
      var label = "Email me a new code";
      function paint() {
        var minutes = Math.floor(left / 60);
        var seconds = left % 60;
        button.textContent = label + " (" + minutes + ":" + (seconds < 10 ? "0" : "") + seconds + ")";
        button.disabled = true;
      }
      paint();
      var timer = window.setInterval(function () {
        left -= 1;
        if (left <= 0) {
          window.clearInterval(timer);
          button.disabled = false;
          button.textContent = label;
          return;
        }
        paint();
      }, 1000);
    })();
  </script>
</body>
</html>
</#macro>
