package com.edwinkarolczyk.edhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;
import android.os.SystemClock;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android jako klient lokalnego API EDHOME Desktop.
 *
 * Telefon pozostaje offline-first. Po sparowaniu wysyła tylko zmienione rekordy,
 * sprawdza stan API co 60 s i pobiera snapshot dopiero gdy serwer ma nowe dane.
 */
final class DesktopHubSync {
    static final int PORT=45823;
    private static final int DISCOVERY_PORT=45822;
    private static final long POLL_SECONDS=60L;
    private static final int PROBE_TIMEOUT_MS=1200;
    private static final int DISCOVERY_WINDOW_MS=1200;
    private static final int MAX_SAVED_HOSTS=4;
    private static final long[] RETRY_SECONDS={3L,10L,25L};
    // Accessed only from EXEC. Retries never run concurrently with a data transfer.
    private static ScheduledFuture<?> recoveryRetry;
    private static int recoveryAttempts;

    private static final String PREFS_NAME="edhome_beta_prefs";
    private static final String PREF_ID="desktop_hub_id";
    private static final String PREF_HOST="desktop_hub_host";
    private static final String PREF_HOSTS="desktop_hub_hosts";
    private static final String PREF_TOKEN="desktop_hub_token";
    private static final String PREF_DEVICE="desktop_hub_device_id";
    private static final String PREF_BASE_SHA="desktop_hub_baseline_sha";
    private static final String PREF_LAST_SYNC="desktop_hub_last_sync";
    private static final String PREF_DIAG_SENT_AT="desktop_hub_diag_sent_at";
    private static final String PREF_DIAG_ATTEMPT_AT="desktop_hub_diag_attempt_at";
    private static final long DIAG_INTERVAL_MS=60L*1000L;
    private static final String PREF_LAST_STATE="desktop_hub_last_state";
    private static final String PREF_CONFLICT="desktop_hub_conflict";
    private static final String PREF_FIRST_BACKUP="desktop_hub_first_backup_done";
    private static final String BASELINE_FILE="desktop-hub-baseline.json";
    private static final String CONFLICT_FILE="desktop-hub-conflict-patch.json";

    private static final ScheduledExecutorService EXEC=
        Executors.newSingleThreadScheduledExecutor(r->{
            Thread t=new Thread(r,"edhome-desktop-hub-client");
            t.setDaemon(true);
            return t;
        });
    private static final AtomicBoolean SCHEDULED=new AtomicBoolean();
    private static final AtomicBoolean SYNCING=new AtomicBoolean();
    private static final AtomicBoolean KICK_PENDING=new AtomicBoolean();
    private static final AtomicBoolean MANUAL_CHECK=new AtomicBoolean();
    private static volatile boolean transferringData;
    // The following two values are read/written only by EXEC.
    private static boolean verifiedDuringSync;
    private static final java.util.concurrent.atomic.AtomicReference<SyncNotice> syncNotice=
        new java.util.concurrent.atomic.AtomicReference<>();

    private static final class SyncNotice {
        final String text;
        final long at=SystemClock.elapsedRealtime();
        SyncNotice(String text) { this.text=text; }
    }

    private static void publishSyncNotice(String text) {
        syncNotice.set(new SyncNotice(text));
    }

    static String consumeSyncNotice() {
        SyncNotice notice=syncNotice.getAndSet(null);
        return notice!=null && SystemClock.elapsedRealtime()-notice.at<=8000L?notice.text:null;
    }

    static void checkNow(Context context) {
        if(!paired(context))return;
        MANUAL_CHECK.set(true);
        kick(context);
    }

    private static final long REVIEW_MAX_AGE_MS=5*60*1000L;
    private static volatile ReviewedSnapshot reviewedSnapshot;

    private static final class ReviewedSnapshot {
        final String desktopId;
        final String phoneFingerprint;
        final String desktopFingerprint;
        final long at;
        ReviewedSnapshot(String desktopId,DesktopSyncComparison.Report report) {
            this.desktopId=desktopId;
            this.phoneFingerprint=report.phoneFingerprint;
            this.desktopFingerprint=report.desktopFingerprint;
            this.at=System.currentTimeMillis();
        }
    }

    private DesktopHubSync(){}

    static void ensureScheduled(Context context) {
        Context app=context.getApplicationContext();
        if(SCHEDULED.compareAndSet(false,true)) {
            EXEC.scheduleWithFixedDelay(()->syncQuietly(app),
                2L,POLL_SECONDS,TimeUnit.SECONDS);
            watchForWifiReconnect(app);
        } else kick(app);
    }

    private static void watchForWifiReconnect(Context app) {
        ConnectivityManager manager=(ConnectivityManager)app.getSystemService(
            Context.CONNECTIVITY_SERVICE);
        if(manager==null)return;
        try {
            // Wi-Fi LAN can work without a public internet connection.
            NetworkRequest wifi=new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
            manager.registerNetworkCallback(wifi,new ConnectivityManager.NetworkCallback() {
                private final Map<Network,String> addresses=new LinkedHashMap<>();
                @Override public void onAvailable(Network network) { kick(app); }
                @Override public void onLinkPropertiesChanged(Network network,LinkProperties links) {
                    StringBuilder next=new StringBuilder();
                    for(LinkAddress link:links.getLinkAddresses())
                        if(link.getAddress() instanceof Inet4Address)next.append(link).append(';');
                    String now=next.toString();
                    if(!now.equals(addresses.put(network,now)))kick(app);
                }
                @Override public void onLost(Network network) { addresses.remove(network); kick(app); }
            });
        } catch(RuntimeException unavailable) {
            // The normal periodic check is still available.
            DiagnosticLog.error("HUB_WIFI_CALLBACK",unavailable);
        }
    }

    private static void clearRecoveryRetry() {
        recoveryAttempts=0;
        if(recoveryRetry!=null)recoveryRetry.cancel(false);
        recoveryRetry=null;
    }

    private static void scheduleRecoveryRetry(Context context) {
        if(!paired(context)||lanRoutes(context).isEmpty()) {
            clearRecoveryRetry();
            return;
        }
        if(recoveryRetry!=null||recoveryAttempts>=RETRY_SECONDS.length)return;
        long delay=RETRY_SECONDS[recoveryAttempts++];
        recoveryRetry=EXEC.schedule(()->{
            recoveryRetry=null;
            syncQuietly(context);
        },delay,TimeUnit.SECONDS);
    }

    static void kick(Context context) {
        Context app=context.getApplicationContext();
        if(!paired(app)||!KICK_PENDING.compareAndSet(false,true))return;
        EXEC.schedule(()->{
            KICK_PENDING.set(false);
            syncQuietly(app);
        },1200L,TimeUnit.MILLISECONDS);
    }

    static boolean paired(Context context) {
        SharedPreferences prefs=prefs(context);
        return validId(prefs.getString(PREF_ID,""))
            &&validToken(prefs.getString(PREF_TOKEN,""));
    }

    /**
     * Stan faktycznego klienta DesktopHubSync (nie starszego serwera LAN
     * telefonu). "Połączono" wymaga świeżej udanej wymiany z PC.
     */
    static String connectionState(Context context) {
        if(BackupSyncGate.isHeld(context) || !conflict(context).isEmpty())
            return "KONFLIKT";
        if(!paired(context))return "NIESPAROWANO";
        if(transferringData)return "SYNCHRONIZACJA";
        SharedPreferences prefs=prefs(context);
        String state=prefs.getString(PREF_LAST_STATE,"OFFLINE");
        long at=prefs.getLong(PREF_LAST_SYNC,0L);
        long age=System.currentTimeMillis()-at;
        if(state.startsWith("ONLINE") && at>0L && age>=0L
                && age<=3L*POLL_SECONDS*1000L)
            return "POŁĄCZONO";
        // Rutynowe odświeżanie nie kasuje potwierdzonego, świeżego połączenia.
        if(state.startsWith("BŁĄD SYNCHRONIZACJI"))return "BŁĄD";
        if(SYNCING.get() || state.startsWith("PAROWANIE"))return "ŁĄCZENIE";
        return "ROZŁĄCZONO";
    }

    static String connectionAdvice(Context context) {
        String state=connectionState(context);
        if("NIESPAROWANO".equals(state))
            return "Na PC otwórz EDHOME Desktop → Ustawienia → "
                +"Połącz telefon przez QR, a następnie zeskanuj kod tutaj.";
        if("KONFLIKT".equals(state))
            return "Połączenie wymaga decyzji o danych telefonu i PC. "
                +"Wybierz Porównaj dane telefonu i PC. "
                +"Nie wybieraj nadpisania bez sprawdzenia kopii.";
        if("POŁĄCZONO".equals(state))
            return "Komputer jest dostępny. EDHOME może przesyłać dane automatycznie.";
        if("SYNCHRONIZACJA".equals(state))
            return "EDHOME przesyła lub zapisuje dane. Poczekaj na zakończenie.";
        if("BŁĄD".equals(state))
            return "Komputer odpowiedział, ale wymiana danych nie powiodła się. Szczegóły są powyżej.";
        if("ŁĄCZENIE".equals(state))
            return "Sprawdzam komputer. Włącz EDHOME Desktop i "
                +"pozostaw oba urządzenia w tej samej sieci lokalnej.";
        return "Nie ma potwierdzonego połączenia. Sprawdź, czy EDHOME Desktop "
            +"jest uruchomiony, oba urządzenia korzystają z tej samej sieci "
            +"oraz czy Zapora Windows nie blokuje aplikacji. "
            +"Jeśli router blokuje wykrywanie, wpisz aktualny adres IP komputera.";
    }

