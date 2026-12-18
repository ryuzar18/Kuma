package com.ishar.kuma;

/** Request codes distinguish replaced searches without changing the companion intent contract. */
public final class LibrarySubtitlePolicy {
    static final int FIRST=6000,LAST=16000;
    private LibrarySubtitlePolicy(){}
    public static boolean isRequestCode(int request){return request>=FIRST&&request<=LAST;}
    public static int nextRequestCode(int previous){return !isRequestCode(previous)||previous==LAST?FIRST:previous+1;}
}
