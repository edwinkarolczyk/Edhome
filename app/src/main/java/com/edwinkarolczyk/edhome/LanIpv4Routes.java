package com.edwinkarolczyk.edhome;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** Address arithmetic for one IPv4 interface. No DNS, probing or database writes. */
final class LanIpv4Routes {
    private LanIpv4Routes() {}

    static boolean sameSubnet(InetAddress local,int prefix,InetAddress remote) {
        if(!(local instanceof Inet4Address)||!(remote instanceof Inet4Address)
                ||prefix<1||prefix>32)return false;
        int mask=-1<<(32-prefix);
        return (bits(local)&mask)==(bits(remote)&mask);
    }

    static InetAddress broadcast(InetAddress local,int prefix) {
        if(!(local instanceof Inet4Address)||prefix<1||prefix>=31)return null;
        int result=bits(local)|(-1>>>prefix);
        try {
            return InetAddress.getByAddress(new byte[]{
                (byte)(result>>>24),(byte)(result>>>16),(byte)(result>>>8),(byte)result});
        } catch(UnknownHostException impossible) { throw new AssertionError(impossible); }
    }

    private static int bits(InetAddress address) {
        byte[] v=address.getAddress();
        return ((v[0]&255)<<24)|((v[1]&255)<<16)|((v[2]&255)<<8)|(v[3]&255);
    }
}
