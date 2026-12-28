package org.offlineconnect;
import java.net.*;
import java.util.Enumeration;
/** Interface-local IPv4 checks shared by group host and client. */
final class GroupWifiAddress {
    static Inet4Address localAddress(String iface)throws SocketException{
        if(iface==null||iface.isEmpty())return null;
        NetworkInterface nic=NetworkInterface.getByName(iface);
        if(nic==null||!nic.isUp()||nic.isLoopback())return null;
        for(Enumeration<InetAddress> e=nic.getInetAddresses();e.hasMoreElements();){
            InetAddress a=e.nextElement();if(a instanceof Inet4Address&&!a.isLoopbackAddress()&&!a.isLinkLocalAddress())return (Inet4Address)a;
        }return null;
    }
    static boolean sameInterface(InetAddress address,String iface)throws SocketException{
        if(address==null||iface==null||!(address instanceof Inet4Address)||address.isLoopbackAddress()||address.isLinkLocalAddress())return false;
        NetworkInterface nic=NetworkInterface.getByInetAddress(address);return nic!=null&&nic.isUp()&&iface.equals(nic.getName());
    }
}