    static String status(Context context) {
        SharedPreferences prefs=prefs(context);
        if(BackupSyncGate.isHeld(context))
            return "WSTRZYMANO LAN po imporcie danych ZIP. "
                +"Telefon i PC mogą mieć różne wersje rekordów. "
                +"Zachowaj kopie obu urządzeń i rozstrzygnij konflikt "
                +"w sekcji Desktop / Wi-Fi przed wznowieniem synchronizacji.";
        if(!paired(context))return "Nie sparowano z EDHOME Desktop.";
        String host=prefs.getString(PREF_HOST,"");
        String state=prefs.getString(PREF_LAST_STATE,"OFFLINE");
        long last=prefs.getLong(PREF_LAST_SYNC,0L);
        String when=last<=0L?"nigdy":
            java.time.Instant.ofEpochMilli(last)
                .atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm:ss"));
        return state+"\nDesktop: "+(host.isBlank()?"szukanie w LAN":host+":"+PORT)
            +"\nOstatnia synchronizacja: "+when
            +"\nAPK: "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+")";
    }

    static String conflict(Context context) {
        return prefs(context).getString(PREF_CONFLICT,"");
    }

    static void clearPairing(Context context) {
        reviewedSnapshot=null;
        SharedPreferences prefs=prefs(context);
        prefs.edit().remove(PREF_ID).remove(PREF_HOST).remove(PREF_HOSTS)
            .remove(PREF_TOKEN).remove(PREF_BASE_SHA).remove(PREF_LAST_SYNC)
            .remove(PREF_LAST_STATE).remove(PREF_CONFLICT)
            .remove(PREF_DIAG_SENT_AT).remove(PREF_DIAG_ATTEMPT_AT).apply();
        baselineFile(context).delete();
        conflictFile(context).delete();
        DiagnosticLog.event("HUB_PAIRING_CLEARED");
    }

    static void pair(Context context,String desktopId,String token,
            List<String> hosts) {
        reviewedSnapshot=null;
        if(!validId(desktopId)||!validToken(token))
            throw new IllegalArgumentException("Nieprawidłowe dane Desktopu.");
        LinkedHashSet<String> validHosts=new LinkedHashSet<>();
        if(hosts!=null)for(String host:hosts)
            if(isPrivateLanIpv4(host))validHosts.add(host);
        if(validHosts.isEmpty())
            throw new IllegalArgumentException("QR nie zawiera adresu PC w sieci LAN.");
        String first=validHosts.iterator().next();
        SharedPreferences prefs=prefs(context);
        String device=prefs.getString(PREF_DEVICE,"");
        if(!validId(device)) {
            device=UUID.randomUUID().toString();
            prefs.edit().putString(PREF_DEVICE,device).apply();
        }
        // Ponowne skanowanie QR tego SAMEGO Desktopu nie może usunąć
        // wspólnej bazy porównawczej ani nierozstrzygniętego konfliktu.
        boolean sameDesktop=desktopId.equalsIgnoreCase(
            prefs.getString(PREF_ID,""));
        SharedPreferences.Editor editor=prefs.edit()
            .putString(PREF_ID,desktopId.toLowerCase(Locale.ROOT))
            .putString(PREF_TOKEN,token)
            .putString(PREF_HOST,first)
            .putString(PREF_HOSTS,android.text.TextUtils.join(",",validHosts))
            .putString(PREF_LAST_STATE,"PAROWANIE • szukam API Desktopu");
        if(!sameDesktop)editor.remove(PREF_CONFLICT).remove(PREF_DIAG_SENT_AT)
            .remove(PREF_DIAG_ATTEMPT_AT);
        editor.apply();
        if(!sameDesktop) {
            baselineFile(context).delete();
            conflictFile(context).delete();
        }
        DiagnosticLog.event("HUB_QR_SAVED",
            "desktop="+desktopId+" hosts="+android.text.TextUtils.join(",",validHosts));
        ensureScheduled(context);
        kick(context);
    }

    /**
     * Sam odczyt: podsumowanie liczby rekordów i rozbieżnych identyfikatorów,
     * bez żadnego zapisu na PC lub telefonie. Migawki są weryfikowane drugi
     * raz przy zatwierdzeniu, więc edycja po podglądzie blokuje wybór.
     */
    static void compareBeforeResolve(Context context,
            java.util.function.Consumer<DesktopSyncComparison.Report> ready,
            java.util.function.Consumer<String> failed) {
        Context app=context.getApplicationContext();
        EXEC.execute(()->{
            BackupSyncGate.enterTransfer();
            try {
                if(!SYNCING.compareAndSet(false,true)) {
                    failed.accept("Synchronizacja już trwa. Ponów porównanie.");
                    return;
                }
                try {
                    if(!paired(app))
                        throw new IllegalStateException(
                            "Najpierw sparuj Telefon z EDHOME Desktop.");
                    SharedPreferences prefs=prefs(app);
                    LanHost host=resolveHost(app,prefs);
                    if(host==null)
                        throw new IllegalStateException(
                            "Nie znaleziono PC w lokalnej sieci LAN.");
                    String local;
                    try(MainActivity.LocalDb helper=new MainActivity.LocalDb(app)) {
                        SQLiteDatabase db=helper.getWritableDatabase();
                        SyncRecordStore.ensureAll(db);
                        local=DataBackup.exportJson(db,prefs);
                    }
                    HttpResult remote=request(app,prefs,host,"GET",
                        "/snapshot",null,null);
                    if(remote.code!=200)
                        throw new IllegalStateException(
                            "Nie pobrano migawki z PC. HTTP "+remote.code+".");
                    DesktopSyncComparison.Report report=
                        DesktopSyncComparison.compare(local,remote.body);
                    reviewedSnapshot=new ReviewedSnapshot(
                        prefs.getString(PREF_ID,""),report);
                    DiagnosticLog.event("HUB_COMPARE_BEFORE_RECONCILE",
                        "identical="+report.identical);
                    ready.accept(report);
                } finally {
                    SYNCING.set(false);
                }
            } catch(Exception error) {
                reviewedSnapshot=null;
                DiagnosticLog.error("HUB_COMPARE_BEFORE_RECONCILE",error);
                failed.accept("Porównanie nie powiodło się: "
                    +shortMessage(error)
                    +". Nie zmieniono danych. Sprawdź połączenie i ponów.");
            } finally {
                BackupSyncGate.exitTransfer();
            }
        });
    }

    /** Przed zapisem porównaj ponownie BEZPOŚREDNIO z migawkami w dialogu. */
    private static void verifyReviewedState(Context context,
            SharedPreferences prefs,String currentPhone,String currentDesktop)
            throws Exception {
        if(!BackupSyncGate.isHeld(context))return;
        ReviewedSnapshot approved=reviewedSnapshot;
        if(approved==null
                ||System.currentTimeMillis()-approved.at>REVIEW_MAX_AGE_MS
                ||!approved.desktopId.equals(prefs.getString(PREF_ID,""))) {
            throw new IllegalStateException(
                "Brak aktualnego porównania. Otwórz Porównaj dane telefonu i PC.");
        }
        String phone=DesktopSyncComparison.fingerprint(currentPhone);
        String desktop=DesktopSyncComparison.fingerprint(currentDesktop);
        if(!approved.phoneFingerprint.equals(phone)
                ||!approved.desktopFingerprint.equals(desktop)) {
            reviewedSnapshot=null;
            DiagnosticLog.event("HUB_REVIEW_STALE_REJECTED");
            throw new IllegalStateException(
                "Dane zmieniły się od porównania. Nic nie nadpisano. "
                +"Wykonaj ponowne porównanie przed wyborem wersji.");
        }
    }

    static void resolveDesktop(Context context) {
        Context app=context.getApplicationContext();
        EXEC.execute(()->{
            BackupSyncGate.enterTransfer();
            try {
                if(!SYNCING.compareAndSet(false,true))return;
            try {
                SharedPreferences prefs=prefs(app);
                LanHost host=resolveHost(app,prefs);
                if(host==null)throw new IllegalStateException("Nie znaleziono Desktopu.");
                String expectedLocal;
                try(MainActivity.LocalDb helper=new MainActivity.LocalDb(app)) {
                    expectedLocal=DataBackup.exportJson(
                        helper.getWritableDatabase(),prefs);
                }
                HttpResult result=request(app,prefs,host,"GET","/snapshot",null,null);
                if(result.code!=200)throw new IllegalStateException(
                    "Desktop odpowiedział HTTP "+result.code+".");
                verifyReviewedState(app,prefs,expectedLocal,result.body);
                // Zanim przyjmiemy wersję PC, zapisz całą lokalną historię ZIP.
                // Jeśli użytkownik zmienił dane podczas pobierania, przerwij.
                saveConflictBackup(app,prefs);
                applyServerSnapshot(app,prefs,result.body,result.sha256,expectedLocal);
                clearConflict(app,prefs);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • konflikt rozwiązany wersją Desktop").apply();
                DiagnosticLog.event("HUB_CONFLICT_DESKTOP_WON");
            } catch(Exception error) {
                DiagnosticLog.error("HUB_CONFLICT_DESKTOP",error);
            } finally {
                SYNCING.set(false);
            }
            } finally {
                BackupSyncGate.exitTransfer();
            }
        });
    }

