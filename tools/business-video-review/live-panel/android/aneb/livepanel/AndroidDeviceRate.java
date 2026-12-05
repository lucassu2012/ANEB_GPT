package aneb.livepanel;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.os.Build;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.Objects;

/** API 29+ experimental adapter. No sockets, storage, thread or background service. */
public final class AndroidDeviceRate {
    private static final class Link {
        final Network network;
        final int[] transports;
        Link(Network network,int[] transports) { this.network=network; this.transports=transports; }
        public boolean equals(Object obj) {
            if (!(obj instanceof Link)) return false;
            Link other=(Link)obj;
            return network.equals(other.network) && Arrays.equals(transports,other.transports);
        }
        public int hashCode() { return 31*network.hashCode()+Arrays.hashCode(transports); }
    }
    private final ConnectivityManager cm;
    private final DeviceRate rate=new DeviceRate();
    private boolean active;
    public AndroidDeviceRate(ConnectivityManager cm) { this.cm=Objects.requireNonNull(cm); }
    private Link current() {
        Network n=cm.getActiveNetwork();
        NetworkCapabilities caps=n==null ? null : cm.getNetworkCapabilities(n);
        if (caps==null) return null;
        int[] known=new int[10];
        int count=0;
        for (int k=NetworkCapabilities.TRANSPORT_CELLULAR; k<=NetworkCapabilities.TRANSPORT_LOWPAN;k++)
            if (caps.hasTransport(k)) known[count++]=k;
        if (Build.VERSION.SDK_INT>=31 && caps.hasTransport(NetworkCapabilities.TRANSPORT_USB))
            known[count++]=NetworkCapabilities.TRANSPORT_USB;
        if (Build.VERSION.SDK_INT>=35 && caps.hasTransport(NetworkCapabilities.TRANSPORT_THREAD))
            known[count++]=NetworkCapabilities.TRANSPORT_THREAD;
        if (Build.VERSION.SDK_INT>=35 && caps.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE))
            known[count++]=NetworkCapabilities.TRANSPORT_SATELLITE;
        int[] types=Arrays.copyOf(known,count);
        return new Link(n,types);
    }
    public synchronized DeviceRate.Result sample() {
        if (!active) return rate.unavailable(DeviceRate.State.INACTIVE);
        try { return read(); }
        catch (SecurityException denied) { return rate.unavailable(DeviceRate.State.ACCESS_DENIED); }
    }
    private DeviceRate.Result read() {
        Link before=current();
        if (before==null) return rate.unavailable(DeviceRate.State.NO_NETWORK);
        long rx=TrafficStats.getTotalRxBytes(), tx=TrafficStats.getTotalTxBytes();
        long time=SystemClock.elapsedRealtime();
        Link after=current();
        if (after==null) return rate.unavailable(DeviceRate.State.NO_NETWORK);
        if (!before.equals(after)) return rate.unavailable(DeviceRate.State.NETWORK_CHANGED);
        return rate.add(after,time,rx,tx);
    }
    /** Owner stops its sampling callback before invoking this on background/stop/close. */
    public synchronized void start() { rate.reset(); active=true; }
    public synchronized void reset() { active=false; rate.reset(); }
}
