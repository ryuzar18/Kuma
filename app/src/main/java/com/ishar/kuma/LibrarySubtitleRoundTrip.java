package com.ishar.kuma;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional companion search from a library row. Never creates, launches or resumes a player. */
public final class LibrarySubtitleRoundTrip {
    private static final Object STATE_LOCK=new Object();
    private final Activity activity;
    private final ExecutorService executor;
    private final SharedPreferences prefs;
    private final AtomicBoolean importing=new AtomicBoolean();
    private volatile boolean closed;

    public LibrarySubtitleRoundTrip(Activity activity,ExecutorService fileExecutor){
        this.activity=activity;executor=fileExecutor;
        prefs=activity.getSharedPreferences("library_subtitle_handoff_v1",Activity.MODE_PRIVATE);
    }
    public void launch(LibraryRules.VideoEntry video){
        if(closed||video==null)return;
        if(importing.get()){message("Finishing the previous subtitle import. Please try again in a moment.");return;}
        if(!SubtitleRoundTripContract.validContentUriText(video.uri)){message("Choose a video in a selected library folder.");return;}
        if(prefs.contains("request")){
            new AlertDialog.Builder(activity).setTitle("Replace pending subtitle search?")
                .setMessage("A previous search is still pending. Its later result will be ignored if you search for this file instead.")
                .setNegativeButton("Cancel",null).setPositiveButton("Search this file",(d,w)->begin(video)).show();
        }else begin(video);
    }
    private void begin(LibraryRules.VideoEntry video){
        if(closed||importing.get())return;
        int request;
        synchronized(STATE_LOCK){
            request=LibrarySubtitlePolicy.nextRequestCode(prefs.getInt("counter",0));
            boolean stored=prefs.edit().putInt("counter",request).putInt("request",request)
                .putString("video",video.uri).putString("title",video.name)
                .remove("source").remove("name").commit();
            if(!stored){message("Could not save the subtitle request. Nothing was changed.");return;}
        }
        try{activity.startActivityForResult(SubtitleRoundTripContract.searchIntent(video.name),request);}
        catch(Exception e){clear(request);message("Subtitle app is unavailable. Install or enable the companion Subtitle app.");}
    }
    public boolean handleActivityResult(int request,int result,Intent data){
        if(!LibrarySubtitlePolicy.isRequestCode(request))return false;
        if(closed||prefs.getInt("request",-1)!=request)return true;
        if(result!=Activity.RESULT_OK){clear(request);message("Subtitle search canceled. The existing subtitle was kept.");return true;}
        Uri source;String name;
        try{source=SubtitleRoundTripContract.resultUri(data);name=SubtitleRoundTripContract.resultName(data);}
        catch(RuntimeException e){clear(request);message("Subtitle app returned an unreadable result. The existing subtitle was kept.");return true;}
        if(!SubtitleRoundTripContract.isValidResultUri(source)||!SubtitleRoundTripContract.isSupportedName(name)){
            clear(request);message("No supported local subtitle was returned. The existing subtitle was kept.");return true;
        }
        synchronized(STATE_LOCK){
            if(prefs.getInt("request",-1)!=request)return true;
            if(!prefs.edit().putString("source",source.toString()).putString("name",name).commit()){
                clear(request);message("Could not retain the subtitle result. The existing subtitle was kept.");return true;
            }
        }
        resumeImport(request);return true;
    }
    private void resumeImport(int request){
        if(closed||!importing.compareAndSet(false,true))return;
        try{executor.execute(()->copyResult(request));}
        catch(RejectedExecutionException e){importing.set(false);}
    }
    private void copyResult(int request){
        File temporary=null,target=null;boolean remembered=false;
        try{
            String source,name;
            synchronized(STATE_LOCK){
                if(closed||prefs.getInt("request",-1)!=request)return;
                source=prefs.getString("source",null);name=prefs.getString("name",null);
            }
            if(!SubtitleRoundTripContract.validContentUriText(source)||!SubtitleRoundTripContract.isSupportedName(name))throw new IllegalArgumentException("Unsupported local subtitle result.");
            ByteArrayOutputStream copied=new ByteArrayOutputStream();
            // Open/read on the worker immediately: result URI access is temporary, not a saved grant.
            try(InputStream in=activity.getApplicationContext().getContentResolver().openInputStream(Uri.parse(source))){
                if(in==null)throw new IllegalArgumentException("Subtitle cannot be read.");
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1){
                    if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Subtitle copy canceled.");
                    if(copied.size()+count>SubtitleRoundTripContract.MAX_COPY_BYTES)throw new IllegalArgumentException("Subtitle exceeds 8 MiB.");
                    copied.write(buffer,0,count);
                }
            }
            String text=SubtitleRules.validateAndDecode(name,copied.toByteArray());
            File directory=new File(activity.getApplicationContext().getFilesDir(),"subtitles");
            if(!directory.isDirectory()&&!directory.mkdirs())throw new IllegalArgumentException("Cannot create private subtitle storage.");
            temporary=File.createTempFile("kuma-library-sub-",".tmp",directory);
            try(FileOutputStream out=new FileOutputStream(temporary)){out.write(text.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            synchronized(STATE_LOCK){
                if(closed||Thread.currentThread().isInterrupted()||prefs.getInt("request",-1)!=request)return;
                String origin=prefs.getString("video",null);
                if(!SubtitleRoundTripContract.validContentUriText(origin))throw new IllegalArgumentException("The original video is no longer available.");
                target=new File(directory,"kuma-library-sub-"+UUID.randomUUID()+"."+SubtitleRules.extension(name));
                Files.move(temporary.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);temporary=null;
                new SubtitleMemory(activity.getApplicationContext()).remember(origin,target,name);remembered=true;clear(request);
            }
            message("Subtitle saved for this video. It will load next time you open the video.");
        }catch(Exception e){
            if(!closed){clear(request);message("Subtitle not imported: "+(e.getMessage()==null?"Cannot read the returned file.":e.getMessage())+" The existing subtitle was kept.");}
        }finally{
            if(temporary!=null)temporary.delete();if(target!=null&&!remembered)target.delete();importing.set(false);
        }
    }
    /** Called by the same serial file executor as imports, after a confirmed mutation. */
    public void onVideoChanged(String before,String after){
        if(before==null)return;
        synchronized(STATE_LOCK){
            if(!before.equals(prefs.getString("video",null)))return;
            int request=prefs.getInt("request",-1);
            if(after==null)clear(request);else prefs.edit().putString("video",after).apply();
        }
    }
    private void clear(int request){
        synchronized(STATE_LOCK){if(prefs.getInt("request",-1)==request)prefs.edit().remove("request").remove("video").remove("title").remove("source").remove("name").apply();}
    }
    public void saveInstanceState(Bundle out){out.putInt("library_subtitle_request",prefs.getInt("request",-1));}
    public void restoreInstanceState(Bundle state){
        int request=prefs.getInt("request",-1);
        if(LibrarySubtitlePolicy.isRequestCode(request)&&prefs.contains("source"))resumeImport(request);
    }
    public void close(){closed=true;}
    private void message(String text){activity.runOnUiThread(()->{if(!closed&&!activity.isFinishing()&&!activity.isDestroyed())Toast.makeText(activity,text,Toast.LENGTH_LONG).show();});}
}