    static void resolvePhone(Context context) {
        Context app=context.getApplicationContext();
        EXEC.execute(()->{
            BackupSyncGate.enterTransfer();
            try {
                if(!SYNCING.compareAndSet(false,true))return;
            try {
                SharedPreferences prefs=prefs(app);
                String patch=readText(conflictFile(app));
                LanHost host=resolveHost(app,prefs);
                if(host==null)throw new IllegalStateException("Nie znaleziono Desktopu.");
                String expectedLocal;
                try(MainActivity.LocalDb helper=new MainActivity.LocalDb(app)) {
                    expectedLocal=DataBackup.exportJson(
                        helper.getWritableDatabase(),prefs);
                }
                HttpResult result;
                if(!patch.isBlank()) {
                    if(BackupSyncGate.isHeld(app))
                        throw new IllegalStateException(
                            "Po imporcie ZIP niedozwolone jest wysłanie "
                            +"starego patcha konfliktu. Porównaj ponownie dane.");
                    result=request(app,prefs,host,"POST",
                        "/resolve-phone",patch,"application/json; charset=utf-8");
                } else {
                    // Konflikt pierwszego parowania nie ma bazowej rewizji.
                    // Użytkownik wybrał Telefon: wykonaj pełny CAS przeciw
                    // AKTUALNEJ wersji PC, z backupem po obu stronach.
                    saveConflictBackup(app,prefs);
                    HttpResult remote=request(app,prefs,host,"GET",
                        "/snapshot",null,null);
                    if(remote.code!=200)
                        throw new IllegalStateException(
                            "Nie pobrano stanu PC przed wyborem Telefon.");
                    verifyReviewedState(app,prefs,expectedLocal,remote.body);
                    String remoteSha=remote.sha256.isBlank()
                        ?sha256(remote.body):remote.sha256;
                    result=request(app,prefs,host,"POST",
                        "/snapshot",expectedLocal,"application/json; charset=utf-8",
                        "X-EDHOME-BASE-SHA256",remoteSha);
                }
                if(result.code==409)
                    throw new IllegalStateException(
                        "Desktop zmienił dane podczas rozstrzygania konfliktu. "
                        +"Powtórz po ponownym sprawdzeniu.");
                if(result.code!=200)throw new IllegalStateException(
                    "Desktop odpowiedział HTTP "+result.code+".");
                applyServerSnapshot(app,prefs,result.body,result.sha256,expectedLocal);
                clearConflict(app,prefs);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • konflikt rozwiązany wersją telefonu").apply();
                DiagnosticLog.event("HUB_CONFLICT_PHONE_WON");
            } catch(Exception error) {
                DiagnosticLog.error("HUB_CONFLICT_PHONE",error);
            } finally {
                SYNCING.set(false);
            }
            } finally {
                BackupSyncGate.exitTransfer();
            }
        });
    }

    private static void syncQuietly(Context context) {
        if(!paired(context))return;
        BackupSyncGate.enterTransfer();
        try {
            if(!SYNCING.compareAndSet(false,true))return;
            boolean manual=MANUAL_CHECK.getAndSet(false);
            verifiedDuringSync=false;
            try {
                syncOnce(context);
                if(manual && !transferringData && conflict(context).isEmpty()
                        && !BackupSyncGate.isHeld(context))
                    publishSyncNotice("Sprawdzono komputer. Brak zmian.");
                clearRecoveryRetry();
            } catch(Exception error) {
                SharedPreferences prefs=prefs(context);
                prefs.edit().putString(PREF_LAST_STATE,
                    (verifiedDuringSync?"BŁĄD SYNCHRONIZACJI • ":"OFFLINE • ")
                        +shortMessage(error)).apply();
                if(manual)publishSyncNotice(verifiedDuringSync
                    ?"PC odpowiada, ale synchronizacja nie powiodła się."
                    :"Nie można połączyć się z komputerem.");
                DiagnosticLog.error("HUB_SYNC",error);
                if(error instanceof java.io.IOException)scheduleRecoveryRetry(context);
            } finally {
                transferringData=false;
                SYNCING.set(false);
            }
        } finally {
            BackupSyncGate.exitTransfer();
            // Telemetria lokalna: przy konflikcie synchronizacja danych jest
            // wstrzymana, ale diagnostyka telefonu nadal może dotrzeć na PC.
            String state=prefs(context).getString(PREF_LAST_STATE,"");
            if((state.startsWith("ONLINE")||state.startsWith("API POŁĄCZONE"))
                    &&System.currentTimeMillis()-prefs(context).getLong(PREF_DIAG_ATTEMPT_AT,0L)
                    >=DIAG_INTERVAL_MS) {
                try {
                    sendDiagnostics(context,false);
                } catch(Exception error) {
                    // Rate limited, including failures: no per-second log flood.
                    DiagnosticLog.error("HUB_DIAGNOSTICS_BACKGROUND",error);
                }
            }
        }
    }

    /**
     * Automatyczny transfer diagnostyki przez aktualny Hub (telefon → PC).
     * Identyfikator SHA jest liczony z tej samej, niezmiennej migawki co body.
     * Android kasuje zapisany fragment tylko po odpowiedzi Desktopu z tym SHA.
     * Wszelkie nowe wpisy powstałe w międzyczasie zostają na telefonie.
     */
    private static String sendDiagnostics(Context context,boolean manual)
            throws Exception {
        if(!paired(context))throw new IllegalStateException(
            "Najpierw sparuj EDHOME z komputerem.");
        SharedPreferences preferences=prefs(context);
        if(!manual) {
            long now=System.currentTimeMillis();
            long last=preferences.getLong(PREF_DIAG_ATTEMPT_AT,0L);
            if(now-last<DIAG_INTERVAL_MS)return "Następna automatyczna próba za chwilę.";
            preferences.edit().putLong(PREF_DIAG_ATTEMPT_AT,now).apply();
        }
        // Nie budź LAN tylko po to, żeby zgłosić brak logów.
        if(DiagnosticLog.readFullText().isBlank())
            return "Brak nowych logów do przeniesienia.";
        LanHost host=resolveHost(context,preferences);
        if(host==null)throw new IllegalStateException(
            "Desktop nie odpowiada w sieci LAN (port 45823).");
        DiagnosticLog.Transfer transfer=DiagnosticLog.captureTransfer();
        if(transfer.id.isBlank())return "Brak nowych logów do przeniesienia.";
        JSONObject payload=new JSONObject();
        payload.put("log",transfer.body);
        HttpResult response=request(context,preferences,host,"POST",
            "/diagnostics-upload",payload.toString(),
            "application/json; charset=utf-8");
        if(response.code!=200)throw new IllegalStateException(
            "Desktop odrzucił logi: HTTP "+response.code+". "
                +"Zaktualizuj również EDHOME Desktop.");
        JSONObject receipt=new JSONObject(response.body);
        if(!receipt.optBoolean("ok",false)
                ||!transfer.id.equals(receipt.optString("transferId",""))) {
            throw new IllegalStateException(
                "Desktop nie potwierdził identycznej zawartości logów. "
                    +"Logi pozostały na Androidzie.");
        }
        boolean cleared=DiagnosticLog.clearIfTransferred(transfer.id);
        preferences.edit().putLong(PREF_DIAG_SENT_AT,System.currentTimeMillis())
            .apply();
        if(BackupSyncGate.isHeld(context) || !conflict(context).isBlank()) {
            preferences.edit().putString(PREF_LAST_STATE,
                "API POŁĄCZONE • dane czekają na uzgodnienie").apply();
        } else if(preferences.getString(PREF_LAST_STATE,"").startsWith("PAROWANIE")) {
            preferences.edit().putString(PREF_LAST_STATE,
                "API POŁĄCZONE • oczekiwanie na pierwszą synchronizację").apply();
        }
        // Nie dopisuj udanego transferu do właśnie wyczyszczonych logów.
        // Desktop przechowuje jego potwierdzenie i zapisuje własny wpis.
        return cleared
            ? "Desktop zapisał logi w archiwum i potwierdził transfer SHA-256. "
                +"Przeniesione wpisy usunięto z telefonu."
            : "Desktop zapisał logi, ale na telefonie pojawiły się nowe wpisy. "
                +"Pozostały do następnego transferu — nic nie utracono.";
    }

    static void sendDiagnosticsNow(Context context,
            java.util.function.Consumer<String> ready,
            java.util.function.Consumer<String> failed) {
        Context app=context.getApplicationContext();
        EXEC.execute(()->{
            try { ready.accept(sendDiagnostics(app,true)); }
            catch(Exception error) {
                DiagnosticLog.error("HUB_DIAGNOSTICS_MANUAL",error);
                failed.accept("Nie przesłano logów: "+shortMessage(error));
            }
        });
    }

