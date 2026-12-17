package dev.twinly.session;

/** Implemented by each integrated server. No session or world references cross threads. */
public interface ParkedWorld {
	void twinly$setOwnerParked(boolean parked);
	boolean twinly$pauseOwner();
}
