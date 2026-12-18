import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { runInNewContext } from 'node:vm';

const script = readFileSync(new URL('../../app/src/main/assets/news-reader-zhihu-prefetch.js', import.meta.url), 'utf8');

function setup(urls, hidden = false) {
    const requests = [];
    const events = new Map();
    let intersection;

    class Element {
        constructor() { this.isConnected = true; }
        matches() { return false; }
        closest() { return {}; }
        querySelector() { return null; }
        querySelectorAll() { return []; }
    }
    class HTMLImageElement extends Element {
        constructor(url) {
            super();
            this.attributes = { src: 'data:image/svg+xml,placeholder', 'data-actualsrc': url };
        }
        getAttribute(name) { return this.attributes[name] ?? null; }
        hasAttribute(name) { return name in this.attributes; }
    }
    class IntersectionObserver {
        constructor(callback, options) { this.callback = callback; this.options = options; this.items = new Set(); intersection = this; }
        observe(element) { this.items.add(element); }
        unobserve(element) { this.items.delete(element); }
        disconnect() { this.items.clear(); }
        fire() { this.callback([...this.items].map(target => ({ target, isIntersecting: true }))); }
    }
    class MutationObserver {
        observe() {}
        disconnect() {}
    }
    class Image {
        set src(value) { this.url = value; requests.push(this); }
    }

    const images = urls.map(url => new HTMLImageElement(url));
    const root = new Element();
    root.querySelectorAll = () => images;
    const document = {
        hidden,
        documentElement: new Element(),
        querySelector: selector => selector === '#QuestionAnswers-answers' ? root : null,
        addEventListener: (name, callback) => events.set(name, callback),
    };
    const context = {
        document, Element, HTMLImageElement, IntersectionObserver, MutationObserver, Image, URL,
        location: { hostname: 'www.zhihu.com', pathname: '/question/123', href: 'https://www.zhihu.com/question/123' },
        setTimeout,
    };
    context.window = context;
    runInNewContext(script, context);
    return { document, events, images, intersection, requests };
}

const photo = id => `https://picx.zhimg.com/50/v2-${id}_720w.jpg?source=test`;

test('prefetches nearby answer images with at most two requests at once', () => {
    const state = setup([photo('abc'), photo('def'), photo('123'), photo('abc'),
        'https://example.com/50/v2-zzz_720w.jpg', 'https://picx.zhimg.com/50/v2-zzz_720w.png']);
    state.intersection.fire();
    assert.equal(state.intersection.options.rootMargin, '2400px 0px');
    assert.deepEqual(state.requests.map(request => request.url), [
        'https://picx.zhimg.com/80/v2-abc_1440w.webp?source=test',
        'https://picx.zhimg.com/80/v2-def_1440w.webp?source=test',
    ]);
    assert.equal(state.images[0].getAttribute('src'), 'data:image/svg+xml,placeholder');
    state.requests[0].onload();
    assert.equal(state.requests.length, 3);
    assert.equal(state.requests[2].url, 'https://picx.zhimg.com/80/v2-123_1440w.webp?source=test');
});

test('waits while hidden and skips an image the page has already loaded', () => {
    const state = setup([photo('abc'), photo('def'), photo('123')], true);
    state.intersection.fire();
    assert.equal(state.requests.length, 0);
    state.document.hidden = false;
    state.events.get('visibilitychange')();
    assert.equal(state.requests.length, 2);
    state.images[2].attributes.src = 'https://picx.zhimg.com/already-loaded.webp';
    state.requests[0].onload();
    assert.equal(state.requests.length, 2);
});

test('bounds the number of prefetched images per question', () => {
    const state = setup(Array.from({ length: 30 }, (_, index) => photo(index.toString(16))));
    state.intersection.fire();
    for (let index = 0; index < state.requests.length; index++) state.requests[index].onload();
    assert.equal(state.requests.length, 24);
});