    private static void syncOnce(Context context) throws Exception {
        SharedPreferences prefs=prefs(context);
        if(BackupSyncGate.isHeld(context)) {
            if(prefs.getString(PREF_CONFLICT,"").isBlank())
                rememberConflict(context,prefs,
                    "Przywrócono ZIP: synchronizacja jest wstrzymana. "
                    +"Zachowaj obie kopie i wybierz świadomie Telefon lub Desktop.",
                    null);
            DiagnosticLog.event("HUB_RESTORE_HOLD_NO_AUTO_PUSH_PULL");
            heartbeatWithoutDataTransfer(context,prefs);
            return;
        }
        if(!prefs.getString(PREF_CONFLICT,"").isBlank()) {
            heartbeatWithoutDataTransfer(context,prefs);
            return;
        }
        LanHost host=resolveHost(context,prefs);
        if(host==null)throw new java.io.IOException("Nie znaleziono EDHOME Desktop w LAN.");
        verifiedDuringSync=true;
        register(context,prefs,host);

        HubState state=state(context,prefs,host);
        try(MainActivity.LocalDb helper=new MainActivity.LocalDb(context)) {
            SQLiteDatabase database=helper.getWritableDatabase();
            SyncRecordStore.ensureAll(database);
            String current=DataBackup.exportJson(database,prefs);

            if(!state.initialized) {
                transferringData=true;
                ensureFirstBackup(context,database,prefs);
                HttpResult boot=request(context,prefs,host,"POST",
                    "/bootstrap",current,"application/json; charset=utf-8");
                if(boot.code!=200)
                    throw new IllegalStateException("Bootstrap Desktop HTTP "+boot.code+".");
                applyServerSnapshot(context,prefs,boot.body,boot.sha256,current);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • pierwszy backup i synchronizacja OK").apply();
                DiagnosticLog.event("HUB_BOOTSTRAP_OK");
                publishSyncNotice("Zsynchronizowano pierwszą kopię danych.");
                return;
            }

            File baseline=baselineFile(context);
            if(!baseline.isFile()) {
                transferringData=true;
                ensureFirstBackup(context,database,prefs);
                HttpResult server=request(context,prefs,host,"GET","/snapshot",null,null);
                if(server.code!=200)
                    throw new IllegalStateException("Desktop snapshot HTTP "+server.code+".");
                JSONObject localRoot=new JSONObject(current);
                JSONObject remoteRoot=new JSONObject(server.body);
                // Brak baseline (np. po przełączeniu PC) nie jest zgodą na
                // skasowanie lokalnych wpisów Projektów, Magazynu i PayCheck.
                if(!canonical(localRoot.opt("settings")).equals(
                            canonical(remoteRoot.opt("settings")))
                        ||!canonical(localRoot.opt("tables")).equals(
                            canonical(remoteRoot.opt("tables")))) {
                    rememberConflict(context,prefs,
                        "Pierwsze połączenie z Desktopem mającym inne dane. "
                        +"Wybierz świadomie: zachowaj Telefon albo Desktop.",
                        null);
                    DiagnosticLog.event("HUB_NO_BASELINE_CONFLICT");
                    return;
                }
                applyServerSnapshot(context,prefs,server.body,server.sha256,current);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • pobrano stan Desktopu").apply();
                DiagnosticLog.event("HUB_BASELINE_CREATED");
                publishSyncNotice("Pobrano stan z komputera.");
                return;
            }

            String base=readText(baseline);
            PatchPlan plan=buildPatch(base,current);
            String baselineSha=prefs.getString(PREF_BASE_SHA,"");
            if(plan.fullSnapshot) {
                transferringData=true;
                HttpResult written=request(context,prefs,host,"POST","/snapshot",
                    current,"application/json; charset=utf-8",
                    "X-EDHOME-BASE-SHA256",baselineSha);
                if(written.code==409) {
                    rememberConflict(context,prefs,
                        "Konflikt ustawień / pełnego stanu. Wybierz Telefon albo Desktop.",
                        null);
                    return;
                }
                if(written.code!=200)
                    throw new IllegalStateException("Desktop zapis HTTP "+written.code+".");
                applyServerSnapshot(context,prefs,written.body,written.sha256,current);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • zsynchronizowano pełny stan").apply();
                publishSyncNotice("Zsynchronizowano pełny stan.");
                return;
            }

            if(plan.operations>0) {
                transferringData=true;
                HttpResult patched=request(context,prefs,host,"POST","/patch",
                    plan.payload.toString(),"application/json; charset=utf-8");
                if(patched.code==409) {
                    String detail=conflictText(patched.body);
                    rememberConflict(context,prefs,detail,plan.payload.toString());
                    return;
                }
                if(patched.code!=200)
                    throw new IllegalStateException("Desktop patch HTTP "+patched.code+".");
                applyServerSnapshot(context,prefs,patched.body,patched.sha256,current);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • wysłano "+plan.operations
                        +(plan.operations==1?" zmianę":" zmiany")).apply();
                DiagnosticLog.event("HUB_PATCH_OK","operations="+plan.operations);
                publishSyncNotice("Wysłano na PC • zmienione rekordy: "+plan.operations);
                return;
            }

            if(!state.snapshotSha256.isBlank()
                    &&!state.snapshotSha256.equalsIgnoreCase(baselineSha)) {
                transferringData=true;
                HttpResult server=request(context,prefs,host,"GET","/snapshot",null,null);
                if(server.code!=200)
                    throw new IllegalStateException("Desktop snapshot HTTP "+server.code+".");
                applyServerSnapshot(context,prefs,server.body,server.sha256,current);
                prefs.edit().putString(PREF_LAST_STATE,
                    "ONLINE • pobrano zmiany z Desktopu").apply();
                DiagnosticLog.event("HUB_PULL_OK");
                publishSyncNotice("Pobrano nowszy stan z komputera.");
            } else {
                prefs.edit().putLong(PREF_LAST_SYNC,System.currentTimeMillis())
                    .putString(PREF_LAST_STATE,"ONLINE • dane aktualne").apply();
            }
        }
    }

    /**
     * Przy konflikcie lub po imporcie ZIP utrzymujemy tylko obecność w LAN.
     * /status i /register nie przekazują ani nie nadpisują żadnych rekordów.
     * Nie ustawiamy PREF_LAST_SYNC, żeby nie udawać synchronizacji danych.
     */
    private static void heartbeatWithoutDataTransfer(Context context,
            SharedPreferences prefs) throws Exception {
        LanHost host=resolveHost(context,prefs);
        if(host==null)
            throw new java.io.IOException("Nie znaleziono API Desktopu w sieci LAN.");
        register(context,prefs,host);
        final String state="API POŁĄCZONE • dane czekają na uzgodnienie";
        if(!state.equals(prefs.getString(PREF_LAST_STATE,""))) {
            prefs.edit().putString(PREF_LAST_STATE,state).apply();
            DiagnosticLog.event("HUB_CONFLICT_API_HEARTBEAT_OK");
        }
    }

    private static void register(Context context,SharedPreferences prefs,LanHost host)
            throws Exception {
        String device=deviceId(prefs);
        long userId=prefs.getLong("active_member_id",0L);
        String userName="";
        try(MainActivity.LocalDb helper=new MainActivity.LocalDb(context);
            Cursor c=helper.getReadableDatabase().rawQuery(
                "SELECT name FROM household_members WHERE id=?",
                new String[]{Long.toString(userId)})) {
            if(c.moveToFirst())userName=c.getString(0);
        }
        JSONObject body=new JSONObject();
        body.put("deviceId",device);
        body.put("userId",Long.toString(userId));
        body.put("userName",userName);
        body.put("version",BuildConfig.VERSION_NAME);
        HttpResult result=request(context,prefs,host,"POST","/register",
            body.toString(),"application/json; charset=utf-8");
        if(result.code!=200)
            throw new IllegalStateException("Rejestracja telefonu HTTP "+result.code+".");
    }

    private static HubState state(Context context,SharedPreferences prefs,LanHost host)
            throws Exception {
        HttpResult result=request(context,prefs,host,"GET","/state",null,null);
        if(result.code!=200)
            throw new IllegalStateException("Stan Desktopu HTTP "+result.code+".");
        JSONObject json=new JSONObject(result.body);
        String id=json.optString("desktopId","");
        if(!id.equalsIgnoreCase(prefs.getString(PREF_ID,"")))
            throw new IllegalStateException("To inny EDHOME Desktop.");
        return new HubState(json.optBoolean("initialized",false),
            json.optString("snapshotSha256",""),
            json.optLong("revision",0L),
            json.optString("version",""));
    }

    private static final class LanRoute {
        final Network network;
        final List<LinkAddress> addresses;
        final String label;
        LanRoute(Network network,List<LinkAddress> addresses,String label) {
            this.network=network;this.addresses=addresses;this.label=label;
        }
        boolean contains(InetAddress host) {
            for(LinkAddress link:addresses)
                if(LanIpv4Routes.sameSubnet(link.getAddress(),link.getPrefixLength(),host))
                    return true;
            return false;
        }
    }

    private static final class LanHost {
        final LanRoute route;
        final String address;
        LanHost(LanRoute route,String address){this.route=route;this.address=address;}
    }

    private static List<LanRoute> lanRoutes(Context context) {
        ArrayList<LanRoute> result=new ArrayList<>();
        ConnectivityManager manager=(ConnectivityManager)context.getSystemService(
            Context.CONNECTIVITY_SERVICE);
        if(manager==null)return result;
        try {
            for(Network network:manager.getAllNetworks()) {
                NetworkCapabilities caps=manager.getNetworkCapabilities(network);
                if(caps==null||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
                boolean wifi=caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                boolean ethernet=caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                if(!wifi&&!ethernet)continue;
                LinkProperties links=manager.getLinkProperties(network);
                if(links==null)continue;
                ArrayList<LinkAddress> ipv4=new ArrayList<>();
                for(LinkAddress link:links.getLinkAddresses())
                    if(link.getAddress() instanceof Inet4Address
                            &&!link.getAddress().isLoopbackAddress())
                        ipv4.add(link);
                if(!ipv4.isEmpty())result.add(new LanRoute(network,ipv4,wifi?"Wi-Fi":"Ethernet"));
            }
        } catch(RuntimeException unavailable) {
            DiagnosticLog.error("HUB_LAN_ROUTES",unavailable);
        }
        return result;
    }

    private static LinkedHashSet<String> savedCandidates(SharedPreferences prefs) {
        LinkedHashSet<String> candidates=new LinkedHashSet<>();
        if(isPrivateLanIpv4(prefs.getString(PREF_HOST,"").trim()))
            candidates.add(prefs.getString(PREF_HOST,"").trim());
        for(String raw:prefs.getString(PREF_HOSTS,"").split(",")) {
            String host=raw.trim();
            if(isPrivateLanIpv4(host))candidates.add(host);
            if(candidates.size()>=MAX_SAVED_HOSTS)break;
        }
        return candidates;
    }

    private static LanRoute chooseRoute(List<LanRoute> routes,String address) throws Exception {
        InetAddress target=InetAddress.getByName(address);
        for(LanRoute route:routes)if(route.contains(target))return route;
        return routes.get(0);
    }

    private static boolean verifiedHost(Context context,SharedPreferences prefs,LanHost host)
            throws Exception {
        HttpResult status=request(context,prefs,host,"GET","/status",null,null);
        if(status.code!=200) {
            DiagnosticLog.event("HUB_HOST_HTTP_REJECTED",
                "host="+host.address+" code="+status.code);
            return false;
        }
        JSONObject json=new JSONObject(status.body);
        if(!prefs.getString(PREF_ID,"").equalsIgnoreCase(json.optString("desktopId",""))) {
            DiagnosticLog.event("HUB_HOST_ID_MISMATCH","host="+host.address);
            return false;
        }
        DiagnosticLog.event("HUB_HOST_OK","host="+host.address+" route="+host.route.label
            +" version="+json.optString("version","?"));
        return true;
    }

    private static LanHost resolveHost(Context context,SharedPreferences prefs)
            throws java.io.IOException {
        List<LanRoute> routes=lanRoutes(context);
        if(routes.isEmpty()) {
            DiagnosticLog.event("HUB_LAN_UNAVAILABLE","no local IPv4 network");
            throw new java.io.IOException("Brak lokalnego Wi-Fi/Ethernet z adresem IPv4.");
        }
        Set<String> candidates=savedCandidates(prefs);
        String previous=prefs.getString(PREF_HOST,"").trim();
        Set<String> last=candidates.contains(previous)
            ?Collections.singleton(previous):Collections.emptySet();
        // Keep the normal path fast, but don't wait on every old QR address before discovery.
        LanHost saved=probeSaved(context,prefs,routes,last,true);
        if(saved!=null)return saved;
        for(LanRoute route:routes) {
            String address=discover(route,prefs.getString(PREF_ID,""));
            if(address==null)continue;
            LanHost found=new LanHost(route,address);
            try {
                // A UDP response is only a hint, never a successful pairing or a data endpoint.
                if(!verifiedHost(context,prefs,found))continue;
                prefs.edit().putString(PREF_HOST,address).apply();
                DiagnosticLog.event("HUB_REDISCOVERED","host="+address+" route="+route.label);
                return found;
            } catch(Exception problem) {
                DiagnosticLog.event("HUB_DISCOVERED_HTTP_FAILED",
                    "host="+address+" type="+problem.getClass().getSimpleName());
            }
        }
        candidates.removeAll(last);
        LanHost other=probeSaved(context,prefs,routes,candidates,true);
        if(other!=null)return other;
        // Support saved private addresses routed through the local router too.
        return probeSaved(context,prefs,routes,savedCandidates(prefs),false);
    }

    private static LanHost probeSaved(Context context,SharedPreferences prefs,List<LanRoute> routes,
            Set<String> candidates,boolean sameSubnet) {
        for(String address:candidates)try {
            LanRoute route=chooseRoute(routes,address);
            if(route.contains(InetAddress.getByName(address))!=sameSubnet)continue;
            LanHost candidate=new LanHost(route,address);
            DiagnosticLog.event("HUB_HOST_CHECK","host="+address+" route="+route.label);
            if(verifiedHost(context,prefs,candidate)) {
                if(!address.equals(prefs.getString(PREF_HOST,"")))
                    prefs.edit().putString(PREF_HOST,address).apply();
                return candidate;
            }
        } catch(Exception problem) {
            DiagnosticLog.event("HUB_HOST_UNREACHABLE",
                "host="+address+" type="+problem.getClass().getSimpleName());
        }
        return null;
    }

    private static String discover(LanRoute route,String desktopId) {
        if(!validId(desktopId))return null;
        try(DatagramSocket socket=new DatagramSocket(null)) {
            route.network.bindSocket(socket);
            socket.bind(new InetSocketAddress(0));
            socket.setBroadcast(true);
            byte[] query=("EDHOME_DISCOVER_V1 "+desktopId).getBytes(StandardCharsets.US_ASCII);
            Set<InetAddress> destinations=new LinkedHashSet<>();
            for(LinkAddress link:route.addresses) {
                InetAddress broadcast=LanIpv4Routes.broadcast(link.getAddress(),link.getPrefixLength());
                if(broadcast!=null)destinations.add(broadcast);
            }
            destinations.add(InetAddress.getByName("255.255.255.255"));
            boolean sent=false;
            for(InetAddress destination:destinations)try {
                socket.send(new DatagramPacket(query,query.length,destination,DISCOVERY_PORT));
                sent=true;
            } catch(java.io.IOException rejected) {
                DiagnosticLog.event("HUB_DISCOVERY_SEND_FAILED", "route="+route.label);
            }
            if(!sent)return null;
            long deadline=SystemClock.elapsedRealtime()+DISCOVERY_WINDOW_MS;
            byte[] buffer=new byte[512];
            while(SystemClock.elapsedRealtime()<deadline) {
                socket.setSoTimeout((int)Math.max(1L,deadline-SystemClock.elapsedRealtime()));
                DatagramPacket reply=new DatagramPacket(buffer,buffer.length);
                socket.receive(reply);
                String address=reply.getAddress().getHostAddress();
                if(reply.getPort()!=DISCOVERY_PORT||!isPrivateLanIpv4(address))continue;
                String message=new String(reply.getData(),reply.getOffset(),
                    reply.getLength(),StandardCharsets.US_ASCII).trim();
                String[] parts=message.split("\\|");
                if(parts.length==4&&"EDHOME_DESKTOP_V1".equals(parts[0])
                        &&desktopId.equalsIgnoreCase(parts[1])
                        &&Integer.toString(PORT).equals(parts[2]))
                    return address;
            }
        } catch(SocketTimeoutException timeout) {
            DiagnosticLog.event("HUB_DISCOVERY_TIMEOUT","route="+route.label);
        } catch(Exception problem) {
            DiagnosticLog.event("HUB_DISCOVERY_FAILED",
                "route="+route.label+" type="+problem.getClass().getSimpleName());
        }
        return null;
    }

    static void updateHostAddress(Context context,String input,
            java.util.function.Consumer<String> ready,java.util.function.Consumer<String> failed) {
        Context app=context.getApplicationContext();
        String address=input==null?"":input.trim();
        if(!isPrivateLanIpv4(address)) {
            failed.accept("Podaj lokalny adres IPv4 komputera wyświetlony w EDHOME Desktop.");
            return;
        }
        EXEC.execute(()->{
            SharedPreferences prefs=prefs(app);
            try {
                if(!paired(app))throw new IllegalStateException("Najpierw sparuj komputer kodem QR.");
                String id=prefs.getString(PREF_ID,"");
                List<LanRoute> routes=lanRoutes(app);
                if(routes.isEmpty())
                    throw new IllegalStateException("Telefon nie ma lokalnego Wi-Fi/Ethernet z IPv4.");
                LanHost candidate=new LanHost(chooseRoute(routes,address),address);
                if(!verifiedHost(app,prefs,candidate)
                        ||!id.equals(prefs.getString(PREF_ID,"")))
                    throw new IllegalStateException("Pod tym adresem nie odpowiada sparowany EDHOME Desktop.");
                prefs.edit().putString(PREF_HOST,address).apply();
                clearRecoveryRetry();
                ready.accept(address);
                kick(app);
            } catch(java.io.IOException offline) {
                failed.accept("Nie można połączyć się z "+address+". Sprawdź adres, EDHOME na PC i sieć lokalną.");
            } catch(Exception error) {
                failed.accept(shortMessage(error));
            }
        });
    }

    static String diagnostics(Context context) {
        SharedPreferences prefs=prefs(context);
        StringBuilder out=new StringBuilder();
        out.append("EDHOME Android ").append(BuildConfig.VERSION_NAME)
            .append(" (").append(BuildConfig.VERSION_CODE).append(")\n");
        out.append("Sparowano: ").append(paired(context)?"TAK":"NIE").append("\n");
        out.append("Zapamiętany host: ")
            .append(prefs.getString(PREF_HOST,"brak")).append(":").append(PORT).append("\n");
        out.append("Stan: ").append(prefs.getString(PREF_LAST_STATE,"brak")).append("\n");
        out.append("Ostatnia synchronizacja: ")
            .append(prefs.getLong(PREF_LAST_SYNC,0L)).append("\n");
        List<LanRoute> routes=lanRoutes(context);
        if(routes.isEmpty())out.append("Sieć LAN: brak aktywnego Wi-Fi/Ethernet z IPv4.\n");
        else for(LanRoute route:routes) {
            out.append("Sieć LAN: ").append(route.label).append(" ").append(route.addresses)
                .append("\n");
        }
        if(!paired(context)||routes.isEmpty())return out.toString();
        for(String address:savedCandidates(prefs)) {
            try {
                LanHost host=new LanHost(chooseRoute(routes,address),address);
                long started=SystemClock.elapsedRealtime();
                HttpResult result=request(context,prefs,host,"GET","/status",null,null);
                long ms=SystemClock.elapsedRealtime()-started;
                out.append("TCP/HTTP ").append(address).append(":").append(PORT)
                    .append(" → HTTP ").append(result.code).append(" • ").append(ms).append(" ms");
                if(result.code==200) {
                    JSONObject json=new JSONObject(result.body);
                    out.append(" • Desktop ").append(json.optString("version","?"))
                        .append(" • ID ")
                        .append(prefs.getString(PREF_ID,"").equalsIgnoreCase(
                            json.optString("desktopId",""))?"ZGODNE":"INNE");
                } else if(result.code==401)out.append(" • odrzucono parowanie");
                out.append("\n");
            } catch(Exception problem) {
                out.append("TCP/HTTP ").append(address).append(":").append(PORT)
                    .append(" → BRAK POŁĄCZENIA • ")
                    .append(shortMessage(problem)).append("\n");
            }
        }
        for(LanRoute route:routes) {
            String found=discover(route,prefs.getString(PREF_ID,""));
            out.append("Discovery UDP (").append(route.label).append(") ").append(DISCOVERY_PORT)
                .append(": ").append(found==null?"BRAK ODPOWIEDZI":found).append("\n");
        }
        out.append("Token: zapisany, celowo nie jest pokazywany.");
        return out.toString();
    }

    private static HttpResult request(Context context,SharedPreferences prefs,
            LanHost host,String method,String path,String body,String contentType,
            String...extraHeaders) throws Exception {
        URL url=new URL("http://"+host.address+":"+PORT+path);
        HttpURLConnection connection=(HttpURLConnection)(Build.VERSION.SDK_INT>=23
            ?host.route.network.openConnection(url,Proxy.NO_PROXY)
            :host.route.network.openConnection(url));
        try {
            boolean probe="/status".equals(path);
            connection.setConnectTimeout(probe?PROBE_TIMEOUT_MS:3000);
            connection.setReadTimeout(probe?PROBE_TIMEOUT_MS:16000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept","application/json");
            connection.setRequestProperty("Connection","close");
            connection.setRequestProperty("X-EDHOME-TOKEN",prefs.getString(PREF_TOKEN,""));
            connection.setRequestProperty("X-EDHOME-DEVICE-ID",deviceId(prefs));
            connection.setRequestProperty("X-EDHOME-ANDROID-VERSION",BuildConfig.VERSION_NAME);
            for(int i=0;i+1<extraHeaders.length;i+=2)
                connection.setRequestProperty(extraHeaders[i],extraHeaders[i+1]);
            if(body!=null) {
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                if(bytes.length>DataBackup.MAX_BYTES)
                    throw new IllegalArgumentException("Pakiet synchronizacji przekracza 8 MB.");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type",
                    contentType==null?"application/json; charset=utf-8":contentType);
                connection.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=connection.getOutputStream()) {
                    out.write(bytes);
                    out.flush();
                }
            }
            int code=connection.getResponseCode();
            InputStream input=code>=400?connection.getErrorStream():connection.getInputStream();
            String response=input==null?"":readBounded(input,DataBackup.MAX_BYTES);
            String sha=connection.getHeaderField("X-EDHOME-SNAPSHOT-SHA256");
            if(code>=500)
                throw new HubReplyException("Hub zwrócił HTTP "+code+" ("+path+"). Sprawdź log Desktopu.",null);
            return new HttpResult(code,response,sha==null?"":sha);
        } catch(java.io.EOFException error) {
            throw new HubReplyException("Hub przerwał odpowiedź ("+path+"). Ponawiam połączenie.",error);
        } finally {
            connection.disconnect();
        }
    }

    private static void applyServerSnapshot(Context context,SharedPreferences prefs,
            String server,String suppliedSha) throws Exception {
        applyServerSnapshot(context,prefs,server,suppliedSha,null);
    }

    /** Odmowa podmiany, jeżeli użytkownik edytował dane podczas transferu LAN. */
    private static void applyServerSnapshot(Context context,SharedPreferences prefs,
            String server,String suppliedSha,String expectedLocal) throws Exception {
        String sha=sha256(server);
        if(suppliedSha!=null&&!suppliedSha.isBlank()&&!sha.equalsIgnoreCase(suppliedSha))
            throw new java.io.IOException("Niepełna odpowiedź Desktopu. Ponowimy synchronizację.");
        JSONObject parsed=new JSONObject(server);
        String current;
        try(MainActivity.LocalDb helper=new MainActivity.LocalDb(context)) {
            SQLiteDatabase database=helper.getWritableDatabase();
            SyncRecordStore.ensureAll(database);
            current=DataBackup.exportJson(database,prefs);
            if(expectedLocal!=null) {
                JSONObject expected=new JSONObject(expectedLocal);
                JSONObject actual=new JSONObject(current);
                for(String section:new String[]{"settings","tables","syncRecords"}) {
                    if(!canonical(expected.opt(section)).equals(
                            canonical(actual.opt(section))))
                        throw new IllegalStateException(
                            "Dane telefonu zmieniły się podczas synchronizacji; "
                            +"nie nadpisano nowych zmian ("+section+").");
                }
            }
            // createdAt/sourceVersion są znacznikami eksportu, a nie zmianą
            // rzeczywistych danych. Nie odtwarzaj całej bazy dla samego nagłówka.
            // W szczególności nie uruchamiaj kosztownego restore po każdej
            // odpowiedzi Huba na własny snapshot telefonu.
            JSONObject localRoot=new JSONObject(current);
            boolean dataChanged=false;
            for(String section:new String[]{"settings","tables","syncRecords"}) {
                if(!canonical(localRoot.opt(section)).equals(
                        canonical(parsed.opt(section)))) {
                    dataChanged=true;
                    break;
                }
            }
            boolean sameSettings=canonical(localRoot.opt("settings")).equals(
                canonical(parsed.opt("settings")));
            boolean sameTables=canonical(localRoot.opt("tables")).equals(
                canonical(parsed.opt("tables")));
            if(sameSettings && sameTables
                    &&!canonical(localRoot.opt("syncRecords")).equals(
                        canonical(parsed.opt("syncRecords")))) {
                // Wyrównaj jedynie metadane synchronizacji. W przeciwnym razie
                // przyjęcie tego samego zestawu rekordów wymuszało cały restore,
                // powodowało zbędną walidację i potrafiło zatrzymać Hub w konflikcie.
                database.beginTransaction();
                try {
                    SyncRecordStore.restoreMetadata(database,
                        parsed.getJSONArray("syncRecords"));
                    database.setTransactionSuccessful();
                } finally {
                    database.endTransaction();
                }
                DiagnosticLog.event("HUB_METADATA_ONLY_APPLIED");
                dataChanged=false;
            }
            if(dataChanged) {
                try {
                    DataBackup.restoreJson(database,prefs,server);
                } catch(IllegalArgumentException invalid) {
                    // Nazwy tabel i kolumn są definiowane w kodzie, nie są
                    // danymi użytkownika: komunikat może trafić do diagnostyki.
                    DiagnosticLog.event("HUB_SNAPSHOT_REJECTED",
                        DataBackup.safeHubFailureCode(invalid));
                    throw invalid;
                }
                ReminderReceiver.schedule(context);
                DeviceTimerReceiver.scheduleAll(context);
            } else {
                DiagnosticLog.event("HUB_DATA_IDENTICAL_NO_RESTORE");
            }
        }
        writeText(baselineFile(context),server);
        prefs.edit().putString(PREF_BASE_SHA,sha)
            .putLong(PREF_LAST_SYNC,System.currentTimeMillis())
            .putString(PREF_LAST_STATE,"ONLINE • zsynchronizowano").apply();
    }

    private static void ensureFirstBackup(Context context,SQLiteDatabase database,
            SharedPreferences prefs) throws Exception {
        if(prefs.getBoolean(PREF_FIRST_BACKUP,false))return;
        DataBackupArchive.Created created=DataBackupArchive.create(context,database,prefs);
        try {
            File dir=new File(context.getFilesDir(),"hub-first-backup");
            if(!dir.exists()&&!dir.mkdirs())
                throw new IllegalStateException("Nie utworzono katalogu pierwszego backupu.");
            String stamp=java.time.format.DateTimeFormatter
                .ofPattern("yyyy-MM-dd_HH-mm-ss")
                .withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.now());
            File target=new File(dir,"EDHOME-before-first-desktop-"+stamp+".zip");
            try(FileInputStream in=new FileInputStream(created.file);
                FileOutputStream out=new FileOutputStream(target)) {
                byte[] buffer=new byte[8192];
                for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);
                out.flush();
            }
            prefs.edit().putBoolean(PREF_FIRST_BACKUP,true).apply();
            DiagnosticLog.event("HUB_FIRST_PHONE_BACKUP_SAVED",
                "bytes="+target.length());
        } finally {
            created.file.delete();
        }
    }

    /** Lokalna kopia przed ręcznym rozwiązaniem konfliktu na korzyść PC. */
    private static void saveConflictBackup(Context context,SharedPreferences prefs)
            throws Exception {
        try(MainActivity.LocalDb helper=new MainActivity.LocalDb(context)) {
            SQLiteDatabase database=helper.getWritableDatabase();
            DataBackupArchive.Created created=DataBackupArchive.create(
                context,database,prefs);
            try {
                File dir=new File(context.getFilesDir(),"hub-conflict-backups");
                if(!dir.exists()&&!dir.mkdirs())
                    throw new IllegalStateException(
                        "Nie utworzono katalogu kopii sprzed konfliktu.");
                String stamp=java.time.format.DateTimeFormatter
                    .ofPattern("yyyy-MM-dd_HH-mm-ss_SSS")
                    .withZone(java.time.ZoneId.systemDefault())
                    .format(java.time.Instant.now());
                File target=new File(dir,"EDHOME-before-conflict-"+stamp+".zip");
                try(FileInputStream in=new FileInputStream(created.file);
                    FileOutputStream out=new FileOutputStream(target)) {
                    byte[] buffer=new byte[8192];
                    for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);
                    out.getFD().sync();
                }
                if(target.length()!=created.file.length())
                    throw new IllegalStateException(
                        "Kopia konfliktowa jest niekompletna.");
                DiagnosticLog.event("HUB_CONFLICT_BACKUP_SAVED",
                    "bytes="+target.length());
            } finally {
                created.file.delete();
            }
        }
    }

    private static PatchPlan buildPatch(String baseline,String current) throws Exception {
        JSONObject beforeRoot=new JSONObject(baseline);
        JSONObject afterRoot=new JSONObject(current);
        // Ustawienia niezwiązane z Budżetem nadal wymagają pełnego CAS.
        // Pozycje, odbiorcy i zdarzenia budżetowe są natomiast wysyłane
        // per UUID, bez nadpisywania niezależnych zmian wykonanych na PC.
        JSONObject budgetDelta=budgetSettingsDelta(
            beforeRoot.optJSONObject("settings"),
            afterRoot.optJSONObject("settings"));
        if(budgetDelta==null)return PatchPlan.full();
        int budgetChanges=0;
        for(Iterator<String> it=budgetDelta.keys();it.hasNext();)
            budgetChanges+=budgetDelta.getJSONArray(it.next()).length();
        if(budgetChanges>500)return PatchPlan.full();

        JSONObject beforeTables=beforeRoot.getJSONObject("tables");
        JSONObject afterTables=afterRoot.getJSONObject("tables");
        Map<String,JSONObject> baseMeta=metaByRow(beforeRoot);
        Map<String,JSONObject> currentMeta=metaByRow(afterRoot);
        List<String> tables=new ArrayList<>();
        for(Iterator<String> it=beforeTables.keys();it.hasNext();)tables.add(it.next());
        for(Iterator<String> it=afterTables.keys();it.hasNext();) {
            String table=it.next();
            if(!tables.contains(table))tables.add(table);
        }
        Collections.sort(tables);
        JSONArray operations=new JSONArray();
        for(String table:tables) {
            JSONArray before=beforeTables.optJSONArray(table);
            JSONArray after=afterTables.optJSONArray(table);
            if(before==null||after==null)return PatchPlan.full();
            if(canonical(before).equals(canonical(after)))continue;
            Map<String,JSONObject> beforeRows=rowsByKey(table,before);
            Map<String,JSONObject> afterRows=rowsByKey(table,after);
            if(beforeRows==null||afterRows==null)return PatchPlan.full();
            Set<String> keys=new java.util.TreeSet<>();
            keys.addAll(beforeRows.keySet());
            keys.addAll(afterRows.keySet());
            for(String rowKey:keys) {
                JSONObject oldRow=beforeRows.get(rowKey);
                JSONObject newRow=afterRows.get(rowKey);
                if(oldRow!=null&&newRow!=null
                        &&canonical(oldRow).equals(canonical(newRow)))continue;
                String metaKey=table+"\u0000"+rowKey;
                JSONObject meta=oldRow==null?currentMeta.get(metaKey):baseMeta.get(metaKey);
                if(meta==null)return PatchPlan.full();
                String uuid=meta.optString("syncUuid","").toLowerCase(Locale.ROOT);
                long baseRevision=oldRow==null?0L:meta.optLong("revision",-1L);
                if(!validId(uuid)||baseRevision<0L)return PatchPlan.full();
                JSONObject op=new JSONObject();
                op.put("table",table);
                op.put("rowKey",rowKey);
                op.put("syncUuid",uuid);
                op.put("baseRevision",baseRevision);
                if(newRow==null)op.put("action","delete");
                else {
                    op.put("action","upsert");
                    op.put("row",new JSONObject(newRow.toString()));
                }
                operations.put(op);
                if(operations.length()+budgetChanges>500)return PatchPlan.full();
            }
        }
        if(operations.length()==0&&budgetChanges==0)return PatchPlan.none();
        JSONObject payload=new JSONObject();
        payload.put("format","edhome-record-patch");
        payload.put("version",2);
        payload.put("operations",operations);
        if(budgetChanges>0)payload.put("budgetDelta",budgetDelta);
        return new PatchPlan(payload,operations.length()+budgetChanges,false);
    }

    /**
     * Zmiany ustawień budżetu po UUID (3 kolekcje). Null oznacza, że
     * nie da się użyć przyrostowej synchronizacji: przejdź na CAS snapshot.
     */
    private static JSONObject budgetSettingsDelta(JSONObject before,
            JSONObject after) throws Exception {
        if(before==null||after==null)return null;
        final String[] fields={
            "paycheckMonthlyBudget","paycheckRecipients","paycheckBudgetHistory"
        };
        JSONObject oldOther=new JSONObject(before.toString());
        JSONObject newOther=new JSONObject(after.toString());
        for(String field:fields) {
            oldOther.remove(field);
            newOther.remove(field);
        }
        if(!canonical(oldOther).equals(canonical(newOther)))return null;
        JSONObject delta=new JSONObject();
        for(String field:fields) {
            if(!before.has(field)||!after.has(field)
                    ||!(before.opt(field) instanceof String)
                    ||!(after.opt(field) instanceof String))return null;
            Map<String,JSONObject> oldRows=budgetRows(
                new JSONArray(before.getString(field)));
            Map<String,JSONObject> newRows=budgetRows(
                new JSONArray(after.getString(field)));
            if(oldRows==null||newRows==null)return null;
            JSONArray changed=new JSONArray();
            Set<String> keys=new java.util.TreeSet<>();
            keys.addAll(oldRows.keySet());
            keys.addAll(newRows.keySet());
            for(String id:keys) {
                JSONObject previous=oldRows.get(id);
                JSONObject next=newRows.get(id);
                if(previous!=null&&next!=null
                        &&canonical(previous).equals(canonical(next)))continue;
                // Cache historii ma limit 6000; usunięcie starego eventu
                // z cache NIE usuwa go z archiwum ani z drugiego urządzenia.
                if("paycheckBudgetHistory".equals(field)&&next==null)continue;
                JSONObject change=new JSONObject();
                change.put("id",id);
                change.put("before",previous==null
                    ?JSONObject.NULL:previous);
                change.put("after",next==null?JSONObject.NULL:next);
                changed.put(change);
                if(changed.length()>500)return null;
            }
            if(changed.length()>0)delta.put(field,changed);
        }
        return delta;
    }

    private static Map<String,JSONObject> budgetRows(JSONArray rows)
            throws Exception {
        Map<String,JSONObject> result=new LinkedHashMap<>();
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);
            if(row==null)return null;
            String id=row.optString("id","");
            if(!validId(id)||result.put(id,row)!=null)return null;
        }
        return result;
    }

    private static Map<String,JSONObject> metaByRow(JSONObject root) {
        Map<String,JSONObject> out=new LinkedHashMap<>();
        JSONArray array=root.optJSONArray("syncRecords");
        if(array==null)return out;
        for(int i=0;i<array.length();i++) {
            JSONObject meta=array.optJSONObject(i);
            if(meta==null)continue;
            String table=meta.optString("table","");
            String key=meta.optString("rowKey","");
            if(!table.isBlank()&&!key.isBlank())
                out.put(table+"\u0000"+key,meta);
        }
        return out;
    }

    private static Map<String,JSONObject> rowsByKey(String table,JSONArray array) {
        Map<String,JSONObject> out=new LinkedHashMap<>();
        for(int i=0;i<array.length();i++) {
            JSONObject row=array.optJSONObject(i);
            if(row==null)return null;
            String key=rowKey(table,row);
            if(key==null||out.put(key,row)!=null)return null;
        }
        return out;
    }

    private static String rowKey(String table,JSONObject row) {
        try {
            if("task_rotation_members".equals(table))
                return canonicalLong(row.get("task_id"))+":"+canonicalLong(row.get("member_id"));
            if("project_task_dependencies".equals(table))
                return canonicalLong(row.get("task_id"))+":"+canonicalLong(row.get("depends_on_task_id"));
            if("pantry_packages".equals(table))
                return canonicalLong(row.get("pantry_id"));
            return canonicalLong(row.get("id"));
        } catch(Exception error) {
            return null;
        }
    }

    private static String canonicalLong(Object raw) {
        return Long.toString(new BigDecimal(String.valueOf(raw)).longValueExact());
    }

    private static String canonical(Object value) throws Exception {
        if(value==null||value==JSONObject.NULL)return "null";
        if(value instanceof JSONObject) {
            JSONObject object=(JSONObject)value;
            List<String> keys=new ArrayList<>();
            for(Iterator<String> it=object.keys();it.hasNext();)keys.add(it.next());
            Collections.sort(keys);
            StringBuilder out=new StringBuilder("{");
            for(int i=0;i<keys.size();i++) {
                if(i>0)out.append(',');
                String key=keys.get(i);
                out.append(JSONObject.quote(key)).append(':')
                    .append(canonical(object.get(key)));
            }
            return out.append('}').toString();
        }
        if(value instanceof JSONArray) {
            JSONArray array=(JSONArray)value;
            StringBuilder out=new StringBuilder("[");
            for(int i=0;i<array.length();i++) {
                if(i>0)out.append(',');
                out.append(canonical(array.get(i)));
            }
            return out.append(']').toString();
        }
        if(value instanceof Boolean)return value.toString();
        if(value instanceof Number) {
            BigDecimal number=new BigDecimal(String.valueOf(value));
            if(number.compareTo(BigDecimal.ZERO)==0)return "0";
            return number.stripTrailingZeros().toPlainString();
        }
        return JSONObject.quote(String.valueOf(value));
    }

    private static void rememberConflict(Context context,SharedPreferences prefs,
            String summary,String patch) throws Exception {
        if(patch!=null)writeText(conflictFile(context),patch);
        prefs.edit().putString(PREF_CONFLICT,summary)
            .putString(PREF_LAST_STATE,"KONFLIKT • wymaga decyzji").apply();
        DiagnosticLog.event("HUB_CONFLICT","summary="+summary);
    }

    /**
     * Import ZIP zmienia historię rewizji poza protokołem /patch.
     * Stara baseline jest nieważna; wymaga to świadomej decyzji, a nie
     * wygenerowania patcha kasującego różniące się wiersze PC.
     * Wywoływane pod globalną blokadą BackupSyncGate.
     */
    static void invalidateAfterLocalRestore(Context context) {
        reviewedSnapshot=null;
        SharedPreferences prefs=prefs(context);
        File baseline=baselineFile(context);
        if(baseline.isFile()&&!baseline.delete())
            throw new IllegalStateException(
                "Nie usunięto starej bazy porównawczej synchronizacji.");
        File patch=conflictFile(context);
        if(patch.isFile()&&!patch.delete())
            throw new IllegalStateException(
                "Nie usunięto nieaktualnego konfliktu po przywróceniu ZIP.");
        SharedPreferences.Editor editor=prefs.edit()
            .remove(PREF_BASE_SHA)
            .remove(PREF_LAST_SYNC)
            .putString(PREF_LAST_STATE,
                "WSTRZYMANO • dane przywrócone z ZIP, wymagane uzgodnienie z PC");
        if(paired(context))
            editor.putString(PREF_CONFLICT,
                "Po przywróceniu ZIP Telefon i Desktop mogą zawierać "
                +"inne rekordy. Automatyczna synchronizacja jest wstrzymana. "
                +"Zachowaj obie kopie przed wyborem wersji Telefon lub Desktop.");
        else editor.remove(PREF_CONFLICT);
        if(!editor.commit())
            throw new IllegalStateException(
                "Nie utrwalono blokady i stanu synchronizacji po imporcie.");
        DiagnosticLog.event("HUB_BASELINE_INVALIDATED_AFTER_RESTORE");
    }

    private static void clearConflict(Context context,SharedPreferences prefs) {
        // Zwolnij blokadę dopiero po zapisaniu i odebraniu wynikowej migawki.
        BackupSyncGate.allowAfterReview(context);
        reviewedSnapshot=null;
        conflictFile(context).delete();
        prefs.edit().remove(PREF_CONFLICT).apply();
    }

    private static String conflictText(String body) {
        try {
            JSONObject json=new JSONObject(body);
            String table=json.optString("table","");
            String key=json.optString("rowKey","");
            return "Konflikt: "+table+(key.isBlank()?"":" #"+key)
                +". Wybierz wersję Telefon albo Desktop.";
        } catch(Exception ignored) {
            return "Konflikt tego samego rekordu. Wybierz wersję Telefon albo Desktop.";
        }
    }

    private static String deviceId(SharedPreferences prefs) {
        String id=prefs.getString(PREF_DEVICE,"");
        if(validId(id))return id;
        id=UUID.randomUUID().toString();
        prefs.edit().putString(PREF_DEVICE,id).apply();
        return id;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
    }

    private static File baselineFile(Context context) {
        return new File(context.getFilesDir(),BASELINE_FILE);
    }

    private static File conflictFile(Context context) {
        return new File(context.getFilesDir(),CONFLICT_FILE);
    }

    private static String readText(File file) throws Exception {
        if(file==null||!file.isFile())return "";
        try(FileInputStream in=new FileInputStream(file)) {
            return readBounded(in,DataBackup.MAX_BYTES);
        }
    }

    private static void writeText(File file,String text) throws Exception {
        try(FileOutputStream out=new FileOutputStream(file,false)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static String readBounded(InputStream input,int max) throws Exception {
        try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[8192];
            int total=0;
            for(int n;(n=in.read(buffer))!=-1;) {
                total+=n;
                if(total>max)throw new IllegalArgumentException("Odpowiedź przekracza limit.");
                out.write(buffer,0,n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String sha256(String text) throws Exception {
        byte[] digest=MessageDigest.getInstance("SHA-256")
            .digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder out=new StringBuilder(64);
        for(byte b:digest)out.append(String.format(Locale.ROOT,"%02x",b&0xff));
        return out.toString();
    }

    private static boolean validId(String value) {
        return value!=null&&value.matches("[0-9a-fA-F-]{36}");
    }

    private static boolean validToken(String value) {
        return value!=null&&value.matches("[A-Za-z0-9_-]{20,128}");
    }

    private static boolean isPrivateLanIpv4(String host) {
        if(host==null||!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return false;
        try {
            InetAddress address=InetAddress.getByName(host);
            return address instanceof java.net.Inet4Address
                &&address.isSiteLocalAddress()&&!address.isLoopbackAddress();
        } catch(Exception ignored) {
            return false;
        }
    }

    private static final class HubReplyException extends java.io.IOException {
        HubReplyException(String message,Throwable cause) { super(message,cause); }
    }

    private static String shortMessage(Throwable error) {
        if(error instanceof HubReplyException)return error.getMessage();
        Throwable current=error;
        while(current.getCause()!=null)current=current.getCause();
        String message=current.getMessage();
        if(message==null||message.isBlank())message=current.getClass().getSimpleName();
        return message.length()>120?message.substring(0,120):message;
    }

    private static final class HubState {
        final boolean initialized;
        final String snapshotSha256;
        final long revision;
        final String version;
        HubState(boolean initialized,String snapshotSha256,long revision,String version) {
            this.initialized=initialized;
            this.snapshotSha256=snapshotSha256==null?"":snapshotSha256;
            this.revision=revision;
            this.version=version==null?"":version;
        }
    }

    private static final class HttpResult {
        final int code;
        final String body;
        final String sha256;
        HttpResult(int code,String body,String sha256) {
            this.code=code;
            this.body=body==null?"":body;
            this.sha256=sha256==null?"":sha256;
        }
    }

    private static final class PatchPlan {
        final JSONObject payload;
        final int operations;
        final boolean fullSnapshot;
        PatchPlan(JSONObject payload,int operations,boolean fullSnapshot) {
            this.payload=payload;
            this.operations=operations;
            this.fullSnapshot=fullSnapshot;
        }
        static PatchPlan full(){return new PatchPlan(new JSONObject(),0,true);}
        static PatchPlan none(){return new PatchPlan(new JSONObject(),0,false);}
    }
}
