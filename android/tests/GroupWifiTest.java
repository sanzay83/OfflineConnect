package org.offlineconnect;
import java.net.*;
import java.util.*;
public final class GroupWifiTest {
    public static void main(String[] args)throws Exception{
        if(GroupWifiAddress.localAddress(null)!=null||GroupWifiAddress.localAddress("")!=null||GroupWifiAddress.localAddress("oc_missing_iface")!=null)throw new AssertionError("Missing interface");
        InetAddress localhost=InetAddress.getByName("127.0.0.1");
        if(GroupWifiAddress.sameInterface(localhost,"lo")||GroupWifiAddress.localAddress("lo")!=null)throw new AssertionError("Loopback must not become P2P transport");
        if(GroupWifiAddress.sameInterface(InetAddress.getByName("169.254.9.9"),"oc_missing_iface"))throw new AssertionError("Link local accepted");
        for(Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();interfaces.hasMoreElements();){
            NetworkInterface nic=interfaces.nextElement();Inet4Address a=GroupWifiAddress.localAddress(nic.getName());
            if(a!=null&&(!GroupWifiAddress.sameInterface(a,nic.getName())||GroupWifiAddress.sameInterface(a,"oc_missing_iface")))throw new AssertionError("Address binding mismatch");
        }
        System.out.println("PASS group IPv4 interface selection rejects unknown, loopback and wrong interfaces");
    }
}
