function xcfRun(config, execute) {
    if (window !== window.top || !config.origins.includes(location.origin) ||
        !new RegExp(config.path).test(location.pathname)) return;

    const globe = value => value.split("*")
        .map(part => part.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join(".*");
    const fullUrl = location.href.split("#")[0];
    function include(pattern) {
        try {
            if (pattern[0] === "/" && pattern.endsWith("/")) return new RegExp(pattern.slice(1, -1)).test(fullUrl);
            return new RegExp("^" + globe(pattern) + "$").test(fullUrl);
        } catch (_) {
            return false;
        }
    }
    function match(pattern) {
        if (pattern === "<all_urls>") return true;
        const parts = /^(\*|https?):\/\/([^/]+)(\/.*)$/.exec(pattern);
        if (!parts || (parts[1] !== "*" && parts[1] + ":" !== location.protocol)) return false;
        const host = parts[2].toLowerCase();
        const hostname = location.hostname;
        if (host !== "*" && host !== hostname &&
            !(host.startsWith("*.") && (hostname === host.slice(2) || hostname.endsWith(host.slice(1))))) return false;
        return new RegExp("^" + globe(parts[3]) + "$").test(location.pathname + location.search);
    }
    if ((config.matches.length || config.includes.length) &&
        !config.matches.some(match) && !config.includes.some(include)) return;
    if (config.excludes.some(include) || config.excludeMatches.some(match)) return;
    const root = document;
    const registryKey = Symbol.for("xcf.webview.executed");
    const executed = root[registryKey] || (root[registryKey] = new Set());
    if (executed.has(config.id)) return;
    executed.add(config.id);

    const report = error => console.error("xcf-script:" + config.marker + " " + String(error));
    const values = new Map(Object.entries(config.values));
    const copy = value => value === undefined ? value : JSON.parse(JSON.stringify(value));
    const bridge = window.XcfScriptStorage;
    let sequence = 0;
    const pending = new Map();
    if (bridge && config.token) {
        bridge.addEventListener("message", event => {
            try {
                const response = JSON.parse(event.data);
                if (response.token !== config.token) return;
                const operation = pending.get(response.sequence);
                if (!operation) return;
                if (response.ok) operation.resolve();
                else operation.reject(new Error(response.message || "脚本数据保存失败"));
            } catch (_) {}
        });
    }
    function write(operation, rawKey, value) {
        const key = String(rawKey);
        const before = values.get(key);
        const existed = values.has(key);
        const updated = operation === "set" ? copy(value) : undefined;
        if (operation === "set" && updated === undefined) throw new TypeError("脚本值必须可以编码为 JSON");
        if (!bridge || !config.token) return Promise.reject(new Error("脚本存储当前不可用"));
        if (operation === "set") values.set(key, updated);
        else values.delete(key);
        const id = ++sequence;
        return new Promise((resolve, reject) => {
            const timer = setTimeout(() => reject(new Error("脚本数据保存超时")), 10000);
            pending.set(id, { resolve, reject });
            try {
                bridge.postMessage(JSON.stringify({
                    token: config.token, sequence: id, operation, key, value: updated, url: location.href
                }));
            } catch (error) {
                reject(error);
            }
            pending.get(id).timer = timer;
        }).catch(error => {
            if (values.get(key) === updated) {
                if (existed) values.set(key, before);
                else values.delete(key);
            }
            throw error;
        }).finally(() => {
            const operation = pending.get(id);
            if (operation) clearTimeout(operation.timer);
            pending.delete(id);
        });
    }
    function style(css, id) {
        const node = document.createElement("style");
        if (id) node.id = id;
        node.textContent = String(css);
        const attach = () => {
            (document.head || document.documentElement).appendChild(node);
        };
        if (document.documentElement) attach();
        else {
            const observer = new MutationObserver(() => {
                if (!document.documentElement) return;
                observer.disconnect();
                attach();
            });
            observer.observe(document, { childList: true });
        }
        return node;
    }
    const get = (key, fallback) => values.has(String(key)) ? copy(values.get(String(key))) : fallback;
    const keys = () => Array.from(values.keys());
    const granted = (name, value) => config.grants.includes(name) ? value : undefined;
    const asyncApi = Object.freeze({
        getValue: granted("GM.getValue", async (key, fallback) => get(key, fallback)),
        setValue: granted("GM.setValue", async (key, value) => write("set", key, value)),
        deleteValue: granted("GM.deleteValue", async key => write("delete", key)),
        listValues: granted("GM.listValues", async () => keys())
    });
    const run = () => {
        try {
            Promise.resolve(execute.call(window,
                granted("GM_addStyle", style),
                granted("GM_getValue", get),
                granted("GM_setValue", (key, value) => { write("set", key, value).catch(report); }),
                granted("GM_deleteValue", key => { write("delete", key).catch(report); }),
                granted("GM_listValues", keys),
                asyncApi
            )).catch(report);
        } catch (error) {
            report(error);
        }
    };
    if (config.runAt === "document-start") run();
    else {
        const ready = () => config.runAt === "document-idle" ? setTimeout(run, 0) : run();
        if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", ready, { once: true });
        else ready();
    }
}
