package com.ishar.kuma;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;

/** Persistent SAF index. Membership is root-scoped; rows are removed only on a complete listing. */
final class LibraryIndex extends SQLiteOpenHelper {
    static final int VERSION=4;
    static final class Directory { final String uri,name,parent,root; final long attempted,checked; final boolean complete;
        Directory(String u,String n,String p,String r,long a,long c,boolean done){uri=u;name=n;parent=p;root=r;attempted=a;checked=c;complete=done;}}
    static final class Media { final String uri,name,parent,parentName; final long size,modified,duration;
        Media(String u,String n,String p,String pn,long s,long m){this(u,n,p,pn,s,m,0);}
        Media(String u,String n,String p,String pn,long s,long m,long dur){uri=u;name=n;parent=p;parentName=pn;size=s;modified=m;duration=dur;}}
    LibraryIndex(Context c){this(c,"library-index.db");}
    LibraryIndex(Context c,String databaseName){super(c,databaseName,null,VERSION);}
    @Override public void onCreate(SQLiteDatabase d){
        createCurrentSchema(d);
    }
    /** SQLiteOpenHelper runs upgrades in one transaction; additive changes preserve every existing row. */
    @Override public void onUpgrade(SQLiteDatabase d,int old,int now){
        if(old<=0||now!=VERSION)throw new android.database.sqlite.SQLiteException("Unsupported library index migration "+old+" -> "+now);
        createCurrentSchema(d);
    }
    private static void createCurrentSchema(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS roots(root TEXT PRIMARY KEY)");
        d.execSQL("CREATE TABLE IF NOT EXISTS dirs(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,attempted INTEGER NOT NULL DEFAULT 0,checked INTEGER NOT NULL DEFAULT 0,complete INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(root,uri))");
        d.execSQL("CREATE TABLE IF NOT EXISTS videos(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,parent_name TEXT,size INTEGER,modified INTEGER,PRIMARY KEY(root,uri))");
        d.execSQL("CREATE TABLE IF NOT EXISTS sidecars(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,PRIMARY KEY(root,uri))");
        ensureColumn(d,"dirs","attempted","INTEGER NOT NULL DEFAULT 0");
        ensureColumn(d,"dirs","checked","INTEGER NOT NULL DEFAULT 0");
        ensureColumn(d,"dirs","complete","INTEGER NOT NULL DEFAULT 0");
        ensureColumn(d,"videos","parent_name","TEXT");
        ensureColumn(d,"videos","size","INTEGER");
        ensureColumn(d,"videos","modified","INTEGER");
        ensureColumn(d,"videos","duration","INTEGER NOT NULL DEFAULT 0");
        d.execSQL("CREATE INDEX IF NOT EXISTS dirs_due ON dirs(attempted)");
        d.execSQL("CREATE INDEX IF NOT EXISTS dirs_parent ON dirs(root,parent)");
        d.execSQL("CREATE INDEX IF NOT EXISTS videos_parent ON videos(root,parent)");
        d.execSQL("CREATE INDEX IF NOT EXISTS sidecars_parent ON sidecars(root,parent)");
    }
    private static void ensureColumn(SQLiteDatabase d,String table,String column,String declaration){
        try(Cursor c=d.rawQuery("PRAGMA table_info("+table+")",null)){
            while(c.moveToNext())if(column.equals(c.getString(1)))return;
        }
        d.execSQL("ALTER TABLE "+table+" ADD COLUMN "+column+" "+declaration);
    }
    synchronized void addRoot(String root,String uri,String name){ SQLiteDatabase d=getWritableDatabase(); d.beginTransaction(); try { putRoot(d,root); putDir(d,root,uri,name,null,0,0,false); d.setTransactionSuccessful(); } finally { d.endTransaction(); } }
    synchronized void removeRoot(String root){ SQLiteDatabase d=getWritableDatabase(); d.beginTransaction(); try { d.delete("roots","root=?",new String[]{root}); d.delete("dirs","root=?",new String[]{root}); d.delete("videos","root=?",new String[]{root}); d.delete("sidecars","root=?",new String[]{root}); d.setTransactionSuccessful(); } finally { d.endTransaction(); } }
    synchronized void markAttempt(String root,String uri,long when){ SQLiteDatabase d=getWritableDatabase(); ContentValues v=new ContentValues();v.put("attempted",when);d.update("dirs",v,"root=? AND uri=?",new String[]{root,uri}); }
    synchronized List<Directory> due(long cutoff,int limit){ return query("SELECT root,uri,name,parent,attempted,checked,complete FROM dirs WHERE attempted<=? ORDER BY attempted ASC,uri ASC LIMIT ?",new String[]{Long.toString(cutoff),Integer.toString(limit)}); }
    synchronized List<Directory> allDirs(){ return query("SELECT root,uri,name,parent,attempted,checked,complete FROM dirs ORDER BY root,uri",null); }
    private List<Directory> query(String sql,String[] args){ List<Directory> out=new ArrayList<>(); try(Cursor c=getReadableDatabase().rawQuery(sql,args)){while(c.moveToNext())out.add(new Directory(c.getString(1),c.getString(2),c.getString(3),c.getString(0),c.getLong(4),c.getLong(5),c.getInt(6)!=0));} return out; }
    synchronized void reconcile(String root,String parent,long attempted,long checked,List<Media> vids,List<Media> subs,List<Directory> children,boolean prune){
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            for(Media x:vids){ ContentValues v=new ContentValues();v.put("root",root);v.put("uri",x.uri);v.put("name",x.name);v.put("parent",x.parent);v.put("parent_name",x.parentName);v.put("size",x.size);v.put("modified",x.modified);
                // Insert-or-update that never touches the duration column: durations are learned
                // lazily by thumbnail decoding and must survive every reconcile.
                if(d.insertWithOnConflict("videos",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1){ v.remove("uri"); v.remove("root"); d.update("videos",v,"root=? AND uri=?",new String[]{root,x.uri}); } }
            for(Media x:subs){ ContentValues v=new ContentValues();v.put("root",root);v.put("uri",x.uri);v.put("name",x.name);v.put("parent",x.parent);d.insertWithOnConflict("sidecars",null,v,SQLiteDatabase.CONFLICT_REPLACE); }
            for(Directory x:children) putDir(d,root,x.uri,x.name,parent,0,0,false);
            if(prune){ pruneMissing(d,"videos",root,parent,mediaUris(vids)); pruneMissing(d,"sidecars",root,parent,mediaUris(subs));
                Set<String> keep=dirUris(children); List<String> old=scalar(d,"SELECT uri FROM dirs WHERE root=? AND parent=?",root,parent); for(String u:old)if(!keep.contains(u))removeDirTree(d,root,u); }
            ContentValues stamp=new ContentValues();stamp.put("attempted",attempted);stamp.put("checked",checked);stamp.put("complete",prune?1:0);d.update("dirs",stamp,"root=? AND uri=?",new String[]{root,parent}); cleanup(d);d.setTransactionSuccessful();
        } finally {d.endTransaction();}
    }
    private static Set<String> mediaUris(List<Media> xs){Set<String>s=new HashSet<>();for(Media x:xs)s.add(x.uri);return s;}
    private static Set<String> dirUris(List<Directory> xs){Set<String>s=new HashSet<>();for(Directory x:xs)s.add(x.uri);return s;}
    private static void pruneMissing(SQLiteDatabase d,String table,String root,String parent,Set<String> keep){for(String u:scalar(d,"SELECT uri FROM "+table+" WHERE root=? AND parent=?",root,parent))if(!keep.contains(u))d.delete(table,"root=? AND uri=?",new String[]{root,u});}
    private static void removeDirTree(SQLiteDatabase d,String root,String uri){
        // One query for the whole root's parent map, descendants resolved in memory.
        // The old version ran one SELECT per directory inside a nested loop.
        Map<String,String> parents=new HashMap<>();
        try(Cursor c=d.rawQuery("SELECT uri,parent FROM dirs WHERE root=?",new String[]{root})){while(c.moveToNext())parents.put(c.getString(0),c.getString(1));}
        Set<String> drop=new HashSet<>();drop.add(uri);boolean again=true;
        while(again){again=false;for(Map.Entry<String,String> e:parents.entrySet())if(!drop.contains(e.getKey())&&drop.contains(e.getValue())){drop.add(e.getKey());again=true;}}
        for(String x:drop){d.delete("videos","root=? AND parent=?",new String[]{root,x});d.delete("sidecars","root=? AND parent=?",new String[]{root,x});d.delete("dirs","root=? AND uri=?",new String[]{root,x});}
    }
    synchronized void updateDuration(String uri,long durationMs){
        if(durationMs<=0)return;
        SQLiteDatabase d=getWritableDatabase();ContentValues v=new ContentValues();v.put("duration",durationMs);
        d.update("videos",v,"uri=? AND (duration IS NULL OR duration<=0)",new String[]{uri});
    }
    synchronized List<Media> media(boolean sidecar){String t=sidecar?"sidecars":"videos";List<Media>out=new ArrayList<>();String q=sidecar?"SELECT uri,name,parent FROM ":"SELECT uri,name,parent,parent_name,size,modified,duration FROM ";try(Cursor c=getReadableDatabase().rawQuery(q+t+" ORDER BY name,uri",null)){while(c.moveToNext())out.add(sidecar?new Media(c.getString(0),c.getString(1),c.getString(2),"",0,0):new Media(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),c.isNull(6)?0:c.getLong(6)));}return out;}
    synchronized List<String> rootList(){return scalar(getReadableDatabase(),"SELECT root FROM roots");}
    synchronized boolean hasRoots(){try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM roots LIMIT 1",null)){return c.moveToFirst();}}
    private static void putRoot(SQLiteDatabase d,String r){ContentValues v=new ContentValues();v.put("root",r);d.insertWithOnConflict("roots",null,v,SQLiteDatabase.CONFLICT_IGNORE);}
    private static void putDir(SQLiteDatabase d,String root,String uri,String name,String parent,long a,long c,boolean done){ContentValues v=new ContentValues();v.put("root",root);v.put("uri",uri);v.put("name",name);if(parent==null)v.putNull("parent");else v.put("parent",parent);v.put("attempted",a);v.put("checked",c);v.put("complete",done?1:0);d.insertWithOnConflict("dirs",null,v,SQLiteDatabase.CONFLICT_IGNORE);ContentValues metadata=new ContentValues();metadata.put("name",name);if(parent==null)metadata.putNull("parent");else metadata.put("parent",parent);d.update("dirs",metadata,"root=? AND uri=?",new String[]{root,uri});ContentValues title=new ContentValues();title.put("parent_name",name);d.update("videos",title,"root=? AND parent=?",new String[]{root,uri});}
    private static List<String> scalar(SQLiteDatabase d,String q,String...a){List<String>o=new ArrayList<>();try(Cursor c=d.rawQuery(q,a)){while(c.moveToNext())o.add(c.getString(0));}return o;}
    private static String one(SQLiteDatabase d,String q,String...a){try(Cursor c=d.rawQuery(q,a)){return c.moveToFirst()?c.getString(0):null;}}
    private static void cleanup(SQLiteDatabase d){d.execSQL("DELETE FROM videos WHERE NOT EXISTS(SELECT 1 FROM dirs WHERE dirs.root=videos.root AND videos.parent=dirs.uri)");}
}
