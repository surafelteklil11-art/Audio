package com.surafel.audio.desktop.fixture;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

/** Lives in the separately installed test package and reports its own laid-out content. */
public class OrientationClient extends Activity {
    public static class Portrait extends OrientationClient {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView client = new TextView(this);
        client.setGravity(Gravity.CENTER);
        client.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            String geometry = "DeskProbe " + getClass().getSimpleName() + " " + (r-l) + "x" + (b-t);
            if (!geometry.contentEquals(client.getText())) client.setText(geometry);
        });
        setContentView(client);
    }
}
