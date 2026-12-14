(function (url) {
    if (location.href.split("#")[0] !== url.split("#")[0]) return null;
    const heading = document.querySelector("h1");
    const title = heading && heading.textContent.trim();
    const candidates = [];
    for (const image of document.querySelectorAll(".recipe-show .cover img,.recipe-cover img,.cover img")) {
        candidates.push(image.getAttribute("data-src"), image.currentSrc || image.getAttribute("src"));
    }
    for (const meta of document.querySelectorAll("meta[property='og:image'],meta[name='twitter:image']")) {
        const content = meta.getAttribute("content");
        if (content) candidates.push(content);
    }
    for (const image of document.querySelectorAll("img[itemprop='image']")) {
        candidates.push(image.getAttribute("data-src"), image.currentSrc || image.getAttribute("src"));
    }
    const covers = [];
    for (const candidate of candidates) {
        if (!candidate) continue;
        try {
            const image = new URL(candidate, location.href);
            if (image.protocol === "https:") covers.push(image.href);
            else if (image.protocol === "http:") {
                image.protocol = "https:";
                covers.push(image.href);
            }
        } catch (_) {}
    }
    return { title, covers: covers.slice(0, 12) };
})
