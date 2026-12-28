package org.offlineconnect;
import android.bluetooth.BluetoothSocket;
import java.io.*;
import java.net.*;

/** Owns a single connected or pending group socket, on either transport. */
final class GroupWifiLink implements Closeable {
    private final BluetoothSocket bt;
    private final Socket tcp;
    GroupWifiLink(BluetoothSocket bt){this.bt=bt;tcp=null;}
    GroupWifiLink(Socket tcp){this.tcp=tcp;bt=null;}
    InputStream getInputStream()throws IOException{return bt!=null?bt.getInputStream():tcp.getInputStream();}
    OutputStream getOutputStream()throws IOException{return bt!=null?bt.getOutputStream():tcp.getOutputStream();}
    void connect()throws IOException{if(bt==null)throw new IOException("Wrong transport");bt.connect();}
    @Override public void close()throws IOException{if(bt!=null)bt.close();else tcp.close();}
}
