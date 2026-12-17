(() => {
    if (window.todayNewsVideoFocus || !document.documentElement) return;

    const isPaperArticle = ['www.thepaper.cn', 'm.thepaper.cn'].includes(location.hostname) &&
        location.pathname.startsWith('/newsDetail_forward_');
    const coverPlaySelector = '[class^="bigpic_play__"]';
    const candidates = isPaperArticle ? 'video, [class^="videoBox__"]' : 'video';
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

    function setFocus(element) {
        outline.hidden = !element;
        if (element === focusedVideo) return;
        if (focusedVideo) {
            resizeObserver?.unobserve(focusedVideo);
            focusedVideo.removeAttribute(focusAttribute);
            if (document.activeElement === focusedVideo) focusedVideo.blur();
        }
        focusedVideo = element;
        if (!element) return;
        resizeObserver?.observe(element);
        if (!element.hasAttribute('tabindex')) element.tabIndex = -1;
        if (element.localName !== 'video') {
            element.setAttribute('role', 'button');
            element.setAttribute('aria-label', '播放视频');
        }
        element.setAttribute(focusAttribute, '');
        element.focus({ preventScroll: true });
    }

    function updateFocus() {
        frame = 0;
        if (!active) return;
        let closest = null;
        let closestDistance = Infinity;
        for (const element of document.querySelectorAll(candidates)) {
            if (element.localName !== 'video' &&
                (element.querySelector('video') || !element.querySelector(coverPlaySelector))) continue;
            const rect = element.getBoundingClientRect();
            const visibleHeight = Math.min(rect.bottom, innerHeight) - Math.max(rect.top, 0);
            if (rect.width < 80 || rect.height < 45 || visibleHeight < Math.min(rect.height / 2, 120) ||
                rect.right <= 0 || rect.left >= innerWidth || getComputedStyle(element).visibility !== 'visible') continue;
            const distance = Math.abs((rect.top + rect.bottom) / 2 - innerHeight / 2);
            if (distance < closestDistance) {
                closest = element;
                closestDistance = distance;
            }
        }
        setFocus(closest);
        if (closest) {
            const rect = closest.getBoundingClientRect();
            outline.style.transform = `translate(${rect.left}px, ${rect.top}px)`;
            outline.style.width = `${rect.width}px`;
            outline.style.height = `${rect.height}px`;
        }
    }

    function scheduleFocus() {
        if (active && !frame) frame = requestAnimationFrame(updateFocus);
    }

    function closePlayer() {
        if (!isPaperArticle) return false;
        const close = document.querySelector('[class^="videoBox__"] > [class^="closeIcon__"]');
        if (!close?.getClientRects().length) return false;
        close.click();
        return true;
    }

    const observer = new MutationObserver(scheduleFocus);
    const resizeObserver = typeof ResizeObserver === 'function' ? new ResizeObserver(scheduleFocus) : null;
    window.todayNewsVideoFocus = {
        closePlayer,
        setActive(value) {
            if (value === active) return;
            active = value;
            if (active) {
                observer.observe(document.documentElement, { childList: true, subtree: true });
                scheduleFocus();
            } else {
                closePlayer();
                observer.disconnect();
                cancelAnimationFrame(frame);
                frame = 0;
                setFocus(null);
            }
        }
    };

    addEventListener('scroll', scheduleFocus, { capture: true, passive: true });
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

    addEventListener('keydown', event => {
        if (event.key !== 'Enter' || !event.isTrusted || !active || !focusedVideo ||
            document.activeElement !== focusedVideo) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        if (event.repeat) return;
        if (focusedVideo.localName !== 'video') {
            focusedVideo.querySelector(coverPlaySelector)?.click();
        } else if (focusedVideo.paused) {
            focusedVideo.play().catch(showPlaybackError);
        } else {
            focusedVideo.pause();
        }
    }, true);
})();
