package ru.maxold.app;

import android.content.*;

public final class DeclineCall extends BroadcastReceiver {
    public void onReceive(Context context,Intent intent){
        Incoming call=Incoming.pending;
        if(call!=null && call.key.equals(intent.getStringExtra("declineCall")))call.decide(false);
    }
}
