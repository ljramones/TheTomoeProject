package tomoe.archive;

import static tomoe.archive.Database.*;

import java.util.*;

final class TokenReport {
    private static class Total {
        long documents, words, tokens;
        void add(int wordCount, int tokenCount) {
            documents++;
            words += wordCount;
            tokens += tokenCount;
        }
    }
    static Object count(Database db, TokenCounter encoder) throws Exception {
        var records = db.rows("""
                SELECT f.alias,f.branch,p.id,p.words,p.raw FROM current_file f JOIN payload p ON p.id=f.payload
                WHERE f.status='extracted' AND f.branch!='trash' ORDER BY f.alias,f.branch,f.path
                """);
        var byProject = new TreeMap<String, Map<String, Total>>();
        var memo = new HashMap<Integer, Integer>();
        var all = new Total();
        var exact = new Total();
        for (var r : records) {
            int id = (int) r.get("id"), words = (int) r.get("words");
            Integer count = memo.get(id);
            if (count == null) {
                count = encoder.count(Retrieval.readable(str(r, "raw")));
                memo.put(id, count);
                exact.add(words, count);
            }
            all.add(words, count);
            byProject.computeIfAbsent(str(r, "alias"), k -> new TreeMap<>())
                    .computeIfAbsent(str(r, "branch"), k -> new Total())
                    .add(words, count);
        }
        return fields("tokenizer", encoder.identity(), "exact", encoder.exact(), "scope",
                "sum of independently encoded complete documents, readable table markers, no framing",
                "allOccurrences", all, "onePerExactDocument", exact, "byProjectAndBranch", byProject);
    }
}
