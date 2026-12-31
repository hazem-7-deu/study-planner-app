package com.hazem7deu.studyplanner;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires at the chosen morning time, posts the day's plan and arms tomorrow's alarm. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Notify.enabled(context)) return;
        try {
            Notify.show(context);
        } catch (Exception ignored) {
        }
        Notify.schedule(context);
    }
}
