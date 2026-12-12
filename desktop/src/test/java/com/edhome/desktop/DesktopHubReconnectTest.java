package com.edhome.desktop;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

final class DesktopHubReconnectTest {
    private static final String DESKTOP="c0d19a50-16f3-466c-9a9a-582fbfe4279f";
    private static final String PHONE="runtime-reconnect";
    private static final String TOKEN="TEST_ONLY_edhome_reconnect_1234567890";
    private static final String PROJECT="9da39006-44e1-46c1-8fdb-5fb7a864405f";
    private static final String TASK="975e957a-b7eb-4208-a218-27e399e07a0a";
    private static final String STORAGE="2d25908b-e499-41e6-9d91-2c878b10ad48";

    @Test
    void disconnectAfterSendingAndRetryUsingPersistedState(@TempDir Path temp) throws Exception {
        Path state=temp.resolve("edhome-test.json");
        Files.writeString(state,baseline().toString());
        CountDownLatch sentWrite=new CountDownLatch(1);
        CountDownLatch clientClosed=new CountDownLatch(1);
        AtomicInteger commits=new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean firstRequest=new java.util.concurrent.atomic.AtomicBoolean(true);
        DesktopHubServer.Host host=new DesktopHubServer.Host() {
            @Override public String snapshot() throws Exception {return Files.readString(state);}
            @Override public String bootstrap(String incoming,DesktopHubServer.ClientInfo c) throws Exception {return snapshot();}
            @Override public String replace(String incoming,String sha,DesktopHubServer.ClientInfo c) throws Exception {return snapshot();}
            @Override public boolean initialized(){return true;}
            @Override public long revision(){return commits.get();}
            @Override public void registered(DesktopHubServer.ClientInfo c){}
            @Override public synchronized String patch(String incoming,DesktopHubServer.ClientInfo c,boolean phoneWins)
                    throws Exception {
                JsonObject before=json(snapshot());
                JsonObject after=EdhomeDesktop.applyHubRecordPatch(before,json(incoming),phoneWins);
                if(!before.equals(after)) {
                    Files.writeString(state,after.toString());
                    commits.incrementAndGet();
                }
                if(firstRequest.getAndSet(false)) {
                    sentWrite.countDown();
                    if(!clientClosed.await(5,TimeUnit.SECONDS))
                        throw new java.io.IOException("Test client did not close the socket.");
                }
                return after.toString();
            }
        };
        String sent=patch().toString();
        try(DesktopHubServer server=new DesktopHubServer(DESKTOP,"0.7.0.149",TOKEN,host)) {
            server.start();
            // The request reaches the real HTTP listener, but the client discards
            // the entire response (as if Wi-Fi went away after sending).
            byte[] data=sent.getBytes(StandardCharsets.UTF_8);
            try(Socket client=new Socket("127.0.0.1",DesktopHubServer.PORT)) {
                String headers="POST /patch HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    +"X-EDHOME-TOKEN: "+TOKEN+"\r\n"
                    +"X-EDHOME-DEVICE-ID: "+PHONE+"\r\n"
                    +"Content-Length: "+data.length+"\r\nConnection: close\r\n\r\n";
                client.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().write(data);
                client.getOutputStream().flush();
                assertTrue(sentWrite.await(5,TimeUnit.SECONDS),"original request did not commit");
            } finally {clientClosed.countDown();}
            assertEquals(1,commits.get());
            JsonObject first=json(Files.readString(state));
            JsonObject merged=first.deepCopy();
            // An unrelated PC entry made before the phone returns must survive.
            merged.getAsJsonObject("tables").getAsJsonArray("projects").add(row(8,"Niezależna zmiana PC"));
            Files.writeString(state,merged.toString());

            HttpURLConnection retry=openPatch(sent);
            try {
                assertEquals(200,retry.getResponseCode(),"lost ACK is not a data conflict");
                JsonObject echoed=json(new String(retry.getInputStream().readAllBytes(),StandardCharsets.UTF_8));
                assertEquals(merged,echoed);
                assertEquals(1,commits.get(),"no extra revision or write");
                JsonObject tables=echoed.getAsJsonObject("tables");
                assertTrue(tables.getAsJsonArray("tasks").isEmpty());
                assertEquals(1,tables.getAsJsonArray("storage_items").size(),"no duplicate");
                assertEquals(2,tables.getAsJsonArray("projects").size(),"unrelated PC entry preserved");
            } finally {retry.disconnect();}

            // A newer change of the same row must NOT be treated as an ACK.
            JsonObject newer=merged.deepCopy();
            newer.getAsJsonObject("tables").getAsJsonArray("projects").set(0,row(5,"Edycja na PC"));
            newer.getAsJsonArray("syncRecords").get(0).getAsJsonObject().addProperty("revision",3);
            Files.writeString(state,newer.toString());
            HttpURLConnection conflict=openPatch(sent);
            try {assertEquals(409,conflict.getResponseCode());}
            finally {conflict.disconnect();}
            assertEquals(newer,json(Files.readString(state)));
            assertEquals(1,commits.get());
        }
    }

