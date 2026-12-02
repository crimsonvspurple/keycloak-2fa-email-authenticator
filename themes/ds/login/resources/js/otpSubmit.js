// One lock for the email-code form.
//
// A full code still submits on its own, on a timer, so a paste can sign in
// without a click. Continue, Enter, and that timer share the lock. The first
// one to actually post keeps it. The timer does not take the lock when it is
// scheduled, so a Continue click in that gap wins and the timer does not post.
//
// The code step accepts the code field. It does not need the Continue
// button's name. Disabling Continue before the post drops that name and also
// drops a second click. Turnstile may cancel the post and click Continue
// later; the button is enabled again only in that case, and the lock stays
// open until a post is really going out.
//
// A completed post is remembered for this form action. Back-forward, including
// a page restored from the back-forward cache, keeps Continue disabled so the
// same form cannot be posted again.

export function bindOtpSubmit(doc, options) {
    const input = doc && typeof doc.getElementById === "function" ? doc.getElementById("code") : null;
    if (!input || !input.classList || !input.classList.contains("otp-input") || !input.form) return false;

    const opts = options || {};
    const win = opts.window || doc.defaultView || globalThis;
    const setTimer = opts.setTimeout || win.setTimeout.bind(win);
    const clearTimer = opts.clearTimeout || win.clearTimeout.bind(win);
    const setWatch = opts.setInterval || win.setInterval.bind(win);
    const clearWatch = opts.clearInterval || win.clearInterval.bind(win);
    const performance = opts.performance || win.performance;
    const store = "sessionStorage" in opts ? opts.sessionStorage : safeStorage(win);

    const form = input.form;
    const root = typeof input.closest === "function" ? input.closest(".otp") : null;
    const cells = root && typeof root.querySelectorAll === "function" ? root.querySelectorAll(".otp-cell") : [];
    const submitter = typeof form.querySelector === "function"
        ? form.querySelector("button.primary[type='submit']")
        : null;
    const actionKey = "ds-otp-submitted:" + (form.getAttribute ? (form.getAttribute("action") || "") : "");

    let held = false;
    let timer = 0;
    let pending = false;
    let watch = 0;

    function digits(value) {
        return String(value || "").replace(/\D/g, "").slice(0, 6);
    }

    function paint(code) {
        const active = code.length < 6 ? code.length : -1;
        for (let i = 0; i < cells.length; i++) {
            const digit = cells[i].querySelector(".otp-digit");
            if (digit) digit.textContent = code.charAt(i) || "";
            cells[i].classList.toggle("filled", i < code.length);
            cells[i].classList.toggle("active", i === active);
        }
    }

    function remember() {
        if (!store) return;
        try { store.setItem(actionKey, "1"); } catch (error) { /* private mode */ }
    }

    function remembered() {
        if (!store) return false;
        try { return store.getItem(actionKey) === "1"; } catch (error) { return false; }
    }

    function forget() {
        if (!store) return;
        try { store.removeItem(actionKey); } catch (error) { /* private mode */ }
    }

    function cancel() {
        if (!pending) return;
        clearTimer(timer);
        timer = 0;
        pending = false;
    }

    function hold() {
        held = true;
        if (submitter) submitter.disabled = true;
        cancel();
        remember();
    }

    function schedule() {
        if (held || pending) return;
        pending = true;
        timer = setTimer(fire, 0);
    }

    function fire() {
        pending = false;
        timer = 0;
        if (held || digits(input.value).length !== 6) return;
        // Disable Continue before the post, while this turn still cannot
        // deliver a click. requestSubmit is synchronous.
        post();
    }

    function post() {
        if (held) return;
        if (submitter) submitter.disabled = true;
        try {
            if (typeof form.requestSubmit === "function") {
                if (submitter) {
                    try {
                        form.requestSubmit(submitter);
                    } catch (error) {
                        if (held) return;
                        // An older engine rejects a disabled submitter. Nothing
                        // else runs before the retry below.
                        submitter.disabled = false;
                        form.requestSubmit(submitter);
                    }
                } else {
                    form.requestSubmit();
                }
            } else {
                hold();
                form.submit();
            }
        } catch (error) {
            if (!held && submitter) submitter.disabled = false;
            return;
        }
        if (submitter) submitter.disabled = held;
    }

    function apply(raw) {
        const code = digits(raw);
        if (input.value !== code) input.value = code;
        paint(code);
        if (held) return;
        if (code.length === 6) schedule();
        else cancel();
    }

    form.addEventListener("submit", function (event) {
        if (held) {
            event.preventDefault();
            if (typeof event.stopImmediatePropagation === "function") event.stopImmediatePropagation();
            return;
        }
        if (event.defaultPrevented) {
            // Turnstile, or another guard, held this post. It will click
            // Continue when it is ready. That click has to work, and the
            // queued auto-submit must not also post.
            cancel();
            if (submitter) submitter.disabled = false;
            return;
        }
        hold();
    });

    input.addEventListener("input", function () { apply(input.value); });
    input.addEventListener("change", function () { apply(input.value); });
    input.addEventListener("paste", function (event) {
        const text = event.clipboardData && event.clipboardData.getData("text");
        if (text == null) return;
        if (typeof event.preventDefault === "function") event.preventDefault();
        apply(text);
    });

    function arm() {
        if (watch || held) return;
        let last = digits(input.value);
        let tries = 0;
        watch = setWatch(function () {
            tries += 1;
            const code = digits(input.value);
            if (code !== last) {
                last = code;
                apply(code);
            }
            if (held || tries > 40) {
                clearWatch(watch);
                watch = 0;
            }
        }, 100);
    }

    input.addEventListener("focus", function () {
        if (root && root.classList) root.classList.add("is-focus");
        paint(digits(input.value));
        arm();
    });
    input.addEventListener("blur", function () {
        if (root && root.classList) root.classList.remove("is-focus");
        if (watch) {
            clearWatch(watch);
            watch = 0;
        }
    });

    if (win && typeof win.addEventListener === "function") {
        win.addEventListener("pageshow", function (event) {
            if (!event || !event.persisted) return;
            if (!(held || remembered())) return;
            hold();
        });
    }

    const back = navigationType(performance) === "back_forward";
    if (back && remembered()) hold();
    else if (!back) forget();

    apply(input.value);
    if (doc.activeElement === input) arm();
    return true;
}

function navigationType(performance) {
    try {
        const entries = performance && performance.getEntriesByType && performance.getEntriesByType("navigation");
        return entries && entries[0] ? entries[0].type : "";
    } catch (error) {
        return "";
    }
}

function safeStorage(win) {
    try {
        return win.sessionStorage;
    } catch (error) {
        return null;
    }
}
