// Run with node --test tools/scripts/epub_quote_ranges.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const source = fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/epub_reader.js'), 'utf8');
const start = source.indexOf('function readerTtsRangeForText(');
assert.ok(start >= 0);
const script = source.slice(start, source.indexOf('\n    }', start) + 6);
const range = vm.runInNewContext('(' + script + ')', {
    document: {createRange: () => ({
        setStart(node, offset) { this.start = node.base + offset; },
        setEnd(node, offset) { this.end = node.base + offset; }
    })},
    readerTtsBlockTextNodes: root => root.nodes,
    getComputedStyle: (el, pseudo) => ({
        content: el.generated ? (pseudo === '::before' ? 'open-quote' : 'close-quote') : 'normal',
        quotes: el.pairs || 'auto'
    })
});

function locate(parts, speech, hint = -1) {
    const root = {nodes: []};
    let text = '';
    for (const part of parts) {
        const [value, pairs] = Array.isArray(part) ? part : [part];
        const parentElement = Array.isArray(part) ? {generated: true, pairs, parentElement: root} : root;
        root.nodes.push({nodeValue: value, base: text.length, parentElement});
        text += value;
    }
    const hit = range(root, speech, hint);
    return hit && [text.slice(hit.start, hit.end), hit.start];
}

test('matches generated punctuation while retaining native DOM offsets', () => {
    for (const q of ['“Alpha”', '«\u00a0Alpha\u00a0»', '„Alpha“', '「Alpha」']) {
        assert.deepEqual(locate(['Read ', ['Alpha'], ' now'], 'Read ' + q + ' now'), ['Read Alpha now', 0]);
    }
});

test('handles author pairs, adjacent runs and an occurrence hint', () => {
    assert.deepEqual(locate([['a', '"<<" ">>"'], ['b']], '<<a>>「b」'), ['ab', 0]);
    assert.deepEqual(locate([['yes'], ' or ', ['yes']], '“yes”', 7), ['yes', 7]);
});

test('literal marks and keyword names remain significant', () => {
    assert.deepEqual(locate([['open-quote “yes”']], 'open-quote “yes”'), ['open-quote “yes”', 0]);
    assert.equal(locate(['plain', ['yes']], '“plain”yes'), null);
    assert.equal(locate([['Alpha']], 'Al“pha”'), null);
    assert.equal(locate([['yes', 'none']], '“yes”'), null);
    assert.equal(locate([['yes']], 'open-quoteyesclose-quote'), null);
});
