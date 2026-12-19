package com.m8ax.cifras;
public class Native {
    static { System.loadLibrary("m8axcifras"); }
    public static native void startAuto();
    public static native void solveManual(long[] nums, long target);
    public static native void pause(boolean p);
    public static native void setThreads(int n);
    public static native void setDigits(int n);
    public static native void stop();
    public static native String state();
}
