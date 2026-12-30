package org.telegram.messenger;

/** SMS Retriever is not bundled or registered in this build. Never classify manually entered codes as automatic. */
public final class SmsReceiver {
    private SmsReceiver() {}
    public static volatile int lastSubscriptionId = -1;
    public static volatile boolean retrieverStarted;
    public static final String lastRetrievedCode = null;
    public static final String retrieverResult = null;
    public static final String retrieverError = null;
}
