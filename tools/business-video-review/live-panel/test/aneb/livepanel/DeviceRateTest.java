package aneb.livepanel;

public final class DeviceRateTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void na(DeviceRate.Result r,DeviceRate.State why) {
        check(r.state==why && r.rxMbps==null && r.txMbps==null);
        System.out.println(why+" => NA");
    }
    public static void main(String[] args) {
        DeviceRate r=new DeviceRate();
        na(r.add("wifi",10,100,100),DeviceRate.State.FIRST_POINT);
        DeviceRate.Result one=r.add("wifi",1010,125100,100);
        check(one.rxMbps==1.0 && one.txMbps==0.0);
        System.out.println("1 s: +125000 RX bytes, +0 TX bytes => "+one.rxMbps+" / "+one.txMbps+" Mbps");
        na(r.add("cell",2010,130000,100),DeviceRate.State.NETWORK_CHANGED);
        na(r.add(null,3010,140000,103),DeviceRate.State.NO_NETWORK);
        na(r.add("cell",4010,-1,0),DeviceRate.State.UNSUPPORTED);
        na(r.add("cell",5010,500,500),DeviceRate.State.FIRST_POINT);
        na(r.add("cell",6010,501,400),DeviceRate.State.COUNTER_RESET);
        na(r.add("cell",6010,501,400),DeviceRate.State.NO_INTERVAL);
        na(r.add("cell",7010,0,0),DeviceRate.State.FIRST_POINT);
        na(r.add("cell",10010,500,250),DeviceRate.State.GAP);
        DeviceRate.Result still=r.add("cell",11010,500,250);
        check(still.rxMbps==0.0 && still.txMbps==0.0);
        r.reset(); na(r.add("cell",12010,600,550),DeviceRate.State.FIRST_POINT);
        na(r.unavailable(DeviceRate.State.ACCESS_DENIED),DeviceRate.State.ACCESS_DENIED);
        na(r.unavailable(DeviceRate.State.INACTIVE),DeviceRate.State.INACTIVE);
    }
}
