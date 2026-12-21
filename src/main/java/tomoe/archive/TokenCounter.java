package tomoe.archive;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

interface TokenCounter extends AutoCloseable {
    int count(String serialized) throws Exception;
    String identity();
    boolean exact();
    default void close() throws Exception {}

    static TokenCounter open(String config, boolean estimate) throws Exception {
        if (estimate == (config != null))
            throw new IllegalArgumentException("Choose --estimate or --tokenizer CONFIG.");
        if (!estimate) return BurrCounter.open(Path.of(config));
        return new TokenCounter() {
            public int count(String s) {
                return Math.ceilDiv(s.getBytes(StandardCharsets.UTF_8).length, 4);
            }
            public String identity() {
                return "estimate:utf8-bytes/4-rounded-up:v1";
            }
            public boolean exact() {
                return false;
            }
        };
    }
}
