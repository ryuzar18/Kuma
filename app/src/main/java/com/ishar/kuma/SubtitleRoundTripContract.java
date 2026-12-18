package com.ishar.kuma;

import android.content.Intent;
import android.net.Uri;

/** Explicit optional-app contract. Text decisions are testable without Android runtime stubs. */
public final class SubtitleRoundTripContract {
    public static final String PACKAGE="com.subtitlehunter.android";
    public static final String ACTIVITY=PACKAGE+".MainActivity";
    public static final String ACTION_SEARCH=PACKAGE+".action.SEARCH_SUBTITLE";
    public static final String EXTRA_QUERY=PACKAGE+".extra.QUERY";
    public static final String EXTRA_SUBTITLE_URI=PACKAGE+".extra.SUBTITLE_URI";
    public static final String EXTRA_SUBTITLE_NAME=PACKAGE+".extra.SUBTITLE_NAME";
    public static final int MAX_COPY_BYTES=SubtitleRules.MAX_BYTES;
    private SubtitleRoundTripContract(){}
    public static Intent searchIntent(String title){return new Intent(ACTION_SEARCH).setClassName(PACKAGE,ACTIVITY).putExtra(EXTRA_QUERY,title==null?"":title);}
    /** Data takes precedence; ClipData carries permission, not a separate result choice. */
    public static Uri resultUri(Intent result){
        if(result==null)return null;
        Uri direct=result.getData();if(direct!=null)return direct;
        Object value=result.getExtras()==null?null:result.getExtras().get(EXTRA_SUBTITLE_URI);
        if(value instanceof Uri)return (Uri)value;
        if(value instanceof String)return Uri.parse((String)value);
        return null;
    }
    public static String resultName(Intent result){String name=result==null?null:result.getStringExtra(EXTRA_SUBTITLE_NAME);return name==null?null:name.trim();}
    public static boolean isValidResultUri(Uri uri){return uri!=null&&validContentUriText(uri.toString());}
    public static boolean validContentUriText(String text){
        if(text==null)return false;
        try{java.net.URI uri=new java.net.URI(text);return "content".equalsIgnoreCase(uri.getScheme())&&uri.getRawAuthority()!=null&&!uri.getRawAuthority().isEmpty();}
        catch(java.net.URISyntaxException e){return false;}
    }
    public static boolean sameVideo(String origin,String current){return origin!=null&&origin.equals(current);}
    public static boolean isSupportedName(String name){
        if(name==null||name.trim().isEmpty())return false;
        try{SubtitleRules.mime(name);return true;}catch(IllegalArgumentException e){return false;}
    }
}
