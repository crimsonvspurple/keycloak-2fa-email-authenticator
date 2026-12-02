import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { fileURLToPath } from "node:url";

import { bindOtpSubmit } from "../../../themes/ds/login/resources/js/otpSubmit.js";

const root = fileURLToPath(new URL("../../..", import.meta.url));
const ACTION = "https://auth.example/login-actions/authenticate?session_code=abc";

function classList(initial = []) {
    const names = new Set(initial);
    return {
        contains(name) { return names.has(name); },
        add(name) { names.add(name); },
        remove(name) { names.delete(name); },
        toggle(name, force) {
            const on = force === undefined ? !names.has(name) : Boolean(force);
            if (on) names.add(name);
            else names.delete(name);
            return on;
        }
    };
}

function memoryStorage() {
    const data = new Map();
    return {
        getItem(key) { return data.has(key) ? data.get(key) : null; },
        setItem(key, value) { data.set(String(key), String(value)); },
        removeItem(key) { data.delete(key); }
    };
}

function createPage(options = {}) {
    const tasks = [];
    const intervals = [];
    let nextId = 1;
    const submits = [];
    const attempts = [];
    const formListeners = [];
    const inputListeners = {};
    const windowListeners = {};
    const storage = options.storage || memoryStorage();

    function dispatchSubmit(submitter) {
        const event = {
            defaultPrevented: false,
            submitter: submitter || null,
            stopped: false,
            preventDefault() { this.defaultPrevented = true; },
            stopImmediatePropagation() { this.stopped = true; }
        };
        for (const fn of formListeners.slice()) {
            fn(event);
            if (event.stopped) break;
        }
        if (!event.defaultPrevented) submits.push(submitter || null);
        return event;
    }

    function listen(map, type, fn) {
        if (!map[type]) map[type] = [];
        map[type].push(fn);
    }

    const button = {
        name: "login",
        disabled: false,
        click() {
            if (this.disabled) return;
            if (typeof form.requestSubmit === "function") form.requestSubmit(this);
            else dispatchSubmit(this);
        }
    };
    const resend = { name: "resend", disabled: options.resendDisabled !== false };
    const restart = { name: "restart", disabled: false };
    const otp = {
        classList: classList(),
        querySelectorAll() { return []; }
    };
    const input = {
        value: options.value || "",
        classList: classList(["otp-input"]),
        form: null,
        closest(selector) { return selector === ".otp" ? otp : null; },
        addEventListener(type, fn) { listen(inputListeners, type, fn); },
        dispatch(type, event) {
            for (const fn of inputListeners[type] || []) fn(event || {});
        }
    };
    const form = {
        getAttribute(name) { return name === "action" ? ACTION : ""; },
        querySelector(selector) {
            return selector === "button.primary[type='submit']" ? button : null;
        },
        addEventListener(type, fn) {
            if (type === "submit") formListeners.push(fn);
        },
        requestSubmit(submitter) {
            attempts.push(Boolean(submitter && submitter.disabled));
            if (submitter && submitter.disabled && options.rejectDisabled) {
                const error = new Error("disabled submitter");
                error.name = "NotSupportedError";
                throw error;
            }
            const event = {
                defaultPrevented: false,
                submitter: submitter || null,
                stopped: false,
                preventDefault() { this.defaultPrevented = true; },
                stopImmediatePropagation() { this.stopped = true; }
            };
            for (const fn of formListeners.slice()) {
                fn(event);
                if (event.stopped) break;
            }
            if (!event.defaultPrevented) submits.push(submitter || null);
            return event;
        },
        submit() {
            submits.push("submit()");
        }
    };
    if (options.requestSubmit === false) delete form.requestSubmit;
    input.form = form;

    const win = {
        addEventListener(type, fn) { listen(windowListeners, type, fn); },
        dispatch(type, event) {
            for (const fn of windowListeners[type] || []) fn(event || {});
        }
    };
    const doc = {
        activeElement: options.focused ? input : null,
        getElementById(id) { return id === "code" ? input : null; },
        defaultView: win
    };

    // Runs the zero-delay timers (the auto-submit). flushLate also runs the
    // delayed ones, such as the lock release.
    function run(late) {
        const batch = tasks.filter((task) => late || !task.delay);
        for (const task of batch) tasks.splice(tasks.indexOf(task), 1);
        for (const task of batch) if (!task.cancelled) task.fn();
    }
    const flush = () => run(false);

    return {
        doc,
        input,
        form,
        button,
        resend,
        restart,
        otp,
        submits,
        attempts,
        storage,
        win,
        flush,
        flushLate() { run(true); },
        flushWatch() {
            for (const task of intervals) if (!task.cancelled) task.fn();
        },
        emit: dispatchSubmit,
        bind(extra = {}) {
            return bindOtpSubmit(doc, {
                window: win,
                setTimeout(fn, delay) {
                    const id = nextId++;
                    tasks.push({ id, fn, delay: delay || 0, cancelled: false });
                    return id;
                },
                clearTimeout(id) {
                    const task = tasks.find((item) => item.id === id);
                    if (task) task.cancelled = true;
                },
                setInterval(fn) {
                    const id = nextId++;
                    intervals.push({ id, fn, cancelled: false });
                    return id;
                },
                clearInterval(id) {
                    const task = intervals.find((item) => item.id === id);
                    if (task) task.cancelled = true;
                },
                performance: {
                    getEntriesByType() {
                        return [{ type: extra.navigation || options.navigation || "navigate" }];
                    }
                },
                sessionStorage: extra.storage || storage
            });
        },
        paste(text) {
            let prevented = false;
            input.dispatch("paste", {
                clipboardData: { getData() { return text; } },
                preventDefault() { prevented = true; }
            });
            assert.equal(prevented, true);
        }
    };
}

