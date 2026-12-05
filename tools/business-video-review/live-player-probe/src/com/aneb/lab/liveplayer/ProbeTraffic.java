package com.aneb.lab.liveplayer;

import android.content.Context;
import android.net.ConnectivityManager;
import aneb.livepanel.AndroidDeviceRate;
import aneb.livepanel.DeviceRate;
import java.util.Locale;

/** Lab display only: device totals, not the player, Douyin, or the default link's own bytes. */
public final class ProbeTraffic {
    private final AndroidDeviceRate source;
    public ProbeTraffic(Context context) {
        source=new AndroidDeviceRate((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
    }
    public void start() { source.start(); }
    public void reset() { source.reset(); }
    public String sample() {
        DeviceRate.Result r=source.sample();
        if (r.state!=DeviceRate.State.READY) return "设备总流量 · 下行 NA · 上行 NA";
        return String.format(Locale.ROOT,"设备总流量 · 下行 %.2f Mbps · 上行 %.2f Mbps",r.rxMbps,r.txMbps);
    }
}
