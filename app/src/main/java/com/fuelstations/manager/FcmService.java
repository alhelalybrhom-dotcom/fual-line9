package com.fuelstations.manager;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

public class FcmService extends FirebaseMessagingService {
    @Override
    public void onMessageReceived(RemoteMessage m) {
        String title = "فولت لاين";
        String body = "";
        if (m.getNotification() != null) {
            if (m.getNotification().getTitle() != null) title = m.getNotification().getTitle();
            if (m.getNotification().getBody() != null) body = m.getNotification().getBody();
        } else if (m.getData() != null) {
            if (m.getData().get("title") != null) title = m.getData().get("title");
            if (m.getData().get("body") != null) body = m.getData().get("body");
        }
        MainActivity.showAlert(this, title, body, (int) (System.currentTimeMillis() & 0x7fffffff));
    }

    @Override
    public void onNewToken(String token) {
        getSharedPreferences("srv", MODE_PRIVATE).edit().putString("fcm", token).apply();
    }
}
