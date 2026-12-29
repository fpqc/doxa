// Run with node --test tools/scripts/web-search-motion.test.cjs
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { runInNewContext } = require('node:vm');

const source = readFileSync(join(__dirname, '../../app/src/main/assets/epub_reader.js'), 'utf8');
const motion = source.slice(source.indexOf('window.clearSearchHighlights ='),
    source.indexOf('window.scrollToChunkOccurrence ='));

function viewport(reduced = false) {
    const root = { scrollTop: 0, clientHeight: 600, scrollHeight: 8600 };
    const listeners = new Map();
    const frames = new Map();
    let id = 0;
    const window = {
        addEventListener: (name, callback) => listeners.set(name, callback),
        removeEventListener: name => listeners.delete(name),
        matchMedia: () => ({ matches: reduced }),
        requestAnimationFrame: callback => frames.set(++id, callback) && id,
        cancelAnimationFrame: key => frames.delete(key),
        scrollTo: ({ top }) => { root.scrollTop = top; },
    };
    const document = { scrollingElement: root, querySelectorAll: () => [] };
    const scope = { window, document, performance: { now: () => 0 } };
    runInNewContext(motion, scope);
    function jump(to, animate = true) {
        const target = {
            isConnected: true,
            getBoundingClientRect: () => ({ top: to + 290 - root.scrollTop, bottom: to + 310 - root.scrollTop }),
            scrollIntoView: () => { root.scrollTop = to; },
        };
        scope.centerSearchTarget(target, animate);
        return target;
    }
    function tick(time) {
        const callbacks = Array.from(frames.values());
        frames.clear();
        callbacks.forEach(callback => callback(time));
        return root.scrollTop;
    }
    function idle() {
        assert.equal(frames.size, 0);
        assert.equal(listeners.size, 0);
    }
    return { jump, tick, idle, listeners, window };
}

test('near and distant jumps are symmetric and bounded in both directions', () => {
    for (const to of [30, 6000, 9500]) {
        const { jump, tick, idle } = viewport();
        const end = Math.min(to, 8000);
        jump(to);
        const early = tick(62.5);
        assert.ok(early > 0 && early < end / 4);
        assert.ok(Math.abs(tick(125) - end / 2) < 1);
        assert.ok(Math.abs(tick(187.5) + early - end) < 1);
        assert.equal(tick(250), end);
        idle();
        jump(-500);
        assert.ok(Math.abs(tick(125) - end / 2) < 1);
        assert.equal(tick(260), 0);
        idle();
    }
});

test('retarget from the current frame and release on user input, clear or removal', () => {
    const { jump, tick, idle, listeners, window } = viewport();
    jump(5000);
    const here = tick(125);
    jump(500);
    assert.ok(Math.abs(tick(125) - (here + 500) / 2) < 1);
    const stop = tick(140);
    listeners.get('touchstart')();
    assert.equal(tick(250), stop);
    idle();
    jump(1000);
    window.clearSearchHighlights();
    idle();
    jump(1000).isConnected = false;
    assert.equal(tick(250), stop);
    idle();
});

test('instant paths do not leave a pending frame', () => {
    for (const reduced of [true, false]) {
        const { jump, tick, idle } = viewport(reduced);
        jump(400, reduced);
        idle();
        assert.equal(tick(0), 400);
    }
});

test('Done finishes an active jump before highlights are removed', () => {
    const { jump, tick, idle, window } = viewport();
    jump(3500);
    tick(60);
    window.readerSearchFinish();
    window.clearSearchHighlights();
    assert.equal(tick(250), 3500);
    idle();
});

test('a selected occurrence supersedes either pending chapter reset frame', () => {
    for (const before of [0, 1, 2]) {
        const frames = [];
        const positions = [];
        const window = { scrollTo: () => positions.push('top') };
        const chunk = {
            innerHTML: 'chapter',
            querySelectorAll: () => [],
            scrollIntoView: () => positions.push('match'),
        };
        const scope = {
            document: { getElementById: () => null, querySelector: () => chunk },
            window, requestAnimationFrame: fn => frames.push(fn), setTimeout: () => {},
        };
        runInNewContext(source.slice(source.indexOf('window.scrollToChapterStart ='),
            source.indexOf('window.scrollToChapterEnd =')), scope);
        runInNewContext(source.slice(source.indexOf('window.clearSearchHighlights ='),
            source.indexOf('/**\n     * The raw character position')), scope);
        window.scrollToChapterStart();
        for (let i = 0; i < before; i++) frames.shift()();
        window.scrollToChunkOccurrence(0, 0);
        while (frames.length) frames.shift()();
        assert.deepEqual(positions, [...Array(before).fill('top'), 'match']);
    }
});
