"""Verify actual IPv4 arithmetic and the Android route/identity/backup boundaries."""
from pathlib import Path
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
src=root/"app/src/main/java/com/edwinkarolczyk/edhome"
sync=(src/"DesktopHubSync.java").read_text()
ui=(src/"MainActivity.java").read_text()
java="""package com.edwinkarolczyk.edhome;
import java.net.*;
public final class LanRouteSmoke {
    static InetAddress ip(String host) throws Exception {return InetAddress.getByName(host);}
    static void same(String local,int prefix,String target,boolean expected) throws Exception {
        if(LanIpv4Routes.sameSubnet(ip(local),prefix,ip(target))!=expected)
            throw new AssertionError(local+"/"+prefix+" "+target);
    }
    static void broadcast(String local,int prefix,String expected) throws Exception {
        InetAddress got=LanIpv4Routes.broadcast(ip(local),prefix);
        if(expected==null?got!=null:!ip(expected).equals(got))
            throw new AssertionError(local+"/"+prefix+" got "+got);
    }
    public static void main(String[] args) throws Exception {
        same("192.168.100.27",24,"192.168.100.23",true);
        same("192.168.100.27",24,"192.168.1.23",false);
        same("192.168.100.27",23,"192.168.101.2",true);
        same("10.2.3.4",16,"10.2.255.42",true);
        same("10.2.3.4",16,"10.3.0.0",false);
        same("10.2.3.4",32,"10.2.3.5",false);
        same("192.168.100.27",24,"::1",false);
        broadcast("192.168.100.27",24,"192.168.100.255");
        broadcast("192.168.100.27",23,"192.168.101.255");
        broadcast("172.16.0.4",16,"172.16.255.255");
        broadcast("10.0.0.5",30,"10.0.0.7");
        broadcast("10.0.0.5",31,null);
        broadcast("10.0.0.5",32,null);
        broadcast("::1",64,null);
    }
}"""
with tempfile.TemporaryDirectory() as tmp:
    smoke=Path(tmp)/"LanRouteSmoke.java"
    smoke.write_text(java)
    subprocess.run(["javac","-d",tmp,str(src/"LanIpv4Routes.java"),str(smoke)],check=True)
    subprocess.run(["java","-cp",tmp,"com.edwinkarolczyk.edhome.LanRouteSmoke"],check=True)

resolve=sync.split("private static LanHost resolveHost",1)[1].split("private static LanHost probeSaved",1)[0]
assert resolve.index("probeSaved(context,prefs,routes,last,true)") < resolve.index("discover(route,")
assert resolve.index("verifiedHost(context,prefs,found)") < resolve.index("putString(PREF_HOST,address)")
assert "HUB_DISCOVERED_HTTP_FAILED" in resolve and "routes.isEmpty()" in resolve
probe=sync.split("private static boolean verifiedHost",1)[1].split("private static LanHost resolveHost",1)[0]
assert '"/status"' in probe and 'json.optString("desktopId","")' in probe and "status.code!=200" in probe
routes=sync.split("private static List<LanRoute> lanRoutes",1)[1].split("private static LinkedHashSet",1)[0]
assert all(x in routes for x in ("TRANSPORT_WIFI","TRANSPORT_ETHERNET","TRANSPORT_VPN"))
discover=sync.split("private static String discover(",1)[1].split("static void updateHostAddress",1)[0]
assert "route.network.bindSocket(socket);" in discover
assert "LanIpv4Routes.broadcast" in discover
assert 'InetAddress.getByName("255.255.255.255")' in discover
assert "reply.getPort()!=DISCOVERY_PORT" in discover
assert "desktopId.equalsIgnoreCase(parts[1])" in discover
assert "SystemClock.elapsedRealtime()" in discover
request=sync.split("private static HttpResult request(",1)[1].split("private static void applyServerSnapshot",1)[0]
assert "host.route.network.openConnection(url" in request and "setInstanceFollowRedirects(false)" in request
assert "PROBE_TIMEOUT_MS" in request and "finally" in request
manual=sync.split("static void updateHostAddress(",1)[1].split("static String diagnostics(",1)[0]
assert manual.index("verifiedHost(") < manual.index(".putString(PREF_HOST,address)")
assert '"/patch"' not in manual and '"/snapshot"' not in manual and "PREF_CONFLICT" not in manual
assert "onLinkPropertiesChanged" in sync and "RETRY_SECONDS={3L,10L,25L}" in sync
assert "Wpisz adres IP komputera" in ui and "Kopiuj test połączenia" in ui
print("Paired LAN IPv4 broadcast, Wi-Fi route, ID verification, reconnect and fallback: PASS")
