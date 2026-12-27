package org.offlineconnect;

/** Immutable per-call media gate. Hold is independent at each peer. */
final class CallMediaState {
    final boolean muted, localHold, remoteHold;
    CallMediaState(boolean muted,boolean localHold,boolean remoteHold){
        this.muted=muted;this.localHold=localHold;this.remoteHold=remoteHold;
    }
    boolean canSend(){return !muted&&canPlay();}
    boolean canPlay(){return !localHold&&!remoteHold;}
}
