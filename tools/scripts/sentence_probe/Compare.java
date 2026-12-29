import io.github.fpqc.doxa.epubreader.EnglishBoundaryVeto;
import java.nio.charset.StandardCharsets;
import java.text.BreakIterator;
import java.util.*;
import java.util.stream.Collectors;
import opennlp.tools.sentdetect.*;

class Compare {
    public static void main(String[] args) throws Exception {
        var input = Compare.class.getResourceAsStream("/opennlp-en-ud-ewt-sentence-1.3-2.5.4.bin");
        var model = new SentenceDetectorME(new SentenceModel(Objects.requireNonNull(input)));
        var jdk = BreakIterator.getSentenceInstance(Locale.ENGLISH);
        var icu = com.ibm.icu.text.BreakIterator.getSentenceInstance(Locale.ENGLISH);
        var standard = com.ibm.icu.text.BreakIterator.getSentenceInstance(
            Locale.forLanguageTag("en-US-u-ss-standard"));
        var speech = java.util.regex.Pattern.compile(args[0]);
        var reader = new Scanner(System.in, StandardCharsets.UTF_8);
        while (reader.hasNextLine()) {
            String text = reader.nextLine();
            jdk.setText(text);
            var ends = new StringJoiner(",");
            for (int i = jdk.next(); i > 0 && i < text.length(); i = jdk.next()) ends.add("" + i);
            var ml = Arrays.stream(model.sentPosDetect(text)).skip(1)
                .map(s -> "" + s.getStart()).collect(Collectors.joining(","));
            var regex = speech.matcher(text).results().map(m -> "" + m.end()).collect(Collectors.joining(","));
            System.out.println(ends + ";" + offsets(icu, text) + ";" + offsets(standard, text) + ";" + ml + ";" + regex + ";" + offsets(standard, text, true));
        }
    }

    private static String offsets(com.ibm.icu.text.BreakIterator iter, String text) {
        return offsets(iter, text, false);
    }

    private static String offsets(com.ibm.icu.text.BreakIterator iter, String text, boolean filter) {
        iter.setText(text);
        var result = new StringJoiner(",");
        for (int i = iter.next(); i > 0 && i < text.length(); i = iter.next()) {
            if (!filter || EnglishBoundaryVeto.keep(text, i)) result.add("" + i);
        }
        return result.toString();
    }
}
