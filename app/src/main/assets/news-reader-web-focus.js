(() => {
    if (window.todayNewsWebFocus || !document.documentElement) return;

    const isPaperArticle = ['www.thepaper.cn', 'm.thepaper.cn'].includes(location.hostname) &&
        location.pathname.startsWith('/newsDetail_forward_');
    const isIfengArticle = ['news.ifeng.com', 'original.ifeng.com'].includes(location.hostname) &&
        location.pathname.startsWith('/c/');
    const isZhihuQuestion = location.hostname === 'www.zhihu.com' && location.pathname.startsWith('/question/');
    const isBaiduVideo = location.hostname === 'mbd.baidu.com' && location.pathname === '/newspage/data/videoshare';
    const coverPlaySelector = '[class^="bigpic_play__"]';
    const embeddedPlayerSelector = '.amos-video-player .xgplayer, .cos-rich-video-player';
    const startPlaybackSelector = 'xg-start.xgplayer-start, .cos-rich-video-player-play-icon-type-play';
    const baiduRetry = 'div:has(> .hplayer) > div:not(.hplayer)';
    const ifengExpand = 'article > div[class^="index_tip_"]';
    const remainingAnswers = '#QuestionAnswers-answers > .Card.ViewAll';
    const zhihuLoginClose = '.signFlowModal button.Modal-closeButton';
    const zhihuLoginActions = '.signFlowModal button, .signFlowModal a[href], .signFlowModal input:not([type="hidden"])';
    const zhihuCommentClose = '.CommentListModal > button[aria-label="关闭"]';
    const zhihuExpand = 'button.QuestionRichText-more, button.ContentItem-expandButton, button[data-content-toggle-placement="actions"]';
    const zhihuActions = `${remainingAnswers}, .CommentListModal button, main button, main a[href]`;
    const candidates = ['video', embeddedPlayerSelector];
    if (isPaperArticle) candidates.push('[class^="videoBox__"]');
    if (isIfengArticle) candidates.push(ifengExpand);
    if (isZhihuQuestion) candidates.push(zhihuActions);
    if (isBaiduVideo) candidates.push(baiduRetry);
    const candidateSelector = candidates.join(', ');
    const isIfengExpand = element => isIfengArticle && element.matches(ifengExpand) &&
        /^(?:点击)?(?:展开|展示|显示|查看|阅读)全文$/.test(element.textContent.replace(/\s/g, ''));
    const isZhihuAction = element => isZhihuQuestion && (element.matches(
        `${remainingAnswers}, ${zhihuCommentClose}, ${zhihuExpand}, ${zhihuLoginActions}`
    ) || (element.matches('main button, main a[href], .CommentListModal button') &&
        /^(?:显示全部|阅读全文|展开全文|收起全文|收起回答|收起评论|(?:\d+\s*条)?评论|(?:查看(?:全部|更多)?|展开其他)\s*\d+\s*条(?:评论|回复)|(?:查看更多|查看全部)(?:\s*\d+\s*个?)?(?:回答|答案|内容)?)(?:\s|$)/
            .test(element.textContent.replace(/[\u200B-\u200D\uFEFF]/g, '').trim())));
    const isBaiduRetry = element => isBaiduVideo && element.matches(baiduRetry) &&
        /^视频播放失败[，,]?\s*请重试$/.test(element.textContent.trim());
    const isPageAction = element => isIfengExpand(element) || isZhihuAction(element) || isBaiduRetry(element);
    const focusAttribute = 'data-today-news-video-focus';
    const style = document.createElement('style');
    style.textContent = `
        #today-news-video-outline { position: fixed; z-index: 2147483647; top: 0; left: 0;
            box-sizing: border-box; border: 4px solid #e6767e; pointer-events: none; }
        #today-news-video-status { position: fixed; z-index: 1000; bottom: 24px; left: 50%;
            transform: translateX(-50%); background: #242021; color: #fff; border-radius: 8px;
            padding: 8px 16px; font: 18px/1.4 sans-serif; pointer-events: none; }
    `;
    (document.head || document.documentElement).appendChild(style);
    const outline = document.createElement('div');
    outline.id = 'today-news-video-outline';
    outline.hidden = true;
    outline.setAttribute('aria-hidden', 'true');
    document.documentElement.appendChild(outline);

    let active = false;
    let focusedVideo = null;
    let frame = 0;
    let scrollChangedFocus = false;
    let expansionDirection = 0;
    let previousScrollTop = window.scrollY;
    let cachedControls = null;
    let commentScroller = null;

    function setFocus(element) {
        if (element === focusedVideo) return;
        outline.hidden = !element;
        if (focusedVideo) {
            resizeObserver?.unobserve(focusedVideo);
            focusedVideo.removeAttribute(focusAttribute);
            if (document.activeElement === focusedVideo) focusedVideo.blur();
        }
        focusedVideo = element;
        if (!element) return;
        resizeObserver?.observe(element);
        if (element.matches(remainingAnswers) || isIfengExpand(element) || isBaiduRetry(element)) {
            element.tabIndex = -1;
            element.setAttribute('role', 'button');
        } else if (!isPageAction(element)) {
            if (!element.hasAttribute('tabindex')) element.tabIndex = -1;
            if (element.localName !== 'video') {
                element.setAttribute('role', 'button');
                element.setAttribute('aria-label', '播放视频');
            }
        }
        element.setAttribute(focusAttribute, '');
        element.focus({ preventScroll: true });
    }

    function collectControls(root, selector) {
        const controls = [];
        for (const element of root.querySelectorAll(selector)) {
            const isAction = isPageAction(element);
            const isEmbeddedPlayer = element.matches(embeddedPlayerSelector);
            if (element.localName === 'video' && element.closest(embeddedPlayerSelector)) continue;
            if (element.localName !== 'video' && !isEmbeddedPlayer && !isAction &&
                (element.querySelector('video') || !element.querySelector(coverPlaySelector))) continue;
            controls.push({ element, isAction, isEmbeddedPlayer });
        }
        return controls;
    }

    function focusViewport() {
        const viewport = isZhihuQuestion ? window.visualViewport : null;
        const top = viewport?.offsetTop ?? 0;
        const left = viewport?.offsetLeft ?? 0;
        return {
            top,
            left,
            bottom: top + (viewport?.height ?? innerHeight),
            right: left + (viewport?.width ?? innerWidth),
        };
    }

    function visibleControls() {
        const login = visibleZhihuLogin();
        const modal = visibleCommentModal();
        const root = login || modal || document;
        if (cachedControls?.root !== root) {
            const selector = login ? 'button, a[href], input:not([type="hidden"])' : modal ? 'button' : candidateSelector;
            cachedControls = { root, controls: collectControls(root, selector) };
        }

        const controls = [];
        const viewport = focusViewport();
        for (const { element, isAction, isEmbeddedPlayer } of cachedControls.controls) {
            const rect = element.getBoundingClientRect();
            const visibleHeight = Math.min(rect.bottom, viewport.bottom) - Math.max(rect.top, viewport.top);
            if (rect.width < (isAction ? 24 : 80) || rect.height < (isAction ? 16 : 45) ||
                visibleHeight < Math.min(rect.height / 2, 120) ||
                rect.right <= viewport.left || rect.left >= viewport.right || getComputedStyle(element).visibility !== 'visible') continue;
            if (isEmbeddedPlayer && !element.querySelector(`video, ${startPlaybackSelector}`)) continue;
            controls.push({ element, isAction, rect });
        }
        return controls;
    }

    function alignOutline(rect) {
        const transform = `translate(${rect.left}px, ${rect.top}px)`;
        const width = `${rect.width}px`;
        const height = `${rect.height}px`;
        if (outline.style.transform !== transform) outline.style.transform = transform;
        if (outline.style.width !== width) outline.style.width = width;
        if (outline.style.height !== height) outline.style.height = height;
    }

    function updateFocus() {
        frame = 0;
        if (!active) return;
        const preferExpansion = scrollChangedFocus;
        const direction = expansionDirection;
        scrollChangedFocus = false;
        const visible = visibleControls();
        const login = visibleZhihuLogin();
        if (login && !login.contains(focusedVideo)) {
            const close = visible.find(({ element }) => element.matches(zhihuLoginClose));
            if (close) {
                setFocus(close.element);
                alignOutline(close.rect);
                return;
            }
        }
        const currentAction = visible.find(({ element, isAction }) => isAction && element === focusedVideo);
        if (currentAction && !preferExpansion) {
            alignOutline(currentAction.rect);
            return;
        }
        const expansions = preferExpansion ? visible.filter(({ element, isAction }) => isAction &&
            (element.matches(`${zhihuExpand}, ${remainingAnswers}`) ||
                /^(?:阅读全文|展开全文)/.test(element.textContent.trim()))) : [];
        const viewport = focusViewport();
        let anchor = (viewport.top + viewport.bottom) / 2;
        if (expansions.length && direction) anchor = direction < 0 ? viewport.top : viewport.bottom;
        let closest = null;
        let closestDistance = Infinity;
        for (const control of expansions.length ? expansions : visible) {
            const { rect } = control;
            const distance = Math.abs((rect.top + rect.bottom) / 2 - anchor);
            if (distance < closestDistance) {
                closest = control;
                closestDistance = distance;
            }
        }
        setFocus(closest?.element ?? null);
        if (closest) alignOutline(closest.rect);
    }

    function scheduleFocus() {
        if (active && !frame) frame = requestAnimationFrame(updateFocus);
    }

    function onScroll(event) {
        if (active && isZhihuQuestion && (event.target === document || event.target === window)) {
            const direction = Math.sign(window.scrollY - previousScrollTop);
            if (direction) expansionDirection = direction;
            previousScrollTop = window.scrollY;
            scrollChangedFocus = true;
        }
        scheduleFocus();
    }

    function visibleCommentModal() {
        if (!isZhihuQuestion) return null;
        const modal = document.querySelector('.CommentListModal');
        return modal?.getClientRects().length ? modal : null;
    }

    function visibleZhihuLogin() {
        if (!isZhihuQuestion || !document.documentElement.hasAttribute('data-today-news-user-login')) return null;
        const modal = document.querySelector('.signFlowModal');
        return modal?.getClientRects().length ? modal : null;
    }

    function canScroll(element) {
        return element.clientHeight > 0 && element.scrollHeight > element.clientHeight &&
            ['scroll', 'auto'].includes(getComputedStyle(element).overflowY);
    }

    function scrollReader(offset) {
        if (!isZhihuQuestion) return false;
        if (visibleZhihuLogin()) {
            const actions = visibleControls().filter(({ isAction }) => isAction);
            if (actions.length) {
                const current = actions.findIndex(({ element }) => element === focusedVideo);
                const next = actions[(current + (offset > 0 ? 1 : -1) + actions.length) % actions.length];
                setFocus(next.element);
                alignOutline(next.rect);
            }
            return true;
        }
        const modal = visibleCommentModal();
        if (!modal) {
            commentScroller = null;
            window.scrollBy({ top: offset, behavior: 'instant' });
            if (active) {
                scrollChangedFocus = true;
                expansionDirection = Math.sign(offset);
            }
            scheduleFocus();
            return true;
        }
        if (!commentScroller || !modal.contains(commentScroller) || !canScroll(commentScroller)) {
            commentScroller = [...modal.querySelectorAll('div')].find(canScroll);
        }
        commentScroller?.scrollBy({ top: offset, behavior: 'instant' });
        return true;
    }

    function closeZhihuLogin() {
        const close = visibleZhihuLogin()?.querySelector('button.Modal-closeButton');
        if (close?.getClientRects().length) {
            close.click();
            return true;
        }
        return false;
    }

    function closeReadingOverlay() {
        if (closeZhihuLogin()) return true;
        if (visibleCommentModal()) {
            const close = document.querySelector(zhihuCommentClose);
            if (close) {
                close.click();
                return true;
            }
        }
        if (!isPaperArticle) return false;
        const close = document.querySelector('[class^="videoBox__"] > [class^="closeIcon__"]');
        if (!close?.getClientRects().length) return false;
        close.click();
        return true;
    }

    const zhihuControlNodes = 'button, a[href], video, .ViewAll, .CommentListModal';
    const observer = new MutationObserver(records => {
        if (isZhihuQuestion) {
            const controlsChanged = records.some(({ target, addedNodes, removedNodes }) => {
                const element = target instanceof Element ? target : target.parentElement;
                return element?.closest(zhihuControlNodes) || [...addedNodes, ...removedNodes].some(node =>
                    node instanceof Element && (node.matches(zhihuControlNodes) || node.querySelector(zhihuControlNodes)));
            });
            if (controlsChanged) cachedControls = null;
        } else cachedControls = null;
        scheduleFocus();
    });
    const resizeObserver = typeof ResizeObserver === 'function' ? new ResizeObserver(scheduleFocus) : null;
    window.todayNewsWebFocus = {
        closeReadingOverlay,
        closeZhihuLogin,
        scrollReader,
        setActive(value) {
            if (value === active) return;
            active = value;
            if (active) {
                previousScrollTop = window.scrollY;
                observer.observe(document.documentElement, {
                    childList: true, subtree: true, characterData: isZhihuQuestion || isBaiduVideo,
                });
                scheduleFocus();
            } else {
                if (isPaperArticle) closeReadingOverlay();
                observer.disconnect();
                cancelAnimationFrame(frame);
                frame = 0;
                scrollChangedFocus = false;
                expansionDirection = 0;
                cachedControls = null;
                commentScroller = null;
                setFocus(null);
            }
        }
    };

    addEventListener('scroll', onScroll, { capture: true, passive: true });
    addEventListener('resize', scheduleFocus);

    function showPlaybackError() {
        if (!active || document.getElementById('today-news-video-status')) return;
        const status = document.createElement('div');
        status.id = 'today-news-video-status';
        status.setAttribute('role', 'status');
        status.textContent = '视频暂时无法播放';
        document.body.appendChild(status);
        setTimeout(() => status.remove(), 2500);
    }

    function toggleVideo(video) {
        if (video.paused) video.play().catch(showPlaybackError);
        else video.pause();
    }

    addEventListener('keydown', event => {
        if (!event.isTrusted || !active) return;
        if (event.key === 'ArrowRight' && isZhihuQuestion) {
            const actions = visibleControls().filter(({ isAction }) => isAction);
            if (!actions.length) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            const current = actions.findIndex(({ element }) => element === focusedVideo);
            const next = actions[(current + 1) % actions.length];
            setFocus(next.element);
            alignOutline(next.rect);
            return;
        }
        if (event.key !== 'Enter' || !focusedVideo || document.activeElement !== focusedVideo) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        if (event.repeat) return;
        if (isPageAction(focusedVideo)) {
            if (focusedVideo.matches(remainingAnswers)) window.todayNewsAllowZhihuLogin?.();
            focusedVideo.click();
        } else if (focusedVideo.matches(embeddedPlayerSelector)) {
            const video = focusedVideo.querySelector('video');
            const start = focusedVideo.querySelector(startPlaybackSelector);
            if (start && (!video || focusedVideo.classList.contains('xgplayer-nostart'))) start.click();
            else if (video) toggleVideo(video);
        } else if (focusedVideo.localName !== 'video') {
            focusedVideo.querySelector(coverPlaySelector)?.click();
        } else {
            toggleVideo(focusedVideo);
        }
    }, true);
})();
