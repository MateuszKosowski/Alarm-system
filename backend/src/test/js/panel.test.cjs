const { test } = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const { runInNewContext } = require("node:vm");

const script = readFileSync(resolve(__dirname, "../../main/resources/static/admin/static/panel.js"), "utf8");
const settled = () => new Promise(resolve => setImmediate(resolve));
const statusText = status => status.children.map(node => typeof node === "string" ? node : node.textContent).join("");

function snapshot({ regions = [], controls = [], disabled = [] } = {}) {
    return {
        querySelector(selector) { return selector === "[data-admin-refresh]" ? {} : null; },
        querySelectorAll(selector) {
            return selector === "[data-refresh-region]" ? regions :
                selector === "[data-refresh-options]" ? controls :
                    selector === "[data-refresh-disabled]" ? disabled : [];
        }
    };
}

function harness({ enabled = true, seconds = "15", regions = [], controls = [], disabled = [],
    incoming = [], incomingControls = [], incomingDisabled = [], snapshots, fetchResponse } = {}) {
    const windowEvents = new Map();
    const documentEvents = new Map();
    const intervals = [];
    const timeouts = [];
    const calls = [];
    const status = {
        children: [],
        replaceChildren(...nodes) { this.children = nodes; },
        append(...nodes) { this.children.push(...nodes); }
    };
    const document = {
        hidden: false,
        activeElement: null,
        body: { dataset: { refreshSeconds: seconds } },
        querySelector(selector) {
            return selector === "[data-admin-refresh]" ? (enabled ? {} : null) :
                selector === "[data-refresh-status]" ? status : null;
        },
        querySelectorAll: snapshot({ regions, controls, disabled }).querySelectorAll,
        addEventListener(name, fn) { documentEvents.set(name, fn); },
        createTextNode(text) { return { textContent: text }; },
        createElement() { return {}; }
    };
    const window = {
        location: { href: "https://alarm.example/admin/records/devices?page=2#records" },
        addEventListener(name, fn) { windowEvents.set(name, fn); },
        getSelection() { return { isCollapsed: true }; },
        setInterval(fn, ms) { intervals.push({ fn, ms }); },
        setTimeout(fn, ms) { timeouts.push({ fn, ms }); }
    };
    function registerRegion(region) {
        region.replaceWith = replacement => {
            region.replacedWith = replacement;
            const position = regions.indexOf(region);
            if (position >= 0) regions[position] = replacement;
            registerRegion(replacement);
        };
    }
    regions.forEach(registerRegion);
    let parsedCount = 0;
    const responses = snapshots || [snapshot({ regions: incoming, controls: incomingControls, disabled: incomingDisabled })];
    const defaultResponse = {
        ok: true, status: 200,
        url: "https://alarm.example/admin/records/devices?page=2",
        headers: { get: () => "text/html;charset=UTF-8" },
        text: async () => "<html>trusted response</html>"
    };
    runInNewContext(script, {
        document, window, URL, AbortController, Date,
        DOMParser: class {
            parseFromString() { return responses[Math.min(parsedCount++, responses.length - 1)]; }
        },
        fetch: async (...args) => {
            calls.push(args);
            return fetchResponse ? fetchResponse(...args) : defaultResponse;
        }
    });
    async function windowEvent(name, event) {
        windowEvents.get(name)?.(event);
        await settled();
    }
    return {
        document, window, status, calls, intervals, timeouts,
        focus: () => windowEvent("focus"),
        online: () => windowEvent("online"),
        show: persisted => windowEvent("pageshow", { persisted }),
        hide: () => windowEvent("pagehide"),
        visibility: async () => { documentEvents.get("visibilitychange")?.(); await settled(); },
        blur: async () => {
            document.activeElement = null;
            documentEvents.get("focusout")?.();
            while (timeouts.length) timeouts.shift().fn();
            await settled();
        },
        selectionChanged: async () => { documentEvents.get("selectionchange")?.(); await settled(); }
    };
}

function region(key, { html = "old", contains = () => false, form = false, scroll } = {}) {
    return {
        dataset: { refreshRegion: key }, outerHTML: html, replacedWith: null,
        contains,
        querySelector(selector) { return selector === "form" ? (form ? {} : null) : scroll; }
    };
}

function option(value, label = value, disabled = false) {
    return {
        value, label, disabled, parent: null,
        cloneNode() { return option(this.value, this.label, this.disabled); }
    };
}

