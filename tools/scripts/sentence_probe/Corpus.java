import com.ibm.icu.text.BreakIterator;
import io.github.fpqc.doxa.epubreader.EnglishBoundaryVeto;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.parser.Parser;
import org.jsoup.select.NodeVisitor;

/** Local sentence comparison only. No EPUB text or filenames in the report. */
public class Corpus {
    private static final Pattern CANDIDATE = Pattern.compile(
        "\\b(?:[A-Z][a-z]{0,5}|[A-Z](?:\\.[A-Z])+)\\.\\s+(?=[A-Z])");
    private static final Pattern SPEECH = Pattern.compile(
        "(?<!\\w\\.\\w.)(?<!\\b[A-Z][a-z]{0,3}\\.)(?<!\\bMessrs\\.)(?<!\\bLieut\\.)" +
        "(?:(?<=\\.)(?![\\t\\p{Zs}]+\\p{Ll})|(?<=[?!\\n]))\\s+");
    private static final ThreadLocal<BreakIterator> ICU = ThreadLocal.withInitial(() ->
        BreakIterator.getSentenceInstance(Locale.forLanguageTag("en-US-u-ss-standard")));
    private static final AtomicInteger done = new AtomicInteger();
    private long files, blocks, chars, boundaries, oldVeto, newVeto, both;
    private String lang = "und";

    private void score(String text) {
        if (text.isBlank()) return;
        blocks++;
        chars += text.length();
        var it = ICU.get();
        it.setText(text);
        var candidates = CANDIDATE.matcher(text);
        int at = candidates.find() ? candidates.end() : -1;
        for (int pos = it.next(); pos > 0 && pos < text.length(); pos = it.next()) {
            boundaries++;
            while (at >= 0 && at < pos) at = candidates.find() ? candidates.end() : -1;
            boolean old = at == pos && !SPEECH.matcher(text).region(pos - 1, pos)
                .useTransparentBounds(true).matches();
            boolean veto = !EnglishBoundaryVeto.keep(text, pos);
            if (old) oldVeto++;
            if (veto) newVeto++;
            if (veto && old) both++;
        }
        it.setText("");
    }

    private void document(Document doc) {
        doc.select("script,style,noscript,template").remove();
        doc.body().traverse(new NodeVisitor() {
            final StringBuilder block = new StringBuilder();
            void flush() {
                if (!block.isEmpty()) {
                    score(block.toString().strip());
                    block.setLength(0);
                }
            }
            public void head(Node node, int depth) {
                if (node instanceof Element el && (el.isBlock() || el.normalName().equals("br"))) flush();
                if (node instanceof TextNode t) block.append(t.text());
            }
            public void tail(Node node, int depth) {
                if (node instanceof Element el && el.isBlock()) flush();
            }
        });
    }

    private static Document read(ZipFile zip, String path, Parser parser) throws IOException {
        var entry = zip.getEntry(path);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > 64_000_000) throw new IOException();
        try (var input = zip.getInputStream(entry)) {
            return Jsoup.parse(input, null, "", parser);
        }
    }

    private void scan(File file) throws Exception {
        try (var z = new ZipFile(file)) {
            String opf = read(z, "META-INF/container.xml", Parser.xmlParser())
                .selectFirst("rootfile").attr("full-path");
            var doc = read(z, opf, Parser.xmlParser());
            for (var el : doc.getAllElements()) {
                if (el.normalName().matches("(?:dc:)?language")) {
                    String code = el.text().strip().toLowerCase(Locale.ROOT).split("[-_ ]", 2)[0];
                    if (code.matches("[a-z]{2,3}")) lang = code.equals("eng") ? "en" : code;
                    break;
                }
            }
            Map<String, Element> refs = new HashMap<>();
            for (var el : doc.select("manifest item")) refs.put(el.id(), el);
            URI base = new URI(null, null, "/" + opf, null);
            var items = doc.select("spine itemref");
            if (items.isEmpty()) throw new IOException();
            for (var ref : items) {
                var item = Objects.requireNonNull(refs.get(ref.attr("idref")));
                String media = item.attr("media-type");
                if (!media.contains("html") && !media.contains("xml")) continue;
                URI target = base.resolve(item.attr("href").replace(" ", "%20")).normalize();
                if (target.isAbsolute() || target.getAuthority() != null) throw new IOException();
                document(read(z, target.getPath().substring(1), Parser.htmlParser()));
                files++;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var lines = Files.readAllLines(Path.of(args[0]));
        int threads = Integer.parseInt(args[2]);
        long start = System.nanoTime();
        try (var out = new PrintWriter(Files.newBufferedWriter(Path.of(args[1])));
             var pool = Executors.newFixedThreadPool(threads)) {
            out.println("id\tpool\tlang\tstatus\tfiles\tblocks\tutf16\ticu\toldVeto\tnewVeto\tboth");
            var order = new ArrayList<Integer>();
            for (int i = 0; i < lines.size(); i++) order.add(i);
            Collections.shuffle(order, new Random(718));
            for (int id : order) pool.execute(() -> {
                String[] row = lines.get(id).split("\t", 2);
                var c = new Corpus();
                String status;
                try {
                    c.scan(new File(row[1]));
                    status = c.blocks > 0 ? "ok" : "empty";
                } catch (Exception e) { status = e.getClass().getSimpleName(); }
                synchronized (out) {
                    out.println(id+"\t"+row[0]+"\t"+c.lang+"\t"+status+"\t"+c.files+"\t"+c.blocks+"\t"+
                        c.chars+"\t"+c.boundaries+"\t"+c.oldVeto+"\t"+c.newVeto+"\t"+c.both);
                    int n = done.incrementAndGet();
                    if (n % 100 == 0 || n == lines.size()) {
                        out.flush();
                        System.out.printf(Locale.ROOT, "%d/%d in %.1fs%n", n, lines.size(), (System.nanoTime()-start)/1e9);
                    }
                }
            });
        }
        if (done.get() != lines.size()) throw new IllegalStateException("Incomplete run");
    }
}
