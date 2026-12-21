package tomoe.archive;

import com.google.gson.*;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;

/**
 * Read the director subset of 008. Private beat descriptions, spans' wording and author signals never enter this
 * projection.
 */
final class McpDirector {
    static final String HEADS = """
        with current as (select n.handle,n.body from narrative_change n join
        (select handle,max(batch) as batch from narrative_change group by handle) h using(handle,batch)
        where n.body is not null)
        """;
    static Object brief(McpScope s) throws Exception {
        return brief(s, need(s.config, "telling"), need(s.config, "placement"));
    }
    static Object brief(McpScope s, String telling, String point) throws Exception {
        var db = s.db;
        var place = db.rows(HEADS + """
            select j.key as pos,j.value ->> '$.beat' as beat,t.body ->> '$.policy' as policy
            from current t,json_each(t.body,'$.placements') j where t.handle=? and t.body ->> '$.type'='telling'
            and j.value ->> '$.id'=?
            """, telling, point);
        var lines = new ArrayList<String>();
        if (place.size() == 1) {
            var p = place.getFirst();
            String beat = str(p, "beat"), policy = str(p, "policy");
            var refs = db.rows(HEADS
                            + ("select j.value ->> '$.ref' as ref from current b,json_each(b.body,'$.spans') j "
                                    + "where b.handle=? and b.body ->> '$.planned'=0 order by j.key"),
                    beat);
            boolean current = !refs.isEmpty();
            for (var r : refs) current &= GraphStore.visible(db, str(r, "ref"), null);
            if (current) {
                var grants = GraphStore.grants(db, "author");
                var signals = db.rows(HEADS + """
                    select d.handle,j.key as n,j.value ->> '$.span' as span,j.value ->> '$.basis' as basis,
                    coalesce(j.value ->> '$.proposition', d.body ->> '$.thread') as proposition
                    from current d,json_each(d.body,'$.signals') j
                    where d.body ->> '$.type'='intent' and d.body ->> '$.status'='accepted'
                    and d.body ->> '$.beat'=? and ? in(select value from json_each(d.body,'$.scope'))
                    and j.value ->> '$.view'='director' order by d.handle,j.key
                    """, beat, policy);
                for (var signal : signals) {
                    String ref = str(refs.get(((Number) signal.get("span")).intValue()), "ref");
                    if (!s.permitted(ref) || !GraphStore.visible(db, ref, grants))
                        continue;
                    if ("confirm".equals(signal.get("basis"))) {
                        var bounds = db.rows(HEADS
                                        + ("select b.value from current t,json_each(t.body,'$.boundaries') b "
                                                + "where t.handle=? and b.key=?"),
                                policy, signal.get("proposition"));
                        if (!bounds.isEmpty()
                                && db.number(HEADS
                                                   + ("select count(*) from current "
                                                           + "t,json_each(t.body,'$.placements') j where "
                                                             + "t.handle=? "
                                                           + "and j.value ->> '$.id'=? and j.key<?"),
                                           telling, bounds.getFirst().get("value"), p.get("pos"))
                                        != 1)
                            continue;
                    }
                    String text = (String) db.scalar(HEADS
                                    + ("select j.value ->> '$.text' from current d,json_each(d.body,'$.signals') "
                                            + "j where d.handle=? and j.key=?"),
                            signal.get("handle"), signal.get("n"));
                    lines.add(text);
                }
            }
        }
        McpScope.check(lines.size() <= s.maxPage);
        return fields("approved", lines, "status",
                lines.isEmpty() ? "No approved screen detail at this cutoff." : "Approved screen direction.");
    }
}
