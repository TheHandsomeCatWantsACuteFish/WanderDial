package org.airdial.radio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared by catalog queries and saved lists. Display names and IDs stay untouched. */
final class StationSearch {
    private static final Pattern FM = Pattern.compile(
            "(?<!\\S)(?:fm\\s*(\\d{2,4}(?:\\.\\d{1,2})?)|(\\d{2,4}(?:\\.\\d{1,2})?)\\s*(?:fm|mhz))(?=\\s|$)");
    private static final Pattern CNR = Pattern.compile("(?<!\\S)cnr\\s+(\\d{1,2})(?=\\s|$)");
    private static final Pattern LATIN = Pattern.compile("[a-z]");

    static final class Term {
        final String text, joined;
        Term(String text) {
            this.text = text;
            String key = joinName(text);
            joined = key.length() >= 3 && LATIN.matcher(key).find() ? key : null;
        }
    }

    static String joinName(String name) {
        return name.replace(" ", "").replace("-", "").replace(".", "");
    }

    static List<Term> terms(String input) {
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replace('‐', '-').replace('‑', '-')
                .replace('–', '-').replace('—', '-').trim();
        Matcher fm = FM.matcher(normalized);
        StringBuffer query = new StringBuffer();
        while (fm.find()) {
            String number = fm.group(1) != null ? fm.group(1) : fm.group(2);
            // FM1039 and 103.9 FM refer to the same dial position. Bare numbers
            // and station names such as Jazz24 keep their original meaning.
            if (number.matches("(?:[789]\\d|10[0-8])\\d"))
                number = number.substring(0, number.length() - 1) + "." + number.substring(number.length() - 1);
            fm.appendReplacement(query, number);
        }
        fm.appendTail(query);
        String text = Language.RegionLabel.normalize(CNR.matcher(query).replaceAll("cnr$1"));
        List<Term> terms = new ArrayList<>();
        for (String word : text.split("\\s+")) if (!word.isEmpty()) terms.add(new Term(word));
        return terms;
    }
}
