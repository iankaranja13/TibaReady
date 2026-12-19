package com.tibaready.app;

import android.app.Application;

import com.tibaready.app.di.ServiceLocator;
import com.tibaready.app.notify.ReferralAlerts;

public class TibaReadyApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        ReferralAlerts.createChannel(this);
        ServiceLocator.init(this);
    }
}
