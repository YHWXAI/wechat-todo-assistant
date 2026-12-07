package com.wechattodo.assistant;

import android.app.Activity;
import android.os.Bundle;

// Previously posted reminder notifications may still target this component.
public final class UtilitiesActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(MainActivity.reminderIntent(this));
        finish();
    }
}
