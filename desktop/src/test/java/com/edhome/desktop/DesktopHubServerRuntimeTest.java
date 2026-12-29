package com.edhome.desktop;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

final class DesktopHubServerRuntimeTest {
    private static final String DESKTOP_ID="11111111-2222-3333-4444-555555555555";
    private static final String TOKEN="test_token_12345678901234567890";

    @Test
    void desktopHubRejectsRepeatedSyncUuidAndRowKeysBeforePatch() {
        String a="11111111-1111-4111-8111-111111111111";
        String b="22222222-2222-4222-8222-222222222222";
        com.google.gson.JsonArray valid=new com.google.gson.JsonArray();
        valid.add(patchIdentity("tasks","1",a));
        valid.add(patchIdentity("tasks","2",b));
        assertDoesNotThrow(()->
            EdhomeDesktop.validateHubPatchOperationIdentities(valid));

        com.google.gson.JsonArray duplicateUuid=new com.google.gson.JsonArray();
        duplicateUuid.add(patchIdentity("tasks","1",a));
        duplicateUuid.add(patchIdentity("places","2",a.toUpperCase(java.util.Locale.ROOT)));
        assertThrows(IllegalArgumentException.class,()->
            EdhomeDesktop.validateHubPatchOperationIdentities(duplicateUuid));

        com.google.gson.JsonArray duplicateRow=new com.google.gson.JsonArray();
        duplicateRow.add(patchIdentity("tasks","1",a));
        duplicateRow.add(patchIdentity("tasks","1",b));
        assertThrows(IllegalArgumentException.class,()->
            EdhomeDesktop.validateHubPatchOperationIdentities(duplicateRow));

        com.google.gson.JsonArray missingUuid=new com.google.gson.JsonArray();
        missingUuid.add(patchIdentity("tasks","3",""));
        assertThrows(IllegalArgumentException.class,()->
            EdhomeDesktop.validateHubPatchOperationIdentities(missingUuid));
        // Paczka zawierająca wyłącznie budgetDelta nadal ma pustą listę operations.
        assertDoesNotThrow(()->EdhomeDesktop.validateHubPatchOperationIdentities(
            new com.google.gson.JsonArray()));
    }

    private static com.google.gson.JsonObject patchIdentity(
            String table,String rowKey,String syncUuid) {
        com.google.gson.JsonObject op=new com.google.gson.JsonObject();
        op.addProperty("table",table);
        op.addProperty("rowKey",rowKey);
        op.addProperty("syncUuid",syncUuid);
        return op;
    }

    @Test
    void desktopHubDoesNotDropNullableAndroidRecordFields() throws Exception {
        // Real production GSON instance, not an independent test configuration.
        java.lang.reflect.Field serializer=EdhomeDesktop.class.getDeclaredField("GSON");
        serializer.setAccessible(true);
        com.google.gson.Gson gson=(com.google.gson.Gson)serializer.get(null);
        com.google.gson.JsonObject project=new com.google.gson.JsonObject();
        project.addProperty("id",5);
        project.add("parent_id",com.google.gson.JsonNull.INSTANCE);
        project.add("thumbnail_base64",com.google.gson.JsonNull.INSTANCE);
        project.add("labor_rate_grosz",com.google.gson.JsonNull.INSTANCE);
        com.google.gson.JsonObject output=com.google.gson.JsonParser.parseString(
            gson.toJson(project)).getAsJsonObject();
        assertTrue(output.has("parent_id"));
        assertTrue(output.get("parent_id").isJsonNull());
        assertTrue(output.has("thumbnail_base64"));
        assertTrue(output.get("thumbnail_base64").isJsonNull());
        assertTrue(output.has("labor_rate_grosz"));
        assertTrue(output.get("labor_rate_grosz").isJsonNull());
    }