function select(key, choices, { value = "", disabled = false } = {}) {
    let currentValue = "";
    const control = {
        dataset: { refreshOptions: key }, children: [], disabled,
        get options() { return this.children; },
        get innerHTML() { return JSON.stringify(this.children.map(({ value, label, disabled }) => ({ value, label, disabled }))); },
        get value() { return currentValue; },
        set value(selected) { currentValue = this.options.some(choice => choice.value === selected) ? selected : ""; },
        replaceChildren(...children) {
            for (const child of this.children) child.parent = null;
            this.children = [];
            for (const child of children) {
                if (child.parent) {
                    const siblings = child.parent.children;
                    siblings.splice(siblings.indexOf(child), 1);
                }
                child.parent = this;
                this.children.push(child);
            }
            currentValue = this.children[0]?.value || "";
        }
    };
    control.replaceChildren(...choices);
    control.value = value;
    return control;
}

const submitButton = disabled => ({ dataset: { refreshDisabled: "join-create" }, disabled });
const schoolChoices = (...ids) => [option("", "Wybierz szkołę", true), ...ids.map(id => option(id))];
const roleChoices = teacherLabel => [option("", "Wybierz rolę", true), option("teacher", teacherLabel)];

test("confirmation pages never fetch or schedule a refresh", async () => {
    const app = harness({ enabled: false });
    await app.focus();
    await app.online();
    assert.equal(app.calls.length, 0);
    assert.equal(app.intervals.length, 0);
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
    assert.equal(statusText(app.status), "");
});

test("a login redirect stops background requests and offers sign-in without replacing content", async () => {
    const record = region("records");
    const app = harness({
        regions: [record],
        fetchResponse: async () => ({ status: 200, ok: true, url: "https://alarm.example/login" })
    });
    await app.focus();
    await app.focus();
    await app.online();
    assert.equal(app.calls.length, 1);
    assert.equal(record.replacedWith, null);
    assert.match(statusText(app.status), /Sesja wygasła/);
    assert.equal(app.status.children.at(-1).href, "https://alarm.example/login");
});

test("failed requests retry automatically on focus and connectivity return with polling disabled", async () => {
    let attempts = 0;
    const record = region("records");
    const app = harness({ seconds: "0", regions: [record], fetchResponse: async () => {
        attempts++;
        throw new Error("Network unavailable");
    } });
    await app.focus();
    assert.equal(record.replacedWith, null);
    assert.match(statusText(app.status), /Nie udało się odświeżyć/);
    assert.equal(app.intervals.length, 0);
    await app.online();
    await app.focus();
    assert.equal(attempts, 3);
});

test("fresh school and role choices preserve valid selections and the existing form", async () => {
    const schools = select("join-school", schoolChoices("school-a"), { value: "school-a" });
    const roles = select("join-role", roleChoices("Nauczyciel"), { value: "teacher" });
    const form = region("form", { form: true });
    const csrf = { name: "_csrf", value: "current-session-csrf" };
    const typedName = { value: "Wpisane dane" };
    form.controls = [csrf, typedName, schools, roles];
    const freshSchools = select("join-school", schoolChoices("school-a", "school-b"));
    const freshRoles = select("join-role", roleChoices("Nauczyciel szkoły"));
    const app = harness({
        regions: [form], controls: [schools, roles],
        incoming: [region("form", { html: "fresh", form: true })],
        incomingControls: [freshSchools, freshRoles]
    });
    await app.focus();
    assert.deepEqual(schools.options.map(choice => choice.value), ["", "school-a", "school-b"]);
    assert.equal(schools.value, "school-a");
    assert.equal(roles.value, "teacher");
    assert.equal(roles.options[1].label, "Nauczyciel szkoły");
    assert.equal(form.replacedWith, null);
    assert.equal(form.controls[0], csrf);
    assert.equal(csrf.value, "current-session-csrf");
    assert.equal(typedName.value, "Wpisane dane");
    assert.equal(freshSchools.children.length, 3);
});

test("removing the last school clears its selection and disables QR generation", async () => {
    const schools = select("join-school", schoolChoices("school-a"), { value: "school-a" });
    const roles = select("join-role", roleChoices("Nauczyciel"), { value: "teacher" });
    const create = submitButton(false);
    const notice = region("school-notice", { html: "" });
    const freshNotice = region("school-notice", { html: "Najpierw dodaj szkołę" });
    const app = harness({
        controls: [schools, roles], disabled: [create], regions: [notice],
        incomingControls: [
            select("join-school", [option("", "Brak szkół", true)], { disabled: true }),
            select("join-role", roleChoices("Nauczyciel"), { disabled: true })
        ],
        incomingDisabled: [submitButton(true)], incoming: [freshNotice]
    });
    await app.focus();
    assert.equal(schools.value, "");
    assert.equal(schools.disabled, true);
    assert.equal(roles.disabled, true);
    assert.equal(create.disabled, true);
    assert.equal(notice.replacedWith, freshNotice);
});

