<#-- Reading order for every client on this theme. Unknown aliases keep
     the order Keycloak already returned, after this list. -->
<#macro buttons providers>
  <#local placed = []>
  <#local order = ["apple", "google", "x", "twitter", "dobbersports", "facebook", "linkedin"]>
  <#list order as want>
    <#list providers as p>
      <#if (p.alias!'')?lower_case == want>
        <@button p/>
        <#local placed = placed + [p.alias]>
      </#if>
    </#list>
  </#list>
  <#list providers as p>
    <#if !placed?seq_contains(p.alias!'')>
      <@button p/>
    </#if>
  </#list>
</#macro>
<#macro button p>
  <#local alias = (p.alias!'')?lower_case>
  <#local providerId = (p.providerId!'')?lower_case>
  <#local dobber = alias == "dobbersports" || providerId == "dobbersports">
  <#local label = (p.displayName!'')?trim>
  <#-- Realm display name is dobbersports.com. Until that is set, Keycloak
       repeats the alias, which is not the label on the button. -->
  <#if dobber && (!label?has_content || label?lower_case == "dobbersports")>
    <#local label = "dobbersports.com">
  </#if>
  <a class="social-btn idp-btn" id="social-${p.alias}" data-alias="${p.alias}" href="${p.loginUrl}" rel="nofollow">
    <#if alias == "google">
      <img class="social-mark" src="${url.resourcesPath}/img/google.svg?v=${properties.dsVersion}" alt="" width="18" height="18">
    <#elseif alias == "x" || alias == "twitter">
      <svg class="social-mark" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <path fill="currentColor" d="M18.244 2.25h3.308l-7.227 8.26 8.502 11.24H16.17l-4.714-6.231-5.401 6.231H2.744l7.727-8.835L1.254 2.25H8.08l4.253 5.622L18.244 2.25zm-1.161 17.52h1.833L7.084 4.126H5.117z"/>
      </svg>
    <#elseif alias == "linkedin">
      <img class="social-mark" src="${url.resourcesPath}/img/linkedin.svg?v=${properties.dsVersion}" alt="" width="18" height="18">
    <#elseif alias == "facebook">
      <img class="social-mark" src="${url.resourcesPath}/img/facebook.svg?v=${properties.dsVersion}" alt="" width="18" height="18">
    <#elseif alias == "apple">
      <svg class="social-mark" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <path fill="currentColor" d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701"/>
      </svg>
    <#elseif dobber>
      <svg class="social-mark" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <path fill="currentColor" d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-1 17.9A8 8 0 0 1 4.1 12c0-.6.1-1.2.2-1.8L9 15v1a2 2 0 0 0 2 2v1.9zm6.9-2.5c-.3-.8-1-1.4-1.9-1.4h-1v-3a1 1 0 0 0-1-1H8v-2h2a1 1 0 0 0 1-1V7h2a2 2 0 0 0 2-2v-.4A8 8 0 0 1 19.9 12a8 8 0 0 1-2 5.4z"/>
      </svg>
    <#else>
      <span class="social-mark" aria-hidden="true"></span>
    </#if>
    <span class="social-label">${label}</span>
  </a>
</#macro>
