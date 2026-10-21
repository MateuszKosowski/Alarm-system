const { test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const { runInNewContext } = require("node:vm");

const script = readFileSync(resolve(__dirname, "../../main/resources/static/admin/static/panel.js"), "utf8");

function harness({ enabled = true, seconds = "15", regions = [], incoming = [], fetchResponse } = {}) {
    const windowEvents = new Map();
    const documentEvents = new Map();
    const buttonEvents = new Map();
    const intervals = [];
    const calls = [];
    const status = {
        children: [],
        replaceChildren(...nodes) { this.children = nodes; },
        append(...nodes) { this.children.push(...nodes); }
    };
    const button = { hidden: true, disabled: false, addEventListener(name, fn) { buttonEvents.set(name, fn); } };
    const document = {
        hidden: false,
        activeElement: null,
        body: { dataset: { refreshSeconds: seconds } },
        querySelector(selector) {
            return selector === "[data-admin-refresh]" ? (enabled ? {} : null) :
                selector === "[data-refresh-button]" ? button : status;
        },
        querySelectorAll() { return regions; },
        addEventListener(name, fn) { documentEvents.set(name, fn); },
        createTextNode(text) { return { textContent: text }; },
        createElement() { return {}; }
    };
    const window = {
        location: { href: "https://alarm.example/admin/records/devices?page=2#records" },
        addEventListener(name, fn) { windowEvents.set(name, fn); },
        getSelection() { return { isCollapsed: true }; },
        setInterval(fn, ms) { intervals.push({ fn, ms }); }
    };
    const parsed = {
        querySelector() { return enabled ? {} : null; },
        querySelectorAll() { return incoming; }
    };
    const defaultResponse = {
        ok: true, status: 200,
        url: "https://alarm.example/admin/records/devices?page=2",
        headers: { get: () => "text/html;charset=UTF-8" },
        text: async () => "<html>trusted response</html>"
    };
    runInNewContext(script, {
        document, window, URL, AbortController, Date,
        DOMParser: class { parseFromString() { return parsed; } },
        fetch: async (...args) => {
            calls.push(args);
            return fetchResponse ? fetchResponse(...args) : defaultResponse;
        }
    });
    return {
        document, window, status, button, calls, intervals, buttonEvents,
        focus: async () => { windowEvents.get("focus")?.(); await settled(); },
        show: async persisted => { windowEvents.get("pageshow")?.({ persisted }); await settled(); },
        click: async () => { buttonEvents.get("click")?.(); await settled(); },
        visibility: async () => { documentEvents.get("visibilitychange")?.(); await settled(); }
    };
}

function region(key, { html = "old", contains = () => false, form = false, scroll } = {}) {
    return {
        dataset: { refreshRegion: key }, outerHTML: html, replacedWith: null,
        contains,
        querySelector(selector) { return selector === "form" ? (form ? {} : null) : scroll; },
        replaceWith(replacement) { this.replacedWith = replacement; }
    };
}

const settled = () => new Promise(resolve => setImmediate(resolve));
const statusText = status => status.children.map(node => typeof node === "string" ? node : node.textContent).join("");

test("confirmation pages never fetch or schedule a refresh", async () => {
    const app = harness({ enabled: false });
    await app.focus();
    assert.equal(app.calls.length, 0);
    assert.equal(app.intervals.length, 0);
    assert.equal(app.button.hidden, true);
});

test("configured polling refreshes only visible pages and preserves page/query", async () => {
    const app = harness({ seconds: "30" });
    assert.equal(app.intervals[0].ms, 30000);
    app.document.hidden = true;
    app.intervals[0].fn();
    await settled();
    assert.equal(app.calls.length, 0);
    app.document.hidden = false;
    await app.visibility();
    assert.equal(app.calls.length, 1);
    assert.equal(app.calls[0][0], "https://alarm.example/admin/records/devices?page=2");
    assert.equal(app.calls[0][1].cache, "no-store");
    assert.equal(app.calls[0][1].credentials, "same-origin");
});

test("returning from back cache refreshes while the initial pageshow does not", async () => {
    const app = harness();
    await app.show(false);
    assert.equal(app.calls.length, 0);
    await app.show(true);
    assert.equal(app.calls.length, 1);
});

test("refresh keeps forms, focused actions, selected text and table scroll", async () => {
    const oldScroll = { scrollLeft: 120, scrollTop: 30 };
    const newScroll = { scrollLeft: 0, scrollTop: 0 };
    const focused = {};
    const selected = {};
    const table = region("records", { scroll: oldScroll });
    const form = region("form", { form: true });
    const active = region("catalog", { contains: node => node === focused });
    const selection = region("selected", { contains: node => node === selected });
    const newTable = region("records", { html: "fresh", scroll: newScroll });
    const app = harness({
        regions: [table, form, active, selection],
        incoming: [newTable, region("form", { html: "fresh" }), region("catalog", { html: "fresh" }), region("selected", { html: "fresh" })]
    });
    app.document.activeElement = focused;
    app.window.getSelection = () => ({ isCollapsed: false, anchorNode: selected, focusNode: selected });
    await app.focus();
    assert.equal(table.replacedWith, newTable);
    assert.deepEqual(newScroll, oldScroll);
    assert.equal(form.replacedWith, null);
    assert.equal(active.replacedWith, null);
    assert.equal(selection.replacedWith, null);
    assert.match(statusText(app.status), /Część danych/);
});

test("a login redirect stops background requests and offers sign-in without replacing content", async () => {
    const record = region("records");
    const app = harness({
        regions: [record],
        fetchResponse: async () => ({ status: 200, ok: true, url: "https://alarm.example/login" })
    });
    await app.focus();
    await app.focus();
    assert.equal(app.calls.length, 1);
    assert.equal(record.replacedWith, null);
    assert.equal(app.button.disabled, true);
    assert.match(statusText(app.status), /Sesja wygasła/);
    assert.equal(app.status.children.at(-1).href, "https://alarm.example/login");
});

test("a failed request keeps data and allows a manual retry even when polling is disabled", async () => {
    let attempts = 0;
    const record = region("records");
    const app = harness({ seconds: "0", regions: [record], fetchResponse: async () => {
        attempts++;
        throw new Error("Network unavailable");
    } });
    await app.click();
    assert.equal(record.replacedWith, null);
    assert.equal(app.button.disabled, false);
    assert.match(statusText(app.status), /Nie udało się odświeżyć/);
    assert.equal(app.intervals.length, 0);
    await app.click();
    assert.equal(attempts, 2);
});
