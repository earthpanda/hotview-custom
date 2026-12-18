(() => {
    if (window !== window.top || !['http:', 'https:'].includes(location.protocol)) return false;
    if (window.todayNewsPresentation) return window.todayNewsPresentation();
    const { hostname, pathname } = location;
    const dismissedZhihuPrompts = new WeakSet();
    const userZhihuLoginAttribute = 'data-today-news-user-login';
    let userZhihuLogin = false;
    let sawUserZhihuLogin = false;
    let userZhihuLoginTimer = 0;

    function clearUserZhihuLogin() {
        userZhihuLogin = false;
        sawUserZhihuLogin = false;
        clearTimeout(userZhihuLoginTimer);
        document.documentElement.removeAttribute(userZhihuLoginAttribute);
    }

    function allowUserZhihuLogin() {
        userZhihuLogin = true;
        sawUserZhihuLogin = false;
        const viewport = window.visualViewport;
        document.documentElement.style.setProperty('--today-news-viewport-width', `${viewport?.width ?? innerWidth}px`);
        document.documentElement.style.setProperty('--today-news-viewport-height', `${viewport?.height ?? innerHeight}px`);
        document.documentElement.setAttribute(userZhihuLoginAttribute, '');
        clearTimeout(userZhihuLoginTimer);
        userZhihuLoginTimer = setTimeout(() => {
            if (!sawUserZhihuLogin) clearUserZhihuLogin();
        }, 10000);
    }
    const clsArticleCss = '.download-live-box, .scroll-share-box { display: none !important; }';
    const ifengArticleCss = `
        header[class^="index_header_"],
        div[style*="position: fixed"]:has(> div[c] > iframe):has(> img[src$="/close.png"]) {
            display: none !important;
        }
        header[class^="index_header_"] + div[class^="index_main_"] { padding-top: 0 !important; }
    `;
    const sourceRules = [
        {
            hosts: ['www.thepaper.cn', 'm.thepaper.cn'],
            path: /^\/newsDetail_forward_/,
            css: `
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
            `,
        },
        {
            hosts: ['wallstreetcn.com'],
            path: /^\/articles\//,
            css: `
            nav.sticky[class~="top-0"], a.fixed[class~="bottom-[0]"] { display: none !important; }
            `,
        },
        {
            hosts: ['www.cls.cn'],
            path: /^\/detail\//,
            css: clsArticleCss,
        },
        {
            hosts: ['api3.cls.cn'],
            path: /^\/share\/article\//,
            css: clsArticleCss,
        },
        {
            hosts: ['news.ifeng.com'],
            path: /^\/c\//,
            css: ifengArticleCss,
        },
        {
            hosts: ['original.ifeng.com'],
            path: /^\/c\//,
            css: `${ifengArticleCss}
            section[class^="index_bottom_box_"][aria-label="相关阅读"] { display: none !important; }
            `,
        },
        {
            hosts: ['v.ifeng.com'],
            path: /^\/c\//,
            css: `
            header[class^="index_header_"], header[class^="index_headerOut_"] { display: none !important; }
            `,
        },
        {
            hosts: ['tieba.baidu.com'],
            path: /^\/hottopic\/browse\/hottopic$/,
            css: `
            .page-content > .wise-navigation, .page-content > .wise-swan-publish,
            .na-topic-detail .title-guide > .guide-btn { display: none !important; }
            .page-content > .na-topic-detail { padding-top: 16px !important; }
            `,
        },
        {
            hosts: ['www.baidu.com', 'm.baidu.com'],
            path: /^\/s$/,
            css: '#page-hd.se-page-hd { display: none !important; }',
        },
        {
            hosts: ['mbd.baidu.com'],
            path: /^\/newspage\/data\/videoshare$/,
            css: '.drag-wrap.drag-bottom { display: none !important; }',
        },
        {
            hosts: ['www.zhihu.com'],
            path: /^\/question\//,
            css: `
            header.AppHeader, #root > div > .LoadingBar,
            .QuestionHeader-profile, .QuestionHeader-tags, .Question-sideColumn .AppBanner,
            body > div > div > div.css-i9srcr, body > div > div > div.css-woosw9,
            main.App-main .Card:has(> .Pc-card > .Banner-link .Banner-adTag-new),
            main.App-main .Pc-card:has(> .Banner-link .Banner-adTag-new),
            .QuestionHeader > .QuestionHeader-content > .QuestionHeader-side:has(.QuestionHeader-follow-status),
            div:has(> header.AppHeader) + div:empty:has(+ main.App-main) { display: none !important; }
            .QuestionHeader .QuestionHeader-title { margin-top: 0 !important; }
            html:not([data-today-news-user-login]) body:has(.QuestionHeader, .AnswerItem)
                .Modal-wrapper:has(.signFlowModal button.Modal-closeButton) {
                opacity: 0 !important; pointer-events: none !important;
            }
            html[data-today-news-user-login] .Modal-wrapper:has(.signFlowModal) {
                width: var(--today-news-viewport-width, 100vw) !important;
                height: var(--today-news-viewport-height, 100vh) !important;
            }
            `,
            dismissPrompts() {
                if (!document.querySelector('.QuestionHeader, .AnswerItem')) return;
                const prompts = document.querySelectorAll('.Modal.signFlowModal');
                if (userZhihuLogin) {
                    if (prompts.length) sawUserZhihuLogin = true;
                    else if (sawUserZhihuLogin) clearUserZhihuLogin();
                    return;
                }
                for (const prompt of prompts) {
                    const close = prompt.querySelector('button.Modal-closeButton');
                    if (!close?.getClientRects().length || dismissedZhihuPrompts.has(prompt)) continue;
                    dismissedZhihuPrompts.add(prompt);
                    close.click();
                }
            },
            isPromotion(element, text) {
                return !element.closest('main') &&
                    /^(?:登录知乎，您可以享受以下权益|登录即可查看\s*超\s*\d+\s*亿)/.test(text.trim());
            },
        },
    ];
    const source = sourceRules.find(({ hosts, path }) => hosts.includes(hostname) && path.test(pathname));

    const floatingLabels = /(?:(?:打开|下载)\s*(?:[\u3400-\u9fff]{0,8}\s*)?(?:APP|客户端)|(?:在|到)\s*APP\s*内|APP\s*内\s*查看|回到顶部|返回顶部|相关阅读|热门推荐|推广|广告)/i;
    const standaloneChrome = /(?:back.?top|go.?top|app.?banner|app.?download|download.?bar|open.?app|ad.?banner)/i;
    const otherFloatingNames = /(?:float|popup|bottom.?banner|recommend.*(?:bar|banner))/i;
    const floatingCandidates = '[class], [id], [style], [aria-label], [title]';
    const hiddenAttribute = 'data-today-news-floating';
    const changedFloatingElements = new Set();
    const addedFloatingRoots = new Set();
    let scheduledCheck = 0;

    function hideFloatingChrome(candidates) {
        if (!document.body) return;
        source?.dismissPrompts?.();
        for (const element of candidates ?? document.body.querySelectorAll(floatingCandidates)) {
            if (!(element instanceof HTMLElement) || !element.isConnected || element.hasAttribute(hiddenAttribute)) continue;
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
            if (floatingLabels.test(text) || standalone || source?.isPromotion?.(element, text)) {
                element.setAttribute(hiddenAttribute, '');
            }
        }
    }

    function scheduleFloatingCheck() {
        if (scheduledCheck) return;
        scheduledCheck = setTimeout(() => {
            scheduledCheck = 0;
            for (const root of addedFloatingRoots) {
                if (!root.isConnected) continue;
                let parent = root.parentElement;
                while (parent && !addedFloatingRoots.has(parent)) parent = parent.parentElement;
                if (parent) continue;
                for (const descendant of root.querySelectorAll(floatingCandidates)) changedFloatingElements.add(descendant);
            }
            addedFloatingRoots.clear();
            const candidates = [...changedFloatingElements];
            changedFloatingElements.clear();
            hideFloatingChrome(candidates);
        }, 100);
    }

    function installStyle() {
        if (!document.documentElement || !document.head) return false;
        if (document.getElementById('news-reading-style')) return true;

        const style = document.createElement('style');
        style.id = 'news-reading-style';
        style.textContent = `[${hiddenAttribute}] { display: none !important; }\n${source?.css ?? ''}`;
        document.documentElement.appendChild(style);
        return true;
    }

    function preparePresentation() {
        if (!installStyle() || !document.body) return false;
        hideFloatingChrome();
        return true;
    }

    window.todayNewsPresentation = preparePresentation;
    if (hostname === 'www.zhihu.com' && /^\/question\//.test(pathname)) {
        window.todayNewsAllowZhihuLogin = allowUserZhihuLogin;
    }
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
    const floatingObserver = new MutationObserver(records => {
        const changes = records.filter(({ target }) => target.id !== 'today-news-video-outline');
        if (!changes.length) return;
        for (const { target, addedNodes, type } of changes) {
            let element = target instanceof Element ? target : target.parentElement;
            while (element && element !== document.body && element !== document.documentElement) {
                changedFloatingElements.add(element);
                if (type === 'attributes') break;
                element = element.parentElement;
            }
            for (const node of addedNodes) {
                if (!(node instanceof Element) || !node.isConnected || node.id === 'today-news-video-outline') continue;
                changedFloatingElements.add(node);
                addedFloatingRoots.add(node);
            }
        }
        scheduleFloatingCheck();
    });
    floatingObserver.observe(document, { subtree: true, childList: true, characterData: true,
        attributes: true, attributeFilter: ['class', 'style', 'aria-label', 'title'] });
    return installed;
})();
