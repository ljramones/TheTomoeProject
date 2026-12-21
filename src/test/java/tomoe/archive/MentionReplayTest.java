package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MentionReplayTest {
    @TempDir Path temp;
    @Test void inventedResponseReachesLegacyScorerWithItsOffsets() throws Exception {
        var root=temp.toRealPath();
        var archive=root.resolve("fixture.sqlite");
        Database.init(archive,"demo");
        String line="“Dr Éloi,” Oren told Oren. [cell 1:1,1]Azure Bell";
        var pkg=RecoveryTest.fixture(root,"A","{\\rtf1 old}");
        var folder=pkg.resolve("Files/Data/shared");
        Files.delete(folder.resolve("content.rtf"));
        Files.writeString(folder.resolve("content.txt"),line);
        try(var db=Database.open(archive)){
            new Importer(db).add("A",pkg);
            var r=db.rows("select * from current_file").getFirst();
            var w=new Window(str(r,"revision"),str(r,"occurrence"),"A","table",1,1,List.of(new Block("P1",1,line,true)),"[]",List.of());
            var input=new ArrayList<Fact>();
            for(String word:List.of("Dr Éloi","Oren","Azure Bell")){
                for(int i=line.indexOf(word);i>=0;i=line.indexOf(word,i+1))
                    input.add(new Fact(word.equals("Azure Bell")?"object":"person",word,"",Map.of(),List.of(new Proof("P1",word,i))));
            }
            var reply=validate(w,JSON.toJson(fields("facts",input)));
            assertEquals(input,reply.facts());
            assertEquals(2,baseline(w).facts().size());
            LoreStore.init(db);
            db.update("insert into lore_window values(1,?,'held','control',null)",JSON.toJson(w));
            LoreStore.persist(db,1,w,"control","control","primary","valid",Map.of(),reply.facts());
            var saved=db.rows("select fact from lore_claim order by id").stream().map(x->JSON.fromJson(str(x,"fact"),Fact.class)).toList();
            assertEquals(input,saved);
            var p=new ProcessBuilder("python3","-c","import sys,json,runpy; s=runpy.run_path('scripts/score-lore.py'); g,f=json.load(sys.stdin); assert s['score'](g,f)[0]['mentions']['tp']==4").start();
            try(var stdin=p.getOutputStream()){stdin.write(JSON.toJson(List.of(input,saved)).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            assertEquals(0,p.waitFor());
        }
    }
}
