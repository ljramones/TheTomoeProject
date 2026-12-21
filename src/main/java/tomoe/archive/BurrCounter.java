package tomoe.archive;

import java.io.*;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import tomoe.ArchiveSource;

/** Optional local BurrToken runtime. Pin the qualified artifacts before loading any code or vocabulary. */
final class BurrCounter implements TokenCounter {
    private static final String PACKAGE = "org.dynamisengine.burrtoken.";
    private static final String RUNTIME = "faa195cc845f508961c0aeaf57d2b5209e4f1fda65dc4ae8ebce2818f0825692";
    private static final String VOCABULARY = "d4b6fbfa3f2273b96f23eec8e449afa58885e73def20d85442d86d564bddfd2c";
    private static final String DEFINITION =
            "burr.llama31-bpe.v1:18dce9a168352b6fb4fbcd86a0a0355b68b3488f16db6a889e3c70370594d3e3";
    record Config(String jar, String definition) {}
    private final URLClassLoader loader;
    private final Object tokenizer, raw;
    private final Method encode;

    private BurrCounter(URLClassLoader loader, byte[] bytes) throws Exception {
        this.loader = loader;
        var definition = loader.loadClass(PACKAGE + "TokenizerDefinition");
        var api = loader.loadClass(PACKAGE + "Tokenizer");
        var options = loader.loadClass(PACKAGE + "EncodeOptions");
        try (var input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int bos = input.readInt(), eos = input.readInt();
            var vocabulary = new String[input.readInt()];
            int[] types = new int[vocabulary.length];
            for (int i = 0; i < types.length; i++) {
                vocabulary[i] = string(input);
                types[i] = input.readInt();
            }
            var merges = new String[input.readInt()];
            for (int i = 0; i < merges.length; i++) merges[i] = string(input);
            var def = definition
                              .getConstructor(String.class, String.class, Map.class, String[].class, int[].class,
                                      String[].class, int.class, int.class)
                              .newInstance("gpt2", "llama-bpe", Map.of(), vocabulary, types, merges, bos, eos);
            tokenizer = api.getMethod("prepare", definition, String.class).invoke(null, def, DEFINITION);
        }
        raw = options.getConstructor(boolean.class, boolean.class).newInstance(false, false);
        encode = api.getMethod("encode", String.class, options);
        // Ordered IDs from the independent llama.cpp raw-input conformance ledger.
        verify(" coffee! \n", 11033, 0, 720);
        verify("Québec et Gaspésie", 66806, 17106, 1880, 480, 13671, 5512, 648);
        verify("abc世界", 13997, 102616);
        verify("<|eot_id|>", 27, 91, 68, 354, 851, 91, 29);
    }

    static BurrCounter open(Path config) throws Exception {
        if (!Files.isRegularFile(config)) throw new IOException("Missing local Burr tokenizer configuration.");
        Config settings = Database.JSON.fromJson(Files.readString(config), Config.class);
        if (settings == null || settings.jar() == null || settings.definition() == null)
            throw new IOException("Tokenizer config requires jar and definition paths.");
        Path base = config.toAbsolutePath().getParent();
        Path jar = base.resolve(settings.jar());
        checked(jar, RUNTIME, 200_000);
        byte[] data = checked(base.resolve(settings.definition()), VOCABULARY, 16_000_000);
        var loader =
                new URLClassLoader(new java.net.URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        try {
            return new BurrCounter(loader, data);
        } catch (Exception | LinkageError e) {
            loader.close();
            throw new IOException("Local BurrToken 1.1.0 or Llama 3.1 conformance check failed.", e);
        }
    }

    private static byte[] checked(Path path, String digest, int limit) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) > limit)
            throw new IOException("Missing or invalid local tokenizer artifact.");
        var bytes = Files.readAllBytes(path);
        if (!ArchiveSource.hash(bytes).equals(digest))
            throw new IOException("Tokenizer artifact fingerprint mismatch.");
        return bytes;
    }
    private static String string(DataInputStream in) throws IOException {
        return new String(in.readNBytes(in.readInt()), StandardCharsets.UTF_8);
    }
    private void verify(String text, int... ids) throws Exception {
        if (!Arrays.equals(ids, (int[]) encode.invoke(tokenizer, text, raw)))
            throw new IOException("Token ID mismatch.");
    }
    public int count(String serialized) throws Exception {
        return ((int[]) encode.invoke(tokenizer, serialized, raw)).length;
    }
    public String identity() {
        return "BurrToken/1.1.0 " + DEFINITION + "; no BOS/EOS, no special parsing";
    }
    public boolean exact() {
        return true;
    }
    public void close() throws IOException {
        loader.close();
    }
}
