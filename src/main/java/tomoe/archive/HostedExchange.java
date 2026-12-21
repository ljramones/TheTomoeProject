package tomoe.archive;

import com.google.gson.*;
import java.time.LocalDate;
import java.util.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.McpScope.check;

/** Bookkeeping for sequential legacy exchanges on one operator-owned, fixed-scope stream. */
final class HostedExchange {
    JsonObject initialOffer;
    private final Set<JsonElement> priorIds = new HashSet<>();
    private final Set<JsonElement> currentIds = new HashSet<>();
    private boolean saturated;

    static JsonObject offer(JsonObject params) {
        String version = need(params, "protocolVersion");
        check(version.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"));
        LocalDate.parse(version);
        var client = params.getAsJsonObject("clientInfo");
        need(client, "name");
        need(client, "version");
        var caps = params.getAsJsonObject("capabilities");
        for (var entry : caps.entrySet())
            check(entry.getValue().isJsonObject());
        if (caps.has("roots")) {
            var changed = caps.getAsJsonObject("roots").get("listChanged");
            check(changed == null || changed.isJsonPrimitive() && changed.getAsJsonPrimitive().isBoolean());
        }
        // Bind all offered capabilities and extension fields, including opaque metadata.
        // A progress token is local to one request and cannot change its authority.
        var identity = params.deepCopy();
        if (identity.has("_meta")) {
            var meta = identity.getAsJsonObject("_meta");
            var token = meta.remove("progressToken");
            check(token == null || token.isJsonPrimitive() && !token.getAsJsonPrimitive().isBoolean());
            if (meta.isEmpty()) identity.remove("_meta");
        }
        return identity;
    }

    void renew() {
        priorIds.addAll(currentIds);
        currentIds.clear();
    }

    boolean cancellable(JsonElement id) {
        // A late notification has only a request ID. Never let an ambiguous ID cancel
        // a later exchange. Bound the ledger and fail closed on cancellation if full.
        if (saturated || priorIds.contains(id)) return false;
        if (!currentIds.contains(id) && currentIds.size() + priorIds.size() >= 4096) {
            saturated = true;
            return false;
        }
        currentIds.add(id);
        return true;
    }
}
