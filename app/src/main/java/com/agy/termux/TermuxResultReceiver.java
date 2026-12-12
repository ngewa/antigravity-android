package com.agy.termux;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Receives the PendingIntent result Termux sends after a RUN_COMMAND finishes. */
public final class TermuxResultReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        TermuxBridge.deliver(intent);
    }
}