test("pasting a full code auto-submits once and disables Continue first", () => {
    const page = createPage();
    const seen = [];
    page.form.addEventListener("submit", () => seen.push(page.button.disabled));
    page.bind();
    page.paste("12 34 56 extra");
    assert.equal(page.input.value, "123456");
    assert.equal(page.button.disabled, false);
    assert.equal(page.submits.length, 0);

    page.flush();

    assert.deepEqual(seen, [true]);
    assert.equal(page.submits.length, 1);
    assert.equal(page.submits[0], page.button);
    assert.equal(page.button.disabled, true);
    assert.equal(page.storage.getItem("ds-otp-submitted:" + ACTION), "1");

    page.paste("654321");
    page.flush();
    page.button.click();
    page.form.requestSubmit(page.button);
    assert.equal(page.submits.length, 1);
});

test("Continue during the paste gap wins and the auto-submit does not fire", () => {
    const page = createPage();
    page.bind();
    page.paste("123456");
    page.button.click();
    page.flush();

    assert.equal(page.submits.length, 1);
    assert.equal(page.submits[0], page.button);
    assert.equal(page.button.disabled, true);
    page.button.click();
    assert.equal(page.submits.length, 1);
});

test("Enter during the paste gap wins and a later click does not post", () => {
    const page = createPage();
    page.bind();
    page.paste("123456");
    page.form.requestSubmit(page.button);
    page.flush();
    page.form.requestSubmit(page.button);

    assert.equal(page.submits.length, 1);
    assert.equal(page.button.disabled, true);
});

test("a second click while the first post is in flight does not post", () => {
    const page = createPage();
    page.bind();
    page.paste("123456");
    page.flush();
    assert.equal(page.submits.length, 1);

    page.button.click();
    page.form.requestSubmit(page.button);
    page.form.requestSubmit(page.restart);
    assert.equal(page.submits.length, 1);
});

test("Use a different email during the paste gap cancels the auto-submit", () => {
    const page = createPage();
    page.bind();
    page.paste("123456");
    page.form.requestSubmit(page.restart);
    page.flush();

    assert.deepEqual(page.submits, [page.restart]);
});

test("a short code does not auto-submit, and deleting a digit cancels a pending one", () => {
    const page = createPage();
    page.bind();
    page.paste("12345");
    page.flush();
    assert.equal(page.submits.length, 0);
    assert.equal(page.button.disabled, false);

    page.paste("123456");
    page.input.value = "12345";
    page.input.dispatch("input");
    page.flush();
    assert.equal(page.submits.length, 0);
    assert.equal(page.input.value, "12345");
});

