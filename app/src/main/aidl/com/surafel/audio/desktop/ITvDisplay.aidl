package com.surafel.audio.desktop;
import android.os.IBinder;

interface ITvDisplay {
    String readSizes() = 1;
    boolean applyProfile(String expected, IBinder owner) = 2;
    boolean restoreProfile(String expected, String previous) = 3;
    void destroy() = 16777114;
}
