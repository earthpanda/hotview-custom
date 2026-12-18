(() => {
    if (window.todayNewsZhihuPrefetch || location.hostname !== 'www.zhihu.com' ||
        !location.pathname.startsWith('/question/') || typeof IntersectionObserver !== 'function') return;
    window.todayNewsZhihuPrefetch = true;

    const maxConcurrent = 2;
    const maxImages = 24;
    const seen = new Set();
    let observed = new WeakSet();
    const queue = [];
    const inFlight = new Set();
    const scanRoots = new Set();
    let scanTimer = 0;
    let answersRoot = null;
    let discoveryTimer = 0;

    function imageUrl(image) {
        const value = image.getAttribute('data-actualsrc');
        if (!value) return null;
        let url;
        try { url = new URL(value, location.href); } catch { return null; }
        if (url.protocol !== 'https:' || !/^pic[^.]*\.zhimg\.com$/i.test(url.hostname)) return null;
        const match = url.pathname.match(/^\/50\/(v2-[a-z0-9]+)_720w\.jpg$/i);
        if (!match) return null;
        url.pathname = `/80/${match[1]}_1440w.webp`;
        return url.href;
    }

    function isPlaceholder(image) {
        return image.isConnected && (image.getAttribute('src') || '').startsWith('data:');
    }

    function drain() {
        if (document.hidden) return;
        while (inFlight.size < maxConcurrent && queue.length) {
            const { image, url } = queue.shift();
            if (!isPlaceholder(image)) continue;
            const preload = new Image();
            inFlight.add(preload);
            preload.onload = preload.onerror = () => {
                preload.onload = preload.onerror = null;
                inFlight.delete(preload);
                drain();
            };
            preload.src = url;
        }
    }

    const visibility = new IntersectionObserver(entries => {
        for (const entry of entries) {
            if (!entry.isIntersecting) continue;
            const image = entry.target;
            visibility.unobserve(image);
            if (!isPlaceholder(image) || seen.size >= maxImages) continue;
            const url = imageUrl(image);
            if (!url || seen.has(url)) continue;
            seen.add(url);
            queue.push({ image, url });
        }
        drain();
    }, { rootMargin: '2400px 0px' });

    function register(image) {
        if (!image.isConnected || !image.closest('.AnswerItem') || observed.has(image) || !imageUrl(image)) return;
        observed.add(image);
        visibility.observe(image);
    }

    function scan(root) {
        if (root instanceof HTMLImageElement && root.hasAttribute('data-actualsrc')) register(root);
        root.querySelectorAll?.('img[data-actualsrc]').forEach(register);
    }

    const changes = new MutationObserver(records => {
        for (const record of records) {
            for (const node of record.addedNodes) {
                if (!(node instanceof Element) || !node.isConnected) continue;
                if (node.matches('img[data-actualsrc]') || node.querySelector('img[data-actualsrc]')) {
                    scanRoots.add(node);
                }
            }
        }
        if (!scanRoots.size || scanTimer) return;
        scanTimer = setTimeout(() => {
            scanTimer = 0;
            for (const root of scanRoots) if (root.isConnected) scan(root);
            scanRoots.clear();
        }, 150);
    });
    function attachAnswersRoot() {
        discoveryTimer = 0;
        const root = document.querySelector('#QuestionAnswers-answers');
        if (root === answersRoot) return;
        changes.disconnect();
        answersRoot = root;
        if (!root) return;
        changes.observe(root, { childList: true, subtree: true });
        scan(root);
    }

    const rootDiscovery = new MutationObserver(() => {
        if (answersRoot?.isConnected || discoveryTimer) return;
        discoveryTimer = setTimeout(attachAnswersRoot, 150);
    });
    rootDiscovery.observe(document.documentElement, { childList: true, subtree: true });
    document.addEventListener('visibilitychange', () => {
        if (document.hidden) return;
        visibility.disconnect();
        observed = new WeakSet();
        if (answersRoot?.isConnected) scan(answersRoot);
        drain();
    });
    attachAnswersRoot();
})();