test("a code filled without an input event still auto-submits once", () => {
    const page = createPage();
    page.bind();
    page.input.dispatch("focus");
    page.input.value = "123456";
    page.flushWatch();
    page.flush();
    page.flushWatch();
    page.flush();

    assert.equal(page.submits.length, 1);
    assert.equal(page.button.disabled, true);
    assert.equal(page.otp.classList.contains("is-focus"), true);
});

test("Back to a form that already posted does not post again", () => {
    const storage = memoryStorage();
    const first = createPage({ storage });
    first.bind();
    first.paste("123456");
    first.flush();
    assert.equal(storage.getItem("ds-otp-submitted:" + ACTION), "1");

    const back = createPage({ storage, value: "123456", navigation: "back_forward" });
    back.bind();
    back.flush();
    back.button.click();
    back.form.requestSubmit(back.button);

    assert.equal(back.submits.length, 0);
    assert.equal(back.button.disabled, true);
    assert.equal(back.input.value, "123456");
});

test("a restored back-forward page keeps Continue disabled", () => {
    const page = createPage();
    page.bind();
    page.paste("123456");
    page.flush();
    page.button.disabled = false;
    page.win.dispatch("pageshow", { persisted: false });
    assert.equal(page.button.disabled, false);

    page.win.dispatch("pageshow", { persisted: true });
    page.button.click();
    page.form.requestSubmit(page.button);

    assert.equal(page.button.disabled, true);
    assert.equal(page.submits.length, 1);
});

test("a fresh code page clears the remembered post so a wrong code can be tried again", () => {
    const storage = memoryStorage();
    storage.setItem("ds-otp-submitted:" + ACTION, "1");
    const page = createPage({ storage, navigation: "navigate" });
    page.bind();

    assert.equal(storage.getItem("ds-otp-submitted:" + ACTION), null);
    assert.equal(page.button.disabled, false);
    page.paste("123456");
    page.flush();
    assert.equal(page.submits.length, 1);
});

test("Turnstile can hold the first post and the later Continue click posts once", () => {
    const page = createPage();
    let token = "";
    let pending = null;
    page.form.addEventListener("submit", (event) => {
        if (token) return;
        event.preventDefault();
        pending = event.submitter;
    });
    page.bind();
    page.paste("123456");
    page.flush();

    assert.equal(page.submits.length, 0);
    assert.equal(page.button.disabled, false);
    assert.equal(pending, page.button);
    assert.equal(page.resend.disabled, true);

    token = "ok";
    page.button.click();
    page.flush();
    page.button.click();

    assert.equal(page.submits.length, 1);
    assert.equal(page.button.disabled, true);
});

test("an engine that rejects a disabled submitter still posts once", () => {
    const page = createPage({ rejectDisabled: true });
    page.bind();
    page.paste("123456");
    page.flush();

    assert.deepEqual(page.attempts, [true, false]);
    assert.equal(page.submits.length, 1);
    assert.equal(page.button.disabled, true);
    const again = page.emit(page.button);
    assert.equal(again.defaultPrevented, true);
    assert.equal(page.submits.length, 1);
});

test("without requestSubmit the fallback clicks Continue, posts once and blocks the next submit", () => {
    const page = createPage({ requestSubmit: false });
    page.bind();
    page.paste("123456");
    page.flush();
    assert.deepEqual(page.submits, [page.button]);
    assert.equal(page.button.disabled, true);

    const again = page.emit(page.button);
    assert.equal(again.defaultPrevented, true);
    assert.deepEqual(page.submits, [page.button]);
});

test("without requestSubmit Turnstile still sees the auto-submit", () => {
    const page = createPage({ requestSubmit: false });
    let token = "";
    let held = 0;
    page.form.addEventListener("submit", (event) => {
        if (token) return;
        event.preventDefault();
        held += 1;
    });
    page.bind();
    page.paste("123456");
    page.flush();
    assert.equal(held, 1);
    assert.equal(page.submits.length, 0);
    assert.equal(page.button.disabled, false);

    token = "ok";
    page.button.click();
    assert.deepEqual(page.submits, [page.button]);
});