test("adding the first school enables QR generation without selecting an invitation recipient", async () => {
    const schools = select("join-school", [option("", "Brak szkół", true)], { disabled: true });
    const roles = select("join-role", roleChoices("Nauczyciel"), { disabled: true });
    const create = submitButton(true);
    const app = harness({
        controls: [schools, roles], disabled: [create],
        incomingControls: [select("join-school", schoolChoices("school-a")), select("join-role", roleChoices("Nauczyciel"))],
        incomingDisabled: [submitButton(false)]
    });
    await app.focus();
    assert.equal(schools.disabled, false);
    assert.equal(roles.disabled, false);
    assert.equal(create.disabled, false);
    assert.equal(schools.value, "");
    assert.equal(roles.value, "");
});

test("open dropdown updates after blur without another request or losing already refreshed choices", async () => {
    const schools = select("join-school", schoolChoices("school-a"), { value: "school-a" });
    const roles = select("join-role", roleChoices("Old label"), { value: "teacher" });
    const create = submitButton(false);
    const freshRoles = select("join-role", roleChoices("Nauczyciel"), { disabled: true });
    const app = harness({
        seconds: "0", controls: [schools, roles], disabled: [create],
        incomingControls: [
            select("join-school", [option("", "Brak szkół", true)], { disabled: true }), freshRoles
        ],
        incomingDisabled: [submitButton(true)]
    });
    app.document.activeElement = schools;
    await app.focus();
    assert.equal(schools.value, "school-a");
    assert.equal(schools.disabled, false);
    assert.equal(roles.options[1].label, "Nauczyciel");
    assert.equal(roles.value, "teacher");
    assert.equal(create.disabled, false);
    await app.blur();
    assert.equal(app.calls.length, 1);
    assert.equal(app.intervals.length, 0);
    assert.equal(schools.value, "");
    assert.equal(schools.disabled, true);
    assert.equal(create.disabled, true);
    assert.equal(roles.value, "teacher");
    assert.equal(roles.options.length, 2);
    assert.equal(roles.options[1].label, "Nauczyciel");
    assert.equal(freshRoles.children.length, 2);
});

test("selected records update when selection ends without another fetch or polling", async () => {
    const selected = {};
    const record = region("records", { contains: node => node === selected });
    const fresh = region("records", { html: "fresh" });
    const app = harness({ seconds: "0", regions: [record], incoming: [fresh] });
    app.window.getSelection = () => ({ isCollapsed: false, anchorNode: selected, focusNode: selected });
    await app.focus();
    assert.equal(record.replacedWith, null);
    app.window.getSelection = () => ({ isCollapsed: true });
    await app.selectionChanged();
    assert.equal(record.replacedWith, fresh);
    assert.equal(app.calls.length, 1);
    assert.equal(app.intervals.length, 0);
});

test("the latest response supersedes a deferred dropdown snapshot", async () => {
    const schools = select("join-school", schoolChoices("school-a"), { value: "school-a" });
    const app = harness({
        seconds: "0", controls: [schools],
        snapshots: [
            snapshot({ controls: [select("join-school", schoolChoices("school-a", "school-b"))] }),
            snapshot({ controls: [select("join-school", schoolChoices("school-a", "school-c"))] })
        ]
    });
    app.document.activeElement = schools;
    await app.focus();
    await app.online();
    assert.deepEqual(schools.options.map(choice => choice.value), ["", "school-a"]);
    await app.blur();
    assert.deepEqual(schools.options.map(choice => choice.value), ["", "school-a", "school-c"]);
    assert.equal(schools.value, "school-a");
    assert.equal(app.calls.length, 2);
});

test("page departure discards deferred updates", async () => {
    const selected = {};
    const record = region("records", { contains: node => node === selected });
    const app = harness({ seconds: "0", regions: [record], incoming: [region("records", { html: "fresh" })] });
    app.window.getSelection = () => ({ isCollapsed: false, anchorNode: selected, focusNode: selected });
    await app.focus();
    await app.hide();
    app.window.getSelection = () => ({ isCollapsed: true });
    await app.selectionChanged();
    assert.equal(record.replacedWith, null);
    assert.equal(app.calls.length, 1);
});
