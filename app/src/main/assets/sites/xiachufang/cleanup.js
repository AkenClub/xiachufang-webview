// ==UserScript==
// @name 下厨房页面清理
// @version 1.2.1
// @run-at document-start
// @grant GM_addStyle
// ==/UserScript==

const banners = ".apps-download,[data-xcf-download-banner],[data-xcf-recipe-promo]";
GM_addStyle([
    'a[href^="https://jumpapp.xiachufang.com/"]',
    'a[href^="//jumpapp.xiachufang.com/"]',
    'a[href^="intent://"]',
    'a[href^="https://at.umtrack.com/"]',
    banners
].join(",") + " { display: none !important; }");

const actions = "a,button,[role=button],input[type=button]";
const download = /^(?:立即)?(?:下载|打开)(?:下厨房)?app$/i;
const recipe = /^\/recipe\/\d+\/?$/.test(location.pathname);
const recipePromo = /^(?:在)?(?:下厨房)?app(?:中|内)(?:查看|看)更多(?:做法|步骤)$/i;
const candidates = new Set();
let frame = 0;

function normalize(text) {
    return (text || "").replace(/\s+/g, "");
}

function matches(action, pattern) {
    return [action.value, action.textContent, action.getAttribute("aria-label")]
        .some(label => pattern.test(normalize(label)));
}

function hidePromotion(action) {
    if (action.closest(banners)) return;
    if (recipe && matches(action, recipePromo)) {
        const control = action.closest(actions);
        let target = control && matches(control, recipePromo) ? control : action;
        for (let parent = target.parentElement; parent && parent !== document.body;
            parent = target.parentElement) {
            if (parent.childElementCount !== 1 || !matches(parent, recipePromo)) break;
            target = parent;
        }
        target.setAttribute("data-xcf-recipe-promo", "");
        return;
    }
    if (!matches(action, download)) return;
    const width = document.documentElement.clientWidth;
    const height = window.innerHeight;
    for (let node = action; node && node !== document.body; node = node.parentElement) {
        const style = getComputedStyle(node);
        if (style.position !== "fixed" && style.position !== "sticky") continue;
        const rect = node.getBoundingClientRect();
        if (rect.width >= width * 0.75 && rect.height >= 28 && rect.height <= 160 &&
            rect.bottom >= height - 32 && rect.bottom <= height + 8) {
            node.setAttribute("data-xcf-download-banner", "");
            return;
        }
    }
}

function queue(node) {
    const element = node.nodeType === Node.ELEMENT_NODE ? node : node.parentElement;
    if (!element || element.closest(banners)) return;
    const enclosing = element.closest(actions);
    if (enclosing) candidates.add(enclosing);
    if (node.nodeType === Node.TEXT_NODE) {
        if (!enclosing) candidates.add(element);
    } else {
        element.querySelectorAll(actions).forEach(action => candidates.add(action));
        const textNodes = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
        for (let text = textNodes.nextNode(); text; text = textNodes.nextNode()) {
            const label = normalize(text.nodeValue);
            if (download.test(label) || (recipe && /app|更多/i.test(label))) {
                for (let parent = text.parentElement; parent && parent !== document.body;
                    parent = parent.parentElement) {
                    if (parent.matches(actions) || matches(parent, recipePromo) ||
                        matches(parent, download)) {
                        candidates.add(parent);
                        break;
                    }
                    if (parent.childElementCount > 1) break;
                }
            }
        }
    }
    if (!candidates.size || frame) return;
    frame = requestAnimationFrame(() => {
        frame = 0;
        candidates.forEach(action => {
            if (action && action.isConnected) hidePromotion(action);
        });
        candidates.clear();
    });
}

function watch() {
    queue(document.body);
    new MutationObserver(records => records.forEach(record => {
        if (record.type === "childList") record.addedNodes.forEach(queue);
        else queue(record.target);
    })).observe(document.body, {
        childList: true, subtree: true, characterData: true,
        attributes: true, attributeFilter: ["class", "style", "href", "aria-label", "value"]
    });
}

if (document.body) watch();
else document.addEventListener("DOMContentLoaded", watch, { once: true });
