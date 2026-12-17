(() => {
    if (window !== window.top || !['http:', 'https:'].includes(location.protocol)) return false;
    if (window.todayNewsPresentation) return window.todayNewsPresentation();
    const { hostname, pathname } = location;
    let rules = '';

    if (['www.thepaper.cn', 'm.thepaper.cn'].includes(hostname) && pathname.startsWith('/newsDetail_forward_')) {
        rules = `
            #wap_header, #goTop, [class^="footer_banner__"], [class*=" footer_banner__"],
            main [class^="topPicBox__"]:empty { display: none !important; }
            #commonContainer, .commonContainer { padding-top: 0 !important; }
            main [class^="top_ad_articleNo__"] { height: auto !important; min-height: 0 !important;
                margin-top: 24px !important; margin-bottom: 20px !important; }
            main h1 { font-size: 32px !important; line-height: 1.32 !important; }
            main [class^="cententWrap__"], main [class^="cententWrap__"] p {
                font-size: 23px !important; line-height: 1.6 !important;
            }
            main [class^="cententWrap__"] p span { font-size: inherit !important; }
        `;
    } else if (hostname === 'wallstreetcn.com' && pathname.startsWith('/articles/')) {
        rules = `
            nav.sticky[class~="top-0"], a.fixed[class~="bottom-[0]"] { display: none !important; }
        `;
    } else if ((hostname === 'www.cls.cn' && pathname.startsWith('/detail/')) ||
        (hostname === 'api3.cls.cn' && pathname.startsWith('/share/article/'))) {
        rules = '.download-live-box { display: none !important; }';
    } else if (hostname === 'original.ifeng.com' && pathname.startsWith('/c/')) {
        rules = `
            header[class^="index_header_"], section[class^="index_bottom_box_"][aria-label="相关阅读"],
            div[style*="position: fixed"]:has(> div[c] > iframe):has(> img[src$="/close.png"]) {
                display: none !important;
            }
            header[class^="index_header_"] + div[class^="index_main_"] { padding-top: 0 !important; }
        `;
    } else if (hostname === 'v.ifeng.com' && pathname.startsWith('/c/')) {
        rules = `
            header[class^="index_header_"], header[class^="index_headerOut_"] { display: none !important; }
        `;
    }

    const floatingLabels = /(?:打开\s*(?:APP|客户端)|下载\s*(?:APP|客户端)|在\s*APP\s*内|到\s*APP\s*内|回到顶部|返回顶部|相关阅读|热门推荐|推广|广告)/i;
    const standaloneChrome = /(?:back.?top|go.?top|app.?banner|app.?download|download.?bar|open.?app|ad.?banner)/i;
    const otherFloatingNames = /(?:float|popup|bottom.?banner|recommend.*(?:bar|banner))/i;
    const floatingCandidates = '[class], [id], [style], [aria-label], [title]';
    const hiddenAttribute = 'data-today-news-floating';
    let scheduledCheck = 0;

    function hideFloatingChrome() {
        if (!document.body) return;
        for (const element of document.body.querySelectorAll(floatingCandidates)) {
            if (!(element instanceof HTMLElement) || element.hasAttribute(hiddenAttribute)) continue;
            const name = `${element.id} ${element.className}`;
            const label = `${element.getAttribute('aria-label') || ''} ${element.getAttribute('title') || ''}`;
            const standalone = standaloneChrome.test(name);
            const named = standalone || otherFloatingNames.test(name);
            if (!named && !floatingLabels.test(label) && !element.hasAttribute('style') &&
                !element.matches('aside, header, footer, section, a, button, [role="dialog"]')) continue;
            if (!['fixed', 'sticky'].includes(getComputedStyle(element).position)) continue;
            if (element.matches('video, audio, iframe') || element.querySelector('video, audio, form, input')) continue;
            const { height, width } = element.getBoundingClientRect();
            if (width < 20 || height < 18 || height > innerHeight * 0.45 || width > innerWidth * 1.05) continue;
            const text = `${label} ${element.textContent.trim().slice(0, 180)}`;
            if (floatingLabels.test(text) || standalone) {
                element.setAttribute(hiddenAttribute, '');
            }
        }
    }

    function scheduleFloatingCheck() {
        if (scheduledCheck) return;
        scheduledCheck = setTimeout(() => {
            scheduledCheck = 0;
            hideFloatingChrome();
        }, 100);
    }

    function installStyle() {
        if (!document.documentElement || !document.head) return false;
        if (document.getElementById('news-reading-style')) return true;

        const style = document.createElement('style');
        style.id = 'news-reading-style';
        style.textContent = `[${hiddenAttribute}] { display: none !important; }\n${rules}`;
        document.documentElement.appendChild(style);
        return true;
    }

    function preparePresentation() {
        if (!installStyle() || !document.body) return false;
        hideFloatingChrome();
        return true;
    }

    window.todayNewsPresentation = preparePresentation;
    const installed = preparePresentation();
    if (!installed) {
        const observer = new MutationObserver(() => {
            if (preparePresentation()) observer.disconnect();
        });
        observer.observe(document, { childList: true, subtree: true });
        addEventListener('DOMContentLoaded', () => {
            observer.disconnect();
            preparePresentation();
        }, { once: true });
    }
    const floatingObserver = new MutationObserver(scheduleFloatingCheck);
    floatingObserver.observe(document, { subtree: true, childList: true, characterData: true,
        attributes: true, attributeFilter: ['class', 'style', 'aria-label', 'title'] });
    return installed;
})();