    @Test
    void fullRetryRequiresSameValuesAndRecordIdentities() throws Exception {
        JsonObject before=baseline();
        JsonObject retry=before.deepCopy();
        before.addProperty("createdAt",1L);retry.addProperty("createdAt",9L);
        assertTrue(EdhomeDesktop.hubSameSnapshotContents(before,retry));
        retry.getAsJsonArray("syncRecords").get(0).getAsJsonObject().addProperty("syncUuid",STORAGE);
        assertFalse(EdhomeDesktop.hubSameSnapshotContents(before,retry));
        retry=before.deepCopy();
        retry.getAsJsonObject("settings").addProperty("theme","Pastelowy");
        assertFalse(EdhomeDesktop.hubSameSnapshotContents(before,retry));
    }

    @Test
    void sameValueWithWrongIdentityAndPartialPatchDoNotAcknowledge() throws Exception {
        JsonObject accepted=EdhomeDesktop.applyHubRecordPatch(baseline(),patch(),false);
        JsonObject replayWithWrongIdentity=patch();
        replayWithWrongIdentity.getAsJsonArray("operations").get(1).getAsJsonObject()
            .addProperty("syncUuid","ade57adf-ee57-4271-979a-cc2184e7a54a");
        JsonObject before=accepted.deepCopy();
        assertThrows(DesktopHubServer.Conflict.class,()->
            EdhomeDesktop.applyHubRecordPatch(accepted,replayWithWrongIdentity,false));
        assertEquals(before,accepted);
    }

    private static HttpURLConnection openPatch(String body) throws Exception {
        HttpURLConnection conn=(HttpURLConnection)new URL("http://127.0.0.1:"
            +DesktopHubServer.PORT+"/patch").openConnection();
        conn.setConnectTimeout(2500);conn.setReadTimeout(3500);
        conn.setRequestMethod("POST");conn.setDoOutput(true);
        conn.setRequestProperty("X-EDHOME-TOKEN",TOKEN);
        conn.setRequestProperty("X-EDHOME-DEVICE-ID",PHONE);
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(bytes.length);
        try(var out=conn.getOutputStream()){out.write(bytes);}
        return conn;
    }
    private static JsonObject json(String value){return JsonParser.parseString(value).getAsJsonObject();}
    private static JsonObject row(long id,String title){
        JsonObject row=new JsonObject();row.addProperty("id",id);row.addProperty("name",title);return row;
    }
    private static JsonObject operation(String table,long id,String uuid,long rev,JsonObject row) {
        JsonObject op=new JsonObject();
        op.addProperty("table",table);op.addProperty("rowKey",Long.toString(id));
        op.addProperty("syncUuid",uuid);op.addProperty("baseRevision",rev);
        op.addProperty("action",row==null?"delete":"upsert");
        if(row!=null)op.add("row",row);
        return op;
    }
    private static JsonObject meta(String table,long id,String uuid) {
        JsonObject m=operation(table,id,uuid,1L,null);
        m.remove("baseRevision");m.remove("action");
        m.addProperty("revision",1L);m.add("deletedAt",JsonNull.INSTANCE);
        return m;
    }
    private static JsonObject baseline() {
        JsonObject state=new JsonObject(),tables=new JsonObject();
        state.addProperty("format","edhome-data-backup");
        state.add("settings",new JsonObject());state.add("tables",tables);
        JsonArray projects=new JsonArray();projects.add(row(5,"Zapis bazowy"));tables.add("projects",projects);
        JsonArray tasks=new JsonArray();tasks.add(row(1,"Stare zadanie"));tables.add("tasks",tasks);
        tables.add("storage_items",new JsonArray());
        JsonArray records=new JsonArray();
        records.add(meta("projects",5,PROJECT));records.add(meta("tasks",1,TASK));state.add("syncRecords",records);
        return state;
    }
    private static JsonObject patch(){
        JsonObject patch=new JsonObject();
        patch.addProperty("format","edhome-record-patch");patch.addProperty("version",2);
        JsonArray ops=new JsonArray();
        ops.add(operation("projects",5,PROJECT,1,row(5,"Zapis po Wi-Fi")));
        ops.add(operation("storage_items",9,STORAGE,0,row(9,"Nowa rzecz")));
        ops.add(operation("tasks",1,TASK,1,null));
        patch.add("operations",ops);return patch;
    }
}
