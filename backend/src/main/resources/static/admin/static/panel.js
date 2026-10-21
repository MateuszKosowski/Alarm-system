(() => {
    "use strict";

    const page = document.querySelector("[data-admin-refresh]");
    if (!page) return;

    const status = document.querySelector("[data-refresh-status]");
    const configuredSeconds = Number(document.body.dataset.refreshSeconds);
    const refreshSeconds = Number.isFinite(configuredSeconds) && configuredSeconds > 0
        ? configuredSeconds : 0;
    let pending = false;
    let sessionExpired = false;
    let request;
    let deferredPage;

    function message(text, loginUrl) {
        if (!status) return;
        status.replaceChildren(document.createTextNode(text));
        if (loginUrl) {
            const link = document.createElement("a");
            link.href = loginUrl;
            link.textContent = "Zaloguj się ponownie";
            link.className = "inline-link";
            status.append(" ", link);
        }
    }

    function protectedRegion(region) {
        if (region.contains(document.activeElement)) return true;
        const selection = window.getSelection();
        return selection && !selection.isCollapsed &&
            (region.contains(selection.anchorNode) || region.contains(selection.focusNode));
    }

    function applyRegions(incoming) {
        const replacements = new Map(Array.from(incoming.querySelectorAll("[data-refresh-region]"))
            .map(region => [region.dataset.refreshRegion, region]));
        let postponed = false;
        for (const region of document.querySelectorAll("[data-refresh-region]")) {
            const replacement = replacements.get(region.dataset.refreshRegion);
            if (!replacement || region.outerHTML === replacement.outerHTML) continue;
            // Never replace a form, its values, a focused action or selected text.
            if (region.querySelector("form")) continue;
            if (protectedRegion(region)) {
                postponed = true;
                continue;
            }
            const scroll = region.querySelector(".table-scroll");
            const previousScroll = scroll && { left: scroll.scrollLeft, top: scroll.scrollTop };
            region.replaceWith(replacement);
            if (previousScroll) {
                const newScroll = replacement.querySelector(".table-scroll");
                if (newScroll) {
                    newScroll.scrollLeft = previousScroll.left;
                    newScroll.scrollTop = previousScroll.top;
                }
            }
        }
        return postponed;
    }

    function applyControls(incoming) {
        const replacements = new Map(Array.from(incoming.querySelectorAll("[data-refresh-options]"))
            .map(control => [control.dataset.refreshOptions, control]));
        let postponed = false;
        for (const control of document.querySelectorAll("[data-refresh-options]")) {
            const replacement = replacements.get(control.dataset.refreshOptions);
            if (!replacement || (control.innerHTML === replacement.innerHTML &&
                control.disabled === replacement.disabled)) continue;
            // An open dropdown must finish its interaction before its options change.
            if (control === document.activeElement) {
                postponed = true;
                continue;
            }
            const selected = control.value;
            control.replaceChildren(...Array.from(replacement.children, child => child.cloneNode(true)));
            control.disabled = replacement.disabled;
            control.value = Array.from(control.options).some(option => option.value === selected && !option.disabled)
                ? selected : "";
        }
        if (!postponed) {
            const disabled = new Map(Array.from(incoming.querySelectorAll("[data-refresh-disabled]"))
                .map(control => [control.dataset.refreshDisabled, control]));
            for (const control of document.querySelectorAll("[data-refresh-disabled]")) {
                const replacement = disabled.get(control.dataset.refreshDisabled);
                if (replacement) control.disabled = replacement.disabled;
            }
        }
        return postponed;
    }

    function applyPage(incoming) {
        const controlsPostponed = applyControls(incoming);
        const regionsPostponed = applyRegions(incoming);
        deferredPage = controlsPostponed || regionsPostponed ? incoming : null;
    }

    function finishDeferredRefresh() {
        if (deferredPage && !pending && !sessionExpired && !document.hidden) applyPage(deferredPage);
    }

    async function refresh() {
        if (pending || sessionExpired || document.hidden) return;
        pending = true;
        request = new AbortController();
        try {
            const url = new URL(window.location.href);
            url.hash = "";
            const response = await fetch(url.href, {
                credentials: "same-origin", cache: "no-store", signal: request.signal,
                headers: { "Accept": "text/html" }
            });
            const finalUrl = new URL(response.url || url.href);
            const authenticationPage = finalUrl.origin === url.origin &&
                /\/(login|mfa)(\/|$)/.test(finalUrl.pathname);
            if (response.status === 401 || response.status === 403 || authenticationPage) {
                sessionExpired = true;
                deferredPage = null;
                message("Sesja wygasła. ", authenticationPage ? finalUrl.href : new URL("/login", url).href);
                return;
            }
            if (!response.ok || finalUrl.origin !== url.origin || finalUrl.pathname !== url.pathname ||
                !(response.headers.get("content-type") || "").includes("text/html")) {
                throw new Error("Unexpected admin response");
            }
            const incoming = new DOMParser().parseFromString(await response.text(), "text/html");
            if (!incoming.querySelector("[data-admin-refresh]")) throw new Error("Missing admin page");
            // If navigation began while fetching, discard the previous page's response.
            if (new URL(window.location.href).pathname !== url.pathname) return;
            applyPage(incoming);
            message("");
        } catch (error) {
            if (error.name !== "AbortError") message("Nie udało się odświeżyć danych.");
        } finally {
            pending = false;
        }
    }

    window.addEventListener("focus", () => refresh());
    window.addEventListener("online", () => refresh());
    window.addEventListener("pageshow", event => { if (event.persisted) refresh(); });
    document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
    document.addEventListener("focusout", () => window.setTimeout(finishDeferredRefresh, 0));
    document.addEventListener("selectionchange", () => finishDeferredRefresh());
    window.addEventListener("pagehide", () => { deferredPage = null; request?.abort(); });
    if (refreshSeconds > 0) window.setInterval(() => refresh(), refreshSeconds * 1000);
})();