test("after Back to a posted form, resend and restart still post", () => {
    const storage = memoryStorage();
    storage.setItem("ds-otp-submitted:" + ACTION, "1");
    const resendPage = createPage({ storage, value: "123456", navigation: "back_forward" });
    resendPage.bind();
    resendPage.button.click();
    assert.equal(resendPage.submits.length, 0);
    resendPage.form.requestSubmit(resendPage.resend);
    assert.deepEqual(resendPage.submits, [resendPage.resend]);

    const restartPage = createPage({ storage, navigation: "back_forward" });
    restartPage.bind();
    restartPage.win.dispatch("pageshow", { persisted: true });
    restartPage.form.requestSubmit(restartPage.restart);
    assert.deepEqual(restartPage.submits, [restartPage.restart]);
});

test("resend and restart do not lock or remember the code form", () => {
    const storage = memoryStorage();
    const page = createPage({ storage });
    page.bind();
    page.form.requestSubmit(page.resend);
    assert.deepEqual(page.submits, [page.resend]);
    assert.equal(page.button.disabled, false);
    assert.equal(storage.getItem("ds-otp-submitted:" + ACTION), null);

    page.form.requestSubmit(page.restart);
    assert.equal(page.submits.length, 1, "a second post while one is in flight is dropped");

    const back = createPage({ storage, value: "123456", navigation: "back_forward" });
    back.bind();
    back.flush();
    assert.deepEqual(back.submits, [back.button], "the code was never posted, so it auto-submits");
});

test("a post that never leaves the page releases the lock after a while", () => {
    const page = createPage();
    page.bind();
    page.paste("123456");
    page.flush();
    assert.equal(page.submits.length, 1);
    page.button.click();
    page.form.requestSubmit(page.resend);
    assert.equal(page.submits.length, 1);

    page.flushLate();
    assert.equal(page.button.disabled, false);
    page.button.click();
    assert.equal(page.submits.length, 2);
});

test("a stalled resend releases the in-flight guard", () => {
    const page = createPage();
    page.bind();
    page.form.requestSubmit(page.resend);
    page.form.requestSubmit(page.restart);
    assert.equal(page.submits.length, 1);
    page.flushLate();
    page.form.requestSubmit(page.restart);
    assert.deepEqual(page.submits, [page.resend, page.restart]);
});

test("a lock restored by Back is not released by the timer", () => {
    const storage = memoryStorage();
    storage.setItem("ds-otp-submitted:" + ACTION, "1");
    const page = createPage({ storage, navigation: "back_forward" });
    page.bind();
    page.form.requestSubmit(page.resend);
    page.flushLate();
    assert.equal(page.button.disabled, true);
    page.button.disabled = false;
    page.form.requestSubmit(page.button);
    assert.equal(page.submits.length, 1);
});

test("pages without the code field are left alone", () => {
    const password = {
        posts: 0,
        addEventListener() { throw new Error("password form should not be bound"); }
    };
    const doc = {
        getElementById(id) { return id === "password" ? { form: password } : null; }
    };
    assert.equal(bindOtpSubmit(doc, {}), false);
    assert.equal(bindOtpSubmit({ getElementById() { return null; } }, {}), false);
});

test("the theme script is the only auto-submit and every code page uses it", () => {
    const template = readFileSync(`${root}/themes/ds/login/template.ftl`, "utf8");
    const script = readFileSync(`${root}/themes/ds/login/resources/js/otpSubmit.js`, "utf8");
    const css = readFileSync(`${root}/themes/ds/login/resources/css/ds.css`, "utf8");
    assert.match(template, /import \{ bindOtpSubmit \} from "\$\{url\.resourcesPath\}\/js\/otpSubmit\.js\?v=/);
    assert.match(template, /bindOtpSubmit\(document\)/);
    assert.match(template, /data-otp-bound/);
    assert.match(template, /function fallback\(\)/);
    assert.doesNotMatch(template, /requestSubmit/);
    assert.doesNotMatch(template, /var sent/);
    assert.match(script, /form\.addEventListener\("submit"/);
    assert.match(script, /submitter\.disabled = true/);
    assert.match(css, /\.primary:disabled/);
    for (const page of ["ds-login.ftl", "ds-broker-code.ftl", "ds-reset-code.ftl"]) {
        const source = readFileSync(`${root}/themes/ds/login/${page}`, "utf8");
        assert.match(source, /dsOtpField/);
        assert.match(source, /button class="primary" name="login" type="submit"/);
    }
});
