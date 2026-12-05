package aneb.livepanel;

/** Passive whole-device counters; identity is opaque, in memory only, never part of a result. */
public final class DeviceRate {
    public static final long POLL_MS = 1000, MAX_GAP_MS = 2500;
    public enum State { READY, INACTIVE, ACCESS_DENIED, NO_NETWORK, UNSUPPORTED, FIRST_POINT, NETWORK_CHANGED,
                        NO_INTERVAL, GAP, COUNTER_RESET }
    public static final class Result {
        public final State state;
        public final Double rxMbps, txMbps;
        private Result(State s, Double rx, Double tx) { state=s; rxMbps=rx; txMbps=tx; }
    }
    private Object network;
    private long t, rx, tx;

    public synchronized void reset() { network=null; t=rx=tx=0; }
    public synchronized Result unavailable(State reason) {
        if (reason != State.INACTIVE && reason != State.ACCESS_DENIED && reason != State.NO_NETWORK && reason != State.NETWORK_CHANGED && reason != State.UNSUPPORTED)
            throw new IllegalArgumentException("not an unavailable source");
        reset(); return new Result(reason,null,null);
    }
    public synchronized Result add(Object key,long now,long readRx,long readTx) {
        if (key==null) return unavailable(State.NO_NETWORK);
        if (readRx<0 || readTx<0) return unavailable(State.UNSUPPORTED);
        State state;
        long dt=now-t;
        if (network==null) state=State.FIRST_POINT;
        else if (!network.equals(key)) state=State.NETWORK_CHANGED;
        else if (now<=t) {
            reset(); return new Result(State.NO_INTERVAL,null,null);
        } else if (dt>MAX_GAP_MS) state=State.GAP;
        else if (readRx<rx || readTx<tx) state=State.COUNTER_RESET;
        else state=State.READY;
        Result result=state==State.READY
            ? new Result(state,(readRx-rx)*0.008/dt,(readTx-tx)*0.008/dt)
            : new Result(state,null,null);
        network=key; t=now; rx=readRx; tx=readTx;
        return result;
    }
}