    @Test
    void desktopNewProjectContainsEveryAndroidRequiredField() {
        com.google.gson.JsonObject project=EdhomeDesktop.newDesktopProjectTemplate(77L,9000L);
        for(String field:new String[]{
            "id","name","parent_id","place_id","assignee_id","status","due_date",
            "budget_grosz","thumbnail_base64","labor_rate_grosz",
            "created_at","show_in_main_tasks"}) {
            assertTrue(project.has(field),"Brak pola projektu: "+field);
        }
        assertTrue(project.get("thumbnail_base64").isJsonNull());
        assertTrue(project.get("labor_rate_grosz").isJsonNull());
        assertEquals(1,project.get("show_in_main_tasks").getAsInt());
        assertEquals(77L,project.get("id").getAsLong());
    }

    @Test
    void exchangeHistoryReceivesOnlyAuthenticatedSnapshotTransferNotHealthChecks() throws Exception {
        var sent = new java.util.concurrent.CountDownLatch(1);
        DesktopHubServer.Host host = new DesktopHubServer.Host() {
            @Override public String snapshot(){return "{\"schema\":1}";}
            @Override public String bootstrap(String incoming,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public String patch(String incoming,DesktopHubServer.ClientInfo client,boolean phoneWins){return incoming;}
            @Override public String replace(String incoming,String sha,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public long revision(){return 7L;}
            @Override public boolean initialized(){return true;}
            @Override public void registered(DesktopHubServer.ClientInfo client){}
            @Override public void snapshotSent(){sent.countDown();}
        };
        try(DesktopHubServer server=new DesktopHubServer(DESKTOP_ID,"0.7.0.158",TOKEN,host)) {
            server.start();
            for(String endpoint:new String[]{"status","state","snapshot"}) {
                HttpURLConnection connection=(HttpURLConnection)new URL(
                    "http://127.0.0.1:"+DesktopHubServer.PORT+"/"+endpoint).openConnection();
                connection.setReadTimeout(2500);
                connection.setConnectTimeout(2500);
                connection.setRequestProperty("X-EDHOME-TOKEN",TOKEN);
                try {
                    assertEquals(200,connection.getResponseCode());
                    assertFalse(read(connection).isBlank());
                    if(!endpoint.equals("snapshot"))assertEquals(1L,sent.getCount());
                } finally { connection.disconnect(); }
            }
            assertTrue(sent.await(1,java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void conflictFromSwingQueueReachesPhoneWithoutReplacingData() throws Exception {
        var retained = new java.util.concurrent.atomic.AtomicReference<>("{\"desktop\":true}");
        DesktopHubServer.Host host = new DesktopHubServer.Host() {
            @Override public String snapshot(){return retained.get();}
            @Override public String bootstrap(String incoming,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public String patch(String incoming,DesktopHubServer.ClientInfo client,boolean phoneWins)
                    throws Exception {
                return EdhomeDesktop.onEdt(()->{
                    assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
                    throw new DesktopHubServer.Conflict("tasks","13","Konflikt zadania");
                });
            }
            @Override public String replace(String incoming,String baseSha,DesktopHubServer.ClientInfo client)
                    throws Exception {
                return EdhomeDesktop.onEdt(()->{
                    assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
                    if(!"trusted-base".equals(baseSha))
                        throw new DesktopHubServer.Conflict("settings","","Desktop ma nowsze dane");
                    retained.set(incoming);
                    return incoming;
                });
            }
            @Override public long revision(){return 7L;}
            @Override public boolean initialized(){return true;}
            @Override public void registered(DesktopHubServer.ClientInfo client){}
        };
        try (DesktopHubServer server = new DesktopHubServer(DESKTOP_ID,"0.7.0.157",TOKEN,host)) {
            server.start();
            for(String route:new String[]{"snapshot","patch","resolve-phone"}) {
                HttpURLConnection request=(HttpURLConnection)new URL(
                    "http://127.0.0.1:"+DesktopHubServer.PORT+"/"+route).openConnection();
                request.setReadTimeout(2500);
                request.setConnectTimeout(2500);
                request.setRequestMethod("POST");
                request.setRequestProperty("X-EDHOME-TOKEN",TOKEN);
                request.setRequestProperty("X-EDHOME-BASE-SHA256","stale-base");
                request.setDoOutput(true);
                byte[] attempted="{\"phone\":true}".getBytes(StandardCharsets.UTF_8);
                request.setFixedLengthStreamingMode(attempted.length);
                try {
                    try (var body=request.getOutputStream()) { body.write(attempted); }
                    assertEquals(409,request.getResponseCode(),route);
                    try (var body=request.getErrorStream()) {
                        var response=com.google.gson.JsonParser.parseString(
                            new String(body.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
                        assertEquals("CONFLICT",response.get("error").getAsString());
                        assertEquals(route.equals("snapshot")?"settings":"tasks",
                            response.get("table").getAsString());
                        assertEquals(route.equals("snapshot")?"":"13",response.get("rowKey").getAsString());
                    }
                } finally { request.disconnect(); }
            }
            assertEquals("{\"desktop\":true}",retained.get());
        }
    }

    @Test
    void failedHubRequestReturnsHttpAndNextRequestCanReconnect() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean fail = new java.util.concurrent.atomic.AtomicBoolean(true);
        DesktopHubServer.Host host = new DesktopHubServer.Host() {
            @Override public String snapshot(){return "{\"schema\":1}";}
            @Override public String bootstrap(String incoming,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public String patch(String incoming,DesktopHubServer.ClientInfo client,boolean phoneWins){return incoming;}
            @Override public String replace(String incoming,String baseSha,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public long revision(){return 7L;}
            @Override public boolean initialized(){return true;}
            @Override public void registered(DesktopHubServer.ClientInfo client) {
                if (fail.getAndSet(false)) throw new IllegalStateException("test: chwilowa awaria Huba");
            }
        };
        try (DesktopHubServer server = new DesktopHubServer(DESKTOP_ID,"0.7.0.156",TOKEN,host)) {
            server.start();
            HttpURLConnection first = openStatus(TOKEN);
            first.setRequestProperty("X-EDHOME-DEVICE-ID","test-reconnect");
            try {
                assertEquals(500,first.getResponseCode());
                try (var body = first.getErrorStream()) {
                    assertEquals("{\"error\":\"SERVER_ERROR\"}",
                        new String(body.readAllBytes(),StandardCharsets.UTF_8));
                }
            } finally { first.disconnect(); }
            HttpURLConnection next = openStatus(TOKEN);
            next.setRequestProperty("X-EDHOME-DEVICE-ID","test-reconnect");
            try {
                assertEquals(200,next.getResponseCode());
                assertTrue(read(next).contains(DESKTOP_ID));
            } finally { next.disconnect(); }
        }
    }

    @Test
    void servesAuthenticatedStatusRejectsBadTokenAndAnswersDiscovery() throws Exception {
        DesktopHubServer.Host host=new DesktopHubServer.Host() {
            @Override public String snapshot(){return "{\"schema\":1}";}
            @Override public String bootstrap(String incoming,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public String patch(String incoming,DesktopHubServer.ClientInfo client,boolean phoneWins){return "{\"schema\":1}";}
            @Override public String replace(String incoming,String baseSha,DesktopHubServer.ClientInfo client){return incoming;}
            @Override public long revision(){return 7L;}
            @Override public boolean initialized(){return true;}
            @Override public void registered(DesktopHubServer.ClientInfo client){}
        };

        try(DesktopHubServer server=new DesktopHubServer(DESKTOP_ID,"0.7.0.100",TOKEN,host)) {
            server.start();

            HttpURLConnection ok=openStatus(TOKEN);
            assertEquals(200,ok.getResponseCode());
            String body=read(ok);
            assertTrue(body.contains("\"desktopId\":\""+DESKTOP_ID+"\""));
            assertTrue(body.contains("\"version\":\"0.7.0.100\""));
            assertTrue(body.contains("\"port\":"+DesktopHubServer.PORT));
            ok.disconnect();

            HttpURLConnection denied=openStatus("wrong_token_12345678901234567890");
            assertEquals(401,denied.getResponseCode());
            denied.disconnect();

            try(DatagramSocket udp=new DatagramSocket()) {
                udp.setSoTimeout(2500);
                byte[] query=("EDHOME_DISCOVER_V1 "+DESKTOP_ID)
                    .getBytes(StandardCharsets.US_ASCII);
                udp.send(new DatagramPacket(query,query.length,
                    InetAddress.getByName("127.0.0.1"),DesktopHubServer.DISCOVERY_PORT));
                byte[] buffer=new byte[512];
                DatagramPacket reply=new DatagramPacket(buffer,buffer.length);
                udp.receive(reply);
                String text=new String(reply.getData(),reply.getOffset(),reply.getLength(),
                    StandardCharsets.US_ASCII);
                assertEquals("EDHOME_DESKTOP_V1|"+DESKTOP_ID+"|"
                    +DesktopHubServer.PORT+"|0.7.0.100",text);
            }
        }
    }

    @Test
    void uninitializedHubReturnsStateWithoutReadingSnapshotAndBootstraps()
            throws Exception {
        java.util.concurrent.atomic.AtomicBoolean initialized =
            new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicInteger snapshotCalls =
            new java.util.concurrent.atomic.AtomicInteger();
        final String[] data = {null};

        DesktopHubServer.Host host=new DesktopHubServer.Host() {
            @Override public String snapshot() {
                snapshotCalls.incrementAndGet();
                if(data[0]==null) throw new IllegalStateException("NO_SNAPSHOT");
                return data[0];
            }
            @Override public String bootstrap(String incoming,
                    DesktopHubServer.ClientInfo client) {
                data[0]=incoming;
                initialized.set(true);
                return incoming;
            }
            @Override public String patch(String incoming,
                    DesktopHubServer.ClientInfo client,boolean phoneWins) {
                return data[0];
            }
            @Override public String replace(String incoming,String baseSha,
                    DesktopHubServer.ClientInfo client) {
                data[0]=incoming;
                initialized.set(true);
                return incoming;
            }
            @Override public long revision(){return initialized.get()?1L:0L;}
            @Override public boolean initialized(){return initialized.get();}
            @Override public void registered(DesktopHubServer.ClientInfo client){}
        };

        try(DesktopHubServer server=new DesktopHubServer(
                DESKTOP_ID,"0.7.0.100",TOKEN,host)) {
            server.start();

            HttpURLConnection state=open("GET","/state",null);
            assertEquals(200,state.getResponseCode());
            String before=read(state);
            assertTrue(before.contains("\"initialized\":false"));
            assertTrue(before.contains("\"snapshotSha256\":\"\""));
            assertTrue(before.contains("\"protocolVersion\":2"));
            assertEquals(0,snapshotCalls.get(),
                "Świeży Hub nie może żądać snapshotu przed bootstrapem.");
            state.disconnect();

            String android042="{\"format\":\"edhome-data-backup\","
                +"\"formatVersion\":1,\"databaseVersion\":45,"
                +"\"sourceVersion\":\"0.8.0.42\","
                +"\"settings\":{},\"syncRecords\":[],\"tables\":{}}";
            HttpURLConnection bootstrap=open("POST","/bootstrap",android042);
            assertEquals(200,bootstrap.getResponseCode());
            String accepted=read(bootstrap);
            assertTrue(accepted.contains("\"sourceVersion\":\"0.8.0.42\""));
            assertTrue(initialized.get());
            bootstrap.disconnect();

            HttpURLConnection after=open("GET","/state",null);
            assertEquals(200,after.getResponseCode());
            String afterBody=read(after);
            assertTrue(afterBody.contains("\"initialized\":true"));
            assertFalse(afterBody.contains("\"snapshotSha256\":\"\""));
            assertTrue(snapshotCalls.get()>0);
            after.disconnect();
        }
    }

    @Test
    void acceptsAndroidLogsWhileSynchronizationIsBlockedWithoutTouchingData()
            throws Exception {
        java.util.concurrent.atomic.AtomicInteger writes=
            new java.util.concurrent.atomic.AtomicInteger();
        DesktopHubServer.Host host=new DesktopHubServer.Host() {
            @Override public String snapshot() { throw new AssertionError("NO_SNAPSHOT"); }
            @Override public String bootstrap(String data,DesktopHubServer.ClientInfo info) {
                writes.incrementAndGet();return data;
            }
            @Override public String patch(String data,DesktopHubServer.ClientInfo info,
                    boolean phoneWins) {
                writes.incrementAndGet();return data;
            }
            @Override public String replace(String data,String sha,
                    DesktopHubServer.ClientInfo info) {
                writes.incrementAndGet();return data;
            }
            @Override public long revision(){return 0L;}
            @Override public boolean initialized(){return true;}
            @Override public void registered(DesktopHubServer.ClientInfo info){}
        };
        try(DesktopHubServer server=new DesktopHubServer(
                DESKTOP_ID,"0.7.0.127",TOKEN,host)) {
            server.start();
            HttpURLConnection denied=(HttpURLConnection)new java.net.URL(
                "http://127.0.0.1:"+DesktopHubServer.PORT
                +"/diagnostics-upload").openConnection();
            assertNotNull(denied);
            denied.setRequestMethod("POST");
            denied.setRequestProperty("X-EDHOME-TOKEN","incorrect");
            denied.setDoOutput(true);
            try(java.io.OutputStream out=denied.getOutputStream()) {
                out.write("{\"log\":\"secret\"}".getBytes(StandardCharsets.UTF_8));
            }
            assertEquals(401,denied.getResponseCode());
            denied.disconnect();

            HttpURLConnection accepted=open("POST","/diagnostics-upload",
                "{\"log\":\"EDHOME TEST LOG\"}");
            assertEquals(200,accepted.getResponseCode());
            String success=read(accepted);
            accepted.disconnect();
            String receipt=java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(
                    "EDHOME TEST LOG".getBytes(StandardCharsets.UTF_8)));
            assertTrue(success.contains("\"transferId\":\""+receipt+"\""),
                "Zapisany SHA musi wrócić w odpowiedzi zanim Android usunie logi.");
            java.nio.file.Path archive=DesktopDiagnosticLog.phoneArchiveDirectory()
                .resolve("runtime-smoke-"+receipt+".txt");
            assertTrue(java.nio.file.Files.isRegularFile(archive),
                "Trwałe archiwum Desktop musi istnieć przed potwierdzeniem.");
            String firstContents=java.nio.file.Files.readString(archive);
            HttpURLConnection repeated=open("POST","/diagnostics-upload",
                "{\"log\":\"EDHOME TEST LOG\"}");
            assertEquals(200,repeated.getResponseCode());
            assertTrue(read(repeated).contains(receipt));
            repeated.disconnect();
            assertEquals(firstContents,java.nio.file.Files.readString(archive),
                "Ponowienie tego samego transferu nie może uszkodzić archiwum.");
            assertEquals(0,writes.get(),"Logi nie mogą zapisywać migawki danych.");
            assertTrue(DesktopDiagnosticLog.hasPhoneDiagnostics());
            assertTrue(DesktopDiagnosticLog.readPhoneDiagnostics()
                .contains("EDHOME TEST LOG"));

            // Historia eksportowana z Desktop zawiera WSZYSTKIE transfery,
            // mimo że podgląd "ostatni Android" został już zastąpiony.
            HttpURLConnection next=open("POST","/diagnostics-upload",
                "{\"log\":\"EDHOME KOLEJNY LOG\"}");
            assertEquals(200,next.getResponseCode());
            next.disconnect();
            java.nio.file.Path exported=java.nio.file.Files.createTempFile(
                "edhome-android-history-", ".txt");
            try {
                int count=DesktopDiagnosticLog.exportPhoneHistory(exported);
                String history=java.nio.file.Files.readString(exported);
                assertTrue(count>=2,"Eksport musi zawierać starszą i nowszą paczkę.");
                assertTrue(history.contains("EDHOME TEST LOG"));
                assertTrue(history.contains("EDHOME KOLEJNY LOG"));
                assertTrue(history.contains(
                    "Liczba potwierdzonych transferów: "));
                assertEquals(1,history.split("EDHOME TEST LOG",-1).length-1,
                    "Ponowienie identycznego SHA nie może dublować wpisów.");
                assertEquals(firstContents,java.nio.file.Files.readString(archive),
                    "Eksport nie może usuwać ani modyfikować archiwum PC.");
            } finally {
                java.nio.file.Files.deleteIfExists(exported);
            }
        }
    }


    @Test
    void repeatedApiHeartbeatDoesNotWriteDataAndHubCanRestart() throws Exception {
        java.util.concurrent.atomic.AtomicInteger writes=
            new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger registrations=
            new java.util.concurrent.atomic.AtomicInteger();
        DesktopHubServer.Host host=new DesktopHubServer.Host() {
            @Override public String snapshot() {
                throw new AssertionError("Heartbeat nie może czytać snapshotu.");
            }
            @Override public String bootstrap(String incoming,
                    DesktopHubServer.ClientInfo client) {
                writes.incrementAndGet();return incoming;
            }
            @Override public String patch(String incoming,
                    DesktopHubServer.ClientInfo client,boolean phoneWins) {
                writes.incrementAndGet();return incoming;
            }
            @Override public String replace(String incoming,String baseSha,
                    DesktopHubServer.ClientInfo client) {
                writes.incrementAndGet();return incoming;
            }
            @Override public long revision(){return 0L;}
            @Override public boolean initialized(){return false;}
            @Override public void registered(DesktopHubServer.ClientInfo client) {
                registrations.incrementAndGet();
            }
        };
        for(int attempt=0;attempt<2;attempt++) {
            try(DesktopHubServer server=new DesktopHubServer(
                    DESKTOP_ID,"0.7.0.139",TOKEN,host)) {
                server.start();
                for(int i=0;i<2;i++) {
                    HttpURLConnection heartbeat=open("POST","/register",
                        "{\"deviceId\":\"runtime-smoke\",\"version\":\"0.8.1.148\"}");
                    assertEquals(200,heartbeat.getResponseCode());
                    assertTrue(read(heartbeat).contains("\"ok\":true"));
                    heartbeat.disconnect();
                }
                assertEquals(1,server.recentClientCount(180000L));
                assertTrue(server.isRunning());
            }
        }
        assertTrue(registrations.get()>=4);
        assertEquals(0,writes.get(),
            "Rejestracja obecności nie może modyfikować Projektów, PayCheck ani budżetu.");
    }

    private static HttpURLConnection open(String method,String path,String body)
            throws Exception {
        HttpURLConnection connection=(HttpURLConnection)new URL(
            "http://127.0.0.1:"+DesktopHubServer.PORT+path).openConnection();
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2500);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept","application/json");
        connection.setRequestProperty("X-EDHOME-TOKEN",TOKEN);
        connection.setRequestProperty("X-EDHOME-DEVICE-ID","runtime-smoke");
        connection.setRequestProperty("X-EDHOME-ANDROID-VERSION","0.8.0.42");
        if(body!=null) {
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type",
                "application/json; charset=utf-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            try(java.io.OutputStream output=connection.getOutputStream()) {
                output.write(bytes);
            }
        }
        return connection;
    }

    private static HttpURLConnection openStatus(String token) throws Exception {
        HttpURLConnection connection=(HttpURLConnection)new URL(
            "http://127.0.0.1:"+DesktopHubServer.PORT+"/status").openConnection();
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2500);
        connection.setRequestProperty("Accept","application/json");
        connection.setRequestProperty("X-EDHOME-TOKEN",token);
        connection.setRequestProperty("X-EDHOME-DEVICE-ID","runtime-smoke");
        connection.setRequestProperty("X-EDHOME-ANDROID-VERSION","test");
        return connection;
    }

    private static String read(HttpURLConnection connection) throws Exception {
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                connection.getInputStream(),StandardCharsets.UTF_8))) {
            StringBuilder out=new StringBuilder();
            for(String line;(line=reader.readLine())!=null;)out.append(line);
            return out.toString();
        }
    }
}
