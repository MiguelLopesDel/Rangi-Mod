package io.github.miguellopesdel.rangi.voice;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class VoiceDiagnosticsTest {
    @TempDir Path directory;
    @Test void transcriptsAndErrorsRemainValidSingleLineJsonAndAreFlushed() throws Exception {
        Path log = directory.resolve("logs/voice.jsonl");
        try (var sink = new VoiceDiagnostics.Sink(log, 128, 100000)) {
            for (int i=0;i<40;i++) {
                JsonObject row = new JsonObject(); row.addProperty("recording",i);
                row.addProperty("text","caçar \"agora\"\nsegunda linha"); row.addProperty("error","rangi.voice.ambiguous");
                sink.submit(row);
            }
        }
        var lines=Files.readAllLines(log);assertEquals(40,lines.size());
        for(int i=0;i<lines.size();i++) {
            var row=JsonParser.parseString(lines.get(i)).getAsJsonObject();
            assertEquals(i,row.get("recording").getAsInt());
            assertEquals("caçar \"agora\"\nsegunda linha",row.get("text").getAsString());
            assertEquals("rangi.voice.ambiguous",row.get("error").getAsString());
        }
    }
    @Test void rotationRetainsTheLatestAttemptAndKeepsOnlyThreeArchives() throws Exception {
        Path log=directory.resolve("voice.jsonl");
        try(var sink=new VoiceDiagnostics.Sink(log,128,140)) {
            for(int i=0;i<30;i++) {var row=new JsonObject();row.addProperty("recording",i);row.addProperty("text","modo caçar");sink.submit(row);}
        }
        try(var paths=Files.list(directory)){assertEquals(4,paths.count());}
        var lines=Files.readAllLines(log);
        assertEquals(29,JsonParser.parseString(lines.get(lines.size()-1)).getAsJsonObject().get("recording").getAsInt());
        for(int i=1;i<=3;i++)assertTrue(Files.exists(directory.resolve("voice.jsonl."+i)));
    }
    @Test void rejectionDiagnosticsDoNotConsumeOrReplaceTickets() {
        var tickets=new VoiceRecordings<String>();UUID owner=UUID.randomUUID();
        tickets.begin(owner,7,0,"original");
        assertEquals("recording_mismatch",tickets.rejectionReason(owner,8,1,s->true));
        assertEquals("context_changed",tickets.rejectionReason(owner,7,1,s->false));
        assertEquals("expired_recording",tickets.rejectionReason(owner,7,13_000_000_000L,s->true));
        assertEquals("",tickets.rejectionReason(owner,7,1,s->true));
        assertEquals("original",tickets.take(owner,7,1,s->true));
        assertEquals("missing_recording",tickets.rejectionReason(owner,7,1,s->true));
    }
}
