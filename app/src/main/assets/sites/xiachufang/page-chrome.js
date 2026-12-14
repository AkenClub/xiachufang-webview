(function ({ url, action, saved, bottomInset, viewWidth }) {
    if (location.href.split("#")[0] !== url.split("#")[0]) return null;
    if (document.body && bottomInset > 0) {
        const spacerId = "xcf-dock-clearance";
        let spacer = document.getElementById(spacerId);
        if (!spacer) {
            spacer = document.createElement("div");
            spacer.id = spacerId;
            spacer.setAttribute("aria-hidden", "true");
            spacer.style.cssText = "display:block;width:0;flex:none;clear:both;pointer-events:none";
        }
        const cssWidth = window.visualViewport ? window.visualViewport.width : window.innerWidth;
        const scale = viewWidth > 0 && cssWidth > 0 ? cssWidth / viewWidth : 1 / (window.devicePixelRatio || 1);
        spacer.style.height = Math.ceil(bottomInset * scale) + "px";
        if (document.body.lastElementChild !== spacer) document.body.appendChild(spacer);
    }
    const id = "xcf-page-bookmark";
    const bars = "header,[role=banner],.topbar,.top-bar,.page-header,.site-header,.header,#header";
    const logos = "a.logo,.logo a,.logo,a[href='/'] img,a img[src*='logo'],img[alt='下厨房']," +
        "a[href='/'][aria-label='下厨房']";

    function isTopBar(node) {
        const rect = node.getBoundingClientRect();
        if (rect.width < document.documentElement.clientWidth * 0.7 ||
            rect.height < 32 || rect.height > 150) return false;
        // Back navigation can restore scroll before the bookmark is injected.
        if (rect.top + window.scrollY <= 120) return true;
        const position = getComputedStyle(node).position;
        return (position === "fixed" || position === "sticky") && rect.top <= 120;
    }

    function findBar() {
        for (const logo of document.querySelectorAll(logos)) {
            const bar = logo.closest(bars);
            if (bar && isTopBar(bar)) return bar;
            for (let parent = logo.parentElement; parent && parent !== document.body; parent = parent.parentElement) {
                if (isTopBar(parent)) return parent;
            }
        }
        return Array.from(document.querySelectorAll(bars)).find(isTopBar);
    }

    let control = document.getElementById(id);
    const bar = (control && control.parentElement) || findBar();
    if (!bar) return null;
    if (action) {
        if (!control) {
            control = document.createElement("a");
            control.id = id;
            control.setAttribute("role", "button");
            control.addEventListener("keydown", event => {
                if (event.key === " ") {
                    event.preventDefault();
                    control.click();
                }
            });
            const styles = document.createElement("style");
            styles.textContent = `
                #xcf-page-bookmark {
                    position: absolute;
                    right: 14px;
                    top: 50%;
                    display: inline-flex;
                    align-items: center;
                    justify-content: center;
                    box-sizing: border-box;
                    min-width: 48px;
                    min-height: 48px;
                    margin: 0;
                    padding: 0 11px;
                    transform: translateY(-50%) scale(var(--xcf-bookmark-scale, 1));
                    background: transparent;
                    color: #084eae;
                    font: 600 14px/1 sans-serif;
                    text-decoration: none;
                    white-space: nowrap;
                    touch-action: manipulation;
                    -webkit-tap-highlight-color: transparent;
                }
                #xcf-page-bookmark::before {
                    content: "";
                    position: absolute;
                    top: 6px;
                    right: 0;
                    bottom: 6px;
                    left: 0;
                    z-index: -1;
                    border: 1px solid #d9e6f6;
                    border-radius: 999px;
                    background: #f4f8fe;
                    pointer-events: none;
                }
                #xcf-page-bookmark[data-saved]::before {
                    border-color: #c7ddf8;
                    background: #e1efff;
                }
                #xcf-page-bookmark svg { flex-shrink: 0; margin-right: 6px; }
                #xcf-page-bookmark:focus { outline: none; }
                #xcf-page-bookmark:focus::before { box-shadow: 0 0 0 1px #fff, 0 0 0 3px #084eae; }
                #xcf-page-bookmark:focus:not(:focus-visible)::before { box-shadow: none; }
                #xcf-page-bookmark:active::before { background: #d9e9fd; }
                @media (hover: hover) and (pointer: fine) {
                    #xcf-page-bookmark:hover::before { border-color: #a6c5ed; }
                }
                @media (prefers-reduced-motion: no-preference) {
                    #xcf-page-bookmark { transition: transform 120ms cubic-bezier(.23, 1, .32, 1); }
                    #xcf-page-bookmark:active { --xcf-bookmark-scale: .97; }
                }
            `;
            document.head.appendChild(styles);
        }
        if (getComputedStyle(bar).position === "static") bar.style.position = "relative";
        const label = saved ? "取消收藏" : "收藏";
        control.href = action;
        if (saved) control.setAttribute("data-saved", "");
        else control.removeAttribute("data-saved");
        control.innerHTML = '<svg aria-hidden="true" width="17" height="17" viewBox="0 0 24 24" ' +
            'fill="' + (saved ? "currentColor" : "none") + '" stroke="currentColor" stroke-width="1.65" ' +
            'stroke-linejoin="round"><path d="M6.5 5.5A1.5 1.5 0 0 1 8 4h8a1.5 1.5 0 0 1 1.5 1.5V20L12 16.3 6.5 20Z"/></svg>' +
            '<span>' + label + '</span>';
        if (control.parentElement !== bar) bar.appendChild(control);
    }

    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = 1;
    const context = canvas.getContext("2d");
    if (!context) return null;
    const backgrounds = [];
    for (let node = bar; node; node = node.parentElement) backgrounds.unshift(getComputedStyle(node).backgroundColor);
    for (const color of ["#ffffff", ...backgrounds]) {
        context.fillStyle = color;
        context.fillRect(0, 0, 1, 1);
    }
    const [red, green, blue] = context.getImageData(0, 0, 1, 1).data;
    return (red << 16) | (green << 8) | blue;
})
